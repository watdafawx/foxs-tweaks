package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.loading.FMLPaths;
import dev.watdafawx.foxstweaks.TextMatch;
import net.minecraft.core.HolderLookup;

/**
 * Recipe half of the Data Workbench: lists recipes with where they come from, shows one recipe's live and original
 * JSON plus the KubeJS scripts that mention it, and saves / removes / restores recipes.
 *
 * <p><b>Origin</b> compares the recipe manager with the recipe files the resource manager sees (the top pack's file
 * per id): no file = added by a script or code; file but no recipe = removed (or its conditions are off); both, but
 * the live recipe encodes differently from the decoded file = changed (a KubeJS {@code replaceInput} and the like).
 * Nothing here imports KubeJS: scripts are read as text, and the KubeJS output is a generated server script.
 *
 * <p><b>KubeJS output</b> goes through {@code kubejs/config/foxstweaks-workbench-recipes.json} (id -> recipe or
 * remove), regenerated into {@code kubejs/server_scripts/foxstweaks_workbench.js} with {@code // priority: -1000}, so
 * it runs after the pack's own scripts and wins over them. Datapack outputs write the recipe file at its id; a removal
 * there is a file whose only content is a {@code neoforge:false} condition. A script that changes a recipe still runs
 * after any datapack, which is why the screen recommends the KubeJS output for script-touched recipes.
 */
public final class RecipeWorkbench {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String CONDITIONS = "neoforge:conditions";
    private static final int LIST_CAP = 300;
    private static final int HIT_CAP = 40;
    static final String SCRIPT_NAME = "foxstweaks_workbench.js";
    static final String STORE_NAME = "foxstweaks-workbench-recipes.json";

    /** Built once per recipe manager instance, i.e. once per reload. */
    private static RecipeManager indexedFor;
    private static Map<ResourceLocation, Resource> files = Map.of();
    private static final Map<ResourceLocation, String> ORIGIN_CACHE = new HashMap<>();
    private static final Map<Path, Script> SCRIPTS = new HashMap<>();

    private record Script(long modified, List<String> lines) {
    }

    private RecipeWorkbench() {
    }

    // ---- index ----

    private static void index(MinecraftServer server) {
        RecipeManager manager = server.getRecipeManager();

        if (manager == indexedFor)
            return;

        Map<ResourceLocation, Resource> found = new HashMap<>();
        server.getResourceManager().listResources("recipe", rl -> rl.getPath().endsWith(".json")).forEach((rl, res) -> {
            String path = rl.getPath();
            found.put(ResourceLocation.fromNamespaceAndPath(rl.getNamespace(), path.substring("recipe/".length(), path.length() - ".json".length())), res);
        });
        files = found;
        ORIGIN_CACHE.clear();
        indexedFor = manager;
    }

    private static JsonObject fileJson(ResourceLocation id) {
        Resource res = files.get(id);

        if (res == null)
            return null;

        try (Reader reader = res.openAsReader()) {
            JsonElement el = JsonParser.parseReader(reader);
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static boolean isModPack(String pack) {
        return pack.equals("vanilla") || pack.startsWith("mod") || pack.equals("fabric") || pack.equals("neoforge");
    }

    /**
     * One of {@code file}, {@code changed}, {@code added}, {@code removed}, {@code disabled}, {@code unknown}.
     * {@code file} and {@code changed} are refined by {@link #source}.
     */
    public static String origin(MinecraftServer server, ResourceLocation id) {
        index(server);
        String cached = ORIGIN_CACHE.get(id);

        if (cached != null)
            return cached;

        Optional<RecipeHolder<?>> live = server.getRecipeManager().byKey(id);
        JsonObject file = fileJson(id);
        String origin;

        if (live.isPresent() && file == null)
            origin = "added";
        else if (live.isEmpty())
            origin = file == null ? "unknown" : file.has(CONDITIONS) ? "disabled" : "removed";
        else {
            RegistryOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            JsonObject stripped = file.deepCopy();
            stripped.remove(CONDITIONS);
            var fromFile = Recipe.CODEC.parse(ops, stripped).result().flatMap(r -> Recipe.CODEC.encodeStart(ops, r).result());
            var fromLive = Recipe.CODEC.encodeStart(ops, live.get().value()).result();
            origin = fromFile.isEmpty() || fromLive.isEmpty() ? "unknown" : fromFile.get().equals(fromLive.get()) ? "file" : "changed";
        }

        ORIGIN_CACHE.put(id, origin);
        return origin;
    }

    /** The pack the file comes from, or empty when there is no file. */
    public static String source(ResourceLocation id) {
        Resource res = files.get(id);
        return res == null ? "" : res.sourcePackId();
    }

    // ---- listing ----

    private static String resultName(RecipeHolder<?> holder, HolderLookup.Provider access) {
        try {
            ItemStack result = holder.value().getResultItem(access);
            return result == null || result.isEmpty() ? "" : result.getHoverName().getString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * {@code mode}: {@code item} (recipes using or making the stack), {@code search} (id, type or result contains the
     * query), {@code changed}, {@code added}, {@code removed} (all three narrowed by the query when it is not blank).
     */
    public static JsonObject list(MinecraftServer server, String mode, String query, ItemStack stack) {
        index(server);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String[] words = TextMatch.words(q);
        RecipeManager manager = server.getRecipeManager();
        var access = server.registryAccess();
        List<JsonObject> rows = new ArrayList<>();
        int total = 0;

        if (mode.equals("removed")) {
            var ids = new ArrayList<>(new TreeMap<>(files).keySet());
            TextMatch.sort(ids, words, id -> id.getPath());

            for (ResourceLocation id : ids) {
                if (manager.byKey(id).isPresent() || !TextMatch.matches(words, id.toString()))
                    continue;

                total++;

                if (rows.size() < LIST_CAP) {
                    JsonObject file = fileJson(id);
                    JsonObject row = new JsonObject();
                    row.addProperty("id", id.toString());
                    row.addProperty("type", file != null && file.has("type") ? file.get("type").getAsString() : "?");
                    row.addProperty("origin", file != null && file.has(CONDITIONS) ? "disabled" : "removed");
                    row.addProperty("source", source(id));
                    rows.add(row);
                }
            }
        }
        else {
            List<RecipeHolder<?>> all = new ArrayList<>(manager.getRecipes());
            all.sort(Comparator.comparing(h -> h.id().toString()));

            // The closest first, so the cap never cuts the recipe that was asked for.
            if (words.length > 0 && !mode.equals("item")) {
                Map<ResourceLocation, Integer> ranks = new HashMap<>();

                for (RecipeHolder<?> h : all)
                    ranks.put(h.id(), Math.min(TextMatch.rank(words, h.id().getPath()), TextMatch.rank(words, resultName(h, access))));

                all.sort(Comparator.comparingInt(h -> ranks.get(h.id())));
            }

            for (RecipeHolder<?> holder : all) {
                String role = null;

                try {
                    ItemStack result = holder.value().getResultItem(access);
                    String resultId = result == null || result.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(result.getItem()).toString();

                    if (mode.equals("item")) {
                        if (stack.isEmpty())
                            continue;

                        if (result != null && result.is(stack.getItem()))
                            role = "makes";
                        else if (uses(holder, stack))
                            role = "uses";
                        else
                            continue;
                    }
                    else if (!TextMatch.matches(words, holder.id().toString(), typeOf(holder), resultId, resultName(holder, access)))
                        continue;

                    String origin = null;

                    if (mode.equals("added") || mode.equals("changed")) {
                        if (mode.equals("added") ? files.containsKey(holder.id()) : !files.containsKey(holder.id()))
                            continue;

                        origin = origin(server, holder.id());

                        if (!origin.equals(mode))
                            continue;
                    }

                    total++;

                    if (rows.size() >= LIST_CAP)
                        continue;

                    JsonObject row = new JsonObject();
                    row.addProperty("id", holder.id().toString());
                    row.addProperty("type", typeOf(holder));
                    row.addProperty("result", resultId);
                    row.addProperty("origin", origin != null ? origin : files.containsKey(holder.id()) ? "file" : "added");
                    row.addProperty("source", source(holder.id()));

                    if (role != null)
                        row.addProperty("role", role);

                    rows.add(row);
                } catch (RuntimeException ignored) {
                    // Some modded recipes throw from getResultItem/getIngredients without a context.
                }
            }

            // Item lists: makes first, then uses.
            if (mode.equals("item"))
                rows.sort(Comparator.comparing((JsonObject r) -> r.get("role").getAsString().equals("makes") ? 0 : 1));
        }

        Map<String, Boolean> ours = ownEdits(server);
        JsonArray arr = new JsonArray();

        for (JsonObject row : rows) {
            if (ours.containsKey(row.get("id").getAsString()))
                row.addProperty("edited", true);

            arr.add(row);
        }

        JsonObject out = new JsonObject();
        out.addProperty("kind", "recipes");
        out.addProperty("mode", mode);
        out.addProperty("query", query == null ? "" : query);
        out.addProperty("total", total);
        out.add("rows", arr);
        return out;
    }

    private static boolean uses(RecipeHolder<?> holder, ItemStack stack) {
        for (Ingredient ing : holder.value().getIngredients())
            if (!ing.isEmpty() && ing.test(stack))
                return true;

        return false;
    }

    private static String typeOf(RecipeHolder<?> holder) {
        ResourceLocation type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        return type == null ? "?" : type.toString();
    }

    // ---- one recipe ----

    public static JsonObject detail(MinecraftServer server, ResourceLocation id) {
        index(server);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "recipe");
        out.addProperty("id", id.toString());
        out.addProperty("origin", origin(server, id));
        out.addProperty("source", source(id));
        RegistryOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var live = server.getRecipeManager().byKey(id);

        live.ifPresent(h -> {
            out.addProperty("type", typeOf(h));
            Recipe.CODEC.encodeStart(ops, h.value()).result().ifPresent(json -> out.addProperty("live", DataWorkbench.GSON.toJson(json)));
        });

        JsonObject file = fileJson(id);

        if (file != null)
            out.addProperty("original", DataWorkbench.GSON.toJson(file));

        if (!out.has("type") && file != null && file.has("type"))
            out.addProperty("type", file.get("type").getAsString());

        out.add("scripts", scriptHits(id.toString()));

        JsonArray edits = DataWorkbench.filesFor(server, id);

        if (ownEdits(server).containsKey(id.toString())) {
            JsonObject k = new JsonObject();
            k.addProperty("target", "kubejs");
            k.addProperty("path", "kubejs/server_scripts/" + SCRIPT_NAME);
            edits.add(k);
        }

        out.add("edits", edits);
        return out;
    }

    /** Lines of the pack's server scripts that mention this text (our own generated script left out). */
    public static JsonArray scriptHits(String needle) {
        JsonArray out = new JsonArray();
        Path dir = FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("server_scripts");

        if (!Files.isDirectory(dir))
            return out;

        Path game = FMLPaths.GAMEDIR.get();
        int total = 0;

        try (var walk = Files.walk(dir)) {
            for (Path p : walk.filter(f -> f.toString().endsWith(".js") && !f.getFileName().toString().equals(SCRIPT_NAME)).sorted().toList()) {
                List<String> lines = lines(p);

                for (int i = 0; i < lines.size(); i++) {
                    if (!contains(lines.get(i), needle))
                        continue;

                    total++;

                    if (out.size() < HIT_CAP) {
                        JsonObject hit = new JsonObject();
                        hit.addProperty("file", game.relativize(p).toString().replace('\\', '/'));
                        hit.addProperty("line", i + 1);
                        String text = lines.get(i).trim();
                        hit.addProperty("text", text.length() > 160 ? text.substring(0, 160) + "..." : text);
                        out.add(hit);
                    }
                }
            }
        } catch (IOException e) {
            LOG.warn("Data Workbench: reading server scripts failed", e);
        }

        if (total > out.size()) {
            JsonObject more = new JsonObject();
            more.addProperty("more", total - out.size());
            out.add(more);
        }

        return out;
    }

    /** The id quoted, so {@code minecraft:stick} does not match {@code minecraft:sticky_piston}. */
    private static boolean contains(String line, String needle) {
        return line.contains("'" + needle + "'") || line.contains("\"" + needle + "\"") || line.contains("`" + needle + "`");
    }

    private static List<String> lines(Path p) throws IOException {
        long modified = Files.getLastModifiedTime(p).toMillis();
        Script cached = SCRIPTS.get(p);

        if (cached != null && cached.modified == modified)
            return cached.lines;

        List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
        SCRIPTS.put(p, new Script(modified, lines));
        return lines;
    }

    // ---- editing ----

    /** Null when the JSON decodes to a recipe (conditions left aside), else why not. */
    public static String validate(MinecraftServer server, JsonObject json) {
        RegistryOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonObject stripped = json.deepCopy();
        stripped.remove(CONDITIONS);
        var result = Recipe.CODEC.parse(ops, stripped);
        return result.error().map(e -> e.message()).orElse(null);
    }

    public static void save(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id, JsonObject recipe) throws IOException {
        if (target == DataWorkbench.Target.KUBEJS)
            editStore(server, store -> {
                JsonObject entry = new JsonObject();
                entry.add("recipe", recipe);
                store.add(id.toString(), entry);
            });
        else
            DataWorkbench.writeRecipe(server, target, id, recipe);
    }

    public static void remove(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id) throws IOException {
        if (target == DataWorkbench.Target.KUBEJS)
            editStore(server, store -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("remove", true);
                store.add(id.toString(), entry);
            });
        else {
            JsonObject off = new JsonObject();
            JsonArray conditions = new JsonArray();
            JsonObject never = new JsonObject();
            never.addProperty("type", "neoforge:false");
            conditions.add(never);
            off.add(CONDITIONS, conditions);
            DataWorkbench.writeRecipe(server, target, id, off);
        }
    }

    /** Drops our own edit of this id in the target; false when there was none. */
    public static boolean undo(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id) throws IOException {
        if (target != DataWorkbench.Target.KUBEJS)
            return DataWorkbench.deleteRecipe(server, target, id);

        boolean[] had = {false};
        editStore(server, store -> had[0] = store.remove(id.toString()) != null);

        // A crop or recipe file saved to kubejs/data under the same id is ours too, but only when there was no store
        // edit to undo: a store edit of a recipe that a pack ships in kubejs/data itself would otherwise take the
        // pack's own file with it.
        if (!had[0])
            had[0] = DataWorkbench.deleteRecipe(server, target, id);

        return had[0];
    }

    /** Ids with an entry in the KubeJS store (true = removal). */
    public static Map<String, Boolean> ownEdits(MinecraftServer server) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        JsonObject store = readStore();

        for (var e : store.entrySet())
            out.put(e.getKey(), e.getValue().isJsonObject() && e.getValue().getAsJsonObject().has("remove"));

        return out;
    }

    private static Path storePath() {
        return FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("config").resolve(STORE_NAME);
    }

    static Path scriptPath() {
        return FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("server_scripts").resolve(SCRIPT_NAME);
    }

    /** True when some pack has a recipe file for this id (the top one wins), so a datapack file can override it. */
    static boolean hasFile(MinecraftServer server, ResourceLocation id) {
        index(server);
        return files.containsKey(id);
    }

    static JsonObject readStore() {
        Path p = storePath();

        if (!Files.isRegularFile(p))
            return new JsonObject();

        try {
            JsonElement el = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            LOG.warn("Data Workbench: {} is unreadable, starting empty", p, e);
            return new JsonObject();
        }
    }

    private static void editStore(MinecraftServer server, java.util.function.Consumer<JsonObject> change) throws IOException {
        JsonObject store = readStore();
        change.accept(store);
        Path p = storePath();
        Files.createDirectories(p.getParent());
        Files.writeString(p, DataWorkbench.GSON.toJson(store) + "\n", StandardCharsets.UTF_8);
        writeScript(store);
    }

    /** Regenerates the server script from the store and the removal rules; deletes it when both are empty. */
    static void writeScript(JsonObject store) throws IOException {
        Path script = scriptPath();
        JsonArray rules = RecipeRules.kubeRules();

        if (store.isEmpty() && rules.isEmpty()) {
            Files.deleteIfExists(script);
            return;
        }

        StringBuilder js = new StringBuilder();
        js.append("// priority: -1000\n");
        js.append("// Generated by Fox's Tweaks Data Workbench from kubejs/config/").append(STORE_NAME).append(".\n");
        js.append("// Edit recipes in game (Data Workbench > Recipes); changes made here are overwritten.\n");
        js.append("ServerEvents.recipes(event => {\n");

        // Removal rules first, so a recipe saved below under its own id survives a rule that hits its output.
        for (JsonElement r : rules) {
            JsonObject rule = r.getAsJsonObject();
            js.append("  event.remove({ ").append(rule.get("kind").getAsString()).append(": ")
                    .append(DataWorkbench.GSON.toJson(rule.get("value").getAsString())).append(" })\n");
        }

        for (var e : new TreeMap<>(store.asMap()).entrySet()) {
            if (!e.getValue().isJsonObject())
                continue;

            JsonObject entry = e.getValue().getAsJsonObject();
            String id = DataWorkbench.GSON.toJson(e.getKey());
            js.append("  event.remove({ id: ").append(id).append(" })\n");

            if (entry.has("recipe"))
                js.append("  event.custom(").append(indent(DataWorkbench.GSON.toJson(entry.get("recipe")))).append(").id(").append(id).append(")\n");
        }

        js.append("})\n");
        Files.createDirectories(script.getParent());
        Files.writeString(script, js.toString(), StandardCharsets.UTF_8);
    }

    private static String indent(String json) {
        return json.replace("\n", "\n  ");
    }

    /** For checks: does the store hold this id, and is it a removal. */
    public static Boolean devStoreEntry(MinecraftServer server, String id) {
        return ownEdits(server).get(id);
    }

    static Predicate<String> noFilter() {
        return s -> true;
    }
}
