package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

import net.minecraft.client.gui.GuiGraphics;

/** Placeholder until the editor is written. */
final class TooltipPanel extends WorkbenchPanel {
    @Override
    public String id() {
        return "tooltips";
    }

    @Override
    public String label() {
        return "Tooltips";
    }

    @Override
    public String tooltip() {
        return "Add, replace or hide item tooltip lines";
    }

    @Override
    public void init() {
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(host.font(), "Not built yet.", host.left(), host.contentTop(), 0x808080);
    }

    @Override
    public void receive(JsonObject json) {
    }
}
