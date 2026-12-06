package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.world.item.ItemStack;

/**
 * Mekanism's Atomic Disassembler and Meka-Tool override {@code isEnchantable} to return false, and their
 * {@code supportsEnchantment} / {@code isPrimaryItemFor} / {@code isBookEnchantable} overrides all gate on it. Flipping
 * it (config {@code mekanismToolsEnchantable}) lets them take the enchantments their {@code #minecraft:enchantable/*}
 * tags (our data, {@code required: false}) give them, in the Enchanting Infuser, anvils and tables. Replaces the
 * "Mekanism Enchanting Infuser Compat" mod. String targets: skipped without Mekanism. Against Mekanism 10.7.19.
 */
@Mixin(targets = {
        "mekanism.common.item.gear.ItemAtomicDisassembler",
        "mekanism.common.item.gear.ItemMekaTool"
}, remap = false)
public abstract class MekanismEnchantableMixin {
    @Inject(method = "isEnchantable", at = @At("HEAD"), cancellable = true, remap = false)
    private void foxstweaks$enchantable(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (Config.enabled(Config.MEKANISM_TOOLS_ENCHANTABLE))
            cir.setReturnValue(true);
    }
}
