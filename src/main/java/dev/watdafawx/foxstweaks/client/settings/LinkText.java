package dev.watdafawx.foxstweaks.client.settings;

import java.util.function.IntSupplier;

import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/** A small button that looks like a link in the text; underlined while the mouse or the keyboard is on it. */
final class LinkText extends AbstractButton {
    private final IntSupplier color;
    private final Runnable action;

    LinkText(Component text, IntSupplier color, Runnable action) {
        super(0, 0, Minecraft.getInstance().font.width(text), 10, text);
        this.color = color;
        this.action = action;
    }

    @Override
    public void onPress() {
        action.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        String shown = getMessage().getString();
        if (font.width(shown) > width)
            shown = font.plainSubstrByWidth(shown, Math.max(0, width - font.width("…"))) + "…";
        g.drawString(font, shown, getX(), getY(), color.getAsInt(), false);
        if (KitButton.isHot(this))
            g.fill(getX(), getY() + 9, getX() + font.width(shown), getY() + 10, color.getAsInt());
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
