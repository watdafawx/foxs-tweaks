package dev.watdafawx.foxstweaks.client;

import org.jetbrains.annotations.Nullable;

/**
 * A screen with a {@link FilterPanel}, as JEI and EMI see it: they show their item list beside it and drop items onto the
 * filter. Such a screen is not a container screen, so both would otherwise skip it.
 */
public interface GhostFilters {
    /** The filter panel while its list is on screen, else null: then neither viewer shows. */
    @Nullable
    FilterPanel ghostPanel();

    /** x, y, width, height of the window the viewers' lists must keep clear of. */
    int[] panelBounds();
}
