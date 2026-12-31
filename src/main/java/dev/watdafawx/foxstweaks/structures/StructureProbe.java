package dev.watdafawx.foxstweaks.structures;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/** What {@code ChunkGenerator#tryGenerateStructure} was called with, so it can be called again for another chunk. */
public record StructureProbe(ChunkGenerator generator, StructureManager structures, RegistryAccess registries, RandomState random,
        StructureTemplateManager templates, long seed, ChunkAccess chunk, SectionPos section) {
    /** The mixin's way in to {@code tryGenerateStructure}. */
    public interface Invoker {
        boolean foxstweaks$tryGenerate(StructureSet.StructureSelectionEntry entry, StructureManager structures, RegistryAccess registries,
                RandomState random, StructureTemplateManager templates, long seed, ChunkAccess chunk, ChunkPos pos, SectionPos section);
    }
}
