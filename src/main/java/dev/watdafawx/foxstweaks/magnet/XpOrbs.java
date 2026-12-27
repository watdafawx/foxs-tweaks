package dev.watdafawx.foxstweaks.magnet;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.entity.ExperienceOrb;

/**
 * What an XP orb holds. Vanilla stacks equal orbs in one ({@code value} times {@code count}). Clumps merges any orbs and
 * keeps value to count in a map of its own, next to which the two fields say nothing useful.
 */
final class XpOrbs {
    private static final @Nullable Method GET = method("clumps$getClumpedMap"), SET = method("clumps$setClumpedMap", Map.class);

    private XpOrbs() {
    }

    private static @Nullable Method method(String name, Class<?>... types) {
        try {
            return ExperienceOrb.class.getMethod(name, types);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    static long points(ExperienceOrb orb) {
        if (GET == null || SET == null)
            return (long) orb.value * orb.count;

        try {
            long sum = 0;
            for (var e : ((Map<?, ?>) GET.invoke(orb)).entrySet())
                sum += (long) (Integer) e.getKey() * (Integer) e.getValue();
            return sum;
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** Takes up to {@code room} points out of an orb that holds more, and gives what was taken. */
    static int split(ExperienceOrb orb, int room) {
        if (GET == null || SET == null) {
            // Whole orbs only: a changed value would not fit what vanilla saves it as.
            int units = orb.value <= 0 ? 0 : Math.min(orb.count - 1, room / orb.value);
            orb.count -= units;
            return units * orb.value;
        }

        long rest = points(orb) - room;
        if (rest <= 0 || rest > Integer.MAX_VALUE)
            return 0;

        try {
            SET.invoke(orb, new HashMap<>(Map.of((int) rest, 1)));
            orb.value = (int) rest;
            orb.count = 1;
            return room;
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }
}
