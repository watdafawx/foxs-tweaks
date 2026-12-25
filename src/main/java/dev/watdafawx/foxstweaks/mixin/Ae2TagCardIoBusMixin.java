package dev.watdafawx.foxstweaks.mixin;

import appeng.api.config.Settings;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.helpers.IConfigInvHost;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Import and export bus: a Tag Card replaces the cached filter (AE2 drops the cache when cards or slots change). */
@Pseudo
@Mixin(targets = "appeng.parts.automation.IOBusPart", remap = false)
public abstract class Ae2TagCardIoBusMixin {
    @Shadow
    private IPartitionList filter;

    @Inject(method = "getFilter", at = @At("HEAD"))
    private void foxstweaks$tagCard(CallbackInfoReturnable<IPartitionList> cir) {
        if (filter != null)
            return;

        var upgrades = ((IUpgradeableObject) this).getUpgrades();
        var fuzzy = ((appeng.api.util.IConfigurableObject) this).getConfigManager().getSetting(Settings.FUZZY_MODE);
        filter = TagCards.filter(upgrades, ((appeng.util.ConfigInventory) ((IConfigInvHost) this).getConfig()).keySet(), fuzzy);
    }
}
