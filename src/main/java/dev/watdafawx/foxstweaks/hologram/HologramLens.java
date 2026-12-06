package dev.watdafawx.foxstweaks.hologram;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Settings of the screen-effect layers (every {@link HologramLayer.Kind} with {@code screenEffect()}: lens, shockwave,
 * haze, vortex, chroma, glitch, zoom, frost, tint, kaleido, pixelate, shimmer, caustics, scanner, rain, shield, lightning, vhs), kept as strings in the layer's {@code props}
 * like the generated layers. Pure data: the server stores and clamps these, only the client (client/HologramScreenFx)
 * draws them. Sizes are in blocks before the hologram's scale, so the whole effect follows root, group and part size.
 */
public final class HologramLens {
    public static final List<String> LENS_STYLES = List.of("hole", "white", "glass");
    public static final List<String> RIPPLE_STYLES = List.of("wave", "pulse");
    public static final List<String> HAZE_STYLES = List.of("heat", "mirage");
    public static final List<String> VORTEX_STYLES = List.of("whirlpool", "timewarp");
    public static final List<String> CHROMA_STYLES = List.of("burst", "tear");
    public static final List<String> GLITCH_STYLES = List.of("slices", "blocks");
    public static final List<String> ZOOM_STYLES = List.of("warp", "impact");
    public static final List<String> FROST_STYLES = List.of("frost", "focus");
    public static final List<String> TINT_STYLES = List.of("mono", "invert", "thermal", "sepia");
    public static final List<String> KALEIDO_STYLES = List.of("portal", "kaleido");
    public static final List<String> PIXELATE_STYLES = List.of("pixel", "crt");
    public static final List<String> SHIMMER_STYLES = List.of("waves", "forge");
    public static final List<String> CAUSTICS_STYLES = List.of("pool", "deep");
    public static final List<String> SCANNER_STYLES = List.of("night", "thermal");
    public static final List<String> RAIN_STYLES = List.of("drizzle", "downpour");
    public static final List<String> SHIELD_STYLES = List.of("hex", "energy");
    public static final List<String> LIGHTNING_STYLES = List.of("flash", "storm");
    public static final List<String> VHS_STYLES = List.of("vhs", "anaglyph");

    /**
     * {@code count} is the per-kind option (arms, rays, slices, blur steps, grain, posterize levels, wedges, cells);
     * its range depends on the kind ({@link #range(HologramLayer.Kind, String)}).
     */
    public static final String CORE = "core", FIELD = "field", STRENGTH = "strength", HALO = "halo", COLOR = "color",
            ROT = "rot", PULSE = "pulse", SPEED = "speed", COUNT = "count";

    private HologramLens() {
    }

    public static List<String> styles(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> RIPPLE_STYLES;
            case HAZE -> HAZE_STYLES;
            case VORTEX -> VORTEX_STYLES;
            case CHROMA -> CHROMA_STYLES;
            case GLITCH -> GLITCH_STYLES;
            case ZOOM -> ZOOM_STYLES;
            case FROST -> FROST_STYLES;
            case TINT -> TINT_STYLES;
            case KALEIDO -> KALEIDO_STYLES;
            case PIXELATE -> PIXELATE_STYLES;
            case SHIMMER -> SHIMMER_STYLES;
            case CAUSTICS -> CAUSTICS_STYLES;
            case SCANNER -> SCANNER_STYLES;
            case RAIN -> RAIN_STYLES;
            case SHIELD -> SHIELD_STYLES;
            case LIGHTNING -> LIGHTNING_STYLES;
            case VHS -> VHS_STYLES;
            default -> LENS_STYLES;
        };
    }

    /** Name shown in the Creator, part names and the screen-effect cards. */
    public static String title(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> "Shockwave";
            case HAZE -> "Heat haze";
            case VORTEX -> "Vortex";
            case CHROMA -> "Chromatic split";
            case GLITCH -> "Glitch";
            case ZOOM -> "Zoom blur";
            case FROST -> "Frosted glass";
            case TINT -> "Colour zone";
            case KALEIDO -> "Portal";
            case PIXELATE -> "Pixelate";
            case SHIMMER -> "Heat shimmer";
            case CAUSTICS -> "Underwater caustics";
            case SCANNER -> "Night vision";
            case RAIN -> "Rain on glass";
            case SHIELD -> "Hex shield dome";
            case LIGHTNING -> "Lightning flash";
            case VHS -> "VHS / anaglyph";
            default -> "Gravity lens";
        };
    }

    /** One-character icon for part lists and cards. */
    public static String glyph(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> "◌";
            case HAZE -> "≋";
            case VORTEX -> "@";
            case CHROMA -> "≡";
            case GLITCH -> "▚";
            case ZOOM -> "✺";
            case FROST -> "❄";
            case TINT -> "◐";
            case KALEIDO -> "✱";
            case PIXELATE -> "▦";
            case SHIMMER -> "≈";
            case CAUSTICS -> "∿";
            case SCANNER -> "◍";
            case RAIN -> "☂";
            case SHIELD -> "⬡";
            case LIGHTNING -> "⚡";
            case VHS -> "▤";
            default -> "◉";
        };
    }

    /** {@code id} when it is a style of {@code kind}, else the first one (a layer's id must never be empty). */
    public static String style(HologramLayer.Kind kind, String id) {
        List<String> s = styles(kind);
        String k = id == null ? "" : id.toLowerCase(Locale.ROOT);
        return s.contains(k) ? k : s.getFirst();
    }

    private static final float[] DEF_RIPPLE = {0.0F, 3.0F, 1.0F, 0.6F, 0.0F, 0.0F, 1.0F, 0.0F};
    private static final float[] DEF_HAZE = {0.0F, 1.2F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F};
    private static final float[] DEF_VORTEX = {0.0F, 1.6F, 1.0F, 0.4F, 0.0F, 0.0F, 1.0F, 3.0F};
    private static final float[] DEF_CHROMA = {0.0F, 1.4F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 8.0F};
    private static final float[] DEF_GLITCH = {0.0F, 1.4F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 12.0F};
    private static final float[] DEF_ZOOM = {0.0F, 1.8F, 1.0F, 0.3F, 0.0F, 0.0F, 1.0F, 10.0F};
    private static final float[] DEF_FROST = {0.0F, 1.4F, 1.0F, 0.3F, 0.0F, 0.0F, 1.0F, 6.0F};
    private static final float[] DEF_TINT = {0.0F, 1.6F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 32.0F};
    private static final float[] DEF_KALEIDO = {0.0F, 1.4F, 1.0F, 1.0F, 0.4F, 0.0F, 1.0F, 6.0F};
    private static final float[] DEF_PIXELATE = {0.0F, 1.4F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 16.0F};
    private static final float[] DEF_SHIMMER = {0.0F, 1.6F, 1.0F, 0.3F, 0.0F, 0.0F, 1.0F, 8.0F};
    private static final float[] DEF_CAUSTICS = {0.0F, 2.0F, 1.0F, 0.8F, 0.0F, 0.0F, 1.0F, 8.0F};
    private static final float[] DEF_SCANNER = {0.0F, 2.0F, 1.0F, 0.8F, 0.0F, 0.0F, 1.0F, 6.0F};
    private static final float[] DEF_RAIN = {0.0F, 1.6F, 1.0F, 0.3F, 0.0F, 0.0F, 1.0F, 10.0F};
    private static final float[] DEF_SHIELD = {0.0F, 2.0F, 1.0F, 1.0F, 0.0F, 0.0F, 1.0F, 8.0F};
    private static final float[] DEF_LIGHTNING = {0.0F, 2.5F, 1.0F, 0.6F, 0.0F, 0.0F, 1.0F, 6.0F};
    private static final float[] DEF_VHS = {0.0F, 1.6F, 1.0F, 0.5F, 0.0F, 0.0F, 1.0F, 8.0F};
    private static final float[] DEF_LENS = {0.35F, 1.6F, 1.0F, 1.0F, 0.3F, 0.0F, 1.0F, 0.0F};

    private static final float[] RNG_CORE = {0.0F, 4.0F};
    private static final float[] RNG_FIELD = {0.2F, 12.0F};
    private static final float[] RNG_STRENGTH = {0.0F, 3.0F};
    private static final float[] RNG_HALO = {0.0F, 3.0F};
    private static final float[] RNG_ROT = {-4.0F, 4.0F};
    private static final float[] RNG_PULSE = {0.0F, 1.0F};
    private static final float[] RNG_SPEED = {0.05F, 4.0F};
    private static final float[] RNG_COUNT = {1.0F, 48.0F};
    private static final float[] RNG_UNIT = {0.0F, 1.0F};
    private static final float[] RNG_COUNT_VORTEX = {1.0F, 8.0F};
    private static final float[] RNG_COUNT_CHROMA = {2.0F, 24.0F};
    private static final float[] RNG_COUNT_GLITCH = {2.0F, 48.0F};
    private static final float[] RNG_COUNT_ZOOM = {4.0F, 16.0F};
    private static final float[] RNG_COUNT_FROST = {2.0F, 16.0F};
    private static final float[] RNG_COUNT_TINT = {2.0F, 32.0F};
    private static final float[] RNG_COUNT_KALEIDO = {2.0F, 16.0F};
    private static final float[] RNG_COUNT_PIXELATE = {4.0F, 48.0F};
    private static final float[] RNG_COUNT_SHIMMER = {2.0F, 24.0F};
    private static final float[] RNG_COUNT_CAUSTICS = {3.0F, 24.0F};
    private static final float[] RNG_COUNT_SCANNER = {1.0F, 16.0F};
    private static final float[] RNG_COUNT_RAIN = {4.0F, 24.0F};
    private static final float[] RNG_COUNT_LIGHTNING = {2.0F, 16.0F};

    /** Parsed screen-effect settings for one layer, cached so the render loop avoids per-frame string parsing. */
    public record Params(int style, float core, float field, float strength, float halo, int color,
                         float rot, float pulse, float speed, float count) {
        public static Params of(HologramLayer layer) {
            HologramLayer.Kind kind = layer.kind();
            int style = Math.max(0, styles(kind).indexOf(layer.id()));
            float core = get(layer, CORE);
            float field = Math.max(get(layer, FIELD), core * 1.6F);
            return new Params(style, core, field, get(layer, STRENGTH), get(layer, HALO),
                    HologramLens.color(layer), get(layer, ROT), get(layer, PULSE), get(layer, SPEED), get(layer, COUNT));
        }
    }

    /** Defaults per kind: {@code {core, field, strength, halo, rot, pulse, speed, count}}. */
    private static float[] defaults(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> DEF_RIPPLE;
            case HAZE -> DEF_HAZE;
            case VORTEX -> DEF_VORTEX;
            case CHROMA -> DEF_CHROMA;
            case GLITCH -> DEF_GLITCH;
            case ZOOM -> DEF_ZOOM;
            case FROST -> DEF_FROST;
            case TINT -> DEF_TINT;
            case KALEIDO -> DEF_KALEIDO;
            case PIXELATE -> DEF_PIXELATE;
            case SHIMMER -> DEF_SHIMMER;
            case CAUSTICS -> DEF_CAUSTICS;
            case SCANNER -> DEF_SCANNER;
            case RAIN -> DEF_RAIN;
            case SHIELD -> DEF_SHIELD;
            case LIGHTNING -> DEF_LIGHTNING;
            case VHS -> DEF_VHS;
            default -> DEF_LENS;
        };
    }

    public static String defaultColor(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> "8fd8ff";
            case HAZE -> "ffb070";
            case VORTEX -> "9a7cff";
            case CHROMA, GLITCH, PIXELATE, VHS -> "ffffff";
            case SHIMMER -> "ffb070";
            case CAUSTICS -> "7fe0ff";
            case SCANNER -> "6dff7a";
            case RAIN -> "cfe8ff";
            case SHIELD -> "5ad2ff";
            case LIGHTNING -> "dfe8ff";
            case ZOOM -> "fff0c8";
            case FROST -> "dff4ff";
            case TINT -> "7ad7ff";
            case KALEIDO -> "c070ff";
            default -> "ff9a3c";
        };
    }

    /** Range of each numeric setting: {@code {min, max}}. Shared by the clamp and the Creator sliders. */
    public static float[] range(String key) {
        return switch (key) {
            case CORE -> RNG_CORE;
            case FIELD -> RNG_FIELD;
            case STRENGTH -> RNG_STRENGTH;
            case HALO -> RNG_HALO;
            case ROT -> RNG_ROT;
            case PULSE -> RNG_PULSE;
            case SPEED -> RNG_SPEED;
            case COUNT -> RNG_COUNT;
            default -> RNG_UNIT;
        };
    }

    /** As {@link #range(String)}, narrowed per kind for {@link #COUNT} (a whole number of arms, slices, cells...). */
    public static float[] range(HologramLayer.Kind kind, String key) {
        if (!COUNT.equals(key))
            return range(key);
        return switch (kind) {
            case VORTEX -> RNG_COUNT_VORTEX;
            case CHROMA -> RNG_COUNT_CHROMA;
            case GLITCH -> RNG_COUNT_GLITCH;
            case ZOOM -> RNG_COUNT_ZOOM;
            case FROST -> RNG_COUNT_FROST;
            case TINT -> RNG_COUNT_TINT;
            case KALEIDO -> RNG_COUNT_KALEIDO;
            case PIXELATE -> RNG_COUNT_PIXELATE;
            case SHIMMER, VHS -> RNG_COUNT_SHIMMER;
            case CAUSTICS -> RNG_COUNT_CAUSTICS;
            case SCANNER -> RNG_COUNT_SCANNER;
            case RAIN, SHIELD -> RNG_COUNT_RAIN;
            case LIGHTNING -> RNG_COUNT_LIGHTNING;
            default -> RNG_COUNT;
        };
    }

    /** What the {@link #COUNT} option means for this kind, or null when the kind has none. */
    public static String countLabel(HologramLayer.Kind kind) {
        return switch (kind) {
            case VORTEX -> "Arms";
            case CHROMA -> "Rays";
            case GLITCH -> "Slices";
            case ZOOM -> "Steps";
            case FROST -> "Grain";
            case TINT -> "Levels";
            case KALEIDO -> "Wedges";
            case PIXELATE -> "Cells";
            case SHIMMER -> "Waves";
            case CAUSTICS -> "Scale";
            case SCANNER -> "Grain";
            case RAIN -> "Drops";
            case SHIELD -> "Cells";
            case LIGHTNING -> "Gap";
            case VHS -> "Bands";
            default -> null;
        };
    }

    public static float def(HologramLayer.Kind kind, String key) {
        float[] d = defaults(kind);
        return switch (key) {
            case CORE -> d[0];
            case FIELD -> d[1];
            case STRENGTH -> d[2];
            case HALO -> d[3];
            case ROT -> d[4];
            case PULSE -> d[5];
            case SPEED -> d[6];
            case COUNT -> d[7];
            default -> 0.0F;
        };
    }

    public static float get(HologramLayer layer, String key) {
        float d = def(layer.kind(), key);
        String s = layer.props().get(key);
        if (s == null)
            return d;
        float[] r = range(layer.kind(), key);
        try {
            float v = Float.parseFloat(s);
            return Float.isFinite(v) ? Math.max(r[0], Math.min(r[1], v)) : d;
        } catch (NumberFormatException e) {
            return d;
        }
    }

    /** {@code 0xRRGGBB}. */
    public static int color(HologramLayer layer) {
        String s = layer.props().getOrDefault(COLOR, defaultColor(layer.kind()));
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return Integer.parseInt(defaultColor(layer.kind()), 16);
        }
    }

    /**
     * Outer radius of the effect in the layer's own units, for the reach/cull box. The core can never be larger than
     * the field (the shader treats the field as the edge of all distortion).
     */
    public static float field(HologramLayer layer) {
        return Math.max(get(layer, FIELD), get(layer, CORE) * 1.6F);
    }

    /**
     * Clamps the known keys and drops unparsable ones, so a hand-edited or hostile save cannot push a huge radius into
     * every viewer's shader. Other keys pass through untouched (shared layer props live in the same map).
     */
    public static Map<String, String> normalize(Map<String, String> props) {
        Map<String, String> out = new HashMap<>(props);
        for (String key : List.of(CORE, FIELD, STRENGTH, HALO, ROT, PULSE, SPEED, COUNT)) {
            String s = props.get(key);
            if (s == null)
                continue;
            out.remove(key);
            try {
                float v = Float.parseFloat(s);
                if (!Float.isFinite(v))
                    continue;
                float[] r = range(key);
                out.put(key, trim(Math.max(r[0], Math.min(r[1], v))));
            } catch (NumberFormatException ignored) {
            }
        }
        String c = props.get(COLOR);
        out.remove(COLOR);
        if (c != null && c.length() == 6 && c.chars().allMatch(ch -> Character.digit(ch, 16) >= 0))
            out.put(COLOR, c.toLowerCase(Locale.ROOT));
        return out;
    }

    static String trim(float v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
}
