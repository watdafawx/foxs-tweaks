package dev.watdafawx.foxstweaks.wires.engine;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.buuz135.industrialforegoingsouls.capabilities.ISoulHandler;
import com.buuz135.industrialforegoingsouls.capabilities.SoulCapabilities;
import com.buuz135.industrialforegoingsouls.config.ConfigSoulSurge;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The soul wires of all networks. Each block at the end of one is sped up as by that many Soul Surges, and pays what they would: one soul each,
 * good for {@code SOUL_TIME} ticks. A block has six sides, so surges standing beside it and all wires to it never add up to more than six.
 *
 * <p>Only loaded with Industrial Foregoing Souls.
 */
public final class WireSouls {
    private static final ResourceLocation SURGE = ResourceLocation.fromNamespaceAndPath("industrialforegoingsouls", "soul_surge");
    private static final TagKey<Block> CANT = tag("industrialforegoingsouls", "cant_accelerate"), DISALLOWED = tag("c", "tick_acceleration_disallowed");
    private static final boolean APPLIED = ModList.get().isLoaded("ae2") && ModList.get().isLoaded("soulplied_energistics");
    /** What ME Soul Card knows us as: one block is not sped up by its card and by us. */
    private static final String LOCK_OWNER = "foxstweaks:wire";

    /** Time left of the souls a wire has paid for one block, and how many surges they were. Editing the wire keeps it, or that would be free. */
    private static final class Paid {
        int level, time;
    }

    private record Key(UUID net, int wire, GlobalPos at) {
    }

    private static final Map<Key, Paid> paid = new HashMap<>();
    private static Set<GlobalPos> locked = new HashSet<>();

    public static void init() {
        NeoForge.EVENT_BUS.addListener(WireSouls::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            paid.clear();
            locked.clear();
        });
    }

    private static TagKey<Block> tag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var store = WireStore.get(server);
        /* Surges on each block so far this tick, those of blocks and of wires. */
        var used = new HashMap<GlobalPos, Integer>();
        var now = new HashSet<GlobalPos>();

        for (var net : store.nets()) {
            var wires = new ArrayList<Wire>();

            for (var wire : net.graph.wires().values())
                if (wire.kind() == Kind.SOUL && wire.enabled())
                    wires.add(wire);

            wires.sort(Comparator.comparingInt(Wire::priority).reversed());

            for (var wire : wires) {
                var from = WireEngine.nodes(server, net, wire.from());
                var to = WireEngine.nodes(server, net, wire.to());
                var status = from == null || to == null ? Status.PAUSED : run(server, net.id, wire, from, to, used, now);
                store.status(net.id).put(wire.id(), status);
            }
        }

        paid.keySet().removeIf(key -> {
            var net = store.net(key.net);
            return net == null || !net.graph.wires().containsKey(key.wire);
        });

        for (var at : locked)
            if (!now.contains(at))
                lock(server, at, "release");

        locked = now;
    }

    /** {@link Status#FULL}: nothing there to speed up. {@link Status#NOTHING_TO_MOVE}: no souls. */
    private static Status run(MinecraftServer server, UUID net, Wire wire, List<NodeRef> from, List<NodeRef> to, Map<GlobalPos, Integer> used,
            Set<GlobalPos> now) {
        var result = Status.FULL;

        for (var node : to) {
            var level = level(server, node);
            var pos = node.pos();

            if (level == null || !level.isLoaded(pos) || !level.shouldTickBlocksAt(pos)) {
                if (result == Status.FULL)
                    result = Status.UNLOADED;

                continue;
            }

            var state = level.getBlockState(pos);
            var entity = level.getBlockEntity(pos);
            var ticks = entity != null && ticker(level, state, entity) != null;

            if (state.is(CANT) || state.is(DISALLOWED) || !ticks && !state.isRandomlyTicking())
                continue;

            var at = GlobalPos.of(level.dimension(), pos);
            var taken = used.computeIfAbsent(at, p -> surges(level, pos));
            var wanted = Math.min(wire.boost(), Wire.MAX_BOOST - taken);

            // Another one has the block: a surge, a wire or a soul card.
            if (wanted <= 0 || !now.contains(at) && !lock(server, at, "tryAcquire")) {
                result = Status.MOVING;
                continue;
            }

            now.add(at);
            var key = new Key(net, wire.id(), at);
            var paying = paid.computeIfAbsent(key, k -> new Paid());

            if (paying.time <= 0) {
                paying.level = draw(server, wire, from, wanted);
                paying.time = paying.level > 0 ? ConfigSoulSurge.SOUL_TIME : 0;
            } else if (wanted > paying.level)
                paying.level += draw(server, wire, from, wanted - paying.level);

            var surges = Math.min(paying.level, wanted);

            if (surges <= 0) {
                if (result != Status.MOVING)
                    result = Status.NOTHING_TO_MOVE;

                continue;
            }

            paying.time--;
            used.put(at, taken + surges);
            boost(level, pos, surges);

            // Something to see on the block without the Wire Tool: a soul now and then, more for more surges.
            if (level.random.nextInt(40) < surges)
                level.sendParticles(ParticleTypes.SCULK_SOUL, pos.getX() + level.random.nextDouble(), pos.getY() + 1.05, pos.getZ() + level.random.nextDouble(), 1, 0, 0, 0, 0.02);
            result = Status.MOVING;
        }

        return result;
    }

    private static ServerLevel level(MinecraftServer server, NodeRef node) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));
    }

    /** What {@code surges} Soul Surges do in one tick. */
    private static void boost(ServerLevel level, BlockPos pos, int surges) {
        for (var i = 0; i < surges; i++) {
            var state = level.getBlockState(pos);
            var entity = level.getBlockEntity(pos);

            if (entity != null) {
                for (var t = 0; t < ConfigSoulSurge.ACCELERATION_TICK && !entity.isRemoved(); t++)
                    tickBlock(level, pos, entity);
            } else if (state.isRandomlyTicking() && level.random.nextDouble() <= ConfigSoulSurge.RANDOM_TICK_ACCELERATION_CHANCE) {
                for (var t = 0; t < ConfigSoulSurge.BLOCK_ACCELERATION_TICK; t++)
                    level.getBlockState(pos).randomTick(level, pos, level.random);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> BlockEntityTicker<T> ticker(Level level, BlockState state, T entity) {
        return state.getTicker(level, (BlockEntityType<T>) entity.getType());
    }

    private static <T extends BlockEntity> void tickBlock(Level level, BlockPos pos, T entity) {
        var state = entity.getBlockState();
        var ticker = ticker(level, state, entity);

        if (ticker != null)
            ticker.tick(level, pos, state, entity);
    }

    /** The Soul Surges at work on that block. */
    private static int surges(ServerLevel level, BlockPos pos) {
        var count = 0;

        for (var side : Direction.values()) {
            var at = pos.relative(side);

            if (!level.isLoaded(at))
                continue;

            var state = level.getBlockState(at);

            if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(SURGE))
                continue;

            var on = true;
            var faces = false;

            for (var property : state.getProperties()) {
                if (property instanceof BooleanProperty enabled && enabled.getName().equals("enabled"))
                    on = state.getValue(enabled);
                else if (property instanceof DirectionProperty facing)
                    faces = state.getValue(facing) == side;
            }

            if (on && faces)
                count++;
        }

        return count;
    }

    /** Up to {@code amount} souls from the start of the wire: a Soul Laser Base, an ME Interface that stocks them, or ME storage itself. */
    private static int draw(MinecraftServer server, Wire wire, List<NodeRef> from, int amount) {
        var got = 0;

        for (var node : from) {
            var level = level(server, node);

            if (level == null || !level.isLoaded(node.pos()))
                continue;

            if (node.storageNetwork() && APPLIED)
                got += MeSouls.take(level, node.pos(), amount - got);
            else
                for (var side : Direction.values()) {
                    if (got >= amount || wire.fromSide().isPresent() && wire.fromSide().get() != side)
                        continue;

                    var handler = level.getCapability(SoulCapabilities.BLOCK, node.pos(), side);

                    if (handler != null)
                        got += handler.drain(amount - got, ISoulHandler.Action.EXECUTE);
                }

            if (got >= amount)
                break;
        }

        return got;
    }

    // ---- ME Soul Card

    private static Method tryAcquire, release;
    private static boolean card = ModList.get().isLoaded("mesoulcard");

    /** True when we may speed it up: without the card that is always. */
    private static boolean lock(MinecraftServer server, GlobalPos at, String what) {
        var level = server.getLevel(at.dimension());

        if (!card || level == null)
            return true;

        try {
            if (tryAcquire == null) {
                var manager = Class.forName("com.mesoulcard.common.SoulAccelerationManager");
                tryAcquire = manager.getMethod("tryAcquire", Level.class, BlockPos.class, String.class);
                release = manager.getMethod("release", Level.class, BlockPos.class, String.class);
            }

            if (what.equals("release")) {
                release.invoke(null, level, at.pos(), LOCK_OWNER);
                return true;
            }

            return (boolean) tryAcquire.invoke(null, level, at.pos(), LOCK_OWNER);
        } catch (ReflectiveOperationException e) {
            card = false;
            LogUtils.getLogger().warn("Soul wires: ME Soul Card has changed, its locks are not asked", e);
            return true;
        }
    }

    private WireSouls() {
    }
}
