package dev.watdafawx.foxstweaks.magnet;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

/**
 * Which of the blocks around an Item Collector gets what: the sides of every matching rule, highest priority first (list
 * order between equals), each taking what the one before could not; {@code rest} only for an item no rule matches. An
 * empty side is the block the collector is mounted on.
 */
public record Routing(List<Rule> rules, Optional<Direction> rest, boolean me, boolean fallback, boolean automatic) {
    public Routing(List<Rule> rules, Optional<Direction> rest) {
        this(rules, rest, false, true, rules.isEmpty() && rest.isEmpty());
    }

    public Routing withRules(List<Rule> next) {
        return new Routing(next, rest, me, fallback, automatic);
    }

    public static final Routing NONE = new Routing(List.of(), Optional.empty());

    public static final Codec<Routing> CODEC = RecordCodecBuilder.create(i -> i.group(
            Rule.CODEC.listOf().optionalFieldOf("rules", List.of()).forGetter(Routing::rules),
            Direction.CODEC.optionalFieldOf("rest").forGetter(Routing::rest),
            Codec.BOOL.optionalFieldOf("me", false).forGetter(Routing::me),
            Codec.BOOL.optionalFieldOf("fallback", true).forGetter(Routing::fallback),
            Codec.BOOL.optionalFieldOf("automatic").forGetter(r -> Optional.of(r.automatic()))
    ).apply(i, (rules, rest, me, fallback, auto) -> new Routing(rules, rest, me, fallback,
            auto.orElse(rules.isEmpty() && rest.isEmpty() && !me))));

    /** Resolved destinations in priority order. Empty means ME, mounted sides are already resolved. */
    public List<Optional<Direction>> sides(ItemStack stack, Direction mounted, boolean linked) {
        List<Optional<Direction>> sides = rules.stream().filter(r -> r.matches(stack))
                .sorted(Comparator.comparingInt(Rule::priority).reversed())
                .map(r -> r.me() ? Optional.<Direction>empty() : Optional.of(r.side().orElse(mounted))).distinct().toList();
        return sides.isEmpty() ? List.of(me || automatic && linked ? Optional.empty() : Optional.of(rest.orElse(mounted))) : sides;
    }

    Routing sanitised() {
        return withRules(MagnetSettings.trim(rules));
    }
}
