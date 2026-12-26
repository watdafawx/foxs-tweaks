package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.util.Mth;

/**
 * One book, closed on the shelf or open in the air. Model space, in blocks: the spine stands on the origin along +y and faces
 * -z, the pages run to +z; opening swings the covers out to +x and -x until the pages face +z.
 */
final class RavenTome {
    static final float TX = 1F / 32F;
    private static final float SKIN = 0.0035F;

    /** A book's size in blocks. */
    record Size(float thick, float high, float deep) {
        static Size of(RavenShelfFx.Book b) {
            return new Size(b.thick * TX - 0.003F, b.high * TX, (9 + b.depth * 1.5F) * TX);
        }
    }

    private RavenTome() {
    }

    /**
     * @param open    0 closed, 1 flat
     * @param flips   how far through their turn the loose pages are, each 0..1
     * @param spine   column of the spine art: {@code design * 8} style index 0-7
     */
    static void draw(PoseStack.Pose p, VertexConsumer vc, Size size, float open, float[] flips, int spine, int color, int light) {
        float half = size.thick / 2, h = size.high, d = size.deep;
        int cover = 0xFF000000 | color, white = 0xFFFFFFFF;
        boolean wide = size.thick > 0.11F;
        float su = wide ? 40 + spine * 5 : spine * 4, sw = wide ? 4 : 3;

        // spine
        var a = RavenDraw.v(-half, h, 0);
        var b = RavenDraw.v(half, h, 0);
        var c = RavenDraw.v(half, 0, 0);
        var e = RavenDraw.v(-half, 0, 0);
        RavenDraw.quad(vc, p, a, b, c, e, su, 16, su + sw, 28, RavenDraw.TEX, cover, light);
        a.z = b.z = c.z = e.z = -SKIN * 0.6F;
        RavenDraw.quad(vc, p, a, b, c, e, su, 30, su + sw, 42, RavenDraw.TEX, white, light);

        float angle = open * Mth.HALF_PI;
        float board = Math.min(0.2F * half, 0.012F);
        for (int s = -1; s <= 1; s += 2) {
            float dx = s * Mth.sin(angle), dz = Mth.cos(angle);
            // towards the pages, at right angles to the cover
            float nx = -s * Mth.cos(angle), nz = Mth.sin(angle);
            float ox = s * half;
            float inner = half * 0.96F;
            float px = d * 0.93F;

            // the cover, both faces, with its gold work outside
            var c0 = RavenDraw.v(ox, h, 0);
            var c1 = RavenDraw.v(ox + dx * d, h, dz * d);
            var c2 = RavenDraw.v(ox + dx * d, 0, dz * d);
            var c3 = RavenDraw.v(ox, 0, 0);
            RavenDraw.quad(vc, p, c0, c1, c2, c3, 24, 0, 34, 14, RavenDraw.TEX, cover, light);
            var g = new Vector3f(-nx * SKIN, 0, -nz * SKIN);
            RavenDraw.quad(vc, p, add(c0, g), add(c1, g), add(c2, g), add(c3, g), 36, 0, 46, 14, RavenDraw.TEX, white, light);

            // the block of pages lying on it
            float y0 = h * 0.045F, y1 = h * 0.955F;
            float bx = ox + nx * board, bz = nz * board, tx = ox + nx * inner, tz = nz * inner;
            var l0 = RavenDraw.v(bx, y1, bz);
            var l1 = RavenDraw.v(bx + dx * px, y1, bz + dz * px);
            var t0 = RavenDraw.v(tx, y1, tz);
            var t1 = RavenDraw.v(tx + dx * px, y1, tz + dz * px);
            RavenDraw.quad(vc, p, l0, l1, t1, t0, 8, 0, 16, 2, RavenDraw.TEX, white, light);
            RavenDraw.quad(vc, p, down(l0, y0), down(l1, y0), down(t1, y0), down(t0, y0), 8, 0, 16, 2, RavenDraw.TEX, white, light);
            RavenDraw.quad(vc, p, l1, t1, down(t1, y0), down(l1, y0), 8, 0, 10, 8, RavenDraw.TEX, 0xFFE8DCC0, light);
            if (open > 0.02F)
                RavenDraw.quad(vc, p, t0, t1, down(t1, y0), down(t0, y0), s < 0 ? 24 : 16, 0, s < 0 ? 16 : 24, 12, RavenDraw.TEX, white, light);
        }

        if (open < 0.1F)
            return;

        for (float f : flips) {
            if (f <= 0 || f >= 1)
                continue;
            // A turning page bows: two strips, the outer one lagging behind.
            float turn = Mth.lerp(RavenDraw.smooth(f), -angle, angle) * 0.94F;
            float lag = turn - Mth.sin(f * Mth.PI) * 0.45F;
            float r = d * 0.45F, y0 = h * 0.05F, y1 = h * 0.95F, base = half * 0.9F * Mth.sin(angle);
            var o0 = RavenDraw.v(0, y1, base);
            var o1 = RavenDraw.v(Mth.sin(turn) * r, y1, base + Mth.cos(turn) * r);
            var o2 = RavenDraw.v(o1.x + Mth.sin(lag) * r, y1, o1.z + Mth.cos(lag) * r);
            RavenDraw.quad(vc, p, o0, o1, down(o1, y0), down(o0, y0), 16, 0, 20, 12, RavenDraw.TEX, white, light);
            RavenDraw.quad(vc, p, o1, o2, down(o2, y0), down(o1, y0), 20, 0, 24, 12, RavenDraw.TEX, white, light);
        }
    }

    /** The runes on the spine, as light. */
    static void spineGlow(PoseStack.Pose p, VertexConsumer glow, Size size, int spine, int color, float strength) {
        if (strength < 0.02F)
            return;

        float half = size.thick / 2, h = size.high, z = -SKIN * 1.4F;
        boolean wide = size.thick > 0.11F;
        float su = wide ? 40 + spine * 5 : spine * 4, sw = wide ? 4 : 3;
        RavenDraw.quad(glow, p, RavenDraw.v(-half, h, z), RavenDraw.v(half, h, z), RavenDraw.v(half, 0, z), RavenDraw.v(-half, 0, z),
                su, 44, su + sw, 56, RavenDraw.TEX, RavenDraw.argb(strength, color), net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
    }

    static Vector3f add(Vector3f a, Vector3f b) {
        return new Vector3f(a).add(b);
    }

    private static Vector3f down(Vector3f a, float y) {
        return new Vector3f(a.x, y, a.z);
    }
}
