package dev.watdafawx.foxstweaks.structures;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.FeaturePoolElement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;

import dev.watdafawx.foxstweaks.mixin.StructureOverlapJigsawAccessor;

/**
 * Decides, from the world seed alone, which structure of two that would clash gets to stand. One per dimension.
 *
 * <p>Every start has a rank (tier, then a seeded hash of its set and chunk). It yields when a higher-ranked neighbour's
 * <em>original</em> footprint shares blocks with it, whether or not that neighbour itself survives: the answer then never
 * depends on which chunk was generated first. Neighbours are found by generating them the way their own chunk would.
 *
 * <p>With moving on, a loser is generated again up to {@value #MOVE_CHUNKS} chunks away, clear of every neighbour's
 * original and of where higher-ranked neighbours moved to.
 */
final class OverlapResolver {
    private static final Logger LOG = LogUtils.getLogger();
    /** How far from its start chunk vanilla lets a structure's blocks be referenced. */
    private static final int REFERENCE_CHUNKS = 8;
    private static final int MOVE_CHUNKS = 4;
    private static final int TILE_BITS = 5;
    private static final int CACHE_LIMIT = 200_000;
    /** Whole structures are kept, not just their boxes. */
    private static final int AHEAD_LIMIT = 4_000;
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};

    private record SetInfo(StructureSet set, String id, long salt, boolean surface, boolean scenery, boolean grid) {
    }

    private record Key(int set, long chunk) {
    }

    private record Candidate(StructureSet.StructureSelectionEntry entry, Footprint footprint) {
    }

    private record Ahead(Structure structure, long chunk) {
    }

    enum Outcome {
        KEEP, MOVE, DROP
    }

    record Resolution(Outcome outcome, int chunksX, int chunksZ, Footprint moved) {
        static final Resolution KEEP = new Resolution(Outcome.KEEP, 0, 0, null);
        static final Resolution DROP = new Resolution(Outcome.DROP, 0, 0, null);
    }

    private record Slot(int set, ChunkPos chunk, Footprint footprint) {
    }

    private final ChunkGeneratorStructureState state;
    private final List<SetInfo> sets = new ArrayList<>();
    private final Map<StructureSet.StructureSelectionEntry, Integer> setOf = new IdentityHashMap<>();
    private final Map<Key, Optional<Candidate>> candidates = new ConcurrentHashMap<>();
    private final Map<Key, Resolution> resolutions = new ConcurrentHashMap<>();
    private final Map<Key, long[]> tiles = new ConcurrentHashMap<>();
    private final Set<String> broken = ConcurrentHashMap.newKeySet();
    /** Starts looked ahead at whose own chunk has not asked yet, so that it need not build them a second time. */
    private final Map<Ahead, StructureStart> ahead = new ConcurrentHashMap<>();
    private final boolean moving;
    private final int referenceMargin;

    final LongAdder probes = new LongAdder();

    OverlapResolver(ChunkGeneratorStructureState state, boolean moving, int referenceMargin) {
        this.state = state;
        this.moving = moving;
        this.referenceMargin = referenceMargin;

        for (var holder : state.possibleStructureSets()) {
            var set = holder.value();
            var id = holder.unwrapKey().map(key -> key.location().toString()).orElse("unnamed" + sets.size());
            var surface = set.structures().stream().anyMatch(entry -> entry.structure().value().step() == GenerationStep.Decoration.SURFACE_STRUCTURES);
            for (var entry : set.structures())
                setOf.put(entry, sets.size());

            var scenery = set.structures().stream().allMatch(entry -> isAlwaysScenery(entry.structure().value()));

            sets.add(new SetInfo(set, id, mix(state.getLevelSeed() ^ mix(id.hashCode())), surface, scenery, usesGrid(set.placement())));
        }
    }

    /** Whether only a grid cell's potential chunk can ever be picked: a random spread that keeps vanilla's test for that. */
    private static boolean usesGrid(StructurePlacement placement) {
        if (!(placement instanceof RandomSpreadStructurePlacement))
            return false;

        for (Class<?> type = placement.getClass(); type != RandomSpreadStructurePlacement.class; type = type.getSuperclass()) {
            for (var method : type.getDeclaredMethods()) {
                if (method.getName().equals("isPlacementChunk") || method.getName().equals("isStructureChunk"))
                    return false;
            }
        }

        return true;
    }

    /**
     * A jigsaw structure that can only ever be one block: it starts from a placed feature, so there is no point looking
     * ahead at it (some packs put one in nearly every chunk).
     */
    private static boolean isAlwaysScenery(Structure structure) {
        if (!(structure instanceof JigsawStructure jigsaw) || structure.terrainAdaptation() != TerrainAdjustment.NONE)
            return false;

        var pool = ((StructureOverlapJigsawAccessor) (Object) jigsaw).foxstweaks$startPool().value();

        return pool.getShuffledTemplates(new LegacyRandomSource(0L)).stream()
                .allMatch(element -> element instanceof FeaturePoolElement || element instanceof EmptyPoolElement);
    }

    /** The start looked ahead at for this chunk, if it was built with the same reference count. Given out once. */
    StructureStart take(Structure structure, ChunkPos chunk, int references) {
        var start = ahead.remove(new Ahead(structure, chunk.toLong()));

        return start != null && start.getReferences() == references ? start : null;
    }

    /** What becomes of a start its own chunk just generated. */
    Resolution resolve(StructureProbe probe, StructureSet.StructureSelectionEntry entry, ChunkPos chunk, StructureStart start) {
        var set = setOf.get(entry);
        if (set == null)
            return Resolution.KEEP;

        trim();
        var footprint = Footprint.of(start);
        candidates.put(new Key(set, chunk.toLong()), Optional.of(new Candidate(entry, footprint)));

        return resolve(probe, set, chunk, new Candidate(entry, footprint));
    }

    private Resolution resolve(StructureProbe probe, int set, ChunkPos chunk, Candidate self) {
        var key = new Key(set, chunk.toLong());
        var known = resolutions.get(key);
        if (known != null)
            return known;

        var result = decide(probe, set, chunk, self);
        resolutions.put(key, result);

        return result;
    }

    private Resolution decide(StructureProbe probe, int set, ChunkPos chunk, Candidate self) {
        var footprint = self.footprint();
        if (footprint.decoration())
            return Resolution.KEEP;

        var beaten = anyNeighbour(probe, footprint.bounds(), 0, set, chunk,
                (other, at) -> mayOutrank(other, at, set, chunk, footprint.tier()),
                slot -> outranks(slot, set, chunk, footprint.tier()) && footprint.clashes(slot.footprint()));
        if (!beaten)
            return Resolution.KEEP;

        // A monument rebuilds its pieces from the holding chunk when loaded, which would put it back where it was
        if (!moving || self.entry().structure().value() instanceof OceanMonumentStructure)
            return Resolution.DROP;

        for (int distance = 1; distance <= MOVE_CHUNKS; distance++) {
            for (var direction : DIRECTIONS) {
                var dx = direction[0] * distance;
                var dz = direction[1] * distance;
                var start = generate(probe, self.entry(), new ChunkPos(chunk.x + dx, chunk.z + dz));
                if (start == null)
                    continue;

                var moved = Footprint.of(start);
                if (inRange(moved.box(), chunk) && isFree(probe, set, chunk, footprint.tier(), moved))
                    return new Resolution(Outcome.MOVE, dx, dz, moved);
            }
        }

        return Resolution.DROP;
    }

    private boolean isFree(StructureProbe probe, int set, ChunkPos chunk, Footprint.Tier tier, Footprint moved) {
        if (anyNeighbour(probe, moved.bounds(), 0, set, chunk, (other, at) -> true, slot -> moved.clashes(slot.footprint())))
            return false;

        // Lower-ranked neighbours that move look out for us. Higher-ranked ones do not, so we look out for them.
        return !anyNeighbour(probe, moved.bounds(), MOVE_CHUNKS, set, chunk, (other, at) -> mayOutrank(other, at, set, chunk, tier), slot -> {
            if (!outranks(slot, set, chunk, tier) || !near(slot.footprint().bounds(), moved.bounds(), MOVE_CHUNKS * 16))
                return false;

            var theirs = candidates.get(new Key(slot.set(), slot.chunk().toLong()));
            if (theirs == null || theirs.isEmpty())
                return false;

            var resolution = resolve(probe, slot.set(), slot.chunk(), theirs.get());

            return resolution.outcome() == Outcome.MOVE && moved.clashes(resolution.moved());
        });
    }

    /** True as soon as one neighbour that could reach {@code area} passes both tests. The first is asked before generating it. */
    private boolean anyNeighbour(StructureProbe probe, BoundingBox area, int extra, int ownSet, ChunkPos ownChunk,
            java.util.function.BiPredicate<Integer, ChunkPos> worthIt, Predicate<Slot> test) {
        var reach = REFERENCE_CHUNKS + extra;
        var minX = (area.minX() >> 4) - reach;
        var maxX = (area.maxX() >> 4) + reach;
        var minZ = (area.minZ() >> 4) - reach;
        var maxZ = (area.maxZ() >> 4) + reach;

        for (int set = 0; set < sets.size(); set++) {
            if (sets.get(set).scenery())
                continue;

            for (var at : startChunks(set, minX, minZ, maxX, maxZ)) {
                if ((set == ownSet && at.equals(ownChunk)) || !worthIt.test(set, at))
                    continue;

                var candidate = candidate(probe, set, at);
                if (candidate.isEmpty() || candidate.get().footprint().decoration())
                    continue;

                if (test.test(new Slot(set, at, candidate.get().footprint())))
                    return true;
            }
        }

        return false;
    }

    /** Whether a start of {@code other} at {@code at} could rank above ours, judged from what is known without generating it. */
    private boolean mayOutrank(int other, ChunkPos at, int set, ChunkPos chunk, Footprint.Tier tier) {
        var surface = sets.get(other).surface();
        if (tier == Footprint.Tier.UNDERGROUND)
            return surface || hashBeats(other, at, set, chunk);

        return surface && (tier == Footprint.Tier.SMALL || hashBeats(other, at, set, chunk));
    }

    private boolean outranks(Slot slot, int set, ChunkPos chunk, Footprint.Tier tier) {
        var theirs = slot.footprint().tier();
        if (theirs != tier)
            return theirs.ordinal() < tier.ordinal();

        return hashBeats(slot.set(), slot.chunk(), set, chunk);
    }

    private boolean hashBeats(int other, ChunkPos at, int set, ChunkPos chunk) {
        var compared = Long.compareUnsigned(mix(sets.get(other).salt() ^ at.toLong()), mix(sets.get(set).salt() ^ chunk.toLong()));
        if (compared != 0)
            return compared < 0;

        var byId = sets.get(other).id().compareTo(sets.get(set).id());

        return byId != 0 ? byId < 0 : at.toLong() < chunk.toLong();
    }

    private List<ChunkPos> startChunks(int set, int minX, int minZ, int maxX, int maxZ) {
        var placement = sets.get(set).set().placement();
        var found = new ArrayList<ChunkPos>();

        // Grid placement names its one candidate chunk per cell. Anything else gets asked chunk by chunk, once per tile.
        if (sets.get(set).grid()) {
            var spread = (RandomSpreadStructurePlacement) placement;
            var spacing = Math.max(1, spread.spacing());
            var seen = new HashSet<Long>();
            for (int x = Math.floorDiv(minX, spacing); x <= Math.floorDiv(maxX, spacing); x++) {
                for (int z = Math.floorDiv(minZ, spacing); z <= Math.floorDiv(maxZ, spacing); z++) {
                    var at = spread.getPotentialStructureChunk(state.getLevelSeed(), x * spacing, z * spacing);
                    if (at.x >= minX && at.x <= maxX && at.z >= minZ && at.z <= maxZ && seen.add(at.toLong())
                            && placement.isStructureChunk(state, at.x, at.z))
                        found.add(at);
                }
            }

            return found;
        }

        for (int tileX = minX >> TILE_BITS; tileX <= maxX >> TILE_BITS; tileX++) {
            for (int tileZ = minZ >> TILE_BITS; tileZ <= maxZ >> TILE_BITS; tileZ++) {
                for (var packed : tile(set, placement, tileX, tileZ)) {
                    var at = new ChunkPos(packed);
                    if (at.x >= minX && at.x <= maxX && at.z >= minZ && at.z <= maxZ)
                        found.add(at);
                }
            }
        }

        return found;
    }

    private long[] tile(int set, StructurePlacement placement, int tileX, int tileZ) {
        var key = new Key(set, ChunkPos.asLong(tileX, tileZ));
        var known = tiles.get(key);
        if (known != null)
            return known;

        var found = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int x = tileX << TILE_BITS; x < (tileX + 1) << TILE_BITS; x++) {
            for (int z = tileZ << TILE_BITS; z < (tileZ + 1) << TILE_BITS; z++) {
                if (placement.isStructureChunk(state, x, z))
                    found.add(ChunkPos.asLong(x, z));
            }
        }

        var array = found.toLongArray();
        tiles.put(key, array);

        return array;
    }

    /** What a set puts at a chunk its placement picked: the same weighted tries {@code createStructures} makes. */
    private Optional<Candidate> candidate(StructureProbe probe, int set, ChunkPos at) {
        var key = new Key(set, at.toLong());
        var known = candidates.get(key);
        if (known != null)
            return known;

        var result = Optional.<Candidate>empty();
        var entries = new ArrayList<>(sets.get(set).set().structures());
        var random = new WorldgenRandom(new LegacyRandomSource(0L));
        random.setLargeFeatureSeed(state.getLevelSeed(), at.x, at.z);
        var total = 0;
        for (var entry : entries)
            total += entry.weight();

        var only = entries.size() == 1;
        while (!entries.isEmpty()) {
            var index = 0;
            if (!only) {
                var pick = random.nextInt(total);
                for (var entry : entries) {
                    pick -= entry.weight();
                    if (pick < 0)
                        break;

                    index++;
                }
            }

            var entry = entries.remove(index);
            var start = generate(probe, entry, at);
            if (start != null) {
                ahead.put(new Ahead(entry.structure().value(), at.toLong()), start);
                result = Optional.of(new Candidate(entry, Footprint.of(start)));
                break;
            }

            total -= entry.weight();
        }

        candidates.put(key, result);

        return result;
    }

    private StructureStart generate(StructureProbe probe, StructureSet.StructureSelectionEntry entry, ChunkPos at) {
        probes.increment();
        try {
            return StructureOverlap.generate(probe, entry, at);
        } catch (RuntimeException e) {
            var name = entry.structure().unwrapKey().map(key -> key.location().toString()).orElse("?");
            if (broken.add(name))
                LOG.warn("Structure overlap: could not look ahead at {} in chunk {}; it is not counted as a neighbour", name, at, e);

            return null;
        }
    }

    private boolean inRange(BoundingBox box, ChunkPos holder) {
        return (box.minX() - referenceMargin) >> 4 >= holder.x - REFERENCE_CHUNKS
                && (box.maxX() + referenceMargin) >> 4 <= holder.x + REFERENCE_CHUNKS
                && (box.minZ() - referenceMargin) >> 4 >= holder.z - REFERENCE_CHUNKS
                && (box.maxZ() + referenceMargin) >> 4 <= holder.z + REFERENCE_CHUNKS;
    }

    private static boolean near(BoundingBox a, BoundingBox b, int distance) {
        return a.intersects(b.minX() - distance, b.minZ() - distance, b.maxX() + distance, b.maxZ() + distance);
    }

    /** Everything cached can be worked out again from the seed, so dropping it all only costs time. */
    private void trim() {
        if (ahead.size() > AHEAD_LIMIT)
            ahead.clear();

        if (candidates.size() > CACHE_LIMIT || tiles.size() > CACHE_LIMIT) {
            candidates.clear();
            resolutions.clear();
            tiles.clear();
        }
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;

        return value ^ (value >>> 31);
    }
}
