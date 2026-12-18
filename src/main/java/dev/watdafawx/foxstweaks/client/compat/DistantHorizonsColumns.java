package dev.watdafawx.foxstweaks.client.compat;

import com.seibel.distanthorizons.core.util.RenderDataPointReducingList;

/**
 * Fits a DH column into its layer limit without filling open sky.
 *
 * <p>DH merges whatever it can and, when plants drawn as models (or water) sit in the way, ends up stretching the layer
 * above an air gap down across it: a floating island then grows a pillar to the ground. Raising Vertical Quality only
 * hides this. Here gaps up to {@link #MAX_FILL} blocks are closed, and past that the thinnest layer is dropped instead.
 */
public final class DistantHorizonsColumns {
    static final int MAX_FILL = 8;
    /** A gap taller than this is open sky under something, the only case DH's own steps draw badly. */
    static final int MIN_SKY = 16;
    private static final int NONE = RenderDataPointReducingList.NULL;
    /** Diagnostics: columns that reached the fix, and columns it reshaped. */
    public static volatile long reached;
    public static volatile long applied;

    private DistantHorizonsColumns() {
    }

    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    private static final int MAX_LOGGED = 20;
    private static final java.util.concurrent.atomic.AtomicInteger LOGGED = new java.util.concurrent.atomic.AtomicInteger();
    /** Visible layers ({min, max} pairs) of the column being reduced on this thread, taken before reduction. */
    private static final ThreadLocal<int[]> BEFORE = ThreadLocal.withInitial(() -> new int[0]);

    /** Remembers the column's visible layers, so {@link #checkReduced} can tell a layer that now crosses open sky. */
    public static void snapshot(RenderDataPointReducingList list) {
        int n = 0;
        for (int i = list.getLowest(); i != NONE; i = list.getHigher(i))
            if (list.isIndexVisible(i))
                n++;
        int[] out = new int[n * 2];
        int k = 0;
        for (int i = list.getLowest(); i != NONE; i = list.getHigher(i)) {
            if (!list.isIndexVisible(i))
                continue;
            out[k++] = list.getMinY(i);
            out[k++] = list.getMaxY(i);
        }
        BEFORE.set(out);
    }

    /**
     * Logs (the first {@value #MAX_LOGGED} times) a reduced column with a visible layer spanning a gap of more than
     * {@link #MIN_SKY} blocks it did not have before: a streak, and which reduction made it.
     */
    public static void checkReduced(RenderDataPointReducingList list, int max, String path) {
        int[] before = BEFORE.get();
        if (before.length < 4 || LOGGED.get() >= MAX_LOGGED)
            return;
        BEFORE.set(new int[0]);

        for (int i = list.getLowest(); i != NONE; i = list.getHigher(i)) {
            if (!list.isIndexVisible(i))
                continue;
            int lo = list.getMinY(i), hi = list.getMaxY(i);
            for (int k = 2; k < before.length; k += 2) {
                int gapLo = before[k - 1], gapHi = before[k];
                if (gapHi - gapLo > MIN_SKY && lo < gapLo + 1 && hi > gapHi - 1) {
                    if (LOGGED.incrementAndGet() <= MAX_LOGGED)
                        LOG.warn("DH streak made by {} reduction (limit {}): layer {}..{} crosses gap {}..{}; before {}; after {}",
                                path, max, lo, hi, gapLo, gapHi, java.util.Arrays.toString(before), describe(list));
                    return;
                }
            }
        }
    }

    private static String describe(RenderDataPointReducingList list) {
        var sb = new StringBuilder("[");
        for (int i = list.getLowest(); i != NONE; i = list.getHigher(i))
            if (list.isIndexVisible(i))
                sb.append(list.getMinY(i)).append("..").append(list.getMaxY(i)).append(list.isModel(i) ? "m " : " ");
        return sb.append(']').toString();
    }

    /** Whether the column has a gap tall enough that stretching a layer across it shows as a streak. */
    public static boolean hasOpenSky(RenderDataPointReducingList list) {
        int below = NONE;
        for (int i = list.getLowest(); i != NONE; i = list.getHigher(i)) {
            if (!list.isIndexVisible(i))
                continue;
            if (below != NONE && list.getMinY(i) - list.getMaxY(below) > MIN_SKY)
                return true;
            below = i;
        }
        return false;
    }

    /** {@code max} must be at least 2, so the ground is never the layer that gets dropped. */
    public static void reduce(RenderDataPointReducingList list, int max) {
        while (list.getSizeWithoutAir() > max) {
            int below = NONE;
            int lower = NONE;
            int upper = NONE;
            int thinnest = NONE;
            int cost = Integer.MAX_VALUE;

            for (int i = list.getLowest(); i != NONE; i = list.getHigher(i)) {
                if (!list.isIndexVisible(i))
                    continue;

                if (below != NONE) {
                    if (thinnest == NONE || list.getSize(i) < list.getSize(thinnest))
                        thinnest = i;

                    int gap = list.getMinY(i) - list.getMaxY(below);
                    // Water into ground loses the water, so layers of the same opacity go first.
                    int score = list.getAlpha(i) == list.getAlpha(below) ? gap : gap + MAX_FILL + 1;
                    if (gap <= MAX_FILL && score < cost) {
                        cost = score;
                        lower = below;
                        upper = i;
                    }
                }
                below = i;
            }

            if (upper == NONE && thinnest == NONE) {
                // Nothing visible to work on: DH leaves the count of the previous column behind for an empty one.
                return;
            } else if (upper == NONE) {
                list.remove(thinnest);
            } else if (list.getSize(lower) >= list.getSize(upper)) {
                list.setMaxY(lower, list.getMaxY(upper));
                list.remove(upper);
            } else {
                list.setMinY(upper, list.getMinY(lower));
                list.remove(lower);
            }
        }
    }
}
