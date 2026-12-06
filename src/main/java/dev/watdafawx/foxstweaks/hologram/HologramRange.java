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
        var layers = spec.layers();
        var groups = spec.groups();
        boolean hasGroups = !groups.isEmpty();
        for (int i = 0, n = layers.size(); i < n; i++) {
            HologramLayer l = layers.get(i);
            float s = l.scale();
            if (hasGroups && !l.groupId().isEmpty()) {
                for (int g = 0, gn = groups.size(); g < gn; g++) {
                    HologramGroup grp = groups.get(g);
                    if (grp.id().equals(l.groupId())) {
                        s *= grp.scale();
                        break;
                    }
                }
            }
            if (s > part)
                part = s;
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
        double cx = (box.minX + box.maxX) * 0.5;
        double cy = (box.minY + box.maxY) * 0.5;
        double cz = (box.minZ + box.maxZ) * 0.5;
        double hx = (box.maxX - box.minX) * 0.5 * keep;
        double hy = (box.maxY - box.minY) * 0.5 * keep;
        double hz = (box.maxZ - box.minZ) * 0.5 * keep;
        double dx = Math.max(0.0, Math.abs(eye.x - cx) - hx);
        double dy = Math.max(0.0, Math.abs(eye.y - cy) - hy);
        double dz = Math.max(0.0, Math.abs(eye.z - cz) - hz);
        return dx * dx + dy * dy + dz * dz;
    }
}
