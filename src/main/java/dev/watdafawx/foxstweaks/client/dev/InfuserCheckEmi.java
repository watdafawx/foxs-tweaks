package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.check;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.log;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.screen;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.registry.EmiRecipeFiller;
import dev.emi.emi.api.stack.EmiStack;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** EMI half of {@link InfuserCheckApoth}: the real "+" path, EMI's internal {@code EmiRecipeFiller.performFill} (what its fill button calls). Only loaded with EMI. */
final class InfuserCheckEmi {
    private static final ResourceLocation RECIPE = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "infusion/budding_amethyst");

    private InfuserCheckEmi() {
    }

    static void fill(Minecraft mc, ResourceLocation id) {
        var recipe = EmiApi.getRecipeManager().getRecipe(id);
        check("EMI has the infusion recipe " + id, recipe != null, "missing");
        if (recipe == null)
            return;
        var infuser = EmiStack.of(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("enchantinginfuser", "enchanting_infuser")));
        var stations = EmiApi.getRecipeManager().getWorkstations(recipe.getCategory());
        check("EMI lists the Infuser as a workstation of " + recipe.getCategory().getId(), stations.stream().anyMatch(s -> s.getEmiStacks().stream().anyMatch(x -> x.isEqual(infuser))), stations.toString());
        var screen = screen(mc);
        var handler = EmiRecipeFiller.getFirstValidHandler(recipe, screen);
        check("EMI has a fill handler for the Infuser screen", handler != null, "none");
        boolean done = EmiRecipeFiller.performFill(recipe, screen, EmiCraftContext.Type.FILL_BUTTON, EmiCraftContext.Destination.NONE, 1);
        check("EMI '+' fill accepted", done, "refused");
        InfuserCheckApoth.remember(screen);
    }

    static void show(Minecraft mc) {
        var recipe = EmiApi.getRecipeManager().getRecipe(RECIPE);
        if (recipe != null)
            EmiApi.displayRecipe(recipe);
        log("EMI recipe screen opened");
    }
}
