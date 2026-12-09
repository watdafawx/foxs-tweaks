package dev.watdafawx.foxstweaks.client.toolbox;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Drawing helpers that reuse Create's own toolbox GUI art, by resource id only (no Create class involved), so the Large
 * Toolbox's screen is the original one: same brown panel, same slot squares, same buttons.
 *
 * <p>All coordinates below were measured off Create's 256x256 textures ({@code toolbox.png}, {@code player_inventory.png},
 * {@code widgets.png}, {@code icons.png}). If Create ever repaints them, this is the one place to re-measure.
 */
final class ToolboxGui {
    static final ResourceLocation PANEL = ResourceLocation.fromNamespaceAndPath("create", "textures/gui/toolbox.png");
    static final ResourceLocation PLAYER = ResourceLocation.fromNamespaceAndPath("create", "textures/gui/player_inventory.png");
    static final ResourceLocation WIDGETS = ResourceLocation.fromNamespaceAndPath("create", "textures/gui/widgets.png");
    static final ResourceLocation ICONS = ResourceLocation.fromNamespaceAndPath("create", "textures/gui/icons.png");

    static final int PANEL_W = 188;
    static final int PANEL_H = 171;
    static final int PLAYER_W = 176;
    static final int PLAYER_H = 108;

    // Where the panel's brown interior is (inside its frame and below the title bar, above the bottom bar).
    private static final int INTERIOR_X = 3;
    private static final int INTERIOR_Y = 16;
    private static final int INTERIOR_W = 174;
    private static final int INTERIOR_H = 124;

    /** Icon cells of {@code icons.png} (x, y in 16px cells), see Create's {@code AllIcons}. */
    static final int[] ICON_CONFIRM = {0, 1};
    static final int[] ICON_TOOLBOX = {11, 3};
    static final int[] ICON_GRID = {2, 0};
    static final int[] ICON_TARGET = {3, 0};

    private ToolboxGui() {
    }

    /** The whole panel as Create draws it: with its circle of baked slot squares. */
    static void panel(GuiGraphics g, int x, int y) {
        g.blit(PANEL, x, y, 0, 0, PANEL_W, PANEL_H);
    }

    /** The panel with the circle painted over by plain brown, ready for another arrangement of slots. */
    static void panelWithoutCircle(GuiGraphics g, int x, int y) {
        panel(g, x, y);
        // Tile the interior's checkered brown from a clean corner of the texture; the tile origin shares parity with its
        // destination, so the checker lines up.
        for (int ty = 0; ty < INTERIOR_H; ty += 16) {
            for (int tx = 0; tx < INTERIOR_W; tx += 16) {
                int w = Math.min(16, INTERIOR_W - tx);
                int h = Math.min(16, INTERIOR_H - ty);
                g.blit(PANEL, x + INTERIOR_X + tx, y + INTERIOR_Y + ty, INTERIOR_X, INTERIOR_Y, w, h);
            }
        }
    }

    /** A slot square in Create's style: dark top-left edge, white bottom-right edge, grey inside. */
    static void slotSquare(GuiGraphics g, int x, int y, int size) {
        g.fill(x, y, x + size, y + size, 0xFF373737);
        g.fill(x + 1, y + 1, x + size, y + size, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF8B8B8B);
    }

    /** An 18x18 button the way Create's IconButton draws it. */
    static void iconButton(GuiGraphics g, int x, int y, boolean hovered, boolean down, int[] icon) {
        int u = down && hovered ? 36 : hovered ? 18 : 0;
        g.blit(WIDGETS, x, y, u, 0, 18, 18);
        g.blit(ICONS, x + 1, y + 1, icon[0] * 16, icon[1] * 16, 16, 16);
    }

    /** An 18x18 button with a short text instead of an icon. */
    static void textButton(GuiGraphics g, net.minecraft.client.gui.Font font, int x, int y, boolean hovered, boolean down, String text) {
        int u = down && hovered ? 36 : hovered ? 18 : 0;
        g.blit(WIDGETS, x, y, u, 0, 18, 18);
        g.drawCenteredString(font, text, x + 9, y + 5, 0xFFFFFF);
    }

    static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
