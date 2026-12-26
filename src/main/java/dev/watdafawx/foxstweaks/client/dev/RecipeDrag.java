package dev.watdafawx.foxstweaks.client.dev;

import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.client.GhostFilters;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * A real drag out of JEI's or EMI's item list, for the checks: press on an item in the list, move over several ticks,
 * release on the target. The viewer's own mouse handling does the rest; only its classes are asked what is under the
 * cursor. Call {@link #tick} once a tick until it returns true.
 */
final class RecipeDrag {
    private static final int MOVES = 8;
    private static int phase;
    private static double[] from;
    /** The id of the item dragged; null when the list offered none. */
    static String item;

    private RecipeDrag() {
    }

    static String viewer() {
        return ModList.get().isLoaded("emi") ? "emi" : ModList.get().isLoaded("jei") ? "jei" : null;
    }

    /** Drag from the favourites (JEI: bookmarks) left of the screen instead of the list right of it. */
    static boolean favorites;

    /** Set with {@link #favorites}: the one item to pick up there. */
    static String wanted;

    /**
     * Hovers the first listed item not in {@code skip} and returns its id, or null. Press the favourite key (A) a few ticks
     * later: EMI takes the hovered item from the last frame it drew.
     */
    static String favorite(Minecraft mc, java.util.Collection<String> skip) {
        if (!(mc.screen instanceof GhostFilters filters))
            return null;

        var screen = mc.screen;

        for (int sy = 30; sy < screen.height - 30; sy += 9)
            for (int sx = filters.panelBounds()[0] + filters.panelBounds()[2] + 12; sx < screen.width - 8; sx += 9) {
                TagBusCheck.mouseTo(mc, sx, sy);
                var under = viewer().equals("emi") ? Emi.under(sx, sy) : Jei.under();

                if (under != null && !under.isEmpty()) {
                    String id = BuiltInRegistries.ITEM.getKey(under.getItem()).toString();

                    if (!skip.contains(id))
                        return id;
                }
            }

        return null;
    }

    static void reset() {
        favorites = false;
        phase = 0;
        from = null;
        item = null;
    }

    static boolean tick(Minecraft mc, double x, double y) {
        var screen = mc.screen;
        int edge;

        if (screen instanceof AbstractContainerScreen<?> container)
            edge = container.getGuiLeft() + container.getXSize();
        else if (screen instanceof GhostFilters filters)
            edge = filters.panelBounds()[0] + filters.panelBounds()[2];
        else
            return false;

        if (phase == 0) {
            // Right of the GUI, where both viewers keep their list; skip what the last drag took.
            int first = favorites ? 8 : edge + 12;
            int last = favorites ? ((GhostFilters) screen).panelBounds()[0] - 8 : screen.width - 8;

            for (int sy = 30; sy < screen.height - 30 && from == null; sy += 9)
                for (int sx = first; sx < last && from == null; sx += 9) {
                    TagBusCheck.mouseTo(mc, sx, sy);
                    var under = viewer().equals("emi") ? Emi.under(sx, sy) : favorites ? Jei.bookmark() : Jei.under();

                    if (under != null && !under.isEmpty()
                            && (!favorites || BuiltInRegistries.ITEM.getKey(under.getItem()).toString().equals(wanted))) {
                        from = new double[] {sx, sy};
                        item = BuiltInRegistries.ITEM.getKey(under.getItem()).toString();
                    }
                }

            // The list can take a while to appear: keep looking.
            if (from != null)
                phase = 1;
        } else if (phase == 1) {
            // Minecraft only turns moves into drags while its window counts as active.
            mc.setWindowActive(true);
            TagBusCheck.mouseTo(mc, from[0], from[1]);
            TagBusCheck.mouseButton(mc, GLFW.GLFW_PRESS);
            phase = 2;
        } else if (phase < 2 + MOVES) {
            double t = (phase - 1) / (double) MOVES;
            TagBusCheck.mouseMove(mc, from[0] + (x - from[0]) * t, from[1] + (y - from[1]) * t);
            phase++;
        } else {
            TagBusCheck.info("drag release: " + viewer() + " " + item + ", window active " + mc.isWindowActive()
                    + (viewer().equals("emi") ? ", draggedStack " + dev.emi.emi.screen.EmiScreenManager.draggedStack : ""));
            TagBusCheck.mouseButton(mc, GLFW.GLFW_RELEASE);
            return true;
        }

        return false;
    }

    private static final class Jei {
        static ItemStack bookmark() {
            var runtime = dev.watdafawx.foxstweaks.client.compat.TagBusJeiPlugin.runtime();
            return runtime == null ? null : runtime.getBookmarkOverlay().getIngredientUnderMouse()
                    .flatMap(t -> t.getItemStack()).orElse(null);
        }

        static ItemStack under() {
            var runtime = dev.watdafawx.foxstweaks.client.compat.TagBusJeiPlugin.runtime();
            return runtime == null ? null : runtime.getIngredientListOverlay()
                    .getIngredientUnderMouse(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);
        }
    }

    private static final class Emi {
        static ItemStack under(int x, int y) {
            var hovered = dev.emi.emi.screen.EmiScreenManager.getHoveredStack(x, y, false);

            if (hovered == null || hovered.isEmpty() || hovered.getStack().getEmiStacks().isEmpty())
                return null;

            return hovered.getStack().getEmiStacks().get(0).getItemStack();
        }
    }
}
