package dev.watdafawx.foxstweaks.entitymon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Entity tick cost, per dimension, per entity type and per chunk. The timing is taken by
 * {@code mixin/ServerLevelEntityTimeMixin} around {@code ServerLevel#tickNonPassenger}, and only while a player has the
 * Entity Monitor open ({@link #touch}); otherwise the mixin costs one volatile read per entity. Costs are summed over a
 * {@link #WINDOW}-tick window and published as one JSON snapshot, so the screen shows stable averages, not a flicker.
 * Passengers are ticked inside their vehicle's tick, so their cost counts toward the vehicle.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class EntityMonitor {
    /** Ticks per published snapshot (2 s). */
    private static final int WINDOW = 40;
    /** Monitoring stops this many ticks after the last request (the screen asks every second). */
    private static final int IDLE_TICKS = 100;
    private static final int MAX_TYPES = 80;
    private static final int MAX_CHUNKS = 60;

    /** Read by the mixin on every entity tick. */
    public static volatile boolean active;

    private static long lastTouch = Long.MIN_VALUE;
    private static int ticks;
    private static long tickStart;
    private static long tickNsSum;
    private static final Map<ResourceKey<Level>, Acc> ACC = new LinkedHashMap<>();
    private static volatile JsonObject published;

    private EntityMonitor() {
    }

    private static final class Stat {
        long ns, count;

        void add(long dt) {
            ns += dt;
            count++;
        }
    }

    private static final class ChunkStat {
        long ns, count;
        final Map<EntityType<?>, Stat> types = new HashMap<>();
    }

    private static final class Acc {
        long ns, count;
        final Map<EntityType<?>, Stat> types = new HashMap<>();
        final Map<Long, ChunkStat> chunks = new HashMap<>();
    }

    /** The screen is open: keep sampling, and return the newest snapshot (null until the first window is done). */
    public static JsonObject touch(MinecraftServer server) {
        lastTouch = server.getTickCount();
        active = true;
        return published;
    }

    /** Called on the server thread by the mixin. */
    public static void record(ServerLevel level, Entity entity, long ns) {
        if (entity instanceof Player)
            return;

        Acc a = ACC.computeIfAbsent(level.dimension(), k -> new Acc());
        a.ns += ns;
        a.count++;
        stat(a.types, entity.getType()).add(ns);
        ChunkStat c = a.chunks.computeIfAbsent(entity.chunkPosition().toLong(), k -> new ChunkStat());
        c.ns += ns;
        c.count++;
        stat(c.types, entity.getType()).add(ns);
    }

    private static Stat stat(Map<EntityType<?>, Stat> map, EntityType<?> type) {
        return map.computeIfAbsent(type, k -> new Stat());
    }

    @SubscribeEvent
    public static void onTickPre(ServerTickEvent.Pre event) {
        if (active)
            tickStart = System.nanoTime();
    }

    @SubscribeEvent
    public static void onTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();

        if (!active)
            return;

        if (server.getTickCount() - lastTouch > IDLE_TICKS) {
            active = false;
            ACC.clear();
            ticks = 0;
            tickNsSum = 0;
            published = null;
            return;
        }

        tickNsSum += System.nanoTime() - tickStart;

        if (++ticks >= WINDOW) {
            published = build(server);
            ACC.clear();
            ticks = 0;
            tickNsSum = 0;
        }
    }

    private static double ms(long ns) {
        return ns / 1_000_000.0 / WINDOW;
    }

    private static JsonObject build(MinecraftServer server) {
        JsonObject out = new JsonObject();
        out.addProperty("mspt", tickNsSum / 1_000_000.0 / WINDOW);
        out.addProperty("window", WINDOW);
        JsonArray dims = new JsonArray();

        for (ServerLevel level : server.getAllLevels()) {
            Acc a = ACC.getOrDefault(level.dimension(), new Acc());
            JsonObject d = new JsonObject();
            d.addProperty("dim", level.dimension().location().toString());
            int total = 0;

            for (Entity ignored : level.getAllEntities())
                total++;

            d.addProperty("loaded", total);
            d.addProperty("players", level.players().size());
            d.addProperty("ticking", Math.round(a.count / (double) WINDOW));
            d.addProperty("ms", ms(a.ns));
            JsonArray types = new JsonArray();

            a.types.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<EntityType<?>, Stat> e) -> e.getValue().ns).reversed())
                    .limit(MAX_TYPES)
                    .forEach(e -> {
                        JsonObject t = new JsonObject();
                        t.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(e.getKey()).toString());
                        t.addProperty("count", Math.max(1, Math.round(e.getValue().count / (double) WINDOW)));
                        t.addProperty("ms", ms(e.getValue().ns));
                        types.add(t);
                    });

            d.add("types", types);
            JsonArray chunks = new JsonArray();

            a.chunks.entrySet().stream()
                    .sorted(Comparator.comparingLong((Map.Entry<Long, ChunkStat> e) -> e.getValue().ns).reversed())
                    .limit(MAX_CHUNKS)
                    .forEach(e -> {
                        ChunkPos pos = new ChunkPos(e.getKey());
                        ChunkStat c = e.getValue();
                        JsonObject o = new JsonObject();
                        o.addProperty("cx", pos.x);
                        o.addProperty("cz", pos.z);
                        o.addProperty("count", Math.max(1, Math.round(c.count / (double) WINDOW)));
                        o.addProperty("ms", ms(c.ns));
                        JsonArray top = new JsonArray();

                        c.types.entrySet().stream()
                                .sorted(Comparator.comparingLong((Map.Entry<EntityType<?>, Stat> t) -> t.getValue().ns).reversed())
                                .limit(3)
                                .forEach(t -> {
                                    JsonArray pair = new JsonArray();
                                    pair.add(BuiltInRegistries.ENTITY_TYPE.getKey(t.getKey()).toString());
                                    pair.add(Math.max(1, Math.round(t.getValue().count / (double) WINDOW)));
                                    top.add(pair);
                                });

                        o.add("top", top);
                        chunks.add(o);
                    });

            d.add("chunks", chunks);
            dims.add(d);
        }

        out.add("dims", dims);
        return out;
    }

    // ---- kill ----

    /**
     * One kill target: a dimension plus an entity type, a chunk, or both. {@code keepNamed} spares entities with a
     * custom name, a tamed owner, or a leash; players are never touched.
     */
    public record Target(ResourceLocation dim, ResourceLocation type, Integer cx, Integer cz) {
    }

    public static int kill(MinecraftServer server, List<Target> targets, boolean keepNamed) {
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

                hit.add(e);
            }

            for (Entity e : hit) {
                e.discard();
                killed++;
            }
        }

        return killed;
    }

    private static boolean spared(Entity e) {
        if (e.hasCustomName())
            return true;

        if (e instanceof OwnableEntity o && o.getOwnerUUID() != null)
            return true;

        return e instanceof Mob m && m.isLeashed();
    }
}
