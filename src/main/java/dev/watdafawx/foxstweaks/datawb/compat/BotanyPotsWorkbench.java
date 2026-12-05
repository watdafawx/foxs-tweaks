package dev.watdafawx.foxstweaks.datawb.compat;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.datawb.DataWorkbench;
import net.darkhax.botanypots.common.api.data.recipes.BotanyPotRecipe;
import net.darkhax.botanypots.common.api.data.recipes.CacheableRecipe;
import net.darkhax.botanypots.common.api.data.recipes.crop.Crop;
import net.darkhax.botanypots.common.api.data.recipes.soil.Soil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.BaseCoralPlantTypeBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * The only class of the Data Workbench that imports Botany Pots. Reached behind {@code isLoaded("botanypots")}.
 * Against Botany Pots 21.1.x: crops are recipes of type {@code botanypots:crop}; {@code botanypots:block_derived_crop}
 * takes display, drops (the block's loot at max age) and seed from a block, so a crop file can be as small as
 * {@code {"type": "botanypots:block_derived_crop", "block": "ns:id"}}.
 */
public final class BotanyPotsWorkbench {
    private static final int DROP_ROLLS = 20;

    private BotanyPotsWorkbench() {
    }

    /** Our own recipe id for a new crop for this item, so it never collides with a mod's file. */
    public static ResourceLocation newCropId(ItemStack stack) {
        ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "workbench/crop/" + item.getNamespace() + "/" + item.getPath());
    }

    public static JsonObject inspect(ServerLevel level, ItemStack stack) {
        JsonObject out = new JsonObject();
        RegistryOps<JsonElement> ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);

        JsonArray crops = new JsonArray();

        for (RecipeHolder<Crop> holder : sorted(level.getRecipeManager().getAllRecipesFor(Crop.TYPE.get()))) {
            if (!matches(holder.value(), stack, level))
                continue;

            JsonObject c = new JsonObject();
            c.addProperty("id", holder.id().toString());
            c.addProperty("type", String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())));
            Recipe.CODEC.encodeStart(ops, holder.value()).result().ifPresent(json -> c.add("json", json));
            c.add("files", DataWorkbench.filesFor(level.getServer(), holder.id()));
            crops.add(c);
        }

        out.add("crops", crops);

        JsonArray soils = new JsonArray();

        for (RecipeHolder<Soil> holder : sorted(level.getRecipeManager().getAllRecipesFor(Soil.TYPE.get())))
            if (matches(holder.value(), stack, level))
                soils.add(holder.id().toString());

        out.add("soils", soils);

        ResourceLocation newId = newCropId(stack);
        out.addProperty("newId", newId.toString());
        out.add("newFiles", DataWorkbench.filesFor(level.getServer(), newId));

        JsonArray soilTags = new JsonArray();
        BuiltInRegistries.ITEM.getTagNames()
                .map(t -> t.location())
                .filter(l -> l.getNamespace().equals("botanypots") && l.getPath().startsWith("soil/"))
                .map(ResourceLocation::toString)
                .sorted()
                .forEach(soilTags::add);
        out.add("soilTags", soilTags);

        // Botany Pots' own generators first (what /botanypots debug missing seeds true true writes), else our guess.
        JsonObject generated = null;

        try {
            generated = BotanyPotsMissing.generate(level, stack);
        } catch (RuntimeException | LinkageError e) {
            // Fall back to the guess below.
        }

        if (generated != null)
            out.add("suggestion", generated);

        if (stack.getItem() instanceof BlockItem blockItem) {
            if (generated == null)
                out.add("suggestion", suggest(blockItem.getBlock(), stack.getItem()));
            out.add("drops", previewDrops(level, blockItem.getBlock(), level.getSharedSpawnPos()));
        }

        return out;
    }

    /** Same match the pot's cache uses: the cache key test when the crop is cacheable, else couldMatch. */
    private static boolean matches(BotanyPotRecipe recipe, ItemStack stack, ServerLevel level) {
        try {
            if (recipe instanceof CacheableRecipe cacheable && cacheable.canBeCached())
                return cacheable.isCacheKey(stack);

            return recipe.couldMatch(stack, null, level);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static <T extends Recipe<?>> List<RecipeHolder<T>> sorted(List<RecipeHolder<T>> list) {
        return list.stream().sorted(Comparator.comparing(h -> h.id().toString())).toList();
    }

    /** What Botany Pots' own "missing seeds" generator would write for this block (soil guessed from the block). */
    public static JsonObject suggest(Block block, Item seed) {
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(block);
        String path = blockId.getPath();
        JsonObject out = new JsonObject();
        out.addProperty("type", "botanypots:block_derived_crop");
        out.addProperty("block", blockId.toString());

        String soil = null;

        if (block instanceof BaseCoralPlantTypeBlock || block instanceof WaterlilyBlock || path.contains("lily_pad") || path.contains("lilypad") || path.contains("coral"))
            soil = "botanypots:soil/water";
        else if (block instanceof MushroomBlock || path.contains("mushroom"))
            soil = "botanypots:soil/mushroom";
        else if (block instanceof CactusBlock || path.contains("cactus"))
            soil = "botanypots:soil/sand";
        else if (path.contains("sculk"))
            soil = "botanypots:soil/sculk";

        if (soil != null) {
            JsonObject tag = new JsonObject();
            tag.addProperty("tag", soil);
            out.add("soil", tag);
        }

        JsonObject input = new JsonObject();
        input.addProperty("item", BuiltInRegistries.ITEM.getKey(seed).toString());
        out.add("input", input);
        return out;
    }

    /** Null when the JSON decodes to a Botany Pots crop, else the reason it doesn't. */
    public static String validate(ServerLevel level, JsonObject json, ItemStack stack) {
        RegistryOps<JsonElement> ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        DataResult<Recipe<?>> result = Recipe.CODEC.parse(ops, json);

        if (result.error().isPresent())
            return result.error().get().message();

        Recipe<?> recipe = result.getOrThrow();

        if (!(recipe instanceof Crop crop))
            return "Not a Botany Pots crop (type " + json.get("type") + ")";

        if (!stack.isEmpty() && !matches(crop, stack, level))
            return "The crop's input does not accept " + BuiltInRegistries.ITEM.getKey(stack.getItem());

        return null;
    }

    /** Drops of the block at harvest age, averaged over a few rolls with no tool. */
    public static JsonArray previewDrops(ServerLevel level, String blockId) {
        ResourceLocation id = ResourceLocation.tryParse(blockId);

        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id))
            return null;

        return previewDrops(level, BuiltInRegistries.BLOCK.get(id), level.getSharedSpawnPos());
    }

    private static JsonArray previewDrops(ServerLevel level, Block block, BlockPos pos) {
        JsonArray out = new JsonArray();
        Map<Item, Integer> totals = new LinkedHashMap<>();

        try {
            BlockState state = harvestState(block);

            for (int i = 0; i < DROP_ROLLS; i++)
                for (ItemStack drop : Block.getDrops(state, level, pos, null))
                    totals.merge(drop.getItem(), drop.getCount(), Integer::sum);
        } catch (RuntimeException e) {
            JsonObject err = new JsonObject();
            err.addProperty("error", String.valueOf(e.getMessage()));
            out.add(err);
            return out;
        }

        totals.forEach((item, count) -> {
            JsonObject d = new JsonObject();
            d.addProperty("item", BuiltInRegistries.ITEM.getKey(item).toString());
            d.addProperty("avg", count / (double) DROP_ROLLS);
            out.add(d);
        });
        return out;
    }

    /** Mirrors BlockDerivedCrop: max age, berries on. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState harvestState(Block block) {
        BlockState state;

        if (block instanceof CropBlock crop)
            state = crop.getStateForAge(crop.getMaxAge());
        else {
            state = block.defaultBlockState();
            Property<?> age = block.getStateDefinition().getProperty("age");

            if (age instanceof IntegerProperty ints)
                state = state.setValue(ints, ints.getPossibleValues().stream().max(Integer::compare).orElse(0));
        }

        if (block.getStateDefinition().getProperty("berries") instanceof BooleanProperty berries)
            state = state.setValue(berries, true);

        return state;
    }
}
