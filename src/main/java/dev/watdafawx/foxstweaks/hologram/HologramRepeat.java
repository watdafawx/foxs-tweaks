package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * Draws a part or group several times in a row: copy {@code k} sits {@code k * step} blocks from the original (in its
 * parent's frame) and runs its animations {@code k * delay} seconds later. {@code chain} shows one copy at a time
 * instead, each for {@code delay} seconds, so an effect seems to travel from one copy to the next and then starts over.
 * Pure render data: the server only uses it to widen the hologram's box.
 */
public record HologramRepeat(int count, float dx, float dy, float dz, float delay, boolean chain) {
    public static final int MAX_COUNT = 16;
    public static final float MAX_STEP = 16.0F;
    public static final float MAX_DELAY = 30.0F;
    public static final HologramRepeat NONE = new HologramRepeat(1, 0.0F, 0.0F, 0.0F, 0.0F, false);

    public HologramRepeat {
        count = Mth.clamp(count, 1, MAX_COUNT);
        dx = clean(dx, MAX_STEP);
        dy = clean(dy, MAX_STEP);
        dz = clean(dz, MAX_STEP);
        delay = Float.isFinite(delay) ? Mth.clamp(delay, 0.0F, MAX_DELAY) : 0.0F;
    }

    private static float clean(float v, float max) {
        return Float.isFinite(v) ? Mth.clamp(v, -max, max) : 0.0F;
    }

    public boolean isNone() {
        return this.count <= 1;
    }

    public HologramRepeat withCount(int n) {
        return new HologramRepeat(n, this.dx, this.dy, this.dz, this.delay, this.chain);
    }

    public HologramRepeat withStep(float x, float y, float z) {
        return new HologramRepeat(this.count, x, y, z, this.delay, this.chain);
    }

    public HologramRepeat withDelay(float d) {
        return new HologramRepeat(this.count, this.dx, this.dy, this.dz, d, this.chain);
    }

    public HologramRepeat withChain(boolean c) {
        return new HologramRepeat(this.count, this.dx, this.dy, this.dz, this.delay, c);
    }

    /**
     * Clock of copy {@code k} at {@code seconds}, or NaN when that copy is hidden now (chain mode). Together mode starts
     * copy k {@code k * delay} later and holds it at time 0 until then, so a copy never shows a negative time.
     */
    public double time(int k, double seconds) {
        if (this.chain && this.delay > 0.0F && this.count > 1) {
            double cycle = (double) this.count * this.delay;
            double t = seconds - Math.floor(seconds / cycle) * cycle;
            int active = Math.min(this.count - 1, (int) Math.floor(t / this.delay));
            return active == k ? t - k * (double) this.delay : Double.NaN;
        }
        return Math.max(0.0, seconds - k * (double) this.delay);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("n", this.count);
        tag.putFloat("x", this.dx);
        tag.putFloat("y", this.dy);
        tag.putFloat("z", this.dz);
        tag.putFloat("d", this.delay);
        if (this.chain)
            tag.putBoolean("c", true);
        return tag;
    }

    public static HologramRepeat fromTag(CompoundTag tag) {
        HologramRepeat r = new HologramRepeat(tag.getInt("n"), tag.getFloat("x"), tag.getFloat("y"), tag.getFloat("z"),
                tag.getFloat("d"), tag.getBoolean("c"));
        return r.isNone() ? NONE : r;
    }
}
