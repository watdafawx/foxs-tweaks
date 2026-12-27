package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.gui.components.EditBox;

/** Where a text box's selection starts: vanilla only tells the selected text, not which side of the cursor it is on. */
@Mixin(EditBox.class)
public interface EditBoxSelectionAccessor {
    @Accessor("highlightPos")
    int foxstweaks$highlightPos();
}
