package dev.watdafawx.foxstweaks.client.compat;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.util.FullDataPointUtil;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * Keeps DH's cave culling to caves.
 *
 * <p>Culling paints every unlit space below its height solid with whatever is above it, however tall: a quarry or a
 * hollowed-out base turns into walls from roof to floor. Spaces taller than {@link #MAX_CAVE} are left open instead.
 *
 * <p>The height counts the whole see-through run, lit or not. DH stretches the last block it drew (the roof) down to
 * the culled point, skipping any lit air between them, so a tall room whose upper part catches a little sky light and
 * whose bottom few blocks are dark would otherwise grow roof-to-floor pillars.
 */
public final class DistantHorizonsCaves {
    static final int MAX_CAVE = 16;

    private DistantHorizonsCaves() {
    }

    /** Whether {@code point} is unlit and belongs to a see-through space (air or otherwise) too tall to fill in. */
    public static boolean isTallSpace(FullDataSourceV2 source, LongArrayList column, long point) {
        if (FullDataPointUtil.getSkyLight(point) != 0 || !isSeeThrough(source, point))
            return false;

        int index = column.indexOf(point);
        if (index < 0)
            return false;

        int height = FullDataPointUtil.getHeight(point);
        for (int i = index - 1; i >= 0 && isSeeThrough(source, column.getLong(i)); i--)
            height += FullDataPointUtil.getHeight(column.getLong(i));
        for (int i = index + 1; i < column.size() && isSeeThrough(source, column.getLong(i)); i++)
            height += FullDataPointUtil.getHeight(column.getLong(i));
        return height > MAX_CAVE;
    }

    private static boolean isSeeThrough(FullDataSourceV2 source, long point) {
        try {
            return !source.mapping.getBlockStateWrapper(FullDataPointUtil.getId(point)).isSolid();
        } catch (IndexOutOfBoundsException e) {
            // A broken id, which DH reports and skips itself.
            return false;
        }
    }
}
