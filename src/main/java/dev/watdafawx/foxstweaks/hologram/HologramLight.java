package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Emits light" settings of a hologram part, kept in the layer's {@code props} under {@code _ft_l*} keys (the same
 * trick as the block edge mode {@code _ft_tex}): old saves load unchanged, no record component, no packet change.
 * Every part kind can carry them; the invisible {@link HologramLayer.Kind#LIGHT} kind is just a part with nothing else.
 *
 * <p>Two modes with different jobs:
 * <ul>
 *   <li><b>NORMAL</b> - real light. The server places vanilla {@code minecraft:light} blocks at the part's position
 *       ({@code HologramLightManager}), so block light counts and mobs cannot spawn there.</li>
 *   <li><b>FAKE</b> - visual only. Each client draws a soft, coloured glow on the surfaces around the part
 *       ({@code client/HologramLightFx}). Nothing in the world changes, mobs spawn normally.</li>
 * </ul>
 * Pure data: no game state, so the server, the renderer and the Creator all read the same rules.
 */
public final class HologramLight {
    /** {@code n} = normal, {@code f} = fake; absent = off (except on a LIGHT part, where absent = fake). */
    public static final String MODE = "_ft_lm";
    /** Brightness 0..15 (the vanilla light level for NORMAL; glow strength for FAKE). */
    public static final String LEVEL = "_ft_ll";
    /** Colour of the glow, {@code rrggbb} (FAKE only: vanilla light is white). */
    public static final String COLOR = "_ft_lc";
    /** Reach of the glow in blocks before the hologram's size (FAKE only; NORMAL reaches {@code level - 1} blocks). */
    public static final String RADIUS = "_ft_lr";
    /** Animation of a FAKE glow: absent/empty = steady, {@code sweep} = rotating beams, {@code prism} = rotating rainbow bands, {@code disco} = rotating crystal spots, {@code rainbow} = colour cycle. */
    public static final String ANIM = "_ft_la";
    /** Speed multiplier for FAKE light animations (-5..5, negative reverses rotation; default 1). */
    public static final String SPEED = "_ft_ls";

    public static final int DEFAULT_LEVEL = 12;
    public static final String DEFAULT_COLOR = "ffd9a0";
    public static final float MIN_RADIUS = 1.0F, MAX_RADIUS = 32.0F;
    public static final float DEFAULT_SPEED = 1.0F, MIN_SPEED = -5.0F, MAX_SPEED = 5.0F;
    /** Most copies (group x part repeat) the server walks for one part, whatever the config says. */
    private static final int HARD_CELL_LIMIT = 256;

    public enum Mode { OFF, NORMAL, FAKE }

    /** FAKE glow animation styles; ordinal matches the shader's {@code LightD.x} selector. */
    public enum Anim {
        NONE("", "Steady"),
        SWEEP("sweep", "Rotate"),
        PRISM("prism", "Prism"),
        DISCO("disco", "Disco"),
        RAINBOW("rainbow", "Cycle");

        public final String key;
        public final String label;

        Anim(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public static Anim fromKey(String key) {
            if (key == null || key.isEmpty())
                return NONE;
            for (Anim a : values())
                if (a.key.equals(key))
                    return a;
            return NONE;
        }

        public Anim next() {
            Anim[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    private HologramLight() {
    }

    public static boolean isKey(String key) {
        return key.startsWith("_ft_l") && (key.equals(MODE) || key.equals(LEVEL) || key.equals(COLOR)
                || key.equals(RADIUS) || key.equals(ANIM) || key.equals(SPEED));
    }

    /** The cleaned light keys of {@code props} (empty when it has none); values that do not parse are dropped. */
    public static Map<String, String> pick(Map<String, String> props) {
        Map<String, String> out = new HashMap<>(6);
        String m = props.get(MODE);
        if ("n".equals(m) || "f".equals(m))
            out.put(MODE, m);
        String l = props.get(LEVEL);
        if (l != null) {
            try {
                out.put(LEVEL, Integer.toString(Mth.clamp(Math.round(Float.parseFloat(l.trim())), 0, 15)));
            } catch (NumberFormatException ignored) {
            }
        }
        String c = props.get(COLOR);
        if (c != null && c.length() == 6 && c.chars().allMatch(ch -> Character.digit(ch, 16) >= 0))
            out.put(COLOR, c.toLowerCase(Locale.ROOT));
        String r = props.get(RADIUS);
        if (r != null) {
            try {
                float v = Float.parseFloat(r.trim());
                if (Float.isFinite(v))
                    out.put(RADIUS, trim(Mth.clamp(v, MIN_RADIUS, MAX_RADIUS)));
            } catch (NumberFormatException ignored) {
            }
        }
        Anim a = Anim.fromKey(props.get(ANIM));
        if (a != Anim.NONE)
            out.put(ANIM, a.key);
        String sp = props.get(SPEED);
        if (sp != null) {
            try {
                float v = Float.parseFloat(sp.trim());
                if (Float.isFinite(v))
                    out.put(SPEED, trim(Mth.clamp(v, MIN_SPEED, MAX_SPEED)));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    public static Mode mode(HologramLayer layer) {
        String m = layer.props().get(MODE);
        if ("n".equals(m))
            return Mode.NORMAL;
        if ("f".equals(m))
            return Mode.FAKE;
        return layer.kind() == HologramLayer.Kind.LIGHT ? Mode.FAKE : Mode.OFF;
    }

    /** 0..15; a part at 0 emits nothing. */
    public static int level(HologramLayer layer) {
        String s = layer.props().get(LEVEL);
        if (s == null)
            return DEFAULT_LEVEL;
        try {
            return Mth.clamp(Math.round(Float.parseFloat(s)), 0, 15);
        } catch (NumberFormatException e) {
            return DEFAULT_LEVEL;
        }
    }

    /** Reach of a FAKE glow in blocks before the hologram's size; unset follows the brightness (a level-12 light reaches 13). */
    public static float radius(HologramLayer layer) {
        String s = layer.props().get(RADIUS);
        if (s != null) {
            try {
                float v = Float.parseFloat(s);
                if (Float.isFinite(v))
                    return Mth.clamp(v, MIN_RADIUS, MAX_RADIUS);
            } catch (NumberFormatException ignored) {
            }
        }
        return Math.max(MIN_RADIUS, level(layer) + 1.0F);
    }

    /** {@code 0xRRGGBB}. */
    public static int color(HologramLayer layer) {
        String s = layer.props().getOrDefault(COLOR, DEFAULT_COLOR);
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return Integer.parseInt(DEFAULT_COLOR, 16);
        }
    }

    public static Anim anim(HologramLayer layer) {
        return Anim.fromKey(layer.props().get(ANIM));
    }

    public static float speed(HologramLayer layer) {
        String s = layer.props().get(SPEED);
        if (s == null)
            return DEFAULT_SPEED;
        try {
            float v = Float.parseFloat(s);
            return Float.isFinite(v) ? Mth.clamp(v, MIN_SPEED, MAX_SPEED) : DEFAULT_SPEED;
        } catch (NumberFormatException e) {
            return DEFAULT_SPEED;
        }
    }

    /** Whether this part emits anything at all in {@code mode}. */
    public static boolean emits(HologramLayer layer, Mode mode) {
        return mode(layer) == mode && level(layer) > 0;
    }

    /** The part's light centre in its own space (before its size): half a block up, or the middle of what it draws. */
    public static float centreY(HologramLayer layer) {
        return switch (layer.kind()) {
            case ENTITY -> 0.9F;
            case STRUCTURE -> Math.max(0.5F, HologramStructure.dimensions(layer.data())[1] * 0.5F);
            case IMAGE -> Math.max(0.1F, layer.image().heightFor(layer.id()) * 0.5F);
            case MODEL -> layer.model().height() > 0.0F ? layer.model().height() * 0.5F : 0.5F;
            default -> 0.5F;
        };
    }

    /** How far past its box a FAKE glow of this hologram can reach, in blocks; 0 when it has none. Widens the cull box. */
    public static float cullPad(HologramSpec spec) {
        float pad = 0.0F;
        for (HologramLayer l : spec.layers()) {
            if (!l.visible() || mode(l) != Mode.FAKE || level(l) <= 0)
                continue;
            HologramGroup g = spec.groupById(l.groupId());
            float s = spec.scale() * l.scale() * Math.max(l.stretchX(), Math.max(l.stretchY(), l.stretchZ()))
                    * (g == null ? 1.0F : g.scale() * Math.max(g.stretchX(), Math.max(g.stretchY(), g.stretchZ())));
            pad = Math.max(pad, radius(l) * s);
        }
        return pad;
    }

    /** True when the hologram has any part that places real light blocks (a cheap test for the server's once-a-second pass). */
    public static boolean hasNormal(HologramSpec spec) {
        for (HologramLayer l : spec.layers())
            if (emits(l, Mode.NORMAL))
                return true;
        return false;
    }

    /** One real light block wanted: the part's centre in world space and its level. */
    public record Cell(double x, double y, double z, int level) {
    }

    /**
     * Where this hologram wants real light blocks, at most {@code max}: one per NORMAL part and repeat copy, at the
     * part's static position (root, group and part transforms, repeat steps). The timeline, motion effects, paths and
     * contraptions are not followed: a light block is moved at most once a second and the server does not know the
     * clients' hologram clock. A hologram that moves on its own (path, contraption) places none.
     */
    public static List<Cell> normalCells(HologramSpec spec, int max) {
        List<Cell> out = new ArrayList<>();
        if (!spec.enabled() || spec.isContraptionAttached() || spec.isAttached()
                || (spec.path() != null && spec.path().active()))
            return out;
        Matrix4f root = null;
        Vector3f tmp = new Vector3f();
        for (HologramLayer layer : spec.layers()) {
            if (!layer.visible() || !emits(layer, Mode.NORMAL))
                continue;
            HologramGroup grp = spec.groupById(layer.groupId());
            if (grp != null && !grp.visible())
                continue;
            if (root == null)
                root = spec.rootMatrix();
            HologramRepeat gRep = grp == null ? HologramRepeat.NONE : grp.repeat();
            HologramRepeat lRep = layer.repeat();
            int level = level(layer);
            float cy = centreY(layer);
            for (int gk = 0; gk < gRep.count(); gk++) {
                for (int lk = 0; lk < lRep.count(); lk++) {
                    if (out.size() >= max || out.size() >= HARD_CELL_LIMIT)
                        return out;
                    Matrix4f m = new Matrix4f(root);
                    if (grp != null)
                        m.translate(gk * gRep.dx(), gk * gRep.dy(), gk * gRep.dz()).mul(HologramSpec.groupMatrix(grp));
                    m.translate(lk * lRep.dx(), lk * lRep.dy(), lk * lRep.dz()).mul(HologramSpec.layerMatrix(layer));
                    m.transformPosition(tmp.set(0.0F, cy, 0.0F));
                    if (Float.isFinite(tmp.x + tmp.y + tmp.z))
                        out.add(new Cell(tmp.x, tmp.y, tmp.z, level));
                }
            }
        }
        return out;
    }

    static String trim(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
}
