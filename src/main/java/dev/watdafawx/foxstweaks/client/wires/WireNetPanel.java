package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.LinkState;
import dev.watdafawx.foxstweaks.wires.Linked;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireNetwork.Networks;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSegmentedControl;
import io.github.watdafawx.foxui.KitSwitch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** The side panel of {@link WiresScreen} while it shows the network itself: its name and colour, who may edit it, and its links. */
final class WireNetPanel {
    enum Tab {
        NETWORK, PEOPLE, LINKS
    }

    private static final int ROW = 20, MENU_W = 156, MENU_H = 18;

    /** @param color a strip on the left, or 0; {@code buttons} from right to left */
    private record Line(int color, Component name, Component small, boolean bad, List<LineButton> buttons) {
    }

    private record LineButton(String key, @Nullable UUID boxesOf, Consumer<KitButton> action) {
    }

    /** A button with something in front of its left-aligned label: the colour of a network or the icon of a box. */
    static final class MarkedButton extends KitButton {
        private final int color;
        private final ItemStack icon;

        MarkedButton(Supplier<GuiKitTheme> theme, int x, int y, int w, int h, Component label, int color, ItemStack icon, OnPress press) {
            super(theme, x, y, w, h, label, press);
            this.color = color;
            this.icon = icon;
        }

        @Override
        protected void renderLabel(GuiGraphics g, int text, int yOff) {
            var top = getY() + yOff;

            if (icon.isEmpty()) {
                g.fill(getX() + 5, top + height / 2 - 4, getX() + 13, top + height / 2 + 4, 0xFF000000);
                g.fill(getX() + 6, top + height / 2 - 3, getX() + 12, top + height / 2 + 3, color);
            } else {
                g.renderItem(icon, getX() + 2, top + height / 2 - 8);
            }

            GuiKitTheme.drawClippedText(g, Minecraft.getInstance().font, getMessage(), getX() + (icon.isEmpty() ? 17 : 21), getX() + width - 3,
                    top + (height - 7) / 2, text, false);
        }
    }

    private final WiresScreen screen;
    private Tab tab = Tab.NETWORK;
    private int scroll;
    /** Delete was pressed once. */
    private boolean sure;
    private int x, w, listY, listH, warnY, ownerY;
    /** How high a row of the list is: links have their buttons below their name. */
    private int lineH = 26;
    private List<Line> lines = List.of();
    private @Nullable KitScrollbar bar;
    private final Map<UUID, KitButton> boxButtons = new HashMap<>();
    /** Boxes that came in and wait for their link to be on screen. */
    private @Nullable UUID boxesOf;
    private Map<Integer, Linked> boxes = Map.of();
    private @Nullable KitPopover popover;
    private List<KitButton> levels = List.of();

    WireNetPanel(WiresScreen screen) {
        this.screen = screen;
    }

    void open(Tab value) {
        tab = value;
        scroll = 0;
        sure = false;
    }

    /** Takes back a "delete" that was not confirmed. */
    void calm() {
        sure = false;
    }

    List<KitButton> devLevels() {
        return levels;
    }

    /** What the panel depends on besides the snapshot. */
    Object state() {
        return List.of(tab, scroll, sure);
    }

    private WireSnapshot.Info info() {
        return screen.data().info();
    }

    private Font font() {
        return Minecraft.getInstance().font;
    }

    private void go(Tab value) {
        open(value);
        screen.clearNote();
        screen.rebuild();
    }

    private void manage(WireManage.Op op, String text, @Nullable UUID other, boolean on) {
        screen.manage(op, text, other, on);
    }

    // ---- layout

    void build(int left, int top, int bottom, int wide) {
        x = left;
        w = wide;
        listH = warnY = ownerY = 0;
        lineH = tab == Tab.LINKS ? 42 : 26;
        lines = List.of();
        bar = null;
        boxButtons.clear();
        var tabs = java.util.Arrays.stream(Tab.values()).<Component>map(t -> WireLook.text("tab." + WireLook.lower(t))).toList();
        screen.side(new KitSegmentedControl(screen::theme, x, top, w, 16, tabs, tab.ordinal(), i -> go(Tab.values()[i])), null);
        var y = top + 20;

        switch (tab) {
            case NETWORK -> network(y, bottom);
            case PEOPLE -> people(y, bottom);
            case LINKS -> links(y, bottom);
        }
    }

    private void network(int y, int bottom) {
        var info = info();
        screen.field("network_name", x, y, w, info.name(), WireNet.NAME_LENGTH, name -> manage(WireManage.Op.RENAME, name, null, false));
        y += 19;
        screen.label(x, y, WireLook.text("color"), false);
        y += 10;

        for (var color : DyeColor.values()) {
            var icon = WireLook.dye(color);
            var name = Component.translatable("color.minecraft." + color.getName());
            var key = new KitButton(screen::theme, x + color.ordinal() % 8 * 19, y + color.ordinal() / 8 * 19, 18, 18, name,
                    b -> manage(WireManage.Op.COLOR, color.getName(), null, false)) {
                @Override
                protected void renderLabel(GuiGraphics g, int text, int yOff) {
                    g.renderItem(icon, getX() + 1, getY() + yOff);
                }
            };
            key.setSelected(color == info.color());
            screen.side(key, null).setTooltip(Tooltip.create(name));
        }

        y += 41;
        screen.label(x, y, WireLook.text("level.title", info.tier().title()), true);
        y += 10;
        levels = screen.levels().row(x, y, w, 20, 3, info.tier(), Kind.moving(), ServerConfig.WIRES_NETWORK_UPGRADE_COST.get(), WireLook.text("level.network.tip"),
                info.manage() ? null : WireLook.text("owner_only.tip"), tier -> manage(WireManage.Op.UPGRADE, tier.name(), null, false));
        y += 23;
        screen.label(x, y, Component.literal(screen.cut(info.tier().rate(Kind.ITEM).getString(), w)), false);
        ownerY = y + 15;

        // The question takes the place of the list.
        if (!sure)
            screen.troubleArea(ownerY + 11, bottom - 18);

        if (!info.manage() && !info.members().containsKey(screen.me()))
            return;

        // The owner deletes; a guest can only leave.
        var key = info.manage() ? "delete_network" : "leave";
        var text = WireLook.text(sure ? "sure" : key);
        warnY = bottom - 20;
        screen.side(new KitButton(screen::theme, x, bottom - 16, font().width(text) + 14, 16, text, b -> {
            if (!sure) {
                sure = true;
                screen.rebuild();
                return;
            }

            sure = false;

            if (info.manage())
                manage(WireManage.Op.DELETE, "", null, false);
            else
                manage(WireManage.Op.REMOVE_MEMBER, "", screen.me(), false);

            screen.rebuild();
        }), key);

        if (sure) {
            var no = WireLook.text("cancel");
            screen.side(new KitButton(screen::theme, x + font().width(text) + 18, bottom - 16, font().width(no) + 14, 16, no, b -> go(Tab.NETWORK)), null);
        }
    }

    private void people(int y, int bottom) {
        var info = info();
        screen.side(new KitSwitch(screen::theme, x, y + 2, WireLook.text("everyone"), info.everyone(), on -> manage(WireManage.Op.EVERYONE, "", null, on)),
                info.manage() ? "everyone" : "owner_only").active = info.manage();
        y += ROW - 2;

        if (info.teams()) {
            screen.side(new KitSwitch(screen::theme, x, y + 2, WireLook.text("team"), info.team(), on -> manage(WireManage.Op.TEAM, "", null, on)),
                    info.manage() ? "team" : "owner_only").active = info.manage();
            y += ROW - 2;
        }

        y += 2;

        if (info.manage()) {
            screen.side(new KitButton(screen::theme, x, y, w, 16, WireLook.text("invite"), b -> invite((KitButton) b)), "invite");
            y += ROW;
        }

        List<Line> all = new ArrayList<>();
        all.add(new Line(0, Component.literal(info.ownerName()), WireLook.text("role.owner"), false, List.of()));
        info.members().forEach((id, name) -> {
            List<LineButton> buttons = info.manage() ? List.of(new LineButton("remove_member", null, b -> manage(WireManage.Op.REMOVE_MEMBER, "", id, false))) : List.of();
            all.add(new Line(0, Component.literal(name), WireLook.text(online(id) ? "role.member" : "role.offline"), false, buttons));
        });
        list(all, y, bottom);
    }

    private static boolean online(UUID player) {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.getPlayerInfo(player) != null;
    }

    private void invite(KitButton button) {
        var info = info();
        var connection = Minecraft.getInstance().getConnection();
        List<PlayerInfo> friends = connection == null ? List.of() : connection.getOnlinePlayers().stream()
                .filter(p -> !p.getProfile().getId().equals(info.owner()) && !info.members().containsKey(p.getProfile().getId()))
                .sorted(java.util.Comparator.comparing(p -> p.getProfile().getName(), String.CASE_INSENSITIVE_ORDER)).toList();

        if (friends.isEmpty()) {
            screen.notice(WireLook.text("note.nobody"));
            return;
        }

        popover = new KitPopover(screen::theme, MENU_W, 0).maxContentHeight(180).attach(FoxKit.POPOVERS, screen);
        friends.forEach(p -> popover.addMenuItem(Component.literal(p.getProfile().getName()), () -> manage(WireManage.Op.ADD_MEMBER, "", p.getProfile().getId(), false)));
        popover.open(button, KitPopover.Side.LEFT, screen.width, screen.height);
    }

    private void links(int y, int bottom) {
        var info = info();
        screen.side(new KitButton(screen::theme, x, y, w, 16, WireLook.text("link"), b -> choose((KitButton) b)), "link");
        y += ROW + 2;
        List<Line> all = new ArrayList<>();

        for (var link : info.links()) {
            var ok = link.state() == LinkState.OK;
            List<LineButton> buttons = new ArrayList<>(List.of(new LineButton("unlink", null, b -> manage(WireManage.Op.UNLINK, "", link.id(), false))));

            if (ok && link.access())
                buttons.add(new LineButton("boxes", link.id(), b -> browse(link.id())));
            else if (link.access())
                buttons.add(new LineButton("link_again", null, b -> manage(WireManage.Op.LINK, "", link.id(), false)));

            all.add(new Line(link.color().getTextureDiffuseColor(), Component.literal(link.name()),
                    ok ? WireLook.text("linked_by", link.by()) : WireLook.text("link.short." + WireLook.lower(link.state())), !ok, buttons));
        }

        for (var user : info.users())
            all.add(new Line(user.color().getTextureDiffuseColor(), Component.literal(user.name()), WireLook.text("uses_this"), false,
                    List.of(new LineButton("cut", null, b -> manage(WireManage.Op.CUT, "", user.id(), false)))));

        if (all.isEmpty())
            warnY = y;

        list(all, y, bottom);
    }

    /** Which network to link: those the player may edit and that are not linked yet. */
    private void choose(KitButton button) {
        var info = info();
        var free = WiresClient.networks().stream().filter(n -> !n.id().equals(info.id()) && info.links().stream().noneMatch(l -> l.id().equals(n.id()))).toList();

        if (free.isEmpty()) {
            screen.notice(WireLook.text("note.no_other"));
            return;
        }

        popover = menu(screen, free, n -> {
            manage(WireManage.Op.LINK, "", n.id(), true);
            // The next thing anyone does with a link.
            browse(n.id());
        });
        popover.open(button, KitPopover.Side.LEFT, screen.width, screen.height);
    }

    private void browse(UUID network) {
        PacketDistributor.sendToServer(new WireNetwork.Browse(network));
    }

    void boxes(UUID network, Map<Integer, Linked> value) {
        boxesOf = network;
        boxes = value;
    }

    /** Opens the boxes that came in once their link is on screen. */
    void tick() {
        var button = boxesOf == null ? null : boxButtons.get(boxesOf);

        if (button == null || FoxKit.POPOVERS.open(screen) != null || !screen.children().contains(button))
            return;

        var network = boxesOf;
        boxesOf = null;
        var name = info().links().stream().filter(l -> l.id().equals(network)).map(WireSnapshot.LinkInfo::name).findFirst().orElse("");
        popover = new KitPopover(screen::theme, MENU_W, 0).title(WireLook.text("boxes_of", name)).maxContentHeight(200).attach(FoxKit.POPOVERS, screen);
        var y = 0;

        for (var entry : boxes.entrySet()) {
            var box = entry.getValue();
            var here = screen.data().graph().boxes().values().stream()
                    .anyMatch(b -> b.remote().filter(r -> r.network().equals(network) && r.boxes().contains(entry.getKey())).isPresent());
            var item = popover.add(new MarkedButton(screen::theme, 0, 0, MENU_W, 20, title(box), 0, icon(box), b -> {
                // Stays open: often more than one is wanted.
                screen.edit(WireEdit.addLinked(network, entry.getKey()));
                b.active = false;
            }), 0, y);
            item.active = !here;
            item.setTooltip(Tooltip.create(here ? WireLook.text("boxes.here") : WireLook.text("boxes.add", box.count())));
            y += 22;
        }

        if (boxes.isEmpty())
            popover.addMenuItem(WireLook.text("boxes.none"), () -> {
            }).active = false;

        popover.open(button, KitPopover.Side.LEFT, screen.width, screen.height);
    }

    private static Component title(Linked box) {
        var name = !box.name().isEmpty() || box.nodes().isEmpty() ? Component.literal(box.name()) : WireLook.blockName(box.nodes().getFirst().block());
        return box.count() > 1 ? Component.empty().append(name).append(" (" + box.count() + ")") : name;
    }

    private static ItemStack icon(Linked box) {
        var chosen = box.icon().isEmpty() ? null : net.minecraft.resources.ResourceLocation.tryParse(box.icon());
        var icon = chosen == null ? ItemStack.EMPTY : new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(chosen));
        icon = icon.isEmpty() && !box.nodes().isEmpty() ? WireLook.blockIcon(box.nodes().getFirst().block()) : icon;
        return icon.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : icon;
    }

    /** A menu of networks, each with its colour. */
    private static KitPopover menu(WiresScreen screen, List<Networks.Entry> networks, Consumer<Networks.Entry> pick) {
        var popover = new KitPopover(screen::theme, MENU_W, 0).maxContentHeight(200).attach(FoxKit.POPOVERS, screen);
        var y = 0;

        for (var net : networks) {
            var label = net.mine() ? Component.literal(net.name()) : Component.literal(net.name() + " \u00b7 " + net.owner());
            var item = popover.add(new MarkedButton(screen::theme, 0, 0, MENU_W, MENU_H, label, net.color().getTextureDiffuseColor(), ItemStack.EMPTY, b -> {
                popover.close();
                pick.accept(net);
            }), 0, y);
            item.setTooltip(Tooltip.create(net.operator() ? WireLook.text("network.operator", net.name(), net.owner()) : WireLook.text("network.of", net.name(), net.owner())));
            y += MENU_H + 2;
        }

        return popover;
    }

    private void list(List<Line> all, int y, int bottom) {
        lines = all;
        listY = y;
        listH = Math.min(all.size(), (bottom - y) / lineH) * lineH;
        var fit = listH / lineH;
        scroll = Mth.clamp(scroll, 0, all.size() - fit);
        var room = w;

        if (all.size() > fit) {
            room -= KitScrollbar.SMALL_W + 3;
            bar = screen.side(new KitScrollbar(screen::theme, x + w - KitScrollbar.SMALL_W, y, listH, true, v -> {
                scroll = v;
                screen.rebuild();
            }), null);
            bar.setRange(0, all.size() - fit, 1);
            bar.setValue(scroll);
        }

        for (var i = 0; i < fit; i++) {
            var right = x + room - 4;

            for (var button : all.get(scroll + i).buttons) {
                var text = WireLook.text(button.key);
                var wide = font().width(text) + 10;
                right -= wide;
                var made = screen.side(new KitButton(screen::theme, right, listY + i * lineH + (lineH > 26 ? 22 : 4), wide, 16, text, b -> button.action.accept((KitButton) b)), button.key);
                right -= 3;

                if (button.boxesOf != null)
                    boxButtons.put(button.boxesOf, made);
            }
        }
    }

    boolean scroll(double mouseX, double mouseY, double by) {
        return bar != null && mouseX >= x && mouseY >= listY && mouseY < listY + listH && bar.scroll(by);
    }

    // ---- drawing

    void render(GuiGraphics g) {
        var theme = screen.theme();
        var room = w - (bar == null ? 0 : KitScrollbar.SMALL_W + 3);

        for (var i = 0; i < listH / lineH && scroll + i < lines.size(); i++) {
            var line = lines.get(scroll + i);
            var y = listY + i * lineH;
            theme.drawRow(g, x, y, room, lineH - 2, false, false);

            if (line.color != 0)
                g.fill(x + 1, y + 1, x + 4, y + lineH - 3, line.color);

            var wide = room - 12 - (lineH > 26 ? 0 : 1) * line.buttons.stream().mapToInt(b -> font().width(WireLook.text(b.key)) + 13).sum();
            g.drawString(font(), screen.cut(line.name.getString(), wide), x + 8, y + 4, theme.rowText, false);
            g.drawString(font(), screen.cut(line.small.getString(), wide), x + 8, y + 14,
                    GuiKitTheme.ensureContrast(line.bad ? theme.error : theme.muted, theme.rowBg, 4.5), false);
        }

        if (tab == Tab.LINKS && lines.isEmpty())
            wrapped(g, WireLook.text("links.none"), warnY, theme.muted);

        if (tab == Tab.NETWORK) {
            theme.drawDivider(g, x, ownerY - 5, w);
            var graph = screen.data().graph();
            var count = WireLook.text("count", graph.nodes().size(), graph.wires().size()).getString();
            var counted = screen.chart().smallWidth(count, 1);
            g.drawString(font(), screen.cut(WireLook.text("owner", info().ownerName()).getString(), w - counted - 4), x, ownerY, theme.muted, false);
            screen.chart().small(g, count, x + w - counted, ownerY + 1, counted + 1, theme.muted, 1);
        }

        if (tab == Tab.NETWORK && sure) {
            var text = info().manage() ? WireLook.text("sure.delete", screen.data().graph().nodes().size()) : WireLook.text("sure.leave");
            wrapped(g, text, warnY - font().split(text, w).size() * 10, theme.error);
        }
    }

    private void wrapped(GuiGraphics g, Component text, int y, int color) {
        for (var line : font().split(text, w)) {
            g.drawString(font(), line, x, y, color, false);
            y += 10;
        }
    }

    // ---- hooks for client/dev/WiresShot

    @Nullable KitPopover devPopover() {
        return popover;
    }

    Optional<KitButton> devBoxes(UUID network) {
        return Optional.ofNullable(boxButtons.get(network));
    }
}
