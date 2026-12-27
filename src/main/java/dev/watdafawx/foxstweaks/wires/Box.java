package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

/**
 * One box of the chart: a single node, a group the player named, or a box of a linked network. Wires connect boxes, never nodes.
 *
 * @param name   empty means "call it after its block"
 * @param x,y    where the player put it on the chart
 * @param icon   item id chosen as its icon; empty means the block of its first node
 * @param remote set on a box that stands for boxes of a linked network. It has no nodes itself, and its name and icon are what they
 *               were when it was added: shown only while the network behind it cannot be read.
 */
public record Box(int id, String name, List<UUID> nodes, int x, int y, String icon, Optional<Remote> remote) {
    /** Boxes of another network. More than one after a group there was taken apart. */
    public record Remote(UUID network, List<Integer> boxes) {
        public static final Codec<Remote> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Remote::network),
                Codec.INT.listOf().fieldOf("boxes").forGetter(Remote::boxes))
                .apply(i, Remote::new));

        public Remote {
            boxes = List.copyOf(boxes);
        }
    }

    public static final Codec<Box> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("id").forGetter(Box::id),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Box::name),
            UUIDUtil.STRING_CODEC.listOf().fieldOf("nodes").forGetter(Box::nodes),
            Codec.INT.fieldOf("x").forGetter(Box::x),
            Codec.INT.fieldOf("y").forGetter(Box::y),
            Codec.STRING.optionalFieldOf("icon", "").forGetter(Box::icon),
            Remote.CODEC.optionalFieldOf("remote").forGetter(Box::remote))
            .apply(i, Box::new));

    public Box {
        nodes = List.copyOf(nodes);
    }

    public Box(int id, String name, List<UUID> nodes, int x, int y, String icon) {
        this(id, name, nodes, x, y, icon, Optional.empty());
    }

    public Box withName(String value) {
        return new Box(id, value, nodes, x, y, icon, remote);
    }

    public Box withNodes(List<UUID> value) {
        return new Box(id, name, value, x, y, icon, remote);
    }

    public Box at(int newX, int newY) {
        return new Box(id, name, nodes, newX, newY, icon, remote);
    }

    public Box withIcon(String value) {
        return new Box(id, name, nodes, x, y, value, remote);
    }

    public Box withRemote(Remote value) {
        return new Box(id, name, nodes, x, y, icon, Optional.of(value));
    }
}
