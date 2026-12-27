package dev.watdafawx.foxstweaks.wires;

import com.mojang.serialization.Codec;

/** Whether wires to a box of another network may run, and if not, why. */
public enum LinkState {
    OK,
    /** Someone cut the link. */
    UNLINKED,
    /** The other network is gone. */
    DELETED,
    /** Whoever made the link can no longer edit both networks. */
    NO_ACCESS,
    /** The other network is there, but that box is not. */
    BOX_GONE;

    public static final Codec<LinkState> CODEC = Codec.STRING.xmap(LinkState::valueOf, LinkState::name);
}
