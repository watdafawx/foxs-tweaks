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

    public static final ModConfigSpec.BooleanValue GUI_GLASS = BUILDER
            .comment(
                    "Draw every Fox UI screen of this mod as translucent frosted glass, light or dark per the theme.",
                    "The Glass switch in each screen's cog menu flips this.")
            .define("guiGlass", false);

    static {
        BUILDER.pop();
    }

    // ---- attributeDial ----
    static {
        BUILDER.push("attributeDial");
    }

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> DIAL_BOOKMARKS = BUILDER
            .comment(
                    "Attribute ids starred in the Attribute Dial. The star on a list row adds or removes one;",
                    "this is only needed to edit the list by hand.")
            .defineListAllowEmpty("dialBookmarks", java.util.List.of(), () -> "minecraft:generic.luck", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<String> DIAL_LAST_ATTRIBUTE = BUILDER
            .comment("The attribute the Attribute Dial had selected last time. Remembered automatically.")
            .define("dialLastAttribute", "");

    public static final ModConfigSpec.BooleanValue DIAL_HIDE_UNCHANGED = BUILDER
            .comment("Whether the Attribute Dial hides attributes you have not dialled. Remembered automatically.")
            .define("dialHideUnchanged", false);

    public static final ModConfigSpec.BooleanValue DIAL_BOOKMARKED_ONLY = BUILDER
            .comment("Whether the Attribute Dial lists only starred attributes. Remembered automatically.")
            .define("dialBookmarkedOnly", false);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }
}
