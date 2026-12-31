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
    public enum SpawnWardThemeMode implements net.neoforged.neoforge.common.TranslatableEnum {
        AUTO,
        LIGHT,
        DARK;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.theme." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    static {
        BUILDER.push("spawnWard");
    }

    public static final ModConfigSpec.EnumValue<SpawnWardThemeMode> SPAWN_WARD_THEME = BUILDER
            .comment(
                    "Light or dark look for Fox's own screens. AUTO follows AE2 or your resource pack (vanilla",
                    "without AE2). A screen's cog menu changes this too.")
            .defineEnum("spawnWardTheme", SpawnWardThemeMode.AUTO);

    public static final ModConfigSpec.IntValue SPAWN_WARD_GUI_SCALE = BUILDER
            .comment(
                    "GUI scale of the Spawn Ward and Rain Shield screen. 0: the game's setting. -1: the largest",
                    "that fits. 1 to 6: fixed.")
            .defineInRange("spawnWardGuiScale", 0, -1, 6);

    public static final ModConfigSpec.BooleanValue GUI_GLASS = BUILDER
            .comment(
                    "Draw Fox's own screens as see-through frosted glass. The Glass switch in a screen's cog menu",
                    "changes this too.")
            .define("guiGlass", false);

    public static final ModConfigSpec.IntValue GUI_GLASS_BLUR = BUILDER
            .comment(
                    "How blurry the world behind Frosted Glass screens is, in percent. 0 keeps it sharp.",
                    "The Blur slider in each screen's cog menu sets this.")
            .defineInRange("guiGlassBlur", 50, 0, 100);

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
    public enum MagnetHudSpot implements net.neoforged.neoforge.common.TranslatableEnum {
        LEFT_OF_HOTBAR,
        RIGHT_OF_HOTBAR,
        ABOVE_HOTBAR,
        TOP_LEFT,
        TOP_CENTER,
        TOP_RIGHT,
        MIDDLE_LEFT,
        MIDDLE_RIGHT,
        BOTTOM_LEFT,
        BOTTOM_RIGHT;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.magnet.hud.spot." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public enum MagnetHudAnimation implements net.neoforged.neoforge.common.TranslatableEnum {
        OFF,
        WORKING,
        ALWAYS;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.magnet_animation." + name().toLowerCase(java.util.Locale.ROOT));
        }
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

    static {
        BUILDER.push("ritualEffects");
    }

    public static final ModConfigSpec.BooleanValue RITUAL_EFFECTS = BUILDER
            .comment(
                    "Show effects on rituals that a pattern provider is running. Off also silences the finish",
                    "chime.")
            .define("ritualEffects", true);

    public enum RitualStyle {
        CIRCLE, CUBES, SCAN, ORBIT, ALL
    }

    public static final ModConfigSpec.EnumValue<RitualStyle> RITUAL_STYLE = BUILDER
            .comment("How such a ritual looks: a circle on the ground, data cubes from the provider, a scan over the blocks, motes in orbit, or all four.")
            .defineEnum("ritualStyle", RitualStyle.CIRCLE);

    public static final ModConfigSpec.BooleanValue RITUAL_STUCK = BUILDER
            .comment("The effect turns red while a ritual is waiting for something and cannot go on.")
            .define("ritualStuckWarning", true);

    public static final ModConfigSpec.BooleanValue RITUAL_OUTPUT = BUILDER
            .comment("A small copy of what is being made floats over the machine.")
            .define("ritualOutputPreview", true);

    public static final ModConfigSpec.BooleanValue RITUAL_REFUSALS = BUILDER
            .comment("Red marks on a machine, and on what is in the way, while it goes on refusing a pattern.")
            .define("ritualRefusalMarks", true);

    public static final ModConfigSpec.BooleanValue RITUAL_BURST = BUILDER
            .comment("A short flash over the machine when a craft is done.")
            .define("ritualFinishBurst", true);

    public static final ModConfigSpec.BooleanValue RITUAL_SOUND = BUILDER
            .comment("A chime when a craft is done.")
            .define("ritualFinishSound", true);

    public static final ModConfigSpec.DoubleValue RITUAL_SOUND_VOLUME = BUILDER
            .comment("How loud that chime is, times its normal level. It is a quiet sound: 4 is as loud as it goes.")
            .defineInRange("ritualFinishSoundVolume", 1.0, 0.0, 4.0);

    static {
        BUILDER.pop();
    }

    // ---- wires ----
    /** When the frames of wire nodes show on their blocks. */
    public enum WireFrames implements net.neoforged.neoforge.common.TranslatableEnum {
        ALWAYS, HOLDING, NEVER;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.wire_frames." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    static {
        BUILDER.push("wires");
    }

    public static final ModConfigSpec.EnumValue<WireFrames> WIRE_FRAMES = BUILDER
            .comment(
                    "When the colored frames of Wire Nodes show on their blocks. HOLDING: while you hold a Wire",
                    "Tool or Wire Node. The eye button in the wiring chart, or its key, changes this.")
            .defineEnum("wiresNodeFrames", WireFrames.HOLDING);
    public static final ModConfigSpec.IntValue WIRES_CHART_WIDTH = BUILDER
            .comment("Width of the wiring chart's window; drag its corner to change it")
            .defineInRange("wiresChartWidth", 548, 320, 3840);
    public static final ModConfigSpec.IntValue WIRES_CHART_HEIGHT = BUILDER
            .comment("Height of the wiring chart's window; drag its corner to change it")
            .defineInRange("wiresChartHeight", 272, 200, 2160);
    public static final ModConfigSpec.BooleanValue WIRES_SIDE_NEIGHBOURS = BUILDER
            .comment("Show the blocks around as faint ghosts when picking a wire's side; the small icon in that view toggles it")
            .define("wiresSideNeighbours", false);

    static {
        BUILDER.pop();
    }

    // ---- ravenShelf ----
    static {
        BUILDER.push("ravenShelf");
    }

    public static final ModConfigSpec.BooleanValue RAVEN_SHUFFLE = BUILDER
            .comment("Bookshelf of the Raven: its books fly out and trade places every now and then.")
            .define("ravenShelfShuffle", true);

    public static final ModConfigSpec.BooleanValue RAVEN_TITLES = BUILDER
            .comment("Bookshelf of the Raven: looking at it writes one of its titles above it, out of enchanting-table runes.")
            .define("ravenShelfTitles", true);

    public static final ModConfigSpec.BooleanValue RAVEN_EYE = BUILDER
            .comment("Bookshelf of the Raven: an eye opens between the books and follows you.")
            .define("ravenShelfEye", true);

    public static final ModConfigSpec.BooleanValue RAVEN_ORBIT = BUILDER
            .comment("Bookshelf of the Raven: some of its books circle it. High Quanta makes them tremble.")
            .define("ravenShelfOrbit", true);

    public static final ModConfigSpec.BooleanValue RAVEN_RUNES = BUILDER
            .comment("Bookshelf of the Raven: runes in the slider colours stream to the table beside it.")
            .define("ravenShelfRunes", true);

    public static final ModConfigSpec.BooleanValue RAVEN_FAMILIAR = BUILDER
            .comment("Bookshelf of the Raven: a winged tome flies to a nearby table or infuser while it is in use.")
            .define("ravenShelfFamiliar", true);

    public static final ModConfigSpec.BooleanValue RAVEN_AWAKENING = BUILDER
            .comment("Bookshelf of the Raven: finishing an enchantment beside it bursts pages and lights a raven constellation above it for a while.")
            .define("ravenShelfAwakening", true);

    public static final ModConfigSpec.BooleanValue RAVEN_ENDLESS = BUILDER
            .comment("Bookshelf of the Raven: an endless library behind the books instead of a wooden back.")
            .define("ravenShelfEndless", true);

    public static final ModConfigSpec.BooleanValue RAVEN_MOODS = BUILDER
            .comment("Bookshelf of the Raven: a new temper every in-game day, which changes how its eye and books behave.")
            .define("ravenShelfMoods", true);

    public static final ModConfigSpec.BooleanValue RAVEN_SOUNDS = BUILDER
            .comment("Bookshelf of the Raven: quiet page and wing sounds.")
            .define("ravenShelfSounds", true);

    public static final ModConfigSpec.IntValue RAVEN_DISTANCE = BUILDER
            .comment("How near you must be, in blocks, for the Bookshelf of the Raven to come alive. Farther away only its books are drawn.")
            .defineInRange("ravenShelfDistance", 16, 4, 48);

    static {
        BUILDER.pop();
    }

    // ---- effects ----
    /** The point of the screen the effects HUD hangs from; AUTO finds a place itself. */
    public enum EffectsHudSpot implements net.neoforged.neoforge.common.TranslatableEnum {
        AUTO,
        TOP_LEFT, TOP, TOP_RIGHT,
        LEFT, CENTER, RIGHT,
        BOTTOM_LEFT, BOTTOM, BOTTOM_RIGHT;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.spot." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    /** What the inventory panel's side sticks to. */
    public enum EffectsPanelX implements net.neoforged.neoforge.common.TranslatableEnum {
        AUTO, SCREEN_LEFT, WINDOW_LEFT, WINDOW_RIGHT, SCREEN_RIGHT;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.anchor." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public enum EffectsPanelY implements net.neoforged.neoforge.common.TranslatableEnum {
        SCREEN_TOP, WINDOW_TOP, WINDOW_BOTTOM, SCREEN_BOTTOM;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.anchor." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    /** How the effects are drawn; {@code client/effects/EffectsLook} has the drawing for each. */
    public enum EffectsStyle implements net.neoforged.neoforge.common.TranslatableEnum {
        MEDALLION, CARDS, BARS, SOFT, VIALS, HONEYCOMB, FRAMES, TEXT;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.effects.look." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    static {
        BUILDER.push("effects");
    }

    public static final ModConfigSpec.BooleanValue EFFECTS_ENABLED = BUILDER
            .comment("Fox's display of status effects, in inventories and on the HUD: what gear keeps up in one place, what ends with a countdown.", "Off: the vanilla list and icons.")
            .define("effectsEnabled", true);

    public static final ModConfigSpec.BooleanValue EFFECTS_ANIMATE = BUILDER
            .comment("Movement in the effects display: glow, fuses, sliding. Off: the same display, standing still.")
            .define("effectsAnimate", true);

    public static final ModConfigSpec.EnumValue<EffectsStyle> EFFECTS_HUD_LOOK = BUILDER
            .comment("How the effects look on the HUD.")
            .defineEnum("effectsHudLook", EffectsStyle.MEDALLION);

    public static final ModConfigSpec.EnumValue<EffectsStyle> EFFECTS_PANEL_LOOK = BUILDER
            .comment("How the effects look beside the inventory.")
            .defineEnum("effectsPanelLook", EffectsStyle.MEDALLION);

    public static final ModConfigSpec.EnumValue<EffectsHudSpot> EFFECTS_HUD_SPOT = BUILDER
            .comment("The point of the screen the effects HUD hangs from. AUTO: top right, left of the minimap.", "Edit HUD sets this.")
            .defineEnum("effectsHudSpot", EffectsHudSpot.AUTO);

    public static final ModConfigSpec.IntValue EFFECTS_HUD_X = BUILDER
            .comment(
                    "Sideways offset of the effects HUD from its spot, in GUI pixels. Not used while the spot is",
                    "automatic.")
            .defineInRange("effectsHudX", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue EFFECTS_HUD_Y = BUILDER
            .comment(
                    "Vertical offset of the effects HUD from its spot, in GUI pixels. Not used while the spot is",
                    "automatic.")
            .defineInRange("effectsHudY", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue EFFECTS_HUD_SCALE = BUILDER
            .comment("Size of the effects HUD, in percent.")
            .defineInRange("effectsHudScale", 100, 50, 300);

    public static final ModConfigSpec.EnumValue<EffectsPanelX> EFFECTS_PANEL_ANCHOR_X = BUILDER
            .comment("What the inventory panel is attached to, sideways. Dragging the panel sets this. AUTO: right of the inventory.")
            .defineEnum("effectsPanelAnchorX", EffectsPanelX.AUTO);

    public static final ModConfigSpec.EnumValue<EffectsPanelY> EFFECTS_PANEL_ANCHOR_Y = BUILDER
            .comment("What the inventory panel is attached to, vertically. Dragging the panel sets this.")
            .defineEnum("effectsPanelAnchorY", EffectsPanelY.WINDOW_TOP);

    public static final ModConfigSpec.IntValue EFFECTS_PANEL_X = BUILDER
            .comment(
                    "Sideways offset of the inventory panel, in GUI pixels. Not used while its sideways anchor is",
                    "automatic.")
            .defineInRange("effectsPanelX", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue EFFECTS_PANEL_Y = BUILDER
            .comment("Vertical offset of the inventory panel, in GUI pixels.")
            .defineInRange("effectsPanelY", 0, -4000, 4000);

    public static final ModConfigSpec.IntValue EFFECTS_PANEL_COLUMNS = BUILDER
            .comment("Icons in a row of the inventory panel. 0: as many as fit. Dragging the panel's corner sets this.")
            .defineInRange("effectsPanelColumns", 0, 0, 16);

    public static final ModConfigSpec.IntValue EFFECTS_PANEL_EXTRA = BUILDER
            .comment("Extra pixels beyond the last whole icon column. Ignored for automatic width.")
            .defineInRange("effectsPanelExtra", 0, 0, 21);

    public static final ModConfigSpec.IntValue EFFECTS_PANEL_HEIGHT = BUILDER
            .comment("Greatest height of the inventory panel, in GUI pixels; it scrolls beyond that. 0: no limit.")
            .defineInRange("effectsPanelHeight", 0, 0, 2000);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> EFFECTS_PINNED = BUILDER
            .comment(
                    "Effects pinned to the HUD: one your gear keeps up shows its icon beside the ring, a timed",
                    "one is listed before other helpful ones. Click an effect in the inventory panel to pin or",
                    "unpin it.")
            .defineListAllowEmpty("effectsPinned", java.util.List.of(), () -> "minecraft:luck", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> EFFECTS_HIDDEN = BUILDER
            .comment(
                    "Effects left off the HUD until they are about to run out. Right-click an effect in the",
                    "inventory panel to change it. Harmful effects always show.")
            .defineListAllowEmpty("effectsHidden", java.util.List.of(), () -> "minecraft:luck", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> EFFECTS_HUD_NEVER = BUILDER
            .comment(
                    "Effects never shown on the HUD. Right-click an effect in the inventory panel to change it.",
                    "Harmful effects always show.")
            .defineListAllowEmpty("effectsHudNever", java.util.List.of(), () -> "minecraft:luck", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> EFFECTS_PANEL_HIDDEN = BUILDER
            .comment(
                    "Effects left out of the inventory panel until they are about to run out. Ctrl + right-click",
                    "an effect in the panel to change it.")
            .defineListAllowEmpty("effectsPanelHidden", java.util.List.of(), () -> "minecraft:luck", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> EFFECTS_PANEL_NEVER = BUILDER
            .comment(
                    "Effects never shown in the inventory panel. Ctrl + right-click an effect in the panel to",
                    "change it.")
            .defineListAllowEmpty("effectsPanelNever", java.util.List.of(), () -> "minecraft:luck", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue EFFECTS_HUD_INFINITE = BUILDER
            .comment("Whether effects that never run out show on the HUD. Harmful ones always do.")
            .define("effectsHudInfinite", true);

    public static final ModConfigSpec.BooleanValue EFFECTS_PANEL_INFINITE = BUILDER
            .comment("Whether effects that never run out show in the inventory panel. Harmful ones always do.")
            .define("effectsPanelInfinite", true);

    static {
        BUILDER.pop();
    }

    // ---- wires ----
    public enum WireLineStyle implements net.neoforged.neoforge.common.TranslatableEnum {
        GLOW,
        CLASSIC;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.wires.wheel.lines." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    static {
        BUILDER.push("wires");
    }

    public static final ModConfigSpec.EnumValue<WireLineStyle> WIRE_LINE_STYLE = BUILDER
            .comment(
                    "How links look in the world while the Wire Tool is in hand. GLOW: beams of light, with signs for what is",
                    "wrong. CLASSIC: plain lines with dots. The Wire Tool's menu (click right on the floor, Lines) sets this",
                    "and the switches below.")
            .defineEnum("wireLineStyle", WireLineStyle.GLOW);

    public static final ModConfigSpec.BooleanValue WIRE_LINE_CARGO = BUILDER
            .comment("The item or fluid that a link moves rides along its line.")
            .define("wireLineCargo", true);

    public static final ModConfigSpec.BooleanValue WIRE_LINE_MOTION = BUILDER
            .comment("Each kind moves in its own way: power crackles, fluids slosh, items tick along.")
            .define("wireLineMotion", false);

    public static final ModConfigSpec.BooleanValue WIRE_LINE_SNAP = BUILDER
            .comment("A new link shoots out of its first block and flashes as it reaches the other.")
            .define("wireLineSnap", true);

    public static final ModConfigSpec.BooleanValue WIRE_LINE_CHAIN = BUILDER
            .comment("Aiming at a block lights everything that feeds it and that it feeds, however far, and dims the rest.")
            .define("wireLineChain", true);

    public static final ModConfigSpec.BooleanValue WIRE_LINE_PULSE = BUILDER
            .comment("A block lights up whenever something arrives in it.")
            .define("wireLinePulse", false);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }
}
