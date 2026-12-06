package dev.watdafawx.foxstweaks.client.compat;

import java.util.List;
import java.util.Optional;

import com.mojang.logging.LogUtils;

import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import dev.watdafawx.foxstweaks.client.infuser.InfuserClient;
import dev.watdafawx.foxstweaks.client.infuser.InfuserFill;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** See {@link InfuserJeiPlugin}. Loaded only with JEI, Apothic Enchanting and the Infuser present. */
final class InfuserJeiApoth {
    /** Apothic's own JEI category ({@code InfusionRecipeCategory.TYPE}); equal by uid and class. */
    static final RecipeType<InfusionRecipe> INFUSION = RecipeType.create("apothic_enchanting", "enchanting", InfusionRecipe.class);
    static final String[] BLOCKS = {"enchanting_infuser", "advanced_enchanting_infuser"};

    private InfuserJeiApoth() {
    }

    static void catalysts(IRecipeCatalystRegistration registration) {
        for (var block : BLOCKS) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("enchantinginfuser", block));
            if (item != net.minecraft.world.item.Items.AIR)
                registration.addRecipeCatalyst(new ItemStack(item), INFUSION);
        }
    }

    @SuppressWarnings("unchecked")
    static void transfers(IRecipeTransferRegistration registration) {
        Class<? extends AbstractContainerMenu> menuClass;
        try {
            menuClass = (Class<? extends AbstractContainerMenu>) Class.forName("fuzs.enchantinginfuser.world.inventory.InfuserMenu");
        } catch (ClassNotFoundException e) {
            LogUtils.getLogger().warn("Fox's Tweaks: Enchanting Infuser menu class not found, no JEI transfer for it");
            return;
        }
        // One handler for both infusers: JEI keys handlers by (menu class, recipe type), and both infusers share
        // InfuserMenu, so a second registration would replace the first. No menu type, so it matches either.
        registration.addRecipeTransferHandler(new Handler(menuClass, registration.getTransferHelper()), INFUSION);
    }

    @SuppressWarnings("unchecked")
    static void guiHandlers(IGuiHandlerRegistration registration) {
        Class<? extends AbstractContainerScreen<?>> screenClass;
        try {
            screenClass = (Class<? extends AbstractContainerScreen<?>>) Class.forName("fuzs.enchantinginfuser.client.gui.screens.inventory.InfuserScreen");
        } catch (ClassNotFoundException e) {
            return;
        }
        registerGuiHandler(registration, screenClass);
    }

    private static <T extends AbstractContainerScreen<?>> void registerGuiHandler(IGuiHandlerRegistration registration, Class<T> screenClass) {
        registration.addGuiContainerHandler(screenClass, new IGuiContainerHandler<T>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(T screen) {
                var area = InfuserClient.extraArea(screen);
                return area == null ? List.of() : List.of(area);
            }
        });
    }

    private record Handler(Class<? extends AbstractContainerMenu> menuClass, IRecipeTransferHandlerHelper helper)
            implements IRecipeTransferHandler<AbstractContainerMenu, InfusionRecipe> {
        @Override
        public Class<? extends AbstractContainerMenu> getContainerClass() {
            return menuClass;
        }

        @Override
        public Optional<MenuType<AbstractContainerMenu>> getMenuType() {
            return Optional.empty();
        }

        @Override
        public RecipeType<InfusionRecipe> getRecipeType() {
            return INFUSION;
        }

        @Override
        public @Nullable IRecipeTransferError transferRecipe(AbstractContainerMenu menu, InfusionRecipe recipe, IRecipeSlotsView slots,
                                                             Player player, boolean maxTransfer, boolean doTransfer) {
            var problem = InfuserFill.check(menu, recipe);
            if (problem != null)
                return helper.createUserErrorWithTooltip(problem);
            if (doTransfer)
                InfuserFill.fill(menu, recipe);
            return null;
        }
    }
}
