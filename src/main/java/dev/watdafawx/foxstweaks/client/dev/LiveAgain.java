package dev.watdafawx.foxstweaks.client.dev;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;

import net.neoforged.bus.EventBus;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Runs again what a swapped class only does once. {@code tools/live/Parts.java} decides what that may be and adds the methods called here to the
 * class. Throws if it cannot: then the other side says that a restart is needed.
 */
final class LiveAgain {
    private LiveAgain() {
    }

    /** @param words {@code values}, {@code subscribe}, or {@code listeners} and how many of them the class added so far */
    static String run(String[] words, String name) {
        try {
            // Not initialised by this: what it does then is already the new code.
            var type = Class.forName(name, false, LiveAgain.class.getClassLoader());
            switch (words[0]) {
                case "values" -> call(type, "live$values");
                case "subscribe" -> {
                    if (!listeners().containsKey(type))
                        throw new IllegalStateException("it is not on the game's event bus");
                    NeoForge.EVENT_BUS.unregister(type);
                    NeoForge.EVENT_BUS.register(type);
                }
                case "listeners" -> {
                    int expected = Integer.parseInt(words[1]);
                    // A lambda's class is named after the class it is written in.
                    var own = listeners().keySet().stream().filter(l -> l.getClass().getName().startsWith(name + "$$Lambda")).toList();
                    if (own.size() != expected)
                        throw new IllegalStateException(own.size() + " of its " + expected + " listeners are on the bus");
                    own.forEach(NeoForge.EVENT_BUS::unregister);
                    call(type, "live$listeners");
                }
                default -> throw new IllegalArgumentException(words[0]);
            }
            return "";
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e instanceof InvocationTargetException ? "it threw " + e.getCause() : e.toString(), e);
        }
    }

    private static void call(Class<?> type, String method) throws ReflectiveOperationException {
        var run = type.getDeclaredMethod(method);
        run.setAccessible(true);
        run.invoke(null);
    }

    /** What was registered: a class, an object or a lambda. */
    @SuppressWarnings("unchecked")
    private static Map<Object, List<?>> listeners() throws ReflectiveOperationException {
        var field = EventBus.class.getDeclaredField("listeners");
        field.setAccessible(true);
        return (Map<Object, List<?>>) field.get(NeoForge.EVENT_BUS);
    }
}
