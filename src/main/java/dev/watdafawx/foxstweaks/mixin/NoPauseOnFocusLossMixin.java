package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.client.Minecraft;

/**
 * {@code noPauseOnFocusLoss}: stops the pause menu opening because the window lost focus. GameRenderer#render calls
 * {@code pauseGame} for that while the window is inactive, and every other caller (Esc, F3+Esc) runs with the window
 * active, so cancelling only while inactive leaves them alone. Cancelling the call, instead of flipping the player's
 * {@code pauseOnLostFocus} option, keeps their vanilla setting untouched. Client section; {@code require = 0} so a
 * changed Minecraft drops the feature instead of crashing.
 */
@Mixin(Minecraft.class)
public abstract class NoPauseOnFocusLossMixin {
    @Inject(method = "pauseGame", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$noPauseOnFocusLoss(boolean pauseOnly, CallbackInfo ci) {
        try {
            Minecraft self = (Minecraft) (Object) this;
            if (!self.isWindowActive() && Config.enabled(Config.NO_PAUSE_ON_FOCUS_LOSS)) {
                ci.cancel();
            }
        } catch (RuntimeException e) {
            // Never let this feature break pausing: fall through to vanilla.
        }
    }
}
