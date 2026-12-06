package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns one edit of the primary selected part or group into the same edit on every other selected one.
 *
 * <p>The Creator edits only the primary item. {@link #diff} compares it before and after an edit and records what
 * changed; {@link #apply} replays that on another item. Nothing here knows which control was pressed, so every
 * slider, chip, tile and typed value reaches the whole selection through one path.
 *
 * <p>Three kinds of change:
 * <ul>
 *   <li><b>pose</b> (move, turn, size): the primary's <i>change</i> is added to each item (same offset step, same
 *       angle step round the item's own pivot, same size factor), not its absolute value;</li>
 *   <li><b>shared</b> (visible, glow, spin, hover, effects): the same value, on parts and groups alike;</li>
 *   <li><b>part only</b> (stretch everywhere; props, style id and particle settings only on parts of the same kind).</li>
 * </ul>
 * A part whose group is also selected is "covered": the group already moves, glows and tints it, so it only gets the
 * part-only changes. Pure functions on the records, so a bare JVM could test it.
 */
final class HologramMultiEdit {
    private HologramMultiEdit() {
    }

    /** How an effect-list edit reaches the other items. */
    enum Effects {
        /** One effect added, changed or removed: the same single change on each other item (default). */
        EDIT,
        /** The primary's whole stack replaces theirs (pasting a stack, a saved look). */
        ALL,
        /** The primary's look FX replace theirs; their motion stays (a built-in look). */
        FX,
        /** The primary's motion replaces theirs; their FX, colour and mob animations stay (a motion preset). */
        MOTION
    }

    /** What one edit changed. Null / false members were not touched. */
    static final class Change {
        float dx, dy, dz, dyaw, dpitch, droll, factor = 1.0F;
        @Nullable Boolean visible;
        @Nullable Boolean fullbright;
        @Nullable float[] spin;     // value, axis
        @Nullable float[] hover;    // value, period
        @Nullable List<HologramEffect> oldEffects;
        @Nullable List<HologramEffect> newEffects;
        Effects mode = Effects.EDIT;
        @Nullable float[] stretch;  // x y z
        @Nullable HologramCrop crop;
        @Nullable float[] particle; // rate speed
        final Map<String, String> propsPut = new HashMap<>();
        final Set<String> propsDrop = new HashSet<>();
        @Nullable String newId;
        @Nullable HologramLayer.Kind kind;
        String primaryId = "";

        boolean moved() {
            return this.dx != 0.0F || this.dy != 0.0F || this.dz != 0.0F;
        }

        boolean turned() {
            return this.dyaw != 0.0F || this.dpitch != 0.0F || this.droll != 0.0F;
        }

        boolean resized() {
            return this.factor != 1.0F;
        }

        boolean hasPose() {
            return moved() || turned() || resized();
        }

        boolean hasShared() {
            return this.visible != null || this.fullbright != null || this.spin != null || this.hover != null
                    || this.newEffects != null;
        }

        boolean hasPartOnly() {
            return this.stretch != null || this.crop != null || this.particle != null || !this.propsPut.isEmpty() || !this.propsDrop.isEmpty()
                    || this.newId != null;
        }

        boolean isEmpty() {
            return !hasPose() && !hasShared() && !hasPartOnly();
        }
    }

    static Change diff(HologramLayer b, HologramLayer a, Effects mode) {
        Change c = new Change();
        c.kind = a.kind();
        c.primaryId = a.id();
        pose(c, b.offsetX(), b.offsetY(), b.offsetZ(), b.yaw(), b.pitch(), b.roll(), b.scale(),
                a.offsetX(), a.offsetY(), a.offsetZ(), a.yaw(), a.pitch(), a.roll(), a.scale());
        if (b.visible() != a.visible())
            c.visible = a.visible();
        if (b.fullbright() != a.fullbright())
            c.fullbright = a.fullbright();
        if (b.spin() != a.spin() || b.spinAxis() != a.spinAxis())
            c.spin = new float[] { a.spin(), a.spinAxis() };
        if (b.hover() != a.hover() || b.hoverPeriod() != a.hoverPeriod())
            c.hover = new float[] { a.hover(), a.hoverPeriod() };
        effects(c, b.effects(), a.effects(), mode);
        if (b.stretchX() != a.stretchX() || b.stretchY() != a.stretchY() || b.stretchZ() != a.stretchZ())
            c.stretch = new float[] { a.stretchX(), a.stretchY(), a.stretchZ() };
        if (!b.crop().equals(a.crop()))
            c.crop = a.crop();
        if (b.particleRate() != a.particleRate() || b.particleSpeed() != a.particleSpeed())
            c.particle = new float[] { a.particleRate(), a.particleSpeed() };
        for (Map.Entry<String, String> e : a.props().entrySet())
            if (!e.getValue().equals(b.props().get(e.getKey())))
                c.propsPut.put(e.getKey(), e.getValue());
        for (String k : b.props().keySet())
            if (!a.props().containsKey(k))
                c.propsDrop.add(k);
        // The text itself, a picked block or mob stay with the part they were picked for. A generated layer's style
        // id is its look (vortex, seal ...), so that one travels.
        if (!a.id().equals(b.id()) && generated(a.kind()))
            c.newId = a.id();
        return c;
    }

    static Change diff(HologramGroup b, HologramGroup a, Effects mode) {
        Change c = new Change();
        pose(c, b.offsetX(), b.offsetY(), b.offsetZ(), b.yaw(), b.pitch(), b.roll(), b.scale(),
                a.offsetX(), a.offsetY(), a.offsetZ(), a.yaw(), a.pitch(), a.roll(), a.scale());
        if (b.visible() != a.visible())
            c.visible = a.visible();
        if (b.fullbright() != a.fullbright())
            c.fullbright = a.fullbright();
        if (b.spin() != a.spin() || b.spinAxis() != a.spinAxis())
            c.spin = new float[] { a.spin(), a.spinAxis() };
        if (b.hover() != a.hover() || b.hoverPeriod() != a.hoverPeriod())
            c.hover = new float[] { a.hover(), a.hoverPeriod() };
        effects(c, b.effects(), a.effects(), mode);
        return c;
    }

    private static boolean generated(HologramLayer.Kind kind) {
        return kind == HologramLayer.Kind.FX || kind == HologramLayer.Kind.CIRCLE || kind == HologramLayer.Kind.PIXEL
                || kind.screenEffect();
    }

    private static void pose(Change c, float bx, float by, float bz, float byaw, float bpitch, float broll, float bscale,
                             float ax, float ay, float az, float ayaw, float apitch, float aroll, float ascale) {
        c.dx = ax - bx;
        c.dy = ay - by;
        c.dz = az - bz;
        c.dyaw = Mth.wrapDegrees(ayaw - byaw);
        c.dpitch = Mth.wrapDegrees(apitch - bpitch);
        c.droll = Mth.wrapDegrees(aroll - broll);
        c.factor = bscale > 1.0E-4F && ascale != bscale ? ascale / bscale : 1.0F;
    }

    private static void effects(Change c, List<HologramEffect> before, List<HologramEffect> after, Effects mode) {
        // A whole-stack look still has to reach the others when the primary already wears it.
        if (before.equals(after) && mode == Effects.EDIT)
            return;
        c.oldEffects = before;
        c.newEffects = after;
        c.mode = mode;
    }

    // ------------------------------------------------------------------ apply

    /** True when {@code t} takes the part-only changes of {@code c} (same kind; a block only if it is the same block). */
    static boolean sameKind(HologramLayer t, @Nullable HologramLayer.Kind kind, String primaryId) {
        return t.kind() == kind && (kind != HologramLayer.Kind.BLOCK || t.id().equals(primaryId));
    }

    static HologramLayer apply(HologramLayer t, Change c, boolean covered) {
        HologramLayer out = t;
        if (!covered) {
            if (c.moved())
                out = out.withOffset(out.offsetX() + c.dx, out.offsetY() + c.dy, out.offsetZ() + c.dz);
            if (c.turned())
                out = out.withRotation(out.yaw() + c.dyaw, out.pitch() + c.dpitch, out.roll() + c.droll);
            if (c.resized())
                out = out.withScale(out.scale() * c.factor);
            if (c.visible != null)
                out = out.withVisible(c.visible);
            if (c.fullbright != null)
                out = out.withFullbright(c.fullbright);
            if (c.spin != null)
                out = out.withSpin(c.spin[0], (int) c.spin[1]);
            if (c.hover != null)
                out = out.withHover(c.hover[0], c.hover[1]);
            if (c.newEffects != null)
                out = out.withEffects(effectsFor(out.effects(), c, out.kind() == HologramLayer.Kind.ENTITY));
        }
        if (c.stretch != null)
            out = out.withStretch(c.stretch[0], c.stretch[1], c.stretch[2]);
        if (c.crop != null && HologramCrop.supports(t.kind()))
            out = out.withCrop(c.crop);
        if (sameKind(t, c.kind, c.primaryId)) {
            if (c.particle != null && t.kind() == HologramLayer.Kind.PARTICLE)
                out = out.withParticle(c.particle[0], c.particle[1]);
            if (!c.propsPut.isEmpty() || !c.propsDrop.isEmpty()) {
                Map<String, String> props = new HashMap<>(out.props());
                props.putAll(c.propsPut);
                props.keySet().removeAll(c.propsDrop);
                out = out.withProps(props);
            }
            if (c.newId != null)
                out = out.withContent(out.kind(), c.newId, out.props(), out.data());
        }
        return out;
    }

    static HologramGroup apply(HologramGroup t, Change c) {
        HologramGroup out = t;
        if (c.moved())
            out = out.withOffset(out.offsetX() + c.dx, out.offsetY() + c.dy, out.offsetZ() + c.dz);
        if (c.turned())
            out = out.withRotation(out.yaw() + c.dyaw, out.pitch() + c.dpitch, out.roll() + c.droll);
        if (c.resized())
            out = out.withScale(out.scale() * c.factor);
        if (c.visible != null)
            out = out.withVisible(c.visible);
        if (c.fullbright != null)
            out = out.withFullbright(c.fullbright);
        if (c.spin != null)
            out = out.withSpin(c.spin[0], (int) c.spin[1]);
        if (c.hover != null)
            out = out.withHover(c.hover[0], c.hover[1]);
        if (c.newEffects != null)
            out = out.withEffects(effectsFor(out.effects(), c, false));
        return out;
    }

    // ------------------------------------------------------------------ effect lists

    /** The target's effect list after the primary's edit; entity animations only ever reach an entity part. */
    static List<HologramEffect> effectsFor(List<HologramEffect> target, Change c, boolean entity) {
        List<HologramEffect> now = c.newEffects == null ? target : c.newEffects;
        List<HologramEffect> out = switch (c.mode) {
            case ALL -> replaceAll(target, now, entity);
            case FX -> {
                List<HologramEffect> next = new ArrayList<>();
                for (HologramEffect e : now)
                    if (e.type().isFx())
                        next.add(e);
                for (HologramEffect e : target)
                    if (!e.type().isFx())
                        next.add(e);
                yield next;
            }
            case MOTION -> {
                List<HologramEffect> next = new ArrayList<>();
                for (HologramEffect e : target)
                    if (!e.type().isMotion())
                        next.add(e);
                for (HologramEffect e : now)
                    if (e.type().isMotion())
                        next.add(e);
                yield next;
            }
            case EDIT -> edit(target, c.oldEffects == null ? List.of() : c.oldEffects, now, entity);
        };
        if (out.size() > HologramSpec.MAX_EFFECTS)
            out = new ArrayList<>(out.subList(0, HologramSpec.MAX_EFFECTS));
        return out;
    }

    private static List<HologramEffect> replaceAll(List<HologramEffect> target, List<HologramEffect> now, boolean entity) {
        List<HologramEffect> next = new ArrayList<>();
        boolean anim = false;
        for (HologramEffect e : now) {
            anim |= e.type().isEntityAnim();
            if (entity || !e.type().isEntityAnim())
                next.add(e);
        }
        // Their own mob animations stay when the pasted stack brings none.
        if (entity && !anim)
            for (HologramEffect e : target)
                if (e.type().isEntityAnim())
                    next.add(e);
        return next;
    }

    /**
     * The one effect the primary added, changed or removed, found on the target by type and rank (the n-th effect of
     * that type), so two Spins stay two Spins. A changed effect carries over only the fields that changed.
     */
    private static List<HologramEffect> edit(List<HologramEffect> target, List<HologramEffect> old, List<HologramEffect> now,
                                             boolean entity) {
        int[] map = HologramScreen.tlEffectMap(old, now);
        boolean[] fresh = new boolean[now.size()];
        java.util.Arrays.fill(fresh, true);
        for (int m : map)
            if (m >= 0)
                fresh[m] = false;
        List<HologramEffect> out = new ArrayList<>(target);
        for (int i = old.size() - 1; i >= 0; i--) {
            if (map[i] >= 0)
                continue;
            int at = find(out, old.get(i).type(), rank(old, i));
            if (at >= 0)
                out.remove(at);
        }
        for (int i = 0; i < old.size(); i++) {
            if (map[i] < 0)
                continue;
            HologramEffect was = old.get(i), is = now.get(map[i]);
            if (was.equals(is) || (!entity && is.type().isEntityAnim()))
                continue;
            int at = find(out, is.type(), rank(now, map[i]));
            if (at >= 0)
                out.set(at, changedFields(out.get(at), was, is));
            else
                out.add(is);
        }
        for (int j = 0; j < now.size(); j++) {
            if (!fresh[j])
                continue;
            HologramEffect is = now.get(j);
            if (!entity && is.type().isEntityAnim())
                continue;
            int at = find(out, is.type(), rank(now, j));
            if (at >= 0)
                out.set(at, is);
            else
                out.add(is);
        }
        return out;
    }

    private static int rank(List<HologramEffect> list, int index) {
        int r = 0;
        for (int i = 0; i < index; i++)
            if (list.get(i).type() == list.get(index).type())
                r++;
        return r;
    }

    private static int find(List<HologramEffect> list, HologramEffect.Type type, int rank) {
        int r = 0;
        for (int i = 0; i < list.size(); i++)
            if (list.get(i).type() == type && r++ == rank)
                return i;
        return -1;
    }

    private static HologramEffect changedFields(HologramEffect base, HologramEffect was, HologramEffect is) {
        return new HologramEffect(base.type(),
                is.strength() != was.strength() ? is.strength() : base.strength(),
                is.speed() != was.speed() ? is.speed() : base.speed(),
                is.color() != was.color() ? is.color() : base.color(),
                is.axis() != was.axis() ? is.axis() : base.axis(),
                is.phase() != was.phase() ? is.phase() : base.phase(),
                is.trigger() != was.trigger() ? is.trigger() : base.trigger(),
                is.color2() != was.color2() ? is.color2() : base.color2(),
                !is.audio().equals(was.audio()) ? is.audio() : base.audio());
    }
}
