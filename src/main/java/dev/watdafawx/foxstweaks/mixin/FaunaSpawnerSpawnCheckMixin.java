package dev.watdafawx.foxstweaks.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.watdafawx.foxstweaks.compat.FaunaSpawnCheck;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Asks the spawn position check before Fauna Engine adds a creature, at the point vanilla does: placed,
 * not yet finalized. See {@link FaunaSpawnCheck}.
 */
@Pseudo
@Mixin(targets = "net.magister.liberanimalium.spawn.FaunaSpawner", remap = false)
public class FaunaSpawnerSpawnCheckMixin {
    @Inject(method = "spawnOne", cancellable = true, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/magister/liberanimalium/compat/Entities;finalizeSpawn("
                    + "Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/level/ServerLevelAccessor;"
                    + "Lnet/minecraft/world/DifficultyInstance;Lnet/minecraft/world/entity/MobSpawnType;)"
                    + "Lnet/minecraft/world/entity/SpawnGroupData;"))
    private static void foxstweaks$positionCheck(CallbackInfoReturnable<Boolean> cir, @Local Mob mob) {
        if (FaunaSpawnCheck.denied(mob, (ServerLevel) mob.level())) {
            mob.discard();
            cir.setReturnValue(false);
        }
    }
}
