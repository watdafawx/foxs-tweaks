package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Drawing for the generated layer kinds: generated particles
 * ({@link HologramLayer.Kind#FX}) and magic circles ({@link HologramLayer.Kind#CIRCLE}). Neither needs an asset
 * or a block: particles are a pure function of time (so the timeline
 * and a paused editor scrub them like everything else), and a circle is painted once into a few textures that then
 * only rotate. Settings are plain string props, read with defaults, so a bad value never breaks a hologram.
 */
public final class HologramProcedural {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    static final ResourceLocation GLOW = ResourceLocation.fromNamespaceAndPath("foxstweaks", "proc/glow");
    private static boolean glowReady;

    private HologramProcedural() {
    }

    // ------------------------------------------------------------------ props

    static float num(HologramLayer layer, String key, float def, float min, float max) {
        String v = layer.props().get(key);
        if (v == null)
            return def;
        try {
            return Mth.clamp(Float.parseFloat(v.trim()), min, max);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static int rgb(HologramLayer layer, String key, int def) {
        String v = layer.props().get(key);
        if (v == null)
            return def;
        try {
            String s = v.trim();
            if (s.startsWith("#"))
                s = s.substring(1);
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float hash(int a, int b) {
        long h = a * 0x9E3779B97F4A7C15L + b * 0xBF58476D1CE4E5B9L + 0x94D049BB133111EBL;
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 40) / (float) (1L << 24);
    }

    // ------------------------------------------------------------------ particles

    static void ensureGlow() {
        if (glowReady)
            return;
        glowReady = true;
        int s = 64;
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, s, s, false);
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                float d = (float) Math.hypot((x + 0.5F) / s * 2.0F - 1.0F, (y + 0.5F) / s * 2.0F - 1.0F);
                float a = Mth.clamp(1.0F - d, 0.0F, 1.0F);
                a = a * a * (0.35F + 0.65F * a); // hot core, soft halo
                int al = (int) (a * 255.0F);
                img.setPixelRGBA(x, y, al << 24 | 0xFFFFFF);
            }
        }
        Minecraft.getInstance().getTextureManager().register(GLOW, new DynamicTexture(img));
    }

    private static final int STYLE_VORTEX = 0, STYLE_FOUNTAIN = 1, STYLE_HELIX = 2, STYLE_GALAXY = 3,
            STYLE_BURST = 4, STYLE_RAIN = 5, STYLE_ORB = 6;

    private record FxCfg(int style, int count, float radius, float height, float size, float speed, int seed,
                         int c1r, int c1g, int c1b, int c2r, int c2g, int c2b) {
        static FxCfg of(HologramLayer layer) {
            int st = switch (layer.id()) {
                case "fountain" -> STYLE_FOUNTAIN;
                case "helix" -> STYLE_HELIX;
                case "galaxy" -> STYLE_GALAXY;
                case "burst" -> STYLE_BURST;
                case "rain" -> STYLE_RAIN;
                case "orb" -> STYLE_ORB;
                default -> STYLE_VORTEX;
            };
            int c1 = rgb(layer, "color", 0xFF9A3C);
            int c2 = rgb(layer, "color2", 0xFF3CF0);
            return new FxCfg(st,
                    (int) num(layer, "count", 260, 8, 800),
                    num(layer, "radius", 1.0F, 0.1F, 8.0F),
                    num(layer, "height", 2.0F, 0.1F, 12.0F),
                    num(layer, "size", 0.17F, 0.01F, 1.0F),
                    num(layer, "speed", 1.0F, 0.05F, 8.0F),
                    (int) num(layer, "seed", 1, 0, 9999),
                    c1 >> 16 & 255, c1 >> 8 & 255, c1 & 255,
                    c2 >> 16 & 255, c2 >> 8 & 255, c2 & 255);
        }
    }

    private record CircleCfg(String key, float half, float spinMul, float glow) {
        static CircleCfg of(HologramLayer layer) {
            int seed = (int) num(layer, "seed", 1, 0, 9999);
            int c1 = rgb(layer, "color", 0x7FD6FF);
            int c2 = rgb(layer, "color2", 0xC48CFF);
            float width = num(layer, "size", 5.0F, 0.5F, 32.0F);
            float spinMul = num(layer, "spin", 1.0F, 0.0F, 8.0F);
            float glow = num(layer, "glow", 1.0F, 0.2F, 1.0F);
            return new CircleCfg(layer.id() + ":" + seed + ":" + c1 + ":" + c2, width * 0.5F / PAD, spinMul, glow);
        }
    }

    private static final Map<HologramLayer, FxCfg> FX_CACHE = new java.util.IdentityHashMap<>();
    private static final Map<HologramLayer, CircleCfg> CIRCLE_CFG_CACHE = new java.util.IdentityHashMap<>();
    private static final Matrix3f TMP_INV = new Matrix3f();
    private static final Vector3f TMP_RIGHT = new Vector3f();
    private static final Vector3f TMP_UP = new Vector3f();
    private static final Vector3f TMP_NRM = new Vector3f();
    private static final float[] TMP_OUT = new float[5];
    private static final float[] CIRCLE_DPS = { -9.0F, 16.0F, -30.0F };
    private static final org.joml.Quaternionf TMP_QUAT = new org.joml.Quaternionf();

    static void clearLayerCache() {
        FX_CACHE.clear();
        CIRCLE_CFG_CACHE.clear();
    }

    private static FxCfg fxCfg(HologramLayer layer) {
        FxCfg c = FX_CACHE.get(layer);
        if (c == null) {
            if (FX_CACHE.size() >= 256)
                FX_CACHE.clear();
            c = FxCfg.of(layer);
            FX_CACHE.put(layer, c);
        }
        return c;
    }

    private static CircleCfg circleCfg(HologramLayer layer) {
        CircleCfg c = CIRCLE_CFG_CACHE.get(layer);
        if (c == null) {
            if (CIRCLE_CFG_CACHE.size() >= 256)
                CIRCLE_CFG_CACHE.clear();
            c = CircleCfg.of(layer);
            CIRCLE_CFG_CACHE.put(layer, c);
        }
        return c;
    }

    private static void drawFx(PoseStack pose, MultiBufferSource out, HologramLayer layer, double seconds) {
        ensureGlow();
        FxCfg cfg = fxCfg(layer);
        int style = cfg.style();
        int count = cfg.count();
        float radius = cfg.radius();
        float height = cfg.height();
        float size = cfg.size();
        float speed = cfg.speed();
        int seed = cfg.seed();
        int c1r = cfg.c1r(), c1g = cfg.c1g(), c1b = cfg.c1b();
        int c2r = cfg.c2r(), c2g = cfg.c2g(), c2b = cfg.c2b();
        float t = (float) seconds;

        Camera cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        PoseStack.Pose p = pose.last();
        Matrix3f inv = TMP_INV.set(p.pose()).invert();
        Vector3f right = TMP_RIGHT.set(cam.getLeftVector()).negate();
        Vector3f up = TMP_UP.set(cam.getUpVector());
        inv.transform(right);
        inv.transform(up);
        // Constant (0, 1, 0) normal transformed once per layer instead of 4 * count times.
        Vector3f nrm = p.transformNormal(0.0F, 1.0F, 0.0F, TMP_NRM);
        float nx = nrm.x, ny = nrm.y, nz = nrm.z;

        VertexConsumer vc = out.getBuffer(RenderType.entityTranslucentEmissive(GLOW));
        float[] o = TMP_OUT;
        // Hoist loop-invariant burst terms.
        float burstU = 0.0F, burstRad = 0.0F, burstFall = 0.0F, burstAlpha = 0.0F;
        if (style == STYLE_BURST) {
            burstU = fract(t * speed / 3.0F);
            float invU = 1.0F - burstU;
            burstRad = radius * (1.0F - invU * invU * invU);
            burstFall = burstU * burstU * 0.5F * radius;
            burstAlpha = invU * (float) Math.sqrt(invU);
        }
        float tau = Mth.TWO_PI;
        for (int i = 0; i < count; i++) {
            float r1 = hash(i, seed), r2 = hash(i, seed + 7919), r3 = hash(i, seed + 104729);
            switch (style) {
                case STYLE_FOUNTAIN -> {
                    float u = fract(t * speed / 2.2F + r1);
                    float a = r2 * tau;
                    float hs = radius * (0.25F + 0.75F * r3) * u * 1.4F;
                    o[0] = Mth.cos(a) * hs;
                    o[1] = height * 4.0F * u * (1.0F - u);
                    o[2] = Mth.sin(a) * hs;
                    o[3] = 1.0F - u * u;
                    o[4] = u;
                }
                case STYLE_HELIX -> {
                    float along = hash(i / 2, 31);
                    float ang = along * 8.0F * Mth.PI + t * speed * 1.4F + (i & 1) * Mth.PI;
                    o[0] = Mth.cos(ang) * radius;
                    o[1] = along * height;
                    o[2] = Mth.sin(ang) * radius;
                    o[3] = 0.55F + 0.45F * Mth.sin(t * 2.0F + i);
                    o[4] = along;
                }
                case STYLE_GALAXY -> {
                    float norm = (float) Math.sqrt(r1);
                    float rr = radius * norm;
                    float ang = (i % 3) * (tau / 3.0F) + norm * 3.2F + t * speed * 0.6F / (0.35F + norm);
                    o[0] = Mth.cos(ang) * rr;
                    o[1] = height * 0.5F + (r2 - 0.5F) * 0.3F * (1.0F - norm);
                    o[2] = Mth.sin(ang) * rr;
                    o[3] = 0.35F + 0.65F * (1.0F - norm * 0.6F);
                    o[4] = norm;
                }
                case STYLE_BURST -> {
                    float theta = r1 * tau;
                    float cosPhi = 2.0F * r2 - 1.0F;
                    float sinPhi = (float) Math.sqrt(Math.max(0.0F, 1.0F - cosPhi * cosPhi));
                    float d = burstRad * (0.4F + 0.6F * r3);
                    float hRad = sinPhi * d;
                    o[0] = Mth.cos(theta) * hRad;
                    o[1] = height * 0.5F + cosPhi * d - burstFall;
                    o[2] = Mth.sin(theta) * hRad;
                    o[3] = burstAlpha;
                    o[4] = burstU;
                }
                case STYLE_RAIN -> {
                    float u = fract(t * speed / 1.6F + r1);
                    float a = r2 * tau;
                    float rr = radius * (float) Math.sqrt(r3);
                    o[0] = Mth.cos(a) * rr;
                    o[1] = height * (1.0F - u);
                    o[2] = Mth.sin(a) * rr;
                    o[3] = Mth.clamp(u * 6.0F, 0.0F, 1.0F) * Mth.clamp((1.0F - u) * 6.0F, 0.0F, 1.0F) * 0.8F;
                    o[4] = r3;
                }
                case STYLE_ORB -> {
                    float theta = r1 * tau + t * speed * 0.4F;
                    float cosPhi = 2.0F * r2 - 1.0F;
                    float sinPhi = (float) Math.sqrt(Math.max(0.0F, 1.0F - cosPhi * cosPhi));
                    float rr = radius * (0.92F + 0.08F * Mth.sin(t * 2.0F + i));
                    float hRad = sinPhi * rr;
                    o[0] = Mth.cos(theta) * hRad;
                    o[1] = height * 0.5F + cosPhi * rr;
                    o[2] = Mth.sin(theta) * hRad;
                    o[3] = 0.45F + 0.55F * Mth.sin(t * 3.0F + i * 1.7F);
                    o[4] = r3;
                }
                default -> { // vortex
                    float u = fract(t * speed / 4.0F + r1);
                    float ang = r2 * tau + u * 3.0F * Mth.PI * (1.0F + r3 * 0.4F);
                    float rr = radius * (0.15F + 0.85F * u);
                    o[0] = Mth.cos(ang) * rr;
                    o[1] = u * height;
                    o[2] = Mth.sin(ang) * rr;
                    o[3] = Mth.sin(u * Mth.PI);
                    o[4] = u;
                }
            }
            float a = Mth.clamp(o[3], 0.0F, 1.0F);
            if (a <= 0.01F)
                continue;
            float mix = o[4];
            int cr = (int) Mth.lerp(mix, c1r, c2r);
            int cg = (int) Mth.lerp(mix, c1g, c2g);
            int cb = (int) Mth.lerp(mix, c1b, c2b);
            int alpha = (int) (a * 255.0F);
            float s = size * (0.5F + a * 0.9F) * (0.7F + r3 * 0.6F);
            float rx = right.x * s, ry = right.y * s, rz = right.z * s;
            float ux = up.x * s, uy = up.y * s, uz = up.z * s;
            quad(vc, p, o[0] - rx - ux, o[1] - ry - uy, o[2] - rz - uz, 0, 1, cr, cg, cb, alpha, nx, ny, nz);
            quad(vc, p, o[0] + rx - ux, o[1] + ry - uy, o[2] + rz - uz, 1, 1, cr, cg, cb, alpha, nx, ny, nz);
            quad(vc, p, o[0] + rx + ux, o[1] + ry + uy, o[2] + rz + uz, 1, 0, cr, cg, cb, alpha, nx, ny, nz);
            quad(vc, p, o[0] - rx + ux, o[1] - ry + uy, o[2] - rz + uz, 0, 0, cr, cg, cb, alpha, nx, ny, nz);
        }
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v,
                             int r, int g, int b, int a, float nx, float ny, float nz) {
        vc.addVertex(p, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(nx, ny, nz);
    }

    /** Fills {@code o} with x, y, z, alpha, colour mix for one particle at time {@code t}. False hides it. */
    static boolean particle(String style, int i, int count, float t, float radius, float height, float speed,
                            float r1, float r2, float r3, float[] o) {
        float tau = Mth.TWO_PI;
        switch (style) {
            case "fountain" -> {
                float u = fract(t * speed / 2.2F + r1);
                float a = r2 * tau;
                float hs = radius * (0.25F + 0.75F * r3) * u * 1.4F;
                o[0] = Mth.cos(a) * hs;
                o[1] = height * 4.0F * u * (1.0F - u);
                o[2] = Mth.sin(a) * hs;
                o[3] = 1.0F - u * u;
                o[4] = u;
            }
            case "helix" -> {
                float f = (i + 0.5F) / Math.max(1, i + 1 > 0 ? 1 : 1);
                float along = hash(i / 2, 31); // two strands, shared positions along the axis
                float ang = along * 8.0F * Mth.PI + t * speed * 1.4F + (i & 1) * Mth.PI;
                o[0] = Mth.cos(ang) * radius;
                o[1] = along * height;
                o[2] = Mth.sin(ang) * radius;
                o[3] = 0.55F + 0.45F * Mth.sin(t * 2.0F + i);
                o[4] = along;
            }
            case "galaxy" -> {
                float rr = radius * (float) Math.sqrt(r1);
                float norm = rr / radius;
                float ang = (i % 3) * (tau / 3.0F) + norm * 3.2F + t * speed * 0.6F / (0.35F + norm);
                o[0] = Mth.cos(ang) * rr;
                o[1] = height * 0.5F + (r2 - 0.5F) * 0.3F * (1.0F - norm);
                o[2] = Mth.sin(ang) * rr;
                o[3] = 0.35F + 0.65F * (1.0F - norm * 0.6F);
                o[4] = norm;
            }
            case "burst" -> {
                float u = fract(t * speed / 3.0F);
                float theta = r1 * tau;
                float phi = (float) Math.acos(2.0F * r2 - 1.0F);
                float d = radius * (1.0F - (float) Math.pow(1.0F - u, 3.0F)) * (0.4F + 0.6F * r3);
                o[0] = Mth.cos(theta) * Mth.sin(phi) * d;
                o[1] = height * 0.5F + Mth.cos(phi) * d - u * u * 0.5F * radius;
                o[2] = Mth.sin(theta) * Mth.sin(phi) * d;
                o[3] = (float) Math.pow(1.0F - u, 1.5F);
                o[4] = u;
            }
            case "rain" -> {
                float u = fract(t * speed / 1.6F + r1);
                float a = r2 * tau;
                float rr = radius * (float) Math.sqrt(r3);
                o[0] = Mth.cos(a) * rr;
                o[1] = height * (1.0F - u);
                o[2] = Mth.sin(a) * rr;
                o[3] = Mth.clamp(u * 6.0F, 0.0F, 1.0F) * Mth.clamp((1.0F - u) * 6.0F, 0.0F, 1.0F) * 0.8F;
                o[4] = r3;
            }
            case "orb" -> {
                float theta = r1 * tau + t * speed * 0.4F;
                float phi = (float) Math.acos(2.0F * r2 - 1.0F);
                float rr = radius * (0.92F + 0.08F * Mth.sin(t * 2.0F + i));
                o[0] = Mth.cos(theta) * Mth.sin(phi) * rr;
                o[1] = height * 0.5F + Mth.cos(phi) * rr;
                o[2] = Mth.sin(theta) * Mth.sin(phi) * rr;
                o[3] = 0.45F + 0.55F * Mth.sin(t * 3.0F + i * 1.7F);
                o[4] = r3;
            }
            default -> { // vortex
                float u = fract(t * speed / 4.0F + r1);
                float ang = r2 * tau + u * 3.0F * Mth.PI * (1.0F + r3 * 0.4F);
                float rr = radius * (0.15F + 0.85F * u);
                o[0] = Mth.cos(ang) * rr;
                o[1] = u * height;
                o[2] = Mth.sin(ang) * rr;
                o[3] = Mth.sin(u * Mth.PI);
                o[4] = u;
            }
        }
        return true;
    }

    private static float fract(float v) {
        return v - (float) Math.floor(v);
    }

    // ------------------------------------------------------------------ circles

    private record Style(int runes, int spikes, int midN, int midK, int innerN, int innerK) {
    }

    private static Style style(String id) {
        return switch (id) {
            case "arcane" -> new Style(36, 0, 8, 3, 7, 3);
            case "sun" -> new Style(12, 12, 12, 5, 6, 2);
            case "clock" -> new Style(12, 0, 12, 1, 4, 1);
            default -> new Style(24, 0, 6, 2, 5, 2); // seal
        };
    }

    private static final int TEX = 768;
    /**
     * Share of the texture's half-width the circle's radius uses. The outer ring's glow stroke is ~21 px wide, so a
     * radius of the full half-width clipped it at the texture edge and the circle showed four flat sides. The quad
     * is enlarged by the same factor, so the drawn size does not change.
     */
    private static final float PAD = 0.94F;
    private static final Map<String, ResourceLocation[]> CIRCLES = new LinkedHashMap<>(8, 0.75F, true);
    private static int circleSerial;

    private static ResourceLocation[] circleTextures(HologramLayer layer, String key) {
        ResourceLocation[] hit = CIRCLES.get(key);
        if (hit != null)
            return hit;
        int seed = (int) num(layer, "seed", 1, 0, 9999);
        int c1 = rgb(layer, "color", 0x7FD6FF);
        int c2 = rgb(layer, "color2", 0xC48CFF);

        Style st = style(layer.id());
        ResourceLocation[] out = new ResourceLocation[3];
        for (int k = 0; k < 3; k++) {
            BufferedImage img = new BufferedImage(TEX, TEX, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setComposite(AlphaComposite.SrcOver);
            Painter p = new Painter(g, TEX, new Random(seed * 31L + k * 977L), k == 1 ? c2 : c1);
            switch (k) {
                case 0 -> {
                    p.ring(0.985F, 3.0F);
                    p.ring(0.945F, 1.5F);
                    p.ring(0.78F, 2.0F);
                    p.ticks(0.945F, 0.975F, st.runes() * 2, 1.2F);
                    p.runeRing(0.79F, 0.935F, st.runes());
                    if (st.spikes() > 0)
                        p.spikes(0.985F, 0.80F, st.spikes());
                }
                case 1 -> {
                    p.ring(0.74F, 2.5F);
                    p.star(st.midN(), st.midK(), 0.72F, 2.5F);
                    p.ring(0.50F, 1.5F);
                    p.runeRing(0.52F, 0.62F, Math.max(6, st.runes() / 2));
                }
                default -> {
                    p.star(st.innerN(), st.innerK(), 0.46F, 2.5F);
                    p.ring(0.46F, 2.0F);
                    p.ring(0.28F, 1.5F);
                    p.ring(0.06F, 3.0F);
                    p.nodes(st.innerN(), 0.46F, 0.05F);
                }
            }
            g.dispose();

            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, TEX, TEX, false);
            for (int y = 0; y < TEX; y++) {
                for (int x = 0; x < TEX; x++) {
                    int argb = img.getRGB(x, y);
                    int a = argb >>> 24, r = argb >> 16 & 255, gg = argb >> 8 & 255, b = argb & 255;
                    ni.setPixelRGBA(x, y, a << 24 | b << 16 | gg << 8 | r);
                }
            }
            out[k] = ResourceLocation.fromNamespaceAndPath("foxstweaks", "proc/circle/" + (circleSerial++) + "_" + k);
            Minecraft.getInstance().getTextureManager().register(out[k], new DynamicTexture(ni));
        }
        CIRCLES.put(key, out);
        while (CIRCLES.size() > 16) {
            var it = CIRCLES.entrySet().iterator();
            var old = it.next();
            it.remove();
            for (ResourceLocation rl : old.getValue())
                Minecraft.getInstance().getTextureManager().release(rl);
        }
        return out;
    }

    /** Paints strokes with a soft glow underlay; every coordinate is a fraction of the texture's radius. */
    private static final class Painter {
        final Graphics2D g;
        final float c;
        /** Radius unit: every fraction is of this, which leaves a transparent margin for the glow. */
        final float u;
        final Random rnd;
        final int rgb;

        Painter(Graphics2D g, int size, Random rnd, int rgb) {
            this.g = g;
            this.c = size / 2.0F;
            this.u = this.c * PAD;
            this.rnd = rnd;
            this.rgb = rgb;
        }

        void stroke(java.awt.Shape s, float w) {
            g.setStroke(new BasicStroke(w * 1.7F * 4.2F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 70));
            g.draw(s);
            g.setStroke(new BasicStroke(w * 1.7F, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int r = Math.min(255, (rgb >> 16 & 255) + 70), gg = Math.min(255, (rgb >> 8 & 255) + 70), b = Math.min(255, (rgb & 255) + 70);
            g.setColor(new Color(r, gg, b, 235));
            g.draw(s);
        }

        void ring(float f, float w) {
            float r = f * u;
            stroke(new Ellipse2D.Float(c - r, c - r, r * 2, r * 2), w);
        }

        float x(float f, double a) {
            return c + (float) Math.cos(a) * f * u;
        }

        float y(float f, double a) {
            return c + (float) Math.sin(a) * f * u;
        }

        void line(float f1, double a1, float f2, double a2, float w) {
            stroke(new Line2D.Float(x(f1, a1), y(f1, a1), x(f2, a2), y(f2, a2)), w);
        }

        void ticks(float f1, float f2, int n, float w) {
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                line(f1, a, f2, a, w);
            }
        }

        void spikes(float outer, float inner, int n) {
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                double half = Math.PI / n * 0.5;
                line(inner, a - half, outer, a, 1.6F);
                line(outer, a, inner, a + half, 1.6F);
            }
        }

        /** The {n/k} star polygon (or the n-gon when k is 1). */
        void star(int n, int k, float f, float w) {
            double start = -Math.PI / 2;
            if (n % k == 0 && k > 1) {
                for (int s = 0; s < k; s++)
                    for (int i = 0; i < n / k; i++)
                        line(f, start + (s + i * k) * Math.PI * 2 / n, f, start + (s + (i + 1) * k) * Math.PI * 2 / n, w);
                return;
            }
            for (int i = 0; i < n; i++)
                line(f, start + i * k * Math.PI * 2 / n, f, start + (i + 1) * k * Math.PI * 2 / n, w);
        }

        void nodes(int n, float f, float rad) {
            double start = -Math.PI / 2;
            for (int i = 0; i < n; i++) {
                double a = start + i * Math.PI * 2 / n;
                float cx = x(f, a), cy = y(f, a), r = rad * u;
                stroke(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2), 1.5F);
            }
        }

        /** A ring of made-up runes between two radii: a stem plus a few random branches, turned to face the centre. */
        void runeRing(float f1, float f2, int n) {
            float mid = (f1 + f2) * 0.5F;
            float size = (f2 - f1) * 0.5F * u;
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                AffineTransform old = g.getTransform();
                g.translate(x(mid, a), y(mid, a));
                g.rotate(a + Math.PI / 2);
                List<Line2D.Float> parts = new ArrayList<>();
                parts.add(new Line2D.Float(0, -size, 0, size));
                int branches = 1 + rnd.nextInt(3);
                for (int b = 0; b < branches; b++) {
                    float y1 = (rnd.nextFloat() * 1.4F - 0.7F) * size;
                    float y2 = y1 + (rnd.nextFloat() * 1.2F - 0.4F) * size;
                    float dx = (rnd.nextBoolean() ? 1 : -1) * (0.35F + rnd.nextFloat() * 0.45F) * size;
                    parts.add(new Line2D.Float(0, y1, dx, y2));
                }
                for (Line2D.Float l : parts)
                    stroke(l, 1.6F);
                g.setTransform(old);
            }
        }
    }

    private static void drawCircle(PoseStack pose, MultiBufferSource out, HologramLayer layer, double seconds) {
        CircleCfg cfg = circleCfg(layer);
        ResourceLocation[] tex = circleTextures(layer, cfg.key());
        float half = cfg.half();
        float spinMul = cfg.spinMul();
        float glow = cfg.glow();
        for (int k = 0; k < 3; k++) {
            pose.pushPose();
            pose.translate(0.0, 0.02 + k * 0.012, 0.0);
            float deg = (float) (seconds * CIRCLE_DPS[k] * spinMul);
            if (deg != 0.0F)
                pose.mulPose(TMP_QUAT.rotationY(deg * Mth.DEG_TO_RAD));
            PoseStack.Pose p = pose.last();
            VertexConsumer vc = out.getBuffer(RenderType.entityTranslucentEmissive(tex[k]));
            int a = (int) (255.0F * glow * (0.78F + 0.22F * Mth.sin((float) seconds * 1.7F + k * 1.3F)));
            flat(vc, p, -half, -half, 0, 0, a);
            flat(vc, p, -half, half, 0, 1, a);
            flat(vc, p, half, half, 1, 1, a);
            flat(vc, p, half, -half, 1, 0, a);
            pose.popPose();
        }
    }

    private static void flat(VertexConsumer vc, PoseStack.Pose p, float x, float z, float u, float v, int a) {
        vc.addVertex(p, x, 0.0F, z)
                .setColor(255, 255, 255, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(0xF000F0)
                .setNormal(p, 0.0F, 1.0F, 0.0F);
    }

    // ------------------------------------------------------------------ entry points

    /** Draws a generated layer in the pose's local space (origin at the layer's base, already scaled and turned). */
    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, int light, double seconds) {
        switch (layer.kind()) {
            case FX -> drawFx(pose, out, layer, seconds);
            case CIRCLE -> drawCircle(pose, out, layer, seconds);
            default -> {
            }
        }
    }

    /** Height the layer stands, for gradient FX. */
    public static float height(HologramLayer layer) {
        return switch (layer.kind()) {
            case FX -> num(layer, "height", 2.0F, 0.1F, 12.0F);
            default -> 0.1F;
        };
    }
}
