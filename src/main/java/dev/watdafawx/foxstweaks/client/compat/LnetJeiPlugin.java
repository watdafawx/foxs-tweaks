package dev.watdafawx.foxstweaks.client.compat;

import java.util.Collection;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.lnet.LnetClient;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Keeps JEI's item and bookmark panels out of what we draw beside Logistics Networks' screens. */
@JeiPlugin
public final class LnetJeiPlugin implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "logistics_networks");
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // LnetClient names Logistics Networks types.
        if (!ModList.get().isLoaded("logisticsnetworks"))
            return;

        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                List<Rect2i> areas = LnetClient.covered(Minecraft.getInstance().screen);
                return areas;
            }
        });
    }
}
