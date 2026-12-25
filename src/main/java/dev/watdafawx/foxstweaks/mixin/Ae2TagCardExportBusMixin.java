package dev.watdafawx.foxstweaks.mixin;

import java.util.ArrayList;

import appeng.api.behaviors.StackExportStrategy;
import appeng.api.behaviors.StackTransferContext;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.helpers.IConfigInvHost;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import dev.watdafawx.foxstweaks.tagcard.TagPartitionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2's export bus only walks its filter slots, so a tag filter would never export anything: with a Tag Card it walks
 * what the network stores and sends what the card's filter lists. Autocrafting stays per filter slot, as AE2 does it.
 */
@Pseudo
@Mixin(targets = "appeng.parts.automation.ExportBusPart", remap = false)
public abstract class Ae2TagCardExportBusMixin {
    /** Where the last pass stopped, so one plentiful item cannot keep the others waiting for ever. */
    @Unique
    private int foxstweaks$next;

    @Shadow
    protected abstract StackExportStrategy getExportStrategy();

    @Shadow
    private StackTransferContext createTransferContext(IStorageService storage, IEnergyService energy) {
        throw new AssertionError();
    }

    @Shadow
    private boolean craftOnly() {
        throw new AssertionError();
    }

    @Shadow
    private boolean isCraftingEnabled() {
        throw new AssertionError();
    }

    @Shadow
    private void attemptCrafting(StackTransferContext context, ICraftingService crafting, int slot, AEKey what) {
        throw new AssertionError();
    }

    @Inject(method = "doBusWork", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$tagCard(IGrid grid, CallbackInfoReturnable<Boolean> cir) {
        if (craftOnly() || TagCards.card(((IUpgradeableObject) this).getUpgrades()) == null)
            return;

        IPartitionList filter = ((Ae2TagCardIoBusInvoker) this).foxstweaks$getFilter();

        if (!(filter instanceof TagPartitionList))
            return;

        var storage = grid.getStorageService();
        var context = createTransferContext(storage, grid.getEnergyService());
        var matches = new ArrayList<AEKey>();

        for (var entry : storage.getCachedInventory())
            if (entry.getLongValue() > 0 && filter.isListed(entry.getKey()))
                matches.add(entry.getKey());

        for (int i = 0; i < matches.size() && context.hasOperationsLeft(); i++) {
            var what = matches.get(Math.floorMod(foxstweaks$next++, matches.size()));
            int factor = what.getAmountPerOperation();
            long moved = getExportStrategy().transfer(context, what, (long) context.getOperationsRemaining() * factor);

            if (moved > 0)
                context.reduceOperationsRemaining(Math.max(1, moved / factor));
        }

        if (!context.hasDoneWork() && isCraftingEnabled()) {
            var config = ((IConfigInvHost) this).getConfig();

            for (int slot = 0; slot < config.size() && context.hasOperationsLeft(); slot++) {
                var what = config.getKey(slot);

                if (what != null && filter.isListed(what))
                    attemptCrafting(context, grid.getCraftingService(), slot, what);
            }
        }

        cir.setReturnValue(context.hasDoneWork());
    }
}
