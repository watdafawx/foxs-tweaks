package dev.watdafawx.foxstweaks.client.lnet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.lnet.LnetNetwork;
import dev.watdafawx.foxstweaks.lnet.LnetView;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The whole network as one picture, left to right: what feeds what, and with which items. Clicking a box lists the
 * nodes in it; clicking one of those opens the mod's own screen.
 */
public class LnetMapScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "lnet_flow", 532, 280);
    /** Positions a tooltip lists before it says how many more there are. */
    private static final int TIP_NODES = 8;
    private static final int BOX_H = 30, ROW_GAP = 16, GAP = 56;
    private static final int BAD = 0xFFE04848;
    private static final int[] COLOURS = { 0xFFF2A33C, 0xFF5CC8FF, 0xFF7ED957, 0xFFD98CFF, 0xFFFF7A90, 0xFFFFE066 };

    /** Everything one box sends that looks the same, drawn as one line that splits towards its targets. */
    private record Trunk(LnetFlow.Group from, List<ItemStack> items, String channels, List<LnetFlow.Group> to) {
    }

    private record Hit(int x, int y, int w, int h, Runnable action, Runnable rename) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private LnetView view;
    private LnetFlow flow;
    /** The clicked box, remembered by a member so it survives a refresh. */
    private java.util.UUID selected, renaming;
    private KitEditBox rename;
    private KitDisplayMenu display;
    private int left, top, w, h, scroll, content, ticks;

    /** Where the player came from: that node's arrows on that channel start lit, until a click on empty space. */
    private java.util.UUID focus;
    private final int focusChannel;
    /** The arrows that stay bright; null when all do. */
    private Set<LnetFlow.Edge> lit;

    LnetMapScreen(java.util.UUID focus, int focusChannel) {
        super(Component.translatable("foxstweaks.lnet.title"));
        this.focus = focus;
        this.focusChannel = focusChannel;
    }

    void update(LnetView data) {
        boolean first = view == null || !view.name().equals(data.name());
        view = data;
        flow = LnetFlow.of(data);

        if (first && minecraft != null)
            rebuildWidgets();
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        w = Math.min(width - 12, 520);
        h = height - 12;
        left = (width - w) / 2;
        top = 6;

        // With one network its name is plain text; a button would promise a choice.
        if (severalNetworks()) {
            var next = new KitButton(() -> theme, nameX(), top + 5, Math.min(140, font.width(view.name()) + 16), 16,
                    Component.literal(view.name()), b -> nextNetwork());
            next.setTooltip(Tooltip.create(Component.translatable("foxstweaks.lnet.next")));
            addRenderableWidget(next);
        }

        var back = new KitButton(() -> theme, left + w - 82, top + 5, 52, 16, Component.translatable("gui.back"), b -> onClose());
        back.setTooltip(Tooltip.create(Component.translatable("foxstweaks.lnet.back.tip")));
        addRenderableWidget(back);
        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            theme = FoxKit.PREFS.loadTheme();
        }, SCALE);
        addRenderableWidget(display.trigger(left + w - 26, top + 5));
    }

    private boolean severalNetworks() {
        return view != null && view.networks().size() > 1;
    }

    private int nameX() {
        return left + 8 + font.width(title) + 8;
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private void nextNetwork() {
        if (view == null || view.networks().size() < 2)
            return;

        int at = 0;

        for (int i = 0; i < view.networks().size(); i++)
            if (view.networks().get(i).id().equals(view.network()))
                at = i;

        selected = null;
        LnetClient.request(Optional.of(view.networks().get((at + 1) % view.networks().size()).id()), Optional.empty());
    }

    @Override
    public void tick() {
        if (view != null && ++ticks % 20 == 0)
            LnetClient.request(Optional.of(view.network()), Optional.empty());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        FoxKit.frost(g, partialTick);
        g.fill(0, 0, width, height, 0xB0000000);
        theme.drawPanel(g, left, top, w, h);
        g.drawString(font, title, left + 8, top + 9, theme.text, false);

        if (view != null && !severalNetworks())
            g.drawString(font, view.name(), nameX(), top + 9, theme.muted, false);

        theme.drawDivider(g, left + 6, top + 24, w - 12);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        hits.clear();

        if (flow == null) {
            g.drawString(font, Component.translatable("foxstweaks.lnet.loading"), left + 10, top + 30, theme.muted, false);
            return;
        }

        LnetFlow.Group open = flow.groups().stream().filter(group -> group.members.stream().anyMatch(n -> n.id().equals(selected)))
                .findFirst().orElse(null);
        int drawer = open == null ? 14 : 62;
        int areaTop = top + 28, areaBottom = top + h - drawer - 4;
        int columns = flow.columns();
        int boxW = Math.min(116, (w - 24 - (columns - 1) * GAP) / columns);
        int gap = columns > 1 ? Math.min(100, (w - 24 - columns * boxW) / (columns - 1)) : 0;
        int startX = left + (w - columns * boxW - (columns - 1) * gap) / 2;

        List<List<LnetFlow.Group>> byColumn = new ArrayList<>();

        for (int c = 0; c < columns; c++) {
            int column = c;
            byColumn.add(flow.groups().stream().filter(group -> group.column == column).toList());
        }

        content = byColumn.stream().mapToInt(List::size).max().orElse(0) * (BOX_H + ROW_GAP);
        scroll = Mth.clamp(scroll, 0, Math.max(0, content - (areaBottom - areaTop)));
        java.util.Map<LnetFlow.Group, int[]> at = new java.util.HashMap<>();

        for (int c = 0; c < columns; c++) {
            var column = byColumn.get(c);
            int height = column.size() * (BOX_H + ROW_GAP) - ROW_GAP;
            int y = areaTop + Math.max(2, (areaBottom - areaTop - height) / 2) - scroll;

            for (LnetFlow.Group group : column) {
                at.put(group, new int[] { startX + c * (boxW + gap), y });
                y += BOX_H + ROW_GAP;
            }
        }

        // The edit box is drawn by super.render, before the drawer; draw it again on top.
        g.enableScissor(left + 2, areaTop, left + w - 2, areaBottom);

        LnetFlow.Group hovered = flow.groups().stream().filter(group -> mouseY >= areaTop && mouseY < areaBottom
                && mouseX >= at.get(group)[0] && mouseX < at.get(group)[0] + boxW && mouseY >= at.get(group)[1]
                && mouseY < at.get(group)[1] + BOX_H).findFirst().orElse(null);
        LnetFlow.Group home = flow.groups().stream().filter(group -> group.members.stream().anyMatch(n -> n.id().equals(focus)))
                .findFirst().orElse(null);
        LnetFlow.Group about = hovered != null ? hovered : home;
        lit = hovered != null ? chain(hovered) : home != null ? around(home) : null;
        Set<LnetFlow.Group> bright = new HashSet<>();

        if (about != null) {
            bright.add(about);
            lit.forEach(e -> {
                bright.add(e.from());
                bright.add(e.to());
            });
        }

        arrows(g, byColumn, at, boxW);

        for (LnetFlow.Group group : flow.groups()) {
            int x = at.get(group)[0], y = at.get(group)[1];
            box(g, group, x, y, boxW, group == open);

            if (about != null) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);

                if (!bright.contains(group))
                    g.fill(x, y, x + boxW, y + BOX_H, 0xB844444C);
                else if (group == home)
                    g.renderOutline(x - 1, y - 1, boxW + 2, BOX_H + 2, 0xFF6FC3FF);

                g.pose().popPose();
            }

            if (y + BOX_H / 2 >= areaTop && y + BOX_H / 2 < areaBottom)
                hits.add(new Hit(x, y, boxW, BOX_H, () -> selected = group.members.getFirst().id(), null));

            if (group.noTarget) {
                g.fill(x + boxW, y + BOX_H / 2, x + boxW + 10, y + BOX_H / 2 + 1, BAD);
                g.drawString(font, "?", x + boxW + 12, y + BOX_H / 2 - 3, BAD, false);
            }

            if (group.noSource) {
                g.fill(x - 10, y + BOX_H / 2, x, y + BOX_H / 2 + 1, BAD);
                g.drawString(font, "?", x - 17, y + BOX_H / 2 - 3, BAD, false);
            }
        }

        g.disableScissor();

        if (open == null) {
            Component hint = flow.groups().isEmpty() ? Component.translatable("foxstweaks.lnet.empty")
                    : Component.translatable("foxstweaks.lnet.hint");
            g.drawString(font, hint, left + 8, top + h - 12, theme.muted, false);
        } else {
            drawer(g, open, mouseX, mouseY);
        }

        if (rename != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            rename.render(g, mouseX, mouseY, partialTick);
            g.pose().popPose();
        }

        if (hovered != null && !display.popover.isOpen())
            setTooltipForNextRenderPass(where(hovered.title(), hovered.members));
    }

    private void box(GuiGraphics g, LnetFlow.Group group, int x, int y, int boxW, boolean open) {
        g.fill(x, y, x + boxW, y + BOX_H, open ? 0xFF35506A : 0xFF2A2A32);
        g.renderOutline(x, y, boxW, BOX_H, open ? 0xFF6FC3FF : 0xFF8A8A94);
        g.renderItem(group.icon(), x + 5, y + 7);
        g.drawString(font, cut(group.title(), boxW - 28), x + 25, y + 6, 0xFFFFFFFF, false);
        g.drawString(font, cut(place(group), boxW - 28), x + 25, y + 17, 0xFFA8A8B4, false);
    }

    /** What tells two boxes with the same title apart: where the block is, or how near the nearest of several is. */
    private String place(LnetFlow.Group group) {
        if (group.members.size() == 1)
            return group.members.getFirst().pos().toShortString();

        var player = minecraft.player;
        return group.members.stream().filter(this::here).mapToDouble(n -> n.pos().distToCenterSqr(player.position())).min().stream()
                .mapToObj(d -> Component.translatable("foxstweaks.lnet.nearest", (int) Math.sqrt(d) + "m").getString())
                .findFirst().orElse("");
    }

    private List<net.minecraft.util.FormattedCharSequence> where(String title, List<LnetView.Node> nodes) {
        List<Component> lines = new ArrayList<>(List.of(Component.literal(title)));
        nodes.stream().limit(TIP_NODES).forEach(n -> lines.add(Component.literal(n.pos().toShortString() + " \u00b7 "
                + (here(n) ? distance(n) : n.dimension())).withStyle(ChatFormatting.GRAY)));

        if (nodes.size() > TIP_NODES)
            lines.add(Component.translatable("foxstweaks.lnet.more", nodes.size() - TIP_NODES).withStyle(ChatFormatting.DARK_GRAY));

        return lines.stream().map(Component::getVisualOrderText).toList();
    }

    private String cut(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("\u2026")) + "\u2026";
    }

    private boolean here(LnetView.Node node) {
        return minecraft.player.level().dimension().location().toString().equals(node.dimension());
    }

    /** What leads into a box and what follows from it, all the way. */
    private Set<LnetFlow.Edge> chain(LnetFlow.Group start) {
        Set<LnetFlow.Edge> found = new HashSet<>();

        for (boolean up : new boolean[] { true, false }) {
            List<LnetFlow.Group> todo = new ArrayList<>(List.of(start));
            Set<LnetFlow.Group> seen = new HashSet<>(todo);

            while (!todo.isEmpty()) {
                var group = todo.removeLast();

                for (var edge : flow.edges())
                    if ((up ? edge.to() : edge.from()) == group) {
                        found.add(edge);
                        var next = up ? edge.from() : edge.to();

                        if (seen.add(next))
                            todo.add(next);
                    }
            }
        }

        return found;
    }

    /** The arrows at a box on the channel the player came from, or all of its arrows if that channel has none. */
    private Set<LnetFlow.Edge> around(LnetFlow.Group home) {
        Set<LnetFlow.Edge> touching = flow.edges().stream().filter(e -> e.from() == home || e.to() == home)
                .collect(Collectors.toSet());
        Set<LnetFlow.Edge> channel = touching.stream().filter(e -> focusChannel >= 0 && (e.mask() & 1 << focusChannel) != 0)
                .collect(Collectors.toSet());
        return channel.isEmpty() ? touching : channel;
    }

    private boolean isLit(LnetFlow.Group from, LnetFlow.Group to) {
        return lit == null || lit.stream().anyMatch(e -> e.from() == from && e.to() == to);
    }

    /**
     * Each trunk gets its own colour and its own upright lane between the columns, so two lines never run on top of
     * each other: right out of the box, up or down its lane, right into each target.
     */
    private void arrows(GuiGraphics g, List<List<LnetFlow.Group>> byColumn, java.util.Map<LnetFlow.Group, int[]> at, int boxW) {
        Map<String, Trunk> byLook = new LinkedHashMap<>();

        // In the order the boxes are on screen, so the ports and lanes follow it.
        for (var column : byColumn)
            for (var from : column)
                for (var edge : flow.edges())
                    if (edge.from() == from)
                        byLook.computeIfAbsent(System.identityHashCode(from) + " " + edge.items().stream().map(s -> s.getItem().toString()).toList() + edge.channels(),
                                k -> new Trunk(from, edge.items(), edge.channels(), new ArrayList<>())).to.add(edge.to());

        List<Trunk> trunks = new ArrayList<>(byLook.values());
        Map<LnetFlow.Group, List<Trunk>> in = new HashMap<>(), out = new HashMap<>();
        Map<Integer, Integer> lanes = new HashMap<>();

        for (Trunk trunk : trunks) {
            out.computeIfAbsent(trunk.from, k -> new ArrayList<>()).add(trunk);
            trunk.to.forEach(to -> in.computeIfAbsent(to, k -> new ArrayList<>()).add(trunk));
        }

        int[] lane = new int[trunks.size()];

        for (int i = 0; i < trunks.size(); i++)
            lane[i] = lanes.merge(trunks.get(i).from.column, 1, Integer::sum) - 1;

        // Faded arrows first, so the bright ones lie on top.
        for (boolean bright : new boolean[] { false, true })
            for (int i = 0; i < trunks.size(); i++)
                trunk(g, trunks.get(i), bright ? COLOURS[i % COLOURS.length] : COLOURS[i % COLOURS.length] & 0x00FFFFFF | 0x30000000,
                        lane[i], bright, out, in, at, boxW);
    }

    /** The parts of one trunk that are bright, or that are faded. */
    private void trunk(GuiGraphics g, Trunk trunk, int colour, int lane, boolean bright, Map<LnetFlow.Group, List<Trunk>> out,
            Map<LnetFlow.Group, List<Trunk>> in, Map<LnetFlow.Group, int[]> at, int boxW) {
        int[] from = at.get(trunk.from);
        var siblings = out.get(trunk.from);
        int y1 = from[1] + BOX_H * (siblings.indexOf(trunk) + 1) / (siblings.size() + 1);
        int x1 = from[0] + boxW;

        for (LnetFlow.Group to : trunk.to) {
            if (isLit(trunk.from, to) != bright)
                continue;

            int[] end = at.get(to);
            var feeding = in.get(to);
            int y2 = end[1] + BOX_H * (feeding.indexOf(trunk) + 1) / (feeding.size() + 1);
            int x2 = end[0];
            // A loop back to an earlier column just turns close to where it starts.
            int mid = x2 > x1 ? Math.max(x1 + 4, x2 - 9 - (lane % 5) * 6) : x1 + 4 + (lane % 5) * 6;

            g.hLine(x1, mid, y1, colour);
            g.vLine(mid, Math.min(y1, y2), Math.max(y1, y2), colour);
            g.hLine(Math.min(mid, x2), Math.max(mid, x2) - 1, y2, colour);

            for (int n = 0; n < 4; n++)
                g.vLine(x2 - 1 - n, y2 - n - 1, y2 + n + 1, colour);
        }

        // Only a bright arrow says what it carries.
        if (!bright || trunk.to.stream().noneMatch(to -> isLit(trunk.from, to)))
            return;

        int x = x1 + 3;

        for (ItemStack item : trunk.items) {
            g.pose().pushPose();
            g.pose().translate(x, y1 - 12, 0);
            g.pose().scale(0.7F, 0.7F, 1);
            g.renderItem(item, 0, 0);
            g.pose().popPose();
            x += 12;
        }

        // Beside the items, cut off before the next column.
        int room = x1 + (w - 24) / flow.columns() - boxW - x;

        if (!trunk.channels.isEmpty() && room > 8) {
            g.pose().pushPose();
            g.pose().translate(x + 1, y1 - 8, 200);
            g.pose().scale(0.75F, 0.75F, 1);
            g.drawString(font, font.plainSubstrByWidth(trunk.channels, (int) (room / 0.75F)), 0, 0, colour, true);
            g.pose().popPose();
        }
    }

    /** The nodes of the open box, each a button into the mod's own screen. */
    private void drawer(GuiGraphics g, LnetFlow.Group group, int mouseX, int mouseY) {
        int y = top + h - 60;
        g.fill(left + 4, y, left + w - 4, y + 1, 0x60FFFFFF);
        g.drawString(font, Component.translatable("foxstweaks.lnet.open", group.title()), left + 8, y + 6, theme.text, false);

        Component show = Component.translatable("foxstweaks.lnet.highlight");
        int showX = left + w - 12 - font.width(show);
        g.drawString(font, show, showX, y + 6, 0xFF6FC3FF, false);
        hits.add(new Hit(showX, y + 4, font.width(show), 12, () -> {
            group.members.forEach(n -> PacketDistributor.sendToServer(new LnetNetwork.Highlight(n.id())));
            LnetClient.request(Optional.of(view.network()), Optional.empty());
        }, null));

        Component tip = Component.translatable("foxstweaks.lnet.rename_tip");
        g.drawString(font, tip, showX - 10 - font.width(tip), y + 6, theme.muted, false);

        int x = left + 8, rowY = y + 19;

        for (LnetView.Node node : group.members) {
            String text = (LnetFlow.named(node).isEmpty() ? "" : LnetFlow.named(node) + " ") + distance(node);
            int chip = 24 + font.width(text);

            if (x + chip > left + w - 8) {
                x = left + 8;
                rowY += 19;
            }

            if (rowY > top + h - 20)
                break;

            boolean hovered = mouseX >= x && mouseX < x + chip && mouseY >= rowY && mouseY < rowY + 18;
            g.fill(x, rowY, x + chip, rowY + 18, hovered ? 0xFF4A6A8A : 0xFF2A2A32);
            g.renderItem(group.icon(), x + 1, rowY + 1);

            if (hovered)
                setTooltipForNextRenderPass(where(group.members.size() > 1 && LnetFlow.named(node).isEmpty()
                        ? LnetFlow.blockName(node.block()) : group.title(), List.of(node)));

            g.drawString(font, text, x + 19, rowY + 5, 0xFFFFFFFF, false);
            int chipX = x, chipY = rowY;
            hits.add(new Hit(x, rowY, chip, 18, () -> PacketDistributor.sendToServer(new LnetNetwork.Open(node.id(), firstChannel(node))),
                    () -> startRename(node, chipX, chipY)));
            x += chip + 2;
        }
    }

    private void startRename(LnetView.Node node, int x, int y) {
        stopRename();
        renaming = node.id();
        rename = new KitEditBox(() -> theme, font, Math.min(x, left + w - 128), y + 1, 120, 16,
                Component.translatable("foxstweaks.lnet.rename"));
        rename.setMaxLength(32);
        rename.setValue(node.nick());
        addRenderableWidget(rename);
        setFocused(rename);
    }

    private void stopRename() {
        if (rename != null)
            removeWidget(rename);

        rename = null;
        renaming = null;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Enter saves, Escape leaves the name as it was.
        if (rename != null && (keyCode == 257 || keyCode == 335 || keyCode == 256)) {
            if (keyCode != 256) {
                PacketDistributor.sendToServer(new LnetNetwork.Rename(renaming, rename.getValue()));
                LnetClient.request(Optional.of(view.network()), Optional.empty());
            }

            stopRename();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private String distance(LnetView.Node node) {
        var player = minecraft.player;
        return here(node)
                ? (int) Math.sqrt(node.pos().distToCenterSqr(player.position())) + "m" : "far";
    }

    private static int firstChannel(LnetView.Node node) {
        for (int i = 0; i < LnetView.CHANNELS; i++)
            if (node.channels().get(i).enabled())
                return i;

        return 0;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (rename != null && !rename.isMouseOver(mouseX, mouseY))
            stopRename();

        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        for (Hit hit : hits)
            if (hit.has(mouseX, mouseY)) {
                Runnable action = button == 1 ? hit.rename : hit.action;

                if (action != null)
                    action.run();

                return true;
            }

        selected = null;
        focus = null;
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - (int) (scrollY * 30), 0, Math.max(0, content));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- hooks for client/dev/LnetCheck ----

    /** What each box says under its title. */
    public List<String> devPlaces() {
        return flow == null ? List.of() : flow.groups().stream().map(this::place).toList();
    }

    public KitDisplayMenu devDisplay() {
        return display;
    }

    public LnetView devView() {
        return view;
    }

    /** Box titles and arrows as text, e.g. "Chest>8x Furnace". */
    public List<String> devArrows() {
        return flow == null ? List.of()
                : flow.edges().stream().map(e -> e.from().title() + ">" + e.to().title()).toList();
    }

    public List<String> devLit() {
        return lit == null ? List.of() : lit.stream().map(e -> e.from().title() + ">" + e.to().title()).sorted().toList();
    }

    public void devOpen(String title) {
        flow.groups().stream().filter(group -> group.title().equals(title)).findFirst()
                .ifPresent(group -> selected = group.members.getFirst().id());
    }
}
