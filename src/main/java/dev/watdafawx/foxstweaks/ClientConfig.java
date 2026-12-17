package dev.watdafawx.foxstweaks;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Per-player, client-only settings. Written to {@code config/foxstweaks-client.toml} on first run. */
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ---- toolbox ----
    static {
        BUILDER.push("toolbox");
    }

    public static final ModConfigSpec.BooleanValue LARGE_TOOLBOX_ROWS = BUILDER
            .comment(
                    "How the Large Toolbox's screen arranges its compartments. false: Create's circle, two pages",
                    "you scroll between. true: two rows of eight. The toggle button in the screen flips this and",
                    "remembers it, so this is only needed to set it by hand.")
            .define("largeToolboxRows", false);

    static {
        BUILDER.pop();
    }

    // ---- spawnWard ----
    public enum SpawnWardThemeMode {
        AUTO,
        LIGHT,
        DARK
    }

    static {
        BUILDER.push("spawnWard");
    }

    public static final ModConfigSpec.EnumValue<SpawnWardThemeMode> SPAWN_WARD_THEME = BUILDER
            .comment(
                    "Theme for the Spawn Ward screen. AUTO follows the active AE2 / resource pack look",
                    "(or vanilla when AE2 is not installed). LIGHT and DARK force a light or dark look.",
                    "The small icon button in the top-right corner of the Spawn Ward screen cycles this.")
            .defineEnum("spawnWardTheme", SpawnWardThemeMode.AUTO);

    public static final ModConfigSpec.IntValue SPAWN_WARD_GUI_SCALE = BUILDER
            .comment(
                    "GUI scale for the Spawn Ward screen, independent of the game's GUI scale.",
                    "0 follows the game's setting, -1 picks Auto (largest scale that fits comfortably),",
                    "and 1-6 pins a fixed scale.")
            .defineInRange("spawnWardGuiScale", 0, -1, 6);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }
}
