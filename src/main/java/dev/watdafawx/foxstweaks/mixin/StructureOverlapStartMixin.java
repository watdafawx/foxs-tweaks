package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import dev.watdafawx.foxstweaks.structures.MovedStart;

/** Saves how far the structure overlap fix moved a start. */
@Mixin(StructureStart.class)
public abstract class StructureOverlapStartMixin implements MovedStart {
    @Unique
    private static final String FOXSTWEAKS$TAG = "foxstweaksMoved";

    @Unique
    private int foxstweaks$movedX;

    @Unique
    private int foxstweaks$movedZ;

    @Override
    public void foxstweaks$setMoved(int chunksX, int chunksZ) {
        foxstweaks$movedX = chunksX;
        foxstweaks$movedZ = chunksZ;
    }

    @Override
    public int foxstweaks$movedX() {
        return foxstweaks$movedX;
    }

    @Override
    public int foxstweaks$movedZ() {
        return foxstweaks$movedZ;
    }

    @Inject(method = "createTag", at = @At("RETURN"))
    private void foxstweaks$save(StructurePieceSerializationContext context, ChunkPos pos, CallbackInfoReturnable<CompoundTag> callback) {
        if (foxstweaks$movedX != 0 || foxstweaks$movedZ != 0)
            callback.getReturnValue().putIntArray(FOXSTWEAKS$TAG, new int[]{foxstweaks$movedX, foxstweaks$movedZ});
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"))
    private static void foxstweaks$load(StructurePieceSerializationContext context, CompoundTag tag, long seed,
            CallbackInfoReturnable<StructureStart> callback) {
        var moved = tag.getIntArray(FOXSTWEAKS$TAG);
        var start = callback.getReturnValue();
        if (moved.length == 2 && start != null)
            ((MovedStart) (Object) start).foxstweaks$setMoved(moved[0], moved[1]);
    }
}
