package dev.watdafawx.foxstweaks.client.raven;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/** What a shelf is like today. Every number steers the eye or the books; {@link #CALM} is the shelf with moods switched off. */
enum RavenMood {
    //       lids  open  shut  blink  dart  follow  orbit  shuffle
    CALM(1.00F, 170, 120, 90, 0.04F, 0.22F, 1.0F, 55),
    SLEEPY(0.42F, 150, 170, 46, 0.00F, 0.05F, 0.45F, 120),
    CURIOUS(1.18F, 260, 40, 130, 0.02F, 0.40F, 1.1F, 50),
    RESTLESS(1.05F, 110, 45, 26, 0.75F, 0.55F, 2.1F, 22),
    PROUD(0.66F, 260, 80, 170, 0.00F, 0.14F, 0.8F, 90),
    MISCHIEVOUS(0.92F, 140, 60, 60, 0.10F, 0.35F, 1.4F, 30);

    /** How far the lids open. */
    final float lids;
    /** Ticks the eye stays open, then shut. */
    final int open;
    final int shut;
    /** Average ticks between blinks. */
    final int blink;
    /** How much the gaze jumps about by itself. */
    final float dart;
    /** How quickly the gaze catches up with you. */
    final float follow;
    final float orbit;
    /** Ticks between two books trading places while unseen. */
    final int shuffle;

    RavenMood(float lids, int open, int shut, int blink, float dart, float follow, float orbit, int shuffle) {
        this.lids = lids;
        this.open = open;
        this.shut = shut;
        this.blink = blink;
        this.dart = dart;
        this.follow = follow;
        this.orbit = orbit;
        this.shuffle = shuffle;
    }

    static RavenMood today(Level level, BlockPos pos) {
        long day = level.getDayTime() / 24000L;
        // Two shelves in one room need not agree, and no temper lasts two days.
        int start = (int) (RavenDraw.hash(pos.hashCode(), 77) * 5);
        int step = (int) Math.floorMod(day * 2 + day / 5, 5L);
        return values()[1 + (start + step) % 5];
    }

    Component label() {
        return Component.translatable("foxstweaks.raven_shelf.mood." + name().toLowerCase(java.util.Locale.ROOT));
    }
}
