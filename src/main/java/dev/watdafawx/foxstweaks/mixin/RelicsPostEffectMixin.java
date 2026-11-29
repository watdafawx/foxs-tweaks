package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.relics.client.RelicVisuals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Suppresses Relics' full-screen post-processing shaders when hidden globally or on the owning relic.
 */
@Pseudo
@Mixin(targets = {
        "it.hurts.sskirillss.relics.client.post_effects.SevenDeadlySinsPostEffect",
        "it.hurts.sskirillss.relics.client.post_effects.GlitchPostEffect",
        "it.hurts.sskirillss.relics.client.post_effects.EntityGlitchPostEffect",
        "it.hurts.sskirillss.relics.client.post_effects.ChromaticAberrationPostEffect",
        "it.hurts.sskirillss.relics.client.post_effects.LensPostEffect"
}, remap = false)
public abstract class RelicsPostEffectMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$hidePostEffect(CallbackInfoReturnable<Boolean> cir) {
        if (RelicVisuals.shouldHidePostEffect(this)) {
            cir.setReturnValue(false);
        }
    }
}
