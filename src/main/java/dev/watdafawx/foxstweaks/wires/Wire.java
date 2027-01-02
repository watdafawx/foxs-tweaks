package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;

/**
 * A route from one box to another. It moves from the nodes of {@code from} into the nodes of {@code to} and nowhere else.
 *
 * @param filters  what may move; empty allows everything
 * @param deny     the filters list what must not move
 * @param keep     leave at least this many of each moved resource in the source box as a whole (all its nodes together)
 * @param priority wires leaving one box run highest first
 * @param fromSide block face taken from; empty picks one that works
 * @param toSide   block face put into; empty picks one that works
 * @param upgrade  the level put on this wire. Only {@link WireGraph#upgrade} changes it, never a chart's new settings: it is paid for
 * @param craft    "Stock in target": keep this many of each thing in the target box as a whole and no more, and have AE2 craft what its
 *                 storage lacks; 0: off. Entries of the filters can have their own, as of {@code keep}
 * @param boost    a soul wire: as how many Soul Surges it works on each block, 1 to {@link #MAX_BOOST}
 * @param slots    which slots it uses at each end; only of an item wire
 */
public record Wire(int id, int from, int to, Kind kind, WireFilter filters, boolean deny, long keep, int priority, Split split, boolean enabled,
        Optional<Direction> fromSide, Optional<Direction> toSide, Optional<Upgrade> upgrade, long craft, int boost, WirePace pace, SlotRules slots) {
    /** A block has six sides for surges. */
    public static final int MAX_BOOST = 6;
    /** The most AE2 is asked for at once. It is in CPUs and storage of the player: a slip of the finger must not fill those. */
    public static final long MAX_ORDER = 1_000_000;

    public static final Codec<Wire> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("id").forGetter(Wire::id),
            Codec.INT.fieldOf("from").forGetter(Wire::from),
            Codec.INT.fieldOf("to").forGetter(Wire::to),
            Kind.CODEC.fieldOf("kind").forGetter(Wire::kind),
            WireFilter.CODEC.forGetter(Wire::filters),
            Codec.BOOL.optionalFieldOf("deny", false).forGetter(Wire::deny),
            Codec.LONG.optionalFieldOf("keep", 0L).forGetter(Wire::keep),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(Wire::priority),
            Split.CODEC.optionalFieldOf("split", Split.PRIORITY).forGetter(Wire::split),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Wire::enabled),
            Direction.CODEC.optionalFieldOf("fromSide").forGetter(Wire::fromSide),
            Direction.CODEC.optionalFieldOf("toSide").forGetter(Wire::toSide),
            Upgrade.CODEC.optionalFieldOf("upgrade").forGetter(Wire::upgrade),
            Codec.LONG.optionalFieldOf("craft", 0L).forGetter(Wire::craft),
            Codec.INT.optionalFieldOf("boost", 1).forGetter(Wire::boost),
            // A group takes no more than sixteen.
            Codec.mapPair(WirePace.CODEC, SlotRules.CODEC).forGetter(w -> Pair.of(w.pace, w.slots)))
            .apply(i, (id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, boost, more) -> new Wire(id, from, to, kind,
                    filters, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, boost, more.getFirst(), more.getSecond())));

    public Wire {
        keep = Math.clamp(keep, 0, WireAmounts.MOST);
        craft = kind.filterable() ? Math.clamp(craft, 0, WireAmounts.MOST) : 0;
        boost = Math.clamp(boost, 1, MAX_BOOST);
        slots = kind == Kind.ITEM ? slots : SlotRules.NONE;
    }

    /** Any slot will do. */
    public Wire(int id, int from, int to, Kind kind, WireFilter filters, boolean deny, long keep, int priority, Split split, boolean enabled,
            Optional<Direction> fromSide, Optional<Direction> toSide, Optional<Upgrade> upgrade, long craft, int boost, WirePace pace) {
        this(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, boost, pace, SlotRules.NONE);
    }

    /** Without a say about the upgrade: the wire it replaces keeps its own. Stocks nothing, and as fast as it goes. */
    public Wire(int id, int from, int to, Kind kind, List<String> filter, boolean deny, long keep, int priority, Split split, boolean enabled,
            Optional<Direction> fromSide, Optional<Direction> toSide) {
        this(id, from, to, kind, WireFilter.of(filter), deny, keep, priority, split, enabled, fromSide, toSide, Optional.empty(), 0, 1, WirePace.FULL);
    }

    public static Wire create(int id, int from, int to, Kind kind) {
        return new Wire(id, from, to, kind, List.of(), false, 0, 0, Split.PRIORITY, true, Optional.empty(), Optional.empty());
    }

    /** Everything the filters name. */
    public List<String> filter() {
        return filters.ids();
    }

    public Wire switchedOff() {
        return withEnabled(false);
    }

    /** Another kind starts anew: filters, slots, amounts and pace mean nothing for it. Ends, sides, priority and how it is shared stay. */
    public Wire withKind(Kind next) {
        return new Wire(id, from, to, next, WireFilter.NONE, false, 0, priority, split, enabled, fromSide, toSide, upgrade, 0, 1, WirePace.FULL);
    }

    public Wire withEnds(int newId, int newFrom, int newTo) {
        return new Wire(newId, newFrom, newTo, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, boost, pace, slots);
    }

    /**
     * The other way round. Each block keeps the face it was used on; filters, level and the rest stay. What happens to the amounts, its own
     * and those of its entries, is up to {@link WireAmounts#reversed}. Turned round twice it is the same wire again.
     */
    public Wire reversed() {
        var amounts = new WireAmounts(keep, craft).reversed(canStock());
        return new Wire(id, to, from, kind, filters.reversed(canStock()), deny, amounts.keep(), priority, split, enabled, toSide, fromSide, upgrade, amounts.stock(), boost, pace, slots.reversed());
    }

    /** Whether turning it round changes an amount, which the player is told. */
    public boolean swaps() {
        var turned = reversed();
        return turned.keep != keep || !turned.filters.equals(filters);
    }

    /** Whether "Stock in target" can mean anything: that needs a list of what. "Everything but" would craft whatever the network can. */
    public boolean canStock() {
        return kind.filterable() && !deny && !filters.isEmpty();
    }

    public Wire withEnabled(boolean on) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, on, fromSide, toSide,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withSides(Optional<Direction> source, Optional<Direction> target) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, source, target,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withFilter(WireFilter next, boolean denies) {
        return new Wire(id, from, to, kind, next, denies, keep, priority, split, enabled, fromSide, toSide,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withKeep(long amount) {
        return new Wire(id, from, to, kind, filters, deny, amount, priority, split, enabled, fromSide, toSide,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withPriority(int next) {
        return new Wire(id, from, to, kind, filters, deny, keep, next, split, enabled, fromSide, toSide,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withSplit(Split next) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, next, enabled, fromSide, toSide,
                upgrade, craft, boost, pace, slots);
    }

    public Wire withUpgrade(Optional<Upgrade> value) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide,
                value, craft, boost, pace, slots);
    }

    public Wire withCraft(long amount) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide,
                upgrade, amount, boost, pace, slots);
    }

    public Wire withBoost(int level) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide,
                upgrade, craft, level, pace, slots);
    }

    public Wire withPace(WirePace next) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide,
                upgrade, craft, boost, next, slots);
    }

    public Wire withSlots(SlotRules next) {
        return new Wire(id, from, to, kind, filters, deny, keep, priority, split, enabled, fromSide, toSide,
                upgrade, craft, boost, pace, next);
    }

    // ---- what counts for an entry of the filters

    public long keep(WireFilter.Entry entry) {
        return entry.keep() == WireFilter.Entry.UNSET ? keep : entry.keep();
    }

    /** 0: as much as it takes. */
    public long stock(WireFilter.Entry entry) {
        return !canStock() ? 0 : entry.stock() == WireFilter.Entry.UNSET ? craft : entry.stock();
    }

    /** Whether it keeps a stock of anything. */
    public boolean crafts() {
        return canStock() && filters.slots().stream().anyMatch(s -> s.stream().anyMatch(e -> stock(e) > 0));
    }

    /** Its own level. That of the network may be higher. */
    public Tier tier() {
        return upgrade.map(Upgrade::tier).orElse(Tier.BASIC);
    }
}
