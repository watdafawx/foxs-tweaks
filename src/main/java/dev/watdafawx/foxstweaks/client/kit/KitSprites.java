package dev.watdafawx.foxstweaks.client.kit;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Small-element sprites shared by the kit's widgets: AE2's {@code states.png} icon sheet, its 18x18 slot cell, the
 * vertical button rail and the scroller thumbs, each with an original pixel-mask / bevel fallback for when AE2 is absent
 * or the player forces the opposite polarity (see {@link GuiKitTheme.Skin}).
 *
 * <p>Nothing here bundles AE2 or AE2 Darkmode art. The textures are read from whatever pack the resource manager serves
 * at {@code ae2:*}, which is how the dark pack swaps them in. Every method is only called with an AE2 texture when
 * {@link GuiKitTheme#skin} is {@link GuiKitTheme.Skin#AE2_TEXTURES}, which is only chosen when AE2's own files exist.
 */
public final class KitSprites {
    public static final ResourceLocation STATES = ae2("textures/guis/states.png");
    public static final ResourceLocation CHECKBOX = ae2("textures/guis/checkbox.png");
    public static final ResourceLocation BIG_SCROLLER = ae2Sprite("big_scroller");
    public static final ResourceLocation BIG_SCROLLER_OFF = ae2Sprite("big_scroller_disabled");
    public static final ResourceLocation SMALL_SCROLLER = ae2Sprite("small_scroller");
    public static final ResourceLocation SMALL_SCROLLER_OFF = ae2Sprite("small_scroller_disabled");
    public static final ResourceLocation BUTTON_RAIL = ae2Sprite("vertical_buttons_bg");

    private KitSprites() {
    }

    private static ResourceLocation ae2(String path) {
        return ResourceLocation.fromNamespaceAndPath("ae2", path);
    }

    private static ResourceLocation ae2Sprite(String name) {
        return ResourceLocation.fromNamespaceAndPath("ae2", name);
    }

    /**
     * Icons from AE2's {@code states.png}. {@code (u, v)} is the 16x16 cell in the sheet ({@code u = -1}: no AE2 cell); {@code mask} is the fallback
     * drawn in a single colour, one character per pixel ({@code #} = set).
     */
    public enum Icon {
        ARROW_UP(0, 48, "...#...", "..###..", ".#####.", "#######"),
        ARROW_DOWN(16, 48, "#######", ".#####.", "..###..", "...#..."),
        ARROW_RIGHT(32, 48, "#...", "##..", "###.", "####", "###.", "##..", "#..."),
        ARROW_LEFT(48, 48, "...#", "..##", ".###", "####", ".###", "..##", "...#"),
        CLEAR(96, 0, "##...##", ".##.##.", "..###..", "...#...", "..###..", ".##.##.", "##...##"),
        INVALID(0, 128, "##...##", ".##.##.", "..###..", "...#...", "..###..", ".##.##.", "##...##"),
        VALID(-1, 0, "......##", ".....##.", "#...##..", "##.##...", ".###....", "..#....."),
        LOCKED(144, 0, "..###..", ".#...#.", ".#...#.", "#######", "#######", "###.###", "#######", "#######"),
        UNLOCKED(160, 0, "..###..", ".#...#.", ".#.....", "#######", "#######", "###.###", "#######", "#######"),
        COG(32, 64, "#.###.#", ".#####.", "##...##", "##...##", "##...##", ".#####.", "#.###.#"),
        HELP(176, 0, ".###.", "#...#", "....#", "...#.", "..#..", ".....", "..#..");

        final int u;
        final int v;
        final String[] mask;

        Icon(int u, int v, String... mask) {
            this.u = u;
            this.v = v;
            this.mask = mask;
        }
    }

    /** Draws a 16x16 icon cell at {@code (x, y)}; {@code color} only matters for the fallback mask. */
    public static void drawIcon(GuiGraphics gg, GuiKitTheme theme, Icon icon, int x, int y, int color) {
        // u < 0: AE2 has no such cell (its sheet has no tick mark), so the mask is used on every skin.
        if (theme.skin == GuiKitTheme.Skin.AE2_TEXTURES && icon.u >= 0) {
            // AE2 draws its glyphs about 1 px low inside the cell (measured: arrows sit +1.0 px below the button face centre), so lift them 1 px.
            gg.blit(STATES, x, y - 1, 16, 16, icon.u, icon.v, 16, 16, 256, 256);
            return;
        }
        drawMask(gg, icon.mask, x + (16 - icon.mask[0].length()) / 2, y + (16 - icon.mask.length) / 2, color);
    }

    /** Draws a pixel mask one {@code fill} per run of set pixels. */
    public static void drawMask(GuiGraphics gg, String[] mask, int x, int y, int color) {
        for (int row = 0; row < mask.length; row++) {
            String line = mask[row];
            int col = 0;
            while (col < line.length()) {
                if (line.charAt(col) != '#') {
                    col++;
                    continue;
                }
                int end = col;
                while (end < line.length() && line.charAt(end) == '#')
                    end++;
                gg.fill(x + col, y + row, x + end, y + row + 1, color);
                col = end;
            }
        }
    }

    /** AE2's 18x18 item slot cell: a recessed square, the same one the ME terminals use. */
    public static void drawSlot(GuiGraphics gg, GuiKitTheme theme, int x, int y) {
        if (theme.skin == GuiKitTheme.Skin.AE2_TEXTURES) {
            gg.blit(STATES, x, y, 18, 18, 192, 192, 18, 18, 256, 256);
            return;
        }
        theme.drawInsetFrame(gg, x + 1, y + 1, 16, 16, theme.dark ? 0xFF1E2230 : 0xFF8C91A6);
    }

    /**
     * The backing strip behind a column of icon buttons (AE2's {@code vertical_buttons_bg}, which nine-slices with a
     * 2 px top and 4 px bottom edge). Any width works; it is meant to sit flush against a panel's side.
     */
    public static void drawButtonRail(GuiGraphics gg, GuiKitTheme theme, int x, int y, int w, int h) {
        if (theme.skin == GuiKitTheme.Skin.AE2_TEXTURES) {
            gg.blitSprite(BUTTON_RAIL, x, y, w, h);
            return;
        }
        gg.fill(x, y, x + w, y + h, theme.dark ? 0xFF0E1016 : 0xFF3C3E50);
        gg.fill(x + 1, y + 1, x + w - 1, y + h - 1, theme.panelBg);
        gg.fill(x + 1, y + 1, x + w - 1, y + 2, theme.dividerLight);
        gg.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, theme.dividerDark);
    }
}
