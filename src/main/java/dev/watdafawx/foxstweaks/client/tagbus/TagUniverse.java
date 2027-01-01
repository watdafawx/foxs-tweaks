package dev.watdafawx.foxstweaks.client.tagbus;

import dev.watdafawx.foxstweaks.tag.TagExpression;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Everything a tag bus filter can match, as the bus sees it: every item and fluid with its strings (tags + id, block
 * tags for block items; see {@link TagExpression}), plus the vocabulary for autocomplete - every string with how many
 * entries carry it and the first few of them. Built from the client's tag registries on first use and dropped when the
 * server sends new tags.
 */
public final class TagUniverse {
    public static final int KIND_ITEM_TAG = 1, KIND_BLOCK_TAG = 2, KIND_FLUID_TAG = 4, KIND_ITEM_ID = 8, KIND_FLUID_ID = 16;
    private static final int SAMPLES = 4;

    /** One item or fluid. {@code key} is the Item or Fluid. */
    public record Entry(Object key, String id, String[] inputs) {
        public boolean fluid() {
            return key instanceof Fluid;
        }
    }

    /** A string the filter can name: a tag or an id. {@code count} entries carry it; {@code samples} are entry indices. */
    public static final class Word {
        public final String id;
        public int kinds;
        public int count;
        final int[] samples = new int[SAMPLES];
        int sampleCount;
        int lastEntry = -1;

        Word(String id) {
            this.id = id;
        }

        public boolean isTag() {
            return (kinds & (KIND_ITEM_TAG | KIND_BLOCK_TAG | KIND_FLUID_TAG)) != 0;
        }
    }

    private static TagUniverse cached;
    private static boolean listening;

    public final List<Entry> entries = new ArrayList<>();
    /** Sorted by id, so a prefix is a contiguous range. */
    public final TreeMap<String, Word> words = new TreeMap<>();
    /** Namespace -> number of tags in it. */
    public final Map<String, Integer> tagNamespaces = new TreeMap<>();
    public final int itemCount, fluidCount;
    public final long buildNanos;

    public static synchronized TagUniverse get() {
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> invalidate());
        }

        if (cached == null)
            cached = new TagUniverse();

        return cached;
    }

    public static synchronized void invalidate() {
        cached = null;
    }

    @SuppressWarnings("deprecation")
    private TagUniverse() {
        long t0 = System.nanoTime();
        int items = 0, fluids = 0;
        List<String> buf = new ArrayList<>();

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR)
                continue;

            buf.clear();
            int idx = entries.size();
            item.builtInRegistryHolder().tags().forEach(t -> buf.add(word(t.location().toString(), KIND_ITEM_TAG, idx)));

            if (item instanceof BlockItem bi)
                bi.getBlock().builtInRegistryHolder().tags().forEach(t -> buf.add(word(t.location().toString(), KIND_BLOCK_TAG, idx)));

            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            buf.add(word(id, KIND_ITEM_ID, idx));
            entries.add(new Entry(item, id, dedupe(buf)));
            items++;
        }

        for (Fluid fluid : BuiltInRegistries.FLUID) {
            // Flowing variants never sit in storage; ExtendedAE only ever sees source fluids.
            if (fluid == Fluids.EMPTY || !fluid.isSource(fluid.defaultFluidState()))
                continue;

            buf.clear();
            int idx = entries.size();
            fluid.builtInRegistryHolder().tags().forEach(t -> buf.add(word(t.location().toString(), KIND_FLUID_TAG, idx)));
            String id = BuiltInRegistries.FLUID.getKey(fluid).toString();
            buf.add(word(id, KIND_FLUID_ID, idx));
            entries.add(new Entry(fluid, id, dedupe(buf)));
            fluids++;
        }

        for (Word w : words.values())
            if (w.isTag())
                tagNamespaces.merge(namespace(w.id), 1, Integer::sum);

        itemCount = items;
        fluidCount = fluids;
        buildNanos = System.nanoTime() - t0;
    }

    private String word(String id, int kind, int entryIndex) {
        Word w = words.computeIfAbsent(id, Word::new);
        w.kinds |= kind;

        // An item tag and the same block tag on one block item count once.
        if (w.lastEntry != entryIndex) {
            w.lastEntry = entryIndex;

            if (w.sampleCount < SAMPLES)
                w.samples[w.sampleCount++] = entryIndex;

            w.count++;
        }

        return id;
    }

    private static String[] dedupe(List<String> in) {
        return new LinkedHashSet<>(in).toArray(String[]::new);
    }

    public static String namespace(String id) {
        int i = id.indexOf(':');
        return i < 0 ? "" : id.substring(0, i);
    }

    public static String path(String id) {
        int i = id.indexOf(':');
        return i < 0 ? id : id.substring(i + 1);
    }

    public Word word(String id) {
        return words.get(id);
    }

    /** Up to {@link #SAMPLES} entries carrying the word. */
    public List<Entry> samples(Word w) {
        List<Entry> out = new ArrayList<>();

        for (int i = 0; i < w.sampleCount; i++)
            out.add(entries.get(w.samples[i]));

        return out;
    }

    /** Words starting with the prefix, in id order (a view; do not hold it across a rebuild). */
    public Map<String, Word> withPrefix(String prefix) {
        return words.subMap(prefix, true, prefix + Character.MAX_VALUE, false);
    }

    /** How many words a wildcard term names, as the bus would match them (whole-string regex). */
    public int wildcardWords(String term) {
        var re = TagExpression.regex(term);

        if (re == null)
            return 0;

        int n = 0;

        for (String id : words.keySet())
            if (re.matcher(id).matches())
                n++;

        return n;
    }

    /** The icon for an entry: the item, or a fluid's bucket (null when it has none; the caller draws the fluid). */
    public static ItemStack icon(Entry e) {
        if (e.key() instanceof Item item)
            return new ItemStack(item);

        Item bucket = ((Fluid) e.key()).getBucket();
        return bucket == Items.AIR ? null : new ItemStack(bucket);
    }

    /** What a filter can say about a stack: its id and tags, its block's tags, and the tags of any fluid inside it. */
    public record Option(String id, int kinds, int count) {
    }

    @SuppressWarnings("deprecation")
    public List<Option> optionsFor(ItemStack stack, FluidStack droppedFluid) {
        Map<String, Integer> kinds = new HashMap<>();

        if (droppedFluid != null && !droppedFluid.isEmpty())
            addFluid(kinds, droppedFluid.getFluid());

        if (stack != null && !stack.isEmpty()) {
            Holder<Item> h = stack.getItemHolder();
            kinds.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), KIND_ITEM_ID, (a, b) -> a | b);
            h.tags().forEach(t -> kinds.merge(t.location().toString(), KIND_ITEM_TAG, (a, b) -> a | b));

            if (stack.getItem() instanceof BlockItem bi)
                bi.getBlock().builtInRegistryHolder().tags().forEach(t -> kinds.merge(t.location().toString(), KIND_BLOCK_TAG, (a, b) -> a | b));

            var handler = stack.getCapability(Capabilities.FluidHandler.ITEM);

            if (handler != null)
                for (int i = 0; i < handler.getTanks(); i++)
                    if (!handler.getFluidInTank(i).isEmpty())
                        addFluid(kinds, handler.getFluidInTank(i).getFluid());
        }

        List<Option> out = new ArrayList<>();

        for (var e : kinds.entrySet()) {
            Word w = words.get(e.getKey());
            out.add(new Option(e.getKey(), e.getValue(), w == null ? 0 : w.count));
        }

        // Ids first (the exact choice), then the most specific tags: fewest members, common "c:" tags before
        // mod-private ones of the same size, then by name.
        out.sort((a, b) -> {
            boolean ia = (a.kinds & (KIND_ITEM_ID | KIND_FLUID_ID)) != 0, ib = (b.kinds & (KIND_ITEM_ID | KIND_FLUID_ID)) != 0;

            if (ia != ib)
                return ia ? -1 : 1;

            if (a.count != b.count)
                return Integer.compare(a.count, b.count);

            boolean ca = a.id.startsWith("c:"), cb = b.id.startsWith("c:");

            if (ca != cb)
                return ca ? -1 : 1;

            return a.id.compareTo(b.id);
        });
        return out;
    }

    @SuppressWarnings("deprecation")
    private static void addFluid(Map<String, Integer> kinds, Fluid fluid) {
        kinds.merge(BuiltInRegistries.FLUID.getKey(fluid).toString(), KIND_FLUID_ID, (a, b) -> a | b);
        fluid.builtInRegistryHolder().tags().forEach(t -> kinds.merge(t.location().toString(), KIND_FLUID_TAG, (a, b) -> a | b));
    }

    /** Short lower-case label for a word's kind. */
    public static String kindKey(int kinds) {
        if ((kinds & KIND_ITEM_ID) != 0)
            return "item";

        if ((kinds & KIND_FLUID_ID) != 0)
            return "fluid";

        if ((kinds & KIND_FLUID_TAG) != 0 && (kinds & (KIND_ITEM_TAG | KIND_BLOCK_TAG)) == 0)
            return "fluidTag";

        if ((kinds & KIND_BLOCK_TAG) != 0 && (kinds & KIND_ITEM_TAG) == 0)
            return "blockTag";

        return "tag";
    }

    /** Words for a lower-cased query: {@code ns:path-prefix} or a bare path prefix (any namespace). */
    public List<Word> search(String query, int limit) {
        String q = query.toLowerCase(Locale.ROOT);
        List<Word> out = new ArrayList<>();

        int colon = q.indexOf(':');

        if (colon >= 0) {
            String namespace = q.substring(0, colon + 1), rest = q.substring(colon + 1);

            for (Word w : withPrefix(namespace).values())
                if (w.id.startsWith(q) || (rest.length() >= 3 && path(w.id).contains(rest)))
                    out.add(w);
        } else
            for (Word w : words.values())
                if (path(w.id).startsWith(q) || (q.length() >= 3 && path(w.id).contains(q)))
                    out.add(w);

        out.sort((a, b) -> {
            // tags before ids, then path-prefix before "contains", then bigger before smaller, then by name
            if (a.isTag() != b.isTag())
                return a.isTag() ? -1 : 1;

            boolean pa = colon >= 0 ? a.id.startsWith(q) : path(a.id).startsWith(q), pb = colon >= 0 ? b.id.startsWith(q) : path(b.id).startsWith(q);

            if (pa != pb)
                return pa ? -1 : 1;

            if (a.count != b.count)
                return Integer.compare(b.count, a.count);

            return a.id.compareTo(b.id);
        });
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    public Set<String> namespaces() {
        return tagNamespaces.keySet();
    }

    @Override
    public String toString() {
        return "TagUniverse[" + itemCount + " items, " + fluidCount + " fluids, " + words.size() + " words]";
    }
}
