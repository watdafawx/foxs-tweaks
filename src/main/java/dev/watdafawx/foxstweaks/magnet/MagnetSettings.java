package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Everything a magnet is set to, stored on the item. Filter entries are {@code mod:item}, {@code #tag} or {@code @modid}. */
public record MagnetSettings(Flags flags, int range, Filter pickup, Filter ae, List<VoidRule> voids) {
    public static final int MAX_ENTRIES = 54;
    public static final int MAX_KEEP = 1_000_000;

    public record Flags(boolean enabled, boolean instant, boolean follow, boolean xp, boolean sneakPauses, boolean ignoreOwn,
            boolean aeOn, boolean aeOverflow, boolean voidOn, boolean protect) {
        static final Codec<Flags> CODEC = Codec.INT.xmap(Flags::unpack, Flags::pack);

        static Flags unpack(int bits) {
            return new Flags((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0, (bits & 16) != 0,
                    (bits & 32) != 0, (bits & 64) != 0, (bits & 128) != 0, (bits & 256) != 0, (bits & 512) != 0);
        }

        int pack() {
            boolean[] all = {enabled, instant, follow, xp, sneakPauses, ignoreOwn, aeOn, aeOverflow, voidOn, protect};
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

    /** {@code whitelist}: only listed entries match; otherwise everything except them does. */
    public record Filter(boolean whitelist, List<String> entries) {
        static final Codec<Filter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.fieldOf("whitelist").forGetter(Filter::whitelist),
                Codec.STRING.listOf().fieldOf("entries").forGetter(Filter::entries)
        ).apply(i, Filter::new));

        public boolean passes(ItemStack stack) {
            return entries.stream().anyMatch(e -> matches(e, stack)) == whitelist;
        }
    }

    /** Items matching {@code match} are voided once {@code keep} of that item are in the inventory. */
    public record VoidRule(String match, int keep) {
        static final Codec<VoidRule> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("match").forGetter(VoidRule::match),
                Codec.INT.fieldOf("keep").forGetter(VoidRule::keep)
        ).apply(i, VoidRule::new));
    }

    public static final MagnetSettings DEFAULT = new MagnetSettings(
            new Flags(true, false, true, true, false, true, false, false, false, true), 8,
            new Filter(false, List.of()), new Filter(true, List.of()), List.of());

    public static final Codec<MagnetSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
            Flags.CODEC.fieldOf("flags").forGetter(MagnetSettings::flags),
            Codec.INT.fieldOf("range").forGetter(MagnetSettings::range),
            Filter.CODEC.fieldOf("pickup").forGetter(MagnetSettings::pickup),
            Filter.CODEC.fieldOf("ae").forGetter(MagnetSettings::ae),
            VoidRule.CODEC.listOf().fieldOf("voids").forGetter(MagnetSettings::voids)
    ).apply(i, MagnetSettings::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, MagnetSettings> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public static boolean matches(String entry, ItemStack stack) {
        if (entry.startsWith("@"))
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(entry.substring(1));

        if (entry.startsWith("#"))
            return stack.getTags().anyMatch(t -> t.location().toString().equals(entry.substring(1)));

        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(entry);
    }

    /** A typed entry in canonical form, or null if it is not one. */
    public static String normalise(String typed) {
        String text = typed.trim().toLowerCase(java.util.Locale.ROOT);

        if (text.isEmpty() || text.length() > 128)
            return null;

        if (text.startsWith("@"))
            return ResourceLocation.isValidNamespace(text.substring(1)) && text.length() > 1 ? text : null;

        boolean tag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? text.substring(1) : text);

        if (id == null || id.getPath().isEmpty())
            return null;

        return tag ? "#" + id : BuiltInRegistries.ITEM.containsKey(id) ? id.toString() : null;
    }

    /** The first void rule covering the stack, or null. */
    public VoidRule voidRule(ItemStack stack) {
        for (VoidRule rule : voids)
            if (matches(rule.match(), stack))
                return rule;

        return null;
    }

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

    public MagnetSettings withVoids(List<VoidRule> value) {
        return new MagnetSettings(flags, range, pickup, ae, List.copyOf(value));
    }

    /** Server-side bounds for whatever a client sends. */
    public MagnetSettings sanitised(int maxRange) {
        List<VoidRule> rules = new ArrayList<>();
        for (VoidRule r : voids)
            if (rules.size() < MAX_ENTRIES && r.match().length() <= 128)
                rules.add(new VoidRule(r.match(), Math.clamp(r.keep(), 0, MAX_KEEP)));

        return new MagnetSettings(flags, Math.clamp(range, 1, maxRange), trim(pickup), trim(ae), List.copyOf(rules));
    }

    private static Filter trim(Filter f) {
        return new Filter(f.whitelist(), f.entries().stream().filter(e -> e.length() <= 128).limit(MAX_ENTRIES).toList());
    }
}
