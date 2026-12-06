package dev.watdafawx.foxstweaks.datawb.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import net.darkhax.botanypots.common.api.BotanyPotsPlugin;
import net.darkhax.botanypots.common.api.command.generator.crop.CropGenerator;
import net.darkhax.botanypots.common.api.data.recipes.BotanyPotRecipe;
import net.darkhax.botanypots.common.api.data.recipes.CacheableRecipe;
import net.darkhax.botanypots.common.api.data.recipes.crop.Crop;
import net.darkhax.botanypots.common.api.data.recipes.soil.Soil;
import net.darkhax.botanypots.common.impl.command.generator.MissingCropGenerator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;

/**
 * The Missing tab: items Botany Pots' own {@code /botanypots debug missing seeds} would list, i.e. items that are not a
 * crop or soil yet but one of Botany Pots' crop generators (its plugins', then its own fallback) can make a crop for.
 * Uses the generators themselves, so a fix writes exactly what {@code generate true} would have written.
 *
 * <p>Unlike that command, "is a crop" also asks crops that cannot be cached ({@code couldMatch}), the same test the
 * inspector uses, so an item a custom crop type already takes is not listed. Reached behind {@code isLoaded("botanypots")}.
 */
public final class BotanyPotsMissing {
    private static final Logger LOG = LogUtils.getLogger();
    private static final TagKey<Item> COMMON_SEEDS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "seeds"));
    private static final int MAX_ROWS = 3000;
    private static List<CropGenerator> generators;

    private BotanyPotsMissing() {
    }

    /** {@code {kind: "missing", rows: [{item, kind, block, soil, noDrops}], total}}; saplings are listed with kind "sapling". */
    public static JsonObject list(ServerLevel level) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", "missing");
        JsonArray rows = new JsonArray();
        Map<Item, CropGenerator> missing = scan(level);
        int total = 0;
        Set<Item> dataItems = componentCropItems(level);

        for (var e : missing.entrySet()) {
            total++;

            if (rows.size() >= MAX_ROWS)
                continue;

            Item item = e.getKey();
            ItemStack stack = item.getDefaultInstance();
            JsonObject row = new JsonObject();
            row.addProperty("item", BuiltInRegistries.ITEM.getKey(item).toString());
            row.addProperty("kind", kind(item, stack));
            String own = ownReason(item, dataItems);

            if (own != null)
                row.addProperty("own", own);

            try {
                JsonObject json = e.getValue().generateData(level, stack);

                if (json != null) {
                    String block = json.has("block") && json.get("block").isJsonPrimitive() ? json.get("block").getAsString() : "";
                    row.addProperty("block", block);
                    row.addProperty("type", json.has("type") ? json.get("type").getAsString() : "?");

                    if (json.has("soil") && json.get("soil").isJsonObject() && json.getAsJsonObject("soil").has("tag"))
                        row.addProperty("soil", json.getAsJsonObject("soil").get("tag").getAsString());

                    // A block-derived crop without its own drop list harvests the block's loot; nothing there = a useless crop.
                    if (!block.isEmpty() && !json.has("drops")) {
                        JsonArray drops = BotanyPotsWorkbench.previewDrops(level, block);

                        if (drops == null || drops.isEmpty() || drops.get(0).getAsJsonObject().has("error"))
                            row.addProperty("noDrops", true);
                    }
                }
            } catch (RuntimeException ex) {
                row.addProperty("error", String.valueOf(ex.getMessage()));
            }

            rows.add(row);
        }

        out.add("rows", rows);
        out.addProperty("total", total);
        return out;
    }

    /** Item paths (any namespace) whose crop another mod creates itself, not through a recipe keyed by the item. */
    private static final Set<String> OWN_HOOK_PATHS = Set.of("everything_crop");

    /**
     * Why a plain crop entry keyed by this item id would not work, or null when it would: {@code "data"} when a live crop
     * already takes the item only with per-stack data (a components ingredient), {@code "hook"} for an item whose crop
     * another mod creates itself ({@link #OWN_HOOK_PATHS}). Only certain rules: unknown means null.
     */
    public static String ownReason(Item item, Set<Item> dataItems) {
        if (isOwnHookPath(BuiltInRegistries.ITEM.getKey(item).getPath()))
            return "hook";

        return dataItems.contains(item) ? "data" : null;
    }

    public static boolean isOwnHookPath(String path) {
        return OWN_HOOK_PATHS.contains(path);
    }

    /** Items named inside a components ingredient of any live crop recipe (each crop re-encoded to JSON and walked). */
    public static Set<Item> componentCropItems(ServerLevel level) {
        Set<Item> out = new HashSet<>();
        RegistryOps<JsonElement> ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);

        for (RecipeHolder<Crop> h : level.getRecipeManager().getAllRecipesFor(Crop.TYPE.get())) {
            try {
                Recipe.CODEC.encodeStart(ops, h.value()).result().ifPresent(json -> collectComponentItems(json, out));
            } catch (RuntimeException ignored) {
                // A crop that cannot be re-encoded is not marked; it is listed as before.
            }
        }

        return out;
    }

    private static void collectComponentItems(JsonElement el, Set<Item> out) {
        if (el.isJsonArray()) {
            el.getAsJsonArray().forEach(e -> collectComponentItems(e, out));
            return;
        }

        if (!el.isJsonObject())
            return;

        JsonObject o = el.getAsJsonObject();

        if (o.has("components") && o.has("items"))
            collectIds(o.get("items"), out);

        o.entrySet().forEach(e -> collectComponentItems(e.getValue(), out));
    }

    private static void collectIds(JsonElement el, Set<Item> out) {
        if (el.isJsonArray())
            el.getAsJsonArray().forEach(e -> collectIds(e, out));
        else if (el.isJsonPrimitive()) {
            ResourceLocation id = ResourceLocation.tryParse(el.getAsString());

            if (id != null && BuiltInRegistries.ITEM.containsKey(id))
                out.add(BuiltInRegistries.ITEM.get(id));
        }
    }

    /** What the generator for this item would write, or null when no generator takes it. */
    public static JsonObject generate(ServerLevel level, ItemStack stack) {
        for (CropGenerator g : generators()) {
            try {
                if (g.canGenerateCrop(level, stack))
                    return g.generateData(level, stack);
            } catch (RuntimeException e) {
                LOG.warn("Data Workbench: Botany Pots generator {} failed for {}", g.getClass().getName(), stack, e);
            }
        }

        return null;
    }

    /** True when the item is neither a crop nor a soil yet, i.e. still missing. */
    public static boolean stillMissing(ServerLevel level, Item item) {
        ItemStack stack = item.getDefaultInstance();
        return !accepted(level, Crop.TYPE.get(), stack) && !accepted(level, Soil.TYPE.get(), stack);
    }

    /** Every missing item in registry order, with the generator that takes it; saplings included. */
    public static Map<Item, CropGenerator> scan(ServerLevel level) {
        List<RecipeHolder<Crop>> crops = level.getRecipeManager().getAllRecipesFor(Crop.TYPE.get());
        List<RecipeHolder<Soil>> soils = level.getRecipeManager().getAllRecipesFor(Soil.TYPE.get());
        List<CropGenerator> gens = generators();
        Map<Item, CropGenerator> out = new LinkedHashMap<>();

        for (Item item : BuiltInRegistries.ITEM) {
            if (isLeaves(item))
                continue;

            ItemStack stack = item.getDefaultInstance();
            CropGenerator gen = null;

            // Generators first: they are plain tag/instanceof checks and rule out almost every item.
            for (CropGenerator g : gens) {
                try {
                    if (g.canGenerateCrop(level, stack)) {
                        gen = g;
                        break;
                    }
                } catch (RuntimeException ignored) {
                    // A broken generator must not hide the others.
                }
            }

            if (gen == null || accepted(level, crops, stack) || accepted(level, soils, stack))
                continue;

            out.put(item, gen);
        }

        return out;
    }

    public static boolean isSapling(Item item) {
        return item.builtInRegistryHolder().is(ItemTags.SAPLINGS) || item instanceof BlockItem b && b.getBlock() instanceof SaplingBlock;
    }

    private static String kind(Item item, ItemStack stack) {
        if (isSapling(item))
            return "sapling";

        if (stack.is(COMMON_SEEDS) || item instanceof BlockItem b && (b.getBlock() instanceof CropBlock || b.getBlock() instanceof StemBlock))
            return "seed";

        if (stack.is(ItemTags.FLOWERS))
            return "flower";

        return "plant";
    }

    private static boolean isLeaves(Item item) {
        if (!(item instanceof BlockItem b))
            return false;

        Block block = b.getBlock();
        return block instanceof LeavesBlock || block.defaultBlockState().is(BlockTags.LEAVES);
    }

    private static <T extends BotanyPotRecipe> boolean accepted(ServerLevel level, RecipeType<T> type, ItemStack stack) {
        return accepted(level, level.getRecipeManager().getAllRecipesFor(type), stack);
    }

    private static <T extends BotanyPotRecipe> boolean accepted(ServerLevel level, List<RecipeHolder<T>> recipes, ItemStack stack) {
        for (RecipeHolder<T> h : recipes) {
            try {
                if (h.value() instanceof CacheableRecipe c && c.canBeCached() ? c.isCacheKey(stack) : h.value().couldMatch(stack, null, level))
                    return true;
            } catch (RuntimeException ignored) {
                // Same as the pot: a recipe that throws matches nothing.
            }
        }

        return false;
    }

    /**
     * Botany Pots' plugins' generators, then its own fallback: the order its missing command uses. {@code PLUGINS} is a
     * Bookshelf {@code CachedSupplier}, which is not on our compile classpath, so it is read by reflection.
     */
    @SuppressWarnings("unchecked")
    private static synchronized List<CropGenerator> generators() {
        if (generators != null)
            return generators;

        List<CropGenerator> out = new ArrayList<>();

        try {
            Field f = BotanyPotsPlugin.class.getField("PLUGINS");
            Object supplier = f.get(null);
            Method get = supplier.getClass().getMethod("get");
            get.setAccessible(true);

            for (Object plugin : (List<Object>) get.invoke(supplier))
                ((BotanyPotsPlugin) plugin).registerCropGenerators((id, gen) -> out.add(gen));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("Data Workbench: could not read Botany Pots' crop generators, using its fallback only", e);
        }

        out.removeIf(g -> g instanceof MissingCropGenerator);
        out.add(new MissingCropGenerator());
        generators = List.copyOf(out);
        return generators;
    }
}
