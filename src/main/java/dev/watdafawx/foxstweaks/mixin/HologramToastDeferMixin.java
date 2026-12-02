package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds toasts back while a hologram editor screen is open. They sit in the top right corner, exactly where the editor
 * keeps Cancel and Done, and in a modpack an advancement or recipe toast lands there every few minutes (the tutorial's
 * "Move with WASD" sat over Done in every screenshot). Vanilla moves queued toasts into view and ages them only inside
 * {@code render}, so skipping it defers them: they show once the editor closes, nothing is lost.
 */
@Mixin(ToastComponent.class)
public abstract class HologramToastDeferMixin {
    @Shadow
    @Final
    Minecraft minecraft;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$deferInEditor(GuiGraphics graphics, CallbackInfo ci) {
        if (this.minecraft.screen != null && HologramEditorScale.isEditor(this.minecraft.screen))
            ci.cancel();
    }
}
