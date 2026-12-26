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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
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
    /** The player enchanting beside it and their "items enchanted" count, which every table raises when it is done. */
    @Nullable
    private ServerPlayer user;
    private int enchanted;
    /** The running machine's countdown at the last look. */
    private int countdown;
    private int restUntil;
    /** Client only: how many enchantments have woken it, and how strong the last was (0-1). */
    public int awakenings;
    public float awakenPower;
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

        if (user != null && count(user) > enchanted)
            awaken(400);
        user = null;
        BlockPos now = null;
        for (var pos : readers)
            if (inUse(pos)) {
                now = pos;
                break;
            }
        enchanted = user == null ? 0 : count(user);
        if (now == null)
            countdown = 0;
        if (java.util.Objects.equals(now, busy))
            return;

        busy = now;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    private static int count(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.ENCHANT_ITEM));
    }

    /** Something has just been enchanted with this shelf's help. {@code rest}: ticks before it may happen again. */
    private void awaken(int rest) {
        if (age < restUntil)
            return;

        restUntil = age + rest;
        var s = settings.capped();
        level.blockEvent(worldPosition, getBlockState().getBlock(), 1, Math.round((s.eterna() + s.quanta() + s.arcana()) / 3F));
    }

    @Override
    public boolean triggerEvent(int id, int power) {
        if (id != 1)
            return super.triggerEvent(id, power);

        awakenPower = power / 100F;
        awakenings++;
        return true;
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
        if (machine != null && !(state.getBlock() instanceof EnchantingTableBlock) && Machine.RUNNING.on(machine) > 0) {
            // The countdown starts over or stops: one item is done. A factory would never let it rest, hence the long pause.
            int left = Machine.COUNTDOWN.on(machine);
            if (countdown > 0 && (left <= 0 || left > countdown))
                awaken(6000);
            countdown = left;
            return true;
        }

        for (Player player : level.players())
            if (player.containerMenu != player.inventoryMenu && player.distanceToSqr(pos.getCenter()) < 64 && enchants(player.containerMenu)) {
                user = (ServerPlayer) player;
                return true;
            }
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

    /** Public fields of Create: Enchantment Industry's infuser, by name so nothing here depends on that mod. */
    private enum Machine {
        RUNNING("running"), COUNTDOWN("processingTicks");

        private final ClassValue<java.util.Optional<Field>> field;

        Machine(String name) {
            field = new ClassValue<>() {
                @Override
                protected java.util.Optional<Field> computeValue(Class<?> type) {
                    try {
                        return java.util.Optional.of(type.getField(name));
                    } catch (NoSuchFieldException notThisOne) {
                        return java.util.Optional.empty();
                    }
                }
            };
        }

        /** The field as a number; 0 for a machine without it. */
        int on(BlockEntity machine) {
            try {
                var f = field.get(machine.getClass());
                return f.isEmpty() ? 0 : f.get().get(machine) instanceof Boolean on ? on ? 1 : 0 : f.get().getInt(machine);
            } catch (IllegalAccessException | IllegalArgumentException e) {
                return 0;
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
