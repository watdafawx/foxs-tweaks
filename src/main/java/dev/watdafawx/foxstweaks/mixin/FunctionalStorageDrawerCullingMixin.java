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
 * Skips Functional Storage item/compacting/ender drawer display rendering ({@code BaseDrawerRenderer#render})
 * when the drawer is outside the active camera frustum or its display face points away from the active camera.
 * Targeted by string with {@code require = 0} so Functional Storage stays completely optional.
 */
@Mixin(targets = "com.buuz135.functionalstorage.client.BaseDrawerRenderer", remap = false)
public abstract class FunctionalStorageDrawerCullingMixin {
    @Inject(
            method = "render(Lcom/buuz135/functionalstorage/block/tile/ControllableDrawerTile;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void foxstweaks$cullDrawerDisplay(@Coerce BlockEntity tile, float partialTicks, PoseStack poseStack,
                                              MultiBufferSource buffer, int light, int overlay, CallbackInfo ci) {
        if (DrawerDisplayCulling.shouldSkip(tile)) {
            ci.cancel();
        }
    }
}
