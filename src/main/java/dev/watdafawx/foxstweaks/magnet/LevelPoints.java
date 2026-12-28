package dev.watdafawx.foxstweaks.magnet;

import net.minecraft.server.level.ServerPlayer;

/** Levels as the points they are worth, so moving some never rounds any away. */
public final class LevelPoints {
    /** Above this the sums no longer fit. */
    static final int MOST = 1_000_000_000;

    private LevelPoints() {
    }

    /** What it takes from 0 to this level. */
    public static long total(long level) {
        return level <= 16 ? level * level + 6 * level
                : level <= 31 ? (5 * level * level - 81 * level + 720) / 2
                : (9 * level * level - 325 * level + 4440) / 2;
    }

    /** A level and how far the bar is, which holds whole points as a fraction. */
    public static long of(long level, float progress) {
        return total(level) + Math.round((double) progress * (total(level + 1) - total(level)));
    }

    /** The highest level these points reach. */
    public static int level(long points) {
        int low = 0, high = MOST;

        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            if (total(mid) <= points)
                low = mid;
            else
                high = mid - 1;
        }

        return low;
    }

    static void set(ServerPlayer player, long points) {
        long change = points - of(player.experienceLevel, player.experienceProgress);
        int level = level(points);
        player.setExperienceLevels(level);
        player.setExperiencePoints((int) (points - total(level)));
        player.totalExperience = (int) Math.clamp(player.totalExperience + change, 0, Integer.MAX_VALUE);
    }
}
