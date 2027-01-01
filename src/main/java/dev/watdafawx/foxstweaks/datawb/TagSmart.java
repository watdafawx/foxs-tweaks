package dev.watdafawx.foxstweaks.datawb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * The Tags tab's "smart" half: which tag the user most likely wants (so the box never has to be guessed), which of the
 * suggested items belong with the item (so they can be checked for the user) and which look like a different kind of
 * thing (a door next to a food). Nothing here writes anything: it only ranks and annotates what
 * {@link TagWorkbench} already lists, and every number it produces can be explained in the one-line {@code reason}
 * that goes with it.
 *
 * <p>Candidate tags come from four signals, strongest first:
 * <ol>
 * <li>tags the group already shares (the checked items, else the top suggestions, plus the inspected item): the share
 * of the group in a small, non-noisy tag, {@code c:} tags weighted up;</li>
 * <li>tags that already exist and are named like the item's name stem ({@code c:crops/olive} for {@code olive}, plural
 * or singular), so a near-duplicate is never made;</li>
 * <li>the convention of the item's own tags: an item in {@code c:fruits} goes under {@code c:crops/<stem>}, one in
 * {@code c:ingots} under {@code c:ingots/<stem>}, found by looking at which {@code c:<folder>/} families exist in the
 * running registry rather than from a fixed list;</li>
 * <li>existing tags that contain what the user has typed so far (completion).</li>
 * </ol>
 * With none of them the answer is "no pick": a wrong tag would be worse than an empty box.
 */
final class TagSmart {
    static final int MAX_CANDIDATES = 5;
    /** A tag has to score this much before the screen fills it in on its own. */
    static final double PICK_MIN = 0.5;
    /** Tags this big say nothing about "the same thing". */
    private static final int HUGE_TAG = 300;
    private static final int SMALL_TAG = 60;
    private static final int GROUP_CAP = 25;
    private static final int TOP_GROUP = 8;
    private static final int MAX_AUTO = 12;
    /** More auto rows than this means a generic group, so none are checked. */
    private static final int MAX_AUTO_GROUP = 8;

    /** Tag families (first path segment, {@code wooden_} dropped) of building-ish things: a different one means a different kind. */
    private static final Set<String> STRUCT = Set.of("doors", "trapdoors", "planks", "logs", "slabs", "stairs", "fences", "fence_gates", "walls",
            "buttons", "pressure_plates", "signs", "hanging_signs", "beds", "banners", "wool", "carpets", "glass", "glass_panes", "boats",
            "chest_boats", "leaves");
    /** Tag families of things you eat or grow. */
    private static final Set<String> FOODISH = Set.of("foods", "crops", "seeds", "fruits", "vegetables", "berries", "nuts", "grains", "mushrooms");
    /** Words that name the form or the category rather than the thing ({@code olive_seeds}, {@code silver_ingot}). */
    private static final Set<String> KIND_WORDS = Set.of("ingot", "nugget", "gem", "dust", "plate", "gear", "rod", "wire", "seed", "raw", "dried", "cooked",
            "roasted", "fresh", "ripe", "item", "food", "ingredient", "crop", "fruit", "vegetable", "berry", "nut", "grain");
    /** Tag paths that are catalogues, not groups of one thing. */
    private static final Set<String> NOISY = Set.of("foods", "tools", "armors", "armor", "drinks", "enchantable", "enchantables", "trim_materials", "trim_templates",
            "creeper_drop_music_discs", "bookshelf_books", "lectern_books", "music_discs", "stone_crafting_materials", "stone_tool_materials", "repairs",
            "hidden_from_recipe_viewers", "hidden_from_recipe_viewer");

    private TagSmart() {
    }

    // ---- small helpers ----

    private static boolean noisy(ResourceLocation tag) {
        String p = tag.getPath();
        return NOISY.contains(p) || p.startsWith("hidden_from") || p.startsWith("enchantable/") || p.startsWith("tools/") || p.startsWith("armors/");
    }

    /** {@code c:}/{@code minecraft:} tag's family (first path segment) or "" for any other namespace. */
    private static String family(ResourceLocation tag) {
        String ns = tag.getNamespace();

        if (!ns.equals("c") && !ns.equals("minecraft"))
            return "";

        String p = tag.getPath();
        int slash = p.indexOf('/');
        String head = slash < 0 ? p : p.substring(0, slash);
        return head.startsWith("wooden_") ? head.substring(7) : head;
    }

    private static double nsWeight(ResourceLocation tag) {
        return tag.getNamespace().equals("c") ? 1.2 : tag.getNamespace().equals("minecraft") ? 1.0 : 0.8;
    }

    /** Every word of a path, plurals folded (a tag's last segment or an item's whole path). */
    private static Set<String> words(String path) {
        Set<String> out = new LinkedHashSet<>();

        for (String w : path.toLowerCase(Locale.ROOT).split("[_/\\-.]+"))
            if (!w.isEmpty())
                out.add(fold(w));

        return out;
    }

    /** Plural to singular: berries -> berry, olives -> olive, glass stays. */
    private static String fold(String w) {
        return w.length() > 4 && w.endsWith("ies") ? w.substring(0, w.length() - 3) + "y" : TagWorkbench.stem(w);
    }

    private static String lastSegment(ResourceLocation tag) {
        String p = tag.getPath();
        return p.substring(p.lastIndexOf('/') + 1);
    }

    private static String parentOf(ResourceLocation tag) {
        String p = tag.getPath();
        int slash = p.lastIndexOf('/');
        return slash < 0 ? "" : p.substring(0, slash);
    }

    /** The words that say what the item is: all of them minus form/category words and its mod's own name. */
    private static Set<String> stemWords(ResourceLocation item) {
        Set<String> all = words(item.getPath());
        Set<String> kept = new LinkedHashSet<>(all);
        kept.removeAll(KIND_WORDS);
        kept.removeAll(words(item.getNamespace()));
        return kept.isEmpty() ? all : kept;
    }

    private static int count(Registry<Object> reg, ResourceLocation tag) {
        return reg.getTag(TagKey.create(reg.key(), tag)).map(s -> s.size()).orElse(0);
    }

    /** Longest word (a one- or two-letter tag word matches half the registry). */
    private static boolean meaningful(Set<String> w) {
        for (String s : w)
            if (s.length() >= 4)
                return true;

        return false;
    }

    /** 0.5 when the tag's last segment says the stem (plural or singular), 0.3 when it is part of it, else 0. */
    private static double nameMatch(Set<String> tagWords, Set<String> stem) {
        if (tagWords.isEmpty() || stem.isEmpty() || !meaningful(tagWords))
            return 0;

        if (tagWords.equals(stem))
            return 0.5;

        return stem.containsAll(tagWords) ? 0.3 : 0;
    }

    // ---- kinds ----

    /** What sort of thing an entry is, from its components and tags. {@code food}: eaten or grown; {@code structs}: building families. */
    record Kind(boolean food, Set<String> structs) {
        boolean known() {
            return food || !structs.isEmpty();
        }
    }

    static Kind kindOf(Registry<Object> reg, Object o) {
        boolean food = o instanceof Item it && it.components().has(DataComponents.FOOD);
        Set<String> structs = new LinkedHashSet<>();

        for (TagKey<Object> k : TagWorkbench.tagsOf(reg, o)) {
            String f = family(k.location());

            if (STRUCT.contains(f))
                structs.add(f);
            else if (FOODISH.contains(f))
                food = true;
        }

        return new Kind(food, structs);
    }

    private static String single(Set<String> families) {
        return TagWorkbench.stem(families.iterator().next()).replace('_', ' ');
    }

    /** Null when {@code cand} looks like the same kind of thing as the references, else a short reason it does not. */
    static String mismatch(List<Kind> refs, Kind cand) {
        if (refs.isEmpty())
            return null;

        boolean refFood = false;
        Set<String> refStructs = new LinkedHashSet<>();

        for (Kind k : refs) {
            refFood |= k.food;
            refStructs.addAll(k.structs);
        }

        if (!cand.structs.isEmpty() && !cand.food) {
            if (refStructs.isEmpty() && refFood)
                return "looks like a " + single(cand.structs) + ", not food";

            if (!refStructs.isEmpty() && Collections.disjoint(refStructs, cand.structs))
                return "looks like a " + single(cand.structs) + ", not a " + single(refStructs);
        }

        if (cand.food && cand.structs.isEmpty() && !refStructs.isEmpty() && !refFood)
            return "looks like food, not a " + single(refStructs);

        return null;
    }

    // ---- candidates ----

    private static final class Cand {
        final ResourceLocation tag;
        double score;
        int inGroup;
        boolean isNew;
        final Set<String> reasons = new LinkedHashSet<>();

        Cand(ResourceLocation tag) {
            this.tag = tag;
        }
    }

    /**
     * Annotates {@code out} (which already holds the suggestions): {@code candidates} (top {@value #MAX_CANDIDATES}),
     * {@code pick}, {@code typed} (the typed tag's state), and {@code fit}/{@code fitWhy} on every suggestion row.
     * Mismatching rows move behind the others.
     *
     * @param self      the inspected entry (By item) or null (By tag)
     * @param seeds     what the suggestions were made from (the item itself, or the tag's members)
     * @param checkedIn what the user has checked right now (ids as sent by the screen; unknown ones are ignored)
     * @param typed     the typed target tag, or null
     * @param emptied   tags that exist only as an empty marker of ours (never offered)
     */
    static void apply(JsonObject out, MinecraftServer server, Registry<Object> reg, ResourceLocation typed, Object self, List<Object> seeds,
            Set<ResourceLocation> checkedIn, Set<ResourceLocation> emptied) {
        JsonArray sugg = out.getAsJsonArray("suggestions");
        ResourceLocation selfId = self == null ? null : reg.getKey(self);

        // The group the candidates are about: the checked items (not the inspected one), else the best of the list.
        List<Object> others = new ArrayList<>();

        for (ResourceLocation id : checkedIn) {
            Object o = TagWorkbench.entry(reg, id);

            if (o != null && !id.equals(selfId) && others.size() < GROUP_CAP)
                others.add(o);
        }

        boolean fromChecked = !others.isEmpty();
        Kind selfKind = self == null ? null : kindOf(reg, self);
        List<Kind> refs = new ArrayList<>();

        if (selfKind != null && selfKind.known())
            refs.add(selfKind);
        else if (self == null)
            for (Object s : seeds.size() > GROUP_CAP ? seeds.subList(0, GROUP_CAP) : seeds)
                refs.add(kindOf(reg, s));
        else if (fromChecked)
            for (Object o : others)
                refs.add(kindOf(reg, o));

        // Annotate each suggestion: compatible (maybe worth checking) or a different kind (dimmed, never checked).
        List<JsonObject> kept = new ArrayList<>();
        List<JsonObject> dimmed = new ArrayList<>();
        Set<String> selfWords = self == null ? Set.of() : words(selfId.getPath());
        String targetFolder = typed == null ? "" : parentOf(typed);
        String targetNs = typed == null ? "" : typed.getNamespace();
        int autos = 0;

        for (JsonElement e : sugg) {
            JsonObject row = e.getAsJsonObject();

            if (flag(row, "self")) {
                kept.add(row);
                continue;
            }

            ResourceLocation rid = ResourceLocation.tryParse(row.get("item").getAsString());
            Object o = rid == null ? null : TagWorkbench.entry(reg, rid);

            if (o == null) {
                kept.add(row);
                continue;
            }

            Kind k = kindOf(reg, o);
            String bad = mismatch(refs, k);

            if (bad != null) {
                row.addProperty("fit", "no");
                row.addProperty("fitWhy", "Not checked: " + bad + ".");
                dimmed.add(row);
                continue;
            }

            kept.add(row);

            if (flag(row, "inTarget") || autos >= MAX_AUTO)
                continue;

            String why = strong(reg, row, o, rid, k, refs, selfWords, targetFolder, targetNs);

            if (why != null) {
                row.addProperty("fit", "auto");
                row.addProperty("fitWhy", "Checked for you: " + why + ".");
                autos++;
            }
        }

        // A long run of "sensible" rows is a generic group, not a family: check none rather than a pile of strangers.
        if (autos > MAX_AUTO_GROUP)
            for (JsonObject row : kept)
                if (row.has("fit") && row.get("fit").getAsString().equals("auto")) {
                    row.remove("fit");
                    row.remove("fitWhy");
                }

        JsonArray rows = new JsonArray();
        kept.forEach(rows::add);
        dimmed.forEach(rows::add);
        out.add("suggestions", rows);

        // The group candidates are scored over.
        List<Object> group = new ArrayList<>();
        String groupWord = "checked";

        if (fromChecked)
            group.addAll(others);
        else {
            groupWord = "suggested";

            for (JsonElement e : rows) {
                JsonObject row = e.getAsJsonObject();

                // inTarget rows stay in the group: once the box holds the pick, its members are what make it the pick, and the chips must not vanish.
                if (flag(row, "self") || row.has("fit") && row.get("fit").getAsString().equals("no"))
                    continue;

                ResourceLocation rid = ResourceLocation.tryParse(row.get("item").getAsString());
                Object o = rid == null ? null : TagWorkbench.entry(reg, rid);

                if (o != null && group.size() < TOP_GROUP)
                    group.add(o);
            }
        }

        if (self != null)
            group.add(0, self);
        else if (group.isEmpty() && !seeds.isEmpty())
            group.addAll(seeds.size() > TOP_GROUP ? seeds.subList(0, TOP_GROUP) : seeds);

        List<ResourceLocation> allTags = new ArrayList<>();
        reg.getTagNames().forEach(k -> allTags.add(k.location()));
        allTags.sort(Comparator.comparing(ResourceLocation::toString));
        Set<ResourceLocation> tagSet = new java.util.HashSet<>(allTags);
        JsonArray cands = candidates(server, reg, typed, self, group, groupWord, emptied, allTags, tagSet);
        out.add("candidates", cands);
        out.addProperty("pick", !cands.isEmpty() && cands.get(0).getAsJsonObject().get("score").getAsInt() >= (int) Math.round(PICK_MIN * 100)
                ? cands.get(0).getAsJsonObject().get("tag").getAsString() : "");
        out.add("typed", typedState(server, reg, typed, checkedIn, emptied, allTags, tagSet));
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
    }

    /**
     * Why a compatible suggestion is worth checking for the user, or null when the evidence is too thin: it shares a small
     * tag with the inspected item, it already sits in a sibling tag of the target ({@code c:crops/} for {@code c:crops/olive}),
     * or it carries exactly the item's name and is the same kind of thing.
     */
    private static String strong(Registry<Object> reg, JsonObject row, Object o, ResourceLocation rid, Kind k, List<Kind> refs, Set<String> selfWords,
            String targetFolder, String targetNs) {
        String reason = row.has("reason") ? row.get("reason").getAsString() : "";

        // A shared tag only counts when it is small and not a generic family (c:foods, c:seeds...): everything edible shares c:foods,
        // which says nothing about what belongs in c:crops/apple.
        for (String part : reason.split("; "))
            if (part.startsWith("also in ")) {
                ResourceLocation shared = ResourceLocation.tryParse(part.substring(8).trim().replace("#", ""));

                if (shared != null && !noisy(shared) && count(reg, shared) <= SMALL_TAG)
                    return part;
            }

        if (!targetFolder.isEmpty())
            for (TagKey<Object> t : TagWorkbench.tagsOf(reg, o))
                if (t.location().getNamespace().equals(targetNs) && parentOf(t.location()).equals(targetFolder) && count(reg, t.location()) <= SMALL_TAG)
                    return "already in " + t.location();

        if (!selfWords.isEmpty() && words(rid.getPath()).equals(selfWords) && !refs.isEmpty() && k.known() && mismatch(refs, k) == null) {
            boolean food = false;

            for (Kind r : refs)
                food |= r.food;

            if (k.food == food)
                return "same name, same kind of item";
        }

        return null;
    }

    private static JsonArray candidates(MinecraftServer server, Registry<Object> reg, ResourceLocation typed, Object self, List<Object> group, String groupWord,
            Set<ResourceLocation> emptied, List<ResourceLocation> allTags, Set<ResourceLocation> tagSet) {
        Map<ResourceLocation, Cand> map = new LinkedHashMap<>();
        int n = group.size();

        // Folders: c:<folder>/ families that really exist (three or more tags), found at run time.
        Map<String, Integer> children = new HashMap<>();
        Map<String, ResourceLocation> example = new HashMap<>();

        for (ResourceLocation t : allTags) {
            if (!t.getNamespace().equals("c") || t.getPath().indexOf('/') <= 0 || t.getPath().indexOf('/') != t.getPath().lastIndexOf('/'))
                continue;

            String folder = parentOf(t);
            children.merge(folder, 1, Integer::sum);
            example.putIfAbsent(folder, t);
        }

        // (a) what the group already shares.
        Map<ResourceLocation, Integer> shared = new HashMap<>();
        Set<String> groupFolders = new LinkedHashSet<>();
        Map<String, ResourceLocation> folderSource = new HashMap<>();

        for (Object g : group) {
            for (TagKey<Object> k : TagWorkbench.tagsOf(reg, g)) {
                ResourceLocation t = k.location();

                if (!noisy(t) && !emptied.contains(t))
                    shared.merge(t, 1, Integer::sum);

                if (t.getNamespace().equals("c") && children.getOrDefault(parentOf(t), 0) >= 3 && !parentOf(t).isEmpty()) {
                    groupFolders.add(parentOf(t));
                    folderSource.putIfAbsent(parentOf(t), t);
                }
            }
        }

        Set<String> stem = self == null ? Set.of() : stemWords(reg.getKey(self));

        for (var e : shared.entrySet()) {
            ResourceLocation t = e.getKey();
            int members = count(reg, t);

            if (members == 0 || members > HUGE_TAG || e.getValue() >= n && n > 0 && everyoneIn(reg, t, group))
                continue;

            double nm = nameMatch(words(lastSegment(t)), stem);

            if (e.getValue() < 2 && nm == 0)
                continue;

            Cand c = map.computeIfAbsent(t, Cand::new);
            double share = (double) e.getValue() / Math.max(1, n);
            c.score += share * nsWeight(t) * (members <= SMALL_TAG ? 1.0 : 0.6);
            c.inGroup = e.getValue();
            c.reasons.add(e.getValue() + " of " + n + " " + groupWord + " items are already in it");
        }

        // (c) existing tags named like the item (olive -> c:crops/olive, plural or singular).
        if (!stem.isEmpty())
            for (ResourceLocation t : allTags) {
                if (noisy(t) || emptied.contains(t))
                    continue;

                double nm = nameMatch(words(lastSegment(t)), stem);

                if (nm == 0)
                    continue;

                int members = count(reg, t);

                if (members > HUGE_TAG)
                    continue;

                Cand c = map.computeIfAbsent(t, Cand::new);
                c.score += nm * (t.getNamespace().equals("c") ? 1.1 : 1.0);
                c.reasons.add(nm >= 0.5 ? "named like the item (" + String.join(" ", stem) + ")" : "its name contains \"" + lastSegment(t).replace('_', ' ') + "\"");
            }

        // (b) the convention of the item's own tags: new c:<folder>/<stem> next to the existing ones.
        if (self != null && !stem.isEmpty()) {
            Set<String> folders = new LinkedHashSet<>();
            Map<String, ResourceLocation> source = new HashMap<>();

            for (TagKey<Object> k : TagWorkbench.tagsOf(reg, self)) {
                ResourceLocation t = k.location();

                if (!t.getNamespace().equals("c") || t.getPath().contains("/") || noisy(t) && !FOODISH.contains(t.getPath()))
                    continue;

                String f = t.getPath();

                if (children.getOrDefault(f, 0) >= 3) {
                    folders.add(f);
                    source.putIfAbsent(f, t);
                }

                // Things you eat grow in c:crops/, seeds in c:seeds/: the families exist at run time, so no list of materials.
                if ((f.equals("fruits") || f.equals("vegetables") || f.equals("berries") || f.equals("nuts") || f.equals("grains") || f.equals("foods"))
                        && children.getOrDefault("crops", 0) >= 3) {
                    folders.add("crops");
                    source.putIfAbsent("crops", t);
                }

                if (f.equals("seeds") && children.getOrDefault("seeds", 0) >= 3) {
                    folders.add("seeds");
                    source.putIfAbsent("seeds", t);
                }
            }

            for (String f : folders)
                addPattern(map, reg, f, stem, example.get(f), 0.5, "same pattern as ");

            for (String f : groupFolders)
                if (!folders.contains(f))
                    addPattern(map, reg, f, stem, folderSource.get(f), 0.4, "same pattern as ");
        }

        // (4) completion: existing tags that contain what has been typed.
        if (typed != null && typed.getPath().length() >= 2 && !tagSet.contains(typed)) {
            String needle = typed.toString();
            String needlePath = typed.getPath();
            String[] words = TextMatch.words(needle);
            List<ResourceLocation> found = new ArrayList<>();

            for (ResourceLocation t : allTags)
                if (!noisy(t) && !emptied.contains(t) && (TextMatch.matches(words, t.toString()) || t.getPath().contains(needlePath)))
                    found.add(t);

            found.sort(Comparator.<ResourceLocation, Boolean>comparing(t -> !t.toString().startsWith(needle))
                    .thenComparingInt(t -> t.toString().length()));

            for (ResourceLocation t : found.subList(0, Math.min(3, found.size()))) {
                Cand c = map.computeIfAbsent(t, Cand::new);
                c.score += t.toString().startsWith(needle) ? 0.6 : 0.45;
                c.reasons.add("matches what you typed");
            }
        }

        List<Cand> list = new ArrayList<>(map.values());
        list.removeIf(c -> c.score < 0.3);

        for (Cand c : list)
            c.isNew = !tagSet.contains(c.tag);

        list.sort(Comparator.<Cand>comparingDouble(c -> -c.score).thenComparing(c -> c.isNew).thenComparing(c -> c.tag.toString()));
        JsonArray out = new JsonArray();

        for (Cand c : list) {
            if (out.size() >= MAX_CANDIDATES)
                break;

            JsonObject row = new JsonObject();
            row.addProperty("tag", c.tag.toString());
            row.addProperty("isNew", c.isNew);
            row.addProperty("count", c.isNew ? 0 : TagWorkbench.members(server, reg, c.tag).size());
            row.addProperty("score", (int) Math.round(Math.min(c.score, 1.5) * 100));
            row.addProperty("inGroup", c.inGroup);
            row.addProperty("of", n);
            row.addProperty("reason", String.join("; ", c.reasons.stream().limit(2).toList()));
            out.add(row);
        }

        return out;
    }

    private static boolean everyoneIn(Registry<Object> reg, ResourceLocation tag, List<Object> group) {
        for (Object g : group)
            if (!reg.wrapAsHolder(g).is(TagKey.create(reg.key(), tag)))
                return false;

        return true;
    }

    /** Adds {@code c:<folder>/<stem>} as a new candidate unless a tag in that folder (or elsewhere) is already named like it. */
    private static void addPattern(Map<ResourceLocation, Cand> map, Registry<Object> reg, String folder, Set<String> stem, ResourceLocation example, double score, String why) {
        if (folder.isEmpty() || stem.isEmpty())
            return;

        for (ResourceLocation t : map.keySet())
            if (parentOf(t).equals(folder) && nameMatch(words(lastSegment(t)), stem) > 0)
                return;

        ResourceLocation tag = ResourceLocation.tryBuild("c", folder + "/" + String.join("_", stem));

        if (tag == null)
            return;

        Cand c = map.computeIfAbsent(tag, Cand::new);

        if (c.reasons.isEmpty())
            c.score += score;

        if (example != null)
            c.reasons.add(why + example);
    }

    /** The typed tag's state for the live line: exists, members, how much of the selection is in it, a near-duplicate. */
    private static JsonObject typedState(MinecraftServer server, Registry<Object> reg, ResourceLocation typed, Set<ResourceLocation> checkedIn,
            Set<ResourceLocation> emptied, List<ResourceLocation> allTags, Set<ResourceLocation> tagSet) {
        JsonObject o = new JsonObject();

        if (typed == null) {
            o.addProperty("tag", "");
            return o;
        }

        boolean exists = tagSet.contains(typed) && !emptied.contains(typed);
        List<Object> members = exists ? TagWorkbench.members(server, reg, typed) : List.of();
        o.addProperty("tag", typed.toString());
        o.addProperty("exists", exists && !members.isEmpty());
        o.addProperty("members", members.size());
        int total = 0;
        int in = 0;

        for (ResourceLocation id : checkedIn) {
            Object it = TagWorkbench.entry(reg, id);

            if (it == null)
                continue;

            total++;

            if (members.contains(it))
                in++;
        }

        o.addProperty("selTotal", total);
        o.addProperty("selIn", in);

        if (!exists || members.isEmpty()) {
            Set<String> w = words(lastSegment(typed));
            ResourceLocation near = null;

            for (ResourceLocation t : allTags) {
                if (t.equals(typed) || noisy(t) || emptied.contains(t) || !words(lastSegment(t)).equals(w) || !meaningful(w))
                    continue;

                if (count(reg, t) > 0 && (near == null || t.getNamespace().equals("c") && !near.getNamespace().equals("c")
                        || t.getNamespace().equals(near.getNamespace()) && t.toString().compareTo(near.toString()) < 0))
                    near = t;
            }

            if (near != null)
                o.addProperty("near", near.toString());
        }

        return o;
    }
}
