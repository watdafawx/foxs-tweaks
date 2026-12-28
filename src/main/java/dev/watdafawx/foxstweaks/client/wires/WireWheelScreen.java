package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.WireWheel.Action;
import dev.watdafawx.foxstweaks.wires.WireWheel.Target;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The round menu of the Wire Tool: what can be done with the block, the link or the network it was opened for. The server sends what it
 * shows ({@link WireWheel.Menu}) and does what is chosen. Some choices lead to a second ring or a small panel; the middle goes back.
 */
public final class WireWheelScreen extends Screen {
    private static final int HOT = 0xFFFFD45E, HOT_TEXT = 0xFF15171C, BUTTON = 0xFF3A3E48, OFF = 0xFF24272E, GROUND = 0xD20E1013;
    /** How many buttons a ring holds before it needs a second page. */
    private static final int MOST = 8;

    private enum Page {
        MAIN, FILTER, FASTER, CARRIES, NETWORK, ME
    }

    /**
     * One button of a ring.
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
            default -> List.of();
        };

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
                    plain("network", null, () -> open(Page.NETWORK)), plain("chart", null, act(Action.CHART, ""))));

            if (menu.me().isPresent())
                all.add(plain("me", null, () -> open(Page.ME)));

            return all;
        }

        var filter = plain("filter", about.filters() > 0 ? null : about.links() == 0 ? text("filter.no_links") : text("filter.no_need"), () -> open(Page.FILTER));

        if (menu.target() instanceof Target.Block)
            return List.of(plain("collect", null, act(Action.COLLECT, "")), plain("send", null, act(Action.SEND, "")), filter,
                    plain("remove", about.node() ? null : text("remove.none"), act(Action.REMOVE, "")));

        return List.of(filter, plain("faster", about.kind().filter(Kind::moves).isPresent() ? null : text("faster.no_need"), () -> open(Page.FASTER)),
                plain("carries", null, () -> open(Page.CARRIES)), plain("unlink", null, act(Action.REMOVE, "")));
    }

    private List<Choice> faster() {
        var about = menu.about().orElseThrow();
        var kind = about.kind().orElse(Kind.ITEM);
        var all = new ArrayList<Choice>();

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
        return about.kinds().stream().map(kind -> new Choice(WireLook.text("kind." + WireLook.lower(kind)), text("carries." + (kind.moves() ? "moves" : "signal")),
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

    private int radius() {
        return choices.size() <= 4 ? 58 : 58 + (choices.size() - 4) * 7;
    }

    private int button() {
        return choices.size() <= 6 ? 25 : 23;
    }

    private int centreX() {
        return width / 2;
    }

    private int centreY() {
        return height / 2;
    }

    private int[] at(int i) {
        var angle = Math.PI * 2 * i / Math.max(1, choices.size()) - Math.PI / 2;
        return new int[] { centreX() + (int) Math.round(Math.cos(angle) * radius()), centreY() + (int) Math.round(Math.sin(angle) * radius()) };
    }

    private int inner() {
        return radius() - button() - 5;
    }

    /** By direction, so the button need not be hit exactly. */
    private int choiceAt(double mouseX, double mouseY) {
        double dx = mouseX - centreX(), dy = mouseY - centreY(), far = Math.hypot(dx, dy);

        if (choices.isEmpty() || far < inner() || far > radius() + button() + 14)
            return -1;

        return Math.floorMod((int) Math.round((Math.atan2(dy, dx) + Math.PI / 2) / (Math.PI * 2) * choices.size()), choices.size());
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
        disc(g, centreX(), centreY(), inner(), radius() + button() + 5, GROUND);

        for (var i = 0; i < choices.size(); i++)
            if (choices.get(i).set())
                disc(g, at(i)[0], at(i)[1], 0, button() + 2, HOT);

        for (var i = 0; i < choices.size(); i++)
            disc(g, at(i)[0], at(i)[1], 0, button(), choices.get(i).off() != null ? OFF : i == hot ? HOT : BUTTON);

        for (var i = 0; i < choices.size(); i++)
            draw(g, choices.get(i), at(i), i == hot);

        if (page != Page.MAIN) {
            var over = Math.hypot(mouseX - centreX(), mouseY - centreY()) < inner();
            g.drawCenteredString(font, text("back"), centreX(), centreY() - 4, over ? HOT : 0xFFB9BECB);
        }

        // Above the ring what it is about, below it what the one under the mouse does.
        var about = menu.about().orElse(null);
        var current = WiresClient.current();
        var head = about != null ? List.of(about.title(), about.detail()) : List.<Component>of(current == null ? text("no_network") : Component.literal(current.name())
                .withStyle(s -> s.withColor(current.color().getTextColor())));
        var lines = head.size() * 10 + 8;
        box(g, theme, Math.max(2, centreY() - radius() - button() - 12 - lines), head);

        if (hot >= 0) {
            var choice = choices.get(hot);
            box(g, theme, Math.min(height - 34, centreY() + radius() + button() + 11), List.of(choice.off() != null ? choice.off() : choice.tip()));
        }
    }

    private void draw(GuiGraphics g, Choice choice, int[] at, boolean over) {
        var color = choice.off() != null ? 0xFF767C8A : over ? HOT_TEXT : choice.color() != 0 ? choice.color() : 0xFFFFFFFF;
        var icon = !choice.icon().isEmpty();

        if (icon) {
            g.renderItem(choice.icon(), at[0] - 8, at[1] - 15);
            g.renderItemDecorations(font, choice.icon(), at[0] - 8, at[1] - 15, choice.count());
        }

        var room = button() * 2 - 6;
        var words = font.split(choice.name(), room);
        var rows = Math.min(icon ? 1 : 2, words.size());
        var y = icon ? at[1] + 5 : at[1] - rows * 5 + 1;

        for (var i = 0; i < rows; i++)
            g.drawString(font, words.get(i), at[0] - font.width(words.get(i)) / 2, y + i * 10, color, false);
    }

    private Component cut(Component text, int room) {
        return font.width(text) <= room ? text : Component.literal(font.plainSubstrByWidth(text.getString(), room - 6) + "\u2026");
    }

    private void box(GuiGraphics g, GuiKitTheme theme, int y, List<Component> texts) {
        var most = Math.min(width - 20, 300);
        var lines = new ArrayList<net.minecraft.util.FormattedCharSequence>();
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

    /** A ring, or a disc from 0. Its rim fades over one pixel, or it would look jagged. */
    private static void disc(GuiGraphics g, int x, int y, float inner, float outer, int color) {
        band(g, x, y, inner, outer - 0.5F, color, color);
        band(g, x, y, outer - 0.5F, outer + 0.5F, color, color & 0xFFFFFF);

        if (inner > 0)
            band(g, x, y, inner - 1, inner, color & 0xFFFFFF, color);
    }

    private static void band(GuiGraphics g, int x, int y, float inner, float outer, int in, int out) {
        var steps = 72;
        var pose = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);

        for (var i = 0; i <= steps; i++) {
            float angle = Mth.TWO_PI * i / steps, cos = Mth.cos(angle), sin = Mth.sin(angle);
            buffer.addVertex(pose, x + cos * inner, y + sin * inner, 0).setColor(in);
            buffer.addVertex(pose, x + cos * outer, y + sin * outer, 0).setColor(out);
        }

        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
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

    public WireWheel.Menu devMenu() {
        return menu;
    }

    public List<String> devNames() {
        return choices.stream().map(c -> c.name().getString()).toList();
    }
}
