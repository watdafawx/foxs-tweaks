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
                    "Complete a relic's constellation research automatically, so its abilities are never",
                    "gated behind the star puzzle. Applies when a relic is picked up, and to any relic",
                    "already carried (so relics given in creative or taken from a chest are covered too).",
                    "",
                    "This only clears the research gate. Ability unlocks still cost relic levels and upgrade",
                    "points exactly as they normally do - no progression is skipped.",
                    "",
                    "Turn this off to solve constellations manually with the auto-solve button instead.")
            .define("autoSolveOnPickup", true);

    public static final ModConfigSpec.BooleanValue AUTO_SOLVE_BUTTON = BUILDER
            .comment(
                    "Show the auto-solve button next to the hint button on Relics' research screen. Clicking",
                    "it draws the correct constellation for you, exactly as if you had dragged the stars",
                    "yourself (no experience cost).",
                    "",
                    "Client-side only. Independent of autoSolveOnPickup - turn that off and leave this on to",
                    "solve on demand, or turn this off to hide the button entirely.")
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
                    "Let a relic level up one chosen ability by itself. Open an ability's screen and click the",
                    "arrow button to mark it; from then on, whenever you carry that relic (inventory or Curios)",
                    "and have enough experience and upgrade points, the ability is upgraded for you. It costs",
                    "exactly what a manual upgrade costs - nothing is skipped, and a relic with no chosen",
                    "ability is never touched.",
                    "",
                    "Server-side: the server needs this mod, and the client needs it for the button.",
                    "Only on Relics older than 0.12.14, which removed ability upgrades; does nothing there.")
            .define("relicAutoLevel", true);

    public static final ModConfigSpec.IntValue RELIC_AUTO_LEVEL_MIN_XP = BUILDER
            .comment(
                    "Experience points (not levels) auto-level always leaves you with. An upgrade is skipped",
                    "if paying for it would drop your total below this. 0 = spend everything. For scale: level 30",
                    "is 1395 points, level 40 is 2920.")
            .defineInRange("relicAutoLevelMinXp", 0, 0, 1_000_000);

    public static final ModConfigSpec.BooleanValue RELIC_AUTO_UNLOCK = BUILDER
            .comment(
                    "Unlock relic abilities automatically. Relics makes you click each ability card five times",
                    "once it is researched and the relic's level is high enough; with this on, every carried relic",
                    "(inventory or Curios) gets its ready abilities unlocked for you. Free, like the clicks.",
                    "",
                    "Applies to all relics, independent of relicAutoLevel. Server-side.")
            .define("relicAutoUnlock", true);

    public static final ModConfigSpec.BooleanValue RELIC_AUTO_RANKUP = BUILDER
            .comment(
                    "Rank a relic up automatically once it reaches its maximum level. Only applies to relics",
                    "with an auto-level ability chosen (see relicAutoLevel), and only once that ability can",
                    "take no more upgrades. Note that ranking up resets every ability level and upgrade point",
                    "to zero - that is how Relics' ranks work - after which auto-level starts again.")
            .define("relicAutoRankup", true);

    public static final ModConfigSpec.BooleanValue RELIC_PARTICLE_TOGGLE = BUILDER
            .comment(
                    "Add a 'Show relic effects' checkbox to Relics' Relic Options tab (right below",
                    "'Show visual effects for flawless relics'). Turning it off suppresses particles, wings/halo",
                    "(Ring of the Seven Deadly Sins), screen shaders, and sky overlays from that relic while worn",
                    "without changing any of its abilities or stats.",
                    "",
                    "Both sides need this mod for server-spawned curioTick particles; wings, shaders, sky overlays,",
                    "and client-spawned particles stop with the client alone.")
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
                    "Hide all Relics particles globally on the client (Relics S2CSpawnParticle packets and",
                    "Relics' own particle types). Client-side only; works on any server.")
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
                    "Adds a second, default overworld (foxstweaks:overworld_copy): vanilla noise settings, the",
                    "vanilla overworld dimension type and the standard overworld biomes, so everything vanilla",
                    "and other mods do to a normal overworld still generates there even when the main",
                    "overworld uses a custom world type. Reached through a portal (frame, instant teleport,",
                    "flat surface and dye are per-world settings in serverconfig/foxstweaks-server.toml).",
                    "",
                    "Off: the portals stop working and the dimension is not loaded. Restart the world/server",
                    "after changing it. Anything built in the copy stays on disk.")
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
                    "With structureOverlapFix, try to move the structure that loses up to 64 blocks instead of",
                    "leaving it out. It is generated again at the new spot, so biome and height are checked there.",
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
                    "Let the 'toggle affixes' key (unbound by default - set it under Controls) open the held",
                    "item's own tooltip as a clickable overlay: hover an affix line and click to disable or",
                    "re-enable it. Works for any item, not just the handful Apotheosis itself lets you toggle",
                    "(mining radius, etc). A disabled affix is actually removed from the item (so it truly",
                    "stops applying, including effects this mod never touches) and kept so it can be put back",
                    "exactly as it was; it still shows on the tooltip as a red X line.",
                    "",
                    "The server needs this mod for a toggle to actually take effect; the client needs it too",
                    "for the key and overlay to exist at all.")
            .define("affixToggleGui", true);

    public static final ModConfigSpec.BooleanValue ENCHANT_TOGGLE = BUILDER
            .comment(
                    "Let the toggle key (and the per-slot keys) switch individual enchantments on the held or",
                    "worn item off and back on, from the same clickable tooltip overlay the affix toggle uses.",
                    "A disabled enchantment is actually removed from the item and kept so it can be put back at",
                    "its exact level; it still shows on the tooltip as a red X line.",
                    "",
                    "The server needs this mod for a toggle to take effect; the client needs it for the keys.")
            .define("enchantToggle", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> ENCHANT_TOGGLE_BLACKLIST = BUILDER
            .comment(
                    "Enchantments that cannot be toggled off. Curses stay on by default - switching off Curse of",
                    "Binding would let a cursed piece be taken off, which is a free cheat rather than a convenience.")
            .defineListAllowEmpty("enchantToggleBlacklist",
                    java.util.List.of("minecraft:binding_curse", "minecraft:vanishing_curse"),
                    () -> "minecraft:binding_curse", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue GUN_DAMAGE_SCALING = BUILDER
            .comment(
                    "Scale gun damage up with the held gun's Apothic Ascension rarity. A gun's damage is fixed by",
                    "its gun pack (TACZ) or its own base stat (Point Blank) and only gains a few flat points",
                    "from affixes, so it falls far behind Ascension's mobs, whose health and armor are tuned",
                    "for melee gear. Guns of Ascension's rarities get a damage multiplier; every other rarity",
                    "is untouched.",
                    "",
                    "Applies to bullet hits fired by players - TACZ (including Ragnarok's fire/ice and",
                    "armor-piercing parts) and Vic's Point Blank alike. The multiplier climbs from Legendary",
                    "to Apotheotic on the same curve the affix extrapolation uses, reaching",
                    "gunDamageMaxMultiplier at Apotheotic.",
                    "",
                    "Server-side: the server needs this mod, clients do not.")
            .define("gunDamageScaling", true);

    public static final ModConfigSpec.DoubleValue GUN_DAMAGE_MAX_MULTIPLIER = BUILDER
            .comment(
                    "Damage multiplier a gun reaches at Apotheotic, Ascension's top rarity (see gunDamageScaling).",
                    "Lower rarities get a share of it, e.g. Legendary is about 12% of the way from 1x to this.",
                    "A heuristic starting point: tune it against the mobs you actually fight.")
            .defineInRange("gunDamageMaxMultiplier", 20.0, 1.0, 1000.0);

    public static final ModConfigSpec.BooleanValue ASCENSION_COMPAT = BUILDER
            .comment(
                    "Make third-party Apotheosis affixes (Apothic Compats, Iron's Apothic, Fallen Gems,",
                    "Ragnarok, ...) available at Apothic Ascension's rarities. Apothic Ascension only ships",
                    "values for Apotheosis' own affixes, so every other affix silently vanishes above Mythic.",
                    "",
                    "Values for the new rarities are extrapolated from each affix's own top tier on the same",
                    "curve Ascension uses. Server-side: the server needs this mod, clients do not.")
            .define("ascensionCompat", true);

    public static final ModConfigSpec.BooleanValue ANCIENT_REFORGING_COMPAT = BUILDER
            .comment(
                    "Make third-party Apotheosis affixes (Apothic Point Blank, Apothic Compats, Iron's Apothic,",
                    "...) available at Ancient Reforging's Ancient rarity. An affix only exists at rarities it",
                    "lists a value for, so a weapon reforged at the Ancient Reforging table comes out with no",
                    "affixes of these packs at all ('no affixes available' in the log).",
                    "",
                    "Ancient sits level with Apothic Ascension's Legendary, so it gets the values extrapolated",
                    "for Legendary, from each affix's own top tier. Affixes that already list Ancient (or get",
                    "it from ragnarokAncientReforging) are left alone. Works without Apothic Ascension.",
                    "Server-side, like ascensionCompat.")
            .define("ancientReforgingCompat", true);

    public static final ModConfigSpec.BooleanValue RAGNAROK_ANCIENT_REFORGING = BUILDER
            .comment(
                    "Let Apotheosis Modern Ragnarok's gun affixes roll at Ancient Reforging's Ancient rarity.",
                    "Ragnarok's affixes only know its own Ancient rarity, so a gun reforged at the Ancient",
                    "Reforging table would otherwise come out with no affixes at all. The values are",
                    "Ragnarok's own Ancient values, copied across. Server-side, like ascensionCompat.")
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
                    "Let Vic's Point Blank's weapon printer take a recipe's ingredients from storage near the",
                    "printer, not just from the crafting player's pockets - the way Ars Nouveau's scribe's",
                    "table does. Chests, barrels and any block with an item inventory work, and so does Applied",
                    "Energistics 2: an ME Interface with nothing configured serves anything in its network,",
                    "with no setup (ExtendedAE and other addons' interfaces included). A configured interface",
                    "offers only the items it is set to stock.",
                    "",
                    "The player's own inventory is always used first. Point Blank enables its Craft button on",
                    "the client, from the player's own inventory, so the server also tells the client what is",
                    "nearby while the printer is open. The server needs this mod for the craft to work; the",
                    "client needs it too for the Craft button to enable (a client without it can still join).")
            .define("printerNearbyStorage", true);

    public static final ModConfigSpec.IntValue PRINTER_STORAGE_RANGE = BUILDER
            .comment(
                    "How far from the printer to look for storage, in blocks (see printerNearbyStorage).",
                    "Vertically it looks at most 2 blocks up and down. Ars Nouveau uses 6.")
            .defineInRange("printerStorageRange", 6, 1, 16);

    public static final ModConfigSpec.BooleanValue TACZ_WORKBENCH_NEARBY_STORAGE = BUILDER
            .comment(
                    "Let TACZ's gunsmith table take a recipe's ingredients from storage near the table, not",
                    "just from the crafting player's pockets - the same idea as printerNearbyStorage, for",
                    "every gun pack's own workbench (they all share TACZ's own table block). Chests, barrels",
                    "and any block with an item inventory work, and so does Applied Energistics 2 (see",
                    "printerNearbyStorage's comment for how ME Interfaces behave).",
                    "",
                    "The player's own inventory is always used first. The table's own per-ingredient count",
                    "display is also topped up with nearby stock, so it stops showing 'not enough' for",
                    "something the craft would actually accept. The server needs this mod for the craft to",
                    "work; the client needs it too for that display to be accurate (a client without it can",
                    "still join - the display just goes back to pockets-only).")
            .define("taczWorkbenchNearbyStorage", true);

    public static final ModConfigSpec.IntValue TACZ_WORKBENCH_STORAGE_RANGE = BUILDER
            .comment("How far from the table to look for storage, in blocks (see taczWorkbenchNearbyStorage).",
                    "Vertically it looks at most 2 blocks up and down.")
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
                    "Deduplicates identical VoxelShapes (ArrayVoxelShape, SliceShape, SubShape, BitSetDiscreteVoxelShape,",
                    "and coordinate lists) and BlockStateBase$Cache instances during startup, then releases the interning",
                    "pools once the title screen opens (or the server starts). Saves ~189 MiB on large modpacks even",
                    "alongside FerriteCore. Requires restart to take effect.")
            .define("voxelShapeDedup", true);

    public static final ModConfigSpec.BooleanValue BAKED_QUAD_VERTEX_DEDUP = BUILDER
            .comment(
                    "Interns identical BakedQuad vertex int[] arrays in a pure-Java weak canonical pool.",
                    "Saves ~125-155 MiB on large modpacks with zero native code. Client-side.")
            .define("bakedQuadVertexDedup", true);

    public static final ModConfigSpec.BooleanValue OWO_DERIVED_COMPONENT_UNWRAP = BUILDER
            .comment(
                    "When owo-lib is installed, skips wrapping ItemStacks in DerivedComponentMap + duplicate",
                    "PatchedDataComponentMap for Item subclasses that do not override deriveStackComponents.",
                    "Any mod that actually overrides deriveStackComponents keeps full owo-lib behavior.",
                    "Saves ~130 MiB on large modpacks.")
            .define("owoDerivedComponentUnwrap", true);

    public static final ModConfigSpec.BooleanValue STATIC_SPRITE_MIP_RELEASE = BUILDER
            .comment(
                    "After each TextureAtlas uploads to the GPU, closes CPU-side mipmap images above level 0 for",
                    "non-animated (static) sprites. Mip level 0 (originalImage) is kept completely untouched so",
                    "Distant Horizons and shader packs can read pixels safely. Saves ~111 MiB off-heap + ~15 MiB heap.",
                    "Client-side.")
            .define("staticSpriteMipRelease", true);

    public static final ModConfigSpec.BooleanValue PERF_TAB_OVERLAY = BUILDER
            .comment(
                    "Show two live performance cards (Server Performance & Client Performance) directly below",
                    "the Tab player list: TPS (5s/10s/1m/5m/15m), tick durations (min/med/p95/max ms), CPU,",
                    "heap & GC, loaded chunks/entities, per-dimension tick times, client FPS (with 1% low),",
                    "frame times, client CPU/GPU/heap and ping. Zero network traffic while Tab is closed.",
                    "",
                    "Client-side display toggle. Needs Fox's Tweaks on the server for the Server card; on a",
                    "vanilla server only the Client card is shown.")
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
                    "Where the Tab performance cards go.",
                    "",
                    "flank (default): the Server card left of the player list and the Client card right of it,",
                    "falling back to centred below the list when it is too wide to fit beside it.",
                    "",
                    "topLeft / topCenter / topRight / bottomLeft / bottomCenter / bottomRight: pin the overlay to",
                    "that edge or corner, ignoring the player list entirely. 'bottomCenter' (default) docks a",
                    "compact horizontal bar cleanly above the hotbar so it never shifts when players join or leave.",
                    "",
                    "Client-side only.")
            // Arrays.asList, not List.of: ModConfigSpec tests a missing key with null, and List.of's
            // immutable contains(null) throws instead of returning false.
            .defineInList("perfOverlayPlacement", "bottomCenter",
                    java.util.Arrays.asList("bottomCenter", "flank", "topLeft", "topCenter", "topRight",
                            "bottomLeft", "bottomRight"));

    public static final ModConfigSpec.IntValue PERF_OVERLAY_GUI_SCALE = BUILDER
            .comment(
                    "GUI scale for the Tab performance overlay, separate from the game's GUI scale.",
                    "0 = follow the game's GUI scale (linked by default). 1-4 = fixed scale.")
            .defineInRange("perfOverlayGuiScale", 0, 0, 4);

    public static final ModConfigSpec.IntValue PERF_OVERLAY_OFFSET_X = BUILDER
            .comment(
                    "Pixels to nudge the Tab performance cards horizontally, on top of perfOverlayPlacement.",
                    "Positive is right. Ignored in 'flank' mode, where the player list decides the position.")
            .defineInRange("perfOverlayOffsetX", 0, -2000, 2000);

    public static final ModConfigSpec.IntValue PERF_OVERLAY_OFFSET_Y = BUILDER
            .comment(
                    "Pixels to nudge the Tab performance cards vertically, on top of perfOverlayPlacement.",
                    "Positive is down. Ignored in 'flank' mode.")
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
                    "Stop Hats' Fresh Animations compatibility from throwing thousands of NoSuchFieldExceptions",
                    "per frame. It looks up a model part's name by reflection and a missing field is an exception",
                    "each time, even when Fresh Animations is not installed. This remembers each lookup,",
                    "including the misses, and only reads the live value afterwards.",
                    "",
                    "Client-side only. Does nothing without Hats. Needs a restart.")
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
                    "Cache Iron's Spellbooks Scroll Shelf's available-scrolls list until the shelf changes.",
                    "Without this, every getStackInSlot() call rebuilds the entire scroll list from scratch,",
                    "making pipe/Logistics Networks stacked insertions O(N^2) and causing 300ms-1.25s stalls.",
                    "",
                    "Server-side. Does nothing without Scroll Shelf.")
            .define("scrollShelfCache", true);

    public static final ModConfigSpec.BooleanValue FAUNA_ROOST_CACHE = BUILDER
            .comment(
                    "Remember which roosts are near a chunk for Fauna Engine's near_roost spawn condition.",
                    "Without this, every spawn rule and special rescans the whole point-of-interest area around",
                    "the candidate position (96 blocks by default) on every spawn attempt, about 5% of server",
                    "time in a spark profile. The list is kept for 2 seconds, so a roost placed just now may",
                    "not count until then.",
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
                    "Make Architectury's events call their listeners directly. For every listener of every",
                    "event, Architectury looked the method up again through reflection (MethodHandles",
                    "unreflect) and invoked it the slowest way; with many Architectury mods that was a few",
                    "percent of both client frame time and server tick time.",
                    "",
                    "Both sides. Does nothing without Architectury.")
            .define("architecturyFastEvents", true);

    public static final ModConfigSpec.BooleanValue CURIOS_CACHE_HANDLER_FIX = BUILDER
            .comment(
                    "Let Curios Performance Fix's client cache actually hit. Its cache is rebuilt whenever it",
                    "is asked through a different Curios inventory object, but Curios hands out a new one on",
                    "every lookup, so most lookups rebuilt it. This reuses one inventory object per entity",
                    "for up to a second (the same refresh window the cache itself uses).",
                    "",
                    "Client-side only. Does nothing without Curios Performance Fix.")
            .define("curiosCacheHandlerFix", true);

    public static final ModConfigSpec.BooleanValue GPUSHIFT_CLASSIFIER_CACHE = BUILDER
            .comment(
                    "Remember GPUShift's particle category per particle type. It worked the category out",
                    "again for every particle spawned, lower-casing class names up the class hierarchy each",
                    "time; the answer never changes for a given particle class.",
                    "",
                    "Client-side only. Does nothing without GPUShift.")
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
                    "Skip drawing Functional Storage drawer displays (items, counts, upgrades, fluids) when the",
                    "drawer is outside the active camera view or its front face points away from the camera.",
                    "With Sodium, block entities are culled only by 16x16x16 chunk section, so drawers behind",
                    "the camera in the same or a grazing section still render all of their items and upgrades.",
                    "",
                    "Drawer blocks, lighting and interactions are untouched. Client-side only. Does nothing",
                    "without Functional Storage.")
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
                    "Let the 'Toggle Shrink' key (Controls, unbound by default) use a Shrink 'Shrinking Device' from",
                    "your hands, its own Curios slot or your inventory. Press it to shrink or unshrink the mob or",
                    "player you are looking at (within reach), or yourself when you look at nothing; same power",
                    "cost and scale as using the device. Shift + the key opens Shrink's own device menu (scale).",
                    "",
                    "Needs Fox's Tweaks on the server too. Does nothing without Shrink.")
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
                    "As hostileNetworksSource, for ExtraHNN's Ultimate Simulation Chamber and Simulation Modeling",
                    "machine. A merged data model counts one death per mob in it; the chamber tier's drop",
                    "multiplier does not add deaths.",
                    "",
                    "Server-side. Does nothing without Ars Nouveau and ExtraHNN.")
            .define("extraHnnSource", true);

    public static final ModConfigSpec.BooleanValue HNI_SOURCE = BUILDER
            .comment(
                    "As hostileNetworksSource, for Hostile Neural Industrialization's Modern Industrialization",
                    "sim chambers (single-block and multiblock): each finished recipe counts as one death.",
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
                    "Also give the search box's listener the corrected text, so a misspelled word still finds the",
                    "item. What you typed stays in the box; the \"Did you mean\" line shows what was searched.",
                    "Only works for boxes that react to typing (most do); boxes that read their text on their own",
                    "just show the suggestion. Needs searchAssist.",
                    "",
                    "Client-side only.")
            .define("searchAssistAutocorrect", true);

    public static final ModConfigSpec.BooleanValue SEARCH_ASSIST_CONTEXT = BUILDER
            .comment(
                    "In an AE2 terminal, suggest and correct to what the network holds first (items in stock, then",
                    "items it can auto-craft) before the whole game's names. Needs searchAssist and AE2.",
                    "",
                    "Client-side only.")
            .define("searchAssistContext", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SEARCH_ASSIST_EXTRA_BOXES = BUILDER
            .comment(
                    "Text boxes searchAssist should treat as search boxes although nothing in them says so. Each",
                    "entry is a piece of the box's class name or its screen's class name or a parent of it (case-insensitive).",
                    "Default: AE2's terminal screens (MEStorageScreen), whose search field is not labelled.")
            .defineListAllowEmpty("searchAssistExtraBoxes", java.util.List.of("MEStorageScreen"),
                    () -> "SomeSearchField", o -> o instanceof String);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SEARCH_ASSIST_SKIP_BOXES = BUILDER
            .comment(
                    "Search boxes searchAssist must leave alone (same matching as searchAssistExtraBoxes), e.g.",
                    "a box whose search syntax the suggestions get wrong.")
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
                    "An \"Editor\" button on ExtendedAE's Tag Storage Bus and Tag Export Bus screens. It opens a large",
                    "filter editor: coloured syntax, red underlines on mistakes, tag autocomplete with member counts,",
                    "terms as chips, a live preview of what the filter matches, undo/redo, and dropping an item from",
                    "JEI, EMI or your inventory to pick its tags. It saves through the bus screen's own boxes.",
                    "",
                    "Client-side only. Needs ExtendedAE.")
            .define("tagBusEditor", true);

    public static final ModConfigSpec.BooleanValue SUPER_MACHINE_CARDS = BUILDER
            .comment(
                    "ExtendedAE Plus' Super Crystal Assembler and Super Circuit Cutter accept every upgrade card the",
                    "ExtendedAE Crystal Assembler / Circuit Cutter accept (same max counts), e.g. InsaneAE's",
                    "acceleration cards, minus superMachineCardsSkip.",
                    "",
                    "Needs ExtendedAE Plus. Takes effect on the next game start.")
            .define("superMachineCards", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> SUPER_MACHINE_CARDS_SKIP = BUILDER
            .comment(
                    "Cards superMachineCards does not copy (item ids). Default: AE2 Overclocked's parallel and overclock",
                    "cards, which only work through code written for the ExtendedAE machines and do nothing in the",
                    "super ones.")
            .defineListAllowEmpty("superMachineCardsSkip", java.util.List.of(
                            "ae2_overclocked:parallel_card", "ae2_overclocked:parallel_card_8x",
                            "ae2_overclocked:parallel_card_64x", "ae2_overclocked:parallel_card_1024x",
                            "ae2_overclocked:parallel_card_max", "ae2_overclocked:overclock_card"),
                    () -> "somemod:some_card", o -> o instanceof String);

    public static final ModConfigSpec.BooleanValue UNIVERSAL_ACCEL_CARDS = BUILDER
            .comment(
                    "A machine that takes AE2's Acceleration Card, from any addon, also takes InsaneAE's acceleration",
                    "cards (blocks also AE2 Overclocked's capacity and super energy cards), and InsaneAE's cards speed it",
                    "up by ticking it more than once per tick. Only machines that get faster this way take them: not",
                    "storage cells, generators or machines that do not run on the AE network tick. Server-side. Needs",
                    "AE2. Takes effect on the next game start.")
            .define("universalAccelerationCards", true);

    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> ACCEL_CARDS_SKIP = BUILDER
            .comment(
                    "Machines universalAccelerationCards leaves alone (item ids), e.g. one that misbehaves when ticked",
                    "extra. Takes effect on the next game start. Default: the handheld Matter Cannon (not a machine) and the",
                    "Vibration Chamber (a generator: extra ticks would burn its fuel that much faster).")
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
                    "Machines whose speed InsaneAE's acceleration cards should multiply by ticking them more than once",
                    "per tick (InsaneAE does that only for its own list: Inscriber, Reaction Chamber). Each entry is a",
                    "block entity class name, full or simple; parent classes match too. The burst is capped by",
                    "InsaneAE's machineTickBurst. InsaneAE remembers the answer per class, so edits need a restart.",
                    "",
                    "Server-side. Needs InsaneAE.")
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
                    "Debugging aid, off by default. When above 0, logs a stack trace for each of the first N",
                    "times a chest/barrel (any RandomizableContainer) rolls its loot table with no player",
                    "opening it - i.e. some mod read its contents. Used to find what fills structure loot",
                    "before Lootr can convert it. Look for 'Loot rolled without a player' in latest.log.")
            .defineInRange("debugLogLootRolls", 0, 0, 1000);

    public static final ModConfigSpec.BooleanValue ATTRIBUTE_DIAL = BUILDER
            .comment(
                    "Attribute dial: a screen (inventory button or the 'Attribute Dial' key) that turns any of your own",
                    "attributes down to 0-100% of what your gear gives you, e.g. a 200 block reach you do not want.",
                    "Gear is untouched; the dial is one extra multiplier. Off removes every dial on the server.")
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
                    "Extra item tag patterns for the ME Variant Crafter (requires AE2). Each matching item tag is",
                    "treated as a 1:1 block-variant group. Supports trailing '*' wildcards, e.g. 'mymod:variants/*'.")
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
                    "Client-side ceiling on how far away a hologram is drawn, in blocks. A hologram's own range",
                    "sets the distance the player wants; this caps every one of them at once, so a big display",
                    "can be made cheaper without editing each hologram.")
            .defineInRange("hologramRenderCap", 256, 16, 1024);

    public static final ModConfigSpec.DoubleValue HOLOGRAMS_RENDER_DISTANCE_SCALE = BUILDER
            .comment(
                    "How much a hologram's range grows with its size. 0 = off (range is the same at every size),",
                    "1 = range multiplied by the hologram's size (root size x its largest part), 0.5 = half of that.",
                    "Only grows the range of holograms bigger than 1x; still capped by hologramRenderCap.")
            .defineInRange("hologramsRenderDistanceScale", 0.0, 0.0, 1.0);

    public static final ModConfigSpec.BooleanValue HOLOGRAM_SCREEN_FX_WITH_SHADERS = BUILDER
            .comment(
                    "Draw hologram screen effects (gravity lens, shockwave, heat haze) while an Iris shader pack is on.",
                    "They bend the pack's finished picture. Turn off if a pack shows artifacts around them.")
            .define("hologramScreenFxWithShaders", true);

    public static final ModConfigSpec.BooleanValue HOLOGRAM_FAKE_LIGHTS = BUILDER
            .comment(
                    "Draw the soft glow of hologram parts set to Fake light on nearby surfaces. It is a screen effect",
                    "that lights what you see within the part's radius; it changes no real light and cannot stop mobs",
                    "spawning. Turn off if it costs frames or a shader pack shows artifacts.")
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
