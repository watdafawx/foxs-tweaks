package dev.watdafawx.foxstweaks.wires;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * How a wire uses its level: all it can, unless the player set it slower.
 *
 * @param batch how much one operation moves; 0: the most the level can
 * @param delay ticks between two operations; 0: the fewest the level can. It does not make up for a longer one with more at once
 */
public record WirePace(long batch, int delay) {
    /** A minute. */
    public static final int LONGEST = 1200;
    public static final WirePace FULL = new WirePace(0, 0);

    static final MapCodec<WirePace> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.LONG.optionalFieldOf("batch", 0L).forGetter(WirePace::batch),
            Codec.INT.optionalFieldOf("delay", 0).forGetter(WirePace::delay))
            .apply(i, WirePace::new));

    public WirePace {
        batch = Math.max(0, batch);
        delay = Math.clamp(delay, 0, LONGEST);
    }

    /** What one operation moves at that level. */
    public long batch(Tier tier, Kind kind) {
        var most = tier.amount(kind);
        return batch == 0 ? most : Math.min(batch, most);
    }

    /** Ticks between two operations at that level. */
    public int delay(Tier tier, Kind kind) {
        return Math.max(tier.ticks(kind), delay);
    }

    /** The same without what that level cannot do or does anyway: such a wire gets faster with its network. */
    public WirePace at(Tier tier, Kind kind) {
        return kind.moves() ? new WirePace(batch >= tier.amount(kind) ? 0 : batch, delay <= tier.ticks(kind) ? 0 : delay) : FULL;
    }
}
