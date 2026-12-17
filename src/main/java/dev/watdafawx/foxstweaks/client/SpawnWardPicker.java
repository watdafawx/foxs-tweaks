package dev.watdafawx.foxstweaks.client;

import java.util.OptionalDouble;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * In-world corner picker for {@link SpawnWardScreen}.
 *
 * <p>Clicking "Pick" next to Corner A or B closes the screen and lets the player aim at any block in the world
 * (up to 128 blocks away). The targeted block is highlighted, the live ward box follows it every tick via
 * {@link SpawnWardOutline#setLive}, right-click commits the clamped X/Z and reopens the screen with every other
 * edit preserved, and Esc cancels and reopens unchanged. Any disconnect, death, dimension change or other screen
 * opening ends picking cleanly with no stuck input hooks.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class SpawnWardPicker {
    private static final double MAX_REACH = 128.0;
    private static final int BANNER_BG = 0xDE131722;
    private static final int BANNER_BORDER = 0xCC6EC6FF;
    private static final int BANNER_TITLE = 0xFFF2F6FC;
    private static final int BANNER_DETAIL = 0xFFC5D8EE;
    private static final int BANNER_WARN = 0xFFFFB070;

    private static final class Session {
        final SpawnWardScreen.Draft draft;
        final int corner; // 0 = Corner A, 1 = Corner B
        final ClientLevel level;
        @Nullable BlockPos hovered;
        @Nullable BlockPos testTarget;
        @Nullable Component status;
        long statusUntilMs;

        Session(SpawnWardScreen.Draft draft, int corner, ClientLevel level) {
            this.draft = draft;
            this.corner = corner;
            this.level = level;
        }
    }

    @Nullable
    private static Session active;

    private SpawnWardPicker() {
    }

    public static boolean isActive() {
        return active != null;
    }

    static void begin(SpawnWardScreen.Draft draft, int corner) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        Session s = new Session(draft, corner, mc.level);
        s.hovered = raycastBlock(mc, draft.start.maxRange(), 1.0F);
        active = s;
        pushLive(s);
        mc.setScreen(null);
        // Consume held/queued clicks so the GUI click that started picking never leaks into the world.
        mc.options.keyUse.setDown(false);
        while (mc.options.keyUse.consumeClick()) {
        }
        mc.options.keyAttack.setDown(false);
        while (mc.options.keyAttack.consumeClick()) {
        }
    }

    /** For the dev check: pins a deterministic target block while picking is active. */
    public static void setTestTarget(@Nullable BlockPos target) {
        Session s = active;
        if (s == null)
            return;
        s.testTarget = target;
        s.hovered = target;
        pushLive(s);
    }

    /** Commits the current target block into the draft and reopens the screen (same path as right-click). */
    public static boolean confirmTarget() {
        Session s = active;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || mc.player == null)
            return false;
        BlockPos hit = resolveTarget(mc, s, 1.0F);
        if (hit == null) {
            s.status = Component.translatable("screen.foxstweaks.spawn_ward.pick_no_block");
            s.statusUntilMs = System.currentTimeMillis() + 2000L;
            return false;
        }
        int cx = s.draft.clampXZ(hit.getX(), s.draft.start.pos().getX());
        int cz = s.draft.clampXZ(hit.getZ(), s.draft.start.pos().getZ());
        s.draft.chunks = null;
        if (s.corner == 0) {
            s.draft.ax = String.valueOf(cx);
            s.draft.az = String.valueOf(cz);
        } else {
            s.draft.bx = String.valueOf(cx);
            s.draft.bz = String.valueOf(cz);
        }
        active = null;
        mc.setScreen(new SpawnWardScreen(s.draft));
        return true;
    }

    /** Cancels picking and reopens the screen unchanged (same path as Esc). */
    public static void cancelAndReopen() {
        Session s = active;
        if (s == null)
            return;
        active = null;
        Minecraft.getInstance().setScreen(new SpawnWardScreen(s.draft));
    }

    private static void cancelSilently() {
        Session s = active;
        if (s == null)
            return;
        active = null;
        SpawnWardOutline.clearLive(s.draft.start.pos());
    }

    @Nullable
    private static BlockPos resolveTarget(Minecraft mc, Session s, float partialTick) {
        if (s.testTarget != null)
            return s.testTarget;
        return raycastBlock(mc, s.draft.start.maxRange(), partialTick);
    }

    @Nullable
    private static BlockPos raycastBlock(Minecraft mc, int maxRange, float partialTick) {
        if (mc.level == null || mc.player == null)
            return null;
        double reach = Math.min(MAX_REACH, Math.max(16.0, maxRange));
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 look = mc.player.getViewVector(partialTick);
        Vec3 end = eye.add(look.scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
    }

    private static int[] previewBox(Session s) {
        int[] b = s.draft.boxWithCorner(s.corner, s.hovered);
        return b;
    }

    private static void pushLive(Session s) {
        int[] b = previewBox(s);
        SpawnWardOutline.setLive(new SpawnWardBoxesPayload.Box(
                s.draft.start.pos(), s.draft.mega, s.draft.dread,
                b[0], b[1], b[2], b[3], b[4], b[5], s.draft.start.rain()));
    }

    // ---- Events ----------------------------------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Session s = active;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || mc.screen != null || mc.player == null)
            return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isUseItem()) {
            mc.options.keyUse.setDown(false);
            confirmTarget();
        } else if (event.isAttack()) {
            mc.options.keyAttack.setDown(false);
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (active != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (active != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (active != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (active != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (active != null && event.getLevel().isClientSide())
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Session s = active;
        if (s == null)
            return;
        if (event.getNewScreen() instanceof PauseScreen) {
            active = null;
            event.setNewScreen(new SpawnWardScreen(s.draft));
        } else if (event.getNewScreen() != null) {
            cancelSilently();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        cancelSilently();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Session s = active;
        if (s == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != s.level || mc.player == null || !mc.player.isAlive() || mc.screen != null) {
            cancelSilently();
            return;
        }
        if (mc.gameMode != null && mc.gameMode.isDestroying())
            mc.gameMode.stopDestroyBlock();
        s.hovered = resolveTarget(mc, s, 1.0F);
        pushLive(s);
    }

    // ---- World target highlight ------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;
        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;
        Session s = active;
        if (s == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null)
            return;
        BlockPos target = resolveTarget(mc, s, event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if (target == null)
            return;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack.Pose pose = event.getPoseStack().last();
        var buffers = mc.renderBuffers().bufferSource();

        double x0 = target.getX() - 0.01;
        double y0 = target.getY() - 0.01;
        double z0 = target.getZ() - 0.01;
        double x1 = target.getX() + 1.01;
        double y1 = target.getY() + 1.01;
        double z1 = target.getZ() + 1.01;
        int rgb = s.corner == 0 ? 0x3EE6FF : 0xFFD84D;

        VertexConsumer through = buffers.getBuffer(Types.THROUGH);
        cuboid(through, pose, cam, x0, y0, z0, x1, y1, z1, rgb, 0.55F);
        // Short vertical guide line so the target block is easy to spot across terrain.
        line(through, pose, cam, target.getX() + 0.5, y1, target.getZ() + 0.5,
                target.getX() + 0.5, y1 + 3.0, target.getZ() + 0.5, rgb, 0.70F);
        buffers.endBatch(Types.THROUGH);

        VertexConsumer front = buffers.getBuffer(Types.FRONT);
        cuboid(front, pose, cam, x0, y0, z0, x1, y1, z1, rgb, 1.0F);
        line(front, pose, cam, target.getX() + 0.5, y1, target.getZ() + 0.5,
                target.getX() + 0.5, y1 + 3.0, target.getZ() + 0.5, rgb, 0.95F);
        buffers.endBatch(Types.FRONT);
    }

    private static void cuboid(VertexConsumer c, PoseStack.Pose pose, Vec3 cam,
                               double x0, double y0, double z0, double x1, double y1, double z1, int rgb, float alpha) {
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

    private static void line(VertexConsumer c, PoseStack.Pose pose, Vec3 cam,
                             double x0, double y0, double z0, double x1, double y1, double z1, int rgb, float alpha) {
        float ax = (float) (x0 - cam.x);
        float ay = (float) (y0 - cam.y);
        float az = (float) (z0 - cam.z);
        float bx = (float) (x1 - cam.x);
        float by = (float) (y1 - cam.y);
        float bz = (float) (z1 - cam.z);
        float nx = bx - ax, ny = by - ay, nz = bz - az;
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

    private static final class Types extends RenderType {
        static final RenderType THROUGH = RenderType.create("foxstweaks_ward_pick_through", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 512, false, false, RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(2.5)))
                        .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));

        static final RenderType FRONT = RenderType.create("foxstweaks_ward_pick_front", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 512, false, false, RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(3.5)))
                        .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));

        private Types() {
            super("foxstweaks_ward_pick_types", DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 512, false, false,
                    () -> {
                    }, () -> {
                    });
        }
    }

    // ---- HUD hint banner -------------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Session s = active;
        if (s == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.options.hideGui)
            return;
        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;

        Component cornerName = Component.translatable(s.corner == 0
                ? "screen.foxstweaks.spawn_ward.corner_a"
                : "screen.foxstweaks.spawn_ward.corner_b");
        Component headline = Component.translatable("screen.foxstweaks.spawn_ward.pick_hud", cornerName);

        Component detail;
        int detailColor = BANNER_DETAIL;
        if (s.status != null && System.currentTimeMillis() < s.statusUntilMs) {
            detail = s.status;
            detailColor = BANNER_WARN;
        } else if (s.hovered != null) {
            int cx = s.draft.clampXZ(s.hovered.getX(), s.draft.start.pos().getX());
            int cz = s.draft.clampXZ(s.hovered.getZ(), s.draft.start.pos().getZ());
            boolean clamped = cx != s.hovered.getX() || cz != s.hovered.getZ();
            int[] b = previewBox(s);
            detail = Component.translatable(clamped
                            ? "screen.foxstweaks.spawn_ward.pick_target_clamped"
                            : "screen.foxstweaks.spawn_ward.pick_target",
                    cx, cz, b[1] - b[0] + 1, b[3] - b[2] + 1, b[5] - b[4] + 1);
            if (clamped)
                detailColor = BANNER_WARN;
        } else {
            detail = Component.translatable("screen.foxstweaks.spawn_ward.pick_aim");
        }

        int w = Math.max(font.width(headline), font.width(detail)) + 18;
        int h = 28;
        int x = (gg.guiWidth() - w) / 2;
        int y = 12;
        gg.fill(x, y, x + w, y + h, BANNER_BG);
        gg.renderOutline(x, y, w, h, BANNER_BORDER);
        gg.drawString(font, headline, x + (w - font.width(headline)) / 2, y + 5, BANNER_TITLE, false);
        gg.drawString(font, detail, x + (w - font.width(detail)) / 2, y + 16, detailColor, false);
    }
}
