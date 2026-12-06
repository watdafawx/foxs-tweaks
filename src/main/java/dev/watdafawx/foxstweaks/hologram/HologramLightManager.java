package dev.watdafawx.foxstweaks.hologram;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server half of NORMAL hologram light: keeps vanilla {@code minecraft:light} blocks in step with what the saved
 * holograms ask for ({@link HologramLight#normalCells}). Real light blocks are what make block light count and stop
 * mobs spawning, so this is the only mode that touches the world.
 *
 * <p>It is one idempotent <b>reconcile</b>: work out the wanted cells from the saved holograms, compare with the cells
 * this system placed ({@link LightData}, persisted per dimension), then place the missing, retune the changed and
 * remove the unwanted. Because it always diffs wanted against placed, every way a light can become wrong is handled by
 * the same code with no event hooks: a part moved, edited, hidden or deleted, a hologram removed (by command, a Create
 * contraption or a hand-edited save), the kill switch flipped, a crash that left blocks behind. It runs once a second
 * ({@link #PERIOD}) and at once when a save or removal calls {@link #touch}; a part that is animated is not followed,
 * only its saved position counts.
 *
 * <p>Rules that keep it from doing harm: a light is placed only in air (or a water source, as a waterlogged light) and
 * never over any other block; a free neighbour of the part's cell is used when the cell itself is taken; a light block
 * this system did not place is left alone and counts as occupied; the tracked entry of a cell whose chunk is unloaded
 * waits (nothing is loaded or forced) until the chunk is there; at most {@link #MAX_CHANGES} blocks change per pass.
 * Previews from an open editor never place anything: only saved holograms count, so Done applies it.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class HologramLightManager {
    /** Ticks between passes. */
    public static final int PERIOD = 20;
    /** Most blocks one pass changes; the rest follows the next tick. */
    public static final int MAX_CHANGES = 128;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String FILE = "foxstweaks_hologram_lights";
    private static final Direction[] ALL = Direction.values();

    /** Dimensions that want a pass on the very next tick instead of the next period. */
    private static final Set<ResourceKey<Level>> DIRTY = new HashSet<>();

    private HologramLightManager() {
    }

    /** Persistent record of the light blocks this system placed in one dimension: position -> level. */
    public static final class LightData extends SavedData {
        private final Map<Long, Integer> cells = new LinkedHashMap<>();

        static LightData get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(LightData::new, LightData::load), FILE);
        }

        private static LightData load(CompoundTag tag, HolderLookup.Provider registries) {
            LightData data = new LightData();
            ListTag list = tag.getList("cells", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                data.cells.put(e.getLong("p"), e.getInt("l"));
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Map.Entry<Long, Integer> e : this.cells.entrySet()) {
                CompoundTag c = new CompoundTag();
                c.putLong("p", e.getKey());
                c.putInt("l", e.getValue());
                list.add(c);
            }
            tag.put("cells", list);
            return tag;
        }
    }

    /** Asks for a pass on the next tick (a hologram was saved or removed). Cheap and safe to call from anywhere. */
    public static void touch(ServerLevel level) {
        DIRTY.add(level.dimension());
    }

    /** Dev checks and commands: the cells this system has placed in {@code level}, position -> level. */
    public static Map<BlockPos, Integer> tracked(ServerLevel level) {
        Map<BlockPos, Integer> out = new HashMap<>();
        LightData.get(level).cells.forEach((p, l) -> out.put(BlockPos.of(p), l));
        return out;
    }

    /** Dev check: the tracking data as it is written to disk. */
    public static CompoundTag saveTagForCheck(ServerLevel level) {
        return LightData.get(level).save(new CompoundTag(), level.registryAccess());
    }

    /** Removes every light block this system placed in {@code level} (loaded chunks now, the rest when they load). */
    public static int purge(ServerLevel level) {
        return reconcile(level, true);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        boolean periodic = server.getTickCount() % PERIOD == 1;
        if (!periodic && DIRTY.isEmpty())
            return;
        for (ServerLevel level : server.getAllLevels()) {
            boolean forced = DIRTY.remove(level.dimension());
            if (periodic || forced)
                reconcile(level, false);
        }
    }

    /** One pass; returns how many blocks changed. {@code everythingOff} wants nothing (purge). */
    public static int reconcile(ServerLevel level, boolean everythingOff) {
        LightData data = LightData.get(level);
        HologramData holograms = HologramData.get(level);
        if (data.cells.isEmpty() && (everythingOff || holograms.isEmpty()))
            return 0;

        Map<Long, Integer> wanted = everythingOff || !ServerConfig.hologramLightsEnabled()
                ? Map.of() : wanted(level, data, holograms);

        int changes = 0;
        boolean more = false;
        // 1. Remove what is no longer wanted.
        for (Map.Entry<Long, Integer> e : new ArrayList<>(data.cells.entrySet())) {
            if (wanted.containsKey(e.getKey()))
                continue;
            BlockPos pos = BlockPos.of(e.getKey());
            if (!level.isLoaded(pos))
                continue; // waits for its chunk; nothing is loaded for it
            if (changes >= MAX_CHANGES) {
                more = true;
                continue;
            }
            BlockState cur = level.getBlockState(pos);
            if (cur.is(Blocks.LIGHT)) {
                level.setBlock(pos, cur.getValue(LightBlock.WATERLOGGED) ? Blocks.WATER.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), FLAGS);
                changes++;
            }
            // A cell that is no longer our light block (someone built there) is simply forgotten, never touched.
            data.cells.remove(e.getKey());
            data.setDirty();
        }
        // 2. Place and retune what is wanted.
        for (Map.Entry<Long, Integer> e : wanted.entrySet()) {
            BlockPos pos = BlockPos.of(e.getKey());
            if (!level.isLoaded(pos))
                continue;
            BlockState cur = level.getBlockState(pos);
            int lv = e.getValue();
            if (cur.is(Blocks.LIGHT)) {
                if (!data.cells.containsKey(e.getKey()))
                    continue; // somebody else's light block: wanted() never picks one, this is a race with a player
                if (cur.getValue(LightBlock.LEVEL) == lv && lv == data.cells.get(e.getKey()))
                    continue;
                if (changes >= MAX_CHANGES) {
                    more = true;
                    continue;
                }
                level.setBlock(pos, cur.setValue(LightBlock.LEVEL, lv), FLAGS);
                data.cells.put(e.getKey(), lv);
                data.setDirty();
                changes++;
            } else if (cur.isAir() || isWaterSource(cur)) {
                if (changes >= MAX_CHANGES) {
                    more = true;
                    continue;
                }
                level.setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, lv)
                        .setValue(LightBlock.WATERLOGGED, isWaterSource(cur)), FLAGS);
                data.cells.put(e.getKey(), lv);
                data.setDirty();
                changes++;
            } else if (data.cells.remove(e.getKey()) != null) {
                data.setDirty(); // our cell was replaced by a real block: stop tracking it
            }
        }
        if (more)
            touch(level);
        return changes;
    }

    private static boolean isWaterSource(BlockState state) {
        return state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    /** Wanted light blocks (position -> level): the highest level when several parts share a cell. */
    private static Map<Long, Integer> wanted(ServerLevel level, LightData data, HologramData holograms) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        int max = ServerConfig.hologramLightMaxPerHologram();
        for (HologramSpec spec : holograms.all()) {
            if (!HologramLight.hasNormal(spec))
                continue;
            for (HologramLight.Cell cell : HologramLight.normalCells(spec, max)) {
                BlockPos at = place(level, data, cell);
                if (at != null)
                    out.merge(at.asLong(), cell.level(), Math::max);
            }
        }
        return out;
    }

    /**
     * The block a cell's light goes in: the cell itself when it can hold a light, else its free neighbour nearest the
     * cell's exact centre, else null. A cell in an unloaded chunk is kept as it is (nothing to look at yet).
     */
    private static BlockPos place(ServerLevel level, LightData data, HologramLight.Cell cell) {
        BlockPos home = BlockPos.containing(cell.x(), cell.y(), cell.z());
        if (level.isOutsideBuildHeight(home))
            return null;
        if (!level.isLoaded(home))
            return home;
        if (canHold(level, data, home))
            return home;
        List<BlockPos> near = new ArrayList<>(6);
        for (Direction d : ALL) {
            BlockPos p = home.relative(d);
            if (!level.isOutsideBuildHeight(p) && level.isLoaded(p) && canHold(level, data, p))
                near.add(p);
        }
        near.sort(java.util.Comparator.comparingDouble(p ->
                p.distToCenterSqr(cell.x(), cell.y(), cell.z())));
        return near.isEmpty() ? null : near.getFirst();
    }

    private static boolean canHold(ServerLevel level, LightData data, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.is(Blocks.LIGHT))
            return data.cells.containsKey(pos.asLong()); // ours, or somebody else's (then occupied)
        return s.isAir() || isWaterSource(s);
    }
}
