package dev.watdafawx.foxstweaks.client.wires.node;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.client.wires.WireHighlight;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Draws a 12-edge 3D frame around the attached block's bounds using a tinted vanilla block texture
 * ({@code entityCutoutNoCull}, fullbright) so it stays crisp and artifact-free under Vanilla, Sodium and Iris shaders.
 * Visible only while the player holds the Wire Tool or Wire Node item (or while the node is highlighted), up to 48 blocks.
 */
public class WireNodeRenderer extends EntityRenderer<WireNodeEntity> {
    private static final ResourceLocation FRAME_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private static final double MAX_DIST_SQ = 48.0 * 48.0;
    private static final float INFLATE = 0.004F;
    private static final float THICKNESS = 0.036F;
    private static final int COLOR_NORMAL = 0xFF38D4E8;
    private static final int COLOR_HIGHLIGHT = 0xFFFFC845;

    public WireNodeRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(WireNodeEntity entity, float yaw, float partialTick, PoseStack poseStack,
            MultiBufferSource buffer, int packedLight) {
        if (IrisShadowPass.active())
            return;

        var mc = Minecraft.getInstance();
        var player = mc.player;
        var level = mc.level;

        if (player == null || level == null)
            return;

        if (entity.distanceToSqr(player) > MAX_DIST_SQ)
            return;

        var attached = entity.attachedPos();
        boolean highlighted = WireHighlight.isHighlighted(level.dimension().location(), attached);

        if (!highlighted && !holdingWireItem(player))
            return;

        var bounds = blockLocalBounds(entity, attached);
        int color = highlighted ? COLOR_HIGHLIGHT : COLOR_NORMAL;
        var consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(FRAME_TEXTURE));
        emitFrame(poseStack.last(), consumer, bounds, color);
    }

    private static boolean holdingWireItem(Player player) {
        return isWireItem(player.getMainHandItem()) || isWireItem(player.getOffhandItem());
    }

    private static boolean isWireItem(ItemStack stack) {
        if (stack.isEmpty())
            return false;

        var item = stack.getItem();
        return item == WireNodes.WIRE_TOOL_ITEM.get() || item == WireNodes.WIRE_NODE_ITEM.get();
    }

    private static AABB blockLocalBounds(WireNodeEntity entity, BlockPos pos) {
        var level = entity.level();
        var shape = level.getBlockState(pos).getShape(level, pos, CollisionContext.empty());
        var b = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        return new AABB(
                b.minX - 0.5 - INFLATE, b.minY - INFLATE, b.minZ - 0.5 - INFLATE,
                b.maxX - 0.5 + INFLATE, b.maxY + INFLATE, b.maxZ - 0.5 + INFLATE);
    }

    private static void emitFrame(PoseStack.Pose pose, VertexConsumer vc, AABB b, int color) {
        float x0 = (float) b.minX, y0 = (float) b.minY, z0 = (float) b.minZ;
        float x1 = (float) b.maxX, y1 = (float) b.maxY, z1 = (float) b.maxZ;
        float t = THICKNESS;

        // 4 edges along X
        box(pose, vc, x0, y0, z0, x1, y0 + t, z0 + t, color);
        box(pose, vc, x0, y0, z1 - t, x1, y0 + t, z1, color);
        box(pose, vc, x0, y1 - t, z0, x1, y1, z0 + t, color);
        box(pose, vc, x0, y1 - t, z1 - t, x1, y1, z1, color);

        // 4 edges along Z (between X corners)
        box(pose, vc, x0, y0, z0 + t, x0 + t, y0 + t, z1 - t, color);
        box(pose, vc, x1 - t, y0, z0 + t, x1, y0 + t, z1 - t, color);
        box(pose, vc, x0, y1 - t, z0 + t, x0 + t, y1, z1 - t, color);
        box(pose, vc, x1 - t, y1 - t, z0 + t, x1, y1, z1 - t, color);

        // 4 vertical edges along Y (between top and bottom rings)
        box(pose, vc, x0, y0 + t, z0, x0 + t, y1 - t, z0 + t, color);
        box(pose, vc, x1 - t, y0 + t, z0, x1, y1 - t, z0 + t, color);
        box(pose, vc, x0, y0 + t, z1 - t, x0 + t, y1 - t, z1, color);
        box(pose, vc, x1 - t, y0 + t, z1 - t, x1, y1 - t, z1, color);
    }

    private static void box(PoseStack.Pose pose, VertexConsumer vc,
            float x0, float y0, float z0, float x1, float y1, float z1, int color) {
        if (x1 <= x0 || y1 <= y0 || z1 <= z0)
            return;

        // Down (-Y)
        quad(pose, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, color);
        // Up (+Y)
        quad(pose, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, color);
        // North (-Z)
        quad(pose, vc, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, 0, 0, -1, color);
        // South (+Z)
        quad(pose, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, color);
        // West (-X)
        quad(pose, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, color);
        // East (+X)
        quad(pose, vc, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, 1, 0, 0, color);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            float nx, float ny, float nz, int color) {
        vertex(pose, vc, x0, y0, z0, 0, 0, nx, ny, nz, color);
        vertex(pose, vc, x1, y1, z1, 0, 1, nx, ny, nz, color);
        vertex(pose, vc, x2, y2, z2, 1, 1, nx, ny, nz, color);
        vertex(pose, vc, x3, y3, z3, 1, 0, nx, ny, nz, color);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc,
            float x, float y, float z, float u, float v, float nx, float ny, float nz, int color) {
        vc.addVertex(pose, x, y, z)
                .setColor(color)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    @Override
    protected int getBlockLightLevel(WireNodeEntity entity, BlockPos pos) {
        return 15;
    }

    @Override
    public ResourceLocation getTextureLocation(WireNodeEntity entity) {
        return FRAME_TEXTURE;
    }
}
