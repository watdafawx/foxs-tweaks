package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.watdafawx.foxstweaks.client.RainShieldClient;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

/**
 * Rain Shield, client side: columns inside a shielded box get "no precipitation", so no falling rain or snow is drawn there and
 * no rain splash or sound comes from it. Looking in at a shield from outside shows a clear area; from inside, the level mixin
 * has already zeroed the rain level.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererRainShieldMixin {
    private static final String PRECIPITATION = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;";

    @WrapOperation(method = {"renderSnowAndRain", "tickRain"}, at = @At(value = "INVOKE", target = PRECIPITATION))
    private Biome.Precipitation foxstweaks$shieldColumn(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        if (RainShieldClient.columnBlocked(pos))
            return Biome.Precipitation.NONE;
        return original.call(biome, pos);
    }
}
