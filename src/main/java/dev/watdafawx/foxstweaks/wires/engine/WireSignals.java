package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import dev.watdafawx.foxstweaks.mixin.RedStoneWireBlockInvoker;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SignalGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The redstone wires of all networks. Each tick it reads the blocks they start at and works out how strongly the blocks at their ends are
 * powered; {@code SignalGetterMixin} then tells whoever asks for the signal around such a block. Blocks hear of it only when it changes.
 *
 * <p>A block that is fed by wires and starts some passes on what it gets, but its own signal is read <i>without</i> what wires give it, and
 * what wires pass on is worked out anew from those readings. So wires that feed each other hold nothing: without a real source it is off.
 *
 * <p>What is saved is what each block was told last. A wire can be taken away while its target is not loaded; the block then still has to
 * hear that its power is gone, or it would stay lit for good.
 */
public final class WireSignals extends SavedData {
    private static final Factory<WireSignals> FACTORY = new Factory<>(WireSignals::new, WireSignals::load);
    /** A signal reaches a block through the one beside it. */
    private static final int AROUND = 2;

    /** Null while no server runs. */
    private static WireSignals now;
    private static final Map<UUID, Plan> plans = new HashMap<>();
    private static List<Spot> spots = List.of();
    private static List<Link> links = List.of();
    /** The block whose own signal is being read, see {@link #at}. */
    private static BlockPos without;

    private final Map<ResourceKey<Level>, Long2IntOpenHashMap> told = new HashMap<>();
    /** Blocks no wire ends at any more are waiting to be loaded and told. */
    private boolean leftovers = true;

    /** The redstone wires of one network, as {@link WireEngine} plans the others. */
    private record Plan(WireGraph graph, int revision, List<Ends> wires, List<Box.Remote> remotes, List<Object> elsewhere) {
    }

    /** @param from null, as is {@code to}: a linked network is out of reach */
    private record Ends(UUID net, Wire wire, List<NodeRef> from, List<NodeRef> to) {
    }

    /** A block wires start or end at. */
    private static final class Spot {
        final GlobalPos at;
        final List<Link> out = new ArrayList<>();
        boolean target, loaded;
        /** It gives on what wires give it: everything but blocks with a signal of their own, such as a torch or a repeater. */
        boolean passes;
        int signal, power;
        /** What stood there when it was last told. Another block in its place knows nothing of the power that has not changed. */
        Block told;

        Spot(GlobalPos at) {
            this.at = at;
        }
    }

    private static final class Link {
        final Ends ends;
        final List<Spot> from = new ArrayList<>(), to = new ArrayList<>();
        int signal;

        Link(Ends ends) {
            this.ends = ends;
        }

        /** What it gives for what it reads. The one place where a wire could do more than hand it on. */
        int gives(int read) {
            return read;
        }
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> now = event.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "foxstweaks_wire_signals"));
        NeoForge.EVENT_BUS.addListener(WireSignals::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            now = null;
            plans.clear();
            spots = List.of();
            links = List.of();
        });
    }

    // ---- asked by the game

    /** How strongly wires power that block, 0 to 15. Asked for every signal in the game, so the common answer comes first. */
    public static int at(SignalGetter level, BlockPos pos) {
        var all = now;

        if (all == null || all.told.isEmpty() || !(level instanceof ServerLevel server) || !server.getServer().isSameThread())
            return 0;

        var here = all.told.get(server.dimension());
        return here == null || pos.equals(without) ? 0 : here.get(pos.asLong());
    }

    // ---- each tick

    private static void tick(ServerTickEvent.Post event) {
        if (now == null)
            return;

        var server = event.getServer();
        var changed = plan(server);

        if (links.isEmpty() && !changed && !now.leftovers)
            return;

        read(server);
        spread();
        status(server);
        now.tell(server, changed);
    }

    /** Whether any wire is new, gone or different. */
    private static boolean plan(MinecraftServer server) {
        var store = WireStore.get(server);
        var changed = plans.keySet().removeIf(id -> store.net(id) == null);

        for (var net : store.nets()) {
            var plan = plans.get(net.id);

            if (plan != null && plan.graph == net.graph && plan.revision == net.graph.revision() && plan.elsewhere.equals(WireEngine.elsewhere(server, net, plan.remotes)))
                continue;

            var next = plan(server, net);
            changed |= plan == null ? !next.wires.isEmpty() : !plan.wires.equals(next.wires);
            plans.put(net.id, next);
        }

        if (!changed)
            return false;

        var known = new LinkedHashMap<GlobalPos, Spot>();
        links = new ArrayList<>();

        for (var plan : plans.values())
            for (var ends : plan.wires) {
                var link = new Link(ends);
                links.add(link);

                if (ends.from == null || ends.to == null)
                    continue;

                for (var node : ends.from) {
                    var spot = known.computeIfAbsent(place(node), Spot::new);
                    spot.out.add(link);
                    link.from.add(spot);
                }

                for (var node : ends.to) {
                    var spot = known.computeIfAbsent(place(node), Spot::new);
                    spot.target = true;
                    link.to.add(spot);
                }
            }

        spots = List.copyOf(known.values());
        return true;
    }

    private static Plan plan(MinecraftServer server, WireNet net) {
        var graph = net.graph;
        var wires = graph.wires().values().stream().filter(w -> w.kind() == Kind.REDSTONE && w.enabled()).toList();
        var remotes = wires.stream().flatMap(w -> Stream.of(w.from(), w.to())).distinct().flatMap(box -> graph.boxes().get(box).remote().stream()).toList();
        return new Plan(graph, graph.revision(),
                wires.stream().map(w -> new Ends(net.id, w, WireEngine.nodes(server, net, w.from()), WireEngine.nodes(server, net, w.to()))).toList(), remotes,
                WireEngine.elsewhere(server, net, remotes));
    }

    private static GlobalPos place(NodeRef node) {
        return GlobalPos.of(ResourceKey.create(Registries.DIMENSION, node.dimension()), node.pos());
    }

    /**
     * Whether the game lets blocks there act. Merely loaded is not enough: looking at a block asks the game for its chunk, which then stays
     * loaded a little longer, so what looks every tick would hold it for good. That kind of loaded does not count here.
     */
    private static boolean runs(ServerLevel level, BlockPos pos) {
        return level.shouldTickBlocksAt(ChunkPos.asLong(pos)) && level.isAreaLoaded(pos, AROUND);
    }

    private static void read(MinecraftServer server) {
        for (var spot : spots) {
            var level = server.getLevel(spot.at.dimension());
            spot.loaded = level != null && runs(level, spot.at.pos());
            spot.power = 0;
            spot.signal = 0;
            spot.passes = false;

            if (spot.loaded && !spot.out.isEmpty())
                own(level, spot);
        }
    }

    /** The signal at a block, leaving out what wires give it. */
    private static void own(ServerLevel level, Spot spot) {
        var pos = spot.at.pos();
        var state = level.getBlockState(pos);
        var dust = state.is(Blocks.REDSTONE_WIRE);
        spot.passes = dust || !state.isSignalSource();

        if (dust) {
            spot.signal = state.getValue(RedStoneWireBlock.POWER);

            // More than wires give it: that came along the ground. Else the dust has to say what it would be without them.
            if (spot.signal == 0 || spot.signal > at(level, pos) || !(state.getBlock() instanceof RedStoneWireBlockInvoker block))
                return;

            without = pos;

            try {
                spot.signal = block.foxstweaks$targetStrength(level, pos);
            } finally {
                without = null;
            }
        } else if (spot.passes) {
            without = pos;

            try {
                spot.signal = level.getBestNeighborSignal(pos);
            } finally {
                without = null;
            }
        } else {
            for (var side : Direction.values())
                spot.signal = Math.max(spot.signal, state.getSignal(level, pos, side));
        }

        spot.signal = Math.clamp(spot.signal, 0, 15);
    }

    /** From the strongest down, so everything is settled the first time it is reached, loops too. */
    private static void spread() {
        var open = new ArrayList<ArrayDeque<Spot>>();

        for (var i = 0; i <= 15; i++)
            open.add(new ArrayDeque<>());

        for (var link : links)
            link.signal = 0;

        for (var spot : spots)
            if (spot.signal > 0)
                open.get(spot.signal).add(spot);

        for (var strength = 15; strength > 0; strength--)
            while (!open.get(strength).isEmpty()) {
                var spot = open.get(strength).poll();

                // It got more meanwhile and was done then.
                if (spot.signal != strength)
                    continue;

                for (var link : spot.out) {
                    var gives = link.gives(strength);

                    if (gives <= link.signal)
                        continue;

                    link.signal = gives;

                    for (var end : link.to) {
                        if (!end.loaded)
                            continue;

                        end.power = Math.max(end.power, gives);

                        if (end.passes && end.signal < gives) {
                            end.signal = gives;
                            open.get(gives).add(end);
                        }
                    }
                }
            }
    }

    private static void status(MinecraftServer server) {
        var store = WireStore.get(server);

        for (var link : links) {
            var ends = link.ends;
            var is = ends.from == null || ends.to == null ? Status.PAUSED
                    : link.from.stream().noneMatch(s -> s.loaded) || link.to.stream().noneMatch(s -> s.loaded) ? Status.UNLOADED
                            : link.signal > 0 ? Status.MOVING : Status.NOTHING_TO_MOVE;
            store.status(ends.net).put(ends.wire.id(), is);
        }
    }

    /** Remembers the new strengths, then has the blocks look: one may ask about another. Those that are not loaded wait. */
    private void tell(MinecraftServer server, boolean changed) {
        var news = new ArrayList<GlobalPos>();
        var ends = changed || leftovers ? new HashMap<GlobalPos, Spot>() : null;

        for (var spot : spots) {
            if (!spot.target)
                continue;

            if (ends != null)
                ends.put(spot.at, spot);

            if (!spot.loaded)
                continue;

            var block = server.getLevel(spot.at.dimension()).getBlockState(spot.at.pos()).getBlock();

            if (set(spot.at, spot.power) || spot.power > 0 && block != spot.told)
                news.add(spot.at);

            spot.told = block;
        }

        if (ends != null) {
            leftovers = false;

            for (var level : told.keySet().stream().toList())
                for (var packed : told.get(level).keySet().toLongArray()) {
                    var at = GlobalPos.of(level, BlockPos.of(packed));

                    if (ends.containsKey(at))
                        continue;

                    if (server.getLevel(level) != null && runs(server.getLevel(level), at.pos())) {
                        set(at, 0);
                        news.add(at);
                    } else {
                        leftovers = true;
                    }
                }
        }

        if (news.isEmpty())
            return;

        told.values().removeIf(Long2IntOpenHashMap::isEmpty);
        setDirty();
        news.forEach(at -> server.getLevel(at.dimension()).neighborChanged(at.pos(), Blocks.REDSTONE_BLOCK, at.pos()));
    }

    private boolean set(GlobalPos at, int power) {
        var here = told.computeIfAbsent(at.dimension(), level -> new Long2IntOpenHashMap());
        return power != (power == 0 ? here.remove(at.pos().asLong()) : here.put(at.pos().asLong(), power));
    }

    // ---- saved

    private static WireSignals load(CompoundTag tag, HolderLookup.Provider registries) {
        var all = new WireSignals();

        for (var level : tag.getAllKeys()) {
            var id = ResourceLocation.tryParse(level);
            var row = tag.getCompound(level);
            long[] at = row.getLongArray("at");
            byte[] power = row.getByteArray("power");

            for (var i = 0; id != null && i < Math.min(at.length, power.length); i++)
                all.told.computeIfAbsent(ResourceKey.create(Registries.DIMENSION, id), l -> new Long2IntOpenHashMap()).put(at[i], Math.clamp(power[i], 0, 15));
        }

        return all;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        told.forEach((level, here) -> {
            var row = new CompoundTag();
            var at = here.keySet().toLongArray();
            var power = new byte[at.length];

            for (var i = 0; i < at.length; i++)
                power[i] = (byte) here.get(at[i]);

            row.putLongArray("at", at);
            row.putByteArray("power", power);
            tag.put(level.location().toString(), row);
        });
        return tag;
    }

    private WireSignals() {
    }
}
