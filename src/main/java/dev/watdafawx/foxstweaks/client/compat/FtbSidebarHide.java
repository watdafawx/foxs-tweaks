package dev.watdafawx.foxstweaks.client.compat;

import dev.ftb.mods.ftblibrary.api.client.FTBLibraryClientApi;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;

/** FTB Library draws its sidebar at the top left of every container, where the filter panel of these windows is on a small screen. */
public final class FtbSidebarHide {
    private FtbSidebarHide() {
    }

    public static void magnetWindows() {
        try {
            FTBLibraryClientApi.get().addSidebarScreenBlacklist(MagnetScreen.class.getName(), MagnetarScreen.class.getName());
        } catch (LinkageError e) {
            // A version without the list: the sidebar stays.
        }
    }
}
