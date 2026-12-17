package dev.watdafawx.foxstweaks.client.kit;

/**
 * A screen with its own GUI scale, independent of the game's. {@code HologramEditorScale} swaps the window's scale while such a
 * screen is open (and puts the game's back on the way out), using this binding. Screens that already have a scale of their own
 * (Spawn Ward, Workbench, Tick Monitor, tag bus, hologram editors) are handled there directly and only need a binding for the menu.
 */
public interface KitScaled {
    KitScaleBinding scaleBinding();
}
