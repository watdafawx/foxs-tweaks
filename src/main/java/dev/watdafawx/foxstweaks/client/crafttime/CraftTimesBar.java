package dev.watdafawx.foxstweaks.client.crafttime;

import java.util.ArrayList;
import java.util.List;

import appeng.client.gui.AEBaseScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.crafttime.EcoStatus;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report;
import dev.watdafawx.foxstweaks.crafttime.Report.Click;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2i;

/**
 * One line under AE2's crafting plan or status: how long all of it takes, what is held up, and the buttons for the outlines. The times of
 * the single items are in {@link CraftTimesCells}. Drawn and clicked through screen events: AE2's screen gets no widget.
 */
public final class CraftTimesBar {
    /** The frame's bevel is 3 wide and 4 at the bottom; the buttons keep 3 more from it, as AE2's do. */
    public static final int H = 27, MARGIN = 6;
    private static final int GAP = 2, PAD = 7, BETWEEN = 4, NARROWEST = 110, NOTED = 5000;

    private static GuiKitTheme theme;
    private static boolean pressed;
    private static Component note;
    private static long notedAt;

    /** A button, on the screen. */
    public record Key(int x, int y, int w, Component text, Click.What what, boolean urgent) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + 14;
        }
    }

    private CraftTimesBar() {
    }

    static void init() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ScreenEvent.Init.Post e) -> theme = null);
        bus.addListener((ScreenEvent.Closing e) -> {
            pressed = false;
            note = null;
        });
        bus.addListener((ScreenEvent.Render.Post e) -> Guard.run(Guard.Part.PANEL, () -> {
            if (area(e.getScreen()) != null)
                render(e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY());
        }));
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseButtonPressed.Pre.class, e -> Guard.run(Guard.Part.PANEL, () -> {
            if (area(e.getScreen()) == null || !has(area(e.getScreen()), e.getMouseX(), e.getMouseY()))
                return;

            pressed = true;
            e.setCanceled(true);

            for (var key : keys(e.getScreen()))
                if (e.getButton() == 0 && key.has(e.getMouseX(), e.getMouseY())) {
                    CraftTimesClient.click(key.what, null);
                    note = null;
                    sound();
                }
        }));
        bus.addListener(EventPriority.HIGH, false, ScreenEvent.MouseButtonReleased.Pre.class, e -> {
            if (pressed) {
                pressed = false;
                e.setCanceled(true);
            }
        });
    }

    /** Says something in place of the numbers for a moment. */
    static void note(Component text) {
        note = text;
        notedAt = Util.getMillis();
    }

    static void sound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
    }

    public static boolean shown(Screen screen) {
        var report = CraftTimesClient.report;
        return Guard.on(Guard.Part.PANEL) && report != null && !report.lines().isEmpty() && screen instanceof AbstractContainerScreen<?> s
                && s.getMenu().containerId == report.menu() && (s instanceof AEBaseScreen<?> || EcoStatus.panel(s.getMenu()) != null);
    }

    /** Also what JEI and EMI keep free. Null when there is no bar. */
    public static @Nullable Rect2i area(Screen screen) {
        if (!shown(screen))
            return null;

        // NeoECO's status, which is no AE2 screen.
        if (!(screen instanceof AEBaseScreen<?> ae))
            return CraftTimesAddons.window(((AbstractContainerScreen<?>) screen).getMenu()) instanceof Rect2i r ? beside(screen, r.getX(), r.getWidth(), r.getY(), r.getY() + r.getHeight())
                    : null;

        int left = ae.getGuiLeft(), w = Math.min(ae.getXSize(), screen.width), above = ae.getGuiTop(), below = above + ae.getYSize();

        // What AE2 and its addons hang on the window.
        for (var zone : ae.getExclusionZones())
            if (zone.getX() < left + w && zone.getX() + zone.getWidth() > left) {
                above = Math.min(above, zone.getY());
                below = Math.max(below, zone.getY() + zone.getHeight());
            }

        return beside(screen, left, w, above, below);
    }

    /** Under a window; above it, or at its left, if there is no room. */
    private static Rect2i beside(Screen screen, int left, int w, int above, int below) {
        // As tall as the screen, as Applied Enhancements' plan is.
        if (below + GAP + H > screen.height && above - GAP - H < 0 && left - 2 * GAP >= NARROWEST) {
            var narrow = Math.min(w, left - 2 * GAP);
            return new Rect2i(left - GAP - narrow, above, narrow, H);
        }

        var y = below + GAP + H <= screen.height ? below + GAP : above - GAP - H >= 0 ? above - GAP - H : screen.height - H;
        return new Rect2i(Math.max(0, Math.min(left, screen.width - w)), y, w, H);
    }

    private static boolean has(Rect2i r, double x, double y) {
        return x >= r.getX() && y >= r.getY() && x < r.getX() + r.getWidth() && y < r.getY() + r.getHeight();
    }

    /** From the right. A plan has nothing to show yet: its items are clicked one by one. */
    public static List<Key> keys(Screen screen) {
        var at = area(screen);
        var font = Minecraft.getInstance().font;
        var report = CraftTimesClient.report;
        var keys = new ArrayList<Key>();
        var right = at.getX() + at.getWidth() - MARGIN;

        if (!CraftTimesClient.spots.isEmpty())
            add(keys, font, right, at.getY() + MARGIN, Component.translatable("foxstweaks.crafttime.hide"), Click.What.HIDE, false);
        else if (!report.plan()) {
            var stuck = stuck(report);
            right = add(keys, font, right, at.getY() + MARGIN, Component.translatable("foxstweaks.crafttime.show_working"), Click.What.SHOW_WORKING, false);

            if (stuck > 0)
                add(keys, font, right, at.getY() + MARGIN, Component.translatable("foxstweaks.crafttime.show_stuck", stuck), Click.What.SHOW_STUCK, true);
        }

        return keys;
    }

    private static int add(List<Key> keys, Font font, int right, int y, Component text, Click.What what, boolean urgent) {
        var w = font.width(text) + 10;
        keys.add(new Key(right - w, y, w, text, what, urgent));
        return right - w - BETWEEN;
    }

    private static long stuck(Report report) {
        return report.lines().stream().filter(l -> l.state().stuck()).count();
    }

    // ---- drawing

    static GuiKitTheme theme() {
        if (theme == null || theme.glass != FoxKit.PREFS.glass())
            theme = FoxKit.PREFS.loadTheme();

        return theme;
    }

    private static void render(Screen screen, GuiGraphics g, int mx, int my) {
        var theme = theme();
        var at = area(screen);
        var font = Minecraft.getInstance().font;
        var report = CraftTimesClient.report;
        var keys = keys(screen);
        var room = (keys.isEmpty() ? at.getX() + at.getWidth() : keys.getLast().x) - at.getX() - 2 * PAD;
        var y = at.getY() + 9;
        theme.drawPanel(g, at.getX(), at.getY(), at.getWidth(), H);

        if (note != null && Util.getMillis() - notedAt < NOTED)
            text(g, font, note, at.getX() + PAD, y, room, theme.text);
        else {
            var x = text(g, font, total(report), at.getX() + PAD, y, room, theme.text) + 8;
            var more = more(report);

            if (more != null && at.getX() + PAD + room - x >= font.width(more))
                text(g, font, more, x, y, at.getX() + PAD + room - x, theme.muted);
        }

        for (var key : keys) {
            var lit = key.has(mx, my);
            theme.drawButtonBg(g, key.x, key.y, key.w, 14, true, lit);
            g.drawString(font, key.text, key.x + 5, theme.buttonTextY(key.y, 14, true, lit), key.urgent ? GuiKitTheme.ensureContrast(CraftTimesClient.color(State.SLOW), theme.btnBg, 4.5)
                    : lit ? theme.btnHoverText : theme.btnText, false);
        }

        if (has(at, mx, my) && keys.stream().noneMatch(k -> k.has(mx, my)))
            // Above the line, off its buttons.
            g.renderTooltip(font, tooltip(report).stream().map(Component::getVisualOrderText).toList(),
                    (sw, sh, x, my2, w, h) -> new Vector2i(Math.max(4, Math.min(x, sw - w - 4)), Math.max(4, at.getY() - h - 6)), mx, my);
    }

    /** Cut off with dots where it does not fit. Returns where it ends. */
    private static int text(GuiGraphics g, Font font, Component text, int x, int y, int w, int color) {
        var line = font.width(text) <= w ? text.getString() : font.plainSubstrByWidth(text.getString(), w - font.width("...")) + "...";
        return g.drawString(font, line, x, y, color, false);
    }

    private static Component total(Report report) {
        // No number while nothing moves: it would stand still or lie.
        if (report.suspended())
            return Component.translatable("foxstweaks.crafttime.state.suspended");
        if (stuck(report) > 0 && report.lines().stream().noneMatch(l -> l.state() == State.WORKING))
            return Component.translatable("foxstweaks.crafttime.stuck");
        if (report.total() < 0)
            return Component.translatable("foxstweaks.crafttime.learning");

        return Component.translatable(report.plan() ? "foxstweaks.crafttime.total.plan" : "foxstweaks.crafttime.total.job",
                (report.unknown() > 0 ? "\u2265 " : "~") + CraftTimesClient.time(report.total()));
    }

    private static @Nullable Component more(Report report) {
        if (report.total() < 0)
            return Component.translatable("foxstweaks.crafttime.learn");
        if (report.unknown() > 0)
            return Component.translatable("foxstweaks.crafttime.unknown", report.unknown());

        return report.lastTicks() > 0 ? Component.translatable("foxstweaks.crafttime.last", report.lastAmount(), CraftTimesClient.time(report.lastTicks())) : null;
    }

    private static List<Component> tooltip(Report report) {
        var lines = new ArrayList<Component>();
        lines.add(total(report));
        lines.add(Component.translatable("foxstweaks.crafttime.tip.guess").withStyle(ChatFormatting.GRAY));

        if (report.unknown() > 0)
            lines.add(Component.translatable("foxstweaks.crafttime.tip.unknown", report.unknown()).withStyle(ChatFormatting.GRAY));
        if (report.lastTicks() > 0)
            lines.add(Component.translatable("foxstweaks.crafttime.tip.last", report.lastAmount(), CraftTimesClient.time(report.lastTicks())).withStyle(ChatFormatting.GRAY));

        return lines;
    }
}
