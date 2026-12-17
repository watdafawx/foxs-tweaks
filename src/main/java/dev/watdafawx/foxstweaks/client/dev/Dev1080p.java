package dev.watdafawx.foxstweaks.client.dev;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only: every in-game check and screenshot task runs in a 1920x1080 window, the size the screens are laid out and judged at
 * (the default dev window is tiny, which hides overlaps and gives screens a different maximum GUI scale). Installed from
 * {@code FoxsTweaks} when any {@code foxstweaks.*Check}, {@code *Shot} or {@code *Preview} property is set. Checks that size the
 * window themselves do the same thing, so this is harmless to them.
 */
public final class Dev1080p {
    private static boolean done;

    private Dev1080p() {
    }

    public static boolean wanted() {
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("foxstweaks.") && (key.endsWith("Check") || key.endsWith("Shot") || key.endsWith("Preview"))
                    && Boolean.getBoolean(key))
                return true;
        }
        return false;
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(Dev1080p::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        if (done)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null)
            return;
        done = true;
        try {
            mc.getWindow().setWindowed(1920, 1080);
        } catch (Throwable ignored) {
            // a headless or already-sized window: nothing to do
        }
    }
}
