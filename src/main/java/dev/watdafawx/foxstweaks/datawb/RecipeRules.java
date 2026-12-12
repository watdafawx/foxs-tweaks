package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Recipe removal rules and recipe-type templates for the Data Workbench's recipe studio.
 *
 * <p>A rule removes every recipe that matches {@code kind} = {@code value}: {@code output} (item), {@code input} (item or
 * {@code #tag}), {@code type} (serializer id, the JSON {@code type}), {@code mod} (recipe id namespace) or {@code id}.
 * The impact list is computed here from the live recipe manager ({@link #match}). <b>KubeJS output</b>: rules live in
 * {@code kubejs/config/foxstweaks-workbench-removals.json} and become {@code event.remove({kind: value})} lines at the top
 * of the generated script, so they also catch recipes added later; the per-id recipe store keeps its format.
 * <b>Datapack outputs</b>: one {@code neoforge:false} file per hit recipe, listed in the rule
 * ({@code <pack>/foxstweaks-removal-rules.json}, outside {@code data/}); deleting the rule deletes exactly those files
 * (and only while they are still pure disabled files that no other rule lists). An existing file at a hit id is never
 * overwritten: it is skipped, unless another rule already made it, then it is shared.
 */
public final class RecipeRules {
    private static final Logger LOG = LogUtils.getLogger();
    public static final List<String> KINDS = List.of("output", "input", "type", "mod", "id");
    static final String KUBE_RULES = "foxstweaks-workbench-removals.json";
    static final String PACK_RULES = "foxstweaks-removal-rules.json";
    private static final String CONDITIONS = "neoforge:conditions";
    private static final int ID_CAP = 400;
    /** Most disabled files one rule may write; a bigger hit list is refused rather than half written. */
    private static final int MAX_FILES = 3000;
    private static final int SAMPLE_CAP = 40;

    private record Info(String type, Set<String> outputs, Set<String> inputItems, Set<String> inputTags) {
    }

    private static RecipeManager infoFor;
    private static Map<ResourceLocation, Info> info = Map.of();

    private RecipeRules() {
    }

    // ---- matching ----

    /** The serializer id, encoded JSON's slots and result per recipe; built once per recipe manager. */
    private static Map<ResourceLocation, Info> index(MinecraftServer server) {
        RecipeManager manager = server.getRecipeManager();

        if (manager == infoFor)
            return info;

        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var access = server.registryAccess();
        Map<ResourceLocation, Info> out = new HashMap<>();

        for (RecipeHolder<?> h : manager.getRecipes()) {
            ResourceLocation type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(h.value().getSerializer());
            Set<String> outputs = new HashSet<>();
            Set<String> items = new HashSet<>();
            Set<String> tags = new HashSet<>();

            try {
                ItemStack result = h.value().getResultItem(access);

                if (result != null && !result.isEmpty())
                    outputs.add(BuiltInRegistries.ITEM.getKey(result.getItem()).toString());
            } catch (RuntimeException ignored) {
                // Some modded recipes need a context for their result.
            }

            try {
                var json = Recipe.CODEC.encodeStart(ops, h.value()).result();

                if (json.isPresent() && json.get().isJsonObject()) {
                    JsonObject o = json.get().getAsJsonObject();

                    for (RecipeSlots.Slot s : RecipeSlots.find(o)) {
                        Set<String> tagSink = new HashSet<>();
                        RecipeSlots.names(RecipeSlots.get(o, s.path()), s.role() == RecipeSlots.Role.OUTPUT ? outputs : items, tagSink);

                        if (s.role() == RecipeSlots.Role.INPUT)
                            tags.addAll(tagSink);
                    }
                }
            } catch (RuntimeException ignored) {
                // A recipe whose codec cannot encode it: matched by its result and ingredients only.
            }

            out.put(h.id(), new Info(type == null ? "?" : type.toString(), outputs, items, tags));
        }

        info = out;
        infoFor = manager;
        return out;
    }

    /** Why the rule is not usable, or null. Normalises nothing: the client sends what the player typed, trimmed. */
    public static String check(String kind, String value) {
        if (!KINDS.contains(kind))
            return "Unknown rule kind: " + kind;

        if (value.isBlank())
            return "Type what to remove first.";

        return switch (kind) {
            case "output" -> item(value) == null ? "Unknown item: " + value : null;
            case "input" -> value.startsWith("#")
                    ? ResourceLocation.tryParse(value.substring(1)) == null ? "Bad tag: " + value : null
                    : item(value) == null ? "Unknown item: " + value + " (start a tag with #)" : null;
            case "type" -> ResourceLocation.tryParse(value) == null || !BuiltInRegistries.RECIPE_SERIALIZER.containsKey(ResourceLocation.parse(value))
                    ? "Unknown recipe type: " + value : null;
            case "mod" -> value.matches("[a-z0-9_.-]+") ? null : "A mod id is lower case letters, digits, _ . - (like create).";
            default -> ResourceLocation.tryParse(value) == null || !value.contains(":") ? "A recipe id looks like namespace:path." : null;
        };
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null || !id.contains(":") || !BuiltInRegistries.ITEM.containsKey(rl) ? null : BuiltInRegistries.ITEM.get(rl);
    }

    /** Live recipe ids the rule hits, sorted. */
    public static List<ResourceLocation> match(MinecraftServer server, String kind, String value) {
        Map<ResourceLocation, Info> idx = index(server);
        List<ResourceLocation> out = new ArrayList<>();
        RecipeManager manager = server.getRecipeManager();
        Item item = kind.equals("output") || kind.equals("input") && !value.startsWith("#") ? item(value) : null;
        ItemStack stack = item == null ? ItemStack.EMPTY : new ItemStack(item);
        TagKey<Item> tag = kind.equals("input") && value.startsWith("#") ? TagKey.create(Registries.ITEM, ResourceLocation.parse(value.substring(1))) : null;

        for (RecipeHolder<?> h : manager.getRecipes()) {
            Info i = idx.get(h.id());

            if (i == null)
                continue;

            boolean hit = switch (kind) {
                case "output" -> i.outputs.contains(value);
                case "input" -> tag != null ? i.inputTags.contains(tag.location().toString()) || ingredients(h, ing -> {
                    for (ItemStack s : ing.getItems())
                        if (s.is(tag))
                            return true;
                    return false;
                }) : i.inputItems.contains(value) || ingredients(h, ing -> ing.test(stack));
                case "type" -> i.type.equals(value);
                case "mod" -> h.id().getNamespace().equals(value);
                default -> h.id().toString().equals(value);
            };

            if (hit)
                out.add(h.id());
        }

        out.sort(Comparator.comparing(ResourceLocation::toString));
        return out;
    }

    private static boolean ingredients(RecipeHolder<?> h, java.util.function.Predicate<Ingredient> test) {
        try {
            for (Ingredient ing : h.value().getIngredients())
                if (!ing.isEmpty() && test.test(ing))
                    return true;
        } catch (RuntimeException ignored) {
            // Some modded recipes throw from getIngredients.
        }

        return false;
    }

    // ---- impact ----

    public static JsonObject impact(MinecraftServer server, DataWorkbench.Target target, String kind, String value) {
        JsonObject out = new JsonObject();
        out.addProperty("op", "impact");
        // Not "kind": the reply envelope uses that key.
        out.addProperty("ruleKind", kind);
        out.addProperty("value", value);
        out.addProperty("target", target.id);
        String problem = check(kind, value);

        if (problem != null) {
            out.addProperty("error", problem);
            return out;
        }

        List<ResourceLocation> hits = match(server, kind, value);
        JsonArray ids = new JsonArray();
        int unreachable = 0;
        int taken = 0;
        List<Rule> rules = target == DataWorkbench.Target.KUBEJS ? List.of() : readPack(server, target);

        for (ResourceLocation id : hits) {
            String state = "";

            if (target != DataWorkbench.Target.KUBEJS) {
                state = planOne(server, target, id, rules);

                if (state.equals("nofile"))
                    unreachable++;
                else if (state.equals("taken"))
                    taken++;
            }

            if (ids.size() < ID_CAP) {
                JsonObject row = new JsonObject();
                row.addProperty("id", id.toString());
                Info i = info.get(id);
                row.addProperty("type", i == null ? "?" : i.type);

                if (!state.isEmpty() && !state.equals("write"))
                    row.addProperty("state", state);

                ids.add(row);
            }
        }

        out.addProperty("count", hits.size());
        out.add("ids", ids);
        out.addProperty("unreachable", unreachable);
        out.addProperty("taken", taken);
        out.addProperty("writes", target == DataWorkbench.Target.KUBEJS ? hits.size() : hits.size() - unreachable - taken);

        if (target != DataWorkbench.Target.KUBEJS && hits.size() - unreachable - taken > MAX_FILES)
            out.addProperty("error", "That rule would write " + (hits.size() - unreachable - taken) + " files (at most " + MAX_FILES
                    + " per rule). Use the KubeJS output, or a narrower rule.");

        return out;
    }

    /**
     * What a datapack rule would do with one hit: {@code write} (a new disabled file), {@code share} (another rule's
     * disabled file is already there), {@code taken} (a file that is not a rule's is there: skipped), {@code nofile}
     * (no pack has a file at this id, a script or code made it: a data file cannot remove it).
     */
    private static String planOne(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id, List<Rule> rules) {
        Path file = DataWorkbench.recipeFile(server, target, id);

        if (Files.isRegularFile(file))
            return isDisabledFile(file) && rules.stream().anyMatch(r -> r.files.contains(id.toString())) ? "share" : "taken";

        return RecipeWorkbench.hasFile(server, id) ? "write" : "nofile";
    }

    // ---- storage ----

    /** One stored rule; {@code files} are the recipe ids whose disabled files it owns (datapack outputs only). */
    private record Rule(String kind, String value, int count, long made, Set<String> files) {
        String key() {
            return kind + "|" + value;
        }

        JsonObject json() {
            JsonObject o = new JsonObject();
            o.addProperty("kind", kind);
            o.addProperty("value", value);
            o.addProperty("count", count);
            o.addProperty("made", made);

            if (!files.isEmpty()) {
                JsonArray f = new JsonArray();
                files.stream().sorted().forEach(f::add);
                o.add("files", f);
            }

            return o;
        }

        static Rule of(JsonObject o) {
            Set<String> files = new LinkedHashSet<>();

            if (o.has("files") && o.get("files").isJsonArray())
                for (JsonElement e : o.getAsJsonArray("files"))
                    files.add(e.getAsString());

            return new Rule(o.get("kind").getAsString(), o.get("value").getAsString(), o.has("count") ? o.get("count").getAsInt() : 0,
                    o.has("made") ? o.get("made").getAsLong() : 0, files);
        }
    }

    private static Path kubePath() {
        return FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("config").resolve(KUBE_RULES);
    }

    private static Path packPath(MinecraftServer server, DataWorkbench.Target target) {
        return target.packRoot(server).resolve(PACK_RULES);
    }

    private static List<Rule> read(Path p) {
        List<Rule> out = new ArrayList<>();

        if (!Files.isRegularFile(p))
            return out;

        try {
            JsonElement el = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));

            if (el.isJsonArray())
                for (JsonElement e : el.getAsJsonArray())
                    if (e.isJsonObject() && KINDS.contains(e.getAsJsonObject().get("kind").getAsString()))
                        out.add(Rule.of(e.getAsJsonObject()));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Data Workbench: {} is unreadable, ignoring it", p, e);
        }

        return out;
    }

    private static void write(Path p, List<Rule> rules) throws IOException {
        if (rules.isEmpty()) {
            Files.deleteIfExists(p);
            return;
        }

        JsonArray a = new JsonArray();
        rules.forEach(r -> a.add(r.json()));
        Files.createDirectories(p.getParent());
        Files.writeString(p, DataWorkbench.GSON.toJson(a) + "\n", StandardCharsets.UTF_8);
    }

    private static List<Rule> readPack(MinecraftServer server, DataWorkbench.Target target) {
        return read(packPath(server, target));
    }

    /** The KubeJS rules for the generated script ({@code kind}, {@code value}). */
    static JsonArray kubeRules() {
        JsonArray out = new JsonArray();

        for (Rule r : read(kubePath()))
            out.add(r.json());

        return out;
    }

    private static boolean isDisabledFile(Path file) {
        try {
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));

            if (!el.isJsonObject() || el.getAsJsonObject().size() != 1 || !el.getAsJsonObject().has(CONDITIONS))
                return false;

            JsonArray c = el.getAsJsonObject().getAsJsonArray(CONDITIONS);
            return c.size() == 1 && c.get(0).isJsonObject() && "neoforge:false".equals(c.get(0).getAsJsonObject().get("type").getAsString());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    // ---- add / delete / list ----

    /** Saves the rule; returns the message start ("Removal rule ... saved: n recipes"), or throws on a refusal. */
    public static String add(MinecraftServer server, DataWorkbench.Target target, String kind, String value) throws IOException {
        String problem = check(kind, value);

        if (problem != null)
            throw new IllegalArgumentException(problem);

        List<ResourceLocation> hits = match(server, kind, value);
        String key = kind + "|" + value;

        if (target == DataWorkbench.Target.KUBEJS) {
            List<Rule> rules = read(kubePath());

            if (rules.stream().anyMatch(r -> r.key().equals(key)))
                throw new IllegalArgumentException("That rule already exists.");

            rules.add(new Rule(kind, value, hits.size(), System.currentTimeMillis(), new LinkedHashSet<>()));
            write(kubePath(), rules);
            RecipeWorkbench.writeScript(RecipeWorkbench.readStore());
            return "Removal rule " + kind + " " + value + " saved (KubeJS): " + hits.size() + " recipe" + (hits.size() == 1 ? "" : "s");
        }

        List<Rule> rules = readPack(server, target);

        if (rules.stream().anyMatch(r -> r.key().equals(key)))
            throw new IllegalArgumentException("That rule already exists.");

        Set<String> files = new LinkedHashSet<>();
        List<ResourceLocation> toWrite = new ArrayList<>();
        int skipped = 0;

        for (ResourceLocation id : hits) {
            switch (planOne(server, target, id, rules)) {
                case "write" -> toWrite.add(id);
                case "share" -> files.add(id.toString());
                default -> skipped++;
            }
        }

        if (toWrite.size() > MAX_FILES)
            throw new IllegalArgumentException("That rule would write " + toWrite.size() + " files (at most " + MAX_FILES + ").");

        if (toWrite.isEmpty() && files.isEmpty())
            throw new IllegalArgumentException("Nothing a data file can remove: " + (hits.isEmpty() ? "no recipe matches." : "every hit was made by a script or code, or already has a file."));

        JsonObject off = disabled();

        for (ResourceLocation id : toWrite) {
            DataWorkbench.writeRecipe(server, target, id, off);
            files.add(id.toString());
        }

        rules.add(new Rule(kind, value, files.size(), System.currentTimeMillis(), files));
        write(packPath(server, target), rules);
        return "Removal rule " + kind + " " + value + " saved (" + target.label + "): " + files.size() + " recipe" + (files.size() == 1 ? "" : "s")
                + (skipped > 0 ? ", " + skipped + " skipped (made by a script or code, or a file is already there)" : "");
    }

    private static JsonObject disabled() {
        JsonObject off = new JsonObject();
        JsonArray conditions = new JsonArray();
        JsonObject never = new JsonObject();
        never.addProperty("type", "neoforge:false");
        conditions.add(never);
        off.add(CONDITIONS, conditions);
        return off;
    }

    /** Deletes the rule (and, for a datapack output, the disabled files only it owns); false when there was none. */
    public static boolean delete(MinecraftServer server, DataWorkbench.Target target, String kind, String value) throws IOException {
        String key = kind + "|" + value;

        if (target == DataWorkbench.Target.KUBEJS) {
            List<Rule> rules = read(kubePath());

            if (!rules.removeIf(r -> r.key().equals(key)))
                return false;

            write(kubePath(), rules);
            RecipeWorkbench.writeScript(RecipeWorkbench.readStore());
            return true;
        }

        List<Rule> rules = readPack(server, target);
        Rule gone = rules.stream().filter(r -> r.key().equals(key)).findFirst().orElse(null);

        if (gone == null)
            return false;

        rules.remove(gone);
        Set<String> stillOwned = new HashSet<>();
        rules.forEach(r -> stillOwned.addAll(r.files));

        for (String id : gone.files) {
            ResourceLocation rl = ResourceLocation.tryParse(id);

            if (rl == null || stillOwned.contains(id))
                continue;

            Path file = DataWorkbench.recipeFile(server, target, rl);

            // Only a file that is still the plain disabled file this rule wrote; anything else was changed by someone.
            if (Files.isRegularFile(file) && isDisabledFile(file))
                Files.delete(file);
        }

        write(packPath(server, target), rules);
        return true;
    }

    /** Every rule in every available output. */
    public static JsonArray list(MinecraftServer server) {
        JsonArray out = new JsonArray();

        for (DataWorkbench.Target t : DataWorkbench.Target.values()) {
            if (!t.available())
                continue;

            for (Rule r : t == DataWorkbench.Target.KUBEJS ? read(kubePath()) : readPack(server, t)) {
                JsonObject o = r.json();
                o.remove("files");
                o.addProperty("files", r.files.size());
                o.addProperty("target", t.id);
                o.addProperty("targetLabel", t.label);
                out.add(o);
            }
        }

        return out;
    }

    // ---- templates ----

    /** Every recipe serializer with its live recipe count; {@code special} = only code-defined recipes (no data). */
    public static JsonObject types(MinecraftServer server) {
        Map<String, int[]> counts = new TreeMap<>();
        Map<String, Boolean> special = new HashMap<>();

        for (ResourceLocation key : BuiltInRegistries.RECIPE_SERIALIZER.keySet())
            counts.put(key.toString(), new int[1]);

        for (RecipeHolder<?> h : server.getRecipeManager().getRecipes()) {
            ResourceLocation key = BuiltInRegistries.RECIPE_SERIALIZER.getKey(h.value().getSerializer());

            if (key == null)
                continue;

            counts.computeIfAbsent(key.toString(), k -> new int[1])[0]++;
            special.merge(key.toString(), h.value().isSpecial(), Boolean::logicalAnd);
        }

        JsonArray rows = new JsonArray();

        for (var e : counts.entrySet()) {
            JsonObject row = new JsonObject();
            row.addProperty("type", e.getKey());
            row.addProperty("count", e.getValue()[0]);

            if (special.getOrDefault(e.getKey(), false))
                row.addProperty("special", true);

            rows.add(row);
        }

        JsonObject out = new JsonObject();
        out.addProperty("op", "types");
        out.add("types", rows);
        return out;
    }

    /**
     * A copy of an existing recipe of {@code type} ({@code from} when it is one, else the first by id) plus a free id
     * for it under {@code kubejs:workbench/}, and up to {@link #SAMPLE_CAP} other recipes of the type to copy instead.
     */
    public static JsonObject template(MinecraftServer server, String type, String from) {
        JsonObject out = new JsonObject();
        out.addProperty("op", "template");
        out.addProperty("type", type);
        List<RecipeHolder<?>> all = new ArrayList<>();

        for (RecipeHolder<?> h : server.getRecipeManager().getRecipes()) {
            ResourceLocation key = BuiltInRegistries.RECIPE_SERIALIZER.getKey(h.value().getSerializer());

            if (key != null && key.toString().equals(type) && !h.value().isSpecial())
                all.add(h);
        }

        all.sort(Comparator.comparing(h -> h.id().toString()));
        JsonArray samples = new JsonArray();
        all.stream().limit(SAMPLE_CAP).forEach(h -> samples.add(h.id().toString()));
        out.add("samples", samples);
        out.addProperty("total", all.size());

        if (all.isEmpty()) {
            out.addProperty("error", "No recipe of this type to copy (it only has code-made recipes, or none).");
            return out;
        }

        RecipeHolder<?> pick = all.stream().filter(h -> h.id().toString().equals(from)).findFirst().orElse(all.get(0));
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var json = Recipe.CODEC.encodeStart(ops, pick.value()).result();

        if (json.isEmpty() || !json.get().isJsonObject()) {
            out.addProperty("error", "Could not encode " + pick.id() + " as JSON.");
            return out;
        }

        out.addProperty("from", pick.id().toString());
        out.add("recipe", json.get());
        String path = pick.id().getPath();
        String base = "workbench/" + path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT) + "_copy";
        String id = "kubejs:" + base;

        for (int n = 2; server.getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent(); n++)
            id = "kubejs:" + base + "_" + n;

        out.addProperty("newId", id);
        return out;
    }
}
