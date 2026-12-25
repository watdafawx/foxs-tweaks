package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * The Item Collector: drops in its area go straight into the inventory it is mounted on, with nothing stored in
 * between. A block or mob drop is taken as it joins the level and never exists in the world; other new items are noted
 * then and taken on the next tick. A sweep every few ticks catches the ones that move in, and slows down while the
 * inventory is full.
 */
public class ItemCollectorBlockEntity extends MagnetHeadBlockEntity {
    private static final int SWEEP = 8, FULL_SWEEP = 20;
    /** The pickup delay block and mob drops spawn with. */
    private static final int DROP_DELAY = 10;
    /** How long the magnet keeps looking at what it last took, on the client. */
    private static final int STARE = 40;
    private static final Map<Level, Set<ItemCollectorBlockEntity>> LOADED = new HashMap<>();

    private @Nullable MagnetBlocker area;
    private MagnetSettings.Filter filter = new MagnetSettings.Filter(false, List.of());
    private List<Rule> voids = List.of();
    /** Never destroy a named, enchanted or otherwise changed item. */
    private boolean protect = true;

    private final List<ItemEntity> noticed = new ArrayList<>();
    private @Nullable BlockCapabilityCache<IItemHandler, Direction> target;
    private int wait;
    private boolean full, taking;

    private Vec3 grabbed;
    private long grabbedAt, signalled;

    public ItemCollectorBlockEntity(BlockPos pos, BlockState state) {
        super(MagnetBlocks.COLLECTOR.get(), pos, state);
    }

    public MagnetBlocker area() {
        return area != null ? area : MagnetBlocker.placed(GlobalPos.of(level.dimension(), worldPosition), false);
    }

    public MagnetSettings.Filter filter() {
        return filter;
    }

    public List<Rule> voids() {
        return voids;
    }

    public boolean protect() {
        return protect;
    }

    public void setArea(MagnetBlocker next) {
        area = next;
        changed();

        BlockState state = getBlockState();
        if (state.getValue(ItemCollectorBlock.ACTIVE) != next.active())
            level.setBlock(worldPosition, state.setValue(ItemCollectorBlock.ACTIVE, next.active()), Block.UPDATE_CLIENTS);
    }

    public void setFilters(MagnetSettings.Filter collect, List<Rule> trash, boolean keepSpecial) {
        filter = collect.sanitised();
        voids = MagnetSettings.trim(trash);
        protect = keepSpecial;
        changed();
    }

    private void changed() {
        setChanged();
        wait = 0;
        full = false;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** A rising edge in pulse mode. */
    void pulse() {
        sweep();
    }

    private boolean collecting() {
        return area().active() && area().redstone() != MagnetBlocker.Redstone.PULSE;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ItemCollectorBlockEntity self) {
        if (!self.noticed.isEmpty()) {
            if (self.collecting() && !self.full)
                self.take(self.noticed);

            self.noticed.clear();
        }

        if (--self.wait <= 0 && self.collecting())
            self.sweep();
    }

    private void sweep() {
        full = false;

        if (target() != null)
            take(level.getEntitiesOfClass(ItemEntity.class, area().bounds()));

        wait = full ? FULL_SWEEP : SWEEP;
    }

    /**
     * Takes a drop before it enters the level; true if nothing of it is left. Only a block or mob drop: a throw, a spill
     * from a container or {@code /give}'s leftover (which is only made fake after it has joined) is left to the next tick.
     */
    private boolean takeAtSpawn(ItemEntity item) {
        if (full || taking || item.pickupDelay != DROP_DELAY || item.thrower != null)
            return false;

        // Guards against an inventory that drops something while being filled.
        taking = true;
        take(List.of(item));
        taking = false;

        return item.isRemoved();
    }

    private @Nullable IItemHandler target() {
        if (target == null) {
            Direction facing = getBlockState().getValue(ItemCollectorBlock.FACING);
            target = BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, (ServerLevel) level,
                    worldPosition.relative(facing), facing.getOpposite());
        }

        return target.getCapability();
    }

    private void take(List<ItemEntity> items) {
        IItemHandler into = target();

        if (into == null)
            return;

        MagnetBlocker field = area();

        for (ItemEntity item : items) {
            // Never a pickup delay of 32767 (display and /give leftovers), nor what another mod asked to be left alone.
            if (!item.isAlive() || item.pickupDelay == Short.MAX_VALUE || item.getPersistentData().contains("PreventRemoteMovement")
                    || !field.inside(item.position()))
                continue;

            take(into, item);
        }
    }

    private void take(IItemHandler into, ItemEntity item) {
        ItemStack stack = item.getItem();
        int count = stack.getCount();
        boolean kept = protect && !stack.getComponentsPatch().isEmpty();
        Rule trash = ServerConfig.magnetAllowVoid() && !kept ? MagnetSettings.first(voids, stack) : null;

        if (trash == null && !filter.passes(stack))
            return;

        // How many may still go in: a void rule keeps that many and destroys the rest; a collect rule just stops.
        int limit = trash != null ? trash.amount() : filter.amount(stack);
        int room = trash != null || limit > 0 ? Math.clamp(limit - held(into, stack), 0, count) : count;
        int stored = room == 0 ? 0 : room - ItemHandlerHelper.insertItemStacked(into, stack.copyWithCount(room), false).getCount();

        // Over the kept amount goes; what was to be kept but did not fit stays on the ground.
        int left = trash != null ? room - stored : count - stored;

        if (left == count) {
            full |= room > 0;
            return;
        }

        grabbed(item.position());

        if (left == 0)
            item.discard();
        else
            item.setItem(stack.copyWithCount(left));
    }

    private static int held(IItemHandler inventory, ItemStack stack) {
        int count = 0;

        for (int i = 0; i < inventory.getSlots(); i++)
            if (inventory.getStackInSlot(i).is(stack.getItem()))
                count += inventory.getStackInSlot(i).getCount();

        return count;
    }

    /** Tells nearby clients where the magnet should look, at most a few times a second. */
    private void grabbed(Vec3 at) {
        if (level.getGameTime() - signalled < 4)
            return;

        signalled = level.getGameTime();
        Vec3 off = at.subtract(worldPosition.getCenter());
        level.blockEvent(worldPosition, getBlockState().getBlock(), 1,
                (pack(off.x) << 16) | (pack(off.y) << 8) | pack(off.z));
    }

    /** Half blocks around the collector, one byte per axis. */
    private static int pack(double offset) {
        return (int) Math.clamp(Math.round(offset * 2) + 128, 0, 255);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != 1)
            return false;

        if (level.isClientSide) {
            grabbed = worldPosition.getCenter().add(((param >> 16 & 255) - 128) / 2.0, ((param >> 8 & 255) - 128) / 2.0,
                    ((param & 255) - 128) / 2.0);
            grabbedAt = level.getGameTime();
        }

        return true;
    }

    @Override
    public Direction up() {
        return getBlockState().getValue(ItemCollectorBlock.FACING).getOpposite();
    }

    @Override
    protected @Nullable Vec3 watched(Level level) {
        return grabbed != null && level.getGameTime() - grabbedAt < STARE ? grabbed : super.watched(level);
    }

    @Override
    public void onLoad() {
        super.onLoad();

        if (!level.isClientSide)
            LOADED.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(this);
    }

    private void forget() {
        if (level != null && !level.isClientSide && LOADED.containsKey(level))
            LOADED.get(level).remove(this);
    }

    @Override
    public void setRemoved() {
        forget();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        forget();
        super.onChunkUnloaded();
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.saveAdditional(tag, registries);
        var ops = registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);

        if (area != null)
            MagnetBlocker.CODEC.encodeStart(ops, area).result().ifPresent(v -> tag.put("area", v));

        MagnetSettings.Filter.CODEC.encodeStart(ops, filter).result().ifPresent(v -> tag.put("filter", v));
        Rule.CODEC.listOf().encodeStart(ops, voids).result().ifPresent(v -> tag.put("voids", v));
        tag.putBoolean("protect", protect);
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.loadAdditional(tag, registries);
        var ops = registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        Tag saved = tag.get("area");

        if (saved != null)
            MagnetBlocker.CODEC.parse(ops, saved).result().ifPresent(v -> area = v);

        if (tag.contains("filter"))
            MagnetSettings.Filter.CODEC.parse(ops, tag.get("filter")).result().ifPresent(v -> filter = v);

        if (tag.contains("voids"))
            Rule.CODEC.listOf().parse(ops, tag.get("voids")).result().ifPresent(v -> voids = v);

        protect = !tag.contains("protect") || tag.getBoolean("protect");
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(HolderLookup.@NotNull Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Notes new drops for the collectors around them. */
    @EventBusSubscriber(modid = FoxsTweaks.MODID)
    public static final class Drops {
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onJoin(EntityJoinLevelEvent event) {
            if (!(event.getEntity() instanceof ItemEntity item) || !(event.getLevel() instanceof ServerLevel level)
                    || event.loadedFromDisk() || !level.getServer().isSameThread())
                return;

            for (ItemCollectorBlockEntity collector : LOADED.getOrDefault(level, Set.of()))
                if (collector.collecting() && collector.area().inside(item.position())) {
                    if (collector.takeAtSpawn(item))
                        event.setCanceled(true);
                    else
                        collector.noticed.add(item);

                    return;
                }
        }

        @SubscribeEvent
        public static void onUnload(LevelEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel level)
                LOADED.remove(level);
        }
    }
}
