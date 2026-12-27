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
    ITEM, FLUID, ENERGY, CHEMICAL("mekanism"), SOURCE("ars_nouveau");

    public static final Codec<Kind> CODEC = Codec.STRING.xmap(Kind::valueOf, Kind::name);
    private static List<Kind> usable;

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

    /** There are several of it, so a filter can name some. Power and Source are only one thing. */
    public boolean filterable() {
        return this != ENERGY && this != SOURCE;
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
}
