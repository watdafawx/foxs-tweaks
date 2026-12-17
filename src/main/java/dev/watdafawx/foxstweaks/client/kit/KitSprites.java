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
    private static final ResourceLocation CONTROLS = ResourceLocation.fromNamespaceAndPath(dev.watdafawx.foxstweaks.FoxsTweaks.MODID, "textures/gui/kit_controls.png");
    public static final ResourceLocation KIT_ICONS = ResourceLocation.fromNamespaceAndPath(dev.watdafawx.foxstweaks.FoxsTweaks.MODID, "textures/gui/kit_icons_mono.png");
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
        ARROW_UP(6),
        ARROW_DOWN(7),
        ARROW_RIGHT(8),
        ARROW_LEFT(9),
        CLEAR(10),
        INVALID(0, 128, "##...##", ".##.##.", "..###..", "...#...", "..###..", ".##.##.", "##...##"),
        VALID(11, "......##", ".....##.", "#...##..", "##.##...", ".###....", "..#....."),
        LOCKED(12),
        UNLOCKED(13),
        COG(15),
        HELP(14),
        // All except SETTINGS below come from our own kit_icons_mono.png (96x16, one 16 px column each): white and grey glyphs, tinted with the
        // colour passed to drawIcon (the button text colour, so contrast is already handled). Same on every skin.
        SUN(0), MOON(1), SETTINGS(15), STAR(3), STAR_OUTLINE(4), SLIDERS(5);

        final int u;
        final int v;
        final String[] mask;
        /** Column in {@code kit_icons.png}, or -1 for an AE2 cell / mask icon. */
        final int sheet;

        Icon(int u, int v, String... mask) {
            this.u = u;
            this.v = v;
            this.mask = mask;
            this.sheet = -1;
        }

        Icon(int sheet, String... mask) {
            this.u = -1;
            this.v = 0;
            this.mask = mask;
            this.sheet = sheet;
        }

        /** The single-colour fallback glyph, one string per pixel row. */
        public String[] mask() {
            return mask;
        }
    }

    /** Draws a 16x16 icon cell at {@code (x, y)}; {@code color} tints masks and kit sprites. */
    public static void drawIcon(GuiGraphics gg, GuiKitTheme theme, Icon icon, int x, int y, int color) {
        if (icon.sheet >= 0) {

            gg.setColor((color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, 1.0F);
            if (icon.sheet >= 6) {
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
                gg.blit(CONTROLS, x, y, 16, 16, (icon.sheet - 6) * 48, 0, 48, 48, 480, 48);
                com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            } else {
                gg.blit(KIT_ICONS, x, y, icon.sheet * 16, 0, 16, 16, 96, 16);
            }
            gg.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            return;
        }
        if (theme.skin == GuiKitTheme.Skin.AE2_TEXTURES && (icon.u >= 0)) {
            gg.blit(STATES, x, y - 1, icon.u, icon.v, 16, 16, 256, 256);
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
     * The backing strip behind a column of icon buttons (AE2's {@code vertical_buttons_bg}, nine-sliced with a 2 px top and 4 px
     * bottom edge). It is framed on top, left and bottom and open on its RIGHT, so it belongs against the LEFT edge of a panel (as in
     * AE2); on a panel's right edge it would show its open side outward. Use a width of the button size + 6 and buttons 3 px in.
     */
    public static void drawButtonRail(GuiGraphics gg, GuiKitTheme theme, int x, int y, int w, int h) {
        if (theme.skin == GuiKitTheme.Skin.AE2_TEXTURES) {
            gg.blitSprite(BUTTON_RAIL, x, y, w, h);
            return;
        }
        // Framed on top, left and bottom; the right edge is left open to meet the panel.
        gg.fill(x, y, x + w, y + h, theme.dark ? 0xFF0E1016 : 0xFF3C3E50);
        gg.fill(x + 1, y + 1, x + w, y + h - 1, theme.panelBg);
        gg.fill(x + 1, y + 1, x + w, y + 2, theme.dividerLight);
        gg.fill(x + 1, y + 1, x + 2, y + h - 1, theme.dividerLight);
        gg.fill(x + 1, y + h - 3, x + w, y + h - 1, theme.dividerDark);
    }
}
