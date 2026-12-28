package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.dev.MagnetWorld.*;

import java.util.List;
import java.util.Optional;

import dev.watdafawx.foxstweaks.dev.MagnetWorld;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import net.minecraft.server.level.ServerPlayer;

/** Sample data of the magnet's and the Magnetar's screens for {@link LiveScreens}. */
final class MagnetLive {
    private MagnetLive() {
    }

    static void magnet(ServerPlayer p) {
        furnish(p);
        p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0, 0);
    }

    static void magnetar(ServerPlayer p) {
        furnish(p);
        // So that + has something to put in.
        p.setExperienceLevels(12);
        p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
    }

    static void openMagnetar(ServerPlayer p) {
        MagnetNetwork.openMagnetBlocker(p, bin.above());
    }

    private static void furnish(ServerPlayer p) {
        // The place of the first time, wherever the player is now.
        if (home == null)
            MagnetWorld.begin(p);

        MagnetUi.noZones(p);
        MagnetUi.furnish(p);
        var filters = List.of(of(Action.VOID, 64, "#c:cobblestones"), of(Action.TAKE, 32, "minecraft:torch", "minecraft:diamond"),
                of(Action.AE2, 0, "@ae2").paused(true));
        set(p, s -> s.withFilters(FilterList.MAGNET.withFilters(filters)));
        collector(p).setFilters(FilterList.MAGNETAR.withFilters(filters));
        // Some levels stored, so that the bar and Retrieve have something to show.
        collector(p).setXp(new CollectorXp.Settings(true, false, Optional.empty(), Optional.empty()));
        collector(p).xp().stored(500_000);
    }
}
