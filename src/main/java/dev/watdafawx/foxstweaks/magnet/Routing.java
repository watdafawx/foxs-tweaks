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
public record Routing(List<Rule> rules, Optional<Direction> rest) {
    public static final Routing NONE = new Routing(List.of(), Optional.empty());

    public static final Codec<Routing> CODEC = RecordCodecBuilder.create(i -> i.group(
            Rule.CODEC.listOf().optionalFieldOf("rules", List.of()).forGetter(Routing::rules),
            Direction.CODEC.optionalFieldOf("rest").forGetter(Routing::rest)
    ).apply(i, Routing::new));

    /** Where to try putting the stack, in order; never empty. */
    public List<Direction> sides(ItemStack stack, Direction mounted) {
        List<Direction> sides = rules.stream().filter(r -> r.matches(stack))
                .sorted(Comparator.comparingInt(Rule::priority).reversed())
                .map(r -> r.side().orElse(mounted)).distinct().toList();
        return sides.isEmpty() ? List.of(rest.orElse(mounted)) : sides;
    }

    Routing sanitised() {
        return new Routing(MagnetSettings.trim(rules), rest);
    }
}
