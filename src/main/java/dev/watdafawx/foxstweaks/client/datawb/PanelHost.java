package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;

import net.minecraft.client.gui.components.AbstractWidget;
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

    /** Where lists and editors start, under the tool row. */
    int bodyTop();

    /** Places the tool row's widgets, first to last; the first takes what the others leave, null is a wider gap. Add them yourself. */
    void tools(AbstractWidget first, AbstractWidget... rest);

    /** Top y and height of the unified bottom bar (status left, write/page actions right). */
    int actionBarY();

    int actionBarHeight();

    /** Tells the workbench how many pixels on the right of the bottom bar are occupied by this panel's actions. */
    void reserveBottomRight(int width);

    /** True when a widget lies inside the content area or inside the unified bottom action bar. */
    default boolean inBounds(int x, int y, int w, int h) {
        if (x < left() || x + w > left() + contentWidth())
            return false;

        boolean inContent = y >= contentTop() && y + h <= contentBottom();
        boolean inAction = y >= actionBarY() && y + h <= actionBarY() + actionBarHeight();
        return inContent || inAction;
    }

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
