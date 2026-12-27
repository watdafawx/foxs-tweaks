package dev.watdafawx.foxstweaks.client.wires;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Shows where a wire node is in the world for about 5 seconds: a through-walls box in the target dimension and
 * the coordinates in the action bar. Drawn at {@code AFTER_TRANSLUCENT_BLOCKS} with an Iris shadow-pass guard.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class WireHighlight {
    private static final long DURATION_MS = 5_000L;

    private record Active(ResourceLocation dimension, BlockPos pos, long expiresAt) {
    }

    private static volatile Active current;

    public static void show(ResourceLocation dimension, BlockPos pos) {
        if (dimension == null || pos == null)
            return;

        var immutable = pos.immutable();
        current = new Active(dimension, immutable, System.currentTimeMillis() + DURATION_MS);

        var mc = Minecraft.getInstance();

        if (mc.player != null) {
            boolean sameDim = mc.level != null && mc.level.dimension().location().equals(dimension);
            Component msg = sameDim
                    ? Component.translatable("foxstweaks.wires.highlight", immutable.getX(), immutable.getY(), immutable.getZ())
                    : Component.translatable("foxstweaks.wires.highlight_dim", immutable.getX(), immutable.getY(), immutable.getZ(), dimension.getPath());
            mc.player.displayClientMessage(msg, true);
        }
    }

    public static boolean isHighlighted(ResourceLocation dimension, BlockPos pos) {
        var h = current;

        if (h == null)
            return false;

        if (System.currentTimeMillis() >= h.expiresAt) {
            current = null;
            return false;
        }

        return h.dimension.equals(dimension) && h.pos.equals(pos);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        current = null;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        var h = current;

        if (h == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;

        if (IrisShadowPass.active())
            return;

        if (System.currentTimeMillis() >= h.expiresAt) {
            current = null;
            return;
        }

        var mc = Minecraft.getInstance();

        if (mc.level == null || !mc.level.dimension().location().equals(h.dimension))
            return;

        var camPos = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        AABB box = new AABB(
                h.pos.getX() - 0.02, h.pos.getY() - 0.02, h.pos.getZ() - 0.02,
                h.pos.getX() + 1.02, h.pos.getY() + 1.02, h.pos.getZ() + 1.02);

        pose.pushPose();
        pose.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = pose.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Tesselator tess = Tesselator.getInstance();

        BufferBuilder quads = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        addFilledBox(quads, mat, box, 1.0F, 0.78F, 0.25F, 0.28F);
        var quadMesh = quads.build();

        if (quadMesh != null)
            BufferUploader.drawWithShader(quadMesh);

        BufferBuilder lines = tess.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        addWireBox(lines, mat, box, 1.0F, 0.86F, 0.35F, 0.95F);
        var lineMesh = lines.build();

        if (lineMesh != null)
            BufferUploader.drawWithShader(lineMesh);

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    private static void addFilledBox(BufferBuilder b, Matrix4f m, AABB box, float r, float g, float bl, float a) {
        float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ;
        float x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;
        quad(b, m, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, bl, a);
        quad(b, m, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, bl, a);
        quad(b, m, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r, g, bl, a);
        quad(b, m, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, bl, a);
        quad(b, m, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, bl, a);
        quad(b, m, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, bl, a);
    }

    private static void quad(BufferBuilder b, Matrix4f m,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float x2, float y2, float z2, float x3, float y3, float z3,
            float r, float g, float bl, float a) {
        b.addVertex(m, x0, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z1).setColor(r, g, bl, a);
        b.addVertex(m, x2, y2, z2).setColor(r, g, bl, a);
        b.addVertex(m, x3, y3, z3).setColor(r, g, bl, a);
    }

    private static void addWireBox(BufferBuilder b, Matrix4f m, AABB box, float r, float g, float bl, float a) {
        float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ;
        float x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;
        seg(b, m, x0, y0, z0, x1, y0, z0, r, g, bl, a);
        seg(b, m, x1, y0, z0, x1, y0, z1, r, g, bl, a);
        seg(b, m, x1, y0, z1, x0, y0, z1, r, g, bl, a);
        seg(b, m, x0, y0, z1, x0, y0, z0, r, g, bl, a);
        seg(b, m, x0, y1, z0, x1, y1, z0, r, g, bl, a);
        seg(b, m, x1, y1, z0, x1, y1, z1, r, g, bl, a);
        seg(b, m, x1, y1, z1, x0, y1, z1, r, g, bl, a);
        seg(b, m, x0, y1, z1, x0, y1, z0, r, g, bl, a);
        seg(b, m, x0, y0, z0, x0, y1, z0, r, g, bl, a);
        seg(b, m, x1, y0, z0, x1, y1, z0, r, g, bl, a);
        seg(b, m, x1, y0, z1, x1, y1, z1, r, g, bl, a);
        seg(b, m, x0, y0, z1, x0, y1, z1, r, g, bl, a);
    }

    private static void seg(BufferBuilder b, Matrix4f m,
            float x0, float y0, float z0, float x1, float y1, float z1,
            float r, float g, float bl, float a) {
        b.addVertex(m, x0, y0, z0).setColor(r, g, bl, a);
        b.addVertex(m, x1, y1, z1).setColor(r, g, bl, a);
    }

    private WireHighlight() {
    }
}
