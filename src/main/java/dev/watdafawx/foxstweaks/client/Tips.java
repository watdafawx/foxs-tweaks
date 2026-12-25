package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/** A button's explanation lives beside its label: the label's language key with {@code .tip} added. */
final class Tips {
    private Tips() {
    }

    static <W extends AbstractWidget> W tip(W widget, String key) {
        if (I18n.exists(key + ".tip"))
            widget.setTooltip(Tooltip.create(Component.translatable(key + ".tip")));

        return widget;
    }
}
