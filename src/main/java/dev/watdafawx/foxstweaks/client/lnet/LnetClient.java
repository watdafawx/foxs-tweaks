package dev.watdafawx.foxstweaks.client.lnet;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.lnet.LnetNetwork;
import dev.watdafawx.foxstweaks.lnet.LnetView;
import io.github.watdafawx.foxui.GuiKitTheme;
import me.almana.logisticsnetworks.client.screen.ComputerScreen;
import me.almana.logisticsnetworks.client.screen.NodeEditorScreen;
import me.almana.logisticsnetworks.menu.NodeMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Fox's additions on top of Logistics Networks' own screens: one line above the node screen saying what feeds what on
 * the open channel, the channel list beside it, and the way into the flow picture. With the toggle off only a small button is left.
 */
public final class LnetClient {
    private static LnetView view;
    /** What the line above the node screen offers to click, as last drawn. */
    private static final List<Link> links = new ArrayList<>();
    private static Box stripBox;
    /** The channel list's rows as last drawn, and how far down it is scrolled. */
    private static final List<Link> rows = new ArrayList<>();
    private static int scroll;
    /** A channel row: name, source, destination. One this node has off only says so, in less room. */
    private static final int ROW_H = 42;
    private static final int OFF_ROW_H = 30;
    private static int ticks;
    /** With JEI or EMI, what we leave free above our node screen widgets: their favourites' header and three rows. */
    private static final int FAVOURITES_H = 80;

    private LnetClient() {
    }

    public static void install() {
        LnetNetwork.client = data -> {
            view = data;

            if (Minecraft.getInstance().screen instanceof LnetMapScreen map)
                map.update(data);
        };
        NeoForge.EVENT_BUS.addListener(LnetClient::onInit);
        NeoForge.EVENT_BUS.addListener(LnetClient::onRender);
        NeoForge.EVENT_BUS.addListener(LnetClient::onClick);
        NeoForge.EVENT_BUS.addListener(LnetClient::onTick);
        NeoForge.EVENT_BUS.addListener(LnetClient::onScroll);
    }

    private static boolean available() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(LnetNetwork.Request.TYPE);
    }

    private static UUID nodeId(NodeEditorScreen screen) {
        return ((NodeMenu) screen.getMenu()).getNode().getUUID();
    }

    static void request(Optional<UUID> network, Optional<UUID> node) {
        if (available())
            PacketDistributor.sendToServer(new LnetNetwork.Request(network, node));
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();

        if (screen instanceof NodeEditorScreen node)
            request(Optional.empty(), Optional.of(nodeId(node)));
    }

    private static void onTick(ClientTickEvent.Post event) {
        Screen screen = Minecraft.getInstance().screen;

        // Channel changes made in the mod's screen reach the panel within a second.
        if (++ticks % 20 == 0 && screen instanceof NodeEditorScreen node)
            request(Optional.empty(), Optional.of(nodeId(node)));
    }

    /** The computer keeps its chosen network to itself; if the field ever moves, the map just starts on the first. */
    private static Optional<UUID> selectedNetwork(Screen screen) {
        try {
            var field = ComputerScreen.class.getDeclaredField("selectedNetworkId");
            field.setAccessible(true);
            return Optional.ofNullable((UUID) field.get(screen));
        } catch (ReflectiveOperationException e) {
            return Optional.empty();
        }
    }

    public static void openMap(Optional<UUID> network) {
        openMap(network, null, -1);
    }

    /** {@code focus}: the node and channel the player came from, which the picture starts lit on. */
    private static void openMap(Optional<UUID> network, UUID focus, int channel) {
        var mc = Minecraft.getInstance();
        mc.pushGuiLayer(new LnetMapScreen(focus, channel));
        request(network, Optional.empty());
    }

    // ---- the line above their window ----

    private record Box(int x, int y, int w, int h) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record Link(Box box, UUID node, int channel) {
    }

    /** A counterpart in the line: a click goes there. */
    private record Go(LnetFlow.Group group) {
    }

    /** The two buttons beside their window; {@code map} is null with Fox's UI off. */
    private record Layout(Box map, Box toggle) {
    }

    private static Layout layout(Screen screen) {
        if (!available() || !(screen instanceof NodeEditorScreen || screen instanceof ComputerScreen))
            return null;

        var container = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) screen;
        int width = Math.min(74, container.getGuiLeft() - 6);

        if (width < 40)
            return null;

        boolean on = ClientConfig.LNET_FOXS_UI.get();

        // Under the favourites, side by side across the list's width, so the whole area above stays theirs.
        if (screen instanceof NodeEditorScreen node && recipeViewer() && listWidth(node) >= 90) {
            int left = node.getGuiLeft() - listWidth(node) - 3, top = buttonsTop(node), half = (listWidth(node) - 3) / 2;
            return new Layout(on ? new Box(left, top, half, 16) : null,
                    new Box(on ? left + listWidth(node) - half : left, top, half, 16));
        }

        int x = container.getGuiLeft() - width - 3, y = container.getGuiTop();
        return new Layout(on ? new Box(x, y, width, 16) : null, new Box(x, on ? y + 19 : y, width, 16));
    }

    private static void button(GuiGraphics g, Box box, String key, boolean hovered) {
        var font = Minecraft.getInstance().font;
        g.fill(box.x, box.y, box.x + box.w, box.y + box.h, hovered ? 0xF0405868 : 0xF02A2A32);
        g.renderOutline(box.x, box.y, box.w, box.h, 0xFF8A8A94);
        g.drawCenteredString(font, font.plainSubstrByWidth(Component.translatable(key).getString(), box.w - 4), box.x + box.w / 2,
                box.y + 4, 0xFFFFFFFF);
    }

    private static void onRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        Layout layout = layout(screen);

        // Not under the flow picture, which is drawn as a layer over the mod's screen.
        if (layout == null || screen != Minecraft.getInstance().screen)
            return;

        GuiGraphics g = event.getGuiGraphics();
        int mx = event.getMouseX(), my = event.getMouseY();
        boolean on = ClientConfig.LNET_FOXS_UI.get() && view != null;
        NodeEditorScreen editor = overlaid(screen);
        links.clear();
        rows.clear();
        stripBox = null;

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);

        if (layout.map != null)
            button(g, layout.map, "foxstweaks.lnet.map", layout.map.has(mx, my));

        button(g, layout.toggle, ClientConfig.LNET_FOXS_UI.get() ? "foxstweaks.lnet.toggle.on" : "foxstweaks.lnet.toggle.off",
                layout.toggle.has(mx, my));

        if (editor != null) {
            int row = list(g, editor, mx, my);
            int hovered = row >= 0 ? row : hoveredTab(editor, mx, my);
            strip(g, editor, hovered < 0 ? editor.getSelectedChannel() : hovered, hovered >= 0, mx, my);
        }

        g.pose().popPose();
    }

    /** The mod shows its network list on the same screen, where there are no tabs. */
    private static boolean channelPage(Screen screen) {
        try {
            var field = NodeEditorScreen.class.getDeclaredField("currentPage");
            field.setAccessible(true);
            return "CHANNEL_CONFIG".equals(String.valueOf(field.get(screen)));
        } catch (ReflectiveOperationException e) {
            return true;
        }
    }

    /** The node screen our line and list are drawn over, or null. */
    private static NodeEditorScreen overlaid(Screen screen) {
        return ClientConfig.LNET_FOXS_UI.get() && view != null && screen instanceof NodeEditorScreen editor
                && !screen.getClass().getSimpleName().equals("NodeGraphScreen") && channelPage(screen) ? editor : null;
    }

    /** What we draw beside their window, for JEI and EMI to keep their item panels out of. */
    public static List<Rect2i> covered(Screen screen) {
        Layout layout = screen == null ? null : layout(screen);
        List<Rect2i> areas = new ArrayList<>();

        if (layout == null)
            return areas;

        if (layout.map != null)
            areas.add(rect(layout.map));

        areas.add(rect(layout.toggle));
        NodeEditorScreen editor = overlaid(screen);

        if (editor != null && view.node(nodeId(editor)) != null && listWidth(editor) >= 90) {
            int top = listTop(editor);
            int height = Math.min(listHeight(view.node(nodeId(editor)), used()), editor.height - 2 - top);
            areas.add(new Rect2i(editor.getGuiLeft() - listWidth(editor) - 3, top, listWidth(editor), height));
        }

        return areas;
    }

    private static Rect2i rect(Box box) {
        return new Rect2i(box.x, box.y, box.w, box.h);
    }

    private static int listWidth(NodeEditorScreen editor) {
        return Math.min(180, editor.getGuiLeft() - 6);
    }

    private static boolean recipeViewer() {
        var mods = ModList.get();
        return mods.isLoaded("jei") || mods.isLoaded("emi");
    }

    private static int buttonsTop(NodeEditorScreen editor) {
        return Math.max(editor.getGuiTop(), FAVOURITES_H);
    }

    private static int listTop(NodeEditorScreen editor) {
        // Below the one row of buttons, or below the two stacked ones.
        return recipeViewer() ? buttonsTop(editor) + 19 : editor.getGuiTop() + 40;
    }

    /** The channels something in the network has switched on. */
    private static List<Integer> used() {
        List<Integer> used = new ArrayList<>();

        for (int c = 0; c < LnetView.CHANNELS; c++) {
            int channel = c;

            if (view.nodes().stream().anyMatch(n -> n.channels().get(channel).enabled()))
                used.add(c);
        }

        return used;
    }

    private static int rowHeight(LnetView.Node node, int channel) {
        return node.channels().get(channel).enabled() ? ROW_H : OFF_ROW_H;
    }

    private static int listHeight(LnetView.Node node, List<Integer> used) {
        return used.stream().mapToInt(c -> rowHeight(node, c)).sum();
    }

    private static int hoveredTab(NodeEditorScreen editor, double mx, double my) {
        for (int i = 0; i < LnetView.CHANNELS; i++)
            if (new Box(editor.getGuiLeft() + 10 + i * 26, editor.getGuiTop() + 22, 24, 16).has(mx, my))
                return i;

        return -1;
    }

    /**
     * Every channel this node or its network uses, top to bottom under the buttons: number, name, which way, what moves
     * and what is at the other end. Returns the channel under the mouse, or -1.
     */
    private static int list(GuiGraphics g, NodeEditorScreen editor, int mx, int my) {
        LnetView.Node node = view.node(nodeId(editor));
        int width = listWidth(editor);

        if (node == null || width < 90)
            return -1;

        List<Integer> used = used();
        int x = editor.getGuiLeft() - width - 3, top = listTop(editor), bottom = editor.height - 2;
        scroll = Mth.clamp(scroll, 0, Math.max(0, listHeight(node, used) - (bottom - top)));
        int hovered = -1;
        g.enableScissor(x, top, x + width, bottom);

        int next = top - scroll;

        for (int c : used) {
            int y = next, height = rowHeight(node, c);
            next += height;

            if (y + height <= top || y >= bottom)
                continue;

            Box box = new Box(x, y, width, height - 2);
            boolean over = box.has(mx, my) && my >= top && my < bottom;

            if (over)
                hovered = c;

            row(g, node, c, box, c == editor.getSelectedChannel(), over, mx, my);
            rows.add(new Link(box, null, c));
        }

        g.disableScissor();
        return hovered;
    }

    private static void row(GuiGraphics g, LnetView.Node node, int c, Box box, boolean open, boolean over, int mx, int my) {
        var font = Minecraft.getInstance().font;
        LnetView.Chan chan = node.channels().get(c);
        int x = box.x, y = box.y, right = box.x + box.w - 4;
        g.fill(x, y, x + box.w, y + box.h, over ? 0xF0364656 : 0xF02A2A32);
        g.renderOutline(x, y, box.w, box.h, open ? 0xFF6FC3FF : 0xFF55555F);

        // Which way, seen from this block.
        String way = !chan.enabled() ? "" : Component
                .translatable(chan.send() ? "foxstweaks.lnet.out" : "foxstweaks.lnet.in").getString();
        int wayColour = chan.send() ? 0xFFF2A33C : 0xFF5CC8FF;
        g.drawString(font, way, right - font.width(way), y + 4, wayColour, false);

        String name = view.channelNames().get(c);

        if (name.isEmpty())
            name = Component.translatable("foxstweaks.lnet.channel", c).getString();
        else
            g.drawString(font, Integer.toString(c), x + 4, y + 4, 0xFF9A9AA4, false);

        int nameX = view.channelNames().get(c).isEmpty() ? x + 4 : x + 14;
        g.drawString(font, font.plainSubstrByWidth(name, right - font.width(way) - 4 - nameX), nameX, y + 4,
                chan.enabled() ? 0xFFFFFFFF : 0xFF9A9AA4, false);

        if (!chan.enabled()) {
            g.drawString(font, Component.translatable("foxstweaks.lnet.not_here"), x + 4, y + 17, 0xFF75757F, false);
            return;
        }

        List<LnetView.Node> others = view.counterparts(node, c);
        List<ItemStack> items = List.of();

        for (LnetView.Node sender : chan.send() ? List.of(node) : others)
            items = LnetFlow.merge(items, sender.channels().get(c).items());

        // What moves, at the right of the source's line.
        int itemsX = right - Math.min(items.size(), 4) * 13;

        for (int i = 0; i < Math.min(items.size(), 4); i++)
            small(g, items.get(i), itemsX + i * 13, y + 14);

        // Source on top, destination under it, whichever of the two this node is.
        if (chan.send()) {
            end(g, font, List.of(node), c, false, x + 4, y + 14, itemsX - 2, mx, my);
            g.drawString(font, "\u2192", x + 4, y + 29, wayColour, false);
            end(g, font, others, c, true, x + 16, y + 26, right, mx, my);
        } else {
            if (others.isEmpty())
                g.drawString(font, Component.translatable("foxstweaks.lnet.no_source"), x + 4, y + 17, 0xFFE04848, false);
            else
                end(g, font, others, c, true, x + 4, y + 14, itemsX - 2, mx, my);

            g.drawString(font, "\u2192", x + 4, y + 29, wayColour, false);
            end(g, font, List.of(node), c, false, x + 16, y + 26, right, mx, my);
        }
    }

    /** One end of a row: icon and name, "+n" for further kinds of block. A click goes to the far end. */
    private static void end(GuiGraphics g, Font font, List<LnetView.Node> nodes, int channel, boolean far, int x, int y, int right,
            int mx, int my) {
        if (nodes.isEmpty()) {
            g.drawString(font, Component.translatable("foxstweaks.lnet.no_target"), x, y + 3, 0xFFE04848, false);
            return;
        }

        var groups = LnetFlow.byBlock(nodes);
        LnetFlow.Group first = groups.getFirst();
        String more = groups.size() > 1 ? " +" + (groups.size() - 1) : "";
        String title = font.plainSubstrByWidth(first.title(), right - x - 14 - font.width(more));
        Box box = new Box(x - 1, y, 15 + font.width(title), 12);

        if (far) {
            if (box.has(mx, my))
                g.fill(box.x, box.y, box.x + box.w, box.y + box.h, 0xFF4A6A8A);

            links.add(new Link(box, nearest(first.members).id(), channel));
        }

        small(g, first.icon(), x, y);
        g.drawString(font, title, x + 14, y + 3, far ? 0xFFFFFFFF : 0xFFB8B8C2, false);
        g.drawString(font, more, x + 14 + font.width(title), y + 3, 0xFF9A9AA4, false);
    }

    private static void small(GuiGraphics g, ItemStack stack, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    /** "[Chest] -> items -> [8x Furnace]" for the open channel, or for the tab under the mouse. */
    private static void strip(GuiGraphics g, NodeEditorScreen editor, int channel, boolean peek, int mx, int my) {
        LnetView.Node node = view.node(nodeId(editor));

        if (node == null)
            return;

        var font = Minecraft.getInstance().font;
        LnetView.Chan chan = node.channels().get(channel);
        List<Object> parts = new ArrayList<>();
        String name = view.channelNames().get(channel);

        if (!name.isEmpty())
            parts.add(name + ":  ");
        else if (peek)
            parts.add(Component.translatable("foxstweaks.lnet.channel", channel).getString() + ":  ");

        if (!chan.enabled()) {
            parts.add(Component.translatable("foxstweaks.lnet.off").getString());
        } else {
            List<LnetView.Node> others = view.counterparts(node, channel);
            List<Object> mine = new ArrayList<>(), theirs = new ArrayList<>();

            for (LnetFlow.Group group : LnetFlow.byBlock(List.of(node)))
                mine.add(group);

            for (LnetFlow.Group group : LnetFlow.byBlock(others)) {
                if (!theirs.isEmpty())
                    theirs.add(", ");

                theirs.add(new Go(group));
            }

            if (others.isEmpty())
                theirs.add(Component.translatable(chan.send() ? "foxstweaks.lnet.no_target" : "foxstweaks.lnet.no_source"));

            List<ItemStack> items = List.of();

            for (LnetView.Node sender : chan.send() ? List.of(node) : others)
                items = LnetFlow.merge(items, sender.channels().get(channel).items());

            parts.addAll(chan.send() ? mine : theirs);
            parts.add("  \u2192 ");
            parts.addAll(items);
            parts.add(items.isEmpty() ? "" : " \u2192 ");
            parts.addAll(chan.send() ? theirs : mine);
        }

        int width = 8;

        for (Object part : parts)
            width += width(font, part);

        int x = (editor.width - width) / 2, y = Math.max(1, editor.getGuiTop() - 22);
        stripBox = new Box(x, y, width, 20);
        g.fill(x, y, x + width, y + 20, 0xF02A2A32);
        g.renderOutline(x, y, width, 20, 0xFF6FC3FF);
        x += 4;

        for (Object part : parts) {
            int wide = width(font, part);

            if (part instanceof ItemStack stack) {
                g.renderItem(stack, x, y + 2);
            } else if (part instanceof LnetFlow.Group group) {
                chip(g, group, x, y, 0xFFFFFFFF);
            } else if (part instanceof Go go) {
                Box box = new Box(x - 1, y + 1, wide + 2, 18);
                g.fill(box.x, box.y, box.x + box.w, box.y + box.h, box.has(mx, my) ? 0xFF4A6A8A : 0xFF3A3A46);
                chip(g, go.group, x, y, 0xFFFFFFFF);
                links.add(new Link(box, nearest(go.group.members).id(), channel));
            } else {
                boolean bad = part instanceof Component;
                String text = bad ? ((Component) part).getString() : (String) part;
                g.drawString(font, text, x, y + 6, bad ? 0xFFE04848 : 0xFFFFFFFF, false);
            }

            x += wide;
        }
    }

    private static int width(Font font, Object part) {
        if (part instanceof ItemStack)
            return 17;

        if (part instanceof LnetFlow.Group group)
            return 17 + font.width(group.title());

        if (part instanceof Go go)
            return 17 + font.width(go.group.title());

        return font.width(part instanceof Component c ? c.getString() : (String) part);
    }

    private static void chip(GuiGraphics g, LnetFlow.Group group, int x, int y, int colour) {
        g.renderItem(group.icon(), x, y + 2);
        g.drawString(Minecraft.getInstance().font, group.title(), x + 17, y + 6, colour, false);
    }

    private static LnetView.Node nearest(List<LnetView.Node> nodes) {
        var player = Minecraft.getInstance().player;
        String dimension = player.level().dimension().location().toString();
        return nodes.stream().min(java.util.Comparator
                .comparing((LnetView.Node n) -> !n.dimension().equals(dimension))
                .thenComparingDouble(n -> n.pos().distToCenterSqr(player.position()))).orElseThrow();
    }

    private static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        Layout layout = layout(screen);
        double mx = event.getMouseX(), my = event.getMouseY();

        if (layout == null)
            return;

        // Cancelled: these sit outside the mod's window, where a click would drop the cursor stack.
        if (layout.toggle.has(mx, my)) {
            ClientConfig.LNET_FOXS_UI.set(!ClientConfig.LNET_FOXS_UI.get());
            ClientConfig.LNET_FOXS_UI.save();
            event.setCanceled(true);
        } else if (layout.map != null && layout.map.has(mx, my)) {
            if (screen instanceof NodeEditorScreen editor)
                openMap(Optional.ofNullable(view).map(LnetView::network), nodeId(editor), editor.getSelectedChannel());
            else
                openMap(selectedNetwork(screen));

            event.setCanceled(true);
        } else if (screen instanceof NodeEditorScreen editor) {
            var link = links.stream().filter(l -> l.box.has(mx, my)).findFirst().orElse(null);
            var row = rows.stream().filter(l -> l.box.has(mx, my)).findFirst().orElse(null);

            if (link != null) {
                PacketDistributor.sendToServer(new LnetNetwork.Open(link.node, link.channel));
            } else if (row != null && row.channel != editor.getSelectedChannel()) {
                // Their own tab does the switching; only an unselected one, as a second click there renames.
                editor.mouseClicked(editor.getGuiLeft() + 10 + row.channel * 26 + 12, editor.getGuiTop() + 30, 0);
            }

            if (link != null || row != null || stripBox != null && stripBox.has(mx, my))
                event.setCanceled(true);
        }
    }

    private static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (rows.stream().anyMatch(row -> row.box.has(event.getMouseX(), event.getMouseY()))) {
            scroll -= (int) (event.getScrollDeltaY() * ROW_H);
            event.setCanceled(true);
        }
    }

    // ---- hooks for client/dev/LnetCheck ----

    /** The name line of a channel's row in the list, or null. */
    public static int[] devRow(int channel) {
        return rows.stream().filter(row -> row.channel == channel).findFirst()
                .map(row -> new int[] { row.box.x + 30, row.box.y + 7 }).orElse(null);
    }

    /** The middle of the first place the line offers to go, or null. */
    public static int[] devLink() {
        return stripBox == null ? null : links.stream().filter(l -> l.box.y < stripBox.y + stripBox.h).findFirst()
                .map(l -> new int[] { l.box.x + l.box.w / 2, l.box.y + 9 }).orElse(null);
    }

    public static int[] devMapButton(Screen screen) {
        var box = layout(screen).map;
        return box == null ? null : new int[] { box.x + box.w / 2, box.y + box.h / 2 };
    }
}
