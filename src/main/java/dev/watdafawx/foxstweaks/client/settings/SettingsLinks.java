package dev.watdafawx.foxstweaks.client.settings;

import dev.watdafawx.foxstweaks.client.AttributeDialClient;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.EntityMonitorScreen;
import dev.watdafawx.foxstweaks.client.MagnetHudScreen;
import dev.watdafawx.foxstweaks.client.PerfOverlayScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsHudScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsLookScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsScreen;
import dev.watdafawx.foxstweaks.client.perf.FpsProfiler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** The features' own screens, opened from their settings page. All of them need a world. */
final class SettingsLinks {
    private SettingsLinks() {
    }

    static void open(String link, Screen from) {
        var mc = Minecraft.getInstance();
        switch (link) {
            case "magnet_hud" -> mc.setScreen(new MagnetHudScreen(from));
            case "attribute_dial" -> AttributeDialClient.open(from);
            case "effects_look" -> mc.setScreen(new EffectsLookScreen(from));
            case "effects_hud" -> mc.setScreen(new EffectsHudScreen(from));
            case "effects" -> mc.setScreen(new EffectsScreen(from));
            case "perf_cards" -> mc.setScreen(new PerfOverlayScreen(from));
            case "workbench" -> DataWorkbenchScreen.open(ItemStack.EMPTY, from);
            case "tick_monitor" -> EntityMonitorScreen.open(from);
            case "fps_report" -> {
                // It opens over the game a moment later, or says in chat that there is nothing to report yet
                mc.setScreen(null);
                FpsProfiler.openReport();
            }
            default -> throw new IllegalArgumentException(link);
        }
    }
}
