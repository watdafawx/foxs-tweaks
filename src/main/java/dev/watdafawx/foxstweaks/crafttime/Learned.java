package dev.watdafawx.foxstweaks.crafttime;

import net.minecraft.nbt.CompoundTag;

/** How fast one network makes one item. Old samples fade, so new machines show after a few crafts. */
public final class Learned {
    /** Ticks and outputs after which older samples count half. */
    private static final double FADE_TICKS = 24000, FADE_TIMES = 32;
    /** Longest standstill that is believed before anything is known: some machines do take ten minutes. */
    private static final long BELIEVED = 24000;

    private double amount, ticks, times, first;
    long used;

    /** So many came out, so many ticks after the last ones, or after the machines started when {@code start}. */
    void book(long made, long took, boolean start) {
        took = Math.max(1, Math.min(took, stall()));
        amount += made;
        ticks += took;
        times++;

        if (start)
            first = first == 0 ? took : (first * 3 + took) / 4;

        if (ticks > FADE_TICKS && times > 4 || times > FADE_TIMES) {
            amount /= 2;
            ticks /= 2;
            times /= 2;
        }
    }

    boolean known() {
        return amount > 0;
    }

    /** Ticks until that many are made, never less than the first one takes. */
    double ticks(long left) {
        return Math.max(first, left * ticks / amount);
    }

    /** On average, once it runs. */
    double each() {
        return ticks / amount;
    }

    double first() {
        return first == 0 ? ticks / times : first;
    }

    /** After so many ticks without anything something is wrong. */
    long stall() {
        return known() ? Math.max(600, (long) (Math.max(first, ticks / times) * 5)) : BELIEVED;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putDouble("amount", amount);
        tag.putDouble("ticks", ticks);
        tag.putDouble("times", times);
        tag.putDouble("first", first);
        tag.putLong("used", used);
        return tag;
    }

    /** Null if what was saved makes no sense. */
    static Learned load(CompoundTag tag) {
        var learned = new Learned();
        learned.amount = tag.getDouble("amount");
        learned.ticks = tag.getDouble("ticks");
        learned.times = tag.getDouble("times");
        learned.first = tag.getDouble("first");
        learned.used = tag.getLong("used");
        return learned.amount > 0 && learned.ticks > 0 && learned.times > 0 && learned.first >= 0
                && Double.isFinite(learned.amount + learned.ticks + learned.times + learned.first) ? learned : null;
    }
}
