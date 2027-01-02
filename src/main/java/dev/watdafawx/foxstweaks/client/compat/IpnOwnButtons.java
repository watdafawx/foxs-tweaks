package dev.watdafawx.foxstweaks.client.compat;

import dev.watdafawx.foxstweaks.client.MagnetWindow;
import net.minecraft.client.Minecraft;

/**
 * Which of our two Inventory Profiles Next buttons FTB's sidebar draws right now, so IPN's own copies can give way. Counted from
 * the drawing itself, because FTB does not draw a button the player hid in its edit mode. Names no FTB or IPN type.
 */
public final class IpnOwnButtons {
    /** Frames IPN drew since FTB last drew ours. */
    private static int editorUnseen = 99, settingsUnseen = 99;

    private IpnOwnButtons() {
    }

    static void drewEditor() {
        editorUnseen = 0;
    }

    static void drewSettings() {
        settingsUnseen = 0;
    }

    /** Asked by IPN's button once a frame. On the magnet's and Magnetar's windows their corner belongs to the filter panel. */
    public static boolean giveWay(boolean editor) {
        return Minecraft.getInstance().screen instanceof MagnetWindow || (editor ? ++editorUnseen : ++settingsUnseen) <= 2;
    }

    /** For the dev check: whether our editor and settings buttons are drawn. */
    public static boolean[] devDrawn() {
        return new boolean[] {editorUnseen <= 2, settingsUnseen <= 2};
    }
}
