package dev.watdafawx.foxstweaks.toolbox;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Large Toolbox's block entity: the inventory, an optional custom name, and a throttled sync of both to clients.
 *
 * <p>Clients need the inventory (filters and counts) outside the menu too, for the equip wheel and the hotbar markers,
 * so the whole inventory rides the block-entity update packet. {@link #notifyUpdate} only flags it; {@link #serverTick}
 * sends at most every few ticks, so a stack of items being dragged around does not send a packet per slot change.
 */
public class LargeToolboxBlockEntity extends BlockEntity implements MenuProvider {
    private static final int SYNC_INTERVAL = 4;

    final LargeToolboxInventory inventory = new LargeToolboxInventory(this);
    private Component customName;
    private boolean syncPending;

    public LargeToolboxBlockEntity(BlockPos pos, BlockState state) {
        super(LargeToolbox.BLOCK_ENTITY.get(), pos, state);
    }

    public LargeToolboxInventory inventory() {
        return inventory;
    }

    /** Called by the inventory on every change. */
    void notifyUpdate() {
        setChanged();
        if (level != null && !level.isClientSide)
            syncPending = true;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LargeToolboxBlockEntity be) {
        if (be.syncPending && level.getGameTime() % SYNC_INTERVAL == 0) {
            be.syncPending = false;
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }

    // --- Open state and lid/drawer animation (same feel as Create's toolbox) ---

    private static final int EVENT_OPEN_COUNT = 1;

    /** Server: players with the box open. Client: the same number, delivered by a block event. */
    private int openCount;
    private boolean wasOpen;
    /** Client animation, 0 closed to 1 open; the {@code prev} values give the render a partial-tick lerp. */
    private float lid, lidPrev, drawers, drawersPrev;

    /** Server: a player opened the menu. */
    public void openStart() {
        openCount++;
        broadcastOpenCount();
    }

    /** Server: a player closed the menu. */
    public void openStop() {
        if (openCount > 0)
            openCount--;
        broadcastOpenCount();
    }

    private void broadcastOpenCount() {
        if (level != null && !level.isClientSide)
            level.blockEvent(worldPosition, getBlockState().getBlock(), EVENT_OPEN_COUNT, openCount);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id == EVENT_OPEN_COUNT) {
            openCount = param;
            return true;
        }
        return super.triggerEvent(id, param);
    }

    public float lid(float partialTick) {
        return Mth.lerp(partialTick, lidPrev, lid);
    }

    public float drawers(float partialTick) {
        return Mth.lerp(partialTick, drawersPrev, drawers);
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, LargeToolboxBlockEntity be) {
        be.animate(level, pos);
    }

    private void animate(Level level, BlockPos pos) {
        boolean open = openCount > 0;
        float target = open ? 1 : 0;
        lidPrev = lid;
        drawersPrev = drawers;
        // Lid moves at a steady rate, the drawers ease out: the two numbers Create uses.
        lid += Mth.clamp(target - lid, -0.2f, 0.2f);
        drawers += (target - drawers) * 0.2f;
        if (Math.abs(target - drawers) < 0.001f)
            drawers = target;

        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        if (open && !wasOpen) {
            level.playLocalSound(x, y, z, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.25f, level.random.nextFloat() * 0.1f + 1.2f, true);
            level.playLocalSound(x, y, z, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.1f, level.random.nextFloat() * 0.1f + 1.1f, true);
        } else if (!open && wasOpen) {
            level.playLocalSound(x, y, z, SoundEvents.CHEST_CLOSE, SoundSource.BLOCKS, 0.1f, level.random.nextFloat() * 0.1f + 1.1f, true);
        }
        if (!open && lidPrev > 1 / 16f && lid <= 1 / 16f)
            level.playLocalSound(x, y, z, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.25f, level.random.nextFloat() * 0.1f + 1.2f, true);
        wasOpen = open;
    }

    /** Pushes the current inventory to clients now (after a filter change, where waiting would flash stale labels). */
    public void syncNow() {
        syncPending = false;
        setChanged();
        if (level != null && !level.isClientSide)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public @Nullable Component getCustomName() {
        return customName;
    }

    public void setCustomName(@Nullable Component name) {
        this.customName = name;
        setChanged();
    }

    @Override
    public @NotNull Component getDisplayName() {
        return customName != null ? customName : getBlockState().getBlock().getName();
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int id, @NotNull Inventory inv, @NotNull Player player) {
        return new LargeToolboxMenu(id, inv, this);
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inventory.deserializeNBT(registries, tag.getCompound("Inventory"));
        customName = tag.contains("CustomName", 8)
                ? Component.Serializer.fromJson(tag.getString("CustomName"), registries)
                : null;
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.serializeNBT(registries));
        if (customName != null)
            tag.putString("CustomName", Component.Serializer.toJson(customName, registries));
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(@NotNull HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void applyImplicitComponents(@NotNull DataComponentInput input) {
        super.applyImplicitComponents(input);
        LargeToolboxContents contents = input.get(LargeToolbox.CONTENTS.get());
        if (contents != null)
            contents.applyTo(inventory);
        Component name = input.get(DataComponents.CUSTOM_NAME);
        if (name != null)
            customName = name;
    }

    @Override
    protected void collectImplicitComponents(@NotNull DataComponentMap.Builder builder) {
        super.collectImplicitComponents(builder);
        builder.set(LargeToolbox.CONTENTS.get(), LargeToolboxContents.of(inventory));
        if (customName != null)
            builder.set(DataComponents.CUSTOM_NAME, customName);
    }

    /** The item that represents this box with its contents, for punching it up and for the loot table's sake. */
    public ItemStack toStack() {
        ItemStack stack = new ItemStack(getBlockState().getBlock().asItem());
        stack.applyComponents(collectComponents());
        return stack;
    }

    /** 0..15 for a comparator: how full the compartments are. */
    public int comparatorSignal() {
        float fill = 0;
        int used = 0;
        for (int i = 0; i < inventory.getSlots(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack.isEmpty())
                continue;
            used++;
            fill += (float) stack.getCount() / Math.min(inventory.getSlotLimit(i), stack.getMaxStackSize());
        }
        if (used == 0)
            return 0;
        return Math.min(15, 1 + (int) (fill / inventory.getSlots() * 14));
    }
}
