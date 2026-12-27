package dev.watdafawx.foxstweaks.mixin;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;

/**
 * Hands the game's menu blur to {@link FoxKit}, which frosts the world behind our glass screens as strongly as their Blur slider
 * says, and keeps vanilla from blurring it a second time.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererBlurMixin implements FoxKit.BlurSource {
    @Shadow
    @Nullable
    private PostChain blurEffect;

    @Override
    public @Nullable PostChain foxstweaks$blurEffect() {
        return blurEffect;
    }

    @Inject(method = "processBlurEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$ownBlur(float partialTick, CallbackInfo ci) {
        if (FoxKit.ownsBlur())
            ci.cancel();
    }
}
