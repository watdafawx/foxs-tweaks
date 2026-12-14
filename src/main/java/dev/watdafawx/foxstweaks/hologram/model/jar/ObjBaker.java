package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import com.google.gson.JsonObject;
import dev.watdafawx.foxstweaks.hologram.model.ModelData;

/** NeoForge's OBJ dialect: resource materials, named components and block-unit coordinates. */
public final class ObjBaker implements LoaderBaker {
    private static final Pattern TEXTURE_PATH = Pattern.compile("(?:.*[\\\\/]assets[\\\\/](?<namespace>[a-z_-]+)[\\\\/]textures[\\\\/])?(?<path>[a-z_\\\\/-]+)\\.png");

    private static final class Material {
        String texture;
        float[] diffuse = {1, 1, 1, 1};
        float ambient;
        int tint = -1;
    }

    public boolean handles(String loader) {
        return loader.equals("neoforge:obj") || loader.equals("forge:obj");
    }

    public void bake(ResolvedModel model, BakeContext context) throws IOException {
        JsonObject json = model.geometry();
        if (!json.has("model"))
            throw new IOException("OBJ loader requires model: " + model.name());
        AssetId location = AssetId.parse(json.get("model").getAsString());
        try {
            parse(model, context, location);
        } catch (RuntimeException e) {
            throw new IOException("Invalid OBJ " + location + ": " + e.getMessage(), e);
        }
    }

    private static void parse(ResolvedModel model, BakeContext context, AssetId location) throws IOException {
        JsonObject json = model.geometry();
        boolean flipV = bool(json, "flip_v", false);
        boolean emissiveAmbient = bool(json, "emissive_ambient", true);
        // automatic_culling and shade_quads affect world neighbours/lighting, not standalone geometry.
        List<float[]> positions = new ArrayList<>(), uvs = new ArrayList<>(), normals = new ArrayList<>();
        Map<String, Material> materials = new HashMap<>();
        String override = json.has("mtl_override") ? json.get("mtl_override").getAsString() : null;
        if (override != null)
            materials = materials(context.source(), relative(location, override));
        Material material = null;
        String group = null, object = null;
        boolean objectAboveGroup = false;
        int faceCount = 0;
        for (String[] line : lines(context.source(), location)) {
            switch (line[0]) {
                case "mtllib" -> {
                    if (override == null)
                        materials = materials(context.source(), relative(location, line[1]));
                }
                case "usemtl" -> {
                    String name = String.join(" ", java.util.Arrays.copyOfRange(line, 1, line.length));
                    material = materials.get(name);
                    if (material == null)
                        throw new IOException("Missing OBJ material " + name + " in " + location);
                }
                case "v" -> {
                    if (positions.size() >= ModelData.MAX_VERTICES)
                        throw new IOException("Too many OBJ positions");
                    float[] p = vector(line, 4);
                    if (p[3] == 0) throw new IOException("OBJ vertex has zero homogeneous weight");
                    positions.add(new float[] {p[0] / p[3], p[1] / p[3], p[2] / p[3]});
                }
                case "vt" -> {
                    if (uvs.size() >= ModelData.MAX_VERTICES)
                        throw new IOException("Too many OBJ texture coordinates");
                    uvs.add(vector(line, 2));
                }
                case "vn" -> {
                    if (normals.size() >= ModelData.MAX_VERTICES)
                        throw new IOException("Too many OBJ normals");
                    normals.add(vector(line, 3));
                }
                case "vc" -> context.builder().warn("OBJ vertex colours are not supported; material colour kept");
                case "g" -> {
                    if (objectAboveGroup) object = group + "/" + line[1];
                    else { group = line[1]; object = null; }
                }
                case "o" -> {
                    if (objectAboveGroup || group == null) {
                        objectAboveGroup = true;
                        group = line[1];
                        object = null;
                    } else object = group + "/" + line[1];
                }
                case "f" -> {
                    if (++faceCount > ModelData.MAX_TRIANGLES / 2)
                        throw new IOException("Too many OBJ faces");
                    if (material == null || !CompositeBaker.visible(json, group == null ? "" : group)
                            || object != null && !CompositeBaker.visible(json, object))
                        continue;
                    if (line.length < 4) throw new IOException("OBJ face requires at least three vertices");
                    if (line.length > 5)
                        context.builder().warn("OBJ polygon uses its first four vertices, as in NeoForge");
                    float[] pos = new float[12], uv = new float[8], normal = new float[12];
                    boolean hasNormals = !normals.isEmpty();
                    float[][] defaults = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
                    for (int i = 0; i < 4; i++) {
                        String[] indices = line[Math.min(i + 1, line.length - 1)].split("/", -1);
                        float[] p = positions.get(index(indices[0], positions.size()));
                        System.arraycopy(p, 0, pos, i * 3, 3);
                        float[] t = indices.length > 1 && !uvs.isEmpty()
                                ? uvs.get(index(indices[1], uvs.size())) : defaults[i];
                        uv[i * 2] = t[0];
                        uv[i * 2 + 1] = flipV ? 1 - t[1] : t[1];
                        if (indices.length > 2 && !normals.isEmpty())
                            System.arraycopy(normals.get(index(indices[2], normals.size())), 0, normal, i * 3, 3);
                        else
                            hasNormals = false;
                    }
                    int texture = material.texture == null ? -1 : context.texture(model, texture(material.texture));
                    if (material.texture == null)
                        context.builder().warn("OBJ material has no diffuse texture");
                    float[] c = material.diffuse;
                    int tint = material.tint >= 0 ? context.tint() : 0xFFFFFF;
                    int argb = channel(c[3]) << 24 | channel(c[0] * ((tint >> 16 & 255) / 255F)) << 16
                            | channel(c[1] * ((tint >> 8 & 255) / 255F)) << 8 | channel(c[2] * ((tint & 255) / 255F));
                    context.quad(pos, uv, texture, argb, false, emissiveAmbient && (int) (material.ambient * 15) >= 8,
                            hasNormals ? normal : null);
                }
            }
        }
    }

    private static int channel(float value) {
        return Math.max(0, Math.min(255, (int) (value * 255)));
    }

    private static String texture(String name) {
        if (name.startsWith("#")) return name;
        var match = TEXTURE_PATH.matcher(name);
        if (!match.matches()) return name;
        String namespace = match.group("namespace");
        return (namespace == null ? "" : namespace + ":") + match.group("path").replace('\\', '/');
    }

    private static int index(String value, int count) {
        int i = value.isEmpty() ? 0 : Integer.parseInt(value);
        int index = i < 0 ? count + i : i - 1;
        if (index < 0 || index >= count) throw new IllegalArgumentException("OBJ index out of range: " + value);
        return index;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        return json.has(key) ? json.get(key).getAsBoolean() : fallback;
    }

    private static AssetId relative(AssetId model, String path) {
        return path.contains(":") ? AssetId.parse(path)
                : new AssetId(model.namespace(), model.path().substring(0, model.path().lastIndexOf('/') + 1) + path);
    }

    private static Map<String, Material> materials(AssetSource source, AssetId id) throws IOException {
        Map<String, Material> out = new HashMap<>();
        Material current = null;
        for (String[] line : lines(source, id)) {
            if (line[0].equals("newmtl")) {
                current = new Material();
                out.put(String.join(" ", java.util.Arrays.copyOfRange(line, 1, line.length)), current);
            } else if (current != null) {
                switch (line[0]) {
                    case "Kd" -> current.diffuse = vector(line, 4);
                    case "Ka" -> {
                        float[] c = vector(line, 4);
                        current.ambient = (c[0] + c[1] + c[2]) / 3;
                    }
                    case "map_Kd" -> current.texture = line[line.length - 1];
                    case "forge_TintIndex", "neoforge_TintIndex" -> current.tint = Integer.parseInt(line[1]);
                    // NeoForge parses d/Tr but does not use them in makeQuad; Kd's optional alpha wins.
                }
            }
        }
        return out;
    }

    private static float[] vector(String[] line, int length) {
        float[] v = new float[length];
        if (length == 4 && line.length > 1) v[3] = 1;
        for (int i = 0; i < Math.min(length, line.length - 1); i++) {
            v[i] = Float.parseFloat(line[i + 1]);
            if (!Float.isFinite(v[i])) throw new IllegalArgumentException("Non-finite OBJ coordinate");
        }
        return v;
    }

    private static List<String[]> lines(AssetSource source, AssetId id) throws IOException {
        byte[] bytes = source.read(id.namespace(), id.path());
        if (bytes == null) throw new IOException("Missing OBJ resource " + id);
        String text = new String(bytes, StandardCharsets.UTF_8).replace("\\\r\n", " ").replace("\\\n", " ");
        List<String[]> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            line = line.strip();
            if (!line.isEmpty() && !line.startsWith("#")) out.add(line.split("[\\t ]+"));
        }
        return out;
    }
}
