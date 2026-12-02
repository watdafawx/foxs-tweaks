package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.MekmmWindCheck;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mekanism-MoreMachine 1.4.2 and older: replaces the all-blocks scan in the Large Wind Generator's
 * {@code checkSameBlockNearby} with a block entity scan. Switches itself off for mekmm 1.4.3 and newer, which
 * already do that.
 */
@Pseudo
@Mixin(targets = "com.jerry.meklg.common.tile.generator.TileEntityLargeWindGenerator", remap = false)
public abstract class MekmmLargeWindGeneratorMixin extends BlockEntity {
    /** Never called: only here so the mixin can extend BlockEntity and reach {@code level} and the position. */
    protected MekmmLargeWindGeneratorMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "checkSameBlockNearby", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$blockEntityScan(CallbackInfoReturnable<Boolean> cir) {
        if (!MekmmWindCheck.enabled()) {
            return;
        }
        if (this.level == null) {
            cir.setReturnValue(false);
            return;
        }
        // CHUNK_RADIUS is 2 in 1.4.2 (5x5 chunks)
        cir.setReturnValue(MekmmWindCheck.otherNearby(this, this.level, 2));
    }
}
