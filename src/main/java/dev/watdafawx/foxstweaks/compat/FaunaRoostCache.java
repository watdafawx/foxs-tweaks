package dev.watdafawx.foxstweaks.compat;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * Remembers which roost points of interest sit around a chunk, so Fauna Engine's {@code near_roost}
 * spawn condition does not walk the whole point-of-interest area (a 96 block radius is 169+ chunk
 * columns of streams) for every spawn rule, special and candidate position of every spawn attempt.
 *
 * <p>The cached list is a superset: every roost in the square around the chunk centre. Each call then
 * filters it by the exact sphere and closest-first order the original gives, so the answer is the same
 * except for a roost placed in the last {@link #TTL_TICKS} ticks. Callers still ask the block entity
 * itself about occupants, so a roost removed in that window is harmless.
 */
public final class FaunaRoostCache {
    /** Only big scans are worth caching; tenancy lookups use radius 8 and want a live answer. */
    private static final int MIN_RADIUS = 32;
    private static final int TTL_TICKS = 40;
    private static final int MAX_ENTRIES = 256;

    private record Key(long chunk, int radius) {
    }

    private record Entry(long expires, List<BlockPos> roosts) {
    }

    private static final WeakHashMap<ServerLevel, Map<Key, Entry>> CACHE = new WeakHashMap<>();

    private FaunaRoostCache() {
    }

    public static boolean enabled() {
        return Config.enabled(Config.FAUNA_ROOST_CACHE);
    }

    /** Null when this call should go to the original code. */
    public static synchronized List<BlockPos> nearest(ServerLevel level, BlockPos origin, int radius, int limit,
            Predicate<Holder<PoiType>> isRoost) {
        if (radius < MIN_RADIUS || limit < 0) {
            return null;
        }
        long now = level.getGameTime();
        Map<Key, Entry> perLevel = CACHE.computeIfAbsent(level, l -> new HashMap<>());
        int cx = origin.getX() >> 4;
        int cz = origin.getZ() >> 4;
        Key key = new Key(net.minecraft.world.level.ChunkPos.asLong(cx, cz), radius);
        Entry entry = perLevel.get(key);
        if (entry == null || entry.expires() <= now) {
            if (perLevel.size() >= MAX_ENTRIES) {
                perLevel.clear();
            }
            // Centre of the chunk, widened by a chunk, so any origin inside the chunk is covered.
            BlockPos centre = new BlockPos((cx << 4) + 8, origin.getY(), (cz << 4) + 8);
            List<BlockPos> found = new ArrayList<>();
            level.getPoiManager().getInSquare(isRoost, centre, radius + 16, PoiManager.Occupancy.ANY)
                    .map(PoiRecord::getPos).forEach(found::add);
            entry = new Entry(now + TTL_TICKS, found);
            perLevel.put(key, entry);
        }
        if (entry.roosts().isEmpty()) {
            return List.of();
        }
        double max = (double) radius * (double) radius;
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos pos : entry.roosts()) {
            if (pos.distSqr(origin) <= max) {
                out.add(pos);
            }
        }
        out.sort(Comparator.comparingDouble(p -> p.distSqr(origin)));
        return out.size() > limit ? List.copyOf(out.subList(0, limit)) : List.copyOf(out);
    }
}
