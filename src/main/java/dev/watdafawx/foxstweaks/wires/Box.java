package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

/**
 * One box of the chart: a single node, or a group the player named. Wires connect boxes, never nodes.
 *
 * @param name empty means "call it after its block"
 * @param x,y  where the player put it on the chart
 * @param icon item id chosen as its icon; empty means the block of its first node
 */
public record Box(int id, String name, List<UUID> nodes, int x, int y, String icon) {
    public static final Codec<Box> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("id").forGetter(Box::id),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Box::name),
            UUIDUtil.STRING_CODEC.listOf().fieldOf("nodes").forGetter(Box::nodes),
            Codec.INT.fieldOf("x").forGetter(Box::x),
            Codec.INT.fieldOf("y").forGetter(Box::y),
            Codec.STRING.optionalFieldOf("icon", "").forGetter(Box::icon))
            .apply(i, Box::new));

    public Box {
        nodes = List.copyOf(nodes);
    }

    public Box withName(String value) {
        return new Box(id, value, nodes, x, y, icon);
    }

    public Box withNodes(List<UUID> value) {
        return new Box(id, name, value, x, y, icon);
    }

    public Box at(int newX, int newY) {
        return new Box(id, name, nodes, newX, newY, icon);
    }

    public Box withIcon(String value) {
        return new Box(id, name, nodes, x, y, value);
    }
}
