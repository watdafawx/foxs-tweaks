package dev.watdafawx.foxstweaks.entitymon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Tick Monitor server-side sampler: measures entity ticks, block entity ticks, random ticks, scheduled block/fluid
 * ticks, and chunk source ticks across every dimension, plus total MSPT (avg/max) and TPS.
 *
 * <p>All measuring is gated behind {@link #active} (one volatile read per hook when closed) and turns itself off
 * {@link #IDLE_TICKS} ticks after the last client request. Accumulation uses lock-free {@link ConcurrentHashMap} and
 * {@link LongAdder} inside an atomically swapped {@link Bucket}, so modded servers that tick off-thread cannot race
 * with snapshot publication.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class EntityMonitor {
    /** Ticks per published snapshot (2 s). */
    public static final int WINDOW = 40;
    /** Monitoring stops this many ticks after the last request (the screen asks every second). */
    public static final int IDLE_TICKS = 100;
    private static final int MAX_TYPES = 80;
    private static final int MAX_CHUNKS = 60;
    public static final int MAX_HIGHLIGHT = 64;
    public static final int HIGHLIGHT_DURATION_MS = 15_000;

    /** Read by every timing mixin; false = zero work beyond one volatile read. */
    public static volatile boolean active;

    private static volatile boolean entityHookSeen;
    private static volatile boolean beHookSeen;
    private static volatile boolean randomHookSeen;
    private static volatile boolean scheduledHookSeen;
    private static volatile boolean chunkSourceHookSeen;

    private static volatile long lastTouch = Long.MIN_VALUE;
    private static int ticks;
    private static long tickStart;
    private static long tickNsSum;
    private static long tickNsMax;
    private static long windowWallStart;
    private static final AtomicLong SNAP_SEQ = new AtomicLong();
    private static final AtomicReference<Bucket> CURRENT = new AtomicReference<>(new Bucket());
    private static volatile JsonObject published;
    /** Last completed window's block-entity chunk index (dim -> beTypeId -> chunk longs) for on-demand Locate/Tp. */
    private static volatile Map<ResourceKey<Level>, Map<String, Set<Long>>> lastBeChunks = Map.of();
    /** Last completed window's hottest BlockPos per (dim, beTypeId) as a fast fallback for Locate/Tp. */
    private static volatile Map<ResourceKey<Level>, Map<String, Long>> lastBeHotPos = Map.of();

    private EntityMonitor() {
    }

    private static final class Stat {
        final LongAdder ns = new LongAdder();
        final LongAdder count = new LongAdder();

        void add(long dt) {
            ns.add(dt);
            count.increment();
        }
    }

    private static final class BeStat {
        final LongAdder ns = new LongAdder();
        final LongAdder count = new LongAdder();
        final Set<Long> chunks = ConcurrentHashMap.newKeySet();
        volatile long hotNs;
        volatile long hotPosLong = Long.MIN_VALUE;

        void add(long dt, BlockPos pos, long chunkLong) {
            ns.add(dt);
            count.increment();
            if (chunks.size() < 256)
                chunks.add(chunkLong);
            if (dt >= hotNs || hotPosLong == Long.MIN_VALUE) {
                hotNs = dt;
                hotPosLong = pos.asLong();
            }
        }
    }

    private static final class ChunkStat {
        final LongAdder ns = new LongAdder();
        final LongAdder count = new LongAdder();
        final ConcurrentHashMap<EntityType<?>, Stat> types = new ConcurrentHashMap<>();
    }

    private static final class BeChunkStat {
        final LongAdder ns = new LongAdder();
        final LongAdder count = new LongAdder();
        final ConcurrentHashMap<String, Stat> types = new ConcurrentHashMap<>();
        volatile long hotNs;
        volatile long hotPosLong = Long.MIN_VALUE;

        void add(String type, long dt, BlockPos pos) {
            ns.add(dt);
            count.increment();
            types.computeIfAbsent(type, k -> new Stat()).add(dt);
            if (dt >= hotNs || hotPosLong == Long.MIN_VALUE) {
                hotNs = dt;
                hotPosLong = pos.asLong();
            }
        }
    }

    private static final class DimAcc {
        final LongAdder entityNs = new LongAdder();
        final LongAdder entityCount = new LongAdder();
        final ConcurrentHashMap<EntityType<?>, Stat> entityTypes = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, ChunkStat> entityChunks = new ConcurrentHashMap<>();

        final LongAdder beNs = new LongAdder();
        final LongAdder beCount = new LongAdder();
        final ConcurrentHashMap<String, BeStat> beTypes = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, BeChunkStat> beChunks = new ConcurrentHashMap<>();

        final LongAdder randomNs = new LongAdder();
        final LongAdder scheduledNs = new LongAdder();
        final LongAdder chunkSourceNs = new LongAdder();
    }

    private static final class Bucket {
        final ConcurrentHashMap<ResourceKey<Level>, DimAcc> dims = new ConcurrentHashMap<>();
        final LongAdder entityTotalNs = new LongAdder();
        final LongAdder beTotalNs = new LongAdder();
        final LongAdder randomTotalNs = new LongAdder();
        final LongAdder scheduledTotalNs = new LongAdder();
        final LongAdder chunkSourceTotalNs = new LongAdder();

        DimAcc dim(ServerLevel level) {
            return dims.computeIfAbsent(level.dimension(), k -> new DimAcc());
        }
    }

    /** The screen is open: keep sampling, and return the newest snapshot (null until the first window is done). */
    public static JsonObject touch(MinecraftServer server) {
        lastTouch = server.getTickCount();
        active = true;
        return published;
    }

    /** Immediately resets active state when a server stops so singleplayer world switches start clean. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        reset();
    }

    private static void reset() {
        active = false;
        CURRENT.set(new Bucket());
        ticks = 0;
        tickStart = 0L;
        tickNsSum = 0L;
        tickNsMax = 0L;
        windowWallStart = 0L;
        published = null;
        lastBeChunks = Map.of();
        lastBeHotPos = Map.of();
    }

    /** Called by {@code ServerLevelEntityTimeMixin} around {@code ServerLevel#tickNonPassenger}. Thread-safe. */
    public static void record(ServerLevel level, Entity entity, long ns) {
        if (level == null || entity == null || entity instanceof Player || ns < 0L)
            return;

        entityHookSeen = true;
        Bucket b = CURRENT.get();
        b.entityTotalNs.add(ns);
        DimAcc a = b.dim(level);
        a.entityNs.add(ns);
        a.entityCount.increment();
        EntityType<?> type = entity.getType();
        a.entityTypes.computeIfAbsent(type, k -> new Stat()).add(ns);
        ChunkStat c = a.entityChunks.computeIfAbsent(entity.chunkPosition().toLong(), k -> new ChunkStat());
        c.ns.add(ns);
        c.count.increment();
        c.types.computeIfAbsent(type, k -> new Stat()).add(ns);
    }

    /** Called by {@code LevelBlockEntityTimeMixin} around {@code TickingBlockEntity#tick}. Thread-safe. */
    public static void recordBlockEntity(ServerLevel level, TickingBlockEntity ticker, long ns) {
        if (level == null || ticker == null || ns < 0L)
            return;

        String type = ticker.getType();
        BlockPos pos = ticker.getPos();

        if (type == null || type.isEmpty() || type.equals("<null>") || pos == null)
            return;

        beHookSeen = true;
        Bucket b = CURRENT.get();
        b.beTotalNs.add(ns);
        DimAcc a = b.dim(level);
        a.beNs.add(ns);
        a.beCount.increment();
        long chunkLong = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        a.beTypes.computeIfAbsent(type, k -> new BeStat()).add(ns, pos, chunkLong);
        a.beChunks.computeIfAbsent(chunkLong, k -> new BeChunkStat()).add(type, ns, pos);
    }

    /** Called by {@code ServerLevelEntityTimeMixin} around {@code ServerLevel#tickChunk}. Thread-safe. */
    public static void recordRandomTick(ServerLevel level, long ns) {
        if (level == null || ns < 0L)
            return;

        randomHookSeen = true;
        Bucket b = CURRENT.get();
        b.randomTotalNs.add(ns);
        b.dim(level).randomNs.add(ns);
    }

    /** Called by {@code ServerLevelEntityTimeMixin} around {@code blockTicks.tick} and {@code fluidTicks.tick}. Thread-safe. */
    public static void recordScheduledTick(ServerLevel level, long ns) {
        if (level == null || ns < 0L)
            return;

        scheduledHookSeen = true;
        Bucket b = CURRENT.get();
        b.scheduledTotalNs.add(ns);
        b.dim(level).scheduledNs.add(ns);
    }

    /** Called by {@code ServerLevelEntityTimeMixin} around {@code ServerChunkCache#tick}. Thread-safe. */
    public static void recordChunkSource(ServerLevel level, long ns) {
        if (level == null || ns < 0L)
            return;

        chunkSourceHookSeen = true;
        Bucket b = CURRENT.get();
        b.chunkSourceTotalNs.add(ns);
        b.dim(level).chunkSourceNs.add(ns);
    }

    @SubscribeEvent
    public static void onTickPre(ServerTickEvent.Pre event) {
        if (!active)
            return;

        long now = System.nanoTime();
        tickStart = now;

        if (ticks == 0)
            windowWallStart = now;
    }

    @SubscribeEvent
    public static void onTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();

        if (!active)
            return;

        if (server.getTickCount() - lastTouch > IDLE_TICKS) {
            reset();
            return;
        }

        long now = System.nanoTime();

        if (tickStart != 0L) {
            long dt = Math.max(0L, now - tickStart);
            tickNsSum += dt;

            if (dt > tickNsMax)
                tickNsMax = dt;
        }

        if (++ticks >= WINDOW) {
            long wallNs = windowWallStart != 0L ? Math.max(1L, now - windowWallStart) : WINDOW * 50_000_000L;
            Bucket done = CURRENT.getAndSet(new Bucket());
            published = build(server, done, ticks, tickNsSum, tickNsMax, wallNs);
            ticks = 0;
            tickNsSum = 0L;
            tickNsMax = 0L;
            windowWallStart = now;
        }
    }

    private static double ms(long ns, int window) {
        return ns / 1_000_000.0 / Math.max(1, window);
    }

    private static JsonObject build(MinecraftServer server, Bucket bucket, int window, long totalTickNs, long maxTickNs, long wallNs) {
        double avgMspt = ms(totalTickNs, window);
        double maxMspt = maxTickNs / 1_000_000.0;
        double wallTps = window * 1_000_000_000.0 / Math.max(1L, wallNs);
        double msptTps = avgMspt <= 50.0 ? 20.0 : 1000.0 / avgMspt;
        double tps = Math.max(0.0, Math.min(20.0, Math.min(wallTps, msptTps)));

        JsonObject out = new JsonObject();
        out.addProperty("seq", SNAP_SEQ.incrementAndGet());
        out.addProperty("mspt", avgMspt);
        out.addProperty("msptMax", maxMspt);
        out.addProperty("tps", tps);
        out.addProperty("window", window);

        // Phases breakdown (stacked bar vs 50 ms budget).
        // tickChunk runs inside ServerChunkCache#tick, so subtract randomTicks from chunkSource to avoid double-counting.
        long entNs = bucket.entityTotalNs.sum();
        long beNs = bucket.beTotalNs.sum();
        long randNs = bucket.randomTotalNs.sum();
        long schedNs = bucket.scheduledTotalNs.sum();
        long chunkSrcNs = bucket.chunkSourceTotalNs.sum();
        long chunkMgmtNs = Math.max(0L, chunkSrcNs - randNs);

        double entMs = ms(entNs, window);
        double beMs = ms(beNs, window);
        double randMs = ms(randNs, window);
        double schedMs = ms(schedNs, window);
        double chunkMgmtMs = ms(chunkMgmtNs, window);
        double measuredSum = entMs + beMs + randMs + schedMs + chunkMgmtMs;
        double otherMs = Math.max(0.0, avgMspt - measuredSum);

        JsonObject phases = new JsonObject();
        phases.addProperty("entities", entMs);
        phases.addProperty("blockEntities", beMs);
        phases.addProperty("randomTicks", randMs);
        phases.addProperty("scheduledTicks", schedMs);
        phases.addProperty("chunkMgmt", chunkMgmtMs);
        phases.addProperty("other", otherMs);
        JsonObject hooks = new JsonObject();
        hooks.addProperty("entities", entityHookSeen);
        hooks.addProperty("blockEntities", beHookSeen);
        hooks.addProperty("randomTicks", randomHookSeen);
        hooks.addProperty("scheduledTicks", scheduledHookSeen);
        hooks.addProperty("chunkMgmt", chunkSourceHookSeen);
        phases.add("hooks", hooks);
        out.add("phases", phases);

        Map<ResourceKey<Level>, Map<String, Set<Long>>> nextBeChunks = new HashMap<>();
        Map<ResourceKey<Level>, Map<String, Long>> nextBeHotPos = new HashMap<>();
        JsonArray dims = new JsonArray();

        for (ServerLevel level : server.getAllLevels()) {
            DimAcc a = bucket.dims.getOrDefault(level.dimension(), new DimAcc());
            JsonObject d = new JsonObject();
            d.addProperty("dim", level.dimension().location().toString());
            int total = 0;

            for (Entity ignored : level.getAllEntities())
                total++;

            double dEntMs = ms(a.entityNs.sum(), window);
            double dBeMs = ms(a.beNs.sum(), window);
            double dRandMs = ms(a.randomNs.sum(), window);
            double dSchedMs = ms(a.scheduledNs.sum(), window);
            double dChunkMgmtMs = ms(Math.max(0L, a.chunkSourceNs.sum() - a.randomNs.sum()), window);

            d.addProperty("loaded", total);
            d.addProperty("players", level.players().size());
            d.addProperty("ticking", Math.round(a.entityCount.sum() / (double) window));
            d.addProperty("ms", dEntMs);
            d.addProperty("beTicking", Math.round(a.beCount.sum() / (double) window));
            d.addProperty("beMs", dBeMs);
            d.addProperty("dimMs", dEntMs + dBeMs + dRandMs + dSchedMs + dChunkMgmtMs);

            // Entity types
            JsonArray types = new JsonArray();
            a.entityTypes.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<EntityType<?>, Stat> e) -> e.getValue().ns.sum()).reversed())
                    .limit(MAX_TYPES)
                    .forEach(e -> {
                        JsonObject t = new JsonObject();
                        t.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(e.getKey()).toString());
                        t.addProperty("count", Math.max(1, Math.round(e.getValue().count.sum() / (double) window)));
                        t.addProperty("ms", ms(e.getValue().ns.sum(), window));
                        types.add(t);
                    });
            d.add("types", types);

            // Entity chunks
            JsonArray chunks = new JsonArray();
            a.entityChunks.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<Long, ChunkStat> e) -> e.getValue().ns.sum()).reversed())
                    .limit(MAX_CHUNKS)
                    .forEach(e -> {
                        ChunkPos pos = new ChunkPos(e.getKey());
                        ChunkStat c = e.getValue();
                        JsonObject o = new JsonObject();
                        o.addProperty("cx", pos.x);
                        o.addProperty("cz", pos.z);
                        o.addProperty("count", Math.max(1, Math.round(c.count.sum() / (double) window)));
                        o.addProperty("ms", ms(c.ns.sum(), window));
                        JsonArray top = new JsonArray();

                        c.types.entrySet().stream()
                                .sorted(Comparator.comparingLong((Map.Entry<EntityType<?>, Stat> t) -> t.getValue().ns.sum()).reversed())
                                .limit(3)
                                .forEach(t -> {
                                    JsonArray pair = new JsonArray();
                                    pair.add(BuiltInRegistries.ENTITY_TYPE.getKey(t.getKey()).toString());
                                    pair.add(Math.max(1, Math.round(t.getValue().count.sum() / (double) window)));
                                    top.add(pair);
                                });

                        o.add("top", top);
                        chunks.add(o);
                    });
            d.add("chunks", chunks);

            // Block entity types + save chunk index for Locate/Tp
            Map<String, Set<Long>> dimBeChunks = new HashMap<>();
            Map<String, Long> dimBeHot = new HashMap<>();
            JsonArray beTypes = new JsonArray();
            a.beTypes.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<String, BeStat> e) -> e.getValue().ns.sum()).reversed())
                    .limit(MAX_TYPES)
                    .forEach(e -> {
                        BeStat s = e.getValue();
                        JsonObject t = new JsonObject();
                        t.addProperty("type", e.getKey());
                        t.addProperty("count", Math.max(1, Math.round(s.count.sum() / (double) window)));
                        t.addProperty("ms", ms(s.ns.sum(), window));
                        if (s.hotPosLong != Long.MIN_VALUE) {
                            BlockPos hp = BlockPos.of(s.hotPosLong);
                            t.addProperty("hx", hp.getX());
                            t.addProperty("hy", hp.getY());
                            t.addProperty("hz", hp.getZ());
                            dimBeHot.put(e.getKey(), s.hotPosLong);
                        }
                        dimBeChunks.put(e.getKey(), new HashSet<>(s.chunks));
                        beTypes.add(t);
                    });
            d.add("beTypes", beTypes);
            nextBeChunks.put(level.dimension(), dimBeChunks);
            nextBeHotPos.put(level.dimension(), dimBeHot);

            // Block entity chunks
            JsonArray beChunks = new JsonArray();
            a.beChunks.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<Long, BeChunkStat> e) -> e.getValue().ns.sum()).reversed())
                    .limit(MAX_CHUNKS)
                    .forEach(e -> {
                        ChunkPos pos = new ChunkPos(e.getKey());
                        BeChunkStat c = e.getValue();
                        JsonObject o = new JsonObject();
                        o.addProperty("cx", pos.x);
                        o.addProperty("cz", pos.z);
                        o.addProperty("count", Math.max(1, Math.round(c.count.sum() / (double) window)));
                        o.addProperty("ms", ms(c.ns.sum(), window));
                        if (c.hotPosLong != Long.MIN_VALUE) {
                            BlockPos hp = BlockPos.of(c.hotPosLong);
                            o.addProperty("hx", hp.getX());
                            o.addProperty("hy", hp.getY());
                            o.addProperty("hz", hp.getZ());
                        }
                        JsonArray top = new JsonArray();
                        c.types.entrySet().stream()
                                .sorted(Comparator.comparingLong((Map.Entry<String, Stat> t) -> t.getValue().ns.sum()).reversed())
                                .limit(3)
                                .forEach(t -> {
                                    JsonArray pair = new JsonArray();
                                    pair.add(t.getKey());
                                    pair.add(Math.max(1, Math.round(t.getValue().count.sum() / (double) window)));
                                    top.add(pair);
                                });
                        o.add("top", top);
                        beChunks.add(o);
                    });
            d.add("beChunks", beChunks);

            // Combined chunks (entities + block entities)
            Set<Long> allChunkKeys = new HashSet<>(a.entityChunks.keySet());
            allChunkKeys.addAll(a.beChunks.keySet());
            JsonArray allChunks = new JsonArray();
            allChunkKeys.stream()
                    .sorted(Comparator.comparingLong((Long ck) -> {
                        ChunkStat ec = a.entityChunks.get(ck);
                        BeChunkStat bc = a.beChunks.get(ck);
                        return (ec == null ? 0L : ec.ns.sum()) + (bc == null ? 0L : bc.ns.sum());
                    }).reversed())
                    .limit(MAX_CHUNKS)
                    .forEach(ck -> {
                        ChunkPos pos = new ChunkPos(ck);
                        ChunkStat ec = a.entityChunks.get(ck);
                        BeChunkStat bc = a.beChunks.get(ck);
                        long eNs = ec == null ? 0L : ec.ns.sum();
                        long bNs = bc == null ? 0L : bc.ns.sum();
                        long eCnt = ec == null ? 0L : Math.max(1, Math.round(ec.count.sum() / (double) window));
                        long bCnt = bc == null ? 0L : Math.max(1, Math.round(bc.count.sum() / (double) window));
                        JsonObject o = new JsonObject();
                        o.addProperty("cx", pos.x);
                        o.addProperty("cz", pos.z);
                        o.addProperty("eCount", eCnt);
                        o.addProperty("beCount", bCnt);
                        o.addProperty("count", eCnt + bCnt);
                        o.addProperty("eMs", ms(eNs, window));
                        o.addProperty("beMs", ms(bNs, window));
                        o.addProperty("ms", ms(eNs + bNs, window));

                        // Top 3 contributors across both entities and block entities
                        record Contrib(String kind, String id, long cnt, long ns) {
                        }
                        List<Contrib> contribs = new ArrayList<>();
                        if (ec != null) {
                            ec.types.forEach((et, st) -> contribs.add(new Contrib("e",
                                    BuiltInRegistries.ENTITY_TYPE.getKey(et).toString(),
                                    Math.max(1, Math.round(st.count.sum() / (double) window)), st.ns.sum())));
                        }
                        if (bc != null) {
                            bc.types.forEach((bt, st) -> contribs.add(new Contrib("b",
                                    bt,
                                    Math.max(1, Math.round(st.count.sum() / (double) window)), st.ns.sum())));
                        }
                        contribs.sort(Comparator.comparingLong(Contrib::ns).reversed());
                        JsonArray top = new JsonArray();
                        for (int i = 0; i < Math.min(3, contribs.size()); i++) {
                            Contrib c = contribs.get(i);
                            JsonArray triple = new JsonArray();
                            triple.add(c.kind());
                            triple.add(c.id());
                            triple.add(c.cnt());
                            top.add(triple);
                        }
                        o.add("top", top);
                        allChunks.add(o);
                    });
            d.add("allChunks", allChunks);
            dims.add(d);
        }

        lastBeChunks = nextBeChunks;
        lastBeHotPos = nextBeHotPos;
        out.add("dims", dims);
        return out;
    }

    // ---- locate & teleport ----

    public record LocateOutcome(JsonObject highlight, boolean teleported, String message, boolean error) {
    }

    /**
     * Resolves highlight targets (up to {@link #MAX_HIGHLIGHT} entities or block entities, plus optional chunk bounds)
     * and optionally teleports {@code player} there (switching dimensions first when needed).
     */
    public static LocateOutcome locate(
            ServerPlayer player,
            String kind,
            ResourceLocation dimId,
            String typeId,
            Integer cx,
            Integer cz,
            String label,
            double rowMs,
            boolean teleport) {
        if (dimId == null)
            return new LocateOutcome(null, false, "Unknown dimension.", true);

        ResourceKey<Level> dimKey = ResourceKey.create(Registries.DIMENSION, dimId);
        ServerLevel level = player.server.getLevel(dimKey);

        if (level == null)
            return new LocateOutcome(null, false, "Unknown dimension: " + dimId, true);

        boolean sameDim = player.serverLevel() == level;
        double px = player.getX(), py = player.getY(), pz = player.getZ();

        JsonObject hl = new JsonObject();
        hl.addProperty("dim", dimId.toString());
        hl.addProperty("kind", kind);
        hl.addProperty("label", label == null ? "" : label);
        hl.addProperty("ms", rowMs);
        hl.addProperty("durationMs", HIGHLIGHT_DURATION_MS);

        JsonArray entities = new JsonArray();
        JsonArray blocks = new JsonArray();
        double tx = 0, ty = 0, tz = 0;
        boolean hasTarget = false;

        switch (kind) {
            case "entity_type" -> {
                ResourceLocation rl = ResourceLocation.tryParse(typeId == null ? "" : typeId);
                EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);

                if (type == null)
                    return new LocateOutcome(null, false, "Unknown entity type.", true);

                List<Entity> matches = new ArrayList<>();

                for (Entity e : level.getAllEntities()) {
                    if (e instanceof Player || e.isRemoved())
                        continue;

                    if (e.getType() == type)
                        matches.add(e);
                }

                if (matches.isEmpty())
                    return new LocateOutcome(null, false, "No entities of that type are loaded right now.", true);

                if (sameDim) {
                    matches.sort(Comparator.comparingDouble(e -> e.distanceToSqr(px, py, pz)));
                } else {
                    // Pick the densest chunk first when locating in another dimension.
                    Map<Long, Integer> chunkCounts = new HashMap<>();

                    for (Entity e : matches)
                        chunkCounts.merge(e.chunkPosition().toLong(), 1, Integer::sum);

                    long bestChunk = chunkCounts.entrySet().stream()
                            .max(Map.Entry.comparingByValue())
                            .map(Map.Entry::getKey)
                            .orElse(matches.get(0).chunkPosition().toLong());
                    double bx = ChunkPos.getX(bestChunk) * 16 + 8.0;
                    double bz = ChunkPos.getZ(bestChunk) * 16 + 8.0;
                    matches.sort(Comparator.comparingDouble(e -> {
                        double dx = e.getX() - bx, dz = e.getZ() - bz;
                        return dx * dx + dz * dz;
                    }));
                }

                Entity first = matches.get(0);
                tx = first.getX();
                ty = first.getY() + 0.5;
                tz = first.getZ();
                hasTarget = true;

                for (int i = 0; i < Math.min(MAX_HIGHLIGHT, matches.size()); i++)
                    entities.add(encodeEntity(matches.get(i)));

                hl.addProperty("totalFound", matches.size());
            }
            case "entity_chunk", "chunk" -> {
                if (cx == null || cz == null)
                    return new LocateOutcome(null, false, "Missing chunk coordinates.", true);

                hl.addProperty("cx", cx);
                hl.addProperty("cz", cz);

                List<Entity> inChunk = new ArrayList<>();

                for (Entity e : level.getAllEntities()) {
                    if (e instanceof Player || e.isRemoved())
                        continue;

                    ChunkPos cp = e.chunkPosition();

                    if (cp.x == cx && cp.z == cz)
                        inChunk.add(e);
                }

                if (sameDim)
                    inChunk.sort(Comparator.comparingDouble(e -> e.distanceToSqr(px, py, pz)));

                for (int i = 0; i < Math.min(MAX_HIGHLIGHT, inChunk.size()); i++)
                    entities.add(encodeEntity(inChunk.get(i)));

                if (kind.equals("chunk")) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);

                    if (chunk != null) {
                        List<BlockPos> bes = new ArrayList<>();

                        for (BlockEntity be : chunk.getBlockEntities().values()) {
                            if (!be.isRemoved())
                                bes.add(be.getBlockPos());
                        }

                        if (sameDim)
                            bes.sort(Comparator.comparingDouble(bp -> bp.distToCenterSqr(px, py, pz)));

                        int room = Math.max(0, MAX_HIGHLIGHT - entities.size());

                        for (int i = 0; i < Math.min(room, bes.size()); i++)
                            blocks.add(encodeBlock(bes.get(i)));
                    }
                }

                tx = cx * 16 + 8.5;
                tz = cz * 16 + 8.5;
                ty = safeChunkY(level, (int) Math.floor(tx), (int) Math.floor(tz),
                        inChunk.isEmpty() ? null : inChunk.get(0).blockPosition());
                hasTarget = true;
            }
            case "be_type" -> {
                if (typeId == null || typeId.isEmpty())
                    return new LocateOutcome(null, false, "Missing block entity type.", true);

                List<BlockPos> found = collectBlockEntitiesOfType(level, dimKey, typeId);

                if (found.isEmpty())
                    return new LocateOutcome(null, false, "No block entities of that type are loaded right now.", true);

                if (sameDim) {
                    found.sort(Comparator.comparingDouble(bp -> bp.distToCenterSqr(px, py, pz)));
                } else {
                    Long hot = lastBeHotPos.getOrDefault(dimKey, Map.of()).get(typeId);

                    if (hot != null) {
                        BlockPos hp = BlockPos.of(hot);
                        found.sort(Comparator.comparingDouble(bp -> bp.distSqr(hp)));
                    }
                }

                BlockPos first = found.get(0);
                tx = first.getX() + 0.5;
                ty = first.getY() + 1.1;
                tz = first.getZ() + 0.5;
                hasTarget = true;

                for (int i = 0; i < Math.min(MAX_HIGHLIGHT, found.size()); i++)
                    blocks.add(encodeBlock(found.get(i)));

                hl.addProperty("totalFound", found.size());
            }
            case "be_chunk" -> {
                if (cx == null || cz == null)
                    return new LocateOutcome(null, false, "Missing chunk coordinates.", true);

                hl.addProperty("cx", cx);
                hl.addProperty("cz", cz);
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                List<BlockPos> bes = new ArrayList<>();

                if (chunk != null) {
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        if (!be.isRemoved())
                            bes.add(be.getBlockPos());
                    }
                }

                if (sameDim)
                    bes.sort(Comparator.comparingDouble(bp -> bp.distToCenterSqr(px, py, pz)));

                for (int i = 0; i < Math.min(MAX_HIGHLIGHT, bes.size()); i++)
                    blocks.add(encodeBlock(bes.get(i)));

                tx = cx * 16 + 8.5;
                tz = cz * 16 + 8.5;
                ty = safeChunkY(level, (int) Math.floor(tx), (int) Math.floor(tz), bes.isEmpty() ? null : bes.get(0));
                hasTarget = true;
            }
            default -> {
                return new LocateOutcome(null, false, "Unknown locate target.", true);
            }
        }

        hl.addProperty("tx", tx);
        hl.addProperty("ty", ty);
        hl.addProperty("tz", tz);
        hl.add("entities", entities);
        hl.add("blocks", blocks);

        if (teleport && hasTarget) {
            player.teleportTo(level, tx, ty, tz, player.getYRot(), player.getXRot());
            return new LocateOutcome(hl, true, "Teleported and highlighted.", false);
        }

        int count = entities.size() + blocks.size();
        String whereMsg = sameDim ? "" : " in " + dimId.getPath() + " (use Tp to travel there)";
        String msg = count > 0
                ? "Highlighted " + count + (hl.has("cx") ? " target(s) + chunk" : " target(s)") + " for 15 s" + whereMsg + "."
                : "Highlighted chunk for 15 s" + whereMsg + ".";
        return new LocateOutcome(hl, false, msg, false);
    }

    private static List<BlockPos> collectBlockEntitiesOfType(ServerLevel level, ResourceKey<Level> dimKey, String typeId) {
        Set<Long> chunkLongs = new HashSet<>();
        Map<String, Set<Long>> byType = lastBeChunks.get(dimKey);

        if (byType != null && byType.containsKey(typeId))
            chunkLongs.addAll(byType.get(typeId));

        DimAcc cur = CURRENT.get().dims.get(dimKey);

        if (cur != null) {
            BeStat st = cur.beTypes.get(typeId);

            if (st != null)
                chunkLongs.addAll(st.chunks);
        }

        List<BlockPos> out = new ArrayList<>();

        for (long cl : chunkLongs) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(cl), ChunkPos.getZ(cl));

            if (chunk == null)
                continue;

            for (BlockEntity be : chunk.getBlockEntities().values()) {
                if (be.isRemoved())
                    continue;

                ResourceLocation key = BlockEntityType.getKey(be.getType());

                if (key != null && typeId.equals(key.toString()))
                    out.add(be.getBlockPos().immutable());
            }
        }

        if (out.isEmpty()) {
            Long hot = lastBeHotPos.getOrDefault(dimKey, Map.of()).get(typeId);

            if (hot != null)
                out.add(BlockPos.of(hot));
        }

        return out;
    }

    private static double safeChunkY(ServerLevel level, int x, int z, BlockPos sample) {
        // In ceiling dimensions (the Nether), MOTION_BLOCKING returns the bedrock roof (y = 128).
        // Prefer the sample entity/BE's height there so Tp lands inside the cavern instead of on the roof.
        if (level.dimensionType().hasCeiling() && sample != null)
            return sample.getY() + 1.0;

        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);

        if (h <= level.getMinBuildHeight() && sample != null)
            return sample.getY() + 1.0;

        return h + 1.0;
    }

    private static JsonObject encodeEntity(Entity e) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", e.getUUID().toString());
        o.addProperty("x", e.getX());
        o.addProperty("y", e.getY());
        o.addProperty("z", e.getZ());
        o.addProperty("w", e.getBbWidth());
        o.addProperty("h", e.getBbHeight());
        return o;
    }

    private static JsonArray encodeBlock(BlockPos bp) {
        JsonArray a = new JsonArray();
        a.add(bp.getX());
        a.add(bp.getY());
        a.add(bp.getZ());
        return a;
    }

    // ---- kill ----

    /**
     * One kill target: a dimension plus an entity type, a chunk, or both. {@code keepNamed} spares entities with a
     * custom name, a tamed owner, or a leash, {@code keepVillagers} villagers and wandering traders; players are never touched.
     */
    public record Target(ResourceLocation dim, ResourceLocation type, Integer cx, Integer cz) {
    }

    public static int kill(MinecraftServer server, List<Target> targets, boolean keepNamed, boolean keepVillagers) {
        int killed = 0;

        for (Target t : targets) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, t.dim()));

            if (level == null)
                continue;

            EntityType<?> type = t.type() == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(t.type()).orElse(null);

            if (t.type() != null && type == null)
                continue;

            List<Entity> hit = new ArrayList<>();

            for (Entity e : level.getAllEntities()) {
                if (e instanceof Player || e.isRemoved())
                    continue;

                if (type != null && e.getType() != type)
                    continue;

                if (t.cx() != null) {
                    ChunkPos p = e.chunkPosition();

                    if (p.x != t.cx() || p.z != t.cz())
                        continue;
                }

                if (keepNamed && spared(e))
                    continue;

                if (keepVillagers && isVillager(e.getType()))
                    continue;

                hit.add(e);
            }

            for (Entity e : hit) {
                e.discard();
                killed++;
            }
        }

        return killed;
    }

    /** What "villagers" means for Kill all, on both sides. */
    public static boolean isVillager(EntityType<?> type) {
        return type == EntityType.VILLAGER || type == EntityType.WANDERING_TRADER;
    }

    private static boolean spared(Entity e) {
        if (e.hasCustomName())
            return true;

        if (e instanceof OwnableEntity o && o.getOwnerUUID() != null)
            return true;

        return e instanceof Mob m && m.isLeashed();
    }
}
