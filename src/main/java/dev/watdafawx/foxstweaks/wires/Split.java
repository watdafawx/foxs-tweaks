package dev.watdafawx.foxstweaks.wires;

import com.mojang.serialization.Codec;

/** How a wire shares what it moves among the nodes of the box it feeds. */
public enum Split {
    /** Fill the first node, then the next. */
    PRIORITY,
    /** Each operation is divided over every node that accepts it. */
    EVEN,
    /** Each operation goes to the next node in turn. */
    ROUND_ROBIN;

    public static final Codec<Split> CODEC = Codec.STRING.xmap(Split::valueOf, Split::name);
}
