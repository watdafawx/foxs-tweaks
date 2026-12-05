package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * When a hologram is far enough away to stop drawing it. Pure maths, shared by the renderer, the particle pass and the
 * Creator's tooltip, and asserted by the lens dev check.
 *
 * <p><b>Distance</b> is measured to the nearest point of the part of the box the hologram's size added: each axis of
 * the cull box is shrunk by {@code halfExtent / size} ({@link #sizeFactor}). At 1x (or smaller) that shrinks the box to its centre, so old
 * holograms disappear exactly where they always did; at 32x it is 31/32 of the box, so standing inside or next to a
 * giant hologram never makes it vanish because its centre is far away.
 *
 * <p><b>Allowed range</b> is the hologram's own range, capped by the client's {@code hologramRenderCap}, times
 * {@code 1 + growth * (size - 1)} for holograms bigger than 1x ({@code growth} = client config
 * {@code hologramsRenderDistanceScale}, default 0 = off), and the result capped by {@code hologramRenderCap} again.
 */
public final class HologramRange {
    private HologramRange() {
    }

    /** Root size times the largest part size (a part's group size included). */
    public static float sizeFactor(HologramSpec spec) {
        float part = 0.0F;
        for (HologramLayer l : spec.layers()) {
            float s = l.scale();
            if (!l.groupId().isEmpty())
                for (HologramGroup g : spec.groups())
                    if (g.id().equals(l.groupId())) {
                        s *= g.scale();
                        break;
                    }
            part = Math.max(part, s);
        }
        return spec.scale() * (part > 0.0F ? part : 1.0F);
    }

    /** Range in blocks a hologram is drawn up to. */
    public static double allowed(int ownRange, float sizeFactor, int clientCap, float growth) {
        double base = Math.min(ownRange, clientCap);
        double mult = 1.0 + Math.max(0.0F, growth) * Math.max(0.0F, sizeFactor - 1.0F);
        return Math.min(base * mult, clientCap);
    }

    public static double allowed(HologramSpec spec, int clientCap, float growth) {
        return allowed(spec.renderDistance(), sizeFactor(spec), clientCap, growth);
    }

    /** Squared distance from {@code eye} to the size-grown part of {@code box}; see the class comment. */
    public static double distSq(Vec3 eye, AABB box, float sizeFactor) {
        double keep = sizeFactor <= 1.0F ? 0.0 : 1.0 - 1.0 / sizeFactor;
        Vec3 c = box.getCenter();
        double hx = box.getXsize() * 0.5 * keep, hy = box.getYsize() * 0.5 * keep, hz = box.getZsize() * 0.5 * keep;
        double dx = Math.max(0.0, Math.abs(eye.x - c.x) - hx);
        double dy = Math.max(0.0, Math.abs(eye.y - c.y) - hy);
        double dz = Math.max(0.0, Math.abs(eye.z - c.z) - hz);
        return dx * dx + dy * dy + dz * dz;
    }
}
