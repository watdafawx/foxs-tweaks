package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.DhRefreshQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side block changes: server updates, explosions and the player's own all come through here, chunk loads do
 * not. Property-only changes (redstone, lit furnaces) are ignored: they do not show at LOD distance.
 */
@Mixin(LevelChunk.class)
public class LevelChunkDhRefreshMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void foxstweaks$dhRefresh(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> cir) {
        var old = cir.getReturnValue();
        if (old != null && old.getBlock() != state.getBlock())
            DhRefreshQueue.blockChanged((LevelChunk) (Object) this);
    }
}
