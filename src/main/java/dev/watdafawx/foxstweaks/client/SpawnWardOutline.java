package dev.watdafawx.foxstweaks.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.OptionalDouble;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.spawnward.RequestSpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWard;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload.Box;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Draws Spawn Ward boxes in the world so a player can see the whole area, above or below ground.
 *
 * <p>Every box is twelve edges drawn twice: bright with the depth test (what is in front of the terrain) and faint
 * without it (so a box inside a mountain, or a ward in a cave, still shows). Within a few blocks of a wall, floor or ceiling a
 * 8-block grid fades in on that face, so the player can read where it is from inside a box that is far wider than the view.
 * Wards are shown while the player holds the Spawn Ward item, while its screen is open (following the typed numbers), for
 * thirty seconds after the screen closes, and for as long as the screen's "keep showing" is on. Client only; the server only
 * answers {@link RequestSpawnWardBoxesPayload}.
 */
public final class SpawnWardOutline {
    private static final int POLL_TICKS = 60;
    private static final int AFTER_CLOSE_TICKS = 600;
    private static final double GRID_STEP = 8.0;
    private static final double GRID_WINDOW = 20.0;
    private static final double GRID_FADE = 32.0;

    private static List<Box> boxes = List.of();
    private static ResourceKey<Level> boxesLevel;
    private static long lastRequest = -1000;
    private static final Map<BlockPos, Long> SHOW_UNTIL = new HashMap<>();
    private static final Set<BlockPos> PINNED = new HashSet<>();
    private static Box live;

    private SpawnWardOutline() {
    }

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(SpawnWardOutline::onTick);
        NeoForge.EVENT_BUS.addListener(SpawnWardOutline::onRender);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> clear());
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAbove(VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "spawn_ward_area"), SpawnWardOutline::renderHud));
    }

    // ---- state -----------------------------------------------------------------------------------------------------

    public static void receive(SpawnWardBoxesPayload payload) {
        boxes = payload.boxes();
        var mc = Minecraft.getInstance();
        boxesLevel = mc.level == null ? null : mc.level.dimension();
    }

    private static void clear() {
        boxes = List.of();
        boxesLevel = null;
        SHOW_UNTIL.clear();
        PINNED.clear();
        live = null;
        lastRequest = -1000;
    }

    /** The screen's typed numbers for the ward it edits, drawn in place of the saved box until {@link #clearLive()}. */
    public static void setLive(Box box) {
        live = box;
    }

    public static void clearLive(BlockPos pos) {
        live = null;
        var mc = Minecraft.getInstance();
        if (mc.level != null)
            SHOW_UNTIL.put(pos, mc.level.getGameTime() + AFTER_CLOSE_TICKS);
        requestNow();
    }

    /** For the dev check: how many boxes the client holds. */
    public static int debugBoxes() {
        return boxes.size();
    }

    public static String debugState() {
        return boxes + " live=" + live + " holding=" + holdingWard();
    }

    public static boolean isPinned(BlockPos pos) {
        return PINNED.contains(pos);
    }

    public static void setPinned(BlockPos pos, boolean on) {
        if (on)
            PINNED.add(pos);
        else
            PINNED.remove(pos);
    }

    /** Asks the server for fresh boxes (after an Apply, so the saved box matches what was sent). */
    public static void requestNow() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.getConnection() == null || !mc.getConnection().hasChannel(RequestSpawnWardBoxesPayload.TYPE))
            return;
        lastRequest = mc.level.getGameTime();
        PacketDistributor.sendToServer(new RequestSpawnWardBoxesPayload());
    }

    private static boolean holdingWard() {
        var player = Minecraft.getInstance().player;
        return player != null && (player.getMainHandItem().is(SpawnWard.ITEM.get()) || player.getOffhandItem().is(SpawnWard.ITEM.get()));
    }

    private static boolean wanted(Box b, long now, boolean holding) {
        if (holding || PINNED.contains(b.pos()))
            return true;
        Long until = SHOW_UNTIL.get(b.pos());
        return until != null && until > now;
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        if (boxesLevel != null && !boxesLevel.equals(mc.level.dimension())) {
            boxes = List.of();
            boxesLevel = null;
        }
        long now = mc.level.getGameTime();
        SHOW_UNTIL.values().removeIf(t -> t <= now);
        boolean any = holdingWard() || !PINNED.isEmpty() || !SHOW_UNTIL.isEmpty() || live != null;
        if (any && now - lastRequest >= POLL_TICKS)
            requestNow();
    }

    // ---- drawing ---------------------------------------------------------------------------------------------------

    private static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;
        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        long now = mc.level.getGameTime();
        boolean holding = holdingWard();
        Vec3 cam = event.getCamera().getPosition();

        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer through = null;
        VertexConsumer front = null;
        PoseStack.Pose pose = event.getPoseStack().last();
        boolean drew = false;
        for (Box b : boxes) {
            if (live != null && live.pos().equals(b.pos()))
                continue;
            if (!wanted(b, now, holding) || far(b, cam))
                continue;
            if (!drew) {
                through = buffers.getBuffer(Types.THROUGH);
                drew = true;
            }
            draw(through, null, pose, cam, b);
        }
        if (live != null && !far(live, cam)) {
            if (!drew)
                through = buffers.getBuffer(Types.THROUGH);
            drew = true;
            draw(through, null, pose, cam, live);
        }
        if (!drew)
            return;
        buffers.endBatch(Types.THROUGH);

        front = buffers.getBuffer(Types.FRONT);
        for (Box b : boxes) {
            if (live != null && live.pos().equals(b.pos()))
                continue;
            if (wanted(b, now, holding) && !far(b, cam))
                edges(front, pose, cam, b, 0.95F);
        }
        if (live != null && !far(live, cam))
            edges(front, pose, cam, live, 0.95F);
        buffers.endBatch(Types.FRONT);
    }

    private static boolean far(Box b, Vec3 cam) {
        double dx = Math.max(Math.max(b.minX() - cam.x, cam.x - (b.maxX() + 1)), 0);
        double dz = Math.max(Math.max(b.minZ() - cam.z, cam.z - (b.maxZ() + 1)), 0);
        return dx * dx + dz * dz > 2048.0 * 2048.0;
    }

    private static int color(Box b) {
        if (b.mega() && b.dread())
            return 0x44FF66;
        if (b.mega())
            return 0xFF6A33;
        if (b.dread())
            return 0x4DB3FF;
        return 0x9A9A9A;
    }

    /** The see-through pass: edges, the grid on nearby faces, and the ward block itself. */
    private static void draw(VertexConsumer c, VertexConsumer unused, PoseStack.Pose pose, Vec3 cam, Box b) {
        edges(c, pose, cam, b, 0.55F);
        grid(c, pose, cam, b);
        // The ward block, so the player can find where the box belongs.
        double x = b.pos().getX();
        double y = b.pos().getY();
        double z = b.pos().getZ();
        cuboid(c, pose, cam, x, y, z, x + 1, y + 1, z + 1, 0xFFC933, 0.9F);
    }

    private static void edges(VertexConsumer c, PoseStack.Pose pose, Vec3 cam, Box b, float alpha) {
        cuboid(c, pose, cam, b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0, color(b), alpha);
    }

    private static void cuboid(VertexConsumer c, PoseStack.Pose pose, Vec3 cam, double x0, double y0, double z0,
                               double x1, double y1, double z1, int rgb, float alpha) {
        for (int i = 0; i < 4; i++) {
            double x = (i & 1) == 0 ? x0 : x1;
            double z = (i & 2) == 0 ? z0 : z1;
            line(c, pose, cam, x, y0, z, x, y1, z, rgb, alpha);
        }
        for (int i = 0; i < 2; i++) {
            double y = i == 0 ? y0 : y1;
            line(c, pose, cam, x0, y, z0, x1, y, z0, rgb, alpha);
            line(c, pose, cam, x0, y, z1, x1, y, z1, rgb, alpha);
            line(c, pose, cam, x0, y, z0, x0, y, z1, rgb, alpha);
            line(c, pose, cam, x1, y, z0, x1, y, z1, rgb, alpha);
        }
    }

    /** Faint lines every 8 blocks on each face the player is within 32 blocks of, near the player only. */
    private static void grid(VertexConsumer c, PoseStack.Pose pose, Vec3 cam, Box b) {
        var player = Minecraft.getInstance().player;
        if (player == null)
            return;
        double[] lo = {b.minX(), b.minY(), b.minZ()};
        double[] hi = {b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0};
        double[] p = {player.getX(), player.getY(), player.getZ()};
        int rgb = color(b);
        for (int axis = 0; axis < 3; axis++) {
            for (int side = 0; side < 2; side++) {
                double plane = side == 0 ? lo[axis] : hi[axis];
                double d = Math.abs(p[axis] - plane);
                if (d > GRID_FADE)
                    continue;
                float alpha = (float) (0.45 * (1.0 - d / GRID_FADE));
                int u = (axis + 1) % 3;
                int v = (axis + 2) % 3;
                double u0 = Math.max(lo[u], p[u] - GRID_WINDOW);
                double u1 = Math.min(hi[u], p[u] + GRID_WINDOW);
                double v0 = Math.max(lo[v], p[v] - GRID_WINDOW);
                double v1 = Math.min(hi[v], p[v] + GRID_WINDOW);
                if (u0 >= u1 || v0 >= v1)
                    continue;
                for (double uu = Math.ceil(u0 / GRID_STEP) * GRID_STEP; uu <= u1; uu += GRID_STEP)
                    gridLine(c, pose, cam, axis, plane, u, uu, v, v0, v1, rgb, alpha);
                for (double vv = Math.ceil(v0 / GRID_STEP) * GRID_STEP; vv <= v1; vv += GRID_STEP)
                    gridLine(c, pose, cam, axis, plane, v, vv, u, u0, u1, rgb, alpha);
            }
        }
    }

    /** One grid line on the plane {@code axis = plane}: fixed on axis {@code fixed} at {@code at}, running along {@code run}. */
    private static void gridLine(VertexConsumer c, PoseStack.Pose pose, Vec3 cam, int axis, double plane, int fixed, double at,
                                 int run, double from, double to, int rgb, float alpha) {
        double[] a = new double[3];
        double[] z = new double[3];
        a[axis] = plane;
        z[axis] = plane;
        a[fixed] = at;
        z[fixed] = at;
        a[run] = from;
        z[run] = to;
        line(c, pose, cam, a[0], a[1], a[2], z[0], z[1], z[2], rgb, alpha);
    }

    private static void line(VertexConsumer c, PoseStack.Pose pose, Vec3 cam, double x0, double y0, double z0, double x1,
                             double y1, double z1, int rgb, float alpha) {
        float ax = (float) (x0 - cam.x);
        float ay = (float) (y0 - cam.y);
        float az = (float) (z0 - cam.z);
        float bx = (float) (x1 - cam.x);
        float by = (float) (y1 - cam.y);
        float bz = (float) (z1 - cam.z);
        float nx = bx - ax;
        float ny = by - ay;
        float nz = bz - az;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1.0E-4F)
            return;
        nx /= len;
        ny /= len;
        nz /= len;
        int r = (rgb >> 16) & 255;
        int g = (rgb >> 8) & 255;
        int bl = rgb & 255;
        int a = (int) (alpha * 255.0F);
        c.addVertex(pose, ax, ay, az).setColor(r, g, bl, a).setNormal(pose, nx, ny, nz);
        c.addVertex(pose, bx, by, bz).setColor(r, g, bl, a).setNormal(pose, nx, ny, nz);
    }

    /** Line render types: the same lines with and without a depth test. */
    private static final class Types extends RenderType {
        static final RenderType THROUGH = RenderType.create("foxstweaks_ward_through", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 1536, false, false, RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(2.5)))
                        .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));

        static final RenderType FRONT = RenderType.create("foxstweaks_ward_front", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 1536, false, false, RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(3.0)))
                        .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));

        private Types() {
            super("foxstweaks_ward_types", DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536, false, false,
                    () -> {
                    }, () -> {
                    });
        }
    }

    // ---- HUD -------------------------------------------------------------------------------------------------------

    /** Distances to each wall while the player is inside a shown box. */
    private static void renderHud(GuiGraphics gg, net.minecraft.client.DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || mc.screen != null)
            return;
        long now = mc.level.getGameTime();
        boolean holding = holdingWard();
        Box inside = null;
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        for (Box b : live != null ? java.util.stream.Stream.concat(java.util.stream.Stream.of(live), boxes.stream()).toList() : boxes) {
            if (!(b == live) && !wanted(b, now, holding))
                continue;
            if (px >= b.minX() && px < b.maxX() + 1 && py >= b.minY() && py < b.maxY() + 1 && pz >= b.minZ() && pz < b.maxZ() + 1) {
                inside = b;
                break;
            }
        }
        if (inside == null)
            return;
        Component text = Component.translatable("screen.foxstweaks.spawn_ward.hud",
                (int) (px - inside.minX()), (int) (inside.maxX() + 1 - px),
                (int) (pz - inside.minZ()), (int) (inside.maxZ() + 1 - pz),
                (int) (inside.maxY() + 1 - py), (int) (py - inside.minY()));
        int w = mc.font.width(text);
        int x = (gg.guiWidth() - w) / 2;
        int y = gg.guiHeight() - 59 - 24;
        gg.drawString(mc.font, text, x, y, 0xFFE8EDF5, true);
    }
}
