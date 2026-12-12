package dev.watdafawx.foxstweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.seibel.distanthorizons.core.wrapperInterfaces.chunk.IChunkWrapper;
import dev.watdafawx.foxstweaks.client.DhRefreshQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * DH drops an update whose chunk hash matches the stored one. That hash only samples every second block or fewer, plus
 * each column's top block, so a floor removed under a roof looks unchanged. Chunks we saw change must not be dropped.
 * The altered value is only used for that comparison; DH stores the real hash when it builds the LOD.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager", remap = false)
public class DhUnchangedChunkMixin {
    @ModifyExpressionValue(method = "processQueuedChunkPreUpdate", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/chunk/IChunkWrapper;getBlockBiomeHashCode()I"))
    private int foxstweaks$keepChanged(int hash, @Local IChunkWrapper chunk) {
        var pos = chunk.getChunkPos();
        // hash + 1 differs from the stored hash in the one case that matters: when the real one equals it.
        return DhRefreshQueue.consumeForced(pos.getX(), pos.getZ()) ? hash + 1 : hash;
    }
}
