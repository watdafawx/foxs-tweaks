package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.ResourceLocation;

/**
 * What a wire's filters name: up to {@link #SLOTS} of them, each a list of entries. All of them together are one list; the slots are for
 * the player to keep order, and say which entry goes first where two cover the same thing. Never changes, so it is shared freely.
 */
public final class WireFilter {
    public static final int SLOTS = 6, ENTRIES = 64;
    public static final WireFilter NONE = new WireFilter(List.of());
    private static final int LENGTH = 256;

    /**
     * @param id    an id, {@code #namespace:tag}, or {@code @namespace} for all of a mod
     * @param keep  what this entry keeps in the source instead of what its wire does, {@link #UNSET} for that. Of a tag or a mod: of each
     *              thing in it
     * @param stock the same for the target
     */
    public record Entry(String id, long keep, long stock) {
        public static final long UNSET = -1;

        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Entry::id),
                Codec.LONG.optionalFieldOf("keep", UNSET).forGetter(Entry::keep),
                Codec.LONG.optionalFieldOf("stock", UNSET).forGetter(Entry::stock))
                .apply(i, Entry::new));

        public Entry {
            keep = Math.clamp(keep, UNSET, WireAmounts.MOST);
            stock = Math.clamp(stock, UNSET, WireAmounts.MOST);
        }

        public Entry(String id) {
            this(id, UNSET, UNSET);
        }

        /** Whether it does anything else than its wire. */
        public boolean own() {
            return keep != UNSET || stock != UNSET;
        }

        /** A tag or a mod: it stands for many. */
        public boolean group() {
            return id.startsWith("#") || id.startsWith("@");
        }

        private Entry reversed(boolean stocks) {
            var turned = new WireAmounts(keep, stock).reversed(stocks);
            return new Entry(id, turned.keep(), turned.stock());
        }
    }

    /** Without own amounts in one slot it is written as wires always were, a plain list. */
    static final MapCodec<WireFilter> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.listOf().optionalFieldOf("filter").forGetter(f -> f.plain() ? Optional.of(f.ids) : Optional.empty()),
            Entry.CODEC.listOf().listOf().optionalFieldOf("filters").forGetter(f -> f.slots.isEmpty() || f.plain() ? Optional.empty() : Optional.of(f.slots)))
            .apply(i, (old, slots) -> slots.map(WireFilter::new).orElseGet(() -> of(old.orElse(List.of())))));

    private final List<List<Entry>> slots;
    private final List<String> ids;

    /** Empty slots are left out, and what is too much. */
    public WireFilter(List<List<Entry>> slots) {
        this.slots = slots.stream().filter(s -> !s.isEmpty()).limit(SLOTS).map(s -> List.copyOf(s.subList(0, Math.min(ENTRIES, s.size())))).toList();
        ids = this.slots.stream().flatMap(List::stream).map(Entry::id).toList();
    }

    public static WireFilter of(List<String> ids) {
        return ids.isEmpty() ? NONE : new WireFilter(List.of(ids.stream().map(Entry::new).toList()));
    }

    private boolean plain() {
        return slots.size() == 1 && slots.getFirst().stream().noneMatch(Entry::own);
    }

    public List<List<Entry>> slots() {
        return slots;
    }

    /** All that is named, in the order it counts. */
    public List<String> ids() {
        return ids;
    }

    public boolean isEmpty() {
        return ids.isEmpty();
    }

    // ---- changes

    /** With another list in that slot, or in a new one behind the last. */
    public WireFilter with(int slot, List<Entry> entries) {
        var all = new ArrayList<>(slots);

        if (slot < all.size())
            all.set(slot, entries);
        else
            all.add(entries);

        return new WireFilter(all);
    }

    /** With that id at the end of the first slot that has room. The same when it is there already, or when no slot has. */
    public WireFilter plus(String id) {
        if (ids.contains(id))
            return this;

        for (var i = 0; i < SLOTS; i++) {
            var there = i < slots.size() ? slots.get(i) : List.<Entry>of();

            if (there.size() < ENTRIES) {
                var more = new ArrayList<>(there);
                more.add(new Entry(id));
                return with(i, more);
            }
        }

        return this;
    }

    /** Without that id, wherever it is. */
    public WireFilter minus(String id) {
        return new WireFilter(slots.stream().map(s -> s.stream().filter(e -> !e.id.equals(id)).toList()).toList());
    }

    /** See {@link WireAmounts#reversed}. */
    WireFilter reversed(boolean stocks) {
        return new WireFilter(slots.stream().map(s -> s.stream().map(e -> e.reversed(stocks)).toList()).toList());
    }

    /** As a client may have sent anything: only entries that can name something, each once in a slot. */
    WireFilter sane() {
        return new WireFilter(slots.stream().map(s -> {
            var good = new ArrayList<Entry>();

            for (var entry : s) {
                var id = clean(entry.id);

                if (id != null && good.stream().noneMatch(e -> e.id.equals(id)))
                    good.add(new Entry(id, entry.keep, entry.stock));
            }

            return (List<Entry>) good;
        }).toList());
    }

    /** That id in full, or null when it is none. Whether there is such a thing is another matter: its mod may be back tomorrow. */
    private static @Nullable String clean(String id) {
        if (id.isEmpty() || id.length() > LENGTH)
            return null;

        if (id.charAt(0) == '@')
            return id.length() > 1 && ResourceLocation.isValidNamespace(id.substring(1)) ? id : null;

        var tag = id.charAt(0) == '#';
        var name = ResourceLocation.tryParse(tag ? id.substring(1) : id);
        return name == null || name.getPath().isEmpty() ? null : tag ? "#" + name : name.toString();
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof WireFilter filter && slots.equals(filter.slots);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slots);
    }

    @Override
    public String toString() {
        return slots.toString();
    }
}
