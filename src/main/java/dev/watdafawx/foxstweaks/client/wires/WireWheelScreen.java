package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.WireWheel.Action;
import dev.watdafawx.foxstweaks.wires.WireWheel.Target;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The round menu of the Wire Tool: what can be done with the block, the link or the network it was opened for. The server sends what it
 * shows ({@link WireWheel.Menu}) and does what is chosen. Some choices lead to a second ring or a small panel; the middle goes back.
 */
public final class WireWheelScreen extends Screen {
    private static final int HOT = 0xFFFFD45E, HOT_TEXT = 0xFF15171C, WEDGE = 0xF0333843, OFF = 0xE01B1D23, OFF_TEXT = 0xFF767C8A;
    /** From the inner to the outer edge of the ring, and between two wedges. */
    private static final int THICK = 60, GAP = 3;
    /** How many wedges a ring has before it needs a second page. */
    private static final int MOST = 8;

    private enum Page {
        MAIN, FILTER, FASTER, CARRIES, NETWORK, LINES, ME
    }

    /**
     * One wedge of the ring.
     *
     * @param off   why it does nothing now, or null
     * @param color its text, 0 for the usual one
     * @param set   it is what is chosen already
     */
    private record Choice(Component name, Component tip, @Nullable Component off, ItemStack icon, String count, int color, boolean set, Runnable run) {
    }

    private WireWheel.Menu menu;
    private Page page = Page.MAIN;
    private int turn;
    private List<Choice> choices = List.of();
    /** The names, broken into lines that fit their wedges. */
    private List<List<FormattedCharSequence>> labels = List.of();
    private int hot = -1;

    private WireWheelScreen(WireWheel.Menu menu) {
        super(text("title"));
        this.menu = menu;
    }

    static void receive(WireWheel.Menu menu) {
        var mc = Minecraft.getInstance();

        if (mc.screen instanceof WireWheelScreen wheel && wheel.menu.target().equals(menu.target())) {
            wheel.menu = menu;
            wheel.rebuildWidgets();
        } else if (mc.screen == null && mc.player != null) {
            mc.setScreen(new WireWheelScreen(menu));
        }
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires.wheel." + key, args);
    }

    // ---- what there is to choose

    @Override
    protected void init() {
        choices = switch (page) {
            case MAIN -> main();
            case FASTER -> faster();
            case CARRIES -> carries();
            case NETWORK -> networks();
            case LINES -> lines();
            default -> List.of();
        };

        labels = IntStream.range(0, choices.size()).mapToObj(this::label).toList();

        if (page == Page.FILTER)
            filter();
    }

    private void open(Page next) {
        page = next;
        turn = 0;
        rebuildWidgets();
    }

    private void send(Action action, String text) {
        PacketDistributor.sendToServer(new WireWheel.Act(menu.target(), action, text));
    }

    /** Sends it and closes. */
    private Runnable act(Action action, String text) {
        return () -> {
            send(action, text);
            onClose();
        };
    }

    private Choice plain(String key, @Nullable Component off, Runnable run) {
        return new Choice(text(key), text(key + ".tip"), off, ItemStack.EMPTY, "", 0, false, run);
    }

    /** From the top, clockwise. The same place always means the same sort of thing. */
    private List<Choice> main() {
        var about = menu.about().orElse(null);

        if (menu.target() instanceof Target.Floor) {
            var all = new ArrayList<>(List.of(
                    new Choice(text("undo"), menu.undo().<Component>map(what -> text("undo.tip", what)).orElse(text("undo.none")), menu.undo().isEmpty() ? text("undo.none") : null,
                            ItemStack.EMPTY, "", 0, false, act(Action.UNDO, "")),
                    plain("network", null, () -> open(Page.NETWORK)), plain("chart", null, act(Action.CHART, "")), plain("lines", null, () -> open(Page.LINES))));

            if (menu.me().isPresent())
                all.add(plain("me", null, () -> open(Page.ME)));

            return all;
        }

        var filter = plain("filter", about.filters() > 0 ? null : about.links() == 0 ? text("filter.no_links") : text("filter.no_need"), () -> open(Page.FILTER));

        if (menu.target() instanceof Target.Block)
            return List.of(plain("collect", null, act(Action.COLLECT, "")), plain("send", null, act(Action.SEND, "")), filter,
                    plain("remove", about.node() ? null : text("remove.none"), act(Action.REMOVE, "")));

        var speed = about.kind().filter(k -> k == Kind.SOUL).isPresent() ? plain("surges", null, () -> open(Page.FASTER))
                : plain("faster", about.kind().filter(Kind::moves).isPresent() ? null : text("faster.no_need"), () -> open(Page.FASTER));
        var ring = new ArrayList<>(List.of(filter, speed,
                plain("carries", null, () -> open(Page.CARRIES)), plain("reverse", null, act(Action.REVERSE, ""))));

        if (about.links() > 1)
            ring.add(plain("reverse_all", null, act(Action.REVERSE_ALL, "")));

        ring.add(plain("unlink", null, act(Action.REMOVE, "")));
        return ring;
    }

    private List<Choice> faster() {
        var about = menu.about().orElseThrow();
        var kind = about.kind().orElse(Kind.ITEM);
        var all = new ArrayList<Choice>();

        if (kind == Kind.SOUL) {
            var surge = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("industrialforegoingsouls", "soul_surge")));

            for (var n = 1; n <= Wire.MAX_BOOST; n++)
                all.add(new Choice(text(n == 1 ? "boost.name.one" : "boost.name", n), text(n == 1 ? "boost.cost.one" : "boost.cost", n), n == about.boost() ? text("faster.set") : null, surge, Integer.toString(n),
                        WireChart.KIND[kind.ordinal()], n == about.boost(), act(Action.FASTER, Integer.toString(n))));

            return all;
        }

        for (var i = 0; i < Tier.UPGRADES.size(); i++) {
            var tier = Tier.UPGRADES.get(i);
            var stock = menu.stock().size() > i ? menu.stock().get(i) : new WireWheel.Stock(0, false);
            var off = tier == about.tier() ? text("faster.set") : menu.network().compareTo(tier) >= 0 ? text("faster.network", menu.network().title())
                    : stock.count() == 0 && !stock.craftable() ? text("faster.lack", tier.icon().getHoverName()) : null;
            all.add(new Choice(tier.title(), tier.rate(kind), off, tier.icon(), stock.count() < 0 ? "" : stock.count() == 0 && stock.craftable() ? "+" : String.valueOf(stock.count()),
                    WireLook.color(tier), tier == about.tier(), act(Action.FASTER, tier.name())));
        }

        if (about.tier() != Tier.BASIC)
            all.add(new Choice(text("faster.off"), text("faster.off.tip"), null, ItemStack.EMPTY, "", 0, false, act(Action.FASTER, Tier.BASIC.name())));

        return all;
    }

    private List<Choice> carries() {
        var about = menu.about().orElseThrow();
        return about.kinds().stream().map(kind -> new Choice(WireLook.text("kind." + WireLook.lower(kind)), text("carries." + (kind.moves() ? "moves" : kind == Kind.SOUL ? "soul" : "signal")),
                about.kind().filter(kind::equals).isPresent() ? text("carries.set") : null, ItemStack.EMPTY, "", WireChart.KIND[kind.ordinal()],
                about.kind().filter(kind::equals).isPresent(), act(Action.CARRIES, kind.name()))).toList();
    }

    private List<Choice> networks() {
        var all = WiresClient.networks();
        var current = WiresClient.current();

        if (all.isEmpty())
            return List.of(plain("network.none", null, act(Action.CHART, "")));

        var pages = all.size() <= MOST ? 1 : Mth.positiveCeilDiv(all.size(), MOST - 1);
        var each = pages == 1 ? MOST : MOST - 1;
        var ring = new ArrayList<Choice>();

        for (var net : all.subList(turn % pages * each, Math.min(all.size(), (turn % pages + 1) * each)))
            ring.add(new Choice(Component.literal(net.name()), WireLook.text("network.of", net.name(), net.owner()), null, WireLook.dye(net.color()), "", 0,
                    current != null && current.id().equals(net.id()), act(Action.NETWORK, net.id().toString())));

        if (pages > 1)
            ring.add(new Choice(text("more"), text("more.tip"), null, ItemStack.EMPTY, "", 0, false, () -> {
                turn++;
                rebuildWidgets();
            }));

        return ring;
    }

    /** How links look on this side. Stays open: the world behind it shows each choice at once. */
    private List<Choice> lines() {
        var all = new ArrayList<Choice>();

        for (var style : ClientConfig.WireLineStyle.values()) {
            var set = ClientConfig.WIRE_LINE_STYLE.get() == style;
            all.add(new Choice(style.getTranslatedName(), text("lines." + WireLook.lower(style) + ".tip"), set ? text("lines.set") : null, ItemStack.EMPTY, "", 0, set, () -> {
                ClientConfig.WIRE_LINE_STYLE.set(style);
                ClientConfig.WIRE_LINE_STYLE.save();
                rebuildWidgets();
            }));
        }

        toggle(all, "cargo", ClientConfig.WIRE_LINE_CARGO);
        toggle(all, "motion", ClientConfig.WIRE_LINE_MOTION);
        toggle(all, "snap", ClientConfig.WIRE_LINE_SNAP);
        toggle(all, "chain", ClientConfig.WIRE_LINE_CHAIN);
        toggle(all, "pulse", ClientConfig.WIRE_LINE_PULSE);
        return all;
    }

    private void toggle(List<Choice> into, String key, ModConfigSpec.BooleanValue value) {
        into.add(new Choice(text("lines." + key), text(value.get() ? "lines.on" : "lines.off", text("lines." + key + ".tip")), null, ItemStack.EMPTY, "", 0, value.get(), () -> {
            value.set(!value.get());
            value.save();
            rebuildWidgets();
        }));
    }

    // ---- the filter: the player's inventory, not a ring

    private static final int PANEL_W = 9 * WireSlots.CELL + 16, PANEL_H = 4 * WireSlots.CELL + 62;

    private int panelX() {
        return (width - PANEL_W) / 2;
    }

    private int panelY() {
        return (height - PANEL_H) / 2;
    }

    private void filter() {
        var about = menu.about().orElseThrow();
        Supplier<GuiKitTheme> theme = FoxKit.PREFS::loadTheme;
        // Stands for all the links it is about; only its kind and its list are looked at.
        var shown = new Wire(0, 0, 0, about.kind().orElse(Kind.ITEM), about.filter(), about.deny(), 0, 0, dev.watdafawx.foxstweaks.wires.Split.PRIORITY, true, java.util.Optional.empty(),
                java.util.Optional.empty());
        var slots = new WireSlots.Inventory(theme, () -> shown, list -> {
            var changed = new HashSet<>(list);
            changed.addAll(about.filter());
            changed.removeIf(entry -> list.contains(entry) && about.filter().contains(entry));
            changed.forEach(entry -> send(Action.FILTER, entry));
        });
        slots.setPosition(panelX() + 8, panelY() + 36);
        addRenderableWidget(slots);
        var y = panelY() + PANEL_H - 22;
        var all = addRenderableWidget(new KitButton(theme, panelX() + 8, y, PANEL_W - 70, 16, text("filter.all"), b -> send(Action.FILTER, "")));
        all.active = !about.filter().isEmpty();
        addRenderableWidget(new KitButton(theme, panelX() + PANEL_W - 58, y, 50, 16, text("done"), b -> onClose()));
    }

    // ---- the ring

    /** As large as its wedges need, and as the texts above and below leave room for. */
    private int outer() {
        return Math.min(choices.size() <= 4 ? 90 : choices.size() <= 6 ? 98 : 106, height / 2 - 34);
    }

    private int inner() {
        return outer() - THICK;
    }

    private int centreX() {
        return width / 2;
    }

    private int centreY() {
        return height / 2;
    }

    /** Where the middle of a wedge points, in radians. The first one is at the top. */
    private double angle(int i) {
        return Math.PI * 2 * i / Math.max(1, choices.size()) - Math.PI / 2;
    }

    private int[] at(int i) {
        var middle = (inner() + outer()) / 2.0 + 1;
        return new int[] { centreX() + (int) Math.round(Math.cos(angle(i)) * middle), centreY() + (int) Math.round(Math.sin(angle(i)) * middle) };
    }

    /** By direction, so a wedge need not be hit exactly. */
    private int choiceAt(double mouseX, double mouseY) {
        double dx = mouseX - centreX(), dy = mouseY - centreY(), far = Math.hypot(dx, dy);

        if (choices.isEmpty() || far < inner() || far > outer() + 14)
            return -1;

        return Math.floorMod((int) Math.round((Math.atan2(dy, dx) + Math.PI / 2) / (Math.PI * 2) * choices.size()), choices.size());
    }

    /** Whether a box of that size around the middle of a wedge stays inside it. */
    private boolean fits(int i, double boxWidth, double boxHeight) {
        var half = Math.PI / choices.size();

        for (var corner = 0; corner < 4; corner++) {
            var dx = at(i)[0] - centreX() + (corner % 2 == 0 ? -1 : 1) * boxWidth / 2;
            var dy = at(i)[1] - centreY() + (corner < 2 ? -1 : 1) * boxHeight / 2;
            var far = Math.hypot(dx, dy);

            if (far < inner() + 2 || far > outer() - 2)
                return false;

            var off = Math.abs(Math.IEEEremainder(Math.atan2(dy, dx) - angle(i), Math.PI * 2));

            // How far it is from the edge between two wedges, as a length.
            if (choices.size() > 1 && off < Math.PI / 2 + half && far * Math.sin(half - off) < GAP / 2.0 + 1)
                return false;
        }

        return true;
    }

    private static int labelHeight(boolean icon, int rows) {
        return rows * 10 - 2 + (icon ? 17 : 0);
    }

    /** The name in as few lines as fit, else cut short. */
    private List<FormattedCharSequence> label(int i) {
        var choice = choices.get(i);
        var icon = !choice.icon().isEmpty();

        for (var rows = 1; rows <= (icon ? 2 : 3); rows++)
            for (var room = 96; room >= 24; room -= 4) {
                var lines = font.split(choice.name(), room);

                // A word that is too long is broken in the middle by the game: only when nothing else is left.
                if (lines.size() <= rows && words(choice.name(), room) && fits(i, lines.stream().mapToInt(font::width).max().orElse(0), labelHeight(icon, rows)))
                    return lines;
            }

        for (var room = 96; room > 12; room -= 2)
            if (fits(i, Math.min(room, font.width(choice.name())), labelHeight(icon, 1)))
                return List.of(cut(choice.name(), room).getVisualOrderText());

        return List.of(cut(choice.name(), 24).getVisualOrderText());
    }

    private boolean words(Component text, int room) {
        return Arrays.stream(text.getString().split(" ")).allMatch(word -> font.width(word) <= room);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The world stays in sight: the menu is about something in it.
        g.fill(0, 0, width, height, 0x30000000);

        if (page == Page.FILTER)
            FoxKit.PREFS.loadTheme().drawOverlayBox(g, panelX(), panelY(), PANEL_W, PANEL_H);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        var theme = FoxKit.PREFS.loadTheme();

        if (page == Page.FILTER) {
            var about = menu.about().orElseThrow();
            var list = about.filter().isEmpty() ? text("filter.empty")
                    : text(about.deny() ? "filter.but" : "filter.only", WireLook.joined(about.kind().orElse(Kind.ITEM), about.filter(), 4));
            g.drawString(font, cut(about.title(), PANEL_W - 16), panelX() + 8, panelY() + 8, theme.overlayAccent, false);
            g.drawString(font, cut(list, PANEL_W - 16), panelX() + 8, panelY() + 21, theme.overlayText, false);
            return;
        }

        if (page == Page.ME) {
            box(g, theme, height / 2 - 30, List.of(text("me"), menu.me().orElse(Component.empty()), text("me.how")));
            return;
        }

        hot = choiceAt(mouseX, mouseY);
        g.flush();

        for (var i = 0; i < choices.size(); i++) {
            var choice = choices.get(i);
            var lit = i == hot && choice.off() == null;
            wedge(g, i, inner(), outer(), lit ? HOT : choice.off() != null && !choice.set() ? OFF : WEDGE);

            if (choice.set())
                wedge(g, i, outer() - 4, outer(), lit ? HOT_TEXT : HOT);
        }

        for (var i = 0; i < choices.size(); i++)
            draw(g, choices.get(i), labels.get(i), at(i), i == hot && choices.get(i).off() == null);

        if (page != Page.MAIN) {
            var over = Math.hypot(mouseX - centreX(), mouseY - centreY()) < inner();
            g.drawCenteredString(font, text("back"), centreX(), centreY() - 4, over ? HOT : 0xFFB9BECB);
        }

        // Above the ring what it is about, below it what the one under the mouse does.
        var about = menu.about().orElse(null);
        var current = WiresClient.current();
        var head = about != null ? List.of(about.title(), about.detail()) : List.<Component>of(current == null ? text("no_network") : Component.literal(current.name()));
        var lines = head.size() * 10 + 8;
        box(g, theme, Math.max(2, centreY() - outer() - 5 - lines), head);

        if (hot >= 0) {
            var choice = choices.get(hot);
            box(g, theme, centreY() + outer() + 5, List.of(choice.off() != null ? choice.off() : choice.tip()));
        }
    }

    private void draw(GuiGraphics g, Choice choice, List<FormattedCharSequence> label, int[] at, boolean lit) {
        var color = choice.off() != null && !choice.set() ? OFF_TEXT : lit ? HOT_TEXT : choice.color() != 0 ? choice.color() : 0xFFFFFFFF;
        var icon = !choice.icon().isEmpty();
        var y = at[1] - labelHeight(icon, label.size()) / 2;

        if (icon) {
            g.renderItem(choice.icon(), at[0] - 8, y);
            g.renderItemDecorations(font, choice.icon(), at[0] - 8, y, choice.count());
            y += 18;
        }

        for (var line : label) {
            g.drawString(font, line, at[0] - font.width(line) / 2, y, color, false);
            y += 10;
        }
    }

    private Component cut(Component text, int room) {
        return font.width(text) <= room ? text : Component.literal(font.plainSubstrByWidth(text.getString(), room - 6) + "\u2026");
    }

    private void box(GuiGraphics g, GuiKitTheme theme, int y, List<Component> texts) {
        var most = Math.min(width - 20, 300);
        var lines = new ArrayList<FormattedCharSequence>();
        var firsts = new HashSet<Integer>();

        for (var text : texts) {
            if (lines.isEmpty())
                firsts.add(0);

            lines.addAll(font.split(text, most - 12));
        }

        var w = lines.stream().mapToInt(font::width).max().orElse(0) + 12;
        var x = (width - w) / 2;
        theme.drawOverlayBox(g, x, y, w, lines.size() * 10 + 8);

        for (var i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), (width - font.width(lines.get(i))) / 2, y + 5 + i * 10, firsts.contains(i) && texts.size() > 1 ? theme.overlayAccent : theme.overlayText, false);
    }

    /** A piece of the ring. The gap to the next one is as wide outside as inside. Its rim fades over a screen pixel, or it would look jagged. */
    private void wedge(GuiGraphics g, int i, float inner, float outer, int color) {
        var fade = 1 / (float) minecraft.getWindow().getGuiScale();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var clear = color & 0xFFFFFF;
        band(g, i, inner, outer, color, color);
        band(g, i, outer, outer + fade, color, clear);
        band(g, i, inner - fade, inner, clear, color);

        if (choices.size() > 1)
            for (var side : new int[] { -1, 1 }) {
                var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
                point(g, buffer, i, inner, side, 0, color);
                point(g, buffer, i, inner, side, fade, clear);
                point(g, buffer, i, outer, side, 0, color);
                point(g, buffer, i, outer, side, fade, clear);
                BufferUploader.drawWithShader(buffer.buildOrThrow());
            }

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private void band(GuiGraphics g, int i, float inner, float outer, int in, int out) {
        var steps = Math.max(8, 96 / choices.size());
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);

        for (var step = 0; step <= steps; step++) {
            var t = step * 2F / steps - 1;
            point(g, buffer, i, inner, t, 0, in);
            point(g, buffer, i, outer, t, 0, out);
        }

        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    /**
     * @param across from -1, where the wedge begins, to 1, where it ends
     * @param beyond so far out of it, sideways
     */
    private void point(GuiGraphics g, VertexConsumer buffer, int i, float radius, float across, float beyond, int color) {
        var gap = choices.size() > 1 ? GAP / 2.0 - beyond : 0;
        var angle = angle(i) + across * (Math.PI / choices.size() - Math.asin(Math.min(1, gap / radius)));
        buffer.addVertex(g.pose().last().pose(), (float) (centreX() + Math.cos(angle) * radius), (float) (centreY() + Math.sin(angle) * radius), 0).setColor(color);
    }

    // ---- input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (page == Page.FILTER) {
            if (super.mouseClicked(mouseX, mouseY, button))
                return true;

            if (mouseX < panelX() || mouseY < panelY() || mouseX > panelX() + PANEL_W || mouseY > panelY() + PANEL_H)
                onClose();

            return true;
        }

        var choice = choiceAt(mouseX, mouseY);

        if (choice >= 0)
            choose(choice);
        else if (page != Page.MAIN && page != Page.ME && Math.hypot(mouseX - centreX(), mouseY - centreY()) < inner())
            open(Page.MAIN);
        else
            onClose();

        return true;
    }

    private void choose(int index) {
        var choice = choices.get(index);

        if (choice.off() == null)
            choice.run().run();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + choices.size()) {
            choose(key - GLFW.GLFW_KEY_1);
            return true;
        }

        if (page != Page.MAIN && key == GLFW.GLFW_KEY_BACKSPACE) {
            open(Page.MAIN);
            return true;
        }

        if (minecraft.options.keyInventory.matches(key, scanCode)) {
            onClose();
            return true;
        }

        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- for the checks

    /** Where a button is, by the end of its text key, in GUI pixels. Null when it is not there or does nothing. */
    public int @Nullable [] devAt(String name) {
        for (var i = 0; i < choices.size(); i++)
            if (choices.get(i).off() == null && choices.get(i).name().getString().equals(name))
                return at(i);

        return null;
    }

    /** Where the filter panel shows that inventory slot, or null while it is not open. */
    public int @Nullable [] devSlot(int slot) {
        var index = Math.floorMod(slot - 9, 36);
        return page != Page.FILTER ? null
                : new int[] { panelX() + 8 + index % 9 * WireSlots.CELL + WireSlots.CELL / 2, panelY() + 36 + index / 9 * WireSlots.CELL + WireSlots.CELL / 2 };
    }

    /** What does not fit: labels that had to be cut, and texts off the screen. */
    public List<String> devWrong() {
        var wrong = new ArrayList<String>();

        for (var i = 0; i < choices.size(); i++) {
            var lines = labels.get(i);

            if (!fits(i, lines.stream().mapToInt(font::width).max().orElse(0), labelHeight(!choices.get(i).icon().isEmpty(), lines.size())) || lines.size() == 1 && font.width(lines.getFirst()) < font.width(choices.get(i).name()))
                wrong.add(choices.get(i).name().getString());
        }

        return wrong;
    }

    public WireWheel.Menu devMenu() {
        return menu;
    }

    public List<String> devNames() {
        return choices.stream().map(c -> c.name().getString()).toList();
    }
}
