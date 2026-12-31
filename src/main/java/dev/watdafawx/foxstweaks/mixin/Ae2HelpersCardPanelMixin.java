package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.compat.Ae2HelpersCardPanel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ae2helpers' card panel can cover other mods' upgrade slots. The priority is above ae2helpers' so this runs after it. */
@Pseudo
@Mixin(targets = "appeng.client.gui.implementations.PatternProviderScreen", priority = 1600, remap = false)
public abstract class Ae2HelpersCardPanelMixin {
    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void foxstweaks$panelBelowUpgrades(appeng.menu.implementations.PatternProviderMenu menu,
            net.minecraft.world.entity.player.Inventory inventory, net.minecraft.network.chat.Component title,
            appeng.client.gui.style.ScreenStyle style, CallbackInfo ci) {
        Ae2HelpersCardPanel.moveBelowUpgrades(menu, style);
    }
}
