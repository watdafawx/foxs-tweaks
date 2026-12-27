package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.DyeColor;

/**
 * What the chart shows for a box of another network.
 *
 * @param nodes  its nodes; empty for a player who may not edit that network, who then only learns how many there are
 * @param state  why its wires are paused, or {@code OK}
 * @param access the player may edit that network, so they may wire this box
 */
public record Linked(UUID network, String networkName, DyeColor color, String name, String icon, List<NodeRef> nodes, int count, LinkState state,
        boolean access) {
    public static final Codec<Linked> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Linked::network),
            Codec.STRING.fieldOf("networkName").forGetter(Linked::networkName),
            DyeColor.CODEC.fieldOf("color").forGetter(Linked::color),
            Codec.STRING.fieldOf("name").forGetter(Linked::name),
            Codec.STRING.fieldOf("icon").forGetter(Linked::icon),
            NodeRef.CODEC.listOf().fieldOf("nodes").forGetter(Linked::nodes),
            Codec.INT.fieldOf("count").forGetter(Linked::count),
            LinkState.CODEC.fieldOf("state").forGetter(Linked::state),
            Codec.BOOL.fieldOf("access").forGetter(Linked::access))
            .apply(i, Linked::new));
}
