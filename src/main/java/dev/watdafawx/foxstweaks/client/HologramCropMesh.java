package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Per-part cache of CPU-clipped baked block quads for cropped {@link HologramLayer.Kind#BLOCK} layers.
 *
 * <p>Quads are clipped once against the local {@code [0, 1]^3} crop box when the block state, model data,
 * or crop changes (and cleared on resource reload or hologram removal), then emitted directly from flat
 * primitive arrays with zero per-frame allocations through the exact entity {@link RenderType}s used by
 * {@code renderSingleBlock}. That keeps Sodium, Iris shader packs, {@link TintedBuffer} FX, animated
 * sprites and biome tints working identically to uncropped blocks.
 *
 * <p>When {@link HologramCrop#cap()} is enabled, active cut planes intersecting the block's collision/visual
 * shape boxes get capped with the block's texture sprite for that face.
 */
public final class HologramCropMesh {
    private static final float EPS = 1.0E-4F;

    private static final class LayerMesh {
        final RenderType renderType;
        final int vertCount;
        final float[] x, y, z, u, v, nx, ny, nz;
        final int[] r, g, b, a, bakedLight;

        LayerMesh(RenderType renderType, List<float[]> verts, List<int[]> ints) {
            this.renderType = renderType;
            int n = verts.size();
            this.vertCount = n;
            this.x = new float[n];
            this.y = new float[n];
            this.z = new float[n];
            this.u = new float[n];
            this.v = new float[n];
            this.nx = new float[n];
            this.ny = new float[n];
            this.nz = new float[n];
            this.r = new int[n];
            this.g = new int[n];
            this.b = new int[n];
            this.a = new int[n];
            this.bakedLight = new int[n];
            for (int i = 0; i < n; i++) {
                float[] f = verts.get(i);
                int[] k = ints.get(i);
                this.x[i] = f[0];
                this.y[i] = f[1];
                this.z[i] = f[2];
                this.u[i] = f[3];
                this.v[i] = f[4];
                this.nx[i] = f[5];
                this.ny[i] = f[6];
                this.nz[i] = f[7];
                this.r[i] = k[0];
                this.g[i] = k[1];
                this.b[i] = k[2];
                this.a[i] = k[3];
                this.bakedLight[i] = k[4];
            }
        }
    }

    private static final class CachedBlock {
        final BlockState state;
        final ModelData modelData;
        final HologramCrop crop;
        final LayerMesh[] layers;

        CachedBlock(BlockState state, ModelData modelData, HologramCrop crop, LayerMesh[] layers) {
            this.state = state;
            this.modelData = modelData;
            this.crop = crop;
            this.layers = layers;
        }
    }

    private static final Map<String, CachedBlock> CACHE = new HashMap<>();
    private static final HologramCropClipper CLIPPER = new HologramCropClipper();
    private static final Vector3f TMP_POS = new Vector3f();
    private static final Vector3f TMP_NRM = new Vector3f();
    private static int buildCount;

    private HologramCropMesh() {
    }

    /** Total clipped-block rebuilds since last clear (dev checks / benchmarks). */
    public static int buildCount() {
        return buildCount;
    }

    public static int cacheSize() {
        return CACHE.size();
    }

    public static void clear() {
        CACHE.clear();
        buildCount = 0;
    }

    public static void prune(List<HologramSpec> specs) {
        if (CACHE.isEmpty())
            return;
        Set<String> active = new HashSet<>();
        for (HologramSpec spec : specs) {
            for (int i = 0; i < spec.layers().size(); i++) {
                HologramLayer l = spec.layers().get(i);
                if (l.kind() == HologramLayer.Kind.BLOCK && l.crop().isActive())
                    active.add(spec.id() + "#layer" + i);
            }
        }
        CACHE.keySet().retainAll(active);
    }

    /**
     * Draws a cropped {@link HologramLayer.Kind#BLOCK} model at the current {@code pose} (already translated by
     * {@code (-0.5, 0, -0.5)} and scaled, matching {@code renderSingleBlock}).
     */
    static void render(String specId, int layerIndex, BlockState state, ModelData modelData, HologramCrop crop,
                       PoseStack pose, MultiBufferSource out, int light) {
        if (crop.isEmpty())
            return;
        String key = specId + "#layer" + layerIndex;
        CachedBlock entry = CACHE.get(key);
        if (entry == null || entry.state != state || !entry.crop.equals(crop)
                || !Objects.equals(entry.modelData, modelData)) {
            entry = compile(state, modelData, crop);
            CACHE.put(key, entry);
            buildCount++;
        }

        PoseStack.Pose last = pose.last();
        Matrix4f mat = last.pose();
        Matrix3f normMat = last.normal();
        for (int li = 0; li < entry.layers.length; li++) {
            LayerMesh mesh = entry.layers[li];
            if (mesh.vertCount == 0)
                continue;
            VertexConsumer vc = out.getBuffer(mesh.renderType);
            for (int i = 0; i < mesh.vertCount; i++) {
                mat.transformPosition(mesh.x[i], mesh.y[i], mesh.z[i], TMP_POS);
                normMat.transform(mesh.nx[i], mesh.ny[i], mesh.nz[i], TMP_NRM);
                int vLight = mesh.bakedLight[i] != 0 ? mesh.bakedLight[i] : light;
                vc.addVertex(TMP_POS.x, TMP_POS.y, TMP_POS.z)
                        .setColor(mesh.r[i], mesh.g[i], mesh.b[i], mesh.a[i])
                        .setUv(mesh.u[i], mesh.v[i])
                        .setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(vLight)
                        .setNormal(TMP_NRM.x, TMP_NRM.y, TMP_NRM.z);
            }
        }
    }

    private static CachedBlock compile(BlockState state, ModelData modelData, HologramCrop crop) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getBlockRenderer().getBlockModel(state);
        RandomSource random = RandomSource.create(42L);
        ChunkRenderTypeSet types = model.getRenderTypes(state, random, modelData);

        List<RenderType> chunkTypes = new ArrayList<>();
        if (types.isEmpty()) {
            chunkTypes.add(ItemBlockRenderTypes.getRenderType(state, false));
        } else {
            for (RenderType rt : types)
                chunkTypes.add(rt);
        }

        CLIPPER.configure(crop, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F, false);

        // Remember one representative sprite + tint per direction for optional cut-face caps.
        TextureAtlasSprite[] faceSprite = crop.cap() ? new TextureAtlasSprite[6] : null;
        int[] faceTint = crop.cap() ? new int[] { 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF } : null;

        List<LayerMesh> meshes = new ArrayList<>(chunkTypes.size());
        List<float[]> verts = new ArrayList<>();
        List<int[]> ints = new ArrayList<>();
        RenderType capTargetRt = null;

        for (int ti = 0; ti < chunkTypes.size(); ti++) {
            RenderType chunkRt = chunkTypes.get(ti);
            RenderType entityRt = RenderTypeHelper.getEntityRenderType(chunkRt, false);
            if (capTargetRt == null)
                capTargetRt = entityRt;
            verts.clear();
            ints.clear();

            for (Direction dir : Direction.values()) {
                random.setSeed(42L);
                List<BakedQuad> quads = model.getQuads(state, dir, random, modelData, chunkRt);
                clipQuads(mc, state, quads, verts, ints, faceSprite, faceTint);
            }
            random.setSeed(42L);
            List<BakedQuad> unculled = model.getQuads(state, null, random, modelData, chunkRt);
            clipQuads(mc, state, unculled, verts, ints, faceSprite, faceTint);

            if (crop.cap() && ti == 0)
                appendCaps(model, state, modelData, crop, faceSprite, faceTint, verts, ints);

            if (!verts.isEmpty())
                meshes.add(new LayerMesh(entityRt, verts, ints));
        }

        return new CachedBlock(state, modelData, crop, meshes.toArray(LayerMesh[]::new));
    }

    private static void clipQuads(Minecraft mc, BlockState state, List<BakedQuad> quads,
                                  List<float[]> outVerts, List<int[]> outInts,
                                  TextureAtlasSprite[] faceSprite, int[] faceTint) {
        for (int qi = 0; qi < quads.size(); qi++) {
            BakedQuad quad = quads.get(qi);
            int tint = 0xFFFFFF;
            if (quad.isTinted()) {
                int c = mc.getBlockColors().getColor(state, null, null, quad.getTintIndex());
                if (c != -1)
                    tint = c;
            }
            if (faceSprite != null) {
                int d = quad.getDirection().ordinal();
                if (faceSprite[d] == null) {
                    faceSprite[d] = quad.getSprite();
                    faceTint[d] = tint;
                }
            }

            int[] data = quad.getVertices();
            if (data.length < 32)
                continue;

            int tr = (tint >> 16) & 0xFF;
            int tg = (tint >> 8) & 0xFF;
            int tb = tint & 0xFF;
            Vec3i dn = quad.getDirection().getNormal();
            HologramCropClipper.Poly in = CLIPPER.inputBuffer();

            for (int i = 0; i < 4; i++) {
                int off = i * 8;
                float x = Float.intBitsToFloat(data[off]);
                float y = Float.intBitsToFloat(data[off + 1]);
                float z = Float.intBitsToFloat(data[off + 2]);
                int abgr = data[off + 3];
                float r = ((abgr & 0xFF) * tr) / 255.0F;
                float g = (((abgr >>> 8) & 0xFF) * tg) / 255.0F;
                float b = (((abgr >>> 16) & 0xFF) * tb) / 255.0F;
                float a = (abgr >>> 24) & 0xFF;
                float u = Float.intBitsToFloat(data[off + 4]);
                float v = Float.intBitsToFloat(data[off + 5]);
                int light = data[off + 6];
                int packedN = data[off + 7];
                float nx = ((byte) (packedN & 0xFF)) / 127.0F;
                float ny = ((byte) ((packedN >>> 8) & 0xFF)) / 127.0F;
                float nz = ((byte) ((packedN >>> 16) & 0xFF)) / 127.0F;
                if (nx * nx + ny * ny + nz * nz < 0.01F) {
                    nx = dn.getX();
                    ny = dn.getY();
                    nz = dn.getZ();
                }
                in.set(i, x, y, z, x, y, z, r, g, b, a, u, v, 0, 10, light & 0xFFFF, (light >>> 16) & 0xFFFF, nx, ny, nz);
            }

            HologramCropClipper.Poly clipped = CLIPPER.clip(4);
            if (clipped.count < 3)
                continue;
            appendPolyAsQuads(clipped, outVerts, outInts);
        }
    }

    private static void appendPolyAsQuads(HologramCropClipper.Poly p, List<float[]> outVerts, List<int[]> outInts) {
        int n = p.count;
        if (n == 3) {
            appendVert(p, 0, outVerts, outInts);
            appendVert(p, 1, outVerts, outInts);
            appendVert(p, 2, outVerts, outInts);
            appendVert(p, 2, outVerts, outInts);
            return;
        }
        int i = 1;
        while (i + 2 < n) {
            appendVert(p, 0, outVerts, outInts);
            appendVert(p, i, outVerts, outInts);
            appendVert(p, i + 1, outVerts, outInts);
            appendVert(p, i + 2, outVerts, outInts);
            i += 2;
        }
        if (i + 1 < n) {
            appendVert(p, 0, outVerts, outInts);
            appendVert(p, i, outVerts, outInts);
            appendVert(p, i + 1, outVerts, outInts);
            appendVert(p, i + 1, outVerts, outInts);
        }
    }

    private static void appendVert(HologramCropClipper.Poly p, int i, List<float[]> outVerts, List<int[]> outInts) {
        outVerts.add(new float[] { p.ox[i], p.oy[i], p.oz[i], p.u[i], p.v[i], p.nx[i], p.ny[i], p.nz[i] });
        int lu = Math.round(p.lu[i]) & 0xFFFF;
        int lv = Math.round(p.lv[i]) & 0xFFFF;
        outInts.add(new int[] {
                Mth.clamp(Math.round(p.r[i]), 0, 255),
                Mth.clamp(Math.round(p.g[i]), 0, 255),
                Mth.clamp(Math.round(p.b[i]), 0, 255),
                Mth.clamp(Math.round(p.a[i]), 0, 255),
                (lv << 16) | lu
        });
    }

    /** Emits cap quads on every active cut plane that slices through the block's solid shape boxes. */
    private static void appendCaps(BakedModel model, BlockState state, ModelData modelData, HologramCrop crop,
                                   TextureAtlasSprite[] faceSprite, int[] faceTint,
                                   List<float[]> outVerts, List<int[]> outInts) {
        List<AABB> boxes;
        try {
            boxes = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
        } catch (Throwable ignored) {
            boxes = List.of();
        }
        if (boxes.isEmpty())
            boxes = List.of(new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0));
        TextureAtlasSprite fallback = model.getParticleIcon(modelData);

        // Direction ordinal order: DOWN(0), UP(1), NORTH(2), SOUTH(3), WEST(4), EAST(5).
        if (crop.minY() > EPS)
            emitCapFace(Direction.DOWN, crop.minY(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
        if (crop.maxY() < 1.0F - EPS)
            emitCapFace(Direction.UP, crop.maxY(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
        if (crop.minZ() > EPS)
            emitCapFace(Direction.NORTH, crop.minZ(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
        if (crop.maxZ() < 1.0F - EPS)
            emitCapFace(Direction.SOUTH, crop.maxZ(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
        if (crop.minX() > EPS)
            emitCapFace(Direction.WEST, crop.minX(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
        if (crop.maxX() < 1.0F - EPS)
            emitCapFace(Direction.EAST, crop.maxX(), crop, boxes, faceSprite, faceTint, fallback, outVerts, outInts);
    }

    private static void emitCapFace(Direction dir, float plane, HologramCrop crop, List<AABB> boxes,
                                    TextureAtlasSprite[] faceSprite, int[] faceTint, TextureAtlasSprite fallback,
                                    List<float[]> outVerts, List<int[]> outInts) {
        TextureAtlasSprite sprite = faceSprite[dir.ordinal()];
        int tint = sprite != null ? faceTint[dir.ordinal()] : 0xFFFFFF;
        if (sprite == null)
            sprite = fallback;
        if (sprite == null)
            return;

        int r = (tint >> 16) & 0xFF;
        int g = (tint >> 8) & 0xFF;
        int b = tint & 0xFF;
        float u0 = sprite.getU0(), u1 = sprite.getU1();
        float v0 = sprite.getV0(), v1 = sprite.getV1();
        Vec3i dn = dir.getNormal();
        float nx = dn.getX(), ny = dn.getY(), nz = dn.getZ();

        for (int bi = 0; bi < boxes.size(); bi++) {
            AABB box = boxes.get(bi);
            float x0 = Math.max(crop.minX(), (float) box.minX);
            float x1 = Math.min(crop.maxX(), (float) box.maxX);
            float y0 = Math.max(crop.minY(), (float) box.minY);
            float y1 = Math.min(crop.maxY(), (float) box.maxY);
            float z0 = Math.max(crop.minZ(), (float) box.minZ);
            float z1 = Math.min(crop.maxZ(), (float) box.maxZ);

            switch (dir) {
                case UP -> {
                    if (plane <= box.minY + EPS || plane >= box.maxY - EPS || x1 - x0 < EPS || z1 - z0 < EPS) continue;
                    capVert(outVerts, outInts, x0, plane, z0, Mth.lerp(x0, u0, u1), Mth.lerp(z0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x0, plane, z1, Mth.lerp(x0, u0, u1), Mth.lerp(z1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, plane, z1, Mth.lerp(x1, u0, u1), Mth.lerp(z1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, plane, z0, Mth.lerp(x1, u0, u1), Mth.lerp(z0, v0, v1), nx, ny, nz, r, g, b);
                }
                case DOWN -> {
                    if (plane <= box.minY + EPS || plane >= box.maxY - EPS || x1 - x0 < EPS || z1 - z0 < EPS) continue;
                    capVert(outVerts, outInts, x0, plane, z1, Mth.lerp(x0, u0, u1), Mth.lerp(1.0F - z1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x0, plane, z0, Mth.lerp(x0, u0, u1), Mth.lerp(1.0F - z0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, plane, z0, Mth.lerp(x1, u0, u1), Mth.lerp(1.0F - z0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, plane, z1, Mth.lerp(x1, u0, u1), Mth.lerp(1.0F - z1, v0, v1), nx, ny, nz, r, g, b);
                }
                case SOUTH -> {
                    if (plane <= box.minZ + EPS || plane >= box.maxZ - EPS || x1 - x0 < EPS || y1 - y0 < EPS) continue;
                    capVert(outVerts, outInts, x0, y1, plane, Mth.lerp(x0, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x0, y0, plane, Mth.lerp(x0, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, y0, plane, Mth.lerp(x1, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, y1, plane, Mth.lerp(x1, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                }
                case NORTH -> {
                    if (plane <= box.minZ + EPS || plane >= box.maxZ - EPS || x1 - x0 < EPS || y1 - y0 < EPS) continue;
                    capVert(outVerts, outInts, x1, y1, plane, Mth.lerp(1.0F - x1, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x1, y0, plane, Mth.lerp(1.0F - x1, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x0, y0, plane, Mth.lerp(1.0F - x0, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, x0, y1, plane, Mth.lerp(1.0F - x0, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                }
                case EAST -> {
                    if (plane <= box.minX + EPS || plane >= box.maxX - EPS || y1 - y0 < EPS || z1 - z0 < EPS) continue;
                    capVert(outVerts, outInts, plane, y1, z1, Mth.lerp(1.0F - z1, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y0, z1, Mth.lerp(1.0F - z1, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y0, z0, Mth.lerp(1.0F - z0, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y1, z0, Mth.lerp(1.0F - z0, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                }
                case WEST -> {
                    if (plane <= box.minX + EPS || plane >= box.maxX - EPS || y1 - y0 < EPS || z1 - z0 < EPS) continue;
                    capVert(outVerts, outInts, plane, y1, z0, Mth.lerp(z0, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y0, z0, Mth.lerp(z0, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y0, z1, Mth.lerp(z1, u0, u1), Mth.lerp(1.0F - y0, v0, v1), nx, ny, nz, r, g, b);
                    capVert(outVerts, outInts, plane, y1, z1, Mth.lerp(z1, u0, u1), Mth.lerp(1.0F - y1, v0, v1), nx, ny, nz, r, g, b);
                }
            }
        }
    }

    private static void capVert(List<float[]> outVerts, List<int[]> outInts,
                                float x, float y, float z, float u, float v,
                                float nx, float ny, float nz, int r, int g, int b) {
        outVerts.add(new float[] { x, y, z, u, v, nx, ny, nz });
        outInts.add(new int[] { r, g, b, 255, 0 });
    }
}
