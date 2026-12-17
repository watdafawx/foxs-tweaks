package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.watdafawx.foxstweaks.spawnward.WardChunks;

import org.joml.Matrix4f;

import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.spawnward.RequestSpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload.Box;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.Util;
import net.minecraft.client.renderer.GameRenderer;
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
 * <p>The look is TorchMaster's own volume overlay: a coloured, scrolling force-field texture on the six faces of the box (depth
 * tested, so terrain hides it), a wireframe, and a glowing cube on the ward block. On top of that, for areas that are
 * hundreds of blocks wide or underground: the wireframe is drawn a second time without a depth test and with a deeper far
 * plane (so edges stay visible through terrain and past the render distance), a faint 8-block grid fades in on any wall, floor
 * or ceiling within 32 blocks, and the HUD says how far away the box is and in which direction (or how far each wall is, from
 * inside).
 * Holding either item shows nearby areas unless explicitly hidden. Pinned areas follow live edits. The server only
 * answers {@link RequestSpawnWardBoxesPayload}.
 */
public final class SpawnWardOutline {
    private static final int POLL_TICKS = 60;
    private static final double GRID_STEP = 8.0;
    private static final double GRID_WINDOW = 20.0;
    private static final double GRID_FADE = 32.0;

    private static List<Box> boxes = List.of();
    private static ResourceKey<Level> boxesLevel;
    private static long lastRequest = -1000;
    private static final Set<BlockPos> HIDDEN = new HashSet<>();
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
        HIDDEN.clear();
        PINNED.clear();
        live = null;
        lastRequest = -1000;
    }

    /** The screen's typed numbers for the ward it edits, drawn in place of the saved box until {@link #clearLive(BlockPos)}. */
    public static void setLive(Box box) {
        live = box;
    }

    public static void clearLive(BlockPos pos) {
        live = null;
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
        if (on) {
            PINNED.add(pos);
            HIDDEN.remove(pos);
        } else {
            PINNED.remove(pos);
            HIDDEN.add(pos);
        }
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
        return player != null && (isWardItem(player.getMainHandItem()) || isWardItem(player.getOffhandItem()));
    }

    /** A Spawn Ward or a Rain Shield: both draw their area. */
    private static boolean isWardItem(net.minecraft.world.item.ItemStack stack) {
        return stack.getItem() instanceof net.minecraft.world.item.BlockItem bi
                && bi.getBlock() instanceof dev.watdafawx.foxstweaks.spawnward.SpawnWardBlock;
    }

    static List<Box> nearby() { return boxes; }

    public static boolean visible(BlockPos pos) {
        return PINNED.contains(pos) || (!HIDDEN.contains(pos) && holdingWard());
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        if (boxesLevel != null && !boxesLevel.equals(mc.level.dimension())) {
            clear();
        }
        long now = mc.level.getGameTime();
        boolean any = holdingWard() || !PINNED.isEmpty() || live != null;
        if (any && now - lastRequest >= POLL_TICKS)
            requestNow();
    }

    // ---- drawing ---------------------------------------------------------------------------------------------------

    private static final ResourceLocation FORCEFIELD = ResourceLocation.withDefaultNamespace("textures/misc/forcefield.png");

    private static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;
        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        List<Box> shown = shownBoxes();
        if (shown.isEmpty())
            return;
        Vec3 cam = event.getCamera().getPosition();
        double renderBlocks = mc.options.getEffectiveRenderDistance() * 16.0;

        // Pass 1, TorchMaster's way: depth tested, for what is within the render distance.
        List<Box> near = new ArrayList<>();
        for (Box b : shown)
            if (within(b, cam, renderBlocks))
                near.add(b);
        if (!near.isEmpty()) {
            RenderSystem.enableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.polygonOffset(-3.0F, -3.0F);
            RenderSystem.enablePolygonOffset();
            RenderSystem.disableCull();
            RenderSystem.setShaderTexture(0, FORCEFIELD);
            for (Box b : near)
                volume(b, cam);
            RenderSystem.lineWidth(2.5F);
            for (Box b : near)
                wire(b, cam, 1.0F);
            RenderSystem.lineWidth(1.0F);
            RenderSystem.enableCull();
            RenderSystem.polygonOffset(0.0F, 0.0F);
            RenderSystem.disablePolygonOffset();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(true);
        }

        // Pass 2: the wireframe and grid again, through terrain and past the far plane.
        double reach = 0.0;
        for (Box b : shown)
            reach = Math.max(reach, farthestCorner(b, cam));
        Matrix4f original = new Matrix4f(RenderSystem.getProjectionMatrix());
        float zn = 0.05F;
        float zf = (float) Math.max(256.0, Math.min(16384.0, reach + 64.0));
        Matrix4f deep = new Matrix4f(original);
        deep.m22(-(zf + zn) / (zf - zn));
        deep.m32(-2.0F * zf * zn / (zf - zn));
        RenderSystem.setProjectionMatrix(deep, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.lineWidth(3.0F);
        for (Box b : shown) {
            wire(b, cam, 0.7F);
            if (b.chunks() == null) grid(b, cam);
        }
        RenderSystem.lineWidth(1.0F);

        // Pass 3: a glowing cube on each ward block (TorchMaster does the same for its torches), additive, always on top.
        RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE, SourceFactor.ONE, DestFactor.ZERO);
        RenderSystem.setShaderTexture(0, FORCEFIELD);
        for (Box b : shown)
            marker(b, cam);
        RenderSystem.setProjectionMatrix(original, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** The boxes to draw now: the screen's live one, plus every cached one that is wanted. */
    private static List<Box> shownBoxes() {
        List<Box> out = new ArrayList<>();
        for (Box b : boxes) {
            if (live != null && live.pos().equals(b.pos()))
                continue;
            if (visible(b.pos()))
                out.add(b);
        }
        if (live != null && visible(live.pos()))
            out.add(live);
        return out;
    }

    private static boolean within(Box b, Vec3 cam, double blocks) {
        double dx = Math.max(Math.max(b.minX() - cam.x, cam.x - (b.maxX() + 1)), 0);
        double dy = Math.max(Math.max(b.minY() - cam.y, cam.y - (b.maxY() + 1)), 0);
        double dz = Math.max(Math.max(b.minZ() - cam.z, cam.z - (b.maxZ() + 1)), 0);
        return dx * dx + dy * dy + dz * dz <= blocks * blocks;
    }

    private static double farthestCorner(Box b, Vec3 cam) {
        double dx = Math.max(Math.abs(b.minX() - cam.x), Math.abs(b.maxX() + 1 - cam.x));
        double dy = Math.max(Math.abs(b.minY() - cam.y), Math.abs(b.maxY() + 1 - cam.y));
        double dz = Math.max(Math.abs(b.minZ() - cam.z), Math.abs(b.maxZ() + 1 - cam.z));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static int color(Box b) {
        if (b.rain()) {
            // Rain Shield: cyan for rain only, violet when it also stops lightning, yellow for lightning only.
            if (b.mega() && b.dread())
                return 0xA87CFF;
            if (b.mega())
                return 0x3FD8F2;
            if (b.dread())
                return 0xFFD23F;
            return 0x9A9A9A;
        }
        if (b.mega() && b.dread())
            return 0x44FF66;
        if (b.mega())
            return 0xFF6A33;
        if (b.dread())
            return 0x4DB3FF;
        return 0x9A9A9A;
    }

    /** The six faces with TorchMaster's scrolling force-field texture, one tile per two blocks. */
    private static void volume(Box b, Vec3 cam) {
        int rgb = color(b);
        RenderSystem.setShaderColor(((rgb >> 16) & 255) / 255.0F, ((rgb >> 8) & 255) / 255.0F, (rgb & 255) / 255.0F, 0.38F);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        float x0 = (float) (b.minX() - cam.x);
        float x1 = (float) (b.maxX() + 1.0 - cam.x);
        float y0 = (float) (b.minY() - cam.y);
        float y1 = (float) (b.maxY() + 1.0 - cam.y);
        float z0 = (float) (b.minZ() - cam.z);
        float z1 = (float) (b.maxZ() + 1.0 - cam.z);
        float slide = (float) (Util.getMillis() % 3000L) / 3000.0F;
        float tx = (b.maxX() + 1 - b.minX()) / 2.0F;
        float ty = (b.maxY() + 1 - b.minY()) / 2.0F;
        float tz = (b.maxZ() + 1 - b.minZ()) / 2.0F;
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        if (b.chunks() != null) {
            chunkFaces(bb, b, cam, y0, y1, slide, 0);
        } else {
            quad(bb, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, slide, tz, ty);   // east
            quad(bb, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, slide, tz, ty);   // west
            quad(bb, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, slide, tx, ty);   // south
            quad(bb, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, slide, tx, ty);   // north
            quad(bb, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, slide, tx, tz);   // top
            quad(bb, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, slide, tx, tz);   // bottom
        }
        MeshData mesh = bb.build();
        if (mesh != null)
            BufferUploader.drawWithShader(mesh);
    }

    private static void quad(BufferBuilder bb, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy,
                             float cz, float dx, float dy, float dz, float slide, float us, float vs) {
        bb.addVertex(ax, ay, az).setUv(slide + us, slide + vs);
        bb.addVertex(bx, by, bz).setUv(slide + us, slide);
        bb.addVertex(cx, cy, cz).setUv(slide, slide);
        bb.addVertex(dx, dy, dz).setUv(slide, slide + vs);
    }

    /** TorchMaster's white wireframe, tinted. */
    private static void wire(Box b, Vec3 cam, float alpha) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        float x0 = (float) (b.minX() - cam.x);
        float x1 = (float) (b.maxX() + 1.0 - cam.x);
        float y0 = (float) (b.minY() - cam.y);
        float y1 = (float) (b.maxY() + 1.0 - cam.y);
        float z0 = (float) (b.minZ() - cam.z);
        float z1 = (float) (b.maxZ() + 1.0 - cam.z);
        int rgb = color(b);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        int c = (((int) (alpha * 255)) << 24) | rgb;
        if (b.chunks() != null) {
            chunkFaces(bb, b, cam, y0, y1, 0, c);
        } else {
            edge(bb, x0, y0, z0, x1, y0, z0, c);
            edge(bb, x1, y0, z0, x1, y0, z1, c);
            edge(bb, x1, y0, z1, x0, y0, z1, c);
            edge(bb, x0, y0, z1, x0, y0, z0, c);
            edge(bb, x0, y1, z0, x1, y1, z0, c);
            edge(bb, x1, y1, z0, x1, y1, z1, c);
            edge(bb, x1, y1, z1, x0, y1, z1, c);
            edge(bb, x0, y1, z1, x0, y1, z0, c);
            edge(bb, x0, y0, z0, x0, y1, z0, c);
            edge(bb, x1, y0, z0, x1, y1, z0, c);
            edge(bb, x1, y0, z1, x1, y1, z1, c);
            edge(bb, x0, y0, z1, x0, y1, z1, c);
        }
        MeshData mesh = bb.build();
        if (mesh != null)
            BufferUploader.drawWithShader(mesh);
    }

    // Draw only exposed sides. Shared faces would put walls through the middle of a selection.
    private static void chunkFaces(BufferBuilder bb, Box b, Vec3 cam, float lo, float hi, float slide, int line) {
        var mask = b.chunks();
        for (int i = mask.next(0); i >= 0; i = mask.next(i + 1)) {
            int x = WardChunks.x(b.pos(), i), z = WardChunks.z(b.pos(), i);
            float a = (float) (x * 16 - cam.x), c = (float) (z * 16 - cam.z);
            if (line == 0) {
                if (Math.abs(a) > 544 || Math.abs(c) > 544) continue;
                quad(bb, a,lo,c, a+16,lo,c, a+16,lo,c+16, a,lo,c+16, slide,8,8);
                quad(bb, a,hi,c, a+16,hi,c, a+16,hi,c+16, a,hi,c+16, slide,8,8);
            }
            for (int side = 0; side < 4; side++) {
                int dx = side == 0 ? -1 : side == 1 ? 1 : 0;
                int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
                if (mask.has(b.pos(), x + dx, z + dz)) continue;
                float x0 = a + (dx == 1 ? 16 : 0), x1 = a + (dx == -1 ? 0 : 16);
                float z0 = c + (dz == 1 ? 16 : 0), z1 = c + (dz == -1 ? 0 : 16);
                if (line == 0) {
                    quad(bb, x0,lo,z0, x1,lo,z1, x1,hi,z1, x0,hi,z0, slide,8,(hi-lo)/2);
                } else {
                    edge(bb, x0,lo,z0, x1,lo,z1, line);
                    edge(bb, x0,hi,z0, x1,hi,z1, line);
                    edge(bb, x0,lo,z0, x0,hi,z0, line);
                    edge(bb, x1,lo,z1, x1,hi,z1, line);
                }
            }
        }
    }

    private static void edge(BufferBuilder bb, float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        bb.addVertex(x0, y0, z0).setColor(argb);
        bb.addVertex(x1, y1, z1).setColor(argb);
    }

    /** Faint lines every 8 blocks on each face the player is within 32 blocks of, near the player only. */
    private static void grid(Box b, Vec3 cam) {
        var player = Minecraft.getInstance().player;
        if (player == null)
            return;
        double[] lo = {b.minX(), b.minY(), b.minZ()};
        double[] hi = {b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0};
        double[] p = {player.getX(), player.getY(), player.getZ()};
        int rgb = color(b);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        boolean any = false;
        for (int axis = 0; axis < 3; axis++) {
            for (int side = 0; side < 2; side++) {
                double plane = side == 0 ? lo[axis] : hi[axis];
                double d = Math.abs(p[axis] - plane);
                if (d > GRID_FADE)
                    continue;
                int a = (int) (0.55 * 255 * (1.0 - d / GRID_FADE));
                int argb = (a << 24) | rgb;
                int u = (axis + 1) % 3;
                int v = (axis + 2) % 3;
                double u0 = Math.max(lo[u], p[u] - GRID_WINDOW);
                double u1 = Math.min(hi[u], p[u] + GRID_WINDOW);
                double v0 = Math.max(lo[v], p[v] - GRID_WINDOW);
                double v1 = Math.min(hi[v], p[v] + GRID_WINDOW);
                if (u0 >= u1 || v0 >= v1)
                    continue;
                for (double uu = Math.ceil(u0 / GRID_STEP) * GRID_STEP; uu <= u1; uu += GRID_STEP)
                    any |= gridLine(bb, cam, axis, plane, u, uu, v, v0, v1, argb);
                for (double vv = Math.ceil(v0 / GRID_STEP) * GRID_STEP; vv <= v1; vv += GRID_STEP)
                    any |= gridLine(bb, cam, axis, plane, v, vv, u, u0, u1, argb);
            }
        }
        MeshData mesh = bb.build();
        if (mesh != null)
            BufferUploader.drawWithShader(mesh);
    }

    /** One grid line on the plane {@code axis = plane}: fixed on axis {@code fixed} at {@code at}, running along {@code run}. */
    private static boolean gridLine(BufferBuilder bb, Vec3 cam, int axis, double plane, int fixed, double at, int run, double from,
                                    double to, int argb) {
        double[] a = new double[3];
        double[] z = new double[3];
        a[axis] = plane;
        z[axis] = plane;
        a[fixed] = at;
        z[fixed] = at;
        a[run] = from;
        z[run] = to;
        edge(bb, (float) (a[0] - cam.x), (float) (a[1] - cam.y), (float) (a[2] - cam.z),
                (float) (z[0] - cam.x), (float) (z[1] - cam.y), (float) (z[2] - cam.z), argb);
        return true;
    }

    /** A glowing cube on the ward block, the way TorchMaster marks a torch. */
    private static void marker(Box b, Vec3 cam) {
        int rgb = color(b);
        RenderSystem.setShaderColor(((rgb >> 16) & 255) / 255.0F, ((rgb >> 8) & 255) / 255.0F, (rgb & 255) / 255.0F, 0.8F);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        // Grows with distance (one block per 60 away) so a ward hundreds of blocks off is still a findable cube, not a dot.
        double cx = b.pos().getX() + 0.5 - cam.x;
        double cy = b.pos().getY() + 0.5 - cam.y;
        double cz = b.pos().getZ() + 0.5 - cam.z;
        float half = (float) Math.max(0.5, Math.sqrt(cx * cx + cy * cy + cz * cz) / 120.0);
        float x0 = (float) cx - half;
        float x1 = (float) cx + half;
        float y0 = (float) cy - half;
        float y1 = (float) cy + half;
        float z0 = (float) cz - half;
        float z1 = (float) cz + half;
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        quad(bb, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 0.0F, 1.0F, 1.0F);
        quad(bb, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, 0.0F, 1.0F, 1.0F);
        quad(bb, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0.0F, 1.0F, 1.0F);
        quad(bb, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0.0F, 1.0F, 1.0F);
        quad(bb, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0.0F, 1.0F, 1.0F);
        quad(bb, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0.0F, 1.0F, 1.0F);
        MeshData mesh = bb.build();
        if (mesh != null)
            BufferUploader.drawWithShader(mesh);
        // And a gold wire cube so it is findable from far away.
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder lines = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        int c = 0xFFFFC933;
        edge(lines, x0, y0, z0, x1, y0, z0, c);
        edge(lines, x1, y0, z0, x1, y0, z1, c);
        edge(lines, x1, y0, z1, x0, y0, z1, c);
        edge(lines, x0, y0, z1, x0, y0, z0, c);
        edge(lines, x0, y1, z0, x1, y1, z0, c);
        edge(lines, x1, y1, z0, x1, y1, z1, c);
        edge(lines, x1, y1, z1, x0, y1, z1, c);
        edge(lines, x0, y1, z1, x0, y1, z0, c);
        edge(lines, x0, y0, z0, x0, y1, z0, c);
        edge(lines, x1, y0, z0, x1, y1, z0, c);
        edge(lines, x1, y0, z1, x1, y1, z1, c);
        edge(lines, x0, y0, z1, x0, y1, z1, c);
        MeshData lm = lines.build();
        if (lm != null)
            BufferUploader.drawWithShader(lm);
    }

    // ---- HUD -------------------------------------------------------------------------------------------------------

    /** Distances to each wall while the player is inside a shown box; how far away it is, and which way, while outside. */
    private static void renderHud(GuiGraphics gg, net.minecraft.client.DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || mc.screen != null)
            return;
        List<Box> shown = shownBoxes();
        if (shown.isEmpty())
            return;
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        Box inside = null;
        Box nearest = null;
        double best = Double.MAX_VALUE;
        for (Box b : shown) {
            if (b.chunks() != null) {
                if (b.contains(px, py, pz)) {
                    int x = (int) Math.floor(px) >> 4, z = (int) Math.floor(pz) >> 4;
                    int west = x, east = x, north = z, south = z;
                    while (b.chunks().has(b.pos(), west - 1, z)) west--;
                    while (b.chunks().has(b.pos(), east + 1, z)) east++;
                    while (b.chunks().has(b.pos(), x, north - 1)) north--;
                    while (b.chunks().has(b.pos(), x, south + 1)) south++;
                    inside = new Box(b.pos(), b.mega(), b.dread(), west*16, east*16+15, b.minY(), b.maxY(), north*16, south*16+15, b.rain());
                    break;
                }
                for (int i = b.chunks().next(0); i >= 0; i = b.chunks().next(i + 1)) {
                    int x = WardChunks.x(b.pos(), i)*16, z = WardChunks.z(b.pos(), i)*16;
                    double dx = Math.max(0, Math.max(x-px, px-x-16)), dz = Math.max(0, Math.max(z-pz, pz-z-16));
                    double dy = Math.max(0, Math.max(b.minY()-py, py-b.maxY()-1));
                    double d = dx*dx + dy*dy + dz*dz;
                    if (d < best) {
                        best = d;
                        nearest = new Box(b.pos(), b.mega(), b.dread(), x, x+15, b.minY(), b.maxY(), z, z+15, b.rain());
                    }
                }
                continue;
            }
            double dx = Math.max(Math.max(b.minX() - px, px - (b.maxX() + 1)), 0);
            double dy = Math.max(Math.max(b.minY() - py, py - (b.maxY() + 1)), 0);
            double dz = Math.max(Math.max(b.minZ() - pz, pz - (b.maxZ() + 1)), 0);
            double d = dx * dx + dy * dy + dz * dz;
            if (d == 0.0) {
                inside = b;
                break;
            }
            if (d < best) {
                best = d;
                nearest = b;
            }
        }
        Component text;
        if (inside != null) {
            text = Component.translatable(inside.rain() ? "screen.foxstweaks.rain_shield.hud" : "screen.foxstweaks.spawn_ward.hud",
                    (int) (px - inside.minX()), (int) (inside.maxX() + 1 - px),
                    (int) (pz - inside.minZ()), (int) (inside.maxZ() + 1 - pz),
                    (int) (inside.maxY() + 1 - py), (int) (py - inside.minY()));
        } else if (nearest != null) {
            double nx = Math.max(nearest.minX(), Math.min(nearest.maxX() + 1, px));
            double nz = Math.max(nearest.minZ(), Math.min(nearest.maxZ() + 1, pz));
            text = Component.translatable(nearest.rain() ? "screen.foxstweaks.rain_shield.hud_outside"
                    : "screen.foxstweaks.spawn_ward.hud_outside", (int) Math.sqrt(best), compass(nx - px, nz - pz));
        } else {
            return;
        }
        int w = mc.font.width(text);
        gg.drawString(mc.font, text, (gg.guiWidth() - w) / 2, gg.guiHeight() - 59 - 24, 0xFFE8EDF5, true);
    }

    /** Eight-way compass word for a step of (dx east, dz south). */
    private static String compass(double dx, double dz) {
        if (Math.abs(dx) < 0.5 && Math.abs(dz) < 0.5)
            return "-";
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        if (deg < 0)
            deg += 360.0;
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return names[(int) Math.round(deg / 45.0) % 8];
    }
}
