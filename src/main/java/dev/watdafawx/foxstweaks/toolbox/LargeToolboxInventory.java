package dev.watdafawx.foxstweaks.toolbox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.NotNull;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Storage of the Large Toolbox: {@link #COMPARTMENTS} compartments of {@link #STACKS} stacks, all of one item kind.
 *
 * <p>Same model as Create's toolbox (which this is deliberately a copy of, see {@code docs/agents/large-toolbox.md}):
 * one flat {@link ItemStackHandler} where compartment {@code c} owns slots {@code c*STACKS .. c*STACKS+STACKS-1}, plus a
 * filter list holding the item each compartment is locked to. The first item put into an empty compartment sets its
 * filter; an empty click in the menu clears it. {@link #settle} keeps a compartment's stacks packed (full stacks first).
 *
 * <p>No Create class is imported anywhere in this package, so the block loads whatever Create's internals do.
 */
public class LargeToolboxInventory extends ItemStackHandler {
    /** Two rows of {@link #PER_PAGE} in the row view, two pages of {@link #PER_PAGE} in the circular view. */
    public static final int COMPARTMENTS = 16;
    public static final int STACKS = 4;
    /** Compartments per page of the circular view and of the equip wheel. */
    public static final int PER_PAGE = 8;
    public static final int PAGES = COMPARTMENTS / PER_PAGE;

    private final LargeToolboxBlockEntity blockEntity;
    List<ItemStack> filters = emptyFilters();
    private boolean settling;
    private boolean limitedMode;

    public LargeToolboxInventory(LargeToolboxBlockEntity blockEntity) {
        super(COMPARTMENTS * STACKS);
        this.blockEntity = blockEntity;
    }

    private static List<ItemStack> emptyFilters() {
        var list = new ArrayList<ItemStack>(COMPARTMENTS);
        for (int i = 0; i < COMPARTMENTS; i++)
            list.add(ItemStack.EMPTY);
        return list;
    }

    public ItemStack filter(int compartment) {
        return compartment >= 0 && compartment < filters.size() ? filters.get(compartment) : ItemStack.EMPTY;
    }

    public List<ItemStack> filters() {
        return filters;
    }

    public void setFilters(List<ItemStack> list) {
        var copy = emptyFilters();
        for (int i = 0; i < Math.min(list.size(), COMPARTMENTS); i++)
            copy.set(i, list.get(i).copy());
        filters = copy;
    }

    public void clearFilter(int compartment) {
        if (compartment >= 0 && compartment < COMPARTMENTS && !filters.get(compartment).isEmpty()) {
            filters.set(compartment, ItemStack.EMPTY);
            notifyUpdate();
        }
    }

    public int totalCount(int compartment) {
        int count = 0;
        for (int i = 0; i < STACKS; i++)
            count += getStackInSlot(compartment * STACKS + i).getCount();
        return count;
    }

    /** Runs {@code action} with inserts refused into compartments that have no filter yet (used when stuffing a held stack back in). */
    public void inLimitedMode(Consumer<LargeToolboxInventory> action) {
        limitedMode = true;
        try {
            action.accept(this);
        } finally {
            limitedMode = false;
        }
    }

    /** Packs a compartment: full stacks first, at most one partial, nothing after it. */
    public void settle(int compartment) {
        int total = 0;
        boolean valid = true;
        boolean shouldBeEmpty = false;
        ItemStack sample = ItemStack.EMPTY;

        for (int i = 0; i < STACKS; i++) {
            ItemStack stack = getStackInSlot(compartment * STACKS + i);
            total += stack.getCount();
            if (!shouldBeEmpty)
                shouldBeEmpty = stack.isEmpty() || stack.getCount() != stack.getMaxStackSize();
            else if (!stack.isEmpty()) {
                valid = false;
                sample = stack;
            }
        }

        if (valid)
            return;

        settling = true;
        if (!sample.isStackable()) {
            // Unstackable (tools, armour): slide the stacks down over the gaps, they cannot be merged.
            for (int i = 0; i < STACKS; i++) {
                if (!getStackInSlot(compartment * STACKS + i).isEmpty())
                    continue;
                for (int j = i + 1; j < STACKS; j++) {
                    ItemStack stack = getStackInSlot(compartment * STACKS + j);
                    if (stack.isEmpty())
                        continue;
                    setStackInSlot(compartment * STACKS + i, stack);
                    setStackInSlot(compartment * STACKS + j, ItemStack.EMPTY);
                    break;
                }
            }
        } else {
            for (int i = 0; i < STACKS; i++) {
                ItemStack copy = total <= 0 ? ItemStack.EMPTY : sample.copyWithCount(Math.min(total, sample.getMaxStackSize()));
                setStackInSlot(compartment * STACKS + i, copy);
                total -= copy.getCount();
            }
        }
        settling = false;
        notifyUpdate();
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        if (!stack.getItem().canFitInsideContainerItems())
            return false;
        if (slot < 0 || slot >= getSlots())
            return false;
        ItemStack filter = filters.get(slot / STACKS);
        if (limitedMode && filter.isEmpty())
            return false;
        if (filter.isEmpty() || canItemsShareCompartment(filter, stack))
            return super.isItemValid(slot, stack);
        return false;
    }

    @Override
    public void setStackInSlot(int slot, @NotNull ItemStack stack) {
        super.setStackInSlot(slot, stack);
        int compartment = slot / STACKS;
        if (!stack.isEmpty() && filters.get(compartment).isEmpty()) {
            filters.set(compartment, stack.copyWithCount(1));
            notifyUpdate();
        }
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        ItemStack remainder = super.insertItem(slot, stack, simulate);
        if (!simulate && remainder.getCount() != stack.getCount()) {
            int compartment = slot / STACKS;
            if (!stack.isEmpty() && filters.get(compartment).isEmpty()) {
                filters.set(compartment, stack.copyWithCount(1));
                notifyUpdate();
            }
        }
        return remainder;
    }

    @Override
    protected void onContentsChanged(int slot) {
        // The client copy never settles: the server does, and its result arrives as slot updates.
        if (!settling && (blockEntity == null || blockEntity.getLevel() == null || !blockEntity.getLevel().isClientSide))
            settle(slot / STACKS);
        notifyUpdate();
        super.onContentsChanged(slot);
    }

    /** Puts {@code stack} into {@code compartment} (nothing if it has no filter yet) and returns what did not fit. */
    public ItemStack distributeToCompartment(@NotNull ItemStack stack, int compartment, boolean simulate) {
        if (stack.isEmpty() || filters.get(compartment).isEmpty())
            return stack;

        for (int i = STACKS - 1; i >= 0; i--) {
            stack = insertItem(compartment * STACKS + i, stack, simulate);
            if (stack.isEmpty())
                return ItemStack.EMPTY;
        }
        return stack;
    }

    /** Takes up to {@code amount} items out of {@code compartment}, last stack first. */
    public ItemStack takeFromCompartment(int amount, int compartment, boolean simulate) {
        if (amount <= 0)
            return ItemStack.EMPTY;

        int remaining = amount;
        ItemStack lastValid = ItemStack.EMPTY;

        for (int i = STACKS - 1; i >= 0; i--) {
            ItemStack extracted = extractItem(compartment * STACKS + i, remaining, simulate);
            remaining -= extracted.getCount();
            if (!extracted.isEmpty())
                lastValid = extracted;
            if (remaining == 0)
                return lastValid.copyWithCount(amount);
        }

        if (remaining == amount)
            return ItemStack.EMPTY;
        return lastValid.copyWithCount(amount - remaining);
    }

    /** Two stacks share a compartment when they are the same item with the same components; damageable unstackables only need the same item. */
    public static boolean canItemsShareCompartment(ItemStack a, ItemStack b) {
        if (!a.isStackable() && !b.isStackable() && a.isDamageableItem() && b.isDamageableItem())
            return a.getItem() == b.getItem();
        return ItemStack.isSameItemSameComponents(a, b);
    }

    @Override
    public @NotNull CompoundTag serializeNBT(@NotNull HolderLookup.Provider registries) {
        CompoundTag compound = super.serializeNBT(registries);
        ListTag list = new ListTag();
        for (ItemStack filter : filters)
            list.add(filter.saveOptional(registries));
        compound.put("Compartments", list);
        return compound;
    }

    @Override
    public void deserializeNBT(@NotNull HolderLookup.Provider registries, CompoundTag nbt) {
        var loaded = emptyFilters();
        ListTag list = nbt.getList("Compartments", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), COMPARTMENTS); i++)
            loaded.set(i, ItemStack.parseOptional(registries, list.getCompound(i)));
        settling = true;
        try {
            super.deserializeNBT(registries, nbt);
        } finally {
            settling = false;
        }
        // super resizes to the saved "Size"; this box is always the same size, so keep what was loaded and pad/trim.
        if (getSlots() != COMPARTMENTS * STACKS) {
            var old = new ArrayList<ItemStack>();
            for (int i = 0; i < getSlots(); i++)
                old.add(getStackInSlot(i));
            setSize(COMPARTMENTS * STACKS);
            settling = true;
            try {
                for (int i = 0; i < Math.min(old.size(), getSlots()); i++)
                    stacks.set(i, old.get(i));
            } finally {
                settling = false;
            }
        }
        filters = loaded;
    }

    private void notifyUpdate() {
        if (blockEntity != null)
            blockEntity.notifyUpdate();
    }
}
