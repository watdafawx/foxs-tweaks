package dev.watdafawx.foxstweaks.tagcard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEKey;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.tag.TagExpression;

/**
 * AE2's filter for a device holding a Tag Card. Each filter slot is a rule (the exact item, or the tag picked for it),
 * the include expression is one more; a key is listed when any rule matches (all of them with "match all") and nothing
 * excludes it. With no positive rule it is "everything but what is excluded". An expression with an error matches
 * nothing, as ExtendedAE's tag bus does. Verdicts are memoised per item / fluid and dropped when tags reload.
 */
public final class TagPartitionList implements IPartitionList {
    private final List<AEKey> slotKeys;
    private final List<Predicate<AEKey>> wanted = new ArrayList<>();
    private final List<Predicate<AEKey>> vetoed = new ArrayList<>();
    private final boolean matchAll;
    /** Exact slot items tell variants of one item apart, so their verdicts cannot be shared by item. */
    private boolean perItem = true;
    private final Map<Object, Boolean> memo = new IdentityHashMap<>();
    private int generation = TagCards.tagGeneration;

    public TagPartitionList(Collection<AEKey> keys, FuzzyMode fuzzy, TagCardFilter filter) {
        this.slotKeys = List.copyOf(keys);
        this.matchAll = filter.matchAll();

        for (var key : slotKeys) {
            var pick = filter.picks().get(key.getId().toString());

            if (pick == null || pick.term().isEmpty()) {
                var exact = IPartitionList.builder();
                exact.add(key);

                if (fuzzy != null)
                    exact.fuzzyMode(fuzzy);

                var list = exact.build();
                (pick != null && pick.exclude() ? vetoed : wanted).add(list::isListed);
                perItem = false;
            } else {
                var term = TagExpression.parse(TagExpression.storable(pick.term()));
                (pick.exclude() ? vetoed : wanted).add(k -> matches(term, k));
            }
        }

        if (!filter.include().isBlank()) {
            var include = TagExpression.parse(filter.include());
            wanted.add(k -> matches(include, k));
        }

        if (!filter.exclude().isBlank()) {
            var exclude = TagExpression.parse(filter.exclude());
            // A broken exclude vetoes everything rather than nothing.
            vetoed.add(k -> !exclude.valid() || matches(exclude, k));
        }
    }

    private static boolean matches(TagExpression expression, AEKey key) {
        var inputs = TagOptions.inputs(key);
        return inputs.length > 0 && expression.eval(inputs) == 1;
    }

    @Override
    public boolean isListed(AEKey key) {
        if (generation != TagCards.tagGeneration) {
            generation = TagCards.tagGeneration;
            memo.clear();
        }

        return perItem ? memo.computeIfAbsent(key.getPrimaryKey(), k -> eval(key)) : eval(key);
    }

    private boolean eval(AEKey key) {
        for (var rule : vetoed)
            if (rule.test(key))
                return false;

        if (wanted.isEmpty())
            return true;

        return matchAll ? wanted.stream().allMatch(r -> r.test(key)) : wanted.stream().anyMatch(r -> r.test(key));
    }

    /** Never empty: the card itself is a filter, even with no slot set. */
    @Override
    public boolean isEmpty() {
        return false;
    }

    @Override
    public Iterable<AEKey> getItems() {
        return slotKeys;
    }
}
