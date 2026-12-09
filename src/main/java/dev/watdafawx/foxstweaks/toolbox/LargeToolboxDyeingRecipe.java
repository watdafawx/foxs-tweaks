package dev.watdafawx.foxstweaks.toolbox;

import org.jetbrains.annotations.NotNull;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * A Large Toolbox plus one dye gives the same box in that colour, contents, filters and name kept
 * (Create's toolboxes are recoloured the same way).
 */
public class LargeToolboxDyeingRecipe extends CustomRecipe {
    public static final RecipeSerializer<LargeToolboxDyeingRecipe> SERIALIZER = new SimpleCraftingRecipeSerializer<>(LargeToolboxDyeingRecipe::new);

    public LargeToolboxDyeingRecipe(CraftingBookCategory category) {
        super(category);
    }

    private static LargeToolboxBlock boxOf(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof LargeToolboxBlock block ? block : null;
    }

    @Override
    public boolean matches(@NotNull CraftingInput input, @NotNull Level level) {
        return result(input) != null;
    }

    /** The dyed copy, or null unless the grid holds exactly one box and one dye of another colour. */
    private static ItemStack result(CraftingInput input) {
        ItemStack box = ItemStack.EMPTY;
        DyeColor dye = null;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty())
                continue;
            if (boxOf(stack) != null && box.isEmpty())
                box = stack;
            else if (stack.getItem() instanceof DyeItem item && dye == null)
                dye = item.getDyeColor();
            else
                return null;
        }
        if (box.isEmpty() || dye == null || boxOf(box).color() == dye)
            return null;
        return box.transmuteCopy(LargeToolbox.item(dye), 1);
    }

    @Override
    public @NotNull ItemStack assemble(@NotNull CraftingInput input, @NotNull HolderLookup.Provider registries) {
        ItemStack result = result(input);
        return result == null ? ItemStack.EMPTY : result;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public @NotNull RecipeSerializer<?> getSerializer() {
        return LargeToolbox.DYEING_SERIALIZER.get();
    }
}
