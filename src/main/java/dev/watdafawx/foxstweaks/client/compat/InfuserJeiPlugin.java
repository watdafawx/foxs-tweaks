package dev.watdafawx.foxstweaks.client.compat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/**
 * JEI side of the Enchanting Infuser x Apothic Enchanting integration: both infusers become catalysts of Apothic's
 * "Infusion Enchanting" category, and "+" in that category fills the open Infuser. JEI finds this class by its
 * annotation, so it never loads without JEI; everything naming Apothic or Infuser lives in {@link InfuserJeiApoth},
 * reached only when both are loaded.
 */
@JeiPlugin
public final class InfuserJeiPlugin implements IModPlugin {
    /** Set when JEI is ready; read by the dev check ({@code client/dev/InfuserCheckJei}). */
    public static IJeiRuntime runtime;

    private static boolean active() {
        return ModList.get().isLoaded("enchantinginfuser") && ModList.get().isLoaded("apothic_enchanting");
    }

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "infuser_apothic");
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        if (active())
            InfuserJeiApoth.catalysts(registration);
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        if (active())
            InfuserJeiApoth.transfers(registration);
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        if (active())
            InfuserJeiApoth.guiHandlers(registration);
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }
}
