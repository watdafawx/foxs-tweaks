package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.compat.EffectsJeiPlugin;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;

/** {@link EffectsCheck}'s look into JEI; only loaded with it. */
final class EffectsCheckJei {
    interface Check {
        void that(String name, boolean ok, String detail);
    }

    private EffectsCheckJei() {
    }

    static void exclusions(boolean on, Check check) {
        var screen = (EffectRenderingInventoryScreen<?>) Minecraft.getInstance().screen;
        var areas = EffectsJeiPlugin.runtime.getScreenHelper().getGuiExclusionAreas(screen).toList();
        var text = areas.stream().map(EffectsCheck::rect).toList().toString();

        if (on) {
            var panel = EffectsPanel.area(screen);
            check.that("JEI keeps clear of the panel", areas.stream().anyMatch(a -> EffectsCheck.same(a, panel)), text);
            check.that("JEI keeps no room for the vanilla list", areas.size() == 1, text);
            check.that("JEI's item list is up beside the panel", EffectsJeiPlugin.runtime.getIngredientListOverlay().isListDisplayed(), "");
        }
        else
            check.that("off: JEI keeps clear of the vanilla list", areas.stream().anyMatch(a -> a.getX() == screen.getGuiLeft() + screen.getXSize() + 2), text);
    }
}
