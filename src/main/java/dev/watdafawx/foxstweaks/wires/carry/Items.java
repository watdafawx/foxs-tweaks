package dev.watdafawx.foxstweaks.wires.carry;

import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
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
    /**
     * The slots of one block. Putting in goes as {@code ItemHandlerHelper#insertItemStacked} does: on top of the same item first, then into
     * empty slots. That looks at every slot twice for each stack, which for thousands of slots is what the wires would spend their time on. So
     * within one operation it is remembered which slots at the start are done with.
     */
    private static final class Slots implements Store {
        private final IItemHandler handler;
        /** What was put in last, and before which slot none takes more of it. */
        private @Nullable ItemStack last;
        private int merge;
        /** How much of it those slots refused. Whoever takes nothing of that takes nothing of less. */
        private int most;
        /** Before this one no slot is empty. */
        private int empty;
        /** What lies in the slots. Only looked up once there is a second item to ask for. */
        private @Nullable Set<Item> there;
        /** Something was put in since. In some blocks (compacting drawers) that changes other slots too. */
        private boolean changed;

        Slots(IItemHandler handler) {
            this.handler = handler;
        }

        @Override
        public void begin() {
            last = null;
            there = null;
            merge = empty = 0;
            changed = false;
        }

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
            var stack = ((ItemStack) what).copyWithCount(amount);

            if (!stack.isStackable())
                return amount - ItemHandlerHelper.insertItem(handler, stack, simulate).getCount();

            var rest = insert((ItemStack) what, stack, simulate);

            // Before it is said that no more fits, everything is looked at as it is now.
            if (!rest.isEmpty() && changed) {
                begin();
                rest = insert((ItemStack) what, simulate ? ((ItemStack) what).copyWithCount(amount) : rest, simulate);
            }

            return amount - rest.getCount();
        }

        private ItemStack insert(ItemStack what, ItemStack stack, boolean simulate) {
            var slots = handler.getSlots();
            var item = stack.getItem();
            Set<Item> seen = null;

            if (last == null || stack.getCount() > most || !ItemStack.isSameItemSameComponents(last, stack)) {
                if (last != null && there == null)
                    seen = new ReferenceOpenHashSet<>();

                last = what;
                most = stack.getCount();
                merge = there != null && !there.contains(item) ? slots : 0;
            }

            var done = true;
            // The first look finds the empty ones as well.
            var first = merge == 0 && empty == 0 ? slots : -1;

            for (var i = merge; i < slots && !stack.isEmpty(); i++) {
                var in = handler.getStackInSlot(i);

                if (in.isEmpty()) {
                    if (first > i)
                        first = i;

                    if (done)
                        merge = i + 1;

                    continue;
                }

                if (seen != null)
                    seen.add(in.getItem());

                if (ItemStack.isSameItemSameComponents(in, stack)) {
                    var before = stack.getCount();
                    stack = handler.insertItem(i, stack, simulate);

                    if (stack.getCount() != before) {
                        done = false;
                        changed |= !simulate;
                    }
                }

                if (done)
                    merge = i + 1;
            }

            if (stack.isEmpty())
                return stack;

            if (first >= 0)
                empty = first;

            if (seen != null)
                there = seen;

            done = true;

            for (var i = empty; i < slots && !stack.isEmpty(); i++) {
                if (handler.getStackInSlot(i).isEmpty()) {
                    // Refused or not, for another item it is still empty.
                    done = false;
                    var before = stack.getCount();
                    stack = handler.insertItem(i, stack, simulate);

                    if (!simulate && stack.getCount() != before) {
                        changed = true;
                        merge = Math.min(merge, i);

                        if (there != null)
                            there.add(item);
                    }
                } else if (done) {
                    empty = i + 1;
                }
            }

            return stack;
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
