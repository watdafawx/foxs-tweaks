package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Colours and tiny drawing helpers of the simple hologram editor ({@link HologramCreatorScreen}), for the screens
 * that open on top of it (the block browser) so they look like one piece. The values are the Creator's own; keep
 * them in step when its palette changes.
 */
final class HologramSimpleTheme {
    /** A light tint: the world stays visible around the panel and nothing is blurred. */
    static final int DIM = 0x40000000;
    static final int PANEL_BG = 0xEA0D1117;
    static final int PANEL_BORDER = 0x40FFFFFF;
    static final int SURFACE = 0xFF161C24;
    static final int SURFACE_HOT = 0xFF212B38;
    static final int WELL = 0xFF0A0E13;
    static final int ACCENT = 0xFF4CC9F0;
    static final int ACCENT_BG = 0x404CC9F0;
    static final int ACCENT_FILL = 0xC02A7FA0;
    static final int ACCENT_HOT = 0xFF7FDBF5;
    static final int ON_ACCENT = 0xFF04151A;
    static final int TEXT = 0xFFE8EDF5;
    static final int MUTED = 0xFF8B97A8;
    static final int FAINT = 0xFF5A6575;
    static final int GOLD = 0xFFFFC44D;
    static final int OUTLINE = 0x25FFFFFF;
    static final int OUTLINE_HOT = 0x60FFFFFF;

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
