package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

/**
 * One slot of the filter row: what it matches and the one thing that happens to it.
 *
 * <p>{@code amount} depends on the action, 0 is none. {@link Action#TAKE}: stop once that many are there. {@link Action#VOID}:
 * how many to keep. {@link Action#AE2}: on a magnet how many stay in the inventory, on a Magnetar where to stop.
 *
 * <p>{@code to} is where a Magnetar puts it. The last three only come from settings made before 1.177.0, so those go on
 * working as they did ({@link OldFilters}): {@code spill} are further destinations once {@code to} is full, {@code still}
 * leaves the item where it lies and only acts on what the player walks over, and {@code limit} stops a magnet pulling an
 * AE2 or void item while that many are carried. Changing the action or the amount in the screen clears them.
 */
public record MagnetFilter(List<Rule> rules, Action action, int amount, Dest to, List<Dest> spill, boolean paused, boolean still,
        int limit) {
    public static final int MAX_AMOUNT = 1_000_000;

    /** {@code TAKE} is Take on a magnet and Store on a Magnetar. */
    public enum Action {
        TAKE, AE2, VOID, LEAVE
    }

    /** {@code AUTO} is the ME network while the Magnetar is linked, else the block it is mounted on. */
    public enum Dest {
        AUTO, ME, MOUNTED, DOWN, UP, NORTH, SOUTH, WEST, EAST;

        public static Dest of(Direction side) {
            return valueOf(side.name());
        }

        /** The side it names; {@code mounted} unless it names one itself. */
        public Direction side(Direction mounted) {
            return ordinal() < DOWN.ordinal() ? mounted : Direction.valueOf(name());
        }
    }

    public static final Codec<MagnetFilter> CODEC = RecordCodecBuilder.create(i -> i.group(
            Rule.CODEC.listOf().optionalFieldOf("rules", List.of()).forGetter(MagnetFilter::rules),
            Rule.named(Action.class).fieldOf("action").forGetter(MagnetFilter::action),
            Codec.INT.optionalFieldOf("amount", 0).forGetter(MagnetFilter::amount),
            Rule.named(Dest.class).optionalFieldOf("to", Dest.MOUNTED).forGetter(MagnetFilter::to),
            Rule.named(Dest.class).listOf().optionalFieldOf("spill", List.of()).forGetter(MagnetFilter::spill),
            Codec.BOOL.optionalFieldOf("paused", false).forGetter(MagnetFilter::paused),
            Codec.BOOL.optionalFieldOf("still", false).forGetter(MagnetFilter::still),
            Codec.INT.optionalFieldOf("limit", 0).forGetter(MagnetFilter::limit)
    ).apply(i, MagnetFilter::new));

    public static MagnetFilter of(Action action, Rule... rules) {
        return new MagnetFilter(List.of(rules), action, 0, Dest.MOUNTED, List.of(), false, false, 0);
    }

    public boolean matches(ItemStack stack) {
        for (Rule rule : rules)
            if (rule.matches(stack))
                return true;

        return false;
    }

    /** Whether a magnet draws in what this matches while the player carries that many of it. */
    public boolean pulls(int carried) {
        int most = action == Action.TAKE ? amount : limit;
        return action != Action.LEAVE && !still && (most == 0 || carried < most);
    }

    /** Where a Magnetar puts it, first choice first. */
    public List<Dest> dests() {
        List<Dest> all = new ArrayList<>(List.of(action == Action.AE2 ? Dest.ME : to));
        all.addAll(spill);
        return all;
    }

    public MagnetFilter withRules(List<Rule> next) {
        return new MagnetFilter(List.copyOf(next), action, amount, to, spill, paused, still, limit);
    }

    public MagnetFilter act(Action next) {
        return next == action ? this : new MagnetFilter(rules, next, 0, to, List.of(), paused, false, 0);
    }

    public MagnetFilter counted(int next) {
        return new MagnetFilter(rules, action, Math.clamp(next, 0, MAX_AMOUNT), to, spill, paused, still, 0);
    }

    public MagnetFilter to(Dest next) {
        return new MagnetFilter(rules, action, amount, next, List.of(), paused, still, limit);
    }

    public MagnetFilter spilling(List<Dest> next) {
        return new MagnetFilter(rules, action, amount, to, List.copyOf(next), paused, still, limit);
    }

    public MagnetFilter paused(boolean next) {
        return new MagnetFilter(rules, action, amount, to, spill, next, still, limit);
    }

    public MagnetFilter still(boolean next) {
        return new MagnetFilter(rules, action, amount, to, spill, paused, next, limit);
    }

    public MagnetFilter limited(int next) {
        return new MagnetFilter(rules, action, amount, to, spill, paused, still, next);
    }

    /** Everything but the entries is the same. */
    boolean alike(MagnetFilter other) {
        return withRules(List.of()).equals(other.withRules(List.of()));
    }

    /** Server-side bounds for what a client sends. */
    MagnetFilter sanitised(int mostRules) {
        return new MagnetFilter(rules.stream().limit(mostRules).map(Rule::sanitised).filter(Objects::nonNull).toList(), action,
                action == Action.LEAVE ? 0 : Math.clamp(amount, 0, MAX_AMOUNT), to,
                spill.stream().distinct().filter(d -> d != (action == Action.AE2 ? Dest.ME : to)).limit(7).toList(), paused, still,
                action == Action.TAKE || action == Action.LEAVE ? 0 : Math.clamp(limit, 0, MAX_AMOUNT));
    }
}
