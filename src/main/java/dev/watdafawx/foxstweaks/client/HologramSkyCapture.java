package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Captures the final world frame in six directions, including Iris' sky and cloud passes. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class HologramSkyCapture {
    private static final int FACE_SIZE = 512;
    private static final int OUTPUT_WIDTH = 1024;
    private static final float[] YAW = {0, 90, 180, 270, 0, 0};
    private static final float[] PITCH = {0, 0, 0, 0, -90, 90};
    private static Capture active;
    private static View saved;

    private record View(LocalPlayer player, float yaw, float pitch, float oldYaw, float oldPitch) {
        void restore() {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.yRotO = oldYaw;
            player.xRotO = oldPitch;
        }
    }

    private record Face(int[] pixels, Matrix4f projection) {
    }

    private static final class Capture {
        final LocalPlayer player;
        final Vec3 origin;
        final Path output;
        final Face[] faces = new Face[6];
        int side;
        int frames;

        Capture(LocalPlayer player, Path output) {
            this.player = player;
            this.origin = player.position();
            this.output = output;
        }
    }

    public static int start() {
        Minecraft mc = Minecraft.getInstance();
        if (active != null || mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()) {
            message("Sky capture requires an available first-person view.");
            return 0;
        }
        if (mc.getMainRenderTarget().width < mc.getMainRenderTarget().height) {
            message("Use a landscape window to capture the sky.");
            return 0;
        }
        Path output = mc.gameDirectory.toPath().resolve("foxstweaks/upload");
        active = new Capture(mc.player, output);
        message("Capturing the current view in all directions. Stay still.");
        return 1;
    }

    @SubscribeEvent
    public static void beforeFrame(RenderFrameEvent.Pre event) {
        Capture capture = active;
        if (capture == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != capture.player || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()
                || player.position().distanceToSqr(capture.origin) > 0.015625 || mc.screen != null) {
            active = null;
            message("Sky capture canceled because the view changed.");
            return;
        }
        saved = new View(player, player.getYRot(), player.getXRot(), player.yRotO, player.xRotO);
        player.setYRot(YAW[capture.side]);
        player.setXRot(PITCH[capture.side]);
        player.yRotO = YAW[capture.side];
        player.xRotO = PITCH[capture.side];
    }

    @SubscribeEvent
    public static void afterFrame(RenderFrameEvent.Post event) {
        if (saved != null) {
            saved.restore();
            saved = null;
        }
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov event) {
        if (saved != null)
            event.setFOV(100.0);
    }

    @SubscribeEvent
    public static void hand(RenderHandEvent event) {
        if (saved != null)
            event.setCanceled(true);
    }

    static boolean captureFrame(Matrix4f view, Matrix4f projection) {
        Capture capture = active;
        if (saved == null || capture == null || IrisShadowPass.active())
            return false;
        // Let shader-pack temporal history converge after each turn.
        if (++capture.frames < 12)
            return true;
        Minecraft mc = Minecraft.getInstance();
        try (NativeImage screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int size = screenshot.getHeight();
            int left = (screenshot.getWidth() - size) / 2;
            int[] pixels = new int[FACE_SIZE * FACE_SIZE];
            for (int y = 0; y < FACE_SIZE; y++) {
                for (int x = 0; x < FACE_SIZE; x++)
                    pixels[y * FACE_SIZE + x] = screenshot.getPixelRGBA(left + x * size / FACE_SIZE, y * size / FACE_SIZE);
            }
            Matrix4f crop = new Matrix4f().scaling((float) screenshot.getWidth() / size, 1, 1);
            capture.faces[capture.side++] = new Face(pixels, crop.mul(projection).mul(view));
            capture.frames = 0;
            if (capture.side == capture.faces.length) {
                active = null;
                Util.backgroundExecutor().execute(() -> write(capture));
            }
        } catch (RuntimeException e) {
            active = null;
            message("Sky capture failed: " + e.getMessage());
        }
        return true;
    }

    private static void write(Capture capture) {
        String result;
        try (NativeImage panorama = new NativeImage(OUTPUT_WIDTH, OUTPUT_WIDTH / 2, false)) {
            Vector4f projected = new Vector4f();
            for (int y = 0; y < panorama.getHeight(); y++) {
                double polar = Math.PI * (y + 0.5) / panorama.getHeight();
                float vertical = (float) Math.cos(polar);
                double horizontal = Math.sin(polar);
                for (int x = 0; x < panorama.getWidth(); x++) {
                    double azimuth = Math.PI * (2.0 * (x + 0.5) / panorama.getWidth() - 1.0);
                    float dx = (float) (horizontal * Math.cos(azimuth));
                    float dz = (float) (horizontal * Math.sin(azimuth));
                    float best = 0;
                    int color = 0;
                    for (Face face : capture.faces) {
                        face.projection.transform(projected.set(dx, vertical, dz, 0));
                        if (projected.w <= best || Math.abs(projected.x) >= projected.w || Math.abs(projected.y) >= projected.w)
                            continue;
                        best = projected.w;
                        int px = (int) ((projected.x / best * 0.5F + 0.5F) * FACE_SIZE);
                        int py = (int) ((0.5F - projected.y / best * 0.5F) * FACE_SIZE);
                        color = face.pixels[Math.clamp(py, 0, FACE_SIZE - 1) * FACE_SIZE + Math.clamp(px, 0, FACE_SIZE - 1)];
                    }
                    if (best <= 0)
                        throw new IOException("capture did not cover the full view");
                    panorama.setPixelRGBA(x, y, color | 0xFF000000);
                }
            }
            Files.createDirectories(capture.output);
            Path file = Files.createTempFile(capture.output, "sky-", ".png");
            try {
                panorama.writeToFile(file);
            } catch (IOException e) {
                Files.deleteIfExists(file);
                throw e;
            }
            result = "Sky saved in foxstweaks/upload/" + file.getFileName() + ". Choose it in a skybox panorama slot.";
        } catch (IOException | RuntimeException e) {
            result = "Sky capture failed: " + e.getMessage();
        }
        String text = result;
        Minecraft.getInstance().execute(() -> message(text));
    }

    private static void message(String text) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.literal(text), false);
    }

    private HologramSkyCapture() {
    }
}
