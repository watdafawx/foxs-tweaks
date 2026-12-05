package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.conditions.ConditionalOps;
import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * Recipe files that fail to load: the top pack's file for an id with no live recipe whose conditions pass but which
 * does not decode. Each one gets fix suggestions, every one checked by decoding the result:
 * <ul>
 * <li>{@code repair}: rename {@code item}/{@code fluid} to {@code id} in the exact objects the error names (the
 * 1.20 to 1.21 stack format), and swap an unknown id for the closest registered one; repeated while the error
 * changes, offered only when the result loads;</li>
 * <li>{@code mod}: a {@code neoforge:mod_loaded} condition per namespace that is not a loaded mod, so the recipe is
 * skipped quietly (it can never load without that mod anyway);</li>
 * <li>{@code disable}: a {@code neoforge:false} condition.</li>
 * </ul>
 * A fix is a data file at the same id in the chosen output, which wins over the broken one. Nothing from the client
 * is ever written: the server rebuilds the fix from the file.
 */
public final class BrokenRecipes {
    private static final String CONDITIONS = "neoforge:conditions";
    private static final int ROUNDS = 6;
    private static final int LIST_CAP = 500;
    private static final Pattern UNKNOWN = Pattern.compile(
            "Unknown registry key in ResourceKey\\[minecraft:root / ([a-z0-9_.\\-]+:[a-z0-9_./\\-]+)\\]: ([a-z0-9_.\\-]+:[a-z0-9_./\\-]+)");
    private static final Pattern NO_KEY = Pattern.compile("No key (id|count|amount) in MapLike\\[");
    private static final Pattern ID_TEXT = Pattern.compile("^([a-z0-9_.\\-]+):([a-z0-9_./\\-]+)$");
    private static final Set<String> SHARED_NAMESPACES = Set.of("minecraft", "c", "neoforge", "forge", "common");
    private static final List<String> STACK_KEYS = List.of("item", "fluid", "FluidName", "name");

    private static RecipeManager scannedFor;
    private static Map<ResourceLocation, Broken> broken = Map.of();

    public record Fix(String kind, String label, JsonObject json) {
    }

    public record Broken(ResourceLocation id, String source, String type, String error, JsonObject file, List<Fix> fixes) {
        Fix best() {
            for (Fix f : fixes)
                if (!f.kind.equals("disable"))
                    return f;

            return null;
        }
    }

    private BrokenRecipes() {
    }

    // ---- scan ----

    /** Every broken recipe, sorted by id. Built once per recipe manager, i.e. once per reload. */
    public static Map<ResourceLocation, Broken> scan(MinecraftServer server) {
        RecipeManager manager = server.getRecipeManager();

        if (manager == scannedFor)
            return broken;

        Map<ResourceLocation, Resource> files = new TreeMap<>(java.util.Comparator.comparing(ResourceLocation::toString));
        server.getResourceManager().listResources("recipe", rl -> rl.getPath().endsWith(".json")).forEach((rl, res) -> {
            String path = rl.getPath().substring("recipe/".length(), rl.getPath().length() - ".json".length());

            if (!path.startsWith("_") && !path.contains("/_"))
                files.put(ResourceLocation.fromNamespaceAndPath(rl.getNamespace(), path), res);
        });

        ConditionalOps<JsonElement> ops = ops(server);
        Map<ResourceLocation, Broken> found = new LinkedHashMap<>();

        for (var e : files.entrySet()) {
            ResourceLocation id = e.getKey();

            if (manager.byKey(id).isPresent())
                continue;

            JsonElement parsed;

            try (Reader reader = e.getValue().openAsReader()) {
                parsed = JsonParser.parseReader(reader);
            } catch (IOException | RuntimeException ex) {
                found.put(id, new Broken(id, e.getValue().sourcePackId(), "?", "Not valid JSON: " + ex.getMessage(), null,
                        List.of(disable())));
                continue;
            }

            if (!parsed.isJsonObject()) {
                found.put(id, new Broken(id, e.getValue().sourcePackId(), "?", "Not a JSON object", null, List.of(disable())));
                continue;
            }

            JsonObject json = parsed.getAsJsonObject();

            if (bookshelfOff(json))
                continue; // Bookshelf's own load conditions (Botany Pots' compat crops) said no: not a fault.

            String error = check(ops, json);

            if (error == null)
                continue; // Loads (or its conditions are off): a script removed it, which is not a fault.

            String type = json.has("type") && json.get("type").isJsonPrimitive() ? json.get("type").getAsString() : "?";
            found.put(id, new Broken(id, e.getValue().sourcePackId(), type, error, json, fixes(server, ops, json, error)));
        }

        broken = found;
        scannedFor = manager;
        return broken;
    }

    private static java.lang.reflect.Method bookshelfCanLoad;
    private static boolean bookshelfLooked;

    /**
     * True when the file carries Bookshelf's {@code bookshelf:load_conditions} and they fail. Bookshelf drops such
     * files before NeoForge decodes them, silently, so without this every Botany Pots compat crop for a mod that is
     * not installed would look broken. Asked through Bookshelf's own {@code LoadConditions.canLoad}, by reflection
     * (no compile dependency); if that cannot be reached the file is treated as switched off.
     */
    private static boolean bookshelfOff(JsonObject json) {
        if (!json.has("bookshelf:load_conditions") || !ModList.get().isLoaded("bookshelf"))
            return false;

        try {
            if (!bookshelfLooked) {
                bookshelfLooked = true;
                bookshelfCanLoad = Class.forName("net.darkhax.bookshelf.common.api.data.conditions.LoadConditions")
                        .getMethod("canLoad", JsonObject.class);
            }

            return bookshelfCanLoad == null || !(boolean) bookshelfCanLoad.invoke(null, json);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /** Recipe codec ops with a condition context built from the live registries' tags. */
    private static ConditionalOps<JsonElement> ops(MinecraftServer server) {
        var access = server.registryAccess();
        Map<ResourceKey<?>, Map<ResourceLocation, Collection<?>>> cache = new HashMap<>();
        ICondition.IContext context = new ICondition.IContext() {
            @Override
            @SuppressWarnings({"unchecked", "rawtypes"})
            public <T> Map<ResourceLocation, Collection<Holder<T>>> getAllTags(ResourceKey<? extends Registry<T>> key) {
                return (Map) cache.computeIfAbsent(key, k -> {
                    Map<ResourceLocation, Collection<?>> out = new HashMap<>();
                    access.registry(key).ifPresent(r -> r.getTags().forEach(p -> out.put(p.getFirst().location(), p.getSecond().stream().toList())));
                    return out;
                });
            }
        };
        RegistryOps<JsonElement> base = access.createSerializationContext(JsonOps.INSTANCE);
        return new ConditionalOps<>(base, context);
    }

    /** Null when the JSON loads or its conditions are off, else the decode error. */
    private static String check(ConditionalOps<JsonElement> ops, JsonObject json) {
        try {
            DataResult<? extends Optional<?>> result = Recipe.CONDITIONAL_CODEC.parse(ops, json);
            return result.error().map(DataResult.Error::message).orElse(null);
        } catch (RuntimeException e) {
            return String.valueOf(e.getMessage());
        }
    }

    // ---- fixes ----

    private static Fix disable() {
        JsonObject off = new JsonObject();
        JsonArray conds = new JsonArray();
        JsonObject f = new JsonObject();
        f.addProperty("type", "neoforge:false");
        conds.add(f);
        off.add(CONDITIONS, conds);
        return new Fix("disable", "Disable it (neoforge:false)", off);
    }

    private static List<Fix> fixes(MinecraftServer server, ConditionalOps<JsonElement> ops, JsonObject json, String error) {
        List<Fix> out = new ArrayList<>();
        Fix repair = repair(server, ops, json, error);

        if (repair != null)
            out.add(repair);

        Set<String> missing = new LinkedHashSet<>();
        Matcher m = UNKNOWN.matcher(error);

        while (m.find()) {
            String ns = m.group(2).substring(0, m.group(2).indexOf(':'));

            if (!SHARED_NAMESPACES.contains(ns) && !ModList.get().isLoaded(ns))
                missing.add(ns);
        }

        collectNamespaces(json, missing);

        if (!missing.isEmpty()) {
            JsonObject guarded = json.deepCopy();
            JsonArray conds = guarded.has(CONDITIONS) && guarded.get(CONDITIONS).isJsonArray() ? guarded.getAsJsonArray(CONDITIONS) : new JsonArray();

            for (String ns : missing) {
                JsonObject c = new JsonObject();
                c.addProperty("type", "neoforge:mod_loaded");
                c.addProperty("modid", ns);
                conds.add(c);
            }

            guarded.add(CONDITIONS, conds);

            if (check(ops, guarded) == null)
                out.add(new Fix("mod", "Load only with " + String.join(", ", missing) + " (not installed)", guarded));
        }

        out.add(disable());
        return out;
    }

    /** Namespaces of id-looking strings that are not loaded mods (a type, an item, a fluid; tags are skipped). */
    private static void collectNamespaces(JsonElement el, Set<String> out) {
        if (el.isJsonObject()) {
            for (var e : el.getAsJsonObject().entrySet()) {
                if (e.getKey().equals(CONDITIONS) || e.getKey().equals("tag"))
                    continue;

                collectNamespaces(e.getValue(), out);
            }
        }
        else if (el.isJsonArray())
            el.getAsJsonArray().forEach(c -> collectNamespaces(c, out));
        else if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            Matcher m = ID_TEXT.matcher(el.getAsString());

            if (m.matches() && !SHARED_NAMESPACES.contains(m.group(1)) && !ModList.get().isLoaded(m.group(1)))
                out.add(m.group(1));
        }
    }

    /** Applies format fixes and id swaps while each one moves the error on; returns the result only if it loads. */
    private static Fix repair(MinecraftServer server, ConditionalOps<JsonElement> ops, JsonObject json, String error) {
        JsonObject work = json.deepCopy();
        List<String> changes = new ArrayList<>();
        String err = error;

        for (int round = 0; round < ROUNDS && err != null; round++) {
            String before = work.toString();

            if (!stackFormat(work, err, changes) && !swapId(server, work, err, changes))
                return null;

            if (work.toString().equals(before))
                return null;

            String next = check(ops, work);

            if (next != null && next.equals(err))
                return null;

            err = next;
        }

        if (err != null || changes.isEmpty())
            return null;

        return new Fix("repair", "Fix: " + String.join("; ", new LinkedHashSet<>(changes)), work);
    }

    /** "No key id in MapLike[{...}]": rename item/fluid/name to id in every object equal to the one named. */
    private static boolean stackFormat(JsonObject work, String err, List<String> changes) {
        Matcher m = NO_KEY.matcher(err);
        boolean any = false;

        while (m.find()) {
            String key = m.group(1);
            JsonObject target = mapLike(err, m.end());

            if (target == null)
                continue;

            String from = null;

            if (key.equals("id")) {
                for (String k : STACK_KEYS)
                    if (target.has(k) && target.get(k).isJsonPrimitive()) {
                        from = k;
                        break;
                    }
            }
            else if (key.equals("amount") && target.has("count"))
                from = "count";
            else if (key.equals("count") && target.has("amount"))
                from = "amount";

            if (from == null)
                continue;

            if (renameIn(work, target, from, key) > 0) {
                changes.add("\"" + from + "\" -> \"" + key + "\" (1.21 format)");
                any = true;
            }
        }

        return any;
    }

    /** The JSON object right after {@code MapLike[}, matched by braces (the error text closes it with {@code ]}). */
    private static JsonObject mapLike(String err, int start) {
        if (start >= err.length() || err.charAt(start) != '{')
            return null;

        int depth = 0;
        boolean quoted = false;

        for (int i = start; i < err.length(); i++) {
            char c = err.charAt(i);

            if (c == '"' && (i == 0 || err.charAt(i - 1) != '\\'))
                quoted = !quoted;
            else if (!quoted && c == '{')
                depth++;
            else if (!quoted && c == '}' && --depth == 0) {
                try {
                    JsonElement el = JsonParser.parseString(err.substring(start, i + 1));
                    return el.isJsonObject() ? el.getAsJsonObject() : null;
                } catch (RuntimeException e) {
                    return null;
                }
            }
        }

        return null;
    }

    private static int renameIn(JsonElement el, JsonObject target, String from, String to) {
        int n = 0;

        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();

            if (o.equals(target) && !o.has(to)) {
                // Keep key order: rebuild with the renamed key in place.
                List<Map.Entry<String, JsonElement>> entries = new ArrayList<>(o.entrySet());
                entries.forEach(e -> o.remove(e.getKey()));

                for (var e : entries)
                    o.add(e.getKey().equals(from) ? to : e.getKey(), e.getValue());

                return 1;
            }

            for (var e : o.entrySet())
                n += renameIn(e.getValue(), target, from, to);
        }
        else if (el.isJsonArray())
            for (JsonElement c : el.getAsJsonArray())
                n += renameIn(c, target, from, to);

        return n;
    }

    /** "Unknown registry key in ...: ns:path": swap it for the closest id in that registry, when one is close. */
    private static boolean swapId(MinecraftServer server, JsonObject work, String err, List<String> changes) {
        Matcher m = UNKNOWN.matcher(err);
        boolean any = false;

        while (m.find()) {
            ResourceLocation registry = ResourceLocation.tryParse(m.group(1));
            ResourceLocation wanted = ResourceLocation.tryParse(m.group(2));

            if (registry == null || wanted == null)
                continue;

            ResourceLocation best = closest(server, registry, wanted);

            if (best != null && replaceText(work, wanted.toString(), best.toString()) > 0) {
                changes.add(wanted + " -> " + best);
                any = true;
            }
        }

        return any;
    }

    /** Same path in another namespace first (a mod that moved), else a near spelling in the same namespace. */
    static ResourceLocation closest(MinecraftServer server, ResourceLocation registry, ResourceLocation wanted) {
        var reg = server.registryAccess().registry(ResourceKey.<Object>createRegistryKey(registry));

        if (reg.isEmpty())
            return null;

        ResourceLocation samePath = null;
        ResourceLocation near = null;
        int nearScore = Integer.MAX_VALUE;
        String path = wanted.getPath();
        int limit = Math.max(1, Math.min(3, path.length() / 4));

        for (ResourceLocation key : reg.get().keySet()) {
            if (key.getPath().equals(path) && !key.getNamespace().equals(wanted.getNamespace())) {
                if (samePath == null || key.getNamespace().compareTo(samePath.getNamespace()) < 0)
                    samePath = key;
            }
            else if (key.getNamespace().equals(wanted.getNamespace())) {
                int d = distance(path, key.getPath(), limit);

                if (d <= limit && (d < nearScore || (d == nearScore && key.compareTo(near) < 0))) {
                    near = key;
                    nearScore = d;
                }
            }
        }

        return samePath != null ? samePath : near;
    }

    /** Optimal string alignment (a swapped pair counts as one edit: "diamnod"), giving up (limit + 1) once a row is over the limit. */
    private static int distance(String a, String b, int limit) {
        if (Math.abs(a.length() - b.length()) > limit)
            return limit + 1;

        int[] prev2 = new int[b.length() + 1];
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];

        for (int j = 0; j <= b.length(); j++)
            prev[j] = j;

        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];

            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);

                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1))
                    cur[j] = Math.min(cur[j], prev2[j - 2] + 1);

                rowMin = Math.min(rowMin, cur[j]);
            }

            if (rowMin > limit)
                return limit + 1;

            int[] t = prev2;
            prev2 = prev;
            prev = cur;
            cur = t;
        }

        return prev[b.length()];
    }

    private static int replaceText(JsonElement el, String from, String to) {
        int n = 0;

        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();

            for (String k : new ArrayList<>(o.keySet())) {
                JsonElement v = o.get(k);

                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() && v.getAsString().equals(from)) {
                    o.add(k, new JsonPrimitive(to));
                    n++;
                }
                else
                    n += replaceText(v, from, to);
            }
        }
        else if (el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();

            for (int i = 0; i < a.size(); i++) {
                JsonElement v = a.get(i);

                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() && v.getAsString().equals(from)) {
                    a.set(i, new JsonPrimitive(to));
                    n++;
                }
                else
                    n += replaceText(v, from, to);
            }
        }

        return n;
    }

    // ---- replies and writing ----

    /** {@code kind: broken}: rows {id, source, type, error, fix (best label or empty), fixes (count)}. */
    public static JsonObject list(MinecraftServer server, String query) {
        Map<ResourceLocation, Broken> all = scan(server);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "broken");
        JsonArray rows = new JsonArray();
        int total = 0;
        int fixable = 0;

        out.addProperty("query", query == null ? "" : query.trim());

        for (Broken b : all.values()) {
            if (!matches(b, q))
                continue;

            total++;

            if (b.best() != null)
                fixable++;

            if (rows.size() >= LIST_CAP)
                continue;

            JsonObject row = new JsonObject();
            row.addProperty("id", b.id.toString());
            row.addProperty("source", b.source);
            row.addProperty("type", b.type);
            row.addProperty("error", shortError(b.error));
            Fix best = b.best();
            row.addProperty("fix", best == null ? "" : best.kind);
            row.addProperty("icon", icon(b.file));
            rows.add(row);
        }

        out.add("rows", rows);
        out.addProperty("total", total);
        out.addProperty("fixable", fixable);
        out.addProperty("all", all.size());
        return out;
    }

    /** {@code kind: brokenDetail}: the full error, the file and each fix with its JSON. */
    public static JsonObject detail(MinecraftServer server, ResourceLocation id) {
        Broken b = scan(server).get(id);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "brokenDetail");
        out.addProperty("id", id.toString());

        if (b == null) {
            out.addProperty("gone", true);
            return out;
        }

        out.addProperty("source", b.source);
        out.addProperty("type", b.type);
        out.addProperty("icon", icon(b.file));
        out.addProperty("error", b.error.length() > 4000 ? b.error.substring(0, 4000) + "..." : b.error);

        if (b.file != null)
            out.addProperty("file", DataWorkbench.GSON.toJson(b.file));

        JsonArray fixes = new JsonArray();

        for (Fix f : b.fixes) {
            JsonObject o = new JsonObject();
            o.addProperty("kind", f.kind);
            o.addProperty("label", f.label);
            o.addProperty("json", DataWorkbench.GSON.toJson(f.json));
            fixes.add(o);
        }

        out.add("fixes", fixes);
        out.add("files", DataWorkbench.filesFor(server, id));
        return out;
    }

    /**
     * An item to show for the recipe in the list: its result when that item exists, else the first existing item the
     * file names, else empty (the screen draws a placeholder). Broken files often name items of a missing mod, so the
     * result alone is frequently not there.
     */
    static String icon(JsonObject file) {
        if (file == null)
            return "";

        String found = file.has("result") ? firstItem(file.get("result")) : null;

        if (found == null)
            found = firstItem(file);

        return found == null ? "" : found;
    }

    private static String firstItem(JsonElement el) {
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            ResourceLocation rl = ResourceLocation.tryParse(el.getAsString());
            return rl != null && !rl.getPath().isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(rl)
                    && !rl.equals(ResourceLocation.withDefaultNamespace("air")) ? rl.toString() : null;
        }

        if (el.isJsonArray())
            for (JsonElement c : el.getAsJsonArray()) {
                String f = firstItem(c);

                if (f != null)
                    return f;
            }

        if (el.isJsonObject())
            for (var e : el.getAsJsonObject().entrySet()) {
                if (e.getKey().equals(CONDITIONS) || e.getKey().equals("type") || e.getKey().equals("tag"))
                    continue;

                String f = firstItem(e.getValue());

                if (f != null)
                    return f;
            }

        return null;
    }

    /** One line of the error: the part after the last "First:"/"Error parsing" wrapper, trimmed to fit a row. */
    static String shortError(String error) {
        String e = error.replace('\n', ' ');
        Matcher m = UNKNOWN.matcher(e);

        if (m.find())
            e = "Unknown " + m.group(1).replace("minecraft:", "") + ": " + m.group(2);
        else if (e.contains("No key ")) {
            int i = e.indexOf("No key ");
            e = e.substring(i);
        }

        return e.length() > 160 ? e.substring(0, 160) + "..." : e;
    }

    /** The fix of that kind for that id, rebuilt by the server; null when the id is no longer broken or has none. */
    public static Fix fixFor(MinecraftServer server, ResourceLocation id, String kind) {
        Broken b = scan(server).get(id);

        if (b == null)
            return null;

        if (kind == null || kind.isEmpty() || kind.equals("best"))
            return b.best();

        for (Fix f : b.fixes)
            if (f.kind.equals(kind))
                return f;

        return null;
    }

    /** Writes the fix at the recipe's own id. A file that is itself the broken one is kept as {@code .json.bak}. */
    public static void write(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id, Fix fix) throws IOException {
        Path file = DataWorkbench.recipeFile(server, target, id);

        if (Files.isRegularFile(file)) {
            Path bak = file.resolveSibling(file.getFileName() + ".bak");

            if (!Files.exists(bak))
                Files.copy(file, bak, StandardCopyOption.COPY_ATTRIBUTES);
        }

        DataWorkbench.writeRecipe(server, target, id, fix.json);
    }

    /** Ids broken now, in list order (for Fix all). */
    public static List<ResourceLocation> ids(MinecraftServer server, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<ResourceLocation> out = new ArrayList<>();

        for (Broken b : scan(server).values())
            if (matches(b, q))
                out.add(b.id);

        return out;
    }

    /** Every word of the (lower-case) query is in the id, pack or error; the screen filters its rows the same way. */
    private static boolean matches(Broken b, String q) {
        if (q.isBlank())
            return true;

        String hay = (b.id + " " + b.source + " " + b.error).toLowerCase(Locale.ROOT);

        for (String w : q.split("\\s+"))
            if (!w.isEmpty() && !hay.contains(w))
                return false;

        return true;
    }
}
