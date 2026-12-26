package dev.watdafawx.foxstweaks.client.compat;

import java.util.Collection;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.effects.EffectsClient;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IJeiFeatures;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;

/** Makes JEI's lists wrap around our effects panel instead of around the vanilla effect list that is no longer there. */
@JeiPlugin
public final class EffectsJeiPlugin implements IModPlugin {
    /** Set while JEI runs; read by client/dev/EffectsCheck. */
    public static IJeiRuntime runtime;

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "effects");
    }

    @Override
    public void configureJei(IJeiFeatures features) {
        features.disableInventoryEffectRendererGuiHandler();
    }

    /** JEI versions without {@code configureJei} hand the features out here. */
    @Override
    public void registerAdvanced(IAdvancedRegistration registration) {
        registration.getJeiFeatures().disableInventoryEffectRendererGuiHandler();
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                var screen = Minecraft.getInstance().screen;

                // JEI's own handler is off for the whole session, so with our panel switched off this stands in for it.
                if (!EffectsClient.on())
                    return screen instanceof EffectRenderingInventoryScreen<?> inventory ? vanilla(inventory) : List.of();

                var area = EffectsPanel.area(screen);
                return area == null ? List.of() : List.of(area);
            }
        });
    }

    private static List<Rect2i> vanilla(EffectRenderingInventoryScreen<?> screen) {
        var player = Minecraft.getInstance().player;
        int count = player == null ? 0 : player.getActiveEffects().size();

        if (count == 0 || !screen.canSeeEffects())
            return List.of();

        int x = screen.getGuiLeft() + screen.getXSize() + 2, step = count > 5 ? 132 / (count - 1) : 33;
        return List.of(new Rect2i(x, screen.getGuiTop(), screen.width - x >= 120 ? 120 : 32, step * (count - 1) + 32));
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jei) {
        runtime = jei;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }
}
