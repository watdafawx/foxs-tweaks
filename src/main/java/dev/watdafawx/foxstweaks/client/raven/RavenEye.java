package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Vector3f;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;

/** The eye between the books: a domed grid of texel-sized quads, coloured by a formula, so it can look, blink and widen freely. */
final class RavenEye {
    private static final int W = 22;
    private static final int H = 16;
    private static final float HALF_W = W / 64F;
    private static final float HALF_H = H / 64F;
    /** Eye width over height, in the round space the iris lives in. */
    private static final float ASPECT = (float) W / H;

    private RavenEye() {
    }

    /** How far the books have made room, 0..1. */
    static float room(RavenFrame f) {
        return RavenDraw.smooth(f.fx().eye.at(f.pt()) * 1.25F);
    }

    static void draw(RavenFrame f) {
        var fx = f.fx();
        float room = room(f), lids = fx.lids.at(f.pt());
        if (room < 0.05F)
            return;

        var pose = f.pose().last();
        var lit = f.buffers().getBuffer(RavenDraw.lit());
        float back = Mth.lerp(RavenDraw.smooth(room * 1.4F - 0.4F), 0.62F, 0.2F);
        int blend = fx.blend();
        float gx = fx.gazeX.at(f.pt()) * 0.46F * ASPECT, gy = fx.gazeY.at(f.pt()) * 0.36F;
        float open = Mth.clamp(lids * 0.9F, 0, 0.97F);
        float wide = 0.07F + 0.36F * fx.pupil.at(f.pt());

        int[] colors = new int[W * H];
        float[] light = new float[W * H];
        for (int j = 0; j < H; j++)
            for (int i = 0; i < W; i++)
                shade(colors, light, i, j, open, gx, gy, wide, blend, room, f.time());

        var corners = new Vector3f[(W + 1) * (H + 1)];
        for (int j = 0; j <= H; j++)
            for (int i = 0; i <= W; i++) {
                float u = i * 2F / W - 1, v = j * 2F / H - 1;
                float dome = Math.max(0, 1 - u * u * 0.95F - v * v * 0.95F);
                corners[j * (W + 1) + i] = new Vector3f(0.5F + u * HALF_W, 0.5F + v * HALF_H, back - 0.11F * Mth.sqrt(dome) * Math.min(1, 0.35F + open));
            }
        for (int j = 0; j < H; j++)
            for (int i = 0; i < W; i++) {
                int c = colors[j * W + i];
                if (c != 0)
                    RavenDraw.flat(lit, pose, corners[j * (W + 1) + i], corners[j * (W + 1) + i + 1], corners[(j + 1) * (W + 1) + i + 1], corners[(j + 1) * (W + 1) + i],
                            c, LightTexture.FULL_BRIGHT);
            }

        var glow = f.buffers().getBuffer(RavenDraw.glow());
        for (int j = 0; j < H; j++)
            for (int i = 0; i < W; i++) {
                float g = light[j * W + i];
                if (g <= 0.01F)
                    continue;
                var a = lift(corners[j * (W + 1) + i]);
                var b = lift(corners[j * (W + 1) + i + 1]);
                var c = lift(corners[(j + 1) * (W + 1) + i + 1]);
                var d = lift(corners[(j + 1) * (W + 1) + i]);
                RavenDraw.flat(glow, pose, a, b, c, d, RavenDraw.argb(g, colors[j * W + i]), LightTexture.FULL_BRIGHT);
            }
        float shine = Math.min(1, open) * room;
        RavenDraw.halo(glow, pose, 0.5F + gx / ASPECT * HALF_W, 0.5F + gy * HALF_H, back - 0.13F, f.right(), f.up(), 0.46F, RavenDraw.argb(0.13F * shine, blend));
    }

    private static Vector3f lift(Vector3f v) {
        return new Vector3f(v.x, v.y, v.z - 0.004F);
    }

    /** The lids' edge: a raven's almond, flatter below. Positive inside, in half heights. */
    private static float inside(float u, float v, float open) {
        float a = Math.abs(u);
        float top = open * 0.86F * (1 - (float) Math.pow(a, 2.4)), low = -open * 0.70F * (1 - (float) Math.pow(a, 1.9));
        return a >= 1 ? -1 : Math.min(top - v, v - low);
    }

    private static void shade(int[] colors, float[] light, int i, int j, float open, float gx, float gy, float wide, int blend, float room, float time) {
        float u = (i + 0.5F) * 2 / W - 1, v = (j + 0.5F) * 2 / H - 1;
        int at = j * W + i;
        float in = open < 0.03F ? -1 : inside(u, v, open);
        float cell = 2F / H;

        if (in < 0) {
            // Lids: dark feathers in an almond that is always there, edged with gold where they part.
            float skin = inside(u, v, 1.08F);
            boolean seam = open < 0.03F ? skin >= 0 && Math.abs(v + 0.06F * (1 - u * u)) < cell * 0.55F : in > -cell * 1.05F;
            if (skin < 0 && !seam)
                return;
            int feather = (i + (j & 1) * 2) % 4 == 0 ? 0x3A3558 : (i + j) % 3 == 0 ? 0x1B1828 : 0x262238;
            int c = seam ? RavenDraw.mix(0x5A3616, 0xB07C30, 0.45F + v * 0.6F + 0.25F * RavenDraw.hash(i, 9)) : skin < cell ? 0x100D18 : feather;
            colors[at] = 0xFF000000 | RavenDraw.scale(c, 0.5F + 0.5F * room);
            return;
        }

        float x = u * ASPECT - gx, y = v - gy, r = Mth.sqrt(x * x + y * y);
        float ball = 1 - 0.55F * (u * u + v * v);
        float under = Mth.clamp(in / 0.42F, 0.35F, 1);
        int c;
        float g = 0;
        float iris = 0.60F;
        if (r < iris) {
            float slit = (x * x) / (wide * wide) + (y * y) / (0.50F * 0.50F);
            float angle = (float) Math.atan2(y, x);
            float ray = RavenDraw.hash((int) Math.floor((angle + Math.PI) * 5.1), 3) * 0.35F + 0.15F * Mth.sin(angle * 3 + time * 0.05F);
            float t = r / iris;
            if (slit < 1) {
                c = 0x050308;
            } else if (t > 0.86F) {
                c = RavenDraw.scale(blend, 0.30F);
            } else {
                c = RavenDraw.mix(0xFFB347, RavenDraw.scale(blend, 0.85F), Mth.clamp(t * 2.1F - 0.55F + ray, 0, 1));
                c = RavenDraw.scale(c, 1 - 0.9F * Math.max(0, t - 0.45F));
                g = 0.10F * under;
            }
        } else {
            float vein = RavenDraw.hash(i * 7 + (int) (v * 3), j / 2);
            c = RavenDraw.mix(0x4A3558, 0x231532, Mth.clamp(r - 0.5F, 0, 1));
            if (vein > 0.86F)
                c = RavenDraw.mix(c, blend, 0.45F);
        }
        c = RavenDraw.scale(c, ball * under);
        // Wet light, up and to the viewer's left, following the gaze only halfway.
        float hx = u * ASPECT - gx * 0.6F - 0.26F, hy = v - gy * 0.6F - 0.30F;
        if (hx * hx + hy * hy < 0.017F && in > cell * 0.5F) {
            c = 0xFFFFFF;
            g = 0.8F;
        }
        colors[at] = 0xFF000000 | c;
        light[at] = g;
    }
}
