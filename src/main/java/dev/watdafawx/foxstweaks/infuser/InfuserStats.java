package dev.watdafawx.foxstweaks.infuser;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * What an Enchanting Infuser remembers for the Apothic Enchanting integration: which mode its screen shows and the
 * Eterna / Quanta / Arcana values the player dialled in. A stat of {@link #AUTO} (-1) means "follow the shelves", which
 * is also the state of every infuser that was never touched. Values are whole points, like the Raven table's sliders.
 */
public record InfuserStats(boolean infusion, int eterna, int quanta, int arcana) {
    public static final int AUTO = -1;
    public static final InfuserStats DEFAULT = new InfuserStats(false, AUTO, AUTO, AUTO);

    public static final Codec<InfuserStats> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.BOOL.optionalFieldOf("infusion", false).forGetter(InfuserStats::infusion),
            Codec.INT.optionalFieldOf("eterna", AUTO).forGetter(InfuserStats::eterna),
            Codec.INT.optionalFieldOf("quanta", AUTO).forGetter(InfuserStats::quanta),
            Codec.INT.optionalFieldOf("arcana", AUTO).forGetter(InfuserStats::arcana)
    ).apply(inst, InfuserStats::new));

    /** True when the stats follow the shelves (no slider was set since the last "Shelves" click). */
    public boolean auto() {
        return eterna < 0 || quanta < 0 || arcana < 0;
    }

    public InfuserStats withInfusion(boolean value) {
        return new InfuserStats(value, eterna, quanta, arcana);
    }
}
