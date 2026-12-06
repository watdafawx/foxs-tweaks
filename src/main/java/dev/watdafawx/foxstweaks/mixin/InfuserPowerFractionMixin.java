package dev.watdafawx.foxstweaks.mixin;

import org.apache.commons.lang3.math.Fraction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/**
 * Enchanting Infuser 21.1.4 bug: {@code EnchantmentPowerHelper#getRelativePowerForLevel} builds
 * {@code Fraction.getFraction(level power - min, max - min)}, which throws when every enchantment in the item's pool has
 * the same power (max == min), e.g. an item with a single applicable enchantment - the more-enchantments list makes that
 * common. A zero denominator now yields zero. {@code @WrapOperation} chains with other mods' fixes of the same call.
 */
@Mixin(targets = "fuzs.enchantinginfuser.util.EnchantmentPowerHelper", remap = false)
public abstract class InfuserPowerFractionMixin {
    @WrapOperation(method = "*", remap = false,
            at = @At(value = "INVOKE", target = "Lorg/apache/commons/lang3/math/Fraction;getFraction(II)Lorg/apache/commons/lang3/math/Fraction;", remap = false))
    private static Fraction foxstweaks$safeFraction(int numerator, int denominator, Operation<Fraction> original) {
        if (denominator == 0)
            return Fraction.ZERO;

        return original.call(numerator, denominator);
    }
}
