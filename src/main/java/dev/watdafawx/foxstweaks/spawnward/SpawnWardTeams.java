package dev.watdafawx.foxstweaks.spawnward;

import java.util.UUID;

import com.mojang.logging.LogUtils;

import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * The only class here that touches FTB Teams. Callers go through {@link #available()} first, so on a pack without FTB
 * Teams this class is never loaded.
 */
final class SpawnWardTeams {
    private static final Logger LOGGER = LogUtils.getLogger();

    private SpawnWardTeams() {
    }

    static boolean available() {
        return ModList.get().isLoaded("ftbteams");
    }

    /** True when the two players share an FTB Teams team (a party or either one's own solo team: only themselves). */
    static boolean sameTeam(UUID a, UUID b) {
        if (!available())
            return false;
        try {
            var api = FTBTeamsAPI.api();
            return api.isManagerLoaded() && api.getManager().arePlayersInSameTeam(a, b);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Spawn Ward: FTB Teams did not answer ({}), treating the ward as private", e.toString());
            return false;
        }
    }
}
