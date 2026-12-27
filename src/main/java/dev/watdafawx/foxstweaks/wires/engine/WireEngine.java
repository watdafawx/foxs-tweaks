package dev.watdafawx.foxstweaks.wires.engine;

import java.util.*;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;

public final class WireEngine {
    private static final Map<UUID, Plan> plans = new HashMap<>();
    private record Plan(WireGraph graph, int revision, List<Group> groups) {}

    private record Source(int box, Kind kind) {}
    private static final class Group {
        final List<Route> routes = new ArrayList<>();
        int next, delay = 1;
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(WireEngine::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> plans.clear());
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var store = WireStore.get(server);
        int now = server.getTickCount();
        if (now % 20 == 0) Transit.get(server).retry(server);
        plans.keySet().retainAll(store.graphs().keySet());
        store.graphs().forEach((owner, graph) -> {
            var plan = plans.get(owner);
            var status = store.status(owner);
            if (plan == null || plan.graph != graph || plan.revision != graph.revision()) {
                status.clear();
                var groups = new LinkedHashMap<Source, Group>();
                for (var w : graph.wires().values()) {
                    status.put(w.id(), w.enabled() ? Status.IDLE : Status.OFF);
                    if (w.enabled()) groups.computeIfAbsent(new Source(w.from(), w.kind()), k -> new Group())
                            .routes.add(new Route(graph, w));
                }
                for (var group : groups.values())
                    group.routes.sort(Comparator.comparingInt((Route r) -> r.wire.priority()).reversed());
                plan = new Plan(graph, graph.revision(), List.copyOf(groups.values()));
                plans.put(owner, plan);
            }
            // Back off the entire group together so lower priorities never jump a sleeping route.
            for (var group : plan.groups) {
                if (now < group.next) continue;
                var wire = group.routes.getFirst().wire;
                int interval = wire.kind() == Kind.ENERGY ? 1 : ServerConfig.WIRES_TICKS_PER_OP.get();
                if (Math.floorMod(now + owner.hashCode() + wire.from(), interval) != 0) continue;
                boolean moved = false;
                for (var route : group.routes) {
                    var result = route.move(server);
                    status.put(route.wire.id(), result);
                    moved |= result == Status.MOVING;
                }
                group.delay = moved ? 1 : Math.min(40, group.delay * 2);
                group.next = now + Math.max(interval, group.delay);
            }
        });
    }

    static boolean matches(Wire wire, Object stack) {
        if (wire.filter().isEmpty()) return true;
        for (var token : wire.filter()) {
            boolean tag = token.startsWith("#");
            var id = ResourceLocation.tryParse(tag ? token.substring(1) : token);
            if (id == null) continue;
            if (stack instanceof ItemStack i
                    ? tag ? i.is(TagKey.create(Registries.ITEM, id)) : id.equals(BuiltInRegistries.ITEM.getKey(i.getItem()))
                    : tag ? ((FluidStack) stack).is(TagKey.create(Registries.FLUID, id))
                            : id.equals(BuiltInRegistries.FLUID.getKey(((FluidStack) stack).getFluid())))
                return !wire.deny();
        }
        return wire.deny();
    }

    private static final class Route {
        final Wire wire;
        final List<Endpoint> sources, targets;
        int cursor;

        Route(WireGraph graph, Wire wire) {
            this.wire = wire;
            sources = endpoints(graph, wire.from(), true);
            targets = endpoints(graph, wire.to(), false);
        }

        List<Endpoint> endpoints(WireGraph graph, int box, boolean source) {
            return graph.boxes().get(box).nodes().stream().map(graph.nodes()::get)
                    .map(n -> new Endpoint(n, wire.kind(), source ? wire.fromSide() : wire.toSide())).toList();
        }

        Status move(MinecraftServer server) {
            int limit = switch (wire.kind()) {
                case ITEM -> ServerConfig.WIRES_ITEMS_PER_OP.get();
                case FLUID -> ServerConfig.WIRES_FLUID_PER_OP.get();
                case ENERGY -> ServerConfig.WIRES_ENERGY_PER_TICK.get();
            };
            var offers = new ArrayList<Endpoint.Offer>();
            var seen = new HashSet<Object>();
            boolean unloaded = false;
            for (var source : sources) {
                if (!source.open(server)) unloaded = true;
                else if (seen.add(source.me == null ? List.of(source.node.dimension(), source.node.pos()) : source.me.grid()))
                    source.offers(offers, wire);
            }
            if (offers.isEmpty()) return unloaded ? Status.UNLOADED : Status.NOTHING_TO_MOVE;
            var loaded = new ArrayList<Endpoint>();
            for (var target : targets) {
                if (target.open(server)) loaded.add(target);
                else unloaded = true;
            }
            if (loaded.isEmpty()) return Status.UNLOADED;
            var totals = new HashMap<Object, Long>();
            if (wire.keep() > 0)
                for (var offer : offers) totals.merge(offer.type(), offer.count(), Long::sum);

            int moved = 0;
            boolean available = false;
            int start = cursor % loaded.size();
            for (var offer : offers) {
                long surplus = totals.getOrDefault(offer.type(), Long.MAX_VALUE) - wire.keep();
                if (surplus <= 0) continue;
                int amount = offer.take((int) Math.min(surplus, limit - moved), true);
                if (amount <= 0) continue;
                available = true;
                var accepting = new ArrayList<Endpoint>();
                for (int i = 0; i < loaded.size(); i++) {
                    var dest = loaded.get((start + i) % loaded.size());
                    if (dest.sameBlock(offer.source())) continue;
                    if (wire.split() != Split.EVEN || dest.put(offer.stack(), amount, true) > 0)
                        accepting.add(dest);
                }
                for (int i = 0; i < accepting.size() && amount > 0; i++) {
                    var dest = accepting.get(i);
                    int share = wire.split() == Split.EVEN ? Math.ceilDiv(amount, accepting.size() - i) : amount;
                    int fit = dest.put(offer.stack(), share, true);
                    if (fit <= 0) continue;
                    int taken = offer.take(fit, false);
                    if (taken <= 0) break;
                    int sent = dest.put(offer.stack(), taken, false);
                    int rest = taken - sent;
                    if (rest > 0) {
                        rest -= offer.source().put(offer.stack(), rest, false);
                        if (rest > 0) Transit.get(server).hold(offer, dest, rest);
                    }
                    moved += sent;
                    amount -= taken;
                    if (wire.keep() > 0) totals.merge(offer.type(), -(long) taken, Long::sum);
                    if (wire.split() == Split.EVEN && sent > 0)
                        start = cursor = (loaded.indexOf(dest) + 1) % loaded.size();
                    if (wire.split() == Split.ROUND_ROBIN && sent > 0) {
                        cursor = loaded.indexOf(dest) + 1;
                        return Status.MOVING;
                    }
                    if (moved >= limit || rest > 0) return moved > 0 ? Status.MOVING : Status.FULL;
                }
            }
            if (moved > 0) return Status.MOVING;
            if (unloaded) return Status.UNLOADED;
            return available ? Status.FULL : Status.NOTHING_TO_MOVE;
        }
    }

    private WireEngine() {}
}
