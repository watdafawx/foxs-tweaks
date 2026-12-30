package dev.watdafawx.foxstweaks.crafttime;

import java.util.EnumSet;
import java.util.Set;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

/**
 * Everything of ours that AE2 or a screen calls goes through here. The first error of a part is logged and turns that part off until the
 * game restarts: an addon that changed something costs the player this feature, never the game.
 */
public final class Guard {
    public enum Part {
        LEARN, REPORT, SPOTS, PANEL, CELLS, WORLD, ADDONS, CPUS, HINTS
    }

    private static final Logger LOG = LogUtils.getLogger();
    private static final Set<Part> OFF = EnumSet.noneOf(Part.class);

    private Guard() {
    }

    public static boolean on(Part part) {
        return !OFF.contains(part);
    }

    public static void run(Part part, Runnable what) {
        if (!on(part))
            return;

        try {
            what.run();
        } catch (Exception | LinkageError | StackOverflowError e) {
            // Out of memory and the like are not ours to swallow.
            synchronized (OFF) {
                OFF.add(part);
            }
            LOG.error("Crafting times: {} is off until the next start, everything else goes on", part, e);
        }
    }

    /** For checks: as if the game had been started again. */
    public static void reset() {
        OFF.clear();
    }
}
