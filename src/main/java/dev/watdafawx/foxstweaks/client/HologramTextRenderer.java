package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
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
    private static final int MAX_CACHE = 10;

    private HologramTextRenderer() {
    }

    // ================================================================== settings

    private static final int SOLID = 0, GRADIENT = 1, RAINBOW = 2;
    private static final int NONE = 0, LEFT = 1, RIGHT = 2, UP = 3, DOWN = 4, BOUNCE = 5;
    private static final int FX_NONE = 0, FX_BLINK = 1, FX_PULSE = 2, FX_FLICKER = 3, FX_BROKEN = 4, FX_TYPE = 5;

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

        Cfg(HologramLayer layer) {
            this.p = layer.props();
            HologramTextMarkup.Parsed mk = HologramTextMarkup.parse(layer.id());
            this.lines = mk.lines;
            this.styles = mk.styles;
            this.lfx = HologramTextMarkup.fxMask(str("lfx", "none"));
            this.lfxs = num("lfxs", 1.0F, 0.1F, 6.0F);
            this.lfxa = num("lfxa", 1.0F, 0.2F, 3.0F);
            this.font = str("font", "sans");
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
            this.fx = switch (str("fx", "none")) {
                case "blink" -> FX_BLINK;
                case "pulse" -> FX_PULSE;
                case "flicker" -> FX_FLICKER;
                case "broken" -> FX_BROKEN;
                case "type" -> FX_TYPE;
                default -> FX_NONE;
            };
            this.bg = str("bg", "none");
            this.bgc = rgb("bgc", 0x202020);
            this.bgc2 = rgb("bgc2", 0x000000);
            this.framec = rgb("framec", 0xC8C8C8);
            String bd = p.get("badge");
            this.badge = bd == null ? "" : bd.trim();
            this.badgec = rgb("badgec", 0xD01818);
            this.badgetc = p.containsKey("badgetc") ? rgb("badgetc", 0xFFFFFF) : -1;
            this.matrix = switch (str("matrix", "none")) {
                case "round" -> 1;
                case "square" -> 2;
                default -> 0;
            };
            this.rows = (int) num("rows", 9, 5, 24);
            this.bb = switch (str("bb", "fixed")) {
                case "face" -> 1;
                case "facey" -> 2;
                default -> 0;
            };
            this.q = (int) num("q", 3, 1, 4);
            this.mount = str("mount", "none");
            this.mc = rgb("mc", 0x5A3A1A);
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
    }

    private static final Map<String, Baked> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static final Map<HologramLayer, Baked> FAST = new IdentityHashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static int serial;

    public static void clear() {
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        for (Baked b : CACHE.values())
            release(tm, b);
        CACHE.clear();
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
    }

    private static Baked baked(HologramLayer layer) {
        Baked fast = FAST.get(layer);
        if (fast != null)
            return fast;
        String key = layer.id() + "\u0001" + new TreeMap<>(layer.props());
        Baked b = CACHE.get(key);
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
                release(tm, it.next().getValue());
                it.remove();
                FAST.clear();
            }
        }
        if (FAST.size() > 48)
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
        String[] names = switch (key) {
            case "block" -> new String[] { "Impact", "Arial Black", "Bahnschrift", "SansSerif" };
            case "serif" -> new String[] { "Georgia", "Times New Roman", "Serif" };
            case "mono" -> new String[] { "Consolas", "Courier New", "Monospaced" };
            case "script" -> new String[] { "Segoe Script", "Brush Script MT", "Lucida Handwriting", "Serif" };
            case "round" -> new String[] { "Segoe UI", "Verdana", "SansSerif" };
            case "led" -> new String[] { "Verdana", "Tahoma", "SansSerif" };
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
        boolean heavy = name.equals("Impact") || name.equals("Arial Black");
        int style = (bold && !heavy ? Font.BOLD : Font.PLAIN) | (italic ? Font.ITALIC : 0);
        return new Font(name, style, 1).deriveFont(px);
    }

    private static final class Line {
        GlyphVector gv;
        float w;
        int first, n;
    }

    private static Line layoutOne(String s, Font f, FontRenderContext frc) {
        Line l = new Line();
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
            if (l.gv == null)
                continue;
            Path2D.Float path = new Path2D.Float();
            AffineTransform at = AffineTransform.getTranslateInstance(xs[i], baselines[i]);
            for (int k = 0; k < l.n; k++)
                if (keep.test(l.first + k))
                    path.append(at.createTransformedShape(l.gv.getGlyphOutline(k)), false);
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
        boolean mat = c.matrix != 0;
        int rows = c.rows;
        float fontPx = mat ? rows * 0.82F : c.size * ppb * 0.84F;
        Font f = font(mat ? "led" : c.font, mat || c.bold, c.italic, fontPx);
        FontRenderContext frc = new FontRenderContext(null, !mat, !mat);
        LineMetrics lm = f.getLineMetrics("Hg", frc);
        float asc = lm.getAscent(), desc = lm.getDescent();
        float lineHD = mat ? rows : c.size * ppb * c.ls;      // line pitch in font units (dots for a matrix)
        Line[] lines = layout(c.lines, f, frc);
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
                    gcol[gi] = (gfx[gi] & (HologramTextMarkup.RAINBOW | HologramTextMarkup.FIRE)) != 0 ? 0xFFFFFF : st.color() >= 0 ? st.color() : c.color;
                    gedge[gi] = st.edge() >= 0 ? st.edge() : c.edge;
                }
            }
        }
        float textWD = 1.0F;
        for (Line l : lines)
            textWD = Math.max(textWD, l.w);
        float textHD = lines.length * lineHD;

        boolean glowing = !mat && (c.glow > 0.0F || c.neon);
        int haloR = (int) Mth.clamp(fontPx * 0.18F, 3.0F, 40.0F);
        int marg = mat ? 0 : glowing ? haloR * 2 + 2 : (c.edge >= 0 ? Math.round(c.edgeW * ppb) : 0) + 2;
        float margB = marg / (float) ppb;

        int cellPx = mat ? Math.max(3, Math.round(c.size * ppb / rows)) : 0;
        float cellB = mat ? cellPx / (float) ppb : 0.0F;

        boolean horiz = c.scroll == LEFT || c.scroll == RIGHT || c.scroll == BOUNCE;
        boolean vertical = c.scroll == UP || c.scroll == DOWN;

        float textWB = mat ? textWD * cellB : textWD / ppb;
        float textHB = mat ? textHD * cellB : textHD / ppb;
        float iwB = c.w > 0.0F ? c.w : horiz ? 6.0F : textWB + 2.0F * margB;
        float ihB = c.h > 0.0F ? c.h : (vertical ? Math.min(textHB, c.size * c.ls * 3.0F) : textHB) + 0.02F;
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
        if (!c.bg.equals("none"))
            paintBg(g, c, panelW, panelH, ppb);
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
            LineMetrics blm = bf.getLineMetrics("Hg", frc);
            float tx = bx + (bw - slant * 0.5F - badgeTextPx) / 2.0F;
            float ty = wyTop + (ihPx - (blm.getAscent() + blm.getDescent())) / 2.0F + blm.getAscent();
            if (badgeLine.gv != null)
                g.fill(AffineTransform.getTranslateInstance(tx, ty).createTransformedShape(badgeLine.gv.getOutline()));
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
        if (mat) {
            drawMatrix(main, c, lines, asc, desc, cellPx, stripW, stripH, horiz);
        } else {
            float[] xs = new float[lines.length];
            float[] bl = new float[lines.length];
            float cw = c.scroll == LEFT || c.scroll == RIGHT ? textWD : stripW - 2 * marg;
            float yTop = vertical ? marg : (stripH - textHD) / 2.0F;
            float minX = Float.MAX_VALUE, maxX = 0.0F;
            for (int i = 0; i < lines.length; i++) {
                xs[i] = marg + alignOff(c.align, cw - lines[i].w);
                bl[i] = yTop + i * lineHD + (lineHD - (asc + desc)) / 2.0F + asc;
                if (lines[i].n > 0) {
                    minX = Math.min(minX, xs[i]);
                    maxX = Math.max(maxX, xs[i] + lines[i].w);
                }
            }
            b.tx0 = (minX == Float.MAX_VALUE ? 0.0F : minX) / ppb;
            b.tx1 = Math.max(b.tx0 + 0.01F, maxX / ppb);
            IntPredicate chosen = gi -> (gi * 5 + 2) % 7 < 2;
            inkGroups(main, lines, xs, bl, broken ? chosen.negate() : gi -> true, c, gcol, gedge, fontPx, ppb, haloR);
            if (broken)
                inkGroups(flick, lines, xs, bl, chosen, c, gcol, gedge, fontPx, ppb, haloR);
            // Per-letter rects: only for a still, un-typed, un-broken text with some letter effect.
            boolean any = false;
            if (gfx != null)
                for (int v : gfx)
                    any |= v != 0;
            if (any && c.scroll == NONE && !broken && c.fx != FX_TYPE) {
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
                    float top = i == 0 ? 0.0F : yTop + i * lineHD;
                    float bot = i == lines.length - 1 ? stripH : yTop + (i + 1) * lineHD;
                    float prev = Math.max(0.0F, xs[i] - marg);
                    for (int k = 0; k < l.n; k++) {
                        float right = k == l.n - 1 ? Math.min(stripW, xs[i] + l.w + marg)
                                : xs[i] + (float) l.gv.getGlyphLogicalBounds(k + 1).getBounds2D().getMinX();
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
                    Graphics2D ag = atlas.createGraphics();
                    int off = 0;
                    for (int k = 0; k < n; k++) {
                        int cw2 = (int) Math.ceil(sx1[k] - sx0[k]) + 2 * marg;
                        BufferedImage cell = new BufferedImage(cw2, stripH, BufferedImage.TYPE_INT_ARGB);
                        int gi = gidx[k];
                        AffineTransform mv = AffineTransform.getTranslateInstance(marg - sx0[k], 0);
                        List<Path2D.Float> moved = new ArrayList<>();
                        for (Path2D.Float s : shapes(lines, xs, bl, g2 -> g2 == gi))
                            moved.add(new Path2D.Float(s, mv));
                        ink(cell, moved, c, gcol[gi], gedge[gi], fontPx, ppb, haloR);
                        ag.drawImage(cell, off, 0, null);
                        b.gu0[k] = off / (float) atlas.getWidth();
                        b.gu1[k] = (off + cw2) / (float) atlas.getWidth();
                        b.gx0[k] = (sx0[k] - marg) / ppb;
                        b.gx1[k] = (sx1[k] + marg) / ppb;
                        off += cw2;
                    }
                    ag.dispose();
                    main = atlas;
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
        b.strip = register(main, c.color);
        if (flick != null)
            b.flick = register(flick, c.color);
        return b;
    }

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

    private static void paintBg(Graphics2D g, Cfg c, int w, int h, int ppb) {
        java.awt.Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, c.bga));
        Random rnd = new Random(1234);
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
            case "grid" -> {
                g.setPaint(new GradientPaint(0, 0, col(c.bgc, 1.0F), 0, h, col(c.bgc2, 1.0F)));
                g.fillRect(0, 0, w, h);
                int step = Math.max(8, Math.round(0.3F * ppb));
                g.setColor(col(lerpRgb(c.bgc2, 0xFFFFFF, 0.45F), 0.5F));
                g.setStroke(new BasicStroke(Math.max(1.0F, ppb / 60.0F)));
                for (int x = 0; x < w; x += step)
                    g.drawLine(x, 0, x, h);
                for (int y = 0; y < h; y += step)
                    g.drawLine(0, y, w, y);
            }
            case "stripes" -> {
                g.setColor(col(c.bgc, 1.0F));
                g.fillRect(0, 0, w, h);
                g.setColor(col(c.bgc2, 1.0F));
                int sw = Math.max(8, Math.round(0.35F * ppb));
                for (int x = -h; x < w + h; x += sw * 2) {
                    Path2D.Float s = new Path2D.Float();
                    s.moveTo(x, h);
                    s.lineTo(x + sw, h);
                    s.lineTo(x + sw + h, 0);
                    s.lineTo(x + h, 0);
                    s.closePath();
                    g.fill(s);
                }
            }
            case "checker" -> {
                int sq = Math.max(8, Math.round(0.3F * ppb));
                for (int y = 0; y * sq < h; y++) {
                    for (int x = 0; x * sq < w; x++) {
                        g.setColor(col((x + y) % 2 == 0 ? c.bgc : c.bgc2, 1.0F));
                        g.fillRect(x * sq, y * sq, sq, sq);
                    }
                }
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
    private static void inkGroups(BufferedImage img, Line[] lines, float[] xs, float[] bl, IntPredicate keep, Cfg c,
                                  int[] gcol, int[] gedge, float fontPx, int ppb, int haloR) {
        if (gcol == null) {
            ink(img, shapes(lines, xs, bl, keep), c, c.color, c.edge, fontPx, ppb, haloR);
            return;
        }
        Set<Long> keys = new java.util.LinkedHashSet<>();
        for (int gi = 0; gi < gcol.length; gi++)
            if (keep.test(gi))
                keys.add(((long) gcol[gi] << 32) | (gedge[gi] & 0xFFFFFFFFL));
        if (keys.size() == 1) {
            long k = keys.iterator().next();
            ink(img, shapes(lines, xs, bl, keep), c, (int) (k >> 32), (int) k, fontPx, ppb, haloR);
            return;
        }
        Graphics2D out = img.createGraphics();
        for (long k : keys) {
            BufferedImage layer = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
            IntPredicate mine = gi -> keep.test(gi) && (((long) gcol[gi] << 32) | (gedge[gi] & 0xFFFFFFFFL)) == k;
            ink(layer, shapes(lines, xs, bl, mine), c, (int) (k >> 32), (int) k, fontPx, ppb, haloR);
            out.drawImage(layer, 0, 0, null);
        }
        out.dispose();
    }

    /** Draws text shapes with the layer's look (shadow, outline, fill, neon, glow) onto a transparent image. */
    private static void ink(BufferedImage img, List<Path2D.Float> shapes, Cfg c, int color, int edge, float fontPx, int ppb, int haloR) {
        Graphics2D g = img.createGraphics();
        aa(g, true);
        // A white bake is tinted by vertex colour (rainbow, fire). Then a neon tube must keep its light-on-dark contrast
        // inside the tint: a grey body with a white core, and a weaker halo, or the letters melt into their own glow.
        boolean tinted = color == 0xFFFFFF && (c.fill == RAINBOW || c.color != 0xFFFFFF);
        if (c.neon) {
            float core = Math.max(1.5F, fontPx * 0.05F);
            for (Path2D.Float s : shapes) {
                g.setColor(col(tinted ? 0x484848 : color, 1.0F));
                g.fill(s);
                g.setStroke(new BasicStroke(core, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(col(lerpRgb(color, 0xFFFFFF, 0.8F), 1.0F));
                g.draw(s);
            }
            g.dispose();
            halo(img, color, Math.max(c.glow, 0.6F) * (tinted ? 0.28F : 1.0F), haloR);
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
            halo(img, color, c.glow * (tinted ? 0.28F : 1.0F), haloR);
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
            if (l.gv == null)
                continue;
            float x = c.scroll == LEFT || c.scroll == RIGHT ? 1.0F : alignOff(c.align, cols - l.w);
            float base = i * rows + (rows - (asc + desc)) / 2.0F + asc;
            mg.fill(AffineTransform.getTranslateInstance(Math.round(x), Math.round(base)).createTransformedShape(l.gv.getOutline()));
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

    /** Puts a soft glow of {@code rgb} under whatever is already drawn on the image. */
    private static void halo(BufferedImage img, int rgb, float strength, int radius) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        float[] a = new float[w * h];
        for (int i = 0; i < a.length; i++)
            a[i] = (px[i] >>> 24) / 255.0F;
        blur(a, w, h, Math.max(1, radius));
        blur(a, w, h, Math.max(1, radius));
        float gr = rgb >> 16 & 255, gg = rgb >> 8 & 255, gb = rgb & 255;
        for (int i = 0; i < px.length; i++) {
            float ga = Math.min(1.0F, a[i] * strength * 2.4F);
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

    private static float hash01(int n) {
        n = n * 0x9E3779B1;
        n ^= n >>> 15;
        n *= 0x85EBCA6B;
        n ^= n >>> 13;
        return (n & 0xFFFF) / 65535.0F;
    }

    private static float fxAlpha(Cfg c, double t) {
        return switch (c.fx) {
            case FX_BLINK -> (t * c.fxs * 1.5) % 2.0 < 1.0 ? 1.0F : 0.12F;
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

    private static void vtx(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v, int color,
                            int light, float nx, float ny, float nz) {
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
        vtx(vc, p, x0, y0, z, ua, vBot, cbl, light, 0, 0, 1);
        vtx(vc, p, x1, y0, z, ub, vBot, cbr, light, 0, 0, 1);
        vtx(vc, p, x1, y1, z, ub, vTop, ctr, light, 0, 0, 1);
        vtx(vc, p, x0, y1, z, ua, vTop, ctl, light, 0, 0, 1);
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
            pose.translate(offX, offY, offZ);
            pose.mulPose(Axis.YP.rotationDegrees(angleY));
            pose.mulPose(Axis.XP.rotationDegrees(angleX));
            pose.mulPose(Axis.ZP.rotationDegrees(angleZ));
            pose.scale(sx, sy, sx);
        } else {
            float cy = b.lift + b.ph * 0.5F;
            Matrix4f parent = pose.last().pose();
            Vector3f centre = parent.transformPosition(offX, offY + cy * sy, offZ, new Vector3f());
            Vector3f parentScale = parent.getScale(new Vector3f());
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            Quaternionf facing = c.bb == 1
                    ? new Quaternionf(camera.rotation())
                    : new Quaternionf().rotationY((float) Math.PI - camera.getYRot() * Mth.DEG_TO_RAD);
            pose.last().pose().identity().translate(centre).rotate(facing);
            pose.last().normal().identity().rotate(facing);
            pose.scale(parentScale.x * sx, parentScale.y * sy, parentScale.x * sx);
            pose.translate(0.0F, -cy, 0.0F);
        }
        int lit = c.lit || layer.fullbright() ? LightTexture.FULL_BRIGHT : light;
        float depth = c.slab ? 0.07F : 0.0F;
        float hw = b.pw * 0.5F;
        float y0 = b.lift;

        if (c.slab || !c.mount.equals("none")) {
            VertexConsumer solid = out.getBuffer(RenderType.entityTranslucent(WHITE));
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

        int faces = c.sides ? 2 : 1;
        for (int face = 0; face < faces; face++) {
            pose.pushPose();
            if (face == 1)
                pose.mulPose(Axis.YP.rotationDegrees(180.0F));
            // Without a slab the two faces would share one plane and the back one shows through the front
            // (a ticker's badge appeared mirrored at the other end), so split them a little.
            pose.translate(0.0F, 0.0F, (depth > 0.0F ? depth : faces == 2 ? 0.024F : 0.0F) * 0.5F);
            // No slab means nothing hides the far face, and its letters show mirrored through the near one (glow and
            // letter motion make that obvious), so draw only the face that looks at the camera. The pose is
            // camera-relative: the face is visible when its normal points back at the origin.
            if (faces == 2 && depth <= 0.0F) {
                var m = pose.last().pose();
                Vector3f pos = m.transformPosition(new Vector3f());
                Vector3f nrm = m.transformDirection(new Vector3f(0.0F, 0.0F, 1.0F));
                if (nrm.dot(pos) > 0.0F) {
                    pose.popPose();
                    continue;
                }
            }
            drawFace(pose.last(), out, b, c, lit, seconds, face == 1);
            pose.popPose();
        }
        pose.popPose();
    }

    /**
     * Ends one render type's batch now. The buffer source otherwise draws its started types in no order we control, and
     * these layers depend on it: board, then bulbs, then text, then the flicker pass. With the text drawn before the
     * board, the board covers it (or, where it wrote depth, the text cut holes in the board).
     */
    private static void flush(RenderType type) {
        // endBatch(type) alone left the batch pending here (the text still drew before its board), so end everything
        // started so far; at each call only the batch just written is waiting.
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
    }

    private static void drawFace(PoseStack.Pose p, MultiBufferSource out, Baked b, Cfg c, int light, double t, boolean back) {
        float hw = b.pw * 0.5F;
        float y0 = b.lift;
        int white = 0xFFFFFFFF;

        // panel (background, frame, badge, unlit LEDs)
        if (b.panel != null) {
            RenderType pt = TextTypes.panel(b.panel);
            VertexConsumer vc = out.getBuffer(pt);
            quad(vc, p, -hw, y0, hw, y0 + b.ph, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F, white, white, white, white, light);
            flush(pt);
        }

        // marquee bulbs
        if (b.bulbs.length > 0) {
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
            float len = Math.max(1, String.join("", c.lines).length());
            float rate = c.fxs * 6.0F;
            double cycle = len / rate + 1.6;
            float frac = (float) Math.min(1.0, (t % cycle) * rate / len);
            tMax = Mth.clamp((b.tx0 + frac * (b.tx1 - b.tx0) + 0.02F) / iw, 0.0F, 1.0F);
        }

        // boundaries along the scroll axis, with edge fade and rainbow colour
        boolean fading = c.fade && (horiz || vertical);
        List<Float> ts = new ArrayList<>();
        ts.add(0.0F);
        if (fading) {
            float len = horiz ? iw : ih;
            float f = Math.min(0.45F, 0.3F / Math.max(len, 0.01F));
            ts.add(f);
            ts.add(1.0F - f);
        }
        if (c.fill == RAINBOW)
            for (int i = 1; i < 24; i++)
                ts.add(i / 24.0F);
        ts.add(1.0F);
        Collections.sort(ts);

        RenderType st = TextTypes.glass(b.strip);
        VertexConsumer vc = out.getBuffer(st);
        float zStrip = 0.004F;
        if (b.gn > 0) {
            drawLetters(vc, p, b, c, wx0, wy0, ih, alpha, t, light, back);
            ts.clear();
            ts.add(0.0F);
            ts.add(0.0F);
        }
        for (int i = 0; i + 1 < ts.size(); i++) {
            float ta = ts.get(i), tb = ts.get(i + 1);
            if (tb - ta < 1.0e-4F)
                continue;
            float ea = fading && ta <= 1.0e-4F ? 0.0F : 1.0F;
            float eb = fading && tb >= 1.0F - 1.0e-4F ? 0.0F : 1.0F;
            int ca = textColor(c, ta, t, alpha * ea), cb = textColor(c, tb, t, alpha * eb);
            if (!vertical) {
                if (ta >= tMax)
                    break;
                float tbe = Math.min(tb, tMax);
                quad(vc, p, wx0 + ta * iw, wy0, wx0 + tbe * iw, wy0 + ih, zStrip,
                        uOff + ta * uSpan, uOff + tbe * uSpan, vOff, vOff + vSpan, ca, cb, cb, ca, light);
            } else {
                quad(vc, p, wx0, wy0 + (1.0F - tb) * ih, wx0 + iw, wy0 + (1.0F - ta) * ih, zStrip,
                        0.0F, 1.0F, vOff + ta * vSpan, vOff + tb * vSpan, cb, cb, ca, ca, light);
            }
        }

        flush(st);
        if (b.flick != null) {
            float on = hash01((int) Math.floor(t * c.fxs * 7.0) + 31) > 0.4F ? 1.0F : 0.07F;
            float buzz = 0.9F + 0.1F * hash01((int) Math.floor(t * 40.0));
            int col = argb(0xFFFFFF, on * buzz);
            RenderType ft = TextTypes.glass(b.flick);
            VertexConsumer fv = out.getBuffer(ft);
            quad(fv, p, wx0, wy0, wx0 + iw, wy0 + ih, 0.006F, 0.0F, 1.0F, 0.0F, 1.0F, col, col, col, col, light);
            flush(ft);
        }
    }

    /**
     * Draws a still text letter by letter: each rect of the baked strip is one quad that can move, tint and fade on its
     * own. Wave and bounce run along the letter number; shake jitters; drop lets the letters fall in one after another
     * and then rests before it starts over.
     */
    private static void drawLetters(VertexConsumer vc, PoseStack.Pose p, Baked b, Cfg c, float wx0, float wy0, float ih,
                                    float alpha, double t, int light, boolean back) {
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
            if ((fx & HologramTextMarkup.FIRE) != 0)
                dy += (float) Math.abs(Math.sin(t * sp * 7.0 + i * 1.7)) * unit * 0.12F;
            if ((fx & HologramTextMarkup.TYPE) != 0) {
                double d = 0.12 / sp;
                if (t % (b.gtotal * d + 1.8 / sp) < i * d)
                    a = 0.0F;
            }
            if ((fx & HologramTextMarkup.FLICKER) != 0) {
                int step = (int) Math.floor(t * sp * 8.0);
                if (hash01(step * 7 + i * 53) < 0.25F)
                    a *= 0.12F;
            }
            if ((fx & HologramTextMarkup.GLITCH) != 0) {
                int step = (int) Math.floor(t * sp * 10.0);
                if (hash01(step * 13 + 5) > 0.78F) { // a burst for everyone, then calm again
                    dx += (hash01(step * 31 + i * 71) - 0.5F) * unit * 0.9F;
                    tint = hash01(step * 19 + i * 11) > 0.5F ? 0x40FFFF : 0xFF40FF;
                }
            }
            if (back)
                dx = -dx;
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
            float y1 = wy0 + ih - b.gy0[k] + dy;
            float y0 = wy0 + ih - b.gy1[k] + dy;
            float cx = wx0 + (b.gx0[k] + b.gx1[k]) * 0.5F + dx, hw = (b.gx1[k] - b.gx0[k]) * 0.5F * sx;
            float cy = (y0 + y1) * 0.5F, hh = (y1 - y0) * 0.5F * sy;
            quad(vc, p, cx - hw, cy - hh, cx + hw, cy + hh, zStrip,
                    b.gu0[k], b.gu1[k], b.gy0[k] / b.sh, b.gy1[k] / b.sh, col, col, col, col, light);
        }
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
