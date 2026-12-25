package dev.watdafawx.foxstweaks.mixin;

import java.util.ArrayList;

import appeng.api.config.Settings;
import appeng.api.stacks.AEKey;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.core.definitions.AEItems;
import appeng.helpers.IConfigInvHost;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "appeng.parts.storagebus.StorageBusPart", remap = false)
public abstract class Ae2TagCardStorageBusMixin {
    @Inject(method = "createFilter", at = @At("HEAD"), cancellable = true)
    private void foxstweaks$tagCard(CallbackInfoReturnable<IPartitionList> cir) {
        var upgrades = ((IUpgradeableObject) this).getUpgrades();

        if (TagCards.card(upgrades) == null)
            return;

        var config = ((IConfigInvHost) this).getConfig();
        int used = 18 + upgrades.getInstalledUpgrades(AEItems.CAPACITY_CARD) * 9;
        var keys = new ArrayList<AEKey>();

        for (int x = 0; x < config.size() && x < used; x++)
            if (config.getKey(x) != null)
                keys.add(config.getKey(x));

        var fuzzy = ((appeng.api.util.IConfigurableObject) this).getConfigManager().getSetting(Settings.FUZZY_MODE);
        cir.setReturnValue(TagCards.filter(upgrades, keys, fuzzy));
    }
}
