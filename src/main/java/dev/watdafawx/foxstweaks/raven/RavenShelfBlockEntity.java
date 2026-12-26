package dev.watdafawx.foxstweaks.raven;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds the shelf's settings and, for the familiar, which table or machine near it is being used right now. */
public class RavenShelfBlockEntity extends BlockEntity {
    private RavenShelfSettings settings = RavenShelfSettings.DEFAULT;
    /** The table or infuser someone is enchanting at, or null. Decided on the server, synced. */
    @Nullable
    private BlockPos busy;
    private final List<BlockPos> readers = new ArrayList<>();
    private int age;
    /** The client's animation state ({@code client.raven.RavenShelfFx}); an Object so nothing here names a client class. */
    public Object fx;

    public RavenShelfBlockEntity(BlockPos pos, BlockState state) {
        super(RavenShelf.BLOCK_ENTITY.get(), pos, state);
    }

    public RavenShelfSettings settings() {
        return settings;
    }

    @Nullable
    public BlockPos busy() {
        return busy;
    }

    /** Stores what the server's caps allow and tells the clients. */
    public void setSettings(RavenShelfSettings wanted) {
        var next = wanted.capped();
        if (next.equals(settings))
            return;

        settings = next;
        sync();
    }

    /** Client only: show a slider move before the server has answered. */
    public void preview(RavenShelfSettings next) {
        settings = next;
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    // ---- who is enchanting ----

    void serverTick() {
        age++;
        if (age % 60 == 1)
            findReaders();
        if (age % 5 != 0)
            return;

        BlockPos now = null;
        for (var pos : readers)
            if (inUse(pos)) {
                now = pos;
                break;
            }
        if (java.util.Objects.equals(now, busy))
            return;

        busy = now;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Tables read shelves up to two blocks away on their own level and one above; Create's infuser hangs one higher. */
    private void findReaders() {
        readers.clear();
        for (var p : BlockPos.betweenClosed(worldPosition.offset(-2, -1, -2), worldPosition.offset(2, 2, 2)))
            if (level.isLoaded(p) && RavenShelf.isReader(level.getBlockState(p)))
                readers.add(p.immutable());
        readers.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(worldPosition)));
    }

    private boolean inUse(BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!RavenShelf.isReader(state))
            return false;

        var machine = level.getBlockEntity(pos);
        if (machine != null && !(state.getBlock() instanceof EnchantingTableBlock) && Machine.running(machine))
            return true;

        for (Player player : level.players())
            if (player.containerMenu != player.inventoryMenu && player.distanceToSqr(pos.getCenter()) < 64 && enchants(player.containerMenu))
                return true;
        return false;
    }

    private static boolean enchants(AbstractContainerMenu menu) {
        if (menu instanceof EnchantmentMenu)
            return true;

        try {
            // Fuzs' Enchanting Infuser has a menu of its own.
            var key = BuiltInRegistries.MENU.getKey(menu.getType());
            return key != null && key.getPath().contains("infus");
        } catch (UnsupportedOperationException noType) {
            return false;
        }
    }

    /** Create: Enchantment Industry's machines, read by field name so nothing here depends on that mod. */
    private static final class Machine {
        private static final ClassValue<Field> FIELD = new ClassValue<>() {
            @Override
            protected Field computeValue(Class<?> type) {
                for (String name : new String[] {"running", "processingTicks", "processingTime"})
                    for (Class<?> c = type; c != null && c != BlockEntity.class; c = c.getSuperclass())
                        try {
                            var f = c.getDeclaredField(name);
                            if (f.getType() != boolean.class && f.getType() != int.class)
                                continue;
                            f.setAccessible(true);
                            return f;
                        } catch (ReflectiveOperationException | RuntimeException next) {
                            // not on this class
                        }
                return null;
            }
        };

        static boolean running(BlockEntity machine) {
            var field = FIELD.get(machine.getClass());
            if (field == null)
                return false;

            try {
                return field.getType() == boolean.class ? field.getBoolean(machine) : field.getInt(machine) > 0;
            } catch (IllegalAccessException e) {
                return false;
            }
        }
    }

    // ---- saving, syncing, items ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        RavenShelfSettings.CODEC.encodeStart(NbtOps.INSTANCE, settings).ifSuccess(t -> tag.put("raven_shelf", t));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("raven_shelf"))
            RavenShelfSettings.CODEC.parse(NbtOps.INSTANCE, tag.get("raven_shelf")).ifSuccess(s -> settings = s);
        busy = NbtUtils.readBlockPos(tag, "busy").orElse(null);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = saveCustomOnly(registries);
        if (busy != null)
            tag.put("busy", NbtUtils.writeBlockPos(busy));
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        var carried = input.get(RavenShelf.SETTINGS.get());
        if (carried != null)
            settings = carried.capped();
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder builder) {
        super.collectImplicitComponents(builder);
        builder.set(RavenShelf.SETTINGS.get(), settings);
    }

    @Override
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove("raven_shelf");
    }
}
