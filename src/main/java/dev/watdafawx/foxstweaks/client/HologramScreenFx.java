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
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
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
 * Screen-space post effects for {@link HologramLayer.Kind#LENS}, {@link HologramLayer.Kind#RIPPLE} and
 * {@link HologramLayer.Kind#HAZE} layers.
 *
 * <p>The hologram pass only records where each effect is ({@link #submit}); nothing is drawn into the world. At
 * {@code AFTER_LEVEL} (after the Fabulous composite, before the hand) the main colour and depth are copied into a
 * scratch target and one fullscreen-shader quad per effect reads them back, bent, into the main target. Each quad
 * evaluates every effect, so overlapping effects write the same pixel twice with the same value.
 *
 * <p>Depth: pixels whose geometry is in front of an effect are left alone, and a bent sample that lands on such
 * geometry falls back to the unbent pixel, so nothing in front of a lens gets smeared into it.
 *
 * <p>Off while an Iris shader pack renders the world: packs replace the main target and their own composite runs after
 * this stage, so the effect would be overwritten or read the wrong buffer. The shader is original GLSL
 * ({@code assets/foxstweaks/shaders/core/hologram_distort.*}).
 */
public final class HologramScreenFx {
    public static final int MAX = 4;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private static final List<Fx> PENDING = new ArrayList<>();
    private static boolean collecting;
    @Nullable
    private static ShaderInstance shader;
    @Nullable
    private static TextureTarget scratch;
    private static boolean warned;

    /** Dev check: act as if an Iris shader pack were on. */
    public static boolean devForceIris;
    /** Dev check only: draw even while an Iris pack is on, to see whether a pack could take the pass. */
    public static boolean devIgnoreIris;
    /** Dev check: number of effects drawn last frame, and whether the depth copy worked. */
    private static int lastDrawn;
    private static boolean lastDepthOk = true;
    /** Dev check: the nearest effect drawn last frame, {px, py (from the bottom), core px, field px, distance}. */
    private static final float[] LAST_NEAREST = new float[5];

    private HologramScreenFx() {
    }

    public static float[] devLastNearest() {
        return LAST_NEAREST.clone();
    }

    /** One recorded effect: camera-relative world centre, radii in blocks, settings. */
    private record Fx(HologramLayer.Kind kind, int style, Vector3f centre, float core, float field, float strength,
                      float halo, int color, float twist, float phase, float time, float pulse, float alpha) {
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
        if (devForceIris || !devIgnoreIris && dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive())
            return "Screen effects are off while an Iris shader pack is on.";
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
        Vector3f c = pose.transformPosition(new Vector3f(0.0F, 0.5F, 0.0F));
        Vector3f s = pose.getScale(new Vector3f());
        float scale = (s.x + s.y + s.z) / 3.0F;
        if (!(scale > 1.0E-4F) || !Float.isFinite(c.x + c.y + c.z))
            return;
        HologramLayer.Kind kind = layer.kind();
        int style = Math.max(0, HologramLens.styles(kind).indexOf(layer.id()));
        float speed = HologramLens.get(layer, HologramLens.SPEED);
        float rot = HologramLens.get(layer, HologramLens.ROT);
        float time = (float) ((seconds * speed) % 3600.0);
        float phase = (float) ((seconds * rot) % (Math.PI * 2000.0)) + (float) Math.toRadians(spinDegrees);
        PENDING.add(new Fx(kind, style, c, HologramLens.get(layer, HologramLens.CORE) * scale,
                HologramLens.field(layer) * scale, HologramLens.get(layer, HologramLens.STRENGTH),
                HologramLens.get(layer, HologramLens.HALO), HologramLens.color(layer),
                Math.max(-1.0F, Math.min(1.0F, rot * 0.25F)), phase, time, HologramLens.get(layer, HologramLens.PULSE), alpha));
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;
        lastDrawn = 0;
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
        List<Placed> placed = new ArrayList<>();
        Vector4f v = new Vector4f();
        float focal = proj.m11() * h * 0.5F;
        for (Fx fx : PENDING) {
            v.set(fx.centre(), 1.0F).mul(view);
            float dist = -v.z;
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
                    fx.color(), fx.twist(), fx.phase(), fx.time(), fx.pulse(), fx.alpha() * fade),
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

        // Copy the frame (colour + depth) so the shader can read it while writing the main target.
        if (scratch == null) {
            scratch = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (scratch.width != w || scratch.height != h) {
            scratch.resize(w, h, Minecraft.ON_OSX);
        }
        if (main.isStencilEnabled() && !scratch.isStencilEnabled())
            scratch.enableStencil();
        while (GL11.glGetError() != GL11.GL_NO_ERROR) {
            // drain stale errors so the check below only sees the depth blit
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratch.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        // A depth format mismatch (another mod changed the main target) fails only the depth copy: the effects
        // then ignore occlusion instead of reading garbage.
        boolean depthOk = GL11.glGetError() == GL11.GL_NO_ERROR;
        lastDepthOk = depthOk;
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        main.bindWrite(false);

        ShaderInstance sh = shader;
        sh.setSampler("SceneColor", scratch.getColorTextureId());
        sh.setSampler("SceneDepth", scratch.getDepthTextureId());
        sh.safeGetUniform("ScreenSize").set((float) w, (float) h);
        sh.safeGetUniform("ProjAB").set(proj.m22(), proj.m32());
        sh.safeGetUniform("DepthOk").set(depthOk ? 1.0F : 0.0F);
        sh.safeGetUniform("LensCount").set(placed.size());
        for (int i = 0; i < MAX; i++) {
            if (i >= placed.size()) {
                sh.safeGetUniform("LensA" + i).set(0.0F, 0.0F, 0.0F, 0.0F);
                continue;
            }
            Placed p = placed.get(i);
            Fx fx = p.fx();
            int kind = fx.kind() == HologramLayer.Kind.RIPPLE ? 1 : fx.kind() == HologramLayer.Kind.HAZE ? 2 : 0;
            sh.safeGetUniform("LensA" + i).set(p.px(), p.py(), p.corePx(), p.fieldPx());
            sh.safeGetUniform("LensB" + i).set(fx.strength(), fx.halo(), p.dist(), (float) (kind * 4 + fx.style()));
            sh.safeGetUniform("LensC" + i).set((fx.color() >> 16 & 0xFF) / 255.0F, (fx.color() >> 8 & 0xFF) / 255.0F,
                    (fx.color() & 0xFF) / 255.0F, fx.phase());
            sh.safeGetUniform("LensD" + i).set(fx.time(), fx.pulse(), fx.alpha(), fx.field());
            sh.safeGetUniform("LensE" + i).set(fx.twist(), 0.0F, 0.0F, 0.0F);
        }

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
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
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        lastDrawn = placed.size();
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.max(0.0F, Math.min(1.0F, (x - a) / (b - a)));
        return t * t * (3.0F - 2.0F * t);
    }
}
