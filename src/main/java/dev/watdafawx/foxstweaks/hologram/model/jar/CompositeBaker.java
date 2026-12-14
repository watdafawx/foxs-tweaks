package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import com.google.gson.JsonObject;

/** Named child geometries; hidden components never enter the exported mesh. */
public final class CompositeBaker implements LoaderBaker {
    public boolean handles(String loader) {
        return loader.equals("neoforge:composite") || loader.equals("forge:composite");
    }

    public void bake(ResolvedModel model, BakeContext context) throws IOException {
        JsonObject json = model.geometry();
        JsonObject children = json.getAsJsonObject("children");
        if (children == null || children.size() == 0)
            throw new IOException("Composite model requires children: " + model.name());
        if (json.has("item_render_order"))
            for (var name : json.getAsJsonArray("item_render_order"))
                if (!children.has(name.getAsString()))
                    throw new IOException("Composite item_render_order references missing child " + name.getAsString());
        for (var child : children.entrySet())
            if (visible(json, child.getKey()))
                context.bake(context.resolver().resolve(child.getValue().getAsJsonObject(), model));
    }

    static boolean visible(JsonObject json, String name) {
        JsonObject visibility = json.getAsJsonObject("visibility");
        return visibility == null || !visibility.has(name) || visibility.get(name).getAsBoolean();
    }
}
