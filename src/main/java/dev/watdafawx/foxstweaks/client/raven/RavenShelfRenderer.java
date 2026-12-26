package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Puts one shelf's parts on screen in order: solid things first, light last. */
public final class RavenShelfRenderer implements BlockEntityRenderer<RavenShelfBlockEntity> {
    private final RavenLibrary library = new RavenLibrary();

    public RavenShelfRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(RavenShelfBlockEntity shelf, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (shelf.getLevel() == null)
            return;

        var fx = RavenShelfFx.of(shelf);
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        boolean shadow = IrisShadowPass.active();
        float yaw = fx.yaw();
        var right = turn(new Vector3f(camera.getLeftVector()).negate(), -yaw);
        var up = turn(new Vector3f(camera.getUpVector()), -yaw);

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(-0.5, -0.5, -0.5);
        var f = new RavenFrame(fx, pose, buffers, partialTick, fx.age + partialTick, light, fx.toLocal(camera.getPosition()), right, up);

        RavenBooks.draw(f, shadow);
        RavenMagic.familiar(f, shadow);
        if (!shadow && fx.life.at(partialTick) > 0) {
            if (ClientConfig.RAVEN_ENDLESS.get())
                library.draw(f);
            RavenEye.draw(f);
            RavenMagic.runes(f);
            RavenMagic.mood(f);
            RavenMagic.awakening(f);
            RavenMagic.title(f);
        }
        pose.popPose();
    }

    private static Vector3f turn(Vector3f v, float degrees) {
        var r = RavenShelfFx.rotate(new Vec3(v), degrees);
        return RavenDraw.v(r);
    }

    /** The books, the familiar and the constellation all leave the block. */
    @Override
    public boolean shouldRenderOffScreen(RavenShelfBlockEntity shelf) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(RavenShelfBlockEntity shelf) {
        return new AABB(shelf.getBlockPos()).inflate(4, 4, 4);
    }

    @Override
    public int getViewDistance() {
        return 64;
    }
}
