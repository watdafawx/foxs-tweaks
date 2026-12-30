package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.LinkState;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireAccess;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Moves things along the wires of every network. What each network needs for that is worked out once, see {@link Plan}. */
public final class WireEngine {
    /** The longest pause of a wire that has nothing to do. */
    private static final int LONGEST = 40;

    private static final Map<UUID, Plan> plans = new LinkedHashMap<>();
    private static volatile boolean stale;
    /** Those there was no time left for, longest waiting first. */
    private static final ArrayDeque<Late> queue = new ArrayDeque<>();

    /** @param plan when that network has another one by now, this is over */
    private record Late(UUID net, Plan plan, Group group) {
    }


    /**
     * @param tier      the level of the whole network when the plan was made
     * @param remotes   the boxes of linked networks its wires use
     * @param elsewhere how those were when the plan was made, see {@link #elsewhere}
     */
    private record Plan(WireGraph graph, int revision, Tier tier, List<Group> groups, List<Box.Remote> remotes, List<Object> elsewhere) {
    }

    /** When a wire moved something last, and what: its {@link Status} only says how the last try went. For what players see in the world. */
    public static final class Trace {
        public int at = -1000;
        /** An id. Empty for a kind that is only one thing. */
        public String cargo = "";
        Object type;
    }

    private static final Map<UUID, Map<Integer, Trace>> traces = new HashMap<>();

    /** By wire. Without those that never ran since the server started. */
    public static Map<Integer, Trace> traces(UUID network) {
        return traces.getOrDefault(network, Map.of());
    }

    private record Source(int box, Kind kind) {
    }

    /**
     * The wires that take the same from one box, highest priority first.
     *
     * @param phase so that not every network works in the same tick
     */
    private static final class Group {
        final List<Route> routes;
        final int phase;
        /** It is in {@link #queue}. */
        boolean late;
        /** The tick it worked in last after having been late: once is enough. */
        int ran = -1;

        Group(List<Route> routes, int phase) {
            this.routes = routes;
            this.phase = phase;
        }
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(WireEngine::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> WireCrafts.get(event.getServer()).stop());
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            plans.clear();
            traces.clear();
            queue.clear();
        });
        // The filters remember what a tag held.
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent event) -> stale = true);
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var store = WireStore.get(server);
        var now = server.getTickCount();

        if (now % 20 == 0) {
            Transit.get(server).retry(server);
            store.payOwed(server);
            WireCrafts.get(server).tidy(store);
        }

        if (stale) {
            stale = false;
            plans.clear();
        }

        plans.keySet().removeIf(id -> store.net(id) == null);
        traces.keySet().retainAll(plans.keySet());

        for (var net : store.nets()) {
            var plan = plans.get(net.id);

            if (plan == null || plan.graph != net.graph || plan.revision != net.graph.revision() || plan.tier != net.tier()
                    || !plan.elsewhere.equals(elsewhere(server, net, plan.remotes))) {
                plan = plan(server, net);
                plans.put(net.id, plan);
            }
        }

        var budget = ServerConfig.WIRES_TICK_BUDGET.get() * 1_000_000L;
        var end = System.nanoTime() + (budget == 0 ? Long.MAX_VALUE / 2 : budget);

        // Those that had to wait go first and in the order they came, or some would never get their turn.
        while (!queue.isEmpty() && System.nanoTime() <= end) {
            var late = queue.poll();

            if (plans.get(late.net) != late.plan)
                continue;

            late.group.late = false;
            run(server, late.group, last(late.group, now), store.status(late.net), store.missing(late.net), now);
            late.group.ran = now;
        }

        for (var entry : plans.entrySet()) {
            var status = store.status(entry.getKey());
            var missing = store.missing(entry.getKey());

            for (var group : entry.getValue().groups) {
                if (group.late || group.ran == now)
                    continue;

                var last = last(group, now);

                if (last < 0)
                    continue;

                if (System.nanoTime() <= end) {
                    run(server, group, last, status, missing, now);
                    continue;
                }

                group.late = true;
                queue.add(new Late(entry.getKey(), entry.getValue(), group));

                for (var route : group.routes.subList(0, last + 1))
                    route.late = due(route, group, now);
            }
        }
    }

    /**
     * Each wire works in its own rhythm, and one with nothing to do sleeps longer and longer. A lower priority must not get ahead of a
     * sleeping one, though: whenever a wire is up, so are all before it.
     *
     * @return the last wire that is up now, or -1
     */
    private static int last(Group group, int now) {
        var routes = group.routes;
        var last = routes.size() - 1;

        while (last >= 0 && !(now >= routes.get(last).wake && due(routes.get(last), group, now)))
            last--;

        return last;
    }

    private static void run(MinecraftServer server, Group group, int last, Map<Integer, Status> status, Map<Integer, Component> missing, int now) {
        var routes = group.routes;

        for (var i = 0; i <= last; i++) {
            var route = routes.get(i);

            if (!due(route, group, now))
                continue;

            route.late = false;
            var result = route.move(server);

            if (result != route.last) {
                route.last = result;
                status.put(route.wire.id(), result);
            }

            if (!Objects.equals(route.missing, route.told)) {
                route.told = route.missing;
                missing.put(route.wire.id(), route.missing);
                missing.values().removeIf(Objects::isNull);
            }

            // Do not spread the sleepers over the ticks: in a chain of blocks each wire would then wait for the next one to wake, one after the
            // other, where now all go on in the same tick. When they are too many for one tick, the budget spreads them.
            route.delay = result == Status.MOVING ? 1 : Math.min(LONGEST, route.delay * 2);
            route.wake = now + route.delay;
        }
    }

    /** By the clock and not since the last time: changing a wire over and over must not make it faster. */
    private static boolean due(Route route, Group group, int now) {
        var interval = route.interval();
        return interval == 1 || route.late || Math.floorMod(now + group.phase, interval) == 0;
    }

    private static Plan plan(MinecraftServer server, WireNet net) {
        var graph = net.graph;
        var status = WireStore.get(server).status(net.id);
        var groups = new LinkedHashMap<Source, List<Route>>();
        var moved = traces.computeIfAbsent(net.id, id -> new HashMap<>());
        moved.keySet().retainAll(graph.wires().keySet());
        status.clear();
        WireStore.get(server).missing(net.id).clear();

        for (var wire : graph.wires().values()) {
            // Its mod is not installed now.
            if (!wire.kind().available())
                continue;

            status.put(wire.id(), wire.enabled() ? Status.IDLE : Status.OFF);

            // A signal is not moved: WireSignals says how those are.
            if (!wire.enabled() || !wire.kind().moves())
                continue;

            var from = nodes(server, net, wire.from());
            var to = nodes(server, net, wire.to());

            if (from == null || to == null)
                status.put(wire.id(), Status.PAUSED);
            else
                groups.computeIfAbsent(new Source(wire.from(), wire.kind()), k -> new ArrayList<>())
                        .add(new Route(net.id, wire, wire.tier().max(net.tier()), from, to, moved.computeIfAbsent(wire.id(), id -> new Trace())));
        }

        groups.values().forEach(routes -> routes.sort(Comparator.comparingInt((Route r) -> r.wire.priority()).reversed()));
        var remotes = graph.wires().values().stream().flatMap(w -> Stream.of(w.from(), w.to())).distinct()
                .flatMap(box -> graph.boxes().get(box).remote().stream()).toList();
        return new Plan(graph, graph.revision(), net.tier(),
                groups.entrySet().stream().map(e -> new Group(e.getValue(), net.id.hashCode() + e.getKey().box)).toList(), remotes,
                elsewhere(server, net, remotes));
    }

    /** What a plan depends on outside its own graph: whether each link holds, and the other graph. */
    static List<Object> elsewhere(MinecraftServer server, WireNet net, List<Box.Remote> remotes) {
        if (remotes.isEmpty())
            return List.of();

        var now = new ArrayList<Object>();

        for (var remote : remotes) {
            var state = WireAccess.link(server, net, remote);
            now.add(state);

            if (state == LinkState.OK)
                now.add(WireStore.get(server).net(remote.network()).graph.revision());
        }

        return now;
    }

    /** The nodes behind a box, those of another network included. Null when that one may not be used now. */
    static List<NodeRef> nodes(MinecraftServer server, WireNet net, int id) {
        var box = net.graph.boxes().get(id);

        if (box.remote().isEmpty())
            return box.nodes().stream().map(net.graph.nodes()::get).toList();

        var remote = box.remote().get();

        if (WireAccess.link(server, net, remote) != LinkState.OK)
            return null;

        var there = WireStore.get(server).net(remote.network()).graph;
        return remote.boxes().stream().map(there.boxes()::get).filter(Objects::nonNull).flatMap(b -> b.nodes().stream()).map(there.nodes()::get).toList();
    }

    private WireEngine() {
    }
}
