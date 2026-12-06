package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.joml.Matrix4f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * In-world 3D highlight overlay for the Tick Monitor's Find / Tp actions.
 *
 * <p>Draws at {@link RenderLevelStageEvent.Stage#AFTER_TRANSLUCENT_BLOCKS} using vanilla position-color quads and
 * {@code DEBUG_LINES} (guarded by {@code IrisShadowPass.active()}), so it works cleanly under Vanilla, Sodium, and
 * Iris shader packs. Zero rendering or tick cost when no highlight is active.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class TickMonitorHighlight {
    private static final double MAX_LABEL_DIST = 256.0;

    private record EntityPin(UUID uuid, double x, double y, double z, float w, float h) {
    }

    private static final class Active {
        final ResourceLocation dim;
        final String kind;
        final String label;
        final double ms;
        final long expiresAt;
        final double tx, ty, tz;
        final Integer cx, cz;
        final List<EntityPin> entities;
        final List<BlockPos> blocks;
        final Map<UUID, Entity> liveEntities = new HashMap<>();

        Active(ResourceLocation dim, String kind, String label, double ms, long expiresAt,
                double tx, double ty, double tz, Integer cx, Integer cz,
                List<EntityPin> entities, List<BlockPos> blocks) {
            this.dim = dim;
            this.kind = kind;
            this.label = label;
            this.ms = ms;
            this.expiresAt = expiresAt;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.cx = cx;
            this.cz = cz;
            this.entities = entities;
            this.blocks = blocks;
        }
    }

    private static volatile Active current;
    private static int devDrawnFrames;

    private TickMonitorHighlight() {
    }

    /** Installs a highlight from a server {@code LOCATE}/{@code TELEPORT} reply JSON. */
    public static void apply(JsonObject hl) {
        if (hl == null)
            return;

        ResourceLocation dim = ResourceLocation.tryParse(str(hl, "dim", ""));

        if (dim == null)
            return;

        String kind = str(hl, "kind", "");
        String label = str(hl, "label", "");
        double ms = hl.has("ms") ? hl.get("ms").getAsDouble() : 0.0;
        long durationMs = hl.has("durationMs") ? hl.get("durationMs").getAsLong() : 15_000L;
        double tx = hl.has("tx") ? hl.get("tx").getAsDouble() : 0.0;
        double ty = hl.has("ty") ? hl.get("ty").getAsDouble() : 64.0;
        double tz = hl.has("tz") ? hl.get("tz").getAsDouble() : 0.0;
        Integer cx = hl.has("cx") ? hl.get("cx").getAsInt() : null;
        Integer cz = hl.has("cz") ? hl.get("cz").getAsInt() : null;

        List<EntityPin> entities = new ArrayList<>();

        if (hl.has("entities") && hl.get("entities").isJsonArray()) {
            for (JsonElement el : hl.getAsJsonArray("entities")) {
                JsonObject o = el.getAsJsonObject();
                UUID uuid = null;

                try {
                    uuid = UUID.fromString(str(o, "uuid", ""));
                } catch (IllegalArgumentException ignored) {
                }

                entities.add(new EntityPin(uuid,
                        o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(),
                        o.has("w") ? o.get("w").getAsFloat() : 0.6f,
                        o.has("h") ? o.get("h").getAsFloat() : 1.8f));
            }
        }

        List<BlockPos> blocks = new ArrayList<>();

        if (hl.has("blocks") && hl.get("blocks").isJsonArray()) {
            for (JsonElement el : hl.getAsJsonArray("blocks")) {
                JsonArray a = el.getAsJsonArray();

                if (a.size() >= 3)
                    blocks.add(new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt()));
            }
        }

        current = new Active(dim, kind, label, ms, System.currentTimeMillis() + durationMs,
                tx, ty, tz, cx, cz, entities, blocks);
    }

    public static void clear() {
        current = null;
    }

    public static boolean hasActive() {
        Active h = current;

        if (h == null)
            return false;

        if (System.currentTimeMillis() >= h.expiresAt) {
            current = null;
            return false;
        }

        return true;
    }

    public static int remainingSeconds() {
        Active h = current;

        if (h == null)
            return 0;

        long left = h.expiresAt - System.currentTimeMillis();

        if (left <= 0) {
            current = null;
            return 0;
        }

        return (int) Math.ceil(left / 1000.0);
    }

    /** Dev check helper: shorten the active highlight's expiry to test auto-clear without waiting 15 s. */
    public static void devExpireInMs(long ms) {
        Active h = current;

        if (h != null) {
            current = new Active(h.dim, h.kind, h.label, h.ms, System.currentTimeMillis() + ms,
                    h.tx, h.ty, h.tz, h.cx, h.cz, h.entities, h.blocks);
        }
    }

    public static int devDrawnFrames() {
        return devDrawnFrames;
    }

    public static String activeSummary() {
        Active h = current;
        return h == null ? "" : h.label;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        current = null;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Active h = current;

        if (h == null)
            return;

        if (System.currentTimeMillis() >= h.expiresAt) {
            current = null;
            return;
        }

        Minecraft mc = Minecraft.getInstance();

        if (mc.level == null || !mc.level.dimension().location().equals(h.dim)) {
            h.liveEntities.clear();
            return;
        }

        if (h.entities.isEmpty())
            return;

        h.liveEntities.clear();
        Map<UUID, EntityPin> wanted = new HashMap<>(h.entities.size() * 2);

        for (EntityPin p : h.entities)
            if (p.uuid != null)
                wanted.put(p.uuid, p);

        if (wanted.isEmpty())
            return;

        for (Entity e : mc.level.entitiesForRendering()) {
            if (!e.isRemoved() && wanted.containsKey(e.getUUID()))
                h.liveEntities.put(e.getUUID(), e);
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Active h = current;

        if (h == null)
            return;

        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;

        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;

        if (System.currentTimeMillis() >= h.expiresAt) {
            current = null;
            return;
        }

        Minecraft mc = Minecraft.getInstance();

        if (mc.level == null || !mc.level.dimension().location().equals(h.dim))
            return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Camera camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack pose = event.getPoseStack();

        float[] rgb = colorFor(h.ms);
        float r = rgb[0], g = rgb[1], bl = rgb[2];

        // Resolve entity boxes (live interpolated AABBs for in-range entities, snapshot fallback otherwise).
        List<AABB> entityBoxes = new ArrayList<>(h.entities.size());
        for (EntityPin pin : h.entities) {
            Entity live = pin.uuid == null ? null : h.liveEntities.get(pin.uuid);
            if (live != null && !live.isRemoved()) {
                Vec3 lerp = live.getPosition(partial);
                AABB bb = live.getBoundingBox().move(lerp.x - live.getX(), lerp.y - live.getY(), lerp.z - live.getZ()).inflate(0.05);
                entityBoxes.add(bb);
            } else {
                float hw = Math.max(0.25f, pin.w * 0.5f) + 0.05f;
                float hh = Math.max(0.4f, pin.h) + 0.05f;
                entityBoxes.add(new AABB(pin.x - hw, pin.y, pin.z - hw, pin.x + hw, pin.y + hh, pin.z + hw));
            }
        }

        // Resolve block entity boxes.
        List<AABB> blockBoxes = new ArrayList<>(h.blocks.size());
        for (BlockPos bp : h.blocks) {
            blockBoxes.add(new AABB(bp.getX() - 0.02, bp.getY() - 0.02, bp.getZ() - 0.02,
                    bp.getX() + 1.02, bp.getY() + 1.02, bp.getZ() + 1.02));
        }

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

        // Pass 1: translucent filled boxes + beacon beam
        BufferBuilder quads = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        boolean anyQuad = false;

        // Beacon beam at target (tx, ty, tz) so the location is unmistakable even from afar or through terrain.
        double beamX = h.tx, beamZ = h.tz;
        double beamMinY = Math.max(mc.level.getMinBuildHeight(), h.ty - 32.0);
        double beamMaxY = Math.min(mc.level.getMaxBuildHeight() + 64.0, h.ty + 160.0);
        AABB outerBeam = new AABB(beamX - 0.22, beamMinY, beamZ - 0.22, beamX + 0.22, beamMaxY, beamZ + 0.22);
        AABB innerBeam = new AABB(beamX - 0.08, beamMinY, beamZ - 0.08, beamX + 0.08, beamMaxY, beamZ + 0.08);
        addFilledBox(quads, mat, outerBeam, r, g, bl, 0.24f);
        addFilledBox(quads, mat, innerBeam, 1.0f, 1.0f, 1.0f, 0.55f);
        anyQuad = true;

        if (h.cx != null && h.cz != null) {
            double x0 = h.cx * 16.0, z0 = h.cz * 16.0;
            double y0 = Math.max(mc.level.getMinBuildHeight(), h.ty - 8.0);
            double y1 = Math.min(mc.level.getMaxBuildHeight(), h.ty + 24.0);
            addFilledBox(quads, mat, new AABB(x0, y0, z0, x0 + 16.0, y1, z0 + 16.0), r, g, bl, 0.12f);
        }

        for (AABB box : entityBoxes)
            addFilledBox(quads, mat, box, r, g, bl, 0.26f);

        for (AABB box : blockBoxes)
            addFilledBox(quads, mat, box, r, g, bl, 0.26f);

        if (anyQuad) {
            var mesh = quads.build();
            if (mesh != null)
                BufferUploader.drawWithShader(mesh);
        }

        // Pass 2: crisp glowing wireframe outlines
        BufferBuilder lines = tess.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        boolean anyLine = false;

        if (h.cx != null && h.cz != null) {
            double x0 = h.cx * 16.0, z0 = h.cz * 16.0;
            double x1 = x0 + 16.0, z1 = z0 + 16.0;
            double y0 = Math.max(mc.level.getMinBuildHeight(), h.ty - 8.0);
            double y1 = Math.min(mc.level.getMaxBuildHeight(), h.ty + 24.0);
            addWireBox(lines, mat, new AABB(x0, y0, z0, x1, y1, z1), r, g, bl, 0.95f);
            // Tall corner guide pillars so the chunk footprint reads clearly from high/far away.
            double skyY = Math.min(mc.level.getMaxBuildHeight() + 32.0, h.ty + 96.0);
            seg(lines, mat, (float) x0, (float) y1, (float) z0, (float) x0, (float) skyY, (float) z0, r, g, bl, 0.50f);
            seg(lines, mat, (float) x1, (float) y1, (float) z0, (float) x1, (float) skyY, (float) z0, r, g, bl, 0.50f);
            seg(lines, mat, (float) x1, (float) y1, (float) z1, (float) x1, (float) skyY, (float) z1, r, g, bl, 0.50f);
            seg(lines, mat, (float) x0, (float) y1, (float) z1, (float) x0, (float) skyY, (float) z1, r, g, bl, 0.50f);
            anyLine = true;
        }

        for (AABB box : entityBoxes) {
            addWireBox(lines, mat, box, r, g, bl, 0.95f);
            anyLine = true;
        }

        for (AABB box : blockBoxes) {
            addWireBox(lines, mat, box, r, g, bl, 0.95f);
            anyLine = true;
        }

        if (anyLine) {
            var mesh = lines.build();
            if (mesh != null)
                BufferUploader.drawWithShader(mesh);
        }

        // Pass 3: floating billboard label at target
        Vec3 labelPos = new Vec3(beamX, h.ty + 2.2, beamZ);
        double dist = labelPos.distanceTo(camPos);

        if (dist <= MAX_LABEL_DIST) {
            float scale = (float) (0.0032 * Mth.clamp(dist, 2.5, 120.0));
            String msStr = String.format(Locale.ROOT, h.ms >= 10 ? "%.1f ms" : "%.2f ms", h.ms);
            String title = h.label.isEmpty() ? "Target" : h.label;
            Component text = Component.literal(title + " ")
                    .withStyle(Style.EMPTY.withColor(ChatFormatting.WHITE).withBold(true))
                    .append(Component.literal(msStr).withStyle(Style.EMPTY.withColor(heatChat(h.ms))))
                    .append(Component.literal(String.format(Locale.ROOT, "  %.0fm  (%ds)", dist, remainingSeconds()))
                            .withStyle(ChatFormatting.GRAY));

            MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
            Font font = mc.font;
            pose.pushPose();
            pose.translate(labelPos.x, labelPos.y, labelPos.z);
            pose.mulPose(camera.rotation());
            pose.scale(scale, -scale, scale);
            float lx = -font.width(text) / 2.0f;
            font.drawInBatch(text, lx, 0, 0xFFFFFFFF, true, pose.last().pose(), buf,
                    Font.DisplayMode.SEE_THROUGH, 0, 0xF000F0);
            pose.popPose();
            buf.endBatch();
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        pose.popPose();
        devDrawnFrames++;
    }

    private static float[] colorFor(double ms) {
        if (ms >= 2.0)
            return new float[]{1.0f, 0.30f, 0.28f};

        if (ms >= 0.5)
            return new float[]{1.0f, 0.78f, 0.22f};

        return new float[]{0.25f, 0.90f, 1.0f};
    }

    private static ChatFormatting heatChat(double ms) {
        return ms >= 2.0 ? ChatFormatting.RED : ms >= 0.5 ? ChatFormatting.GOLD : ChatFormatting.AQUA;
    }

    private static String str(JsonObject o, String key, String def) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def;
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
}
