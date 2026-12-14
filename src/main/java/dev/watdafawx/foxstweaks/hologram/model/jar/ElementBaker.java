package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Vanilla {@code elements}: boxes in 0..16 units with per-face UVs, following vanilla's FaceBakery conventions. */
public final class ElementBaker {
    private enum Face {
        DOWN("down"), UP("up"), NORTH("north"), SOUTH("south"), WEST("west"), EAST("east");

        final String key;

        Face(String key) {
            this.key = key;
        }
    }

    private ElementBaker() {
    }

    public static void bake(ResolvedModel model, BakeContext context) throws IOException {
        for (JsonElement e : model.elements())
            element(model, e.getAsJsonObject(), context);
    }

    private static void element(ResolvedModel model, JsonObject element, BakeContext context) throws IOException {
        float[] from = floats(element.getAsJsonArray("from"), 3);
        float[] to = floats(element.getAsJsonArray("to"), 3);
        Matrix4f rotation = element.has("rotation") ? rotation(element.getAsJsonObject("rotation")) : null;
        boolean emissive = emissive(element);
        JsonObject faces = element.getAsJsonObject("faces");
        if (faces == null)
            return;
        for (Face face : Face.values()) {
            if (!faces.has(face.key))
                continue;
            JsonObject spec = faces.getAsJsonObject(face.key);
            if (!spec.has("texture"))
                continue;
            int texture = context.texture(model, spec.get("texture").getAsString());
            if (texture < 0)
                continue;
            float[] uv = spec.has("uv") ? floats(spec.getAsJsonArray("uv"), 4) : defaultUv(face, from, to);
            int turns = spec.has("rotation") ? Math.floorMod(spec.get("rotation").getAsInt() / 90, 4) : 0;
            float[] pos = corners(face, from, to);
            float[] coords = new float[8];
            Vector3f v = new Vector3f();
            for (int i = 0; i < 4; i++) {
                v.set(pos[i * 3] / 16.0F, pos[i * 3 + 1] / 16.0F, pos[i * 3 + 2] / 16.0F);
                if (rotation != null)
                    rotation.transformPosition(v);
                pos[i * 3] = v.x;
                pos[i * 3 + 1] = v.y;
                pos[i * 3 + 2] = v.z;
                int corner = (i + turns) % 4;
                coords[i * 2] = uv[corner == 0 || corner == 1 ? 0 : 2] / 16.0F;
                coords[i * 2 + 1] = uv[corner == 0 || corner == 3 ? 1 : 3] / 16.0F;
            }
            boolean tinted = spec.has("tintindex") && spec.get("tintindex").getAsInt() >= 0;
            int argb = 0xFF000000 | (tinted ? context.tint() : 0xFFFFFF);
            context.quad(pos, coords, texture, argb, false, emissive || emissive(spec));
        }
    }

    /** The four corners of a face in 0..16 units, in vanilla's vertex order. */
    private static float[] corners(Face face, float[] a, float[] b) {
        float x0 = a[0], y0 = a[1], z0 = a[2], x1 = b[0], y1 = b[1], z1 = b[2];
        return switch (face) {
            case DOWN -> new float[] { x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1 };
            case UP -> new float[] { x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0 };
            case NORTH -> new float[] { x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0 };
            case SOUTH -> new float[] { x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1 };
            case WEST -> new float[] { x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1 };
            case EAST -> new float[] { x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0 };
        };
    }

    private static float[] defaultUv(Face face, float[] a, float[] b) {
        return switch (face) {
            case DOWN -> new float[] { a[0], 16 - b[2], b[0], 16 - a[2] };
            case UP -> new float[] { a[0], a[2], b[0], b[2] };
            case NORTH -> new float[] { 16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1] };
            case SOUTH -> new float[] { a[0], 16 - b[1], b[0], 16 - a[1] };
            case WEST -> new float[] { a[2], 16 - b[1], b[2], 16 - a[1] };
            case EAST -> new float[] { 16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1] };
        };
    }

    private static Matrix4f rotation(JsonObject rotation) {
        float[] origin = rotation.has("origin") ? floats(rotation.getAsJsonArray("origin"), 3) : new float[] { 8, 8, 8 };
        float angle = rotation.has("angle") ? rotation.get("angle").getAsFloat() : 0.0F;
        String axis = rotation.has("axis") ? rotation.get("axis").getAsString() : "y";
        float radians = (float) Math.toRadians(angle);
        Matrix4f m = new Matrix4f().translate(origin[0] / 16.0F, origin[1] / 16.0F, origin[2] / 16.0F);
        float stretch = 1.0F;
        if (rotation.has("rescale") && rotation.get("rescale").getAsBoolean() && Math.abs(angle) < 90.0F)
            stretch = 1.0F / (float) Math.cos(radians);
        switch (axis) {
            case "x" -> m.rotateX(radians).scale(1.0F, stretch, stretch);
            case "z" -> m.rotateZ(radians).scale(stretch, stretch, 1.0F);
            default -> m.rotateY(radians).scale(stretch, 1.0F, stretch);
        }
        return m.translate(-origin[0] / 16.0F, -origin[1] / 16.0F, -origin[2] / 16.0F);
    }

    /** Vanilla's {@code light_emission} or NeoForge's {@code neoforge_data.block_light}, at half brightness or more. */
    private static boolean emissive(JsonObject o) {
        if (o.has("light_emission") && o.get("light_emission").getAsInt() >= 8)
            return true;
        for (String key : new String[] { "neoforge_data", "forge_data" })
            if (o.has(key) && o.getAsJsonObject(key).has("block_light")
                    && o.getAsJsonObject(key).get("block_light").getAsInt() >= 8)
                return true;
        return false;
    }

    private static float[] floats(JsonArray array, int length) {
        float[] out = new float[length];
        for (int i = 0; i < length; i++)
            out[i] = array.get(i).getAsFloat();
        return out;
    }
}
