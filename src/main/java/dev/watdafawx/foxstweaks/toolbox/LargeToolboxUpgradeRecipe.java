package dev.watdafawx.foxstweaks.toolbox;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * The Large Toolbox's shaped recipe, which carries the contents of the Create toolbox in the grid into the result.
 *
 * <p>Create's toolbox keeps its items on the stack as the {@code create:toolbox_inventory} component, whose value is
 * an {@link IItemHandler} (8 compartments of 4 stacks, laid out exactly like ours), so this reads it through that interface
 * and through the component's own codec for the filters, with no Create import. Compartment {@code i} of the old box becomes
 * compartment {@code i} of the new one; the other eight start empty. Hotbar links are not carried (they point at a block
 * position, which a crafted item does not have). The result takes the old box's colour.
 */
public class LargeToolboxUpgradeRecipe extends ShapedRecipe {
    private static final ResourceLocation CREATE_INVENTORY = ResourceLocation.parse("create:toolbox_inventory");

    public static final MapCodec<LargeToolboxUpgradeRecipe> CODEC = ShapedRecipe.Serializer.CODEC.xmap(
            LargeToolboxUpgradeRecipe::new, recipe -> recipe);
    public static final StreamCodec<RegistryFriendlyByteBuf, LargeToolboxUpgradeRecipe> STREAM_CODEC =
            ShapedRecipe.Serializer.STREAM_CODEC.map(LargeToolboxUpgradeRecipe::new, recipe -> recipe);
    public static final RecipeSerializer<LargeToolboxUpgradeRecipe> SERIALIZER = new RecipeSerializer<>() {
        @Override
        public @NotNull MapCodec<LargeToolboxUpgradeRecipe> codec() {
            return CODEC;
        }

        @Override
        public @NotNull StreamCodec<RegistryFriendlyByteBuf, LargeToolboxUpgradeRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    };

    private LargeToolboxUpgradeRecipe(ShapedRecipe base) {
        super(base.getGroup(), base.category(), base.pattern, base.getResultItem(RegistryAccess.EMPTY), base.showNotification());
    }

    @Override
    public @NotNull RecipeSerializer<?> getSerializer() {
        return LargeToolbox.UPGRADE_SERIALIZER.get();
    }

    @Override
    public @NotNull ItemStack assemble(@NotNull CraftingInput input, @NotNull HolderLookup.Provider registries) {
        ItemStack result = super.assemble(input, registries);
        for (int i = 0; i < input.size(); i++) {
            ItemStack old = input.getItem(i);
            var contents = contentsOf(old, registries);
            if (contents == null)
                continue;
            // The box keeps the old one's colour (create:<colour>_toolbox).
            String path = BuiltInRegistries.ITEM.getKey(old.getItem()).getPath();
            DyeColor color = path.endsWith("_toolbox") ? DyeColor.byName(path.substring(0, path.length() - "_toolbox".length()), null) : null;
            if (color != null)
                result = new ItemStack(LargeToolbox.item(color));
            result.set(LargeToolbox.CONTENTS.get(), contents);
            var name = old.get(DataComponents.CUSTOM_NAME);
            if (name != null)
                result.set(DataComponents.CUSTOM_NAME, name);
            break;
        }
        return result;
    }

    /** What the Create toolbox {@code stack} holds, as ours, or null when it is not one (or holds nothing readable). */
    @SuppressWarnings("unchecked")
    static LargeToolboxContents contentsOf(ItemStack stack, HolderLookup.Provider registries) {
        DataComponentType<Object> type = (DataComponentType<Object>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(CREATE_INVENTORY);
        if (type == null || stack.isEmpty())
            return null;
        Object value = stack.get(type);
        if (!(value instanceof IItemHandler handler))
            return null;

        var inventory = new LargeToolboxInventory(null);
        int slots = Math.min(handler.getSlots(), inventory.getSlots());
        for (int i = 0; i < slots; i++)
            inventory.setStackInSlot(i, handler.getStackInSlot(i).copy());

        // Filters of compartments that hold nothing now (the box remembers what a compartment was for) live only in the codec.
        Codec<Object> codec = type.codec();
        if (codec != null) {
            var ops = registries.createSerializationContext(NbtOps.INSTANCE);
            Tag tag = codec.encodeStart(ops, value).result().orElse(null);
            if (tag instanceof CompoundTag compound && compound.get("filters") instanceof ListTag list) {
                List<ItemStack> filters = new ArrayList<>();
                for (Tag entry : list)
                    filters.add(ItemStack.OPTIONAL_CODEC.parse(ops, entry).result().orElse(ItemStack.EMPTY));
                var merged = new ArrayList<>(inventory.filters());
                for (int i = 0; i < filters.size() && i < merged.size(); i++)
                    if (merged.get(i).isEmpty())
                        merged.set(i, filters.get(i));
                inventory.setFilters(merged);
            }
        }
        return LargeToolboxContents.of(inventory);
    }
}
