package dev.watdafawx.foxstweaks.wires.carry;

import java.util.Optional;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

final class Items implements Carrier {
    private record Slots(IItemHandler handler) implements Store {
        @Override
        public int slots() {
            return handler.getSlots();
        }

        @Override
        public Object at(int slot) {
            var stack = handler.getStackInSlot(slot);
            return stack.isEmpty() ? null : stack;
        }

        @Override
        public long amount(int slot) {
            return handler.getStackInSlot(slot).getCount();
        }

        @Override
        public int take(int slot, Object what, int amount, boolean simulate) {
            // Another wire may have changed the slot since it was looked at.
            if (slot >= handler.getSlots() || !ItemStack.isSameItemSameComponents(handler.getStackInSlot(slot), (ItemStack) what))
                return 0;

            return handler.extractItem(slot, amount, simulate).getCount();
        }

        @Override
        public int put(Object what, int amount, boolean simulate) {
            return amount - ItemHandlerHelper.insertItemStacked(handler, ((ItemStack) what).copyWithCount(amount), simulate).getCount();
        }
    }

    @Override
    public BlockCapability<?, Direction> capability() {
        return Capabilities.ItemHandler.BLOCK;
    }

    @Override
    public Store store(Object handler) {
        return new Slots((IItemHandler) handler);
    }

    @Override
    public Object type(Object what) {
        return ((ItemStack) what).getItem();
    }

    @Override
    public Object of(Object type) {
        return new ItemStack((Item) type);
    }

    @Override
    public Object copy(Object what) {
        return ((ItemStack) what).copyWithCount(1);
    }

    @Override
    public boolean same(Object a, Object b) {
        return ItemStack.isSameItemSameComponents((ItemStack) a, (ItemStack) b);
    }

    @Override
    public Tag save(Object what, HolderLookup.Provider registries) {
        return ((ItemStack) what).copyWithCount(1).save(registries);
    }

    @Override
    public Optional<?> load(Tag tag, HolderLookup.Provider registries) {
        return tag == null ? Optional.empty() : ItemStack.parse(registries, tag);
    }

    @Override
    public Registry<?> registry() {
        return BuiltInRegistries.ITEM;
    }

    @Override
    public Component name(Object type) {
        return new ItemStack((Item) type).getHoverName();
    }

    @Override
    public Object named(ItemStack stack) {
        return stack.isEmpty() ? null : stack.getItem();
    }
}
