package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The game's side of tools/live.ps1: once new code is swapped in, that writes a picture's name into {@code live/request}. The open screen
 * is laid out again (or, for a name that starts with {@code !}, opened anew), a picture is taken, and {@code live/done} says so or what went wrong.
 */
final class LiveReload {
    private static final Logger LOG = LogUtils.getLogger();
    /** Between laying out and the picture. Ticks: hover and fades settle. Frames: after a swap the game catches up on ticks without drawing. */
    private static final int TICKS = 4, FRAMES = 3;
    private static String name;
    private static int ticks, frames;

    private LiveReload() {
    }

    /** @param open opens the screen being worked on (or has the server do it) */
    static void install(Runnable open) {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance(), open));
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post e) -> frame(Minecraft.getInstance()));
        LOG.info("Live reload: ready");
    }

    private static void tick(Minecraft mc, Runnable open) {
        Path request = dir(mc).resolve("request");
        ticks++;
        if (name != null || !Files.exists(request))
            return;

        try {
            String asked = Files.readString(request).strip();
            Files.delete(request);
            if (asked.startsWith("!") || mc.screen == null) {
                mc.setScreen(null);
                open.run();
            } else
                mc.screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
            name = asked.replace("!", "");
            ticks = frames = 0;
        } catch (Exception | LinkageError e) {
            LOG.error("Live reload", e);
            done(mc, e.toString());
        }
    }

    private static void frame(Minecraft mc) {
        // Opening it goes through the server.
        if (name == null || mc.screen == null || ++frames < FRAMES || ticks < TICKS)
            return;

        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), said -> done(mc, "ok"));
        name = null;
    }

    private static Path dir(Minecraft mc) {
        return mc.gameDirectory.toPath().resolve("live");
    }

    private static void done(Minecraft mc, String what) {
        try {
            Files.writeString(dir(mc).resolve("done"), what);
        } catch (IOException e) {
            LOG.error("Live reload", e);
        }
    }
}
