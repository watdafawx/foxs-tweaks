package dev.watdafawx.foxstweaks.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.awt.Color;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Baked pixel-art effects from PixelFX (MIT, Patch + Hugo Duprez, see PIXELFX-NOTICE.md) played as an emissive
 * camera-facing billboard. A layer stores only the effect name plus size/speed/hue props, so it works on any server.
 * Sheets live in {@code assets/foxstweaks/pixelfx/<name>.png} with a tiny {@code .json} (cell size, frames, ms, columns).
 */
public final class HologramPixel {
    /** Effects shipped in the jar, in the order the Creator cycles them. */
    public static final List<String> NAMES = HologramLayer.PIXEL_EFFECTS;

    /** Play modes (prop {@code play}): loop, back and forth, or once and then hidden until the clock restarts. */
    public static final List<String> PLAY = List.of("loop", "bounce", "once");

    private record Sheet(int w, int h, int n, int ms, int cols, int texW, int texH, ResourceLocation tex) {
    }

    private record PixelCfg(String sheetKey, int hue, float height, int alpha, int tint, boolean flip,
                            float speed, float fps, float start, int playMode) {
        static final int PLAY_LOOP = 0, PLAY_BOUNCE = 1, PLAY_ONCE = 2;

        static PixelCfg of(HologramLayer layer) {
            int hue = Math.round(HologramProcedural.num(layer, "hue", 0, 0, 345) / 15.0F) * 15 % 360;
            float height = HologramProcedural.num(layer, "size", 3.0F, 0.3F, 24.0F);
            int alpha = (int) (255.0F * HologramProcedural.num(layer, "glow", 1.0F, 0.05F, 1.0F));
            int tint = HologramPixel.tint(layer);
            boolean flip = "1".equals(layer.props().get("flip"));
            float speed = HologramProcedural.num(layer, "speed", 1.0F, 0.1F, 4.0F);
            float fps = HologramProcedural.num(layer, "fps", 0.0F, 0.0F, 60.0F);
            float start = HologramProcedural.num(layer, "start", 0.0F, 0.0F, 1.0F);
            String play = layer.props().getOrDefault("play", "loop");
            int playMode = "once".equals(play) ? PLAY_ONCE : "bounce".equals(play) ? PLAY_BOUNCE : PLAY_LOOP;
            return new PixelCfg(layer.id() + "@" + hue, hue, height, alpha, tint, flip, speed, fps, start, playMode);
        }
    }

    private static final Map<String, Sheet> SHEETS = new LinkedHashMap<>(32, 0.75F, true);
    private static final java.util.Set<String> FAILED = new java.util.HashSet<>();
    private static final Map<HologramLayer, PixelCfg> CFG_CACHE = new java.util.IdentityHashMap<>();
    private static final Matrix3f TMP_INV = new Matrix3f();
    private static final Vector3f TMP_RIGHT = new Vector3f();
    private static final Vector3f TMP_UP = new Vector3f();
    private static final Vector3f TMP_NRM = new Vector3f();
    private static int serial;

    private HologramPixel() {
    }

    static void clearLayerCache() {
        CFG_CACHE.clear();
    }

    private static PixelCfg cfg(HologramLayer layer) {
        PixelCfg c = CFG_CACHE.get(layer);
        if (c == null) {
            if (CFG_CACHE.size() >= 256)
                CFG_CACHE.clear();
            c = PixelCfg.of(layer);
            CFG_CACHE.put(layer, c);
        }
        return c;
    }

    private static Sheet sheet(String name, int hue, String key) {
        Sheet s = SHEETS.get(key);
        if (s != null)
            return s;
        if (FAILED.contains(key) || !NAMES.contains(name))
            return null;
        try {
            var rm = Minecraft.getInstance().getResourceManager();
            JsonObject meta;
            try (Reader r = new InputStreamReader(rm.getResourceOrThrow(
                    ResourceLocation.fromNamespaceAndPath("foxstweaks", "pixelfx/" + name + ".json")).open(), StandardCharsets.UTF_8)) {
                meta = JsonParser.parseReader(r).getAsJsonObject();
            }
            NativeImage img;
            try (var in = rm.getResourceOrThrow(
                    ResourceLocation.fromNamespaceAndPath("foxstweaks", "pixelfx/" + name + ".png")).open()) {
                img = NativeImage.read(in);
            }
            clean(img);
            if (hue != 0)
                shift(img, hue);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("foxstweaks", "pixel/" + (serial++));
            int tw = img.getWidth(), th = img.getHeight();
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(img));
            s = new Sheet(meta.get("w").getAsInt(), meta.get("h").getAsInt(), meta.get("n").getAsInt(),
                    Math.max(1, meta.get("ms").getAsInt()), meta.get("cols").getAsInt(), tw, th, id);
            SHEETS.put(key, s);
            while (SHEETS.size() > 24) {
                var it = SHEETS.entrySet().iterator();
                var old = it.next();
                it.remove();
                Minecraft.getInstance().getTextureManager().release(old.getValue().tex());
            }
            return s;
        } catch (Exception | LinkageError e) {
            FAILED.add(key);
            com.mojang.logging.LogUtils.getLogger().warn("Pixel effect {} failed to load", name, e);
            return null;
        }
    }

    /**
     * PixelFX bakes its "shadow" (the dark ambient pool under a fire, the dim vignette) into the colour layer as dark
     * translucent pixels. Over a night sky they read as a black blob, so dark, not-quite-opaque pixels are dropped.
     */
    private static void clean(NativeImage img) {
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int abgr = img.getPixelRGBA(x, y);
                int a = abgr >>> 24;
                if (a == 0 || a > 235)
                    continue;
                int max = Math.max(abgr & 255, Math.max(abgr >> 8 & 255, abgr >> 16 & 255));
                if (max < 70)
                    img.setPixelRGBA(x, y, 0);
            }
        }
    }

    /** Rotates every pixel's hue by {@code degrees}, keeping saturation, value and alpha. */
    private static void shift(NativeImage img, int degrees) {
        float add = degrees / 360.0F;
        float[] hsb = new float[3];
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int abgr = img.getPixelRGBA(x, y);
                int a = abgr >>> 24;
                if (a == 0)
                    continue;
                int r = abgr & 255, g = abgr >> 8 & 255, b = abgr >> 16 & 255;
                Color.RGBtoHSB(r, g, b, hsb);
                if (hsb[1] < 0.05F)
                    continue;
                int rgb = Color.HSBtoRGB((hsb[0] + add) % 1.0F, hsb[1], hsb[2]);
                img.setPixelRGBA(x, y, a << 24 | (rgb & 255) << 16 | (rgb >> 8 & 255) << 8 | rgb >> 16 & 255);
            }
        }
    }

    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, double seconds) {
        PixelCfg c = cfg(layer);
        Sheet s = sheet(layer.id(), c.hue, c.sheetKey);
        if (s == null)
            return;
        int frame = frameFromCfg(c, s.n, s.ms, seconds);
        if (frame < 0)
            return;
        float height = c.height;
        int alpha = c.alpha;
        int tint = c.tint;
        float halfW = height * s.w / s.h * 0.5F;
        float u0 = (frame % s.cols * s.w) / (float) s.texW, u1 = (frame % s.cols * s.w + s.w) / (float) s.texW;
        float v0 = (frame / s.cols * s.h) / (float) s.texH, v1 = (frame / s.cols * s.h + s.h) / (float) s.texH;
        if (c.flip) {
            float t = u0;
            u0 = u1;
            u1 = t;
        }

        Camera cam = Minecraft.getInstance().gameRenderer.getMainCamera();
        PoseStack.Pose p = pose.last();
        Matrix3f inv = TMP_INV.set(p.pose()).invert();
        Vector3f right = TMP_RIGHT.set(cam.getLeftVector()).negate();
        Vector3f up = TMP_UP.set(cam.getUpVector());
        inv.transform(right);
        inv.transform(up);
        right.normalize().mul(halfW);
        up.normalize().mul(height * 0.5F);
        Vector3f nrm = p.transformNormal(0.0F, 1.0F, 0.0F, TMP_NRM);
        float nx = nrm.x, ny = nrm.y, nz = nrm.z;

        VertexConsumer vc = out.getBuffer(RenderType.entityTranslucent(s.tex));
        float cy = height * 0.5F;
        v(vc, p, -right.x - up.x, cy - right.y - up.y, -right.z - up.z, u0, v1, tint, alpha, nx, ny, nz);
        v(vc, p, right.x - up.x, cy + right.y - up.y, right.z - up.z, u1, v1, tint, alpha, nx, ny, nz);
        v(vc, p, right.x + up.x, cy + right.y + up.y, right.z + up.z, u1, v0, tint, alpha, nx, ny, nz);
        v(vc, p, -right.x + up.x, cy - right.y + up.y, -right.z + up.z, u0, v0, tint, alpha, nx, ny, nz);
    }

    private static int frameFromCfg(PixelCfg c, int n, int ms, double seconds) {
        double perFrame = c.fps > 0.0F ? 1000.0 / c.fps : ms;
        double start = c.start * n;
        double f = Math.max(0.0, seconds) * 1000.0 * c.speed / perFrame + start;
        if (c.playMode == PixelCfg.PLAY_ONCE)
            return f >= n ? -1 : (int) f;
        if (c.playMode == PixelCfg.PLAY_BOUNCE && n > 1) {
            int period = 2 * n - 2;
            int k = (int) (f % period);
            return k < n ? k : period - k;
        }
        return (int) (f % n);
    }

    /**
     * The frame to show at {@code seconds}, or -1 when a "once" effect has finished. Props: {@code speed} (x), {@code fps}
     * (0 = the sheet's own rate), {@code start} (0..1 of the clip, so copies of one effect can be out of step) and
     * {@code play} (loop / bounce / once).
     */
    static int frame(HologramLayer layer, int n, int ms, double seconds) {
        float speed = HologramProcedural.num(layer, "speed", 1.0F, 0.1F, 4.0F);
        float fps = HologramProcedural.num(layer, "fps", 0.0F, 0.0F, 60.0F);
        double perFrame = fps > 0.0F ? 1000.0 / fps : ms;
        double start = HologramProcedural.num(layer, "start", 0.0F, 0.0F, 1.0F) * n;
        double f = Math.max(0.0, seconds) * 1000.0 * speed / perFrame + start;
        String play = layer.props().getOrDefault("play", "loop");
        if ("once".equals(play))
            return f >= n ? -1 : (int) f;
        if ("bounce".equals(play) && n > 1) {
            int period = 2 * n - 2;
            int k = (int) (f % period);
            return k < n ? k : period - k;
        }
        return (int) (f % n);
    }

    private static int tint(HologramLayer layer) {
        String hex = layer.props().get("tint");
        if (hex == null || hex.isEmpty())
            return 0xFFFFFF;
        try {
            return Integer.parseInt(hex.startsWith("#") ? hex.substring(1) : hex, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0xFFFFFF;
        }
    }

    private static void v(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v, int rgb, int a,
                          float nx, float ny, float nz) {
        vc.addVertex(p, x, y, z).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, a).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(nx, ny, nz);
    }

    public static float height(HologramLayer layer) {
        return HologramProcedural.num(layer, "size", 3.0F, 0.3F, 24.0F);
    }
}
