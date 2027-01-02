package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.Direction;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * The wiring of one {@link WireNet}: its nodes, the boxes they sit in and the wires between boxes. Invariant: every node is in
 * exactly one box, and every wire joins two different existing boxes. A box of a linked network ({@link Box#remote}) has no nodes.
 */
public final class WireGraph {
    public static final int MAX_NODES = 1000, MAX_WIRES = 1000, MAX_LINKED = 200, NAME_LENGTH = 32;
    private static final int COLUMNS = 5, CELL_W = 180, CELL_H = 64;
    /** The x and y of a box without a place of its own. */
    public static final int NOWHERE = 16;

    public static final Codec<WireGraph> CODEC = RecordCodecBuilder.create(i -> i.group(
            NodeRef.CODEC.listOf().fieldOf("nodes").forGetter(g -> List.copyOf(g.nodes.values())),
            Box.CODEC.listOf().fieldOf("boxes").forGetter(g -> List.copyOf(g.boxes.values())),
            Wire.CODEC.listOf().fieldOf("wires").forGetter(g -> List.copyOf(g.wires.values())),
            Codec.INT.fieldOf("nextId").forGetter(g -> g.nextId))
            .apply(i, WireGraph::new));

    private final Map<UUID, NodeRef> nodes = new LinkedHashMap<>();
    private final Map<Integer, Box> boxes = new LinkedHashMap<>();
    private final Map<Integer, Wire> wires = new LinkedHashMap<>();
    private final Map<Integer, List<Integer>> replaced = new HashMap<>();
    private final List<Upgrade> refunds = new ArrayList<>();
    /** Client side: what the boxes of linked networks look like. See {@link WireSnapshot}. */
    private Map<Integer, Linked> linked = Map.of();
    private int nextId = 1, seed;
    private int revision;

    public WireGraph() {
    }

    private WireGraph(List<NodeRef> nodes, List<Box> boxes, List<Wire> wires, int nextId) {
        nodes.forEach(n -> this.nodes.put(n.id(), n));
        boxes.forEach(b -> this.boxes.put(b.id(), b));
        wires.forEach(w -> this.wires.put(w.id(), w));
        this.nextId = nextId;
    }

    /**
     * For sending: a packet is written on another thread, while this one goes on changing. Without the wires of a mod that is not
     * installed, which a chart could not name.
     */
    public WireGraph copy() {
        return new WireGraph(List.copyOf(nodes.values()), List.copyOf(boxes.values()), wires.values().stream().filter(w -> w.kind().available()).toList(),
                nextId);
    }

    public Map<Integer, Linked> linked() {
        return linked;
    }

    public void linked(Map<Integer, Linked> value) {
        linked = value;
    }

    /**
     * The next new ids are counted from here. The chart sends one with each edit, so that a wire it already shows gets the same id
     * on the server, also when someone else added one a moment before.
     */
    void seed(int value) {
        // The counted ids of nodes stay far below.
        seed = value == 0 ? 0 : 0x20000000 | value & 0x1FFFFFFF;
    }

    private int newId() {
        int id;

        do
            id = seed != 0 ? seed++ : nextId++;
        while (boxes.containsKey(id) || wires.containsKey(id));

        return id;
    }

    /** Which boxes took the place of which, since this was last asked: other networks may show them. */
    Map<Integer, List<Integer>> takeReplaced() {
        var taken = Map.copyOf(replaced);
        replaced.clear();
        return taken;
    }

    /** A box was put back under a new number: whoever takes {@link #takeReplaced} follows it. */
    void returned(int old, int now) {
        if (!boxes.containsKey(old))
            replaced.put(old, List.of(now));
    }

    /** The upgrades of wires that are gone, since this was last asked. Whoever changed the graph must give them back. */
    public List<Upgrade> takeRefunds() {
        var taken = List.copyOf(refunds);
        refunds.clear();
        return taken;
    }

    /** False for a box that still lies where {@link #addNode} or {@link #ungroup} left it: the chart finds those a place itself. */
    public static boolean placedByHand(Box box) {
        int x = box.x() - NOWHERE, y = box.y() - NOWHERE;
        return x < 0 || y < 0 || x % CELL_W != 0 || y % CELL_H != 0 || x / CELL_W >= COLUMNS;
    }

    public Map<UUID, NodeRef> nodes() {
        return nodes;
    }

    public Map<Integer, Box> boxes() {
        return boxes;
    }

    public Map<Integer, Wire> wires() {
        return wires;
    }

    /** Goes up on every change; the engine rebuilds what it caches when it differs. Not saved. */
    public int revision() {
        return revision;
    }

    public Box boxOf(UUID node) {
        return boxes.values().stream().filter(b -> b.nodes().contains(node)).findFirst().orElse(null);
    }

    /** A new node gets its own box; a node that is already known only has its data refreshed. */
    public boolean addNode(NodeRef node) {
        if (!nodes.containsKey(node.id())) {
            if (nodes.size() >= MAX_NODES)
                return false;

            var slot = boxes.size();
            var id = newId();
            boxes.put(id, new Box(id, "", List.of(node.id()), NOWHERE + slot % COLUMNS * CELL_W, NOWHERE + slot / COLUMNS * CELL_H, ""));
        }

        nodes.put(node.id(), node);
        revision++;
        return true;
    }

    public void removeNode(UUID node) {
        if (nodes.remove(node) == null)
            return;

        var box = boxOf(node);

        if (box != null) {
            var rest = new ArrayList<>(box.nodes());
            rest.remove(node);

            // Placed again it is a new one.
            wires.replaceAll((id, wire) -> wire.withSlots(wire.slots().without(node)));

            if (rest.isEmpty()) {
                boxes.remove(box.id());
                dropWires(box.id());
            } else {
                boxes.put(box.id(), box.withNodes(rest));
            }
        }

        revision++;
    }

    private void dropWires(int box) {
        for (var wire : List.copyOf(wires.values()))
            if (wire.from() == box || wire.to() == box)
                removeWire(wire.id());
    }

    public void putNode(NodeRef node) {
        if (nodes.replace(node.id(), node) != null)
            revision++;
    }

    public void putBox(Box box) {
        if (boxes.replace(box.id(), box) != null)
            revision++;
    }

    /** Adds a wire, or returns null when a box is missing, both ends are one box, or that route already exists. */
    public Wire addWire(int from, int to, Kind kind) {
        return addWire(from, to, kind, Optional.empty(), Optional.empty());
    }

    /** Two boxes may have several wires of one kind as long as no two of them use the same sides. */
    public Wire addWire(int from, int to, Kind kind, Optional<Direction> fromSide, Optional<Direction> toSide) {
        if (from == to || !boxes.containsKey(from) || !boxes.containsKey(to) || wires.size() >= MAX_WIRES || find(from, to, kind, fromSide, toSide) != null)
            return null;

        var wire = Wire.create(newId(), from, to, kind).withSides(fromSide, toSide);
        wires.put(wire.id(), wire);
        revision++;
        return wire;
    }

    /** Replaces a wire's settings; its ends and its upgrade stay as they are. */
    public void updateWire(Wire changed) {
        var old = wires.get(changed.id());

        if (old == null)
            return;

        var same = find(old.from(), old.to(), changed.kind(), changed.fromSide(), changed.toSide());

        if (same != null && same.id() != old.id())
            return;

        wires.put(old.id(), changed.withEnds(old.id(), old.from(), old.to()).withUpgrade(old.upgrade()));
        revision++;
    }

    /** The wires between two boxes, whichever way they point, of kinds that are there. */
    public List<Integer> between(int a, int b) {
        return wires.values().stream().filter(w -> w.kind().available() && (w.from() == a && w.to() == b || w.from() == b && w.to() == a)).map(Wire::id).toList();
    }

    /** Whether none of those would become the second wire of its kind the same way. */
    public boolean canReverse(List<Integer> ids) {
        return ids.stream().map(wires::get).filter(Objects::nonNull).allMatch(w -> {
            var there = find(w.to(), w.from(), w.kind(), w.toSide(), w.fromSide());
            return there == null || ids.contains(there.id());
        });
    }

    /** Turns those wires round, all of them or none. */
    public void reverse(List<Integer> ids) {
        if (!canReverse(ids))
            return;

        for (var id : new LinkedHashSet<>(ids))
            if (wires.get(id) instanceof Wire wire && wire.kind().available()) {
                wires.put(id, wire.reversed());
                revision++;
            }
    }

    public void removeWire(int id) {
        var gone = wires.remove(id);

        if (gone == null)
            return;

        gone.upgrade().ifPresent(refunds::add);
        revision++;
    }

    /** Puts a level on a wire, or takes it off. The one it had is given back like that of a removed wire. It then goes as fast as it can. */
    public void upgrade(int id, Optional<Upgrade> upgrade) {
        var wire = wires.get(id);

        if (wire == null)
            return;

        wire.upgrade().ifPresent(refunds::add);
        wires.put(id, wire.withUpgrade(upgrade).withPace(WirePace.FULL));
        revision++;
    }

    /** The one wire of that kind between those two boxes with those sides, or null. */
    public Wire find(int from, int to, Kind kind, Optional<Direction> fromSide, Optional<Direction> toSide) {
        return wires.values().stream().filter(w -> w.from() == from && w.to() == to && w.kind() == kind && w.fromSide().equals(fromSide) && w.toSide().equals(toSide))
                .findFirst().orElse(null);
    }

    /**
     * Puts several boxes into one. The first one named keeps its place; the group takes over every member's wires
     * (the first wire wins where two become the same route, with the higher level of the two), and wires between members are dropped.
     */
    public Box group(List<Integer> ids, String name) {
        // A box of another network belongs to that one; it cannot be mixed with nodes of this one.
        var members = ids.stream().distinct().map(boxes::get).filter(b -> b != null && b.remote().isEmpty()).toList();

        if (members.size() < 2)
            return null;

        var inside = new LinkedHashSet<UUID>();
        members.forEach(b -> inside.addAll(b.nodes()));
        var first = members.getFirst();
        var merged = new Box(newId(), name, List.copyOf(inside), first.x(), first.y(), first.icon());
        members.forEach(b -> replaced.put(b.id(), List.of(merged.id())));
        merge(members, merged);
        return merged;
    }

    private void merge(List<Box> members, Box merged) {
        var gone = members.stream().map(Box::id).collect(java.util.stream.Collectors.toSet());
        var old = List.copyOf(wires.values());
        boxes.keySet().removeAll(gone);
        boxes.put(merged.id(), merged);
        wires.clear();
        Map<Integer, List<UUID>> behind = new HashMap<>();

        for (var wire : old) {
            var from = gone.contains(wire.from()) ? merged.id() : wire.from();
            var to = gone.contains(wire.to()) ? merged.id() : wire.to();

            var same = from == to ? null : find(from, to, wire.kind(), wire.fromSide(), wire.toSide());

            if (from != to && (gone.contains(wire.from()) || gone.contains(wire.to()))) {
                var source = gone.contains(wire.from());
                var nodes = members.stream().filter(b -> b.id() == (source ? wire.from() : wire.to())).flatMap(b -> b.nodes().stream()).toList();

                if (same != null)
                    same = joined(same, wire, source, behind.getOrDefault(same.id(), List.of()), nodes);

                behind.computeIfAbsent(same != null ? same.id() : wire.id(), id -> new ArrayList<>()).addAll(nodes);
            }

            if (from != to && same == null) {
                wires.put(wire.id(), wire.withEnds(wire.id(), from, to));
            } else if (same != null && wire.tier().compareTo(same.tier()) > 0) {
                same.upgrade().ifPresent(refunds::add);
                wires.put(same.id(), same.withUpgrade(wire.upgrade()));
            } else {
                wire.upgrade().ifPresent(refunds::add);
            }
        }

        revision++;
    }

    /** Two wires become one. If they use different slots of the blocks that are in one box now, each block keeps what it had. */
    private Wire joined(Wire first, Wire second, boolean source, List<UUID> firsts, List<UUID> seconds) {
        List<SlotRules.Rule> a = first.slots().at(source), b = second.slots().at(source);

        if (a.equals(b))
            return first;

        var both = new ArrayList<>(SlotRules.pinned(a, firsts));
        both.addAll(SlotRules.pinned(b, seconds));

        // Too many, or blocks of another network, which are not known here: the first wire counts, as for all its settings.
        if (both.size() > SlotRules.MOST || firsts.isEmpty())
            return first;

        var joined = first.withSlots(first.slots().with(source, both));
        wires.put(joined.id(), joined);
        return joined;
    }

    // ---- boxes of linked networks

    /** Adds a box that stands for one of another network, or returns null when it is there already or the chart is full. */
    public Box addLinked(UUID network, Box there) {
        var shown = boxes.values().stream().filter(b -> b.remote().isPresent()).toList();

        if (shown.size() >= MAX_LINKED || shown.stream().map(b -> b.remote().get()).anyMatch(r -> r.network().equals(network) && r.boxes().contains(there.id())))
            return null;

        var box = new Box(newId(), there.name(), List.of(), NOWHERE, NOWHERE, there.icon(), Optional.of(new Box.Remote(network, List.of(there.id()))));
        boxes.put(box.id(), box);
        revision++;
        return box;
    }

    /** Takes a box of another network off this chart, with its wires here. */
    public void removeLinked(int id) {
        var box = boxes.get(id);

        if (box == null || box.remote().isEmpty())
            return;

        boxes.remove(id);
        dropWires(id);
        revision++;
    }

    /** The other network grouped or ungrouped: its boxes here follow. Two that became the same one are joined, as there. */
    boolean relink(UUID network, Map<Integer, List<Integer>> changes) {
        var changed = false;

        for (var box : List.copyOf(boxes.values())) {
            var remote = box.remote().filter(r -> r.network().equals(network) && r.boxes().stream().anyMatch(changes::containsKey)).orElse(null);

            if (remote == null)
                continue;

            var now = remote.boxes().stream().flatMap(b -> changes.getOrDefault(b, List.of(b)).stream()).distinct().toList();
            var moved = box.withRemote(new Box.Remote(network, now));
            var twin = boxes.values().stream().filter(b -> b.id() != box.id() && b.remote().filter(r -> r.network().equals(network)
                    && r.boxes().stream().anyMatch(now::contains)).isPresent()).findFirst().orElse(null);

            if (twin == null) {
                boxes.put(box.id(), moved);
            } else {
                var all = new LinkedHashSet<>(twin.remote().get().boxes());
                all.addAll(now);
                // Keeps the id of the one that was there first: the chart may have it open.
                merge(List.of(twin, moved), twin.withRemote(new Box.Remote(network, List.copyOf(all))));
            }

            changed = true;
            revision++;
        }

        return changed;
    }

    /** Gives every node of a group its own box again, each with a copy of the group's wires. An upgrade stays on the first copy. */
    public void ungroup(int id) {
        var group = boxes.get(id);

        if (group == null || group.nodes().size() < 2)
            return;

        var parts = new ArrayList<Integer>();

        for (var node : group.nodes()) {
            // The first one takes the group's place; the others have none yet.
            var first = parts.isEmpty();
            var part = new Box(newId(), "", List.of(node), first ? group.x() : NOWHERE, first ? group.y() : NOWHERE, "");
            boxes.put(part.id(), part);
            parts.add(part.id());
        }

        boxes.remove(id);
        replaced.put(id, List.copyOf(parts));

        for (var wire : List.copyOf(wires.values())) {
            if (wire.from() != id && wire.to() != id)
                continue;

            wires.remove(wire.id());
            var upgrade = wire.upgrade();

            for (var part : parts) {
                if (wires.size() >= MAX_WIRES)
                    break;

                var copy = wire.withEnds(newId(), wire.from() == id ? part : wire.from(), wire.to() == id ? part : wire.to());
                wires.put(copy.id(), copy.withUpgrade(upgrade));
                upgrade = Optional.empty();
            }

            upgrade.ifPresent(refunds::add);
        }

        revision++;
    }
}
