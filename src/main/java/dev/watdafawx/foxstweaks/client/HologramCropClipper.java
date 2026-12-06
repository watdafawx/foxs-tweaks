package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import net.minecraft.util.Mth;

/**
 * Zero-allocation Sutherland-Hodgman 3D convex polygon clipper against an axis-aligned crop box.
 *
 * <p>Only planes that actually cut inside {@code (0, 1)} are activated, so geometry poking slightly outside
 * nominal bounds (e.g. mob arms, modded block protrusions) is never clipped along uncropped axes.
 * Each vertex carries local coordinates {@code (lx, ly, lz)} for plane tests and separate output coordinates
 * {@code (ox, oy, oz)} so world-space affine streams can interpolate directly without re-multiplying by the
 * pose matrix.
 */
final class HologramCropClipper {
    static final int MAX_VERTS = 16;
    private static final float EPS = 1.0E-4F;

    static final int PLANE_MIN_X = 1;
    static final int PLANE_MAX_X = 1 << 1;
    static final int PLANE_MIN_Y = 1 << 2;
    static final int PLANE_MAX_Y = 1 << 3;
    static final int PLANE_MIN_Z = 1 << 4;
    static final int PLANE_MAX_Z = 1 << 5;

    static final class Poly {
        final float[] lx = new float[MAX_VERTS];
        final float[] ly = new float[MAX_VERTS];
        final float[] lz = new float[MAX_VERTS];
        final float[] ox = new float[MAX_VERTS];
        final float[] oy = new float[MAX_VERTS];
        final float[] oz = new float[MAX_VERTS];
        final float[] r = new float[MAX_VERTS];
        final float[] g = new float[MAX_VERTS];
        final float[] b = new float[MAX_VERTS];
        final float[] a = new float[MAX_VERTS];
        final float[] u = new float[MAX_VERTS];
        final float[] v = new float[MAX_VERTS];
        final int[] uv1u = new int[MAX_VERTS];
        final int[] uv1v = new int[MAX_VERTS];
        final float[] lu = new float[MAX_VERTS];
        final float[] lv = new float[MAX_VERTS];
        final float[] nx = new float[MAX_VERTS];
        final float[] ny = new float[MAX_VERTS];
        final float[] nz = new float[MAX_VERTS];
        int count;

        void set(int i, float lx, float ly, float lz, float ox, float oy, float oz,
                 float r, float g, float b, float a, float u, float v,
                 int uv1u, int uv1v, int lu, int lv, float nx, float ny, float nz) {
            this.lx[i] = lx;
            this.ly[i] = ly;
            this.lz[i] = lz;
            this.ox[i] = ox;
            this.oy[i] = oy;
            this.oz[i] = oz;
            this.r[i] = r;
            this.g[i] = g;
            this.b[i] = b;
            this.a[i] = a;
            this.u[i] = u;
            this.v[i] = v;
            this.uv1u[i] = uv1u;
            this.uv1v[i] = uv1v;
            this.lu[i] = lu;
            this.lv[i] = lv;
            this.nx[i] = nx;
            this.ny[i] = ny;
            this.nz[i] = nz;
        }
    }

    private final Poly bufA = new Poly();
    private final Poly bufB = new Poly();
    private int activeMask;
    private boolean empty;
    private float minX, maxX, minY, maxY, minZ, maxZ;

    /** Configures the active clip planes for {@code crop} over the part's local box {@code [bx0..bx1, by0..by1, bz0..bz1]}. */
    void configure(HologramCrop crop, float bx0, float by0, float bz0, float bx1, float by1, float bz1, boolean flat2D) {
        this.activeMask = 0;
        this.empty = flat2D ? crop.isEmpty2D() : crop.isEmpty();
        this.minX = Mth.lerp(crop.minX(), bx0, bx1);
        this.maxX = Mth.lerp(crop.maxX(), bx0, bx1);
        this.minY = Mth.lerp(crop.minY(), by0, by1);
        this.maxY = Mth.lerp(crop.maxY(), by0, by1);
        this.minZ = Mth.lerp(crop.minZ(), bz0, bz1);
        this.maxZ = Mth.lerp(crop.maxZ(), bz0, bz1);
        if (crop.minX() > EPS) this.activeMask |= PLANE_MIN_X;
        if (crop.maxX() < 1.0F - EPS) this.activeMask |= PLANE_MAX_X;
        if (crop.minY() > EPS) this.activeMask |= PLANE_MIN_Y;
        if (crop.maxY() < 1.0F - EPS) this.activeMask |= PLANE_MAX_Y;
        if (!flat2D) {
            if (crop.minZ() > EPS) this.activeMask |= PLANE_MIN_Z;
            if (crop.maxZ() < 1.0F - EPS) this.activeMask |= PLANE_MAX_Z;
        }
    }

    boolean isEmpty() {
        return this.empty;
    }

    int activeMask() {
        return this.activeMask;
    }

    Poly inputBuffer() {
        return this.bufA;
    }

    /**
     * Clips {@code inputBuffer()} (with {@code count} vertices, typically 3 or 4) against all active planes.
     * Returns the buffer holding the clipped convex polygon ({@code poly.count == 0} when fully culled).
     */
    Poly clip(int count) {
        if (this.empty || count < 3) {
            this.bufA.count = 0;
            return this.bufA;
        }
        this.bufA.count = count;
        if (this.activeMask == 0)
            return this.bufA;

        // Fast trivial accept / reject before touching ping-pong copies.
        int allIn = this.activeMask;
        for (int p = 0; p < 6; p++) {
            int bit = 1 << p;
            if ((this.activeMask & bit) == 0)
                continue;
            boolean anyIn = false;
            boolean anyOut = false;
            for (int i = 0; i < count; i++) {
                float d = planeDist(this.bufA, i, p);
                if (d >= -EPS) anyIn = true;
                else anyOut = true;
            }
            if (!anyIn) {
                this.bufA.count = 0;
                return this.bufA;
            }
            if (anyOut)
                allIn &= ~bit;
        }
        if (allIn == this.activeMask)
            return this.bufA;

        Poly src = this.bufA;
        Poly dst = this.bufB;
        for (int p = 0; p < 6; p++) {
            int bit = 1 << p;
            if ((this.activeMask & bit) == 0)
                continue;
            clipPlane(src, dst, p);
            if (dst.count < 3) {
                dst.count = 0;
                return dst;
            }
            Poly tmp = src;
            src = dst;
            dst = tmp;
        }
        return src;
    }

    private float planeDist(Poly p, int i, int plane) {
        return switch (plane) {
            case 0 -> p.lx[i] - this.minX;
            case 1 -> this.maxX - p.lx[i];
            case 2 -> p.ly[i] - this.minY;
            case 3 -> this.maxY - p.ly[i];
            case 4 -> p.lz[i] - this.minZ;
            default -> this.maxZ - p.lz[i];
        };
    }

    private void clipPlane(Poly src, Poly dst, int plane) {
        int n = src.count;
        int out = 0;
        int prev = n - 1;
        float prevD = planeDist(src, prev, plane);
        boolean prevIn = prevD >= -EPS;
        for (int curr = 0; curr < n; curr++) {
            float currD = planeDist(src, curr, plane);
            boolean currIn = currD >= -EPS;
            if (currIn) {
                if (!prevIn && out < MAX_VERTS) {
                    float t = prevD / (prevD - currD);
                    lerpVertex(src, prev, curr, Mth.clamp(t, 0.0F, 1.0F), dst, out++);
                }
                if (out < MAX_VERTS)
                    copyVertex(src, curr, dst, out++);
            } else if (prevIn && out < MAX_VERTS) {
                float t = prevD / (prevD - currD);
                lerpVertex(src, prev, curr, Mth.clamp(t, 0.0F, 1.0F), dst, out++);
            }
            prev = curr;
            prevD = currD;
            prevIn = currIn;
        }
        dst.count = out;
    }

    private static void copyVertex(Poly src, int s, Poly dst, int d) {
        dst.lx[d] = src.lx[s];
        dst.ly[d] = src.ly[s];
        dst.lz[d] = src.lz[s];
        dst.ox[d] = src.ox[s];
        dst.oy[d] = src.oy[s];
        dst.oz[d] = src.oz[s];
        dst.r[d] = src.r[s];
        dst.g[d] = src.g[s];
        dst.b[d] = src.b[s];
        dst.a[d] = src.a[s];
        dst.u[d] = src.u[s];
        dst.v[d] = src.v[s];
        dst.uv1u[d] = src.uv1u[s];
        dst.uv1v[d] = src.uv1v[s];
        dst.lu[d] = src.lu[s];
        dst.lv[d] = src.lv[s];
        dst.nx[d] = src.nx[s];
        dst.ny[d] = src.ny[s];
        dst.nz[d] = src.nz[s];
    }

    private static void lerpVertex(Poly src, int a, int b, float t, Poly dst, int d) {
        dst.lx[d] = src.lx[a] + (src.lx[b] - src.lx[a]) * t;
        dst.ly[d] = src.ly[a] + (src.ly[b] - src.ly[a]) * t;
        dst.lz[d] = src.lz[a] + (src.lz[b] - src.lz[a]) * t;
        dst.ox[d] = src.ox[a] + (src.ox[b] - src.ox[a]) * t;
        dst.oy[d] = src.oy[a] + (src.oy[b] - src.oy[a]) * t;
        dst.oz[d] = src.oz[a] + (src.oz[b] - src.oz[a]) * t;
        dst.r[d] = src.r[a] + (src.r[b] - src.r[a]) * t;
        dst.g[d] = src.g[a] + (src.g[b] - src.g[a]) * t;
        dst.b[d] = src.b[a] + (src.b[b] - src.b[a]) * t;
        dst.a[d] = src.a[a] + (src.a[b] - src.a[a]) * t;
        dst.u[d] = src.u[a] + (src.u[b] - src.u[a]) * t;
        dst.v[d] = src.v[a] + (src.v[b] - src.v[a]) * t;
        dst.uv1u[d] = src.uv1u[a];
        dst.uv1v[d] = src.uv1v[a];
        dst.lu[d] = src.lu[a] + (src.lu[b] - src.lu[a]) * t;
        dst.lv[d] = src.lv[a] + (src.lv[b] - src.lv[a]) * t;
        dst.nx[d] = src.nx[a] + (src.nx[b] - src.nx[a]) * t;
        dst.ny[d] = src.ny[a] + (src.ny[b] - src.ny[a]) * t;
        dst.nz[d] = src.nz[a] + (src.nz[b] - src.nz[a]) * t;
    }

    /**
     * Fan-emits a clipped convex polygon ({@code poly.count >= 3}) into a QUADS {@link VertexConsumer}.
     * Triangles and odd fan tails emit as degenerate quads {@code (v0, vi, vj, vj)}, preserving winding order.
     */
    static void emitQuads(Poly p, VertexConsumer vc, boolean hasColor, boolean hasUv0,
                          boolean hasUv1, boolean hasUv2, boolean hasNormal) {
        int n = p.count;
        if (n < 3)
            return;
        if (n == 3) {
            emitVert(p, 0, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, 1, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, 2, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, 2, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            return;
        }
        int i = 1;
        while (i + 2 < n) {
            emitVert(p, 0, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i + 1, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i + 2, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            i += 2;
        }
        if (i + 1 < n) {
            emitVert(p, 0, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i + 1, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
            emitVert(p, i + 1, vc, hasColor, hasUv0, hasUv1, hasUv2, hasNormal);
        }
    }

    private static void emitVert(Poly p, int i, VertexConsumer vc, boolean hasColor, boolean hasUv0,
                                 boolean hasUv1, boolean hasUv2, boolean hasNormal) {
        vc.addVertex(p.ox[i], p.oy[i], p.oz[i]);
        if (hasColor)
            vc.setColor(Mth.clamp(Math.round(p.r[i]), 0, 255), Mth.clamp(Math.round(p.g[i]), 0, 255),
                    Mth.clamp(Math.round(p.b[i]), 0, 255), Mth.clamp(Math.round(p.a[i]), 0, 255));
        if (hasUv0)
            vc.setUv(p.u[i], p.v[i]);
        if (hasUv1)
            vc.setUv1(p.uv1u[i], p.uv1v[i]);
        if (hasUv2)
            vc.setUv2(Math.round(p.lu[i]), Math.round(p.lv[i]));
        if (hasNormal)
            vc.setNormal(p.nx[i], p.ny[i], p.nz[i]);
    }
}
