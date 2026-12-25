package dev.watdafawx.foxstweaks.client;

import java.util.function.BiFunction;

import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * What a slot draws instead of its own stack. The vanilla screen mixin calls in here, so this names no AE2 type; the Tag
 * Card ({@code client.tagbus.TagCardSlots}) plugs itself in when AE2 is there.
 */
public final class TagGhostIcons {
    public static BiFunction<Slot, ItemStack, ItemStack> icon = (slot, stack) -> stack;

    private TagGhostIcons() {
    }
}
