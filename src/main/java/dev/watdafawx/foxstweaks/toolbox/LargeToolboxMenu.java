package dev.watdafawx.foxstweaks.toolbox;

import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.STACKS;

import org.jetbrains.annotations.NotNull;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

/**
 * Menu of the Large Toolbox. Slots {@code 0 .. COMPARTMENTS*STACKS-1} are the compartments' stacks (compartment {@code c}
 * is slots {@code c*STACKS ..}), the player's inventory follows.
 *
 * <p>Like Create's, only the first stack of a compartment is ever shown (as one slot); the other three are inactive and
 * stay behind it. Unlike Create's, <em>none</em> of the compartment slots is positioned: the screen draws them itself,
 * wherever the current view (circle page or rows) puts them, and sends the clicks. That is what lets one menu serve both
 * layouts without rebuilding slots.
 */
public class LargeToolboxMenu extends AbstractContainerMenu {
    /** Player inventory top-left, relative to the window origin (the same numbers as Create's toolbox screen). */
    public static final int PLAYER_X = 8;
    public static final int PLAYER_Y = 165;

    public final LargeToolboxBlockEntity box;
    private final LargeToolboxInventory inventory;

    /** Client side: the box is looked up by position. */
    public LargeToolboxMenu(int id, Inventory playerInventory, FriendlyByteBuf buf) {
        this(id, playerInventory, resolve(playerInventory, buf));
    }

    public LargeToolboxMenu(int id, Inventory playerInventory, LargeToolboxBlockEntity box) {
        super(LargeToolbox.MENU.get(), id);
        this.box = box;
        this.inventory = box.inventory();
        if (!playerInventory.player.level().isClientSide)
            box.openStart();

        for (int i = 0; i < inventory.getSlots(); i++)
            addSlot(new CompartmentSlot(inventory, i));

        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(playerInventory, col + row * 9 + 9, PLAYER_X + col * 18, PLAYER_Y + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(playerInventory, col, PLAYER_X + col * 18, PLAYER_Y + 58));
    }

    private static LargeToolboxBlockEntity resolve(Inventory playerInventory, FriendlyByteBuf buf) {
        var pos = buf.readBlockPos();
        BlockEntity be = playerInventory.player.level().getBlockEntity(pos);
        if (be instanceof LargeToolboxBlockEntity box)
            return box;
        // Not synced yet (or gone): an empty stand-in keeps the screen from crashing; the server closes the menu if it is real.
        return new LargeToolboxBlockEntity(pos, LargeToolbox.BLOCK.get().defaultBlockState());
    }

    public int compartments() {
        return LargeToolboxInventory.COMPARTMENTS;
    }

    /** The slot that stands for {@code compartment} (its first stack). */
    public Slot compartmentSlot(int compartment) {
        return slots.get(compartment * STACKS);
    }

    public ItemStack filter(int compartment) {
        return inventory.filter(compartment);
    }

    public int totalCount(int compartment) {
        return inventory.totalCount(compartment);
    }

    @Override
    public void removed(@NotNull Player player) {
        super.removed(player);
        if (!player.level().isClientSide)
            box.openStop();
    }

    @Override
    public boolean stillValid(@NotNull Player player) {
        if (box.getLevel() == null)
            return false;
        return stillValid(ContainerLevelAccess.create(box.getLevel(), box.getBlockPos()), player, box.getBlockState().getBlock());
    }

    @Override
    public @NotNull ItemStack quickMoveStack(@NotNull Player player, int index) {
        Slot clicked = getSlot(index);
        if (!clicked.hasItem())
            return ItemStack.EMPTY;

        ItemStack stack = clicked.getItem();
        int size = inventory.getSlots();
        boolean nothingMoved;
        if (index < size) {
            nothingMoved = !moveItemStackTo(stack, size, slots.size(), true);
            inventory.onContentsChanged(index);
        } else {
            nothingMoved = !moveItemStackTo(stack, 0, size, false);
        }
        // Same contract as Create's menu: handing the stack back makes vanilla repeat the move until the slot stops changing.
        return nothingMoved ? ItemStack.EMPTY : stack;
    }

    @Override
    public void clicked(int index, int button, @NotNull ClickType type, @NotNull Player player) {
        int size = inventory.getSlots();

        if (index >= 0 && index < size) {
            ItemStack inSlot = getSlot(index).getItem();
            ItemStack carried = getCarried();

            // Dropping onto a compartment always lands on its last stack, so the stacks stay packed from the front.
            if (type == ClickType.PICKUP && !carried.isEmpty() && !inSlot.isEmpty()
                    && LargeToolboxInventory.canItemsShareCompartment(inSlot, carried)) {
                int sub = index % STACKS;
                if (sub != STACKS - 1) {
                    clicked(index - sub + STACKS - 1, button, type, player);
                    return;
                }
            }

            // An empty click on an empty compartment releases its filter.
            if (type == ClickType.PICKUP && carried.isEmpty() && inSlot.isEmpty() && !player.level().isClientSide) {
                inventory.clearFilter(index / STACKS);
                box.syncNow();
            }
        }
        super.clicked(index, button, type, player);
    }

    @Override
    public boolean canDragTo(@NotNull Slot slot) {
        return slot.index >= inventory.getSlots() && super.canDragTo(slot);
    }

    /** One stack of a compartment. Never active: the screen draws and hit-tests compartments itself. */
    private static class CompartmentSlot extends SlotItemHandler {
        CompartmentSlot(IItemHandler handler, int index) {
            super(handler, index, -10000, -10000);
        }

        @Override
        public boolean isActive() {
            return false;
        }

        /** How many of {@code stack} the compartment can hold in total, which the cursor-drop logic wants to know. */
        @Override
        public int getMaxStackSize(@NotNull ItemStack stack) {
            ItemStack probe = stack.copyWithCount(stack.getMaxStackSize());
            IItemHandler handler = getItemHandler();
            int current = handler.getStackInSlot(index).getCount();
            int added = probe.getCount() - handler.insertItem(index, probe, true).getCount();
            return current + added;
        }
    }
}
