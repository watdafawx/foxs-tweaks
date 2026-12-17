package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.spawnward.WardChunks;
import dev.watdafawx.foxstweaks.spawnward.RainShield;
import dev.watdafawx.foxstweaks.spawnward.RainShieldSync;
import dev.watdafawx.foxstweaks.spawnward.RainShieldSyncPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardData;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardNetwork;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Dev-only (system property {@code foxstweaks.rainShieldCheck}, {@code build.bat runRainShieldCheck}, game dir
 * {@code run-rain/}, a flat world, no other mods): proves what the Rain Shield does on the server. Rain is forced on, then
 * the same spot is asked "is it raining here" and thunderstorm lightning is forced through {@code ServerLevel#tickChunk}
 * (the random source is seeded so its next thunder roll hits), with no shield, with each switch combination, and outside the
 * box; a cauldron is left under open sky to prove snow/ice/cauldron ticks stop; and the sync payload and update path are
 * round-tripped. Report: run-rain/foxstweaks-rainshield-check.txt.
 */
@EventBusSubscriber(modid = "foxstweaks")
public final class RainShieldCheck {
    private RainShieldCheck() {}

    private static final AtomicInteger bolts = new AtomicInteger();

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (FMLEnvironment.production || !Boolean.getBoolean("foxstweaks.rainShieldCheck"))
            return;
        var out = new ArrayList<String>();
        try {
            run(event.getServer().getLevel(Level.OVERWORLD), out);
        } catch (Throwable t) {
            out.add("FAIL exception " + t);
            t.printStackTrace();
        }
        out.add(out.stream().anyMatch(l -> l.startsWith("FAIL")) ? "done: FAILURES" : "done: ALL PASS");
        try {
            Files.write(Path.of("foxstweaks-rainshield-check.txt"), out);
        } catch (Exception ignored) {
        }
        event.getServer().halt(false);
    }

    private static void run(ServerLevel level, List<String> out) {
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
            if (e.getEntity() instanceof LightningBolt)
                bolts.incrementAndGet();
        });
        level.setChunkForced(0, 0, true);
        level.setChunkForced(31, 0, true);
        LevelChunk chunk = level.getChunk(0, 0);
        level.getChunk(31, 0);

        BlockPos in = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(2, 0, 2));
        BlockPos outside = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(500, 0, 2));
        BlockPos shieldAt = in.below(2);
        level.setRainLevel(1.0F);
        level.setThunderLevel(1.0F);
        check(out, "harness: rain is on and the flat world has sky over " + in,
                level.isRaining() && level.isThundering() && level.isRainingAt(in));

        // 1. No shield: rain at the spot, lightning strikes.
        check(out, "no shield: rain at the spot", level.isRainingAt(in) && level.isRainingAt(outside));
        check(out, "no shield: lightning strikes", strike(level, chunk) > 0);

        // 2. A shield block makes a default 64-block box that stops rain and lets lightning through.
        level.setBlockAndUpdate(shieldAt, RainShield.BLOCK.get().defaultBlockState());
        var data = SpawnWardData.getRain(level);
        var shield = data.get(shieldAt);
        check(out, "shield: placing the block makes a default cube that stops rain, not lightning",
                shield != null && shield.mega && !shield.dread && shield.rain && shield.minX == shieldAt.getX() - 64);
        check(out, "shield: it is in the rain data, not the Spawn Ward data", SpawnWardData.get(level).get(shieldAt) == null);
        check(out, "shield (rain on, lightning off): no rain inside", !level.isRainingAt(in));
        check(out, "shield (rain on, lightning off): rain outside the box", level.isRainingAt(outside));
        check(out, "shield (rain on, lightning off): lightning still strikes inside", strike(level, chunk) > 0);

        shield.dread = true;
        check(out, "shield (rain on, lightning on): no rain inside", !level.isRainingAt(in));
        check(out, "shield (rain on, lightning on): no lightning inside", strike(level, chunk) == 0);

        shield.mega = false;
        check(out, "shield (rain off, lightning on): still raining inside", level.isRainingAt(in));
        check(out, "shield (rain off, lightning on): no lightning inside", strike(level, chunk) == 0);

        shield.dread = false;
        check(out, "shield (both off): does nothing", level.isRainingAt(in) && strike(level, chunk) > 0);
        shield.mega = true;

        // 3. Snow, ice and cauldrons: an empty cauldron under open sky fills from rain unless shielded.
        BlockPos cauldron = in;
        level.setBlockAndUpdate(cauldron, Blocks.CAULDRON.defaultBlockState());
        shield.mega = false;
        for (int i = 0; i < 800; i++)
            level.tickPrecipitation(cauldron);
        check(out, "no shield effect: rain fills a cauldron", level.getBlockState(cauldron).is(Blocks.WATER_CAULDRON));
        level.setBlockAndUpdate(cauldron, Blocks.CAULDRON.defaultBlockState());
        shield.mega = true;
        for (int i = 0; i < 800; i++)
            level.tickPrecipitation(cauldron);
        check(out, "shield: a cauldron under it stays empty", level.getBlockState(cauldron).is(Blocks.CAULDRON));
        level.setBlockAndUpdate(cauldron, Blocks.AIR.defaultBlockState());

        // 4. Sync payload: every shield reaches the client, through the real codec.
        var payload = RainShieldSync.build(level);
        check(out, "sync payload holds the shield with its switches", payload.boxes().size() == 1
                && payload.boxes().get(0).rain() && payload.boxes().get(0).mega() && !payload.boxes().get(0).dread()
                && payload.boxes().get(0).pos().equals(shieldAt));
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        RainShieldSyncPayload.CODEC.encode(buf, payload);
        var back = RainShieldSyncPayload.CODEC.decode(buf);
        check(out, "sync payload survives the codec", back.equals(payload));

        // 5. The screen's update path: clamped, owner only, the right kind of block.
        var player = FakePlayerFactory.getMinecraft(level);
        player.setPos(shieldAt.getX() + 0.5, shieldAt.getY() + 1, shieldAt.getZ() + 0.5);
        var applied = SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(shieldAt, true, true,
                -100000, 100000, -500, 9999, -30, 40, 0, true));
        int range = ServerConfig.rainShieldMaxRange();
        check(out, "update: corners clamped to " + range + " blocks, switches kept",
                applied != null && applied.rain && applied.minX == shieldAt.getX() - range && applied.maxX == shieldAt.getX() + range
                        && applied.dread && applied.mega);
        check(out, "update: a Spawn Ward update cannot edit a shield",
                SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(shieldAt, false, false, 0, 1, 0, 1, 0, 1, 0, false)) == null);
        var bits = new java.util.BitSet();
        int cx = shieldAt.getX() >> 4, cz = shieldAt.getZ() >> 4;
        bits.set(WardChunks.index(shieldAt, cx, cz));
        var mask = new WardChunks(bits);
        var masked = new UpdateSpawnWardPayload(shieldAt, true, true, -9999, 9999, -64, 319, -9999, 9999, 0, true, mask);
        UpdateSpawnWardPayload.CODEC.encode(buf, masked);
        var received = UpdateSpawnWardPayload.CODEC.decode(buf);
        check(out, "update: mask bounds derived on server", SpawnWardNetwork.apply(player, received) != null
                && shield.minX == cx * 16 && shield.maxZ == cz * 16 + 15 && shield.chunks.count() == 1);
        bits.set(WardChunks.index(shieldAt, cx+128, cz+128));
        var bad = new UpdateSpawnWardPayload(shieldAt, false, false, 0, 0, 0, 0, 0, 0, 0, true, new WardChunks(bits));
        if (range < 2048) check(out, "out-of-range chunk rejected without changing switches",
                SpawnWardNetwork.apply(player,bad) == null && shield.mega && shield.chunks.count() == 1);
        buf.release();
        shield.owner = UUID.randomUUID();
        check(out, "update: refused for a player who does not own it",
                SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(shieldAt, false, false, 0, 1, 0, 1, 0, 1, 0, true)) == null
                        && shield.mega);

        // 6. Breaking the block removes the shield and the rain returns.
        shield.owner = null;
        level.setBlockAndUpdate(shieldAt, Blocks.AIR.defaultBlockState());
        check(out, "breaking the block removes the shield", data.get(shieldAt) == null && data.isEmpty());
        check(out, "breaking the block brings the rain back", level.isRainingAt(in));
    }

    /** Forces one thunder roll in the chunk and returns how many lightning bolts that produced. */
    private static int strike(ServerLevel level, LevelChunk chunk) {
        long seed = 1;
        while (true) {
            var probe = RandomSource.create(seed);
            if (probe.nextInt(100000) == 0)
                break;
            seed++;
        }
        bolts.set(0);
        level.random.setSeed(seed);
        level.tickChunk(chunk, 0);
        return bolts.get();
    }

    private static void check(List<String> out, String name, boolean ok) {
        out.add((ok ? "PASS " : "FAIL ") + name);
    }
}
