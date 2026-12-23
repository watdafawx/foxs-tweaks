package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.client.search.DidYouMeanBox;
import dev.watdafawx.foxstweaks.client.search.SearchAssist;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;

/**
 * Draws the "Did you mean" line of {@link EditBoxSearchAssistMixin}. It hangs off the final {@code AbstractWidget.render}, not
 * {@code EditBox.renderWidget}: a box that draws itself (Fox UI's {@code KitEditBox}, a shadowless {@code PlainEditBox}) never
 * runs the latter, and {@code render} calls {@code renderWidget} once per frame for every box, so nothing draws twice.
 */
@Mixin(AbstractWidget.class)
public abstract class WidgetDidYouMeanMixin {
    @Inject(method = "render", require = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/gui/components/AbstractWidget;renderWidget(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private void foxstweaks$drawDidYouMean(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if ((Object) this instanceof EditBox box && box instanceof DidYouMeanBox assisted)
            SearchAssist.drawDidYouMean(g, box, assisted.foxstweaks$didYouMean());
    }
}
