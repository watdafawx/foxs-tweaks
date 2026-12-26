package dev.watdafawx.foxstweaks.client.compat;

import dev.watdafawx.foxstweaks.client.effects.EffectsClient;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;
import net.mehvahdjukaar.jeed.api.IEffectScreenExtension;
import net.mehvahdjukaar.jeed.api.JeedAPI;
import net.mehvahdjukaar.jeed.common.ScreenExtensionsHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.fml.ModList;

/**
 * Just Enough Effect Descriptions: tells it which of our icons the mouse is on, for the recipe key, and opens its page. Its own
 * tooltip and click are left out while our panel is up, since both would double ours. Only loaded with Jeed.
 */
public final class EffectsJeed {
    private EffectsJeed() {
    }

    /** After Jeed registered its own extensions, before JEI and EMI read them (when a world is joined). */
    public static void init() {
        wrap(EffectRenderingInventoryScreen.class);
        wrap(CreativeModeInventoryScreen.class);
        wrap(InventoryScreen.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void wrap(Class screenClass) {
        var before = (IEffectScreenExtension<AbstractContainerScreen<?>>) ScreenExtensionsHandler.EXTENSIONS.get(screenClass);

        JeedAPI.registerScreenExtension((Class<AbstractContainerScreen<?>>) screenClass, new IEffectScreenExtension<AbstractContainerScreen<?>>() {
            @Override
            public MobEffectInstance getEffectAtPosition(AbstractContainerScreen<?> screen, double x, double y, CallReason reason) {
                if (EffectsClient.on())
                    return reason == CallReason.RECIPE_KEY && EffectsPanel.shown(screen) ? EffectsPanel.hovered() : null;

                return before == null ? null : before.getEffectAtPosition(screen, x, y, reason);
            }
        });
    }

    public static void open(MobEffectInstance effect, double x, double y, int button) {
        var before = Minecraft.getInstance().screen;
        JeedAPI.invokeEffectClicked(effect, x, y, button);

        // With EMI, Jeed 2.3.6 only looks for effects given by other effects, and so opens nothing for most of them.
        if (Minecraft.getInstance().screen == before && ModList.get().isLoaded("emi"))
            EffectsJeedEmi.open(effect);
    }
}
