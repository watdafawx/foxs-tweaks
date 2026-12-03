package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramSpec;

import javax.annotation.Nullable;

/**
 * The copied hologram, client-side only and session-only.
 *
 * <p>It holds a whole {@link HologramSpec} rather than a trimmed "style" record: identity, position and
 * owner are simply ignored when pasting, while everything else (block, blockstate values, scale,
 * rotation, spin, hover, glow, range) comes along for free and cannot drift out of sync with the spec
 * when a field is added later.
 *
 * <p>Not persisted on purpose - a copy that survives a relog is a surprise, and a saved clipboard would
 * need a file, cleanup and a way to see what is in it.
 */
public final class HologramClipboard {
    @Nullable
    private static HologramSpec copied;
    @Nullable
    private static dev.watdafawx.foxstweaks.hologram.HologramLayer copiedLayerState;

    public static void copy(HologramSpec spec) {
        copied = spec;
    }

    @Nullable
    public static HologramSpec peek() {
        return copied;
    }

    public static void copyLayerState(dev.watdafawx.foxstweaks.hologram.HologramLayer layer) {
        copiedLayerState = layer;
    }

    @Nullable
    public static dev.watdafawx.foxstweaks.hologram.HologramLayer layerState() {
        return copiedLayerState;
    }

    public static boolean hasLayerState() {
        return copiedLayerState != null;
    }

    private static final int[] REPEATS = { 1, 2, 3, 4, 5, 6, 8, 10, 12, 16, 24, 32 };
    private static int repeatIndex;

    /** How many copies one paste puts down, in a row along the way the player faces. */
    public static int repeat() {
        return REPEATS[repeatIndex];
    }

    public static void cycleRepeat() {
        repeatIndex = (repeatIndex + 1) % REPEATS.length;
    }

    public static boolean has() {
        return copied != null;
    }

    /** What to show next to the paste row. */
    public static String label() {
        return copied == null ? "" : copied.primaryId();
    }

    private HologramClipboard() {
    }
}
