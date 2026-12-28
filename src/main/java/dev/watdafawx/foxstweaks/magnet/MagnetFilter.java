package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

/**
 * One slot of the filter row: what it matches and the one thing that happens to it.
 *
 * <p>How many to stop at or to keep is up to each entry ({@link Rule#amount()}).
 *
 * <p>{@code to} is where a Magnetar puts it. {@code spill} and {@code still} only come from settings made before 1.177.0, so
 * those go on working as they did ({@link OldFilters}): further destinations once {@code to} is full, and leaving the item where
 * it lies to act only on what the player walks over. Changing the action in the screen clears them.
 */
public record MagnetFilter(List<Rule> rules, Action action, Dest to, List<Dest> spill, boolean paused, boolean still) {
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
            Rule.named(Dest.class).optionalFieldOf("to", Dest.MOUNTED).forGetter(MagnetFilter::to),
            Rule.named(Dest.class).listOf().optionalFieldOf("spill", List.of()).forGetter(MagnetFilter::spill),
            Codec.BOOL.optionalFieldOf("paused", false).forGetter(MagnetFilter::paused),
            Codec.BOOL.optionalFieldOf("still", false).forGetter(MagnetFilter::still)
    ).apply(i, MagnetFilter::new));

    public static MagnetFilter of(Action action, Rule... rules) {
        return new MagnetFilter(List.of(rules), action, Dest.MOUNTED, List.of(), false, false);
    }

    public boolean matches(ItemStack stack) {
        for (Rule rule : rules)
            if (rule.matches(stack))
                return true;

        return false;
    }

    /** The entry whose number counts for this item: the narrowest that matches, of several the first. */
    private @Nullable Rule numbered(ItemStack stack) {
        // Matching them all is only worth it if there is a number.
        if (rules.stream().noneMatch(r -> r.amount() + r.limit() > 0))
            return null;

        Rule best = null;
        for (Rule rule : rules)
            if ((best == null || rule.breadth() < best.breadth()) && rule.matches(stack))
                best = rule;

        return best;
    }

    /** How many of this item to stop at or to keep, 0 for no number. */
    public int amount(ItemStack stack) {
        Rule rule = numbered(stack);
        return rule == null ? 0 : rule.amount();
    }

    /** Whether a magnet draws in anything at all of what this matches. */
    public boolean pulls() {
        return action != Action.LEAVE && !still;
    }

    /** How many of this item the player may carry before a magnet stops drawing it in, 0 for no end. */
    public int most(ItemStack stack) {
        Rule rule = numbered(stack);
        return rule == null ? 0 : action == Action.TAKE ? rule.amount() : rule.limit();
    }

    /** Whether any of what it matches ends up somewhere: not left lying, and not all of it voided. */
    public boolean stores() {
        return action != Action.LEAVE && (action != Action.VOID || rules.stream().anyMatch(r -> r.amount() > 0));
    }

    /** Where a Magnetar puts it, first choice first. */
    public List<Dest> dests() {
        List<Dest> all = new ArrayList<>(List.of(action == Action.AE2 ? Dest.ME : to));
        all.addAll(spill);
        return all;
    }

    public MagnetFilter withRules(List<Rule> next) {
        return new MagnetFilter(List.copyOf(next), action, to, spill, paused, still);
    }

    /** The numbers stay: 64 to stop at become 64 to keep, and Leave has no use for them until it is something else again. */
    public MagnetFilter act(Action next) {
        return next == action ? this : new MagnetFilter(rules.stream().map(r -> r.limited(0)).toList(), next, to, List.of(), paused, false);
    }

    /** The same number for every entry. */
    public MagnetFilter counted(int next) {
        return withRules(rules.stream().map(r -> r.counted(next)).toList());
    }

    public MagnetFilter to(Dest next) {
        return new MagnetFilter(rules, action, next, List.of(), paused, still);
    }

    public MagnetFilter spilling(List<Dest> next) {
        return new MagnetFilter(rules, action, to, List.copyOf(next), paused, still);
    }

    public MagnetFilter paused(boolean next) {
        return new MagnetFilter(rules, action, to, spill, next, still);
    }

    public MagnetFilter still(boolean next) {
        return new MagnetFilter(rules, action, to, spill, paused, next);
    }

    /** Everything but the entries is the same. */
    boolean alike(MagnetFilter other) {
        return withRules(List.of()).equals(other.withRules(List.of()));
    }

    /** Server-side bounds for what a client sends. */
    MagnetFilter sanitised(int mostRules) {
        return new MagnetFilter(rules.stream().limit(mostRules).map(Rule::sanitised).filter(Objects::nonNull).toList(), action, to,
                spill.stream().distinct().filter(d -> d != (action == Action.AE2 ? Dest.ME : to)).limit(7).toList(), paused, still);
    }
}
