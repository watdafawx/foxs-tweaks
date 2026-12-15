package dev.watdafawx.foxstweaks.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.client.PerfOverlayMover;
import dev.watdafawx.foxstweaks.client.PerfOverlayScreen;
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
 * Intercepts Tab performance overlay hotkeys at {@link KeyboardHandler#keyPress} so vanilla and
 * other mods' keybinds never see them:
 * <ul>
 *   <li>While holding Tab in-world: {@code +} ({@code =} / Numpad {@code +}), {@code -} (Numpad
 *       {@code -}), {@code 0} (reset to Game scale), and the bound {@code MOVE_PERF_OVERLAY} key
 *       (cycles placement).</li>
 *   <li>While {@link PerfOverlayScreen} is open: swallows the bound {@code MOVE_PERF_OVERLAY} key
 *       (closing the screen on press) so other mods bound to the same key cannot fire.</li>
 * </ul>
 */
@Mixin(value = KeyboardHandler.class, priority = 900)
public abstract class PerfScaleKeyMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$interceptPerfOverlayKeys(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (window != this.minecraft.getWindow().getWindow()) return;
        if (this.minecraft.player == null) return;

        boolean moveKeyBound = FoxsTweaksKeys.MOVE_PERF_OVERLAY.getKey().getValue() != InputConstants.UNKNOWN.getValue();
        boolean isMoveKey = moveKeyBound && FoxsTweaksKeys.MOVE_PERF_OVERLAY.matches(key, scanCode);

        // Inside the Move/Scale placement screen, swallow the Move hotkey so nothing else fires.
        if (this.minecraft.screen instanceof PerfOverlayScreen screen) {
            if (isMoveKey) {
                if (action == GLFW.GLFW_PRESS) {
                    screen.onClose();
                }
                ci.cancel();
            }
            return;
        }

        if (this.minecraft.screen != null) return;
        if (!ClientPerfTracker.isTabOverlayVisible()) return;

        if (isMoveKey) {
            if (action == GLFW.GLFW_PRESS) {
                PerfOverlayMover.cyclePlacement();
            }
            ci.cancel();
            return;
        }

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
