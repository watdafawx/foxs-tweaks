package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Renders stretched {@code BLOCK} hologram layers with crisp textures instead of linearly stretching their pixels:
 * <ul>
 *   <li>{@code "slice"} (9-slice / Frame): keeps the outer 1px border on each face at constant un-stretched world
 *       thickness and stretches only the interior (ideal for framed glass, panels, display cases).</li>
 *   <li>{@code "tile"} (Tile): repeats the block texture once per world block along stretched axes (ideal for bricks,
 *       planks, stone).</li>
 * </ul>
 * Non-axis-aligned or non-rectangular quads fall back to ordinary scaled emission.
 */
public final class HologramBlockStretch {
    public static final String PROP = "_ft_tex";
    public static final String MODE_SLICE = "slice";
    public static final String MODE_TILE = "tile";

    private static final float BORDER = 1.0F / 16.0F;
    private static final int MAX_TILES = 16;

    private HologramBlockStretch() {
    }

    public static boolean isCustom(String mode) {
        return MODE_SLICE.equals(mode) || MODE_TILE.equals(mode);
    }

    /**
     * Renders {@code state} scaled by {@code (sx, sy, sz)} around {@code (-0.5*sx, 0, -0.5*sz)}.
     * Expects {@code pose} to already have position + rotation applied, WITHOUT scale or the {@code -0.5} shift.
     */
    public static void render(BlockState state, ModelData modelData, PoseStack pose, MultiBufferSource out,
                              int light, float sx, float sy, float sz, String mode) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getBlockRenderer().getBlockModel(state);
        RandomSource random = RandomSource.create(42L);
        ChunkRenderTypeSet types = model.getRenderTypes(state, random, modelData);

        pose.pushPose();
        pose.translate(-0.5F * sx, 0.0F, -0.5F * sz);
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f normMat = p.normal();
        float[] scales = { sx, sy, sz };
        boolean tile = MODE_TILE.equals(mode);

        if (types.isEmpty()) {
            RenderType rt = ItemBlockRenderTypes.getRenderType(state, false);
            emitForType(mc, state, model, modelData, rt, out.getBuffer(rt), mat, normMat, light, scales, tile);
        } else {
            for (RenderType rt : types) {
                emitForType(mc, state, model, modelData, rt, out.getBuffer(rt), mat, normMat, light, scales, tile);
            }
        }
        pose.popPose();
    }

    private static void emitForType(Minecraft mc, BlockState state, BakedModel model, ModelData modelData,
                                    RenderType rt, VertexConsumer vc, Matrix4f mat, Matrix3f normMat,
                                    int light, float[] scales, boolean tile) {
        RandomSource random = RandomSource.create(42L);
        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            emitQuads(mc, state, model.getQuads(state, dir, random, modelData, rt), vc, mat, normMat, light, scales, tile);
        }
        random.setSeed(42L);
        emitQuads(mc, state, model.getQuads(state, null, random, modelData, rt), vc, mat, normMat, light, scales, tile);
    }

    private static void emitQuads(Minecraft mc, BlockState state, List<BakedQuad> quads, VertexConsumer vc,
                                  Matrix4f mat, Matrix3f normMat, int light, float[] scales, boolean tile) {
        for (int qi = 0; qi < quads.size(); qi++) {
            BakedQuad quad = quads.get(qi);
            int tint = 0xFFFFFF;
            if (quad.isTinted())
                tint = mc.getBlockColors().getColor(state, mc.level, BlockPos.ZERO, quad.getTintIndex());
            float shade = mc.level != null ? mc.level.getShade(quad.getDirection(), quad.isShade()) : 1.0F;
            float cr = ((tint >> 16) & 0xFF) / 255.0F * shade;
            float cg = ((tint >> 8) & 0xFF) / 255.0F * shade;
            float cb = (tint & 0xFF) / 255.0F * shade;
            emitQuad(quad, vc, mat, normMat, light, scales, tile, cr, cg, cb);
        }
    }

    private static void emitQuad(BakedQuad quad, VertexConsumer vc, Matrix4f mat, Matrix3f normMat,
                                 int light, float[] scales, boolean tile, float cr, float cg, float cb) {
        int[] data = quad.getVertices();
        if (data.length < 32)
            return;

        float[][] pos = new float[4][3];
        float[] u = new float[4];
        float[] v = new float[4];
        float[] min = { Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY };
        float[] max = { Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY };

        for (int i = 0; i < 4; i++) {
            int off = i * 8;
            float x = Float.intBitsToFloat(data[off]);
            float y = Float.intBitsToFloat(data[off + 1]);
            float z = Float.intBitsToFloat(data[off + 2]);
            pos[i][0] = x;
            pos[i][1] = y;
            pos[i][2] = z;
            u[i] = Float.intBitsToFloat(data[off + 4]);
            v[i] = Float.intBitsToFloat(data[off + 5]);
            if (x < min[0]) min[0] = x;
            if (x > max[0]) max[0] = x;
            if (y < min[1]) min[1] = y;
            if (y > max[1]) max[1] = y;
            if (z < min[2]) min[2] = z;
            if (z > max[2]) max[2] = z;
        }

        Vec3i dn = quad.getDirection().getNormal();
        Vector3f n = normMat.transform(new Vector3f(dn.getX(), dn.getY(), dn.getZ())).normalize();

        // Find the constant axis (an axis-aligned face has exactly one constant axis and two spanning axes).
        int cAxis = -1;
        for (int a = 0; a < 3; a++) {
            if (max[a] - min[a] < 1.0E-4F) {
                if (cAxis != -1) {
                    emitScaledFallback(pos, u, v, vc, mat, n, light, scales, cr, cg, cb);
                    return;
                }
                cAxis = a;
            }
        }
        if (cAxis == -1) {
            emitScaledFallback(pos, u, v, vc, mat, n, light, scales, cr, cg, cb);
            return;
        }

        int a1 = cAxis == 0 ? 1 : 0;
        int a2 = cAxis == 2 ? 1 : 2;
        float span1 = max[a1] - min[a1];
        float span2 = max[a2] - min[a2];
        float constPos = min[cAxis] * scales[cAxis];

        // Classify each vertex into its corner (0 or 1 along a1, a2) and collect the 4 corner UVs.
        int[] b1 = new int[4];
        int[] b2 = new int[4];
        float[] cu = new float[4];
        float[] cv = new float[4];
        int seenMask = 0;
        for (int i = 0; i < 4; i++) {
            float f1 = (pos[i][a1] - min[a1]) / span1;
            float f2 = (pos[i][a2] - min[a2]) / span2;
            boolean ok1 = f1 < 0.02F || f1 > 0.98F;
            boolean ok2 = f2 < 0.02F || f2 > 0.98F;
            if (!ok1 || !ok2) {
                emitScaledFallback(pos, u, v, vc, mat, n, light, scales, cr, cg, cb);
                return;
            }
            int c1 = f1 > 0.5F ? 1 : 0;
            int c2 = f2 > 0.5F ? 1 : 0;
            b1[i] = c1;
            b2[i] = c2;
            int idx = c1 | (c2 << 1);
            seenMask |= 1 << idx;
            cu[idx] = u[i];
            cv[idx] = v[i];
        }
        if (seenMask != 0b1111) {
            emitScaledFallback(pos, u, v, vc, mat, n, light, scales, cr, cg, cb);
            return;
        }

        float world1 = span1 * scales[a1];
        float world2 = span2 * scales[a2];
        float[][] segs1 = tile ? tileSegments(world1) : sliceSegments(span1, world1);
        float[][] segs2 = tile ? tileSegments(world2) : sliceSegments(span2, world2);

        Vector3f tmp = new Vector3f();
        float[] vp = new float[3];
        vp[cAxis] = constPos;

        for (float[] s1 : segs1) {
            float pLo1 = s1[0], pHi1 = s1[1], tLo1 = s1[2], tHi1 = s1[3];
            for (float[] s2 : segs2) {
                float pLo2 = s2[0], pHi2 = s2[1], tLo2 = s2[2], tHi2 = s2[3];
                for (int i = 0; i < 4; i++) {
                    float pf1 = b1[i] == 0 ? pLo1 : pHi1;
                    float pf2 = b2[i] == 0 ? pLo2 : pHi2;
                    float tf1 = b1[i] == 0 ? tLo1 : tHi1;
                    float tf2 = b2[i] == 0 ? tLo2 : tHi2;

                    vp[a1] = (min[a1] + pf1 * span1) * scales[a1];
                    vp[a2] = (min[a2] + pf2 * span2) * scales[a2];
                    mat.transformPosition(vp[0], vp[1], vp[2], tmp);

                    float wu = bilerp(cu, tf1, tf2);
                    float wv = bilerp(cv, tf1, tf2);
                    vc.addVertex(tmp.x, tmp.y, tmp.z)
                            .setColor(cr, cg, cb, 1.0F)
                            .setUv(wu, wv)
                            .setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(light)
                            .setNormal(n.x, n.y, n.z);
                }
            }
        }
    }

    /** Segments as {posLo, posHi, texLo, texHi} in [0, 1] for 9-slice framing. */
    private static float[][] sliceSegments(float rawSpan, float worldSpan) {
        if (rawSpan < 0.25F || worldSpan <= 2.001F * BORDER)
            return new float[][] { { 0.0F, 1.0F, 0.0F, 1.0F } };
        float tb = Math.min(BORDER / rawSpan, 0.45F);
        float pb = Math.min(BORDER / worldSpan, 0.45F);
        return new float[][] {
                { 0.0F, pb, 0.0F, tb },
                { pb, 1.0F - pb, tb, 1.0F - tb },
                { 1.0F - pb, 1.0F, 1.0F - tb, 1.0F }
        };
    }

    /** Segments as {posLo, posHi, texLo, texHi} in [0, 1] for 1:1 world tiling. */
    private static float[][] tileSegments(float worldSpan) {
        int count = Math.min(MAX_TILES, Math.max(1, (int) Math.ceil(worldSpan - 1.0E-4F)));
        if (count == 1) {
            float uHi = Math.min(1.0F, Math.max(0.01F, worldSpan));
            return new float[][] { { 0.0F, 1.0F, 0.0F, uHi } };
        }
        float[][] out = new float[count][4];
        for (int i = 0; i < count; i++) {
            float lo = i / worldSpan;
            float hi = i == count - 1 ? 1.0F : Math.min(1.0F, (i + 1) / worldSpan);
            float tHi = i == count - 1 ? Math.min(1.0F, Math.max(0.01F, worldSpan - i)) : 1.0F;
            out[i][0] = lo;
            out[i][1] = hi;
            out[i][2] = 0.0F;
            out[i][3] = tHi;
        }
        return out;
    }

    private static float bilerp(float[] c, float f1, float f2) {
        float a = c[0] + (c[1] - c[0]) * f1;
        float b = c[2] + (c[3] - c[2]) * f1;
        return a + (b - a) * f2;
    }

    private static void emitScaledFallback(float[][] pos, float[] u, float[] v, VertexConsumer vc,
                                           Matrix4f mat, Vector3f n, int light, float[] scales,
                                           float cr, float cg, float cb) {
        Vector3f tmp = new Vector3f();
        for (int i = 0; i < 4; i++) {
            mat.transformPosition(pos[i][0] * scales[0], pos[i][1] * scales[1], pos[i][2] * scales[2], tmp);
            vc.addVertex(tmp.x, tmp.y, tmp.z)
                    .setColor(cr, cg, cb, 1.0F)
                    .setUv(u[i], v[i])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light)
                    .setNormal(n.x, n.y, n.z);
        }
    }
}
