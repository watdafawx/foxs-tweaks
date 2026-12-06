package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reusable, zero-allocation {@link MultiBufferSource} wrapper that clips incoming QUADS streams against a
 * part's local-space {@link HologramCrop} box.
 *
 * <p>Incoming vertices arrive in camera-relative world space (already transformed by the part's pose and any
 * sub-poses like a chest lid or mob limb). Multiplying by the inverse of the part's local-to-pose matrix maps
 * them back into the part's local space for Sutherland-Hodgman plane tests, while interpolating the world-space
 * coordinates linearly along clipped edges (exact because the pose is affine). Call {@link #flush()} in a
 * {@code finally} block after the wrapped draw completes so the final quad of every active render type is emitted.
 */
final class ClippingBuffer implements MultiBufferSource {
    private static final ClippingBuffer SHARED = new ClippingBuffer();

    private final HologramCropClipper clipper = new HologramCropClipper();
    private final Matrix4f invPose = new Matrix4f();
    private final Vector3f tmpLocal = new Vector3f();
    private final Map<RenderType, ClippingVertex> activeByType = new IdentityHashMap<>();
    private final List<ClippingVertex> activeList = new ArrayList<>();
    private final List<ClippingVertex> pool = new ArrayList<>();
    private MultiBufferSource delegate;
    private boolean validMatrix;

    private ClippingBuffer() {
    }

    /**
     * Prepares the shared render-thread clipper for one draw call. Returns {@code delegate} untouched if
     * {@code poseMat} is singular.
     */
    static MultiBufferSource begin(MultiBufferSource delegate, Matrix4f poseMat, HologramCrop crop,
                                   float bx0, float by0, float bz0, float bx1, float by1, float bz1, boolean flat2D) {
        if (Math.abs(poseMat.determinant()) < 1.0E-9F)
            return delegate;
        SHARED.reset(delegate, poseMat, crop, bx0, by0, bz0, bx1, by1, bz1, flat2D);
        return SHARED;
    }

    /** Flushes any pending trailing quad on every render type handed out since {@link #begin} and ends clipping. */
    static void flushShared() {
        SHARED.flush();
    }

    /**
     * Flushes pending trailing quads mid-draw (before an internal {@code endBatch}) while keeping the current
     * clip setup active for subsequent {@link #getBuffer} calls.
     */
    static void flushPendingShared() {
        SHARED.flushPending();
    }

    private void reset(MultiBufferSource delegate, Matrix4f poseMat, HologramCrop crop,
                       float bx0, float by0, float bz0, float bx1, float by1, float bz1, boolean flat2D) {
        flush();
        this.delegate = delegate;
        poseMat.invert(this.invPose);
        this.validMatrix = true;
        this.clipper.configure(crop, bx0, by0, bz0, bx1, by1, bz1, flat2D);
    }

    private void flushPending() {
        for (int i = 0; i < this.activeList.size(); i++) {
            ClippingVertex cv = this.activeList.get(i);
            cv.finishPending();
            cv.delegate = null;
            this.pool.add(cv);
        }
        this.activeList.clear();
        this.activeByType.clear();
    }

    void flush() {
        flushPending();
        this.delegate = null;
        this.validMatrix = false;
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        VertexConsumer raw = this.delegate.getBuffer(type);
        if (!this.validMatrix || type.mode() != VertexFormat.Mode.QUADS)
            return raw;
        ClippingVertex cv = this.activeByType.get(type);
        if (cv != null)
            return cv;
        cv = this.pool.isEmpty() ? new ClippingVertex(this) : this.pool.remove(this.pool.size() - 1);
        cv.reset(raw);
        this.activeByType.put(type, cv);
        this.activeList.add(cv);
        return cv;
    }

    private static final class ClippingVertex implements VertexConsumer {
        private final ClippingBuffer owner;
        VertexConsumer delegate;
        private final float[] wx = new float[4];
        private final float[] wy = new float[4];
        private final float[] wz = new float[4];
        private final int[] r = new int[4];
        private final int[] g = new int[4];
        private final int[] b = new int[4];
        private final int[] a = new int[4];
        private final float[] u = new float[4];
        private final float[] v = new float[4];
        private final int[] uv1u = new int[4];
        private final int[] uv1v = new int[4];
        private final int[] lu = new int[4];
        private final int[] lv = new int[4];
        private final float[] nx = new float[4];
        private final float[] ny = new float[4];
        private final float[] nz = new float[4];
        private int count;
        private boolean open;
        private boolean hasColor, hasUv0, hasUv1, hasUv2, hasNormal;

        ClippingVertex(ClippingBuffer owner) {
            this.owner = owner;
        }

        void reset(VertexConsumer delegate) {
            this.delegate = delegate;
            this.count = 0;
            this.open = false;
            this.hasColor = false;
            this.hasUv0 = false;
            this.hasUv1 = false;
            this.hasUv2 = false;
            this.hasNormal = false;
        }

        void finishPending() {
            if (this.open) {
                this.open = false;
                this.count++;
                if (this.count == 4) {
                    emitQuad();
                    this.count = 0;
                }
            }
            this.count = 0;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (this.open) {
                this.count++;
                if (this.count == 4) {
                    emitQuad();
                    this.count = 0;
                }
            }
            int i = this.count;
            if (i == 0) {
                this.hasColor = false;
                this.hasUv0 = false;
                this.hasUv1 = false;
                this.hasUv2 = false;
                this.hasNormal = false;
            }
            this.wx[i] = x;
            this.wy[i] = y;
            this.wz[i] = z;
            this.r[i] = 255;
            this.g[i] = 255;
            this.b[i] = 255;
            this.a[i] = 255;
            this.u[i] = 0.0F;
            this.v[i] = 0.0F;
            this.uv1u[i] = 0;
            this.uv1v[i] = 10;
            this.lu[i] = 240;
            this.lv[i] = 240;
            this.nx[i] = 0.0F;
            this.ny[i] = 1.0F;
            this.nz[i] = 0.0F;
            this.open = true;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            int i = this.count;
            this.r[i] = r;
            this.g[i] = g;
            this.b[i] = b;
            this.a[i] = a;
            this.hasColor = true;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            int i = this.count;
            this.u[i] = u;
            this.v[i] = v;
            this.hasUv0 = true;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            int i = this.count;
            this.uv1u[i] = u;
            this.uv1v[i] = v;
            this.hasUv1 = true;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            int i = this.count;
            this.lu[i] = u;
            this.lv[i] = v;
            this.hasUv2 = true;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            int i = this.count;
            this.nx[i] = x;
            this.ny[i] = y;
            this.nz[i] = z;
            this.hasNormal = true;
            return this;
        }

        private void emitQuad() {
            HologramCropClipper clipper = this.owner.clipper;
            if (clipper.isEmpty())
                return;
            HologramCropClipper.Poly in = clipper.inputBuffer();
            Matrix4f inv = this.owner.invPose;
            Vector3f loc = this.owner.tmpLocal;
            for (int i = 0; i < 4; i++) {
                inv.transformPosition(this.wx[i], this.wy[i], this.wz[i], loc);
                in.set(i, loc.x, loc.y, loc.z, this.wx[i], this.wy[i], this.wz[i],
                        this.r[i], this.g[i], this.b[i], this.a[i],
                        this.u[i], this.v[i], this.uv1u[i], this.uv1v[i],
                        this.lu[i], this.lv[i], this.nx[i], this.ny[i], this.nz[i]);
            }
            HologramCropClipper.Poly clipped = clipper.clip(4);
            if (clipped.count >= 3) {
                HologramCropClipper.emitQuads(clipped, this.delegate,
                        this.hasColor, this.hasUv0, this.hasUv1, this.hasUv2, this.hasNormal);
            }
        }
    }

    /**
     * Standalone local-space QUADS clipper wrapping a single {@link VertexConsumer} (used by
     * {@link HologramStructureMesh} during VBO compilation, where vertices are already in structure-local space).
     */
    static final class LocalConsumer implements VertexConsumer {
        private final HologramCropClipper clipper;
        private VertexConsumer delegate;
        private final float[] lx = new float[4];
        private final float[] ly = new float[4];
        private final float[] lz = new float[4];
        private final int[] r = new int[4];
        private final int[] g = new int[4];
        private final int[] b = new int[4];
        private final int[] a = new int[4];
        private final float[] u = new float[4];
        private final float[] v = new float[4];
        private final int[] uv1u = new int[4];
        private final int[] uv1v = new int[4];
        private final int[] lu = new int[4];
        private final int[] lv = new int[4];
        private final float[] nx = new float[4];
        private final float[] ny = new float[4];
        private final float[] nz = new float[4];
        private int count;
        private boolean open;
        private boolean hasColor, hasUv0, hasUv1, hasUv2, hasNormal;

        LocalConsumer(HologramCropClipper clipper, VertexConsumer delegate) {
            this.clipper = clipper;
            this.delegate = delegate;
        }

        void finish() {
            if (this.open) {
                this.open = false;
                this.count++;
                if (this.count == 4) {
                    emitQuad();
                    this.count = 0;
                }
            }
            this.count = 0;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (this.open) {
                this.count++;
                if (this.count == 4) {
                    emitQuad();
                    this.count = 0;
                }
            }
            int i = this.count;
            if (i == 0) {
                this.hasColor = false;
                this.hasUv0 = false;
                this.hasUv1 = false;
                this.hasUv2 = false;
                this.hasNormal = false;
            }
            this.lx[i] = x;
            this.ly[i] = y;
            this.lz[i] = z;
            this.r[i] = 255;
            this.g[i] = 255;
            this.b[i] = 255;
            this.a[i] = 255;
            this.u[i] = 0.0F;
            this.v[i] = 0.0F;
            this.uv1u[i] = 0;
            this.uv1v[i] = 10;
            this.lu[i] = 240;
            this.lv[i] = 240;
            this.nx[i] = 0.0F;
            this.ny[i] = 1.0F;
            this.nz[i] = 0.0F;
            this.open = true;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            int i = this.count;
            this.r[i] = r;
            this.g[i] = g;
            this.b[i] = b;
            this.a[i] = a;
            this.hasColor = true;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            int i = this.count;
            this.u[i] = u;
            this.v[i] = v;
            this.hasUv0 = true;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            int i = this.count;
            this.uv1u[i] = u;
            this.uv1v[i] = v;
            this.hasUv1 = true;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            int i = this.count;
            this.lu[i] = u;
            this.lv[i] = v;
            this.hasUv2 = true;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            int i = this.count;
            this.nx[i] = x;
            this.ny[i] = y;
            this.nz[i] = z;
            this.hasNormal = true;
            return this;
        }

        private void emitQuad() {
            if (this.clipper.isEmpty())
                return;
            HologramCropClipper.Poly in = this.clipper.inputBuffer();
            for (int i = 0; i < 4; i++) {
                in.set(i, this.lx[i], this.ly[i], this.lz[i], this.lx[i], this.ly[i], this.lz[i],
                        this.r[i], this.g[i], this.b[i], this.a[i],
                        this.u[i], this.v[i], this.uv1u[i], this.uv1v[i],
                        this.lu[i], this.lv[i], this.nx[i], this.ny[i], this.nz[i]);
            }
            HologramCropClipper.Poly clipped = this.clipper.clip(4);
            if (clipped.count >= 3) {
                HologramCropClipper.emitQuads(clipped, this.delegate,
                        this.hasColor, this.hasUv0, this.hasUv1, this.hasUv2, this.hasNormal);
            }
        }
    }
}
