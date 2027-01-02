package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.carry.Store;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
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
    /** Whether the last operation moved anything; its status may be about something else. */
    boolean worked;
    Status last;
    /** What is missing for crafting, and the same as it was last told. */
    @Nullable Component missing, told;

    private final Carrier carrier;
    private final Filter filter;
    private final List<Endpoint> sources, targets;
    private final UUID net;
    private final WireEngine.Trace trace;
    /** What it keeps a stock of by id. That is crafted; tags and mods only move: crafting every member of one is never what is meant. */
    private final Map<Object, String> stocks = new LinkedHashMap<>();
    /** Whether what is there has to be counted, for Keep or Stock. Most wires have neither, and are asked for every slot every tick. */
    private final boolean counts;
    /** More power than one call can move: it takes several. */
    private final boolean huge;
    /** It uses chosen slots, which can be gone. */
    private final boolean picks;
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
    private long limit, moved;
    private int start, calls;
    private boolean unloaded, found, available, gave, enough;

    Route(UUID net, Wire wire, Tier tier, List<NodeRef> from, List<NodeRef> to, WireEngine.Trace trace) {
        this.trace = trace;
        this.net = net;
        this.wire = wire;
        this.tier = tier;
        carrier = Carrier.of(wire.kind());
        filter = new Filter(wire, carrier);
        sources = new ArrayList<>();
        // Two nodes cannot be on one block, but it must not count twice even so.
        endpoints(from, wire.fromSide(), true).stream().filter(e -> sources.stream().noneMatch(e::sameBlock)).forEach(sources::add);
        targets = endpoints(to, wire.toSide(), false);
        picks = !wire.slots().isEmpty();

        if (picks)
            filter.asked = asked();

        for (var type : filter.stocked())
            stocks.put(type, carrier.id(type));

        counts = filter.keeps || filter.stocks;
        huge = wire.kind() == Kind.ENERGY && wire.pace().batch(tier, wire.kind()) > Integer.MAX_VALUE;
    }

    private List<Endpoint> endpoints(List<NodeRef> nodes, Optional<Direction> side, boolean source) {
        var rules = wire.slots().at(source);
        return nodes.stream().map(n -> new Endpoint(n, wire.kind(), side, SlotRules.limits(rules, n.id()) ? new SlotPick(n, side, rules, source) : null)).toList();
    }

    /** All the targets take, or null when one of them takes anything. */
    private @Nullable Set<Object> asked() {
        var all = new LinkedHashSet<>();

        for (var target : targets) {
            var named = target.pick == null ? null : target.pick.named();

            if (named == null)
                return null;

            all.addAll(named);
        }

        return all;
    }

    int interval() {
        return wire.pace().delay(tier, wire.kind());
    }

    Status move(MinecraftServer server) {
        var status = operate(server);
        worked = status == Status.MOVING;
        return picks ? checked(status) : status;
    }

    /** A chosen slot that is gone is said in any case: what the others do would hide it. */
    private Status checked(Status status) {
        targets();

        for (var ends : List.of(sources, targets))
            for (var end : ends)
                if (end.pick != null && end.pick.broken != null) {
                    missing = end.pick.broken;
                    return Status.SLOT_GONE;
                }

        return status;
    }

    private Status operate(MinecraftServer server) {
        this.server = server;
        limit = wire.pace().batch(tier, wire.kind());
        moved = calls = 0;
        unloaded = found = available = enough = false;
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

        if (counts)
            total();

        missing = null;

        // How much is there already is only known with all of it in sight.
        if (filter.stocks && !stock())
            return Status.UNLOADED;

        for (var source : open)
            if (!from(source))
                break;

        var crafting = filter.stocks ? craft() : null;

        if (moved > 0)
            return Status.MOVING;

        if (unloaded || found && loaded.isEmpty())
            return Status.UNLOADED;

        if (crafting != null)
            return crafting;

        return available ? Status.FULL : enough && stocks.isEmpty() ? Status.STOCKED : Status.NOTHING_TO_MOVE;
    }

    /** Counts what the sources have. */
    private void total() {
        totals.clear();

        for (var source : open)
            count(source, totals, true);
    }

    /** Sided views may show the same slots or different ones: of each type, what the fullest view shows. */
    private void count(Endpoint source, Map<Object, Long> totals, boolean out) {
        var single = source.stores().size() == 1;
        Map<Object, Long> most = single ? totals : new HashMap<>();

        for (var store : source.stores()) {
            Map<Object, Long> view = single ? totals : new HashMap<>();

            for (int i = 0, slots = out ? slots(source, store) : store.slots(); i < slots; i++) {
                var what = store.at(i);

                if (what == null)
                    continue;

                var rule = filter.rule(carrier.type(what));

                // The rest is not asked for.
                if (!rule.allowed() || rule.stock() == 0 && (!out || rule.keep() == 0))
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

    // ---- stock in target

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
            var rule = filter.rule(type);
            var lacks = rule.stock() - stocked.getOrDefault(type, 0L);
            full &= lacks <= 0;

            if (source == null || !wire.kind().craftable())
                continue;

            // Not only what was listed: what was crafted a moment ago is not in the list yet.
            var there = Math.max(totals.getOrDefault(type, 0L), source.me.stored(type));
            var order = lacks <= 0 || !fits(source, carrier.of(type), (int) Math.min(lacks, Integer.MAX_VALUE)) ? 0 : Math.min(Wire.MAX_ORDER, lacks + rule.keep() - there);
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
            var had = moved;

            for (int i = 0, slots = slots(source, store); i < slots; i++) {
                if (had != moved) {
                    had = moved;
                    slots = slots(source, store);

                    if (i >= slots)
                        break;
                }

                // One slot of a drawer holds thousands but gives a stack at a time. Power and tanks set their own limit per call.
                for (var before = -1L; before != moved;) {
                    before = moved;
                    var what = store.at(i);

                    if (what == null || !filter.allows(carrier.type(what)))
                        break;

                    if (!targets() || !offer(source, store, i, what))
                        return false;

                    if (wire.kind() == Kind.ITEM)
                        continue;

                    if (!huge || !again())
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

    /** Whether a call for power may be followed by another. */
    private boolean again() {
        // It may show no more than an int of what it has, so what is left is only known by asking again.
        if (filter.keeps)
            total();

        return ++calls < ServerConfig.WIRES_POWER_CALLS;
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

        var surplus = counts ? surplus(type) : Long.MAX_VALUE;

        if (surplus <= 0)
            return true;

        // The one in the slot changes while it is taken from.
        var what = carrier.copy(there);
        var amount = store.take(slot, what, (int) Math.min(Integer.MAX_VALUE, Math.min(surplus, limit - moved)), true);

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

            if (counts)
                took(type, taken);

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

    /** How much of that may still go. */
    private long surplus(Object type) {
        var rule = filter.rule(type);
        var surplus = rule.keep() > 0 ? totals.getOrDefault(type, 0L) - rule.keep() : Long.MAX_VALUE;

        if (rule.stock() == 0)
            return surplus;

        var lacks = rule.stock() - stocked.getOrDefault(type, 0L);
        enough |= lacks <= 0;
        return Math.min(surplus, lacks);
    }

    private void took(Object type, long amount) {
        totals.merge(type, -amount, Long::sum);

        // With what is still on its way: it was meant for that target.
        if (filter.rule(type).stock() > 0)
            stocked.merge(type, amount, Long::sum);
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
