package dev.watdafawx.foxstweaks.compat;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.fml.ModList;

/**
 * Mekanism-MoreMachine (mekmm) up to 1.4.2 looks for another Large Wind Generator by reading every block of a 5x5
 * chunk area, all heights (about 2 million {@code getBlockState} calls per check). 1.4.3 reads each loaded chunk's
 * block entity map instead. This is that 1.4.3 loop, applied to older jars only.
 */
public final class MekmmWindCheck {
    /** Last mekmm version that still has the block scan. */
    private static final int[] LAST_SLOW = { 1, 4, 2 };

    private static volatile Boolean oldVersion;

    private MekmmWindCheck() {
    }

    public static boolean enabled() {
        return Config.enabled(Config.MEKMM_WIND_CHECK) && isOldVersion();
    }

    /** True while the loaded mekmm is 1.4.2 or older. Unknown version = false (leave their code alone). */
    public static boolean isOldVersion() {
        Boolean cached = oldVersion;
        if (cached == null) {
            cached = ModList.get().getModContainerById("mekmm")
                    .map(c -> older(String.valueOf(c.getModInfo().getVersion())))
                    .orElse(false);
            oldVersion = cached;
        }
        return cached;
    }

    /** Leading {@code major.minor.patch} of a version string like {@code 1.4.3-SNAPSHOT+2026...}; missing parts are 0. */
    static boolean older(String version) {
        String[] parts = version.split("[^0-9]+");
        int[] now = new int[3];
        int n = 0;
        for (String p : parts) {
            if (p.isEmpty())
                continue;
            if (n == 3)
                break;
            try {
                now[n++] = Integer.parseInt(p);
            } catch (NumberFormatException e) {
                break;
            }
        }
        for (int i = 0; i < 3; i++) {
            if (now[i] != LAST_SLOW[i]) {
                return now[i] < LAST_SLOW[i];
            }
        }
        return true;
    }

    /**
     * Same answer as the block scan: true when another loaded block entity of {@code self}'s class sits in the
     * 5x5 chunks around it. The generator's surround blocks carry no block entity, so only main blocks count.
     */
    public static boolean otherNearby(BlockEntity self, Level level, int chunkRadius) {
        ChunkPos centre = new ChunkPos(self.getBlockPos());
        Class<?> type = self.getClass();
        for (int cx = centre.x - chunkRadius; cx <= centre.x + chunkRadius; cx++) {
            for (int cz = centre.z - chunkRadius; cz <= centre.z + chunkRadius; cz++) {
                // not loaded: skipped, and asking must not load it
                if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
                    continue;
                }
                for (BlockEntity other : chunk.getBlockEntities().values()) {
                    if (other != self && other.getClass() == type && !other.isRemoved()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
