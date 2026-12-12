package dev.watdafawx.foxstweaks.client.compat;

import com.mojang.logging.LogUtils;
import com.seibel.distanthorizons.api.DhApi;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;

/** Hands a chunk to Distant Horizons to rebuild its LOD, through DH's public API. Only loaded when DH is installed. */
public final class DistantHorizonsRefresh {
    private static final Logger LOG = LogUtils.getLogger();
    private static boolean warned;

    private DistantHorizonsRefresh() {
    }

    public static boolean refresh(ClientLevel level, LevelChunk chunk) {
        try {
            var worlds = DhApi.Delayed.worldProxy;
            if (worlds == null || !worlds.worldLoaded())
                return false;

            for (var wrapper : worlds.getAllLoadedLevelWrappers()) {
                if (wrapper.getWrappedMcObject() != level)
                    continue;

                var result = DhApi.Delayed.terrainRepo.overwriteChunkDataAsync(wrapper, new Object[] { chunk, level });
                if (!result.success)
                    warnOnce("Distant Horizons refused a chunk refresh: " + result.message, null);
                return result.success;
            }
        } catch (RuntimeException e) {
            warnOnce("Distant Horizons chunk refresh failed", e);
        }
        return false;
    }

    private static void warnOnce(String message, Throwable cause) {
        if (warned)
            return;

        warned = true;
        LOG.warn(message, cause);
    }
}
