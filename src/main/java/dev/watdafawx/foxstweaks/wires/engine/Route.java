package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.carry.Store;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * One wire at work. The fastest ones move something every tick, so an operation goes through the slots as it needs them, stops at
 * its limit and keeps its lists from one time to the next.
 */
final class Route {
    final Wire wire;
    final Tier tier;
    /** When to try again after finding nothing to do, and how long to wait then. */
    int wake, delay = 1;
    /** It was its turn, but there was no time left in that tick. */
    boolean late;
    Status last;
    /** What is missing for crafting, and the same as it was last told. */
    @Nullable Component missing, told;

    private final Carrier carrier;
    private final Filter filter;
    private final List<Endpoint> sources, targets;
    private final UUID net;
    private final WireEngine.Trace trace;
    /** What it keeps a stock of by id, for "craft when out". Tags only move: crafting every member of one is never what is meant. */
    private final Map<Object, String> stocks = new LinkedHashMap<>();
    /** Where the turns are, for round robin and what an even share leaves over. */
    private int cursor;

    // ---- one operation
    private final List<Endpoint> open = new ArrayList<>(), loaded = new ArrayList<>(), accepting = new ArrayList<>();
    private final Map<Object, Long> totals = new HashMap<>();
    /** With a stock to keep: what the target has of each type. */
    private final Map<Object, Long> stocked = new HashMap<>();
    /** Items no target took any of, by type: the next hundred slots of the same need not be offered again. */
    private final Map<Object, List<Object>> refused = new HashMap<>();
    private MinecraftServer server;
    private Endpoint turn;
    private int limit, moved, start;
    private boolean unloaded, found, available, gave;

    Route(UUID net, Wire wire, Tier tier, List<NodeRef> from, List<NodeRef> to, WireEngine.Trace trace) {
        this.trace = trace;
        this.net = net;
        this.wire = wire;
        this.tier = tier;
        carrier = Carrier.of(wire.kind());
        filter = new Filter(wire, carrier);
        sources = new ArrayList<>();
        // Two nodes cannot be on one block, but it must not count twice even so.
        endpoints(from, wire.fromSide()).stream().filter(e -> sources.stream().noneMatch(e::sameBlock)).forEach(sources::add);
        targets = endpoints(to, wire.toSide());

        if (wire.crafts())
            for (var entry : wire.filter())
                if (carrier.byId(ResourceLocation.tryParse(entry)) instanceof Object type)
                    stocks.put(type, entry);
    }

    private List<Endpoint> endpoints(List<NodeRef> nodes, Optional<Direction> side) {
        return nodes.stream().map(n -> new Endpoint(n, wire.kind(), side)).toList();
    }

    int interval() {
        return tier.ticks(wire.kind());
    }

    Status move(MinecraftServer server) {
        this.server = server;
        limit = tier.amount(wire.kind());
        moved = 0;
        unloaded = found = available = false;
        turn = null;
        open.clear();
        loaded.clear();
        totals.clear();
        refused.clear();

        for (var source : sources) {
            if (!source.open(server)) {
                unloaded = true;
            } else if (source.me == null || open.stream().noneMatch(source::sameStorage)) {
                if (source.me != null)
                    source.me.look(filter, server.getTickCount());

                open.add(source);
            }
        }

        if (wire.keep() > 0 || wire.crafts())
            for (var source : open)
                count(source, totals, true);

        missing = null;

        // How much is there already is only known with all of it in sight.
        if (wire.crafts() && !stock())
            return Status.UNLOADED;

        for (var source : open)
            if (!from(source))
                break;

        var crafting = wire.crafts() ? craft() : null;

        if (moved > 0)
            return Status.MOVING;

        if (unloaded || found && loaded.isEmpty())
            return Status.UNLOADED;

        if (crafting != null)
            return crafting;

        return available ? Status.FULL : Status.NOTHING_TO_MOVE;
    }

    /** Sided views may show the same slots or different ones: of each type, what the fullest view shows. */
    private void count(Endpoint source, Map<Object, Long> totals, boolean out) {
        var single = source.stores().size() == 1;
        Map<Object, Long> most = single ? totals : new HashMap<>();

        for (var store : source.stores()) {
            Map<Object, Long> view = single ? totals : new HashMap<>();

            for (int i = 0, slots = out ? slots(source, store) : store.slots(); i < slots; i++) {
                var what = store.at(i);

                if (what == null || !filter.allows(carrier.type(what)))
                    continue;

                view.merge(carrier.type(what), store.amount(i), Long::sum);
            }

            if (single)
                return;

            view.forEach((type, amount) -> most.merge(type, amount, Math::max));

            if (out && source.furnace)
                break;
        }

        most.forEach((type, amount) -> totals.merge(type, amount, Long::sum));
    }

    // ---- craft when out

    /** Counts what the targets have. False when one of them is not loaded. */
    private boolean stock() {
        stocked.clear();

        if (!targets() || loaded.size() < targets.size())
            return false;

        for (var i = 0; i < loaded.size(); i++) {
            var target = loaded.get(i);

            // The source's own storage is no target, and two nodes on one storage are one.
            if (sameAsAny(target, open) || sameAsAny(target, loaded.subList(0, i)))
                continue;

            if (target.me != null)
                target.me.look(filter, server.getTickCount());

            count(target, stocked, false);
        }

        return true;
    }

    private static boolean sameAsAny(Endpoint one, List<Endpoint> others) {
        return others.stream().anyMatch(one::sameStorage);
    }

    /** Has the first storage network of the source craft what the targets lack and it does not have. Null: there is nothing to say. */
    private @Nullable Status craft() {
        var source = open.stream().filter(e -> e.me != null).findFirst().orElse(null);
        var crafts = source == null ? null : WireCrafts.get(server);
        Status says = null;
        var full = true;

        for (var entry : stocks.entrySet()) {
            var type = entry.getKey();
            var lacks = wire.craft() - stocked.getOrDefault(type, 0L);
            full &= lacks <= 0;

            if (source == null)
                continue;

            // Not only what was listed: what was crafted a moment ago is not in the list yet.
            var there = Math.max(totals.getOrDefault(type, 0L), source.me.stored(type));
            var order = lacks <= 0 || !fits(source, carrier.of(type), (int) Math.min(lacks, Integer.MAX_VALUE)) ? 0 : lacks + wire.keep() - there;
            var answer = crafts.want(source.me, new WireCrafts.Key(net, wire.id(), entry.getValue()), wire, type, order, server.getTickCount());

            // What a player has to see to goes before what is under way.
            if (answer != null && (says == null || says == Status.CRAFTING || says == Status.CPU_BUSY && answer.status() != Status.CRAFTING)) {
                says = answer.status();
                missing = answer.missing();
            }
        }

        return says != null ? says : full && !stocks.isEmpty() ? Status.STOCKED : null;
    }

    /** Asked with all of it: a cauldron takes no single millibucket. */
    private boolean fits(Endpoint source, Object what, int amount) {
        return loaded.stream().anyMatch(target -> !target.sameStorage(source) && target.put(what, amount, true) > 0);
    }

    private static int slots(Endpoint source, Store store) {
        return source.furnace ? Math.min(1, store.slots()) : store.slots();
    }

    /** Offers what one block holds. False when this operation is over. */
    private boolean from(Endpoint source) {
        for (var store : source.stores()) {
            gave = false;

            // Asking for their number is not free either, and only what was taken can have changed it.
            for (int i = 0, slots = slots(source, store), had = moved; i < slots; i++) {
                if (had != moved) {
                    had = moved;
                    slots = slots(source, store);

                    if (i >= slots)
                        break;
                }

                // One slot of a drawer holds thousands but gives a stack at a time. Power and tanks set their own limit per call.
                for (var before = -1; before != moved;) {
                    before = moved;
                    var what = store.at(i);

                    if (what == null || !filter.allows(carrier.type(what)))
                        break;

                    if (!targets() || !offer(source, store, i, what))
                        return false;

                    if (wire.kind() != Kind.ITEM)
                        break;
                }
            }

            // Sided views can show the same slots on every face: one view per block is enough. One that only shows what is
            // inside and gives none of it, as the input sides of Mekanism's machines, is not the one.
            if (gave || source.furnace)
                return true;
        }

        return true;
    }

    /** Looks at the targets once there is something for them. False when none is loaded. */
    private boolean targets() {
        if (!found) {
            found = true;

            for (var target : targets) {
                if (target.open(server))
                    loaded.add(target);
                else
                    unloaded = true;
            }

            start = loaded.isEmpty() ? 0 : cursor % loaded.size();
        }

        return !loaded.isEmpty();
    }

    private boolean offer(Endpoint source, Store store, int slot, Object there) {
        var type = carrier.type(there);

        if (wasRefused(type, there)) {
            gave = true;
            return true;
        }

        var surplus = wire.keep() > 0 ? totals.getOrDefault(type, 0L) - wire.keep() : Long.MAX_VALUE;

        if (wire.crafts())
            surplus = Math.min(surplus, wire.craft() - stocked.getOrDefault(type, 0L));

        if (surplus <= 0)
            return true;

        // The one in the slot changes while it is taken from.
        var what = carrier.copy(there);
        var amount = store.take(slot, what, (int) Math.min(surplus, limit - moved), true);

        if (amount <= 0)
            return true;

        available = gave = true;
        accepting.clear();
        var skipped = false;

        for (var i = 0; i < loaded.size(); i++) {
            var dest = turn != null ? turn : loaded.get((start + i) % loaded.size());

            if (dest.sameStorage(source))
                skipped = true;
            else if (wire.split() != Split.EVEN || dest.put(what, amount, true) > 0)
                accepting.add(dest);

            if (turn != null)
                break;
        }

        var before = moved;

        for (var i = 0; i < accepting.size() && amount > 0; i++) {
            var dest = accepting.get(i);
            var share = wire.split() == Split.EVEN ? Math.ceilDiv(amount, accepting.size() - i) : amount;
            var fit = dest.put(what, share, true);

            if (fit <= 0)
                continue;

            var taken = store.take(slot, what, fit, false);

            if (taken <= 0)
                break;

            var sent = dest.put(what, taken, false);
            var rest = taken - sent;

            if (rest > 0) {
                rest -= source.put(what, rest, false);

                if (rest > 0)
                    Transit.get(server).hold(what, dest, rest);
            }

            moved += sent;

            if (sent > 0)
                left(type);

            amount -= taken;

            if (wire.keep() > 0 || wire.crafts())
                totals.merge(type, -(long) taken, Long::sum);

            // With what is still on its way: it was meant for that target.
            if (wire.crafts())
                stocked.merge(type, (long) taken, Long::sum);

            if (wire.split() != Split.PRIORITY && sent > 0)
                cursor = (loaded.indexOf(dest) + 1) % loaded.size();

            if (wire.split() == Split.EVEN)
                start = cursor;

            if (moved >= limit || rest > 0)
                return false;

            // The whole operation is one node's turn.
            if (wire.split() == Split.ROUND_ROBIN && sent > 0) {
                turn = dest;
                break;
            }
        }

        if (moved == before && turn == null && !skipped && wire.kind() == Kind.ITEM)
            refused.computeIfAbsent(type, t -> new ArrayList<>()).add(what);

        return true;
    }

    private void left(Object type) {
        trace.at = server.getTickCount();

        // The fastest wires come here every tick, nearly always with the same.
        if (trace.type != type && wire.kind().filterable()) {
            trace.type = type;
            trace.cargo = carrier.id(type);
        }
    }

    private boolean wasRefused(Object type, Object what) {
        var same = refused.get(type);

        if (same != null)
            for (var other : same)
                if (carrier.same(other, what))
                    return true;

        return false;
    }
}
