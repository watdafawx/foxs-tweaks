package dev.watdafawx.foxstweaks;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Written to {@code config/foxstweaks-common.toml} on first run. */
public final class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ---- relics ----
    static {
        BUILDER.push("relics");
    }

    public static final ModConfigSpec.BooleanValue AUTO_SOLVE_ON_PICKUP = BUILDER
            .comment(
                    "Finish a relic's constellation research (the star puzzle) for you, for every relic you pick",
                    "up or carry in your inventory, armor or offhand.",
                    "",
                    "Only the research is skipped. Relic levels and upgrade points are needed as usual. Turn off",
                    "to solve constellations yourself, with the Auto Solve Button if you like.")
            .define("autoSolveOnPickup", true);

    public static final ModConfigSpec.BooleanValue AUTO_SOLVE_BUTTON = BUILDER
            .comment(
                    "Show an auto-solve button next to the hint button on Relics' research screen. Clicking it",
                    "draws the correct constellation for you, as if you had dragged the stars yourself (no",
                    "experience cost).",
                    "",
                    "Works with or without Auto Solve On Pickup.")
            .define("autoSolveButton", true);

    public static final ModConfigSpec.BooleanValue RELIC_RIGHT_CLICK_OPEN = BUILDER
            .comment(
                    "Right-click a relic in any inventory screen (with an empty cursor) to open its Relics",
                    "research screen at once, instead of holding the research key for a second. Right-click",
                    "no longer picks the relic up while this is on - left-click still does.",
                    "",
                    "There is also a 'Open Relic Research' key under Controls (unbound by default) that opens",
                    "it for whichever relic the cursor is over. Client-side only.")
            .define("relicRightClickOpen", true);

    public static final ModConfigSpec.BooleanValue RELIC_AUTO_LEVEL = BUILDER
            .comment(
                    "Let relics upgrade the abilities you mark, by themselves. Open an ability's screen and click",
                    "the star button to mark it; you can mark several. While you carry the relic (inventory or",
                    "Curios) and have the experience and upgrade points, it is upgraded at the normal cost. A",
                    "relic with nothing marked is never touched.",
                    "",
                    "The server needs Fox's Tweaks, and you need it for the button. Only for Relics older than",
                    "0.12.14, which removed ability upgrades.")
            .define("relicAutoLevel", true);

    public static final ModConfigSpec.IntValue RELIC_AUTO_LEVEL_MIN_XP = BUILDER
            .comment(
                    "Experience points (not levels) auto-level always leaves you with. An upgrade is skipped",
                    "if paying for it would drop your total below this. 0 = spend everything. For scale: level 30",
                    "is 1395 points, level 40 is 2920.")
            .defineInRange("relicAutoLevelMinXp", 0, 0, 1_000_000);

    public static final ModConfigSpec.BooleanValue RELIC_AUTO_UNLOCK = BUILDER
            .comment(
                    "Unlock relic abilities for you, instead of clicking each ability card, once it is researched",
                    "and the relic's level is high enough. Works for every relic you carry (inventory or Curios)",
                    "and costs nothing, like the clicks.",
                    "",
                    "Works with or without Relic Auto Level.")
            .define("relicAutoUnlock", true);

    public static final ModConfigSpec.BooleanValue RELIC_AUTO_RANKUP = BUILDER
            .comment(
                    "Rank a relic up by itself once every ability you marked for auto-level is fully upgraded and",
                    "the relic can rank up. Ranking up resets ability levels and upgrade points to zero (that is",
                    "how Relics' ranks work); auto-level then starts again.")
            .define("relicAutoRankup", true);

    public static final ModConfigSpec.BooleanValue RELIC_PARTICLE_TOGGLE = BUILDER
            .comment(
                    "Add a 'Show relic effects' checkbox to a relic's Relic Options in Relics. Unticked, that",
                    "relic shows no particles, wings, halo, screen shaders or sky effects while you wear it. Its",
                    "abilities and stats stay the same.",
                    "",
                    "Hiding particles the server sends needs Fox's Tweaks on the server too.")
            .define("relicParticleToggle", true);

    public static final ModConfigSpec.BooleanValue HIDE_RELIC_WINGS = BUILDER
            .comment(
                    "Hide Relics' glowing wings and halo layer (from Ring of the Seven Deadly Sins / Immortality)",
                    "globally on all players. Client-side only; works on any server.")
            .define("hideRelicWings", false);

    public static final ModConfigSpec.BooleanValue HIDE_RELIC_POST_EFFECTS = BUILDER
            .comment(
                    "Hide Relics' full-screen post-processing shaders (Seven Deadly Sins, Glitch, Chromatic",
                    "Aberration, Lens) and the Midnight Mantle sky overlay globally. Client-side only.")
            .define("hideRelicPostEffects", false);

    public static final ModConfigSpec.BooleanValue HIDE_ALL_RELIC_PARTICLES = BUILDER
            .comment(
                    "Hide all of Relics' particles, from every player and relic. Only for you; works on any",
                    "server.")
            .define("hideAllRelicParticles", false);

    static {
        BUILDER.pop();
    }

    // ---- world ----
    static {
        BUILDER.push("world");
    }

    public static final ModConfigSpec.BooleanValue OVERWORLD_COPY = BUILDER
            .comment(
                    "Add a second overworld, reached through your own portal. It generates like a normal",
                    "overworld, even when the main overworld uses a custom world type. The portal's frame and",
                    "behavior are set per world under Portal.",
                    "",
                    "Off: the portals stop working and the dimension is not loaded. Takes effect after restarting",
                    "the world or server. Anything built there stays on disk.")
            .define("overworldCopy", true);

    public static final ModConfigSpec.EnumValue<dev.watdafawx.foxstweaks.structures.StructureOverlap.Mode> STRUCTURE_OVERLAP_FIX = BUILDER
            .comment(
                    "Keep structures from generating into each other. Of two that would clash, one is left out:",
                    "large surface structures win over small ones, small ones over underground ones. Which one",
                    "depends only on the world seed, not on where you explore first. One-block decorations are",
                    "ignored. Changes world generation, so:",
                    "ON: every world. Already generated chunks are not touched; a new structure may clip an",
                    "old one at the edge of explored terrain. AUTO: only worlds created with it (each world",
                    "remembers). OFF: never.",
                    "Stands down when Overlapless, Structurify or another overlap mod is installed.",
                    "Server side. Takes effect on the next world load.")
            .defineEnum("structureOverlapFix", dev.watdafawx.foxstweaks.structures.StructureOverlap.Mode.ON);

    public static final ModConfigSpec.BooleanValue STRUCTURE_OVERLAP_MOVING = BUILDER
            .comment(
                    "With Structure Overlap Fix on, move the structure that would lose up to 64 blocks instead of",
                    "leaving it out. Biome and height are checked at the new spot.",
                    "",
                    "Off by default: not yet checked in game for floating or buried buildings.")
            .define("structureOverlapMoving", false);

    static {
        BUILDER.pop();
    }

    // ---- apotheosis ----
    static {
        BUILDER.push("apotheosis");
    }

    public static final ModConfigSpec.BooleanValue AFFIX_TOOLTIP_PANEL = BUILDER
            .comment(
                    "Show the second tooltip panel listing an item's Apotheosis affixes, attributes and gem",
                    "sockets while the 'show affix info' key is held (Left Ctrl by default, rebindable under",
                    "Controls). The item's normal tooltip is left untouched.",
                    "",
                    "Client-side only.")
            .define("affixTooltipPanel", true);

    public static final ModConfigSpec.BooleanValue AFFIX_TOGGLE_GUI = BUILDER
            .comment(
                    "Let the Toggle Enchantments & Affixes key (not bound by default) open an item's tooltip as a",
                    "clickable list: click an affix to switch it off or on again. Works for any item. A",
                    "switched-off affix really stops working, can be put back exactly as it was, and shows on the",
                    "tooltip with a red X.",
                    "",
                    "The server and you both need Fox's Tweaks.")
            .define("affixToggleGui", true);

    public static final ModConfigSpec.BooleanValue ENCHANT_TOGGLE = BUILDER
            .comment(
                    "Let the Toggle Enchantments & Affixes keys switch single enchantments on a held or worn item",
                    "off and on again, in the same clickable list as affixes. A switched-off enchantment really",
                    "stops working, comes back at its exact level, and shows on the tooltip with a red X.",
                    "",
                    "The server and you both need Fox's Tweaks.")
            .define("enchantToggle", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> ENCHANT_TOGGLE_BLACKLIST = BUILDER
            .comment(
                    "Enchantments that cannot be switched off (enchantment ids). Curses of Binding and Vanishing",
                    "are listed by default: switching off Binding would let you take off a cursed piece for free.")
            .defineListAllowEmpty("enchantToggleBlacklist",
                    java.util.List.of("minecraft:binding_curse", "minecraft:vanishing_curse"),
                    () -> "minecraft:binding_curse", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue GUN_DAMAGE_SCALING = BUILDER
            .comment(
                    "Make guns of Apothic Ascension's rarities deal more damage, so they keep up with Ascension's",
                    "mobs. Other rarities are not changed. Works for bullets fired by players with TACZ",
                    "(including Ragnarok's) and Vic's Point Blank guns.",
                    "",
                    "The bonus grows from Legendary to Apotheotic, where it reaches Gun Damage Max Multiplier.",
                    "Server-side.")
            .define("gunDamageScaling", true);

    public static final ModConfigSpec.DoubleValue GUN_DAMAGE_MAX_MULTIPLIER = BUILDER
            .comment(
                    "How many times normal damage a gun deals at Apotheotic, Ascension's top rarity, with Gun",
                    "Damage Scaling on. Lower rarities get a share: Legendary is about 12% of the way from 1x to",
                    "this.")
            .defineInRange("gunDamageMaxMultiplier", 20.0, 1.0, 1000.0);

    public static final ModConfigSpec.BooleanValue ASCENSION_COMPAT = BUILDER
            .comment(
                    "Let other mods' Apotheosis affixes (Apothic Compats, Iron's Apothic, Fallen Gems, Ragnarok",
                    "and more) appear on Apothic Ascension's rarities. Without this they vanish above Mythic.",
                    "Their values are worked out from each affix's own top tier.",
                    "",
                    "Server-side. Takes effect when the world loads again or after /reload.")
            .define("ascensionCompat", true);

    public static final ModConfigSpec.BooleanValue ANCIENT_REFORGING_COMPAT = BUILDER
            .comment(
                    "Let other mods' Apotheosis affixes (Apothic Point Blank, Apothic Compats, Iron's Apothic and",
                    "more) appear on Ancient Reforging's Ancient rarity. Without this, reforging to Ancient can",
                    "give none of them. They get the values of Ascension's Legendary; affixes that already",
                    "support Ancient are left alone.",
                    "",
                    "Works without Apothic Ascension. Server-side. Takes effect when the world loads again or",
                    "after /reload.")
            .define("ancientReforgingCompat", true);

    public static final ModConfigSpec.BooleanValue RAGNAROK_ANCIENT_REFORGING = BUILDER
            .comment(
                    "Let Apotheosis Modern Ragnarok's gun affixes appear on Ancient Reforging's Ancient rarity,",
                    "with Ragnarok's own Ancient values. Without this, such a gun comes out with no affixes.",
                    "",
                    "Server-side. Takes effect when the world loads again or after /reload.")
            .define("ragnarokAncientReforging", true);

    static {
        BUILDER.pop();
    }

    // ---- storage ----
    static {
        BUILDER.push("storage");
    }

    public static final ModConfigSpec.BooleanValue PRINTER_NEARBY_STORAGE = BUILDER
            .comment(
                    "Let Point Blank's weapon printer use ingredients from storage near it, after your own",
                    "inventory. Chests, barrels, other item containers and Applied Energistics 2 work: an ME",
                    "Interface with nothing configured offers its whole network, a configured one only what it",
                    "stocks.",
                    "",
                    "The server needs Fox's Tweaks; you need it too for the Craft button to light up.")
            .define("printerNearbyStorage", true);

    public static final ModConfigSpec.IntValue PRINTER_STORAGE_RANGE = BUILDER
            .comment(
                    "How many blocks around the printer to look for storage. Up and down it looks at most 2",
                    "blocks.")
            .defineInRange("printerStorageRange", 6, 1, 16);

    public static final ModConfigSpec.BooleanValue TACZ_WORKBENCH_NEARBY_STORAGE = BUILDER
            .comment(
                    "Let TACZ's gunsmith table (every gun pack's workbench) use ingredients from storage near it,",
                    "after your own inventory. Chests, barrels, other item containers and Applied Energistics 2",
                    "work: an ME Interface with nothing configured offers its whole network, a configured one",
                    "only what it stocks.",
                    "",
                    "The server needs Fox's Tweaks; you need it too for the table's counts to include nearby",
                    "items.")
            .define("taczWorkbenchNearbyStorage", true);

    public static final ModConfigSpec.IntValue TACZ_WORKBENCH_STORAGE_RANGE = BUILDER
            .comment(
                    "How many blocks around the gunsmith table to look for storage. Up and down it looks at most",
                    "2 blocks.")
            .defineInRange("taczWorkbenchStorageRange", 6, 1, 16);

    public static final ModConfigSpec.BooleanValue AMMO_BOX_RESET = BUILDER
            .comment(
                    "Let a held TACZ ammo box's stocked ammo type be cleared with sneak + right-click in the",
                    "air, so a different type can be set afterwards. TACZ locks a box to whichever ammo it was",
                    "first right-clicked on and gives no way to change it otherwise (creative boxes included).",
                    "",
                    "Server-side: the server needs this mod, clients do not.")
            .define("ammoBoxReset", true);

    static {
        BUILDER.pop();
    }

    // ---- performance ----
    static {
        BUILDER.push("performance");
    }

    public static final ModConfigSpec.BooleanValue JEI_MEMORY_FIX = BUILDER
            .comment(
                    "Makes JEI use less memory without removing anything from it: recipe views that copy the same",
                    "item stacks over and over (MineColonies) share them, and JEI's stack cache is emptied when idle.",
                    "",
                    "Client-side. Takes effect when JEI next loads (rejoin the world).")
            .define("jeiMemoryFix", true);

    public static final ModConfigSpec.BooleanValue VOXEL_SHAPE_DEDUP = BUILDER
            .comment(
                    "Save memory by keeping identical block shapes only once (about 190 MB on a large modpack).",
                    "",
                    "Takes effect after a restart.")
            .define("voxelShapeDedup", true);

    public static final ModConfigSpec.BooleanValue BAKED_QUAD_VERTEX_DEDUP = BUILDER
            .comment(
                    "Save memory by keeping identical block and item model data only once (about 125 to 155 MB on",
                    "a large modpack).",
                    "",
                    "Takes effect after a resource reload (F3+T).")
            .define("bakedQuadVertexDedup", true);

    public static final ModConfigSpec.BooleanValue OWO_DERIVED_COMPONENT_UNWRAP = BUILDER
            .comment(
                    "Save memory with owo-lib installed, by skipping its extra per-stack data for items that do",
                    "not use it (about 130 MB on a large modpack). Items that use it work as before.")
            .define("owoDerivedComponentUnwrap", true);

    public static final ModConfigSpec.BooleanValue STATIC_SPRITE_MIP_RELEASE = BUILDER
            .comment(
                    "Save memory by dropping the main-memory copies of the smaller versions of still textures",
                    "once the graphics card has them (about 125 MB on a large modpack).",
                    "",
                    "Takes effect after a resource reload (F3+T).")
            .define("staticSpriteMipRelease", true);

    public static final ModConfigSpec.BooleanValue PERF_TAB_OVERLAY = BUILDER
            .comment(
                    "Show performance cards for the server and for your own game while you hold Tab: TPS, tick",
                    "times, CPU, memory, loaded chunks and entities, FPS, frame times and ping. Hold Shift too",
                    "for more detail. Nothing is sent while Tab is up.",
                    "",
                    "The server card needs Fox's Tweaks on the server.")
            .define("perfTabOverlay", true);

    public static final ModConfigSpec.BooleanValue PERF_MINI_HUD = BUILDER
            .comment(
                    "Start with the compact pinned performance mini-HUD visible at top-left (can also be",
                    "toggled live at any time with the 'Toggle Performance Mini-HUD' key under Controls).",
                    "",
                    "Client-side only.")
            .define("perfMiniHud", false);

    public static final ModConfigSpec.ConfigValue<String> PERF_OVERLAY_PLACEMENT = BUILDER
            .comment(
                    "Where the Tab performance cards go. bottomCenter (default): a compact bar above the hotbar.",
                    "topLeft, topCenter, topRight, bottomLeft, bottomRight: that corner or edge. flank: left and",
                    "right of the player list, or centered below it when they do not fit.",
                    "",
                    "Can also be changed with the Move Performance Overlay key.")
            // Arrays.asList, not List.of: ModConfigSpec tests a missing key with null, and List.of's
            // immutable contains(null) throws instead of returning false.
            .defineInList("perfOverlayPlacement", "bottomCenter",
                    java.util.Arrays.asList("bottomCenter", "flank", "topLeft", "topCenter", "topRight",
                            "bottomLeft", "bottomRight"));

    public static final ModConfigSpec.IntValue PERF_OVERLAY_GUI_SCALE = BUILDER
            .comment("GUI scale of the performance cards and mini-HUD. 0: the same as the game's. 1 to 4: fixed.")
            .defineInRange("perfOverlayGuiScale", 0, 0, 4);

    public static final ModConfigSpec.IntValue PERF_OVERLAY_OFFSET_X = BUILDER
            .comment(
                    "Move the performance cards sideways from their place, in GUI pixels; positive is right. Not",
                    "used with flank placement.")
            .defineInRange("perfOverlayOffsetX", 0, -2000, 2000);

    public static final ModConfigSpec.IntValue PERF_OVERLAY_OFFSET_Y = BUILDER
            .comment(
                    "Move the performance cards up or down from their place, in GUI pixels; positive is down. Not",
                    "used with flank placement.")
            .defineInRange("perfOverlayOffsetY", 0, -2000, 2000);

    public static final ModConfigSpec.BooleanValue PERF_OVERLAY_SERVER_CARD = BUILDER
            .comment(
                    "Draw the Server performance card. Off leaves only the Client card, which is what a",
                    "client without Fox's Tweaks on the server sees anyway.")
            .define("perfOverlayServerCard", true);

    public static final ModConfigSpec.BooleanValue PERF_OVERLAY_CLIENT_CARD = BUILDER
            .comment("Draw the Client performance card.")
            .define("perfOverlayClientCard", true);

    public static final ModConfigSpec.BooleanValue FPS_HIGHLIGHTER_SPARK_HOOK = BUILDER
            .comment(
                    "Automatically run the in-world FPS hotspot highlighter whenever you run /sparkc profiler.",
                    "Highlights the heaviest BlockEntities and Entities with through-wall heat boxes and",
                    "µs/frame labels. You can also run /foxstweaks fps [seconds|stop|clear] standalone.",
                    "",
                    "Client-side only. Zero overhead when not scanning.")
            .define("fpsHighlighterSparkHook", true);

    public static final ModConfigSpec.BooleanValue DISABLE_FLORA_LUCK_PARTICLES = BUILDER
            .comment(
                    "Stop Kaleidoscope Flora from spawning orbiting yellow dust particles around any player",
                    "or mob that has the vanilla Luck effect (from relics, potions, gear, etc.).",
                    "",
                    "Server-side. Does nothing without Kaleidoscope Flora.")
            .define("disableFloraLuckParticles", true);

    public static final ModConfigSpec.BooleanValue ICON_PICKER_CACHE = BUILDER
            .comment(
                    "Make EZActions' icon picker open fast. EZActions rebuilds its item list and every item",
                    "name slowly in the background after each launch; on a big pack that is tens of seconds",
                    "of 'Indexing icons' / 'Preparing names'. This builds the list at once and remembers the",
                    "names on disk (cache/foxstweaks_icon_names.json, re-resolved per mod when that mod",
                    "changes version; language and resource packs are ignored, so delete the file after",
                    "switching language).",
                    "",
                    "Client-side only. Does nothing without EZActions.")
            .define("iconPickerCache", true);

    public static final ModConfigSpec.BooleanValue EMI_SHARE_TAG_LISTS = BUILDER
            .comment(
                    "EMI Slim: every EMI tag ingredient of the same tag shares one item list instead of its",
                    "own copy. When EMI or a plugin changes a stack in it (remainders, amounts), that one",
                    "ingredient gets its own list first, so the change still reaches only that recipe. Saves",
                    "hundreds of MB on big packs. Turns itself off if its EMI mixins don't all apply.",
                    "",
                    "Client-side only. Does nothing without EMI. Applies on the next EMI reload.")
            .define("emiShareTagLists", true);

    public static final ModConfigSpec.BooleanValue EMI_INTERN_PATCHES = BUILDER
            .comment(
                    "EMI Slim: identical item component data on EMI's item stacks is kept once and shared.",
                    "The stacks themselves are never shared.",
                    "",
                    "Client-side only. Does nothing without EMI. Applies on the next EMI reload.")
            .define("emiInternPatches", true);

    public static final ModConfigSpec.BooleanValue BACKPACK_RENDER_INFO_CACHE = BUILDER
            .comment(
                    "Stop Sophisticated Backpacks re-reading a backpack's render data every frame. Drawing a",
                    "backpack (hotbar, inventory, worn on your back) re-parsed its whole render tag, upgrade",
                    "items included, each time it was drawn. This keeps the parsed result until the backpack's",
                    "render data changes.",
                    "",
                    "Client-side only. Does nothing without Sophisticated Backpacks.")
            .define("backpackRenderInfoCache", true);

    public static final ModConfigSpec.BooleanValue HATS_FIELD_LOOKUP_CACHE = BUILDER
            .comment(
                    "Stop Hats' Fresh Animations support from wasting frame time: it failed the same lookup",
                    "thousands of times a frame, even without Fresh Animations. Each lookup is now remembered.",
                    "",
                    "Only for you. Does nothing without Hats.")
            .define("hatsFieldLookupCache", true);

    public static final ModConfigSpec.BooleanValue GRILLING_SKEWER_CACHE = BUILDER
            .comment(
                    "Stop Kaleidoscope Grilling rebuilding its skewer recipe list for every item drawn. It",
                    "checked each item's model against a freshly copied recipe list, so rooms full of drawers,",
                    "item frames or shelves lost a large share of FPS. The list is kept until datapacks reload",
                    "or the server sends new skewer recipes.",
                    "",
                    "Does nothing without Kaleidoscope Grilling.")
            .define("grillingSkewerCache", true);

    public static final ModConfigSpec.BooleanValue TACZ_FAST_MODEL_RENDER = BUILDER
            .comment(
                    "Draw TACZ gun, attachment and ammo models faster. Each model cube is copied once when it",
                    "loads, without its zero-area sides (empty faces and the flat sides of paper-thin cubes),",
                    "and then drawn with no per-frame allocation. Looks identical. Read when models load, so",
                    "a change takes a resource reload (F3+T).",
                    "",
                    "Client-side only. Does nothing without TACZ.")
            .define("taczFastModelRender", true);

    public static final ModConfigSpec.BooleanValue SCROLL_SHELF_CACHE = BUILDER
            .comment(
                    "Stop server stalls when pipes or Logistics Networks move items into an Iron's Spellbooks",
                    "Scroll Shelf, by remembering the shelf's scroll list until it changes.",
                    "",
                    "Server-side. Does nothing without Scroll Shelf.")
            .define("scrollShelfCache", true);

    public static final ModConfigSpec.BooleanValue FAUNA_ROOST_CACHE = BUILDER
            .comment(
                    "Make Fauna Engine's spawning cheaper (about 5% of server time in one test) by remembering",
                    "where roosts are for 2 seconds. A roost you just placed may take that long to count.",
                    "",
                    "Server-side. Does nothing without Fauna Engine.")
            .define("faunaRoostCache", true);

    public static final ModConfigSpec.BooleanValue MEKMM_WIND_CHECK = BUILDER
            .comment(
                    "Mekanism-MoreMachine 1.4.2 and older: the Large Wind Generator looks for another generator",
                    "nearby by reading every block of 5x5 chunks (about 2 million block lookups) every few seconds,",
                    "about 5% of server time in a spark profile. This reads the loaded chunks' block entities",
                    "instead, which gives the same answer.",
                    "",
                    "Switches itself off for MoreMachine 1.4.3 and newer, which already do this.",
                    "Server-side. Does nothing without Mekanism-MoreMachine.")
            .define("mekmmWindCheck", true);

    public static final ModConfigSpec.BooleanValue TRANSMOG_INVENTORY_FAST_PATH = BUILDER
            .comment(
                    "Stop Transmog copying your whole inventory every time something looks at it while the",
                    "game is drawing. Transmog swaps in each item's transmogged look by building a full copy",
                    "of the inventory per call; trinket layers, HUDs and ritual renderers call it many times a",
                    "frame (~10% of frame time in a spark profile). When nothing in the inventory is",
                    "transmogged the copy would be identical, so the real inventory is returned instead.",
                    "",
                    "Client-side only. Does nothing without Transmog.")
            .define("transmogInventoryFastPath", true);

    public static final ModConfigSpec.BooleanValue ARCHITECTURY_FAST_EVENTS = BUILDER
            .comment(
                    "Make Architectury pass events to other mods directly, without looking each one up again",
                    "every time. Saves a few percent of frame and tick time with many Architectury mods.",
                    "",
                    "Both sides. Does nothing without Architectury.")
            .define("architecturyFastEvents", true);

    public static final ModConfigSpec.BooleanValue CURIOS_CACHE_HANDLER_FIX = BUILDER
            .comment(
                    "Make Curios Performance Fix's cache work: it was thrown away on most lookups, and is now",
                    "kept for up to a second.",
                    "",
                    "Only for you. Does nothing without Curios Performance Fix.")
            .define("curiosCacheHandlerFix", true);

    public static final ModConfigSpec.BooleanValue GPUSHIFT_CLASSIFIER_CACHE = BUILDER
            .comment(
                    "Make GPUShift remember what kind each particle is, instead of working it out for every",
                    "particle.",
                    "",
                    "Only for you. Does nothing without GPUShift.")
            .define("gpushiftClassifierCache", true);

    public static final ModConfigSpec.BooleanValue AE2_EMI_QUICK_FILL = BUILDER
            .comment(
                    "Let EMI's craft binds (shift-click a stack in the index, favorites or craftables) fill",
                    "any AE2 terminal - crafting terminal, pattern encoder, wireless ones - using AE2's own",
                    "check, which counts the whole ME network and encodes patterns for items you don't have.",
                    "Replaces the 'AE2: EMI Quick Fill' mod without its freeze: EMI's craftables list keeps",
                    "EMI's cheap check instead of running AE2's full transfer for every recipe in the pack.",
                    "",
                    "Client-side only. Does nothing without AE2 and EMI.")
            .define("ae2EmiQuickFill", true);

    public static final ModConfigSpec.BooleanValue DRAWER_DISPLAY_CULLING = BUILDER
            .comment(
                    "Stop drawing the items and counts on Functional Storage drawers that are off screen or face",
                    "away from you. The drawers themselves, lighting and use are not changed.",
                    "",
                    "Only for you. Does nothing without Functional Storage.")
            .define("drawerDisplayCulling", true);

    static {
        BUILDER.pop();
    }

    // ---- integrations ----
    static {
        BUILDER.push("integrations");
    }

    public static final ModConfigSpec.BooleanValue RITUAL_AUTOCRAFTING = BUILDER
            .comment(
                    "Let an AE2 pattern provider that touches a ritual altar craft on it: the whole processing",
                    "pattern in any order, the result comes back into the provider. No buffer chest, no filters.",
                    "",
                    "Server-side. Does nothing without AE2, or with Magic/Ritual Automation installed.")
            .define("ritualAutocrafting", true);

    public static final ModConfigSpec.BooleanValue FAUNA_SPAWN_CHECKS = BUILDER
            .comment(
                    "Let spawn blockers stop Fauna Engine creatures (Book of Dragons' dragons). Fauna Engine",
                    "has its own spawner that never asks, so TorchMaster's mega torch and dread lamp do nothing",
                    "to it. With this on it asks before each spawn, and the mega torch also lists Fauna's",
                    "creatures (it only lists hostile mobs by itself). Exempt one with a \"-modid:entity\" entry",
                    "in TorchMaster's megaTorchEntityBlockListOverrides.",
                    "",
                    "Server-side. Does nothing without Fauna Engine.")
            .define("faunaSpawnChecks", true);

    public static final ModConfigSpec.BooleanValue GUIDEME_TOOLTIP_FIX = BUILDER
            .comment(
                    "Stop GuideME's 'Hold [G] to open guide' tooltip line from flickering, or showing another",
                    "item's guide, when some other mod builds a tooltip for a different item every tick.",
                    "",
                    "Client-side only. Does nothing without GuideME.")
            .define("guidemeTooltipFix", true);

    public static final ModConfigSpec.BooleanValue DH_AUTO_REFRESH = BUILDER
            .comment(
                    "Have Distant Horizons rebuild chunks whose blocks change (quarries, machines, other",
                    "players). On a server without Distant Horizons it otherwise keeps showing the old terrain",
                    "until the chunk is loaded again. Only chunks your client has loaded can be seen.",
                    "",
                    "Client-side only, sends nothing. Does nothing without Distant Horizons or in singleplayer.")
            .define("distantHorizonsRefresh", true);

    public static final ModConfigSpec.BooleanValue DH_NO_STREAKS = BUILDER
            .comment(
                    "Stop Distant Horizons drawing streaks from floating islands, overhangs and hollowed out",
                    "terrain down to the ground at lower Vertical Quality settings. It drops thin layers there",
                    "instead of filling the air between them.",
                    "Also stops DH's cave culling turning quarries and other large unlit spaces into walls:",
                    "it only fills spaces up to 16 blocks tall.",
                    "",
                    "Client-side only. Does nothing without Distant Horizons. Areas already drawn update after",
                    "rejoining the world.")
            .define("distantHorizonsNoStreaks", true);

    public static final ModConfigSpec.BooleanValue CURIOS_TOOLTIP_WORKAROUND = BUILDER
            .comment(
                    "Recover the hovered item ourselves when a screen's own tooltip rendering forgets to",
                    "attach it. Curios' inventory screen does this for every populated curio slot",
                    "(TheIllusiveC4/Curios#536), which otherwise blanks out the affix panel there.",
                    "",
                    "Only restores our own panel - Apotheosis' own tooltip content is Apotheosis' code",
                    "reading the same broken event, and this can't reach it. Turn off once Curios ships",
                    "its own fix (TheIllusiveC4/Curios#625).")
            .define("curiosTooltipWorkaround", true);

    public static final ModConfigSpec.BooleanValue TACZ_ATTACHMENT_TOOLTIP_NUMBERS = BUILDER
            .comment(
                    "Show how much a TACZ attachment changes each stat in its tooltip, not just which stats it",
                    "changes: '+ ADS Time (+0.1s)', '- Vertical Recoil (-10%)'. Units match TACZ's refit screen.",
                    "",
                    "Client-side only. Does nothing without TACZ.")
            .define("taczAttachmentTooltipNumbers", true);

    public static final ModConfigSpec.BooleanValue ALLOW_EMOTE_WHILE_MOVING = BUILDER
            .comment(
                    "Let Emotecraft emotes keep playing while you walk, sprint, or jump instead of",
                    "auto-cancelling on movement.",
                    "",
                    "Client-side only. Does nothing without Emotecraft.")
            .define("allowEmoteWhileMoving", true);

    public static final ModConfigSpec.BooleanValue SHRINK_HOTKEY = BUILDER
            .comment(
                    "Let the Toggle Shrink key (not bound by default) use a Shrinking Device from your hands, its",
                    "Curios slot or your inventory. It shrinks or restores the mob or player you look at (within",
                    "reach), or yourself when you look at none, at the device's normal cost. Shift + the key",
                    "opens the device's menu.",
                    "",
                    "The server needs Fox's Tweaks too. Does nothing without Shrink.")
            .define("shrinkHotkey", true);

    public static final ModConfigSpec.BooleanValue TEMPORAL_POUCH_CURIO = BUILDER
            .comment(
                    "Gadgets Against Grind's Temporal Pouch gets its own Curios slot, keeps filling with time",
                    "while it sits there, and a hotkey (Options -> Controls, unbound by default) uses it on the",
                    "block you're looking at as if it were in your hand. The slot itself comes from data and",
                    "shows whenever GAG and Curios are both installed; this toggle turns off the filling and",
                    "the hotkey.",
                    "",
                    "Server + client. Does nothing without GAG and Curios.")
            .define("temporalPouchCurio", true);

    public static final ModConfigSpec.BooleanValue BOTANY_POTS_SOURCE = BUILDER
            .comment(
                    "Feed Ars Nouveau's Agronomic Sourcelink from crops grown in Botany Pots (any pot built on",
                    "Botany Pots - tiered, power, dimensional pots and Botany Gardens included). Each harvest",
                    "counts as one growth of that plant in the world: 20 source, 45 for Ars' magic plants,",
                    "50 for saplings, 100 for magic saplings. A sourcelink within 15 blocks of the pot collects it.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and Botany Pots.")
            .define("botanyPotsSource", true);

    public static final ModConfigSpec.BooleanValue APOTSPAWNER_SOURCE = BUILDER
            .comment(
                    "Feed Ars Nouveau's Vitalic Sourcelink from kills simulated by ApotSpawner Nexus' virtual",
                    "spawners, the same 200 source a real death nearby gives. A sourcelink within 15 blocks of",
                    "the spawner collects it; Ars' vitalic death blacklist still applies.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and ApotSpawner.")
            .define("apotspawnerSource", true);

    public static final ModConfigSpec.BooleanValue APOTSPAWNER_OWN_XP_FLUID = BUILDER
            .comment(
                    "Make ApotSpawner's spawners always export their own liquid experience (20 mB per XP,",
                    "tagged c:experience), even with Create Enchantment Industry installed. Otherwise they",
                    "switch to CEI's experience (1 mB per XP), which Just Dire Things' Experience Holder and",
                    "other c:experience tanks refuse. Turn off if CEI machines should pull XP straight from",
                    "spawners.",
                    "",
                    "Server-side. Does nothing without ApotSpawner.")
            .define("apotspawnerOwnXpFluid", true);

    public static final ModConfigSpec.BooleanValue APOTSPAWNER_DROP_MISSING_ITEMS = BUILDER
            .comment(
                    "Remove items from removed mods out of ApotSpawner spawners' stored loot and drop statistics.",
                    "ApotSpawner keeps them forever and re-parses them on every read, logging \"Tried to load",
                    "invalid item\" thousands of times an hour. Each spawner is cleaned once, the first time it is",
                    "read. The items are already lost either way; this is what vanilla does for a chest.",
                    "",
                    "Server-side. Does nothing without ApotSpawner.")
            .define("apotspawnerDropMissingItems", true);

    public static final ModConfigSpec.IntValue TAVERNS_LOCATE_WAIT_MS = BUILDER
            .comment(
                    "Taverns & Adventurers looks up rumors and dungeon maps with a structure search on the server",
                    "thread. On a large pack that search can hang for a minute and the watchdog kills the server.",
                    "The search now runs on a helper thread and the tick waits this many milliseconds for it; a",
                    "search that is not done by then counts as \"nothing found\". 0 = off (the mod's own behaviour).",
                    "",
                    "Server-side. Does nothing without Taverns & Adventurers.")
            .defineInRange("tavernsLocateWaitMs", 4000, 0, 60000);

    public static final ModConfigSpec.BooleanValue HOSTILE_NETWORKS_SOURCE = BUILDER
            .comment(
                    "Feed Ars Nouveau's Vitalic Sourcelink from Hostile Neural Networks' simulation chamber:",
                    "each finished mob simulation counts as one death (200 source). Block data models are not",
                    "mobs and give nothing. A sourcelink within 15 blocks of the chamber collects it.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and Hostile Neural Networks.")
            .define("hostileNetworksSource", true);

    public static final ModConfigSpec.BooleanValue EXTRA_HNN_SOURCE = BUILDER
            .comment(
                    "Feed Ars Nouveau's Vitalic Sourcelink from ExtraHNN's Ultimate Simulation Chamber and",
                    "Simulation Modeling machine. Each finished simulation counts as one death (200 source) per",
                    "mob in the data model; the chamber's drop multiplier adds none. A sourcelink within 15",
                    "blocks collects it.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and ExtraHNN.")
            .define("extraHnnSource", true);

    public static final ModConfigSpec.BooleanValue HNI_SOURCE = BUILDER
            .comment(
                    "Feed Ars Nouveau's Vitalic Sourcelink from Hostile Neural Industrialization's simulation",
                    "chambers, single-block and multiblock. Each finished recipe counts as one death (200",
                    "source). A sourcelink within 15 blocks collects it.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and Hostile Neural Industrialization.")
            .define("hostileNeuralIndustrializationSource", true);

    // Performance patches. Each one targets another mod by class name, so a pack without that mod
    // simply never applies it; the toggle switches it off in a pack that has the mod.

    public static final ModConfigSpec.BooleanValue CHICKENS_RADIATION_KEEP_LOOT = BUILDER
            .comment(
                    "Stop Modern Chickens' Mekanism radiation check from filling structure chests. It reads every",
                    "container in loaded chunks once a second, and reading a chest that still has its loot table",
                    "rolls the loot into it, so new village and dungeon chests were filled before Lootr could turn",
                    "them into per-player loot chests. Containers with an unrolled loot table are skipped (they",
                    "are empty, so they can't hold anything radioactive).",
                    "",
                    "Server-side. Does nothing without Modern Chickens' Mekanism integration.")
            .define("chickensRadiationKeepLoot", true);

    public static final ModConfigSpec.BooleanValue SB_EMI_FILL = BUILDER
            .comment(
                    "Make EMI's \"+\" work in a crafting table for Sophisticated Backpacks recipes (tier upgrades,",
                    "dyeing). Sophisticated Core shows them in EMI split into pieces, so EMI said \"Current",
                    "workstation does not support recipe\". The fill uses a full copy of the recipe instead.",
                    "Switches itself off per recipe once Sophisticated Core shows full recipes.",
                    "",
                    "Client-side only. Does nothing without EMI and Sophisticated Backpacks.")
            .define("sbEmiFill", true);

    public static final ModConfigSpec.BooleanValue IRIS_SETTINGS_SEARCH = BUILDER
            .comment(
                    "Search box under Iris' shader pack settings. Type part of a setting's name, id or",
                    "description (e.g. \"colored light\") to list every matching setting from all menus.",
                    "",
                    "Client-side only. Does nothing without Iris.")
            .define("irisSettingsSearch", true);

    public static final ModConfigSpec.BooleanValue SEARCH_ASSIST = BUILDER
            .comment(
                    "Autocomplete and \"did you mean\" for search boxes in every screen. Typing in a search box shows",
                    "the rest of an item, mob, effect or mod name in grey (Tab accepts it), and a misspelled word",
                    "(\"ingto\", \"diamnod\") shows \"Did you mean: ingot\" under the box (Tab accepts it).",
                    "A box counts as a search box when its label or hint says search/filter/find, or its class name",
                    "does (EMI, JEI, AE2, Refined Storage, creative inventory and more).",
                    "",
                    "Client-side only.")
            .define("searchAssist", true);

    public static final ModConfigSpec.BooleanValue SEARCH_ASSIST_AUTOCORRECT = BUILDER
            .comment(
                    "Search for the corrected word when you misspell one. The box keeps what you typed, and the",
                    "'Did you mean' line shows what was searched. Some boxes can only show the suggestion.",
                    "",
                    "Needs Search Box Assist.")
            .define("searchAssistAutocorrect", true);

    public static final ModConfigSpec.BooleanValue SEARCH_ASSIST_CONTEXT = BUILDER
            .comment(
                    "In an AE2 terminal, suggest what your network holds first (items in stock, then items it can",
                    "craft).",
                    "",
                    "Needs Search Box Assist and AE2.")
            .define("searchAssistContext", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SEARCH_ASSIST_EXTRA_BOXES = BUILDER
            .comment(
                    "Text boxes to treat as search boxes although nothing in them says so. Each entry is part of",
                    "the class name of the box or of its screen (capitals do not matter). AE2's terminals are",
                    "listed by default.")
            .defineListAllowEmpty("searchAssistExtraBoxes", java.util.List.of("MEStorageScreen"),
                    () -> "SomeSearchField", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SEARCH_ASSIST_SKIP_BOXES = BUILDER
            .comment(
                    "Search boxes to leave alone, written like the Extra Boxes entries. Use it where the",
                    "suggestions get in the way. The shader pack screen is listed by default.")
            .defineListAllowEmpty("searchAssistSkipBoxes", java.util.List.of("ShaderPackScreen"),
                    () -> "SomeSearchField", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue IPN_SIDEBAR_BUTTONS = BUILDER
            .comment(
                    "Inventory Profiles Next editor + settings buttons in FTB Library's sidebar (top-left, next to",
                    "the FTB icons; move or hide them in FTB's sidebar edit mode). Click = open. On the editor button:",
                    "Shift+click = toggle IPN ignore for this screen, Ctrl+click = for this container,",
                    "Alt+click = player-side only; a corner dot shows the state. IPN's own two buttons are hidden",
                    "while these are shown.",
                    "",
                    "Client-side only. Needs both Inventory Profiles Next and FTB Library.")
            .define("ipnSidebarButtons", true);

    public static final ModConfigSpec.BooleanValue TAG_BUS_EDITOR = BUILDER
            .comment(
                    "Better filtering on ExtendedAE's Tag Storage Bus and Tag Export Bus: filter slots you can",
                    "drop items into (scroll to pick a tag), and an Editor button that opens a large filter",
                    "editor with tag completion, mistake highlighting, a preview of matches and undo.",
                    "",
                    "Only for you. Needs ExtendedAE.")
            .define("tagBusEditor", true);

    public static final ModConfigSpec.BooleanValue SUPER_MACHINE_CARDS = BUILDER
            .comment(
                    "Let ExtendedAE Plus' Super Crystal Assembler and Super Circuit Cutter take every upgrade",
                    "card the normal ExtendedAE machines take, such as InsaneAE's acceleration cards, except the",
                    "cards you list to skip.",
                    "",
                    "Needs ExtendedAE Plus. Takes effect after a restart.")
            .define("superMachineCards", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SUPER_MACHINE_CARDS_SKIP = BUILDER
            .comment(
                    "Cards not copied to the super machines (item ids). AE2 Overclocked's parallel and overclock",
                    "cards are listed by default, because they do nothing there.",
                    "",
                    "Takes effect after a restart.")
            .defineListAllowEmpty("superMachineCardsSkip", java.util.List.of(
                            "ae2_overclocked:parallel_card", "ae2_overclocked:parallel_card_8x",
                            "ae2_overclocked:parallel_card_64x", "ae2_overclocked:parallel_card_1024x",
                            "ae2_overclocked:parallel_card_max", "ae2_overclocked:overclock_card"),
                    () -> "somemod:some_card", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue UNIVERSAL_ACCEL_CARDS = BUILDER
            .comment(
                    "Let AE2 machines from any addon that take AE2's Acceleration Card also take InsaneAE's",
                    "acceleration cards, which speed them up. Machine blocks also take AE2 Overclocked's capacity",
                    "and super energy cards. Not for storage cells, generators or machines that do not get faster",
                    "this way.",
                    "",
                    "Server-side. Needs AE2. Takes effect after a restart.")
            .define("universalAccelerationCards", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> ACCEL_CARDS_SKIP = BUILDER
            .comment(
                    "Machines that get no extra acceleration cards (item ids). The Matter Cannon (not a machine)",
                    "and the Vibration Chamber (a generator that would burn fuel faster) are listed by default.",
                    "",
                    "Takes effect after a restart.")
            .defineListAllowEmpty("universalAccelerationCardsSkip",
                    java.util.List.of("ae2:matter_cannon", "ae2:vibration_chamber"),
                    () -> "somemod:some_machine", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue QUANTUM_CRAFTER_CRAFTING_CARD = BUILDER
            .comment(
                    "AdvancedAE's Quantum Crafter takes AE2's Crafting Card, in a sixth upgrade slot: it then has your network",
                    "craft whatever its patterns are short of, and shows what each pattern is waiting for. Without the card it",
                    "works as before. Stands aside when AdvancedAE Addon, which does the same, is installed. Server-side for the",
                    "crafting, both sides for the slot and the display. Needs AdvancedAE. Switching it off cancels its crafting",
                    "jobs; switching it on takes effect on the next game start.")
            .define("quantumCrafterCraftingCard", true);

    public static final ModConfigSpec.BooleanValue CRAFTING_TIMES = BUILDER
            .comment(
                    "A time under each item on AE2's crafting plan and crafting status and one for the whole job, what holds an item",
                    "up, and where the pattern providers for it are. Times are learned from what your network crafts. Needs AE2,",
                    "on the server and the client. It only looks at AE2 and changes nothing in it.")
            .define("craftingTimes", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> INSANE_AE_BOOST_CLASSES = BUILDER
            .comment(
                    "More machines that InsaneAE's acceleration cards should speed up, by their block entity",
                    "class name (full or short). With universal acceleration cards on, most machines are sped up",
                    "anyway. InsaneAE's machineTickBurst sets the limit.",
                    "",
                    "Server-side. Needs InsaneAE. Takes effect after a restart.")
            .defineListAllowEmpty("insaneAeBoostClasses", java.util.List.of(
                            "com.extendedae_plus.content.crystal.SuperCrystalAssemblerBlockEntity",
                            "com.extendedae_plus.content.cutter.SuperCircuitCutterBlockEntity"),
                    () -> "SomeMachineBlockEntity", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue MEKANISM_TOOLS_ENCHANTABLE = BUILDER
            .comment(
                    "Let Mekanism's Atomic Disassembler and Meka-Tool take enchantments (Efficiency, Fortune, Silk",
                    "Touch, Smite...) in the Enchanting Infuser, anvils and enchanting tables. Mekanism hard-codes",
                    "them as not enchantable. Replaces the 'Mekanism Enchanting Infuser Compat' mod.",
                    "",
                    "Both sides; keep it the same on server and clients. Does nothing without Mekanism.")
            .define("mekanismToolsEnchantable", true);

    static {
        BUILDER.pop();
    }

    // ---- misc ----
    static {
        BUILDER.push("misc");
    }

    public static final ModConfigSpec.IntValue DEBUG_LOG_LOOT_ROLLS = BUILDER            .comment(
                    "Debugging aid, 0 (off) by default. Above 0, the log records the first N times a chest or",
                    "barrel fills from its loot table, who opened it (or 'no player') and what code caused it.",
                    "Use it to find which mod fills structure chests before Lootr can convert them. Search",
                    "latest.log for 'Loot rolled'.")
            .defineInRange("debugLogLootRolls", 0, 0, 1000);

    public static final ModConfigSpec.BooleanValue ATTRIBUTE_DIAL = BUILDER
            .comment(
                    "The Attribute Dial: a screen (inventory button or the Attribute Dial key) that turns your",
                    "own attributes down from what your gear gives, as far as the normal value without gear. For",
                    "example a 200 block reach you do not want. Your gear is not changed.",
                    "",
                    "Off: no dial has any effect; your settings are kept.")
            .define("attributeDial", true);

    public static final ModConfigSpec.BooleanValue NO_PAUSE_ON_FOCUS_LOSS = BUILDER
            .comment(
                    "Alt-tabbing (or clicking another window) does not open the pause menu, in singleplayer and on",
                    "servers alike. Off by default. Unlike F3+P / 'Pause on Lost Focus' it leaves that vanilla option",
                    "alone: turn this off and the game behaves exactly as your own setting says. Esc still pauses.",
                    "",
                    "Client-side only.")
            .define("noPauseOnFocusLoss", false);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> AE2_VARIANT_CUSTOM_TAGS = BUILDER
            .comment(
                    "More item tags for the ME Variant Crafter: the items of each matching tag count as variants",
                    "of one block. A '*' at the end matches any ending, e.g. 'mymod:variants/*'.",
                    "",
                    "Needs AE2. Takes effect when the world loads again or after /reload.")
            .defineListAllowEmpty(
                    "ae2VariantCustomTags",
                    java.util.List.of(),
                    () -> "",
                    o -> o instanceof String);

    static {
        BUILDER.pop();
    }

    // ---- holograms ----
    static {
        BUILDER.push("holograms");
    }

    public static final ModConfigSpec.IntValue HOLOGRAM_RENDER_CAP = BUILDER
            .comment(
                    "The farthest any hologram is drawn for you, in blocks. Lower it to make large displays",
                    "cheaper; each hologram's own range still applies below this.")
            .defineInRange("hologramRenderCap", 256, 16, 1024);

    public static final ModConfigSpec.DoubleValue HOLOGRAMS_RENDER_DISTANCE_SCALE = BUILDER
            .comment(
                    "Let holograms bigger than normal size be seen from farther away. 0: off. 1: range times the",
                    "hologram's size; values between give part of that. Never beyond Hologram Render Cap.")
            .defineInRange("hologramsRenderDistanceScale", 0.0, 0.0, 1.0);

    public static final ModConfigSpec.BooleanValue HOLOGRAM_SCREEN_FX_WITH_SHADERS = BUILDER
            .comment(
                    "Keep hologram screen effects (gravity lens, shockwave, heat haze) and Fake light glow on",
                    "while an Iris shader pack is on. Turn off if a pack shows glitches around them.")
            .define("hologramScreenFxWithShaders", true);

    public static final ModConfigSpec.BooleanValue HOLOGRAM_FAKE_LIGHTS = BUILDER
            .comment(
                    "Draw the soft glow of hologram parts set to Fake light on nearby surfaces. It is only",
                    "visual: it gives no real light and does not stop mobs spawning. Turn off if it costs frames",
                    "or a shader pack shows glitches.")
            .define("hologramFakeLights", true);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    /**
     * Reads a toggle without throwing when the config isn't loaded yet. Patches on hot paths (events,
     * rendering) can run before FML loads the COMMON config, where {@code get()} throws; those calls just
     * take the original, unpatched path.
     */
    public static boolean enabled(ModConfigSpec.BooleanValue value) {
        if (!SPEC.isLoaded()) {
            return false;
        }

        return value.get();
    }

    /** Same as {@link #enabled}, but defaults to {@code true} before {@link #SPEC} finishes loading (for bootstrap hooks). */
    public static boolean enabledOrDefaultTrue(ModConfigSpec.BooleanValue value) {
        return !SPEC.isLoaded() || value.get();
    }

    /** Where the Tab performance cards go; see {@link #PERF_OVERLAY_PLACEMENT}. */
    public static String perfOverlayPlacement() {
        return SPEC.isLoaded() ? PERF_OVERLAY_PLACEMENT.get() : "bottomCenter";
    }

    /** Separate GUI scale for the Tab performance overlay (0 = linked to game, 1-4 = fixed). */
    public static int perfOverlayGuiScale() {
        return SPEC.isLoaded() ? PERF_OVERLAY_GUI_SCALE.get() : 0;
    }

    public static void setPerfOverlayGuiScale(int scale) {
        if (!SPEC.isLoaded())
            return;
        PERF_OVERLAY_GUI_SCALE.set(Math.max(0, Math.min(4, scale)));
        SPEC.save();
    }

    public static int perfOverlayOffsetX() {
        return SPEC.isLoaded() ? PERF_OVERLAY_OFFSET_X.get() : 0;
    }

    public static int perfOverlayOffsetY() {
        return SPEC.isLoaded() ? PERF_OVERLAY_OFFSET_Y.get() : 0;
    }

    public static boolean perfOverlayServerCard() {
        return !SPEC.isLoaded() || PERF_OVERLAY_SERVER_CARD.get();
    }

    public static boolean perfOverlayClientCard() {
        return !SPEC.isLoaded() || PERF_OVERLAY_CLIENT_CARD.get();
    }

    /** Persists the overlay placement/offset chosen in game (see {@code client.PerfOverlayMover}). */
    public static void setPerfOverlayPosition(String placement, int offsetX, int offsetY) {
        if (!SPEC.isLoaded())
            return;

        PERF_OVERLAY_PLACEMENT.set(placement);
        PERF_OVERLAY_OFFSET_X.set(offsetX);
        PERF_OVERLAY_OFFSET_Y.set(offsetY);
        SPEC.save();
    }

    public static boolean allowEmoteWhileMoving() {
        return SPEC.isLoaded() && ALLOW_EMOTE_WHILE_MOVING.get();
    }

    public static int hologramRenderCap() {
        return SPEC.isLoaded() ? HOLOGRAM_RENDER_CAP.get() : 256;
    }

    public static float hologramsRenderDistanceScale() {
        return SPEC.isLoaded() ? HOLOGRAMS_RENDER_DISTANCE_SCALE.get().floatValue() : 0.0F;
    }

    public static boolean hologramScreenFxWithShaders() {
        return !SPEC.isLoaded() || HOLOGRAM_SCREEN_FX_WITH_SHADERS.get();
    }

    public static boolean hologramFakeLights() {
        return !SPEC.isLoaded() || HOLOGRAM_FAKE_LIGHTS.get();
    }

    private Config() {
    }
}
