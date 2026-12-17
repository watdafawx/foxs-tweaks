package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.kit.KitButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;

/** Draws buttons in the Data Workbench's picked look; does nothing outside it. */
@Mixin(AbstractButton.class)
public class WorkbenchButtonSkinMixin {
    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$workbenchLook(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (!WorkbenchLook.skinning() || (Object) this instanceof KitButton)
            return;

        WorkbenchLook.button(g, Minecraft.getInstance().font, (AbstractButton) (Object) this);
        ci.cancel();
    }
}
