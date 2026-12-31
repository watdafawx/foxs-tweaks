package dev.watdafawx.foxstweaks.mixin;

import java.util.function.Predicate;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.StructureAccess;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import dev.watdafawx.foxstweaks.structures.MovedStart;
import dev.watdafawx.foxstweaks.structures.StructureOverlap;
import dev.watdafawx.foxstweaks.structures.StructureProbe;

/**
 * Structure overlap fix. Only wraps: StructBlend redirects {@code Structure.generate} and {@code getBoundingBox} in these
 * methods and Overlapless redirects the store, so none of those may be redirected here.
 */
@Mixin(ChunkGenerator.class)
public abstract class StructureOverlapGeneratorMixin implements StructureProbe.Invoker {
    @Shadow
    private boolean tryGenerateStructure(StructureSet.StructureSelectionEntry entry, StructureManager structures, RegistryAccess registries,
            RandomState random, StructureTemplateManager templates, long seed, ChunkAccess chunk, ChunkPos pos, SectionPos section) {
        throw new AssertionError();
    }

    @Override
    public boolean foxstweaks$tryGenerate(StructureSet.StructureSelectionEntry entry, StructureManager structures, RegistryAccess registries,
            RandomState random, StructureTemplateManager templates, long seed, ChunkAccess chunk, ChunkPos pos, SectionPos section) {
        return tryGenerateStructure(entry, structures, registries, random, templates, seed, chunk, pos, section);
    }

    @WrapMethod(method = "createStructures")
    private void foxstweaks$rememberState(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures,
            ChunkAccess chunk, StructureTemplateManager templates, Operation<Void> original) {
        StructureOverlap.generating(state, () -> original.call(registries, state, structures, chunk, templates));
    }

    /** What was built while looking ahead has been through every check on this call, StructBlend's redirect included. */
    @WrapOperation(method = "tryGenerateStructure", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/Structure;generate(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;ILnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;"))
    private StructureStart foxstweaks$reuse(Structure structure, RegistryAccess registries, ChunkGenerator generator, BiomeSource biomes,
            RandomState random, StructureTemplateManager templates, long seed, ChunkPos pos, int references, LevelHeightAccessor heights,
            Predicate<Holder<Biome>> validBiome, Operation<StructureStart> original) {
        var built = StructureOverlap.builtAhead(structure, pos, references);

        return built != null ? built : original.call(structure, registries, generator, biomes, random, templates, seed, pos, references, heights, validBiome);
    }

    @WrapOperation(method = "tryGenerateStructure", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/StructureManager;setStartForStructure(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/levelgen/structure/Structure;Lnet/minecraft/world/level/levelgen/structure/StructureStart;Lnet/minecraft/world/level/chunk/StructureAccess;)V"))
    private void foxstweaks$yield(StructureManager manager, SectionPos section, Structure structure, StructureStart start, StructureAccess access,
            Operation<Void> original, @Local(argsOnly = true) StructureSet.StructureSelectionEntry entry,
            @Local(argsOnly = true) RegistryAccess registries, @Local(argsOnly = true) RandomState random,
            @Local(argsOnly = true) StructureTemplateManager templates, @Local(argsOnly = true) long seed,
            @Local(argsOnly = true) ChunkAccess chunk, @Local(argsOnly = true) ChunkPos pos) {
        var probe = new StructureProbe((ChunkGenerator) (Object) this, manager, registries, random, templates, seed, chunk, section);
        var stored = StructureOverlap.beforeStore(probe, entry, pos, section, start);
        if (stored != null)
            original.call(manager, section, structure, stored, access);
    }

    // ---- /locate and explorer maps ----

    /** "Present" without loading the chunk gives the unmoved position, so have it loaded and asked. */
    @WrapOperation(method = "getStructureGeneratingAt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/StructureManager;checkStructurePresence(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/levelgen/structure/Structure;Lnet/minecraft/world/level/levelgen/structure/placement/StructurePlacement;Z)Lnet/minecraft/world/level/levelgen/structure/StructureCheckResult;"))
    private static StructureCheckResult foxstweaks$loadIfMoved(StructureManager manager, ChunkPos pos, Structure structure,
            StructurePlacement placement, boolean skipKnown, Operation<StructureCheckResult> original) {
        var result = original.call(manager, pos, structure, placement, skipKnown);

        return result == StructureCheckResult.START_PRESENT && StructureOverlap.anyMoved() ? StructureCheckResult.CHUNK_LOAD_NEEDED : result;
    }

    @WrapOperation(method = "getStructureGeneratingAt", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/level/levelgen/structure/placement/StructurePlacement;getLocatePos(Lnet/minecraft/world/level/ChunkPos;)Lnet/minecraft/core/BlockPos;"))
    private static BlockPos foxstweaks$locateMoved(StructurePlacement placement, ChunkPos pos, Operation<BlockPos> original,
            @Local StructureStart start) {
        var at = original.call(placement, pos);
        var moved = (MovedStart) (Object) start;

        return at.offset(moved.foxstweaks$movedX() * 16, 0, moved.foxstweaks$movedZ() * 16);
    }
}
