package dev.watdafawx.foxstweaks.structures;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import dev.watdafawx.foxstweaks.Config;

/**
 * Keeps structures from generating into each other (see {@link OverlapResolver} for who yields).
 *
 * <p>Changes world generation. On for every world by default (generated chunks are never touched). Each world also
 * remembers whether it was new when this first saw it, for the AUTO mode. Stands down when another overlap mod is installed.
 */
public final class StructureOverlap {
    public enum Mode {
        AUTO, ON, OFF
    }

    private static final Logger LOG = LogUtils.getLogger();
    private static final String DATA = "foxstweaks_structure_overlap";
    private static final List<String> OVERLAP_MODS = List.of("overlapless", "structurify", "nostructureoverlap", "structurenooverlap");
    /** How much further StructBlend looks for a start's blocks than its box. */
    private static final int STRUCTBLEND_MARGIN = 31;

    private static final Map<ChunkGeneratorStructureState, OverlapResolver> RESOLVERS = new ConcurrentHashMap<>();
    private static final ThreadLocal<ChunkGeneratorStructureState> GENERATING = new ThreadLocal<>();
    private static final ThreadLocal<StructureStart[]> CAPTURE = new ThreadLocal<>();
    private static final LongAdder checked = new LongAdder();
    private static final LongAdder dropped = new LongAdder();
    private static final LongAdder moved = new LongAdder();
    private static final LongAdder nanos = new LongAdder();

    private static volatile boolean active;
    private static volatile boolean moving;
    private static volatile Memory memory;

    private StructureOverlap() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(StructureOverlap::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(StructureOverlap::onStopped);
    }

    /** True once a structure has been moved in this world, so /locate has to look. */
    public static boolean anyMoved() {
        var data = memory;

        return data != null && data.moved;
    }

    public static boolean isActive() {
        return active;
    }

    public static long movedCount() {
        return moved.sum();
    }

    public static String stats() {
        return checked.sum() + " starts checked, " + dropped.sum() + " dropped, " + moved.sum() + " moved, "
                + RESOLVERS.values().stream().mapToLong(r -> r.probes.sum()).sum() + " looked ahead, " + nanos.sum() / 1_000_000 + " ms";
    }

    /** Fires for the overworld before any chunk is generated, while a new world is not yet marked as set up. */
    private static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD)
            return;

        var fresh = !level.getServer().getWorldData().overworldData().isInitialized();
        memory = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(() -> {
            var created = new Memory(fresh, false);
            created.setDirty();
            return created;
        }, Memory::load, DataFixTypes.LEVEL), DATA);

        var mode = Config.STRUCTURE_OVERLAP_FIX.get();
        var wanted = mode == Mode.ON || (mode == Mode.AUTO && memory.newWorld);
        var other = wanted ? otherOverlapMod() : null;
        active = wanted && other == null;
        moving = active && Config.STRUCTURE_OVERLAP_MOVING.get();

        if (other != null)
            LOG.info("Structure overlap: off, {} already handles overlapping structures", other);
        else
            LOG.info("Structure overlap: {}{} (structureOverlapFix={}, this world counts as {})", active ? "on" : "off",
                    moving ? ", moving" : "", mode, memory.newWorld ? "new" : "existing");
    }

    private static void onStopped(ServerStoppedEvent event) {
        if (active)
            LOG.info("Structure overlap: {}", stats());

        checked.reset();
        dropped.reset();
        moved.reset();
        nanos.reset();
        RESOLVERS.clear();
        active = false;
        moving = false;
        memory = null;
    }

    private static String otherOverlapMod() {
        for (var id : OVERLAP_MODS) {
            if (ModList.get().isLoaded(id))
                return id;
        }

        return ModList.get().isLoaded("structureessentials") && essentialsKeepsDistance()
                ? "structureessentials (minimumStructureDistance)" : null;
    }

    /** Structure Essentials does many things; only its minimum distance setting overlaps with this. */
    private static boolean essentialsKeepsDistance() {
        var file = FMLPaths.CONFIGDIR.get().resolve("structureessentials.json");
        if (!Files.exists(file))
            return false;

        try (var reader = Files.newBufferedReader(file)) {
            return enabledDistance(JsonParser.parseReader(reader));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Structure overlap: could not read {}", file, e);
            return false;
        }
    }

    private static boolean enabledDistance(JsonElement element) {
        if (!element.isJsonObject())
            return false;

        for (var entry : element.getAsJsonObject().entrySet()) {
            var value = entry.getValue();
            if (entry.getKey().equals("minimumStructureDistance") && value.isJsonObject() && value.getAsJsonObject().has("enabled"))
                return value.getAsJsonObject().get("enabled").getAsBoolean();
            if (enabledDistance(value))
                return true;
        }

        return false;
    }

    // ---- called by the mixins ----

    public static void generating(ChunkGeneratorStructureState state, Runnable createStructures) {
        var before = GENERATING.get();
        GENERATING.set(state);
        try {
            createStructures.run();
        } finally {
            GENERATING.set(before);
        }
    }

    static StructureStart generate(StructureProbe probe, StructureSet.StructureSelectionEntry entry, ChunkPos at) {
        var holder = new StructureStart[1];
        var before = CAPTURE.get();
        CAPTURE.set(holder);
        try {
            ((StructureProbe.Invoker) probe.generator()).foxstweaks$tryGenerate(entry, probe.structures(), probe.registries(), probe.random(),
                    probe.templates(), probe.seed(), probe.chunk(), at, probe.section());
        } finally {
            CAPTURE.set(before);
        }

        return holder[0];
    }

    /** A start already built while looking ahead, for {@code tryGenerateStructure} to use instead of building it again. */
    public static StructureStart builtAhead(Structure structure, ChunkPos chunk, int references) {
        var state = GENERATING.get();
        if (!active || state == null || CAPTURE.get() != null)
            return null;

        var resolver = RESOLVERS.get(state);

        return resolver == null ? null : resolver.take(structure, chunk, references);
    }

    /**
     * {@code tryGenerateStructure} is about to store {@code start}. Returns what to store instead: the same start, a moved
     * one, or null to store nothing. A look-ahead only takes note of it.
     */
    public static StructureStart beforeStore(StructureProbe probe, StructureSet.StructureSelectionEntry entry, ChunkPos chunk,
            SectionPos section, StructureStart start) {
        var capture = CAPTURE.get();
        if (capture != null) {
            capture[0] = start;
            return null;
        }

        var state = GENERATING.get();
        if (!active || state == null)
            return start;

        var began = System.nanoTime();
        var resolver = RESOLVERS.computeIfAbsent(state, s -> new OverlapResolver(s, moving, ModList.get().isLoaded("structblend") ? STRUCTBLEND_MARGIN : 0));
        var resolution = resolver.resolve(probe, entry, chunk, start);
        checked.increment();

        var result = start;
        if (resolution.outcome() == OverlapResolver.Outcome.DROP) {
            dropped.increment();
            result = null;
        } else if (resolution.outcome() == OverlapResolver.Outcome.MOVE) {
            var elsewhere = generate(probe, entry, new ChunkPos(chunk.x + resolution.chunksX(), chunk.z + resolution.chunksZ()));
            if (elsewhere == null) {
                dropped.increment();
                result = null;
            } else {
                // Held by its own chunk, as a reload would read it; the offset is what /locate needs
                result = new StructureStart(start.getStructure(), chunk, start.getReferences(), new PiecesContainer(new ArrayList<>(elsewhere.getPieces())));
                ((MovedStart) (Object) result).foxstweaks$setMoved(resolution.chunksX(), resolution.chunksZ());
                moved.increment();
                var data = memory;
                if (data != null && !data.moved) {
                    data.moved = true;
                    data.setDirty();
                }
            }
        }

        nanos.add(System.nanoTime() - began);

        return result;
    }

    private static final class Memory extends SavedData {
        private final boolean newWorld;
        private volatile boolean moved;

        private Memory(boolean newWorld, boolean moved) {
            this.newWorld = newWorld;
            this.moved = moved;
        }

        private static Memory load(CompoundTag tag, HolderLookup.Provider registries) {
            return new Memory(tag.getBoolean("newWorld"), tag.getBoolean("moved"));
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putBoolean("newWorld", newWorld);
            tag.putBoolean("moved", moved);
            return tag;
        }
    }
}
