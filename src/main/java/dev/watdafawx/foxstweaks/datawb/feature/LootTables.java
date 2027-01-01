package dev.watdafawx.foxstweaks.datawb.feature;

import java.io.IOException;
import java.io.Reader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.datawb.DataWorkbench;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.ValidationContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.fml.loading.FMLPaths;
import dev.watdafawx.foxstweaks.TextMatch;
import net.neoforged.fml.ModList;

/**
 * Loot tables for the Data Workbench: listing and searching what the server has, reading a table's source JSON, and
 * writing or removing our override file. An edit starts from the file the game reads (not the decoded table), so keys
 * the editor does not show survive and pools added at load time are not written twice. Our files carry {@link #MARK}.
 */
final class LootTables {
    static final String MARK = "foxstweaks_workbench";
    static final String DIR = "loot_table";
    /** A table bigger than this does not fit a request. */
    static final int MAX_TEXT = 200_000;
    private static final int PAGE = 100;
    private static final int MAX_EXTRA = 200;
    private static final Logger LOG = LogUtils.getLogger();

    private record Info(ResourceLocation id, String cat, String hay) {
    }

    /** Everything derived from one set of loaded tables; dropped on reload. */
    private static final class Cache {
        final WeakReference<Object> registry;
        List<Info> all;
        /** Ids of the tables that have a file of ours in any output. */
        Set<ResourceLocation> ours;
        Map<ResourceLocation, List<ResourceLocation>> byItem, byTag, referrers;

        Cache(Object registry) {
            this.registry = new WeakReference<>(registry);
        }
    }

    private static Cache cache;

    private LootTables() {
    }

    static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
    }

    static int number(JsonObject o, String key, int def) {
        try {
            return o.has(key) ? o.get(key).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    static RegistryOps<JsonElement> ops(MinecraftServer server) {
        return server.reloadableRegistries().get().createSerializationContext(JsonOps.INSTANCE);
    }

    private static Cache cache(MinecraftServer server) {
        Object registry = server.reloadableRegistries().get();

        if (cache == null || cache.registry.get() != registry)
            cache = new Cache(registry);

        return cache;
    }

    static ResourceKey<LootTable> key(ResourceLocation id) {
        return ResourceKey.create(Registries.LOOT_TABLE, id);
    }

    /** The loaded table, or null when the server has none of this id. */
    static LootTable live(MinecraftServer server, ResourceLocation id) {
        return server.reloadableRegistries().get().registryOrThrow(Registries.LOOT_TABLE).getOptional(key(id)).orElse(null);
    }

    static JsonObject encode(MinecraftServer server, LootTable table) {
        var result = LootTable.DIRECT_CODEC.encodeStart(ops(server), table).result();
        return result.isPresent() && result.get().isJsonObject() ? result.get().getAsJsonObject() : null;
    }

    // ---- listing ----

    private static String category(LootTable table, ResourceLocation id) {
        var set = table.getParamSet();
        String path = id.getPath();

        if (set == LootContextParamSets.ENTITY || path.startsWith("entities/"))
            return "entities";

        if (set == LootContextParamSets.BLOCK || path.startsWith("blocks/"))
            return "blocks";

        if (set == LootContextParamSets.CHEST || path.startsWith("chests/"))
            return "chests";

        return "other";
    }

    private static List<Info> all(MinecraftServer server) {
        Cache c = cache(server);

        if (c.all != null)
            return c.all;

        List<Info> out = new ArrayList<>();
        server.reloadableRegistries().get().registryOrThrow(Registries.LOOT_TABLE).holders().forEach(h -> {
            ResourceLocation id = h.key().location();

            if (id.toString().equals("minecraft:empty"))
                return;

            String mod = id.getNamespace().equals("minecraft") ? ""
                    : ModList.get().getModContainerById(id.getNamespace()).map(m -> m.getModInfo().getDisplayName()).orElse("");
            String hay = TextMatch.fold(id + " " + id.toString().replaceAll("[_:/.\\-]+", " ") + " " + mod);
            out.add(new Info(id, category(h.value(), id), hay));
        });
        out.sort(Comparator.comparing(i -> i.id().toString()));
        c.all = out;
        return out;
    }

    /** The data folder of an output. */
    private static Path dataRoot(MinecraftServer server, DataWorkbench.Target target) {
        return file(server, target, ResourceLocation.fromNamespaceAndPath("x", "y")).getParent().getParent().getParent();
    }

    static Path file(MinecraftServer server, DataWorkbench.Target target, ResourceLocation id) {
        return DataWorkbench.dataFile(server, target, DIR, id);
    }

    static boolean isOurs(Path file) {
        JsonObject json = read(file);
        return json != null && flag(json, MARK);
    }

    private static JsonObject read(Path file) {
        try {
            JsonElement e = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    private static Set<ResourceLocation> ours(MinecraftServer server) {
        Cache c = cache(server);

        if (c.ours != null)
            return c.ours;

        Set<ResourceLocation> out = new HashSet<>();

        for (var target : DataWorkbench.Target.values()) {
            if (!target.available())
                continue;

            Path root = dataRoot(server, target);

            if (!Files.isDirectory(root))
                continue;

            try (var namespaces = Files.list(root)) {
                for (Path ns : namespaces.filter(Files::isDirectory).toList()) {
                    Path dir = ns.resolve(DIR);

                    if (!Files.isDirectory(dir))
                        continue;

                    try (var walk = Files.walk(dir)) {
                        for (Path f : walk.filter(f -> f.toString().endsWith(".json")).toList()) {
                            if (!isOurs(f))
                                continue;

                            String path = dir.relativize(f).toString().replace('\\', '/');
                            var id = ResourceLocation.tryBuild(ns.getFileName().toString(), path.substring(0, path.length() - 5));

                            if (id != null)
                                out.add(id);
                        }
                    }
                }
            } catch (IOException e) {
                LOG.error("Data Workbench: could not scan {} for loot tables", target.id, e);
            }
        }

        c.ours = out;
        return out;
    }

    static void list(FeatureContext ctx) {
        var server = ctx.player().server;
        JsonObject body = ctx.body();
        String query = text(body, "query").trim().toLowerCase(Locale.ROOT);
        String cat = text(body, "cat").isEmpty() ? "all" : text(body, "cat");
        String drops = text(body, "drops");
        boolean suggest = flag(body, "suggest");
        int offset = Math.max(0, number(body, "offset", 0));
        String[] words = TextMatch.words(query);
        // Ids the client matched by their translated names (the server has no mod language).
        Set<String> extra = new HashSet<>();

        if (body.has("extra") && body.get("extra").isJsonArray())
            for (JsonElement e : body.getAsJsonArray("extra")) {
                if (extra.size() >= MAX_EXTRA)
                    break;

                extra.add(e.getAsString());
            }

        ResourceLocation dropItem = drops.isEmpty() ? null : ResourceLocation.tryParse(drops);
        Set<ResourceLocation> dropping = dropItem == null ? null : dropping(server, dropItem);
        Set<ResourceLocation> ours = ours(server);
        List<Info> matches = new ArrayList<>();

        for (Info info : all(server)) {
            if (dropping != null && !dropping.contains(info.id()))
                continue;

            if (cat.equals("edited") ? !ours.contains(info.id()) : !cat.equals("all") && !cat.equals(info.cat()))
                continue;

            boolean hit = true;

            for (String w : words)
                hit &= info.hay().contains(w);

            if (hit || words.length > 0 && extra.contains(info.id().toString()))
                matches.add(info);
        }

        // The closest names first: "cow" before "mooshroom cow parts".
        if (words.length > 0)
            matches.sort(Comparator.<Info>comparingInt(i -> rank(i, query, extra)).thenComparing(i -> i.id().toString()));

        JsonArray rows = new JsonArray();
        int limit = suggest ? 6 : PAGE;

        for (int i = offset; i < matches.size() && i < offset + limit; i++) {
            Info info = matches.get(i);
            JsonObject row = new JsonObject();
            row.addProperty("id", info.id().toString());
            row.addProperty("cat", info.cat());

            if (ours.contains(info.id()))
                row.addProperty("ours", true);

            rows.add(row);
        }

        JsonObject out = new JsonObject();
        out.addProperty("op", "list");
        out.add("rows", rows);
        out.addProperty("total", matches.size());
        out.addProperty("offset", offset);
        out.addProperty("query", text(body, "query"));
        out.addProperty("cat", cat);
        out.addProperty("drops", drops);
        out.addProperty("suggest", suggest);
        DataWorkbench.addTargets(out);
        ctx.reply(out);
    }

    private static int rank(Info info, String query, Set<String> extra) {
        String path = info.id().getPath();
        String last = path.substring(path.lastIndexOf('/') + 1);
        String under = query.replace(' ', '_');

        if (last.equals(under) || info.id().toString().equals(query))
            return 0;

        if (extra.contains(info.id().toString()))
            return 1;

        return last.startsWith(under) ? 2 : 3;
    }

    // ---- which tables drop an item ----

    private static void index(MinecraftServer server) {
        Cache c = cache(server);

        if (c.byItem != null)
            return;

        c.byItem = new HashMap<>();
        c.byTag = new HashMap<>();
        c.referrers = new HashMap<>();

        for (Info info : all(server)) {
            LootTable table = live(server, info.id());

            if (table == null)
                continue;

            try {
                JsonObject json = encode(server, table);

                if (json != null)
                    walk(json, info.id(), c);
            } catch (RuntimeException e) {
                LOG.debug("Data Workbench: could not read loot table {}", info.id(), e);
            }
        }
    }

    private static void walk(JsonElement element, ResourceLocation table, Cache c) {
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray())
                walk(e, table, c);

            return;
        }

        if (!element.isJsonObject())
            return;

        JsonObject o = element.getAsJsonObject();
        String type = text(o, "type").replace("minecraft:", "");

        switch (type) {
            case "item" -> add(c.byItem, text(o, "name"), table);
            case "tag" -> add(c.byTag, text(o, "name"), table);
            case "loot_table" -> add(c.referrers, text(o, "value"), table);
            default -> {
            }
        }

        for (var e : o.entrySet())
            walk(e.getValue(), table, c);
    }

    private static void add(Map<ResourceLocation, List<ResourceLocation>> map, String key, ResourceLocation table) {
        ResourceLocation id = key.isEmpty() ? null : ResourceLocation.tryParse(key);

        if (id != null)
            map.computeIfAbsent(id, k -> new ArrayList<>()).add(table);
    }

    /** Tables with an entry for the item, directly, through a tag, or through a table they pull in. */
    private static Set<ResourceLocation> dropping(MinecraftServer server, ResourceLocation itemId) {
        index(server);
        Cache c = cache(server);
        Set<ResourceLocation> found = new LinkedHashSet<>(c.byItem.getOrDefault(itemId, List.of()));
        BuiltInRegistries.ITEM.getOptional(itemId).ifPresent(item -> item.builtInRegistryHolder().tags()
                .forEach(tag -> found.addAll(c.byTag.getOrDefault(tag.location(), List.of()))));
        var queue = new ArrayDeque<>(found);

        while (!queue.isEmpty())
            for (ResourceLocation parent : c.referrers.getOrDefault(queue.poll(), List.of()))
                if (found.add(parent))
                    queue.add(parent);

        return found;
    }

    // ---- one table ----

    private static ResourceLocation id(FeatureContext ctx) {
        ResourceLocation id = ResourceLocation.tryParse(text(ctx.body(), "id"));

        if (id == null || id.getPath().isEmpty())
            throw new IllegalArgumentException("Not a loot table id: " + text(ctx.body(), "id"));

        return id;
    }

    /** The resource the game loads for this table (the top pack's file), or null when it only exists in code. */
    private static Resource resource(MinecraftServer server, ResourceLocation id) {
        var rl = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), DIR + "/" + id.getPath() + ".json");
        return server.getResourceManager().getResource(rl).orElse(null);
    }

    private static JsonObject read(Resource resource) {
        try (Reader reader = resource.openAsReader()) {
            JsonElement e = JsonParser.parseReader(reader);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    /** Our file for this table, the picked output's first; null when there is none. */
    private static Path ourFile(MinecraftServer server, DataWorkbench.Target picked, ResourceLocation id) {
        List<DataWorkbench.Target> targets = new ArrayList<>(List.of(picked));
        targets.addAll(List.of(DataWorkbench.Target.values()));

        for (var target : targets) {
            if (!target.available())
                continue;

            Path f = file(server, target, id);

            if (Files.isRegularFile(f) && isOurs(f))
                return f;
        }

        return null;
    }

    private static int pools(JsonObject table) {
        return table.has("pools") && table.get("pools").isJsonArray() ? table.getAsJsonArray("pools").size() : 0;
    }

    static void get(FeatureContext ctx) {
        var server = ctx.player().server;
        ResourceLocation id = id(ctx);
        LootTable live = live(server, id);
        Resource resource = resource(server, id);
        Path mine = ourFile(server, ctx.target(), id);
        JsonObject used = resource == null ? null : read(resource);
        JsonObject table = mine != null ? read(mine) : used;
        JsonArray warnings = new JsonArray();
        String source = "file";

        if (table == null && live != null) {
            table = encode(server, live);
            source = "code";
            warnings.add("Made in code (no file). Saving writes a file that replaces it.");
        }

        if (table == null) {
            ctx.message(false, "The server has no loot table " + id + ".");
            return;
        }

        if (mine != null && !table.equals(used))
            warnings.add("Not what the game uses right now: reload, or another pack's file wins.");

        // Only against an untouched file: an edit of ours that is not reloaded yet would count as "added".
        if (live != null && used != null && mine == null) {
            JsonObject now = encode(server, live);
            int added = now == null ? 0 : pools(now) - pools(used);

            if (added > 0)
                warnings.add(added + (added == 1 ? " pool is" : " pools are") + " added by a mod or script when data loads (not shown here).");
        }

        if (table.has("neoforge:conditions"))
            warnings.add("This file has load conditions; they are kept.");

        JsonObject shown = table.deepCopy();
        shown.remove(MARK);

        if (shown.toString().length() > MAX_TEXT) {
            ctx.message(false, "This table is too large to edit in game.");
            return;
        }

        JsonObject out = new JsonObject();
        out.addProperty("op", "table");
        out.addProperty("id", id.toString());
        out.add("table", shown);
        out.addProperty("source", source);
        out.addProperty("pack", resource == null ? "" : resource.sourcePackId());
        out.addProperty("ours", mine != null);
        out.add("warnings", warnings);
        DataWorkbench.addTargets(out);
        ctx.reply(out);
    }

    // ---- validation and writing ----

    /** The decoded table, or why it cannot be saved, plus things that load but look wrong. */
    record Checked(LootTable table, String error, List<String> warnings) {
    }

    static Checked check(MinecraftServer server, JsonObject json) {
        var ops = ops(server);

        if (json.has("type") && LootContextParamSets.CODEC.parse(ops, json.get("type")).error().isPresent())
            return new Checked(null, "Unknown table type " + json.get("type"), List.of());

        var result = LootTable.DIRECT_CODEC.parse(ops, json);

        if (result.error().isPresent())
            return new Checked(null, shorten(result.error().get().message()), List.of());

        LootTable table = result.result().orElse(null);

        if (table == null)
            return new Checked(null, "Not a loot table.", List.of());

        List<String> warnings = new ArrayList<>();
        var problems = new ProblemReporter.Collector();
        table.validate(new ValidationContext(problems, table.getParamSet(), server.reloadableRegistries().lookup()));
        problems.get().forEach((where, what) -> warnings.add(what));
        unknownTags(json, warnings);
        return new Checked(table, null, warnings);
    }

    private static final Pattern UNKNOWN = Pattern.compile("Unknown registry key in ResourceKey\\[minecraft:root / [a-z0-9_.\\-]+:([a-z0-9_./\\-]+)\\]: ");

    /** The codec's "Unknown registry key in ResourceKey[minecraft:root / minecraft:item]: x" as "Unknown item: x". */
    private static String shorten(String message) {
        String s = UNKNOWN.matcher(message).replaceAll("Unknown $1: ");
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    private static void unknownTags(JsonElement element, List<String> warnings) {
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> unknownTags(e, warnings));
            return;
        }

        if (!element.isJsonObject())
            return;

        JsonObject o = element.getAsJsonObject();

        if (text(o, "type").replace("minecraft:", "").equals("tag")) {
            ResourceLocation tag = ResourceLocation.tryParse(text(o, "name"));

            if (tag != null && BuiltInRegistries.ITEM.getTag(TagKey.<Item>create(Registries.ITEM, tag)).isEmpty())
                warnings.add("No item has the tag #" + tag);
        }

        o.entrySet().forEach(e -> unknownTags(e.getValue(), warnings));
    }

    private static String display(Path file) {
        Path game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        Path abs = file.toAbsolutePath().normalize();
        return abs.startsWith(game) ? game.relativize(abs).toString().replace('\\', '/') : abs.getFileName().toString();
    }

    private static Path backup(Path file) {
        return file.resolveSibling(file.getFileName() + ".bak");
    }

    static void save(FeatureContext ctx) throws IOException {
        var server = ctx.player().server;
        JsonObject body = ctx.body();
        ResourceLocation id = id(ctx);
        var target = ctx.target();

        if (!body.has("table") || !body.get("table").isJsonObject()) {
            ctx.message(false, "Nothing saved: no table.");
            return;
        }

        JsonObject table = body.getAsJsonObject("table").deepCopy();
        table.remove(MARK);
        Checked checked = check(server, table);

        if (checked.error() != null) {
            ctx.message(false, "Nothing saved, the table does not load: " + checked.error());
            return;
        }

        Path file = file(server, target, id);
        boolean foreign = Files.isRegularFile(file) && !isOurs(file);

        if (foreign && !flag(body, "overwrite")) {
            JsonObject out = new JsonObject();
            out.addProperty("op", "confirm");
            out.addProperty("id", id.toString());
            out.addProperty("ok", false);
            out.addProperty("message", display(file) + " was not written by the workbench. Press Replace to overwrite it (a copy is kept).");
            ctx.reply(out);
            return;
        }

        if (foreign)
            Files.copy(file, backup(file), StandardCopyOption.REPLACE_EXISTING);

        table.addProperty(MARK, true);
        DataWorkbench.writeData(server, target, DIR, id, table);
        cache(server).ours = null;
        String warning = checked.warnings().isEmpty() ? "" : " Warning: " + shorten(checked.warnings().get(0));
        ctx.afterWrite((ok, tail) -> {
            // A reload that was skipped leaves the old table loaded; only a real one can tell whether our file won.
            Resource now = resource(server, id);
            boolean shadowed = ok && !tail.contains("not reloaded") && (now == null || !table.equals(read(now)));
            saved(ctx, id, ok, "Saved " + id + tail + "." + (shadowed ? " But another pack's file wins over it!" : "") + warning);
        });
    }

    static void undo(FeatureContext ctx) throws IOException {
        var server = ctx.player().server;
        ResourceLocation id = id(ctx);
        int removed = 0;
        boolean restored = false;

        for (var target : DataWorkbench.Target.values()) {
            if (!target.available())
                continue;

            Path file = file(server, target, id);

            if (!Files.isRegularFile(file) || !isOurs(file))
                continue;

            Files.delete(file);
            removed++;

            if (Files.isRegularFile(backup(file))) {
                Files.move(backup(file), file);
                restored = true;
            }
        }

        if (removed == 0) {
            ctx.message(false, "The workbench has no file for " + id + ".");
            return;
        }

        cache(server).ours = null;
        String what = restored ? "Put back the file that was there before for " : "Removed our file for ";
        ctx.afterWrite((ok, tail) -> saved(ctx, id, ok, what + id + tail + "."));
    }

    private static void saved(FeatureContext ctx, ResourceLocation id, boolean ok, String message) {
        JsonObject out = new JsonObject();
        out.addProperty("op", "saved");
        out.addProperty("id", id.toString());
        out.addProperty("ok", ok);
        out.addProperty("message", message);
        ctx.reply(out);
    }
}
