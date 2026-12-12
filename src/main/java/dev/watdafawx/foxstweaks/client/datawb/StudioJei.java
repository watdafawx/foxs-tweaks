package dev.watdafawx.foxstweaks.client.datawb;

import java.util.Set;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * The recipe drawn on its real JEI category layout. Implemented by {@code client/compat/RecipeStudioJei}, the only
 * class of the studio that touches JEI; made only when JEI is loaded, so the editor works the same without it.
 */
public interface StudioJei {
    /** Shows this recipe; false when JEI has no category for it (the plain layout is used then). */
    boolean show(RecipeHolder<?> recipe);

    int width();

    int height();

    String category();

    void render(GuiGraphics g, int x, int y, int mouseX, int mouseY);

    /** JEI's tooltip for the slot under the mouse, drawn after everything else. */
    void tooltip(GuiGraphics g, int mouseX, int mouseY);

    /** Screen position of the middle of a slot (for the dev check's clicks), or null. */
    int[] slotCenter(boolean output, int index);

    /** The slot under the mouse, or null. */
    Hit hit(double mouseX, double mouseY);

    /**
     * @param output   an output (result) slot
     * @param index    its index among the slots of that role, in JEI's order
     * @param items    item ids it shows (all of them, not just the one displayed)
     * @param gridCell 0..8 when the category has exactly nine input slots on a 3x3 grid (crafting), else -1
     */
    record Hit(boolean output, int index, Set<String> items, int gridCell) {
    }
}
