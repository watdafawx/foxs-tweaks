package dev.watdafawx.foxstweaks.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.compat.DistantHorizonsRefresh;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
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
    /** Further than any server's view distance; only loaded chunks count anyway. */
    private static final int MAX_RADIUS = 32;

    /** Chunk pos to {first change, latest change}, in client ticks. Render thread only. */
    private static final Long2ObjectLinkedOpenHashMap<int[]> DIRTY = new Long2ObjectLinkedOpenHashMap<>();
    /** Chunks asked for by command, sent ahead of the automatic ones. Render thread only. */
    private static final LongLinkedOpenHashSet REQUESTED = new LongLinkedOpenHashSet();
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
        NeoForge.EVENT_BUS.addListener(DhRefreshQueue::onRegisterClientCommands);
    }

    /** {@code /foxstweaks dh refresh [radius]}: every loaded chunk within that many chunks, changed or not. */
    private static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(FoxsTweaks.MODID)
                .then(Commands.literal("dh")
                        .then(Commands.literal("refresh")
                                .executes(context -> refreshArea(context, MAX_RADIUS))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                        .executes(context -> refreshArea(context,
                                                IntegerArgumentType.getInteger(context, "radius")))))));
    }

    /** Works with the automatic refresh switched off: it was asked for. */
    private static int refreshArea(CommandContext<CommandSourceStack> context, int radius) {
        var mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) {
            context.getSource().sendFailure(Component.translatable("foxstweaks.dh_refresh.singleplayer"));
            return 0;
        }

        follow(mc.level);
        var centre = mc.player.chunkPosition();
        var found = new LongArrayList();
        for (int x = centre.x - radius; x <= centre.x + radius; x++)
            for (int z = centre.z - radius; z <= centre.z + radius; z++)
                if (level.getChunkSource().getChunkNow(x, z) != null)
                    found.add(ChunkPos.asLong(x, z));
        // Nearest first: that is the terrain the player is looking at.
        found.sort((a, b) -> Integer.compare(
                centre.getChessboardDistance(new ChunkPos(a)), centre.getChessboardDistance(new ChunkPos(b))));
        REQUESTED.addAll(found);

        context.getSource().sendSuccess(() -> Component.translatable("foxstweaks.dh_refresh.started", found.size()), false);
        return found.size();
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

        follow(mc.level);
        return Config.DH_AUTO_REFRESH.get();
    }

    /** Positions mean nothing in another level. */
    private static void follow(ClientLevel current) {
        if (level == current)
            return;

        level = current;
        DIRTY.clear();
        REQUESTED.clear();
        FORCED.clear();
    }

    private static void onTick(ClientTickEvent.Post event) {
        tick++;
        follow(Minecraft.getInstance().level);
        if (level == null)
            return;

        int left = PER_TICK;
        while (left > 0 && !REQUESTED.isEmpty()) {
            long pos = REQUESTED.removeFirstLong();
            var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
            if (chunk != null) {
                DIRTY.remove(pos);
                submit(chunk);
                left--;
            }
        }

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
