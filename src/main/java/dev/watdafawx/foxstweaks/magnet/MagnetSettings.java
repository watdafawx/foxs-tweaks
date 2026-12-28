package dev.watdafawx.foxstweaks.magnet;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Everything a magnet is set to, stored on the item. */
public record MagnetSettings(Flags flags, int range, FilterList filters) {
    public record Flags(boolean enabled, boolean instant, boolean follow, boolean xp, boolean sneakPauses, boolean ignoreOwn,
            boolean noDelay) {
        public static final int ENABLED = 0, INSTANT = 1, FOLLOW = 2, XP = 3, SNEAK_PAUSES = 4, IGNORE_OWN = 5, NO_DELAY = 10;
        /** Before 1.177.0, now part of the {@link FilterList}. The numbers stay taken: they are in saved worlds. */
        private static final int OLD_AE = 6, OLD_AE_OVERFLOW = 7, OLD_VOID = 8, OLD_PROTECT = 9;

        static Flags unpack(int bits) {
            return new Flags(on(bits, ENABLED), on(bits, INSTANT), on(bits, FOLLOW), on(bits, XP), on(bits, SNEAK_PAUSES),
                    on(bits, IGNORE_OWN), on(bits, NO_DELAY));
        }

        private static boolean on(int bits, int bit) {
            return (bits & 1 << bit) != 0;
        }

        int pack() {
            return (enabled ? 1 : 0) | (instant ? 1 << INSTANT : 0) | (follow ? 1 << FOLLOW : 0) | (xp ? 1 << XP : 0)
                    | (sneakPauses ? 1 << SNEAK_PAUSES : 0) | (ignoreOwn ? 1 << IGNORE_OWN : 0) | (noDelay ? 1 << NO_DELAY : 0);
        }

        public boolean get(int bit) {
            return on(pack(), bit);
        }

        public Flags toggled(int bit) {
            return unpack(pack() ^ 1 << bit);
        }
    }

    public static final MagnetSettings DEFAULT = new MagnetSettings(new Flags(true, false, true, true, false, true, false), 8,
            FilterList.MAGNET);

    private static final OldFilters.Filter NONE = new OldFilters.Filter(false, List.of()), NOWHERE = new OldFilters.Filter(true, List.of());

    /** Reads what magnets were set to before 1.177.0 as well, and never writes it. */
    public static final Codec<MagnetSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("flags").forGetter(s -> s.flags().pack()),
            Codec.INT.fieldOf("range").forGetter(MagnetSettings::range),
            FilterList.CODEC.optionalFieldOf("filters").forGetter(s -> Optional.of(s.filters())),
            OldFilters.Filter.CODEC.optionalFieldOf("pickup").forGetter(s -> Optional.empty()),
            OldFilters.Filter.CODEC.optionalFieldOf("ae").forGetter(s -> Optional.empty()),
            OldFilters.Entry.CODEC.listOf().optionalFieldOf("voids").forGetter(s -> Optional.empty())
    ).apply(i, (bits, range, filters, pickup, ae, voids) -> new MagnetSettings(Flags.unpack(bits), range,
            filters.orElseGet(() -> OldFilters.magnet(pickup.orElse(NONE), ae.orElse(NOWHERE), voids.orElse(List.of()),
                    Flags.on(bits, Flags.OLD_AE), Flags.on(bits, Flags.OLD_AE_OVERFLOW), Flags.on(bits, Flags.OLD_VOID),
                    Flags.on(bits, Flags.OLD_PROTECT))))));

    public static final StreamCodec<RegistryFriendlyByteBuf, MagnetSettings> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public MagnetSettings withFlags(Flags value) {
        return new MagnetSettings(value, range, filters);
    }

    public MagnetSettings withRange(int value) {
        return new MagnetSettings(flags, value, filters);
    }

    public MagnetSettings withFilters(FilterList value) {
        return new MagnetSettings(flags, range, value);
    }

    /** Server-side bounds for whatever a client sends. */
    public MagnetSettings sanitised(int maxRange) {
        return new MagnetSettings(flags, Math.clamp(range, 1, maxRange), filters.sanitised());
    }
}
