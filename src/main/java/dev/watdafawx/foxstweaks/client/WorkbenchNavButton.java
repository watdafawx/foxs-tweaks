package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A sidebar entry: an item as its icon, plus the name when the sidebar is wide enough. The open one is marked. */
final class WorkbenchNavButton extends Button {
    private final ItemStack icon;
    private final boolean text;
    private final boolean selected;

    WorkbenchNavButton(int x, int y, int w, int h, String name, String tooltip, ItemStack icon, boolean text,
            boolean selected, OnPress onPress) {
        super(x, y, w, h, Component.literal(name), onPress, DEFAULT_NARRATION);
        this.icon = icon;
        this.text = text;
        this.selected = selected;
        setTooltip(Tooltip.create(Component.literal(text ? tooltip : name + ": " + tooltip)));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (selected || isHoveredOrFocused())
            WorkbenchLook.button(g, getX(), getY(), getWidth(), getHeight(), true, isHoveredOrFocused(), selected);

        float scale = Math.min(1F, (getHeight() - 2) / 16F);
        g.pose().pushPose();
        g.pose().translate(getX() + (text ? 3 : (getWidth() - 16 * scale) / 2), getY() + (getHeight() - 16 * scale) / 2, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();

        if (text) {
            var font = Minecraft.getInstance().font;
            int color;

            if (selected)
                color = 0xFFFFFFFF;
            else if (WorkbenchLook.current() == WorkbenchLook.VANILLA) {
                var t = WorkbenchLook.theme();
                color = isHoveredOrFocused() ? t.btnHoverText : t.text;
            }
            else
                color = isHoveredOrFocused() ? 0xFFFFFFFF : 0xFFC8C8C8;

            g.drawString(font, WorkbenchUi.fit(font, getMessage().getString(), getWidth() - 24), getX() + 22,
                    getY() + (getHeight() - 8) / 2, color, false);
        }
    }
}
