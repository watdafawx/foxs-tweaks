package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.HolderSet;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.structures.MovedStart;
import dev.watdafawx.foxstweaks.structures.StructureOverlap;

/**
 * Headless check of the structure overlap fix in a new vanilla world with moving on: nothing clashes, something was
 * moved, moved starts are referenced, saved and found by /locate. Writes
 * {@code foxstweaks-structure-overlap-check.txt}. {@code build.bat runStructureOverlapCheck}.
 */
public final class StructureOverlapCheck {
    private static final int RADIUS = 48;

    private record Found(ChunkPos holder, StructureStart start) {
        private int width() {
            return Math.max(start.getBoundingBox().getXSpan(), start.getBoundingBox().getZSpan());
        }

        private boolean decoration() {
            return start.getPieces().size() == 1 && width() <= 4;
        }
    }

    private StructureOverlapCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> Config.STRUCTURE_OVERLAP_MOVING.set(true));
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> run(event.getServer()));
    }

    private static void run(MinecraftServer server) {
        var report = new CheckReport("Structure overlap check");
        try {
            check(server.overworld(), report);
        } catch (RuntimeException e) {
            report.check("check ran to the end", false, e.toString());
        }

        report.write(Path.of("foxstweaks-structure-overlap-check.txt"));
        server.halt(false);
    }

    private static void check(ServerLevel level, CheckReport report) {
        report.check("on in a new world", StructureOverlap.isActive(), "off");

        var found = new ArrayList<Found>();
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                var chunk = level.getChunk(x, z, ChunkStatus.STRUCTURE_STARTS, true);
                for (var start : chunk.getAllStarts().values()) {
                    if (start.isValid())
                        found.add(new Found(chunk.getPos(), start));
                }
            }
        }

        report.info(found.size() + " starts, " + StructureOverlap.stats());
        report.check("structures generate", found.size() > 30, found.size() + " starts");
        report.check("something was moved", StructureOverlap.movedCount() > 0, StructureOverlap.stats());
        report.check("nothing clashes", clashes(found).isEmpty(), String.join("; ", clashes(found)));

        var moved = found.stream().filter(f -> {
            var mark = (MovedStart) (Object) f.start();
            return mark.foxstweaks$movedX() != 0 || mark.foxstweaks$movedZ() != 0;
        }).toList();
        report.info(moved.size() + " moved starts in the area");
        report.check("a moved start is in the area", !moved.isEmpty(), "none");

        for (var f : moved) {
            var name = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(f.start().getStructure()) + " held at " + f.holder();
            checkRange(report, name, f);
            checkReferences(level, report, name, f);
            checkSaved(level, report, name, f);
        }

        if (!moved.isEmpty())
            checkLocate(level, report, moved.getFirst());
    }

    /** Piece against piece, 64 shared blocks: worked out here rather than by the code under test. */
    private static List<String> clashes(List<Found> found) {
        var real = found.stream().filter(f -> !f.decoration()).toList();
        var result = new ArrayList<String>();
        for (int i = 0; i < real.size(); i++) {
            for (int j = i + 1; j < real.size(); j++) {
                if (!real.get(i).start().getBoundingBox().intersects(real.get(j).start().getBoundingBox()))
                    continue;

                long volume = 0;
                for (StructurePiece a : real.get(i).start().getPieces()) {
                    for (StructurePiece b : real.get(j).start().getPieces())
                        volume += shared(a.getBoundingBox(), b.getBoundingBox());
                }

                if (volume >= 64)
                    result.add(real.get(i).holder() + "/" + real.get(j).holder() + " share " + volume);
            }
        }

        return result;
    }

    private static long shared(BoundingBox a, BoundingBox b) {
        long x = Math.min(a.maxX(), b.maxX()) - Math.max(a.minX(), b.minX()) + 1;
        long y = Math.min(a.maxY(), b.maxY()) - Math.max(a.minY(), b.minY()) + 1;
        long z = Math.min(a.maxZ(), b.maxZ()) - Math.max(a.minZ(), b.minZ()) + 1;

        return x > 0 && y > 0 && z > 0 ? x * y * z : 0;
    }

    private static void checkRange(CheckReport report, String name, Found f) {
        var box = f.start().getBoundingBox();
        var holder = f.holder();
        var ok = (box.minX() >> 4) >= holder.x - 8 && (box.maxX() >> 4) <= holder.x + 8
                && (box.minZ() >> 4) >= holder.z - 8 && (box.maxZ() >> 4) <= holder.z + 8;
        report.check(name + " is within reach of its chunk", ok, box.toString());
    }

    private static void checkReferences(ServerLevel level, CheckReport report, String name, Found f) {
        var box = f.start().getPieces().getFirst().getBoundingBox();
        var at = new ChunkPos(SectionPos.blockToSectionCoord(box.getCenter().getX()), SectionPos.blockToSectionCoord(box.getCenter().getZ()));
        var chunk = level.getChunk(at.x, at.z, ChunkStatus.STRUCTURE_REFERENCES, true);
        report.check(name + " is referenced where it stands", chunk.getReferencesForStructure(f.start().getStructure()).contains(f.holder().toLong()),
                "no reference in " + at);
    }

    private static void checkSaved(ServerLevel level, CheckReport report, String name, Found f) {
        var context = StructurePieceSerializationContext.fromLevel(level);
        var loaded = StructureStart.loadStaticStart(context, f.start().createTag(context, f.holder()), level.getSeed());
        var before = (MovedStart) (Object) f.start();
        var after = (MovedStart) (Object) loaded;
        report.check(name + " keeps its offset when saved", loaded != null && after.foxstweaks$movedX() == before.foxstweaks$movedX()
                && after.foxstweaks$movedZ() == before.foxstweaks$movedZ() && loaded.getBoundingBox().equals(f.start().getBoundingBox()),
                "lost");
    }

    private static void checkLocate(ServerLevel level, CheckReport report, Found f) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = registry.wrapAsHolder(f.start().getStructure());
        var from = f.start().getBoundingBox().getCenter();
        var result = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), from, 20, false);
        var mark = (MovedStart) (Object) f.start();
        var wantX = f.holder().getMinBlockX() + mark.foxstweaks$movedX() * 16;
        var wantZ = f.holder().getMinBlockZ() + mark.foxstweaks$movedZ() * 16;
        var ok = result != null && result.getFirst().getX() >> 4 == wantX >> 4 && result.getFirst().getZ() >> 4 == wantZ >> 4;
        report.check("/locate points at a moved structure", ok,
                "got " + (result == null ? "nothing" : result.getFirst()) + ", expected chunk at " + wantX + " " + wantZ);
    }
}
