package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.DistantHorizonsRefresh;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chunks whose blocks changed on this client, waiting to be handed to Distant Horizons.
 *
 * <p>Without DH on the server, DH only rebuilds a chunk's LOD when the chunk loads or the player clicks in it, so
 * quarries, machines and other players leave the old terrain in the distance. Imports no DH type: the mixin on
 * {@code LevelChunk} calls in here whether or not DH is installed.
 */
public final class DhRefreshQueue {
    /** Submit once a chunk has been quiet this long, or has been waiting {@link #MAX_WAIT} (a running quarry). */
    private static final int QUIET = 40;
    private static final int MAX_WAIT = 200;
    private static final int PER_TICK = 4;

    /** Chunk pos to {first change, latest change}, in client ticks. Render thread only. */
    private static final Long2ObjectLinkedOpenHashMap<int[]> DIRTY = new Long2ObjectLinkedOpenHashMap<>();
    /** Submitted chunks DH must not skip as unchanged. Read from DH's worker threads. */
    private static final Set<Long> FORCED = ConcurrentHashMap.newKeySet();

    private static boolean active;
    private static ClientLevel level;
    private static int tick;
    /** Read by the dev check. */
    public static int submitted;
    public static int forced;

    private DhRefreshQueue() {
    }

    /** Only called when DH is installed. */
    public static void init() {
        active = true;
        NeoForge.EVENT_BUS.addListener(DhRefreshQueue::onTick);
        NeoForge.EVENT_BUS.addListener(DhRefreshQueue::onChunkUnload);
    }

    public static void blockChanged(LevelChunk chunk) {
        if (!active || !enabled(chunk))
            return;

        var times = DIRTY.get(chunk.getPos().toLong());
        if (times == null)
            DIRTY.put(chunk.getPos().toLong(), new int[] { tick, tick });
        else
            times[1] = tick;
    }

    /** True once for a chunk this queue submitted. */
    public static boolean consumeForced(int chunkX, int chunkZ) {
        if (!FORCED.remove(ChunkPos.asLong(chunkX, chunkZ)))
            return false;

        forced++;
        return true;
    }

    /** Render thread, the level on screen, and a remote server: in singleplayer DH follows the integrated server itself. */
    private static boolean enabled(LevelChunk chunk) {
        var mc = Minecraft.getInstance();
        if (!mc.isSameThread() || mc.level == null || chunk.getLevel() != mc.level || mc.hasSingleplayerServer())
            return false;

        if (level != mc.level) {
            level = mc.level;
            DIRTY.clear();
            FORCED.clear();
        }
        return Config.DH_AUTO_REFRESH.get();
    }

    private static void onTick(ClientTickEvent.Post event) {
        tick++;
        var mc = Minecraft.getInstance();
        if (level != mc.level) {
            level = mc.level;
            DIRTY.clear();
            FORCED.clear();
        }
        if (level == null || DIRTY.isEmpty())
            return;

        int left = PER_TICK;
        var entries = DIRTY.long2ObjectEntrySet().fastIterator();
        while (left > 0 && entries.hasNext()) {
            var entry = entries.next();
            var times = entry.getValue();
            if (tick - times[1] < QUIET && tick - times[0] < MAX_WAIT)
                continue;

            long pos = entry.getLongKey();
            entries.remove();
            var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
            if (chunk != null) {
                submit(chunk);
                left--;
            }
        }
    }

    /** Flying away from a chunk that is still waiting: hand it over now, while its blocks are still here. */
    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getChunk() instanceof LevelChunk chunk && enabled(chunk) && DIRTY.remove(chunk.getPos().toLong()) != null)
            submit(chunk);
    }

    private static void submit(LevelChunk chunk) {
        long pos = chunk.getPos().toLong();
        FORCED.add(pos);
        if (DistantHorizonsRefresh.refresh(level, chunk))
            submitted++;
        else
            FORCED.remove(pos);
    }
}
