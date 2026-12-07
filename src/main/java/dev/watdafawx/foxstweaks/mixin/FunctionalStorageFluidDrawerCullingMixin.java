package dev.watdafawx.foxstweaks.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.watdafawx.foxstweaks.client.compat.DrawerDisplayCulling;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Same active-camera frustum and conservative backface culling for Functional Storage's fluid drawers
 * ({@code FluidDrawerRenderer}, which implements {@code BlockEntityRenderer} directly instead of extending
 * {@code BaseDrawerRenderer}).
 */
@Mixin(targets = "com.buuz135.functionalstorage.client.FluidDrawerRenderer", remap = false)
public abstract class FunctionalStorageFluidDrawerCullingMixin {
    @Inject(
            method = "render(Lcom/buuz135/functionalstorage/block/tile/FluidDrawerTile;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void foxstweaks$cullFluidDrawerDisplay(@Coerce BlockEntity tile, float partialTicks, PoseStack poseStack,
                                                   MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        if (DrawerDisplayCulling.shouldSkip(tile)) {
            ci.cancel();
        }
    }
}
