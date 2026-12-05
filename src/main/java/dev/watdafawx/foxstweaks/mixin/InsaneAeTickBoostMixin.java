package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.InsaneAeBoost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * InsaneAE's acceleration cards speed most machines up by multiplying their progress, but a machine it has no
 * hook for only gets faster through {@code TickBoost.burst}: extra {@code tickingRequest} calls per grid tick.
 * {@code burst} runs those only for classes its private {@code lookup} accepts (Inscriber, Reaction Chamber).
 * This widens {@code lookup} with {@code insaneAeBoostClasses} (default: ExtendedAE Plus' Super Crystal Assembler).
 * {@code lookup} sits behind InsaneAE's per-class cache, so this costs nothing per tick.
 */
@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.upgrade.TickBoost", remap = false)
public abstract class InsaneAeTickBoostMixin {
    @Inject(method = "lookup(Ljava/lang/Class;)Z", at = @At("RETURN"), cancellable = true, require = 0)
    private static void foxstweaks$extraClasses(Class<?> type, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && InsaneAeBoost.listed(type)) {
            cir.setReturnValue(true);
        }
    }
}
