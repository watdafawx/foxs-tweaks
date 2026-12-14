package dev.watdafawx.foxstweaks.client.compat;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.util.FullDataPointUtil;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * Keeps DH's cave culling to caves.
 *
 * <p>Culling paints every unlit space below its height solid with whatever is above it, however tall: a quarry or a
 * hollowed-out base turns into walls from roof to floor. Spaces taller than {@link #MAX_CAVE} are left open instead.
 */
public final class DistantHorizonsCaves {
    static final int MAX_CAVE = 16;

    private DistantHorizonsCaves() {
    }

    /** Whether {@code point} belongs to an unlit space, air or otherwise see-through, too tall to fill in. */
    public static boolean isTallSpace(FullDataSourceV2 source, LongArrayList column, long point) {
        if (!isUnlit(source, point))
            return false;

        int index = column.indexOf(point);
        if (index < 0)
            return false;

        int height = FullDataPointUtil.getHeight(point);
        for (int i = index - 1; i >= 0 && isUnlit(source, column.getLong(i)); i--)
            height += FullDataPointUtil.getHeight(column.getLong(i));
        for (int i = index + 1; i < column.size() && isUnlit(source, column.getLong(i)); i++)
            height += FullDataPointUtil.getHeight(column.getLong(i));
        return height > MAX_CAVE;
    }

    private static boolean isUnlit(FullDataSourceV2 source, long point) {
        if (FullDataPointUtil.getSkyLight(point) != 0)
            return false;

        try {
            return !source.mapping.getBlockStateWrapper(FullDataPointUtil.getId(point)).isSolid();
        } catch (IndexOutOfBoundsException e) {
            // A broken id, which DH reports and skips itself.
            return false;
        }
    }
}
