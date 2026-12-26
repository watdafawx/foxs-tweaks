package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.OmniConversions;
import dev.watdafawx.foxstweaks.compat.OmniImportCard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Teaches Omni Upgrades two things: ae2helpers' import card in its own slot, and {@link OmniConversions} (batch only, a
 * single click stays the item's own).
 */
@Pseudo
@Mixin(targets = "com.sakurain.omni_upgrades.compat.AE2Compat", remap = false)
public abstract class OmniUpgradesMixin {
    @Inject(method = "isUpgradeItem", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$conversions(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (OmniConversions.isConversion(stack)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isMachine", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$providersToo(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (OmniImportCard.isProvider(level, pos) || OmniConversions.isMachine(level, pos)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "canMachineAcceptUpgrade(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foxstweaks$acceptsCard(Level level, BlockPos pos, ItemStack upgrade, CallbackInfoReturnable<Boolean> cir) {
        if (OmniImportCard.isCard(upgrade)) {
            cir.setReturnValue(OmniImportCard.canAccept(level, pos, upgrade, null));
        } else if (OmniConversions.isConversion(upgrade)) {
            cir.setReturnValue(OmniConversions.canAccept(level, pos, upgrade));
        }
    }

    @Inject(method = "canMachineAcceptUpgrade(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/Vec3;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foxstweaks$acceptsCardAt(Level level, BlockPos pos, ItemStack upgrade, Vec3 click,
            CallbackInfoReturnable<Boolean> cir) {
        if (OmniImportCard.isCard(upgrade)) {
            cir.setReturnValue(OmniImportCard.canAccept(level, pos, upgrade, click));
        } else if (OmniConversions.isConversion(upgrade)) {
            // Asked with a click point only for a single click, which passes through to the item.
            cir.setReturnValue(click == null && OmniConversions.canAccept(level, pos, upgrade));
        }
    }

    @Inject(method = "installUpgrade(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foxstweaks$installCard(Player player, InteractionHand hand, Level level, BlockPos pos, ItemStack upgrade,
            CallbackInfoReturnable<Boolean> cir) {
        if (OmniImportCard.isCard(upgrade)) {
            cir.setReturnValue(OmniImportCard.install(player, level, pos, upgrade, null));
        } else if (OmniConversions.isConversion(upgrade)) {
            cir.setReturnValue(OmniConversions.install(player, hand, level, pos, upgrade));
        }
    }

    @Inject(method = "installUpgrade(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foxstweaks$installCardAt(Player player, InteractionHand hand, Level level, BlockPos pos, Vec3 click,
            ItemStack upgrade, CallbackInfoReturnable<Boolean> cir) {
        if (OmniImportCard.isCard(upgrade)) {
            cir.setReturnValue(OmniImportCard.install(player, level, pos, upgrade, click));
        } else if (OmniConversions.isConversion(upgrade)) {
            cir.setReturnValue(OmniConversions.install(player, hand, level, pos, upgrade));
        }
    }
}
