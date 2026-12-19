package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Dev-only: every in-game check and screenshot task runs in a 1920x1080 window, the size the screens are laid out and judged at
 * (the default dev window is tiny, which hides overlaps and gives screens a different maximum GUI scale). Installed from
 * {@code FoxsTweaks} when any {@code foxstweaks.*Check}, {@code *Shot} or {@code *Preview} property is set. Checks that size the
 * window themselves do the same thing, so this is harmless to them.
 *
 * <p>It also ends a check that never started: several checks install themselves only when the mods they need are present, and
 * without them nothing ever leaves the title (or the narrator onboarding) screen, so the client sat there until someone killed it.
 * {@link #STUCK_TICKS} ticks (60 s) on one of those screens with no world ever loaded quits the client and logs why.
 */
public final class Dev1080p {
    private static final Logger LOG = LogUtils.getLogger();
    /** Ticks on the title or narrator screen, with no world, after which a dev check is taken to have never started. */
    private static final int STUCK_TICKS = 1200;
    private static boolean done;
    private static int stuck;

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
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() == null && mc.level == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            if (++stuck == STUCK_TICKS) {
                LOG.error("Dev check never started: {} ticks on the {} with no world. A check that needs other mods installs"
                        + " only when they are present (see FoxsTweaks); check this run's mods folder. Quitting.", STUCK_TICKS,
                        mc.screen.getClass().getSimpleName());
                mc.stop();
            }
        } else {
            stuck = 0;
        }
        if (done)
            return;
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
