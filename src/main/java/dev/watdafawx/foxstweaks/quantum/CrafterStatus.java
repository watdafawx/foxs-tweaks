package dev.watdafawx.foxstweaks.quantum;

import java.util.List;

import appeng.api.stacks.AEKey;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** What one pattern slot is doing. What {@code items}, {@code a} and {@code b} mean is up to the state. */
public record CrafterStatus(State state, List<Item> items, long a, long b) {
    /** Order is what the packet carries. */
    public enum State {
        /** No pattern. */
        NONE,
        /** items: a is what one craft takes of it. */
        CRAFTING,
        /** items: what AE2 still has to deliver. */
        WAITING,
        /** items: a is what there is of it, b what one craft needs. */
        NO_RECIPE,
        /** items: what AE2 cannot get, a of the b its plan needs, then the ingredient that is made of it. */
        MISSING,
        /** items: the ingredient, a of b as with NO_RECIPE, then this pattern's own output, from which alone AE2 could make it. */
        LOOP,
        /** items: the ingredient, a of b as with NO_RECIPE, then what making it would take below its minimum, which is a. */
        MINIMUM,
        /** a: seconds until the next try, b: how many it waits in all. */
        NO_CPU,
        /** a and b as with NO_CPU. */
        STOPPED,
        /** items: the product, a of b. */
        LIMIT,
        OFF, REDSTONE, FULL, LOCKED, OFFLINE,
        /** A pattern the crafter itself marks as unusable. */
        INVALID;

        private static final State[] ALL = values();
    }

    public record Item(AEKey what, long a, long b) {
        static final StreamCodec<RegistryFriendlyByteBuf, Item> CODEC = StreamCodec.composite(
                AEKey.STREAM_CODEC, Item::what, ByteBufCodecs.VAR_LONG, Item::a, ByteBufCodecs.VAR_LONG, Item::b, Item::new);
    }

    public static final CrafterStatus NONE = of(State.NONE);

    public static final StreamCodec<RegistryFriendlyByteBuf, CrafterStatus> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.map(i -> i >= 0 && i < State.ALL.length ? State.ALL[i] : State.NONE, State::ordinal), CrafterStatus::state,
            Item.CODEC.apply(ByteBufCodecs.list()), CrafterStatus::items,
            ByteBufCodecs.VAR_LONG, CrafterStatus::a, ByteBufCodecs.VAR_LONG, CrafterStatus::b, CrafterStatus::new);

    static CrafterStatus of(State state) {
        return new CrafterStatus(state, List.of(), 0, 0);
    }

    static CrafterStatus of(State state, List<Item> items) {
        return new CrafterStatus(state, List.copyOf(items), 0, 0);
    }

    static CrafterStatus of(State state, long a, long b) {
        return new CrafterStatus(state, List.of(), a, b);
    }
}
