package dev.watdafawx.foxstweaks.mixin;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEKeyType;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.core.definitions.AEItems;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Storage and portable cells. */
@Pseudo
@Mixin(targets = "appeng.me.cells.BasicCellInventory", remap = false)
public abstract class Ae2TagCardCellMixin {
    @Shadow
    @Final
    @Mutable
    private IPartitionList partitionList;
    @Shadow
    @Final
    @Mutable
    private long maxItemsPerType;
    @Shadow
    private int maxItemTypes;
    @Shadow
    @Final
    private AEKeyType keyType;

    @Shadow
    public abstract IUpgradeInventory getUpgradesInventory();

    @Shadow
    public abstract ConfigInventory getConfigInventory();

    @Shadow
    public abstract FuzzyMode getFuzzyMode();

    @Shadow
    public abstract long getTotalBytes();

    @Shadow
    public abstract int getBytesPerType();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void foxstweaks$tagCard(CallbackInfo ci) {
        var upgrades = getUpgradesInventory();
        var filter = TagCards.filter(upgrades, getConfigInventory().keySet(), getFuzzyMode());

        if (filter == null)
            return;

        partitionList = filter;

        // AE2 splits the space over the slot items alone; a tag card lets in more than those.
        if (upgrades.isInstalled(AEItems.EQUAL_DISTRIBUTION_CARD)) {
            long space = (getTotalBytes() - (long) getBytesPerType() * maxItemTypes) * keyType.getAmountPerByte();
            maxItemsPerType = Math.max(0, (space + maxItemTypes - 1) / maxItemTypes);
        }
    }
}
