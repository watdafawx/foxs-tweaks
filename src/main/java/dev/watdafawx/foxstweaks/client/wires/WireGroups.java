package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Which blocks come along with one while a key is held: those of the same sort that touch it, or all of them nearby. */
final class WireGroups {
    /** How far a touching row is followed, and how far around a block "nearby" is. The server allows {@link WireWheel#GROUP_REACH}. */
    private static final int AREA = 8;

    enum Mode {
        ONE, TOUCHING, AREA
    }

    static Mode held() {
        if (FoxsTweaksKeys.devWireAreaHeld || FoxsTweaksKeys.isHeld(FoxsTweaksKeys.WIRE_AREA))
            return Mode.AREA;

        return FoxsTweaksKeys.devWireGroupHeld || FoxsTweaksKeys.isHeld(FoxsTweaksKeys.WIRE_GROUP) ? Mode.TOUCHING : Mode.ONE;
    }

    /** The seeds first, then what comes with them, nearest first. Never more than a pull takes. */
    static Map<BlockPos, Direction> with(ClientLevel level, Map<BlockPos, Direction> seeds, Mode mode) {
        var all = new LinkedHashMap<>(seeds);

        if (mode == Mode.ONE)
            return all;

        for (var seed : seeds.entrySet()) {
            var from = seed.getKey();
            var sort = level.getBlockState(from).getBlock();

            if (mode == Mode.TOUCHING) {
                var next = new ArrayDeque<BlockPos>();
                next.add(from);

                while (!next.isEmpty() && all.size() < WireWheel.MOST) {
                    var at = next.poll();

                    for (var side : Direction.values()) {
                        var pos = at.relative(side);

                        if (all.size() < WireWheel.MOST && pos.distSqr(from) <= WireWheel.GROUP_REACH * WireWheel.GROUP_REACH && level.getBlockState(pos).is(sort)
                                && all.putIfAbsent(pos, seed.getValue()) == null)
                            next.add(pos);
                    }
                }
            } else {
                BlockPos.betweenClosedStream(from.offset(-AREA, -AREA, -AREA), from.offset(AREA, AREA, AREA))
                        .filter(pos -> level.getBlockState(pos).is(sort)).map(BlockPos::immutable).filter(pos -> !all.containsKey(pos))
                        .sorted(Comparator.comparingDouble(from::distSqr)).limit(WireWheel.MOST - all.size()).forEach(pos -> all.put(pos, seed.getValue()));
            }
        }

        return all;
    }

    private WireGroups() {
    }
}
