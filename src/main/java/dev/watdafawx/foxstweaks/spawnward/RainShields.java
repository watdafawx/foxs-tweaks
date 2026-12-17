package dev.watdafawx.foxstweaks.spawnward;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Asks "is this point under a Rain Shield" on either side. The server reads the saved data; the client reads the copy
 * {@link RainShieldSyncPayload} keeps in {@link #client}. Used by the weather mixins (see {@code docs/agents/rain-shield.md}).
 */
public final class RainShields {
    /** The shields of the client's dimension. Replaced whole, never edited, so readers need no lock. */
    public static volatile List<SpawnWardBoxesPayload.Box> client = List.of();

    private static final java.util.ArrayList<SpawnWardBoxesPayload.Box> pending = new java.util.ArrayList<>();

    static void receive(RainShieldSyncPayload page) {
        if (page.first()) pending.clear();
        if (pending.size() + page.boxes().size() > RainShieldSyncPayload.MAX) return;
        pending.addAll(page.boxes());
        if (page.last()) {
            client = List.copyOf(pending);
            pending.clear();
        }
    }

    /** Set by the lightning hook while it asks vanilla "is it raining here" and wants the answer without any shield. */
    public static boolean bypass;

    private RainShields() {
    }

    public static boolean blocksRain(Level level, BlockPos pos) {
        return blocks(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, false);
    }

    public static boolean blocksLightning(Level level, BlockPos pos) {
        return blocks(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, true);
    }

    private static boolean blocks(Level level, double x, double y, double z, boolean lightning) {
        if (level.isClientSide) {
            for (SpawnWardBoxesPayload.Box b : client)
                if ((lightning ? b.dread() : b.mega()) && b.contains(x, y, z))
                    return true;
            return false;
        }
        if (!(level instanceof ServerLevel server))
            return false;
        SpawnWardData data = SpawnWardData.getRain(server);
        if (data.isEmpty())
            return false;
        for (SpawnWardData.Ward w : data.all())
            if ((lightning ? w.dread : w.mega) && w.contains(x, y, z))
                return true;
        return false;
    }

    /** True when the server's dimension has any shield at all; lets hot paths skip the heightmap lookups. */
    public static boolean any(ServerLevel level) {
        return !SpawnWardData.getRain(level).isEmpty();
    }
}
