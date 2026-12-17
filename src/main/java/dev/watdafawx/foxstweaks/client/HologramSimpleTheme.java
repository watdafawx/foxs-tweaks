package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.GuiKitTheme;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Colours and tiny drawing helpers of the simple hologram editor ({@link HologramCreatorScreen}), for the screens
 * that open on top of it (the block browser) so they look like one piece. The values follow the shared GUI kit
 * theme ({@link GuiKitTheme}, light or dark): {@link #refresh()} recomputes them, and every screen that uses them
 * calls it when it opens and when the theme is changed. The initial values are the old dark palette, which is
 * what a class sees before the first refresh.
 */
final class HologramSimpleTheme {
    /** A light tint: the world stays visible around the panel and nothing is blurred. */
    static int DIM = 0x40000000;
    static int PANEL_BG = 0xEA0D1117;
    static int PANEL_BORDER = 0x40FFFFFF;
    static int SURFACE = 0xFF161C24;
    static int SURFACE_HOT = 0xFF212B38;
    static int WELL = 0xFF0A0E13;
    static int ACCENT = 0xFF4CC9F0;
    static int ACCENT_BG = 0x404CC9F0;
    static int ACCENT_FILL = 0xC02A7FA0;
    static int ACCENT_HOT = 0xFF7FDBF5;
    static int ON_ACCENT = 0xFF04151A;
    static int TEXT = 0xFFE8EDF5;
    static int MUTED = 0xFF8B97A8;
    static int FAINT = 0xFF5A6575;
    static int GOLD = 0xFFFFC44D;
    static int OUTLINE = 0x25FFFFFF;
    static int OUTLINE_HOT = 0x60FFFFFF;
    static int DANGER = 0xFFFF7A85;
    static int GREEN = 0xFF5EE877;

    /** Lightness of an ARGB colour, 0..1 (Rec. 709 weights, no gamma: only used to pick a side). */
    private static double luma(int c) {
        return (0.2126 * ((c >> 16) & 0xFF) + 0.7152 * ((c >> 8) & 0xFF) + 0.0722 * (c & 0xFF)) / 255.0;
    }

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static int alpha(int rgb, int a) {
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    static boolean dark() {
        return HologramUi.theme().dark;
    }

    /** Recomputes every colour from the saved GUI kit theme (cheap: the theme object itself is cached). */
    static void refresh() {
        GuiKitTheme t = HologramUi.theme();
        boolean d = t.dark;
        int panel = t.panelBg | 0xFF000000;
        PANEL_BG = alpha(t.panelBg, d ? 0xEC : 0xF2);
        PANEL_BORDER = alpha(t.text, d ? 0x40 : 0x55);
        SURFACE = t.rowBg | 0xFF000000;
        SURFACE_HOT = t.rowHoverBg | 0xFF000000;
        WELL = t.wellBg | 0xFF000000;
        ACCENT = t.accentBlue | 0xFF000000;
        ACCENT_BG = alpha(ACCENT, 0x40);
        ACCENT_FILL = alpha(d ? mix(ACCENT, panel, 0.45) : mix(ACCENT, 0xFFFFFFFF, 0.55), 0xC0);
        ACCENT_HOT = d ? mix(ACCENT, 0xFFFFFFFF, 0.35) : mix(ACCENT, 0xFF000000, 0.25);
        ON_ACCENT = GuiKitTheme.ensureContrast(d ? 0xFF04151A : 0xFFFFFFFF, ACCENT, 4.5);
        TEXT = t.text | 0xFF000000;
        MUTED = t.muted | 0xFF000000;
        FAINT = GuiKitTheme.ensureContrast(mix(MUTED, panel, 0.35), SURFACE, 3.0);
        GOLD = t.accentGold | 0xFF000000;
        OUTLINE = alpha(t.text, 0x25);
        OUTLINE_HOT = alpha(t.text, 0x60);
        DANGER = t.error | 0xFF000000;
        GREEN = t.accentGreen | 0xFF000000;
    }

    private HologramSimpleTheme() {
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL_BG);
        outline(g, x, y, w, h, PANEL_BORDER);
    }
}
