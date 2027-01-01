package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

import net.minecraft.client.gui.GuiGraphics;

/**
 * A plug-in tab of the Data Workbench. One instance per open screen, so fields survive tab switches and resizes.
 * Add new ones to {@link WorkbenchPanels}; the server half is a {@code datawb/feature/WorkbenchFeature} of the same id.
 */
public abstract class WorkbenchPanel {
    protected PanelHost host;

    final void attach(PanelHost host) {
        this.host = host;
    }

    public abstract String id();

    public abstract String label();

    public abstract String tooltip();

    /** Adds the widgets and requests whatever is missing. */
    public abstract void init();

    public abstract void render(GuiGraphics g, int mouseX, int mouseY);

    /** Drawn before the screen's widgets (for inset backgrounds behind interactive controls). */
    public void renderBackground(GuiGraphics g) {
    }

    /** A reply of this panel's feature ({@code permitted} and, after writes, {@code ok}/{@code message} included). */
    public abstract void receive(JsonObject json);

    /** Data was reloaded (by anyone's write or the Reload button): drop cached lists. */
    public void invalidate() {
    }

    public void tick() {
    }

    /** Runs before the widgets get the click; return true to eat it. */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return false;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        return false;
    }

    public boolean keyPressed(int key, int scan, int mods) {
        return false;
    }
}
