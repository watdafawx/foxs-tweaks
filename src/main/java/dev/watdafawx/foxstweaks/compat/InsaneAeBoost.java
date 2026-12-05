package dev.watdafawx.foxstweaks.compat;

import java.util.List;

import dev.watdafawx.foxstweaks.Config;

/**
 * Extra machines for InsaneAE's tick burst (see {@code mixin/InsaneAeTickBoostMixin}). Touches no InsaneAE or AE2
 * type, so it is safe to load without either.
 */
public final class InsaneAeBoost {
    private InsaneAeBoost() {
    }

    /** True when {@code type} or a parent class is in {@code insaneAeBoostClasses} (full or simple name). */
    public static boolean listed(Class<?> type) {
        List<? extends String> names = Config.SPEC.isLoaded()
                ? Config.INSANE_AE_BOOST_CLASSES.get()
                : Config.INSANE_AE_BOOST_CLASSES.getDefault();
        if (names.isEmpty()) {
            return false;
        }

        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (String name : names) {
                if (name.equals(c.getName()) || name.equals(c.getSimpleName())) {
                    return true;
                }
            }
        }
        return false;
    }
}
