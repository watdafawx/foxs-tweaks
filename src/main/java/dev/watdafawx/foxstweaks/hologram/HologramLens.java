package dev.watdafawx.foxstweaks.hologram;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Settings of the screen-effect layers ({@link HologramLayer.Kind#LENS}, {@link HologramLayer.Kind#RIPPLE},
 * {@link HologramLayer.Kind#HAZE}), kept as strings in the layer's {@code props} like the generated layers. Pure data:
 * the server stores and clamps these, only the client (client/HologramScreenFx) draws them. Sizes are in blocks
 * before the hologram's scale, so the whole effect follows root, group and part size.
 */
public final class HologramLens {
    public static final List<String> LENS_STYLES = List.of("hole", "white", "glass");
    public static final List<String> RIPPLE_STYLES = List.of("wave", "pulse");
    public static final List<String> HAZE_STYLES = List.of("heat", "mirage");

    public static final String CORE = "core", FIELD = "field", STRENGTH = "strength", HALO = "halo", COLOR = "color",
            ROT = "rot", PULSE = "pulse", SPEED = "speed";

    private HologramLens() {
    }

    public static List<String> styles(HologramLayer.Kind kind) {
        return kind == HologramLayer.Kind.RIPPLE ? RIPPLE_STYLES : kind == HologramLayer.Kind.HAZE ? HAZE_STYLES : LENS_STYLES;
    }

    /** {@code id} when it is a style of {@code kind}, else the first one (a layer's id must never be empty). */
    public static String style(HologramLayer.Kind kind, String id) {
        List<String> s = styles(kind);
        String k = id == null ? "" : id.toLowerCase(Locale.ROOT);
        return s.contains(k) ? k : s.getFirst();
    }

    /** Defaults per kind: {@code {core, field, strength, halo, rot, pulse, speed}}. */
    private static float[] defaults(HologramLayer.Kind kind) {
        return switch (kind) {
            case RIPPLE -> new float[] {0.0F, 3.0F, 1.0F, 0.6F, 0.0F, 0.0F, 1.0F};
            case HAZE -> new float[] {0.0F, 1.2F, 1.0F, 0.0F, 0.0F, 0.0F, 1.0F};
            default -> new float[] {0.35F, 1.6F, 1.0F, 1.0F, 0.3F, 0.0F, 1.0F};
        };
    }

    public static String defaultColor(HologramLayer.Kind kind) {
        return kind == HologramLayer.Kind.RIPPLE ? "8fd8ff" : kind == HologramLayer.Kind.HAZE ? "ffb070" : "ff9a3c";
    }

    /** Range of each numeric setting: {@code {min, max}}. Shared by the clamp and the Creator sliders. */
    public static float[] range(String key) {
        return switch (key) {
            case CORE -> new float[] {0.0F, 4.0F};
            case FIELD -> new float[] {0.2F, 12.0F};
            case STRENGTH -> new float[] {0.0F, 3.0F};
            case HALO -> new float[] {0.0F, 3.0F};
            case ROT -> new float[] {-4.0F, 4.0F};
            case PULSE -> new float[] {0.0F, 1.0F};
            case SPEED -> new float[] {0.05F, 4.0F};
            default -> new float[] {0.0F, 1.0F};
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
            default -> 0.0F;
        };
    }

    public static float get(HologramLayer layer, String key) {
        float d = def(layer.kind(), key);
        String s = layer.props().get(key);
        if (s == null)
            return d;
        float[] r = range(key);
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
        for (String key : List.of(CORE, FIELD, STRENGTH, HALO, ROT, PULSE, SPEED)) {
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
