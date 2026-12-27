package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

/** One change the chart asks for. Applied on the server to the sender's own graph only. */
public record WireEdit(Op op, int a, int b, List<Integer> boxes, String text, Optional<Wire> wire, Optional<UUID> node) {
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
        STORAGE
    }

    public static final Codec<WireEdit> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.xmap(Op::valueOf, Op::name).fieldOf("op").forGetter(WireEdit::op),
            Codec.INT.fieldOf("a").forGetter(WireEdit::a),
            Codec.INT.fieldOf("b").forGetter(WireEdit::b),
            Codec.INT.listOf().fieldOf("boxes").forGetter(WireEdit::boxes),
            Codec.STRING.fieldOf("text").forGetter(WireEdit::text),
            Wire.CODEC.optionalFieldOf("wire").forGetter(WireEdit::wire),
            UUIDUtil.STRING_CODEC.optionalFieldOf("node").forGetter(WireEdit::node))
            .apply(i, WireEdit::new));

    private static WireEdit of(Op op, int a, int b, List<Integer> boxes, String text) {
        return new WireEdit(op, a, b, boxes, text, Optional.empty(), Optional.empty());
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

    public static WireEdit update(Wire wire) {
        return new WireEdit(Op.UPDATE, wire.id(), 0, List.of(), "", Optional.of(wire), Optional.empty());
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
        return new WireEdit(Op.STORAGE, on ? 1 : 0, 0, List.of(), "", Optional.empty(), Optional.of(node));
    }

    public void apply(WireGraph graph) {
        var box = graph.boxes().get(a);
        var name = text.length() > WireGraph.NAME_LENGTH ? text.substring(0, WireGraph.NAME_LENGTH) : text;

        switch (op) {
            case MOVE -> {
                if (box != null && !boxes.isEmpty())
                    graph.putBox(box.at(b, boxes.getFirst()));
            }
            case RENAME -> {
                if (box != null)
                    graph.putBox(box.withName(name.strip()));
            }
            case ICON -> {
                if (box != null && text.length() < 128)
                    graph.putBox(box.withIcon(text));
            }
            case CONNECT -> {
                for (var kind : Kind.values()) {
                    if (kind.name().equals(text))
                        graph.addWire(a, b, kind);
                }
            }
            case UPDATE -> wire.ifPresent(graph::updateWire);
            case DISCONNECT -> graph.removeWire(a);
            case GROUP -> graph.group(boxes, name.strip());
            case UNGROUP -> graph.ungroup(a);
            case STORAGE -> node.map(graph.nodes()::get).ifPresent(n -> graph.putNode(n.withStorageNetwork(a == 1)));
        }
    }
}
