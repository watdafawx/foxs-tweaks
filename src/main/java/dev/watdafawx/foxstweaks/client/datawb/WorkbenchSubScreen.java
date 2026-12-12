package dev.watdafawx.foxstweaks.client.datawb;

import com.google.gson.JsonObject;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;

/**
 * A screen opened from the Data Workbench (the recipe studio's editor, picker, templates and rules). While one is the
 * current screen it gets the studio's replies (the rest go on to {@link #workbench()}), and it keeps the workbench's
 * own GUI scale.
 */
public interface WorkbenchSubScreen {
    void receive(JsonObject json);

    /** The workbench this screen returns to. */
    DataWorkbenchScreen workbench();
}
