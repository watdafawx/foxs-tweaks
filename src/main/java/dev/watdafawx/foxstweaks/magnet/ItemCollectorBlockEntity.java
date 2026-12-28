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
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.magnet.FilterList.Full;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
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
 * The Magnetar: drops in its area go straight into the inventory it is mounted on, or wherever its {@link FilterList}
 * sends them, with nothing stored in between. A block or mob drop is taken as it joins the level and never exists in the world; other new items are noted
 * then and taken on the next tick. A sweep every few ticks catches the ones that move in, and slows down while the
 * inventory is full. What cannot be taken stays on the ground, unless {@link FilterList.Full} says otherwise.
 */
public class ItemCollectorBlockEntity extends MagnetHeadBlockEntity {
    static final int SWEEP = 8, FULL_SWEEP = 20;
    /** The pickup delay block and mob drops spawn with. */
    private static final int DROP_DELAY = 10;
    /** How long the magnet keeps looking at what it last took, on the client. */
    private static final int STARE = 40;
    private static final Map<Level, Set<ItemCollectorBlockEntity>> LOADED = new HashMap<>();

    private @Nullable MagnetBlocker area;
    private FilterList filters = FilterList.MAGNETAR;
    final CollectorAe2 ae = net.neoforged.fml.ModList.get().isLoaded("ae2") ? new CollectorAe2(this) : null;
    private String status = "unlinked";

    public String status() {
        return status;
    }

    private final CollectorXp xp = new CollectorXp(this);

    private final List<ItemEntity> noticed = new ArrayList<>();
    @SuppressWarnings("unchecked")
    private final BlockCapabilityCache<IItemHandler, Direction>[] targets = new BlockCapabilityCache[6];
    private int wait;
    /** A bit per side whose inventory took nothing last time. */
    private int full;
    private boolean taking;

    private Vec3 grabbed;
    private long grabbedAt, signalled;

    public ItemCollectorBlockEntity(BlockPos pos, BlockState state) {
        super(MagnetBlocks.COLLECTOR.get(), pos, state);
    }

    public MagnetBlocker area() {
        return area != null ? area : MagnetBlocker.placed(GlobalPos.of(level.dimension(), worldPosition), false).modes(true, true);
    }

    public FilterList filters() {
        return filters;
    }

    public void setArea(MagnetBlocker next) {
        area = next;
        changed();
        zone();
        light();
    }

    private void light() {
        BlockState state = getBlockState();
        boolean lit = area().active() && (area().magnets() || takes());

        if (state.getValue(ItemCollectorBlock.ACTIVE) != lit)
            level.setBlock(worldPosition, state.setValue(ItemCollectorBlock.ACTIVE, lit), Block.UPDATE_CLIENTS);
    }

    /** Magnets are stopped by what {@link MagnetZones} holds, which works with this chunk unloaded. */
    private void zone() {
        if (!(level instanceof ServerLevel server))
            return;

        MagnetZones zones = MagnetZones.get(server.getServer());

        if (area().magnets())
            zones.put(area());
        else
            zones.removeMagnetBlocker(area().at());
    }

    public void setFilters(FilterList next) {
        filters = next.sanitised();
        changed();
    }

    public CollectorXp xp() {
        return xp;
    }

    public void setXp(CollectorXp.Settings next) {
        xp.set(next);
        changed();
        light();
    }

    /** Whether it takes anything at all out of its area. */
    boolean takes() {
        return area().collects() || xp.settings().collects();
    }

    /** Switched on and not waiting for a pulse. */
    boolean running() {
        return area().active() && area().redstone() != MagnetBlocker.Redstone.PULSE;
    }

    private void changed() {
        setChanged();
        wait = 0;
        full = 0;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** A rising edge in pulse mode. */
    void pulse() {
        if (area().collects())
            sweep();
        if (xp.settings().collects())
            xp.sweep((ServerLevel) level);
    }

    private boolean collecting() {
        return area().collects() && running();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ItemCollectorBlockEntity self) {
        if (self.ae != null && level.getGameTime() % 10 == 0) {
            String next = self.ae.resolve(self).status();
            if (!next.equals(self.status)) {
                self.status = next;
                self.changed();
            }
        }
        if (!self.noticed.isEmpty()) {
            if (self.collecting())
                self.take(self.noticed, true);

            self.noticed.clear();
        }

        if (--self.wait <= 0 && self.collecting())
            self.sweep();

        self.xp.tick((ServerLevel) level);
    }

    private void sweep() {
        full = 0;

        if (connected())
            take(level.getEntitiesOfClass(ItemEntity.class, area().bounds()), false);

        wait = full != 0 ? FULL_SWEEP : SWEEP;
    }

    /**
     * Takes a drop before it enters the level; true if nothing of it is left. Only a block or mob drop: a throw, a spill
     * from a container or {@code /give}'s leftover (which is only made fake after it has joined) is left to the next tick.
     */
    private boolean takeAtSpawn(ItemEntity item) {
        if (taking || item.pickupDelay != DROP_DELAY || item.thrower != null)
            return false;

        // Guards against an inventory that drops something while being filled.
        taking = true;
        take(List.of(item), true);
        taking = false;

        return item.isRemoved();
    }

    Direction mounted() {
        return getBlockState().getValue(ItemCollectorBlock.FACING);
    }

    private @Nullable IItemHandler target(Direction side) {
        int i = side.ordinal();

        if (targets[i] == null)
            targets[i] = BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, (ServerLevel) level,
                    worldPosition.relative(side), side.getOpposite());

        return targets[i].getCapability();
    }

    /** Whether anything could be done with an item: somewhere to put it, or a filter that destroys some outright. */
    private boolean connected() {
        if (ae != null && !status.equals("unlinked"))
            return true;

        if (target(mounted()) != null || reaches(filters.rest()))
            return true;

        for (MagnetFilter filter : filters.filters())
            if (!filter.paused() && (filter.action() == Action.VOID && filter.rules().stream().anyMatch(r -> r.amount() == 0)
                    || reaches(filter)))
                return true;

        return false;
    }

    private boolean reaches(MagnetFilter filter) {
        for (Dest dest : filter.dests())
            if (target(dest.side(mounted())) != null)
                return true;

        return false;
    }

    private void take(List<ItemEntity> items, boolean skipFull) {
        MagnetBlocker field = area();

        for (ItemEntity item : items) {
            // Never a pickup delay of 32767 (display and /give leftovers), nor what another mod asked to be left alone.
            if (!item.isAlive() || item.pickupDelay == Short.MAX_VALUE || MagnetHold.foreign(item)
                    || !field.inside(item.position()))
                continue;

            take(item, skipFull);
        }
    }

    private void take(ItemEntity item, boolean skipFull) {
        ItemStack stack = item.getItem();
        boolean mayVoid = ServerConfig.magnetAllowVoid();
        MagnetFilter filter = filters.pick(stack, mayVoid);
        boolean voids = filter.action() == Action.VOID;

        if (filter.action() == Action.LEAVE)
            return;

        // How many may be in there: a void filter keeps that many and destroys the rest; any other just stops.
        int limit = filter.amount(stack);

        // What is kept has to go somewhere; without that it needs no inventory at all.
        if (voids && limit == 0) {
            grabbed(item.position());
            item.discard();
            return;
        }

        List<IItemHandler> into = new ArrayList<>();
        List<Direction> sides = new ArrayList<>();
        boolean open = false, missing = false;

        var output = ae == null ? null : ae.resolve(this);
        boolean linked = output != null && !output.status().equals("unlinked");
        List<Dest> dests = new ArrayList<>();
        for (Dest dest : filter.dests()) {
            Dest at = dest == Dest.AUTO ? linked ? Dest.ME : Dest.MOUNTED : dest;
            if (at != Dest.ME && at != Dest.MOUNTED && at.side(mounted()) == mounted())
                at = Dest.MOUNTED;
            if (!dests.contains(at))
                dests.add(at);
        }

        int network = -1;
        for (Dest dest : dests) {
            if (dest == Dest.ME && output != null) {
                network = into.size();
                open = true;
                missing |= output.grid() == null;
                if (!filters.chest() || dests.contains(Dest.MOUNTED))
                    continue;
            }

            Direction side = dest.side(mounted());
            IItemHandler handler = target(side);

            if (handler != null) {
                into.add(handler);
                sides.add(side);
                open |= (full & 1 << side.ordinal()) == 0;
            } else if (dest != Dest.ME)
                missing = true;
        }

        // A side that was full is not asked again for every new drop, unless something is to be done about it being full.
        if (network < 0 && into.isEmpty() || skipFull && !open && filters.full() == Full.LEAVE)
            return;

        int count = stack.getCount();
        int room = count;
        if (limit > 0) {
            long present = held(into, stack);
            if (network >= 0)
                present += output.held(stack);
            room = Math.clamp(limit - present, 0, count);
        }
        ItemStack rest = stack.copyWithCount(room);

        for (int i = 0; i <= into.size() && !rest.isEmpty(); i++) {
            if (i == network)
                rest.shrink(output.insert(rest));
            if (i == into.size() || rest.isEmpty())
                break;
            int before = rest.getCount();
            rest = ItemHandlerHelper.insertItemStacked(into.get(i), rest, false);

            if (rest.getCount() == before)
                full |= 1 << sides.get(i).ordinal();
        }

        if (!rest.isEmpty() && filters.full() == Full.AE2 && network < 0 && output != null)
            rest.shrink(output.insert(rest));
        else if (!rest.isEmpty() && filters.full() == Full.VOID && mayVoid && !filters.spares(stack) && !missing
                && (network < 0 || output.full(rest)) && full(into, rest))
            rest = ItemStack.EMPTY;

        int gone = room - rest.getCount();

        // Over the kept amount goes; what was to be kept but did not fit stays on the ground.
        int left = voids ? room - gone : count - gone;

        if (left == count)
            return;

        grabbed(item.position());

        if (left == 0)
            item.discard();
        else
            item.setItem(stack.copyWithCount(left));
    }

    /**
     * Whether the inventories, which just refused the item, are full, and not merely closed to it: every slot that would
     * hold it has something in it, and there is such a slot.
     */
    private static boolean full(List<IItemHandler> inventories, ItemStack stack) {
        for (IItemHandler inventory : inventories) {
            boolean fits = false;

            for (int i = 0; i < inventory.getSlots(); i++)
                if (inventory.isItemValid(i, stack)) {
                    if (inventory.getStackInSlot(i).isEmpty())
                        return false;
                    fits = true;
                }

            if (!fits)
                return false;
        }

        return true;
    }

    private static int held(List<IItemHandler> inventories, ItemStack stack) {
        int count = 0;

        for (IItemHandler inventory : inventories)
            for (int i = 0; i < inventory.getSlots(); i++)
                if (inventory.getStackInSlot(i).is(stack.getItem()))
                    count += inventory.getStackInSlot(i).getCount();

        return count;
    }

    /** Tells nearby clients where the magnet should look, at most a few times a second. */
    void grabbed(Vec3 at) {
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

        if (!level.isClientSide) {
            LOADED.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(this);
            adopt();
            zone();
            if (ae != null)
                ae.create(this);
        }
    }

    /** A Magnet Blocker placed before 1.173.0 kept its settings only in {@link MagnetZones}: it goes on blocking there, and no more. */
    private void adopt() {
        if (area != null)
            return;

        MagnetBlocker old = MagnetZones.get(level.getServer()).blocker(GlobalPos.of(level.dimension(), worldPosition));

        if (old != null)
            setArea(old.modes(true, false));
    }

    private void forget() {
        if (ae != null)
            ae.destroy();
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
    protected void applyImplicitComponents(@NotNull DataComponentInput input) {
        super.applyImplicitComponents(input);
        xp.stored(input.getOrDefault(FoxsTweaksComponents.STORED_XP.get(), 0));
    }

    @Override
    protected void collectImplicitComponents(net.minecraft.core.component.DataComponentMap.@NotNull Builder components) {
        super.collectImplicitComponents(components);

        if (xp.stored() > 0)
            components.set(FoxsTweaksComponents.STORED_XP.get(), xp.stored());
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.saveAdditional(tag, registries);
        if (ae != null && level instanceof ServerLevel)
            ae.save(tag);
        var ops = registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);

        if (area != null)
            MagnetBlocker.CODEC.encodeStart(ops, area).result().ifPresent(v -> tag.put("area", v));

        FilterList.CODEC.encodeStart(ops, filters).result().ifPresent(v -> tag.put("filters", v));
        tag.put("xp", xp.save());
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        super.loadAdditional(tag, registries);
        if (ae != null && level == null)
            ae.load(tag);
        if (tag.contains("meStatus"))
            status = tag.getString("meStatus");
        var ops = registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        Tag saved = tag.get("area");

        // Saved before the Magnetar: an Item Collector, which goes on only collecting.
        if (saved != null)
            MagnetBlocker.CODEC.parse(ops, saved).result()
                    .ifPresent(v -> area = ((CompoundTag) saved).contains("magnets") ? v : v.modes(false, true));

        if (tag.contains("filters"))
            FilterList.CODEC.parse(ops, tag.get("filters")).result().ifPresent(v -> filters = v);
        else if (tag.contains("filter") || tag.contains("voids") || tag.contains("routing"))
            filters = OldFilters.magnetar(
                    OldFilters.Filter.CODEC.parse(ops, tag.getCompound("filter")).result().orElse(new OldFilters.Filter(false, List.of())),
                    OldFilters.Entry.CODEC.listOf().parse(ops, tag.getList("voids", Tag.TAG_COMPOUND)).result().orElse(List.of()),
                    !tag.contains("protect") || tag.getBoolean("protect"),
                    OldFilters.Routing.CODEC.parse(ops, tag.getCompound("routing")).result().orElse(OldFilters.Routing.NONE), mounted());

        xp.load(tag.getCompound("xp"));
    }

    @Override
    public @NotNull CompoundTag getUpdateTag(HolderLookup.@NotNull Provider registries) {
        var tag = saveCustomOnly(registries);
        tag.putString("meStatus", status);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Offers new drops to the collectors around them, then to Instant magnets. */
    @EventBusSubscriber(modid = FoxsTweaks.MODID)
    public static final class Drops {
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onJoin(EntityJoinLevelEvent event) {
            if (event.getEntity() instanceof net.minecraft.world.entity.ExperienceOrb orb) {
                onOrb(event, orb);
                return;
            }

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

            MagnetHandler.onSpawn(event, level);
        }

        private static void onOrb(EntityJoinLevelEvent event, net.minecraft.world.entity.ExperienceOrb orb) {
            if (!(event.getLevel() instanceof ServerLevel level) || event.loadedFromDisk() || !level.getServer().isSameThread())
                return;

            for (ItemCollectorBlockEntity collector : LOADED.getOrDefault(level, Set.of()))
                if (collector.xp.settings().collects() && collector.running() && collector.area().inside(orb.position())
                        && collector.xp.take(orb)) {
                    event.setCanceled(true);
                    return;
                }

            MagnetHandler.onSpawn(event, level);
        }

        @SubscribeEvent
        public static void onUnload(LevelEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel level)
                LOADED.remove(level);
        }
    }
}
