package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** NeoForge TRSR JSON, including its historical opposing-corner default origin. */
final class RootTransform {
    private RootTransform() {}

    static Matrix4f parse(JsonElement value) throws IOException {
        try {
            if (value.isJsonPrimitive()) {
                if (!value.getAsString().equals("identity"))
                    throw new IllegalArgumentException("Unknown transform " + value);
                return new Matrix4f();
            }
            if (value.isJsonArray())
                return matrix(value);
            JsonObject o = value.getAsJsonObject();
            if (o.has("matrix")) {
                if (o.size() != 1)
                    throw new IllegalArgumentException("Matrix cannot be combined with TRSR fields");
                return matrix(o.get("matrix"));
            }
            for (String key : o.keySet())
                if (!java.util.Set.of("translation", "rotation", "left_rotation", "scale", "right_rotation", "post-rotation", "origin").contains(key))
                    throw new IllegalArgumentException("Unknown transform field " + key);
            if (o.has("rotation") && o.has("left_rotation") || o.has("right_rotation") && o.has("post-rotation"))
                throw new IllegalArgumentException("Rotation aliases cannot be combined");
            Vector3f origin = new Vector3f(1);
            if (o.has("origin")) {
                JsonElement e = o.get("origin");
                origin = e.isJsonArray() ? vector(e) : switch (e.getAsString()) {
                    case "center" -> new Vector3f(.5F);
                    case "corner" -> new Vector3f();
                    case "opposing-corner" -> new Vector3f(1);
                    default -> throw new IllegalArgumentException("Invalid transform origin");
                };
            }
            Matrix4f m = new Matrix4f().translate(origin);
            if (o.has("translation")) m.translate(vector(o.get("translation")));
            if (o.has("rotation")) m.rotate(rotation(o.get("rotation")));
            else if (o.has("left_rotation")) m.rotate(rotation(o.get("left_rotation")));
            if (o.has("scale")) {
                JsonElement scale = o.get("scale");
                m.scale(scale.isJsonArray() ? vector(scale) : new Vector3f(scale.getAsFloat()));
            }
            if (o.has("right_rotation")) m.rotate(rotation(o.get("right_rotation")));
            else if (o.has("post-rotation")) m.rotate(rotation(o.get("post-rotation")));
            return m.translate(-origin.x, -origin.y, -origin.z);
        } catch (RuntimeException e) {
            throw new IOException("Invalid root transform: " + e.getMessage(), e);
        }
    }

    private static Matrix4f matrix(JsonElement e) {
        var rows = e.getAsJsonArray();
        if (rows.size() != 3) throw new IllegalArgumentException("Matrix needs 3 rows");
        Matrix4f m = new Matrix4f();
        for (int r = 0; r < 3; r++) {
            var row = rows.get(r).getAsJsonArray();
            if (row.size() != 4) throw new IllegalArgumentException("Matrix needs 4 columns");
            for (int c = 0; c < 4; c++) m.set(c, r, row.get(c).getAsFloat());
        }
        return m.determineProperties();
    }

    private static Vector3f vector(JsonElement e) {
        var a = e.getAsJsonArray();
        if (a.size() != 3) throw new IllegalArgumentException("Expected 3 components");
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static Quaternionf rotation(JsonElement e) {
        if (e.isJsonObject()) {
            var o = e.getAsJsonObject();
            if (o.size() != 1) throw new IllegalArgumentException("Expected one rotation axis");
            var axis = o.entrySet().iterator().next();
            float angle = (float) Math.toRadians(axis.getValue().getAsFloat());
            return switch (axis.getKey()) {
                case "x" -> new Quaternionf().rotationX(angle);
                case "y" -> new Quaternionf().rotationY(angle);
                case "z" -> new Quaternionf().rotationZ(angle);
                default -> throw new IllegalArgumentException("Unknown rotation axis");
            };
        }
        var a = e.getAsJsonArray();
        if (!a.isEmpty() && a.get(0).isJsonObject()) {
            Quaternionf q = new Quaternionf();
            for (var axis : a) q.mul(rotation(axis));
            return q;
        }
        if (a.size() == 3) {
            Vector3f v = vector(e).mul((float) Math.PI / 180);
            return new Quaternionf().rotationXYZ(v.x, v.y, v.z);
        }
        if (a.size() != 4) throw new IllegalArgumentException("Expected Euler or quaternion rotation");
        return new Quaternionf(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat(), a.get(3).getAsFloat());
    }
}
