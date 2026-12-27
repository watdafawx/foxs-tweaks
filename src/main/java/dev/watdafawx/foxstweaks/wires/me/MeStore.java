package dev.watdafawx.foxstweaks.wires.me;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The ME storage a player reaches through their Wire Tool. Without AE2 types; good for the tick it was looked up in. */
public interface MeStore {
    long count(Item item);

    /** Takes up to so many out and returns how many it was: they are the caller's now. Costs the network power. */
    int take(Item item, int amount);

    /** Puts in what fits and returns how many it was. The stack is not changed. */
    int put(ItemStack stack);

    boolean craftable(Item item);

    /** Asks the network to craft so many into its storage. Nothing happens before the first {@link MeCraft#tick}. */
    MeCraft craft(Item item, int amount);
}
