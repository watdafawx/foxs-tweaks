package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import dev.watdafawx.foxstweaks.ClientConfig;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Shared palette and immediate-mode drawing primitives for hologram editor screens, backed by the shared
 * {@link GuiKitTheme} (AE2-style light/dark beveled kit with WCAG AA contrast and no text drop shadow).
 */
final class HologramUi {
    static final int MODAL_DIM = 0x99000000;
    static final int PANEL_BG = 0xEA0D1117;
    static final int PANEL_BORDER = 0x40FFFFFF;
    static final int SURFACE = 0xFF161C24;
    static final int SURFACE_HOT = 0xFF212B38;
    static final int ACCENT = 0xFF4CC9F0;
    static final int ACCENT_BG = 0x404CC9F0;
    static final int ACCENT_HOVER = 0xFF7FDBF5;
    static final int ACCENT_TEXT_DARK = 0xFF04151A;
    static final int TEXT = 0xFFE8EDF5;
    static final int MUTED = 0xFF8B97A8;
    static final int FAINT = 0xFF5A6575;
    static final int DANGER = 0xFFFF7A85;
    static final int DANGER_BG = 0xFF5A1F1F;
    static final int DANGER_ARMED = 0xFFB3261E;
    static final int DANGER_BORDER = 0xFFE5484D;
    static final int GOOD = 0xFF5CE67A;
    static final int GOLD = 0xFFFFC44D;
    static final int TRACK_BG = 0xFF262A34;

    static final int ROW = 14;

    private static GuiKitTheme cachedTheme;
    private static ClientConfig.SpawnWardThemeMode cachedMode;

    private HologramUi() {
    }

    static GuiKitTheme theme() {
        ClientConfig.SpawnWardThemeMode mode = KitPreferences.savedMode();
        if (cachedTheme == null || cachedMode != mode) {
            cachedMode = mode;
            cachedTheme = KitPreferences.load(mode);
        }
        return cachedTheme;
    }

    static GuiKitTheme refreshTheme() {
        cachedMode = KitPreferences.savedMode();
        cachedTheme = KitPreferences.load(cachedMode);
        return cachedTheme;
    }

    static int text() {
        return theme().text;
    }

    static int muted() {
        return theme().muted;
    }

    static int accent() {
        return theme().accentBlue;
    }

    static int good() {
        return theme().accentGreen;
    }

    static int gold() {
        return theme().accentGold;
    }

    static int danger() {
        return theme().error;
    }

    static void drawCentered(GuiGraphics g, Font font, String text, int cx, int y, int color) {
        g.drawString(font, text, cx - font.width(text) / 2, y, color, false);
    }

    @FunctionalInterface
    interface DragFn {
        void at(double mx, double my);
    }

    static final class Hit {
        final int x, y, w, h;
        @Nullable Runnable click;
        @Nullable Runnable rightClick;
        @Nullable DoubleConsumer wheel;
        @Nullable DragFn drag;
        @Nullable String tooltip;
        int clipTop = Integer.MIN_VALUE;
        int clipBottom = Integer.MAX_VALUE;

        Hit(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && my >= clipTop && my < clipBottom;
        }
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        theme().drawPanel(g, x, y, w, h);
    }

    static void inset(GuiGraphics g, int x, int y, int w, int h) {
        GuiKitTheme t = theme();
        t.drawInsetFrame(g, x + 1, y + 1, Math.max(1, w - 2), Math.max(1, h - 2), t.wellBg);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    static Hit chip(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                    String label, boolean on, boolean enabled, Runnable onClick) {
        GuiKitTheme t = theme();
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        int color;
        int yOff = 0;
        if (on && enabled) {
            int bg = hover ? 0xFF1A4B5E : 0xFF143B4A;
            int border = hover ? 0xFF70D8F5 : 0xFF39A8CC;
            g.fill(x, y, x + w, y + h, border);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            color = GuiKitTheme.ensureContrast(0xFF9CEBFF, bg, 6.5);
        } else {
            t.drawButtonBg(g, x, y, w, h, enabled, hover);
            color = !enabled ? t.btnDisabledText : (hover ? t.btnHoverText : t.btnText);
            yOff = t.buttonTextYOffset(enabled, hover);
        }
        String text = ellipsize(font, label, w - 4);
        g.drawString(font, text, x + (w - font.width(text)) / 2, t.centredTextY(y, h) + yOff, color, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static Hit button(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                      String label, boolean active, boolean enabled, Runnable onClick) {
        GuiKitTheme t = theme();
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        int color;
        int yOff = 0;
        if (active && enabled) {
            int bg = hover ? 0xFF215E78 : 0xFF194B61;
            int border = hover ? 0xFF7AD8F5 : 0xFF3BA8CC;
            g.fill(x, y, x + w, y + h, border);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            color = GuiKitTheme.ensureContrast(0xFFFFFFFF, bg, 7.0);
        } else {
            t.drawButtonBg(g, x, y, w, h, enabled, hover);
            color = !enabled ? t.btnDisabledText : (hover ? t.btnHoverText : t.btnText);
            yOff = t.buttonTextYOffset(enabled, hover);
        }
        String text = ellipsize(font, label, w - 4);
        g.drawString(font, text, x + (w - font.width(text)) / 2, t.centredTextY(y, h) + yOff, color, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static Hit primaryButton(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                             String label, boolean enabled, Runnable onClick) {
        GuiKitTheme t = theme();
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        int color;
        int yOff = 0;
        if (!enabled) {
            t.drawButtonBg(g, x, y, w, h, false, false);
            color = t.btnDisabledText;
            yOff = t.buttonTextYOffset(false, false);
        } else {
            int bg = hover ? 0xFF2678A8 : 0xFF1C608A;
            int outer = 0xFF0E293D;
            int hi = hover ? 0xFF8CD8FF : 0xFF53A8D8;
            int shade = 0xFF123F5C;
            g.fill(x, y, x + w, y + h, outer);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
            g.fill(x + 1, y + 1, x + w - 1, y + 2, hi);
            g.fill(x + 1, y + 1, x + 2, y + h - 1, hi);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, shade);
            g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, shade);
            color = GuiKitTheme.ensureContrast(0xFFFFFFFF, bg, 6.0);
        }
        String text = ellipsize(font, label, w - 4);
        g.drawString(font, text, x + (w - font.width(text)) / 2, t.centredTextY(y, h) + yOff, color, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static void bar(GuiGraphics g, int x, int y, int w, float tVal, float zero, int color) {
        GuiKitTheme t = theme();
        tVal = Mth.clamp(tVal, 0.0F, 1.0F);
        g.fill(x, y - 1, x + w, y + 2, t.scrollTrack);
        int z = x + Math.round(zero * w);
        int k = x + Math.round(tVal * w);
        int fillCol = t.dark ? color : GuiKitTheme.ensureContrast(color, t.panelBg, 3.0);
        g.fill(Math.min(z, k), y - 1, Math.max(z, k), y + 2, fillCol);
        int thumbOuter = t.dark ? 0xFF0E1016 : 0xFF282C3C;
        int thumbInner = t.dark ? 0xFFF2F4FA : 0xFFFFFFFF;
        g.fill(k - 2, y - 3, k + 2, y + 4, thumbOuter);
        g.fill(k - 1, y - 2, k + 1, y + 3, thumbInner);
    }

    static int slider(GuiGraphics g, Font font, List<Hit> hits, int x, int y, int w, String label, String value,
                      float tVal, int color, DoubleConsumer set, DoubleConsumer wheel, String tooltip) {
        GuiKitTheme t = theme();
        int labelW = Math.max(40, font.width(label) + 6);
        g.drawString(font, label, x, y + 3, t.muted, false);
        int vw = Math.max(34, font.width(value));
        g.drawString(font, value, x + w - font.width(value), y + 3, t.text, false);
        int bx = x + labelW;
        int bw = w - labelW - vw - 6;
        if (bw > 8) {
            bar(g, bx, y + 6, bw, tVal, 0.0F, color);
            Hit h = new Hit(bx - 3, y, bw + 6, ROW);
            h.drag = (ax, ay) -> set.accept(Mth.clamp((ax - bx) / bw, 0.0, 1.0));
            h.wheel = wheel;
            h.tooltip = tooltip;
            hits.add(h);
        }
        return y + ROW;
    }

    static void scrollbar(GuiGraphics g, int x, int y, int h, int scroll, int max) {
        theme().drawScrollbar(g, x, y, 3, h, scroll, max, h, h + max);
    }

    static String ellipsize(Font font, String text, int maxW) {
        if (maxW <= 0)
            return "";
        if (font.width(text) <= maxW)
            return text;
        int dots = font.width("…");
        return font.plainSubstrByWidth(text, Math.max(0, maxW - dots)) + "…";
    }

    /** Formats milliseconds as {@code m:ss.d}, e.g. {@code 0:04.2}. */
    static String formatTime(int ms) {
        int clamped = Math.max(0, ms);
        int mins = clamped / 60000;
        double secs = (clamped % 60000) / 1000.0;
        return String.format(Locale.ROOT, "%d:%04.1f", mins, secs);
    }

    /** Formats a short duration badge, e.g. {@code 4.2s} or {@code 1m05s}. */
    static String formatShortDuration(long ms) {
        if (ms <= 0)
            return "";
        if (ms < 60000)
            return String.format(Locale.ROOT, "%.1fs", ms / 1000.0);
        long s = ms / 1000;
        return (s / 60) + "m" + String.format(Locale.ROOT, "%02ds", s % 60);
    }
}
