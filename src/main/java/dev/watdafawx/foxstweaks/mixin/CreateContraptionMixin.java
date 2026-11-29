package dev.watdafawx.foxstweaks.mixin;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.watdafawx.foxstweaks.compat.CreateHologramCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks Create's contraption lifecycle so holograms placed on a contraption are automatically
 * captured on assembly and baked back to world coordinates on disassembly.
 */
@Mixin(targets = "com.simibubi.create.content.contraptions.Contraption", remap = false)
public abstract class CreateContraptionMixin {
    @Shadow
    public boolean disassembled;

    @Inject(method = "removeBlocksFromWorld", at = @At("HEAD"))
    private void foxstweaks$captureHologramsOnAssemble(Level world, BlockPos offset, CallbackInfo ci) {
        if (world instanceof ServerLevel serverLevel) {
            CreateHologramCompat.onAssemble(serverLevel, (Contraption) (Object) this, offset);
        }
    }

    @Inject(method = "onEntityCreated", at = @At("TAIL"))
    private void foxstweaks$bindCapturedHolograms(AbstractContraptionEntity entity, CallbackInfo ci) {
        CreateHologramCompat.onEntityCreated((Contraption) (Object) this, entity);
    }

    @Inject(method = "addBlocksToWorld", at = @At("HEAD"))
    private void foxstweaks$releaseHologramsOnDisassemble(Level world, StructureTransform transform, CallbackInfo ci) {
        if (!this.disassembled && world instanceof ServerLevel serverLevel) {
            CreateHologramCompat.onDisassemble(serverLevel, (Contraption) (Object) this, transform);
        }
    }
}
