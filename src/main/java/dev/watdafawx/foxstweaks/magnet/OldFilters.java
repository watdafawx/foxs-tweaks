package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.watdafawx.foxstweaks.magnet.FilterList.Full;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.Rule.By;
import dev.watdafawx.foxstweaks.magnet.Rule.Tri;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

/**
 * Reads what magnets and Magnetars were set to before 1.177.0 and turns it into one {@link FilterList} that does the same.
 *
 * <p>There used to be separate lists that were looked at one after the other (void, then AE2 or the pickup list, then the
 * sides), so what happened to an item could come from two or three lists at once. A row where the first match decides needs
 * an entry for each such overlap in front of the plain ones; {@link #meet} works out which overlaps can exist at all, so
 * settings without any come out as short as they went in. Every old entry is kept unless an earlier filter always decides.
 */
public final class OldFilters {
    /** Overlap entries made at most per device; past that only the plain entries follow. */
    private static final int MOST = 640;

    private OldFilters() {
    }

    public record Entry(Rule rule, int amount, Optional<Direction> side, int priority, boolean me) {
        /** The rule reads the same field as a number of its own, but what it meant depended on the list. */
        public Entry {
            rule = rule.counted(0);
        }

        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Rule.MAP_CODEC.forGetter(Entry::rule),
                Codec.INT.optionalFieldOf("amount", 0).forGetter(Entry::amount),
                Direction.CODEC.optionalFieldOf("side").forGetter(Entry::side),
                Codec.INT.optionalFieldOf("priority", 0).forGetter(Entry::priority),
                Codec.BOOL.optionalFieldOf("me", false).forGetter(Entry::me)
        ).apply(i, Entry::new));
    }

    /** {@code whitelist}: only listed items match; otherwise everything except them does. */
    public record Filter(boolean whitelist, List<Entry> rules) {
        public static final Codec<Filter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.fieldOf("whitelist").forGetter(Filter::whitelist),
                Entry.CODEC.listOf().fieldOf("rules").forGetter(Filter::rules)
        ).apply(i, Filter::new));
    }

    /** Which side a Magnetar put what: all matching entries, highest priority first; the rest elsewhere. */
    public record Routing(List<Entry> rules, Optional<Direction> rest, boolean me, boolean fallback, boolean automatic) {
        public static final Routing NONE = new Routing(List.of(), Optional.empty(), false, true, true);
        public static final Codec<Routing> CODEC = RecordCodecBuilder.create(i -> i.group(
                Entry.CODEC.listOf().optionalFieldOf("rules", List.of()).forGetter(Routing::rules),
                Direction.CODEC.optionalFieldOf("rest").forGetter(Routing::rest),
                Codec.BOOL.optionalFieldOf("me", false).forGetter(Routing::me),
                Codec.BOOL.optionalFieldOf("fallback", true).forGetter(Routing::fallback),
                Codec.BOOL.optionalFieldOf("automatic").forGetter(r -> Optional.of(r.automatic()))
        ).apply(i, (rules, rest, me, fallback, auto) -> new Routing(rules, rest, me, fallback,
                auto.orElse(rules.isEmpty() && rest.isEmpty() && !me))));
    }

    /** A magnet's; the booleans were its flags of the same name. */
    public static FilterList magnet(Filter pickup, Filter ae, List<Entry> voids, boolean aeOn, boolean aeOverflow, boolean voidOn,
            boolean protect) {
        var out = new Row();
        List<Entry> listed = pickup.rules();
        List<Entry> network = ae.rules();
        boolean only = pickup.whitelist();

        // Void came first, but only on touch for what the pickup list did not pull.
        for (Entry v : voids) {
            MagnetFilter destroy = MagnetFilter.of(Action.VOID);
            if (voidOn)
                for (Entry p : listed)
                    out.add(meet(v.rule(), p.rule()), destroy.still(!only), v.amount(), only ? p.amount() : 0);
            out.add(v.rule(), destroy.still(voidOn && only).paused(!voidOn), v.amount(), 0);
        }

        if (!aeOn)
            for (Entry a : network)
                out.add(a.rule(), MagnetFilter.of(ae.whitelist() ? Action.AE2 : Action.TAKE).paused(true),
                        ae.whitelist() ? a.amount() : 0, 0);

        MagnetFilter send = MagnetFilter.of(Action.AE2);
        MagnetFilter rest;

        if (aeOn && ae.whitelist()) {
            for (Entry a : network) {
                for (Entry p : listed)
                    out.add(meet(a.rule(), p.rule()), send.still(!only), a.amount(), only ? p.amount() : 0);
                out.add(a.rule(), send.still(only), a.amount(), 0);
            }
        } else if (aeOn) {
            // Everything except this list went to the network.
            for (Entry a : network) {
                for (Entry p : listed)
                    out.add(meet(a.rule(), p.rule()), MagnetFilter.of(only ? Action.TAKE : Action.LEAVE), only ? p.amount() : 0, 0);
                out.add(a.rule(), MagnetFilter.of(only ? Action.LEAVE : Action.TAKE), 0, 0);
            }
        }

        boolean all = aeOn && !ae.whitelist();
        for (Entry p : listed)
            out.add(p.rule(), all ? send.still(!only) : MagnetFilter.of(only ? Action.TAKE : Action.LEAVE),
                    only && !all ? p.amount() : 0, only && all ? p.amount() : 0);

        if (all)
            rest = send.still(only);
        else
            rest = MagnetFilter.of(only ? Action.LEAVE : Action.TAKE);

        return new FilterList(out.filters(), rest, aeOverflow ? Full.AE2 : Full.LEAVE, protect, true).sanitised();
    }

    /** A Magnetar's; {@code mounted} is the side it is attached to. */
    public static FilterList magnetar(Filter collect, List<Entry> voids, boolean protect, Routing routing, Direction mounted) {
        var out = new Row();
        List<Region> regions = regions(routing.rules(), mounted);
        Dest other = routing.me() ? Dest.ME : routing.automatic() ? Dest.AUTO : side(routing.rest(), mounted);
        boolean only = collect.whitelist();

        for (Entry v : voids) {
            MagnetFilter destroy = MagnetFilter.of(Action.VOID);
            // Where it goes only matters for what is kept.
            if (v.amount() > 0)
                for (Region r : regions)
                    out.add(meet(v.rule(), r.rule()), aimed(destroy, r.to()), v.amount(), 0);
            out.add(v.rule(), destroy.to(other), v.amount(), 0);
        }

        MagnetFilter store = MagnetFilter.of(Action.TAKE);
        for (Entry c : collect.rules()) {
            if (only)
                for (Region r : regions)
                    out.add(meet(c.rule(), r.rule()), aimed(store, r.to()), c.amount(), 0);
            out.add(c.rule(), only ? aimed(store, List.of(other)) : MagnetFilter.of(Action.LEAVE), only ? c.amount() : 0, 0);
        }

        // With a list of what to collect, a side by itself collected nothing.
        for (Region r : regions)
            if (!only)
                out.add(r.rule(), aimed(store, r.to()), 0, 0);
            else if (r.whole())
                out.add(r.rule(), aimed(store, r.to()).paused(true), 0, 0);

        MagnetFilter rest = only ? MagnetFilter.of(Action.LEAVE).to(other) : aimed(store, List.of(other));
        return new FilterList(out.filters(), rest, Full.LEAVE, protect, routing.fallback()).sanitised();
    }

    private static MagnetFilter aimed(MagnetFilter filter, List<Dest> to) {
        if (filter.action() == Action.TAKE && to.getFirst() == Dest.ME)
            return new MagnetFilter(filter.rules(), Action.AE2, Dest.MOUNTED, to.subList(1, to.size()), false, false);

        return filter.to(to.getFirst()).spilling(to.subList(1, to.size()));
    }

    private static Dest side(Optional<Direction> side, Direction mounted) {
        return side.isEmpty() || side.get() == mounted ? Dest.MOUNTED : Dest.of(side.get());
    }

    /** What several side entries at once matched, and where it then went. {@code whole}: one entry by itself. */
    private record Region(Rule rule, List<Dest> to, boolean whole) {
    }

    /** Most entries first, then by rank: the first region an item is in is made of all the destinations it had. */
    private static List<Region> regions(List<Entry> rules, Direction mounted) {
        List<Entry> ranked = rules.stream().sorted(Comparator.comparingInt(Entry::priority).reversed()).toList();
        List<List<Region>> bySize = new ArrayList<>();
        List<Region> grown = new ArrayList<>();
        List<Integer> last = new ArrayList<>();

        for (int i = 0; i < ranked.size(); i++) {
            Entry e = ranked.get(i);
            grown.add(new Region(e.rule(), List.of(e.me() ? Dest.ME : side(e.side(), mounted)), true));
            last.add(i);
        }

        List<Region> single = List.copyOf(grown);
        int made = 0;

        while (!grown.isEmpty()) {
            bySize.addFirst(List.copyOf(grown));
            List<Region> next = new ArrayList<>();
            List<Integer> nextLast = new ArrayList<>();

            for (int g = 0; g < grown.size(); g++)
                for (int i = last.get(g) + 1; i < single.size() && made < MOST; i++) {
                    Dest to = single.get(i).to().getFirst();
                    Rule both = grown.get(g).to().contains(to) ? null : meet(grown.get(g).rule(), single.get(i).rule());
                    if (both == null)
                        continue;

                    List<Dest> dests = new ArrayList<>(grown.get(g).to());
                    dests.add(to);
                    next.add(new Region(both, dests, false));
                    nextLast.add(i);
                    made++;
                }

            grown = next;
            last = nextLast;
        }

        return bySize.stream().flatMap(List::stream).toList();
    }

    /** Entries in order, gathered into filters where that cannot change which one is met first. */
    private static final class Row {
        private final List<MagnetFilter> filters = new ArrayList<>();
        private int overlaps;

        void add(Rule plain, MagnetFilter like, int amount, int limit) {
            if (plain == null || plain.also().isPresent() && ++overlaps > MOST)
                return;

            Rule rule = plain.counted(amount).limited(limit);

            for (MagnetFilter f : filters)
                if (f.rules().stream().anyMatch(rule::same) && (like.paused()
                        // The same thing is already there, in use or not.
                        ? f.action() == like.action() && f.dests().equals(like.dests())
                        // Never reached. A void filter does not count: it is passed over for what must not be destroyed.
                        : !f.paused() && (f.action() != Action.VOID || like.action() == Action.VOID)))
                    return;

            for (int i = filters.size() - 1; i >= 0; i--) {
                MagnetFilter f = filters.get(i);
                if (f.alike(like) && together(f.rules().getFirst(), rule) && f.rules().stream().noneMatch(r -> outranks(rule, r))) {
                    if (f.rules().stream().noneMatch(rule::same)) {
                        List<Rule> more = new ArrayList<>(f.rules());
                        more.add(rule);
                        filters.set(i, f.withRules(more));
                    }
                    return;
                }

                if (!like.paused() && !f.paused() && f.rules().stream().anyMatch(r -> meet(r, rule) != null))
                    break;
            }

            filters.add(like.withRules(List.of(rule)));
        }

        List<MagnetFilter> filters() {
            return filters;
        }
    }

    /** Whether an entry put after another would set the number of an item both match, where the first one did. */
    private static boolean outranks(Rule later, Rule first) {
        return later.breadth() < first.breadth() && (later.amount() != first.amount() || later.limit() != first.limit())
                && meet(first, later) != null;
    }

    /** One filter's conditions are shown and changed for all its entries at once. */
    private static boolean together(Rule a, Rule b) {
        return a.name().equals(b.name()) && a.enchanted() == b.enchanted() && a.durability() == b.durability()
                && a.data().isPresent() == b.data().isPresent() && a.also().isPresent() == b.also().isPresent();
    }

    /** An entry matching what both match; null if nothing can. */
    static Rule meet(Rule a, Rule b) {
        if (a.also().isPresent()) {
            Rule rest = meet(a.also().get(), b);
            return rest == null ? null : meet(a.also(Optional.empty()), rest.also(Optional.empty())) == null ? null : a.also(Optional.of(rest));
        }
        if (b.also().isPresent())
            return meet(b, a);

        if (a.enchanted() != b.enchanted() && a.enchanted() != Tri.EITHER && b.enchanted() != Tri.EITHER
                || a.data().isPresent() && b.data().isPresent() && !a.data().equals(b.data())
                || a.durability() != b.durability() && (a.durability() == Rule.UNUSED && b.durability() > 0
                || b.durability() == Rule.UNUSED && a.durability() > 0))
            return null;

        Rule kind = kind(a, b);
        if (kind == NOTHING)
            return null;

        String name = longer(a.name(), b.name());
        if (kind == null || name == null)
            return a.also(Optional.of(b));

        int worn = a.durability() == 0 ? b.durability() : b.durability() == 0 ? a.durability() : Math.min(a.durability(), b.durability());
        return kind.named(name).enchanted(a.enchanted() == Tri.EITHER ? b.enchanted() : a.enchanted()).worn(worn)
                .exact(a.data().isPresent() ? a.data() : b.data());
    }

    private static final Rule NOTHING = Rule.of("");

    /** The narrower of the two; {@link #NOTHING} if they share no item; null if neither is part of the other. */
    private static Rule kind(Rule a, Rule b) {
        if (a.by() == By.ANY)
            return b;
        if (b.by() == By.ANY)
            return a;
        if (a.by() == b.by())
            return (a.by() == By.ITEM ? a.item().equals(b.item()) : a.value().equals(b.value())) ? a : a.by() == By.TAG ? null : NOTHING;
        if (b.by() == By.ITEM)
            return kind(b, a);
        if (a.by() != By.ITEM)
            return null;

        ResourceLocation id = ResourceLocation.tryParse(a.item());
        if (b.by() == By.MOD)
            return id != null && id.getNamespace().equals(b.value()) ? a : NOTHING;

        // Before the tags are known (a world is being read) it has to be asked every time.
        var holder = id == null ? Optional.<net.minecraft.core.Holder.Reference<net.minecraft.world.item.Item>>empty()
                : BuiltInRegistries.ITEM.getHolder(id);
        ResourceLocation tag = ResourceLocation.tryParse(b.value());
        if (holder.isEmpty() || tag == null)
            return NOTHING;
        if (BuiltInRegistries.ITEM.getTagNames().findAny().isEmpty())
            return null;
        return holder.get().is(TagKey.create(net.minecraft.core.registries.Registries.ITEM, tag)) ? a : NOTHING;
    }

    private static String longer(String a, String b) {
        String x = a.toLowerCase(java.util.Locale.ROOT), y = b.toLowerCase(java.util.Locale.ROOT);
        return x.contains(y) ? a : y.contains(x) ? b : null;
    }
}
