package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.watdafawx.foxstweaks.wires.engine.WireSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedStoneWireBlock;

/**
 * Dust gets the power of a redstone wire from {@link SignalGetterWireMixin} already. Lithium and its ports answer this method themselves,
 * without asking there: hence late, after theirs.
 */
@Mixin(value = RedStoneWireBlock.class, priority = 1500)
public abstract class RedStoneWireBlockWireMixin {
    @ModifyReturnValue(method = "calculateTargetStrength", at = @At("RETURN"))
    private int foxstweaks$wirePower(int strength, Level level, BlockPos pos) {
        return Math.max(strength, WireSignals.at(level, pos));
    }
}
