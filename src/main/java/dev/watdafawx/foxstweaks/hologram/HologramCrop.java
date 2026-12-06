package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * Optional local-space crop box for a {@link HologramLayer}: min/max fractions in {@code 0..1} along each axis
 * (local to the part's own bounds, so it follows rotation, scale, stretch, spin and animations).
 *
 * <p>{@code enabled} can be toggled off without losing the configured bounds; {@link #isActive()} is true only
 * when enabled and at least one plane cuts inside {@code (0, 1)}. {@code cap} optionally fills sliced faces of
 * {@link HologramLayer.Kind#BLOCK} layers with the clipped block texture instead of leaving a hollow cut.
 */
public record HologramCrop(
        boolean enabled,
        float minX,
        float maxX,
        float minY,
        float maxY,
        float minZ,
        float maxZ,
        boolean cap
) {
    public static final HologramCrop NONE = new HologramCrop(false, 0.0F, 1.0F, 0.0F, 1.0F, 0.0F, 1.0F, false);
    /** Smallest slice thickness allowed by interactive sliders and gizmo drags (1% of the part). */
    public static final float MIN_SPAN = 0.01F;
    private static final float EPS = 1.0E-4F;

    public HologramCrop {
        minX = clean(minX, 0.0F);
        maxX = clean(maxX, 1.0F);
        minY = clean(minY, 0.0F);
        maxY = clean(maxY, 1.0F);
        minZ = clean(minZ, 0.0F);
        maxZ = clean(maxZ, 1.0F);
        if (maxX < minX)
            maxX = minX;
        if (maxY < minY)
            maxY = minY;
        if (maxZ < minZ)
            maxZ = minZ;
    }

    private static float clean(float v, float fallback) {
        return Float.isFinite(v) ? Mth.clamp(v, 0.0F, 1.0F) : fallback;
    }

    /** True when the layer kind supports cropping (3D geometry or 2D flat rectangle). */
    public static boolean supports(HologramLayer.Kind kind) {
        return switch (kind) {
            case BLOCK, STRUCTURE, MODEL, ENTITY, ITEM, IMAGE, TEXT -> true;
            default -> false;
        };
    }

    /** True when the layer kind is a flat 2D rectangle (crops X and Y only; Z sliders/handles hidden). */
    public static boolean is2D(HologramLayer.Kind kind) {
        return kind == HologramLayer.Kind.IMAGE || kind == HologramLayer.Kind.TEXT;
    }

    /** True when the layer kind supports the optional cut-face cap toggle. */
    public static boolean supportsCap(HologramLayer.Kind kind) {
        return kind == HologramLayer.Kind.BLOCK;
    }

    /** True when every field is at its default uncropped state (omitted from NBT). */
    public boolean isNone() {
        return !this.enabled && !this.cap && isFull();
    }

    /** True when all six planes sit at their outer 0 / 1 edges. */
    public boolean isFull() {
        return this.minX <= EPS && this.maxX >= 1.0F - EPS
                && this.minY <= EPS && this.maxY >= 1.0F - EPS
                && this.minZ <= EPS && this.maxZ >= 1.0F - EPS;
    }

    /** True when X and Y sit at their outer 0 / 1 edges (for 2D flat kinds). */
    public boolean isFull2D() {
        return this.minX <= EPS && this.maxX >= 1.0F - EPS
                && this.minY <= EPS && this.maxY >= 1.0F - EPS;
    }

    /** True when clipping actually needs to run for a 3D part. */
    public boolean isActive() {
        return this.enabled && !isFull();
    }

    /** True when clipping actually needs to run for the given layer kind. */
    public boolean isActiveFor(HologramLayer.Kind kind) {
        if (!this.enabled || !supports(kind))
            return false;
        return is2D(kind) ? !isFull2D() : !isFull();
    }

    /** True when the box has zero volume on any axis (nothing survives clipping). */
    public boolean isEmpty() {
        return this.maxX - this.minX < EPS || this.maxY - this.minY < EPS || this.maxZ - this.minZ < EPS;
    }

    public boolean isEmpty2D() {
        return this.maxX - this.minX < EPS || this.maxY - this.minY < EPS;
    }

    public float min(int axis) {
        return axis == 0 ? this.minX : axis == 1 ? this.minY : this.minZ;
    }

    public float max(int axis) {
        return axis == 0 ? this.maxX : axis == 1 ? this.maxY : this.maxZ;
    }

    public HologramCrop withEnabled(boolean on) {
        return new HologramCrop(on, this.minX, this.maxX, this.minY, this.maxY, this.minZ, this.maxZ, this.cap);
    }

    public HologramCrop withCap(boolean capOn) {
        return new HologramCrop(this.enabled, this.minX, this.maxX, this.minY, this.maxY, this.minZ, this.maxZ, capOn);
    }

    /**
     * Moves one plane ({@code axis} 0=X, 1=Y, 2=Z; {@code maxSide} false=min, true=max), auto-enabling crop
     * and keeping at least {@link #MIN_SPAN} between the min and max planes on that axis.
     */
    public HologramCrop withPlane(int axis, boolean maxSide, float value) {
        float v = Float.isFinite(value) ? Mth.clamp(value, 0.0F, 1.0F) : (maxSide ? 1.0F : 0.0F);
        float x0 = this.minX, x1 = this.maxX, y0 = this.minY, y1 = this.maxY, z0 = this.minZ, z1 = this.maxZ;
        if (axis == 0) {
            if (maxSide) x1 = Math.max(x0 + MIN_SPAN, v);
            else x0 = Math.min(x1 - MIN_SPAN, v);
        } else if (axis == 1) {
            if (maxSide) y1 = Math.max(y0 + MIN_SPAN, v);
            else y0 = Math.min(y1 - MIN_SPAN, v);
        } else {
            if (maxSide) z1 = Math.max(z0 + MIN_SPAN, v);
            else z0 = Math.min(z1 - MIN_SPAN, v);
        }
        return new HologramCrop(true, x0, x1, y0, y1, z0, z1, this.cap);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        if (this.enabled)
            tag.putBoolean("on", true);
        if (this.minX > EPS)
            tag.putFloat("x0", this.minX);
        if (this.maxX < 1.0F - EPS)
            tag.putFloat("x1", this.maxX);
        if (this.minY > EPS)
            tag.putFloat("y0", this.minY);
        if (this.maxY < 1.0F - EPS)
            tag.putFloat("y1", this.maxY);
        if (this.minZ > EPS)
            tag.putFloat("z0", this.minZ);
        if (this.maxZ < 1.0F - EPS)
            tag.putFloat("z1", this.maxZ);
        if (this.cap)
            tag.putBoolean("cap", true);
        return tag;
    }

    public static HologramCrop fromTag(CompoundTag tag) {
        boolean on = tag.getBoolean("on");
        float x0 = tag.contains("x0") ? tag.getFloat("x0") : 0.0F;
        float x1 = tag.contains("x1") ? tag.getFloat("x1") : 1.0F;
        float y0 = tag.contains("y0") ? tag.getFloat("y0") : 0.0F;
        float y1 = tag.contains("y1") ? tag.getFloat("y1") : 1.0F;
        float z0 = tag.contains("z0") ? tag.getFloat("z0") : 0.0F;
        float z1 = tag.contains("z1") ? tag.getFloat("z1") : 1.0F;
        boolean cap = tag.getBoolean("cap");
        HologramCrop c = new HologramCrop(on, x0, x1, y0, y1, z0, z1, cap);
        return c.isNone() ? NONE : c;
    }
}
