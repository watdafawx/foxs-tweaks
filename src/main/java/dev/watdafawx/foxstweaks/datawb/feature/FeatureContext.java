package dev.watdafawx.foxstweaks.datawb.feature;

import java.util.function.BiConsumer;

import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.datawb.DataWorkbench;
import dev.watdafawx.foxstweaks.datawb.DataWorkbenchNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** One request of a plug-in editor (a {@link WorkbenchFeature}), on the server thread. */
public record FeatureContext(ServerPlayer player, String feature, JsonObject body, ItemStack stack) {

    /** Sends a reply to this feature's panel; {@code kind}, {@code feature}, {@code permitted} are filled in. */
    public void reply(JsonObject out) {
        out.addProperty("kind", "feature");
        out.addProperty("feature", feature);
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbenchNetwork.send(player, out);
    }

    public void message(boolean ok, String text) {
        JsonObject out = new JsonObject();
        out.addProperty("ok", ok);
        out.addProperty("message", text);
        reply(out);
    }

    /** Call before writing anything: answers with the reason and returns false when the player may not write now. */
    public boolean checkWrite() {
        if (!DataWorkbench.mayEdit(player)) {
            message(false, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return false;
        }

        if (DataWorkbench.isReloading()) {
            message(false, "A reload is still running; try again in a moment.");
            return false;
        }

        return true;
    }

    /** The output picked on the screen (body {@code target}), else the default one. */
    public DataWorkbench.Target target() {
        DataWorkbench.Target t = body.has("target") ? DataWorkbench.Target.byId(body.get("target").getAsString()) : null;
        return t != null && t.available() ? t : DataWorkbench.defaultTarget();
    }

    /**
     * End of every write: reloads (or, with Auto off, reminds) and then calls {@code done} with (ok, tail), where tail
     * completes "Saved X" into a sentence.
     */
    public void afterWrite(BiConsumer<Boolean, String> done) {
        DataWorkbenchNetwork.afterWrite(player, body, done);
    }
}
