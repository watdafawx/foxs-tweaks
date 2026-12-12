package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

import net.minecraft.client.gui.GuiGraphics;

/** Placeholder until the editor is written. */
final class TradesPanel extends WorkbenchPanel {
    @Override
    public String id() {
        return "trades";
    }

    @Override
    public String label() {
        return "Trades";
    }

    @Override
    public String tooltip() {
        return "Villager and wandering trader offers";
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
