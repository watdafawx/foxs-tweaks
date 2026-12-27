package dev.watdafawx.foxstweaks.wires;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

/**
 * What the chart draws: the player's graph, the nodes whose chunk is not loaded and what each wire is doing.
 *
 * @param open the chart should open; false only refreshes one already open
 */
public record WireSnapshot(WireGraph graph, Set<UUID> unloaded, Map<Integer, Status> status, boolean open) {
    public static final Codec<WireSnapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
            WireGraph.CODEC.fieldOf("graph").forGetter(WireSnapshot::graph),
            UUIDUtil.STRING_CODEC.listOf().fieldOf("unloaded").forGetter(s -> java.util.List.copyOf(s.unloaded)),
            Codec.unboundedMap(Codec.STRING.xmap(Integer::parseInt, String::valueOf), Codec.STRING.xmap(Status::valueOf, Status::name))
                    .fieldOf("status").forGetter(WireSnapshot::status),
            Codec.BOOL.fieldOf("open").forGetter(WireSnapshot::open))
            .apply(i, (graph, unloaded, status, open) -> new WireSnapshot(graph, new HashSet<>(unloaded), new HashMap<>(status), open)));
}
