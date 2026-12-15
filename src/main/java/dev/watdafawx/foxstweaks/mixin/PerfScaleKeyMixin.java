package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.PerfOverlayMover;
import dev.watdafawx.foxstweaks.perf.ClientPerfTracker;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts {@code +} ({@code =} / Numpad {@code +}), {@code -} (and Numpad {@code -}), and
 * {@code 0} (reset to Game scale) at {@link KeyboardHandler#keyPress} while the Tab performance
 * overlay is visible in-world, so vanilla and other mods' keybinds never see them.
 */
@Mixin(value = KeyboardHandler.class, priority = 900)
public abstract class PerfScaleKeyMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$interceptPerfScaleKeys(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (window != this.minecraft.getWindow().getWindow()) return;
        if (this.minecraft.player == null || this.minecraft.screen != null) return;
        if (!ClientPerfTracker.isTabOverlayVisible()) return;

        int delta;
        boolean reset = false;
        if (key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD) {
            delta = 1;
        } else if (key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) {
            delta = -1;
        } else if (key == GLFW.GLFW_KEY_0 || key == GLFW.GLFW_KEY_KP_0) {
            delta = 0;
            reset = true;
        } else {
            return;
        }

        if (action == GLFW.GLFW_PRESS) {
            if (reset) {
                PerfOverlayMover.resetScale();
            } else {
                PerfOverlayMover.stepScale(delta);
            }
        }
        // Cancel PRESS, REPEAT, and RELEASE so no KeyMapping or InputEvent.Key ever fires.
        ci.cancel();
    }
}
