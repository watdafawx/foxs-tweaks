package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.util.Mth;

/**
 * One change of a chart. The chart applies it to its copy at once; the server asks {@link WireAccess} and does the same.
 *
 * @param node a node, or for {@code ADD_LINKED} a network
 * @param seed where ids for what this makes are counted from, see {@link WireGraph#seed}
 */
public record WireEdit(Op op, int a, int b, List<Integer> boxes, String text, Optional<Wire> wire, Optional<UUID> node, int seed) {
    /** Far more than any chart needs, but the layout can still count with it. */
    private static final int FAR = 100000, FILTER_LENGTH = 256;

    public enum Op {
        /** box a to (x = b, y = boxes[0]). */
        MOVE,
        /** box a, name text. */
        RENAME,
        /** box a, icon text (item id, empty for default). */
        ICON,
        /** from box a to box b, kind text. */
        CONNECT,
        /** wire settings. */
        UPDATE,
        /** wire id a. */
        DISCONNECT,
        /** boxes, name text. */
        GROUP,
        /** box a. */
        UNGROUP,
        /** node, storage network on when a == 1. */
        STORAGE,
        /** node, frame hidden on its block when a == 1. */
        HIDE,
        /** box a of the linked network given as node. Only the server can do it. */
        ADD_LINKED,
        /** box a, which is of a linked network. */
        REMOVE_LINKED,
        /** wire id a gets level text, {@code BASIC} to take it off. The server takes and gives the items: {@link WireManage#edit}. */
        UPGRADE,
        /** wires whose ids are in boxes: their ends swap, all or none. */
        REVERSE
    }

    public static final Codec<WireEdit> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.xmap(Op::valueOf, Op::name).fieldOf("op").forGetter(WireEdit::op),
            Codec.INT.fieldOf("a").forGetter(WireEdit::a),
            Codec.INT.fieldOf("b").forGetter(WireEdit::b),
            Codec.INT.listOf().fieldOf("boxes").forGetter(WireEdit::boxes),
            Codec.STRING.fieldOf("text").forGetter(WireEdit::text),
            Wire.CODEC.optionalFieldOf("wire").forGetter(WireEdit::wire),
            UUIDUtil.STRING_CODEC.optionalFieldOf("node").forGetter(WireEdit::node),
            Codec.INT.optionalFieldOf("seed", 0).forGetter(WireEdit::seed))
            .apply(i, WireEdit::new));

    private static int newSeed() {
        return ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
    }

    private static WireEdit of(Op op, int a, int b, List<Integer> boxes, String text) {
        return new WireEdit(op, a, b, boxes, text, Optional.empty(), Optional.empty(), newSeed());
    }

    public static WireEdit move(int box, int x, int y) {
        return of(Op.MOVE, box, x, List.of(y), "");
    }

    public static WireEdit rename(int box, String name) {
        return of(Op.RENAME, box, 0, List.of(), name);
    }

    public static WireEdit icon(int box, String item) {
        return of(Op.ICON, box, 0, List.of(), item);
    }

    public static WireEdit connect(int from, int to, Kind kind) {
        return of(Op.CONNECT, from, to, List.of(), kind.name());
    }

    /** A wire with its sides from the start, beside one that uses others. */
    public static WireEdit connect(int from, int to, Kind kind, Optional<Direction> fromSide, Optional<Direction> toSide) {
        return new WireEdit(Op.CONNECT, from, to, List.of(), kind.name(), Optional.of(Wire.create(0, from, to, kind).withSides(fromSide, toSide)), Optional.empty(), newSeed());
    }

    public static WireEdit update(Wire wire) {
        return new WireEdit(Op.UPDATE, wire.id(), 0, List.of(), "", Optional.of(wire), Optional.empty(), 0);
    }

    public static WireEdit disconnect(int wire) {
        return of(Op.DISCONNECT, wire, 0, List.of(), "");
    }

    public static WireEdit group(List<Integer> boxes, String name) {
        return of(Op.GROUP, 0, 0, boxes, name);
    }

    public static WireEdit ungroup(int box) {
        return of(Op.UNGROUP, box, 0, List.of(), "");
    }

    public static WireEdit storage(UUID node, boolean on) {
        return new WireEdit(Op.STORAGE, on ? 1 : 0, 0, List.of(), "", Optional.empty(), Optional.of(node), 0);
    }

    public static WireEdit hide(UUID node, boolean on) {
        return new WireEdit(Op.HIDE, on ? 1 : 0, 0, List.of(), "", Optional.empty(), Optional.of(node), 0);
    }

    public static WireEdit addLinked(UUID network, int box) {
        return new WireEdit(Op.ADD_LINKED, box, 0, List.of(), "", Optional.empty(), Optional.of(network), newSeed());
    }

    public static WireEdit removeLinked(int box) {
        return of(Op.REMOVE_LINKED, box, 0, List.of(), "");
    }

    public static WireEdit upgrade(int wire, Tier tier) {
        return of(Op.UPGRADE, wire, 0, List.of(), tier.name());
    }

    public static WireEdit reverse(List<Integer> wires) {
        return of(Op.REVERSE, 0, 0, wires, "");
    }

    /** Never trusted: a changed client can send any wire. */
    private static Wire sane(Wire w) {
        return new Wire(w.id(), w.from(), w.to(), w.kind(), w.filter().stream().filter(f -> f.length() <= FILTER_LENGTH).toList(), w.deny(), w.keep(),
                Mth.clamp(w.priority(), -999, 999), w.split(), w.enabled(), w.fromSide(), w.toSide()).withCraft(w.craft()).withBoost(w.boost());
    }

    public void apply(WireGraph graph) {
        var box = graph.boxes().get(a);
        var name = WireNet.clean(text, WireGraph.NAME_LENGTH);
        graph.seed(seed);

        switch (op) {
            case MOVE -> {
                if (box != null && !boxes.isEmpty())
                    graph.putBox(box.at(Mth.clamp(b, -FAR, FAR), Mth.clamp(boxes.getFirst(), -FAR, FAR)));
            }
            case RENAME -> {
                if (box != null && box.remote().isEmpty())
                    graph.putBox(box.withName(name));
            }
            case ICON -> {
                if (box != null && box.remote().isEmpty() && text.length() < 128)
                    graph.putBox(box.withIcon(text));
            }
            case CONNECT -> {
                for (var kind : Kind.usable()) {
                    if (kind.name().equals(text))
                        graph.addWire(a, b, kind, wire.flatMap(Wire::fromSide), wire.flatMap(Wire::toSide));
                }
            }
            case UPDATE -> wire.filter(w -> w.kind().available()).map(WireEdit::sane).ifPresent(graph::updateWire);
            case DISCONNECT -> graph.removeWire(a);
            case GROUP -> graph.group(boxes, name);
            case UNGROUP -> graph.ungroup(a);
            case STORAGE -> node.map(graph.nodes()::get).ifPresent(n -> graph.putNode(n.withStorageNetwork(a == 1)));
            case HIDE -> node.map(graph.nodes()::get).ifPresent(n -> graph.putNode(n.withHidden(a == 1)));
            case REMOVE_LINKED -> graph.removeLinked(a);
            case REVERSE -> graph.reverse(boxes);
            case UPGRADE -> {
                var tier = Tier.byName(text);

                if (tier != null)
                    graph.upgrade(a, tier == Tier.BASIC ? Optional.empty() : Optional.of(new Upgrade(tier, Map.of())));
            }
            // Needs the other network, which the chart does not have: WireNetwork does it.
            case ADD_LINKED -> {
            }
        }

        graph.seed(0);
    }
}
