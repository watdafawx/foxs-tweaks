package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.terraform.TerraformClient;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts Ctrl+Z at {@link KeyboardHandler#keyPress} while holding a terraform wand in-world
 * so other mods' KeyMappings and {@code InputEvent.Key} listeners never see it.
 */
@Mixin(value = KeyboardHandler.class, priority = 900)
public abstract class TerraformUndoKeyMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$interceptTerraformUndo(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (window != this.minecraft.getWindow().getWindow()) return;
        if (key != GLFW.GLFW_KEY_Z) return;
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) == 0 && !Screen.hasControlDown()) return;
        if (this.minecraft.player == null || this.minecraft.screen != null) return;
        if (!TerraformClient.isHoldingTerraformWand()) return;

        if (action == GLFW.GLFW_PRESS) {
            TerraformClient.triggerUndoForHeldWand();
            ci.cancel();
        } else if (action == GLFW.GLFW_REPEAT) {
            ci.cancel();
        }
    }
}
