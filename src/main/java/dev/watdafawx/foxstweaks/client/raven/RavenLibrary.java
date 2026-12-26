package dev.watdafawx.foxstweaks.client.raven;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;

/**
 * The endless library behind the books.
 *
 * <p>There is no portal shader and no stencil, because a shader pack would replace the first and Sodium/Iris fight the second. Instead
 * every polygon of a real hall that starts at the shelf's back wall is projected, on the CPU, along the line from the camera to
 * where it would be, onto a sheet thinner than that wall ({@link #NEAR}..{@link #FAR}), and cut at the opening's edge. Straight lines stay
 * straight under that projection, so the picture is exactly what a hole in the wall would show, with true parallax, as plain quads
 * that any pack draws. The sheet keeps the hall's depth order, so the depth buffer still sorts it.
 */
final class RavenLibrary {
    private static final float NEAR = 0.885F;
    private static final float FAR = 0.931F;
    private static final float X0 = 1F / 16F;
    private static final float X1 = 15F / 16F;
    private static final float Y0 = 1F / 16F;
    private static final float Y1 = 15F / 16F;

    private static final float WALL = 0.92F;
    private static final float FLOOR = -0.24F;
    private static final float SHELF_TOP = 1.16F;
    private static final float APEX = 1.52F;
    private static final float SEGMENT = 1.2F;
    private static final int SEGMENTS = 17;
    private static final int ROWS = 5;

    // one polygon being cut: x, y, 1/depth, r, g, b per corner
    private final float[][] in = new float[12][6];
    private final float[][] out = new float[12][6];
    private int count;

    private VertexConsumer vc;
    private PoseStack.Pose pose;
    private float cx, cy, cz;
    private int fog;
    private int lamp;
    private float glow;

    void draw(RavenFrame f) {
        cx = (float) f.eye().x;
        cy = (float) f.eye().y;
        cz = (float) f.eye().z;
        // From the side or behind the opening cannot be seen (and the projection would turn inside out).
        if (cz > NEAR - 0.05F)
            return;

        var fx = f.fx();
        int blend = fx.blend();
        glow = 0.75F + 0.6F * RavenDraw.smooth(fx.awake.at(f.pt()));
        fog = RavenDraw.mix(0x0B0814, blend, 0.10F);
        lamp = RavenDraw.mix(blend, 0xFFC070, 0.72F);
        vc = f.buffers().getBuffer(RavenDraw.lit());
        pose = f.pose().last();

        float scroll = f.time() * 0.0065F;
        int first = Mth.floor(scroll / SEGMENT);
        float shift = scroll - first * SEGMENT;
        float end = NEAR + SEGMENTS * SEGMENT;

        // far light the hall runs into
        int far = RavenDraw.mix(fog, blend, 0.55F);
        rect(-60, 60, -60, 60, end + 0.5F, fog, fog);
        for (int i = 3; i >= 0; i--)
            rect(0.5F - WALL * (0.25F + i * 0.25F), 0.5F + WALL * (0.25F + i * 0.25F), FLOOR, FLOOR + 0.55F + i * 0.4F, end + 0.02F * i, RavenDraw.mix(RavenDraw.mix(blend, 0xFFFFFF, 0.6F), far, i / 4F),
                    RavenDraw.mix(RavenDraw.mix(blend, 0xFFFFFF, 0.6F), far, i / 4F));

        for (int k = SEGMENTS - 1; k >= 0; k--) {
            float z = NEAR + k * SEGMENT - shift;
            segment(z, first + k, k, blend);
        }
        flock(f, blend);
        lights(f, first, shift, blend);
    }

    private void segment(float z, int id, int k, int blend) {
        float a = Math.max(z, NEAR), b = z + SEGMENT;
        if (b <= NEAR + 0.01F)
            return;

        // floor: flagstones and a runner in the sliders' colour
        boolean even = (id & 1) == 0;
        quadY(FLOOR, 0.5F - WALL, 0.5F, a, b, even ? 0x2B2730 : 0x37323C);
        quadY(FLOOR, 0.5F, 0.5F + WALL, a, b, even ? 0x37323C : 0x2B2730);
        int runner = RavenDraw.scale(blend, 0.50F);
        quadY(FLOOR + 0.006F, 0.5F - 0.33F, 0.5F + 0.33F, a, b, 0xA97C35);
        quadY(FLOOR + 0.012F, 0.5F - 0.29F, 0.5F + 0.29F, a, b, runner);
        float d0 = z + SEGMENT * 0.3F, d1 = z + SEGMENT * 0.7F;
        if (d0 > NEAR)
            poly(new float[] {0.5F, 0.5F + 0.13F, 0.5F, 0.5F - 0.13F}, new float[] {FLOOR + 0.02F, FLOOR + 0.02F, FLOOR + 0.02F, FLOOR + 0.02F},
                    new float[] {d0, (d0 + d1) / 2, d1, (d0 + d1) / 2}, 0xC59643);

        // vault
        for (int s = -1; s <= 1; s += 2) {
            quad4(0.5F + s * WALL, SHELF_TOP, a, 0.5F + s * WALL * 0.55F, APEX - 0.09F, a, 0.5F + s * WALL * 0.55F, APEX - 0.09F, b, 0.5F + s * WALL, SHELF_TOP, b, 0x221B31);
            quad4(0.5F + s * WALL * 0.55F, APEX - 0.09F, a, 0.5F, APEX, a, 0.5F, APEX, b, 0.5F + s * WALL * 0.55F, APEX - 0.09F, b, 0x1B1528);
        }

        float pitch = (SHELF_TOP - FLOOR - 0.06F) / ROWS;
        float from = Math.max(NEAR, z + 0.16F);
        for (int s = -1; s <= 1; s += 2) {
            float wall = 0.5F + s * WALL;
            quadX(wall + s * 0.02F, FLOOR, SHELF_TOP, a, b, 0x0F0B17);
            if (b > from)
                for (int r = 0; r < ROWS; r++) {
                    float y = FLOOR + 0.06F + r * pitch;
                    // shelf board: its face and, below eye level, its top
                    quadX(wall - s * 0.05F, y - 0.035F, y, from, b, 0x5A4636);
                    quadY(y, Math.min(wall, wall - s * 0.05F), Math.max(wall, wall - s * 0.05F), from, b, 0x3A2D2A);
                    int n = k < 5 ? 9 : k < 9 ? 5 : 2;
                    float w = (z + SEGMENT - (z + 0.16F)) / n;
                    for (int i = 0; i < n; i++) {
                        float b0 = z + 0.16F + i * w, b1 = b0 + w * 0.93F;
                        if (b1 <= NEAR)
                            continue;
                        float h = RavenDraw.hash(id * 131 + r * 17 + i, s * 7 + 3);
                        if (h < 0.06F && k < 9)
                            continue;
                        float tall = pitch * (0.62F + 0.24F * RavenDraw.hash(id * 57 + i, r * 5 + s));
                        int c = bookColor(h, RavenDraw.hash(id + i * 91, r + s * 40));
                        float face = wall - s * (0.012F + 0.02F * h);
                        quadX(face, y, y + tall, Math.max(NEAR, b0), b1, c);
                        if (k < 4) {
                            quadX(face - s * 0.002F, y + tall * 0.74F, y + tall * 0.82F, Math.max(NEAR, b0), b1, 0xC8994A);
                            quadX(face - s * 0.002F, y + tall * 0.16F, y + tall * 0.22F, Math.max(NEAR, b0), b1, 0x8E6A30);
                        }
                    }
                }

            // pillar and arch rib
            if (z + 0.16F > NEAR) {
                float p = Math.max(z, NEAR), edge = wall - s * 0.13F;
                if (z > NEAR)
                    rectBetween(edge, wall, FLOOR, SHELF_TOP, z, 0x5B5560, 0x3E3942);
                quadX(edge, FLOOR, SHELF_TOP, p, z + 0.16F, 0x6C6570);
                if (z > NEAR) {
                    rectBetween(edge - s * 0.03F, wall, FLOOR, FLOOR + 0.09F, z - 0.004F, 0x7D7582, 0x565059);
                    rectBetween(edge - s * 0.03F, wall, SHELF_TOP - 0.07F, SHELF_TOP, z - 0.004F, 0xB68B45, 0x7E5E2E);
                    quad4(wall, SHELF_TOP, z, 0.5F + s * WALL * 0.55F, APEX - 0.09F, z, 0.5F + s * WALL * 0.5F, APEX - 0.19F, z, edge, SHELF_TOP - 0.02F, z, 0x5F5964);
                    quad4(0.5F + s * WALL * 0.55F, APEX - 0.09F, z, 0.5F, APEX, z, 0.5F, APEX - 0.1F, z, 0.5F + s * WALL * 0.5F, APEX - 0.19F, z, 0x4E4853);
                }
            }
        }
    }

    private int bookColor(float h, float t) {
        int[] tones = {0x6E3440, 0x37584A, 0x4B3A7A, 0x7A5A34, 0x33405F, 0x5E2F66, 0x71684F, 0x2E3B33};
        return RavenDraw.scale(tones[(int) (h * 997) % tones.length], 0.75F + 0.6F * t);
    }

    /** Books that wing through the hall. */
    private void flock(RavenFrame f, int blend) {
        for (int i = 0; i < 7; i++) {
            float speed = 0.012F + 0.01F * RavenDraw.hash(i, 5);
            float run = SEGMENTS * SEGMENT - 2;
            float z = NEAR + 0.7F + Mth.positiveModulo(run * RavenDraw.hash(i, 9) + (i % 2 == 0 ? 1 : -1) * f.time() * speed, run);
            float x = 0.5F + 0.5F * Mth.sin(f.time() * 0.013F + i * 2.1F), y = 0.45F + 0.36F * Mth.sin(f.time() * 0.017F + i * 1.3F);
            float flap = 0.09F * Mth.sin(f.time() * 0.55F + i), span = 0.12F;
            int c = RavenDraw.mix(0xE8DCC0, blend, 0.25F);
            for (int s = -1; s <= 1; s += 2)
                quad4(x, y, z, x + s * span, y + flap, z - 0.03F, x + s * span, y + flap, z + 0.13F, x, y, z + 0.16F, s < 0 ? c : RavenDraw.scale(c, 0.8F));
        }
    }

    private void lights(RavenFrame f, int first, float shift, int blend) {
        var glowBuffer = f.buffers().getBuffer(RavenDraw.glow());
        for (int k = 11; k >= 0; k--) {
            float z = NEAR + k * SEGMENT - shift - 0.02F;
            if (z <= NEAR + 0.02F)
                continue;
            int id = first + k;
            float fade = shade(z);
            float flicker = 0.85F + 0.15F * Mth.sin(f.time() * 0.31F + id * 5);
            for (int s = -1; s <= 1; s += 2) {
                float x = 0.5F + s * (WALL - 0.2F);
                sprite(glowBuffer, x, 0.62F, z, 0.42F, RavenDraw.argb(0.24F * fade * flicker * glow, lamp));
                sprite(glowBuffer, x, 0.62F, z, 0.09F, RavenDraw.argb(fade, 0xFFF3D6));
            }
        }
        float end = NEAR + SEGMENTS * SEGMENT;
        sprite(glowBuffer, 0.5F, 0.35F, end, 2.6F, RavenDraw.argb(0.30F * glow, blend));
        sprite(glowBuffer, 0.5F, 0.3F, end, 1.1F, RavenDraw.argb(0.35F, 0xFFF0D8));
        for (int i = 0; i < 26; i++) {
            float z = NEAR + 0.15F + Mth.positiveModulo(RavenDraw.hash(i, 1) * 8 - f.time() * 0.004F, 8F);
            float x = 0.5F + (RavenDraw.hash(i, 2) - 0.5F) * 1.5F + 0.08F * Mth.sin(f.time() * 0.02F + i);
            float y = FLOOR + 0.1F + Mth.positiveModulo(RavenDraw.hash(i, 3) * 1.3F + f.time() * 0.0015F, 1.3F);
            sprite(glowBuffer, x, y, z, 0.022F, RavenDraw.argb(0.8F * shade(z), RavenDraw.mix(blend, 0xFFFFFF, 0.4F)));
        }
    }

    // ---- projection ----

    private float shade(float z) {
        return (float) Math.exp(-(z - NEAR) * 0.11F);
    }

    /** Light falls off into the haze, with warmer pools under the lamps. */
    private void corner(int i, float x, float y, float z, int color) {
        float w = 1F / (z - cz);
        float t = (NEAR - cz) * w;
        var c = in[i];
        c[0] = cx + (x - cx) * t;
        c[1] = cy + (y - cy) * t;
        c[2] = w;
        float s = shade(z);
        int lit = RavenDraw.scale(color, 0.62F * glow + 0.30F * Mth.cos((y - 0.62F) * 2.4F));
        lit = RavenDraw.mix(lit, lamp, 0.04F);
        int done = RavenDraw.mix(fog, lit, s);
        c[3] = done >> 16 & 255;
        c[4] = done >> 8 & 255;
        c[5] = done & 255;
    }

    private void quad4(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3, int color) {
        corner(0, x0, y0, z0, color);
        corner(1, x1, y1, z1, color);
        corner(2, x2, y2, z2, color);
        corner(3, x3, y3, z3, color);
        count = 4;
        emit();
    }

    private void poly(float[] x, float[] y, float[] z, int color) {
        for (int i = 0; i < x.length; i++)
            corner(i, x[i], y[i], z[i], color);
        count = x.length;
        emit();
    }

    /** Facing the viewer. */
    private void rect(float x0, float x1, float y0, float y1, float z, int bottom, int top) {
        corner(0, x0, y0, z, bottom);
        corner(1, x1, y0, z, bottom);
        corner(2, x1, y1, z, top);
        corner(3, x0, y1, z, top);
        // The far light must not drown in its own haze.
        for (int i = 0; i < 4; i++) {
            int c = i < 2 ? bottom : top;
            in[i][3] = c >> 16 & 255;
            in[i][4] = c >> 8 & 255;
            in[i][5] = c & 255;
        }
        count = 4;
        emit();
    }

    private void rectBetween(float inner, float outer, float y0, float y1, float z, int ci, int co) {
        corner(0, inner, y0, z, ci);
        corner(1, outer, y0, z, co);
        corner(2, outer, y1, z, co);
        corner(3, inner, y1, z, ci);
        count = 4;
        emit();
    }

    private void quadX(float x, float y0, float y1, float z0, float z1, int color) {
        quad4(x, y0, z0, x, y0, z1, x, y1, z1, x, y1, z0, color);
    }

    private void quadY(float y, float x0, float x1, float z0, float z1, int color) {
        quad4(x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, color);
    }

    private void emit() {
        cut(0, X0, true);
        cut(0, X1, false);
        cut(1, Y0, true);
        cut(1, Y1, false);
        if (count < 3)
            return;

        for (int i = 1; i + 1 < count; i += 2) {
            put(in[0]);
            put(in[i]);
            put(in[i + 1]);
            put(in[Math.min(i + 2, count - 1)]);
        }
    }

    private void put(float[] c) {
        float depth = cz + 1F / c[2] - NEAR;
        float z = NEAR + (FAR - NEAR) * depth / (depth + 4F);
        float t = (z - cz) / (NEAR - cz);
        RavenDraw.vertex(vc, pose, cx + (c[0] - cx) * t, cy + (c[1] - cy) * t, z, 3 / RavenDraw.TEX, 3 / RavenDraw.TEX,
                0xFF000000 | (int) c[3] << 16 | (int) c[4] << 8 | (int) c[5], LightTexture.FULL_BRIGHT, 0, 0, -1);
    }

    /** Sutherland-Hodgman against one edge of the opening. */
    private void cut(int axis, float at, boolean keepAbove) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            float[] a = in[i], b = in[(i + 1) % count];
            float da = keepAbove ? a[axis] - at : at - a[axis], db = keepAbove ? b[axis] - at : at - b[axis];
            if (da >= 0)
                System.arraycopy(a, 0, out[n++], 0, 6);
            if (da >= 0 != db >= 0) {
                float t = da / (da - db);
                for (int j = 0; j < 6; j++)
                    out[n][j] = a[j] + (b[j] - a[j]) * t;
                n++;
            }
        }
        count = n;
        for (int i = 0; i < n; i++)
            System.arraycopy(out[i], 0, in[i], 0, 6);
    }

    /** A soft light at a point of the hall, cut at the opening like everything else. */
    private void sprite(VertexConsumer glowBuffer, float x, float y, float z, float size, int color) {
        float t = (NEAR - cz) / (z - cz);
        float px = cx + (x - cx) * t, py = cy + (y - cy) * t, r = size * t;
        float x0 = Math.max(X0, px - r), x1 = Math.min(X1, px + r), y0 = Math.max(Y0, py - r), y1 = Math.min(Y1, py + r);
        if (x1 <= x0 || y1 <= y0)
            return;

        float u0 = (x0 - px + r) / (2 * r) * 32, u1 = (x1 - px + r) / (2 * r) * 32;
        float v0 = 64 + (y0 - py + r) / (2 * r) * 32, v1 = 64 + (y1 - py + r) / (2 * r) * 32;
        float at = NEAR - 0.003F;
        RavenDraw.quad(glowBuffer, pose, RavenDraw.v(x0, y0, at), RavenDraw.v(x1, y0, at), RavenDraw.v(x1, y1, at), RavenDraw.v(x0, y1, at),
                u0, v0, u1, v1, RavenDraw.TEX, color, LightTexture.FULL_BRIGHT);
    }
}
