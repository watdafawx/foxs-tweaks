package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.Ae2HelpersImports;
import appeng.menu.SlotSemantic;
import appeng.menu.SlotSemantics;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ae2helpers draws its import card slot as a second panel that lands on top of the upgrade column AppFlux and ExtendedAE
 * Plus add. With either of them, the slot joins that column instead. The priority is above ae2helpers' so that its merged
 * {@code createUpgradeSlots} exists when this applies; without ae2helpers both injectors match nothing.
 */
@Pseudo
@Mixin(targets = "appeng.menu.implementations.PatternProviderMenu", priority = 1600, remap = false)
public abstract class Ae2HelpersCardSlotMixin {
    /** The ECO Large Working Station's bus never pushes into a neighbour, so the card could do nothing there. */
    @Inject(method = "ae2helpers$createUpgradeSlots", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$noSlotOnEcoBus(CallbackInfo ci) {
        if (Ae2HelpersImports.fixedUpstream()) {
            return;
        }
        Object target = ((appeng.menu.AEBaseMenu) (Object) this).getTarget();
        if (target instanceof appeng.helpers.patternprovider.PatternProviderLogicHost host && host.getLogic().getClass()
                .getName().equals("cn.dancingsnow.neoecoae.blocks.entity.LargeWorkstationPatternProvider")) {
            ci.cancel();
        }
    }

    @ModifyArg(method = "ae2helpers$createUpgradeSlots", at = @At(value = "INVOKE",
            target = "Lappeng/menu/implementations/PatternProviderMenu;addSlot(Lnet/minecraft/world/inventory/Slot;Lappeng/menu/SlotSemantic;)Lnet/minecraft/world/inventory/Slot;"),
            index = 1, require = 0)
    private SlotSemantic foxstweaks$intoUpgradeColumn(SlotSemantic own) {
        boolean column = ModList.get().isLoaded("appflux") || ModList.get().isLoaded("extendedae_plus");
        return column && !Ae2HelpersImports.fixedUpstream() ? SlotSemantics.UPGRADE : own;
    }
}
