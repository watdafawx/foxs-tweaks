package dev.watdafawx.foxstweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import dev.watdafawx.foxstweaks.ritual.Rituals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Ritual autocrafting: AE2 fills the slots of a block that is a crafting machine only if that takes no patterns at all, and asks before it
 * says which one. So a pattern of several crafts, which has always gone into the slots of a blood infuser or an altar, would never get there.
 * Here the pattern is known, and for such a one the machine is as if it were none.
 */
@Pseudo
@Mixin(targets = {
        "appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"
}, remap = false)
public abstract class RitualBatchMixin {
    @WrapOperation(method = "pushPattern", at = @At(value = "INVOKE", target = "Lappeng/api/implementations/blockentities/ICraftingMachine;acceptsPlans()Z"), require = 0)
    private boolean foxstweaks$batch(ICraftingMachine machine, Operation<Boolean> original, @Local(argsOnly = true) IPatternDetails pattern) {
        return original.call(machine) && !Rituals.leaves(machine, pattern);
    }
}
