package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.client.compat.IpnOwnButtons;

/**
 * In the top left corner Inventory Profiles Next's own editor and settings buttons lie on top of ours in FTB's sidebar, so they
 * hide while ours are drawn. IPN sets their visibility from its config on every frame, right before drawing them, so hiding them
 * from outside never lasts. A hidden widget only stops taking clicks there, it still draws its button, so the drawing is skipped too.
 *
 * <p>Targeted by name, so IPN stays optional.
 */
@Mixin(targets = {"org.anti_ad.mc.ipnext.gui.inject.EditorWidget", "org.anti_ad.mc.ipnext.gui.inject.base.SettingsWidget"}, remap = false)
public abstract class IpnOwnButtonsMixin {
    @Unique
    private boolean foxstweaks$hidden;

    @ModifyArg(method = "postForegroundRender", at = @At(value = "INVOKE", target = "setVisible(Z)V"), require = 0)
    private boolean foxstweaks$giveWay(boolean visible) {
        foxstweaks$hidden = IpnOwnButtons.giveWay(getClass().getSimpleName().equals("EditorWidget"));
        return visible && !foxstweaks$hidden;
    }

    @Inject(method = "postForegroundRender", at = @At(value = "INVOKE", target = "setVisible(Z)V", shift = At.Shift.AFTER),
            cancellable = true, require = 0)
    private void foxstweaks$skipDrawing(CallbackInfo ci) {
        if (foxstweaks$hidden)
            ci.cancel();
    }
}
