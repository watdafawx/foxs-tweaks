package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/**
 * Which slots an item wire takes from and puts into, and what may be in each. Without a rule for a block any of its slots will do, with one
 * only the chosen ones. A rule is for all blocks of a box or for one of them; that one's own goes before the shared one for the same slot.
 */
public record SlotRules(List<Rule> from, List<Rule> to) {
    public static final SlotRules NONE = new SlotRules(List.of(), List.of());
    /** For each end, and in the filter of one slot. */
    public static final int MOST = 256, ENTRIES = 18;

    /**
     * One slot.
     *
     * @param node   the block it is for; empty for all of the box
     * @param slot   the slot's number in the block itself where that can be told ({@code size} 0), else in what {@code face} shows
     * @param size   how many slots that face had when it was chosen: with another number it may be another slot, and the rule stops
     * @param face   the side it is reached through, whose own rules about putting in and taking out go on counting
     * @param sides  the others that surely show the same slot, a bit for each: one of them may take what {@code face} refuses. 0: not known
     * @param block  the block it was chosen on. In another one the same number means something else
     * @param role   what the slot is for, only to be shown: "fuel"
     * @param use    false only for one block that does not use a slot shared by all
     * @param filter ids, tags and mods as in {@link WireFilter}; empty lets everything through
     */
    public record Rule(Optional<UUID> node, int slot, int size, Direction face, int sides, String block, String role, boolean use, boolean deny, List<String> filter) {
        static final Codec<Rule> CODEC = RecordCodecBuilder.create(i -> i.group(
                net.minecraft.core.UUIDUtil.STRING_CODEC.optionalFieldOf("node").forGetter(Rule::node),
                Codec.INT.fieldOf("slot").forGetter(Rule::slot),
                Codec.INT.optionalFieldOf("size", 0).forGetter(Rule::size),
                Direction.CODEC.fieldOf("face").forGetter(Rule::face),
                Codec.INT.optionalFieldOf("sides", 0).forGetter(Rule::sides),
                Codec.STRING.fieldOf("block").forGetter(Rule::block),
                Codec.STRING.optionalFieldOf("role", "").forGetter(Rule::role),
                Codec.BOOL.optionalFieldOf("use", true).forGetter(Rule::use),
                Codec.BOOL.optionalFieldOf("deny", false).forGetter(Rule::deny),
                Codec.STRING.listOf().optionalFieldOf("filter", List.of()).forGetter(Rule::filter))
                .apply(i, Rule::new));

        public Rule {
            filter = List.copyOf(filter);
        }

        /** Without any sides told apart. */
        public Rule(Optional<UUID> node, int slot, int size, Direction face, String block, String role, boolean use, boolean deny, List<String> filter) {
            this(node, slot, size, face, 0, block, role, use, deny, filter);
        }

        /** Whether both are about the same slot of a block. */
        public boolean same(Rule other) {
            return slot == other.slot && size == other.size && (size == 0 || face == other.face) && block.equals(other.block);
        }

        public Rule of(Optional<UUID> value) {
            return new Rule(value, slot, size, face, sides, block, role, use, deny, filter);
        }

        public Rule used(boolean on) {
            return new Rule(node, slot, size, face, sides, block, role, on, deny, filter);
        }

        public Rule filtered(boolean denies, List<String> next) {
            return new Rule(node, slot, size, face, sides, block, role, true, denies, next);
        }

        /** As a client may have sent anything. */
        private Rule sane() {
            var good = filter.stream().map(WireFilter::clean).filter(java.util.Objects::nonNull).distinct().limit(ENTRIES).toList();
            return new Rule(node, slot, size, face, sides & 63, block, role.matches("[a-z_]{0,16}") ? role : "", use || node.isEmpty(), deny, good);
        }
    }

    public static final Codec<List<Rule>> LIST = Rule.CODEC.listOf();

    /** Not written at all without rules: such a wire is saved as before there were any. */
    static final MapCodec<SlotRules> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            LIST.optionalFieldOf("slotsFrom", List.of()).forGetter(SlotRules::from),
            LIST.optionalFieldOf("slotsTo", List.of()).forGetter(SlotRules::to))
            .apply(i, SlotRules::new));

    public SlotRules {
        from = from.size() > MOST ? List.copyOf(from.subList(0, MOST)) : List.copyOf(from);
        to = to.size() > MOST ? List.copyOf(to.subList(0, MOST)) : List.copyOf(to);
    }

    public boolean isEmpty() {
        return from.isEmpty() && to.isEmpty();
    }

    public List<Rule> at(boolean source) {
        return source ? from : to;
    }

    public SlotRules with(boolean source, List<Rule> rules) {
        return source ? new SlotRules(rules, to) : new SlotRules(from, rules);
    }

    /** Each stays with its block. */
    SlotRules reversed() {
        return new SlotRules(to, from);
    }

    SlotRules sane() {
        return isEmpty() ? this : new SlotRules(sane(from), sane(to));
    }

    private static List<Rule> sane(List<Rule> rules) {
        var good = new ArrayList<Rule>();

        for (var rule : rules)
            if (rule.slot >= 0 && rule.size >= 0 && (rule.size == 0 || rule.slot < rule.size) && ResourceLocation.tryParse(rule.block) != null
                    && find(good, rule.node, rule) == null)
                good.add(rule.sane());

        return good;
    }

    // ---- what counts for a block

    /** The rule of exactly that scope for that slot, or null. */
    public static @org.jetbrains.annotations.Nullable Rule find(List<Rule> rules, Optional<UUID> node, Rule slot) {
        for (var rule : rules)
            if (rule.node.equals(node) && rule.same(slot))
                return rule;

        return null;
    }

    /** What counts for that slot of that block: its own rule, else the shared one. */
    public static @org.jetbrains.annotations.Nullable Rule counting(List<Rule> rules, Optional<UUID> node, Rule slot) {
        var own = node.isEmpty() ? null : find(rules, node, slot);
        return own != null ? own : find(rules, Optional.empty(), slot);
    }

    /** Whether that block may only use chosen slots. */
    public static boolean limits(List<Rule> rules, UUID node) {
        for (var rule : rules)
            if (rule.node.isEmpty() || rule.use && rule.node.get().equals(node))
                return true;

        return false;
    }

    /** The slots that block uses, and those it would if it were the block they were chosen on. */
    public static List<Rule> used(List<Rule> rules, UUID node) {
        var id = Optional.of(node);
        return Stream.concat(rules.stream().filter(r -> r.node.equals(id)), rules.stream().filter(r -> r.node.isEmpty() && find(rules, id, r) == null)).filter(Rule::use).toList();
    }

    // ---- when boxes change

    /** The shared ones turned into own ones of those blocks: for joining their box with one that has other rules. */
    static List<Rule> pinned(List<Rule> rules, List<UUID> nodes) {
        var pinned = new ArrayList<>(rules.stream().filter(r -> r.node.isPresent() && nodes.contains(r.node.get())).toList());

        for (var node : nodes)
            for (var rule : rules)
                if (rule.node.isEmpty() && find(pinned, Optional.of(node), rule) == null)
                    pinned.add(rule.of(Optional.of(node)));

        return pinned;
    }

    SlotRules without(UUID node) {
        return isEmpty() ? this : new SlotRules(without(from, node), without(to, node));
    }

    private static List<Rule> without(List<Rule> rules, UUID node) {
        return rules.stream().filter(r -> r.node.isEmpty() || !r.node.get().equals(node)).toList();
    }
}
