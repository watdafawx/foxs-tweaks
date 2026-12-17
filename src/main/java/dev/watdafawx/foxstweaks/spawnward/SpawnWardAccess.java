package dev.watdafawx.foxstweaks.spawnward;

/** Who besides the owner and operators may change a ward's switches and box. */
public enum SpawnWardAccess {
    /** Only the placer (and operators). */
    PRIVATE,
    /** The placer's FTB Teams team (and operators). Behaves like {@link #PRIVATE} without FTB Teams. */
    TEAM,
    /** Anyone. */
    PUBLIC;

    public static SpawnWardAccess of(int ordinal) {
        SpawnWardAccess[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : PRIVATE;
    }

    public static SpawnWardAccess of(String name) {
        for (SpawnWardAccess a : values())
            if (a.name().equalsIgnoreCase(name))
                return a;
        return PRIVATE;
    }

    /** The next mode in the cycle; {@code teams} says whether TEAM is on offer (FTB Teams installed). */
    public SpawnWardAccess next(boolean teams) {
        SpawnWardAccess n = values()[(ordinal() + 1) % values().length];
        return n == TEAM && !teams ? n.next(false) : n;
    }
}
