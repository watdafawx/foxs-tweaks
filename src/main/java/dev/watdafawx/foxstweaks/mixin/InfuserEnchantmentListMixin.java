package dev.watdafawx.foxstweaks.mixin;

import java.util.Collection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.watdafawx.foxstweaks.infuser.InfuserHooks;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * Widens the Enchanting Infuser's enchantment list while Apothic Enchanting is installed (see
 * {@link InfuserHooks#extend}). Only acts while {@code InfuserMenuMixin} marks a menu as building its list; every other
 * caller gets the Infuser's list untouched. Against Enchanting Infuser 21.1.4.
 */
@Mixin(targets = "fuzs.enchantinginfuser.util.ModEnchantmentHelper", remap = false)
public abstract class InfuserEnchantmentListMixin {
    @Inject(method = "getEnchantmentsForItem", at = @At("RETURN"), cancellable = true, remap = false)
    private static void foxstweaks$extend(RegistryAccess registries, ItemStack stack, TagKey<Enchantment> tag, boolean primaryOnly,
                                          CallbackInfoReturnable<Collection<Holder<Enchantment>>> cir) {
        var extended = InfuserHooks.extend(registries, stack, primaryOnly, cir.getReturnValue());
        if (extended != null)
            cir.setReturnValue(extended);
    }
}
