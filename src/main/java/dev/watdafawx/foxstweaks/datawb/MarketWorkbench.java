package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.SaplingBlock;
import net.neoforged.fml.ModList;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * The Market tab: puts items into Farming for Blockheads' Market. A market entry is a plain recipe of type
 * {@code farmingforblockheads:market}, so nothing here imports an FFB class: recipes are read and written as JSON
 * (encoded with {@link Recipe#CODEC}) and the type is matched by its id. Gated by {@code isLoaded("farmingforblockheads")}.
 *
 * <p>Every recipe we write names the preset {@link #PRESET}, a preset file we write next to it. FFB treats a recipe
 * whose preset is unknown <em>or disabled by default</em> as switched off (its own seed_crops, flowers and mushrooms
 * presets are), so borrowing one of those would add an entry that never shows up.
 */
public final class MarketWorkbench {
    private static final Logger LOG = LogUtils.getLogger();
    public static final String MOD = "farmingforblockheads";
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(MOD, "market");
    private static final ResourceLocation CROP_TYPE = ResourceLocation.fromNamespaceAndPath("botanypots", "crop");
    public static final ResourceLocation PRESET = ResourceLocation.fromNamespaceAndPath("foxstweaks", "workbench");
    /** Recipe id path prefix of the files we write ({@code foxstweaks:workbench/market/<ns>/<path>}). */
    private static final String OWN_PREFIX = "workbench/market/";
    public static final int MAX_ROWS = 3000;
    public static final int MAX_COUNT = 64;
    private static final String CATEGORY_NS = MOD + ":";
    private static final List<String> CATEGORIES = List.of(CATEGORY_NS + "seeds", CATEGORY_NS + "saplings", CATEGORY_NS + "flowers", CATEGORY_NS + "other");
    private static final String CONDITIONS = "neoforge:conditions";

    private MarketWorkbench() {
    }

    public static boolean available() {
        return ModList.get().isLoaded(MOD);
    }

    /** What the market already sells for one item: its recipe, category and price. */
    private record Sold(ResourceLocation recipe, String category, String payment, int count) {
    }

    /** One scan of the live recipes; replaced when the recipe manager is (every reload). */
    private record Scan(Map<Item, Sold> sold, Map<Item, String> candidates, Set<String> categories) {
    }

    private static Object scanFor;
    private static Scan scanned;
    /** Items written since the last reload that the live manager does not know yet (reload "Auto: off"). */
    private static Object pendingFor;
    private static final Map<Item, ResourceLocation> PENDING = new LinkedHashMap<>();

    private static synchronized Scan scan(MinecraftServer server) {
        Object manager = server.getRecipeManager();

        if (pendingFor != manager) {
            PENDING.clear();
            pendingFor = manager;
        }

        if (scanFor == manager && scanned != null)
            return scanned;

        RegistryOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        Map<Item, Sold> sold = new LinkedHashMap<>();
        Set<String> categories = new LinkedHashSet<>(CATEGORIES);
        List<JsonObject> crops = new ArrayList<>();
        boolean botany = ModList.get().isLoaded("botanypots");

        for (RecipeHolder<?> h : server.getRecipeManager().getRecipes()) {
            try {
                ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType());

                if (TYPE.equals(type)) {
                    JsonObject json = encode(ops, h);

                    if (json == null)
                        continue;

                    Item item = resultItem(json);

                    if (item == null)
                        continue;

                    String category = str(json, "category");

                    if (!category.isEmpty())
                        categories.add(category);

                    JsonObject pay = json.has("payment") && json.get("payment").isJsonObject() ? json.getAsJsonObject("payment") : new JsonObject();
                    Price asked = pay.has("ingredient") ? null : defaultPrice(h.value());
                    sold.putIfAbsent(item, new Sold(h.id(), category, asked == null ? paymentName(pay) : asked.item(),
                            asked != null ? asked.count() : pay.has("count") ? pay.get("count").getAsInt() : 1));
                }
                else if (botany && CROP_TYPE.equals(type)) {
                    JsonObject json = encode(ops, h);

                    if (json != null)
                        crops.add(json);
                }
            } catch (RuntimeException e) {
                // One odd recipe must not hide the rest.
                LOG.debug("Data Workbench: market scan skipped {}", h.id(), e);
            }
        }

        Map<Item, String> candidates = new LinkedHashMap<>();

        for (JsonObject crop : crops) {
            try {
                if (!crop.has("input"))
                    continue;

                Ingredient ing = Ingredient.CODEC.parse(ops, crop.get("input")).result().orElse(null);

                if (ing == null)
                    continue;

                for (var stack : ing.getItems())
                    candidates.putIfAbsent(stack.getItem(), "crop");
            } catch (RuntimeException e) {
                LOG.debug("Data Workbench: market scan could not read a crop input", e);
            }
        }

        tag(candidates, "c", "seeds", "seed");
        tag(candidates, "c", "crops", "crop item");
        tag(candidates, "minecraft", "saplings", "sapling");
        tag(candidates, "minecraft", "flowers", "flower");
        tag(candidates, "c", "mushrooms", "mushroom");
        candidates.remove(Items.AIR);
        scanFor = manager;
        scanned = new Scan(sold, candidates, categories);
        return scanned;
    }

    private static JsonObject encode(RegistryOps<JsonElement> ops, RecipeHolder<?> h) {
        JsonElement el = Recipe.CODEC.encodeStart(ops, h.value()).result().orElse(null);
        return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
    }

    private static Item resultItem(JsonObject json) {
        if (!json.has("result") || !json.get("result").isJsonObject())
            return null;

        JsonObject r = json.getAsJsonObject("result");
        String id = r.has("item") ? str(r, "item") : str(r, "id");
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) ? BuiltInRegistries.ITEM.get(rl) : null;
    }

    private record Price(String item, int count) {
    }

    /** What a recipe that names no payment costs: its preset's price, which only the recipe itself can look up. */
    private static Price defaultPrice(Object recipe) {
        try {
            Object pay = recipe.getClass().getMethod("getPaymentOrDefault").invoke(recipe);
            Class<?> type = Class.forName("net.blay09.mods.farmingforblockheads.api.Payment", false, recipe.getClass().getClassLoader());
            Ingredient ing = (Ingredient) type.getMethod("ingredient").invoke(pay);
            return new Price(first(ing), (int) type.getMethod("count").invoke(pay));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new Price("minecraft:emerald", 1); // its own fallback
        }
    }

    private static String first(Ingredient ing) {
        var items = ing.getItems();
        return items.length == 0 ? "minecraft:emerald" : BuiltInRegistries.ITEM.getKey(items[0].getItem()).toString();
    }

    private static String paymentName(JsonObject pay) {
        if (pay.has("ingredient") && pay.get("ingredient").isJsonObject()) {
            JsonObject ing = pay.getAsJsonObject("ingredient");

            if (ing.has("item"))
                return str(ing, "item");

            if (ing.has("tag"))
                return "#" + str(ing, "tag");
        }

        return "?";
    }

    private static void tag(Map<Item, String> out, String ns, String path, String source) {
        var named = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(ns, path)));

        if (named.isEmpty())
            return;

        for (var holder : named.get())
            out.putIfAbsent(holder.value(), source);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static boolean isSapling(Item item) {
        return item.builtInRegistryHolder().is(ItemTags.SAPLINGS) || item instanceof BlockItem b && b.getBlock() instanceof SaplingBlock;
    }

    /** The category a new entry gets by default: saplings, flowers, mushrooms in "other", else seeds. */
    public static String suggest(Item item) {
        if (isSapling(item))
            return CATEGORY_NS + "saplings";

        if (item.builtInRegistryHolder().is(ItemTags.FLOWERS))
            return CATEGORY_NS + "flowers";

        if (item.builtInRegistryHolder().is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "mushrooms"))))
            return CATEGORY_NS + "other";

        return CATEGORY_NS + "seeds";
    }

    // ---- search ----

    private static String[] words(String query) {
        return TextMatch.words(query);
    }

    /** Every word must appear in the id or the item's name (a dedicated server has no mod lang, so mostly the id). */
    private static boolean matches(Item item, String[] words) {
        if (words.length == 0)
            return true;

        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        // Folded like the typed words, so a whole id with underscores still matches.
        String hay = TextMatch.fold(key + " " + item.getDescription().getString());

        for (String w : words)
            if (!hay.contains(w))
                return false;

        return true;
    }

    // ---- any-item scope ----

    /** One search request of the Any scope: filter text, extra ids the client matched by display name, row cap, the item to put first. */
    public record AnyQuery(String query, Set<Item> extra, int limit, Item first) {
    }

    public static final int PAGE = 100;
    public static final int MAX_LIMIT = 1000;

    /** Every registered item (not air) sorted by id, with a lowercase search text each; rebuilt only when the registry size changes. */
    private static List<Item> indexItems = List.of();
    private static String[] indexHay = new String[0];
    private static int indexSize = -1;

    private static synchronized void ensureIndex() {
        if (indexSize == BuiltInRegistries.ITEM.size())
            return;

        List<Item> all = new ArrayList<>();

        for (Item item : BuiltInRegistries.ITEM)
            if (item != Items.AIR)
                all.add(item);

        all.sort((a, b) -> id(a).compareTo(id(b)));
        String[] hay = new String[all.size()];

        for (int i = 0; i < hay.length; i++) {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(all.get(i));
            String name;

            try {
                name = all.get(i).getDescription().getString();
            } catch (RuntimeException e) {
                name = "";
            }

            hay[i] = TextMatch.fold(key + " " + name);
        }

        indexItems = all;
        indexHay = hay;
        indexSize = BuiltInRegistries.ITEM.size();
    }

    /** Lower is better: path equals the query, starts with its first word, contains it, anything else. */
    private static int rank(Item item, String[] words, Set<Item> extra) {
        if (words.length == 0)
            return 0;

        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        String joined = String.join("_", words).replace(' ', '_');

        if (path.equals(joined) || TextMatch.rank(words, item.getDescription().getString()) == 0)
            return 0;

        if (path.startsWith(words[0].replace(' ', '_')))
            return 1;

        if (path.contains(words[0].replace(' ', '_')))
            return 2;

        return extra.contains(item) ? 3 : 4;
    }

    /** Every registered item that matches the search (all words in the id or name, or one of the client's extras), best matches first. */
    private static List<Item> anyMatches(AnyQuery q) {
        ensureIndex();
        String[] words = words(q.query);
        List<Item> out = new ArrayList<>();

        for (int i = 0; i < indexItems.size(); i++) {
            Item item = indexItems.get(i);
            boolean hit = q.extra.contains(item);

            if (!hit) {
                hit = true;

                for (String w : words)
                    if (!indexHay[i].contains(w)) {
                        hit = false;
                        break;
                    }
            }

            if (hit)
                out.add(item);
        }

        if (words.length > 0) {
            // Stable: ties keep id order.
            out.sort((a, b) -> Integer.compare(rank(a, words, q.extra), rank(b, words, q.extra)));
        }

        if (q.first != null && out.remove(q.first))
            out.add(0, q.first);

        return out;
    }

    /** The unsold half of {@link #anyMatches}. */
    public static List<Item> unsoldAny(MinecraftServer server, AnyQuery q) {
        Scan s = scan(server);
        List<Item> out = new ArrayList<>();

        for (Item item : anyMatches(q))
            if (!s.sold.containsKey(item) && !PENDING.containsKey(item))
                out.add(item);

        return out;
    }

    /** Best category for an item of any kind: the plant suggestion for plants, FFB's "other" for the rest. */
    public static String suggestFor(MinecraftServer server, Item item) {
        if (scan(server).candidates.containsKey(item))
            return suggest(item);

        String plant = suggest(item);
        return plant.equals(CATEGORY_NS + "seeds") ? CATEGORY_NS + "other" : plant;
    }

    // ---- lists ----

    /** Items the market could sell, not sold yet, optionally filtered; sorted by id. */
    public static List<Item> unsold(MinecraftServer server, String query) {
        Scan s = scan(server);
        String[] words = words(query);
        List<Item> out = new ArrayList<>();

        for (Item item : s.candidates.keySet())
            if (!s.sold.containsKey(item) && !PENDING.containsKey(item) && matches(item, words))
                out.add(item);

        out.sort((a, b) -> id(a).compareTo(id(b)));
        return out;
    }

    /**
     * {@code {kind: "market", mode, query, rows, total, unsold, sold, categories, ...}}. Unsold rows carry the
     * suggested category and where the candidate came from; sold rows the recipe, category, price and whether it is ours.
     */
    public static JsonObject list(MinecraftServer server, String mode, String query) {
        return list(server, mode, query, null);
    }

    /**
     * Same, for the Plants scope ({@code any} null) or the Any scope: every registered item matching the search, capped at
     * {@code any.limit} rows (the reply's {@code total} says how many matched). Modes there: unsold, sold, and "all"
     * (unsold first, then the sold ones).
     */
    public static JsonObject list(MinecraftServer server, String mode, String query, AnyQuery any) {
        Scan s = scan(server);
        boolean sold = "sold".equals(mode);
        boolean all = any != null && "all".equals(mode);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "market");
        out.addProperty("mode", sold ? "sold" : all ? "all" : "unsold");
        out.addProperty("scope", any == null ? "plants" : "any");
        out.addProperty("query", query == null ? "" : query.trim());
        JsonArray rows = new JsonArray();
        int total = 0;
        int unsoldMatched = 0;
        int cap = any == null ? MAX_ROWS : Math.max(1, Math.min(MAX_LIMIT, any.limit));
        out.addProperty("limit", cap);

        if (any != null && !sold) {
            // Unsold ones first, then (mode "all") the sold ones; sold outputs are looked up in the scan's map, once per request.
            List<Item> unsoldItems = unsoldAny(server, any);
            total = unsoldItems.size();
            unsoldMatched = total;

            for (Item item : unsoldItems) {
                if (rows.size() >= cap)
                    break;

                JsonObject row = new JsonObject();
                row.addProperty("item", id(item));
                row.addProperty("category", suggestFor(server, item));
                row.addProperty("src", s.candidates.getOrDefault(item, "item"));
                rows.add(row);
            }

            if (all) {
                for (Item item : anyMatches(any)) {
                    Sold v = s.sold.get(item);

                    if (v == null && PENDING.containsKey(item))
                        v = new Sold(PENDING.get(item), "", "", 0);

                    if (v == null)
                        continue;

                    total++;

                    if (rows.size() < cap)
                        rows.add(soldRow(item, v));
                }
            }
        }
        else if (sold) {
            String[] words = words(query);
            Set<Item> extra = any == null ? Set.of() : any.extra;
            List<Map.Entry<Item, Sold>> entries = new ArrayList<>();

            for (var e : s.sold.entrySet())
                if (matches(e.getKey(), words) || extra.contains(e.getKey()))
                    entries.add(e);

            for (var e : PENDING.entrySet())
                if (!s.sold.containsKey(e.getKey()) && (matches(e.getKey(), words) || extra.contains(e.getKey())))
                    entries.add(Map.entry(e.getKey(), new Sold(e.getValue(), "", "", 0)));

            entries.sort((a, b) -> id(a.getKey()).compareTo(id(b.getKey())));
            total = entries.size();

            for (var e : entries) {
                if (rows.size() >= cap)
                    break;

                rows.add(soldRow(e.getKey(), e.getValue()));
            }
        }
        else {
            List<Item> items = unsold(server, query);
            total = items.size();

            for (Item item : items) {
                if (rows.size() >= MAX_ROWS)
                    break;

                JsonObject row = new JsonObject();
                row.addProperty("item", id(item));
                row.addProperty("category", suggest(item));
                row.addProperty("src", s.candidates.get(item));
                rows.add(row);
            }
        }

        out.add("rows", rows);
        out.addProperty("total", total);
        out.addProperty("soldTotal", s.sold.size() + (int) PENDING.keySet().stream().filter(i -> !s.sold.containsKey(i)).count());
        out.addProperty("unsoldTotal", any == null ? unsold(server, "").size() : unsoldMatched);
        JsonArray cats = new JsonArray();
        s.categories.forEach(cats::add);
        out.add("categories", cats);
        return out;
    }

    private static JsonObject soldRow(Item item, Sold v) {
        JsonObject row = new JsonObject();
        row.addProperty("item", id(item));
        row.addProperty("recipe", v.recipe.toString());
        row.addProperty("category", v.category);
        row.addProperty("payment", v.payment);
        row.addProperty("count", v.count);
        row.addProperty("ours", isOurs(v.recipe));

        if (v.count == 0)
            row.addProperty("pending", true);

        return row;
    }

    /** For the Inspect tab: {@code {sold, recipe?, category}} for one item. */
    public static JsonObject inspect(MinecraftServer server, Item item) {
        Scan s = scan(server);
        JsonObject out = new JsonObject();
        Sold v = s.sold.get(item);
        ResourceLocation pending = PENDING.get(item);
        out.addProperty("sold", v != null || pending != null);

        if (v != null)
            out.addProperty("recipe", v.recipe.toString());
        else if (pending != null)
            out.addProperty("recipe", pending.toString());

        out.addProperty("category", suggestFor(server, item));
        return out;
    }

    public static boolean isOurs(ResourceLocation recipe) {
        return recipe.getNamespace().equals("foxstweaks") && recipe.getPath().startsWith(OWN_PREFIX);
    }

    public static boolean isSold(MinecraftServer server, Item item) {
        Scan s = scan(server);
        return s.sold.containsKey(item) || PENDING.containsKey(item);
    }

    // ---- writing ----

    public static ResourceLocation recipeId(Item item) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return ResourceLocation.fromNamespaceAndPath("foxstweaks", OWN_PREFIX + key.getNamespace() + "/" + key.getPath());
    }

    /** The recipe JSON for one item. Built here from validated pieces; nothing from the client is copied in. */
    static JsonObject build(Item item, String category, ResourceLocation payment, int count) {
        JsonObject json = new JsonObject();
        JsonArray conditions = new JsonArray();
        JsonObject exists = new JsonObject();
        exists.addProperty("type", "neoforge:item_exists");
        exists.addProperty("item", id(item));
        conditions.add(exists);
        json.add(CONDITIONS, conditions);
        json.addProperty("type", TYPE.toString());
        json.addProperty("category", category);
        json.addProperty("preset", PRESET.toString());
        JsonObject pay = new JsonObject();
        JsonObject ing = new JsonObject();
        ing.addProperty("item", payment.toString());
        pay.add("ingredient", ing);
        pay.addProperty("count", count);
        json.add("payment", pay);
        JsonObject result = new JsonObject();
        result.addProperty("item", id(item));
        result.addProperty("count", 1);
        json.add("result", result);
        json.addProperty("sortIndex", 0);
        return json;
    }

    /** Outcome of {@link #add}: how many files were written and why the others were not. */
    public record AddResult(int written, List<String> failed) {
    }

    /**
     * Writes one recipe per item (plus our preset, once) in the target. Items already sold are skipped without a
     * mention; a recipe that does not decode with {@link Recipe#CODEC} is refused and listed in {@code failed}.
     * {@code category} null = each item's suggestion.
     */
    public static AddResult add(MinecraftServer server, DataWorkbench.Target target, List<Item> items, String category,
            ResourceLocation payment, int count) throws IOException {
        scan(server);
        int written = 0;
        List<String> failed = new ArrayList<>();
        boolean preset = false;

        for (Item item : items) {
            if (isSold(server, item))
                continue;

            String cat = category == null ? suggestFor(server, item) : category;
            JsonObject json = build(item, cat, payment, count);
            String problem = RecipeWorkbench.validate(server, json);

            if (problem != null) {
                failed.add(id(item) + " (" + problem + ")");
                continue;
            }

            if (!preset) {
                writePreset(server, target);
                preset = true;
            }

            ResourceLocation id = recipeId(item);

            try {
                DataWorkbench.writeRecipe(server, target, id, json);
                PENDING.put(item, id);
                written++;
            } catch (IOException | RuntimeException e) {
                LOG.error("Data Workbench: writing market recipe {} failed", id, e);
                failed.add(id(item) + " (file error, see server log)");
            }
        }

        return new AddResult(written, failed);
    }

    /** Our preset: enabled, one emerald. FFB only reads {@code payment} from it when a recipe has none (ours always do). */
    private static void writePreset(MinecraftServer server, DataWorkbench.Target target) throws IOException {
        if (java.nio.file.Files.exists(DataWorkbench.dataFile(server, target, "market_presets", PRESET)))
            return;

        JsonObject json = new JsonObject();
        JsonObject pay = new JsonObject();
        JsonObject ing = new JsonObject();
        ing.addProperty("item", "minecraft:emerald");
        pay.add("ingredient", ing);
        pay.addProperty("count", 1);
        json.add("payment", pay);
        DataWorkbench.writeData(server, target, "market_presets", PRESET, json);
    }

    /** Recipe ids of every sold item whose id is in {@code ids} (ours are deleted, others get a false condition). */
    public static int remove(MinecraftServer server, DataWorkbench.Target target, List<ResourceLocation> recipes) throws IOException {
        int done = 0;
        Scan s = scan(server);

        for (ResourceLocation id : recipes) {
            boolean known = PENDING.containsValue(id);

            for (Sold v : s.sold.values())
                known |= v.recipe.equals(id);

            if (!known)
                continue;

            boolean deleted = false;

            if (isOurs(id))
                for (DataWorkbench.Target t : DataWorkbench.Target.values())
                    if (t.available())
                        deleted |= DataWorkbench.deleteRecipe(server, t, id);

            if (deleted)
                PENDING.values().removeIf(id::equals);
            else {
                JsonObject off = new JsonObject();
                JsonArray conditions = new JsonArray();
                JsonObject never = new JsonObject();
                never.addProperty("type", "neoforge:false");
                conditions.add(never);
                off.add(CONDITIONS, conditions);
                DataWorkbench.writeRecipe(server, target, id, off);
            }

            done++;
        }

        return done;
    }

    /** True when {@code category} looks like a category id ({@code ns:path}). */
    public static boolean validCategory(String category) {
        ResourceLocation rl = ResourceLocation.tryParse(category);
        return rl != null && category.contains(":");
    }
}
