package dev.watdafawx.foxstweaks.relics;

import it.hurts.sskirillss.relics.api.relics.data.AbilityData;
import it.hurts.sskirillss.relics.api.relics.data.ResearchData;

import java.lang.reflect.Method;

/**
 * Which Relics API generation is installed. We compile against the old one (abilities with levels,
 * upgrade points and a five-click {@code LockData}); Relics 0.12.14 removed all of that (abilities
 * no longer upgrade, unlocking is {@code mayUnlock()} + {@code ResearchData#setLockOpen}). The old
 * calls only ever execute when {@link #UPGRADES} is true, and the new ones are reflective because
 * they do not exist in the jar we compile against.
 */
public final class RelicsCompat {
    /** True on Relics builds where abilities can still be upgraded (and {@code getLockData} exists). */
    public static final boolean UPGRADES = has(AbilityData.class, "canBeUpgraded");

    private static final Method MAY_UNLOCK = find(AbilityData.class, "mayUnlock");
    private static final Method SET_LOCK_OPEN = find(ResearchData.class, "setLockOpen", boolean.class);

    private RelicsCompat() {
    }

    /**
     * New-API unlock: opens the research lock of an ability whose level and rank are enough, like Relics'
     * own unlock packet does.
     *
     * @return whether the lock was opened.
     */
    public static boolean unlockNew(AbilityData ability) {
        if (MAY_UNLOCK == null || SET_LOCK_OPEN == null)
            return false;

        try {
            if (!(Boolean) MAY_UNLOCK.invoke(ability))
                return false;

            SET_LOCK_OPEN.invoke(ability.getResearchData(), true);

            return true;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static boolean has(Class<?> type, String name) {
        for (Method method : type.getMethods())
            if (method.getName().equals(name))
                return true;

        return false;
    }

    private static Method find(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
