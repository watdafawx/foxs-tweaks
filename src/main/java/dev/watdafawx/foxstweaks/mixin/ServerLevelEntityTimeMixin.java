package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.entitymon.EntityMonitor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Times every entity's tick for the Entity Monitor, only while someone has it open. Not re-entrant: passengers tick
 * through {@code tickPassenger}, inside their vehicle's call, so one start value is enough on the server thread.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelEntityTimeMixin {
    @Unique
    private static long foxstweaks$entityStart;

    @Inject(method = "tickNonPassenger", at = @At("HEAD"))
    private void foxstweaks$entityBegin(Entity entity, CallbackInfo ci) {
        foxstweaks$entityStart = EntityMonitor.active ? System.nanoTime() : 0L;
    }

    @Inject(method = "tickNonPassenger", at = @At("RETURN"))
    private void foxstweaks$entityEnd(Entity entity, CallbackInfo ci) {
        long start = foxstweaks$entityStart;

        if (start != 0L && EntityMonitor.active) {
            foxstweaks$entityStart = 0L;
            EntityMonitor.record((ServerLevel) (Object) this, entity, System.nanoTime() - start);
        }
    }
}
