package dev.watdafawx.foxstweaks.raven;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/** What one Bookshelf of the Raven gives a table: the three sliders (0-100) and the three switches. */
public record RavenShelfSettings(int eterna, int quanta, int arcana, boolean treasure, boolean stable, boolean clues) {
    public static final RavenShelfSettings DEFAULT = new RavenShelfSettings(30, 15, 0, false, false, false);

    public static final Codec<RavenShelfSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("eterna", 0).forGetter(RavenShelfSettings::eterna),
            Codec.INT.optionalFieldOf("quanta", 0).forGetter(RavenShelfSettings::quanta),
            Codec.INT.optionalFieldOf("arcana", 0).forGetter(RavenShelfSettings::arcana),
            Codec.BOOL.optionalFieldOf("treasure", false).forGetter(RavenShelfSettings::treasure),
            Codec.BOOL.optionalFieldOf("stable", false).forGetter(RavenShelfSettings::stable),
            Codec.BOOL.optionalFieldOf("clues", false).forGetter(RavenShelfSettings::clues)
    ).apply(i, RavenShelfSettings::new));

    public static final StreamCodec<ByteBuf, RavenShelfSettings> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, RavenShelfSettings::eterna,
            ByteBufCodecs.VAR_INT, RavenShelfSettings::quanta,
            ByteBufCodecs.VAR_INT, RavenShelfSettings::arcana,
            ByteBufCodecs.BOOL, RavenShelfSettings::treasure,
            ByteBufCodecs.BOOL, RavenShelfSettings::stable,
            ByteBufCodecs.BOOL, RavenShelfSettings::clues,
            RavenShelfSettings::new);

    /** The nearest settings the server's caps allow. Applied on write and again on read, so lowering a cap reaches placed shelves. */
    public RavenShelfSettings capped() {
        return new RavenShelfSettings(
                Mth.clamp(eterna, 0, RavenShelf.cap(0)),
                Mth.clamp(quanta, 0, RavenShelf.cap(1)),
                Mth.clamp(arcana, 0, RavenShelf.cap(2)),
                treasure && RavenShelf.allowed(0),
                stable && RavenShelf.allowed(1),
                clues && RavenShelf.allowed(2));
    }

    public int stat(int row) {
        return row == 0 ? eterna : row == 1 ? quanta : arcana;
    }

    public boolean flag(int index) {
        return index == 0 ? treasure : index == 1 ? stable : clues;
    }

    public RavenShelfSettings withStat(int row, int value) {
        return new RavenShelfSettings(row == 0 ? value : eterna, row == 1 ? value : quanta, row == 2 ? value : arcana, treasure, stable, clues);
    }

    public RavenShelfSettings withFlag(int index, boolean on) {
        return new RavenShelfSettings(eterna, quanta, arcana, index == 0 ? on : treasure, index == 1 ? on : stable, index == 2 ? on : clues);
    }

    /** Every slider at the server's cap: the shelf is awakened. */
    public boolean maxed() {
        for (int row = 0; row < 3; row++)
            if (stat(row) < Math.max(1, RavenShelf.cap(row)))
                return false;
        return true;
    }
}
