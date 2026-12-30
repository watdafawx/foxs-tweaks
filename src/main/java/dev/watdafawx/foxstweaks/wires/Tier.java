package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** How fast a wire is. The numbers are in {@link ServerConfig#WIRE_TIERS}. Higher ones come later. */
public enum Tier {
    BASIC, IRON, GOLD, DIAMOND, NETHERITE;

    public static final Codec<Tier> CODEC = Codec.STRING.xmap(Tier::valueOf, Tier::name);
    public static final List<Tier> UPGRADES = List.of(IRON, GOLD, DIAMOND, NETHERITE);

    public String lower() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Component title() {
        return Component.translatable("foxstweaks.wires.tier." + lower());
    }

    public Tier max(Tier other) {
        return compareTo(other) >= 0 ? this : other;
    }

    /** The items that give this level: ours, then that of Logistics Networks when it is installed. */
    public List<ResourceLocation> items() {
        return this == BASIC ? List.of() : List.of(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wire_upgrade_" + lower()),
                ResourceLocation.fromNamespaceAndPath("logisticsnetworks", lower() + "_upgrade"));
    }

    public ItemStack icon() {
        return this == BASIC ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(items().getFirst()));
    }

    /** The level an item gives, or null when it is no upgrade. */
    public static @Nullable Tier of(ItemStack stack) {
        if (stack.isEmpty())
            return null;

        return of(stack.getItem());
    }

    public static @Nullable Tier of(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);

        for (var tier : UPGRADES)
            if (tier.items().contains(id))
                return tier;

        return null;
    }

    public static Tier byName(String name) {
        for (var tier : values())
            if (tier.name().equals(name))
                return tier;

        return null;
    }

    /** Ticks between two operations. Power moves every tick whatever the level. */
    public int ticks(Kind kind) {
        return kind == Kind.ENERGY ? 1 : ServerConfig.WIRE_TIERS.get(this).ticks().get();
    }

    /** "Items: 64 every 5 ticks". */
    public Component rate(Kind kind) {
        var ticks = ticks(kind);
        return Component.translatable(ticks == 1 ? "foxstweaks.wires.rate.tick" : "foxstweaks.wires.rate",
                Component.translatable("foxstweaks.wires.gui.kind." + kind.name().toLowerCase(Locale.ROOT)), String.format(Locale.ROOT, "%,d", amount(kind)),
                Component.translatable("foxstweaks.wires.unit." + kind.name().toLowerCase(Locale.ROOT)), ticks);
    }

    /** The most one operation moves. Of power that can be more than one call of it can, all else is an int. */
    public long amount(Kind kind) {
        long amount = ServerConfig.WIRE_TIERS.get(this).amounts().get(kind).get();
        // It was the default when that was the end of it, so it is in the config of everyone who never changed it.
        return this == NETHERITE && kind == Kind.ENERGY && amount == Integer.MAX_VALUE ? ServerConfig.WIRES_MOST_POWER : amount;
    }
}
