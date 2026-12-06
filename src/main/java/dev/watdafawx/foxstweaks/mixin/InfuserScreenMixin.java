package dev.watdafawx.foxstweaks.mixin;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import dev.watdafawx.foxstweaks.infuser.InfuserScreenAccess;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Enchanting Infuser's screen, client only: lets {@code client/infuser/InfuserClient} rebuild the enchantment list (the
 * Infuser only does that when its list message arrives, so a screen re-init - returning from a recipe viewer - showed
 * an empty list) and hide the enchanting widgets in infusion mode. Extends the screen's parent only to reach the
 * inherited {@code removeWidget}. Only {@code searchBox} is shadowed: the list and buttons are typed by Infuser classes
 * (one a private inner class), so they are found by type/class name instead. String target: skipped without the
 * Infuser. Against Enchanting Infuser 21.1.4.
 */
@Mixin(targets = "fuzs.enchantinginfuser.client.gui.screens.inventory.InfuserScreen", remap = false)
public abstract class InfuserScreenMixin extends AbstractContainerScreen<AbstractContainerMenu> implements InfuserScreenAccess {
    @Shadow(remap = false)
    private EditBox searchBox;

    @Shadow(remap = false)
    public abstract void refreshSearchResults();

    private InfuserScreenMixin(AbstractContainerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    public void foxstweaks$refreshList() {
        if (searchBox != null)
            refreshSearchResults();
    }

    @Override
    public void foxstweaks$hideEnchanting() {
        if (searchBox != null) {
            searchBox.setFocused(false);
            searchBox.setVisible(false);
            removeWidget(searchBox);
        }
        for (var child : new ArrayList<>(children())) {
            if (!(child instanceof AbstractWidget widget))
                continue;

            var name = widget.getClass().getName();
            if (widget instanceof AbstractSelectionList<?> || name.endsWith("InfuserEnchantButton") || name.endsWith("InfuserRepairButton")) {
                widget.visible = false;
                widget.active = false;
                removeWidget(widget);
            }
        }
    }
}
