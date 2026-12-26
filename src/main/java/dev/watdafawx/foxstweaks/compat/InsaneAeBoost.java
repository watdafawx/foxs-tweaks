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

    /**
     * True for a machine to burst: a listed one, or, with universal acceleration cards on, any that InsaneAE has no hook
     * of its own on. {@code AccelCards} is only touched here, once InsaneAE (and so AE2 and Mixin) is running.
     */
    public static boolean boost(Class<?> type) {
        return listed(type) || AccelCards.enabled() && !AccelCards.hasOwnSpeedHook(type);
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
