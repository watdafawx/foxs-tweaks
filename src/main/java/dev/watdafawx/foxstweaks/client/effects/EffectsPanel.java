package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsPanelX;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsPanelY;
import dev.watdafawx.foxstweaks.client.compat.EffectsJeed;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectsDraw.Motion;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The effects beside the inventory: a panel that is dragged by its title bar and resized at its corner. Drawn and clicked
 * through screen events rather than widgets, so it lives on every inventory screen, other mods' included.
 */
public final class EffectsPanel {
    public static final int TITLE = 17, PAD = 5, SNAP = 6;
    /** From this many columns on there is room for cards; below, countdowns are tiles like the rest. */
    private static final int CARD_COLUMNS = 4, WIDEST = 6;

    private static final Motion MOTION = new Motion();
    private static GuiKitTheme theme;
    private static int scroll;
    private static Entry hovered;
    /** What the last frame drew over the title bar and the corner, for the dev check. */
    public static Rect2i drawn;

    private enum Hold {
        NONE, MOVE, SIZE, CLICK
    }

    private static Hold hold = Hold.NONE;
    private static double grabX, grabY;

    /** One effect's place, in screen pixels before scrolling. */
    public record Cell(Entry entry, int x, int y, int w, int h, boolean card) {
    }

    public record Layout(int x, int y, int w, int h, int full, List<Cell> cells) {
        boolean over(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }

        Cell at(double mx, double my) {
            for (Cell c : cells)
                if (mx >= c.x && mx < c.x + c.w && my + scroll >= c.y && my + scroll < c.y + c.h)
                    return c;

            return null;
        }

        int overflow() {
            return Math.max(0, full - h);
        }
    }

    private EffectsPanel() {
    }

    static void init() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ScreenEvent.RenderInventoryMobEffects e) -> {
            if (EffectsClient.on())
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.Init.Post e) -> {
            if (e.getScreen() instanceof EffectRenderingInventoryScreen<?>)
                theme = null;
        });
        bus.addListener((ScreenEvent.Closing e) -> release());
        // The foreground pass: over the slots, under the carried item and every tooltip.
        bus.addListener((ContainerScreenEvent.Render.Foreground e) -> {
            drawn = null;
            hovered = null;

            if (shown(e.getContainerScreen()))
                render((EffectRenderingInventoryScreen<?>) e.getContainerScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY());
        });
        bus.addListener((ScreenEvent.Render.Post e) -> {
            if (hovered != null && hold == Hold.NONE && shown(e.getScreen()))
                tooltip((EffectRenderingInventoryScreen<?>) e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY());
        });
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseButtonPressed.Pre.class, e -> {
            if (shown(e.getScreen()) && press((EffectRenderingInventoryScreen<?>) e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()))
                e.setCanceled(true);
        });
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseDragged.Pre.class, e -> {
            if (hold != Hold.NONE && e.getScreen() instanceof EffectRenderingInventoryScreen<?> screen) {
                drag(screen, e.getMouseX(), e.getMouseY());
                e.setCanceled(true);
            }
        });
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseButtonReleased.Pre.class, e -> {
            if (hold != Hold.NONE) {
                release();
                e.setCanceled(true);
            }
        });
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseScrolled.Pre.class, e -> {
            if (!shown(e.getScreen()))
                return;

            var at = layout((EffectRenderingInventoryScreen<?>) e.getScreen());

            if (at.over(e.getMouseX(), e.getMouseY())) {
                scroll = Mth.clamp(scroll - (int) Math.signum(e.getScrollDeltaY()) * (TILE + 1), 0, at.overflow());
                e.setCanceled(true);
            }
        });
    }

    /** Whether the panel is up: an inventory is open and there is something to list. */
    public static boolean shown(Screen screen) {
        return screen instanceof EffectRenderingInventoryScreen<?> && EffectsClient.on() && Minecraft.getInstance().player != null
                && EffectsClient.any();
    }

    /** The panel's rectangle, for item lists to stay clear of; null when it is not up. */
    public static Rect2i area(Screen screen) {
        if (!shown(screen))
            return null;

        var at = layout((EffectRenderingInventoryScreen<?>) screen);
        return new Rect2i(at.x, at.y, at.w, at.h);
    }

    /** The effect under the mouse as of the last frame, for Jeed. */
    public static MobEffectInstance hovered() {
        return hovered != null && hovered.token instanceof MobEffectInstance effect ? effect : null;
    }

    // ---- layout

    private static int width(int columns) {
        return columns * TILE + 2 * PAD;
    }

    private static int panelWidth(EffectRenderingInventoryScreen<?> screen) {
        int set = ClientConfig.EFFECTS_PANEL_COLUMNS.get();

        if (set > 0)
            return Math.max(width(1), Math.min(screen.width - 4, width(set) + ClientConfig.EFFECTS_PANEL_EXTRA.get()));

        var mods = ModList.get();
        boolean list = mods.isLoaded("jei") || mods.isLoaded("emi") || mods.isLoaded("roughlyenoughitems");
        // An item list needs about five columns of its own to stay up, so leave it those.
        int space = screen.width - (screen.getGuiLeft() + screen.getXSize() + 2) - 2 - (list ? 100 : 0);
        return width(Mth.clamp((space - 2 * PAD) / TILE, list ? 2 : 1, WIDEST));
    }

    public static Layout layout(EffectRenderingInventoryScreen<?> screen) {
        int w = panelWidth(screen);
        List<Cell> cells = new ArrayList<>();
        int full = place(EffectsLook.panel(), w, EffectsClient.kept(false), EffectsClient.countdowns(false), cells);
        int limit = ClientConfig.EFFECTS_PANEL_HEIGHT.get();
        int h = Math.min(full, screen.height - 4);

        if (limit > 0)
            h = Math.min(h, Math.max(limit, TITLE + TILE + PAD));

        int px, py = baseY(ClientConfig.EFFECTS_PANEL_ANCHOR_Y.get(), screen, h) + ClientConfig.EFFECTS_PANEL_Y.get();
        var side = ClientConfig.EFFECTS_PANEL_ANCHOR_X.get();

        if (side == EffectsPanelX.AUTO)
            px = baseX(EffectsPanelX.WINDOW_RIGHT, screen, w) + 2;
        else
            px = baseX(side, screen, w) + ClientConfig.EFFECTS_PANEL_X.get();

        return at(Mth.clamp(px, 0, Math.max(0, screen.width - w)), Mth.clamp(py, 0, Math.max(0, screen.height - h)), w, h, full, cells);
    }

    private static Layout at(int x, int y, int w, int h, int full, List<Cell> cells) {
        return new Layout(x, y, w, h, full, cells.stream().map(c -> new Cell(c.entry, x + c.x, y + c.y, c.w, c.h, c.card)).toList());
    }

    /** Fills {@code cells}, relative to the panel, and returns how high all of it is. */
    private static int place(EffectsLook look, int w, List<Entry> kept, List<Entry> timed, List<Cell> cells) {
        int columns = (w - 2 * PAD) / TILE, inset = (w - columns * TILE) / 2;
        boolean cards = columns >= CARD_COLUMNS;
        int y = TITLE, row = look.rowHeight();

        for (int i = 0; i < kept.size(); i++)
            cells.add(new Cell(kept.get(i), inset + i % columns * TILE, y + i / columns * TILE, TILE, TILE, false));

        y += Mth.positiveCeilDiv(kept.size(), columns) * TILE;

        if (!kept.isEmpty() && !timed.isEmpty())
            y += 3;

        for (int i = 0; i < timed.size(); i++)
            cells.add(cards ? new Cell(timed.get(i), PAD, y + i * (row + 1), w - 2 * PAD, row, true)
                    : new Cell(timed.get(i), inset + i % columns * TILE, y + i / columns * TILE, TILE, TILE, false));

        if (!timed.isEmpty())
            y += cards ? timed.size() * (row + 1) - 1 : Mth.positiveCeilDiv(timed.size(), columns) * TILE;

        return y + PAD;
    }

    private static int baseX(EffectsPanelX side, EffectRenderingInventoryScreen<?> screen, int w) {
        return switch (side) {
            case SCREEN_LEFT -> 0;
            case WINDOW_LEFT -> screen.getGuiLeft() - w;
            case AUTO, WINDOW_RIGHT -> screen.getGuiLeft() + screen.getXSize();
            case SCREEN_RIGHT -> screen.width - w;
        };
    }

    private static int baseY(EffectsPanelY side, EffectRenderingInventoryScreen<?> screen, int h) {
        return switch (side) {
            case SCREEN_TOP -> 0;
            case WINDOW_TOP -> screen.getGuiTop();
            case WINDOW_BOTTOM -> screen.getGuiTop() + screen.getYSize() - h;
            case SCREEN_BOTTOM -> screen.height - h;
        };
    }

    /** Hangs the panel from whichever edge of the screen or the window is nearest, so it follows that one from then on. */
    private static void hang(EffectRenderingInventoryScreen<?> screen, int x, int y, int w, int h) {
        x = Mth.clamp(x, 0, Math.max(0, screen.width - w));
        y = Mth.clamp(y, 0, Math.max(0, screen.height - h));
        var bestX = EffectsPanelX.WINDOW_RIGHT;
        var bestY = EffectsPanelY.WINDOW_TOP;

        for (var side : EffectsPanelX.values())
            if (side != EffectsPanelX.AUTO && Math.abs(x - baseX(side, screen, w)) < Math.abs(x - baseX(bestX, screen, w)))
                bestX = side;

        for (var side : EffectsPanelY.values())
            if (Math.abs(y - baseY(side, screen, h)) < Math.abs(y - baseY(bestY, screen, h)))
                bestY = side;

        ClientConfig.EFFECTS_PANEL_ANCHOR_X.set(bestX);
        ClientConfig.EFFECTS_PANEL_ANCHOR_Y.set(bestY);
        ClientConfig.EFFECTS_PANEL_X.set(x - baseX(bestX, screen, w));
        ClientConfig.EFFECTS_PANEL_Y.set(y - baseY(bestY, screen, h));
    }

    static void reset() {
        ClientConfig.EFFECTS_PANEL_ANCHOR_X.set(EffectsPanelX.AUTO);
        ClientConfig.EFFECTS_PANEL_ANCHOR_Y.set(EffectsPanelY.WINDOW_TOP);
        ClientConfig.EFFECTS_PANEL_X.set(0);
        ClientConfig.EFFECTS_PANEL_Y.set(0);
        ClientConfig.EFFECTS_PANEL_COLUMNS.set(0);
        ClientConfig.EFFECTS_PANEL_EXTRA.set(0);
        ClientConfig.EFFECTS_PANEL_HEIGHT.set(0);
        ClientConfig.SPEC.save();
    }

    // ---- drawing

    private static void render(EffectRenderingInventoryScreen<?> screen, GuiGraphics g, int mouseX, int mouseY) {
        if (theme == null || theme.glass != FoxKit.PREFS.glass())
            theme = FoxKit.PREFS.loadTheme();

        var at = layout(screen);
        scroll = Mth.clamp(scroll, 0, at.overflow());
        boolean over = at.over(mouseX, mouseY);

        // The slots under a panel dragged over the window must not light up or show their tooltip.
        if (over)
            screen.hoveredSlot = null;

        g.pose().pushPose();
        // The event draws relative to the window.
        g.pose().translate(-screen.getGuiLeft(), -screen.getGuiTop(), 200);
        drawn = new Rect2i(at.x, at.y, at.w, at.h);

        if (over && hold == Hold.NONE && mouseY >= at.y + TITLE && mouseY < at.y + at.h - PAD + 1) {
            Cell c = at.at(mouseX, mouseY);
            hovered = c == null ? null : c.entry;
        }

        paint(g, theme, EffectsLook.panel(), MOTION, at, scroll, onGear(at, mouseX, mouseY) && hold == Hold.NONE,
                hold == Hold.SIZE || hold == Hold.NONE && onCorner(at, mouseX, mouseY), hovered, EffectsClient.dots(false), screen);
        g.pose().popPose();
    }

    /** The panel with made-up effects, its middle at {@code x}, {@code y}; for the look picker. */
    static void sample(GuiGraphics g, GuiKitTheme theme, EffectsLook look, Motion motion, int x, int y, int columns, List<Entry> kept, List<Entry> timed) {
        List<Cell> cells = new ArrayList<>();
        int w = width(columns), h = place(look, w, kept, timed, cells);
        paint(g, theme, look, motion, at(x - w / 2, y - h / 2, w, h, h, cells), 0, false, false, null, List.of(), null);
    }

    private static void paint(GuiGraphics g, GuiKitTheme theme, EffectsLook look, Motion motion, Layout at, int scroll, boolean gearLit,
            boolean cornerLit, Entry hovered, List<Entry> dots, EffectRenderingInventoryScreen<?> screen) {
        look.back(g, theme, at.x, at.y, at.w, at.h);
        title(g, theme, look, motion, at, gearLit, dots);
        int top = at.y + TITLE, bottom = at.y + at.h - PAD + 1, muted = look.dark() ? 0xFF9196A6 : theme.muted;
        boolean clip = at.overflow() > 0;

        if (clip)
            g.enableScissor(at.x, top, at.x + at.w, bottom);

        motion.begin();

        for (Cell c : at.cells) {
            // Held relative to the panel, or the icons would trail behind it while it is dragged.
            int[] p = motion.glide(c.entry.id, c.x - at.x, c.y - at.y, c.x - at.x);
            int x = at.x + p[0], y = at.y + p[1] - scroll;
            float alpha = EffectsClient.onHudMode(c.entry) == EffectFilter.Mode.SHOW ? 1 : 0.4F;

            if (c.card)
                look.row(g, c.entry, x, y, c.w, c.entry == hovered, alpha, screen);
            else
                look.tile(g, c.entry, x, y, c.entry == hovered, alpha, screen);

            marks(g, c.entry, x, y, Math.min(TILE, c.h));
        }

        if (clip) {
            g.disableScissor();
            int track = bottom - top, thumb = Math.max(8, track * at.h / at.full), pos = (track - thumb) * scroll / at.overflow();
            g.fill(at.x + at.w - 4, top + pos, at.x + at.w - 2, top + pos + thumb, muted);
        }

        corner(g, at, cornerLit ? theme.focusRing : muted);
    }

    private static void title(GuiGraphics g, GuiKitTheme theme, EffectsLook look, Motion motion, Layout at, boolean lit, List<Entry> dots) {
        var font = Minecraft.getInstance().font;
        String amount = String.valueOf(at.cells.size());
        int right = gearX(at) - 3 - font.width(amount), x = at.x + PAD + 1;
        Component word = Component.translatable("foxstweaks.effects.title");
        boolean named = x + font.width(word) + 4 <= right;

        if (named) {
            g.drawString(font, word, x, at.y + 5, look.dark() ? EffectsDraw.NAME : theme.text, false);
            x += font.width(word) + 5;
        }
        else
            right = x;

        g.drawString(font, amount, right, at.y + 5, look.dark() ? EffectsDraw.PIN : GuiKitTheme.ensureContrast(EffectsDraw.PIN, theme.panelBg, 4.5),
                false);

        if (named)
            for (int i = 0; i < dots.size() && x + 5 < right - 2; i++, x += 7)
                EffectsDraw.dot(g, motion, dots.get(i), x, at.y + 6);

        theme.drawButtonBg(g, gearX(at), at.y + 2, 14, 14, true, lit);
        KitSprites.drawIcon(g, theme, KitSprites.Icon.COG, gearX(at) - 1, at.y + 1, lit ? theme.btnHoverText : theme.btnText);
    }

    /** A cyan corner for pinned; a stroke for off the HUD, amber until it runs out and red for never. */
    private static void marks(GuiGraphics g, Entry e, int x, int y, int h) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 2);

        if (EffectsClient.pinned(e)) {
            g.fill(x, y, x + 6, y + 6, EffectsDraw.BLACK);
            g.fill(x + 1, y + 1, x + 5, y + 5, EffectsDraw.PIN);
        }
        else if (EffectsClient.onHudMode(e) != EffectFilter.Mode.SHOW) {
            int colour = EffectsClient.onHudMode(e) == EffectFilter.Mode.NEVER ? EffectsDraw.HARM : 0xFFFFB347;

            for (int i = 0; i < h - 6; i++)
                g.fill(x + 3 + i, y + h - 4 - i, x + 5 + i, y + h - 3 - i, colour);
        }

        g.pose().popPose();
    }

    private static void corner(GuiGraphics g, Layout at, int colour) {
        int x = at.x + at.w - 3, y = at.y + at.h - 3;
        g.pose().pushPose();
        g.pose().translate(0, 0, 3);

        for (int line = 1; line <= 2; line++)
            for (int i = 0; i <= line * 2; i++)
                g.fill(x - i, y - line * 2 + i, x - i + 1, y - line * 2 + i + 1, colour);

        g.pose().popPose();
    }

    private static int gearX(Layout at) {
        return at.x + at.w - 17;
    }

    static boolean onGear(Layout at, double mx, double my) {
        return mx >= gearX(at) && mx < gearX(at) + 14 && my >= at.y + 2 && my < at.y + 16;
    }

    static boolean onCorner(Layout at, double mx, double my) {
        return at.over(mx, my) && mx >= at.x + at.w - 8 && my >= at.y + at.h - 8
                && mx - (at.x + at.w) + my - (at.y + at.h) >= -11;
    }

    private static void tooltip(EffectRenderingInventoryScreen<?> screen, GuiGraphics g, int mouseX, int mouseY) {
        Entry e = hovered;
        List<Component> lines = new ArrayList<>();
        lines.add(EffectsDraw.name(e));
        float rate = Minecraft.getInstance().level.tickRateManager().tickrate();

        if (e.infinite())
            lines.add(text("never").withStyle(ChatFormatting.AQUA));
        else if (e.steady)
            lines.add(topped(e.interval()).withStyle(ChatFormatting.AQUA));
        else
            lines.add(text("left", EffectsDraw.time(e.left)).withStyle(e.harmful ? ChatFormatting.RED : EffectsDraw.soon(e) ? ChatFormatting.GOLD : ChatFormatting.GRAY));

        if (e.token instanceof MobEffectInstance effect) {
            List<Component> what = new ArrayList<>();
            PotionContents.addPotionTooltip(List.of(effect), what::add, 1, rate);

            // The first line repeats the name; the rest are what the effect does to attributes.
            for (int i = 1; i < what.size(); i++)
                if (!what.get(i).getString().isBlank())
                    lines.add(what.get(i));

            lines = new ArrayList<>(ClientHooks.getEffectTooltip(screen, effect, lines));
        }

        String mod = ResourceLocation.parse(e.id).getNamespace();
        lines.add(text("from", ModList.get().getModContainerById(mod).map(m -> m.getModInfo().getDisplayName()).orElse(mod))
                .withStyle(ChatFormatting.DARK_GRAY));
        lines.add(CommonComponents.EMPTY);

        if (!e.harmful) {
            lines.add(text(EffectsClient.pinned(e) ? "unpin" : "pin").withStyle(ChatFormatting.GRAY));
            for (var filter : EffectFilter.values())
                lines.add(text("filter." + filter.name().toLowerCase(java.util.Locale.ROOT),
                        text("mode." + filter.mode(e.id).name().toLowerCase(java.util.Locale.ROOT))).withStyle(ChatFormatting.GRAY));
        }
        else
            lines.add(text("harmful").withStyle(ChatFormatting.GRAY));

        if (ModList.get().isLoaded("jeed"))
            lines.add(text("recipes").withStyle(ChatFormatting.GRAY));

        var at = layout(screen);
        // Vanilla would flip it over the icons next to this one; beside the panel it covers none of them.
        g.renderTooltip(Minecraft.getInstance().font, lines.stream().map(Component::getVisualOrderText).toList(), (width, height, x, y, w, h) ->
                new org.joml.Vector2i(x + 12 + w + 4 <= width ? x + 12 : Math.max(4, at.x - w - 5), Mth.clamp(y - 12, 4, Math.max(4, height - h - 4))),
                mouseX, mouseY);
    }

    private static net.minecraft.network.chat.MutableComponent topped(int ticks) {
        return ticks < 15 ? text("topped.constant") : ticks < 30 ? text("topped.second") : text("topped.seconds", Math.round(ticks / 20F));
    }

    private static net.minecraft.network.chat.MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.effects." + key, args);
    }

    // ---- mouse

    private static boolean press(EffectRenderingInventoryScreen<?> screen, double mx, double my, int button) {
        var at = layout(screen);

        if (!at.over(mx, my))
            return false;

        // Whatever happens, this press is the panel's: a carried item must not be thrown out through it.
        hold = Hold.CLICK;
        grabX = mx - at.x;
        grabY = my - at.y;

        if (onGear(at, mx, my)) {
            if (button == 0) {
                click();
                hold = Hold.NONE;
                Minecraft.getInstance().setScreen(new EffectsScreen(screen));
            }
        }
        else if (onCorner(at, mx, my)) {
            if (button == 0) {
                hold = Hold.SIZE;
                grabX = mx - (at.x + at.w);
                grabY = my - (at.y + at.h);
            }
        }
        else if (my < at.y + TITLE) {
            if (button == 0)
                hold = Hold.MOVE;
            else if (button == 1) {
                click();
                reset();
            }
        }
        else if (my < at.y + at.h - PAD + 1) {
            Cell c = at.at(mx, my);

            if (c != null)
                choose(c.entry, mx, my, button);
        }

        return true;
    }

    private static void choose(Entry e, double mx, double my, int button) {
        boolean jeed = ModList.get().isLoaded("jeed") && e.token instanceof MobEffectInstance;

        if (jeed && (button == 2 || button == 0 && Screen.hasShiftDown())) {
            click();
            hold = Hold.NONE;
            EffectsJeed.open((MobEffectInstance) e.token, mx, my, button);
        }
        else if (!e.harmful && button == 0) {
            click();
            EffectsClient.togglePin(e);
        }
        else if (!e.harmful && button == 1) {
            click();
            (Screen.hasControlDown() ? EffectFilter.PANEL : EffectFilter.HUD).cycle(e.id);
        }
    }

    private static void setWidth(int w) {
        ClientConfig.EFFECTS_PANEL_COLUMNS.set((w - 2 * PAD) / TILE);
        ClientConfig.EFFECTS_PANEL_EXTRA.set((w - 2 * PAD) % TILE);
    }

    private static void drag(EffectRenderingInventoryScreen<?> screen, double mx, double my) {
        var at = layout(screen);
        int left = screen.getGuiLeft(), top = screen.getGuiTop(), right = left + screen.getXSize(), bottom = top + screen.getYSize();
        int x = at.x, y = at.y, w = at.w, h = at.h;

        if (hold == Hold.MOVE) {
            x = snap((int) Math.round(mx - grabX), 2, screen.width - w - 2, left - w - 2, right + 2, left, right - w);
            y = snap((int) Math.round(my - grabY), 2, screen.height - h - 2, top, bottom - h, bottom + 2, top - h - 2);
        }
        else if (hold == Hold.SIZE) {
            int maxWidth = Math.min(width(16), screen.width - Math.max(x, 4));
            w = Mth.clamp((int) Math.round(mx - grabX - x), width(1), Math.max(width(1), maxWidth));
            h = Mth.clamp((int) Math.round(my - grabY - y), TITLE + TILE + PAD, 2000);
        }
        else
            return;

        if ((y + h <= top || y >= bottom) && Math.abs(x - left) < SNAP && Math.abs(w - screen.getXSize()) < SNAP
                && screen.getXSize() >= width(1) && screen.getXSize() <= Math.min(width(16), screen.width - 4)) {
            x = left;
            w = screen.getXSize();
        }

        if (hold == Hold.SIZE || w != at.w) {
            setWidth(w);
            // Pulled past the last row: allow the panel to grow with new effects.
            if (hold == Hold.SIZE)
                ClientConfig.EFFECTS_PANEL_HEIGHT.set(h < layout(screen).full ? h : 0);

            h = layout(screen).h;
        }

        hang(screen, x, y, w, h);
    }

    static int snap(int at, int... edges) {
        int best = at, distance = SNAP;

        for (int edge : edges)
            if (Math.abs(at - edge) < distance) {
                distance = Math.abs(at - edge);
                best = edge;
            }

        return best;
    }

    private static void release() {
        if (hold == Hold.MOVE || hold == Hold.SIZE)
            ClientConfig.SPEC.save();

        hold = Hold.NONE;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
    }
}
