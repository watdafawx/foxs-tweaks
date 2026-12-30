package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;

/**
 * A route from one box to another. It moves from the nodes of {@code from} into the nodes of {@code to} and nowhere else.
 *
 * @param filter   item or fluid ids, or {@code #namespace:tag}; empty allows everything
 * @param deny     the filter lists what must not move
 * @param keep     leave at least this many of each moved resource in the source box as a whole (all its nodes together)
 * @param priority wires leaving one box run highest first
 * @param fromSide block face taken from; empty picks one that works
 * @param toSide   block face put into; empty picks one that works
 * @param upgrade  the level put on this wire. Only {@link WireGraph#upgrade} changes it, never a chart's new settings: it is paid for
 * @param craft    keep this many of each thing in the target box as a whole and no more, and have AE2 craft what its storage lacks; 0: off
 * @param boost    a soul wire: as how many Soul Surges it works on each block, 1 to {@link #MAX_BOOST}
 */
public record Wire(int id, int from, int to, Kind kind, List<String> filter, boolean deny, long keep, int priority,
        Split split, boolean enabled, Optional<Direction> fromSide, Optional<Direction> toSide, Optional<Upgrade> upgrade, long craft, int boost) {
    public static final int MAX_FILTER = 64;
    /** A block has six sides for surges. */
    public static final int MAX_BOOST = 6;
    /** What it has crafted is in CPUs and storage of the player: a slip of the finger must not fill those. */
    public static final long MAX_CRAFT = 1_000_000;

    public static final Codec<Wire> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("id").forGetter(Wire::id),
            Codec.INT.fieldOf("from").forGetter(Wire::from),
            Codec.INT.fieldOf("to").forGetter(Wire::to),
            Kind.CODEC.fieldOf("kind").forGetter(Wire::kind),
            Codec.STRING.listOf().optionalFieldOf("filter", List.of()).forGetter(Wire::filter),
            Codec.BOOL.optionalFieldOf("deny", false).forGetter(Wire::deny),
            Codec.LONG.optionalFieldOf("keep", 0L).forGetter(Wire::keep),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(Wire::priority),
            Split.CODEC.optionalFieldOf("split", Split.PRIORITY).forGetter(Wire::split),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Wire::enabled),
            Direction.CODEC.optionalFieldOf("fromSide").forGetter(Wire::fromSide),
            Direction.CODEC.optionalFieldOf("toSide").forGetter(Wire::toSide),
            Upgrade.CODEC.optionalFieldOf("upgrade").forGetter(Wire::upgrade),
            Codec.LONG.optionalFieldOf("craft", 0L).forGetter(Wire::craft),
            Codec.INT.optionalFieldOf("boost", 1).forGetter(Wire::boost))
            .apply(i, Wire::new));

    public Wire {
        filter = List.copyOf(filter.size() > MAX_FILTER ? filter.subList(0, MAX_FILTER) : filter);
        keep = Math.max(0, keep);
        craft = kind.craftable() ? Math.clamp(craft, 0, MAX_CRAFT) : 0;
        boost = Math.clamp(boost, 1, MAX_BOOST);
    }

    /** Without a say about the upgrade: the wire it replaces keeps its own. Crafts nothing. */
    public Wire(int id, int from, int to, Kind kind, List<String> filter, boolean deny, long keep, int priority, Split split, boolean enabled,
            Optional<Direction> fromSide, Optional<Direction> toSide) {
        this(id, from, to, kind, filter, deny, keep, priority, split, enabled, fromSide, toSide, Optional.empty(), 0, 1);
    }

    public static Wire create(int id, int from, int to, Kind kind) {
        return new Wire(id, from, to, kind, List.of(), false, 0, 0, Split.PRIORITY, true, Optional.empty(), Optional.empty());
    }

    public Wire switchedOff() {
        return new Wire(id, from, to, kind, filter, deny, keep, priority, split, false, fromSide, toSide, upgrade, craft, boost);
    }

    public Wire withEnds(int newId, int newFrom, int newTo) {
        return new Wire(newId, newFrom, newTo, kind, filter, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, boost);
    }

    /**
     * The other way round. Each block keeps the face it was used on; filter, level and the rest stay. Crafting a stock goes off: it would
     * start to fill the other box.
     */
    public Wire reversed() {
        return new Wire(id, to, from, kind, filter, deny, keep, priority, split, enabled, toSide, fromSide, upgrade, 0, boost);
    }

    public Wire withSides(Optional<Direction> source, Optional<Direction> target) {
        return new Wire(id, from, to, kind, filter, deny, keep, priority, split, enabled, source, target, upgrade, craft, boost);
    }

    public Wire withUpgrade(Optional<Upgrade> value) {
        return new Wire(id, from, to, kind, filter, deny, keep, priority, split, enabled, fromSide, toSide, value, craft, boost);
    }

    public Wire withCraft(long amount) {
        return new Wire(id, from, to, kind, filter, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, amount, boost);
    }

    public Wire withBoost(int level) {
        return new Wire(id, from, to, kind, filter, deny, keep, priority, split, enabled, fromSide, toSide, upgrade, craft, level);
    }

    /** Whether it keeps a stock. That needs a list of what: "everything but" would craft whatever the network can. */
    public boolean crafts() {
        return craft > 0 && !deny && !filter.isEmpty();
    }

    /** Its own level. That of the network may be higher. */
    public Tier tier() {
        return upgrade.map(Upgrade::tier).orElse(Tier.BASIC);
    }
}
