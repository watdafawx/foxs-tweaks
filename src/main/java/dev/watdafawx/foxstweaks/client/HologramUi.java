package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

/**
 * Shared palette and immediate-mode drawing primitives for hologram editor screens (matching the simple
 * {@link HologramCreatorScreen} look).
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

    private HologramUi() {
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
        g.fill(x, y, x + w, y + h, PANEL_BG);
        outline(g, x, y, w, h, PANEL_BORDER);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    static Hit chip(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                    String label, boolean on, boolean enabled, Runnable onClick) {
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, on ? ACCENT_BG : (hover ? SURFACE_HOT : SURFACE));
        outline(g, x, y, w, h, on ? ACCENT : (hover ? 0x50FFFFFF : 0x20FFFFFF));
        String text = ellipsize(font, label, w - 4);
        int color = !enabled ? FAINT : (on ? ACCENT : TEXT);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, color, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static Hit button(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                      String label, boolean active, boolean enabled, Runnable onClick) {
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, active ? 0xC02A7FA0 : (hover ? SURFACE_HOT : SURFACE));
        outline(g, x, y, w, h, active ? ACCENT : (hover ? 0x60FFFFFF : 0x25FFFFFF));
        int color = !enabled ? FAINT : (active ? 0xFFFFFFFF : TEXT);
        String text = ellipsize(font, label, w - 4);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, color, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static Hit primaryButton(GuiGraphics g, Font font, List<Hit> hits, int mx, int my, int x, int y, int w, int h,
                             String label, boolean enabled, Runnable onClick) {
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, !enabled ? SURFACE : (hover ? ACCENT_HOVER : ACCENT));
        if (!enabled)
            outline(g, x, y, w, h, 0x25FFFFFF);
        String text = ellipsize(font, label, w - 4);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2,
                enabled ? ACCENT_TEXT_DARK : FAINT, false);
        Hit hit = new Hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        hits.add(hit);
        return hit;
    }

    static void bar(GuiGraphics g, int x, int y, int w, float t, float zero, int color) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        g.fill(x, y - 1, x + w, y + 2, TRACK_BG);
        int z = x + Math.round(zero * w);
        int k = x + Math.round(t * w);
        g.fill(Math.min(z, k), y - 1, Math.max(z, k), y + 2, color);
        g.fill(k - 2, y - 3, k + 2, y + 4, 0xFFFFFFFF);
    }

    static int slider(GuiGraphics g, Font font, List<Hit> hits, int x, int y, int w, String label, String value,
                      float t, int color, DoubleConsumer set, DoubleConsumer wheel, String tooltip) {
        int labelW = Math.max(40, font.width(label) + 6);
        g.drawString(font, label, x, y + 3, MUTED, false);
        int vw = Math.max(34, font.width(value));
        g.drawString(font, value, x + w - font.width(value), y + 3, TEXT, false);
        int bx = x + labelW;
        int bw = w - labelW - vw - 6;
        if (bw > 8) {
            bar(g, bx, y + 6, bw, t, 0.0F, color);
            Hit h = new Hit(bx - 3, y, bw + 6, ROW);
            h.drag = (ax, ay) -> set.accept(Mth.clamp((ax - bx) / bw, 0.0, 1.0));
            h.wheel = wheel;
            h.tooltip = tooltip;
            hits.add(h);
        }
        return y + ROW;
    }

    static void scrollbar(GuiGraphics g, int x, int y, int h, int scroll, int max) {
        g.fill(x, y, x + 2, y + h, 0x20FFFFFF);
        int thumb = Math.max(12, h * h / (h + max));
        int ty = y + (int) ((h - thumb) * (scroll / (float) max));
        g.fill(x, ty, x + 2, ty + thumb, 0x90FFFFFF);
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
