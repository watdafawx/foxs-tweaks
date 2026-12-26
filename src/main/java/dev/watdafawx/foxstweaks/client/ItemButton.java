package dev.watdafawx.foxstweaks.client;

import java.util.function.Supplier;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** An 18 px high button that shows a small item instead of its label. The label is still what the narrator reads. */
class ItemButton extends KitButton {
    static final int ICON = 12;
    private final ItemStack icon;

    ItemButton(Supplier<GuiKitTheme> theme, int x, int y, int w, ItemStack icon, Component name, Runnable press) {
        super(theme, x, y, w, 18, name, b -> press.run());
        this.icon = icon;
    }

    @Override
    protected void renderLabel(GuiGraphics g, int color, int yOff) {
        draw(g, icon, getX() + (width - ICON) / 2, getY() + 3 + yOff);
    }

    /** The item at three quarters size, which stays clear of the button's bevel. */
    static void draw(GuiGraphics g, ItemStack stack, float x, float y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75F, 0.75F, 0.75F);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }
}
