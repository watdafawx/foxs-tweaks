package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The font the hologram editor screens draw their own labels with ({@link HologramEditorPrefs#uiFont()}):
 * <ul>
 *   <li>{@code 0} Minecraft: the game's font, untouched;</li>
 *   <li>{@code 1} Smooth: an installed sans font (Segoe UI, else Java's SansSerif) rasterised by Java2D at the
 *   current GUI scale, so one glyph pixel is one screen pixel and nothing is blurred or blocky;</li>
 *   <li>{@code 2} Unicode: vanilla's {@code minecraft:uniform} (what "Force Unicode Font" uses), thinner pixels.</li>
 * </ul>
 * Only {@link Style#DEFAULT_FONT} is replaced; any other font id (our icon font, a mod's font) still resolves through
 * the game's own font manager. Smooth glyph metrics keep vanilla's frame (baseline at 7, cap height about 7), so the
 * editor layouts, which assume an 8 px line, still fit.
 */
public final class HologramUiFont {
    public static final String[] NAMES = { "Minecraft", "Smooth", "Unicode" };
    public static final String[] SIZES = { "Small", "Normal", "Large" };
    private static final float[] EM = { 9.0F, 10.0F, 11.0F };
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("foxstweaks", "editor_ui");

    @Nullable
    private static FontSet smoothSet;
    @Nullable
    private static Font wrapped;
    private static String key = "";

    private HologramUiFont() {
    }

    /** The font editor screens should use now; {@code base} is the game's font ({@code minecraft.font}). */
    public static Font font(Font base) {
        int kind = HologramEditorPrefs.uiFont();
        if (kind == 0)
            return base;
        Minecraft mc = Minecraft.getInstance();
        int scale = Math.max(1, (int) Math.round(mc.getWindow().getGuiScale()));
        int size = HologramEditorPrefs.uiFontSize();
        String k = kind + "/" + size + "/" + scale + "/" + System.identityHashCode(base);
        if (wrapped != null && k.equals(key))
            return wrapped;
        key = k;
        if (smoothSet != null) {
            smoothSet.close();
            smoothSet = null;
        }
        if (kind == 2) {
            wrapped = new Font(id -> base.getFontSet(id.equals(Style.DEFAULT_FONT) ? Minecraft.UNIFORM_FONT : id), false);
            return wrapped;
        }
        FontSet set = new FontSet(mc.getTextureManager(), ID);
        set.reload(List.of(new GlyphProvider.Conditional(new AwtProvider(EM[Math.max(0, Math.min(2, size))], scale),
                FontOption.Filter.ALWAYS_PASS)), Set.of());
        smoothSet = set;
        wrapped = new Font(id -> id.equals(Style.DEFAULT_FONT) ? set : base.getFontSet(id), false);
        return wrapped;
    }

    /** Drops the cached font (resource reload, or the preference changed); the next {@link #font} rebuilds it. */
    public static void clear() {
        key = "";
        wrapped = null;
        if (smoothSet != null) {
            smoothSet.close();
            smoothSet = null;
        }
    }

    /** Java2D glyphs. Codepoints the main face lacks fall back to the logical "Dialog" font, which chains many. */
    private static final class AwtProvider implements GlyphProvider {
        private final java.awt.Font main;
        private final java.awt.Font fallback;
        private final float oversample;
        private final FontRenderContext frc = new FontRenderContext(null, true, true);

        AwtProvider(float em, int oversample) {
            this.oversample = oversample;
            java.awt.Font f = new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 1);
            if (!"Segoe UI".equalsIgnoreCase(f.getFamily()))
                f = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 1);
            this.main = f.deriveFont(em * oversample);
            this.fallback = new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 1).deriveFont(em * oversample);
        }

        @Nullable
        @Override
        public GlyphInfo getGlyph(int cp) {
            java.awt.Font f = this.main.canDisplay(cp) ? this.main : (this.fallback.canDisplay(cp) ? this.fallback : null);
            if (f == null)
                return null;
            GlyphVector gv = f.createGlyphVector(this.frc, new String(Character.toChars(cp)));
            float adv = (float) gv.getGlyphMetrics(0).getAdvance() / this.oversample;
            // MC adds 1 px of spacing to its bitmap advances; a little of that keeps smooth text from looking cramped
            float advance = Math.max(1.0F, Math.round((adv + 0.35F) * this.oversample) / this.oversample);
            Rectangle2D b = gv.getPixelBounds(this.frc, 0, 0);
            int w = (int) Math.ceil(b.getWidth()) + 2, h = (int) Math.ceil(b.getHeight()) + 2;
            if (b.isEmpty() || w <= 2 || h <= 2)
                return (GlyphInfo.SpaceGlyphInfo) () -> advance;
            int ox = (int) Math.floor(b.getX()) - 1, oy = (int) Math.floor(b.getY()) - 1;
            // Baseline of the drawn glyph sits at MC's baseline (7); oy is negative (above the baseline).
            float bearingLeft = ox / this.oversample;
            float bearingTop = -oy / this.oversample;
            return new GlyphInfo() {
                @Override
                public float getAdvance() {
                    return advance;
                }

                @Override
                public float getShadowOffset() {
                    return 1.0F / AwtProvider.this.oversample * Math.max(1.0F, AwtProvider.this.oversample / 2.0F);
                }

                @Override
                public float getBoldOffset() {
                    return 1.0F / AwtProvider.this.oversample;
                }

                @Override
                public BakedGlyph bake(Function<SheetGlyphInfo, BakedGlyph> baker) {
                    return baker.apply(new SheetGlyphInfo() {
                        @Override
                        public int getPixelWidth() {
                            return w;
                        }

                        @Override
                        public int getPixelHeight() {
                            return h;
                        }

                        @Override
                        public float getOversample() {
                            return AwtProvider.this.oversample;
                        }

                        @Override
                        public float getBearingLeft() {
                            return bearingLeft;
                        }

                        @Override
                        public float getBearingTop() {
                            return bearingTop;
                        }

                        @Override
                        public boolean isColored() {
                            return true;
                        }

                        @Override
                        public void upload(int x, int y) {
                            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
                            var g = img.createGraphics();
                            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
                            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                            g.setColor(java.awt.Color.WHITE);
                            g.drawGlyphVector(gv, -ox, -oy);
                            g.dispose();
                            Raster r = img.getRaster();
                            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
                            for (int py = 0; py < h; py++)
                                for (int px = 0; px < w; px++) {
                                    int a = r.getSample(px, py, 0);
                                    // a touch of gamma so thin stems stay as bright as the bitmap font
                                    a = Math.min(255, (int) (Math.pow(a / 255.0, 0.8) * 255.0 + 0.5));
                                    ni.setPixelRGBA(px, py, (a << 24) | 0xFFFFFF);
                                }
                            ni.upload(0, x, y, 0, 0, w, h, false, true);
                        }
                    });
                }
            };
        }

        @Override
        public IntSet getSupportedGlyphs() {
            IntSet out = new IntOpenHashSet();
            for (int c = 32; c < 0x2E80; c++)
                if (this.main.canDisplay(c))
                    out.add(c);
            return out;
        }
    }
}
