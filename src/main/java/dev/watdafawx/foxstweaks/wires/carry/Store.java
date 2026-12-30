package dev.watdafawx.foxstweaks.wires.carry;

import org.jetbrains.annotations.Nullable;

/** What a block holds of one kind, seen from one side. {@code what} is a stack of that kind; its own amount means nothing. */
public interface Store {
    /** An operation begins: what was learned about the slots in the last one says nothing any more. */
    default void begin() {
    }

    int slots();

    /** What lies in a slot, or null. It belongs to the block: {@link Carrier#copy} it before keeping it. */
    @Nullable Object at(int slot);

    long amount(int slot);

    /** Takes up to so many of {@code what} out of that slot and returns how many it was. */
    int take(int slot, Object what, int amount, boolean simulate);

    /** Puts in up to so many, wherever they fit, and returns how many it was. */
    int put(Object what, int amount, boolean simulate);
}
