package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.check;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.log;
import static dev.watdafawx.foxstweaks.client.dev.InfuserCheck.screen;

import java.util.List;

import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import dev.watdafawx.foxstweaks.client.compat.InfuserJeiPlugin;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** JEI half of {@link InfuserCheckApoth}: catalyst lookup and the transfer handler JEI's "+" calls. Only loaded with JEI. */
final class InfuserCheckJei {
    private static final RecipeType<InfusionRecipe> INFUSION = RecipeType.create("apothic_enchanting", "enchanting", InfusionRecipe.class);

    private InfuserCheckJei() {
    }

    @SuppressWarnings("unchecked")
    static void fill(Minecraft mc, ResourceLocation id) {
        var runtime = InfuserJeiPlugin.runtime;
        check("JEI runtime available", runtime != null, "null");
        if (runtime == null)
            return;
        var rm = runtime.getRecipeManager();
        List<ItemStack> catalysts = rm.createRecipeCatalystLookup(INFUSION).get().map(s -> s.getItemStack().orElse(ItemStack.EMPTY)).toList();
        check("JEI lists the Infuser as a catalyst of Apothic's infusion category",
                catalysts.stream().anyMatch(s -> s.getItem().builtInRegistryHolder().key().location().getNamespace().equals("enchantinginfuser")), catalysts.toString());
        var holder = mc.level.getRecipeManager().byKey(id).orElse(null);
        check("recipe " + id + " exists", holder != null && holder.value() instanceof InfusionRecipe, String.valueOf(holder));
        if (holder == null || !(holder.value() instanceof InfusionRecipe recipe))
            return;
        var screen = screen(mc);
        var category = rm.getRecipeCategory(INFUSION);
        var handler = runtime.getRecipeTransferManager().getRecipeTransferHandler(screen.getMenu(), category).orElse(null);
        check("JEI has our transfer handler for the Infuser menu", handler != null, "none");
        if (handler == null)
            return;
        var h = (IRecipeTransferHandler<AbstractContainerMenu, InfusionRecipe>) handler;
        var slots = rm.createRecipeLayoutDrawable(category, recipe, runtime.getJeiHelpers().getFocusFactory().getEmptyFocusGroup())
                .map(l -> l.getRecipeSlotsView()).orElse(null);
        var error = h.transferRecipe(screen.getMenu(), recipe, slots, mc.player, false, false);
        check("JEI transfer check passes (no error)", error == null, String.valueOf(error));
        error = h.transferRecipe(screen.getMenu(), recipe, slots, mc.player, false, true);
        check("JEI '+' transfer done", error == null, String.valueOf(error));
        InfuserCheckApoth.remember(screen);
    }

    static void show(Minecraft mc) {
        var runtime = InfuserJeiPlugin.runtime;
        if (runtime != null)
            runtime.getRecipesGui().showTypes(List.of(INFUSION));
        log("JEI recipe screen opened");
    }
}
