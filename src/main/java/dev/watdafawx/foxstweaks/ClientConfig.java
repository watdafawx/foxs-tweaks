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

    // ---- magnetHud ----
    public enum MagnetHudSpot {
        LEFT_OF_HOTBAR,
        RIGHT_OF_HOTBAR,
        ABOVE_HOTBAR,
        TOP_LEFT,
        TOP_CENTER,
        TOP_RIGHT,
        MIDDLE_LEFT,
        MIDDLE_RIGHT,
        BOTTOM_LEFT,
        BOTTOM_RIGHT
    }

    public enum MagnetHudAnimation {
        OFF,
        WORKING,
        ALWAYS
    }

    static {
        BUILDER.push("magnetHud");
    }

    public static final ModConfigSpec.BooleanValue MAGNET_HUD = BUILDER
            .comment("Show the Item Magnet's on/off icon on the HUD.")
            .define("magnetHudShown", true);

    public static final ModConfigSpec.BooleanValue MAGNET_HUD_BACKGROUND = BUILDER
            .comment("Draw a dark square behind the magnet icon.")
            .define("magnetHudBackground", false);

    public static final ModConfigSpec.EnumValue<MagnetHudSpot> MAGNET_HUD_SPOT = BUILDER
            .comment("The point of the screen the magnet icon hangs from. The magnet menu's HUD icon editor sets this.")
            .defineEnum("magnetHudSpot", MagnetHudSpot.LEFT_OF_HOTBAR);

    public static final ModConfigSpec.IntValue MAGNET_HUD_X = BUILDER
            .comment("Sideways offset of the magnet icon from its spot, in GUI pixels.")
            .defineInRange("magnetHudX", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue MAGNET_HUD_Y = BUILDER
            .comment("Vertical offset of the magnet icon from its spot, in GUI pixels.")
            .defineInRange("magnetHudY", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue MAGNET_HUD_SCALE = BUILDER
            .comment("Size of the magnet icon, in percent.")
            .defineInRange("magnetHudScale", 100, 50, 300);

    public static final ModConfigSpec.EnumValue<MagnetHudAnimation> MAGNET_HUD_ANIMATION = BUILDER
            .comment("OFF: still icon. WORKING: moves while pulling. ALWAYS: also a faint spark now and then while on.")
            .defineEnum("magnetHudAnimation", MagnetHudAnimation.ALWAYS);

    static {
        BUILDER.pop();
    }

    // ---- logisticsNetworks ----
    static {
        BUILDER.push("tagPattern");
    }

    public static final ModConfigSpec.IntValue TAG_PATTERN_WIDTH = BUILDER
            .comment("Width of the Tag Pattern editor; drag its corner to change it")
            .defineInRange("tagPatternWidth", 304, 304, 640);
    public static final ModConfigSpec.IntValue TAG_PATTERN_ROWS = BUILDER
            .comment("Rows in the Tag Pattern editor's list; drag its corner to change it")
            .defineInRange("tagPatternRows", 5, 5, 16);

    static {
        BUILDER.pop();
    }

    static {
        BUILDER.push("logisticsNetworks");
    }

    public static final ModConfigSpec.BooleanValue LNET_FOXS_UI = BUILDER
            .comment("Fox's panel and network map on top of Logistics Networks' screens. The button beside those screens flips this.")
            .define("lnetFoxsUi", true);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }
}
