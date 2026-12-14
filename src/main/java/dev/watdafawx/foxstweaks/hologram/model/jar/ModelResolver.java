package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Loads model files and applies their {@code parent} chains. */
public final class ModelResolver {
    private static final int MAX_DEPTH = 32;
    private final AssetSource source;

    public ModelResolver(AssetSource source) {
        this.source = source;
    }

    public ResolvedModel resolve(AssetId id) throws IOException {
        JsonObject json = load(id);
        if (json == null)
            throw new IOException("Missing model " + id);
        return walk(id.toString(), json, new LinkedHashMap<>());
    }

    /**
     * A model written inline (a composite's child, say). Texture variables it and its parents do not set are taken
     * from {@code context}.
     */
    public ResolvedModel resolve(JsonObject inline, ResolvedModel context) throws IOException {
        ResolvedModel own = walk(context == null ? "inline" : context.name(), inline, new LinkedHashMap<>());
        if (context == null)
            return own;
        Map<String, String> textures = new LinkedHashMap<>(context.textures());
        textures.putAll(own.textures());
        return new ResolvedModel(own.name(), textures, own.geometry(), own.generated(), own.builtinEntity());
    }

    private JsonObject load(AssetId id) throws IOException {
        return this.source.json(id.namespace(), "models/" + id.path() + ".json");
    }

    private ResolvedModel walk(String name, JsonObject json, Map<String, String> textures) throws IOException {
        JsonObject geometry = null;
        JsonElement transform = null;
        JsonObject visibility = new JsonObject();
        boolean generated = false, entity = false;
        JsonObject at = json;
        for (int depth = 0; at != null; depth++) {
            if (depth >= MAX_DEPTH)
                throw new IOException("Model parents go in a circle: " + name);
            if (at.has("textures") && at.get("textures").isJsonObject())
                for (Map.Entry<String, JsonElement> e : at.getAsJsonObject("textures").entrySet())
                    if (e.getValue().isJsonPrimitive())
                        textures.putIfAbsent(e.getKey(), e.getValue().getAsString());
            if (geometry == null && (at.has("elements") || at.has("loader")))
                geometry = at;
            if (transform == null && at.has("transform"))
                transform = at.get("transform");
            if (at.has("visibility"))
                for (var entry : at.getAsJsonObject("visibility").entrySet())
                    if (!visibility.has(entry.getKey()))
                        visibility.add(entry.getKey(), entry.getValue());
            if (!at.has("parent"))
                break;
            AssetId parent = AssetId.parse(at.get("parent").getAsString());
            if (parent.path().startsWith("builtin/")) {
                generated = parent.path().equals("builtin/generated");
                entity = parent.path().equals("builtin/entity");
                break;
            }
            at = load(parent);
            if (at == null)
                throw new IOException("Missing parent model " + parent);
        }
        if (geometry != null && (transform != null || !visibility.isEmpty())) {
            geometry = geometry.deepCopy();
            if (transform != null)
                geometry.add("transform", transform);
            if (!visibility.isEmpty())
                geometry.add("visibility", visibility);
        }
        return new ResolvedModel(name, textures, geometry, generated, entity);
    }
}
