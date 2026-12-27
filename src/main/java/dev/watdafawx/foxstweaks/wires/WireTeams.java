package dev.watdafawx.foxstweaks.wires;

import java.util.UUID;

import com.mojang.logging.LogUtils;

import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;

/** The only class here that touches FTB Teams: call it only behind {@link WireAccess#teams()}, or it does not load. */
final class WireTeams {
    /** Whether that player is in the owner's team. Without a party a player's team is just themselves. */
    static boolean same(UUID owner, UUID player) {
        try {
            var api = FTBTeamsAPI.api();
            return api.isManagerLoaded() && api.getManager().getTeamForPlayerID(owner).map(team -> team.getMembers().contains(player)).orElse(false);
        } catch (RuntimeException | LinkageError e) {
            LogUtils.getLogger().warn("Wires: FTB Teams did not answer ({}), so its members get no access", e.toString());
            return false;
        }
    }

    private WireTeams() {
    }
}
