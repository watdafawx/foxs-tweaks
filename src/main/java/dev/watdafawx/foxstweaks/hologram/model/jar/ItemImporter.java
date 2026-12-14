package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Items, from {@code models/item/*.json}: element models and block parents are baked as they are; flat sprites
 * ({@code builtin/generated}, NeoForge's {@code item_layers}) are extruded one pixel thick the way vanilla's
 * {@code ItemModelGenerator} does. {@code builtin/entity} items are drawn by code and are refused.
 */
public final class ItemImporter implements JarImporter {
    private static final String ITEM_LAYERS = "neoforge:item_layers";
    private static final int MAX_LAYERS = 5;

    @Override
    public String category() {
        return "Items";
    }

    @Override
    public List<Entry> list(AssetSource source) throws IOException {
        JarNames names = new JarNames(source);
        List<Entry> out = new ArrayList<>();
        Set<AssetId> overrides = new HashSet<>();
        List<AssetId> ids = new ArrayList<>();
        for (String ns : source.namespaces()) {
            for (String path : source.list(ns, "models/item/", ".json")) {
                AssetId id = new AssetId(ns, path.substring("models/item/".length(), path.length() - ".json".length()));
                ids.add(id);
                collectOverrides(source, ns, path, overrides);
            }
        }
        // A model only reached through another item's "overrides" (a drawn bow, an armour trim) is a state of
        // that item, not an item; armour trims even need textures the game makes at run time.
        for (AssetId id : ids)
            if (!overrides.contains(new AssetId(id.namespace(), "item/" + id.path())))
                out.add(new Entry(id.toString(), names.name(id, "item", "block"), List.of()));
        out.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));
        return out;
    }

    private static void collectOverrides(AssetSource source, String ns, String path, Set<AssetId> into) {
        try {
            JsonObject json = source.json(ns, path);
            if (json == null || !json.has("overrides") || !json.get("overrides").isJsonArray())
                return;
            for (JsonElement e : json.getAsJsonArray("overrides"))
                if (e.isJsonObject() && e.getAsJsonObject().has("model")) {
                    AssetId target = AssetId.parse(e.getAsJsonObject().get("model").getAsString());
                    if (!target.equals(new AssetId(ns, "item/" + path.substring("models/item/".length(),
                            path.length() - ".json".length()))))
                        into.add(target);
                }
        } catch (IOException | RuntimeException e) {
            // unreadable: listed anyway, and build() says what is wrong
        }
    }

    @Override
    public Result build(AssetSource source, Entry entry, String variant, int tint) throws IOException {
        AssetId id = AssetId.parse(entry.id());
        BakeContext context = new BakeContext(source);
        context.tint(tint);
        ResolvedModel model = context.resolver().resolve(new AssetId(id.namespace(), "item/" + id.path()));
        if (ITEM_LAYERS.equals(model.loader()) || model.geometry() == null && model.generated()) {
            generated(model, context);
        } else if (model.geometry() != null) {
            context.bake(model);
        } else if (model.builtinEntity()) {
            throw new IOException(entry.name() + " is drawn by code (builtin/entity): there is no model to take");
        }
        return BlockImporter.finish(context, entry.name(), "");
    }

    /** Vanilla's flat item: each {@code layerN} texture as a front, a back and the edges of its opaque pixels. */
    private static void generated(ResolvedModel model, BakeContext context) throws IOException {
        JsonArray emissiveLayers = emissiveLayers(model.geometry());
        JsonArray elements = new JsonArray();
        for (int layer = 0; layer < MAX_LAYERS; layer++) {
            String key = "layer" + layer;
            if (!model.textures().containsKey(key))
                break;
            AssetId texture = model.texture("#" + key);
            if (texture == null)
                continue;
            boolean[][] solid = solid(context.source(), texture);
            if (solid == null) {
                context.builder().warn("Missing texture " + texture + " (does it belong to another mod?)");
                continue;
            }
            boolean emissive = contains(emissiveLayers, layer);
            // Vanilla gives layer N tint index N; item colour handlers almost always only colour layer 0.
            int tintIndex = layer == 0 ? 0 : -1;
            elements.add(element(new float[] { 0, 0, 7.5F }, new float[] { 16, 16, 8.5F }, key, tintIndex, emissive,
                    "south", new float[] { 0, 0, 16, 16 }, "north", new float[] { 16, 0, 0, 16 }));
            sides(solid, key, tintIndex, emissive, elements);
        }
        if (elements.isEmpty()) {
            context.builder().warn("The item names no layer0 texture");
            return;
        }
        JsonObject json = new JsonObject();
        json.add("elements", elements);
        // The layers keep their names, so the face textures resolve through the item's own texture variables.
        context.bake(context.resolver().resolve(json, model));
    }

    private static JsonArray emissiveLayers(JsonObject geometry) {
        if (geometry == null)
            return new JsonArray();
        if (geometry.has("emissive_layers") && geometry.get("emissive_layers").isJsonArray())
            return geometry.getAsJsonArray("emissive_layers");
        // 1.21 item_layers: "neoforge_data": {"0": {"block_light": 15}}.
        JsonArray out = new JsonArray();
        if (geometry.has("neoforge_data") && geometry.get("neoforge_data").isJsonObject())
            for (var e : geometry.getAsJsonObject("neoforge_data").entrySet())
                if (e.getValue().isJsonObject() && e.getValue().getAsJsonObject().has("block_light")
                        && e.getValue().getAsJsonObject().get("block_light").getAsInt() >= 8)
                    try {
                        out.add(Integer.parseInt(e.getKey()));
                    } catch (NumberFormatException ignored) {
                        // not a layer index
                    }
        return out;
    }

    private static boolean contains(JsonArray array, int value) {
        for (JsonElement e : array)
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() && e.getAsInt() == value)
                return true;
        return false;
    }

    /**
     * The sprite's opaque pixels, [y][x] over one frame; a pixel counts if any animation frame shows it, as in
     * vanilla. Null when the texture is missing.
     */
    private static boolean[][] solid(AssetSource source, AssetId texture) throws IOException {
        String path = "textures/" + texture.path() + ".png";
        byte[] png = source.read(texture.namespace(), path);
        if (png == null)
            return null;
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        if (image == null)
            throw new IOException("Not a usable PNG: " + texture);
        int w = image.getWidth(), h = image.getHeight();
        int fw = w, fh = h;
        byte[] mcmeta = source.read(texture.namespace(), path + ".mcmeta");
        if (mcmeta != null) {
            try {
                JsonObject root = JsonParser.parseString(new String(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("animation")) {
                    JsonObject a = root.getAsJsonObject("animation");
                    boolean hasW = a.has("width"), hasH = a.has("height");
                    fw = hasW ? a.get("width").getAsInt() : hasH ? w : Math.min(w, h);
                    fh = hasH ? a.get("height").getAsInt() : hasW ? h : Math.min(w, h);
                    if (fw < 1 || fh < 1 || fw > w || fh > h) {
                        fw = w;
                        fh = h;
                    }
                }
            } catch (RuntimeException ignored) {
                // a broken mcmeta is a still image
            }
        }
        if (fw > 512 || fh > 512)
            throw new IOException("Item sprite " + texture + " is too large to extrude (" + fw + "x" + fh + ")");
        boolean alpha = image.getColorModel().hasAlpha();
        boolean[][] out = new boolean[fh][fw];
        int columns = w / fw, frames = columns * (h / fh);
        for (int f = 0; f < frames; f++) {
            int ox = f % columns * fw, oy = f / columns * fh;
            for (int y = 0; y < fh; y++)
                for (int x = 0; x < fw; x++)
                    if (!alpha || image.getRGB(ox + x, oy + y) >>> 24 != 0)
                        out[y][x] = true;
        }
        return out;
    }

    /** Vanilla's span faces: one per pixel row/column edge between opaque and transparent, merged along the edge. */
    private static void sides(boolean[][] solid, String key, int tintIndex, boolean emissive, JsonArray elements) {
        int h = solid.length, w = solid[0].length;
        float sx = 16.0F / w, sy = 16.0F / h;
        // UP/DOWN: anchored on a row y, running along x.
        for (int y = 0; y < h; y++) {
            for (int dir = -1; dir <= 1; dir += 2) {
                int min = -1, max = -1;
                for (int x = 0; x < w; x++) {
                    boolean edge = solid[y][x] && !at(solid, x, y + dir);
                    if (edge) {
                        if (min < 0)
                            min = x;
                        max = x;
                    }
                }
                if (min < 0)
                    continue;
                // Image rows run down; model y runs up. An UP face sits on the pixel's top edge.
                boolean up = dir < 0;
                float yEdge = 16.0F - (up ? y : y + 1) * sy;
                float[] uv = { min * sx, y * sy, (max + 1) * sx, (y + 1) * sy };
                elements.add(element(new float[] { min * sx, yEdge, 7.5F }, new float[] { (max + 1) * sx, yEdge, 8.5F },
                        key, tintIndex, emissive, up ? "up" : "down", uv, null, null));
            }
        }
        // LEFT/RIGHT (west/east): anchored on a column x, running along y.
        for (int x = 0; x < w; x++) {
            for (int dir = -1; dir <= 1; dir += 2) {
                int min = -1, max = -1;
                for (int y = 0; y < h; y++) {
                    boolean edge = solid[y][x] && !at(solid, x + dir, y);
                    if (edge) {
                        if (min < 0)
                            min = y;
                        max = y;
                    }
                }
                if (min < 0)
                    continue;
                boolean west = dir < 0;
                float xEdge = (west ? x : x + 1) * sx;
                float[] uv = { x * sx, min * sy, (x + 1) * sx, (max + 1) * sy };
                elements.add(element(new float[] { xEdge, 16.0F - (max + 1) * sy, 7.5F },
                        new float[] { xEdge, 16.0F - min * sy, 8.5F }, key, tintIndex, emissive, west ? "west" : "east",
                        uv, null, null));
            }
        }
    }

    private static boolean at(boolean[][] solid, int x, int y) {
        return y >= 0 && y < solid.length && x >= 0 && x < solid[0].length && solid[y][x];
    }

    private static JsonObject element(float[] from, float[] to, String key, int tintIndex, boolean emissive,
                                      String faceA, float[] uvA, String faceB, float[] uvB) {
        JsonObject element = new JsonObject();
        element.add("from", array(from));
        element.add("to", array(to));
        JsonObject faces = new JsonObject();
        faces.add(faceA, face(key, uvA, tintIndex));
        if (faceB != null)
            faces.add(faceB, face(key, uvB, tintIndex));
        element.add("faces", faces);
        if (emissive)
            element.addProperty("light_emission", 15);
        return element;
    }

    private static JsonObject face(String key, float[] uv, int tintIndex) {
        JsonObject face = new JsonObject();
        face.addProperty("texture", "#" + key);
        face.add("uv", array(uv));
        if (tintIndex >= 0)
            face.addProperty("tintindex", tintIndex);
        return face;
    }

    private static JsonArray array(float[] values) {
        JsonArray out = new JsonArray();
        for (float v : values)
            out.add(v);
        return out;
    }
}
