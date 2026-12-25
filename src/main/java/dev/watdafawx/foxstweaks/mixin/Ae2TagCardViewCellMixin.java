package dev.watdafawx.foxstweaks.mixin;

import java.util.ArrayList;
import java.util.Collection;

import appeng.api.stacks.AEKey;
import appeng.api.storage.AEKeyFilter;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.core.definitions.AEItems;
import appeng.items.storage.ViewCellItem;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.MergedPriorityList;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** View cells build one merged list; with a Tag Card among them it is rebuilt with the card's filter for that cell. */
@Pseudo
@Mixin(targets = "appeng.items.storage.ViewCellItem", remap = false)
public abstract class Ae2TagCardViewCellMixin {
    @Inject(method = "createFilter", at = @At("HEAD"), cancellable = true)
    private static void foxstweaks$tagCard(AEKeyFilter keys, Collection<ItemStack> list,
            CallbackInfoReturnable<IPartitionList> cir) {
        boolean tagged = list.stream().anyMatch(s -> s != null && s.getItem() instanceof ViewCellItem cell
                && TagCards.card(cell.getUpgrades(s)) != null);

        if (!tagged)
            return;

        var merged = new MergedPriorityList();

        for (var stack : list) {
            if (stack == null || !(stack.getItem() instanceof ViewCellItem))
                continue;

            var cell = (ICellWorkbenchItem) stack.getItem();
            var config = cell.getConfigInventory(stack);
            var upgrades = cell.getUpgrades(stack);
            var chosen = new ArrayList<AEKey>();

            for (int i = 0; i < config.size(); i++) {
                AEKey what = config.getKey(i);

                if (what != null && keys.matches(what))
                    chosen.add(what);
            }

            var own = TagCards.filter(upgrades, chosen, cell.getFuzzyMode(stack));

            if (own == null) {
                var slots = IPartitionList.builder();
                slots.addAll(chosen);

                if (upgrades.isInstalled(AEItems.FUZZY_CARD))
                    slots.fuzzyMode(cell.getFuzzyMode(stack));

                own = slots.build();

                if (own.isEmpty())
                    continue;
            }

            merged.addNewList(own, !upgrades.isInstalled(AEItems.INVERTER_CARD));
        }

        cir.setReturnValue(merged);
    }
}
