package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.client.TagGhostIcons;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Only what is drawn changes: the slot keeps its item, and so does its tooltip. */
@Mixin(AbstractContainerScreen.class)
public abstract class TagCardGhostIconMixin {
    @ModifyVariable(method = "renderSlotContents", at = @At("HEAD"), argsOnly = true, remap = false)
    private ItemStack foxstweaks$ghostIcon(ItemStack stack, GuiGraphics graphics, ItemStack original, Slot slot,
            @Nullable String count) {
        return TagGhostIcons.icon.apply(slot, stack);
    }
}
