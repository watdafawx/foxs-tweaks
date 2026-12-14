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

    private DistantHorizonsColumns() {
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
