package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.tags.TagKey;

/**
 * The Tags tab: an in-game tag editor whose point is to unify items from different mods under one tag (four coffee
 * beans from four mods under {@code c:crops/coffee}), written as plain tag files, one per tag, at
 * {@code <ns>/tags/<registry>/<path>.json}. No script, no per-item file.
 *
 * <p>Item and block tags; the registry is a field everywhere (request, reply, file folder).
 * A file of ours carries {@link #MARKER}, so Undo never deletes a tag file somebody wrote by hand, and Save refuses to
 * merge into one. Removing a member another pack put in goes in the file's {@code remove} list (a NeoForge extension of
 * the tag format); removing one of ours just drops it from {@code values}.
 */
public final class TagWorkbench {
    private static final Logger LOG = LogUtils.getLogger();
    public static final String MARKER = "foxstweaks_workbench";
    public static final String REGISTRY_ITEM = "item";
    public static final String REGISTRY_BLOCK = "block";
    public static final int MAX_ROWS = 800;
    public static final int MAX_IDS = 200;
    public static final int MAX_SUGGEST = 30;
    private static final int MAX_MEMBER_ROWS = 400;
    /** Tags with more members than this say nothing about "the same thing" (c:foods and the like). */
    private static final int BIG_TAG = 60;
    private static final int SEED_CAP = 25;
    /** Words that say what form an item is in, not what it is: dropped from names unless nothing else is left. */
    private static final Set<String> GENERIC = Set.of("raw", "dried", "cooked", "roasted", "fresh", "ripe", "seed", "item", "food", "ingredient");
    /** Folders of the common tags a new tag is conventionally filed under ({@code c:crops/coffee}). */
    private static final Set<String> CATEGORIES = Set.of("crops", "seeds", "fruits", "vegetables", "berries", "nuts", "grains", "foods", "mushrooms",
            "flowers", "ingots", "nuggets", "dusts", "gems", "ores", "rods", "plates", "gears", "wires", "raw_materials", "dyes");

    private TagWorkbench() {
    }

    public static boolean supported(String registry) {
        return REGISTRY_ITEM.equals(registry) || REGISTRY_BLOCK.equals(registry);
    }

    // ---- registry access ----

    /** Item or block registry, as one type: entries are plain {@code Object}s so every method below serves both. */
    @SuppressWarnings("unchecked")
    private static Registry<Object> reg(String registry) {
        return (Registry<Object>) (Registry<?>) (REGISTRY_BLOCK.equals(registry) ? BuiltInRegistries.BLOCK : BuiltInRegistries.ITEM);
    }

    private static boolean isAir(Registry<Object> reg, Object o) {
        ResourceLocation k = reg.getKey(o);
        return k != null && k.getNamespace().equals("minecraft") && (k.getPath().equals("air") || k.getPath().equals("cave_air") || k.getPath().equals("void_air"));
    }

    static Object entry(Registry<Object> reg, ResourceLocation id) {
        if (id == null || !reg.containsKey(id))
            return null;

        Object o = reg.get(id);
        return isAir(reg, o) ? null : o;
    }

    /** True when {@code id} is a real (non-air) entry of the registry. */
    public static boolean exists(String registry, ResourceLocation id) {
        return entry(reg(registry), id) != null;
    }

    private static String id(Registry<Object> reg, Object o) {
        return reg.getKey(o).toString();
    }

    private static TagKey<Object> key(Registry<Object> reg, ResourceLocation tag) {
        return TagKey.create(reg.key(), tag);
    }

    static List<TagKey<Object>> tagsOf(Registry<Object> reg, Object o) {
        List<TagKey<Object>> out = new ArrayList<>();
        reg.wrapAsHolder(o).tags().forEach(out::add);
        return out;
    }

    /** True when some loaded pack defines this tag file. */
    private static boolean defined(MinecraftServer server, Registry<Object> reg, ResourceLocation tag) {
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(tag.getNamespace(), Registries.tagsDirPath(reg.key()) + "/" + tag.getPath() + ".json");
        return !server.getResourceManager().getResourceStack(file).isEmpty();
    }

    /**
     * True when a pack other than ours defines the tag. Read before our file is deleted: the resource manager lists
     * what the last reload found, so our own file still shows up there, and is told apart by its marker.
     */
    private static boolean foreignDefines(MinecraftServer server, Registry<Object> reg, ResourceLocation tag) {
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(tag.getNamespace(), Registries.tagsDirPath(reg.key()) + "/" + tag.getPath() + ".json");

        for (Resource r : server.getResourceManager().getResourceStack(file)) {
            try (Reader in = r.openAsReader()) {
                JsonElement el = JsonParser.parseReader(in);

                if (!el.isJsonObject() || !isOurs(el.getAsJsonObject()))
                    return true;
            } catch (IOException | RuntimeException e) {
                // Unreadable (our file, deleted since the reload): not a pack that defines the tag.
            }
        }

        return false;
    }

    /**
     * True when the live registry still holds a tag that no pack defines any more. A reload only rebinds tags it finds
     * in data, so a tag whose last file was deleted keeps its old members until restart (our Undo writes an empty
     * replacing file for a tag it created, see {@link #retire}).
     */
    private static boolean stale(MinecraftServer server, Registry<Object> reg, ResourceLocation tag) {
        return !defined(server, reg, tag);
    }

    /** Live members without the stale check (suggestion scoring has no server at hand). */
    private static List<Object> rawMembers(Registry<Object> reg, ResourceLocation tag) {
        List<Object> out = new ArrayList<>();
        reg.getTag(key(reg, tag)).ifPresent(set -> set.forEach(h -> out.add(h.value())));
        return out;
    }

    static List<Object> members(MinecraftServer server, Registry<Object> reg, ResourceLocation tag) {
        return stale(server, reg, tag) ? new ArrayList<>() : rawMembers(reg, tag);
    }

    /** Ids of the tag's live members (empty for a stale tag). */
    public static Set<ResourceLocation> memberIds(MinecraftServer server, String registry, ResourceLocation tag) {
        Registry<Object> reg = reg(registry);
        Set<ResourceLocation> out = new LinkedHashSet<>();

        for (Object o : members(server, reg, tag))
            out.add(reg.getKey(o));

        return out;
    }

    // ---- our files ----

    /** What one of our files says. {@code refs} are {@code ns:tag} references, {@code empty} a marker with nothing in it. */
    private record Own(DataWorkbench.Target target, Set<ResourceLocation> values, Set<ResourceLocation> remove, Set<String> refs, boolean empty) {
    }

    private static String dir(String registry) {
        return "tags/" + registry;
    }

    /** True for a plain {@code "ns:id"} entry: the only kind we add, remove or reorder. */
    private static boolean plain(JsonElement e) {
        return e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && !e.getAsString().startsWith("#") && ResourceLocation.tryParse(e.getAsString()) != null;
    }

    private static Set<ResourceLocation> ids(JsonObject json, String key) {
        Set<ResourceLocation> out = new LinkedHashSet<>();

        if (!json.has(key) || !json.get(key).isJsonArray())
            return out;

        for (JsonElement e : json.getAsJsonArray(key)) {
            String s = null;

            if (e.isJsonPrimitive())
                s = e.getAsString();
            else if (e.isJsonObject() && e.getAsJsonObject().has("id") && e.getAsJsonObject().get("id").isJsonPrimitive())
                s = e.getAsJsonObject().get("id").getAsString();

            ResourceLocation rl = s == null ? null : ResourceLocation.tryParse(s);

            if (rl != null)
                out.add(rl);
        }

        return out;
    }

    /** The {@code #ns:tag} entries of {@code values}, without the {@code #}. */
    private static Set<String> refs(JsonObject json) {
        Set<String> out = new LinkedHashSet<>();

        if (json.has("values") && json.get("values").isJsonArray())
            for (JsonElement e : json.getAsJsonArray("values"))
                if (e.isJsonPrimitive() && e.getAsString().startsWith("#"))
                    out.add(e.getAsString().substring(1));

        return out;
    }

    private static boolean nothingIn(JsonObject json) {
        return (!json.has("values") || !json.get("values").isJsonArray() || json.getAsJsonArray("values").isEmpty())
                && (!json.has("remove") || !json.get("remove").isJsonArray() || json.getAsJsonArray("remove").isEmpty());
    }

    private static JsonObject readFile(Path file) {
        try {
            var el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (IOException | RuntimeException e) {
            return new JsonObject();
        }
    }

    private static boolean isOurs(JsonObject json) {
        return json.has(MARKER) && json.get(MARKER).isJsonPrimitive() && json.get(MARKER).getAsBoolean();
    }

    /** Every tag file of ours across the available outputs, by tag id. */
    private static Map<ResourceLocation, List<Own>> ours(MinecraftServer server, String registry) {
        Map<ResourceLocation, List<Own>> out = new HashMap<>();

        for (DataWorkbench.Target t : DataWorkbench.Target.values()) {
            if (!t.available())
                continue;

            Path root;

            try {
                root = t.dataRoot(server);
            } catch (RuntimeException e) {
                continue;
            }

            if (!Files.isDirectory(root))
                continue;

            try (Stream<Path> namespaces = Files.list(root)) {
                for (Path ns : namespaces.toList()) {
                    Path folder = ns.resolve(dir(registry));

                    if (!Files.isDirectory(folder))
                        continue;

                    try (Stream<Path> walk = Files.walk(folder)) {
                        for (Path file : walk.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                            String rel = folder.relativize(file).toString().replace('\\', '/');
                            ResourceLocation tag = ResourceLocation.tryBuild(ns.getFileName().toString(), rel.substring(0, rel.length() - 5));

                            if (tag == null)
                                continue;

                            JsonObject json = readFile(file);

                            if (isOurs(json))
                                out.computeIfAbsent(tag, k -> new ArrayList<>()).add(new Own(t, ids(json, "values"), ids(json, "remove"), refs(json), nothingIn(json)));
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                LOG.debug("Data Workbench: scanning {} for tag files failed", t.id, e);
            }
        }

        return out;
    }

    private static Set<ResourceLocation> union(List<Own> files, boolean values) {
        Set<ResourceLocation> out = new LinkedHashSet<>();

        if (files != null)
            for (Own o : files)
                out.addAll(values ? o.values : o.remove);

        return out;
    }

    private static Set<String> refUnion(List<Own> files) {
        Set<String> out = new LinkedHashSet<>();

        if (files != null)
            for (Own o : files)
                out.addAll(o.refs);

        return out;
    }

    /** True when every file of ours for the tag is an empty marker (what Undo leaves for a tag we created). */
    private static boolean emptied(List<Own> files) {
        if (files == null || files.isEmpty())
            return false;

        for (Own o : files)
            if (!o.empty)
                return false;

        return true;
    }

    // ---- words ----

    static String stem(String w) {
        return w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w;
    }

    /** The words that say what an item is: path split on _ and /, plurals folded, generic words dropped unless nothing else is left. */
    static Set<String> significant(String path) {
        Set<String> all = new LinkedHashSet<>();

        for (String w : path.toLowerCase(Locale.ROOT).split("[_/\\-.]+"))
            if (!w.isEmpty())
                all.add(stem(w));

        Set<String> kept = new LinkedHashSet<>(all);
        kept.removeAll(GENERIC);
        return kept.isEmpty() ? all : kept;
    }

    // ---- lists ----

    private static String[] words(String query) {
        return query == null || query.isBlank() ? new String[0] : query.toLowerCase(Locale.ROOT).trim().split("\\s+");
    }

    /** {@code {kind: "tags", registry, rows: [{tag, count, ours, emptied}], total}}: every tag, ours first, capped. */
    public static JsonObject list(MinecraftServer server, String registry, String query) {
        Registry<Object> reg = reg(registry);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "tags");
        out.addProperty("registry", registry);
        out.addProperty("query", query == null ? "" : query.trim());
        String[] words = words(query);
        Map<ResourceLocation, List<Own>> ours = ours(server, registry);
        Map<ResourceLocation, Integer> counts = new LinkedHashMap<>();
        reg.getTagNames().forEach(k -> counts.put(k.location(), stale(server, reg, k.location()) ? 0 : reg.getTag(k).map(s -> s.size()).orElse(0)));

        for (ResourceLocation tag : ours.keySet())
            counts.putIfAbsent(tag, 0);

        List<Map.Entry<ResourceLocation, Integer>> rows = new ArrayList<>();

        for (var e : counts.entrySet()) {
            String hay = (e.getKey() + " " + e.getKey().getPath().replaceAll("[_/]", " ")).toLowerCase(Locale.ROOT);
            boolean all = true;

            for (String w : words)
                all &= hay.contains(w);

            if (all)
                rows.add(e);
        }

        rows.sort(Comparator.<Map.Entry<ResourceLocation, Integer>, Boolean>comparing(e -> !ours.containsKey(e.getKey()))
                .thenComparing(e -> e.getKey().toString()));
        JsonArray arr = new JsonArray();

        for (var e : rows) {
            if (arr.size() >= MAX_ROWS)
                break;

            JsonObject row = new JsonObject();
            row.addProperty("tag", e.getKey().toString());
            row.addProperty("count", e.getValue());
            row.addProperty("ours", ours.containsKey(e.getKey()));

            if (emptied(ours.get(e.getKey())))
                row.addProperty("emptied", true);

            arr.add(row);
        }

        out.add("rows", arr);
        out.addProperty("total", rows.size());
        return out;
    }

    /** {@code {kind: "tagMembers", tag, members, suggestions, names, file}} for a tag, new or old. */
    public static JsonObject forTag(MinecraftServer server, String registry, ResourceLocation tag, Set<ResourceLocation> checked) {
        Registry<Object> reg = reg(registry);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "tagMembers");
        out.addProperty("registry", registry);
        List<Object> members = members(server, reg, tag);
        members.sort(Comparator.comparing(o -> id(reg, o)));
        Map<ResourceLocation, List<Own>> ours = ours(server, registry);
        fill(out, server, reg, tag, members, ours, null, members.size() <= BIG_TAG ? members : List.of(), checked);

        if (members.size() > BIG_TAG)
            out.addProperty("suggestNote", "This tag has " + members.size() + " members: too many to say what belongs with them.");

        return out;
    }

    /** {@code {kind: "tagItem", item, tags, members, suggestions, names, file}}: one entry's tags and unify suggestions for {@code target}. */
    public static JsonObject forItem(MinecraftServer server, String registry, ResourceLocation itemId, ResourceLocation target, Set<ResourceLocation> checked) {
        Registry<Object> reg = reg(registry);
        Object item = entry(reg, itemId);
        JsonObject out = new JsonObject();
        out.addProperty("kind", "tagItem");
        out.addProperty("registry", registry);
        out.addProperty("item", id(reg, item));
        Map<ResourceLocation, List<Own>> ours = ours(server, registry);
        JsonArray tags = new JsonArray();
        Set<ResourceLocation> seen = new HashSet<>();
        List<ResourceLocation> keys = new ArrayList<>();
        tagsOf(reg, item).forEach(k -> keys.add(k.location()));
        keys.sort(Comparator.comparing(ResourceLocation::toString));
        ResourceLocation self = reg.getKey(item);

        for (ResourceLocation tag : keys) {
            seen.add(tag);
            JsonObject row = new JsonObject();
            row.addProperty("tag", tag.toString());
            row.addProperty("count", members(server, reg, tag).size());
            row.addProperty("ours", union(ours.get(tag), true).contains(self));
            tags.add(row);
        }

        // Written by us but not reloaded yet (Auto: off): shown so the list does not look like nothing happened.
        List<ResourceLocation> pending = new ArrayList<>();

        for (var e : ours.entrySet())
            if (!seen.contains(e.getKey()) && union(e.getValue(), true).contains(self))
                pending.add(e.getKey());

        pending.sort(Comparator.comparing(ResourceLocation::toString));

        for (ResourceLocation tag : pending) {
            JsonObject row = new JsonObject();
            row.addProperty("tag", tag.toString());
            row.addProperty("count", 0);
            row.addProperty("ours", true);
            row.addProperty("pending", true);
            tags.add(row);
        }

        out.add("tags", tags);
        List<Object> targetMembers = target == null ? new ArrayList<>() : members(server, reg, target);
        targetMembers.sort(Comparator.comparing(o -> id(reg, o)));
        fill(out, server, reg, target, targetMembers, ours, item, List.of(item), checked);
        return out;
    }

    /** The part both views share: the target tag's members, our file's state, the suggestions, suggested names and the smart picks. */
    private static void fill(JsonObject out, MinecraftServer server, Registry<Object> reg, ResourceLocation tag, List<Object> members,
            Map<ResourceLocation, List<Own>> oursAll, Object self, List<Object> seeds, Set<ResourceLocation> checked) {
        List<Own> own = tag == null ? null : oursAll.get(tag);
        out.addProperty("tag", tag == null ? "" : tag.toString());
        Set<ResourceLocation> ourValues = union(own, true);
        JsonArray rows = new JsonArray();

        // Tag references in our file ("#c:foo") are read-only rows ahead of the members; removing one drops the entry.
        for (String ref : refUnion(own)) {
            JsonObject row = new JsonObject();
            row.addProperty("item", "#" + ref);
            row.addProperty("ref", true);
            row.addProperty("ours", true);
            rows.add(row);
        }

        for (Object m : members) {
            if (rows.size() >= MAX_MEMBER_ROWS)
                break;

            JsonObject row = new JsonObject();
            row.addProperty("item", id(reg, m));
            row.addProperty("ours", ourValues.contains(reg.getKey(m)));
            rows.add(row);
        }

        out.add("members", rows);
        out.addProperty("membersTotal", members.size() + refUnion(own).size());
        boolean emptied = emptied(own);
        out.addProperty("file", own != null && !own.isEmpty() && !emptied);
        out.addProperty("emptied", emptied);
        out.addProperty("removedByUs", union(own, false).size());
        Set<Object> inTarget = new HashSet<>(members);
        out.add("suggestions", suggest(reg, seeds, self, inTarget, tag));
        out.add("names", names(reg, seeds, tag));
        Set<ResourceLocation> emptiedTags = new HashSet<>();

        for (var e : oursAll.entrySet())
            if (emptied(e.getValue()))
                emptiedTags.add(e.getKey());

        TagSmart.apply(out, server, reg, tag, self, seeds, checked == null ? Set.of() : checked, emptiedTags);
    }

    // ---- suggestions ----

    private static final class Score {
        int score;
        final Set<String> reasons = new LinkedHashSet<>();
    }

    /**
     * Entries likely to be the same thing as the seeds: sharing a small tag with one (+3, "also in c:seeds") or sharing
     * its name words (+2 per word, "same name: coffee bean"), other mods first (+1). Seeds themselves are left out;
     * {@code self} (the inspected entry) leads the list. Top {@link #MAX_SUGGEST}.
     */
    private static JsonArray suggest(Registry<Object> reg, List<Object> allSeeds, Object self, Set<Object> inTarget, ResourceLocation target) {
        JsonArray out = new JsonArray();
        List<Object> seeds = allSeeds.size() > SEED_CAP ? allSeeds.subList(0, SEED_CAP) : allSeeds;

        if (self != null) {
            JsonObject row = new JsonObject();
            row.addProperty("item", id(reg, self));
            row.addProperty("reason", "the inspected item");
            row.addProperty("inTarget", inTarget.contains(self));
            row.addProperty("self", true);
            out.add(row);
        }

        if (seeds.isEmpty())
            return out;

        Set<Object> seedSet = new HashSet<>(allSeeds);
        Set<String> seedNamespaces = new HashSet<>();
        Map<Object, Score> scores = new LinkedHashMap<>();
        Map<ResourceLocation, List<Object>> tagMembers = new HashMap<>();

        for (Object seed : seeds) {
            seedNamespaces.add(reg.getKey(seed).getNamespace());
            List<ResourceLocation> tags = new ArrayList<>();
            tagsOf(reg, seed).forEach(k -> tags.add(k.location()));

            for (ResourceLocation tag : tags) {
                if (tag.equals(target))
                    continue;

                List<Object> list = tagMembers.computeIfAbsent(tag, t -> rawMembers(reg, t));

                if (list.size() < 2 || list.size() > BIG_TAG)
                    continue;

                for (Object other : list) {
                    if (seedSet.contains(other) || isAir(reg, other))
                        continue;

                    Score s = scores.computeIfAbsent(other, k -> new Score());
                    s.score += 3;
                    s.reasons.add("also in " + tag);
                }
            }
        }

        List<Set<String>> seedWords = new ArrayList<>();

        for (Object seed : seeds)
            seedWords.add(significant(reg.getKey(seed).getPath()));

        for (Object other : reg) {
            if (isAir(reg, other) || seedSet.contains(other))
                continue;

            Set<String> ow = null;
            int best = 0;
            Set<String> bestShared = null;

            for (Set<String> sw : seedWords) {
                if (ow == null)
                    ow = significant(reg.getKey(other).getPath());

                Set<String> shared = new LinkedHashSet<>(sw);
                shared.retainAll(ow);

                if (shared.size() >= Math.min(2, sw.size()) && shared.size() > best) {
                    best = shared.size();
                    bestShared = shared;
                }
            }

            if (best > 0) {
                Score s = scores.computeIfAbsent(other, k -> new Score());
                s.score += best * 2;
                s.reasons.add("same name: " + String.join(" ", bestShared));
            }
        }

        List<Map.Entry<Object, Score>> ranked = new ArrayList<>(scores.entrySet());

        for (var e : ranked)
            if (!seedNamespaces.contains(reg.getKey(e.getKey()).getNamespace()))
                e.getValue().score += 1;

        ranked.sort((a, b) -> a.getValue().score != b.getValue().score ? b.getValue().score - a.getValue().score : id(reg, a.getKey()).compareTo(id(reg, b.getKey())));

        for (var e : ranked) {
            if (out.size() - (self != null ? 1 : 0) >= MAX_SUGGEST)
                break;

            JsonObject row = new JsonObject();
            row.addProperty("item", id(reg, e.getKey()));
            row.addProperty("reason", String.join("; ", e.getValue().reasons.stream().limit(2).toList()));
            row.addProperty("score", e.getValue().score);
            row.addProperty("inTarget", inTarget.contains(e.getKey()));
            out.add(row);
        }

        return out;
    }

    /**
     * Tag names worth putting the seeds under: existing tags whose path has one of their name words (common tags
     * first), then {@code c:<category>/<word>} for the common categories a seed is already in, then {@code c:<word>}.
     */
    private static JsonArray names(Registry<Object> reg, List<Object> seeds, ResourceLocation current) {
        JsonArray out = new JsonArray();

        if (seeds.isEmpty())
            return out;

        Map<String, Integer> freq = new LinkedHashMap<>();

        for (Object seed : seeds)
            for (String w : significant(reg.getKey(seed).getPath()))
                freq.merge(w, 1, Integer::sum);

        List<String> wordList = new ArrayList<>(freq.keySet());
        // Stable sort: most shared words first, then the order they appear in the first item's name.
        wordList.sort((a, b) -> freq.get(b) - freq.get(a));
        List<String> top = wordList.subList(0, Math.min(3, wordList.size()));
        Set<String> names = new LinkedHashSet<>();
        List<ResourceLocation> existing = new ArrayList<>();

        reg.getTagNames().forEach(k -> {
            Set<String> tw = significant(k.location().getPath());

            for (String w : top)
                if (tw.contains(w)) {
                    existing.add(k.location());
                    return;
                }
        });
        existing.sort(Comparator.<ResourceLocation, Boolean>comparing(r -> !r.getNamespace().equals("c")).thenComparing(ResourceLocation::toString));

        for (ResourceLocation r : existing)
            if (names.size() < 6)
                names.add(r.toString());

        if (!top.isEmpty()) {
            String word = top.get(0);
            int added = 0;

            for (var tag : tagsOf(reg, seeds.get(0))) {
                ResourceLocation loc = tag.location();

                if (added < 3 && loc.getNamespace().equals("c") && CATEGORIES.contains(loc.getPath())) {
                    names.add("c:" + loc.getPath() + "/" + word);
                    added++;
                }
            }

            names.add("c:" + word);
        }

        for (String n : names) {
            if (out.size() >= 10)
                break;

            ResourceLocation rl = ResourceLocation.tryParse(n);

            if (rl != null && !rl.equals(current))
                out.add(n);
        }

        return out;
    }

    // ---- writing ----

    /** Outcome of {@link #save}: what changed and what was left out; {@code emptied} = the file was replaced by an empty marker, not deleted. */
    public record SaveResult(int added, int removed, List<String> skipped, boolean deleted, boolean emptied) {
    }

    /**
     * Takes our (just emptied) file for a tag away. A tag no pack defines any more would stay bound in the live
     * registry with its old members until restart, so when the tag is bound live we write an empty, replacing marker
     * file instead: the reload rebinds it empty, and a later Save merges into the marker. A tag that never reached the
     * registry, or that another pack still defines (a file without our marker), just loses the file. True when a marker was written.
     */
    private static boolean retire(MinecraftServer server, DataWorkbench.Target target, String registry, ResourceLocation tag, Path file) throws IOException {
        Registry<Object> reg = reg(registry);
        boolean foreign = foreignDefines(server, reg, tag);
        Files.deleteIfExists(file);

        if (foreign || reg.getTag(key(reg, tag)).isEmpty())
            return false;

        JsonObject json = new JsonObject();
        json.addProperty(MARKER, true);
        json.addProperty("replace", true);
        json.add("values", new JsonArray());
        DataWorkbench.writeData(server, target, dir(registry), tag, json);
        return true;
    }

    /**
     * Adds and removes members in our file for {@code tag} in {@code target} (one file per tag, merged with what an
     * earlier save wrote). Ids must be live registry entries. Removing a member that only another pack gave the tag
     * goes in the file's {@code remove} list. Entries that are not plain ids ({@code #tag} references,
     * {@code {id, required}} objects) stay as they are; {@code removeRefs} drops {@code #ns:tag} references by name.
     * An empty result deletes the file (see {@link #retire}). Throws {@link IllegalStateException} (message safe to
     * show) when a file we did not write is in the way.
     */
    public static SaveResult save(MinecraftServer server, DataWorkbench.Target target, String registry, ResourceLocation tag,
            List<ResourceLocation> add, List<ResourceLocation> remove, List<String> removeRefs, boolean replace) throws IOException {
        Registry<Object> reg = reg(registry);
        String noun = REGISTRY_BLOCK.equals(registry) ? "block" : "item";
        Path file = DataWorkbench.dataFile(server, target, dir(registry), tag);
        Set<ResourceLocation> values = new LinkedHashSet<>();
        Set<ResourceLocation> removes = new LinkedHashSet<>();
        List<JsonElement> extras = new ArrayList<>();
        boolean wasReplace = false;

        if (Files.isRegularFile(file)) {
            JsonObject json = readFile(file);

            if (!isOurs(json))
                throw new IllegalStateException("A tag file not made by the workbench is already at " + DataWorkbench.display(server, file)
                        + "; edit that one by hand or pick another output.");

            if (json.has("values") && json.get("values").isJsonArray())
                for (JsonElement e : json.getAsJsonArray("values")) {
                    if (plain(e))
                        values.add(ResourceLocation.parse(e.getAsString()));
                    else
                        extras.add(e);
                }

            removes = ids(json, "remove");
            wasReplace = json.has("replace") && json.get("replace").isJsonPrimitive() && json.get("replace").getAsBoolean();
        }

        Set<Object> live = new HashSet<>(members(server, reg, tag));
        List<String> skipped = new ArrayList<>();
        int added = 0;
        int removed = 0;

        for (ResourceLocation a : add) {
            Object it = entry(reg, a);

            if (it == null) {
                skipped.add(a + " (not " + (noun.equals("item") ? "an item" : "a block") + " in the game)");
                continue;
            }

            if (values.contains(a) || objectId(extras, a) != null) {
                skipped.add(a + " (already in the tag)");
                continue;
            }

            // Un-removing a member another pack gave the tag needs no value: dropping it from remove is enough.
            if (removes.remove(a)) {
                added++;
                continue;
            }

            if (live.contains(it)) {
                skipped.add(a + " (already in the tag)");
                continue;
            }

            values.add(a);
            added++;
        }

        for (ResourceLocation r : remove) {
            Object it = entry(reg, r);

            if (it == null) {
                skipped.add(r + " (not " + (noun.equals("item") ? "an item" : "a block") + " in the game)");
                continue;
            }

            JsonElement obj = objectId(extras, r);

            if (values.remove(r))
                removed++;
            else if (obj != null) {
                extras.remove(obj);
                removed++;
            }
            else if (live.contains(it) && removes.add(r))
                removed++;
            else
                skipped.add(r + " (not in the tag)");
        }

        for (String ref : removeRefs) {
            boolean hit = extras.removeIf(e -> e.isJsonPrimitive() && e.getAsString().equals("#" + ref));

            if (hit)
                removed++;
            else
                skipped.add("#" + ref + " (not in our tag file)");
        }

        boolean rep = replace || wasReplace;

        if (values.isEmpty() && removes.isEmpty() && extras.isEmpty() && !rep) {
            if (added + removed == 0)
                return new SaveResult(added, removed, skipped, false, false);

            boolean marker = retire(server, target, registry, tag, file);
            return new SaveResult(added, removed, skipped, !marker, marker);
        }

        JsonObject json = new JsonObject();
        json.addProperty(MARKER, true);
        json.addProperty("replace", rep);
        JsonArray v = new JsonArray();
        values.forEach(r -> v.add(r.toString()));
        extras.forEach(v::add);
        json.add("values", v);

        if (!removes.isEmpty()) {
            JsonArray rm = new JsonArray();
            removes.forEach(r -> rm.add(r.toString()));
            json.add("remove", rm);
        }

        if (added + removed > 0)
            DataWorkbench.writeData(server, target, dir(registry), tag, json);

        return new SaveResult(added, removed, skipped, false, false);
    }

    /** The {@code {id: ...}} object entry for this id among the untouched entries, or null. */
    private static JsonElement objectId(List<JsonElement> extras, ResourceLocation id) {
        for (JsonElement e : extras)
            if (e.isJsonObject() && e.getAsJsonObject().has("id") && e.getAsJsonObject().get("id").isJsonPrimitive()
                    && e.getAsJsonObject().get("id").getAsString().equals(id.toString()))
                return e;

        return null;
    }

    /**
     * Deletes our file for the tag in every available output; how many were undone (0 when there was none or only an
     * empty marker). {@code preferred} is the output a replacing marker goes to when the tag has to stay bound empty.
     * A file we did not write stays. {@code marker[0]} reports whether a marker was written.
     */
    public static int undo(MinecraftServer server, String registry, ResourceLocation tag, DataWorkbench.Target preferred, boolean[] marker) throws IOException {
        List<DataWorkbench.Target> found = new ArrayList<>();
        boolean allEmpty = true;

        for (DataWorkbench.Target t : DataWorkbench.Target.values()) {
            if (!t.available())
                continue;

            Path file = DataWorkbench.dataFile(server, t, dir(registry), tag);

            if (Files.isRegularFile(file)) {
                JsonObject json = readFile(file);

                if (isOurs(json)) {
                    found.add(t);
                    allEmpty &= nothingIn(json);
                }
            }
        }

        if (found.isEmpty() || allEmpty)
            return 0;

        DataWorkbench.Target home = found.contains(preferred) ? preferred : found.get(0);

        for (DataWorkbench.Target t : found) {
            Path file = DataWorkbench.dataFile(server, t, dir(registry), tag);

            if (t == home)
                continue;

            Files.deleteIfExists(file);
        }

        marker[0] = retire(server, home, registry, tag, DataWorkbench.dataFile(server, home, dir(registry), tag));
        return found.size();
    }
}
