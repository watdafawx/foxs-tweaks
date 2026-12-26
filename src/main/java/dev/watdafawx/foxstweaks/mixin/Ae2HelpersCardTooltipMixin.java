package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.Ae2HelpersImports;
import java.util.ArrayList;
import java.util.List;

import appeng.api.upgrades.IUpgradeInventory;
import appeng.client.gui.Tooltip;
import appeng.menu.slot.AppEngSlot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lists ae2helpers' import card under "Compatible Upgrades" of the column its slot joined ({@link Ae2HelpersCardSlotMixin}). */
@Pseudo
@Mixin(targets = "appeng.client.gui.widgets.UpgradesPanel", remap = false)
public abstract class Ae2HelpersCardTooltipMixin {
    @Shadow
    @Final
    private List<Slot> slots;

    @Inject(method = "getTooltip", at = @At("RETURN"), cancellable = true, require = 0)
    private void foxstweaks$listImportCard(int mouseX, int mouseY, CallbackInfoReturnable<Tooltip> cir) {
        Tooltip tooltip = cir.getReturnValue();
        if (tooltip == null || slots.size() < 2 || Ae2HelpersImports.fixedUpstream()) {
            return;
        }

        Item card = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2helpers", "result_import_card"));
        for (Slot slot : slots) {
            if (card != Items.AIR && slot instanceof AppEngSlot ae && ae.getInventory() instanceof IUpgradeInventory inventory
                    && inventory.getUpgradableItem().asItem() == card) {
                List<Component> lines = new ArrayList<>(tooltip.getContent());
                lines.add(card.getDescription().copy().append(" (1)"));
                cir.setReturnValue(new Tooltip(lines));
                return;
            }
        }
    }
}
