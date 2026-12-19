package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.watdafawx.foxstweaks.client.audio.AudioHub;
import dev.watdafawx.foxstweaks.client.audio.HologramAudioEval;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import net.minecraft.client.gui.GuiGraphics;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.watdafawx.foxstweaks.hologram.HologramTextMarkup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.LineMetrics;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;

/**
 * Drawing for {@link HologramLayer.Kind#TEXT}: signs, neon signs, billboards, news tickers and LED boards.
 *
 * <p>A text layer is baked once (Java2D, on the render thread, the first time it is drawn) into up to three textures:
 * the <b>panel</b> (background pattern, frame, badge, unlit LED dots), the <b>strip</b> (the text, with its glow or
 * outline) and, for a neon sign with broken letters, a second strip holding just those letters. Every frame then only
 * draws a few quads: scrolling is a UV offset on the strip (the texture repeats, so a ticker loops with no seam),
 * flicker, pulse and blink are vertex alpha, a rainbow is vertex colour. Nothing is re-baked while it animates, and
 * the settings are plain string props read with defaults, so a bad value never breaks a hologram.
 */
public final class HologramTextRenderer {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private static final int MAX_PANEL_W = 4096;
    private static final int MAX_PANEL_H = 2048;
    private static final int MAX_STRIP_W = 8192;
    private static final int MAX_STRIP_H = 2048;
    private static final int MAX_CACHE = 64;

    private static final Vector3f TMP_V1 = new Vector3f();
    private static final Vector3f TMP_V2 = new Vector3f();
    private static final Quaternionf TMP_QUAT = new Quaternionf();
    private static final float[] TMP_TS = new float[32];
    private static final float[] TMP_PT = new float[2];

    private HologramTextRenderer() {
    }

    // ================================================================== settings

    private static final int SOLID = 0, GRADIENT = 1, RAINBOW = 2;
    private static final int NONE = 0, LEFT = 1, RIGHT = 2, UP = 3, DOWN = 4, BOUNCE = 5;
    private static final int FX_NONE = 0, FX_BLINK = 1, FX_PULSE = 2, FX_FLICKER = 3, FX_BROKEN = 4, FX_TYPE = 5;
    /** Board animations ({@code banim}): drawn as extra quads over (or, for scroll/rise, instead of) the baked background. */
    private static final int BA_NONE = 0, BA_SHIMMER = 1, BA_SCAN = 2, BA_BREATHE = 3, BA_SCROLL = 4, BA_RISE = 5, BA_CHASE = 6;

    /** Every prop of a text layer, parsed once with clamping and defaults. */
    private static final class Cfg {
        final Map<String, String> p;
        final String[] lines;
        final HologramTextMarkup.Style[][] styles;
        final int lfx;
        final float lfxs, lfxa;
        final String font;
        final boolean bold, italic, neon, shadow, fade, off, lit, sides, slab;
        final float size, glow, edgeW, ls, w, h, speed, gap, fxs, bga, round, pad, framew, mh;
        final int color, color2, edge, fill, align, scroll, fx, bgc, bgc2, framec, badgec, badgetc, matrix, rows, bb, q, mc;
        final String bg, frame, badge, mount;
        /** Fallback built-in font while a custom one loads or when it cannot be had ({@code fontf}). */
        final String fontFallback;
        /** Letter width factor ({@code fsx}: below 1 = condensed, above = wide). */
        final float fsx;
        /** Worn, chipped letters ({@code worn}, 0..1). */
        final float worn;
        /** Letter relief ({@code rel}): 0 flat, 1 emboss (raised), 2 engrave (carved); depth {@code rlf} 0..1. */
        final int relief;
        final float reliefAmt;
        /** Picture background: asset hash ({@code bgimg}, null for none), fit, opacity and darkening. */
        final String bgimg;
        final int bgfit;
        final float bgia, bgdim;
        /** Vertical text: every letter its own row, each source line a column ({@code cellCol}/{@code cellRow}). */
        final boolean stacked;
        final int[] cellCol, cellRow, colLen;
        final int cols, maxRows;
        final int valign, banim;
        final float bas;
        /** Curved text: the angle in radians the widest line bends through (0 = flat; positive = an arch, negative = a smile). */
        final float arc;
        /** Wrap round an object: the radians (up to a full turn) the whole board bends through round a vertical axis at the layer origin. */
        final float wrap;
        /** Hologram finish 0..1: scanlines that crawl up the text, a little see-through, flicker and rare sideways glitches. */
        final float holo;
        /** With a wrap: this many flat panels (3..16) instead of a smooth curve, a blocky glass prism; 0 = smooth. */
        final int facets;
        /** Hologram finish tuning: scanline size multiplier, crawl speed multiplier, glitch burst amount (0 = none). */
        final float hlines, hspeed, hglitch;
        /** Wrapped boards: how bright the panels facing away from the viewer are (their mirrored text), 0..1. */
        final float hback;
        /** Faceted wrap: size of the angled corner panels (fraction of a panel, 0 = sharp corners), and the taper (top wider by this fraction). */
        final float bevel, taper;
        /** Writes the letters into the depth buffer after drawing, so clouds and other late passes do not paint over them. */
        final boolean depth;
        /** Per-line size factor and colour ({@code lsize}/{@code lcolor}, "|"-separated); null when not set. */
        final float[] lsize;
        final int[] lcolor;
        /** Board follows music: 0 off, 1 beat, 2 bass, 3 level. */
        final int bsync;
        /** A Creator thumbnail: no per-letter atlas, so panel + strip are two plain textures. */
        final boolean preview;
        final int totalChars;

        Cfg(HologramLayer layer) {
            this.p = layer.props();
            HologramTextMarkup.Parsed mk = HologramTextMarkup.parse(layer.id());
            int lfxMask = HologramTextMarkup.fxMask(str("lfx", "none"));
            this.matrix = switch (str("matrix", "none")) {
                case "round" -> 1;
                case "square" -> 2;
                default -> 0;
            };
            // An LED board is one row of dots high, so it cannot stack letters.
            this.stacked = this.matrix == 0 && (str("dir", "h").equals("v") || str("dir", "h").equals("vertical"));
            int fxSel = switch (str("fx", "none")) {
                case "blink" -> FX_BLINK;
                case "pulse" -> FX_PULSE;
                case "flicker" -> FX_FLICKER;
                case "broken" -> FX_BROKEN;
                case "type" -> FX_TYPE;
                default -> FX_NONE;
            };
            if (this.stacked) {
                // One cell per character. The window's typing reveal runs left to right, which on a column would show
                // whole columns at once, so typing becomes the per-letter one (top to bottom).
                if (fxSel == FX_TYPE) {
                    fxSel = FX_NONE;
                    lfxMask |= HologramTextMarkup.TYPE;
                }
                List<String> cl = new ArrayList<>();
                List<HologramTextMarkup.Style[]> cs = new ArrayList<>();
                List<Integer> cc = new ArrayList<>(), cr = new ArrayList<>();
                int[] len = new int[mk.lines.length];
                int most = 1;
                for (int j = 0; j < mk.lines.length; j++) {
                    String line = mk.lines[j];
                    len[j] = line.length();
                    most = Math.max(most, line.length());
                    for (int r = 0; r < line.length(); r++) {
                        cl.add(String.valueOf(line.charAt(r)));
                        cs.add(new HologramTextMarkup.Style[] { mk.styles[j][r] });
                        cc.add(j);
                        cr.add(r);
                    }
                }
                this.lines = cl.toArray(String[]::new);
                this.styles = cs.toArray(HologramTextMarkup.Style[][]::new);
                this.cellCol = cc.stream().mapToInt(Integer::intValue).toArray();
                this.cellRow = cr.stream().mapToInt(Integer::intValue).toArray();
                this.colLen = len;
                this.cols = Math.max(1, mk.lines.length);
                this.maxRows = most;
            } else {
                this.lines = mk.lines;
                this.styles = mk.styles;
                this.cellCol = this.cellRow = this.colLen = null;
                this.cols = 1;
                this.maxRows = mk.lines.length;
            }
            this.fx = fxSel;
            this.lfx = lfxMask;
            this.valign = switch (str("valign", "middle")) {
                case "top" -> 0;
                case "bottom" -> 2;
                default -> 1;
            };
            this.banim = switch (str("banim", "none")) {
                case "shimmer" -> BA_SHIMMER;
                case "scan" -> BA_SCAN;
                case "breathe" -> BA_BREATHE;
                case "scroll" -> BA_SCROLL;
                case "rise" -> BA_RISE;
                case "chase" -> BA_CHASE;
                default -> BA_NONE;
            };
            this.bas = num("bas", 1.0F, 0.1F, 6.0F);
            this.lfxs = num("lfxs", 1.0F, 0.1F, 6.0F);
            this.lfxa = num("lfxa", 1.0F, 0.2F, 3.0F);
            String rawFont = p.get("font");
            rawFont = rawFont == null || rawFont.isBlank() ? "sans" : rawFont.trim();
            this.font = HologramFonts.isCustom(rawFont) ? rawFont : rawFont.toLowerCase(Locale.ROOT);
            String ff = str("fontf", "sans");
            this.fontFallback = HologramFonts.isCustom(ff) || ff.equals("mc") ? "sans" : ff;
            this.fsx = num("fsx", 1.0F, 0.5F, 2.0F);
            this.worn = num("worn", 0.0F, 0.0F, 1.0F);
            this.relief = switch (str("rel", "none")) {
                case "emboss" -> 1;
                case "engrave" -> 2;
                default -> 0;
            };
            this.reliefAmt = num("rlf", 0.6F, 0.0F, 1.0F);
            String img = p.get("bgimg");
            this.bgimg = img != null && dev.watdafawx.foxstweaks.hologram.asset.AssetFrames.validId(img.trim()) ? img.trim() : null;
            this.bgfit = switch (str("bgfit", "cover")) {
                case "contain" -> 1;
                case "stretch" -> 2;
                case "tile" -> 3;
                default -> 0;
            };
            this.bgia = num("bgia", 1.0F, 0.0F, 1.0F);
            this.bgdim = num("bgdim", 0.0F, 0.0F, 0.9F);
            this.bold = flag("b", true);
            this.italic = flag("i", false);
            this.neon = flag("neon", false);
            this.shadow = flag("shadow", false);
            this.fade = flag("fade", true);
            this.off = flag("off", true);
            this.lit = flag("lit", false);
            this.sides = flag("sides", false);
            this.slab = flag("slab", false);
            this.size = num("size", 0.5F, 0.1F, 4.0F);
            this.glow = num("glow", 0.0F, 0.0F, 1.0F);
            this.edgeW = num("edgew", 0.03F, 0.0F, 0.2F);
            this.ls = num("ls", 1.0F, 0.8F, 2.0F);
            this.w = num("w", 0.0F, 0.0F, 24.0F);
            this.h = num("h", 0.0F, 0.0F, 12.0F);
            this.speed = num("speed", 1.0F, 0.05F, 12.0F);
            this.gap = num("gap", 1.0F, 0.0F, 8.0F);
            this.fxs = num("fxs", 1.0F, 0.1F, 8.0F);
            this.bga = num("bga", 1.0F, 0.0F, 1.0F);
            this.round = num("round", 0.0F, 0.0F, 0.6F);
            this.pad = num("pad", 0.15F, 0.0F, 1.0F);
            this.frame = str("frame", "none");
            this.framew = num("framew", this.frame.equals("marquee") ? 0.13F : 0.06F, 0.01F, 0.4F);
            this.mh = num("mh", 1.0F, 0.0F, 6.0F);
            this.color = rgb("color", 0xFFFFFF);
            this.color2 = rgb("color2", 0xFF2AA0);
            this.edge = p.containsKey("edge") && !p.get("edge").isBlank() ? rgb("edge", 0) : -1;
            this.fill = switch (str("fill", "solid")) {
                case "gradient" -> GRADIENT;
                case "rainbow" -> RAINBOW;
                default -> SOLID;
            };
            this.align = switch (str("align", "center")) {
                case "left" -> 0;
                case "right" -> 2;
                default -> 1;
            };
            this.scroll = switch (str("scroll", "none")) {
                case "left" -> LEFT;
                case "right" -> RIGHT;
                case "up" -> UP;
                case "down" -> DOWN;
                case "bounce" -> BOUNCE;
                default -> NONE;
            };
            this.bg = str("bg", "none");
            this.bgc = rgb("bgc", 0x202020);
            this.bgc2 = rgb("bgc2", 0x000000);
            this.framec = rgb("framec", 0xC8C8C8);
            String bd = p.get("badge");
            this.badge = bd == null ? "" : bd.trim();
            this.badgec = rgb("badgec", 0xD01818);
            this.badgetc = p.containsKey("badgetc") ? rgb("badgetc", 0xFFFFFF) : -1;
            this.rows = (int) num("rows", 9, 5, 24);
            this.bb = switch (str("bb", "fixed")) {
                case "face" -> 1;
                case "facey" -> 2;
                default -> 0;
            };
            this.q = (int) num("q", 3, 1, 4);
            this.mount = str("mount", "none");
            this.mc = rgb("mc", 0x5A3A1A);
            this.preview = flag("_pv", false);
            this.arc = this.stacked || this.matrix != 0 ? 0.0F : num("arc", 0.0F, -300.0F, 300.0F) * Mth.DEG_TO_RAD;
            this.wrap = this.preview ? 0.0F : num("wrap", 0.0F, 0.0F, 360.0F) * Mth.DEG_TO_RAD;
            this.holo = this.preview ? 0.0F : num("holo", 0.0F, 0.0F, 1.0F);
            int fc = (int) num("facets", 0.0F, 0.0F, 16.0F);
            this.facets = fc >= 3 ? fc : 0;
            this.hlines = num("hlines", 1.0F, 0.4F, 6.0F);
            this.hspeed = num("hspeed", 1.0F, 0.0F, 4.0F);
            this.hglitch = num("hglitch", 1.0F, 0.0F, 1.0F);
            this.hback = num("hback", 0.35F, 0.0F, 1.0F);
            this.depth = flag("depth", true);
            this.bevel = num("bevel", 0.0F, 0.0F, 0.45F);
            this.taper = num("taper", 0.0F, -0.8F, 0.8F);
            this.bsync = switch (str("bsync", "none")) {
                case "beat" -> 1;
                case "bass" -> 2;
                case "level" -> 3;
                default -> 0;
            };
            float[] ls = null;
            int[] lc = null;
            if (!this.stacked && this.matrix == 0) {
                String sz = p.get("lsize"), cl = p.get("lcolor");
                if (sz != null && !sz.isBlank()) {
                    String[] parts = sz.split("\\|", -1);
                    ls = new float[this.lines.length];
                    for (int i = 0; i < ls.length; i++) {
                        ls[i] = 1.0F;
                        if (i < parts.length) {
                            try {
                                float f = Float.parseFloat(parts[i].trim());
                                if (Float.isFinite(f))
                                    ls[i] = Mth.clamp(f, 0.3F, 3.0F);
                            } catch (NumberFormatException ignored) {
                                // keep 1
                            }
                        }
                    }
                }
                if (cl != null && !cl.isBlank()) {
                    String[] parts = cl.split("\\|", -1);
                    lc = new int[this.lines.length];
                    for (int i = 0; i < lc.length; i++) {
                        lc[i] = -1;
                        if (i < parts.length && !parts[i].isBlank()) {
                            try {
                                String s = parts[i].trim();
                                lc[i] = Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF;
                            } catch (NumberFormatException ignored) {
                                // keep the layer colour
                            }
                        }
                    }
                }
            }
            this.lsize = ls;
            this.lcolor = lc;
            int chars = 0;
            for (String line : this.lines)
                chars += line.length();
            this.totalChars = Math.max(1, chars);
        }

        float lineMul(int i) {
            return this.lsize == null || i >= this.lsize.length ? 1.0F : this.lsize[i];
        }

        String str(String key, String def) {
            String v = p.get(key);
            return v == null || v.isBlank() ? def : v.trim().toLowerCase(Locale.ROOT);
        }

        float num(String key, float def, float min, float max) {
            String v = p.get(key);
            if (v == null)
                return def;
            try {
                float f = Float.parseFloat(v.trim());
                return Float.isFinite(f) ? Mth.clamp(f, min, max) : def;
            } catch (NumberFormatException e) {
                return def;
            }
        }

        boolean flag(String key, boolean def) {
            String v = p.get(key);
            if (v == null)
                return def;
            v = v.trim();
            return v.equals("1") || v.equalsIgnoreCase("true") || v.equalsIgnoreCase("on");
        }

        int rgb(String key, int def) {
            String v = p.get(key);
            if (v == null)
                return def;
            try {
                String s = v.trim();
                if (s.startsWith("#"))
                    s = s.substring(1);
                return Integer.parseInt(s, 16) & 0xFFFFFF;
            } catch (NumberFormatException e) {
                return def;
            }
        }

        int ppb() {
            return switch (q) {
                case 1 -> 64;
                case 2 -> 96;
                case 4 -> 192;
                default -> 128;
            };
        }
    }

    // ================================================================== cache

    /** One baked text layer: texture ids plus every size the per-frame drawing needs (all in blocks). */
    private static final class Baked {
        Cfg cfg;
        ResourceLocation panel, strip, flick;
        float glowPad, gsh; // the glow texture is this much (blocks) taller above and below the strip, so the bloom is never cut flat
        int glowPxH;
        ResourceLocation glow, glowFlick; // the bloom, baked apart from the letters and drawn additively under them
        ResourceLocation base, marks; // a moving background: base fill + repeating pattern (panel then has no bg)
        float tileW, tileH, radius;
        float pw, ph;          // whole panel
        float wx, wy, iw, ih;  // the text window inside it (from the panel's bottom-left)
        float sw, sh;          // strip texture size
        float tx0, tx1;        // where the text spans inside an unscrolled strip (for the typing effect)
        float cell;            // LED cell size, 0 when not a matrix
        float lift;            // how far posts raise the panel off the layer origin
        float[] bulbs = new float[0]; // marquee bulbs, x,y pairs from the panel's bottom-left
        float bulbSize;
        // Per-letter drawing (only when some letter has a motion effect): one rect of the strip per visible letter.
        int gn, gtotal;
        float[] gx0, gx1, gy0, gy1; // blocks, from the strip's top-left
        float[] gu0, gu1;           // each letter's u range in its texture (its own atlas cell, or its strip slice)
        int[] gfx, gord;            // effect mask and letter number (spaces count) of each rect
        int[] gmirror;              // the rect on the front that sits in the same column as this one on the back
        float arc;                  // radians the text bends through (0 = flat)
        int panelPxW, panelPxH, stripPxW, stripPxH; // texture sizes, for the Creator thumbnails
        /** Drawn with a stand-in (a font still downloading, a picture still loading): re-bake once {@link #gen} moves. */
        boolean pending;
        int gen;
        float[][] slices;
    }

    /** Moves whenever a font or a background picture that a bake may have waited for arrives. */
    private static int assetGen() {
        return HologramFonts.generation() * 31 + pictureGen;
    }

    private static int pictureGen;
    /** Set while baking when something was not ready yet. Bakes run on the render thread only. */
    private static boolean bakePending;
    private static float bakeStretch = 1.0F;
    private static String bakeFallback = "sans";

    private static final Map<String, Baked> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static final Map<HologramLayer, Baked> FAST = new IdentityHashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static int serial;

    private static final Map<String, Baked> PREVIEWS = new LinkedHashMap<>(16, 0.75F, true);

    /**
     * A still thumbnail of a look (the Creator's look grid): the preset baked small with every motion off, drawn as
     * two GUI blits (board, then text) fitted into the box and centred. Cached per look; nothing when it cannot bake.
     */
    public static void drawPreview(GuiGraphics g, String preset, int x, int y, int w, int h) {
        drawPreview(g, preset, Map.of(), x, y, w, h);
    }

    /**
     * {@link #drawPreview(GuiGraphics, String, int, int, int, int)} with {@code extra} props laid over the look, e.g.
     * the layer's own background picture, so a tile shows what applying the look would really give.
     */
    public static void drawPreview(GuiGraphics g, String preset, Map<String, String> extra, int x, int y, int w, int h) {
        String key = extra.isEmpty() ? preset : preset + "\u0001" + new java.util.TreeMap<>(extra);
        drawPreviewKeyed(g, key, () -> {
            Map<String, String> m = new LinkedHashMap<>(HologramText.preset(preset));
            for (String k : PREVIEW_DROP)
                m.remove(k);
            m.putAll(extra);
            return m;
        }, HologramText.sampleFor(preset), x, y, w, h);
    }

    /**
     * A thumbnail of arbitrary props with the given text (the Creator's part galleries: one board, frame or shape at a time
     * on the layer's own letters). Same pipeline and cache as the look thumbnails.
     */
    public static void drawPropsPreview(GuiGraphics g, Map<String, String> props, String text, int x, int y, int w, int h) {
        String key = "p\u0001" + new java.util.TreeMap<>(props) + "\u0001" + text;
        drawPreviewKeyed(g, key, () -> {
            Map<String, String> m = new LinkedHashMap<>(props);
            for (String k : PREVIEW_DROP)
                m.remove(k);
            return m;
        }, text, x, y, w, h);
    }

    /** Motion and size props a still thumbnail must not carry. */
    private static final String[] PREVIEW_DROP = { "lfx", "scroll", "fx", "banim", "mount", "w", "h", "arc", "badge" };
    /** Thumbnails baked in the current GUI tick: a gallery of dozens fills in over a few ticks instead of freezing one frame. */
    private static long previewTick = -1;
    private static int previewBakes;

    private static void drawPreviewKeyed(GuiGraphics g, String key, java.util.function.Supplier<Map<String, String>> props, String text,
                                         int x, int y, int w, int h) {
        Baked b = PREVIEWS.get(key);
        if (b != null && b.pending && b.gen != assetGen()) {
            release(Minecraft.getInstance().getTextureManager(), b);
            PREVIEWS.remove(key);
            b = null;
        }
        if (b == null) {
            if (FAILED.contains("pv:" + key))
                return;
            long tick = Minecraft.getInstance().gui.getGuiTicks();
            if (tick != previewTick) {
                previewTick = tick;
                previewBakes = 0;
            }
            if (previewBakes >= 3)
                return; // over this tick's budget: the tile stays empty until a later frame
            previewBakes++;
            try {
                Map<String, String> m = props.get();
                m.put("q", "1");
                m.put("_pv", "1");
                String first = HologramTextMarkup.strip(text);
                if (!m.containsKey("lsize")) {
                    int nl = first.indexOf("\\n");
                    if (nl > 0)
                        first = first.substring(0, nl);
                }
                // Cut each line on its own: a cut across "\n" (per-line looks keep every line) left a literal "\".
                String[] parts = first.split("\\\\n", -1);
                for (int i = 0; i < parts.length; i++)
                    if (parts[i].length() > 14)
                        parts[i] = parts[i].substring(0, 14).trim();
                first = String.join("\\n", parts);
                if (first.isBlank())
                    first = "Aa";
                b = bake(new Cfg(HologramLayer.text(first, m, 0.0F)), 64, 0);
            } catch (Exception | LinkageError e) {
                FAILED.add("pv:" + key);
                return;
            }
            PREVIEWS.put(key, b);
            if (PREVIEWS.size() > 160) {
                var it = PREVIEWS.entrySet().iterator();
                release(Minecraft.getInstance().getTextureManager(), it.next().getValue());
                it.remove();
            }
        }
        float s = Math.min(w / b.pw, h / b.ph);
        float dw = b.pw * s, dh = b.ph * s;
        float ox = x + (w - dw) / 2.0F, oy = y + (h - dh) / 2.0F;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        if (b.panel != null)
            g.blit(b.panel, Math.round(ox), Math.round(oy), Math.max(1, Math.round(dw)), Math.max(1, Math.round(dh)),
                    0.0F, 0.0F, b.panelPxW, b.panelPxH, b.panelPxW, b.panelPxH);
        if (b.glow != null) {
            float gx = ox + b.wx * s, gy = oy + (b.ph - b.wy - b.ih - b.glowPad) * s;
            g.blit(b.glow, Math.round(gx), Math.round(gy), Math.max(1, Math.round(b.iw * s)), Math.max(1, Math.round((b.ih + 2.0F * b.glowPad) * s)),
                    0.0F, 0.0F, b.stripPxW, b.glowPxH, b.stripPxW, b.glowPxH);
        }
        if (b.strip != null) {
            // the strip covers the text window: wx/wy from the board's bottom-left
            float sx = ox + b.wx * s, sy = oy + (b.ph - b.wy - b.ih) * s;
            g.blit(b.strip, Math.round(sx), Math.round(sy), Math.max(1, Math.round(b.iw * s)), Math.max(1, Math.round(b.ih * s)),
                    0.0F, 0.0F, b.stripPxW, b.stripPxH, b.stripPxW, b.stripPxH);
        }
        RenderSystem.disableBlend();
    }

    private static BufferedImage devStrip;
    private static boolean devCapturing;

    /** Dev check only: bakes {@code layer} fresh (nothing cached) and returns the text strip's pixels, or null. */
    public static BufferedImage devBakeStrip(HologramLayer layer, int ppb) {
        devStrip = null;
        devCapturing = true;
        try {
            Baked b = bake(new Cfg(layer), ppb, 0);
            release(Minecraft.getInstance().getTextureManager(), b);
        } finally {
            devCapturing = false;
        }
        BufferedImage out = devStrip;
        devStrip = null;
        return out;
    }

    public static void clear() {
        HologramMcFont.clear();
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        for (Baked b : CACHE.values())
            release(tm, b);
        CACHE.clear();
        for (Baked b : PREVIEWS.values())
            release(tm, b);
        PREVIEWS.clear();
        FAST.clear();
        FAILED.clear();
    }

    private static void release(TextureManager tm, Baked b) {
        if (b.panel != null)
            tm.release(b.panel);
        if (b.strip != null)
            tm.release(b.strip);
        if (b.flick != null)
            tm.release(b.flick);
        if (b.glow != null)
            tm.release(b.glow);
        if (b.glowFlick != null)
            tm.release(b.glowFlick);
        if (b.base != null)
            tm.release(b.base);
        if (b.marks != null)
            tm.release(b.marks);
    }

    private static Baked baked(HologramLayer layer) {
        Baked fast = FAST.get(layer);
        if (fast != null && !(fast.pending && fast.gen != assetGen()))
            return fast;
        String key = layer.id() + "\u0001" + new TreeMap<>(layer.props());
        Baked b = CACHE.get(key);
        if (b != null && b.pending && b.gen != assetGen()) { // the font or picture it waited for has arrived (or failed)
            release(Minecraft.getInstance().getTextureManager(), b);
            CACHE.remove(key);
            FAST.clear();
            b = null;
        }
        if (b == null) {
            if (FAILED.contains(key))
                return null;
            try {
                Cfg c = new Cfg(layer);
                b = bake(c, c.ppb(), 0);
            } catch (Exception | LinkageError e) {
                FAILED.add(key);
                com.mojang.logging.LogUtils.getLogger().warn("Text hologram failed to bake", e);
                return null;
            }
            CACHE.put(key, b);
            TextureManager tm = Minecraft.getInstance().getTextureManager();
            while (CACHE.size() > MAX_CACHE) {
                var it = CACHE.entrySet().iterator();
                Baked evicted = it.next().getValue();
                release(tm, evicted);
                it.remove();
                FAST.values().removeIf(v -> v == evicted);
            }
        }
        if (FAST.size() > 128)
            FAST.clear();
        FAST.put(layer, b);
        return b;
    }

    // ================================================================== baking

    private static Set<String> families;

    private static boolean has(String family) {
        if (family.equals("SansSerif") || family.equals("Serif") || family.equals("Monospaced") || family.equals("Dialog"))
            return true;
        if (families == null) {
            families = new HashSet<>();
            try {
                families.addAll(java.util.Arrays.asList(
                        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            } catch (Throwable ignored) {
                // no fonts listed: the logical fonts above still work
            }
        }
        return families.contains(family);
    }

    private static Font font(String key, boolean bold, boolean italic, float px) {
        if (HologramFonts.isCustom(key)) {
            Font base = HologramFonts.get(key, bold);
            if (base == null) {
                if (HologramFonts.pending(key))
                    bakePending = true;
                return font(bakeFallback, bold, italic, px);
            }
            boolean realBold = bold && HologramFonts.hasBold(key);
            int style = (bold && !realBold ? Font.BOLD : Font.PLAIN) | (italic ? Font.ITALIC : 0);
            Font f = base.deriveFont(style, px);
            return bakeStretch != 1.0F ? f.deriveFont(java.awt.geom.AffineTransform.getScaleInstance(bakeStretch, 1.0)) : f;
        }
        if (key.equals("mc"))
            return HologramMcFont.create(font("sans", bold, italic, px), px, bold, italic);
        String[] names = switch (key) {
            case "block" -> new String[] { "Impact", "Arial Black", "Bahnschrift", "SansSerif" };
            case "serif" -> new String[] { "Georgia", "Times New Roman", "Serif" };
            case "mono" -> new String[] { "Consolas", "Courier New", "Monospaced" };
            case "script" -> new String[] { "Segoe Script", "Brush Script MT", "Lucida Handwriting", "Serif" };
            case "round" -> new String[] { "Segoe UI", "Verdana", "SansSerif" };
            case "led" -> new String[] { "Verdana", "Tahoma", "SansSerif" };
            // thinned to a centre line and redrawn as a glass tube, so a plain, open letterform reads best
            case "tube" -> new String[] { "Arial Rounded MT Bold", "Segoe UI", "Verdana", "SansSerif" };
            default -> new String[] { "Segoe UI", "Arial", "SansSerif" };
        };
        String name = "SansSerif";
        for (String n : names) {
            if (has(n)) {
                name = n;
                break;
            }
        }
        // Impact is already heavy; a synthetic bold on top of it smears.
        boolean heavy = name.equals("Impact") || name.equals("Arial Black") || key.equals("tube");
        int style = (bold && !heavy ? Font.BOLD : Font.PLAIN) | (italic ? Font.ITALIC : 0);
        Font f = new Font(name, style, 1).deriveFont(px);
        return bakeStretch != 1.0F && !key.equals("led") ? f.deriveFont(java.awt.geom.AffineTransform.getScaleInstance(bakeStretch, 1.0)) : f;
    }

    private static final class Line {
        GlyphVector gv;
        HologramMcFont.Laid mc; // the game's own font: shapes laid out by HologramMcFont instead of AWT
        float w;
        int first, n;

        boolean has() {
            return gv != null || mc != null;
        }

        /** Glyph {@code k}, placed where it sits in the line. */
        Shape glyph(int k) {
            return mc != null ? mc.glyphs[k] : gv.getGlyphOutline(k);
        }

        /** Where glyph {@code k} starts along the line. */
        float glyphX(int k) {
            return mc != null ? mc.x[k] : (float) gv.getGlyphLogicalBounds(k).getBounds2D().getMinX();
        }

        Shape outline() {
            return mc != null ? mc.outline : gv.getOutline();
        }
    }

    /** {ascent, descent} of a font in the bake's pixels. */
    private static float[] metrics(Font f, FontRenderContext frc) {
        if (f instanceof HologramMcFont.McFont m)
            return new float[] { m.ascent(), m.descent() };
        LineMetrics lm = f.getLineMetrics("Hg", frc);
        return new float[] { lm.getAscent(), lm.getDescent() };
    }

    private static Line layoutOne(String s, Font f, FontRenderContext frc) {
        Line l = new Line();
        if (f instanceof HologramMcFont.McFont m) {
            if (!s.isEmpty()) {
                l.mc = HologramMcFont.layout(s, m, frc);
                l.w = l.mc.w;
                l.n = l.mc.glyphs.length;
            }
            return l;
        }
        if (!s.isEmpty()) {
            char[] ch = s.toCharArray();
            try {
                l.gv = f.layoutGlyphVector(frc, ch, 0, ch.length, Font.LAYOUT_LEFT_TO_RIGHT);
            } catch (RuntimeException e) {
                l.gv = f.createGlyphVector(frc, s);
            }
            l.w = (float) l.gv.getLogicalBounds().getWidth();
            l.n = l.gv.getNumGlyphs();
        }
        return l;
    }

    private static Line[] layout(String[] src, Font f, FontRenderContext frc) {
        Line[] lines = new Line[src.length];
        int g = 0;
        for (int i = 0; i < lines.length; i++) {
            lines[i] = layoutOne(src[i], f, frc);
            lines[i].first = g;
            g += lines[i].n;
        }
        return lines;
    }

    private static List<Path2D.Float> shapes(Line[] lines, float[] xs, float[] baselines, IntPredicate keep) {
        List<Path2D.Float> out = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            Line l = lines[i];
            if (!l.has())
                continue;
            Path2D.Float path = new Path2D.Float();
            AffineTransform at = AffineTransform.getTranslateInstance(xs[i], baselines[i]);
            for (int k = 0; k < l.n; k++)
                if (keep.test(l.first + k))
                    path.append(at.createTransformedShape(l.glyph(k)), false);
            out.add(path);
        }
        return out;
    }

    private static float alignOff(int align, float room) {
        return align == 0 ? 0.0F : align == 1 ? room * 0.5F : room;
    }

    private static Color col(int rgb, float a) {
        return new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, Mth.clamp(Math.round(a * 255.0F), 0, 255));
    }

    private static int lerpRgb(int a, int b, float t) {
        int r = Math.round(Mth.lerp(t, a >> 16 & 255, b >> 16 & 255));
        int g = Math.round(Mth.lerp(t, a >> 8 & 255, b >> 8 & 255));
        int bl = Math.round(Mth.lerp(t, a & 255, b & 255));
        return r << 16 | g << 8 | bl;
    }

    private static float luminance(int rgb) {
        return (0.299F * (rgb >> 16 & 255) + 0.587F * (rgb >> 8 & 255) + 0.114F * (rgb & 255)) / 255.0F;
    }

    private static void aa(Graphics2D g, boolean on) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, on ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    private static Baked bake(Cfg c, int ppb, int tries) {
        bakePending = false;
        bakeStretch = c.fsx;
        bakeFallback = c.fontFallback;
        int genAtStart = assetGen();
        boolean mat = c.matrix != 0;
        int rows = c.rows;
        float fontPx = mat ? rows * 0.82F : c.size * ppb * 0.84F;
        Font f = font(mat ? "led" : c.font, mat || c.bold, c.italic, fontPx);
        FontRenderContext frc = new FontRenderContext(null, !mat, !mat);
        float[] lm = metrics(f, frc);
        float asc = lm[0], desc = lm[1];
        float lineHD = mat ? rows : c.size * ppb * c.ls;      // line pitch in font units (dots for a matrix)
        Line[] lines;
        // Per-line sizes: each line its own font, ascent and pitch (a title over a subtitle).
        float[] lAsc = null, lDesc = null, lPitch = null;
        if (c.lsize != null) {
            lines = new Line[c.lines.length];
            lAsc = new float[lines.length];
            lDesc = new float[lines.length];
            lPitch = new float[lines.length];
            int g0 = 0;
            for (int i = 0; i < lines.length; i++) {
                float mul = c.lineMul(i);
                Font fi = font(c.font, c.bold, c.italic, fontPx * mul);
                float[] li = metrics(fi, frc);
                lAsc[i] = li[0];
                lDesc[i] = li[1];
                lPitch[i] = lineHD * mul;
                lines[i] = layoutOne(c.lines[i], fi, frc);
                lines[i].first = g0;
                g0 += lines[i].n;
            }
        } else {
            lines = layout(c.lines, f, frc);
        }
        // Per-glyph look (tags and the layer-wide letter effect). Only when every glyph is exactly one character, so a
        // ligature or surrogate pair can never shift the styles onto the wrong letters.
        int totalGlyphs = 0;
        boolean aligned = !mat;
        for (int i = 0; i < lines.length; i++) {
            totalGlyphs += lines[i].n;
            if (lines[i].n != c.lines[i].length())
                aligned = false;
        }
        int[] gcol = null, gedge = null, gfx = null;
        if (aligned && totalGlyphs > 0) {
            gcol = new int[totalGlyphs];
            gedge = new int[totalGlyphs];
            gfx = new int[totalGlyphs];
            for (int i = 0; i < lines.length; i++) {
                for (int k = 0; k < lines[i].n; k++) {
                    HologramTextMarkup.Style st = c.styles[i][k];
                    int gi = lines[i].first + k;
                    gfx[gi] = st.fx() | c.lfx;
                    int lineCol = c.lcolor != null && i < c.lcolor.length && c.lcolor[i] >= 0 ? c.lcolor[i] : c.color;
                    gcol[gi] = (gfx[gi] & (HologramTextMarkup.RAINBOW | HologramTextMarkup.FIRE)) != 0 ? 0xFFFFFF : st.color() >= 0 ? st.color() : lineCol;
                    gedge[gi] = st.edge() >= 0 ? st.edge() : c.edge;
                }
            }
        }
        float textWD = 1.0F;
        float colW = 1.0F, colGap = 0.0F;
        if (c.stacked) {
            for (Line l : lines)
                colW = Math.max(colW, l.w);
            colGap = c.size * ppb * 0.3F;
            textWD = c.cols * colW + (c.cols - 1) * colGap;
        } else {
            for (Line l : lines)
                textWD = Math.max(textWD, l.w);
        }
        float textHD = c.maxRows * lineHD;
        float maxMul = 1.0F;
        if (lPitch != null) {
            textHD = 0.0F;
            for (int i = 0; i < lPitch.length; i++) {
                textHD += lPitch[i];
                maxMul = Math.max(maxMul, c.lineMul(i));
            }
        }
        // Curved text: the widest line bends through the arc on a circle of radius textWD / arc. Its ends drop (or, for a
        // smile, rise) by the sagitta, and the letters lean, so the window grows by that plus a letter's lean.
        float sagD = 0.0F;
        boolean arcOn = c.arc != 0.0F && !c.preview && c.scroll == NONE && c.fx != FX_BROKEN && c.fx != FX_TYPE && gfx != null;
        if (arcOn) {
            float rad = textWD / Math.abs(c.arc);
            // the end letters' centres sit about half a letter in from the arc's end, so they drop less than the full arc
            float half = Math.max(0.0F, Math.abs(c.arc) * 0.5F * (1.0F - 0.6F * lineHD / Math.max(1.0F, textWD)));
            sagD = rad * (1.0F - (float) Math.cos(Math.min(half, (float) Math.PI))) + lineHD * (float) Math.sin(Math.min(half, (float) Math.PI / 2)) * 0.3F;
        }

        boolean glowing = !mat && (c.glow > 0.0F || c.neon || c.font.equals("tube"));
        int haloR = (int) Mth.clamp(fontPx * maxMul * 0.24F, 3.0F, 48.0F);
        // the bloom reaches about 2.6 radii from a stroke (see bloom), so the cell/strip margin has to hold that or the glow is cut flat
        int marg = mat ? 0 : glowing ? Math.round(haloR * 2.7F) + 2 : (c.edge >= 0 ? Math.round(c.edgeW * ppb) : 0) + 2;
        float margB = marg / (float) ppb;

        int cellPx = mat ? Math.max(3, Math.round(c.size * ppb / rows)) : 0;
        float cellB = mat ? cellPx / (float) ppb : 0.0F;

        boolean horiz = c.scroll == LEFT || c.scroll == RIGHT || c.scroll == BOUNCE;
        boolean vertical = c.scroll == UP || c.scroll == DOWN;

        float textWB = mat ? textWD * cellB : textWD / ppb;
        float textHB = mat ? textHD * cellB : textHD / ppb;
        float iwB = c.w > 0.0F ? c.w : horiz ? 6.0F : textWB + 2.0F * margB;
        if (horiz && !mat && c.wrap >= 6.1F && c.scroll != BOUNCE) {
            // A scrolling full ring must hold a whole number of copies of the text, or the seam behind the object shows a
            // cut word. The width the layer asked for (or 6) is rounded to that.
            float period = textWB + 2.0F * margB + c.gap;
            iwB = Math.max(1, Math.round(iwB / Math.max(0.1F, period))) * period;
        }
        float ihB = c.h > 0.0F ? c.h : (vertical ? Math.min(textHB, c.size * c.ls * 3.0F) : textHB) + 0.02F + sagD / ppb;
        if (mat) {
            iwB = Math.max(cellB, (float) Math.floor(iwB / cellB) * cellB);
            ihB = rows * cellB;
        }

        // Badge (the fixed label on the left of a ticker).
        float badgeFont = (mat ? c.size * 0.5F : c.size * 0.62F) * ppb;
        Font bf = font(c.font.equals("block") ? "sans" : c.font, true, false, badgeFont);
        float badgeTextPx = 0.0F;
        float slantB = 0.0F;
        float bwB = 0.0F;
        Line badgeLine = null;
        if (!c.badge.isEmpty()) {
            badgeLine = layoutOne(c.badge, bf, frc);
            badgeTextPx = badgeLine.w;
            slantB = ihB * 0.16F;
            bwB = badgeTextPx / ppb + 0.3F + slantB;
        }

        float framePad = c.frame.equals("none") ? 0.0F : c.framew * (c.frame.equals("tube") ? 1.8F : 1.2F);
        float padB = c.pad + framePad;
        float wxB = padB + (bwB > 0.0F ? bwB + 0.1F : 0.0F);
        float pwB = wxB + iwB + padB;
        float phB = ihB + 2.0F * padB;
        float lift = c.mount.equals("post") || c.mount.equals("posts") ? c.mh : 0.0F;

        if ((pwB * ppb > MAX_PANEL_W || phB * ppb > MAX_PANEL_H) && ppb > 12 && tries < 4)
            return bake(c, Math.max(12, (int) (ppb * Math.min(MAX_PANEL_W / (pwB * ppb), MAX_PANEL_H / (phB * ppb)) * 0.97F)), tries + 1);

        int iwPx = Math.round(iwB * ppb);
        int ihPx = Math.round(ihB * ppb);
        int panelW = Math.max(4, Math.round(pwB * ppb));
        int panelH = Math.max(4, Math.round(phB * ppb));

        // Strip size in pixels.
        int maskW = (int) Math.ceil(textWD) + 2;
        int maskH = lines.length * rows;
        int stripW, stripH;
        int gapPx = Math.max(0, Math.round(c.gap * ppb));
        int gapCells = mat ? Math.max(0, Math.round(c.gap / Math.max(0.001F, cellB))) : 0;
        if (mat) {
            int wc = Math.max(1, iwPx / cellPx);
            int sc = (c.scroll == LEFT || c.scroll == RIGHT) ? maskW + gapCells : c.scroll == BOUNCE ? Math.max(maskW, wc) : wc;
            int sr = vertical ? maskH + gapCells : rows;
            stripW = sc * cellPx;
            stripH = sr * cellPx;
        } else if (c.scroll == LEFT || c.scroll == RIGHT) {
            stripW = (int) Math.ceil(textWD + 2 * marg) + gapPx;
            stripH = ihPx;
        } else if (c.scroll == BOUNCE) {
            stripW = Math.max((int) Math.ceil(textWD + 2 * marg), iwPx);
            stripH = ihPx;
        } else if (vertical) {
            stripW = iwPx;
            stripH = (int) Math.ceil(textHD + 2 * marg) + gapPx;
        } else {
            stripW = iwPx;
            stripH = ihPx;
        }
        if ((stripW > MAX_STRIP_W || stripH > MAX_STRIP_H) && ppb > 12 && tries < 4)
            return bake(c, Math.max(12, (int) (ppb * Math.min(MAX_STRIP_W / (float) stripW, MAX_STRIP_H / (float) stripH) * 0.95F)), tries + 1);
        stripW = Mth.clamp(stripW, 4, MAX_STRIP_W);
        stripH = Mth.clamp(stripH, 4, MAX_STRIP_H);

        Baked b = new Baked();
        b.cfg = c;
        b.pw = panelW / (float) ppb;
        b.ph = panelH / (float) ppb;
        b.wx = Math.round(wxB * ppb) / (float) ppb;
        b.wy = Math.round(padB * ppb) / (float) ppb;
        b.iw = iwPx / (float) ppb;
        b.ih = ihPx / (float) ppb;
        b.sw = stripW / (float) ppb;
        b.sh = stripH / (float) ppb;
        b.cell = cellB;
        b.lift = lift;

        // ---- panel
        BufferedImage panel = new BufferedImage(panelW, panelH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = panel.createGraphics();
        aa(g, true);
        float rad = c.round * ppb * 2.0F;
        Shape body = new RoundRectangle2D.Float(0, 0, panelW, panelH, rad, rad);
        g.setClip(body);
        BufferedImage tile = tileable(c.bg) ? tile(c, ppb) : null;
        // A sliding pattern cannot live in the panel texture: the base goes into its own texture, the marks into a
        // repeating one drawn over it with a moving UV, and the panel keeps only frame, badge and LED dots on top.
        boolean moving = tile != null && (c.banim == BA_SCROLL || c.banim == BA_RISE);
        if (moving) {
            BufferedImage base = new BufferedImage(panelW, panelH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D bg2 = base.createGraphics();
            aa(bg2, true);
            bg2.setClip(body);
            bg2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bga));
            paintBase(bg2, c, panelW, panelH);
            bg2.dispose();
            b.base = register(base, c.bgc);
            BufferedImage marks = new BufferedImage(tile.getWidth(), tile.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D mg2 = marks.createGraphics();
            mg2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bga));
            mg2.drawImage(tile, 0, 0, null);
            mg2.dispose();
            b.marks = register(marks, c.bgc2);
            b.tileW = tile.getWidth() / (float) ppb;
            b.tileH = tile.getHeight() / (float) ppb;
        } else if (!c.bg.equals("none")) {
            paintBg(g, c, panelW, panelH, ppb, tile);
        }
        if (c.bgimg != null)
            paintPicture(g, c, panelW, panelH);
        b.radius = Math.min(c.round, Math.min(pwB, phB) * 0.5F);
        int wxPx = Math.round(b.wx * ppb);
        int wyTop = panelH - Math.round(b.wy * ppb) - ihPx; // image y of the window's top edge
        if (mat && c.off) {
            int offRgb = lerpRgb(c.bg.equals("none") ? 0x000000 : c.bgc, c.color, 0.16F);
            g.setColor(col(offRgb, 1.0F));
            for (int cy = 0; cy < ihPx / cellPx; cy++)
                for (int cx = 0; cx < iwPx / cellPx; cx++)
                    dot(g, c.matrix, wxPx + cx * cellPx, wyTop + cy * cellPx, cellPx);
        }
        g.setClip(null);
        float[] bulbsPx = new float[0];
        int fwPx = Math.max(2, Math.round(c.framew * ppb));
        switch (c.frame) {
            case "line" -> {
                g.setColor(col(c.framec, 1.0F));
                g.setStroke(new BasicStroke(fwPx));
                g.draw(new RoundRectangle2D.Float(fwPx / 2.0F, fwPx / 2.0F, panelW - fwPx, panelH - fwPx,
                        Math.max(0, rad - fwPx), Math.max(0, rad - fwPx)));
            }
            case "inset" -> { // one thin line set in from the edge, following the corners (old station and street signs)
                g.setColor(col(c.framec, 1.0F));
                float lw = Math.max(1.5F, fwPx * 0.45F);
                g.setStroke(new BasicStroke(lw));
                float in = fwPx * 1.6F;
                float r2 = Math.max(0, rad - in * 1.4F);
                g.draw(new RoundRectangle2D.Float(in, in, panelW - 2 * in, panelH - 2 * in, r2, r2));
            }
            case "double" -> {
                g.setColor(col(c.framec, 1.0F));
                g.setStroke(new BasicStroke(fwPx * 0.55F));
                float o = fwPx * 0.275F;
                g.draw(new RoundRectangle2D.Float(o, o, panelW - 2 * o, panelH - 2 * o, rad, rad));
                g.setStroke(new BasicStroke(Math.max(1.0F, fwPx * 0.25F)));
                float in = fwPx * 0.85F;
                g.draw(new RoundRectangle2D.Float(in, in, panelW - 2 * in, panelH - 2 * in, rad * 0.7F, rad * 0.7F));
            }
            case "bevel" -> {
                g.setColor(col(lerpRgb(c.framec, 0xFFFFFF, 0.45F), 1.0F));
                g.fillPolygon(new int[] { 0, panelW, panelW - fwPx, fwPx }, new int[] { 0, 0, fwPx, fwPx }, 4);
                g.setColor(col(lerpRgb(c.framec, 0xFFFFFF, 0.2F), 1.0F));
                g.fillPolygon(new int[] { 0, fwPx, fwPx, 0 }, new int[] { 0, fwPx, panelH - fwPx, panelH }, 4);
                g.setColor(col(lerpRgb(c.framec, 0x000000, 0.5F), 1.0F));
                g.fillPolygon(new int[] { 0, fwPx, panelW - fwPx, panelW }, new int[] { panelH, panelH - fwPx, panelH - fwPx, panelH }, 4);
                g.setColor(col(lerpRgb(c.framec, 0x000000, 0.32F), 1.0F));
                g.fillPolygon(new int[] { panelW, panelW, panelW - fwPx, panelW - fwPx }, new int[] { 0, panelH, panelH - fwPx, fwPx }, 4);
            }
            case "marquee" -> {
                Area band = new Area(new RoundRectangle2D.Float(0, 0, panelW, panelH, rad, rad));
                band.subtract(new Area(new RoundRectangle2D.Float(fwPx, fwPx, panelW - 2 * fwPx, panelH - 2 * fwPx, rad * 0.5F, rad * 0.5F)));
                g.setColor(col(lerpRgb(c.framec, 0x000000, 0.62F), 1.0F));
                g.fill(band);
                bulbsPx = bulbPositions(panelW, panelH, fwPx * 0.5F, fwPx * 1.9F);
                g.setColor(col(lerpRgb(c.framec, 0x000000, 0.4F), 1.0F));
                float r = fwPx * 0.34F;
                for (int i = 0; i < bulbsPx.length; i += 2)
                    g.fill(new Ellipse2D.Float(bulbsPx[i] - r, bulbsPx[i + 1] - r, r * 2, r * 2));
                b.bulbSize = fwPx * 1.5F / ppb;
            }
            case "tube" -> {
                BufferedImage tube = new BufferedImage(panelW, panelH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D tg = tube.createGraphics();
                aa(tg, true);
                float in = fwPx * 1.4F;
                Shape ring = new RoundRectangle2D.Float(in, in, panelW - 2 * in, panelH - 2 * in, Math.max(rad - in, 0), Math.max(rad - in, 0));
                tg.setStroke(new BasicStroke(fwPx * 0.9F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                tg.setColor(col(c.framec, 1.0F));
                tg.draw(ring);
                tg.setStroke(new BasicStroke(fwPx * 0.38F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                tg.setColor(col(lerpRgb(c.framec, 0xFFFFFF, 0.75F), 1.0F));
                tg.draw(ring);
                tg.dispose();
                halo(tube, c.framec, Math.max(0.7F, c.glow), Math.max(3, Math.round(fwPx * 1.6F)));
                g.drawImage(tube, 0, 0, null);
            }
            default -> {
            }
        }
        if (badgeLine != null) {
            int bx = Math.round(padB * ppb);
            int bw = Math.round(bwB * ppb);
            int slant = Math.round(slantB * ppb);
            g.setColor(col(c.badgec, 1.0F));
            g.fillPolygon(new int[] { bx, bx + bw, bx + bw - slant, bx }, new int[] { wyTop, wyTop, wyTop + ihPx, wyTop + ihPx }, 4);
            int tcol = c.badgetc >= 0 ? c.badgetc : luminance(c.badgec) > 0.6F ? 0x111111 : 0xFFFFFF;
            g.setColor(col(tcol, 1.0F));
            float[] blm = metrics(bf, frc);
            float tx = bx + (bw - slant * 0.5F - badgeTextPx) / 2.0F;
            float ty = wyTop + (ihPx - (blm[0] + blm[1])) / 2.0F + blm[0];
            if (badgeLine.has())
                g.fill(AffineTransform.getTranslateInstance(tx, ty).createTransformedShape(badgeLine.outline()));
        }
        g.dispose();
        // Bulbs in blocks, from the panel's bottom-left.
        b.bulbs = new float[bulbsPx.length];
        for (int i = 0; i < bulbsPx.length; i += 2) {
            b.bulbs[i] = bulbsPx[i] / ppb;
            b.bulbs[i + 1] = (panelH - bulbsPx[i + 1]) / ppb;
        }
        b.panel = register(panel, c.bg.equals("none") ? c.color : c.bgc);

        // ---- strip(s)
        boolean broken = c.fx == FX_BROKEN && !mat;
        BufferedImage main = new BufferedImage(stripW, stripH, BufferedImage.TYPE_INT_ARGB);
        BufferedImage flick = broken ? new BufferedImage(stripW, stripH, BufferedImage.TYPE_INT_ARGB) : null;
        // The bloom reaches about 2.7 radii past a stroke, but the strip is only as tall as the text: a glow texture taller by
        // that margin above and below (drawn on a quad that overhangs the window) stops it being cut flat at the line.
        int gvm = glowing && !mat && !vertical ? Math.min(marg, Math.max(0, (MAX_STRIP_H - stripH) / 2)) : 0;
        int gH = stripH + 2 * gvm;
        b.glowPad = gvm / (float) ppb;
        b.gsh = gH / (float) ppb;
        b.glowPxH = gH;
        BufferedImage gmain = new BufferedImage(stripW, gH, BufferedImage.TYPE_INT_ARGB);
        BufferedImage gflick = broken ? new BufferedImage(stripW, gH, BufferedImage.TYPE_INT_ARGB) : null;
        glowMain = false;
        glowFlickOn = false;
        if (mat) {
            drawMatrix(main, c, lines, asc, desc, cellPx, stripW, stripH, horiz);
        } else {
            float[] xs = new float[lines.length];
            float[] bl = new float[lines.length];
            // Each line's (or, stacked, each letter's) slot along y: what a moving letter's rect covers.
            float[] rowTop = new float[lines.length];
            float[] rowBot = new float[lines.length];
            float cw = c.scroll == LEFT || c.scroll == RIGHT ? textWD : stripW - 2 * marg;
            float room = stripH - textHD;
            // Vertical alignment only matters when the window is taller than the text (a set height).
            int va = arcOn && c.h <= 0.0F ? (c.arc > 0.0F ? 0 : 2) : c.valign;
            float yTop = vertical ? marg : va == 1 ? room / 2.0F
                    : va == 0 ? Math.min(room / 2.0F, marg) : room - Math.min(room / 2.0F, marg);
            float cum = 0.0F;
            float minX = Float.MAX_VALUE, maxX = 0.0F;
            float blockX = marg + alignOff(c.stacked ? 1 : c.align, cw - textWD);
            for (int i = 0; i < lines.length; i++) {
                int row = i;
                float top = yTop;
                if (c.stacked) {
                    int col = c.cellCol[i];
                    row = c.cellRow[i];
                    // Align moves a short column along its length: left = top, centre, right = bottom.
                    top = yTop + alignOff(c.align, (c.maxRows - c.colLen[col]) * lineHD);
                    xs[i] = blockX + col * (colW + colGap) + (colW - lines[i].w) / 2.0F;
                } else {
                    xs[i] = marg + alignOff(c.align, cw - lines[i].w);
                }
                if (lPitch != null) {
                    bl[i] = top + cum + (lPitch[i] - (lAsc[i] + lDesc[i])) / 2.0F + lAsc[i];
                    rowTop[i] = top + cum;
                    cum += lPitch[i];
                    rowBot[i] = top + cum;
                } else {
                    bl[i] = top + row * lineHD + (lineHD - (asc + desc)) / 2.0F + asc;
                    rowTop[i] = top + row * lineHD;
                    rowBot[i] = top + (row + 1) * lineHD;
                }
                if (c.font.equals("mc")) { // whole pixels only: the letters are squares of whole pixels, so every edge stays crisp
                    xs[i] = Math.round(xs[i]);
                    bl[i] = Math.round(bl[i]);
                }
                if (lines[i].n > 0) {
                    minX = Math.min(minX, xs[i]);
                    maxX = Math.max(maxX, xs[i] + lines[i].w);
                }
            }
            b.tx0 = (minX == Float.MAX_VALUE ? 0.0F : minX) / ppb;
            b.tx1 = Math.max(b.tx0 + 0.01F, maxX / ppb);
            IntPredicate chosen = gi -> (gi * 5 + 2) % 7 < 2;
            inkGroups(main, gmain, lines, xs, bl, broken ? chosen.negate() : gi -> true, c, gcol, gedge, fontPx, ppb, haloR);
            glowMain = glowDrawn;
            glowDrawn = false;
            if (broken)
                inkGroups(flick, gflick, lines, xs, bl, chosen, c, gcol, gedge, fontPx, ppb, haloR);
            glowFlickOn = glowDrawn;
            glowDrawn = false;
            // Per-letter rects: only for a still, un-typed, un-broken text with some letter effect.
            boolean any = false;
            if (gfx != null)
                for (int v : gfx)
                    any |= v != 0;
            b.arc = arcOn ? c.arc : 0.0F;
            if ((any || arcOn) && !c.preview && c.scroll == NONE && !broken && c.fx != FX_TYPE) {
                int n = 0;
                for (int i = 0; i < lines.length; i++)
                    for (int k = 0; k < lines[i].n; k++)
                        if (!Character.isWhitespace(c.lines[i].charAt(k)))
                            n++;
                b.gn = n;
                b.gtotal = totalGlyphs;
                b.gx0 = new float[n];
                b.gx1 = new float[n];
                b.gy0 = new float[n];
                b.gy1 = new float[n];
                b.gfx = new int[n];
                b.gord = new int[n];
                b.gu0 = new float[n];
                b.gu1 = new float[n];
                float[] sx0 = new float[n], sx1 = new float[n];
                int[] gidx = new int[n];
                int r = 0;
                for (int i = 0; i < lines.length; i++) {
                    Line l = lines[i];
                    if (l.n == 0)
                        continue;
                    boolean firstRow = c.stacked ? c.cellRow[i] == 0 : i == 0;
                    boolean lastRow = c.stacked ? c.cellRow[i] == c.colLen[c.cellCol[i]] - 1 : i == lines.length - 1;
                    float top = firstRow ? 0.0F : rowTop[i];
                    float bot = lastRow ? stripH : rowBot[i];
                    float prev = Math.max(0.0F, xs[i] - marg);
                    for (int k = 0; k < l.n; k++) {
                        float right = k == l.n - 1 ? Math.min(stripW, xs[i] + l.w + marg)
                                : xs[i] + l.glyphX(k + 1);
                        right = Math.max(right, prev);
                        if (!Character.isWhitespace(c.lines[i].charAt(k))) {
                            b.gx0[r] = prev / ppb;
                            b.gx1[r] = right / ppb;
                            b.gy0[r] = top / ppb;
                            b.gy1[r] = bot / ppb;
                            b.gfx[r] = gfx[l.first + k];
                            b.gord[r] = l.first + k;
                            sx0[r] = prev;
                            sx1[r] = right;
                            gidx[r] = l.first + k;
                            r++;
                        }
                        prev = right;
                    }
                }
                // Each letter gets its own padded cell in an atlas, so its glow is never cut by the neighbour's slice and a
                // letter moving alone drags only its own glow. Too wide an atlas keeps the shared strip (cut glow).
                int atlasW = 0;
                for (int k = 0; k < n; k++)
                    atlasW += (int) Math.ceil(sx1[k] - sx0[k]) + 2 * marg;
                if (atlasW <= MAX_STRIP_W) {
                    BufferedImage atlas = new BufferedImage(Math.max(4, atlasW), stripH, BufferedImage.TYPE_INT_ARGB);
                    BufferedImage gatlas = new BufferedImage(Math.max(4, atlasW), gH, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D ag = atlas.createGraphics();
                    Graphics2D gag = gatlas.createGraphics();
                    glowDrawn = false;
                    int off = 0;
                    for (int k = 0; k < n; k++) {
                        int cw2 = (int) Math.ceil(sx1[k] - sx0[k]) + 2 * marg;
                        BufferedImage cell = new BufferedImage(cw2, stripH, BufferedImage.TYPE_INT_ARGB);
                        BufferedImage gcell = new BufferedImage(cw2, gH, BufferedImage.TYPE_INT_ARGB);
                        int gi = gidx[k];
                        AffineTransform mv = AffineTransform.getTranslateInstance(marg - sx0[k], 0);
                        List<Path2D.Float> moved = new ArrayList<>();
                        for (Path2D.Float s : shapes(lines, xs, bl, g2 -> g2 == gi))
                            moved.add(new Path2D.Float(s, mv));
                        ink(cell, gcell, moved, c, gcol[gi], gedge[gi], fontPx, ppb, haloR);
                        ag.drawImage(cell, off, 0, null);
                        gag.drawImage(gcell, off, 0, null);
                        b.gu0[k] = off / (float) atlas.getWidth();
                        b.gu1[k] = (off + cw2) / (float) atlas.getWidth();
                        b.gx0[k] = (sx0[k] - marg) / ppb;
                        b.gx1[k] = (sx1[k] + marg) / ppb;
                        // Its own cell holds only this letter, so the rect can take in the whole glow above and below
                        // (a slot-tall rect cut the halo of stacked letters and of every line in multi-line text).
                        b.gy0[k] = Math.max(0.0F, b.gy0[k] - marg / (float) ppb);
                        b.gy1[k] = Math.min(stripH / (float) ppb, b.gy1[k] + marg / (float) ppb);
                        off += cw2;
                    }
                    ag.dispose();
                    gag.dispose();
                    main = atlas;
                    gmain = gatlas;
                    glowMain = glowDrawn;
                    glowDrawn = false;
                } else {
                    for (int k = 0; k < n; k++) {
                        b.gu0[k] = b.gx0[k] / b.sw;
                        b.gu1[k] = b.gx1[k] / b.sw;
                    }
                }
                // The back face (Both sides) is the same quads turned about the board's centre, so a letter there sits
                // where a different letter sits on the front. It must move with the front letter in its column, or the
                // two faces leave different gaps and the back text shows through the front.
                b.gmirror = new int[n];
                float mid = -b.pw * 0.5F + b.wx;
                for (int k = 0; k < n; k++) {
                    float target = -(mid + (b.gx0[k] + b.gx1[k]) * 0.5F);
                    int best = k;
                    float bestD = Float.MAX_VALUE;
                    for (int j = 0; j < n; j++) {
                        if (b.gy0[j] != b.gy0[k])
                            continue;
                        float d = Math.abs(mid + (b.gx0[j] + b.gx1[j]) * 0.5F - target);
                        if (d < bestD) {
                            bestD = d;
                            best = j;
                        }
                    }
                    b.gmirror[k] = best;
                }
            }
        }
        if (c.worn > 0.0F) {
            wear(main, c.worn, ppb);
            if (flick != null)
                wear(flick, c.worn, ppb);
        }
        if (c.relief != 0 && c.reliefAmt > 0.0F) {
            relief(main, c.relief == 1, c.reliefAmt, ppb);
            if (flick != null)
                relief(flick, c.relief == 1, c.reliefAmt, ppb);
        }
        if (devCapturing)
            devStrip = main;
        b.pending = bakePending;
        b.gen = genAtStart;
        b.strip = register(main, c.color);
        if (glowMain)
            b.glow = register(gmain, c.color);
        b.panelPxW = panelW;
        b.panelPxH = panelH;
        b.stripPxW = main.getWidth();
        b.stripPxH = main.getHeight();
        if (flick != null)
            b.flick = register(flick, c.color);
        if (gflick != null && glowFlickOn)
            b.glowFlick = register(gflick, c.color);
        return b;
    }

    /** Set by {@link #bloom} when it wrote any glow; the bake reads and clears it after each ink step. */
    private static boolean glowDrawn, glowMain, glowFlickOn;

    private static ResourceLocation register(BufferedImage img, int fringe) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        int fr = fringe >> 16 & 255, fg = fringe >> 8 & 255, fb = fringe & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int a = p >>> 24;
                int r = a == 0 ? fr : p >> 16 & 255;
                int g = a == 0 ? fg : p >> 8 & 255;
                int bl = a == 0 ? fb : p & 255;
                ni.setPixelRGBA(x, y, a << 24 | bl << 16 | g << 8 | r);
            }
        }
        DynamicTexture tex = new DynamicTexture(ni);
        tex.setFilter(true, false);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("foxstweaks", "text/" + (serial++));
        Minecraft.getInstance().getTextureManager().register(id, tex);
        return id;
    }

    // ------------------------------------------------------------------ painting helpers

    private static void dot(Graphics2D g, int type, int x, int y, int size) {
        float in = size * (type == 1 ? 0.14F : 0.1F);
        if (type == 1)
            g.fill(new Ellipse2D.Float(x + in, y + in, size - 2 * in, size - 2 * in));
        else
            g.fill(new Rectangle2D.Float(x + in, y + in, size - 2 * in, size - 2 * in));
    }

    private static float[] bulbPositions(int w, int h, float inset, float spacing) {
        float perimeter = 2.0F * (w + h - 4.0F * inset);
        float sp = Math.max(spacing, perimeter / 160.0F);
        int nx = Math.max(2, Math.round((w - 2 * inset) / sp));
        int ny = Math.max(2, Math.round((h - 2 * inset) / sp));
        List<Float> out = new ArrayList<>();
        for (int i = 0; i < nx; i++) {
            out.add(inset + (w - 2 * inset) * i / nx);
            out.add(inset);
        }
        for (int i = 0; i < ny; i++) {
            out.add(w - inset);
            out.add(inset + (h - 2 * inset) * i / ny);
        }
        for (int i = 0; i < nx; i++) {
            out.add(w - inset - (w - 2 * inset) * i / nx);
            out.add(h - inset);
        }
        for (int i = 0; i < ny; i++) {
            out.add(inset);
            out.add(h - inset - (h - 2 * inset) * i / ny);
        }
        float[] arr = new float[out.size()];
        for (int i = 0; i < arr.length; i++)
            arr[i] = out.get(i);
        return arr;
    }

    /** Background patterns that repeat (a tile of marks over a base fill), so a board animation can slide them. */
    static boolean tileable(String bg) {
        return switch (bg) {
            case "grid", "stripes", "checker", "hex", "carbon", "halftone", "circuit", "stars", "crt", "brick" -> true;
            default -> false;
        };
    }

    /** The base fill under a tileable pattern: a vertical gradient for the glowing ones, plain colour otherwise. */
    private static void paintBase(Graphics2D g, Cfg c, int w, int h) {
        switch (c.bg) {
            case "grid", "stars", "crt", "circuit" -> {
                g.setPaint(new GradientPaint(0, 0, col(c.bgc, 1.0F), 0, h, col(c.bgc2, 1.0F)));
                g.fillRect(0, 0, w, h);
            }
            case "brick" -> { // the mortar
                g.setColor(col(c.bgc2, 1.0F));
                g.fillRect(0, 0, w, h);
            }
            default -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
            }
        }
    }

    /**
     * One repeating tile of a pattern's marks on a transparent image (null for a pattern that does not repeat). Marks
     * that cross an edge are drawn again on the far side, so tiles join with no seam.
     */
    private static BufferedImage tile(Cfg c, int ppb) {
        int tw, th;
        switch (c.bg) {
            case "grid" -> tw = th = Math.max(8, Math.round(0.3F * ppb));
            case "stripes" -> tw = th = 2 * Math.max(8, Math.round(0.35F * ppb));
            case "checker" -> tw = th = 2 * Math.max(8, Math.round(0.3F * ppb));
            case "hex" -> {
                float r = Math.max(5.0F, 0.17F * ppb);
                tw = Math.max(8, Math.round(r * 1.7320508F));
                th = Math.max(8, Math.round(r * 3.0F));
            }
            case "carbon" -> tw = th = 2 * Math.max(4, Math.round(0.09F * ppb));
            case "halftone" -> tw = th = Math.max(6, Math.round(0.16F * ppb));
            case "circuit" -> tw = th = Math.max(24, Math.round(1.2F * ppb));
            case "stars" -> tw = th = Math.max(24, Math.round(1.0F * ppb));
            case "crt" -> {
                tw = 4;
                th = Math.max(3, Math.round(ppb / 40.0F));
            }
            case "brick" -> {
                tw = Math.max(12, Math.round(0.5F * ppb));
                th = 2 * Math.max(6, Math.round(0.2F * ppb));
            }
            default -> {
                return null;
            }
        }
        BufferedImage img = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        aa(g, true);
        Random rnd = new Random(77);
        switch (c.bg) {
            case "grid" -> {
                g.setColor(col(lerpRgb(c.bgc2, 0xFFFFFF, 0.45F), 0.5F));
                float sw = Math.max(1.0F, ppb / 60.0F);
                g.fill(new Rectangle2D.Float(0, 0, sw, th));
                g.fill(new Rectangle2D.Float(0, 0, tw, sw));
            }
            case "stripes" -> {
                g.setColor(col(c.bgc2, 1.0F));
                int sw = tw / 2;
                for (int ox = -2 * tw; ox <= 2 * tw; ox += tw) {
                    Path2D.Float s = new Path2D.Float();
                    s.moveTo(ox, th);
                    s.lineTo(ox + sw, th);
                    s.lineTo(ox + sw + th, 0);
                    s.lineTo(ox + th, 0);
                    s.closePath();
                    g.fill(s);
                }
            }
            case "checker" -> {
                g.setColor(col(c.bgc2, 1.0F));
                g.fillRect(tw / 2, 0, tw - tw / 2, th / 2);
                g.fillRect(0, th / 2, tw / 2, th - th / 2);
            }
            case "hex" -> {
                // Pointy-top honeycomb; the tile is one cell wide and two rows high, neighbours drawn for the wrap.
                float ry = th / 3.0F, rx = tw / 1.7320508F;
                g.setColor(col(lerpRgb(c.bgc2, 0xFFFFFF, 0.2F), 0.85F));
                g.setStroke(new BasicStroke(Math.max(1.0F, ppb / 50.0F)));
                for (int iy = -1; iy <= 3; iy++)
                    for (int ix = -1; ix <= 2; ix++) {
                        float cx = ix * tw + ((iy & 1) != 0 ? tw / 2.0F : 0.0F);
                        float cy = iy * th / 2.0F;
                        Path2D.Float hx = new Path2D.Float();
                        for (int k = 0; k < 6; k++) {
                            double a = Math.PI / 3.0 * k + Math.PI / 6.0;
                            float px = cx + (float) Math.cos(a) * rx * 0.97F;
                            float py = cy + (float) Math.sin(a) * ry * 0.97F;
                            if (k == 0)
                                hx.moveTo(px, py);
                            else
                                hx.lineTo(px, py);
                        }
                        hx.closePath();
                        g.draw(hx);
                    }
            }
            case "carbon" -> {
                // A 2x2 twill weave: each cell shaded across one way, the next the other way.
                int q = tw / 2;
                int hi = lerpRgb(c.bgc, 0xFFFFFF, 0.16F), lo = lerpRgb(c.bgc, 0x000000, 0.35F);
                for (int k = 0; k < 4; k++) {
                    int x = (k & 1) * q, y = (k >> 1) * q;
                    boolean across = ((k & 1) ^ (k >> 1)) == 0;
                    g.setPaint(across ? new GradientPaint(x, y, col(hi, 1.0F), x, y + q, col(lo, 1.0F))
                            : new GradientPaint(x, y, col(hi, 1.0F), x + q, y, col(lo, 1.0F)));
                    g.fillRect(x, y, q, q);
                }
            }
            case "halftone" -> {
                g.setColor(col(c.bgc2, 1.0F));
                float r = tw * 0.26F;
                for (float[] p : new float[][] { { tw / 2.0F, th / 2.0F }, { 0, 0 }, { tw, 0 }, { 0, th }, { tw, th } })
                    g.fill(new Ellipse2D.Float(p[0] - r, p[1] - r, 2 * r, 2 * r));
            }
            case "circuit" -> {
                int lc = lerpRgb(c.bgc2, 0xFFFFFF, 0.35F);
                float sw = Math.max(1.0F, ppb / 64.0F);
                g.setStroke(new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Two buses run across the whole tile (so through every tile), short traces with pads hang between.
                float b1 = th * 0.3F, b2 = tw * 0.7F;
                g.setColor(col(lc, 0.55F));
                g.draw(new java.awt.geom.Line2D.Float(0, b1, tw, b1));
                g.draw(new java.awt.geom.Line2D.Float(b2, 0, b2, th));
                for (int i = 0; i < 9; i++) {
                    float x = tw * (0.08F + 0.7F * rnd.nextFloat());
                    float y = th * (0.08F + 0.7F * rnd.nextFloat());
                    float len = tw * (0.06F + 0.12F * rnd.nextFloat());
                    boolean horiz = rnd.nextBoolean();
                    float x2 = horiz ? x + len : x;
                    float y2 = horiz ? y : y + len;
                    Path2D.Float tr = new Path2D.Float();
                    tr.moveTo(x, y);
                    tr.lineTo(x2, y2);
                    tr.lineTo(x2 + len * 0.3F, y2 + len * 0.3F);
                    g.setColor(col(lc, 0.5F));
                    g.draw(tr);
                    float pr = sw * 1.8F;
                    g.setColor(col(lc, 0.8F));
                    g.fill(new Ellipse2D.Float(x - pr, y - pr, pr * 2, pr * 2));
                }
            }
            case "stars" -> {
                for (int i = 0; i < 26; i++) {
                    float x = 2 + rnd.nextFloat() * (tw - 4), y = 2 + rnd.nextFloat() * (th - 4);
                    float r = Math.max(0.6F, ppb / 128.0F * (0.5F + rnd.nextFloat() * (i < 3 ? 2.2F : 1.0F)));
                    g.setColor(col(i % 5 == 0 ? lerpRgb(c.bgc2, 0xFFFFFF, 0.6F) : 0xFFFFFF, 0.4F + 0.6F * rnd.nextFloat()));
                    g.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r));
                }
            }
            case "crt" -> {
                g.setColor(col(0x000000, 0.38F));
                g.fillRect(0, 0, tw, Math.max(1, th / 2));
            }
            case "brick" -> {
                int bh = th / 2;
                float m = Math.max(1.0F, ppb / 64.0F);
                int[][] bricks = { { 0, 0 }, { -tw / 2, bh }, { tw / 2, bh } };
                for (int[] br : bricks) {
                    g.setColor(col(lerpRgb(c.bgc, rnd.nextBoolean() ? 0x000000 : 0xFFFFFF, 0.1F * rnd.nextFloat()), 1.0F));
                    g.fill(new Rectangle2D.Float(br[0] + m, br[1] + m, tw - 2 * m, bh - 2 * m));
                }
            }
            default -> {
            }
        }
        g.dispose();
        return img;
    }

    /** Decoded first frames of background pictures, by asset hash (a few kept; they are re-read from the asset cache). */
    private static final Map<String, BufferedImage> PICTURES = new LinkedHashMap<>(8, 0.75F, true);
    private static final Set<String> PICTURE_WAITING = new HashSet<>();

    /** The picture {@code hash} as an image, or null while it loads (then the bake is marked pending). */
    private static BufferedImage picture(String hash) {
        BufferedImage img = PICTURES.get(hash);
        if (img != null)
            return img;
        var frames = dev.watdafawx.foxstweaks.client.asset.HologramAssets.frames(hash);
        if (frames == null || frames.frames().isEmpty()) {
            bakePending = true;
            if (PICTURE_WAITING.add(hash))
                dev.watdafawx.foxstweaks.client.asset.HologramAssets.whenLoaded(hash, f -> {
                    PICTURE_WAITING.remove(hash);
                    pictureGen++;
                });
            return null;
        }
        try (NativeImage ni = dev.watdafawx.foxstweaks.client.asset.HologramAssets.decodeFrame(frames.frames().get(0))) {
            int w = ni.getWidth(), h = ni.getHeight();
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int abgr = ni.getPixelRGBA(x, y);
                    px[y * w + x] = abgr & 0xFF00FF00 | (abgr & 0xFF) << 16 | abgr >> 16 & 0xFF;
                }
            }
            img.setRGB(0, 0, w, h, px, 0, w);
        } catch (java.io.IOException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Text hologram background picture {} could not be read: {}", hash, e.toString());
            return null;
        }
        PICTURES.put(hash, img);
        while (PICTURES.size() > 8)
            PICTURES.remove(PICTURES.keySet().iterator().next());
        return img;
    }

    /** The background picture in the board (clipped to its shape by the caller): fitted, faded and darkened. */
    private static void paintPicture(Graphics2D g, Cfg c, int w, int h) {
        BufferedImage img = picture(c.bgimg);
        if (img == null)
            return;
        java.awt.Composite old = g.getComposite();
        Object interp = g.getRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bgia));
        int iw = img.getWidth(), ih = img.getHeight();
        switch (c.bgfit) {
            case 2 -> g.drawImage(img, 0, 0, w, h, null);
            case 3 -> { // tile at the picture's own height = the board's height
                float s = h / (float) ih;
                int tw = Math.max(1, Math.round(iw * s));
                for (int x = 0; x < w; x += tw)
                    g.drawImage(img, x, 0, tw, h, null);
            }
            default -> { // cover (0) fills and crops, contain (1) shows all of it
                float s = c.bgfit == 1 ? Math.min(w / (float) iw, h / (float) ih) : Math.max(w / (float) iw, h / (float) ih);
                int dw = Math.round(iw * s), dh = Math.round(ih * s);
                g.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
            }
        }
        if (c.bgdim > 0.0F) {
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bgdim * c.bgia));
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, w, h);
        }
        g.setComposite(old);
        if (interp != null)
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, interp);
    }

    /**
     * Worn letters: alpha is eaten away by blotchy value noise plus fine speckle, the way old paint chips off a sign.
     * Deterministic (fixed seed), so a re-bake looks the same.
     */
    private static void wear(BufferedImage img, float amount, int ppb) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        float cell = Math.max(3.0F, ppb * 0.05F);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int a = px[i] >>> 24;
                if (a == 0)
                    continue;
                float n = valueNoise(x / cell, y / cell, 17) * 0.65F + valueNoise(x / (cell * 0.35F), y / (cell * 0.35F), 91) * 0.35F;
                float speck = hash01(x, y, 5);
                float keep = Mth.clamp((n - amount * 0.62F) * 6.0F + 0.5F, 0.0F, 1.0F);
                if (speck < amount * 0.12F)
                    keep *= 0.15F;
                keep = 1.0F - amount * 0.85F * (1.0F - keep);
                px[i] = Math.round(a * keep) << 24 | px[i] & 0xFFFFFF;
            }
        }
        img.setRGB(0, 0, w, h, px, 0, w);
    }

    /**
     * Raised or carved letters: the alpha edge is read as a height map lit from the top left. Raised letters get a
     * bright top edge and a dark bottom edge, carved ones the other way round (plus a slightly darker inside). Only the
     * letter body is shaded; the soft glow around it is left alone, or the halo would get stripes.
     */
    private static void relief(BufferedImage img, boolean emboss, float amount, int ppb) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        int[] a = new int[w * h];
        for (int i = 0; i < a.length; i++)
            a[i] = px[i] >>> 24;
        int k = Math.max(1, Math.round(ppb / 48.0F));
        float dark = emboss ? 1.0F : 1.0F - 0.18F * amount;
        int[] out = px.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (a[i] < 96)
                    continue;
                float grad = 0.0F;
                for (int s = 1; s <= 2; s++) {
                    int d = k * s, dx = Math.max(1, d / 2);
                    grad += alphaAt(a, w, h, x + dx, y + d) - alphaAt(a, w, h, x - dx, y - d);
                }
                float light = grad / 510.0F * (emboss ? 1.0F : -1.0F) * amount;
                int p = px[i];
                float r = (p >> 16 & 255) * dark, g = (p >> 8 & 255) * dark, b = (p & 255) * dark;
                if (light > 0.0F) {
                    float t = Math.min(1.0F, light * 0.8F);
                    r += (255 - r) * t;
                    g += (255 - g) * t;
                    b += (255 - b) * t;
                } else if (light < 0.0F) {
                    float t = Math.min(1.0F, -light * 0.75F);
                    r *= 1.0F - t;
                    g *= 1.0F - t;
                    b *= 1.0F - t;
                }
                out[i] = p & 0xFF000000 | Math.round(r) << 16 | Math.round(g) << 8 | Math.round(b);
            }
        }
        img.setRGB(0, 0, w, h, out, 0, w);
    }

    private static int alphaAt(int[] a, int w, int h, int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h ? 0 : a[y * w + x];
    }

    private static float hash01(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }

    private static float valueNoise(float x, float y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float a = hash01(x0, y0, seed), b = hash01(x0 + 1, y0, seed), c = hash01(x0, y0 + 1, seed), d = hash01(x0 + 1, y0 + 1, seed);
        return Mth.lerp(fy, Mth.lerp(fx, a, b), Mth.lerp(fx, c, d));
    }

    /** The whole background; {@code tile} is the pattern's repeating marks (null for the patterns that do not repeat). */
    private static void paintBg(Graphics2D g, Cfg c, int w, int h, int ppb, BufferedImage tile) {
        java.awt.Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bga));
        Random rnd = new Random(1234);
        if (tileable(c.bg)) {
            paintBase(g, c, w, h);
            if (tile != null) {
                g.setPaint(new java.awt.TexturePaint(tile, new Rectangle2D.Float(0, 0, tile.getWidth(), tile.getHeight())));
                g.fillRect(0, 0, w, h);
            }
            g.setComposite(old);
            return;
        }
        switch (c.bg) {
            case "gradient" -> {
                g.setPaint(new GradientPaint(0, 0, col(c.bgc, 1.0F), 0, h, col(c.bgc2, 1.0F)));
                g.fillRect(0, 0, w, h);
            }
            case "wood" -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                int plank = Math.max(10, Math.round(0.45F * ppb));
                for (int y = 0; y < h; y += plank) {
                    g.setColor(col(lerpRgb(c.bgc, 0x000000, 0.12F * rnd.nextFloat()), 0.55F));
                    g.fillRect(0, y, w, plank);
                }
                for (int i = 0; i < h / 2; i++) {
                    float y = rnd.nextFloat() * h;
                    float a = 0.05F + 0.1F * rnd.nextFloat();
                    g.setColor(col(rnd.nextBoolean() ? lerpRgb(c.bgc, 0x000000, 0.5F) : lerpRgb(c.bgc, 0xFFFFFF, 0.3F), a));
                    g.setStroke(new BasicStroke(1.0F + rnd.nextFloat() * 1.5F));
                    float amp = rnd.nextFloat() * 3.0F;
                    Path2D.Float path = new Path2D.Float();
                    path.moveTo(0, y);
                    for (int x = 0; x <= w; x += 24)
                        path.lineTo(x, y + Math.sin(x * 0.02F + i) * amp);
                    g.draw(path);
                }
                g.setColor(col(lerpRgb(c.bgc, 0x000000, 0.65F), 0.9F));
                g.setStroke(new BasicStroke(Math.max(1.5F, ppb / 40.0F)));
                for (int y = plank; y < h; y += plank)
                    g.drawLine(0, y, w, y);
            }
            case "metal" -> {
                g.setPaint(new GradientPaint(0, 0, col(lerpRgb(c.bgc, 0xFFFFFF, 0.25F), 1.0F), 0, h, col(lerpRgb(c.bgc, 0x000000, 0.35F), 1.0F)));
                g.fillRect(0, 0, w, h);
                for (int y = 0; y < h; y++) {
                    g.setColor(col(rnd.nextBoolean() ? 0xFFFFFF : 0x000000, 0.03F + 0.05F * rnd.nextFloat()));
                    g.drawLine(0, y, w, y);
                }
                int r = Math.max(2, ppb / 22);
                g.setColor(col(lerpRgb(c.bgc, 0x000000, 0.55F), 1.0F));
                int m = r * 3;
                for (int[] p : new int[][] { { m, m }, { w - m, m }, { m, h - m }, { w - m, h - m } })
                    g.fill(new Ellipse2D.Float(p[0] - r, p[1] - r, r * 2, r * 2));
            }
            case "marble" -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                for (int i = 0; i < 14; i++) {
                    Path2D.Float v = new Path2D.Float();
                    float y = rnd.nextFloat() * h, x = -10;
                    v.moveTo(x, y);
                    while (x < w + 10) {
                        x += 6 + rnd.nextFloat() * ppb * 0.25F;
                        y += (rnd.nextFloat() - 0.5F) * ppb * 0.22F;
                        v.lineTo(x, y);
                    }
                    g.setColor(col(lerpRgb(c.bgc, c.bgc2, 0.5F + 0.5F * rnd.nextFloat()), 0.12F + 0.25F * rnd.nextFloat()));
                    g.setStroke(new BasicStroke(0.6F + rnd.nextFloat() * (i < 3 ? 3.5F : 1.4F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(v);
                }
            }
            case "paper" -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                for (int i = 0; i < w * h / 90; i++) {
                    g.setColor(col(rnd.nextBoolean() ? 0x000000 : 0xFFFFFF, 0.03F + 0.05F * rnd.nextFloat()));
                    g.fillRect(rnd.nextInt(w), rnd.nextInt(h), 1 + rnd.nextInt(2), 1);
                }
                // darker, aged edges
                float rr = Math.max(w, h) * 0.75F;
                g.setPaint(new java.awt.RadialGradientPaint(w / 2.0F, h / 2.0F, rr, new float[] { 0.45F, 1.0F },
                        new Color[] { col(c.bgc2, 0.0F), col(c.bgc2, 0.55F) }));
                g.fillRect(0, 0, w, h);
            }
            case "rays" -> { // sunburst from the centre
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                g.setColor(col(c.bgc2, 1.0F));
                float cx = w / 2.0F, cy = h / 2.0F, far = (float) Math.hypot(w, h);
                for (int k = 0; k < 24; k += 2) {
                    double a0 = Math.PI * 2.0 * k / 24.0, a1 = Math.PI * 2.0 * (k + 1) / 24.0;
                    Path2D.Float wedge = new Path2D.Float();
                    wedge.moveTo(cx, cy);
                    wedge.lineTo(cx + Math.cos(a0) * far, cy + Math.sin(a0) * far);
                    wedge.lineTo(cx + Math.cos(a1) * far, cy + Math.sin(a1) * far);
                    wedge.closePath();
                    g.fill(wedge);
                }
                g.setPaint(new java.awt.RadialGradientPaint(cx, cy, far * 0.5F, new float[] { 0.0F, 1.0F },
                        new Color[] { col(0xFFFFFF, 0.25F), col(0x000000, 0.35F) }));
                g.fillRect(0, 0, w, h);
            }
            case "synth" -> { // retro sunset: sky, a striped sun on the horizon, a perspective grid floor
                float hz = h * 0.62F;
                g.setPaint(new GradientPaint(0, 0, col(c.bgc, 1.0F), 0, hz, col(c.bgc2, 1.0F)));
                g.fillRect(0, 0, w, Math.round(hz) + 1);
                float sr = Math.min(w * 0.22F, h * 0.42F);
                Area sun = new Area(new Ellipse2D.Float(w / 2.0F - sr, hz - sr * 1.15F, sr * 2, sr * 2));
                sun.intersect(new Area(new Rectangle2D.Float(0, 0, w, hz)));
                float band = Math.max(2.0F, sr * 0.09F);
                for (int k = 0; k < 6; k++) {
                    float by = hz - sr * 0.15F - k * band * 2.2F;
                    float bh = band * (0.3F + 0.12F * (6 - k));
                    sun.subtract(new Area(new Rectangle2D.Float(0, by - bh, w, bh)));
                }
                g.setPaint(new GradientPaint(0, hz - sr * 1.15F, col(0xFFE14A, 1.0F), 0, hz, col(0xFF2A8A, 1.0F)));
                g.fill(sun);
                g.setColor(col(0x0A0018, 1.0F));
                g.fillRect(0, Math.round(hz), w, h - Math.round(hz));
                g.setColor(col(lerpRgb(c.bgc2, 0xFFFFFF, 0.3F), 0.9F));
                g.setStroke(new BasicStroke(Math.max(1.0F, ppb / 70.0F)));
                for (int k = -14; k <= 14; k++)
                    g.draw(new java.awt.geom.Line2D.Float(w / 2.0F + k * w * 0.02F, hz, w / 2.0F + k * w * 0.16F, h));
                for (int k = 1; k < 9; k++) {
                    float y = hz + (h - hz) * (float) Math.pow(k / 8.0, 1.8);
                    g.draw(new java.awt.geom.Line2D.Float(0, y, w, y));
                }
            }
            case "grunge" -> { // distressed paint: a dark base, blotches of the accent, scratches and a vignette
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                float cell = Math.max(4.0F, ppb * 0.12F);
                BufferedImage blot = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                int acc = c.bgc2 & 0xFFFFFF;
                int[] px = new int[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        float n = valueNoise(x / cell, y / cell, 3) * 0.6F + valueNoise(x / (cell * 0.3F), y / (cell * 0.3F), 7) * 0.4F;
                        float a = Mth.clamp((n - 0.55F) * 1.6F, 0.0F, 0.32F) + (hash01(x, y, 11) < 0.04F ? 0.12F : 0.0F);
                        px[y * w + x] = Math.round(a * 255) << 24 | acc;
                    }
                }
                blot.setRGB(0, 0, w, h, px, 0, w);
                g.drawImage(blot, 0, 0, null);
                for (int i = 0; i < Math.max(6, w / 24); i++) {
                    float x0 = rnd.nextFloat() * w, y0 = rnd.nextFloat() * h;
                    float len = ppb * (0.1F + rnd.nextFloat() * 0.5F), ang = (rnd.nextFloat() - 0.5F) * 0.8F;
                    g.setColor(col(rnd.nextBoolean() ? acc : 0x000000, 0.08F + 0.12F * rnd.nextFloat()));
                    g.setStroke(new BasicStroke(0.6F + rnd.nextFloat()));
                    g.draw(new java.awt.geom.Line2D.Float(x0, y0, x0 + (float) Math.cos(ang) * len, y0 + (float) Math.sin(ang) * len));
                }
                float rr = Math.max(w, h) * 0.7F;
                g.setPaint(new java.awt.RadialGradientPaint(w / 2.0F, h / 2.0F, rr, new float[] { 0.5F, 1.0F },
                        new Color[] { col(0x000000, 0.0F), col(0x000000, 0.5F) }));
                g.fillRect(0, 0, w, h);
            }
            case "glass" -> { // frosted pane: tinted, a soft sheen from the top left, a bright rim along the top
                g.setColor(col(c.bgc, 0.55F));
                g.fillRect(0, 0, w, h);
                g.setPaint(new GradientPaint(0, 0, col(0xFFFFFF, 0.28F), w * 0.45F, h, col(0xFFFFFF, 0.0F)));
                g.fillRect(0, 0, w, h);
                g.setColor(col(0xFFFFFF, 0.5F));
                g.fillRect(0, 0, w, Math.max(1, ppb / 64));
            }
            default -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
            }
        }
        g.setComposite(old);
    }

    /**
     * Inks the glyphs {@code keep} accepts. With per-glyph colours ({@code gcol}/{@code gedge}, set when any tag or letter
     * effect is in use) glyphs of one colour and outline are inked together, each group in its own image so its glow has
     * its own colour, and the groups are laid over each other.
     */
    private static void inkGroups(BufferedImage img, BufferedImage glow, Line[] lines, float[] xs, float[] bl, IntPredicate keep, Cfg c,
                                  int[] gcol, int[] gedge, float fontPx, int ppb, int haloR) {
        if (gcol == null) {
            ink(img, glow, shapes(lines, xs, bl, keep), c, c.color, c.edge, fontPx, ppb, haloR);
            return;
        }
        Set<Long> keys = new java.util.LinkedHashSet<>();
        for (int gi = 0; gi < gcol.length; gi++)
            if (keep.test(gi))
                keys.add(((long) gcol[gi] << 32) | (gedge[gi] & 0xFFFFFFFFL));
        if (keys.size() == 1) {
            long k = keys.iterator().next();
            ink(img, glow, shapes(lines, xs, bl, keep), c, (int) (k >> 32), (int) k, fontPx, ppb, haloR);
            return;
        }
        Graphics2D out = img.createGraphics();
        Graphics2D gout = glow.createGraphics();
        for (long k : keys) {
            BufferedImage layer = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
            BufferedImage glayer = new BufferedImage(glow.getWidth(), glow.getHeight(), BufferedImage.TYPE_INT_ARGB);
            IntPredicate mine = gi -> keep.test(gi) && (((long) gcol[gi] << 32) | (gedge[gi] & 0xFFFFFFFFL)) == k;
            ink(layer, glayer, shapes(lines, xs, bl, mine), c, (int) (k >> 32), (int) k, fontPx, ppb, haloR);
            out.drawImage(layer, 0, 0, null);
            gout.drawImage(glayer, 0, 0, null);
        }
        out.dispose();
        gout.dispose();
    }

    /** Draws text shapes with the layer's look (shadow, outline, fill, neon, glow) onto a transparent image. */
    private static void ink(BufferedImage img, BufferedImage glow, List<Path2D.Float> shapes, Cfg c, int color, int edge, float fontPx, int ppb, int haloR) {
        Graphics2D g = img.createGraphics();
        aa(g, true);
        // A white bake is tinted by vertex colour (rainbow, fire). Then a neon tube must keep its light-on-dark contrast
        // inside the tint: a grey body with a white core, and a weaker halo, or the letters melt into their own glow.
        boolean tinted = color == 0xFFFFFF && (c.fill == RAINBOW || c.color != 0xFFFFFF);
        if (c.font.equals("tube")) {
            g.dispose();
            tubeInk(img, glow, shapes, c, color, tinted, fontPx, haloR);
            return;
        }
        if (c.holo > 0.0F) {
            // A thin dark rim behind the letters keeps a see-through hologram readable on a bright sky or snow.
            g.setStroke(new BasicStroke(Math.max(3.0F, fontPx * 0.14F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(col(0x0A0014, 0.95F));
            for (Path2D.Float s : shapes)
                g.draw(s);
        }
        if (c.neon) {
            // A saturated rim under a hot, near-white body. The body used to be the glow colour with only a thin bright
            // outline, which read as hollow letters sitting in their own halo.
            float core = Math.max(1.5F, fontPx * 0.05F);
            boolean grad = c.fill == GRADIENT && !tinted;
            for (Path2D.Float s : shapes) {
                // The look's outline sits outside the tube, so a pale tube keeps its contrast on a bright sky.
                if (edge >= 0 && c.edgeW > 0.0F) {
                    g.setStroke(new BasicStroke(core * 2.2F + c.edgeW * ppb * 2.0F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.setColor(col(edge, 1.0F));
                    g.draw(s);
                }
                Rectangle2D nb = s.getBounds2D();
                boolean gp = grad && nb.getHeight() > 1.0;
                g.setStroke(new BasicStroke(core * 2.2F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (gp)
                    g.setPaint(new GradientPaint(0, (float) nb.getMinY(), col(color, 1.0F), 0, (float) nb.getMaxY(), col(c.color2, 1.0F)));
                else
                    g.setColor(col(tinted ? 0xB0B0B0 : color, 1.0F));
                g.draw(s);
                // A body that keeps most of the tube's hue (0.93 of white read pale beige under a shader pack's tonemap).
                if (gp)
                    g.setPaint(new GradientPaint(0, (float) nb.getMinY(), col(lerpRgb(color, 0xFFFFFF, 0.3F), 1.0F), 0,
                            (float) nb.getMaxY(), col(lerpRgb(c.color2, 0xFFFFFF, 0.3F), 1.0F)));
                else
                    g.setColor(col(tinted ? 0xFFFFFF : lerpRgb(color, 0xFFFFFF, 0.45F), 1.0F));
                g.fill(s);
            }
            g.dispose();
            bloom(img, glow, grad ? lerpRgb(color, c.color2, 0.5F) : color, Math.max(c.glow, 0.6F) * (tinted ? 0.7F : 1.0F), haloR);
            return;
        }
        float shOff = Math.max(1.0F, fontPx * 0.05F);
        for (Path2D.Float s : shapes) {
            if (c.shadow) {
                g.setColor(col(0x000000, 0.6F));
                g.fill(AffineTransform.getTranslateInstance(shOff, shOff).createTransformedShape(s));
            }
            if (edge >= 0 && c.edgeW > 0.0F) {
                g.setColor(col(edge, 1.0F));
                g.setStroke(new BasicStroke(c.edgeW * ppb * 2.0F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(s);
            }
            Rectangle2D bb = s.getBounds2D();
            if (c.fill == GRADIENT && bb.getHeight() > 1.0)
                g.setPaint(new GradientPaint(0, (float) bb.getMinY(), col(color, 1.0F), 0, (float) bb.getMaxY(), col(c.color2, 1.0F)));
            else
                g.setColor(c.fill == RAINBOW ? Color.WHITE : col(color, 1.0F));
            g.fill(s);
        }
        g.dispose();
        if (c.glow > 0.0F)
            bloom(img, glow, color, c.glow * (tinted ? 0.7F : 1.0F), haloR);
    }

    /**
     * Bent-tube neon: the letters are filled into a mask, thinned to a one-pixel centre line (Zhang-Suen), and every
     * centre-line pixel is redrawn as a round glass tube (coloured body, white-hot core, then the halo). Round caps
     * fall out of the round brush, which is what makes it read as bent glass rather than a font.
     */
    private static void tubeInk(BufferedImage img, BufferedImage glow, List<Path2D.Float> shapes, Cfg c, int color, boolean tinted, float fontPx, int haloR) {
        Rectangle2D all = null;
        for (Path2D.Float s : shapes) {
            Rectangle2D r = s.getBounds2D();
            if (r.isEmpty())
                continue;
            all = all == null ? r : all.createUnion(r);
        }
        if (all == null)
            return;
        int bx = Math.max(0, (int) Math.floor(all.getMinX()) - 2), by = Math.max(0, (int) Math.floor(all.getMinY()) - 2);
        int bw = Math.min(img.getWidth(), (int) Math.ceil(all.getMaxX()) + 2) - bx;
        int bh = Math.min(img.getHeight(), (int) Math.ceil(all.getMaxY()) + 2) - by;
        if (bw < 3 || bh < 3)
            return;
        BufferedImage mask = new BufferedImage(bw, bh, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D mg = mask.createGraphics();
        aa(mg, false);
        mg.setColor(Color.WHITE);
        AffineTransform to = AffineTransform.getTranslateInstance(-bx, -by);
        for (Path2D.Float s : shapes)
            mg.fill(to.createTransformedShape(s));
        mg.dispose();
        boolean[] on = new boolean[bw * bh];
        var raster = mask.getRaster();
        for (int y = 1; y < bh - 1; y++)
            for (int x = 1; x < bw - 1; x++)
                on[y * bw + x] = raster.getSample(x, y, 0) > 127;
        thin(on, bw, bh);
        float r = Math.max(1.5F, fontPx * 0.07F);
        prune(on, bw, bh, Math.max(1, Math.round(r * 0.9F)));

        Graphics2D g = img.createGraphics();
        aa(g, true);
        int body = tinted ? 0x5A5A5A : color;
        int core = lerpRgb(tinted ? 0xFFFFFF : color, 0xFFFFFF, 0.82F);
        float[][] pass = { { r, 1.0F }, { r * 0.42F, 1.0F } };
        for (int k = 0; k < 2; k++) {
            float rr = pass[k][0];
            g.setColor(col(k == 0 ? body : core, pass[k][1]));
            for (int y = 1; y < bh - 1; y++)
                for (int x = 1; x < bw - 1; x++)
                    if (on[y * bw + x])
                        g.fill(new Ellipse2D.Float(bx + x + 0.5F - rr, by + y + 0.5F - rr, rr * 2, rr * 2));
        }
        g.dispose();
        bloom(img, glow, color, Math.max(c.glow, 0.7F) * (tinted ? 0.7F : 1.0F), haloR);
    }

    /** Zhang-Suen thinning in place: leaves an 8-connected, one-pixel-wide centre line. The border must be empty. */
    private static void thin(boolean[] on, int w, int h) {
        List<Integer> del = new ArrayList<>();
        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 200) {
            changed = false;
            for (int step = 0; step < 2; step++) {
                del.clear();
                for (int y = 1; y < h - 1; y++) {
                    for (int x = 1; x < w - 1; x++) {
                        int i = y * w + x;
                        if (!on[i])
                            continue;
                        boolean p2 = on[i - w], p3 = on[i - w + 1], p4 = on[i + 1], p5 = on[i + w + 1];
                        boolean p6 = on[i + w], p7 = on[i + w - 1], p8 = on[i - 1], p9 = on[i - w - 1];
                        int n = (p2 ? 1 : 0) + (p3 ? 1 : 0) + (p4 ? 1 : 0) + (p5 ? 1 : 0) + (p6 ? 1 : 0) + (p7 ? 1 : 0)
                                + (p8 ? 1 : 0) + (p9 ? 1 : 0);
                        if (n < 2 || n > 6)
                            continue;
                        boolean[] ring = { p2, p3, p4, p5, p6, p7, p8, p9, p2 };
                        int a = 0;
                        for (int k = 0; k < 8; k++)
                            if (!ring[k] && ring[k + 1])
                                a++;
                        if (a != 1)
                            continue;
                        if (step == 0 ? (p2 && p4 && p6) || (p4 && p6 && p8) : (p2 && p4 && p8) || (p2 && p6 && p8))
                            continue;
                        del.add(i);
                    }
                }
                for (int i : del)
                    on[i] = false;
                changed |= !del.isEmpty();
            }
        }
    }

    /** Trims short spurs off a thinned line: removes end pixels {@code passes} times (the round brush covers the loss). */
    private static void prune(boolean[] on, int w, int h, int passes) {
        List<Integer> ends = new ArrayList<>();
        for (int pass = 0; pass < passes; pass++) {
            ends.clear();
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    if (!on[i])
                        continue;
                    int n = 0;
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++)
                            if ((dx != 0 || dy != 0) && on[i + dy * w + dx])
                                n++;
                    if (n == 1) // an isolated dot (the i's) stays
                        ends.add(i);
                }
            }
            for (int i : ends)
                on[i] = false;
        }
    }

    /** Draws the LED strip: lit dots (with a bright core) for every set cell of the rasterised text. */
    private static void drawMatrix(BufferedImage out, Cfg c, Line[] lines, float asc, float desc, int cell,
                                   int stripW, int stripH, boolean horiz) {
        int cols = Math.max(1, stripW / cell);
        int rowsAll = Math.max(1, stripH / cell);
        BufferedImage mask = new BufferedImage(cols, rowsAll, BufferedImage.TYPE_INT_ARGB);
        Graphics2D mg = mask.createGraphics();
        aa(mg, false);
        mg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        mg.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        mg.setColor(Color.WHITE);
        int rows = c.rows;
        for (int i = 0; i < lines.length; i++) {
            Line l = lines[i];
            if (!l.has())
                continue;
            float x = c.scroll == LEFT || c.scroll == RIGHT ? 1.0F : alignOff(c.align, cols - l.w);
            float base = i * rows + (rows - (asc + desc)) / 2.0F + asc;
            mg.fill(AffineTransform.getTranslateInstance(Math.round(x), Math.round(base)).createTransformedShape(l.outline()));
        }
        mg.dispose();
        Graphics2D g = out.createGraphics();
        aa(g, true);
        for (int y = 0; y < rowsAll; y++) {
            float t = (y % rows) / (float) Math.max(1, rows - 1);
            int base = c.fill == GRADIENT ? lerpRgb(c.color, c.color2, Mth.clamp(t, 0.0F, 1.0F)) : c.color;
            for (int x = 0; x < cols; x++) {
                if ((mask.getRGB(x, y) >>> 24) < 128)
                    continue;
                g.setColor(col(base, 1.0F));
                dot(g, c.matrix, x * cell, y * cell, cell);
                g.setColor(col(lerpRgb(base, 0xFFFFFF, 0.55F), 0.9F));
                dot(g, c.matrix, x * cell + cell / 4, y * cell + cell / 4, Math.max(1, cell / 2));
            }
        }
        g.dispose();
        if (c.glow > 0.0F)
            halo(out, c.color, c.glow, Math.max(3, cell * 2));
    }

    // ------------------------------------------------------------------ halo (glow)

    private static void blur(float[] a, int w, int h, int r) {
        float inv = 1.0F / (2 * r + 1);
        float[] t = new float[a.length];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            float sum = 0.0F;
            for (int x = 0; x <= Math.min(r, w - 1); x++)
                sum += a[row + x];
            for (int x = 0; x < w; x++) {
                t[row + x] = sum * inv;
                if (x + r + 1 < w)
                    sum += a[row + x + r + 1];
                if (x - r >= 0)
                    sum -= a[row + x - r];
            }
        }
        for (int x = 0; x < w; x++) {
            float sum = 0.0F;
            for (int y = 0; y <= Math.min(r, h - 1); y++)
                sum += t[y * w + x];
            for (int y = 0; y < h; y++) {
                a[y * w + x] = sum * inv;
                if (y + r + 1 < h)
                    sum += t[(y + r + 1) * w + x];
                if (y - r >= 0)
                    sum -= t[(y - r) * w + x];
            }
        }
    }

    private static float[] blur3(float[] src, int w, int h, int r) {
        float[] a = src.clone();
        for (int i = 0; i < 3; i++)
            blur(a, w, h, Math.max(1, r));
        return a;
    }

    /**
     * Neon bloom under whatever is already drawn: the strokes are spread a little (so thin letters still glow), then three
     * soft blurs (a tight, a medium and a wide one) feed an exponential response, so the light is strongest at the tube, fades
     * smoothly to nothing about 2.6 radii out, never flattens into a slab around dense text, and runs whiter near the tube.
     * (The earlier plateau-and-clamp halo read as a flat tinted box with visible cell edges.)
     */
    private static void bloom(BufferedImage img, BufferedImage glow, int rgb, float strength, int radius) {
        int w = img.getWidth(), ih = img.getHeight();
        int h = glow.getHeight(), vm = (h - ih) / 2; // the glow image may be taller than the letters, by vm above and below
        int[] src = img.getRGB(0, 0, w, ih, null, 0, w);
        float[] d = new float[w * h];
        for (int i = 0; i < src.length; i++)
            d[vm * w + i] = (src[i] >>> 24) / 255.0F;
        for (int pass = 0; pass < 2; pass++) {
            float[] n = d.clone();
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    n[i] = Math.max(d[i], Math.max(Math.max(d[i - 1], d[i + 1]), Math.max(d[i - w], d[i + w])));
                }
            }
            d = n;
        }
        float[] g1 = blur3(d, w, h, Math.round(radius * 0.30F));
        float[] g2 = blur3(d, w, h, Math.round(radius * 0.62F));
        float[] g3 = blur3(d, w, h, Math.round(radius * 0.86F));
        float gr = rgb >> 16 & 255, gg = rgb >> 8 & 255, gb = rgb & 255;
        int[] gp = new int[d.length];
        for (int i = 0; i < d.length; i++) {
            // Three layers that combine as light does (1 - product of the gaps): a tight, saturating core hugging the tube, and
            // two wide skirts that are LINEAR in the blurred ink. Linear skirts keep dense text from plateauing into a pad and
            // fade to exactly nothing at the kernel edge, so neither a word-wide box nor a per-letter circle shows.
            float s1 = Math.min(1.6F, strength);
            float a1 = 0.78F * (1.0F - (float) Math.exp(-g1[i] * s1 * 3.2F));
            float a2 = Math.min(0.30F, 0.34F * g2[i] * s1);
            float a3 = Math.min(0.16F, 0.16F * g3[i] * s1 * 1.4F);
            float ga = 1.0F - (1.0F - a1) * (1.0F - a2) * (1.0F - a3);
            if (ga <= 0.004F)
                continue;
            // The glow is its own image, added to the scene as light under the letters: colour here, strength in alpha.
            float hot = Math.min(1.0F, g1[i] * strength * 1.1F) * 0.15F;
            float cr = gr + (255.0F - gr) * hot, cg = gg + (255.0F - gg) * hot, cb = gb + (255.0F - gb) * hot;
            gp[i] = Math.round(ga * 255.0F) << 24 | Mth.clamp(Math.round(cr), 0, 255) << 16 | Mth.clamp(Math.round(cg), 0, 255) << 8
                    | Mth.clamp(Math.round(cb), 0, 255);
            glowDrawn = true;
        }
        glow.setRGB(0, 0, w, h, gp, 0, w);
    }

    /** Puts a soft glow of {@code rgb} under whatever is already drawn on the image. */
    private static void halo(BufferedImage img, int rgb, float strength, int radius) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        float[] a = new float[w * h];
        for (int i = 0; i < a.length; i++)
            a[i] = (px[i] >>> 24) / 255.0F;
        // Two spreads, a tight one that hugs the letters and a wide one that fades out, so the glow falls off smoothly.
        float[] tight = a.clone();
        blur(tight, w, h, Math.max(1, radius / 3));
        blur(tight, w, h, Math.max(1, radius / 3));
        blur(a, w, h, Math.max(1, radius));
        blur(a, w, h, Math.max(1, radius));
        float gr = rgb >> 16 & 255, gg = rgb >> 8 & 255, gb = rgb & 255;
        for (int i = 0; i < px.length; i++) {
            // Soft saturation, capped at 0.62: the old straight multiply hit 1.0 around dense text, so the halo became an
            // opaque slab of the glow colour that swallowed the letters (they read as holes) and the gaps between them.
            float x = (a[i] * 0.55F + tight[i] * 0.45F) * strength * 2.0F;
            float ga = (1.0F - (float) Math.exp(-x * 1.6F)) * 0.62F;
            if (ga <= 0.002F)
                continue;
            int s = px[i];
            float sa = (s >>> 24) / 255.0F;
            float oa = sa + ga * (1.0F - sa);
            float k = ga * (1.0F - sa);
            int r = Math.round(((s >> 16 & 255) * sa + gr * k) / oa);
            int g = Math.round(((s >> 8 & 255) * sa + gg * k) / oa);
            int bl = Math.round(((s & 255) * sa + gb * k) / oa);
            px[i] = Math.round(oa * 255.0F) << 24 | Mth.clamp(r, 0, 255) << 16 | Mth.clamp(g, 0, 255) << 8 | Mth.clamp(bl, 0, 255);
        }
        img.setRGB(0, 0, w, h, px, 0, w);
    }

    // ================================================================== drawing

    /** Height in blocks the layer occupies (for the editor's framing). */
    public static float height(HologramLayer layer) {
        Baked b = baked(layer);
        return b == null ? 1.0F : b.lift + b.ph;
    }

    /** Local bounds {minX, minY, minZ, maxX, maxY, maxZ} of a TEXT layer in layer space (for crop wireframe). */
    static float[] localBounds(HologramLayer layer) {
        Baked b = baked(layer);
        if (b == null)
            return new float[] { -0.5F, 0.0F, -0.04F, 0.5F, 1.0F, 0.04F };
        float hw = b.pw * 0.5F;
        if (b.cfg.wrap > 0.0F && b.pw > 0.01F) { // wrapped round the origin: the box takes in the whole ring
            float r = b.cfg.facets > 0
                    ? b.pw / b.cfg.facets / (2.0F * (float) Math.sin(b.cfg.wrap / (2.0F * b.cfg.facets)))
                    : b.pw / b.cfg.wrap;
            r *= Math.max(1.0F, 1.0F + b.cfg.taper);
            float reach = b.cfg.wrap >= (float) Math.PI ? r : r * (float) Math.sin(b.cfg.wrap * 0.5F);
            float back = b.cfg.wrap >= (float) Math.PI ? -r : r * (float) Math.cos(b.cfg.wrap * 0.5F);
            return new float[] { -reach, b.lift, back, reach, b.lift + b.ph, r + 0.04F };
        }
        return new float[] { -hw, b.lift, -0.04F, hw, b.lift + b.ph, 0.04F };
    }

    private static float hash01(int n) {
        n = n * 0x9E3779B1;
        n ^= n >>> 15;
        n *= 0x85EBCA6B;
        n ^= n >>> 13;
        return (n & 0xFFFF) / 65535.0F;
    }

    private static float fxAlpha(Cfg c, double t) {
        return switch (c.fx) {
            case FX_BLINK -> (t * c.fxs * 1.5) % 2.0 < 1.0 ? 1.0F : 0.28F; // never fully gone, or the sign is unreadable half the time
            case FX_PULSE -> 0.7F + 0.3F * (float) Math.sin(t * c.fxs * Math.PI * 1.2);
            case FX_FLICKER -> {
                float n = hash01((int) Math.floor(t * c.fxs * 14.0));
                yield n < 0.12F ? 0.35F : n < 0.2F ? 0.7F : 1.0F;
            }
            default -> 1.0F;
        };
    }

    private static int argb(int rgb, float a) {
        return Mth.clamp(Math.round(a * 255.0F), 0, 255) << 24 | rgb & 0xFFFFFF;
    }

    private static int shade(int rgb, float k) {
        int r = Mth.clamp(Math.round((rgb >> 16 & 255) * k), 0, 255);
        int g = Mth.clamp(Math.round((rgb >> 8 & 255) * k), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 255) * k), 0, 255);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** Radius of the vertical cylinder the board is being drawn round (blocks), 0 = flat. Set by {@link #draw} for a wrapped layer. */
    private static float bendR;
    /**
     * Faceted wrap (a prism of flat panels, the blocky look): the facet tables, filled by {@link #buildFacets}. Facet {@code f}
     * starts {@code FU[f]} along the unrolled board, is {@code FL[f]} long, begins at layer-space {@code (FX[f], FZ[f])} and
     * faces the angle whose sine and cosine are {@code FSIN/FCOS}. {@code bendN} is the facet count (0 = smooth curve) and
     * {@code bendPanel} the facet of the cell being emitted (-1 = work it out from x).
     */
    private static int bendN, bendPanel = -1;
    private static float bendHalfW, bendBack = 1.0F, bendTaper, bendY0, bendH = 1.0F;
    private static final float[] FU = new float[40], FL = new float[40], FX = new float[40], FZ = new float[40],
            FSIN = new float[40], FCOS = new float[40];

    private static int facetAt(float along) {
        int i = bendN - 1;
        while (i > 0 && along < FU[i])
            i--;
        return i;
    }

    /**
     * Fills the facet tables for {@code facets} panels over the board's width {@code pw}. A full turn with {@code bevel} > 0
     * puts a narrow angled panel (that fraction of each panel's share) on every corner: an equiangular 2n-gon with
     * alternating side lengths, which always closes. Otherwise n equal panels. Returns the circumradius.
     */
    private static float buildFacets(Cfg c, float pw) {
        int n = c.facets;
        float s = pw / n;
        float wrap = c.wrap;
        float bev = wrap >= 6.2F ? c.bevel : 0.0F;
        float step = wrap / n;
        float max = 0.0F;
        if (bev > 0.001F) {
            float m = s * (1.0F - bev), ch = s * bev;
            bendN = 2 * n;
            float px = 0.0F, pz = 0.0F, sx = 0.0F, sz = 0.0F;
            for (int f = 0; f < bendN; f++) {
                int k = f / 2;
                boolean main = (f & 1) == 0;
                float psi = -wrap * 0.5F + (k + 1) * step + (main ? 0.0F : step * 0.5F);
                FU[f] = k * s + (main ? 0.0F : m);
                FL[f] = main ? m : ch;
                FSIN[f] = (float) Math.sin(psi);
                FCOS[f] = (float) Math.cos(psi);
                FX[f] = px;
                FZ[f] = pz;
                sx += px;
                sz += pz;
                px += FL[f] * FCOS[f];
                pz -= FL[f] * FSIN[f];
            }
            sx /= bendN; // the polygon is symmetric about its middle, so the mean corner is the centre
            sz /= bendN;
            for (int f = 0; f < bendN; f++) {
                FX[f] -= sx;
                FZ[f] -= sz;
            }
        } else {
            bendN = n;
            float apo = s / (2.0F * (float) Math.tan(step * 0.5F));
            for (int f = 0; f < n; f++) {
                float psi = -wrap * 0.5F + (f + 1) * step;
                FU[f] = f * s;
                FL[f] = s;
                FSIN[f] = (float) Math.sin(psi);
                FCOS[f] = (float) Math.cos(psi);
                FX[f] = apo * FSIN[f] - s * 0.5F * FCOS[f];
                FZ[f] = apo * FCOS[f] + s * 0.5F * FSIN[f];
            }
        }
        for (int f = 0; f < bendN; f++)
            max = Math.max(max, (float) Math.hypot(FX[f], FZ[f]));
        return max;
    }

    /** Brightness factor for the wrapped cell around board x = {@code xm}: {@link #bendBack} when it faces away from the viewer. */
    private static float backDim(PoseStack.Pose p, float xm) {
        if (bendBack >= 0.999F)
            return 1.0F;
        float sn, cs, px, pz;
        if (bendN > 0) {
            int i = bendPanel >= 0 ? bendPanel : facetAt(xm + bendHalfW);
            sn = FSIN[i];
            cs = FCOS[i];
            px = FX[i] + FL[i] * 0.5F * cs;
            pz = FZ[i] - FL[i] * 0.5F * sn;
        } else {
            float th = xm / bendR;
            sn = (float) Math.sin(th);
            cs = (float) Math.cos(th);
            px = bendR * sn;
            pz = bendR * cs;
        }
        Vector3f pos = p.pose().transformPosition(px, 0.0F, pz, TMP_V1);
        Vector3f nrm = p.pose().transformDirection(sn, 0.0F, cs, TMP_V2);
        return nrm.dot(pos) > 0.0F ? bendBack : 1.0F;
    }
    /** Scanlines: row height in blocks (0 = off), how far the rows have crawled, and how dark the odd rows get. */
    private static float scanPitch, scanPhase, scanDark;
    /** The current burst of sideways glitching: its step number (< 0 = calm) and strength in blocks. */
    private static int scanStep = -1;
    private static float scanJit;
    private static final float[] SCAN_Y = new float[160];
    private static final float[] SCAN_X = new float[140];

    private static void vtx(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v, int color,
                            int light, float nx, float ny, float nz) {
        if (bendN > 0) {
            // Prism: the board's x is a distance along the unrolled facets; each facet is a flat plane at its own angle.
            float along = x + bendHalfW;
            int i = bendPanel >= 0 ? bendPanel : facetAt(along);
            float e = along - FU[i];
            float sn = FSIN[i], cs = FCOS[i];
            float zz = FZ[i] - e * sn + z * cs;
            x = FX[i] + e * cs + z * sn;
            z = zz;
            float nx2 = nx * cs + nz * sn;
            nz = -nx * sn + nz * cs;
            nx = nx2;
        } else if (bendR > 0.0F) {
            // Wrapped round an object: the x along the board becomes an angle on a circle, the board's own depth (z) the
            // distance outside it. Seen from inside the ring the text is mirrored, which is what a hologram looks like.
            float th = x / bendR;
            float sn = (float) Math.sin(th), cs = (float) Math.cos(th);
            float rr = bendR + z;
            x = rr * sn;
            z = rr * cs;
            float nx2 = nx * cs + nz * sn;
            nz = -nx * sn + nz * cs;
            nx = nx2;
        }
        if (bendTaper != 0.0F && bendR > 0.0F) { // tapered: wider (or narrower) towards the top
            float k = 1.0F + bendTaper * (y - bendY0) / bendH;
            x *= k;
            z *= k;
        }
        vc.addVertex(p, x, y, z)
                .setColor(color)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(p, nx, ny, nz);
    }

    /** A front-facing quad with a colour per corner (bottom-left, bottom-right, top-right, top-left). */
    private static void quad(VertexConsumer vc, PoseStack.Pose p, float x0, float y0, float x1, float y1, float z,
                             float ua, float ub, float vTop, float vBot, int cbl, int cbr, int ctr, int ctl, int light) {
        if (bendR <= 0.0F && scanPitch <= 0.0F) {
            vtx(vc, p, x0, y0, z, ua, vBot, cbl, light, 0, 0, 1);
            vtx(vc, p, x1, y0, z, ub, vBot, cbr, light, 0, 0, 1);
            vtx(vc, p, x1, y1, z, ub, vTop, ctr, light, 0, 0, 1);
            vtx(vc, p, x0, y1, z, ua, vTop, ctl, light, 0, 0, 1);
            return;
        }
        // Wrapped and/or scanlined: cut the quad into columns (about 6 degrees each, so a curve is smooth) and rows (one
        // scanline each; every other row is dimmed, a few slide sideways in a glitch burst) and emit each cell on its own.
        float[] xs = SCAN_X;
        int nx = 1;
        xs[0] = x0;
        if (bendN > 0) { // a prism: cut exactly on the facet edges, each piece is flat
            for (int f = 1; f < bendN && nx < xs.length - 2; f++) {
                float xb = FU[f] - bendHalfW;
                if (xb > x0 + 1.0e-4F && xb < x1 - 1.0e-4F)
                    xs[nx++] = xb;
            }
        } else if (bendR > 0.0F) {
            int n = Mth.clamp((int) Math.ceil((x1 - x0) / (bendR * 0.105F)), 1, 120);
            for (int i = 1; i < n; i++)
                xs[nx++] = x0 + (x1 - x0) * i / n;
        }
        xs[nx] = x1;
        float[] ys = SCAN_Y;
        int ny = 1;
        ys[0] = y0;
        if (scanPitch > 0.0F && (y1 - y0) / scanPitch < ys.length - 3) {
            float yb = ((float) Math.floor((y0 + scanPhase) / scanPitch) + 1.0F) * scanPitch - scanPhase;
            while (yb < y1 - 1.0e-4F && ny < ys.length - 2) {
                if (yb > y0 + 1.0e-4F)
                    ys[ny++] = yb;
                yb += scanPitch;
            }
        }
        ys[ny] = y1;
        for (int iy = 0; iy < ny; iy++) {
            float ya = ys[iy], yb = ys[iy + 1];
            float ta = (ya - y0) / Math.max(1.0e-6F, y1 - y0), tb = (yb - y0) / Math.max(1.0e-6F, y1 - y0);
            float rowMul = 1.0F;
            float shift = 0.0F;
            if (scanPitch > 0.0F) {
                int k = (int) Math.floor(((ya + yb) * 0.5F + scanPhase) / scanPitch);
                if ((k & 1) != 0)
                    rowMul = scanDark;
                if (scanStep >= 0 && hash01(k * 7 + scanStep * 131) > 0.8F)
                    shift = (hash01(k * 13 + scanStep * 17) - 0.5F) * scanJit;
            }
            for (int ix = 0; ix < nx; ix++) {
                float sa = (xs[ix] - x0) / Math.max(1.0e-6F, x1 - x0), sb = (xs[ix + 1] - x0) / Math.max(1.0e-6F, x1 - x0);
                float xa = xs[ix] + shift, xb = xs[ix + 1] + shift;
                if (bendN > 0)
                    bendPanel = facetAt((xs[ix] + xs[ix + 1]) * 0.5F + bendHalfW);
                float bd = bendR > 0.0F ? backDim(p, (xs[ix] + xs[ix + 1]) * 0.5F) : 1.0F;
                // The far side of a see-through wrap is dimmed, but its letters still passed the depth pass's alpha cut and
                // punched grey cut-outs through the sky behind it: it writes no depth.
                if (depthOnly && bd < 0.999F)
                    continue;
                float cellMul = rowMul * bd;
                int c00 = scaleAlpha(bilerpArgb(cbl, cbr, ctr, ctl, sa, ta), cellMul);
                int c10 = scaleAlpha(bilerpArgb(cbl, cbr, ctr, ctl, sb, ta), cellMul);
                int c11 = scaleAlpha(bilerpArgb(cbl, cbr, ctr, ctl, sb, tb), cellMul);
                int c01 = scaleAlpha(bilerpArgb(cbl, cbr, ctr, ctl, sa, tb), cellMul);
                float ua2 = ua + (ub - ua) * sa, ub2 = ua + (ub - ua) * sb;
                float vA = vBot + (vTop - vBot) * ta, vB = vBot + (vTop - vBot) * tb;
                vtx(vc, p, xa, ya, z, ua2, vA, c00, light, 0, 0, 1);
                vtx(vc, p, xb, ya, z, ub2, vA, c10, light, 0, 0, 1);
                vtx(vc, p, xb, yb, z, ub2, vB, c11, light, 0, 0, 1);
                vtx(vc, p, xa, yb, z, ua2, vB, c01, light, 0, 0, 1);
            }
        }
        bendPanel = -1;
    }

    /** The colour at {@code (s, t)} (0..1 across, 0..1 up) of a quad whose corners are bottom-left, bottom-right, top-right, top-left. */
    private static int bilerpArgb(int cbl, int cbr, int ctr, int ctl, float s, float t) {
        if (cbl == cbr && cbl == ctr && cbl == ctl)
            return cbl;
        int out = 0;
        for (int sh = 0; sh < 32; sh += 8) {
            float bot = (cbl >>> sh & 255) * (1.0F - s) + (cbr >>> sh & 255) * s;
            float top = (ctl >>> sh & 255) * (1.0F - s) + (ctr >>> sh & 255) * s;
            out |= Mth.clamp(Math.round(bot * (1.0F - t) + top * t), 0, 255) << sh;
        }
        return out;
    }

    private static int scaleAlpha(int argb, float k) {
        if (k >= 0.999F)
            return argb;
        return Mth.clamp(Math.round((argb >>> 24) * k), 0, 255) << 24 | argb & 0xFFFFFF;
    }

    /**
     * Starts the hologram finish for the text quads that follow (scanlines crawling up, rare sideways glitch bursts);
     * {@link #scanEnd} stops it. Nothing happens for a layer without {@code holo}.
     */
    private static void scanBegin(Cfg c, double t, float height) {
        if (c.holo <= 0.0F)
            return;
        scanPitch = Math.max(height / 140.0F, 0.025F * c.hlines); // fine lines (chunky ones read as blinds), but few enough to fit SCAN_Y
        scanDark = 1.0F - 0.3F * c.holo;
        scanPhase = (float) ((t * 0.35 * c.hspeed) % (scanPitch * 2.0));
        int step = (int) Math.floor(t * 9.0);
        boolean burst = hash01(step / 4 * 29 + 3) > 0.86F && c.holo > 0.2F && c.hglitch > 0.0F;
        scanStep = burst ? step : -1;
        scanJit = 0.07F * c.holo * c.hglitch; // 0.16 tore the text apart on a bright sky
    }

    private static void scanEnd() {
        scanPitch = 0.0F;
        scanStep = -1;
    }

    private static void box(VertexConsumer vc, PoseStack.Pose p, float x0, float y0, float z0, float x1, float y1, float z1,
                            int rgb, int light) {
        int front = shade(rgb, 0.9F), side = shade(rgb, 0.7F), top = shade(rgb, 1.0F), bottom = shade(rgb, 0.5F);
        vtx(vc, p, x0, y0, z1, 0, 0, front, light, 0, 0, 1);
        vtx(vc, p, x1, y0, z1, 0, 0, front, light, 0, 0, 1);
        vtx(vc, p, x1, y1, z1, 0, 0, front, light, 0, 0, 1);
        vtx(vc, p, x0, y1, z1, 0, 0, front, light, 0, 0, 1);
        vtx(vc, p, x0, y0, z0, 0, 0, front, light, 0, 0, -1);
        vtx(vc, p, x0, y1, z0, 0, 0, front, light, 0, 0, -1);
        vtx(vc, p, x1, y1, z0, 0, 0, front, light, 0, 0, -1);
        vtx(vc, p, x1, y0, z0, 0, 0, front, light, 0, 0, -1);
        vtx(vc, p, x0, y0, z0, 0, 0, side, light, -1, 0, 0);
        vtx(vc, p, x0, y0, z1, 0, 0, side, light, -1, 0, 0);
        vtx(vc, p, x0, y1, z1, 0, 0, side, light, -1, 0, 0);
        vtx(vc, p, x0, y1, z0, 0, 0, side, light, -1, 0, 0);
        vtx(vc, p, x1, y0, z0, 0, 0, side, light, 1, 0, 0);
        vtx(vc, p, x1, y1, z0, 0, 0, side, light, 1, 0, 0);
        vtx(vc, p, x1, y1, z1, 0, 0, side, light, 1, 0, 0);
        vtx(vc, p, x1, y0, z1, 0, 0, side, light, 1, 0, 0);
        vtx(vc, p, x0, y1, z0, 0, 0, top, light, 0, 1, 0);
        vtx(vc, p, x0, y1, z1, 0, 0, top, light, 0, 1, 0);
        vtx(vc, p, x1, y1, z1, 0, 0, top, light, 0, 1, 0);
        vtx(vc, p, x1, y1, z0, 0, 0, top, light, 0, 1, 0);
        vtx(vc, p, x0, y0, z0, 0, 0, bottom, light, 0, -1, 0);
        vtx(vc, p, x1, y0, z0, 0, 0, bottom, light, 0, -1, 0);
        vtx(vc, p, x1, y0, z1, 0, 0, bottom, light, 0, -1, 0);
        vtx(vc, p, x0, y0, z1, 0, 0, bottom, light, 0, -1, 0);
    }

    private static float tri(double x) {
        double f = x - Math.floor(x);
        return (float) (f < 0.5 ? f * 2.0 : 2.0 - f * 2.0);
    }

    /**
     * Draws a text layer, bottom-centred on its origin; pushes and pops its own pose. {@code bb} faces turn the whole
     * board about its centre like image billboards do.
     */
    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer,
                            float offX, float offY, float offZ, float angleX, float angleY, float angleZ,
                            float sx, float sy, int light, double seconds) {
        Baked b = baked(layer);
        if (b == null)
            return;
        Cfg c = b.cfg;
        pose.pushPose();
        if (c.bb == 0) {
            if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                pose.translate(offX, offY, offZ);
            if (angleY != 0.0F)
                pose.mulPose(TMP_QUAT.rotationY(angleY * Mth.DEG_TO_RAD));
            if (angleX != 0.0F)
                pose.mulPose(TMP_QUAT.rotationX(angleX * Mth.DEG_TO_RAD));
            if (angleZ != 0.0F)
                pose.mulPose(TMP_QUAT.rotationZ(angleZ * Mth.DEG_TO_RAD));
            if (sx != 1.0F || sy != 1.0F)
                pose.scale(sx, sy, sx);
        } else {
            float cy = b.lift + b.ph * 0.5F;
            Matrix4f parent = pose.last().pose();
            Vector3f centre = parent.transformPosition(offX, offY + cy * sy, offZ, TMP_V1);
            Vector3f parentScale = parent.getScale(TMP_V2);
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            Quaternionf facing = c.bb == 1
                    ? TMP_QUAT.set(camera.rotation())
                    : TMP_QUAT.rotationY((float) Math.PI - camera.getYRot() * Mth.DEG_TO_RAD);
            pose.last().pose().identity().translate(centre).rotate(facing);
            pose.last().normal().identity().rotate(facing);
            pose.scale(parentScale.x * sx, parentScale.y * sy, parentScale.x * sx);
            pose.translate(0.0F, -cy, 0.0F);
        }
        int lit = c.lit || layer.fullbright() ? LightTexture.FULL_BRIGHT : light;
        float depth = c.slab ? 0.07F : 0.0F;
        float hw = b.pw * 0.5F;
        float y0 = b.lift;
        HologramCrop crop = layer.crop();
        boolean cropped = crop.isActiveFor(HologramLayer.Kind.TEXT);
        if (cropped && crop.isEmpty2D()) {
            pose.popPose();
            return;
        }
        MultiBufferSource drawOut = cropped
                ? ClippingBuffer.begin(out, pose.last().pose(), crop, -hw, y0, -1.0F, hw, y0 + b.ph, 1.0F, true)
                : out;
        try {
        if (c.slab || !c.mount.equals("none")) {
            VertexConsumer solid = drawOut.getBuffer(RenderType.entityTranslucent(WHITE));
            PoseStack.Pose p = pose.last();
            if (c.slab) {
                int slabRgb = c.frame.equals("none") ? (c.bg.equals("none") ? 0x303030 : lerpRgb(c.bgc, 0x000000, 0.3F)) : lerpRgb(c.framec, 0x000000, 0.35F);
                box(solid, p, -hw, y0, -depth * 0.5F, hw, y0 + b.ph, depth * 0.5F, slabRgb, light);
            }
            float pt = 0.1F;
            float pz = depth * 0.5F;
            switch (c.mount) {
                case "post" -> box(solid, p, -pt, 0.0F, -pt - pz, pt, y0, pt - pz, c.mc, light);
                case "posts" -> {
                    float px = hw * 0.62F;
                    box(solid, p, -px - pt, 0.0F, -pt - pz, -px + pt, y0, pt - pz, c.mc, light);
                    box(solid, p, px - pt, 0.0F, -pt - pz, px + pt, y0, pt - pz, c.mc, light);
                }
                case "chains" -> {
                    float px = hw - Math.min(0.2F, hw * 0.3F);
                    float top = y0 + b.ph;
                    float ct = 0.02F;
                    box(solid, p, -px - ct, top, -ct, -px + ct, top + c.mh, ct, c.mc, light);
                    box(solid, p, px - ct, top, -ct, px + ct, top + c.mh, ct, c.mc, light);
                }
                default -> {
                }
            }
        }

        if (c.slab || !c.mount.equals("none"))
            flush(RenderType.entityTranslucent(WHITE));

        // A wrapped board is one surface round the layer's origin: one face is enough, since nothing culls it and from the
        // far side (inside the ring) the same text shows mirrored, which is the hologram look.
        boolean ring = c.wrap > 0.0F && b.pw > 0.01F;
        bendR = ring ? b.pw / c.wrap : 0.0F;
        bendN = 0;
        bendBack = ring ? c.hback : 1.0F;
        bendTaper = ring ? c.taper : 0.0F;
        bendY0 = b.lift;
        bendH = Math.max(0.01F, b.ph);
        bendHalfW = b.pw * 0.5F;
        if (ring && c.facets > 0)
            bendR = buildFacets(c, b.pw); // the circumradius: keeps the "wrapped" flag and the bounds honest
        int faces = c.sides && !ring ? 2 : 1;
        for (int face = 0; face < faces; face++) {
            pose.pushPose();
            if (face == 1)
                pose.mulPose(TMP_QUAT.rotationY((float) Math.PI));
            // Without a slab the two faces would share one plane and the back one shows through the front
            // (a ticker's badge appeared mirrored at the other end), so split them a little.
            float zOff = (depth > 0.0F ? depth : faces == 2 ? 0.024F : 0.0F) * 0.5F;
            if (zOff != 0.0F)
                pose.translate(0.0F, 0.0F, zOff);
            // No slab means nothing hides the far face, and its letters show mirrored through the near one (glow and
            // letter motion make that obvious), so draw only the face that looks at the camera. The pose is
            // camera-relative: the face is visible when its normal points back at the origin.
            if (faces == 2 && depth <= 0.0F) {
                var m = pose.last().pose();
                Vector3f pos = m.transformPosition(0.0F, 0.0F, 0.0F, TMP_V1);
                Vector3f nrm = m.transformDirection(0.0F, 0.0F, 1.0F, TMP_V2);
                if (nrm.dot(pos) > 0.0F) {
                    pose.popPose();
                    continue;
                }
            }
            drawFace(pose.last(), drawOut, b, c, lit, seconds, face == 1);
            pose.popPose();
        }
        if (c.depth) {
            // The glass types do not write depth, so a pack's clouds (drawn after the hologram, depth-tested against a depth
            // buffer that never saw the text) painted over the letters. Once everything is drawn, write the letters'
            // solid pixels into the depth buffer alone (no colour, alpha-cut), so later passes stop behind them.
            depthOnly = true;
            try {
                for (int face = 0; face < faces; face++) {
                    pose.pushPose();
                    if (face == 1)
                        pose.mulPose(TMP_QUAT.rotationY((float) Math.PI));
                    float zOff = (depth > 0.0F ? depth : faces == 2 ? 0.024F : 0.0F) * 0.5F;
                    if (zOff != 0.0F)
                        pose.translate(0.0F, 0.0F, zOff);
                    drawFace(pose.last(), drawOut, b, c, lit, seconds, face == 1);
                    pose.popPose();
                }
            } finally {
                depthOnly = false;
            }
        }
        } finally {
            bendR = 0.0F;
            bendBack = 1.0F;
            bendTaper = 0.0F;
            bendN = 0;
            bendPanel = -1;
            scanEnd();
            if (cropped)
                ClippingBuffer.flushShared();
            pose.popPose();
        }
    }

    /**
     * Ends one render type's batch now. The buffer source otherwise draws its started types in no order we control, and
     * these layers depend on it: board, then bulbs, then text, then the flicker pass. With the text drawn before the
     * board, the board covers it (or, where it wrote depth, the text cut holes in the board).
     */
    private static void flush(RenderType type) {
        // endBatch(type) alone left the batch pending here (the text still drew before its board), so end everything
        // started so far; at each call only the batch just written is waiting.
        ClippingBuffer.flushPendingShared();
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
    }

    /**
     * The render type for the board. A see-through board round an object (wrap, board alpha under 0.95) must not write
     * depth, or its near side would hide the far side's panels and text: the whole point of a glass prism.
     */
    private static RenderType boardType(ResourceLocation tex, Cfg c) {
        return bendR > 0.0F && c.bga < 0.95F ? TextTypes.glass(tex) : TextTypes.panel(tex);
    }

    /** True during the depth-only pass that follows a layer's colour passes (see {@link TextTypes#depth}). */
    private static boolean depthOnly;

    private static void drawFace(PoseStack.Pose p, MultiBufferSource out, Baked b, Cfg c, int light, double t, boolean back) {
        float hw = b.pw * 0.5F;
        float y0 = b.lift;
        int white = 0xFFFFFFFF;

        int boardCol = white;
        float music = c.bsync != 0 && !depthOnly ? musicLevel(b, c) : -1.0F;
        overlayGain = music < 0.0F ? 1.0F : 0.35F + 2.2F * music;
        if (music >= 0.0F) {
            // follows the music: dim in silence (never dark, the text must still read), full on a hit
            int k = Math.round((0.62F + 0.38F * music) * 255.0F);
            boardCol = 0xFF000000 | k << 16 | k << 8 | k;
        } else if (c.banim == BA_BREATHE) {
            int k = Math.round((0.68F + 0.32F * (0.5F + 0.5F * (float) Math.sin(t * c.bas * 2.2))) * 255.0F);
            boardCol = 0xFF000000 | k << 16 | k << 8 | k;
        }
        if (depthOnly) {
            // depth-only pass: no board, only the text below
        } else if (b.base != null) {
            // moving background: base fill (writes depth), the sliding pattern, then frame/badge/LEDs on top
            RenderType bt = boardType(b.base, c);
            quad(out.getBuffer(bt), p, -hw, y0, hw, y0 + b.ph, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F, boardCol, boardCol, boardCol, boardCol, light);
            flush(bt);
            RenderType mt = TextTypes.glass(b.marks);
            drawMarks(out.getBuffer(mt), p, b, c, -hw, y0, t, boardCol, light);
            flush(mt);
            if (b.panel != null) {
                RenderType ot = TextTypes.glass(b.panel);
                quad(out.getBuffer(ot), p, -hw, y0, hw, y0 + b.ph, 0.002F, 0.0F, 1.0F, 0.0F, 1.0F, boardCol, boardCol, boardCol, boardCol, light);
                flush(ot);
            }
        } else if (b.panel != null) {
            // panel (background, frame, badge, unlit LEDs)
            RenderType pt = boardType(b.panel, c);
            VertexConsumer vc = out.getBuffer(pt);
            quad(vc, p, -hw, y0, hw, y0 + b.ph, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F, boardCol, boardCol, boardCol, boardCol, light);
            flush(pt);
        }
        if (!depthOnly && !c.bg.equals("none") && (c.banim == BA_SHIMMER || c.banim == BA_SCAN)) {
            RenderType gt = TextTypes.glass(WHITE);
            if (c.banim == BA_SHIMMER)
                drawShimmer(out.getBuffer(gt), p, b, c, -hw, y0, t);
            else
                drawScan(out.getBuffer(gt), p, b, c, -hw, y0, t);
            flush(gt);
        }
        if (!depthOnly && c.banim == BA_CHASE && (!c.bg.equals("none") || !c.frame.equals("none"))) {
            HologramProcedural.ensureGlow();
            RenderType ct = TextTypes.glass(HologramProcedural.GLOW);
            drawChase(out.getBuffer(ct), p, b, c, -hw, y0, t);
            flush(ct);
        }

        // marquee bulbs
        if (!depthOnly && b.bulbs.length > 0) {
            HologramProcedural.ensureGlow();
            RenderType bt = TextTypes.glass(HologramProcedural.GLOW);
            VertexConsumer vc = out.getBuffer(bt);
            int bulbRgb = lerpRgb(c.framec, 0xFFFFFF, 0.5F);
            int phase = (int) Math.floor(t * c.fxs * 4.0);
            float s = b.bulbSize * 0.5F;
            for (int i = 0; i < b.bulbs.length; i += 2) {
                boolean on = c.fx == FX_NONE || (i / 2 + phase) % 3 == 0;
                int col = argb(bulbRgb, on ? 1.0F : 0.28F);
                float cx = -hw + b.bulbs[i];
                float cy = y0 + b.bulbs[i + 1];
                float sz = on ? s : s * 0.55F;
                quad(vc, p, cx - sz, cy - sz, cx + sz, cy + sz, 0.003F, 0.0F, 1.0F, 0.0F, 1.0F, col, col, col, col, LightTexture.FULL_BRIGHT);
            }
            flush(bt);
        }

        // text window
        float wx0 = -hw + b.wx;
        float wy0 = y0 + b.wy;
        float iw = b.iw, ih = b.ih;
        float alpha = c.fx == FX_BROKEN || c.fx == FX_TYPE ? 1.0F : fxAlpha(c, t);
        if (c.holo > 0.0F) {
            // a hologram is a little see-through and its light wavers now and then (never below 0.7 of its level, so it reads)
            float waver = hash01((int) Math.floor(t * 11.0) + 71) < 0.07F ? 0.75F : 1.0F;
            alpha *= (1.0F - 0.05F * c.holo) * waver; // the letters stay solid; the glass (board opacity) is what is see-through
        }
        if (!depthOnly)
            scanBegin(c, t, ih);

        boolean horiz = c.scroll == LEFT || c.scroll == RIGHT || c.scroll == BOUNCE;
        boolean vertical = c.scroll == UP || c.scroll == DOWN;
        float uOff = 0.0F, vOff = 0.0F;
        if (c.scroll == LEFT)
            uOff = (float) ((t * c.speed / b.sw) % 1.0);
        else if (c.scroll == RIGHT)
            uOff = (float) (1.0 - (t * c.speed / b.sw) % 1.0);
        else if (c.scroll == BOUNCE && b.sw > b.iw + 0.001F)
            uOff = tri(t * c.speed / (2.0F * (b.sw - b.iw))) * (b.sw - b.iw) / b.sw;
        else if (c.scroll == UP)
            vOff = (float) ((t * c.speed / b.sh) % 1.0);
        else if (c.scroll == DOWN)
            vOff = (float) (1.0 - (t * c.speed / b.sh) % 1.0);
        if (b.cell > 0.0F) {
            // An LED board steps a whole dot at a time instead of sliding.
            if (horiz)
                uOff = Mth.floor(uOff * b.sw / b.cell) * b.cell / b.sw;
            if (vertical)
                vOff = Mth.floor(vOff * b.sh / b.cell) * b.cell / b.sh;
        }
        float uSpan = horiz ? iw / b.sw : 1.0F;
        float vSpan = vertical ? ih / b.sh : 1.0F;

        // typing reveals the text left to right
        float tMax = 1.0F;
        if (c.fx == FX_TYPE && b.cell == 0.0F) {
            float len = c.totalChars;
            float rate = c.fxs * 6.0F;
            double cycle = len / rate + 1.6;
            float frac = (float) Math.min(1.0, (t % cycle) * rate / len);
            tMax = Mth.clamp((b.tx0 + frac * (b.tx1 - b.tx0) + 0.02F) / iw, 0.0F, 1.0F);
        }

        float zStrip = 0.004F;
        // Pass 0 is the bloom (additive light, no depth), pass 1 the letters over it, so a neighbour's halo can never
        // discolour a finished letter and the depth pass below sees the letters alone.
        for (int pass = b.glow != null && !depthOnly ? 0 : 1; pass < 2; pass++) {
        // Scanlines slice the letters, not their light: the bloom is drawn plain.
        if (pass == 0)
            scanEnd();
        else if (!depthOnly)
            scanBegin(c, t, ih);
        float gpad = pass == 0 ? b.glowPad : 0.0F;
        ResourceLocation stripTex = pass == 0 ? b.glow : b.strip;
        RenderType st = pass == 0 ? TextTypes.add(stripTex) : depthOnly ? TextTypes.depth(stripTex) : TextTypes.glass(stripTex);
        VertexConsumer vc = out.getBuffer(st);
        if (b.gn > 0) {
            drawLetters(vc, p, b, c, wx0, wy0, ih, alpha, t, light, back, pass == 0);
        } else {
            // boundaries along the scroll axis, with edge fade and rainbow colour
            boolean fading = c.fade && (horiz || vertical);
            float[] ts = TMP_TS;
            int tsLen = 0;
            ts[tsLen++] = 0.0F;
            if (fading) {
                float len = horiz ? iw : ih;
                float f = Math.min(0.45F, 0.3F / Math.max(len, 0.01F));
                ts[tsLen++] = f;
                ts[tsLen++] = 1.0F - f;
            }
            if (c.fill == RAINBOW)
                for (int i = 1; i < 24; i++)
                    ts[tsLen++] = i / 24.0F;
            ts[tsLen++] = 1.0F;
            if (tsLen > 2)
                java.util.Arrays.sort(ts, 0, tsLen);

            for (int i = 0; i + 1 < tsLen; i++) {
                float ta = ts[i], tb = ts[i + 1];
                if (tb - ta < 1.0e-4F)
                    continue;
                float ea = fading && ta <= 1.0e-4F ? 0.0F : 1.0F;
                float eb = fading && tb >= 1.0F - 1.0e-4F ? 0.0F : 1.0F;
                int ca = textColor(c, ta, t, alpha * ea), cb = textColor(c, tb, t, alpha * eb);
                if (!vertical) {
                    if (ta >= tMax)
                        break;
                    float tbe = Math.min(tb, tMax);
                    quad(vc, p, wx0 + ta * iw, wy0 - gpad, wx0 + tbe * iw, wy0 + ih + gpad, zStrip,
                            uOff + ta * uSpan, uOff + tbe * uSpan, vOff, vOff + vSpan, ca, cb, cb, ca, light);
                } else {
                    quad(vc, p, wx0, wy0 + (1.0F - tb) * ih, wx0 + iw, wy0 + (1.0F - ta) * ih, zStrip,
                            0.0F, 1.0F, vOff + ta * vSpan, vOff + tb * vSpan, cb, cb, ca, ca, light);
                }
            }
        }

        flush(st);
        }
        if (b.flick != null) {
            boolean lit = hash01((int) Math.floor(t * c.fxs * 7.0) + 31) > 0.4F;
            float on = lit ? 1.0F : 0.6F; // an unlit tube still shows (0.22 vanished under shader packs); its light is what goes out
            float buzz = 0.9F + 0.1F * hash01((int) Math.floor(t * 40.0));
            int col = argb(0xFFFFFF, on * buzz);
            if (b.glowFlick != null && !depthOnly) {
                scanEnd();
                int gcol = argb(0xFFFFFF, lit ? on * buzz : 0.12F);
                RenderType gt = TextTypes.add(b.glowFlick);
                VertexConsumer gv = out.getBuffer(gt);
                quad(gv, p, wx0, wy0 - b.glowPad, wx0 + iw, wy0 + ih + b.glowPad, 0.005F, 0.0F, 1.0F, 0.0F, 1.0F, gcol, gcol, gcol, gcol, light);
                flush(gt);
                scanBegin(c, t, ih);
            }
            RenderType ft = depthOnly ? TextTypes.depth(b.flick) : TextTypes.glass(b.flick);
            VertexConsumer fv = out.getBuffer(ft);
            quad(fv, p, wx0, wy0, wx0 + iw, wy0 + ih, 0.006F, 0.0F, 1.0F, 0.0F, 1.0F, col, col, col, col, light);
            flush(ft);
        }
        scanEnd();
    }

    /** Strength of the board overlays this frame (shine, scan, chase); above 1 on a loud hit when the board follows music. */
    private static float overlayGain = 1.0F;
    private static final class Env {
        float env;
        long at;
    }

    private static final Map<Baked, Env> MUSIC = new IdentityHashMap<>();
    private static final float[] SIG = new float[5];

    /**
     * The music signal a board follows (beat, bass or level, 0..1), with a fast attack and a slow release so a hit
     * flashes and then fades instead of flickering. Sampled the way audio modulations are (every playing jukebox and
     * music sound, plus system audio when enabled), at the hologram being drawn.
     */
    private static float musicLevel(Baked b, Cfg c) {
        AudioHub.sample(HologramAudioMod.Source.AUTO, HologramAudioEval.listenAt(), SIG);
        float raw = switch (c.bsync) {
            case 1 -> SIG[4];
            case 2 -> SIG[1];
            default -> SIG[0];
        };
        if (devMusic >= 0.0F)
            raw = devMusic;
        if (MUSIC.size() > 64)
            MUSIC.clear();
        Env st = MUSIC.computeIfAbsent(b, k -> new Env());
        long now = System.nanoTime();
        if (st.at == 0L) {
            st.env = raw;
        } else {
            float dt = Mth.clamp((now - st.at) * 1.0E-9F, 0.0F, 0.25F);
            float tau = raw > st.env ? 0.03F : 0.35F;
            st.env += (raw - st.env) * (1.0F - (float) Math.exp(-dt / tau));
        }
        st.at = now;
        return Mth.clamp(st.env, 0.0F, 1.0F);
    }

    /** Dev checks: a fixed music signal instead of the audio taps (-1 = real audio). */
    public static float devMusic = -1.0F;

    /**
     * The board's outline as horizontal slices {@code {yBottom, yTop, xLeft, xRight}} (blocks, from the board's
     * bottom-left), following its rounded corners so overlays and a moving pattern stay inside it.
     */
    private static float[][] slices(Baked b) {
        if (b.slices != null)
            return b.slices;
        float r = b.radius;
        if (r <= 0.005F) {
            b.slices = new float[][] { { 0.0F, b.ph, 0.0F, b.pw } };
            return b.slices;
        }
        int n = 6;
        float[][] out = new float[2 * n + 1][];
        for (int i = 0; i < n; i++) {
            float ya = r * i / n, yb = r * (i + 1) / n;
            float dy = r - (ya + yb) * 0.5F;
            float in = r - (float) Math.sqrt(Math.max(0.0F, r * r - dy * dy));
            out[i] = new float[] { ya, yb, in, b.pw - in };
            out[2 * n - i] = new float[] { b.ph - yb, b.ph - ya, in, b.pw - in };
        }
        out[n] = new float[] { r, b.ph - r, 0.0F, b.pw };
        b.slices = out;
        return out;
    }

    /** The repeating background pattern, slid by the board animation (scroll = sideways, rise = upwards). */
    private static void drawMarks(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float x0, float y0, double t,
                                  int col, int light) {
        double d = t * c.bas * 0.35;
        float uOff = c.banim == BA_SCROLL ? (float) ((d / b.tileW) % 1.0) : 0.0F;
        float vOff = c.banim == BA_RISE ? (float) ((d / b.tileH) % 1.0) : 0.0F;
        for (float[] sl : slices(b)) {
            float ua = sl[2] / b.tileW + uOff, ub = sl[3] / b.tileW + uOff;
            float vTop = (b.ph - sl[1]) / b.tileH + vOff, vBot = (b.ph - sl[0]) / b.tileH + vOff;
            quad(vc, p, x0 + sl[2], y0 + sl[0], x0 + sl[3], y0 + sl[1], 0.001F, ua, ub, vTop, vBot, col, col, col, col, light);
        }
    }

    /** A soft diagonal sheen that sweeps across the board, then rests. */
    private static void drawShimmer(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float x0, float y0, double t) {
        double cycle = 3.2 / c.bas;
        float ph = (float) ((t % cycle) / cycle) * 1.6F; // past 1: the rest of the cycle is a pause
        if (ph > 1.0F)
            return;
        float bw = Math.max(0.25F, b.pw * 0.12F);
        float slant = 0.45F;
        float start = -bw - b.ph * slant, travel = b.pw + 2 * bw + b.ph * slant;
        float peak = Math.min(0.75F, 0.3F * overlayGain);
        for (float[] sl : slices(b)) {
            // thin slices so the band leans
            int rows = Math.max(1, Math.round((sl[1] - sl[0]) / 0.06F));
            for (int r = 0; r < rows; r++) {
                float ya = sl[0] + (sl[1] - sl[0]) * r / rows, yb = sl[0] + (sl[1] - sl[0]) * (r + 1) / rows;
                float cx = start + travel * ph + (ya + yb) * 0.5F * slant;
                band(vc, p, x0, y0, ya, yb, sl[2], sl[3], cx - bw, cx, 0.0F, peak);
                band(vc, p, x0, y0, ya, yb, sl[2], sl[3], cx, cx + bw, peak, 0.0F);
            }
        }
    }

    /** One horizontal piece of an overlay: white from {@code xa} to {@code xb}, alpha {@code aa} to {@code ab}, clipped to the slice. */
    private static void band(VertexConsumer vc, PoseStack.Pose p, float x0, float y0, float sy0, float sy1, float sx0, float sx1,
                             float xa, float xb, float aa, float ab) {
        float l = Math.max(xa, sx0), r = Math.min(xb, sx1);
        if (r - l < 1.0e-4F || xb - xa < 1.0e-5F)
            return;
        float al = Mth.lerp((l - xa) / (xb - xa), aa, ab), ar = Mth.lerp((r - xa) / (xb - xa), aa, ab);
        int cl = argb(0xFFFFFF, al), cr = argb(0xFFFFFF, ar);
        quad(vc, p, x0 + l, y0 + sy0, x0 + r, y0 + sy1, 0.0025F, 0.0F, 1.0F, 0.0F, 1.0F, cl, cr, cr, cl,
                LightTexture.FULL_BRIGHT);
    }

    /** A CRT refresh: a bright bar rolls down the board. */
    private static void drawScan(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float x0, float y0, double t) {
        float bh = Math.max(0.08F, b.ph * 0.14F);
        double cycle = 2.4 / c.bas;
        float cy = b.ph + bh - (float) ((t % cycle) / cycle) * (b.ph + 2 * bh);
        float a = Math.min(0.6F, 0.2F * overlayGain);
        for (float[] sl : slices(b)) {
            // two halves: brightening up to the bar's centre, fading after it
            for (int half = 0; half < 2; half++) {
                float lo = half == 0 ? cy - bh : cy, hi = half == 0 ? cy : cy + bh;
                float ya = Math.max(lo, sl[0]), yb = Math.min(hi, sl[1]);
                if (yb - ya < 1.0e-4F)
                    continue;
                int cb = argb(0xFFFFFF, a * (1.0F - Math.abs(ya - cy) / bh));
                int ct = argb(0xFFFFFF, a * (1.0F - Math.abs(yb - cy) / bh));
                quad(vc, p, x0 + sl[2], y0 + ya, x0 + sl[3], y0 + yb, 0.0025F, 0.0F, 1.0F, 0.0F, 1.0F, cb, cb, ct, ct,
                        LightTexture.FULL_BRIGHT);
            }
        }
    }

    /** Two glowing comets chasing each other round the board's edge, in the frame colour. */
    private static void drawChase(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float x0, float y0, double t) {
        float in = c.frame.equals("none") ? 0.04F : Math.min(c.framew * 0.5F, 0.12F);
        float w = b.pw - 2 * in, h = b.ph - 2 * in;
        if (w <= 0.0F || h <= 0.0F)
            return;
        float r = Math.min(Math.max(0.0F, b.radius - in), Math.min(w, h) * 0.5F);
        float perim = 2 * (w + h - 4 * r) + (float) (2 * Math.PI * r);
        int rgb = c.frame.equals("none") ? c.color : lerpRgb(c.framec, 0xFFFFFF, 0.35F);
        float size = Math.max(0.06F, Math.min(0.22F, Math.min(b.pw, b.ph) * 0.07F));
        double head = t * c.bas * 2.2;
        float[] pt = TMP_PT;
        for (int comet = 0; comet < 2; comet++) {
            for (int k = 0; k < 10; k++) {
                float s = (float) (((head - k * size * 0.6 + comet * perim * 0.5) % perim + perim) % perim);
                perimeterPoint(s, w, h, r, pt);
                float fall = 1.0F - k / 10.0F;
                float sz = size * (0.45F + 0.55F * fall);
                int col = argb(rgb, Math.min(1.0F, fall * fall * overlayGain));
                float cx = x0 + in + pt[0], cy = y0 + in + pt[1];
                quad(vc, p, cx - sz, cy - sz, cx + sz, cy + sz, 0.0028F, 0.0F, 1.0F, 0.0F, 1.0F, col, col, col, col,
                        LightTexture.FULL_BRIGHT);
            }
        }
    }

    /** The point at arc length {@code s} round a rounded rectangle (origin bottom-left, anticlockwise from the bottom edge). */
    private static void perimeterPoint(float s, float w, float h, float r, float[] out) {
        float q = (float) (Math.PI * r / 2);
        float sw = w - 2 * r, sh = h - 2 * r;
        int i = 0;
        if (s > sw) { s -= sw; i = 1;
        if (s > q) { s -= q; i = 2;
        if (s > sh) { s -= sh; i = 3;
        if (s > q) { s -= q; i = 4;
        if (s > sw) { s -= sw; i = 5;
        if (s > q) { s -= q; i = 6;
        if (s > sh) { s -= sh; i = 7; }}}}}}}
        float a = r > 0.0F ? s / r : 0.0F;
        switch (i) {
            case 0 -> { out[0] = r + s; out[1] = 0.0F; }
            case 1 -> { out[0] = w - r + (float) Math.sin(a) * r; out[1] = r - (float) Math.cos(a) * r; }
            case 2 -> { out[0] = w; out[1] = r + s; }
            case 3 -> { out[0] = w - r + (float) Math.cos(a) * r; out[1] = h - r + (float) Math.sin(a) * r; }
            case 4 -> { out[0] = w - r - s; out[1] = h; }
            case 5 -> { out[0] = r - (float) Math.sin(a) * r; out[1] = h - r + (float) Math.cos(a) * r; }
            case 6 -> { out[0] = 0.0F; out[1] = h - r - s; }
            default -> { out[0] = r - (float) Math.cos(a) * r; out[1] = r - (float) Math.sin(a) * r; }
        }
    }

    /**
     * Draws a still text letter by letter: each rect of the baked strip is one quad that can move, tint and fade on its
     * own. Wave and bounce run along the letter number; shake jitters; drop lets the letters fall in one after another
     * and then rests before it starts over.
     */
    private static void drawLetters(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float wx0, float wy0, float ih,
                                    float alpha, double t, int light, boolean back, boolean glowPass) {
        float zStrip = 0.004F;
        float unit = c.size * 0.5F * c.lfxa;
        double sp = c.lfxs;
        double delay = 0.1 / sp, fall = 0.4 / sp;
        double phase = t % (b.gtotal * delay + fall + 1.5);
        for (int k = 0; k < b.gn; k++) {
            // On the back face the motion is the front letter's in the same column (see the bake), the look is its own.
            int m = back ? b.gmirror[k] : k;
            int fx = b.gfx[m];
            int i = b.gord[m];
            float dx = 0.0F, dy = 0.0F, a = alpha;
            if ((fx & HologramTextMarkup.WAVE) != 0)
                dy += (float) Math.sin(t * sp * 3.0 - i * 0.55) * unit * 0.5F;
            if ((fx & HologramTextMarkup.BOUNCE) != 0)
                dy += (float) Math.abs(Math.sin(t * sp * 3.0 - i * 0.5)) * unit * 0.8F;
            if ((fx & HologramTextMarkup.SHAKE) != 0) {
                int step = (int) Math.floor(t * sp * 18.0);
                dx += (hash01(step * 31 + i * 131) - 0.5F) * unit * 0.35F;
                dy += (hash01(step * 17 + i * 977) - 0.5F) * unit * 0.35F;
            }
            if ((fx & HologramTextMarkup.DROP) != 0) {
                float pr = (float) Mth.clamp((phase - i * delay) / fall, 0.0, 1.0);
                float e = 1.0F - (1.0F - pr) * (1.0F - pr) * (1.0F - pr);
                dy += (1.0F - e) * unit * 2.5F;
                a *= e;
            }
            float sx = 1.0F, sy = 1.0F;
            int tint = 0xFFFFFF;
            if ((fx & HologramTextMarkup.PULSE) != 0) {
                float s = 1.0F + 0.45F * c.lfxa * (float) Math.max(0.0, Math.sin(t * sp * 3.0 - i * 0.5));
                sx *= s;
                sy *= s;
            }
            if ((fx & HologramTextMarkup.FLIP) != 0)
                sx *= Math.max(0.04F, (float) Math.abs(Math.cos(t * sp * 2.5 - i * 0.4)));
            if ((fx & HologramTextMarkup.JELLY) != 0) {
                float s = 0.22F * Math.min(c.lfxa, 2.0F) * (float) Math.sin(t * sp * 4.0 - i * 0.6);
                sx *= 1.0F + s;
                sy *= 1.0F - s;
            }
            float rot = 0.0F;
            if ((fx & HologramTextMarkup.SWING) != 0)
                rot = (float) Math.sin(t * sp * 2.5 - i * 0.45) * 0.3F * Math.min(c.lfxa, 2.0F);
            if ((fx & HologramTextMarkup.SWEEP) != 0) {
                // a spotlight walks along the letters: the lit one grows a little, the rest dim
                double pos = (t * sp * 7.0) % (b.gtotal + 4.0) - 2.0;
                float lit = Math.max(0.0F, 1.0F - (float) Math.abs(i - pos) / 1.6F);
                float s = 1.0F + 0.2F * lit;
                sx *= s;
                sy *= s;
                a *= 0.7F + 0.3F * lit;
            }
            if ((fx & HologramTextMarkup.ZOOM) != 0) {
                // letters pop in one after another with a small overshoot, rest, start over
                float pr = (float) Mth.clamp((phase - i * delay) / fall, 0.0, 1.0);
                float q = pr - 1.0F;
                // starts at 40% size and a third alpha, not from nothing, so the word still reads mid-loop
                float e = 0.4F + 0.6F * (1.0F + 2.7F * q * q * q + 1.7F * q * q);
                sx *= e;
                sy *= e;
                a *= 0.35F + 0.65F * Math.min(1.0F, pr * 3.0F);
            }
            if ((fx & HologramTextMarkup.FIRE) != 0)
                dy += (float) Math.abs(Math.sin(t * sp * 7.0 + i * 1.7)) * unit * 0.12F;
            if ((fx & HologramTextMarkup.TYPE) != 0) {
                double d = 0.12 / sp;
                if (t % (b.gtotal * d + 1.8 / sp) < i * d)
                    a = 0.0F;
            }
            if ((fx & HologramTextMarkup.FLICKER) != 0) {
                int step = (int) Math.floor(t * sp * 8.0);
                if (hash01(step * 7 + i * 53) < 0.16F) // few letters at once, so the word still reads
                    a *= 0.5F;
            }
            if ((fx & HologramTextMarkup.GLITCH) != 0) {
                int step = (int) Math.floor(t * sp * 10.0);
                if (hash01(step * 13 + 5) > 0.78F) { // a burst for everyone, then calm again
                    dx += (hash01(step * 31 + i * 71) - 0.5F) * unit * 0.9F;
                    tint = hash01(step * 19 + i * 11) > 0.5F ? 0x40FFFF : 0xFF40FF;
                }
            }
            if (back) {
                dx = -dx;
                rot = -rot;
            }
            int rgb = 0xFFFFFF;
            fx = b.gfx[k];
            i = b.gord[k];
            if ((fx & HologramTextMarkup.RAINBOW) != 0)
                rgb = Mth.hsvToRgb((float) ((i * 0.07 + t * sp * 0.3) % 1.0), 0.85F, 1.0F);
            else if ((fx & HologramTextMarkup.FIRE) != 0)
                rgb = Mth.hsvToRgb(0.02F + 0.1F * (0.5F + 0.5F * (float) Math.sin(t * sp * 5.0 - i * 0.9)), 0.95F,
                        0.85F + 0.15F * hash01((int) Math.floor(t * sp * 9.0) + i * 41));
            else if (c.fill == RAINBOW)
                rgb = Mth.hsvToRgb((float) (((b.gx0[k] / Math.max(0.01F, b.sw)) * 0.8 + t * 0.15) % 1.0), 0.85F, 1.0F);
            if (tint != 0xFFFFFF)
                rgb = ((rgb >> 16 & 0xFF) * (tint >> 16 & 0xFF) / 255) << 16 | ((rgb >> 8 & 0xFF) * (tint >> 8 & 0xFF) / 255) << 8
                        | (rgb & 0xFF) * (tint & 0xFF) / 255;
            int col = argb(rgb, a);
            // In the glow pass a rect that touches the strip's top or bottom reaches on into the glow's extra margin.
            float gyT = b.gy0[k] - (glowPass && b.gy0[k] <= 1.0e-4F ? b.glowPad : 0.0F);
            float gyB = b.gy1[k] + (glowPass && b.gy1[k] >= b.sh - 1.0e-4F ? b.glowPad : 0.0F);
            float y1 = wy0 + ih - gyT + dy;
            float y0 = wy0 + ih - gyB + dy;
            float cx = wx0 + (b.gx0[k] + b.gx1[k]) * 0.5F + dx, hw = (b.gx1[k] - b.gx0[k]) * 0.5F * sx;
            float cy = (y0 + y1) * 0.5F, hh = (y1 - y0) * 0.5F * sy;
            float vt = glowPass ? (gyT + b.glowPad) / b.gsh : b.gy0[k] / b.sh;
            float vb = glowPass ? (gyB + b.glowPad) / b.gsh : b.gy1[k] / b.sh;
            float arot = 0.0F;
            if (b.arc != 0.0F) {
                // Curved text: the letter's distance from the middle becomes an arc length on a circle of radius
                // span / arc; it moves onto the circle and leans with it. Same on the back face (its own frame).
                float mid = wx0 + (b.tx0 + b.tx1) * 0.5F;
                float rad = (b.tx1 - b.tx0) / b.arc;
                float th = (cx - dx - mid) / rad;
                cx = mid + rad * (float) Math.sin(th) + dx;
                cy -= rad * (1.0F - (float) Math.cos(th));
                arot = -th;
            }
            if (rot == 0.0F && arot == 0.0F) {
                quad(vc, p, cx - hw, cy - hh, cx + hw, cy + hh, zStrip, b.gu0[k], b.gu1[k], vt, vb, col, col, col, col, light);
            } else {
                // swing hangs from the top of the letter's cell, then the arc leans the letter about its centre
                float sn = (float) Math.sin(rot), cs = (float) Math.cos(rot);
                float an = (float) Math.sin(arot), ac = (float) Math.cos(arot);
                float u0 = b.gu0[k], u1 = b.gu1[k];
                rotVtx(vc, p, cx, cy, zStrip, -hw, -hh, hh, sn, cs, an, ac, u0, vb, col, light);
                rotVtx(vc, p, cx, cy, zStrip, hw, -hh, hh, sn, cs, an, ac, u1, vb, col, light);
                rotVtx(vc, p, cx, cy, zStrip, hw, hh, hh, sn, cs, an, ac, u1, vt, col, light);
                rotVtx(vc, p, cx, cy, zStrip, -hw, hh, hh, sn, cs, an, ac, u0, vt, col, light);
            }
        }
    }

    private static void rotVtx(VertexConsumer vc, PoseStack.Pose p, float cx, float cy, float z,
                               float lx, float lyRaw, float hh, float sn, float cs, float an, float ac,
                               float u, float v, int col, int light) {
        float ly = lyRaw - hh; // about the top
        float sx2 = lx * cs - ly * sn, sy2 = lx * sn + ly * cs + hh;
        float fx2 = sx2 * ac - sy2 * an, fy2 = sx2 * an + sy2 * ac;
        vtx(vc, p, cx + fx2, cy + fy2, z, u, v, col, light, 0, 0, 1);
    }

    private static int textColor(Cfg c, float t, double seconds, float alpha) {
        if (c.fill == RAINBOW) {
            float hue = (float) ((t * 0.8 + seconds * 0.15) % 1.0);
            return argb(Mth.hsvToRgb(hue, 0.85F, 1.0F), alpha);
        }
        return argb(0xFFFFFF, alpha);
    }

    /**
     * Render types for the text quads that carry soft, mostly transparent glow: entity-translucent, but they do not write
     * depth. A depth-writing quad blocks everything drawn behind it afterwards, glow pixels included, so a halo (or a
     * letter rect) cut the board's own panel out and the wall behind showed through as a brick-coloured blob. The panel
     * keeps its depth write, which still hides the back face's quads behind it.
     */
    private static final class TextTypes extends RenderType {
        private static final Map<ResourceLocation, RenderType> CACHE = new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ResourceLocation, RenderType> e) {
                return size() > 96;
            }
        };

        private static final Map<ResourceLocation, RenderType> PANELS = new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ResourceLocation, RenderType> e) {
                return size() > 96;
            }
        };

        private TextTypes() {
            super("foxstweaks_text", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, false, () -> {
            }, () -> {
            });
        }

        static synchronized RenderType glass(ResourceLocation tex) {
            // No depth write: letter cells overlap by their glow margin, and a transparent halo that wrote depth cut
            // notches out of the neighbouring letter. The far face of a board-less sign is skipped in drawLayer instead.
            return CACHE.computeIfAbsent(tex, t -> build(t, true));
        }

        private static final Map<ResourceLocation, RenderType> DEPTHS = new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ResourceLocation, RenderType> e) {
                return size() > 96;
            }
        };

        /**
         * Depth only: the same texture through the alpha-cut entity shader (pixels under about 0.1 alpha are discarded), with
         * colour writes off. Drawn after a layer's colour passes so it can never notch a neighbour's glow.
         */
        static synchronized RenderType depth(ResourceLocation tex) {
            return DEPTHS.computeIfAbsent(tex, t -> RenderType.create("foxstweaks_text_d_" + t.getPath(), DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS, 1536, true, false, RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                            .setTextureState(new TextureStateShard(t, true, false))
                            .setTransparencyState(NO_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setLightmapState(LIGHTMAP)
                            .setOverlayState(OVERLAY)
                            .setWriteMaskState(DEPTH_WRITE)
                            .createCompositeState(false)));
        }

        private static final Map<ResourceLocation, RenderType> ADDS = new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ResourceLocation, RenderType> e) {
                return size() > 96;
            }
        };

        /** The bloom: the eyes shader (no lightmap tint) with additive blending, colour only, so it lights what is behind it. */
        static synchronized RenderType add(ResourceLocation tex) {
            return ADDS.computeIfAbsent(tex, t -> RenderType.create("foxstweaks_text_a_" + t.getPath(), DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS, 1536, true, true, RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_EYES_SHADER)
                            .setTextureState(new TextureStateShard(t, true, false))
                            .setTransparencyState(ADDITIVE_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setLightmapState(LIGHTMAP)
                            .setOverlayState(OVERLAY)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false)));
        }

        /** The board itself: smooth like the text, and it does write depth. */
        static synchronized RenderType panel(ResourceLocation tex) {
            return PANELS.computeIfAbsent(tex, t -> build(t, false));
        }

        // The stock entity types bind their texture with blur = false, which makes every baked texture nearest-filtered:
        // blocky edges and stair-stepped glow up close. These bind it with linear filtering.
        private static RenderType build(ResourceLocation t, boolean noDepth) {
            RenderType.CompositeState.CompositeStateBuilder st = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                    .setTextureState(new TextureStateShard(t, true, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(LIGHTMAP)
                    .setOverlayState(OVERLAY);
            if (noDepth)
                st.setWriteMaskState(COLOR_WRITE);
            // A unique name per texture and mode: the buffer source keys its started batches by type equality.
            return RenderType.create("foxstweaks_text_" + (noDepth ? "g_" : "p_") + t.getPath(), DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS, 1536, true, true, st.createCompositeState(false));
        }
    }
}
