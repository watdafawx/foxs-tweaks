package dev.watdafawx.foxstweaks.mixin;

import appeng.api.upgrades.IUpgradeableObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * AE2 Overclocked's Overclock Card on the ECO Integrated Working Station: the whole recipe is one step. The station
 * still charges the recipe's energy for the steps it advances, so only the time changes.
 */
@Pseudo
@Mixin(targets = "cn.dancingsnow.neoecoae.blocks.entity.ECOIntegratedWorkingStationBlockEntity", remap = false)
public abstract class NeoEcoOverclockMixin {
    @ModifyArg(method = "advanceStandaloneProcessing",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"), index = 0, require = 0)
    private int foxstweaks$overclock(int speed) {
        Item card = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_overclocked", "overclock_card"));
        return card != Items.AIR && ((IUpgradeableObject) this).getUpgrades().getInstalledUpgrades(card) > 0
                ? Integer.MAX_VALUE
                : speed;
    }
}
