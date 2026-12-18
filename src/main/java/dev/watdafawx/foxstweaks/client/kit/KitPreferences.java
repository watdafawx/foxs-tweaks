package dev.watdafawx.foxstweaks.client.kit;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import io.github.watdafawx.foxui.GuiKitTheme;

/** Keep theme and scale choices local to this mod. */
public final class KitPreferences {
    private KitPreferences() {}

    public static SpawnWardThemeMode savedMode() {
        return ClientConfig.SPEC.isLoaded() ? ClientConfig.SPAWN_WARD_THEME.get() : SpawnWardThemeMode.AUTO;
    }

    public static void saveMode(SpawnWardThemeMode mode) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_THEME.set(mode);
            ClientConfig.SPAWN_WARD_THEME.save();
        }
    }

    public static int savedGuiScale() {
        return ClientConfig.SPEC.isLoaded() ? ClientConfig.SPAWN_WARD_GUI_SCALE.get() : 0;
    }

    public static void saveGuiScale(int scale) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_GUI_SCALE.set(scale);
            ClientConfig.SPAWN_WARD_GUI_SCALE.save();
        }
    }

    public static boolean savedGlass() {
        return ClientConfig.SPEC.isLoaded() && ClientConfig.GUI_GLASS.get();
    }

    public static void saveGlass(boolean glass) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.GUI_GLASS.set(glass);
            ClientConfig.GUI_GLASS.save();
        }
    }

    public static GuiKitTheme load() {
        return load(savedMode());
    }

    public static GuiKitTheme load(SpawnWardThemeMode mode) {
        return GuiKitTheme.load(GuiKitTheme.Mode.valueOf(mode.name()), savedGlass());
    }
}
