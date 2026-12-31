package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.Ae2HelpersImports;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No ae2helpers import card slot on providers that never push into a neighbour. The priority is above ae2helpers' so
 * that its merged {@code createUpgradeSlots} exists when this applies; without ae2helpers it matches nothing.
 */
@Pseudo
@Mixin(targets = "appeng.menu.implementations.PatternProviderMenu", priority = 1600, remap = false)
public abstract class Ae2HelpersCardSlotMixin {
    @Inject(method = "ae2helpers$createUpgradeSlots", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$noSlotWithoutNeighbour(CallbackInfo ci) {
        if (Ae2HelpersImports.fixedUpstream()) {
            return;
        }
        Object target = ((appeng.menu.AEBaseMenu) (Object) this).getTarget();
        if (target instanceof appeng.helpers.patternprovider.PatternProviderLogicHost host
                && Ae2HelpersImports.neverImports(host.getLogic())) {
            ci.cancel();
        }
    }
}
