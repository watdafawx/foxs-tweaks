package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.network.chat.Component;

/**
 * Vanilla's text area in one of the workbench's wells, its scrollbar inside the well instead of hanging out of it. The well is
 * {@link #BAR} px wider than the widget: vanilla takes clicks on the bar there.
 */
public final class WorkbenchTextBox extends MultiLineEditBox {
    public static final int BAR = 8;
    /** Vanilla's text is light grey whatever the theme, so the well stays dark. */
    private static final int WELL = 0xFF151822;

    private int limit;

    public WorkbenchTextBox(Font font, int x, int y, int w, int h, Component hint, Component name) {
        super(font, x, y, w, h, hint, name);
    }

    @Override
    public void setCharacterLimit(int limit) {
        super.setCharacterLimit(limit);
        this.limit = limit;
    }

    /** Back to the first line; setting the text leaves the box at its last one. */
    public void showStart() {
        setScrollAmount(0);
    }

    @Override
    protected void renderBackground(GuiGraphics g) {
        if (WorkbenchLook.current() == WorkbenchLook.VANILLA)
            WorkbenchLook.theme().drawInsetFrame(g, getX(), getY(), width + BAR, height, WELL);
        else
            WorkbenchLook.inset(g, getX() + 1, getY() + 1, getX() + width + BAR - 1, getY() + height - 1);

        if (isFocused())
            g.renderOutline(getX(), getY(), width + BAR, height, WorkbenchLook.current() == WorkbenchLook.VANILLA
                    ? WorkbenchLook.theme().focusRing : 0xFFFFFFFF);
    }

    @Override
    protected void renderDecorations(GuiGraphics g) {
        int max = getMaxScrollAmount();

        if (max > 0) {
            // The same size and place as vanilla's own thumb, which is what its dragging goes by.
            int bar = Math.max(32, Math.min(height, height * height / (getInnerHeight() + 4)));
            int y = Math.max(getY(), (int) scrollAmount() * (height - bar) / max + getY());
            g.fill(getX() + width + 2, y + 2, getX() + width + BAR - 2, y + bar - 2, 0xFF7C849A);
        }

        if (limit > 0) {
            var font = net.minecraft.client.Minecraft.getInstance().font;
            String count = getValue().length() + "/" + limit;
            WorkbenchUi.text(g, font, count, getX() + width + BAR - font.width(count), getY() + height + 3, WorkbenchUi.MUTED, false);
        }
    }
}
