package dev.watdafawx.foxstweaks.wires;

import com.mojang.serialization.Codec;

/** What a wire carries. */
public enum Kind {
    ITEM, FLUID, ENERGY;

    public static final Codec<Kind> CODEC = Codec.STRING.xmap(Kind::valueOf, Kind::name);
}
