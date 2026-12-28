package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.watdafawx.foxstweaks.wires.engine.WireSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.SignalGetter;

/**
 * A redstone wire powers the block at its end. Whoever wants to know whether it is powered asks the block beside it, and names the
 * direction from itself to that one: so the one who asks is on the other side. {@code hasNeighborSignal} and the like all end here.
 */
@Mixin(SignalGetter.class)
public interface SignalGetterWireMixin {
    @ModifyReturnValue(method = "getSignal", at = @At("RETURN"))
    private int foxstweaks$wirePower(int signal, BlockPos pos, Direction direction) {
        return signal >= 15 ? signal : Math.max(signal, WireSignals.at((SignalGetter) this, pos.relative(direction.getOpposite())));
    }
}
