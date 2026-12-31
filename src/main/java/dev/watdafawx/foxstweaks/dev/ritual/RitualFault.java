package dev.watdafawx.foxstweaks.dev.ritual;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;

import dev.watdafawx.foxstweaks.ritual.Ritual;
import dev.watdafawx.foxstweaks.ritual.Rituals;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** For {@code dev/RitualCheck}: puts itself before one machine's adapter, to count what it is asked and to let it fail as after an update of the mod. */
final class RitualFault implements AutoCloseable {
    private final BlockEntityType<?> type;
    private final Ritual real;
    /** The method that throws, or none. */
    String throwing = "";
    /** So many calls of it still work. */
    int works;
    int plans;

    RitualFault(BlockEntity machine) {
        type = machine.getType();
        real = Rituals.of(machine);
        known().put(type, (Ritual) Proxy.newProxyInstance(Ritual.class.getClassLoader(), new Class<?>[] { Ritual.class }, (proxy, method, args) -> {
            if (method.getName().equals("plan"))
                plans++;

            if (method.getName().equals(throwing) && works-- <= 0)
                throw new NoSuchMethodError("the check wants " + throwing + " to fail");

            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }));
    }

    @SuppressWarnings("unchecked")
    private static Map<BlockEntityType<?>, Ritual> known() {
        try {
            var field = Rituals.class.getDeclaredField("KNOWN");
            field.setAccessible(true);
            return (Map<BlockEntityType<?>, Ritual>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        known().put(type, real);
    }
}
