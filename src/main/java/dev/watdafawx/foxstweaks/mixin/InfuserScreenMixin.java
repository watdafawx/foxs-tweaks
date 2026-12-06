package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.watdafawx.foxstweaks.infuser.InfuserScreenAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Enchanting Infuser's screen, client only: lets {@code client/infuser/InfuserClient} rebuild the enchantment list (the
 * Infuser only does that when its list message arrives, so a screen re-init - returning from a recipe viewer - showed
 * an empty list), and shifts {@code leftPos} right on narrow windows when the Infusion side panel is open so the two
 * never overlap (the same pattern vanilla's recipe book uses). String target: skipped without the Infuser. Against
 * Enchanting Infuser 21.1.4.
 */
@Mixin(targets = "fuzs.enchantinginfuser.client.gui.screens.inventory.InfuserScreen", remap = false)
public abstract class InfuserScreenMixin extends AbstractContainerScreen<AbstractContainerMenu> implements InfuserScreenAccess {
    /** Matches {@code InfuserPanel.PANEL_W} + 2px gap + 2px left margin without referencing client/infuser from a mixin. */
    private static final int FOXSTWEAKS$SIDE_CLEARANCE = 200;

    @Shadow(remap = false)
    private EditBox searchBox;

    @Shadow(remap = false)
    public abstract void refreshSearchResults();

    private InfuserScreenMixin(AbstractContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Inject(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;init()V", shift = At.Shift.AFTER), remap = false)
    private void foxstweaks$shiftForSidePanel(CallbackInfo ci) {
        var sync = InfuserSyncState.get(menu.containerId);
        if (sync != null && sync.infusion() && leftPos < FOXSTWEAKS$SIDE_CLEARANCE)
            leftPos = Math.max(leftPos, Math.min(FOXSTWEAKS$SIDE_CLEARANCE, width - imageWidth - 2));
    }

    @Override
    public void foxstweaks$refreshList() {
        if (searchBox != null)
            refreshSearchResults();
    }
}
