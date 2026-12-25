package dev.watdafawx.foxstweaks.magnet;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/** Everything a magnet is set to, stored on the item. */
public record MagnetSettings(Flags flags, int range, Filter pickup, Filter ae, List<Rule> voids) {
    public static final int MAX_ENTRIES = 54;

    public record Flags(boolean enabled, boolean instant, boolean follow, boolean xp, boolean sneakPauses, boolean ignoreOwn,
            boolean aeOn, boolean aeOverflow, boolean voidOn, boolean protect, boolean noDelay) {
        static final Codec<Flags> CODEC = Codec.INT.xmap(Flags::unpack, Flags::pack);

        static Flags unpack(int bits) {
            return new Flags((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0, (bits & 16) != 0,
                    (bits & 32) != 0, (bits & 64) != 0, (bits & 128) != 0, (bits & 256) != 0, (bits & 512) != 0,
                    (bits & 1024) != 0);
        }

        int pack() {
            boolean[] all = {enabled, instant, follow, xp, sneakPauses, ignoreOwn, aeOn, aeOverflow, voidOn, protect, noDelay};
            int bits = 0;
            for (int i = 0; i < all.length; i++)
                if (all[i])
                    bits |= 1 << i;
            return bits;
        }

        public boolean get(int bit) {
            return (pack() & 1 << bit) != 0;
        }

        public Flags toggled(int bit) {
            return unpack(pack() ^ 1 << bit);
        }
    }

    /** {@code whitelist}: only listed items match; otherwise everything except them does. */
    public record Filter(boolean whitelist, List<Rule> rules) {
        public static final Codec<Filter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.fieldOf("whitelist").forGetter(Filter::whitelist),
                Rule.CODEC.listOf().fieldOf("rules").forGetter(Filter::rules)
        ).apply(i, Filter::new));

        public boolean passes(ItemStack stack) {
            return (first(rules, stack) != null) == whitelist;
        }

        /** The amount of the rule that lets the stack through a whitelist, 0 if it has none. */
        public int amount(ItemStack stack) {
            Rule rule = whitelist ? first(rules, stack) : null;
            return rule == null ? 0 : rule.amount();
        }

        public Filter sanitised() {
            return new Filter(whitelist, trim(rules));
        }
    }

    /** The first rule covering the stack, or null. */
    public static Rule first(List<Rule> rules, ItemStack stack) {
        for (Rule rule : rules)
            if (rule.matches(stack))
                return rule;

        return null;
    }

    public static List<Rule> trim(List<Rule> rules) {
        return rules.stream().map(Rule::sanitised).filter(r -> r != null).limit(MAX_ENTRIES).toList();
    }

    public static final MagnetSettings DEFAULT = new MagnetSettings(
            new Flags(true, false, true, true, false, true, false, false, false, true, false), 8,
            new Filter(false, List.of()), new Filter(true, List.of()), List.of());

    public static final Codec<MagnetSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
            Flags.CODEC.fieldOf("flags").forGetter(MagnetSettings::flags),
            Codec.INT.fieldOf("range").forGetter(MagnetSettings::range),
            Filter.CODEC.fieldOf("pickup").forGetter(MagnetSettings::pickup),
            Filter.CODEC.fieldOf("ae").forGetter(MagnetSettings::ae),
            Rule.CODEC.listOf().fieldOf("voids").forGetter(MagnetSettings::voids)
    ).apply(i, MagnetSettings::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, MagnetSettings> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public MagnetSettings withFlags(Flags value) {
        return new MagnetSettings(value, range, pickup, ae, voids);
    }

    public MagnetSettings withRange(int value) {
        return new MagnetSettings(flags, value, pickup, ae, voids);
    }

    public MagnetSettings withPickup(Filter value) {
        return new MagnetSettings(flags, range, value, ae, voids);
    }

    public MagnetSettings withAe(Filter value) {
        return new MagnetSettings(flags, range, pickup, value, voids);
    }

    public MagnetSettings withVoids(List<Rule> value) {
        return new MagnetSettings(flags, range, pickup, ae, List.copyOf(value));
    }

    /** Server-side bounds for whatever a client sends. */
    public MagnetSettings sanitised(int maxRange) {
        return new MagnetSettings(flags, Math.clamp(range, 1, maxRange), pickup.sanitised(), ae.sanitised(), trim(voids));
    }
}
