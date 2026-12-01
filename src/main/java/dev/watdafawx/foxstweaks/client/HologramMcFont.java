package dev.watdafawx.foxstweaks.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.io.BufferedReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Text layers in the game's own font ({@code font=mc}), so every machine shows the same letters instead of whatever the
 * OS has. The glyphs are read out of the font's bitmap providers ({@code assets/minecraft/font/default.json} and what it
 * references: {@code ascii.png} and friends), through the resource manager, so a resource pack that replaces the
 * bitmaps or the provider list changes the text too. Each lit pixel of a glyph becomes a square of one <i>unit</i>
 * (a whole number of texture pixels), the squares of a glyph are merged into one outline, and the outlines go through
 * the same ink pipeline as an OS font's, so glow, outline, colour, per-letter styles, letter effects, stacked text, arcs
 * and per-line sizes all work unchanged. Whole-pixel units and whole-pixel pen positions keep every edge crisp.
 *
 * <p>Characters the bitmaps do not have (CJK, symbols) are drawn from a normal OS font. Bold is vanilla's: the glyph
 * drawn twice, one font pixel apart, with one more pixel of advance. Italic is a shear.
 */
public final class HologramMcFont {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new Gson();

    /** Vanilla's line: the baseline sits 7 font pixels down in the 8 px cell, and 2 more are left for descenders. */
    public static final float ASCENT = 7.0F;
    public static final float DESCENT = 2.0F;

    /** A plain AWT font that only carries the settings; {@link #layout} does the work, AWT never lays it out. */
    public static final class McFont extends Font {
        final int unit;
        final boolean bold;
        final boolean italic;
        final Font fallback;

        McFont(Font base, int unit, boolean bold, boolean italic, Font fallback) {
            super(base);
            this.unit = unit;
            this.bold = bold;
            this.italic = italic;
            this.fallback = fallback;
        }

        public float ascent() {
            return ASCENT * unit;
        }

        public float descent() {
            return DESCENT * unit;
        }

        public int unit() {
            return unit;
        }
    }

    /** One laid-out line: a shape per character, where each starts, the whole width, and everything as one shape. */
    public static final class Laid {
        public Shape[] glyphs;
        public float[] x;
        public float w;
        public Path2D.Float outline;
    }

    private record Glyph(Path2D.Float shape, int advance) {
    }

    private interface Provider {
        /** The glyph of a code point, or null when this provider has none. */
        Glyph get(int cp);
    }

    private static volatile List<Provider> providers;
    private static final Map<Integer, Glyph> GLYPHS = new HashMap<>();
    private static final Map<Integer, Path2D.Float> BOLD = new HashMap<>();

    private HologramMcFont() {
    }

    /** Forget the loaded bitmaps (resource reload, level unload). */
    public static synchronized void clear() {
        providers = null;
        GLYPHS.clear();
        BOLD.clear();
    }

    /** A font whose letter squares are a whole number of texture pixels, about {@code px / 9} each (a line is 9 units). */
    public static McFont create(Font fallback, float px, boolean bold, boolean italic) {
        int unit = Math.max(1, Math.round(px / 9.0F));
        return new McFont(fallback, unit, bold, italic, fallback.deriveFont(unit * 9.5F));
    }

    public static synchronized Laid layout(String s, McFont f, FontRenderContext frc) {
        Laid out = new Laid();
        int n = s.length();
        out.glyphs = new Shape[n];
        out.x = new float[n];
        out.outline = new Path2D.Float();
        float pen = 0.0F;
        for (int i = 0; i < n; ) {
            int cp = s.codePointAt(i);
            int len = Character.charCount(cp);
            Glyph g = glyph(cp);
            Shape shape;
            float adv;
            if (g != null) {
                int advance = g.advance + (f.bold ? 1 : 0);
                AffineTransform at = new AffineTransform();
                at.translate(pen, 0.0);
                at.scale(f.unit, f.unit);
                if (f.italic)
                    at.shear(-0.25, 0.0); // x' = x - 0.25 y, and y is negative above the baseline: leans right
                Path2D.Float src = g.shape;
                if (src != null && f.bold)
                    src = BOLD.computeIfAbsent(cp, k -> boldOf(g.shape));
                shape = src == null ? new Path2D.Float() : new Path2D.Float(src, at);
                adv = advance * f.unit;
            } else {
                // Not in the bitmaps: an OS font, sized to match, with its own bold and italic.
                java.awt.font.GlyphVector gv = f.fallback.deriveFont((f.bold ? Font.BOLD : Font.PLAIN) | (f.italic ? Font.ITALIC : Font.PLAIN))
                        .createGlyphVector(frc, new String(Character.toChars(cp)));
                shape = AffineTransform.getTranslateInstance(pen, 0.0).createTransformedShape(gv.getOutline());
                adv = (float) gv.getLogicalBounds().getWidth();
            }
            out.glyphs[i] = shape;
            out.x[i] = pen;
            out.outline.append(shape, false);
            for (int k = 1; k < len; k++) { // the second half of a surrogate pair: no glyph of its own
                out.glyphs[i + k] = new Path2D.Float();
                out.x[i + k] = pen + adv;
            }
            pen += adv;
            i += len;
        }
        out.w = pen;
        return out;
    }

    private static Path2D.Float boldOf(Path2D.Float shape) {
        Area a = new Area(shape);
        a.add(new Area(AffineTransform.getTranslateInstance(1.0, 0.0).createTransformedShape(shape)));
        return new Path2D.Float(a);
    }

    // ------------------------------------------------------------------ glyph lookup

    private static Glyph glyph(int cp) {
        Glyph cached = GLYPHS.get(cp);
        if (cached != null)
            return cached.advance < 0 ? null : cached;
        Glyph found = null;
        for (Provider p : providers()) {
            found = p.get(cp);
            if (found != null)
                break;
        }
        GLYPHS.put(cp, found == null ? new Glyph(null, -1) : found);
        return found;
    }

    private static List<Provider> providers() {
        List<Provider> list = providers;
        if (list == null) {
            list = new ArrayList<>();
            try {
                ResourceManager rm = Minecraft.getInstance().getResourceManager();
                load(rm, ResourceLocation.withDefaultNamespace("default"), list, 0);
            } catch (RuntimeException e) {
                LOG.warn("[Fox's Tweaks] Cannot read the game font; Minecraft-font text falls back to the OS font", e);
            }
            providers = list;
        }
        return list;
    }

    /** Reads {@code font/<id>.json} from every pack (the highest-priority pack's providers first, like the game does). */
    private static void load(ResourceManager rm, ResourceLocation id, List<Provider> out, int depth) {
        if (depth > 4)
            return;
        List<Resource> stack = new ArrayList<>(rm.getResourceStack(id.withPath(p -> "font/" + p + ".json")));
        java.util.Collections.reverse(stack);
        for (Resource res : stack) {
            JsonObject root;
            try (BufferedReader r = res.openAsReader()) {
                root = GSON.fromJson(r, JsonObject.class);
            } catch (Exception e) {
                LOG.warn("[Fox's Tweaks] Cannot read font {} from {}: {}", id, res.sourcePackId(), e.toString());
                continue;
            }
            if (root == null || !root.has("providers"))
                continue;
            for (JsonElement e : root.getAsJsonArray("providers")) {
                if (!e.isJsonObject())
                    continue;
                JsonObject o = e.getAsJsonObject();
                String type = o.has("type") ? o.get("type").getAsString() : "";
                try {
                    switch (type) {
                        case "reference" -> {
                            ResourceLocation ref = ResourceLocation.tryParse(o.get("id").getAsString());
                            if (ref != null)
                                load(rm, ref, out, depth + 1);
                        }
                        case "bitmap" -> {
                            Provider p = bitmap(rm, o);
                            if (p != null)
                                out.add(p);
                        }
                        case "space" -> out.add(space(o));
                        default -> {
                            // ttf and unihex are not read: those characters use the OS font
                        }
                    }
                } catch (Exception ex) {
                    LOG.warn("[Fox's Tweaks] Skipped a {} font provider: {}", type, ex.toString());
                }
            }
        }
    }

    private static Provider space(JsonObject o) {
        Map<Integer, Integer> adv = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("advances").entrySet()) {
            int[] cps = e.getKey().codePoints().toArray();
            if (cps.length == 1)
                adv.put(cps[0], Math.round(e.getValue().getAsFloat()));
        }
        return cp -> {
            Integer a = adv.get(cp);
            return a == null ? null : new Glyph(null, a);
        };
    }

    private static Provider bitmap(ResourceManager rm, JsonObject o) throws Exception {
        ResourceLocation file = ResourceLocation.parse(o.get("file").getAsString());
        float ascent = o.has("ascent") ? o.get("ascent").getAsFloat() : 7.0F;
        float height = o.has("height") ? o.get("height").getAsFloat() : 8.0F;
        JsonArray chars = o.getAsJsonArray("chars");
        int rows = chars.size();
        if (rows == 0)
            return null;
        int[][] grid = new int[rows][];
        for (int r = 0; r < rows; r++)
            grid[r] = chars.get(r).getAsString().codePoints().toArray();
        int cols = grid[0].length;
        boolean[] solid;
        int iw, ih;
        try (InputStream in = rm.getResourceOrThrow(file.withPrefix("textures/")).open(); NativeImage img = NativeImage.read(in)) {
            iw = img.getWidth();
            ih = img.getHeight();
            solid = new boolean[iw * ih];
            for (int y = 0; y < ih; y++)
                for (int x = 0; x < iw; x++)
                    solid[y * iw + x] = (img.getPixelRGBA(x, y) >>> 24) != 0;
        }
        int cw = iw / cols, ch = ih / rows;
        if (cw <= 0 || ch <= 0)
            return null;
        float scale = height / ch;
        Map<Integer, int[]> where = new HashMap<>();
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < grid[r].length && c < cols; c++)
                if (grid[r][c] != 0)
                    where.putIfAbsent(grid[r][c], new int[] { c, r });
        final boolean[] px = solid;
        final int fw = iw;
        return cp -> {
            int[] at = where.get(cp);
            if (at == null)
                return null;
            int x0 = at[0] * cw, y0 = at[1] * ch;
            int actual = 0;
            for (int x = cw - 1; x >= 0 && actual == 0; x--)
                for (int y = 0; y < ch; y++)
                    if (px[(y0 + y) * fw + x0 + x]) {
                        actual = x + 1;
                        break;
                    }
            if (actual == 0)
                return null; // an empty cell: not a glyph (the space provider answers for the space)
            Area area = new Area();
            for (int y = 0; y < ch; y++) {
                int x = 0;
                while (x < actual) {
                    if (!px[(y0 + y) * fw + x0 + x]) {
                        x++;
                        continue;
                    }
                    int run = x;
                    while (run < actual && px[(y0 + y) * fw + x0 + run])
                        run++;
                    area.add(new Area(new Rectangle2D.Float(x * scale, y * scale - ascent, (run - x) * scale, scale)));
                    x = run;
                }
            }
            return new Glyph(new Path2D.Float(area), (int) (0.5F + actual * scale) + 1);
        };
    }
}
