package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;

/**
 * Collects textured quads into a {@link ModelData}. Positions are blocks, Y up, in the space of the node they are
 * added to; UVs are 0..1 of one texture frame with v down, as in the image.
 */
public final class ModelBuilder {
    private record Bucket(int node, int texture, int argb, int alphaMode, boolean doubleSided, boolean emissive) {
    }

    private static final class Mesh {
        final List<float[]> pos = new ArrayList<>();
        final List<float[]> uv = new ArrayList<>();
        final List<float[]> normal = new ArrayList<>();
    }

    private final ModelData data = new ModelData();
    private final Map<String, Integer> textures = new HashMap<>();
    private final List<Integer> alphaModes = new ArrayList<>();
    private final Map<Bucket, Mesh> meshes = new LinkedHashMap<>();
    private final List<String> warnings = new ArrayList<>();
    private int root = -1;

    /** See {@link ModelData#blockAnchored}. */
    public void blockAnchored(boolean anchored) {
        this.data.blockAnchored = anchored;
    }

    /** The node plain (unrigged) geometry goes on, created on first use. */
    public int root() {
        if (this.root < 0)
            this.root = node("model", -1, 0, 0, 0, 0, 0, 0, 1);
        return this.root;
    }

    /** Adds a bone. {@code parent} is -1 or an index returned earlier; translation is relative to the parent. */
    public int node(String name, int parent, float tx, float ty, float tz, float qx, float qy, float qz, float qw) {
        ModelData.Node node = new ModelData.Node();
        node.name = name;
        node.parent = parent;
        node.tx = tx;
        node.ty = ty;
        node.tz = tz;
        node.rx = qx;
        node.ry = qy;
        node.rz = qz;
        node.rw = qw;
        this.data.nodes.add(node);
        return this.data.nodes.size() - 1;
    }

    /** Animations are added to this list directly. */
    public List<ModelData.Animation> animations() {
        return this.data.animations;
    }

    public void warn(String message) {
        if (!this.warnings.contains(message) && this.warnings.size() < 32)
            this.warnings.add(message);
    }

    public List<String> warnings() {
        return this.warnings;
    }

    /**
     * Registers the image once per {@code key} and returns its index. {@code mcmeta} is the sibling
     * {@code .png.mcmeta} file, or null; with an animation section the image becomes a frame strip.
     */
    public int texture(String key, byte[] png, byte[] mcmeta) throws IOException {
        Integer known = this.textures.get(key);
        if (known != null)
            return known;
        if (this.data.textures.size() >= ModelData.MAX_TEXTURES)
            throw new IOException("Too many textures (max " + ModelData.MAX_TEXTURES + ")");

        int[] size = ModelData.pngSize(png);
        if (size == null || size[0] < 1 || size[1] < 1 || size[0] > 8192 || size[1] > 32768
                || (long) size[0] * size[1] > 16L * 1024 * 1024)
            throw new IOException("Not a usable PNG: " + key);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        if (image == null)
            throw new IOException("Not a usable PNG: " + key);

        ModelData.Texture texture = new ModelData.Texture();
        texture.name = key.length() > ModelData.MAX_NAME ? key.substring(key.length() - ModelData.MAX_NAME) : key;
        BufferedImage out = animate(texture, image, animation(mcmeta));

        while (out.getWidth() > ModelData.MAX_TEXTURE_DIMENSION || out.getHeight() > ModelData.MAX_TEXTURE_DIMENSION) {
            out = halve(out, texture.frames);
            warn("Scaled down a large texture: " + key);
        }
        if (out == image) {
            texture.png = png;
        } else {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            texture.png = bytes.toByteArray();
        }
        texture.width = out.getWidth();
        texture.height = out.getHeight();
        this.data.textures.add(texture);
        this.alphaModes.add(alphaMode(out));
        this.textures.put(key, this.data.textures.size() - 1);
        return this.data.textures.size() - 1;
    }

    private static JsonObject animation(byte[] mcmeta) {
        if (mcmeta == null)
            return null;
        try {
            JsonObject root = JsonParser.parseString(new String(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
            return root.has("animation") ? root.getAsJsonObject("animation") : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Fills the texture's frame data and returns the image as a vertical strip (the input itself if it is one). */
    private BufferedImage animate(ModelData.Texture texture, BufferedImage image, JsonObject animation) {
        if (animation == null)
            return image;
        int w = image.getWidth(), h = image.getHeight();
        boolean hasW = animation.has("width"), hasH = animation.has("height");
        // The same frame size rule as vanilla's sprite loader.
        int fw = hasW ? animation.get("width").getAsInt() : hasH ? w : Math.min(w, h);
        int fh = hasH ? animation.get("height").getAsInt() : hasW ? h : Math.min(w, h);
        if (fw < 1 || fh < 1 || fw > w || fh > h)
            return image;
        int columns = w / fw, count = columns * (h / fh);
        int kept = Math.min(count, Math.max(1, ModelData.MAX_TEXTURE_DIMENSION / fh));
        if (kept < count)
            warn("Dropped animation frames from a very long texture");

        int time = animation.has("frametime") ? Math.max(1, animation.get("frametime").getAsInt()) : 1;
        List<int[]> steps = new ArrayList<>();
        if (animation.has("frames")) {
            for (JsonElement e : animation.getAsJsonArray("frames")) {
                int index = e.isJsonObject() ? e.getAsJsonObject().get("index").getAsInt() : e.getAsInt();
                int t = e.isJsonObject() && e.getAsJsonObject().has("time")
                        ? Math.max(1, e.getAsJsonObject().get("time").getAsInt()) : time;
                if (index >= 0 && index < kept && steps.size() < ModelData.MAX_SEQUENCE)
                    steps.add(new int[] { index, Math.min(t, 0xFFFF) });
            }
        } else {
            for (int i = 0; i < Math.min(kept, ModelData.MAX_SEQUENCE); i++)
                steps.add(new int[] { i, Math.min(time, 0xFFFF) });
        }
        if (kept > 1 && !steps.isEmpty()) {
            texture.frames = kept;
            texture.order = steps.stream().mapToInt(s -> s[0]).toArray();
            texture.ticks = steps.stream().mapToInt(s -> s[1]).toArray();
        }

        if (columns == 1 && w == fw && h == fh * texture.frames)
            return image;
        BufferedImage strip = new BufferedImage(fw, fh * texture.frames, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < texture.frames; i++)
            strip.setRGB(0, i * fh, fw, fh, argb(image, i % columns * fw, i / columns * fh, fw, fh), 0, fw);
        return strip;
    }

    /**
     * Pixels as stored. {@code getRGB} treats a grayscale PNG as linear light and brightens it, which would wash
     * out vanilla textures such as water; the game's decoder does not.
     */
    private static int[] argb(BufferedImage image, int x, int y, int w, int h) {
        if (image.getColorModel().getColorSpace().getType() != java.awt.color.ColorSpace.TYPE_GRAY)
            return image.getRGB(x, y, w, h, null, 0, w);
        Raster raster = image.getRaster();
        int bits = image.getSampleModel().getSampleSize(0);
        int max = (1 << bits) - 1;
        int[] out = new int[w * h];
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                int v = raster.getSample(x + i, y + j, 0) * 255 / max;
                int a = raster.getNumBands() > 1 ? raster.getSample(x + i, y + j, 1) * 255 / max : 255;
                out[j * w + i] = a << 24 | v << 16 | v << 8 | v;
            }
        return out;
    }

    private static BufferedImage halve(BufferedImage image, int frames) {
        int w = Math.max(1, image.getWidth() / 2);
        int h = Math.max(1, image.getHeight() / frames / 2) * frames;
        BufferedImage source = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        source.setRGB(0, 0, image.getWidth(), image.getHeight(),
                argb(image, 0, 0, image.getWidth(), image.getHeight()), 0, image.getWidth());
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(source, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static int alphaMode(BufferedImage image) {
        if (!image.getColorModel().hasAlpha())
            return ModelData.ALPHA_OPAQUE;
        int mode = ModelData.ALPHA_OPAQUE;
        for (int pixel : argb(image, 0, 0, image.getWidth(), image.getHeight())) {
            int a = pixel >>> 24;
            if (a == 0)
                mode = ModelData.ALPHA_MASK;
            else if (a < 250)
                return ModelData.ALPHA_BLEND;
        }
        return mode;
    }

    /**
     * One quad: {@code pos} is 4 corners (12 floats) counter-clockwise seen from the front, {@code uv} their 8
     * coordinates, {@code texture} an index from {@link #texture} or -1 for plain colour, {@code argb} a multiplier.
     */
    public void quad(int node, float[] pos, float[] uv, int texture, int argb, boolean doubleSided, boolean emissive) {
        quad(node, pos, uv, texture, argb, doubleSided, emissive, null);
    }

    /**
     * {@link #quad(int, float[], float[], int, int, boolean, boolean)} lit by {@code normals} instead of the face's
     * own: one normal (3 floats) for the whole quad, as the game lights a cross model's slanted planes as if they
     * faced an axis, or one per corner (12 floats), for OBJ's smooth normals. Null computes it.
     */
    public void quad(int node, float[] pos, float[] uv, int texture, int argb, boolean doubleSided, boolean emissive,
                     float[] normals) {
        float[] normal = normals;
        if (normal == null) {
            normal = normal(pos, 0, 1, 2);
            if (normal == null)
                normal = normal(pos, 0, 2, 3);
            if (normal == null)
                return;
        }
        int alpha = texture >= 0 && texture < this.alphaModes.size() ? this.alphaModes.get(texture)
                : ModelData.ALPHA_OPAQUE;
        if (argb >>> 24 < 255)
            alpha = ModelData.ALPHA_BLEND;
        Mesh mesh = this.meshes.computeIfAbsent(new Bucket(node, texture, argb, alpha, doubleSided, emissive),
                k -> new Mesh());
        mesh.pos.add(Arrays.copyOf(pos, 12));
        mesh.uv.add(Arrays.copyOf(uv, 8));
        float[] perCorner = new float[12];
        for (int i = 0; i < 4; i++)
            System.arraycopy(normal, normal.length == 12 ? i * 3 : 0, perCorner, i * 3, 3);
        mesh.normal.add(perCorner);
    }

    private static float[] normal(float[] p, int a, int b, int c) {
        float ux = p[b * 3] - p[a * 3], uy = p[b * 3 + 1] - p[a * 3 + 1], uz = p[b * 3 + 2] - p[a * 3 + 2];
        float vx = p[c * 3] - p[a * 3], vy = p[c * 3 + 1] - p[a * 3 + 1], vz = p[c * 3 + 2] - p[a * 3 + 2];
        float x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return length < 1.0E-9F ? null : new float[] { x / length, y / length, z / length };
    }

    /** Turns the collected quads into meshes and checks the result. Call once. */
    public ModelData build() throws IOException {
        for (var entry : this.meshes.entrySet()) {
            Bucket bucket = entry.getKey();
            Mesh mesh = entry.getValue();
            int quads = mesh.pos.size();
            ModelData.Prim prim = new ModelData.Prim();
            prim.pos = new float[quads * 12];
            prim.nrm = new float[quads * 12];
            prim.uv = new float[quads * 8];
            prim.idx = new int[quads * 6];
            for (int q = 0; q < quads; q++) {
                System.arraycopy(mesh.pos.get(q), 0, prim.pos, q * 12, 12);
                System.arraycopy(mesh.uv.get(q), 0, prim.uv, q * 8, 8);
                System.arraycopy(mesh.normal.get(q), 0, prim.nrm, q * 12, 12);
                int base = q * 4;
                int[] idx = { base, base + 1, base + 2, base, base + 2, base + 3 };
                System.arraycopy(idx, 0, prim.idx, q * 6, 6);
            }
            prim.texture = bucket.texture;
            prim.ca = (bucket.argb >>> 24) / 255.0F;
            prim.cr = (bucket.argb >> 16 & 255) / 255.0F;
            prim.cg = (bucket.argb >> 8 & 255) / 255.0F;
            prim.cb = (bucket.argb & 255) / 255.0F;
            prim.alphaMode = bucket.alphaMode;
            prim.doubleSided = bucket.doubleSided;
            prim.emissive = bucket.emissive;
            this.data.nodes.get(bucket.node).prims.add(prim);
        }
        this.meshes.clear();
        this.data.validate();
        return this.data;
    }
}
