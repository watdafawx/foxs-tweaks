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
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLight;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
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
 * FAKE hologram light: a coloured glow on the surfaces around a part, drawn on the client only. Nothing in the world
 * changes, so mobs spawn exactly as before.
 *
 * <p>It is a deferred point light done after the world: at {@code AFTER_LEVEL} (the same stage and the same Iris rules
 * as {@link HologramScreenFx}) the depth buffer is copied, the shader rebuilds each pixel's position and surface
 * normal from it and adds colour by distance and facing with blend ONE, ONE. Because it is a post pass it works with
 * Sodium (which only replaces how chunks are drawn) and with Iris, where it lights the pack's finished picture rather
 * than taking part in the pack's own lighting (no shadows, no bloom from it); it shares the
 * {@code hologramScreenFxWithShaders} switch. The nearest {@link #MAX} lights count. It is a glow on what you see, not
 * light: it does not pass through the hologram's own surroundings, is stopped by walls ({@link HologramLightField}: a flood fill through
 * non-opaque blocks, sampled by the shader), and does not change the game's light level.
 */
public final class HologramLightFx {
    public static final int MAX = 8;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** One recorded light: world (pose) centre, radius in blocks, colour, strength, animation ordinal and phase. */
    private record Light(Vector3f centre, float radius, int color, float strength, int anim, float phase) {
    }

    private static final List<Light> PENDING = new ArrayList<>();
    private static boolean collecting;
    @Nullable
    private static ShaderInstance shader;
    @Nullable
    private static TextureTarget scratch;
    private static boolean warned;

    /** Dev check: act as if an Iris pack were on / the shader-pack switch were off. */
    public static boolean devForceIris;
    public static boolean devSwitchOff;
    /** Dev check: lights ignore walls (the old behaviour), for an A/B frame. */
    public static boolean devOcclusionOff;
    /** Dev check: skip the whole pass, for a no-light baseline frame. */
    public static boolean devSkipDraw;
    private static int devDraws;
    private static final double[] WX = new double[MAX], WY = new double[MAX], WZ = new double[MAX];
    private static final float[] WR = new float[MAX];
    private static final int[] SLOT = new int[MAX];
    private static int lastDrawn;
    private static int lastDrawErrors;

    private HologramLightFx() {
    }

    public static int devLastDrawn() {
        return lastDrawn;
    }

    /** Passes that touched GL (depth copy + draw) since start: stays put while no fake light is on screen. */
    public static int devDraws() {
        return devDraws;
    }

    public static int devFieldRebuilds() {
        return HologramLightField.devRebuilds;
    }

    public static int devFieldUploads() {
        return HologramLightField.devUploads;
    }

    public static int devFieldCells() {
        return HologramLightField.devLastBuildCells;
    }

    public static long devFieldNanos() {
        return HologramLightField.devLastBuildNanos;
    }

    public static int devFieldQ(int x, int y, int z) {
        return HologramLightField.devQ(x, y, z);
    }

    public static boolean devFieldBroken() {
        return HologramLightField.isBroken();
    }

    public static int devLastDrawErrors() {
        return lastDrawErrors;
    }

    public static void registerShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "hologram_light"), DefaultVertexFormat.POSITION),
                    s -> shader = s);
        } catch (Exception e) {
            shader = null;
            LOGGER.warn("Hologram fake light shader failed to load; fake lights are off", e);
        }
    }

    /** Why fake lights are off right now, or null when they draw. Shown as a notice in the Creator. */
    @Nullable
    public static String disabledReason() {
        if (!Config.hologramFakeLights())
            return "Fake lights are off (setting: Hologram Fake Lights).";
        boolean pack = devForceIris || dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
        if (pack && (devSwitchOff || !Config.hologramScreenFxWithShaders()))
            return "Fake lights are off while an Iris shader pack is on (setting: Hologram Screen Effects With Shader Packs).";
        if (shader == null)
            return "Fake lights are off: their shader did not load (see the log).";
        return null;
    }

    static void beginCollect() {
        PENDING.clear();
        collecting = true;
    }

    static void endCollect() {
        collecting = false;
    }

    /** Records one FAKE light. {@code pose} is the part's camera-relative transform; the light sits at its centre height. */
    static void submit(HologramLayer layer, Matrix4f pose, float alpha, float seconds) {
        if (!collecting || alpha <= 0.01F)
            return;
        Vector3f c = pose.transformPosition(new Vector3f(0.0F, HologramLight.centreY(layer), 0.0F));
        Vector3f s = pose.getScale(new Vector3f());
        float scale = (s.x + s.y + s.z) / 3.0F;
        float level = HologramLight.level(layer);
        if (!(scale > 1.0E-4F) || !Float.isFinite(c.x + c.y + c.z) || level <= 0.0F)
            return;
        HologramLight.Anim anim = HologramLight.anim(layer);
        float phase = anim == HologramLight.Anim.NONE ? 0.0F : seconds * HologramLight.speed(layer) * 1.4F;
        PENDING.add(new Light(c, HologramLight.radius(layer) * scale, HologramLight.color(layer),
                level / 15.0F * 1.4F * alpha, anim.ordinal(), phase));
    }

    /** Creator live preview for a NORMAL (real) light part before Done places the real minecraft:light block. */
    static void submitNormalPreview(HologramLayer layer, Matrix4f pose) {
        if (!collecting)
            return;
        Vector3f c = pose.transformPosition(new Vector3f(0.0F, HologramLight.centreY(layer), 0.0F));
        float level = HologramLight.level(layer);
        if (!Float.isFinite(c.x + c.y + c.z) || level <= 0.0F)
            return;
        PENDING.add(new Light(c, Math.max(1.0F, level + 1.0F), 0xFFF4DC, level / 15.0F * 1.1F, 0, 0.0F));
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL)
            return;
        lastDrawn = 0;
        lastDrawErrors = 0;
        if (PENDING.isEmpty())
            return;
        if (devSkipDraw) {
            PENDING.clear();
            return;
        }
        try {
            if (disabledReason() == null)
                draw(event.getModelViewMatrix(), event.getProjectionMatrix());
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOGGER.warn("Hologram fake lights failed; skipping them", t);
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

        record Placed(Vector3f viewPos, Light light, float dist) {
        }
        List<Placed> placed = new ArrayList<>();
        Vector4f v = new Vector4f();
        for (Light l : PENDING) {
            v.set(l.centre(), 1.0F).mul(view);
            float dist = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
            if (dist - l.radius() > 160.0F)
                continue; // far away: never visible as a glow
            placed.add(new Placed(new Vector3f(v.x, v.y, v.z), l, dist));
        }
        if (placed.isEmpty())
            return;
        placed.sort(Comparator.comparingDouble(Placed::dist));
        if (placed.size() > MAX)
            placed.subList(MAX, placed.size()).clear();

        // Occlusion fields first (CPU flood fill + texture upload, only when a light moved or a block changed).
        ClientLevel level = mc.level;
        int n = placed.size();
        for (int i = 0; i < n; i++)
            SLOT[i] = -1;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        if (level != null && !devOcclusionOff) {
            for (int i = 0; i < n; i++) {
                Vector3f c = placed.get(i).light().centre();
                WX[i] = cam.x + c.x;
                WY[i] = cam.y + c.y;
                WZ[i] = cam.z + c.z;
                WR[i] = placed.get(i).light().radius();
            }
            HologramLightField.prepare(level, n, WX, WY, WZ, WR, SLOT);
        }

        if (scratch == null) {
            scratch = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (scratch.width != w || scratch.height != h) {
            scratch.resize(w, h, Minecraft.ON_OSX);
        }

        // Read every binding and flag back from GL first and restore it after, like HologramScreenFx.
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] prevViewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, prevViewport);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int prevSrcRgb = GL11.glGetInteger(GL14Const.BLEND_SRC_RGB), prevDstRgb = GL11.glGetInteger(GL14Const.BLEND_DST_RGB);
        int prevSrcA = GL11.glGetInteger(GL14Const.BLEND_SRC_ALPHA), prevDstA = GL11.glGetInteger(GL14Const.BLEND_DST_ALPHA);
        java.nio.ByteBuffer mask = org.lwjgl.BufferUtils.createByteBuffer(16);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
        boolean[] prevColorMask = { mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0 };
        ShaderInstance prevShader = RenderSystem.getShader();

        try {
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                // drain stale errors
            }
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scratch.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
            boolean depthOk = GL11.glGetError() == GL11.GL_NO_ERROR;
            if (!depthOk) {
                while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    // drain
                }
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
                GlStateManager._bindTexture(scratch.getDepthTextureId());
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
                depthOk = GL11.glGetError() == GL11.GL_NO_ERROR;
                GlStateManager._bindTexture(0);
            }
            if (!depthOk)
                return; // no depth, no way to tell a wall from the background: draw nothing
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._viewport(0, 0, w, h);

            ShaderInstance sh = shader;
            sh.setSampler("SceneDepth", scratch.getDepthTextureId());
            sh.setSampler("FieldTex", HologramLightField.atlasTexture() == 0 ? -1 : HologramLightField.atlasTexture());
            sh.safeGetUniform("ViewMat").set(view);
            sh.safeGetUniform("ScreenSize").set((float) w, (float) h);
            sh.safeGetUniform("ProjInfo").set(proj.m00(), proj.m11(), proj.m22(), proj.m32());
            sh.safeGetUniform("LightCount").set(placed.size());
            for (int i = 0; i < MAX; i++) {
                if (i >= placed.size()) {
                    sh.safeGetUniform("LightA" + i).set(0.0F, 0.0F, 0.0F, 0.0F);
                    sh.safeGetUniform("LightB" + i).set(0.0F, 0.0F, 0.0F, 0.0F);
                    sh.safeGetUniform("LightC" + i).set(0.0F, 0.0F, 0.0F, -1.0F);
                    sh.safeGetUniform("LightD" + i).set(0.0F, 0.0F, 0.0F, 0.0F);
                    continue;
                }
                Placed p = placed.get(i);
                int c = p.light().color();
                sh.safeGetUniform("LightA" + i).set(p.viewPos().x, p.viewPos().y, p.viewPos().z, p.light().radius());
                sh.safeGetUniform("LightB" + i).set((c >> 16 & 0xFF) / 255.0F, (c >> 8 & 0xFF) / 255.0F,
                        (c & 0xFF) / 255.0F, p.light().strength());
                int slot = SLOT[i];
                if (slot >= 0)
                    sh.safeGetUniform("LightC" + i).set((float) (HologramLightField.minX(slot) - cam.x),
                            (float) (HologramLightField.minY(slot) - cam.y), (float) (HologramLightField.minZ(slot) - cam.z),
                            (float) slot);
                else
                    sh.safeGetUniform("LightC" + i).set(0.0F, 0.0F, 0.0F, -1.0F);
                sh.safeGetUniform("LightD" + i).set((float) p.light().anim(), p.light().phase(), 0.0F, 0.0F);
            }

            RenderSystem.disableDepthTest();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            RenderSystem.depthMask(false);
            GL11.glDepthMask(false);
            RenderSystem.disableCull();
            GL11.glDisable(GL11.GL_CULL_FACE);
            RenderSystem.colorMask(true, true, true, false);
            GL11.glColorMask(true, true, true, false);
            // Additive: the glow is added to the finished picture.
            RenderSystem.enableBlend();
            GL11.glEnable(GL11.GL_BLEND);
            RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
            RenderSystem.setShader(() -> sh);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            b.addVertex(-1.0F, -1.0F, 0.0F);
            b.addVertex(1.0F, -1.0F, 0.0F);
            b.addVertex(1.0F, 1.0F, 0.0F);
            b.addVertex(-1.0F, 1.0F, 0.0F);
            BufferUploader.drawWithShader(b.buildOrThrow());
            lastDrawn = placed.size();
            devDraws++;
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
            GL14Blend.restore(prevSrcRgb, prevDstRgb, prevSrcA, prevDstA);
            if (prevCull)
                RenderSystem.enableCull();
            else
                RenderSystem.disableCull();
            RenderSystem.colorMask(prevColorMask[0], prevColorMask[1], prevColorMask[2], prevColorMask[3]);
            if (prevShader != null)
                RenderSystem.setShader(() -> prevShader);
            int errors = 0;
            while (GL11.glGetError() != GL11.GL_NO_ERROR && errors < 100)
                errors++;
            lastDrawErrors = errors;
        }
    }

    /** GL14 blend-state enums, kept here so the imports stay small. */
    private static final class GL14Const {
        static final int BLEND_SRC_RGB = 0x80C9, BLEND_DST_RGB = 0x80C8, BLEND_SRC_ALPHA = 0x80CB, BLEND_DST_ALPHA = 0x80CA;
    }

    private static final class GL14Blend {
        static void restore(int srcRgb, int dstRgb, int srcA, int dstA) {
            // Raw GL and the RenderSystem cache both: a stale cache would skip the call.
            org.lwjgl.opengl.GL14.glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcA, dstA);
        }
    }
}
