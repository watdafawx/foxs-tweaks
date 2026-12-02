package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;

/**
 * Extra range around a hologram's own box, in blocks per world axis. The renderer skips a hologram whose box is off
 * screen, and some content (wide particles, long text, timeline moves, mods' own renderers) reaches past the box the
 * server can work out. Widening it keeps such a hologram drawn while its centre is out of view. Only culling and the
 * editor's outline use it: picking and reach checks stay on the plain box.
 */
public record HologramBounds(float x, float y, float z) {
    public static final float MAX = 32.0F;
    public static final HologramBounds NONE = new HologramBounds(0.0F, 0.0F, 0.0F);

    public HologramBounds {
        x = clean(x);
        y = clean(y);
        z = clean(z);
    }

    private static float clean(float v) {
        return Float.isFinite(v) ? Mth.clamp(v, 0.0F, MAX) : 0.0F;
    }

    public boolean isNone() {
        return this.x == 0.0F && this.y == 0.0F && this.z == 0.0F;
    }

    public AABB apply(AABB box) {
        return isNone() ? box : box.inflate(this.x, this.y, this.z);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("x", this.x);
        tag.putFloat("y", this.y);
        tag.putFloat("z", this.z);
        return tag;
    }

    public static HologramBounds fromTag(CompoundTag tag) {
        HologramBounds b = new HologramBounds(tag.getFloat("x"), tag.getFloat("y"), tag.getFloat("z"));
        return b.isNone() ? NONE : b;
    }
}
