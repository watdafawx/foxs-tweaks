package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.glodblock.github.extendedae.client.gui.widget.MultilineTextFieldWidget;

import dev.watdafawx.foxstweaks.client.tagbus.TagBusScreenAccess;

/**
 * Gives the tag bus editor ({@code client/tagbus/TagBusEditorScreen}) the two filter boxes of ExtendedAE's Tag Storage
 * Bus and Tag Export Bus screens. Both screens declare the same two private fields, so one mixin serves both. Targets by
 * string: without ExtendedAE the targets don't exist and Mixin skips it (the config is {@code required: false}), and no
 * other class of ours touches an ExtendedAE type. The editor saves by calling the box's own {@code setValue}, so the
 * box filters the text and its responder sends ExtendedAE's own packet - no new network path. Against ExtendedAE 2.2.44.
 */
@Mixin(targets = {
        "com.glodblock.github.extendedae.client.gui.GuiTagStorageBus",
        "com.glodblock.github.extendedae.client.gui.GuiTagExportBus"
}, remap = false)
public abstract class ExtendedAeTagBusScreenMixin implements TagBusScreenAccess {
    // remap = false here too: the class-level flag does not reach @Shadow in this setup ("remappable @Shadow").
    @Shadow(remap = false)
    @Final
    private MultilineTextFieldWidget filterInputs;

    @Shadow(remap = false)
    @Final
    private MultilineTextFieldWidget filterInputs2;

    @Override
    public String foxstweaks$filter(boolean white) {
        return (white ? filterInputs : filterInputs2).getValue();
    }

    @Override
    public void foxstweaks$setFilter(boolean white, String text) {
        (white ? filterInputs : filterInputs2).setValue(text);
    }

    @Override
    public boolean foxstweaks$exportBus() {
        return getClass().getName().endsWith("GuiTagExportBus");
    }
}
