package dev.watdafawx.foxstweaks;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Per-world settings, written to {@code <world>/serverconfig/foxstweaks-server.toml} (defaults copied from
 * {@code defaultconfigs/foxstweaks-server.toml} when the world has none). NeoForge syncs them to connected
 * clients, so a client sees the server's values and can never change them; edit the file on the server or
 * use {@code /foxstweaks portal frame ...}.
 *
 * <p>Only what the server decides lives here. The {@code overworldCopy} switch stays in {@link Config}: the
 * datapack condition reads it before any world, and so before this file, is loaded.
 */
public final class ServerConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final String DEFAULT_FRAME = "minecraft:stone_bricks";

    static {
        BUILDER.push("portal");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> OVERWORLD_COPY_FRAME = BUILDER
            .comment(
                    "Blocks (or #tags) that make a portal frame to the overworld copy. Same rules as a Nether",
                    "portal: a rectangle of these, 2-21 wide and 3-21 tall inside, corners optional. Light it",
                    "with flint and steel or a fire charge. The same portal leads back from the copy to the",
                    "main overworld. Applies at once, also to a running server; portals already built keep",
                    "working only while their frame still matches this list.",
                    "",
                    "minecraft:obsidian is ignored: it would turn every Nether portal into one of these.",
                    "Change it in game with /foxstweaks portal frame set <block>.")
            .defineListAllowEmpty("overworldCopyPortalFrame", List.of(DEFAULT_FRAME),
                    () -> DEFAULT_FRAME, o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue OVERWORLD_COPY_INSTANT = BUILDER
            .comment(
                    "Teleport through a portal to the overworld copy the moment you step in, with no wait.",
                    "Off: the usual portal delay (the Nether portal game rules) applies.")
            .define("overworldCopyInstantTeleport", true);

    public static final ModConfigSpec.BooleanValue OVERWORLD_COPY_FLAT = BUILDER
            .comment(
                    "When a portal to the overworld copy has to be built, level a small pad of surface around it",
                    "(about 9x9): the ground is raised or cut to the portal's floor with the biome's own surface",
                    "block, and anything standing on it is cleared. Terrain, caves and everything else are left",
                    "as generated. Off by default.")
            .define("overworldCopyFlatSurface", false);

    public static final ModConfigSpec.BooleanValue OVERWORLD_COPY_DYE = BUILDER
            .comment("Right-click a portal to the overworld copy with a dye to colour it. Needs the mod on the client to be seen.")
            .define("overworldCopyPortalDye", true);

    static {
        BUILDER.pop();
        BUILDER.push("performance");
    }

    public static final ModConfigSpec.BooleanValue PERF_OVERLAY_ENABLED = BUILDER
            .comment("Allow the server to send live performance snapshots (TPS, MSPT, CPU, heap, world counts) to clients holding Tab or using the mini-HUD.")
            .define("perfOverlayEnabled", true);

    public static final ModConfigSpec.BooleanValue PERF_OVERLAY_OP_ONLY = BUILDER
            .comment("Restrict server performance snapshots to operators (permission level 2+). Off by default so every player can check server TPS/MSPT.")
            .define("perfOverlayOpOnly", false);

    static {
        BUILDER.pop();
        BUILDER.push("spawnAnchors");
    }

    public static final ModConfigSpec.BooleanValue SPAWN_ANCHORS_ENABLED = BUILDER
            .comment(
                    "Let Mob & Chunk Loaders work: they keep chunks loaded, run random ticks (crops, Dreadful",
                    "Dirt), keep spawners active and stop mobs despawning. Also set up with /foxstweaks anchor.")
            .define("spawnAnchorsEnabled", true);

    public static final ModConfigSpec.IntValue SPAWN_ANCHORS_MAX_RADIUS = BUILDER
            .comment("Maximum chunk radius allowed for a virtual spawn anchor (1 = 3x3 chunks, 2 = 5x5, 4 = 9x9).")
            .defineInRange("spawnAnchorsMaxRadius", 4, 1, 8);

    public static final ModConfigSpec.BooleanValue SPAWN_ANCHORS_APOTHEOSIS_TIER = BUILDER
            .comment(
                    "Let a spawn anchor carry an Apotheosis world tier, so mobs spawning around it get the tier of the",
                    "player who placed it even when they are far away or offline. Without this, a loaded farm only",
                    "gets Apotheosis bosses, elites and tier augments while a player is somewhere in that dimension.",
                    "The tier is captured when the anchor is placed and follows the owner live while they are online;",
                    "change it with /foxstweaks anchor tier <name> <haven|frontier|ascent|summit|pinnacle|off>.",
                    "Does nothing unless Apotheosis is installed.")
            .define("spawnAnchorsApotheosisTier", true);

    public static final ModConfigSpec.IntValue SPAWN_ANCHORS_TIER_PLAYER_RANGE = BUILDER
            .comment(
                    "How close a real player has to be to a spawn to keep their own Apotheosis tier instead of the",
                    "anchor owner's. A player inside this radius always wins; nobody inside means the anchor's tier",
                    "is used. 0 = the anchor always wins.")
            .defineInRange("spawnAnchorsTierPlayerRange", 128, 0, 512);

    static {
        BUILDER.pop();
        BUILDER.push("holograms");
    }

    public static final ModConfigSpec.BooleanValue HOLOGRAMS_ENABLED = BUILDER
            .comment(
                    "Allow the Hologram Wand. Holograms are decoration only: no collision and nothing to break",
                    "(light parts can give light).",
                    "",
                    "Off: holograms can no longer be placed or edited.")
            .define("hologramsEnabled", true);

    public static final ModConfigSpec.IntValue HOLOGRAMS_MAX_PER_DIMENSION = BUILDER
            .comment(
                    "How many holograms one dimension may hold. 0 = unlimited.",
                    "Each hologram is one saved row and one model draw per frame while it is on screen, so the",
                    "cost is entirely in how many are visible at once.")
            .defineInRange("hologramsMaxPerDimension", 256, 0, 10000);

    public static final ModConfigSpec.IntValue HOLOGRAMS_MAX_RENDER_DISTANCE = BUILDER
            .comment(
                    "The furthest a single hologram may be set to render from, in blocks. The editor's range",
                    "control is capped to this, so a player cannot make a giant hologram that every client in",
                    "the area has to draw from the far side of the map.")
            .defineInRange("hologramsMaxRenderDistance", 256, 16, 1024); // = HologramSpec.MAX_RENDER_DISTANCE (literal: no game classes in config init)

    public static final ModConfigSpec.IntValue HOLOGRAMS_EDIT_RANGE = BUILDER
            .comment(
                    "How far from a hologram a player may be while its editor is open and still save, delete or",
                    "preview it, in blocks. The studio camera and Grab mode move the player away from what they",
                    "are editing, and Done has to land anyway. Without an open editor the limit is 14 blocks",
                    "(wand reach plus 8), whatever this says. The session ends on Done, Delete, closing the",
                    "editor, logging out, changing dimension or ten idle minutes.")
            .defineInRange("hologramsEditRange", 64, 14, 512);

    public static final ModConfigSpec.BooleanValue HOLOGRAM_LIGHTS_ENABLED = BUILDER
            .comment(
                    "Let hologram parts set to Normal light place real light blocks in the world. They are the",
                    "vanilla invisible light block: they light the area and stop mobs spawning in it. Turn off to",
                    "remove every light block holograms placed (parts keep their setting and come back when this",
                    "is turned on again). Fake light is client-side only and not affected by this.")
            .define("hologramLightsEnabled", true);

    public static final ModConfigSpec.IntValue HOLOGRAM_LIGHT_MAX_PER_HOLOGRAM = BUILDER
            .comment(
                    "The most light blocks one hologram may place (one per light part and repeat copy). Parts",
                    "past the limit stay unlit.")
            .defineInRange("hologramLightMaxPerHologram", 16, 1, 256);

    public static final ModConfigSpec.IntValue HOLOGRAM_STRUCTURE_MAX_DIMENSION = BUILDER
            .comment(
                    "Maximum width, height or depth (in blocks) of a structure grabbed into a hologram layer.")
            .defineInRange("hologramStructureMaxDimension", 32, 1, 64);

    public static final ModConfigSpec.IntValue HOLOGRAM_STRUCTURE_MAX_BLOCKS = BUILDER
            .comment(
                    "Maximum number of non-air blocks allowed in a single grabbed structure hologram layer.")
            .defineInRange("hologramStructureMaxBlocks", 4096, 1, 32768);

    public static final ModConfigSpec.IntValue HOLOGRAM_STRUCTURE_MAX_BYTES = BUILDER
            .comment(
                    "Maximum NBT size (in bytes) of a single grabbed structure hologram layer, including block entity data.")
            .defineInRange("hologramStructureMaxBytes", 262144, 16384, 1048576);

    public static final ModConfigSpec.IntValue HOLOGRAM_TIMELINE_MAX_TRACKS = BUILDER
            .comment(
                    "Most keyframe tracks in one hologram's timeline (one track animates one property of one",
                    "layer or group). A hologram over the limit cannot be saved.")
            .defineInRange("hologramTimelineMaxTracks", 64, 0, 256);

    public static final ModConfigSpec.IntValue HOLOGRAM_TIMELINE_MAX_KEYS = BUILDER
            .comment(
                    "Maximum number of keyframes in one hologram's timeline, over all of its tracks.")
            .defineInRange("hologramTimelineMaxKeys", 2048, 0, 8192);

    public static final ModConfigSpec.IntValue HOLOGRAM_IMAGE_MAX_LAYERS = BUILDER
            .comment(
                    "Most picture layers (pictures, GIFs, videos and skybox panoramas) in one hologram. Each",
                    "costs some frame time.")
            .defineInRange("hologramImageMaxLayers", 8, 0, 16);

    public static final ModConfigSpec.IntValue HOLOGRAM_AUDIO_MAX_PER_VALUE = BUILDER
            .comment(
                    "Most music reactions stacked on one hologram value. A hologram over the limit cannot be",
                    "saved. 0: no new music-reactive holograms can be saved.")
            .defineInRange("hologramAudioMaxPerValue", 4, 0, 8);

    public static final ModConfigSpec.IntValue HOLOGRAM_AUDIO_MAX_PER_HOLOGRAM = BUILDER
            .comment("Most music reactions in one hologram, counting every effect, layer and group.")
            .defineInRange("hologramAudioMaxPerHologram", 64, 0, 256);

    static {
        BUILDER.pop();
        BUILDER.push("media");
    }

    public static final ModConfigSpec.BooleanValue MEDIA_FFMPEG_ENABLED = BUILDER
            .comment(
                    "Let the server convert uploaded videos (also WebP and AVIF pictures) into hologram frames",
                    "with ffmpeg, a separate program that must be installed on the server.",
                    "",
                    "Off: the server refuses video uploads.")
            .define("mediaFfmpegEnabled", true);

    public static final ModConfigSpec.ConfigValue<String> MEDIA_FFMPEG_PATH = BUILDER
            .comment(
                    "Where ffmpeg lives: the executable itself, or the folder holding it.",
                    "Empty = look for ffmpeg on the server's PATH, then in the usual places",
                    "(C:\\ffmpeg\\bin, %ProgramFiles%\\ffmpeg\\bin, the WinGet / Chocolatey / Scoop shims,",
                    "/usr/bin, /usr/local/bin, /snap/bin). The binary is checked with 'ffmpeg -version' on first use.")
            .define("mediaFfmpegPath", "");

    public static final ModConfigSpec.IntValue MEDIA_CONVERT_TIMEOUT_SECONDS = BUILDER
            .comment(
                    "How long one conversion may run before ffmpeg is killed, in seconds. The whole process tree",
                    "is killed, so a stuck video cannot hold the server's single conversion slot forever.")
            .defineInRange("mediaConvertTimeoutSeconds", 60, 5, 600);

    static {
        BUILDER.pop();
    }

    static { BUILDER.push("assets"); }

    public static final ModConfigSpec.IntValue ASSET_MAX_FILE_MB = BUILDER
            .comment(
                    "Largest picture upload, and largest size any stored picture, animation or model may have, in",
                    "MB.")
            .defineInRange("assetMaxFileMb", 2, 1, 64);

    public static final ModConfigSpec.IntValue ASSET_MAX_WORLD_MB = BUILDER
            .comment("Maximum stored asset quota per world, in MB.")
            .defineInRange("assetMaxWorldMb", 200, 1, 4096);
    public static final ModConfigSpec.BooleanValue ASSET_UPLOAD_EVERYONE = BUILDER.comment("Let every player upload pictures, videos and models for holograms. Off: only operators.").define("assetUploadEveryone", false);
    public static final ModConfigSpec.BooleanValue HOLOGRAM_ALLOW_EXTERNAL_URLS = BUILDER
            .comment("Allow hologram image/video layers (via WATERMeDIA) and 3D model layers to stream directly from http(s) URLs without uploading through the server.")
            .define("hologramAllowExternalUrls", true);

    public static final ModConfigSpec.IntValue ASSET_MAX_DIMENSION = BUILDER.comment(
                    "Longest side of a stored picture, in pixels. Larger pictures are scaled down, keeping their",
                    "shape.").defineInRange("assetMaxDimension", 256, 16, 1024);

    public static final ModConfigSpec.IntValue ASSET_MAX_FPS = BUILDER.comment("Most frames per second of an animation. Faster GIF frames are slowed to this.").defineInRange("assetMaxFps", 15, 1, 30);

    public static final ModConfigSpec.IntValue ASSET_MAX_SECONDS = BUILDER.comment("Longest animation, in seconds. A longer GIF is refused; a video is cut to this length.").defineInRange("assetMaxSeconds", 10, 1, 30);

    public static final ModConfigSpec.IntValue ASSET_MAX_PER_PLAYER = BUILDER.comment("Maximum assets owned by each player.").defineInRange("assetMaxPerPlayer", 100, 1, 10000);
    static {
        BUILDER.pop();
        BUILDER.push("spawnWard");
    }

    public static final ModConfigSpec.IntValue SPAWN_WARD_MAX_RANGE = BUILDER
            .comment(
                    "How far from a Spawn Ward block each corner of its box may be, in blocks (X and Z). The ward is the",
                    "block that works as a Mega Torch, a Dread Lamp or both over a box set in its screen; its Y range is",
                    "bounded by the world height. Only exists with TorchMaster installed.")
            .defineInRange("spawnWardMaxRange", 512, 16, 2048);

    static {
        BUILDER.pop();
        BUILDER.push("rainShield");
    }

    public static final ModConfigSpec.IntValue RAIN_SHIELD_MAX_RANGE = BUILDER
            .comment(
                    "How far from a Rain Shield block each corner of its box may be, in blocks (X and Z). The shield stops",
                    "rain and snow (and, if switched on, lightning) inside a box set in its screen; its Y range is",
                    "bounded by the world height.")
            .defineInRange("rainShieldMaxRange", 512, 16, 2048);

    static {
        BUILDER.pop();
        BUILDER.push("terraform");
    }

    public static final ModConfigSpec.BooleanValue TERRAFORM_ENABLED = BUILDER
            .comment("Allow the Biome Changer Wand and Terrain Flattener Wand to modify biomes and terrain.")
            .define("terraformEnabled", true);

    public static final ModConfigSpec.IntValue BIOME_WAND_MAX_RADIUS = BUILDER
            .comment("Maximum radius (or half-span in Box mode) allowed for the Biome Changer Wand, in blocks.")
            .defineInRange("biomeWandMaxRadius", 256, 8, 512);

    public static final ModConfigSpec.IntValue WHOLE_BIOME_MAX_CHUNKS = BUILDER
            .comment("Safety cap on chunks scanned by Whole Biome mode (4096 chunks ≈ 1000x1000 blocks).")
            .defineInRange("wholeBiomeMaxChunks", 4096, 64, 16384);

    public static final ModConfigSpec.IntValue FLATTEN_WAND_MAX_RADIUS = BUILDER
            .comment("Maximum radius (or half-span in Box mode) allowed for the Terrain Flattener Wand, in blocks.")
            .defineInRange("flattenWandMaxRadius", 48, 8, 128);

    static {
        BUILDER.pop();
        BUILDER.push("dataWorkbench");
    }

    public static final ModConfigSpec.BooleanValue DATA_WORKBENCH_ENABLED = BUILDER
            .comment(
                    "Data Workbench: the 'Data Workbench' key / '/foxstweaks workbench' screen. Anyone may inspect an item",
                    "(tags, recipes, Botany Pots status); saving or deleting data files needs the permission level below.")
            .define("dataWorkbenchEnabled", true);

    public static final ModConfigSpec.ConfigValue<String> DATA_WORKBENCH_OUTPUT = BUILDER
            .comment(
                    "Where saved files go by default (the screen can pick another one per save):",
                    "  auto       - KubeJS if installed, else Open Loader, else Paxi, else this world",
                    "  kubejs     - <game dir>/kubejs/data (every world)",
                    "  openloader - <config>/openloader/packs/foxstweaks-workbench (every world)",
                    "  paxi       - <config>/paxi/datapacks/foxstweaks-workbench (every world)",
                    "  world      - <world>/datapacks/foxstweaks-workbench (this world only)")
            .define("dataWorkbenchOutput", "auto");

    public static final ModConfigSpec.IntValue DATA_WORKBENCH_PERMISSION = BUILDER
            .comment("Permission level needed to save or delete files and reload (2 = op / cheats).")
            .defineInRange("dataWorkbenchPermission", 2, 0, 4);

    static {
        BUILDER.pop();
        BUILDER.push("entityMonitor");
    }

    public static final ModConfigSpec.BooleanValue ENTITY_MONITOR_ENABLED = BUILDER
            .comment("Tick Monitor: the 'Open Tick Monitor' key / '/foxstweaks ticks' (or '/foxstweaks entities') screen that profiles server tick phases, entities, block entities and chunks, with Locate/Tp and Kill.")
            .define("entityMonitorEnabled", true);

    public static final ModConfigSpec.IntValue ENTITY_MONITOR_PERMISSION = BUILDER
            .comment("Permission level needed to open the Tick Monitor, highlight, remove entities or teleport from it (2 = op / cheats).")
            .defineInRange("entityMonitorPermission", 2, 0, 4);

    static {
        BUILDER.pop();
        BUILDER.push("infuser");
    }

    /** How far the Infuser's Eterna/Quanta/Arcana sliders may go (see {@code infuser/}). */
    public enum InfuserStatCap implements net.neoforged.neoforge.common.TranslatableEnum {
        /** 0 up to what the bookshelves around the Infuser give: dial down only, like a normal table. */
        SHELVES,
        /** 0 up to Apothic's maximum (Eterna also capped by the player's Max Eterna), like the Raven table. */
        FREE;

        @Override
        public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("foxstweaks.option.stat_cap." + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public static final ModConfigSpec.BooleanValue INFUSER_APOTHIC = BUILDER
            .comment(
                    "Apothic Enchanting's infusion recipes in Fuzs' Enchanting Infuser: an Infuse mode with",
                    "Eterna / Quanta / Arcana sliders, the real Apothic XP and lapis cost, and the Infuser listed",
                    "for infusion recipes in JEI / EMI. Replaces the 'Infuser Apoth Compat' mod.",
                    "Does nothing without both Enchanting Infuser and Apothic Enchanting.")
            .define("infuserApothic", true);

    public static final ModConfigSpec.EnumValue<InfuserStatCap> INFUSER_STAT_CAP = BUILDER
            .comment(
                    "How far the Infuser's stat sliders go. SHELVES: from 0 up to what the bookshelves around it",
                    "give (you can only dial down). FREE: anywhere from 0 to 100, like Apothic's Enchanting Table",
                    "of the Raven (Eterna still capped by the player's Max Eterna attribute / world tier).")
            .defineEnum("infuserStatCap", InfuserStatCap.SHELVES);

    public static final ModConfigSpec.IntValue INFUSER_LAPIS_COST = BUILDER
            .comment(
                    "Lapis (any #c:enchanting_fuels item) one infusion takes from the player's inventory.",
                    "Default 0 because the Infuser has no lapis slot (set to 3 to match Apothic's table).")
            .defineInRange("infuserLapisCost", 0, 0, 64);

    public static final ModConfigSpec.BooleanValue INFUSER_MORE_ENCHANTMENTS = BUILDER
            .comment(
                    "With Apothic Enchanting: also offer every enchantment the item can take at a table, not only",
                    "the ones in the Infuser's enchantment tag (modded enchantments). Treasure enchantments",
                    "still need a shelf that allows treasure around the Infuser.")
            .define("infuserMoreEnchantments", true);

    public static final ModConfigSpec.BooleanValue INFUSER_CURSES = BUILDER
            .comment("Also offer curses, when Infuser: All Table Enchantments is on.")
            .define("infuserCurses", false);

    static {
        BUILDER.pop();
        BUILDER.push("magnet");
    }

    public static final ModConfigSpec.IntValue MAGNET_MAX_RANGE = BUILDER
            .comment("Largest range, in blocks, an item magnet can be set to.")
            .defineInRange("magnetMaxRange", 32, 1, 64);

    public static final ModConfigSpec.BooleanValue MAGNET_ALLOW_INSTANT = BUILDER
            .comment("Allow the magnet's instant pickup and its no-pickup-delay switch.")
            .define("magnetAllowInstant", true);

    public static final ModConfigSpec.BooleanValue MAGNET_ALLOW_VOID = BUILDER
            .comment(
                    "Allow magnets and Magnetars to destroy things: the void filter, destroying what does not",
                    "fit, and a full Magnetar destroying extra experience.")
            .define("magnetAllowVoid", true);

    public static final ModConfigSpec.BooleanValue MAGNET_AE_NEEDS_RANGE = BUILDER
            .comment("Sending to AE2 needs a Wireless Access Point of the linked network in range, like a wireless terminal.")
            .define("magnetAeNeedsRange", true);

    public static final ModConfigSpec.BooleanValue MAGNET_WORKS_IN_INVENTORY = BUILDER
            .comment("Also work from the inventory, not only from a Curios slot. Always the case without Curios.")
            .define("magnetWorksInInventory", false);

    public static final ModConfigSpec.IntValue MAGNET_BLOCKER_MAX_RANGE = BUILDER
            .comment("Largest radius and height a Magnetar's area can be set to.")
            .defineInRange("magnetBlockerMaxRange", 64, 1, 256);

    public static final ModConfigSpec.BooleanValue MAGNET_BLOCKS_OTHERS = BUILDER
            .comment("Magnetars that block magnets (and zones that stop everyone) also stop other mods' magnets.")
            .define("magnetBlockerStopsOtherMods", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> MAGNETAR_XP_RATES = BUILDER
            .comment("Millibuckets per point of experience, as fluid=amount, for XP fluids that do not use the usual 20.",
                    "Set what the fluid's own mod uses, or changing between fluids makes or loses XP.")
            .defineListAllowEmpty("magnetarXpRates",
                    java.util.List.of("create_enchantment_industry:experience=1", "cofh_core:experience=25"),
                    () -> "mod:fluid=20", o -> o instanceof String s && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+=\\d{1,4}"));

    static { BUILDER.pop(); }

    static { BUILDER.push("tagPatterns"); }

    public static final ModConfigSpec.IntValue TAG_PATTERN_MAX = BUILDER
            .comment("The most patterns one Tag Pattern may stand for.")
            .defineInRange("tagPatternMaxRecipes", 512, 1, 8192);

    static { BUILDER.pop(); }

    static { BUILDER.push("ravenShelf"); }

    public static final ModConfigSpec.IntValue RAVEN_SHELF_MAX_ETERNA = BUILDER
            .comment("Highest Eterna a Bookshelf of the Raven can be set to. Lowering it also lowers shelves already placed.")
            .defineInRange("ravenShelfMaxEterna", 100, 0, 100);

    public static final ModConfigSpec.IntValue RAVEN_SHELF_MAX_QUANTA = BUILDER
            .comment("Highest Quanta a Bookshelf of the Raven can be set to.")
            .defineInRange("ravenShelfMaxQuanta", 100, 0, 100);

    public static final ModConfigSpec.IntValue RAVEN_SHELF_MAX_ARCANA = BUILDER
            .comment("Highest Arcana a Bookshelf of the Raven can be set to.")
            .defineInRange("ravenShelfMaxArcana", 100, 0, 100);

    public static final ModConfigSpec.BooleanValue RAVEN_SHELF_TREASURE = BUILDER
            .comment("Let a Bookshelf of the Raven allow treasure enchantments.")
            .define("ravenShelfTreasure", true);

    public static final ModConfigSpec.BooleanValue RAVEN_SHELF_STABILITY = BUILDER
            .comment("Let a Bookshelf of the Raven give stability (Quanta can no longer lower the result).")
            .define("ravenShelfStability", true);

    public static final ModConfigSpec.BooleanValue RAVEN_SHELF_CLUES = BUILDER
            .comment("Let a Bookshelf of the Raven reveal every enchantment an option will give.")
            .define("ravenShelfClues", true);

    static { BUILDER.pop(); }

    static {
        BUILDER.push("wires");
    }

    public static final ModConfigSpec.IntValue WIRES_NETWORK_UPGRADE_COST = BUILDER
            .comment("How many upgrades of a level it takes to upgrade a whole network.")
            .defineInRange("wiresNetworkUpgradeCost", 1, 1, 576);

    public static final ModConfigSpec.BooleanValue WIRES_AUTOCRAFT = BUILDER
            .comment("Let wires and the Wire Tool start AE2 autocrafting. Off: they only use what is in the ME storage.")
            .define("wiresAutocraft", true);

    public static final ModConfigSpec.IntValue WIRES_TICK_BUDGET = BUILDER
            .comment("The most milliseconds of a tick that all wires together may use. Those that found no time are the first in the next tick, so huge "
                    + "setups become slower instead of the server. 0: no limit.")
            .defineInRange("wiresTickBudget", 20, 0, 1000);

    /** What one level of a wire does. */
    public record WireTier(ModConfigSpec.IntValue ticks, Map<Kind, ModConfigSpec.LongValue> amounts) {
    }

    /** One call moves an int of power, and a wire makes at most this many of them in one operation. */
    public static final int WIRES_POWER_CALLS = 64;
    public static final long WIRES_MOST_POWER = (long) WIRES_POWER_CALLS * Integer.MAX_VALUE;

    /** The defaults are those of Logistics Networks. */
    public static final Map<Tier, WireTier> WIRE_TIERS = new EnumMap<>(Map.of(
            Tier.BASIC, wireTier("wiresBasic", 20, 16, 1000, 2000, 500, 500),
            Tier.IRON, wireTier("wiresIron", 10, 32, 10000, 10000, 1000, 1000),
            Tier.GOLD, wireTier("wiresGold", 5, 64, 100000, 50000, 5000, 5000),
            Tier.DIAMOND, wireTier("wiresDiamond", 1, 256, 1000000, 250000, 20000, 20000),
            Tier.NETHERITE, wireTier("wiresNetherite", 1, 10000, 2100000000, WIRES_MOST_POWER, 1000000, 1000000)));

    private static WireTier wireTier(String section, int ticks, int items, int fluid, long energy, int chemicals, int source) {
        BUILDER.push(section);
        var tier = new WireTier(BUILDER.comment("Ticks between two operations of a wire. Power moves every tick at every level.")
                .defineInRange("wireTicks", ticks, 1, 1200), new EnumMap<>(Map.of(
                        Kind.ITEM, wireAmount("wireItems", "items", items, Integer.MAX_VALUE),
                        Kind.FLUID, wireAmount("wireFluid", "fluid, in mB,", fluid, Integer.MAX_VALUE),
                        Kind.ENERGY, wireAmount("wireEnergy", "power, in FE,", energy, WIRES_MOST_POWER),
                        Kind.CHEMICAL, wireAmount("wireChemicals", "of a Mekanism chemical, in mB,", chemicals, Integer.MAX_VALUE),
                        Kind.SOURCE, wireAmount("wireSource", "Ars Nouveau Source", source, Integer.MAX_VALUE))));
        BUILDER.pop();
        return tier;
    }

    private static ModConfigSpec.LongValue wireAmount(String key, String what, long amount, long most) {
        return BUILDER.comment("Most " + what + " one wire moves in one operation.").defineInRange(key, amount, 1, most);
    }

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** False before a world's server config is read (main menu, datapack loading); callers fall back to the defaults. */
    public static boolean loaded() {
        return SPEC.isLoaded();
    }

    public static boolean instant() {
        return !loaded() || OVERWORLD_COPY_INSTANT.get();
    }

    public static boolean flat() {
        return loaded() && OVERWORLD_COPY_FLAT.get();
    }

    public static boolean dye() {
        return !loaded() || OVERWORLD_COPY_DYE.get();
    }

    public static boolean perfOverlayEnabled() {
        return !loaded() || PERF_OVERLAY_ENABLED.get();
    }

    public static boolean perfOverlayOpOnly() {
        return loaded() && PERF_OVERLAY_OP_ONLY.get();
    }

    public static boolean spawnAnchorsEnabled() {
        return !loaded() || SPAWN_ANCHORS_ENABLED.get();
    }

    public static int spawnWardMaxRange() {
        return loaded() ? SPAWN_WARD_MAX_RANGE.get() : 512;
    }

    public static int rainShieldMaxRange() {
        return loaded() ? RAIN_SHIELD_MAX_RANGE.get() : 512;
    }

    public static int spawnAnchorsMaxRadius() {
        return loaded() ? SPAWN_ANCHORS_MAX_RADIUS.get() : 4;
    }

    public static boolean spawnAnchorsApotheosisTier() {
        return !loaded() || SPAWN_ANCHORS_APOTHEOSIS_TIER.get();
    }

    public static int spawnAnchorsTierPlayerRange() {
        return loaded() ? SPAWN_ANCHORS_TIER_PLAYER_RANGE.get() : 128;
    }

    public static boolean hologramsEnabled() {
        return !loaded() || HOLOGRAMS_ENABLED.get();
    }

    public static int hologramsMaxPerDimension() {
        return loaded() ? HOLOGRAMS_MAX_PER_DIMENSION.get() : 256;
    }

    public static int hologramsMaxRenderDistance() {
        return loaded() ? HOLOGRAMS_MAX_RENDER_DISTANCE.get() : 256;
    }

    public static int hologramsEditRange() {
        return loaded() ? HOLOGRAMS_EDIT_RANGE.get() : 64;
    }

    public static boolean hologramLightsEnabled() {
        return !loaded() || HOLOGRAM_LIGHTS_ENABLED.get();
    }

    public static int hologramLightMaxPerHologram() {
        return loaded() ? HOLOGRAM_LIGHT_MAX_PER_HOLOGRAM.get() : 16;
    }

    public static int hologramStructureMaxDimension() {
        return loaded() ? HOLOGRAM_STRUCTURE_MAX_DIMENSION.get() : 32;
    }

    public static int hologramStructureMaxBlocks() {
        return loaded() ? HOLOGRAM_STRUCTURE_MAX_BLOCKS.get() : 4096;
    }

    public static int hologramStructureMaxBytes() {
        return loaded() ? HOLOGRAM_STRUCTURE_MAX_BYTES.get() : 262144;
    }

    public static boolean mediaFfmpegEnabled() {
        return !loaded() || MEDIA_FFMPEG_ENABLED.get();
    }

    public static String mediaFfmpegPath() {
        return loaded() ? MEDIA_FFMPEG_PATH.get() : "";
    }

    public static int mediaConvertTimeoutSeconds() {
        return loaded() ? MEDIA_CONVERT_TIMEOUT_SECONDS.get() : 60;
    }

    public static int hologramTimelineMaxTracks() {
        return loaded() ? HOLOGRAM_TIMELINE_MAX_TRACKS.get() : 64;
    }

    public static int hologramImageMaxLayers() {
        return loaded() ? HOLOGRAM_IMAGE_MAX_LAYERS.get() : 8;
    }

    public static int assetMaxFileMb() {
        return loaded() ? ASSET_MAX_FILE_MB.get() : 2;
    }

    public static int assetMaxWorldMb() {
        return loaded() ? ASSET_MAX_WORLD_MB.get() : 200;
    }

    public static boolean assetUploadEveryone() {
        return loaded() && ASSET_UPLOAD_EVERYONE.get();
    }

    public static boolean hologramAllowExternalUrls() {
        return !loaded() || HOLOGRAM_ALLOW_EXTERNAL_URLS.get();
    }

    public static int hologramTimelineMaxKeys() {
        return loaded() ? HOLOGRAM_TIMELINE_MAX_KEYS.get() : 2048;
    }

    public static int hologramAudioMaxPerValue() {
        return loaded() ? HOLOGRAM_AUDIO_MAX_PER_VALUE.get() : 4;
    }

    public static int hologramAudioMaxPerHologram() {
        return loaded() ? HOLOGRAM_AUDIO_MAX_PER_HOLOGRAM.get() : 64;
    }

    public static boolean terraformEnabled() {
        return !loaded() || TERRAFORM_ENABLED.get();
    }

    public static int biomeWandMaxRadius() {
        return loaded() ? BIOME_WAND_MAX_RADIUS.get() : 256;
    }

    public static int wholeBiomeMaxChunks() {
        return loaded() ? WHOLE_BIOME_MAX_CHUNKS.get() : 4096;
    }

    public static int flattenWandMaxRadius() {
        return loaded() ? FLATTEN_WAND_MAX_RADIUS.get() : 48;
    }

    public static boolean dataWorkbenchEnabled() {
        return !loaded() || DATA_WORKBENCH_ENABLED.get();
    }

    public static String dataWorkbenchOutput() {
        return loaded() ? DATA_WORKBENCH_OUTPUT.get() : "auto";
    }

    public static int dataWorkbenchPermission() {
        return loaded() ? DATA_WORKBENCH_PERMISSION.get() : 2;
    }

    public static boolean entityMonitorEnabled() {
        return !loaded() || ENTITY_MONITOR_ENABLED.get();
    }

    public static int entityMonitorPermission() {
        return loaded() ? ENTITY_MONITOR_PERMISSION.get() : 2;
    }

    public static int magnetMaxRange() {
        return loaded() ? MAGNET_MAX_RANGE.get() : 32;
    }

    public static boolean magnetAllowInstant() {
        return !loaded() || MAGNET_ALLOW_INSTANT.get();
    }

    public static boolean magnetAllowVoid() {
        return !loaded() || MAGNET_ALLOW_VOID.get();
    }

    public static boolean magnetAeNeedsRange() {
        return !loaded() || MAGNET_AE_NEEDS_RANGE.get();
    }

    public static boolean magnetWorksInInventory() {
        return loaded() && MAGNET_WORKS_IN_INVENTORY.get();
    }

    public static boolean magnetBlocksOthers() {
        return SPEC.isLoaded() && MAGNET_BLOCKS_OTHERS.get();
    }

    public static java.util.List<? extends String> magnetarXpRates() {
        return loaded() ? MAGNETAR_XP_RATES.get() : MAGNETAR_XP_RATES.getDefault();
    }

    public static int magnetBlockerMaxRange() {
        return loaded() ? MAGNET_BLOCKER_MAX_RANGE.get() : 64;
    }

    private ServerConfig() {
    }

    public static int tagPatternMaxRecipes() {
        return SPEC.isLoaded() ? TAG_PATTERN_MAX.get() : 512;
    }
}
