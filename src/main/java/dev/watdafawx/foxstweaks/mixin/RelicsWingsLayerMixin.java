package dev.watdafawx.foxstweaks.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.watdafawx.foxstweaks.relics.client.RelicVisuals;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides Relics' {@code WingsLayer} (glowing wings + halo rendered on players with the Immortality
 * effect from Ring of the Seven Deadly Sins) when hidden globally or on the worn ring.
 */
@Pseudo
@Mixin(targets = "it.hurts.sskirillss.relics.client.models.layers.WingsLayer", remap = false)
public abstract class RelicsWingsLayerMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$hideWings(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                      LivingEntity entity, float limbSwing, float limbSwingAmount,
                                      float partialTick, float ageInTicks, float netHeadYaw, float headPitch,
                                      CallbackInfo ci) {
        if (RelicVisuals.shouldHideWings(entity)) {
            ci.cancel();
        }
    }
}
