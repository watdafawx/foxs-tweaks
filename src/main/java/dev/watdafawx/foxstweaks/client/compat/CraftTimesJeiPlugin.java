package dev.watdafawx.foxstweaks.client.compat;

import java.util.Collection;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesBar;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Keeps JEI's lists out of the line under AE2's crafting screens. */
@JeiPlugin
public final class CraftTimesJeiPlugin implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "crafting_times");
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // It names AE2 types.
        if (!ModList.get().isLoaded("ae2"))
            return;

        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                var area = CraftTimesBar.area(Minecraft.getInstance().screen);
                return area == null ? List.of() : List.of(area);
            }
        });
    }
}
