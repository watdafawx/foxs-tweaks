package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.watdafawx.foxstweaks.spawnward.RainShields;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Rain Shield, server side.
 * <ul>
 * <li>Thunderstorm lightning is gated by {@code isRainingAt(target)}, which a shield answers "no", so a shield that stops rain
 * would stop lightning too. This puts the choice back: the question is asked with the shields bypassed, and lightning is refused
 * only by a shield that is set to stop it.</li>
 * <li>{@code tickPrecipitation} (snow layers, ice, cauldrons filling) does nothing under a shield.</li>
 * </ul>
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelRainShieldMixin {
    @WrapOperation(method = "tickChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;isRainingAt(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean foxstweaks$lightningChoice(ServerLevel level, BlockPos pos, Operation<Boolean> original) {
        if (!RainShields.any(level))
            return original.call(level, pos);
        boolean raining;
        RainShields.bypass = true;
        try {
            raining = original.call(level, pos);
        } finally {
            RainShields.bypass = false;
        }
        return raining && !RainShields.blocksLightning(level, pos);
    }

    @Inject(method = "tickPrecipitation", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$noSnowOrIceUnderShield(BlockPos pos, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (!RainShields.any(level))
            return;
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos);
        if (RainShields.blocksRain(level, top))
            ci.cancel();
    }
}
