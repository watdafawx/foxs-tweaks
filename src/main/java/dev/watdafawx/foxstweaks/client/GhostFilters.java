package dev.watdafawx.foxstweaks.client;

import java.util.List;

/**
 * A window with a {@link FilterPanel}, as JEI, EMI and TrashSlot see it: a container screen with panels beside it that they keep
 * clear of, and with filters an item can be dropped on.
 */
public interface GhostFilters {
    /** What takes the items dropped. */
    FilterPanel ghostPanel();

    /** x, y, width, height of all of it. */
    int[] panelBounds();

    /** Each panel on show, the window first, in the same way. */
    List<int[]> panels();
}
