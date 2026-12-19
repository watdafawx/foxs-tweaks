package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.util.Mth;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shared (client and server) side of {@link HologramLayer.Kind#TEXT} layers: the caps every text layer is cut to,
 * the ready-made looks ("presets": wooden sign, neon sign, billboard, news ticker, LED board ...) and the rough size
 * the server uses for a text layer's reach box (it has no fonts). Everything about a text layer is a plain string prop
 * read with a default by {@code client/HologramTextRenderer}, so a bad value can never break a hologram; the layer's
 * {@code id} is the text itself ({@code \n} in it starts a new line).
 */
public final class HologramText {
    public static final int MAX_TEXT = 400;
    public static final int MAX_LINES = 8;
    public static final int MAX_KEY = 16;
    public static final int MAX_VALUE = 64;
    public static final int MAX_PROPS = 48;

    public static final String SAMPLE = "YOUR TEXT";

    private HologramText() {
    }

    /** Text with control characters removed (a real newline becomes the {@code \n} marker) and cut to {@link #MAX_TEXT}. */
    public static String cleanText(String text) {
        if (text == null)
            return SAMPLE;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length() && out.length() < MAX_TEXT; i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                if (ch == '\n')
                    out.append("\\n");
            } else if (!Character.isISOControl(ch)) {
                out.append(ch);
            }
        }
        String s = out.toString();
        return s.isBlank() ? SAMPLE : s;
    }

    /** Props with every key and value cut to a sane length and at most {@link #MAX_PROPS} entries. */
    public static Map<String, String> normalize(Map<String, String> props) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : props.entrySet()) {
            if (out.size() >= MAX_PROPS)
                break;
            String k = e.getKey();
            String v = e.getValue();
            if (k == null || v == null || k.isEmpty() || k.length() > MAX_KEY)
                continue;
            StringBuilder clean = new StringBuilder();
            for (int i = 0; i < v.length() && clean.length() < MAX_VALUE; i++)
                if (!Character.isISOControl(v.charAt(i)))
                    clean.append(v.charAt(i));
            out.put(k, clean.toString());
        }
        return out;
    }

    // ------------------------------------------------------------------ presets

    /**
     * Looks the Creator and the command offer, in cycling order: the mod's own ({@code assets/foxstweaks/looks}), then
     * the ones in {@code config/foxstweaks/looks} and, on a client, the server's. See {@link HologramLookStore}.
     */
    public static List<String> presets() {
        return HologramLookStore.names();
    }

    /** The sample text a look shows, so picking it on a fresh layer reads well straight away. */
    public static String sampleFor(String preset) {
        HologramLookStore.Look look = HologramLookStore.get(preset);
        return look == null || look.sample().isEmpty() ? SAMPLE : look.sample();
    }

    /** True for the text a preset put there, which a new preset may replace; typed text is never overwritten. */
    public static boolean isSample(String text) {
        if (SAMPLE.equals(text) || "TEXT".equals(text))
            return true;
        for (HologramLookStore.Look l : HologramLookStore.all())
            if (!l.sample().isEmpty() && l.sample().equals(text))
                return true;
        return false;
    }

    /** What a text layer looks like when nothing else says: used when the "plain" look cannot be read. */
    private static final Map<String, String> FALLBACK = new LinkedHashMap<>();

    static {
        kv(FALLBACK, "font", "mc", "b", "1", "size", "0.5", "color", "FFFFFF", "edge", "202020", "edgew", "0.015",
                "shadow", "1", "lit", "1");
    }

    /** The props of a preset (a copy); an unknown name gives the plain look. */
    public static Map<String, String> preset(String name) {
        HologramLookStore.Look look = HologramLookStore.get(name);
        if (look == null)
            look = HologramLookStore.get("plain");
        return new LinkedHashMap<>(look == null ? FALLBACK : look.props());
    }

    private static void kv(Map<String, String> m, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2)
            m.put(pairs[i], pairs[i + 1]);
    }

    // ------------------------------------------------------------------ size estimate

    static float num(Map<String, String> p, String key, float def, float min, float max) {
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

    /**
     * A generous guess at {@code {width, height, lift}} of a text layer in blocks (lift = how far a post or posts raise
     * it). The real size depends on the font, which only the client has; this only has to cover the reach box.
     */
    public static float[] estimate(HologramLayer layer) {
        Map<String, String> p = layer.props();
        float size = num(p, "size", 0.5F, 0.1F, 4.0F);
        float pad = num(p, "pad", 0.15F, 0.0F, 1.0F);
        float ls = num(p, "ls", 1.0F, 0.8F, 2.0F);
        String[] lines = layer.id().split("\\\\n", -1);
        int longest = 1;
        for (String l : lines) // tags like [c=FF3030] are not letters: counting them doubled the outline's width
            longest = Math.max(longest, HologramTextMarkup.strip(l).length());
        boolean matrix = !"".equals(p.getOrDefault("matrix", "")) && !"none".equals(p.get("matrix"));
        // The game's own font ("mc") is 8 px tall with 5 px letters and a 1 px gap: a little narrower than the OS fonts.
        float perChar = matrix ? 0.7F : "mc".equals(p.get("font")) ? ("1".equals(p.get("b")) ? 0.68F : 0.6F) : 0.62F;
        float textW = longest * size * perChar;
        float textH = Math.min(lines.length, MAX_LINES) * size * ls;
        String dir = p.getOrDefault("dir", "h");
        if (!matrix && (dir.equals("v") || dir.equals("vertical"))) { // stacked: each line is a column of letters
            textW = Math.min(lines.length, MAX_LINES) * size * 1.0F;
            textH = longest * size * ls;
        }
        String lsize = p.get("lsize");
        if (lsize != null && !lsize.isBlank()) { // per-line sizes: widest factor for width, the sum for height
            String[] f = lsize.split("\\|", -1);
            float most = 1.0F, sum = 0.0F;
            for (int i = 0; i < Math.min(lines.length, MAX_LINES); i++) {
                float m = i < f.length ? num(Map.of("v", f[i]), "v", 1.0F, 0.3F, 3.0F) : 1.0F;
                most = Math.max(most, m);
                sum += m;
            }
            textW *= most;
            textH = sum * size * ls;
        }
        float arc = Math.abs(num(p, "arc", 0.0F, -300.0F, 300.0F));
        if (arc > 0.0F) // a curve drops the ends by up to the text's width
            textH += textW * Math.min(1.0F, arc / 180.0F) * 0.7F + size;
        String scroll = p.getOrDefault("scroll", "none");
        float w = num(p, "w", 0.0F, 0.0F, 24.0F);
        float h = num(p, "h", 0.0F, 0.0F, 12.0F);
        if (w <= 0.0F)
            w = "none".equals(scroll) || "up".equals(scroll) || "down".equals(scroll) ? textW : 6.0F;
        if (h <= 0.0F)
            h = "up".equals(scroll) || "down".equals(scroll) ? Math.min(textH, size * 3.0F) : textH;
        String badge = p.getOrDefault("badge", "");
        float badgeW = badge.isEmpty() ? 0.0F : badge.length() * size * 0.7F + pad * 2.0F + 0.12F;
        float lift = switch (p.getOrDefault("mount", "none")) {
            case "post", "posts" -> num(p, "mh", 1.0F, 0.0F, 6.0F);
            default -> 0.0F;
        };
        float boardW = badgeW + w + pad * 2.0F + 0.3F;
        float wrap = num(p, "wrap", 0.0F, 0.0F, 360.0F);
        if (wrap > 0.0F) // wrapped round the origin: the board's width becomes the ring's circumference
            boardW = Math.max(boardW, 2.0F * boardW / (wrap * Mth.DEG_TO_RAD));
        return new float[] { Math.min(boardW, 40.0F), Math.min(h + pad * 2.0F + 0.3F, 20.0F), lift };
    }
}
