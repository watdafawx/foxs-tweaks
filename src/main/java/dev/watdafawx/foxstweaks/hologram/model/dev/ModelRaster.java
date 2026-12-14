package dev.watdafawx.foxstweaks.hologram.model.dev;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.imageio.ImageIO;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;

/**
 * A throwaway software rasteriser for eyeballing imported models without the game: a three-quarter view from the
 * south-east and above, nearest texel sampling, alpha cutout, a fixed light. Only root-level, unrigged prims are
 * drawn (what jar imports produce). Back faces are culled unless the prim is double sided.
 */
public final class ModelRaster {
    private ModelRaster() {
    }

    public static void write(ModelData model, Path png, int size) throws IOException {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        float[] depth = new float[size * size];
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        for (int i = 0; i < size * size; i++)
            out.setRGB(i % size, i / size, ((i % size / 8 + i / size / 8) & 1) == 0 ? 0xFF2A2F38 : 0xFF323843);

        List<BufferedImage> textures = new ArrayList<>();
        for (ModelData.Texture t : model.textures)
            textures.add(ImageIO.read(new ByteArrayInputStream(t.png)));

        // Camera: yaw 225 (looking north-west from the south-east), pitch 30 down; orthographic. Centre the block
        // space (0..1, a little taller for doors) in the picture.
        double yaw = Math.toRadians(-135), pitch = Math.toRadians(30);
        float[] bounds = bounds(model);
        float cx = (bounds[0] + bounds[3]) / 2, cy = (bounds[1] + bounds[4]) / 2, cz = (bounds[2] + bounds[5]) / 2;
        float extent = Math.max(bounds[3] - bounds[0], Math.max(bounds[4] - bounds[1], bounds[5] - bounds[2]));
        float scale = size * 0.55F / Math.max(0.25F, extent);

        for (ModelData.Node node : model.nodes)
            for (ModelData.Prim p : node.prims) {
                BufferedImage tex = p.texture >= 0 ? textures.get(p.texture) : null;
                int frameH = p.texture >= 0 ? model.textures.get(p.texture).frameHeight() : 1;
                for (int i = 0; i < p.idx.length; i += 3) {
                    float[][] v = new float[3][];
                    float[][] uv = new float[3][];
                    for (int k = 0; k < 3; k++) {
                        int at = p.idx[i + k];
                        v[k] = project(p.pos[at * 3] - cx, p.pos[at * 3 + 1] - cy, p.pos[at * 3 + 2] - cz, yaw, pitch,
                                scale, size);
                        uv[k] = new float[] { p.uv[at * 2], p.uv[at * 2 + 1] };
                    }
                    float area = (v[1][0] - v[0][0]) * (v[2][1] - v[0][1]) - (v[2][0] - v[0][0]) * (v[1][1] - v[0][1]);
                    // Screen y runs down, so a counter-clockwise front face has negative area here.
                    if (area >= 0 && !p.doubleSided)
                        continue;
                    int at = p.idx[i];
                    float shade = shade(p.nrm[at * 3], p.nrm[at * 3 + 1], p.nrm[at * 3 + 2], p.emissive);
                    fill(out, depth, size, v, uv, tex, frameH, p, shade);
                }
            }
        Files.createDirectories(png.getParent());
        ImageIO.write(out, "png", png.toFile());
    }

    private static float shade(float nx, float ny, float nz, boolean emissive) {
        if (emissive)
            return 1.0F;
        // Vanilla-ish: top bright, sides dimmer, bottom darkest.
        return 0.55F + 0.45F * Math.max(0, ny) + 0.25F * Math.abs(nx) + 0.1F * Math.abs(nz) - 0.2F * Math.max(0, -ny);
    }

    private static float[] bounds(ModelData model) {
        float[] b = { 0, 0, 0, 1, 1, 1 };
        boolean first = true;
        for (ModelData.Node node : model.nodes)
            for (ModelData.Prim p : node.prims)
                for (int i = 0; i < p.pos.length; i += 3) {
                    if (first) {
                        b = new float[] { p.pos[i], p.pos[i + 1], p.pos[i + 2], p.pos[i], p.pos[i + 1], p.pos[i + 2] };
                        first = false;
                    }
                    for (int k = 0; k < 3; k++) {
                        b[k] = Math.min(b[k], p.pos[i + k]);
                        b[k + 3] = Math.max(b[k + 3], p.pos[i + k]);
                    }
                }
        return b;
    }

    private static float[] project(float x, float y, float z, double yaw, double pitch, float scale, int size) {
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        double rx = x * cosY + z * sinY;
        double rz = -x * sinY + z * cosY;
        double cosP = Math.cos(pitch), sinP = Math.sin(pitch);
        double ry = y * cosP - rz * sinP;
        double depth = y * sinP + rz * cosP;
        return new float[] { (float) (size / 2.0 + rx * scale), (float) (size / 2.0 - ry * scale), (float) -depth };
    }

    private static void fill(BufferedImage out, float[] depth, int size, float[][] v, float[][] uv, BufferedImage tex,
                             int frameH, ModelData.Prim p, float shade) {
        int minX = (int) Math.max(0, Math.floor(Math.min(v[0][0], Math.min(v[1][0], v[2][0]))));
        int maxX = (int) Math.min(size - 1, Math.ceil(Math.max(v[0][0], Math.max(v[1][0], v[2][0]))));
        int minY = (int) Math.max(0, Math.floor(Math.min(v[0][1], Math.min(v[1][1], v[2][1]))));
        int maxY = (int) Math.min(size - 1, Math.ceil(Math.max(v[0][1], Math.max(v[1][1], v[2][1]))));
        float area = edge(v[0], v[1], v[2][0], v[2][1]);
        if (Math.abs(area) < 1.0E-6F)
            return;
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5F, py = y + 0.5F;
                float w0 = edge(v[1], v[2], px, py) / area;
                float w1 = edge(v[2], v[0], px, py) / area;
                float w2 = edge(v[0], v[1], px, py) / area;
                if (w0 < 0 || w1 < 0 || w2 < 0)
                    continue;
                float z = w0 * v[0][2] + w1 * v[1][2] + w2 * v[2][2];
                if (z >= depth[y * size + x] - 1.0E-5F)
                    continue;
                int argb = 0xFFFFFFFF;
                if (tex != null) {
                    float u = w0 * uv[0][0] + w1 * uv[1][0] + w2 * uv[2][0];
                    float t = w0 * uv[0][1] + w1 * uv[1][1] + w2 * uv[2][1];
                    int tx = Math.floorMod((int) Math.floor(u * tex.getWidth()), tex.getWidth());
                    int ty = Math.floorMod((int) Math.floor(t * frameH), frameH);
                    argb = tex.getRGB(tx, ty);
                    if (argb >>> 24 < 128)
                        continue;
                }
                int r = (int) Math.min(255, (argb >> 16 & 255) * p.cr * shade);
                int g = (int) Math.min(255, (argb >> 8 & 255) * p.cg * shade);
                int b = (int) Math.min(255, (argb & 255) * p.cb * shade);
                depth[y * size + x] = z;
                out.setRGB(x, y, 0xFF000000 | r << 16 | g << 8 | b);
            }
    }

    private static float edge(float[] a, float[] b, float px, float py) {
        return (b[0] - a[0]) * (py - a[1]) - (b[1] - a[1]) * (px - a[0]);
    }
}
