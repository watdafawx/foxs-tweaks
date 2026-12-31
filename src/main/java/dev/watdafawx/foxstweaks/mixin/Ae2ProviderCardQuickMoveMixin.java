package dev.watdafawx.foxstweaks.mixin;

import java.util.ArrayList;

import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.Upgrades;
import appeng.menu.SlotSemantics;
import appeng.menu.implementations.PatternProviderMenu;
import appeng.menu.slot.AppEngSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Shift-clicking an upgrade card in a pattern provider put it in the return inventory (and from there into the network):
 * that comes before the upgrade slots, and AE2 Overclocked replaces {@code quickMoveStack} with one that goes by slot
 * order. So try the upgrade slots first. The priority is below AE2 Overclocked's so this runs before its handler; a card
 * no upgrade slot takes is left to the normal code.
 */
@Pseudo
@Mixin(targets = "appeng.menu.AEBaseMenu", priority = 500, remap = false)
public abstract class Ae2ProviderCardQuickMoveMixin {
    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$cardsToUpgradeSlots(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (!((Object) this instanceof PatternProviderMenu menu) || player.level().isClientSide
                || index < 0 || index >= menu.slots.size()) {
            return;
        }

        Slot from = menu.slots.get(index);
        ItemStack stack = from.getItem();
        if (stack.isEmpty() || !menu.isPlayerSideSlot(from) || !Upgrades.isUpgradeCardItem(stack) || !from.mayPickup(player)) {
            return;
        }

        // then other upgrade inventories, such as the import card's own slot
        var slots = new ArrayList<>(menu.getSlots(SlotSemantics.UPGRADE));
        for (Slot slot : menu.slots) {
            if (slot instanceof AppEngSlot ae && ae.getInventory() instanceof IUpgradeInventory) {
                slots.add(slot);
            }
        }

        for (Slot slot : slots) {
            if (!slot.hasItem() && slot.mayPlace(stack)) {
                from.setByPlayer(slot.safeInsert(stack));
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
        }
    }
}
