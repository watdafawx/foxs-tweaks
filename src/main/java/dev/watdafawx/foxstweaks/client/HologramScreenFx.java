package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
import dev.watdafawx.foxstweaks.hologram.HologramSkybox;
import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Screen-space post effects for the screen-effect layers ({@link HologramLayer.Kind#screenEffect()}: lens, shockwave,
 * haze, vortex, chroma, glitch, zoom, frost, tint, kaleido, pixelate).
 *
 * <p>The hologram pass only records where each effect is ({@link #submit}); nothing is drawn into the world. At
 * {@code AFTER_LEVEL} the colour and depth inside the screen rectangle the effects can read are copied into a scratch
 * target and one fullscreen-shader quad per effect reads them back, bent, into the main target. Each quad evaluates
 * every effect, so overlapping effects write the same pixel twice with the same value.
 *
 * <p>{@code AFTER_LEVEL} is posted right after {@code LevelRenderer#renderLevel} returns. Without Iris that is after
 * Fabulous' composite and before the hand. With an Iris shader pack it is after the pack's composite and final passes,
 * which Iris runs at the end of {@code renderLevel}, hand included: the main target then holds the pack's finished
 * picture and its depth buffer the world depth plus the hand, so the effects bend the pack's output and the hand counts
 * as "in front" and is left alone. Iris also posts render stages from its shadow pass; the hologram pass skips those
 * ({@code IrisShadowPass}), so no shadow-pass effect is ever recorded. Kill switch for packs:
 * {@code hologramScreenFxWithShaders}.
 *
 * <p>Depth: pixels whose geometry is in front of an effect are left alone, and a bent sample that lands on such
 * geometry falls back to the unbent pixel, so nothing in front of a lens gets smeared into it.
 *
 * <p>Every GL binding and flag the pass touches (read/draw framebuffer, viewport, depth test/write, blend, cull, colour
 * mask, shader) is read back from GL first and restored after, so a pack's pipeline continues exactly where it was. The
 * shader is original GLSL ({@code assets/foxstweaks/shaders/core/hologram_distort.*}).
 */
public final class HologramScreenFx {
    public static final int MAX = 4;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static final List<Fx> PENDING = new ArrayList<>();
    private static final java.util.Map<HologramLayer, HologramLens.Params> PARAMS_CACHE = new java.util.IdentityHashMap<>();
    private static final Vector3f TMP_SCALE = new Vector3f();
    private static final Vector4f TMP_V4 = new Vector4f();
    private static final int[] PREV_VIEWPORT = new int[4];
    private static final java.nio.ByteBuffer COLOR_MASK_BUF = org.lwjgl.BufferUtils.createByteBuffer(16);
    private static final String[] U_LENS_A = { "LensA0", "LensA1", "LensA2", "LensA3" };
    private static final String[] U_LENS_B = { "LensB0", "LensB1", "LensB2", "LensB3" };
    private static final String[] U_LENS_C = { "LensC0", "LensC1", "LensC2", "LensC3" };
    private static final String[] U_LENS_D = { "LensD0", "LensD1", "LensD2", "LensD3" };
    private static final String[] U_LENS_E = { "LensE0", "LensE1", "LensE2", "LensE3" };
    private static boolean collecting;

    static void clearLayerCache() {
        PARAMS_CACHE.clear();
    }
    @Nullable
    private static ShaderInstance shader;
    @Nullable
    private static TextureTarget scratch;
    private static boolean warned;
    private static boolean warnedDepth;

    /** Dev check: act as if an Iris shader pack were on. */
    public static boolean devForceIris;
    /** Dev check: act as if {@code hologramScreenFxWithShaders} were off. */
    public static boolean devSwitchOff;
    /** Dev check: number of effects drawn last frame, and whether the depth copy worked. */
    private static int lastDrawn;
    private static boolean lastDepthOk = true;
    /** Dev check: the nearest effect drawn last frame, {px, py (from the bottom), core px, field px, distance}. */
    private static final float[] LAST_NEAREST = new float[5];
    /** Dev check: the rectangle copied last frame {x0, y0, x1, y1} (pixels, from the bottom) and its area. */
    private static final int[] LAST_COPY = new int[4];
    private static int lastCopyPixels;
    /** Dev check: GL errors raised by the pass itself (after the depth blit) last time it drew. */
    private static int lastDrawErrors;

    private HologramScreenFx() {
    }

    public static float[] devLastNearest() {
        return LAST_NEAREST.clone();
    }

    public static int[] devLastCopy() {
        return LAST_COPY.clone();
    }

    public static int devLastCopyPixels() {
        return lastCopyPixels;
    }

    public static int devLastDrawErrors() {
        return lastDrawErrors;
    }

    /** One recorded effect: camera-relative world centre, radii in blocks, settings. */
    private record Fx(HologramLayer.Kind kind, int style, Vector3f centre, float core, float field, float strength,
                      float halo, int color, float twist, float phase, float time, float pulse, float alpha, float count, int shape,
                      @Nullable Vector3f axis, @Nullable Vector3f right, @Nullable Sky sky) {
    }

    private record Sky(float height, float clouds, float driftTime, float yaw, float mix,
                       @Nullable ResourceLocation start, @Nullable ResourceLocation end, @Nullable String mask) {
    }

    public static void registerShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "hologram_distort"), DefaultVertexFormat.POSITION),
                    s -> shader = s);
        } catch (Exception e) {
            // A broken shader must never stop the game from loading: the effects just stay off.
            shader = null;
            LOGGER.warn("Hologram screen effects shader failed to load; lens/ripple/haze layers are off", e);
        }
    }

    /** Why screen effects are off right now, or null when they draw. Shown as a one-line notice in the editor. */
    @Nullable
    public static String disabledReason() {
        boolean pack = devForceIris || dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
        if (pack && (devSwitchOff || !dev.watdafawx.foxstweaks.Config.hologramScreenFxWithShaders()))
            return "Screen effects are off while an Iris shader pack is on (setting: Hologram Screen Effects With Shader Packs).";
        if (shader == null)
            return "Screen effects are off: their shader did not load (see the log).";
        return null;
    }

    /** Called by the hologram pass: only effects recorded between these two calls belong to the world view. */
    static void beginCollect() {
        PENDING.clear();
        collecting = true;
    }

    static void endCollect() {
        collecting = false;
    }

    public static int devLastDrawn() {
        return lastDrawn;
    }

    /** Dev checks only: pins the animation clock so a timed effect (lightning) is caught at a known moment. */
    public static double devSeconds = Double.NaN;

    public static boolean devDepthOk() {
        return lastDepthOk;
    }

    /**
     * Records one effect layer. {@code pose} is the layer's full camera-relative transform (root, group, part, spin,
     * scale); the effect sits at its local (0, 0.5, 0) and its radii scale with it.
     */
    static void submit(HologramLayer layer, Matrix4f pose, double seconds, float spinDegrees, float alpha) {
        if (!collecting || alpha <= 0.01F)
            return;
        if (!Double.isNaN(devSeconds))
            seconds = devSeconds;
        Vector3f c = pose.transformPosition(new Vector3f(0.0F, 0.5F, 0.0F));
        Vector3f s = pose.getScale(TMP_SCALE);
        float scale = (s.x + s.y + s.z) / 3.0F;
        if (!(scale > 1.0E-4F) || !Float.isFinite(c.x + c.y + c.z))
            return;
        HologramLayer.Kind kind = layer.kind();
        if (kind == HologramLayer.Kind.SKYBOX) {
            submitSkybox(layer, pose, c, s, seconds, alpha);
            return;
        }
        HologramLens.Params p = PARAMS_CACHE.get(layer);
        if (p == null) {
            if (PARAMS_CACHE.size() >= 128)
                PARAMS_CACHE.clear();
            p = HologramLens.Params.of(layer);
            PARAMS_CACHE.put(layer, p);
        }
        float time = (float) ((seconds * p.speed()) % 3600.0);
        float phase = (float) ((seconds * p.rot()) % (Math.PI * 2000.0)) + (float) Math.toRadians(spinDegrees);
        boolean volume = HologramLens.volumetric(layer);
        Vector3f axis = volume ? pose.transformDirection(new Vector3f(0, -1, 0)).normalize() : null;
        Vector3f right = volume ? pose.transformDirection(new Vector3f(1, 0, 0)).normalize() : null;
        if (volume)
            right.fma(-axis.dot(right), axis).normalize();
        PENDING.add(new Fx(kind, p.style(), c, p.core() * scale, p.field() * scale, p.strength(),
                p.halo(), p.color(), Math.max(-1.0F, Math.min(1.0F, p.rot() * 0.25F)), phase, time, p.pulse(), alpha, p.count(), p.shape(), axis, right, null));
    }

    private static void submitSkybox(HologramLayer layer, Matrix4f pose, Vector3f centre, Vector3f scale,
                                     double seconds, float alpha) {
        var props = layer.props();
        boolean dome = "dome".equals(layer.id());
        float width = (dome ? HologramSkybox.DIAMETER : HologramSkybox.WIDTH).read(props) * scale.x * 0.5F;
        float height = HologramSkybox.HEIGHT.read(props) * scale.y * 0.5F;
        if (width <= 0.0001F || height <= 0.0001F)
            return;
        float startTime = HologramSkybox.START.read(props);
        float endTime = HologramSkybox.END.read(props);
        float span = (endTime - startTime + 24000.0F) % 24000.0F;
        var level = Minecraft.getInstance().level;
        float worldTime = level == null ? startTime : Math.floorMod(level.getDayTime(), 24000L);
        float time = worldTime;
        float blend;
        switch (props.getOrDefault("skyclock", "world")) {
            case "loop" -> {
                blend = (float) (0.5 - 0.5 * Math.cos(seconds * 2.0 * Math.PI / HologramSkybox.PERIOD.read(props)));
                time = startTime + span * blend;
            }
            default -> {
                if ("fixed".equals(props.get("skyclock")))
                    time = HologramSkybox.TIME.read(props);
                float elapsed = (time - startTime + 24000.0F) % 24000.0F;
                blend = span <= 0.0F ? 0.0F : elapsed <= span ? elapsed / span
                        : 1.0F - (elapsed - span) / (24000.0F - span);
            }
        }
        boolean generated = "generated".equals(props.get("skysource"));
        ResourceLocation start = generated ? null : panorama(props.get(HologramSkybox.PANORAMA));
        ResourceLocation end = generated ? null : panorama(props.get(HologramSkybox.END_PANORAMA));
        Sky sky = new Sky(height, HologramSkybox.CLOUDS.read(props),
                (float) (seconds * HologramSkybox.DRIFT.read(props) % 4096.0),
                (float) Math.toRadians(HologramSkybox.YAW.read(props)), blend, start, end,
                dome ? null : props.get(HologramSkyMask.KEY));
        Vector3f normal = pose.transformDirection(new Vector3f(0, 0, 1)).normalize();
        Vector3f right = pose.transformDirection(new Vector3f(1, 0, 0)).normalize();
        right.fma(-normal.dot(right), normal).normalize();
        PENDING.add(new Fx(layer.kind(), dome ? 1 : 0, centre, width,
                dome ? width : (float) Math.hypot(width, height), HologramSkybox.OPACITY.read(props),
                HologramSkybox.FEATHER.read(props), HologramLens.color(layer), 0, 0, time / 24000.0F, 0,
                alpha, 0, HologramLens.shapeIndex(layer), normal, right, sky));
    }

    @Nullable
    private static ResourceLocation panorama(@Nullable String hash) {
        return hash == null ? null : HologramAssets.texture(hash.trim(), 0.0);
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;
        if (HologramSkyCapture.captureFrame(event.getModelViewMatrix(), event.getProjectionMatrix())) {
            PENDING.clear();
            return;
        }
        lastDrawn = 0;
        lastDrawErrors = 0;
        if (PENDING.isEmpty())
            return;
        try {
            if (disabledReason() == null)
                draw(event.getModelViewMatrix(), event.getProjectionMatrix());
        } catch (Throwable t) {
            // Never take the frame down: log once and leave the picture as it is.
            if (!warned) {
                warned = true;
                LOGGER.warn("Hologram screen effects failed; skipping them", t);
            }
        } finally {
            PENDING.clear();
        }
    }

    private static void draw(Matrix4f view, Matrix4f proj) {
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        int w = main.width, h = main.height;
        if (w <= 0 || h <= 0 || shader == null)
            return;

        // Project each effect; keep the nearest MAX that touch the screen.
        record Placed(Fx fx, float px, float py, float corePx, float fieldPx, float dist) {
        }
        List<Placed> placed = new ArrayList<>(Math.min(PENDING.size(), MAX));
        Vector4f v = TMP_V4;
        float focal = proj.m11() * h * 0.5F;
        for (Fx fx : PENDING) {
            v.set(fx.centre(), 1.0F).mul(view);
            float dist = -v.z;
            if (fx.sky() != null && fx.style() == 1) {
                if (fx.centre().lengthSquared() < fx.field() * fx.field() && fx.strength() > 0.0F)
                    placed.add(new Placed(fx, w * 0.5F, h * 0.5F, 0, Math.max(w, h) * 0.5F, Math.max(0, dist)));
                continue;
            }
            if (fx.sky() != null && fx.style() == 0) {
                if (fx.strength() <= 0.0F)
                    continue;
                Vector3f normal = fx.axis();
                Vector3f right = fx.right();
                Vector3f up = normal.cross(right, new Vector3f()).normalize();
                float halfW = fx.core();
                float halfH = fx.sky().height();
                float minX = w, minY = h, maxX = 0, maxY = 0;
                boolean anyFront = false, anyNear = false;
                float nearestDist = Float.MAX_VALUE;
                for (int c = 0; c < 4; c++) {
                    float sx = (c & 1) == 0 ? -halfW : halfW;
                    float sy = (c & 2) == 0 ? -halfH : halfH;
                    Vector3f vc = view.transformPosition(new Vector3f(fx.centre()).fma(sx, right).fma(sy, up));
                    float d = -vc.z;
                    if (d > 0.05F)
                        anyFront = true;
                    if (d <= 0.25F)
                        anyNear = true;
                    nearestDist = Math.min(nearestDist, Math.max(0.0F, d));
                    if (!anyNear) {
                        v.set(vc.x, vc.y, vc.z, 1.0F).mul(proj);
                        float px = (v.x / v.w * 0.5F + 0.5F) * w;
                        float py = (v.y / v.w * 0.5F + 0.5F) * h;
                        minX = Math.min(px, minX);
                        minY = Math.min(py, minY);
                        maxX = Math.max(px, maxX);
                        maxY = Math.max(py, maxY);
                    }
                }
                if (!anyFront)
                    continue;
                if (anyNear) {
                    placed.add(new Placed(fx, w * 0.5F, h * 0.5F, 0.0F, Math.max(w, h) * 0.5F, nearestDist));
                } else if (maxX > 0 && minX < w && maxY > 0 && minY < h) {
                    placed.add(new Placed(fx, (minX + maxX) * 0.5F, (minY + maxY) * 0.5F, 0.0F,
                            Math.max(maxX - minX, maxY - minY) * 0.5F, nearestDist));
                }
                continue;
            }
            if (fx.axis() != null) {
                if (fx.strength() <= 0.0F)
                    continue;
                float halfReach = fx.sky() == null ? Math.min(32.0F, fx.field()) * 0.5F : 0.0F;
                float width = Math.clamp(fx.core(), 0.1F, 12.0F);
                float radius = fx.sky() == null ? (float) Math.sqrt(halfReach * halfReach + 2.0F * width * width) : fx.field();
                Vector3f mid = view.transformPosition(new Vector3f(fx.centre()).fma(halfReach, fx.axis()));
                if (-mid.z + radius <= 0.05F)
                    continue;
                if (-mid.z - radius <= 0.05F) {
                    placed.add(new Placed(fx, w * 0.5F, h * 0.5F, 0.0F, Math.max(w, h) * 0.5F, Math.max(0, -mid.z)));
                    continue;
                }
                float minX = w, minY = h, maxX = 0, maxY = 0;
                for (int corner = 0; corner < 8; corner++) {
                    v.set(mid.x + ((corner & 1) == 0 ? -radius : radius),
                            mid.y + ((corner & 2) == 0 ? -radius : radius),
                            mid.z + ((corner & 4) == 0 ? -radius : radius), 1.0F).mul(proj);
                    float px = (v.x / v.w * 0.5F + 0.5F) * w;
                    float py = (v.y / v.w * 0.5F + 0.5F) * h;
                    minX = Math.min(px, minX);
                    minY = Math.min(py, minY);
                    maxX = Math.max(px, maxX);
                    maxY = Math.max(py, maxY);
                }
                if (maxX > 0 && minX < w && maxY > 0 && minY < h)
                    placed.add(new Placed(fx, (minX + maxX) * 0.5F, (minY + maxY) * 0.5F, 0.0F,
                            Math.max(maxX - minX, maxY - minY) * 0.5F, -mid.z));
                continue;
            }
            // Inside or just behind the effect: the radius would blow up to the whole screen. Fade it out instead.
            float fade = smooth(fx.field() * 0.6F, fx.field() * 1.3F, dist);
            if (dist <= 0.05F || fade <= 0.01F)
                continue;
            v.mul(proj);
            if (v.w <= 1.0E-4F)
                continue;
            float px = (v.x / v.w * 0.5F + 0.5F) * w;
            float py = (v.y / v.w * 0.5F + 0.5F) * h;
            float fieldPx = fx.field() * focal / dist;
            if (fieldPx < 1.5F || px + fieldPx < 0 || px - fieldPx > w || py + fieldPx < 0 || py - fieldPx > h)
                continue;
            placed.add(new Placed(new Fx(fx.kind(), fx.style(), fx.centre(), fx.core(), fx.field(), fx.strength(), fx.halo(),
                    fx.color(), fx.twist(), fx.phase(), fx.time(), fx.pulse(), fx.alpha() * fade, fx.count(), fx.shape(), null, null, null),
                    px, py, fx.core() * focal / dist, fieldPx, dist));
        }
        if (placed.isEmpty())
            return;
        placed.sort(Comparator.comparingDouble(Placed::dist));
        if (placed.size() > MAX)
            placed.subList(MAX, placed.size()).clear();
        Placed first = placed.getFirst();
        LAST_NEAREST[0] = first.px();
        LAST_NEAREST[1] = first.py();
        LAST_NEAREST[2] = first.corePx();
        LAST_NEAREST[3] = first.fieldPx();
        LAST_NEAREST[4] = first.dist();

        // Only the rectangle the effects can read: each field plus as much again, since a lens folds in samples from
        // outside its own field (the shader clamps every sample into this rectangle).
        int cx0 = w, cy0 = h, cx1 = 0, cy1 = 0;
        for (Placed p : placed) {
            float r = p.fieldPx() * 2.0F + 4.0F;
            cx0 = Math.min(cx0, (int) Math.floor(p.px() - r));
            cy0 = Math.min(cy0, (int) Math.floor(p.py() - r));
            cx1 = Math.max(cx1, (int) Math.ceil(p.px() + r));
            cy1 = Math.max(cy1, (int) Math.ceil(p.py() + r));
        }
        cx0 = Math.max(0, cx0);
        cy0 = Math.max(0, cy0);
        cx1 = Math.min(w, cx1);
        cy1 = Math.min(h, cy1);
        if (cx1 <= cx0 || cy1 <= cy0)
            return;
        LAST_COPY[0] = cx0;
        LAST_COPY[1] = cy0;
        LAST_COPY[2] = cx1;
        LAST_COPY[3] = cy1;

        if (scratch == null) {
            scratch = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (scratch.width != w || scratch.height != h) {
            scratch.resize(w, h, Minecraft.ON_OSX);
        }

        // Whatever the pipeline (vanilla, Fabulous, an Iris pack) left bound and enabled is read from GL itself: the
        // GlStateManager caches can be stale when another renderer called GL directly.
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] prevViewport = PREV_VIEWPORT;
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        COLOR_MASK_BUF.clear();
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, COLOR_MASK_BUF);
        boolean prevColorR = COLOR_MASK_BUF.get(0) != 0;
        boolean prevColorG = COLOR_MASK_BUF.get(1) != 0;
        boolean prevColorB = COLOR_MASK_BUF.get(2) != 0;
        boolean prevColorA = COLOR_MASK_BUF.get(3) != 0;
        ShaderInstance prevShader = RenderSystem.getShader();

        try {
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                // drain stale errors so the check below only sees the depth blit
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratch.frameBufferId);
            GlStateManager._glBlitFrameBuffer(cx0, cy0, cx1, cy1, cx0, cy0, cx1, cy1, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            int colorErr = GL11.glGetError();
            GlStateManager._glBlitFrameBuffer(cx0, cy0, cx1, cy1, cx0, cy0, cx1, cy1, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
            int blitErr = GL11.glGetError();
            boolean depthOk = blitErr == GL11.GL_NO_ERROR;
            int copyErr = 0;
            if (!depthOk) {
                // A depth format mismatch (another mod changed the main target) fails the blit. A plain texture copy
                // converts between depth formats, so try that before giving up.
                while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    // drain
                }
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
                GlStateManager._bindTexture(scratch.getDepthTextureId());
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, cx0, cy0, cx0, cy0, cx1 - cx0, cy1 - cy0);
                copyErr = GL11.glGetError();
                GlStateManager._bindTexture(0);
                depthOk = copyErr == GL11.GL_NO_ERROR;
            }
            // Without depth the shader cannot tell a wall from the background, so draw nothing: an effect showing
            // through walls is worse than a missing one.
            lastDepthOk = depthOk;
            lastCopyPixels = (cx1 - cx0) * (cy1 - cy0);
            if (!depthOk) {
                if (!warnedDepth) {
                    warnedDepth = true;
                    LOGGER.warn("Hologram screen effects: the depth buffer could not be copied (colour blit error {}, depth blit error {}, depth copy error {}); skipping them so they never show through walls",
                            colorErr, blitErr, copyErr);
                }
                return;
            }
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._viewport(0, 0, w, h);

            ShaderInstance sh = shader;
            sh.setSampler("SceneColor", scratch.getColorTextureId());
            sh.setSampler("SceneDepth", scratch.getDepthTextureId());
            sh.safeGetUniform("ScreenSize").set((float) w, (float) h);
            sh.safeGetUniform("CopyRect").set((float) cx0, (float) cy0, (float) cx1, (float) cy1);
            sh.safeGetUniform("ProjAB").set(proj.m22(), proj.m32());
            sh.safeGetUniform("DepthOk").set(depthOk ? 1.0F : 0.0F);
            sh.safeGetUniform("LensCount").set(placed.size());
            if (placed.stream().anyMatch(p -> p.fx().axis() != null)) {
                sh.safeGetUniform("GodrayProjection").set(proj.m00(), proj.m11(), proj.m20(), proj.m21());
                sh.safeGetUniform("GodrayInverseView").set(new Matrix4f(view).invert());
                sh.safeGetUniform("InvViewProj").set(new Matrix4f(proj).mul(view).invert());
            }
            for (int i = 0; i < MAX; i++) {
                if (i >= placed.size()) {
                    sh.safeGetUniform(U_LENS_A[i]).set(0.0F, 0.0F, 0.0F, 0.0F);
                    continue;
                }
                Placed p = placed.get(i);
                Fx fx = p.fx();
                // Shader kind index: 0 lens ... 17 vhs, 18 godrays ... 24 bubble, 25 rift ... 32 hypercube, 33 slingring, 34 sparks.
                int kind = fx.kind().ordinal() - HologramLayer.Kind.LENS.ordinal();
                if (fx.sky() != null) {
                    Sky sky = fx.sky();
                    ResourceLocation start = sky.start() != null ? sky.start() : sky.end();
                    ResourceLocation end = sky.end() != null ? sky.end() : start;
                    if (start != null) {
                        sh.setSampler("SkyStart" + i, mc.getTextureManager().getTexture(start));
                        sh.setSampler("SkyEnd" + i, mc.getTextureManager().getTexture(end));
                    }
                    sh.safeGetUniform("SkyData" + i).set(sky.clouds(), sky.driftTime(), sky.yaw(), sky.mix());
                    sh.safeGetUniform(U_LENS_A[i]).set(fx.centre().x, fx.centre().y, fx.centre().z, fx.core());
                    sh.safeGetUniform(U_LENS_B[i]).set(sky.height(), fx.halo(), fx.time(), (float) (kind * 8 + fx.style()));
                    sh.safeGetUniform(U_LENS_C[i]).set((fx.color() >> 16 & 0xFF) / 255.0F, (fx.color() >> 8 & 0xFF) / 255.0F,
                            (fx.color() & 0xFF) / 255.0F, start == null ? -1.0F : i);
                    sh.safeGetUniform(U_LENS_D[i]).set(fx.axis().x, fx.axis().y, fx.axis().z, fx.strength() * fx.alpha());
                    int mask = sky.mask() == null ? -1 : HologramSkyMasks.texture(i, sky.mask());
                    if (mask >= 0)
                        sh.setSampler("SkyMasks", mask);
                    sh.safeGetUniform(U_LENS_E[i]).set(fx.right().x, fx.right().y, fx.right().z,
                            mask >= 0 ? 6.0F : (float) fx.shape());
                    continue;
                }
                if (fx.axis() != null) {
                    float width = Math.clamp(fx.core(), 0.1F, 12.0F);
                    float reach = Math.min(32.0F, fx.field());
                    sh.setSampler("GodrayShadow", HologramGodrays.shadowMap(i, fx.centre(), fx.axis(), fx.right(), width, reach, fx.style() == 4));
                    sh.safeGetUniform(U_LENS_A[i]).set(fx.centre().x, fx.centre().y, fx.centre().z, width);
                    sh.safeGetUniform(U_LENS_B[i]).set(fx.strength(), fx.halo(), p.dist(), (float) (kind * 8 + fx.style()));
                    sh.safeGetUniform(U_LENS_C[i]).set((fx.color() >> 16 & 0xFF) / 255.0F, (fx.color() >> 8 & 0xFF) / 255.0F,
                            (fx.color() & 0xFF) / 255.0F, (float) i);
                    sh.safeGetUniform(U_LENS_D[i]).set(fx.axis().x, fx.axis().y, fx.axis().z, reach);
                    sh.safeGetUniform(U_LENS_E[i]).set(fx.right().x, fx.right().y, fx.right().z, fx.alpha());
                    continue;
                }
                sh.safeGetUniform(U_LENS_A[i]).set(p.px(), p.py(), p.corePx(), p.fieldPx());
                sh.safeGetUniform(U_LENS_B[i]).set(fx.strength(), fx.halo(), p.dist(), (float) (kind * 8 + fx.style()));
                sh.safeGetUniform(U_LENS_C[i]).set((fx.color() >> 16 & 0xFF) / 255.0F, (fx.color() >> 8 & 0xFF) / 255.0F,
                        (fx.color() & 0xFF) / 255.0F, fx.phase());
                sh.safeGetUniform(U_LENS_D[i]).set(fx.time(), fx.pulse(), fx.alpha(), fx.field());
                sh.safeGetUniform(U_LENS_E[i]).set(fx.twist(), fx.count(), (float) fx.shape(), 0.0F);
            }

            // Through RenderSystem (keeps its caches right) and raw GL (a stale cache would skip the call).
            RenderSystem.disableDepthTest();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            RenderSystem.depthMask(false);
            GL11.glDepthMask(false);
            RenderSystem.disableBlend();
            GL11.glDisable(GL11.GL_BLEND);
            RenderSystem.disableCull();
            GL11.glDisable(GL11.GL_CULL_FACE);
            RenderSystem.colorMask(true, true, true, true);
            GL11.glColorMask(true, true, true, true);
            RenderSystem.setShader(() -> sh);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            for (Placed p : placed) {
                // One quad over the effect's square on screen, in NDC (the vertex shader takes positions as they are).
                float r = p.fieldPx() + 2.0F;
                float x0 = Math.max(-1.0F, (p.px() - r) / w * 2.0F - 1.0F), x1 = Math.min(1.0F, (p.px() + r) / w * 2.0F - 1.0F);
                float y0 = Math.max(-1.0F, (p.py() - r) / h * 2.0F - 1.0F), y1 = Math.min(1.0F, (p.py() + r) / h * 2.0F - 1.0F);
                b.addVertex(x0, y0, 0.0F);
                b.addVertex(x1, y0, 0.0F);
                b.addVertex(x1, y1, 0.0F);
                b.addVertex(x0, y1, 0.0F);
            }
            BufferUploader.drawWithShader(b.buildOrThrow());
            lastDrawn = placed.size();
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            GlStateManager._viewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
            if (prevDepthTest)
                RenderSystem.enableDepthTest();
            else
                RenderSystem.disableDepthTest();
            RenderSystem.depthMask(prevDepthMask);
            if (prevBlend)
                RenderSystem.enableBlend();
            else
                RenderSystem.disableBlend();
            if (prevCull)
                RenderSystem.enableCull();
            else
                RenderSystem.disableCull();
            RenderSystem.colorMask(prevColorR, prevColorG, prevColorB, prevColorA);
            if (prevShader != null)
                RenderSystem.setShader(() -> prevShader);
            int errors = 0;
            while (GL11.glGetError() != GL11.GL_NO_ERROR && errors < 100)
                errors++;
            lastDrawErrors = errors;
        }
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.max(0.0F, Math.min(1.0F, (x - a) / (b - a)));
        return t * t * (3.0F - 2.0F * t);
    }
}
