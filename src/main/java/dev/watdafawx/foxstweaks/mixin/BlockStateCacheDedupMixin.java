package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.mem.VoxelShapeDedup;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BlockBehaviour.BlockStateBase.class, priority = 1200)
public abstract class BlockStateCacheDedupMixin {
    @Inject(method = "initCache", at = @At("TAIL"))
    private void foxstweaks$dedupBlockStateCache(CallbackInfo ci) {
        if (VoxelShapeDedup.isActive()) {
            VoxelShapeDedup.dedupStateCache((BlockBehaviour.BlockStateBase) (Object) this);
        }
    }
}
