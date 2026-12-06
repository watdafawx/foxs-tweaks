package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.watdafawx.foxstweaks.entitymon.EntityMonitor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

/**
 * Times server-side block entity ticks in {@link Level#tickBlockEntities()} for the Tick Monitor, only while
 * someone has the screen open. Costs one volatile read when closed; {@code require = 0} and {@code try / finally}
 * so exceptions from modded block entities propagate untouched.
 */
@Mixin(Level.class)
public abstract class LevelBlockEntityTimeMixin {

    @WrapOperation(
            method = "tickBlockEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"),
            require = 0)
    private void foxstweaks$timeBlockEntityTick(TickingBlockEntity ticker, Operation<Void> original) {
        if (!EntityMonitor.active || !((Object) this instanceof ServerLevel sl)) {
            original.call(ticker);
            return;
        }

        long start = System.nanoTime();
        try {
            original.call(ticker);
        } finally {
            EntityMonitor.recordBlockEntity(sl, ticker, System.nanoTime() - start);
        }
    }
}
