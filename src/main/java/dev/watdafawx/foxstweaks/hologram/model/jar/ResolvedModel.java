package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * A model file with its parent chain applied.
 *
 * @param name          what to call it in warnings
 * @param textures      the merged texture variables, the child's winning
 * @param geometry      the nearest model in the chain that has {@code elements} or a {@code loader}; null if none
 * @param generated     the chain ends in {@code builtin/generated} (a flat item sprite)
 * @param builtinEntity the chain ends in {@code builtin/entity} (drawn by code, nothing to take)
 */
public record ResolvedModel(String name, Map<String, String> textures, JsonObject geometry, boolean generated,
                            boolean builtinEntity) {
    /** The custom loader id that owns the geometry, or null for ordinary elements. */
    public String loader() {
        if (this.geometry == null || !this.geometry.has("loader"))
            return null;
        var loader = this.geometry.get("loader");
        return loader.isJsonObject() ? loader.getAsJsonObject().get("id").getAsString() : loader.getAsString();
    }

    public JsonArray elements() {
        return this.geometry != null && this.geometry.has("elements") ? this.geometry.getAsJsonArray("elements") : null;
    }

    /** Follows {@code #variables} to a texture id, or null when the chain is broken. */
    public AssetId texture(String reference) {
        String at = reference;
        // Some models leave the # off; vanilla still reads a bare variable name as one.
        if (!at.startsWith("#") && at.indexOf(':') < 0 && this.textures.containsKey(at))
            at = "#" + at;
        for (int i = 0; i < 16 && at != null; i++) {
            if (!at.startsWith("#"))
                return AssetId.parse(at);
            at = this.textures.get(at.substring(1));
        }
        return null;
    }
}
