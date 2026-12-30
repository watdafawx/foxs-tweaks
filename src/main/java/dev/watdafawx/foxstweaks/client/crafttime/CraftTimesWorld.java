package dev.watdafawx.foxstweaks.client.crafttime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import appeng.api.client.AEKeyRendering;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report.Spot;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/** The outlines around pattern providers, seen through walls, each with what it makes and how that goes. */
public final class CraftTimesWorld {
    /** Within so many blocks a label has words. */
    private static final double NAMES = 32;
    private static final int MOST_LABELS = 40;
    /** Half as thick as an edge at the block, and how much it grows with the distance, so that far ones can still be seen. */
    private static final double THIN = 0.012, GROW = 0.0009;
    /** Counted up for the dev check. */
    public static int drawn;

    /** How the world was last looked at, for the labels. */
    private static Vec3 eye = Vec3.ZERO;
    private static Matrix4f view = new Matrix4f();
    private static long seen;

    private CraftTimesWorld() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> {
            if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS && !CraftTimesClient.spots.isEmpty())
                Guard.run(Guard.Part.WORLD, () -> render(e));
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Pre e) -> {
            if (!CraftTimesClient.spots.isEmpty())
                Guard.run(Guard.Part.WORLD, () -> labels(e.getGuiGraphics()));
        });
    }

    private static void render(RenderLevelStageEvent e) {
        var mc = Minecraft.getInstance();

        if (mc.level == null || IrisShadowPass.active())
            return;

        var here = here(mc);
        if (here.isEmpty())
            return;

        eye = e.getCamera().getPosition();
        view = new Matrix4f(e.getProjectionMatrix()).mul(e.getModelViewMatrix());
        seen = Util.getMillis();
        var pose = e.getPoseStack();
        pose.pushPose();
        pose.translate(-eye.x, -eye.y, -eye.z);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        try {
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (var spot : here)
                outline(buffer, pose.last().pose(), box(mc, spot), eye, CraftTimesClient.color(spot.state()) & 0xFFFFFF);

            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
            pose.popPose();
        }
        drawn++;
    }

    /**
     * What each one makes and how that goes, on the HUD where the block is: in the world a shader pack would tint and cover the words. Far
     * ones only show the item.
     */
    private static void labels(GuiGraphics g) {
        var mc = Minecraft.getInstance();

        if (mc.level == null || mc.options.hideGui || Util.getMillis() - seen > 1000)
            return;

        var near = new ArrayList<>(here(mc));
        near.sort(Comparator.comparingDouble(s -> s.pos().distToCenterSqr(eye)));
        g.pose().pushPose();

        // The nearest last, over the others.
        for (var i = Math.min(near.size(), MOST_LABELS) - 1; i >= 0; i--) {
            var spot = near.get(i);
            var box = box(mc, spot);
            var at = view.transform(new Vector4f((float) ((box.minX + box.maxX) / 2 - eye.x), (float) (box.maxY + 0.2 - eye.y), (float) ((box.minZ + box.maxZ) / 2 - eye.z), 1));

            if (at.w <= 0.05F)
                continue;

            var x = Math.round((at.x / at.w + 1) / 2 * g.guiWidth());
            var y = Math.round((1 - at.y / at.w) / 2 * g.guiHeight());
            if (x < 0 || y < 0 || x > g.guiWidth() || y > g.guiHeight())
                continue;

            var name = spot.pos().distToCenterSqr(eye) < NAMES * NAMES;
            var state = name && spot.state() != State.PLANNED ? Component.translatable("foxstweaks.crafttime.label." + CraftTimesClient.name(spot.state())) : null;
            var w = name ? Math.max(mc.font.width(spot.what().getDisplayName()), state == null ? 0 : mc.font.width(state)) + 24 : 20;
            int left = x - w / 2, top = y - 21, color = CraftTimesClient.onDark(spot.state());
            g.pose().translate(0, 0, 20);
            g.fill(left, top, left + w, top + 20, 0xD0141420);
            g.fill(left, top + 20, left + w, top + 21, color);
            AEKeyRendering.drawInGui(mc, g, left + 2, top + 2, spot.what());

            if (name)
                g.drawString(mc.font, spot.what().getDisplayName().getString(), left + 21, top + (state == null ? 6 : 1), 0xFFFFFFFF, false);
            if (state != null)
                g.drawString(mc.font, state, left + 21, top + 11, color, false);
        }

        g.pose().popPose();
    }

    private static List<Spot> here(Minecraft mc) {
        return CraftTimesClient.spots.stream().filter(s -> s.level().equals(mc.level.dimension().location())).toList();
    }

    private static AABB box(Minecraft mc, Spot spot) {
        var shape = mc.level.getBlockState(spot.pos()).getShape(mc.level, spot.pos());
        return (shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds()).move(spot.pos());
    }

    /** Twelve thin bars: lines are one pixel wide whatever the distance, and some shader packs drop them. */
    private static void outline(BufferBuilder b, Matrix4f m, AABB box, Vec3 eye, int rgb) {
        var t = THIN + GROW * box.getCenter().distanceTo(eye);
        fill(b, m, box.inflate(t), rgb, 40);

        for (var i = 0; i < 4; i++) {
            double x = (i & 1) == 0 ? box.minX : box.maxX, y = (i & 1) == 0 ? box.minY : box.maxY, z = (i & 2) == 0 ? box.minZ : box.maxZ,
                    y2 = (i & 2) == 0 ? box.minY : box.maxY;
            fill(b, m, new AABB(box.minX - t, y - t, z - t, box.maxX + t, y + t, z + t), rgb, 235);
            fill(b, m, new AABB(x - t, box.minY - t, z - t, x + t, box.maxY + t, z + t), rgb, 235);
            fill(b, m, new AABB(x - t, y2 - t, box.minZ - t, x + t, y2 + t, box.maxZ + t), rgb, 235);
        }
    }

    private static void fill(BufferBuilder b, Matrix4f m, AABB box, int rgb, int alpha) {
        float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ, x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;
        var color = alpha << 24 | rgb;
        float[][] corners = {
                {x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, {x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0},
                {x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0}, {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1},
                {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0}, {x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1}};

        for (var face : corners)
            for (var i = 0; i < 12; i += 3)
                b.addVertex(m, face[i], face[i + 1], face[i + 2]).setColor(color);
    }
}
