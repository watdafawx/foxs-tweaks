package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import dev.watdafawx.foxstweaks.hologram.HologramSkybox;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.Consumer;

/** Temporarily routes world clicks to the Skybox Opening being placed or brushed. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
final class HologramSkyWand {
    private static final int SIZE = HologramSkyMask.SIZE;
    private static final double REACH = 128.0;
    private static final float MIN_BRUSH = 0.5F;
    private static final float MAX_BRUSH = 16.0F;

    private static final int BG = 0xDC0D1117;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int MUTED = 0xFF8B97A8;
    private static final int CYAN = 0xFF3EE6FF;
    private static final float CYAN_R = 0x3E / 255.0F;
    private static final float CYAN_G = 0xE6 / 255.0F;
    private static final float CYAN_B = 1.0F;

    @Nullable
    private static Edit edit;

    private static final class Edit {
        HologramSpec spec;
        HologramLayer layer;
        int index;
        boolean brush;
        ClientLevel level;
        Screen screen;
        Consumer<HologramLayer> apply;
        @Nullable
        BlockHitResult first;
        @Nullable
        BlockHitResult hoverHit;
        HologramSkybox.Plane plane;
        BitSet mask;
        float brushRadius = 1.5F;
        @Nullable
        Vector3f lastWorldHit;
        int lastAction;
        String status = "";
        long statusUntilMs;
    }

    static boolean isActive() {
        return edit != null;
    }

    static void begin(Screen screen, HologramSpec spec, int index, boolean brush, Consumer<HologramLayer> apply) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        HologramLayer layer = spec.layers().get(index);
        if (spec.attach() != null || spec.contraption() != null || spec.path() != null || spec.timeline() != null
                || !layer.effects().isEmpty() || !layer.groupId().isEmpty()
                || layer.spin() != 0 || layer.hover() != 0) {
            tell("Use world editing on a stationary, ungrouped Opening.");
            return;
        }
        Edit next = new Edit();
        next.spec = spec;
        next.layer = layer;
        next.index = index;
        next.brush = brush;
        next.level = mc.level;
        next.screen = screen;
        next.apply = apply;
        if (brush) {
            next.plane = HologramSkybox.Plane.of(spec, layer);
            next.mask = HologramSkyMask.decode(layer.props().get(HologramSkyMask.KEY));
            if (next.mask == null)
                next.mask = HologramSkyMask.fromShape(HologramLens.shapeIndex(layer));
        }
        edit = next;
        HologramCamera.end();
        HologramClient.setPreviewAnchored(false);
        mc.setScreen(null);
        // Prevent the button click that launched this tool from leaking into the world.
        mc.options.keyAttack.setDown(false);
        while (mc.options.keyAttack.consumeClick()) {
        }
        mc.options.keyUse.setDown(false);
        while (mc.options.keyUse.consumeClick()) {
        }
    }

    @SubscribeEvent
    public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        Edit current = edit;
        if (current == null || mc.screen != null || mc.player == null)
            return;
        event.setCanceled(true);
        event.setSwingHand(false);
        boolean shift = Screen.hasShiftDown() || mc.player.isShiftKeyDown();
        if (event.isAttack() && shift) {
            finish(current.brush ? masked(current) : null);
            return;
        }
        if (current.brush) {
            if (event.isAttack())
                brushStroke(current, mc, 1);
            else if (event.isUseItem())
                brushStroke(current, mc, -1);
            return;
        }
        // Pick corners mode
        if (event.isAttack()) {
            mc.options.keyAttack.setDown(false);
            BlockHitResult hit = pickBlock(mc, 1.0F);
            current.hoverHit = hit;
            if (hit == null) {
                setStatus(current, "Aim at a block (up to 128 blocks)");
                return;
            }
            if (current.first == null) {
                current.first = hit;
                setStatus(current, "Corner 1 set (" + hit.getDirection().getName() + " face) — click opposite corner");
            } else {
                HologramLayer fitted = HologramSkybox.fitOpening(current.spec, current.layer, current.first, hit);
                if (fitted == null)
                    setStatus(current, "Selection exceeds the 1024-block size or offset limit.");
                else
                    finish(fitted);
            }
        } else if (event.isUseItem()) {
            mc.options.keyUse.setDown(false);
            if (current.first != null) {
                current.first = null;
                setStatus(current, "Corner 1 cleared");
            }
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Edit current = edit;
        Minecraft mc = Minecraft.getInstance();
        if (current == null || !current.brush || mc.screen != null)
            return;
        double delta = event.getScrollDeltaY();
        if (delta == 0.0)
            return;
        event.setCanceled(true);
        adjustBrush(current, delta > 0 ? 1 : -1);
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Edit current = edit;
        if (current == null || event.getAction() != GLFW.GLFW_PRESS)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null)
            return;
        int key = event.getKey();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            finish(null);
        } else if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && current.brush) {
            finish(masked(current));
        } else if (current.brush && key == GLFW.GLFW_KEY_C) {
            current.mask.clear();
            pushPreview(current);
            setStatus(current, "Mask cleared — left-click to paint");
        } else if (current.brush && key == GLFW.GLFW_KEY_F) {
            current.mask.set(0, SIZE * SIZE);
            pushPreview(current);
            setStatus(current, "Mask filled");
        } else if (current.brush && key == GLFW.GLFW_KEY_LEFT_BRACKET) {
            adjustBrush(current, -1);
        } else if (current.brush && key == GLFW.GLFW_KEY_RIGHT_BRACKET) {
            adjustBrush(current, 1);
        }
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Edit current = edit;
        if (current == null)
            return;
        if (event.getNewScreen() instanceof PauseScreen) {
            edit = null;
            HologramClient.setPreview(current.spec);
            event.setNewScreen(current.screen);
        } else if (event.getNewScreen() instanceof DeathScreen) {
            edit = null;
            HologramClient.setPreview(current.spec);
        }
    }

    @SubscribeEvent
    public static void blockAttack(PlayerInteractEvent.LeftClickBlock event) {
        if (edit != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void blockUse(PlayerInteractEvent.RightClickBlock event) {
        if (edit != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void entityInteract(PlayerInteractEvent.EntityInteract event) {
        if (edit != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void entityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (edit != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Edit current = edit;
        if (current == null)
            return;
        if (mc.level != current.level || mc.player == null) {
            edit = null;
            return;
        }
        if (mc.gameMode != null && mc.gameMode.isDestroying())
            mc.gameMode.stopDestroyBlock();
        if (mc.screen != null) {
            finish(null);
            return;
        }
        if (!current.brush) {
            current.hoverHit = pickBlock(mc, 1.0F);
            return;
        }
        if (mc.options.keyAttack.isDown() && !mc.player.isShiftKeyDown())
            brushStroke(current, mc, 1);
        else if (mc.options.keyUse.isDown())
            brushStroke(current, mc, -1);
        else
            current.lastWorldHit = null;
    }

    // ---------------------------------------------------------------- brushing

    private static void adjustBrush(Edit current, int dir) {
        float r = current.brushRadius;
        float step = r < 2.0F ? 0.25F : r < 6.0F ? 0.5F : 1.0F;
        if (dir < 0 && r <= 2.0F) step = 0.25F;
        else if (dir < 0 && r <= 6.0F) step = 0.5F;
        current.brushRadius = Mth.clamp(Math.round((r + dir * step) * 4.0F) / 4.0F, MIN_BRUSH, MAX_BRUSH);
        setStatus(current, String.format(Locale.ROOT, "Brush radius: %.2g blocks", current.brushRadius));
    }

    @Nullable
    private static Vector3f rayPlaneHit(HologramSkybox.Plane p, Minecraft mc, float partialTick) {
        if (mc.player == null)
            return null;
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 look = mc.player.getViewVector(partialTick);
        float denom = (float) (look.x * p.normal().x + look.y * p.normal().y + look.z * p.normal().z);
        if (Math.abs(denom) < 1.0E-4F)
            return null;
        float t = ((p.center().x - (float) eye.x) * p.normal().x
                + (p.center().y - (float) eye.y) * p.normal().y
                + (p.center().z - (float) eye.z) * p.normal().z) / denom;
        if (!Float.isFinite(t) || t <= 0.1F || t > (float) REACH)
            return null;
        return new Vector3f(
                (float) (eye.x + look.x * t),
                (float) (eye.y + look.y * t),
                (float) (eye.z + look.z * t));
    }

    private static void brushStroke(Edit current, Minecraft mc, int action) {
        Vector3f hit = rayPlaneHit(current.plane, mc, 1.0F);
        if (hit == null) {
            current.lastWorldHit = null;
            return;
        }
        Vector3f rel = new Vector3f(hit).sub(current.plane.center());
        float wx = rel.dot(current.plane.right());
        float wy = rel.dot(current.plane.up());
        float brushR = current.brushRadius;

        // Auto-expand the opening when painting outside its current borders.
        if (action > 0) {
            HologramSkybox.Expanded expanded = HologramSkybox.expandOpening(
                    current.spec, current.layer, current.mask, wx, wy, brushR);
            if (expanded != null) {
                current.layer = expanded.layer();
                current.mask = expanded.mask();
                current.plane = HologramSkybox.Plane.of(current.spec, current.layer);
                rel = new Vector3f(hit).sub(current.plane.center());
                wx = rel.dot(current.plane.right());
                wy = rel.dot(current.plane.up());
                setStatus(current, String.format(Locale.ROOT, "Expanded opening to %.1f × %.1f",
                        current.plane.halfW() * 2.0F, current.plane.halfH() * 2.0F));
            }
        }

        Vector3f startWorld = (current.lastWorldHit != null && current.lastAction == action) ? current.lastWorldHit : hit;
        Vector3f startRel = new Vector3f(startWorld).sub(current.plane.center());
        float sx = startRel.dot(current.plane.right());
        float sy = startRel.dot(current.plane.up());

        float dist = (float) Math.hypot(wx - sx, wy - sy);
        int steps = Math.max(1, (int) Math.ceil(dist / Math.max(0.2F, brushR * 0.35F)));
        boolean changed = false;
        for (int s = 0; s <= steps; s++) {
            float f = s / (float) steps;
            float px = Mth.lerp(f, sx, wx);
            float py = Mth.lerp(f, sy, wy);
            changed |= stampCircle(current.plane, current.mask, px, py, brushR, action > 0);
        }
        current.lastWorldHit = new Vector3f(hit);
        current.lastAction = action;
        if (changed)
            pushPreview(current);
    }

    private static boolean stampCircle(HologramSkybox.Plane p, BitSet mask, float px, float py, float r, boolean value) {
        float w = p.halfW() * 2.0F;
        float h = p.halfH() * 2.0F;
        if (w <= 1.0E-4F || h <= 1.0E-4F)
            return false;
        int minCol = Math.max(0, (int) Math.floor(((px - r) / w + 0.5F) * SIZE));
        int maxCol = Math.min(SIZE - 1, (int) Math.floor(((px + r) / w + 0.5F) * SIZE));
        int minRow = Math.max(0, (int) Math.floor((0.5F - (py + r) / h) * SIZE));
        int maxRow = Math.min(SIZE - 1, (int) Math.floor((0.5F - (py - r) / h) * SIZE));
        boolean changed = false;
        float r2 = r * r;
        for (int row = minRow; row <= maxRow; row++) {
            float cy = (0.5F - (row + 0.5F) / SIZE) * h;
            float dy = cy - py;
            for (int col = minCol; col <= maxCol; col++) {
                float cx = ((col + 0.5F) / SIZE - 0.5F) * w;
                float dx = cx - px;
                if (dx * dx + dy * dy <= r2) {
                    int idx = row * SIZE + col;
                    if (mask.get(idx) != value) {
                        mask.set(idx, value);
                        changed = true;
                    }
                }
            }
        }
        // Guarantee at least the center texel changes if the brush is smaller than one texel on a huge opening.
        if (!changed) {
            int col = (int) Math.floor((px / w + 0.5F) * SIZE);
            int row = (int) Math.floor((0.5F - py / h) * SIZE);
            if (col >= 0 && col < SIZE && row >= 0 && row < SIZE) {
                int idx = row * SIZE + col;
                if (mask.get(idx) != value) {
                    mask.set(idx, value);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static void pushPreview(Edit current) {
        var layers = new ArrayList<>(current.spec.layers());
        layers.set(current.index, masked(current));
        HologramClient.setPreview(current.spec.withLayers(layers));
    }

    private static HologramLayer masked(Edit current) {
        var props = new HashMap<>(current.layer.props());
        props.put(HologramSkyMask.KEY, HologramSkyMask.encode(current.mask));
        return current.layer.withProps(props);
    }

    private static void finish(@Nullable HologramLayer layer) {
        Edit current = edit;
        if (current == null)
            return;
        edit = null;
        HologramClient.setPreview(current.spec);
        if (layer != null)
            current.apply.accept(layer);
        Minecraft mc = Minecraft.getInstance();
        mc.options.keyAttack.setDown(false);
        while (mc.options.keyAttack.consumeClick()) {
        }
        mc.options.keyUse.setDown(false);
        while (mc.options.keyUse.consumeClick()) {
        }
        mc.setScreen(current.screen);
    }

    @Nullable
    private static BlockHitResult pickBlock(Minecraft mc, float partialTick) {
        if (mc.level == null || mc.player == null)
            return null;
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 look = mc.player.getViewVector(partialTick);
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, eye.add(look.scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    // ---------------------------------------------------------------- 3D overlays

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        Edit current = edit;
        if (current == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;
        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null)
            return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffer.getBuffer(RenderType.lines());

        if (current.brush) {
            renderBrushOverlay(current, mc, partial, pose, lines, cam);
        } else {
            renderCornerOverlay(current, mc, partial, pose, lines, cam);
        }
        buffer.endBatch(RenderType.lines());
    }

    private static void renderCornerOverlay(Edit current, Minecraft mc, float partial,
                                            PoseStack pose, VertexConsumer lines, Vec3 cam) {
        BlockHitResult hover = pickBlock(mc, partial);
        current.hoverHit = hover;
        if (current.first == null) {
            if (hover != null) {
                BlockPos pos = hover.getBlockPos();
                AABB box = new AABB(pos).move(-cam.x, -cam.y, -cam.z).inflate(0.005);
                LevelRenderer.renderLineBox(pose, lines, box, CYAN_R, CYAN_G, CYAN_B, 0.95F);
                drawFaceQuad(pose, lines, pos, hover.getDirection(), cam, 1.0F, 1.0F, 1.0F, 0.95F);
            }
            return;
        }
        BlockPos c1 = current.first.getBlockPos();
        AABB c1Box = new AABB(c1).move(-cam.x, -cam.y, -cam.z).inflate(0.012);
        LevelRenderer.renderLineBox(pose, lines, c1Box, 1.0F, 1.0F, 1.0F, 0.9F);

        Direction face = current.first.getDirection();
        Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
        Vec3 p1 = Vec3.atCenterOf(c1);
        Vec3 rawP2 = hover != null ? Vec3.atCenterOf(hover.getBlockPos()) : p1;
        Vec3 p2 = rawP2.subtract(normal.scale(rawP2.subtract(p1).dot(normal)));
        Vec3 delta = p2.subtract(p1);
        float yaw = switch (face) {
            case EAST -> 90;
            case WEST -> -90;
            case NORTH -> 180;
            default -> 0;
        };
        float pitch = face == Direction.UP ? -90 : face == Direction.DOWN ? 90 : 0;
        Matrix4f rot = new Matrix4f().rotationYXZ((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), 0);
        Vector3f right = rot.transformDirection(new Vector3f(1, 0, 0)).normalize();
        Vector3f up = rot.transformDirection(new Vector3f(0, 1, 0)).normalize();
        Vector3f span = new Matrix4f(rot).invert().transformDirection(new Vector3f((float) delta.x, (float) delta.y, (float) delta.z));
        float halfW = (Math.abs(span.x) + 1.0F) * 0.5F;
        float halfH = (Math.abs(span.y) + 1.0F) * 0.5F;
        Vec3 mid = p1.add(p2).scale(0.5).add(normal.scale(0.54));
        Vector3f center = new Vector3f((float) mid.x, (float) mid.y, (float) mid.z);
        drawPlaneRect(pose, lines, center, right, up, halfW, halfH, cam, CYAN_R, CYAN_G, CYAN_B, 0.95F);
    }

    private static void renderBrushOverlay(Edit current, Minecraft mc, float partial,
                                           PoseStack pose, VertexConsumer lines, Vec3 cam) {
        HologramSkybox.Plane p = current.plane;
        // Subtle cyan outline of current Opening bounds.
        drawPlaneRect(pose, lines, p.center(), p.right(), p.up(), p.halfW(), p.halfH(), cam,
                CYAN_R, CYAN_G, CYAN_B, 0.65F);

        Vector3f hit = rayPlaneHit(p, mc, partial);
        if (hit == null)
            return;
        Vector3f rel = new Vector3f(hit).sub(p.center());
        float wx = rel.dot(p.right());
        float wy = rel.dot(p.up());
        boolean outside = Math.abs(wx) + current.brushRadius > p.halfW()
                || Math.abs(wy) + current.brushRadius > p.halfH();
        boolean erasing = mc.options.keyUse.isDown();
        float r = erasing ? 1.0F : outside ? 1.0F : CYAN_R;
        float g = erasing ? 0.42F : outside ? 0.82F : CYAN_G;
        float b = erasing ? 0.48F : outside ? 0.30F : CYAN_B;
        drawPlaneCircle(pose, lines, hit, p.right(), p.up(), current.brushRadius, cam, r, g, b, 0.95F);
    }

    private static void drawFaceQuad(PoseStack pose, VertexConsumer lines, BlockPos pos, Direction face, Vec3 cam,
                                     float r, float g, float b, float a) {
        Vec3 n = Vec3.atLowerCornerOf(face.getNormal());
        Vec3 c = Vec3.atCenterOf(pos).add(n.scale(0.52));
        float yaw = switch (face) {
            case EAST -> 90;
            case WEST -> -90;
            case NORTH -> 180;
            default -> 0;
        };
        float pitch = face == Direction.UP ? -90 : face == Direction.DOWN ? 90 : 0;
        Matrix4f rot = new Matrix4f().rotationYXZ((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), 0);
        Vector3f right = rot.transformDirection(new Vector3f(1, 0, 0)).normalize();
        Vector3f up = rot.transformDirection(new Vector3f(0, 1, 0)).normalize();
        drawPlaneRect(pose, lines, new Vector3f((float) c.x, (float) c.y, (float) c.z), right, up, 0.5F, 0.5F, cam, r, g, b, a);
    }

    private static void drawPlaneRect(PoseStack pose, VertexConsumer lines, Vector3f center,
                                      Vector3f right, Vector3f up, float halfW, float halfH, Vec3 cam,
                                      float r, float g, float b, float a) {
        Vector3f c0 = corner(center, right, up, -halfW, -halfH, cam);
        Vector3f c1 = corner(center, right, up, halfW, -halfH, cam);
        Vector3f c2 = corner(center, right, up, halfW, halfH, cam);
        Vector3f c3 = corner(center, right, up, -halfW, halfH, cam);
        PoseStack.Pose last = pose.last();
        line(last, lines, c0, c1, r, g, b, a);
        line(last, lines, c1, c2, r, g, b, a);
        line(last, lines, c2, c3, r, g, b, a);
        line(last, lines, c3, c0, r, g, b, a);
    }

    private static void drawPlaneCircle(PoseStack pose, VertexConsumer lines, Vector3f center,
                                        Vector3f right, Vector3f up, float radius, Vec3 cam,
                                        float r, float g, float b, float a) {
        PoseStack.Pose last = pose.last();
        int segs = 28;
        Vector3f prev = null;
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0 * i) / segs;
            float rx = (float) Math.cos(ang) * radius;
            float ry = (float) Math.sin(ang) * radius;
            Vector3f cur = corner(center, right, up, rx, ry, cam);
            if (prev != null)
                line(last, lines, prev, cur, r, g, b, a);
            prev = cur;
        }
    }

    private static Vector3f corner(Vector3f center, Vector3f right, Vector3f up, float rx, float ry, Vec3 cam) {
        return new Vector3f(
                center.x + right.x * rx + up.x * ry - (float) cam.x,
                center.y + right.y * rx + up.y * ry - (float) cam.y,
                center.z + right.z * rx + up.z * ry - (float) cam.z);
    }

    private static void line(PoseStack.Pose last, VertexConsumer lines, Vector3f p0, Vector3f p1,
                             float r, float g, float b, float a) {
        float dx = p1.x - p0.x, dy = p1.y - p0.y, dz = p1.z - p0.z;
        float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-5F)
            return;
        dx /= len;
        dy /= len;
        dz /= len;
        lines.addVertex(last, p0.x, p0.y, p0.z).setColor(r, g, b, a).setNormal(last, dx, dy, dz);
        lines.addVertex(last, p1.x, p1.y, p1.z).setColor(r, g, b, a).setNormal(last, dx, dy, dz);
    }

    // ---------------------------------------------------------------- HUD banner

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Edit current = edit;
        if (current == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null)
            return;
        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;

        String title;
        String detail;
        String hints;
        if (current.brush) {
            title = String.format(Locale.ROOT, "Skybox · World brush  (radius %.2gb · opening %.1f × %.1f)",
                    current.brushRadius, current.plane.halfW() * 2.0F, current.plane.halfH() * 2.0F);
            hints = "LMB Paint (auto-expands) · RMB Erase · Scroll Size · C Clear · F Fill · Shift+LMB / Enter Apply · Esc Cancel";
        } else {
            title = "Skybox · Pick corners";
            if (current.first == null) {
                title += "  (Step 1 of 2 — click first corner on wall or ceiling)";
            } else {
                Direction face = current.first.getDirection();
                Vec3 n = Vec3.atLowerCornerOf(face.getNormal());
                Vec3 p1 = Vec3.atCenterOf(current.first.getBlockPos());
                Vec3 rawP2 = current.hoverHit != null ? Vec3.atCenterOf(current.hoverHit.getBlockPos()) : p1;
                Vec3 p2 = rawP2.subtract(n.scale(rawP2.subtract(p1).dot(n)));
                Vec3 d = p2.subtract(p1);
                int w, h;
                if (face == Direction.UP || face == Direction.DOWN) {
                    w = (int) Math.round(Math.abs(d.x)) + 1;
                    h = (int) Math.round(Math.abs(d.z)) + 1;
                } else if (face == Direction.EAST || face == Direction.WEST) {
                    w = (int) Math.round(Math.abs(d.z)) + 1;
                    h = (int) Math.round(Math.abs(d.y)) + 1;
                } else {
                    w = (int) Math.round(Math.abs(d.x)) + 1;
                    h = (int) Math.round(Math.abs(d.y)) + 1;
                }
                title += "  (Step 2 of 2 — " + w + " × " + h + " blocks · facing " + face.getName() + ")";
            }
            hints = "LMB Pick corner · RMB Undo corner · Esc Cancel";
        }
        detail = System.currentTimeMillis() < current.statusUntilMs ? current.status : null;

        int boxW = Math.max(font.width(title), font.width(hints));
        if (detail != null)
            boxW = Math.max(boxW, font.width(detail));
        boxW += 16;
        int boxH = detail != null ? 38 : 26;
        int x = (g.guiWidth() - boxW) / 2;
        int y = 10;
        g.fill(x, y, x + boxW, y + boxH, BG);
        g.renderOutline(x, y, boxW, boxH, 0x663EE6FF);
        g.drawCenteredString(font, title, g.guiWidth() / 2, y + 4, CYAN);
        g.drawCenteredString(font, hints, g.guiWidth() / 2, y + 15, MUTED);
        if (detail != null)
            g.drawCenteredString(font, detail, g.guiWidth() / 2, y + 26, TEXT);
    }

    private static void setStatus(Edit current, String message) {
        current.status = message;
        current.statusUntilMs = System.currentTimeMillis() + 2600L;
    }

    private static void tell(String message) {
        var player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.literal(message), true);
    }

    private HologramSkyWand() {
    }
}
