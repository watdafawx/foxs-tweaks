package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.watdafawx.foxstweaks.spawnward.RainShields;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Rain Shield, both sides. {@code isRainingAt} is what wets entities, waters crops, puts out fire and (on the server) gates
 * thunderstorm lightning; it says "no" under a shield. On the client the rain and thunder levels also read zero while the camera is
 * inside a shield, so the sky, fog, sound and the falling rain itself all go clear (the per-column hook in
 * {@code LevelRendererRainShieldMixin} covers looking at a shielded area from outside).
 */
@Mixin(Level.class)
public abstract class LevelRainShieldMixin {
    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$shieldRainingAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Level self = (Level) (Object) this;
        if (RainShields.bypass || !self.isRaining())
            return;
        if (RainShields.blocksRain(self, pos))
            cir.setReturnValue(false);
    }

    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void foxstweaks$clearRainLevel(float partial, CallbackInfoReturnable<Float> cir) {
        Level self = (Level) (Object) this;
        if (self.isClientSide && cir.getReturnValueF() > 0.0F && dev.watdafawx.foxstweaks.client.RainShieldClient.cameraInside())
            cir.setReturnValue(0.0F);
    }

    @Inject(method = "getThunderLevel", at = @At("RETURN"), cancellable = true)
    private void foxstweaks$clearThunderLevel(float partial, CallbackInfoReturnable<Float> cir) {
        Level self = (Level) (Object) this;
        if (self.isClientSide && cir.getReturnValueF() > 0.0F && dev.watdafawx.foxstweaks.client.RainShieldClient.cameraInside())
            cir.setReturnValue(0.0F);
    }
}
