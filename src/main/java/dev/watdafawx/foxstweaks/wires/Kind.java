package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;

import net.neoforged.fml.ModList;

/**
 * What a wire carries. A kind of a mod that is not installed is never offered, shown or run, but its saved wires stay as they are:
 * go through {@link #usable()}, not {@link #values()}, for anything a player sees. New kinds go last, packets count them.
 */
public enum Kind {
    ITEM, FLUID, ENERGY, CHEMICAL("mekanism"), SOURCE("ars_nouveau"), REDSTONE, SOUL("industrialforegoingsouls");

    public static final Codec<Kind> CODEC = Codec.STRING.xmap(Kind::valueOf, Kind::name);
    private static List<Kind> usable, moving;

    private final String mod;

    Kind() {
        this("");
    }

    Kind(String mod) {
        this.mod = mod;
    }

    public boolean available() {
        return usable().contains(this);
    }

    /**
     * Something leaves one block and is in the other afterwards, so there is a {@link dev.watdafawx.foxstweaks.wires.carry.Carrier} with
     * amounts, speeds and storages. A redstone signal is only there or not: {@link dev.watdafawx.foxstweaks.wires.engine.WireSignals}.
     * A soul wire uses up souls at its start to speed up the block at its end: {@link dev.watdafawx.foxstweaks.wires.engine.WireSouls}.
     */
    public boolean moves() {
        return this != REDSTONE && this != SOUL;
    }

    /** There are several of it, so a filter can name some. Power and Source are only one thing. */
    public boolean filterable() {
        return this == ITEM || this == FLUID || this == CHEMICAL;
    }

    /** AE2 crafts it. */
    public boolean craftable() {
        return this == ITEM || this == FLUID;
    }

    public static List<Kind> usable() {
        if (usable == null)
            usable = Stream.of(values()).filter(k -> k.mod.isEmpty() || ModList.get().isLoaded(k.mod)).toList();

        return usable;
    }

    /** The usable ones that {@link #moves() move}: what a storage can hold, and what Auto chooses from. */
    public static List<Kind> moving() {
        if (moving == null)
            moving = usable().stream().filter(Kind::moves).toList();

        return moving;
    }
}
