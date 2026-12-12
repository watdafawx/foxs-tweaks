package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** What the Data Workbench screen offers a {@link WorkbenchPanel}. */
public interface PanelHost {
    Font font();

    /** The content rectangle, between the tab rows and the status line. */
    int left();

    int contentWidth();

    int contentTop();

    int contentBottom();

    <T extends GuiEventListener & Renderable & NarratableEntry> T add(T widget);

    /** Clears and re-runs {@code init} of the current panel. */
    void rebuild();

    /** Sends a request to the panel's server feature. The item box's stack goes along; {@code reload} is added. */
    void send(String feature, JsonObject body);

    /** The status line under the content. */
    void status(String text, boolean ok);

    /** The item picked in the header (may be empty). */
    ItemStack stack();

    /** The workbench screen itself, to return to from a sub screen. */
    Screen screen();
}
