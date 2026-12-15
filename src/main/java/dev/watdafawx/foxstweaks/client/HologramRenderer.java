package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import com.mojang.math.Axis;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.hologram.HologramAnim;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramPath;
import dev.watdafawx.foxstweaks.hologram.HologramRange;
import dev.watdafawx.foxstweaks.hologram.HologramRepeat;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.HologramStructure;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline.Prop;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline.TargetKind;
import dev.watdafawx.foxstweaks.client.audio.HologramAudioEval;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod.Param;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Renders unified holograms: root transform + walk-in reveal -> optional groups (linked transform,
 * animation & FX) -> first-class layers (independent transform, animation, fullbright & FX).
 */
public final class HologramRenderer {

    /** Keyed effect strengths (first MAX_EFFECTS) and speeds (next MAX_EFFECTS), NaN where not keyed. */
    private static final float[] GROUP_FX = new float[2 * HologramSpec.MAX_EFFECTS];
    private static final float[] LAYER_FX = new float[2 * HologramSpec.MAX_EFFECTS];
    private static final boolean HAS_IMMERSIVE_FURNITURE = net.neoforged.fml.ModList.get().isLoaded("immersive_furniture");
    private static final boolean HAS_WATERMEDIA = net.neoforged.fml.ModList.get().isLoaded("watermedia");

    // Reusable render-thread scratch objects to avoid per-hologram / per-layer allocations.
    private static final Quaternionf TMP_QUAT = new Quaternionf();
    private static final Vector3f TMP_V1 = new Vector3f();
    private static final Vector3f TMP_V2 = new Vector3f();
    private static final Vector3f TMP_BE_POS = new Vector3f();
    private static final Matrix4f TMP_MAT = new Matrix4f();
    private static final float[] TMP_RGB = new float[3];
    private static final int[] TMP_IMAGE_TIME_MS = new int[1];
    private static final BlockPos.MutableBlockPos TMP_POS = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos TMP_OCC_POS = new BlockPos.MutableBlockPos();
    private static final HologramAnim.EvalResult GROUP_EVAL = new HologramAnim.EvalResult();
    private static final HologramAnim.EvalResult LAYER_EVAL = new HologramAnim.EvalResult();

    private static final class OcclusionEntry {
        boolean occluded;
        long checkedFrame;
        double camX, camY, camZ;
    }

    private static final java.util.Map<String, OcclusionEntry> OCCLUSION_CACHE = new java.util.HashMap<>();
    @Nullable
    private static net.minecraft.client.multiplayer.ClientLevel lastOcclusionLevel;
    private static long renderFrameCounter;
    @Nullable
    private static net.minecraft.client.renderer.culling.Frustum activeFrustum;

    private static int lastDrawn;
    private static int drawnBlockEntities;
    private static long lastPassNanos;
    /** Dev check only: when set, layer 0 of this hologram records {keyed base yaw, motion yaw, final yaw, legacy spin + tremor}. */
    public static volatile String devTraceId;
    public static final float[] DEV_TRACE = new float[4];
    private static long lastAnimNanos;
    private static double animSeconds;
    private static final Matrix4f lastView = new Matrix4f();
    private static final Matrix4f lastProjection = new Matrix4f();
    private static Vec3 lastCamera = Vec3.ZERO;

    private static boolean paused;

    /**
     * Benchmark / debug toggle: when true, STRUCTURE layers bypass the compiled VBO cache and emit
     * every block via naive {@code renderSingleBlock}. Toggleable via {@code -Dfoxstweaks.hologram.uncachedStructure=true}
     * or directly from dev checks.
     */
    public static volatile boolean forceUncachedStructure = Boolean.getBoolean("foxstweaks.hologram.uncachedStructure");

    /** Editor-only: freezes every hologram's animation clock so a pose can be lined up. */
    public static void setPaused(boolean value) {
        paused = value;
    }

    public static boolean isPaused() {
        return paused;
    }

    /** Editor-only: restarts the animation clock, so every animation begins at its start again. */
    public static void restartClock() {
        animSeconds = 0.0;
    }

    public static double animSeconds() {
        return animSeconds;
    }

    public static Matrix4f lastView() {
        return lastView;
    }

    public static Matrix4f lastProjection() {
        return lastProjection;
    }

    public static Vec3 lastCamera() {
        return lastCamera;
    }

    public static int lastDrawnCount() {
        return lastDrawn;
    }

    public static int lastDrawnBlockEntityCount() {
        return drawnBlockEntities;
    }

    public static long lastPassNanos() {
        return lastPassNanos;
    }

    private static float lastEntityTicks = -1.0F;

    /** Age (in ticks, with fraction) the last entity layer was drawn at. Dev check only. */
    public static float lastEntityTicks() {
        return lastEntityTicks;
    }

    static float hoverOffset(float hover, float period, double seconds) {
        if (hover <= 0.0F)
            return 0.0F;
        double phase = (seconds % period) / period;
        return (float) (Math.sin(phase * (Math.PI * 2.0)) * hover);
    }

    static float spinAngle(float spin, double seconds) {
        return spin == 0.0F ? 0.0F : (float) ((seconds * spin) % 360.0);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        // A shader pack composites geometry drawn after its translucent pass as washed-out, see-through (the model
        // layers lose their depth against the sky), so with shaders on we draw with the solid entities instead.
        boolean shaders = dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
        // Without shaders the traversal runs before the world's translucent pass (AFTER_BLOCK_ENTITIES), so glass and water
        // blend over opaque/cutout hologram geometry; what is alpha-blended is held back and drawn at
        // AFTER_TRANSLUCENT_BLOCKS ({@link HologramSplit}). With shaders (or the dev switch) everything is drawn in one go,
        // as before: Iris composites its own translucent pass after AFTER_BLOCK_ENTITIES anyway.
        boolean split = !shaders && !forceLateStage;
        RenderLevelStageEvent.Stage stage = shaders || split
                ? RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES : RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        RenderLevelStageEvent.Stage now = event.getStage();
        if (split && now == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            long lateStarted = System.nanoTime();
            HologramSplit.flushLate(lastProjection);
            lastPassNanos += System.nanoTime() - lateStarted;
            return;
        }
        if (now != stage)
            return;
        // Iris posts this stage from inside its shadow-map pass as well, with a blank pose; drawing there made holograms
        // (and their outline/path/placeholder lines) cast shadows and overwrote lastView/lastProjection with identity.
        if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active())
            return;

        long started = System.nanoTime();
        // Screen-effect layers only record themselves while the world pass runs, never from GUI previews.
        HologramScreenFx.beginCollect();
        HologramLightFx.beginCollect();
        try {
            renderPass(event, split);
        } finally {
            HologramScreenFx.endCollect();
            HologramLightFx.endCollect();
            if (split)
                HologramSplit.end();
            lastPassNanos = System.nanoTime() - started;
        }
    }

    /** Dev switch: draw everything at AFTER_TRANSLUCENT_BLOCKS like before the glass fix (baseline for the glass check). */
    public static volatile boolean forceLateStage = Boolean.getBoolean("foxstweaks.hologram.lateStage");

    private static void renderPass(RenderLevelStageEvent event, boolean split) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null)
            return;

        Vec3 camera = event.getCamera().getPosition();
        lastCamera = camera;
        lastView.set(event.getModelViewMatrix());
        lastProjection.set(event.getProjectionMatrix());

        List<HologramSpec> specs = HologramClient.specs();
        HologramClient.SpecMeta[] metas = HologramClient.visibleMeta();
        HologramSpec hovered = HologramClient.hovered();
        HologramSpec preview = HologramClient.previewSpec();
        if (specs.isEmpty() && hovered == null && preview == null)
            return;

        HologramTriggers.beginFrame();
        HologramBlockEntities.beginRenderFrame();
        renderFrameCounter++;
        if (mc.level != lastOcclusionLevel) {
            OCCLUSION_CACHE.clear();
            lastOcclusionLevel = mc.level;
        } else if (OCCLUSION_CACHE.size() > 512) {
            OCCLUSION_CACHE.clear();
        }

        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        // Layers draw into `draw`; the outline/path overlays are plain lines and stay on the shared source.
        MultiBufferSource draw = split ? HologramSplit.begin(buffer) : buffer;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);

        long now = System.nanoTime();
        if (lastAnimNanos != 0L && !mc.isPaused() && !paused) {
            double dt = Math.min(0.1, (now - lastAnimNanos) * 1.0E-9);
            if (dt > 0.0)
                animSeconds += dt;
        }
        lastAnimNanos = now;
        double seconds = animSeconds;

        int globalCap = Config.hologramRenderCap();
        float growth = Config.hologramsRenderDistanceScale();
        var frustum = event.getFrustum();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson() && !HologramCamera.isActive();
        java.util.UUID playerUuid = mc.player != null ? mc.player.getUUID() : null;
        int drawn = 0;
        drawnBlockEntities = 0;
        activeFrustum = frustum;
        try {
            for (int i = 0; i < metas.length; i++) {
                HologramClient.SpecMeta meta = metas[i];
                HologramSpec spec = meta.spec;
                if (!spec.enabled() || spec.layers().isEmpty())
                    continue;
                if (firstPerson && playerUuid != null && spec.attach() != null && spec.attach().hideFirstPerson()
                        && spec.attach().playerUuid().equals(playerUuid))
                    continue;

                float size = meta.sizeFactor;
                double cap = HologramRange.allowed(spec.renderDistance(), size, globalCap, growth);
                AABB cullBox;
                AABB frustumBox;
                boolean hasPath = meta.hasPath;
                if (!meta.dynamicBox) {
                    cullBox = meta.staticCullBox();
                    frustumBox = meta.staticFrustumBox();
                } else {
                    cullBox = spec.cullBox(mc.level, partial);
                    if (cullBox == null)
                        continue;
                    if (hasPath)
                        cullBox = spec.path().expand(cullBox);
                    frustumBox = cullBox;
                    if (spec.timeline() != null) {
                        float pad = HologramTimelineEval.cullPad(spec.timeline()) * Math.max(1.0F, spec.scale());
                        float ks = HologramTimelineEval.maxKeyedScale(spec.timeline());
                        if (ks > 1.0F)
                            pad += (float) Math.max(cullBox.getXsize(), Math.max(cullBox.getYsize(), cullBox.getZsize())) * (ks - 1.0F);
                        if (pad > 0.0F)
                            frustumBox = cullBox.inflate(pad);
                    }
                }
                // A skybox can span a long tunnel at 1x scale. Use its full bounds, as for path extents.
                double distSq = hasPath || meta.hasSkybox ? distSqToBox(camera, cullBox) : HologramRange.distSq(camera, cullBox, size);
                if (distSq > cap * cap)
                    continue;

                if (frustum != null && !frustum.isVisible(frustumBox))
                    continue;

                float appear = HologramClient.appearProgress(spec.id());
                if (appear <= 0.01F)
                    continue;

                if (spec != preview && spec != hovered && !hasPath && !meta.hasSkybox
                        && isOccluded(mc.level, camera, spec.id(), cullBox, distSq))
                    continue;

                drawInternal(pose, draw, spec, meta, seconds, camera, partial, appear, mc);
                drawn++;
            }
        } finally {
            activeFrustum = null;
        }
        lastDrawn = drawn;

        // While an editor is open the edited hologram keeps its box. The wand's hover pick follows the player's eye,
        // which the studio camera leaves behind, so relying on it made the box come and go as the camera moved.
        HologramSpec outlined = preview != null && HologramCamera.isActive() && !HologramClient.previewAnchored()
                ? preview : hovered;
        if (outlined != null)
            drawOutline(pose, buffer, outlined, camera, partial,
                    outlined == hovered && mc.player != null && mc.player.isShiftKeyDown());
        if (outlined != preview) {
            hoverLayer = -1;
            hoverGroup = null;
        }

        boolean drewPreview = false;
        if (preview != null && HologramClient.previewAnchored()) {
            drawAnchoredPreview(pose, draw, preview, seconds, camera, mc, partial);
            drewPreview = true;
        } else if (preview != null && preview.path() != null && !preview.path().points().isEmpty()) {
            drawPathOverlay(pose, buffer, preview, camera);
            drewPreview = true;
        }

        // Only flush the shared buffer when we actually wrote into it; unconditional endBatch() forces
        // Iris's FullyBufferedMultiBufferSource to flush the whole world mid-frame even when nothing drew.
        if (drawn > 0 || outlined != null || drewPreview)
            buffer.endBatch();
    }

    private static void drawAnchoredPreview(PoseStack pose, MultiBufferSource buffer, HologramSpec spec,
                                            double seconds, Vec3 camera, Minecraft mc, float partialTick) {
        if (mc.player == null)
            return;

        Vec3 look = mc.player.getViewVector(1.0F);
        Vec3 right = new Vec3(-look.z, 0.0, look.x);
        if (right.lengthSqr() < 1.0E-4)
            right = new Vec3(1.0, 0.0, 0.0);
        right = right.normalize();

        float refScale = spec.scale();
        HologramLayer first = spec.primaryLayer();
        if (first != null && first.kind() != HologramLayer.Kind.PARTICLE)
            refScale *= first.scale();
        double distance = 3.0 + 2.2 * Math.min(refScale, 4.0F);
        double drop = 0.35 + 0.15 * Math.min(refScale, 4.0F);

        Vec3 anchor = mc.player.getEyePosition()
                .add(look.scale(distance))
                .add(right.scale(0.15))
                .add(0.0, -drop, 0.0);

        drawAt(pose, buffer, spec, null, seconds, camera, anchor.x, anchor.y, anchor.z, null, 0xF000F0, 1.0F, partialTick);
    }

    public static void draw(PoseStack pose, MultiBufferSource buffer, HologramSpec spec, double seconds,
                            Vec3 camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null)
            return;
        float appear = HologramClient.appearProgress(spec.id());
        if (appear <= 0.01F)
            return;
        drawInternal(pose, buffer, spec, null, seconds, camera, partialTick, appear, mc);
    }

    private static void drawInternal(PoseStack pose, MultiBufferSource buffer, HologramSpec spec,
                                     @Nullable HologramClient.SpecMeta meta, double seconds, Vec3 camera,
                                     float partialTick, float appear, Minecraft mc) {
        if (spec.contraption() != null) {
            Matrix4f anchorMat = spec.contraption().anchorMatrix(mc.level, partialTick);
            if (anchorMat == null)
                return;
            Vector3f worldPt = anchorMat.transformPosition(spec.offsetX(), spec.offsetY() + 0.5F, spec.offsetZ(), TMP_V1);
            int worldLight = LevelRenderer.getLightColor(mc.level,
                    TMP_POS.set(Mth.floor(worldPt.x), Mth.floor(worldPt.y), Mth.floor(worldPt.z)));
            drawAt(pose, buffer, spec, meta, seconds, camera, worldPt.x - 0.5, worldPt.y - 0.5, worldPt.z - 0.5,
                    anchorMat, worldLight, appear, partialTick);
            return;
        }
        if (spec.attach() != null) {
            net.minecraft.world.entity.player.Player target = mc.level.getPlayerByUUID(spec.attach().playerUuid());
            if (target == null)
                return;
            Matrix4f anchorMat = spec.attach().anchorMatrix(target, partialTick);
            Vector3f worldPt = anchorMat.transformPosition(spec.offsetX(), spec.offsetY() + 0.5F, spec.offsetZ(), TMP_V1);
            int worldLight = LevelRenderer.getLightColor(mc.level,
                    TMP_POS.set(Mth.floor(worldPt.x), Mth.floor(worldPt.y), Mth.floor(worldPt.z)));
            drawAt(pose, buffer, spec, meta, seconds, camera, worldPt.x - 0.5, worldPt.y - 0.5, worldPt.z - 0.5,
                    anchorMat, worldLight, appear, partialTick);
            return;
        }
        double ox = spec.pos().getX() + spec.offsetX();
        double oy = spec.pos().getY() + spec.offsetY();
        double oz = spec.pos().getZ() + spec.offsetZ();
        int worldLight = LevelRenderer.getLightColor(mc.level,
                TMP_POS.set(Mth.floor(ox + 0.5), Mth.floor(oy + 0.5), Mth.floor(oz + 0.5)));
        drawAt(pose, buffer, spec, meta, seconds, camera, ox, oy, oz, null, worldLight, appear, partialTick);
    }

    private static void rotatePose(PoseStack pose, float yaw, float pitch, float roll) {
        if (yaw != 0.0F)
            pose.mulPose(TMP_QUAT.rotationY(yaw * Mth.DEG_TO_RAD));
        if (pitch != 0.0F)
            pose.mulPose(TMP_QUAT.rotationX(pitch * Mth.DEG_TO_RAD));
        if (roll != 0.0F)
            pose.mulPose(TMP_QUAT.rotationZ(roll * Mth.DEG_TO_RAD));
    }

    private static void drawAt(PoseStack pose, MultiBufferSource buffer, HologramSpec spec,
                               @Nullable HologramClient.SpecMeta meta, double seconds, Vec3 camera,
                               double originX, double originY, double originZ, @Nullable Matrix4f attachAnchor,
                               int worldLight, float appear, float partialTick) {
        if (appear <= 0.01F || spec.layers().isEmpty())
            return;

        HologramAudioEval.begin(originX + 0.5, originY + 0.5, originZ + 0.5);
        HologramAnim.RevealPose reveal = HologramAnim.revealPose(spec.appearStyle(), appear, seconds);

        List<HologramLayer> layers = spec.layers();
        List<HologramGroup> groups = spec.groups();

        // Timeline: keyed values replace the static base (offset, rotation, scale); effects still add on top.
        HologramTimeline tl = spec.timeline();
        float rYaw = spec.yaw();
        float rPitch = spec.pitch();
        float rRoll = spec.roll();
        float rScale = spec.scale();
        double rdx = 0.0;
        double rdy = 0.0;
        double rdz = 0.0;
        int rootTint = 0xFFFFFF;
        if (tl != null) {
            HologramTimelineEval.evaluate(tl, groups, layers, HologramTimelinePlayer.time(spec, tl, partialTick));
            if (HologramTimelineEval.animates(tl, TargetKind.ROOT, 0)) {
                if (HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.VISIBLE), 1.0F) < 0.5F)
                    return;
                rdx = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.OFFSET_X), spec.offsetX()) - spec.offsetX();
                rdy = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.OFFSET_Y), spec.offsetY()) - spec.offsetY();
                rdz = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.OFFSET_Z), spec.offsetZ()) - spec.offsetZ();
                rYaw = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.ROT_Y), rYaw);
                rPitch = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.ROT_X), rPitch);
                rRoll = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.ROT_Z), rRoll);
                rScale = HologramTimelineEval.or(HologramTimelineEval.root(tl, Prop.SCALE), rScale);
                float tint = HologramTimelineEval.root(tl, Prop.TINT);
                if (!Float.isNaN(tint))
                    rootTint = (int) tint;
            }
            // Music: audio modulations add on top of the keyed/static values.
            HologramAudioEval.Props ap = HologramAudioEval.props(tl, TargetKind.ROOT, "");
            if (ap != null) {
                if (ap.hidden())
                    return;
                rdx += ap.apply(Param.OFFSET_X, 0.0F);
                rdy += ap.apply(Param.OFFSET_Y, 0.0F);
                rdz += ap.apply(Param.OFFSET_Z, 0.0F);
                rYaw = ap.apply(Param.ROT_Y, rYaw);
                rPitch = ap.apply(Param.ROT_X, rPitch);
                rRoll = ap.apply(Param.ROT_Z, rRoll);
                rScale = Math.max(0.01F, ap.apply(Param.SCALE, rScale));
                rootTint = ap.tint(rootTint);
            }
        }
        HologramPath path = spec.path();
        boolean movingOnPath = false;
        if (path != null && path.active()) {
            HologramPath.Sample ps = path.sample(seconds);
            rdx += ps.x();
            rdy += ps.y();
            rdz += ps.z();
            if (path.faceMovement())
                rYaw += ps.yawDeg();
            movingOnPath = ps.moving();
        }
        buffer = TintedBuffer.tint(buffer, rootTint);

        pose.pushPose();
        if (attachAnchor != null) {
            pose.translate(-camera.x, -camera.y, -camera.z);
            pose.mulPose(attachAnchor);
            pose.translate(spec.offsetX() + rdx + reveal.glitchX(),
                    spec.offsetY() + rdy + reveal.dy(),
                    spec.offsetZ() + rdz);
        } else {
            pose.translate(originX + rdx + 0.5 - camera.x + reveal.glitchX(),
                    originY + rdy - camera.y + reveal.dy(),
                    originZ + rdz + 0.5 - camera.z);
        }
        rotatePose(pose, rYaw + reveal.spinY(), rPitch, rRoll);
        float rsx = rScale * reveal.sx(), rsy = rScale * reveal.sy(), rsz = rScale * reveal.sz();
        if (rsx != 1.0F || rsy != 1.0F || rsz != 1.0F)
            pose.scale(rsx, rsy, rsz);

        // 1. Draw ungrouped (independent) layers directly in root frame
        boolean hasGrouped = false;
        for (int i = 0, ln = layers.size(); i < ln; i++) {
            HologramLayer layer = layers.get(i);
            if (!layer.groupId().isEmpty()) {
                hasGrouped = true;
                continue;
            }
            drawLayer(pose, buffer, spec, meta, null, List.of(), layer, i, worldLight, seconds, partialTick, rootTint, movingOnPath, appear);
        }

        if (hasGrouped) {
            // 2. Draw each group once, pushing its shared transform/animation/FX frame around its member layers
            for (int g = 0, gn = groups.size(); g < gn; g++) {
                HologramGroup group = groups.get(g);
                if (!group.visible())
                    continue;
                boolean gAnim = tl != null && HologramTimelineEval.animates(tl, TargetKind.GROUP, g);
                float gOffXBase0 = group.offsetX();
                float gOffYBase0 = group.offsetY();
                float gOffZBase0 = group.offsetZ();
                float gYaw = group.yaw();
                float gPitch = group.pitch();
                float gRoll = group.roll();
                float gScale = group.scale();
                int gTint = 0xFFFFFF;
                float[] gKeyed = null;
                if (gAnim) {
                    if (HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.VISIBLE), 1.0F) < 0.5F)
                        continue;
                    gOffXBase0 = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.OFFSET_X), gOffXBase0);
                    gOffYBase0 = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.OFFSET_Y), gOffYBase0);
                    gOffZBase0 = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.OFFSET_Z), gOffZBase0);
                    gYaw = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.ROT_Y), gYaw);
                    gPitch = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.ROT_X), gPitch);
                    gRoll = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.ROT_Z), gRoll);
                    gScale = HologramTimelineEval.or(HologramTimelineEval.group(tl, g, Prop.SCALE), gScale);
                    float tint = HologramTimelineEval.group(tl, g, Prop.TINT);
                    if (!Float.isNaN(tint))
                        gTint = (int) tint;
                    if (HologramTimelineEval.effects(tl, TargetKind.GROUP, g, GROUP_FX))
                        gKeyed = GROUP_FX;
                }
                HologramAudioEval.Props gp = tl == null ? null : HologramAudioEval.props(tl, TargetKind.GROUP, group.id());
                if (gp != null) {
                    if (gp.hidden())
                        continue;
                    gOffXBase0 = gp.apply(Param.OFFSET_X, gOffXBase0);
                    gOffYBase0 = gp.apply(Param.OFFSET_Y, gOffYBase0);
                    gOffZBase0 = gp.apply(Param.OFFSET_Z, gOffZBase0);
                    gYaw = gp.apply(Param.ROT_Y, gYaw);
                    gPitch = gp.apply(Param.ROT_X, gPitch);
                    gRoll = gp.apply(Param.ROT_Z, gRoll);
                    gScale = Math.max(0.01F, gp.apply(Param.SCALE, gScale));
                    gTint = gp.tint(gTint);
                }
                HologramRepeat gRep = group.repeat();
                for (int k = 0; k < gRep.count(); k++) {
                    double gSec = gRep.time(k, seconds);
                    if (Double.isNaN(gSec))
                        continue;
                    float gOffXBase = gOffXBase0 + k * gRep.dx();
                    float gOffYBase = gOffYBase0 + k * gRep.dy();
                    float gOffZBase = gOffZBase0 + k * gRep.dz();
                    List<HologramEffect> gEffects = group.effects();
                    if (!gEffects.isEmpty()) {
                        gEffects = HologramTriggers.resolve(gEffects, spec, gSec, gKeyed);
                        gEffects = HologramAudioEval.effects(gEffects, gSec);
                    }
                    HologramAnim.EvalResult ge = GROUP_EVAL;
                    if (HologramAnim.evalAll(gEffects, gSec, ge))
                        continue;

                    float gHover = hoverOffset(group.hover(), group.hoverPeriod(), gSec);
                    float gSpin = spinAngle(group.spin(), gSec);
                    float gAngleY = gYaw + (group.spinAxis() == HologramSpec.AXIS_Y ? gSpin : 0.0F) + ge.tremor + ge.ry;
                    float gAngleX = gPitch + (group.spinAxis() == HologramSpec.AXIS_X ? gSpin : 0.0F) + ge.tremor * 0.7F + ge.rx;
                    float gAngleZ = gRoll + (group.spinAxis() == HologramSpec.AXIS_Z ? gSpin : 0.0F) - ge.tremor * 0.5F + ge.rz;

                    pose.pushPose();
                    float gtx = gOffXBase + ge.glitchX + ge.dx;
                    float gty = gOffYBase + gHover + ge.jump + ge.dy;
                    float gtz = gOffZBase + ge.glitchZ + ge.dz;
                    if (gtx != 0.0F || gty != 0.0F || gtz != 0.0F)
                        pose.translate(gtx, gty, gtz);
                    rotatePose(pose, gAngleY, gAngleX, gAngleZ);
                    float gsx = gScale * group.stretchX() * ge.wobbleXZ * ge.scale;
                    float gsy = gScale * group.stretchY() * ge.wobbleY * ge.scale;
                    float gsz = gScale * group.stretchZ() * ge.wobbleXZ * ge.scale;
                    if (gsx != 1.0F || gsy != 1.0F || gsz != 1.0F)
                        pose.scale(gsx, gsy, gsz);

                    MultiBufferSource groupOut = TintedBuffer.wrap(TintedBuffer.tint(buffer, gTint), gEffects, gSec);
                    int groupLight = group.fullbright() ? 0xF000F0 : worldLight;
                    int inherited = TintedBuffer.multiply(rootTint, gTint);

                    for (int i = 0, ln = layers.size(); i < ln; i++) {
                        HologramLayer layer = layers.get(i);
                        if (!group.id().equals(layer.groupId()))
                            continue;
                        drawLayer(pose, groupOut, spec, meta, group, gEffects, layer, i, groupLight, gSec, partialTick, inherited, movingOnPath, appear);
                    }
                    pose.popPose();
                }
            }

            // 3. Fallback: any layer whose groupId references a deleted/missing group still renders in root frame
            for (int i = 0, ln = layers.size(); i < ln; i++) {
                HologramLayer layer = layers.get(i);
                if (!layer.groupId().isEmpty() && spec.groupById(layer.groupId()) == null)
                    drawLayer(pose, buffer, spec, meta, null, List.of(), layer, i, worldLight, seconds, partialTick, rootTint, movingOnPath, appear);
            }
        }

        pose.popPose();
    }

    /**
     * @param gEffects  the group's effects as resolved for this frame (empty without a group)
     * @param inherited packed RGB tint the parents' timeline keys put on {@code parentBuffer} already; only the
     *                  cached structure path, which bypasses the buffer, needs to multiply it in itself
     */
    private static void drawLayer(PoseStack pose, MultiBufferSource parentBuffer, HologramSpec spec,
                                  @Nullable HologramClient.SpecMeta meta, @Nullable HologramGroup group,
                                  List<HologramEffect> gEffects, HologramLayer layer, int layerIndex, int parentLight,
                                  double seconds, float partialTick, int inherited, boolean movingOnPath, float appear) {
        HologramRepeat rep = layer.repeat();
        if (rep.isNone()) {
            drawLayerCopy(pose, parentBuffer, spec, meta, group, gEffects, layer, layerIndex, parentLight, seconds, partialTick,
                    inherited, movingOnPath, appear, 0.0F, 0.0F, 0.0F);
            return;
        }
        // Each copy sits k steps along in the parent's frame and runs k delays later (or alone, in chain mode).
        for (int k = 0; k < rep.count(); k++) {
            double t = rep.time(k, seconds);
            if (!Double.isNaN(t))
                drawLayerCopy(pose, parentBuffer, spec, meta, group, gEffects, layer, layerIndex, parentLight, t, partialTick,
                        inherited, movingOnPath, appear, k * rep.dx(), k * rep.dy(), k * rep.dz());
        }
    }

    private static void drawLayerCopy(PoseStack pose, MultiBufferSource parentBuffer, HologramSpec spec,
                                      @Nullable HologramClient.SpecMeta meta, @Nullable HologramGroup group,
                                      List<HologramEffect> gEffects, HologramLayer layer, int layerIndex, int parentLight,
                                      double seconds, float partialTick, int inherited, boolean movingOnPath,
                                      float appear, float repX, float repY, float repZ) {
        if (!layer.visible() || layer.kind() == HologramLayer.Kind.PARTICLE)
            return;
        if (!HologramClient.passesSolo(spec.id(), layerIndex, layer))
            return;

        HologramTimeline tl = spec.timeline();
        boolean lAnim = tl != null && HologramTimelineEval.animates(tl, TargetKind.LAYER, layerIndex);
        float baseX = layer.offsetX();
        float baseY = layer.offsetY();
        float baseZ = layer.offsetZ();
        float baseYaw = layer.yaw();
        float basePitch = layer.pitch();
        float baseRoll = layer.roll();
        float baseScale = layer.scale();
        int lTint = 0xFFFFFF;
        float[] lKeyed = null;
        if (lAnim) {
            if (HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.VISIBLE), 1.0F) < 0.5F)
                return;
            baseX = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.OFFSET_X), baseX);
            baseY = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.OFFSET_Y), baseY);
            baseZ = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.OFFSET_Z), baseZ);
            baseYaw = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.ROT_Y), baseYaw);
            basePitch = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.ROT_X), basePitch);
            baseRoll = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.ROT_Z), baseRoll);
            baseScale = HologramTimelineEval.or(HologramTimelineEval.layer(tl, layerIndex, Prop.SCALE), baseScale);
            float tint = HologramTimelineEval.layer(tl, layerIndex, Prop.TINT);
            if (!Float.isNaN(tint))
                lTint = (int) tint;
            if (HologramTimelineEval.effects(tl, TargetKind.LAYER, layerIndex, LAYER_FX))
                lKeyed = LAYER_FX;
        }
        HologramAudioEval.Props lp = tl == null ? null : HologramAudioEval.props(tl, TargetKind.LAYER, layer.uid());
        if (lp != null) {
            if (lp.hidden())
                return;
            baseX = lp.apply(Param.OFFSET_X, baseX);
            baseY = lp.apply(Param.OFFSET_Y, baseY);
            baseZ = lp.apply(Param.OFFSET_Z, baseZ);
            baseYaw = lp.apply(Param.ROT_Y, baseYaw);
            basePitch = lp.apply(Param.ROT_X, basePitch);
            baseRoll = lp.apply(Param.ROT_Z, baseRoll);
            baseScale = Math.max(0.01F, lp.apply(Param.SCALE, baseScale));
            lTint = lp.tint(lTint);
        }

        baseX += repX;
        baseY += repY;
        baseZ += repZ;
        List<HologramEffect> effects = layer.effects();
        if (!effects.isEmpty()) {
            effects = HologramTriggers.resolve(effects, spec, seconds, lKeyed);
            effects = HologramAudioEval.effects(effects, seconds);
        }
        HologramAnim.EvalResult le = LAYER_EVAL;
        if (HologramAnim.evalAll(effects, seconds, le))
            return;

        float lHover = hoverOffset(layer.hover(), layer.hoverPeriod(), seconds);
        if (movingOnPath && lHover == 0.0F && (group == null || group.hover() <= 0.0F)
                && (layer.kind() != HologramLayer.Kind.MODEL || HologramModels.isBlockModel(layer.id()))
                && layer.kind() != HologramLayer.Kind.ENTITY) {
            lHover = (float) (Math.sin(seconds * 2.5) * 0.12);
        }
        float lSpin = spinAngle(layer.spin(), seconds);
        float lAngleY = baseYaw + (layer.spinAxis() == HologramSpec.AXIS_Y ? lSpin : 0.0F) + le.tremor + le.ry;
        float lAngleX = basePitch + (layer.spinAxis() == HologramSpec.AXIS_X ? lSpin : 0.0F) + le.tremor * 0.7F + le.rx;
        float lAngleZ = baseRoll + (layer.spinAxis() == HologramSpec.AXIS_Z ? lSpin : 0.0F) - le.tremor * 0.5F + le.rz;
        if (devTraceId != null && layerIndex == 0 && devTraceId.equals(spec.id())) {
            DEV_TRACE[0] = baseYaw;
            DEV_TRACE[1] = le.ry;
            DEV_TRACE[2] = lAngleY;
            DEV_TRACE[3] = (layer.spinAxis() == HologramSpec.AXIS_Y ? lSpin : 0.0F) + le.tremor;
        }
        float offX = baseX + le.glitchX + le.dx;
        float offY = baseY + lHover + le.jump + le.dy;
        float offZ = baseZ + le.glitchZ + le.dz;

        float sx = baseScale * le.wobbleXZ * le.scale * layer.stretchX();
        float sy = baseScale * le.wobbleY * le.scale * layer.stretchY();
        float sz = baseScale * le.wobbleXZ * le.scale * layer.stretchZ();
        if (sy <= 0.01F)
            return;
        parentBuffer = TintedBuffer.tint(parentBuffer, lTint);
        int totalTint = TintedBuffer.multiply(inherited, lTint);

        MultiBufferSource out;
        if (effects.isEmpty()) {
            out = parentBuffer;
        } else if (le.hasGradient) {
            // GRADIENT ramps over the layer's own height: measured through the current pose, so the parent's
            // transform and scale are included. Entities are about a body tall, blocks one block, structures their H.
            float contentH = switch (layer.kind()) {
                case ENTITY -> 1.8F;
                case STRUCTURE -> layer.data() == null ? 1.0F : Math.max(1, layer.data().getInt("h"));
                case IMAGE -> (meta != null ? meta.image(layerIndex, layer) : layer.image()).heightFor(layer.id());
                case MODEL -> {
                    var ms = meta != null ? meta.model(layerIndex, layer) : layer.model();
                    yield ms.height() > 0.0F ? ms.height() : HologramModels.nativeHeight(layer.id());
                }
                case FX -> HologramProcedural.height(layer);
                case PIXEL -> HologramPixel.height(layer);
                case TEXT -> HologramTextRenderer.height(layer);
                default -> 1.0F;
            };
            var mat = pose.last().pose();
            float bottomY = mat.m01() * offX + mat.m11() * offY + mat.m21() * offZ + mat.m31();
            float topY = bottomY + mat.m11() * sy * contentH;
            out = TintedBuffer.wrap(parentBuffer, effects, seconds, bottomY, topY);
        } else {
            out = TintedBuffer.wrap(parentBuffer, effects, seconds, 0.0F, 1.0F);
        }
        int light = layer.fullbright() ? 0xF000F0 : parentLight;

        // "Emits light" (fake, or live Creator preview of a normal light): record the glow; HologramLightFx adds it
        // to the finished frame. Nothing is drawn here.
        if (dev.watdafawx.foxstweaks.Config.hologramFakeLights()) {
            boolean fake = dev.watdafawx.foxstweaks.hologram.HologramLight.emits(layer, dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.FAKE);
            boolean normalPreview = !fake && spec == HologramClient.previewSpec()
                    && dev.watdafawx.foxstweaks.hologram.HologramLight.emits(layer, dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.NORMAL);
            if (fake || normalPreview) {
                var lightPose = new org.joml.Matrix4f(pose.last().pose())
                        .translate(offX, offY, offZ)
                        .rotateY((float) Math.toRadians(lAngleY))
                        .rotateX((float) Math.toRadians(lAngleX))
                        .rotateZ((float) Math.toRadians(lAngleZ))
                        .scale(sx, sy, sz);
                if (fake)
                    HologramLightFx.submit(layer, lightPose, HologramClient.appearProgress(spec.id()), (float) (seconds % 3600.0));
                else
                    HologramLightFx.submitNormalPreview(layer, lightPose);
            }
        }

        switch (layer.kind()) {
            case BLOCK -> {
                HologramCrop crop = layer.crop();
                boolean cropped = crop.isActive();
                if (cropped && crop.isEmpty())
                    return;
                BlockState state = meta != null ? meta.blockState(layerIndex, layer) : HologramStates.resolve(layer.id(), layer.props());
                if (state == null)
                    return;

                boolean immersiveFurniture = HAS_IMMERSIVE_FURNITURE
                        && dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.isFurniture(state);
                boolean hasModel = !immersiveFurniture && state.getRenderShape() == RenderShape.MODEL;
                FluidState fluid = state.getFluidState();
                boolean hasFluid = !fluid.isEmpty();
                BlockEntity be = state.getBlock() instanceof net.minecraft.world.level.block.EntityBlock
                        ? HologramBlockEntities.getForLayer(spec.id(), layerIndex, spec.pos(), state, layer.data())
                        : null;
                var ber = (immersiveFurniture || be == null) ? null : HologramBlockEntities.renderer(be);
                if (!immersiveFurniture && !hasModel && !hasFluid && ber == null)
                    return;

                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                String stretchTex = layer.props().isEmpty() ? null : layer.props().get(HologramBlockStretch.PROP);
                boolean customStretch = hasModel && HologramBlockStretch.isCustom(stretchTex);
                if (customStretch) {
                    ModelData md = be != null ? be.getModelData() : ModelData.EMPTY;
                    if (cropped) {
                        MultiBufferSource clipped = ClippingBuffer.begin(out, pose.last().pose(), crop,
                                -0.5F * sx, 0.0F, -0.5F * sz, 0.5F * sx, sy, 0.5F * sz, false);
                        try {
                            HologramBlockStretch.render(state, md, pose, clipped, light, sx, sy, sz, stretchTex);
                        } finally {
                            ClippingBuffer.flushShared();
                        }
                    } else {
                        HologramBlockStretch.render(state, md, pose, out, light, sx, sy, sz, stretchTex);
                    }
                }
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);
                pose.translate(-0.5, 0.0, -0.5);
                if (hasModel && !customStretch) {
                    ModelData md = be != null ? be.getModelData() : ModelData.EMPTY;
                    if (cropped) {
                        HologramCropMesh.render(spec.id(), layerIndex, state, md, crop, pose, out, light);
                    } else {
                        Minecraft.getInstance().getBlockRenderer()
                                .renderSingleBlock(state, pose, out, light, OverlayTexture.NO_OVERLAY, md, null);
                    }
                }
                if (immersiveFurniture || hasFluid || ber != null) {
                    MultiBufferSource dynOut = out;
                    if (cropped) {
                        float[] fb = immersiveFurniture
                                ? dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.blockBounds(
                                        state, be, layer.data())
                                : null;
                        dynOut = fb != null
                                ? ClippingBuffer.begin(out, pose.last().pose(), crop,
                                        fb[0], fb[1], fb[2], fb[3], fb[4], fb[5], false)
                                : ClippingBuffer.begin(out, pose.last().pose(), crop,
                                        0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F, false);
                    }
                    float maxAxisScale = Math.max(sx, Math.max(sy, sz)) * Math.max(1.0F, spec.scale());
                    try {
                        if (immersiveFurniture && shouldRenderBlockEntity(pose, 0.5F, 0.5F, 0.5F, maxAxisScale, 64)) {
                            dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.render(
                                    state, be, layer.data(), pose, dynOut, light);
                            HologramBlockEntities.markVisible(be);
                            drawnBlockEntities++;
                        }
                        if (hasFluid)
                            HologramStructureMesh.renderSingleFluid(state, fluid, pose, dynOut, light, spec.pos());
                        if (ber != null && shouldRenderBlockEntity(pose, 0.5F, 0.5F, 0.5F, maxAxisScale, ber.getViewDistance())) {
                            renderBlockEntity(pose, dynOut, be, ber, partialTick, light);
                            HologramBlockEntities.markVisible(be);
                            drawnBlockEntities++;
                        }
                    } finally {
                        if (cropped)
                            ClippingBuffer.flushShared();
                    }
                }
                pose.popPose();
            }
            case STRUCTURE -> {
                HologramCrop crop = layer.crop();
                boolean cropped = crop.isActive();
                if (cropped && crop.isEmpty())
                    return;
                HologramStructureMesh.CompiledStructure compiled = HologramStructureMesh.get(
                        spec.id(), layerIndex, layer.data(), light, spec.pos(), crop);
                if (compiled == null)
                    return;

                boolean useUncached = forceUncachedStructure
                        || TintedBuffer.hasPerVertexFx(effects)
                        || TintedBuffer.hasPerVertexFx(gEffects);

                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);

                double halfW = compiled.structure.sizeX() * 0.5;
                double halfD = compiled.structure.sizeZ() * 0.5;
                float sizeY = compiled.structure.sizeY();
                if (useUncached) {
                    var blockRenderer = Minecraft.getInstance().getBlockRenderer();
                    HologramStructure struct = compiled.structure;
                    BlockState[] pal = compiled.resolvedPalette;
                    int count = struct.blockCount();
                    BlockPos.MutableBlockPos localPos = TMP_POS;
                    MultiBufferSource structOut = cropped
                            ? ClippingBuffer.begin(out, pose.last().pose(), crop,
                                    (float) -halfW, 0.0F, (float) -halfD, (float) halfW, sizeY, (float) halfD, false)
                            : out;
                    try {
                        for (int i = 0; i < count; i++) {
                            int posIdx = struct.positionAt(i);
                            int palIdx = struct.paletteIndexAt(i);
                            if (palIdx < 0 || palIdx >= pal.length)
                                continue;
                            BlockState st = pal[palIdx];
                            if (st.isAir())
                                continue;

                            FluidState fluid = st.getFluidState();
                            boolean hasFluid = !fluid.isEmpty();
                            boolean hasModel = st.getRenderShape() == RenderShape.MODEL;
                            if (!hasFluid && !hasModel)
                                continue;

                            int bx = struct.unpackX(posIdx);
                            int by = struct.unpackY(posIdx);
                            int bz = struct.unpackZ(posIdx);
                            pose.pushPose();
                            pose.translate(bx - halfW, by, bz - halfD);
                            if (hasModel) {
                                blockRenderer.renderSingleBlock(st, pose, structOut, light, OverlayTexture.NO_OVERLAY,
                                        ModelData.EMPTY, null);
                            }
                            if (hasFluid) {
                                localPos.set(bx, by, bz);
                                HologramStructureMesh.renderFluidImmediate(blockRenderer, compiled.blockGetter, localPos,
                                        st, fluid, pose, structOut);
                            }
                            pose.popPose();
                        }
                    } finally {
                        if (cropped)
                            ClippingBuffer.flushShared();
                    }
                } else {
                    float[] rgb = TMP_RGB;
                    rgb[0] = (totalTint >> 16 & 0xFF) / 255.0F;
                    rgb[1] = (totalTint >> 8 & 0xFF) / 255.0F;
                    rgb[2] = (totalTint & 0xFF) / 255.0F;
                    if (!gEffects.isEmpty())
                        TintedBuffer.applyUniformColor(gEffects, seconds, rgb);
                    if (!effects.isEmpty())
                        TintedBuffer.applyUniformColor(effects, seconds, rgb);
                    compiled.draw(pose, lastView, lastProjection, rgb[0], rgb[1], rgb[2]);
                }

                // Draw any block entities inside the structure through the existing BE renderer path.
                List<HologramStructureMesh.BeSlot> bes = compiled.blockEntities;
                if (!bes.isEmpty()) {
                    MultiBufferSource beOut = cropped
                            ? ClippingBuffer.begin(out, pose.last().pose(), crop,
                                    (float) -halfW, 0.0F, (float) -halfD, (float) halfW, sizeY, (float) halfD, false)
                            : out;
                    float maxAxisScale = Math.max(sx, Math.max(sy, sz)) * Math.max(1.0F, spec.scale());
                    try {
                        for (int i = 0, bn = bes.size(); i < bn; i++) {
                            HologramStructureMesh.BeSlot slot = bes.get(i);
                            float localX = (float) (slot.x() - halfW);
                            float localY = slot.y();
                            float localZ = (float) (slot.z() - halfD);
                            if (HAS_IMMERSIVE_FURNITURE
                                    && dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.isFurniture(slot.state())) {
                                if (!shouldRenderBlockEntity(pose, localX + 0.5F, localY + 0.5F, localZ + 0.5F, maxAxisScale, 64))
                                    continue;
                                BlockEntity be = HologramBlockEntities.getByKey(
                                        slot.cacheKey(), slot.worldPos(), slot.state(), slot.data());
                                pose.pushPose();
                                pose.translate(localX, localY, localZ);
                                dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.render(
                                        slot.state(), be, slot.data(), pose, beOut, light);
                                HologramBlockEntities.markVisible(be);
                                drawnBlockEntities++;
                                pose.popPose();
                                continue;
                            }
                            BlockEntity be = HologramBlockEntities.getByKey(
                                    slot.cacheKey(), slot.worldPos(), slot.state(), slot.data());
                            var ber = be == null ? null : HologramBlockEntities.renderer(be);
                            if (ber == null)
                                continue;
                            if (!shouldRenderBlockEntity(pose, localX + 0.5F, localY + 0.5F, localZ + 0.5F,
                                    maxAxisScale, ber.getViewDistance()))
                                continue;
                            pose.pushPose();
                            pose.translate(localX, localY, localZ);
                            renderBlockEntity(pose, beOut, be, ber, partialTick, light);
                            HologramBlockEntities.markVisible(be);
                            drawnBlockEntities++;
                            pose.popPose();
                        }
                    } finally {
                        if (cropped)
                            ClippingBuffer.flushShared();
                    }
                }
                pose.popPose();
            }
            case ENTITY -> {
                HologramCrop crop = layer.crop();
                boolean cropped = crop.isActive();
                if (cropped && crop.isEmpty())
                    return;
                var entity = HologramEntities.get(spec.id(), layer, 0.0, 0.0, 0.0, 0.0F, (float) seconds);
                if (entity == null)
                    return;
                HologramEntities.applyAnimations(entity, effects, gEffects, layer.props(), movingOnPath, seconds);
                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);
                // The entity's age is driven by the hologram clock, so its partial tick must come from the same
                // clock. Mixing in the game timer's partial tick makes the age jump backwards a few times a
                // second, which is exactly what stuttering idle animations look like.
                float entityTicks = (float) seconds * 20.0F;
                float entityPartial = entityTicks - (int) entityTicks;
                lastEntityTicks = entityTicks;
                if (cropped) {
                    float halfXZ = Math.max(0.5F, entity.getBbWidth() * 0.5F);
                    float bh = Math.max(0.5F, entity.getBbHeight());
                    MultiBufferSource entOut = ClippingBuffer.begin(out, pose.last().pose(), crop,
                            -halfXZ, 0.0F, -halfXZ, halfXZ, bh, halfXZ, false);
                    try {
                        HologramEntities.render(pose, entOut, entity, entityPartial, light, 0.0, 0.0, 0.0, 0.0F);
                    } finally {
                        ClippingBuffer.flushShared();
                    }
                } else {
                    HologramEntities.render(pose, out, entity, entityPartial, light, 0.0, 0.0, 0.0, 0.0F);
                }
                pose.popPose();
            }
            case IMAGE -> drawImage(pose, out, spec, meta, layer, layerIndex, offX, offY, offZ, lAngleX, lAngleY, lAngleZ,
                    sx, sy, light, mediaClock(spec, seconds, partialTick));
            case MODEL -> {
                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                // Only block models follow the depth stretch, like the block they replace; other models keep the look
                // saved holograms already have, where depth follows width.
                float depth = HologramModels.isBlockModel(layer.id()) ? sz : sx;
                if (sx != 1.0F || sy != 1.0F || depth != 1.0F)
                    pose.scale(sx, sy, depth);
                boolean hasPerVertexFx = TintedBuffer.hasPerVertexFx(effects) || TintedBuffer.hasPerVertexFx(gEffects);
                float[] rgb = TMP_RGB;
                rgb[0] = (totalTint >> 16 & 0xFF) / 255.0F;
                rgb[1] = (totalTint >> 8 & 0xFF) / 255.0F;
                rgb[2] = (totalTint & 0xFF) / 255.0F;
                if (!hasPerVertexFx) {
                    if (!gEffects.isEmpty())
                        TintedBuffer.applyUniformColor(gEffects, seconds, rgb);
                    if (!effects.isEmpty())
                        TintedBuffer.applyUniformColor(effects, seconds, rgb);
                }
                var modelSettings = meta != null ? meta.model(layerIndex, layer) : layer.model();
                HologramModels.draw(pose, out, layer, modelSettings, light, mediaClock(spec, seconds, partialTick), movingOnPath,
                        hasPerVertexFx ? null : lastView, hasPerVertexFx ? null : lastProjection,
                        rgb[0], rgb[1], rgb[2]);
                pose.popPose();
            }
            case ITEM -> {
                HologramCrop crop = layer.crop();
                boolean cropped = crop.isActive();
                if (cropped && crop.isEmpty())
                    return;
                ItemStack stack;
                if (meta != null) {
                    stack = meta.itemStack(layerIndex, layer);
                    if (stack == null)
                        return;
                } else {
                    ResourceLocation itemKey = ResourceLocation.tryParse(layer.id());
                    Item item = itemKey == null ? null : BuiltInRegistries.ITEM.getOptional(itemKey).orElse(null);
                    if (item == null || item == Items.AIR)
                        return;
                    stack = new ItemStack(item);
                }
                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);
                MultiBufferSource itemOut = cropped
                        ? ClippingBuffer.begin(out, pose.last().pose(), crop, -0.5F, 0.0F, -0.5F, 0.5F, 1.0F, 0.5F, false)
                        : out;
                pose.translate(0.0, 0.5, 0.0);
                try {
                    Minecraft mc = Minecraft.getInstance();
                    mc.getItemRenderer().renderStatic(
                            stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
                            pose, itemOut, mc.level, 0);
                } finally {
                    if (cropped)
                        ClippingBuffer.flushShared();
                }
                pose.popPose();
            }
            case PIXEL -> {
                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);
                HologramPixel.draw(pose, out, layer, seconds);
                pose.popPose();
            }
            case TEXT -> {
                // Text orders its board, bulbs, glyphs and flicker by flushing the shared buffer source between them, so it
                // cannot be split: the whole sign draws in the early pass (glow included, the glass blends over it).
                HologramSplit.forceEarly(true);
                try {
                    HologramTextRenderer.draw(pose, out, layer, offX, offY, offZ, lAngleX, lAngleY, lAngleZ,
                            sx, sy, light, seconds);
                } finally {
                    HologramSplit.forceEarly(false);
                }
            }
            case FX, CIRCLE -> {
                pose.pushPose();
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    pose.translate(offX, offY, offZ);
                rotatePose(pose, lAngleY, lAngleX, lAngleZ);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    pose.scale(sx, sy, sz);
                HologramProcedural.draw(pose, out, layer, light, seconds);
                pose.popPose();
            }
            case LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> {
                // Nothing goes into the world: record where the effect is, HologramScreenFx bends the frame later.
                Matrix4f m = TMP_MAT.set(pose.last().pose());
                if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                    m.translate(offX, offY, offZ);
                if (lAngleY != 0.0F)
                    m.rotateY(lAngleY * Mth.DEG_TO_RAD);
                if (lAngleX != 0.0F)
                    m.rotateX(lAngleX * Mth.DEG_TO_RAD);
                if (lAngleZ != 0.0F)
                    m.rotateZ(lAngleZ * Mth.DEG_TO_RAD);
                if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                    m.scale(sx, sy, sz);
                HologramScreenFx.submit(layer, m, seconds, lSpin, appear);
            }
            case PARTICLE -> {
            }
        }
    }

    private static int lastImageFrame = -1;
    private static boolean lastImageLoaded;

    /** Dev check only: whether the last image layer drawn had its texture, and at what asset time (ms). */
    public static boolean lastImageLoaded() {
        return lastImageLoaded;
    }

    public static int lastImageTimeMillis() {
        return lastImageFrame;
    }

    /**
     * The clock an image's animation plays from: the timeline's clip time when the hologram has one (so the web
     * editor's playhead scrubs and pauses it), otherwise the hologram clock, which the editor's pause freezes too.
     */
    private static double mediaClock(HologramSpec spec, double seconds, float partialTick) {
        HologramTimeline tl = spec.timeline();
        return tl == null ? seconds : HologramTimelinePlayer.time(spec, tl, partialTick);
    }

    /**
     * One textured quad, bottom-centred on the layer origin. FIXED follows the layer rotation like a block;
     * the billboards replace the rotation with the camera's (or its yaw only) and turn about the quad's centre,
     * keeping only the position and size of everything above them.
     */
    private static void drawImage(PoseStack pose, MultiBufferSource out, HologramSpec spec,
                                  @Nullable HologramClient.SpecMeta meta, HologramLayer layer, int layerIndex,
                                  float offX, float offY, float offZ, float angleX, float angleY, float angleZ,
                                  float sx, float sy, int light, double clock) {
        HologramImage image = meta != null ? meta.image(layerIndex, layer) : layer.image();
        String hash = layer.id();
        float w = image.width();
        float h = image.heightFor(hash);

        pose.pushPose();
        float bottom;
        if (image.billboard() == HologramImage.Billboard.FIXED) {
            if (offX != 0.0F || offY != 0.0F || offZ != 0.0F)
                pose.translate(offX, offY, offZ);
            rotatePose(pose, angleY, angleX, angleZ);
            if (sx != 1.0F || sy != 1.0F)
                pose.scale(sx, sy, sx);
            bottom = 0.0F;
        } else {
            Matrix4f parent = pose.last().pose();
            Vector3f centre = parent.transformPosition(offX, offY + h * 0.5F * sy, offZ, TMP_V1);
            Vector3f parentScale = parent.getScale(TMP_V2);
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            Quaternionf facing = image.billboard() == HologramImage.Billboard.FACE
                    ? TMP_QUAT.set(camera.rotation())
                    : TMP_QUAT.rotationY((float) Math.PI - camera.getYRot() * Mth.DEG_TO_RAD);
            // The pass's pose is world-aligned and camera-relative, so rebuilding it from the centre loses nothing.
            pose.last().pose().identity().translate(centre).rotate(facing);
            pose.last().normal().identity().rotate(facing);
            pose.scale(parentScale.x * sx, parentScale.y * sy, parentScale.x * sx);
            bottom = -h * 0.5F;
        }

        PoseStack.Pose last = pose.last();
        if (!image.doubleSided() && image.billboard() == HologramImage.Billboard.FIXED && facingAway(last, w, h)) {
            pose.popPose();
            return;
        }

        HologramCrop crop = layer.crop();
        boolean cropped = crop.isActiveFor(HologramLayer.Kind.IMAGE);
        if (cropped && crop.isEmpty2D()) {
            pose.popPose();
            return;
        }
        float rawX0 = -w * 0.5F, rawX1 = w * 0.5F;
        float rawY0 = bottom, rawY1 = bottom + h;
        float x0 = cropped ? Mth.lerp(crop.minX(), rawX0, rawX1) : rawX0;
        float x1 = cropped ? Mth.lerp(crop.maxX(), rawX0, rawX1) : rawX1;
        float y0 = cropped ? Mth.lerp(crop.minY(), rawY0, rawY1) : rawY0;
        float y1 = cropped ? Mth.lerp(crop.maxY(), rawY0, rawY1) : rawY1;
        float u0 = cropped ? crop.minX() : 0.0F;
        float u1 = cropped ? crop.maxX() : 1.0F;
        float vBot = cropped ? 1.0F - crop.minY() : 1.0F;
        float vTop = cropped ? 1.0F - crop.maxY() : 0.0F;

        if (dev.watdafawx.foxstweaks.hologram.HologramNetwork.isExternalUrl(hash)) {
            boolean drew = false;
            if (HAS_WATERMEDIA) {
                var box = spec.box(Minecraft.getInstance().level, 1.0F);
                double distSq = box == null ? 0.0 : lastCamera.distanceToSqr(box.getCenter());
                drew = dev.watdafawx.foxstweaks.client.compat.WaterMediaBridge.draw(
                        pose, spec.id(), hash, image, x0, y0, x1, y1, u0, vTop, u1, vBot,
                        distSq, spec.renderDistance());
            }
            lastImageLoaded = drew;
            if (!drew) {
                LevelRenderer.renderLineBox(pose, out.getBuffer(RenderType.lines()),
                        x0, y0, -0.01, x1, y1, 0.01, 0.55F, 0.85F, 1.0F, 0.6F);
            }
            pose.popPose();
            return;
        }

        ResourceLocation texture = HologramAssets.textureFor(hash, image, clock, TMP_IMAGE_TIME_MS);
        lastImageLoaded = texture != null;
        lastImageFrame = TMP_IMAGE_TIME_MS[0];
        if (texture == null) {
            // Still downloading (or unknown): a faint frame where the picture will be, so placing it is not blind.
            LevelRenderer.renderLineBox(pose, out.getBuffer(RenderType.lines()),
                    x0, y0, -0.01, x1, y1, 0.01, 0.55F, 0.85F, 1.0F, 0.6F);
            pose.popPose();
            return;
        }

        RenderType type = layer.fullbright()
                ? RenderType.entityTranslucentEmissive(texture)
                : RenderType.entityTranslucent(texture);
        VertexConsumer vc = out.getBuffer(type);
        // Counter-clockwise seen from +Z, which is the side that reads unmirrored.
        imageVertex(vc, last, x0, y0, u0, vBot, light);
        imageVertex(vc, last, x1, y0, u1, vBot, light);
        imageVertex(vc, last, x1, y1, u1, vTop, light);
        imageVertex(vc, last, x0, y1, u0, vTop, light);
        pose.popPose();
    }

    private static void imageVertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float u, float v, int light) {
        vc.addVertex(pose, x, y, 0.0F)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, 0.0F, 0.0F, 1.0F);
    }

    /** True when the camera (the pass's origin) is behind the quad's front face. */
    private static boolean facingAway(PoseStack.Pose pose, float w, float h) {
        Vector3f centre = pose.pose().transformPosition(0.0F, h * 0.5F, 0.0F, TMP_V1);
        Vector3f normal = pose.normal().transform(TMP_V2.set(0.0F, 0.0F, 1.0F));
        return normal.dot(-centre.x, -centre.y, -centre.z) < 0.0F;
    }

    private static boolean renderingBlockEntity;

    /** True while a hologram is directly invoking a {@code BlockEntityRenderer} on its cached virtual BE. */
    public static boolean isRenderingBlockEntity() {
        return renderingBlockEntity;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void renderBlockEntity(PoseStack pose, MultiBufferSource buffer, BlockEntity entity,
                                          net.minecraft.client.renderer.blockentity.BlockEntityRenderer renderer,
                                          float partialTick, int light) {
        boolean prev = renderingBlockEntity;
        renderingBlockEntity = true;
        try {
            renderer.render(entity, partialTick, pose, buffer, light, OverlayTexture.NO_OVERLAY);
        } catch (Throwable ignored) {
        } finally {
            renderingBlockEntity = prev;
        }
    }

    /**
     * Per-BE distance and frustum check using the current camera-relative pose matrix.
     * Skipped in GUI / anchored previews where {@link #activeFrustum} is null.
     */
    private static boolean shouldRenderBlockEntity(PoseStack pose, float localX, float localY, float localZ,
                                                   float maxAxisScale, int viewDistance) {
        if (activeFrustum == null)
            return true;
        pose.last().pose().transformPosition(localX, localY, localZ, TMP_BE_POS);
        double maxDist = Math.max(8, viewDistance) * Math.max(1.0F, maxAxisScale);
        if (TMP_BE_POS.lengthSquared() > maxDist * maxDist)
            return false;
        double wx = lastCamera.x + TMP_BE_POS.x;
        double wy = lastCamera.y + TMP_BE_POS.y;
        double wz = lastCamera.z + TMP_BE_POS.z;
        double r = Math.max(1.0, maxAxisScale * 0.85);
        return activeFrustum.isVisible(new AABB(wx - r, wy - r, wz - r, wx + r, wy + r, wz + r));
    }

    /**
     * Conservative solid-wall occlusion test for holograms at least 8 blocks away.
     * Only treats full opaque cubes ({@code isSolidRender && canOcclude}) as occluders so glass,
     * water, fences, slabs, and leaves never hide a hologram. Cached per id and staggered across frames.
     */
    private static boolean isOccluded(net.minecraft.client.multiplayer.ClientLevel level, Vec3 camera,
                                      String specId, AABB box, double distSq) {
        if (distSq <= 64.0)
            return false;
        if (box.getXsize() > 16.0 || box.getYsize() > 16.0 || box.getZsize() > 16.0)
            return false;

        OcclusionEntry entry = OCCLUSION_CACHE.get(specId);
        if (entry != null) {
            double dx = camera.x - entry.camX;
            double dy = camera.y - entry.camY;
            double dz = camera.z - entry.camZ;
            long age = renderFrameCounter - entry.checkedFrame;
            if (dx * dx + dy * dy + dz * dz < 0.1225 && age < 8L)
                return entry.occluded;
            if (age < 4L && ((renderFrameCounter + specId.hashCode()) & 3L) != 0L)
                return entry.occluded;
        } else {
            entry = new OcclusionEntry();
            OCCLUSION_CACHE.put(specId, entry);
        }

        double cx = (box.minX + box.maxX) * 0.5;
        double cy = (box.minY + box.maxY) * 0.5;
        double cz = (box.minZ + box.maxZ) * 0.5;

        // Fast path: if center is unobstructed, hologram is visible immediately.
        boolean occ = rayBlockedBySolid(level, camera.x, camera.y, camera.z, cx, cy, cz);
        if (occ) {
            // Check 6 face centers inflated slightly so a hologram peeking around a wall stays visible.
            double pad = 0.15;
            occ = rayBlockedBySolid(level, camera.x, camera.y, camera.z, box.minX - pad, cy, cz)
                    && rayBlockedBySolid(level, camera.x, camera.y, camera.z, box.maxX + pad, cy, cz)
                    && rayBlockedBySolid(level, camera.x, camera.y, camera.z, cx, box.minY - pad, cz)
                    && rayBlockedBySolid(level, camera.x, camera.y, camera.z, cx, box.maxY + pad, cz)
                    && rayBlockedBySolid(level, camera.x, camera.y, camera.z, cx, cy, box.minZ - pad)
                    && rayBlockedBySolid(level, camera.x, camera.y, camera.z, cx, cy, box.maxZ + pad);
        }

        entry.occluded = occ;
        entry.checkedFrame = renderFrameCounter;
        entry.camX = camera.x;
        entry.camY = camera.y;
        entry.camZ = camera.z;
        return occ;
    }

    /** Zero-allocation voxel DDA ray test against full opaque cubes only. */
    private static boolean rayBlockedBySolid(net.minecraft.client.multiplayer.ClientLevel level,
                                             double x0, double y0, double z0,
                                             double x1, double y1, double z1) {
        int ix = Mth.floor(x0), iy = Mth.floor(y0), iz = Mth.floor(z0);
        int tx = Mth.floor(x1), ty = Mth.floor(y1), tz = Mth.floor(z1);
        if (ix == tx && iy == ty && iz == tz)
            return false;

        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);

        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY
                : ((stepX > 0 ? (ix + 1.0 - x0) : (x0 - ix)) * tDeltaX);
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY
                : ((stepY > 0 ? (iy + 1.0 - y0) : (y0 - iy)) * tDeltaY);
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY
                : ((stepZ > 0 ? (iz + 1.0 - z0) : (z0 - iz)) * tDeltaZ);

        BlockPos.MutableBlockPos pos = TMP_OCC_POS;
        for (int steps = 0; steps < 192; steps++) {
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    ix += stepX;
                    tMaxX += tDeltaX;
                } else {
                    iz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    iy += stepY;
                    tMaxY += tDeltaY;
                } else {
                    iz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
            if (ix == tx && iy == ty && iz == tz)
                return false;
            pos.set(ix, iy, iz);
            if (!level.isLoaded(pos))
                return false;
            BlockState st = level.getBlockState(pos);
            if (!st.isAir() && st.canOcclude() && st.isSolidRender(level, pos))
                return true;
        }
        return false;
    }

    /** Part (layer index) or group the editor's mouse is over this frame; the edited hologram outlines it in gold. */
    public static int hoverLayer = -1;
    @Nullable
    public static String hoverGroup;
    /** Dev checks: the last gold hover box and the last plain outline drawn (world space), and the frame they were in. */
    @Nullable
    public static AABB devHoverBox, devOutlineBox;
    public static long devOutlineFrame;

    private static void drawOutline(PoseStack pose, MultiBufferSource.BufferSource buffer, HologramSpec spec,
                                    Vec3 camera, float partialTick, boolean deleting) {
        if (hoverLayer >= 0 || hoverGroup != null) {
            int hl = hoverLayer;
            String hg = hoverGroup;
            AABB part = spec.partBox(Minecraft.getInstance().level, partialTick,
                    i -> i == hl || (hg != null && i < spec.layers().size() && hg.equals(spec.layers().get(i).groupId())));
            devHoverBox = part;
            if (part != null)
                LevelRenderer.renderLineBox(pose, buffer.getBuffer(RenderType.lines()),
                        part.move(-camera.x, -camera.y, -camera.z).inflate(0.04), 1.0F, 0.82F, 0.25F, 1.0F);
        }
        AABB raw = spec.box(Minecraft.getInstance().level, partialTick);
        if (raw == null)
            return;
        devOutlineBox = raw;
        devOutlineFrame++;
        AABB box = raw.move(-camera.x, -camera.y, -camera.z).inflate(0.02);
        float red = deleting ? 1.0F : 0.35F;
        float green = deleting ? 0.3F : 0.9F;
        float blue = deleting ? 0.3F : 1.0F;
        LevelRenderer.renderLineBox(pose, buffer.getBuffer(RenderType.lines()), box, red, green, blue, 0.85F);
        if (!spec.bounds().isNone()) // the extra range the renderer culls against
            LevelRenderer.renderLineBox(pose, buffer.getBuffer(RenderType.lines()),
                    spec.bounds().apply(raw).move(-camera.x, -camera.y, -camera.z), 1.0F, 0.85F, 0.3F, 0.6F);
        buffer.endBatch(RenderType.lines());
    }

    private static double distSqToBox(Vec3 p, AABB b) {
        double dx = p.x < b.minX ? b.minX - p.x : (p.x > b.maxX ? p.x - b.maxX : 0.0);
        double dy = p.y < b.minY ? b.minY - p.y : (p.y > b.maxY ? p.y - b.maxY : 0.0);
        double dz = p.z < b.minZ ? b.minZ - p.z : (p.z > b.maxZ ? p.z - b.maxZ : 0.0);
        return dx * dx + dy * dy + dz * dz;
    }

    private static void drawPathOverlay(PoseStack pose, MultiBufferSource.BufferSource buffer,
                                        HologramSpec spec, Vec3 camera) {
        HologramPath path = spec.path();
        if (path == null || path.points().isEmpty())
            return;
        double baseX = spec.pos().getX() + spec.offsetX() + 0.5 - camera.x;
        double baseY = spec.pos().getY() + spec.offsetY() - camera.y;
        double baseZ = spec.pos().getZ() + spec.offsetZ() + 0.5 - camera.z;

        VertexConsumer vc = buffer.getBuffer(RenderType.lines());
        List<HologramPath.Point> curve = path.polyline(12);
        PoseStack.Pose last = pose.last();
        for (int i = 0; i + 1 < curve.size(); i++) {
            HologramPath.Point a = curve.get(i);
            HologramPath.Point b = curve.get(i + 1);
            float ax = (float) (baseX + a.x()), ay = (float) (baseY + a.y() + 0.05), az = (float) (baseZ + a.z());
            float bx = (float) (baseX + b.x()), by = (float) (baseY + b.y() + 0.05), bz = (float) (baseZ + b.z());
            float nx = bx - ax, ny = by - ay, nz = bz - az;
            float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
            if (len < 1.0E-4F)
                continue;
            nx /= len;
            ny /= len;
            nz /= len;
            vc.addVertex(last, ax, ay, az).setColor(0.25F, 0.9F, 1.0F, 0.9F).setNormal(last, nx, ny, nz);
            vc.addVertex(last, bx, by, bz).setColor(0.25F, 0.9F, 1.0F, 0.9F).setNormal(last, nx, ny, nz);
        }

        List<HologramPath.Point> pts = path.points();
        for (int i = 0; i < pts.size(); i++) {
            HologramPath.Point p = pts.get(i);
            double wx = baseX + p.x();
            double wy = baseY + p.y();
            double wz = baseZ + p.z();
            float r = i == 0 ? 0.25F : (i == pts.size() - 1 ? 1.0F : 0.35F);
            float g = i == 0 ? 1.0F : (i == pts.size() - 1 ? 0.85F : 0.9F);
            float bl = i == 0 ? 0.45F : (i == pts.size() - 1 ? 0.25F : 1.0F);
            LevelRenderer.renderLineBox(pose, vc,
                    wx - 0.14, wy - 0.02, wz - 0.14,
                    wx + 0.14, wy + 0.26, wz + 0.14,
                    r, g, bl, 0.95F);
        }
        buffer.endBatch(RenderType.lines());
    }

    private HologramRenderer() {
    }
}
