package dev.watdafawx.foxstweaks.client.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.electronwill.nightconfig.core.UnmodifiableConfig;

import dev.watdafawx.foxstweaks.client.settings.Setting.File;
import dev.watdafawx.foxstweaks.client.settings.Setting.Scope;
import dev.watdafawx.foxstweaks.client.settings.Setting.When;
import net.neoforged.neoforge.common.ModConfigSpec.ConfigValue;

/**
 * Every config value once, under the feature it belongs to: the contents of {@link SettingsScreen}. A new config value needs a line
 * here: its name in one group (or as a master switch), {@code needs} for the mods it is about, {@code when} if a change does not work
 * at once, and {@code scope} if it lives in the common file. Forgotten ones still show, under "Other", and {@code runSettingsCheck} says so.
 *
 * <p>A setting is named by the last part of its path; the wire levels, whose names repeat, by the last two. No Minecraft client
 * class is used here, so the check runs on a server.
 */
public final class SettingsCatalogue {
    /** In rail order. */
    public static final List<String> CATEGORIES = List.of("items", "ae", "gear", "world", "holo", "screen", "speed", "tools");
    public static final List<String> TIERS = List.of("Basic", "Iron", "Gold", "Diamond", "Netherite");
    public static final List<String> TIER_VALUES = List.of("wireTicks", "wireItems", "wireFluid", "wireEnergy", "wireChemicals", "wireSource");
    /** The group of values a screen keeps for itself; shown folded. */
    static final String REMEMBERED = "remembered_by_its_screen";

    /** {@code title} is the end of a {@code foxstweaks.settings.group.*} key. The wire speeds are one table instead of 30 rows. */
    public record Group(String title, List<Setting> settings, boolean tiers) {
        boolean remembered() {
            return title.equals(REMEMBERED);
        }
    }

    public static final class Feature {
        public final String id, category;
        /** Items to use as its icon; the first one that exists. */
        public final List<String> icons;
        public final List<Group> groups = new ArrayList<>();
        public final List<String> links = new ArrayList<>();
        /** The switch that turns all of it on and off, if there is one. */
        public Setting master;

        private Feature(String id, String category, List<String> icons) {
            this.id = id;
            this.category = category;
            this.icons = icons;
        }

        private Feature master(String key) {
            master = take(key);
            return this;
        }

        private Feature links(String... names) {
            Collections.addAll(links, names);
            return this;
        }

        private Feature group(String title, String... keys) {
            var settings = new ArrayList<Setting>();
            for (String key : keys) {
                Setting s = take(key);
                if (s != null)
                    settings.add(s);
            }
            groups.add(new Group(title, List.copyOf(settings), false));
            return this;
        }

        private Feature tiers() {
            var settings = new ArrayList<Setting>();
            for (String tier : TIERS)
                for (String value : TIER_VALUES) {
                    Setting s = take("wires" + tier + "." + value);
                    if (s != null)
                        settings.add(s);
                }
            groups.add(new Group("speed_per_level", List.copyOf(settings), true));
            return this;
        }

        public String name() {
            return Setting.text("feature." + id);
        }

        public String about() {
            return Setting.text("feature." + id + ".about");
        }

        public List<Setting> settings() {
            var all = new ArrayList<Setting>();
            if (master != null)
                all.add(master);
            groups.forEach(g -> all.addAll(g.settings));
            return all;
        }

        /** Whether the mods it needs are installed: those of its switch, or of any of its settings. */
        public boolean usable() {
            return master != null ? master.usable() : settings().stream().anyMatch(Setting::usable);
        }

        /** What it waits for: "AE2 + EMI", or "Relics or 2 others". */
        public String missingNames() {
            if (master != null)
                return master.missingNames();

            var names = settings().stream().map(Setting::missingNames).distinct().toList();
            return names.size() == 1 ? names.getFirst()
                    : Setting.text(names.size() == 2 ? "or" : "or_others").replace("%1$s", names.getFirst())
                            .replace("%2$s", names.size() == 2 ? names.getLast() : Integer.toString(names.size() - 1));
        }
    }

    private static final Map<String, Setting> SETTINGS = new LinkedHashMap<>();
    private static final List<Feature> FEATURES = new ArrayList<>();
    private static final Map<Setting, Feature> HOME = new LinkedHashMap<>();
    /** What is wrong with the lists below, for {@code runSettingsCheck}. */
    private static final List<String> FAULTS = new ArrayList<>();
    private static final List<Setting> TAKEN = new ArrayList<>();

    static {
        for (File file : File.values())
            collect(file, file.spec.getValues());

        features();
        about();

        var left = SETTINGS.values().stream().filter(s -> !TAKEN.contains(s)).toList();
        if (!left.isEmpty()) {
            left.forEach(s -> FAULTS.add(s.path() + " is under no feature"));
            var other = new Feature("other", "tools", List.of("minecraft:paper"));
            other.groups.add(new Group("other", left, false));
            FEATURES.add(other);
        }

        for (Setting s : SETTINGS.values())
            if (s.scope == null) {
                s.scope = s.file == File.CLIENT ? Scope.YOU : Scope.WORLD;
                if (s.file == File.COMMON)
                    FAULTS.add(s.path() + " is in the common file but has no scope");
            }

        FEATURES.forEach(f -> f.settings().forEach(s -> HOME.put(s, f)));
    }

    private SettingsCatalogue() {
    }

    private static void collect(File file, UnmodifiableConfig values) {
        for (var entry : values.valueMap().entrySet()) {
            if (entry.getValue() instanceof UnmodifiableConfig inner)
                collect(file, inner);
            else if (entry.getValue() instanceof ConfigValue<?> value) {
                var path = value.getPath();
                String name = path.getLast();
                String key = TIER_VALUES.contains(name) ? path.get(path.size() - 2) + "." + name : name;
                if (SETTINGS.putIfAbsent(key, new Setting(key, file, value)) != null)
                    FAULTS.add("two values are called " + key);
            }
        }
    }

    public static List<Feature> all() {
        return FEATURES;
    }

    public static List<Setting> settings() {
        return List.copyOf(SETTINGS.values());
    }

    public static Setting setting(String key) {
        return SETTINGS.get(key);
    }

    public static Feature feature(String id) {
        return FEATURES.stream().filter(f -> f.id.equals(id)).findFirst().orElse(null);
    }

    static Feature home(Setting setting) {
        return HOME.get(setting);
    }

    public static List<String> faults() {
        return FAULTS;
    }

    private static Setting take(String key) {
        Setting s = SETTINGS.get(key);
        if (s == null)
            FAULTS.add("the catalogue lists " + key + ", which no config file has");
        else if (TAKEN.contains(s))
            FAULTS.add(key + " is listed twice");
        else
            TAKEN.add(s);
        return s;
    }

    private static List<Setting> named(String... keys) {
        var found = new ArrayList<Setting>();
        for (String key : keys) {
            Setting s = SETTINGS.get(key);
            if (s == null)
                FAULTS.add("the catalogue describes " + key + ", which no config file has");
            else
                found.add(s);
        }
        return found;
    }

    private static Feature feature(String id, String category, String icons) {
        var f = new Feature(id, category, List.of(icons.split(" ")));
        FEATURES.add(f);
        return f;
    }

    private static void needs(String mod, String id, String... keys) {
        needsMarked(mod, id, "", keys);
    }

    private static void needsMarked(String mod, String id, String marker, String... keys) {
        var needed = new Setting.Mod(mod, id, marker);
        named(keys).forEach(s -> s.mods.add(needed));
    }

    private static void when(When when, String... keys) {
        named(keys).forEach(s -> s.when = when);
    }

    private static void scope(Scope scope, String... keys) {
        named(keys).forEach(s -> s.scope = scope);
    }

    /** What each feature is made of. */
    private static void features() {
        // ---- Fox's items
        feature("magnet", "items", "foxstweaks:item_magnet").links("magnet_hud")
                .group("icon_on_your_screen",
                        "magnetHudShown", "magnetHudSpot", "magnetHudX", "magnetHudY", "magnetHudScale", "magnetHudAnimation",
                        "magnetHudBackground")
                .group("what_magnets_may_do", "magnetMaxRange", "magnetAllowInstant", "magnetAllowVoid", "magnetAeNeedsRange", "magnetWorksInInventory")
                .group("magnetar_block", "magnetBlockerMaxRange", "magnetBlockerStopsOtherMods", "magnetarXpRates");
        feature("toolbox", "items", "foxstweaks:large_toolbox minecraft:chest")
                .group("its_screen", "largeToolboxRows");
        feature("dial", "items", "minecraft:comparator").master("attributeDial").links("attribute_dial")
                .group("remembered_by_its_screen", "dialBookmarks", "dialLastAttribute", "dialHideUnchanged", "dialBookmarkedOnly");
        feature("ward", "items", "foxstweaks:spawn_ward minecraft:torch")
                .group("limits", "spawnWardMaxRange");
        feature("rain", "items", "foxstweaks:rain_shield")
                .group("limits", "rainShieldMaxRange");
        feature("loader", "items", "foxstweaks:spawn_anchor").master("spawnAnchorsEnabled")
                .group("limits", "spawnAnchorsMaxRadius")
                .group("apotheosis_world_tier", "spawnAnchorsApotheosisTier", "spawnAnchorsTierPlayerRange");
        feature("terraform", "items", "foxstweaks:biome_wand minecraft:diamond_shovel").master("terraformEnabled")
                .group("limits", "biomeWandMaxRadius", "wholeBiomeMaxChunks", "flattenWandMaxRadius");
        feature("pouch", "items", "gag:time_sand_pouch minecraft:bundle").master("temporalPouchCurio");
        feature("shrink", "items", "shrink:shrinking_device minecraft:rabbit_foot").master("shrinkHotkey");

        // ---- AE2 & networks
        feature("crafttimes", "ae", "minecraft:clock").master("craftingTimes");
        feature("ritual", "ae", "ars_nouveau:enchanting_apparatus minecraft:enchanting_table").master("ritualAutocrafting")
                .group("what_you_see",
                        "ritualEffects", "ritualStyle", "ritualStuckWarning", "ritualOutputPreview", "ritualRefusalMarks",
                        "ritualFinishBurst")
                .group("finish_chime", "ritualFinishSound", "ritualFinishSoundVolume");
        feature("wires", "ae", "foxstweaks:wire_tool minecraft:string")
                .group("links_in_the_world",
                        "wireLineStyle", "wireLineCargo", "wireLineMotion", "wireLineSnap", "wireLineChain", "wireLinePulse",
                        "wiresNodeFrames", "wiresSideNeighbours")
                .tiers()
                .group("rules", "wiresNetworkUpgradeCost", "wiresAutocraft", "wiresTickBudget")
                .group("remembered_by_its_screen", "wiresChartWidth", "wiresChartHeight");
        feature("accel", "ae", "ae2:speed_card minecraft:sugar").master("universalAccelerationCards")
                .group("exceptions", "universalAccelerationCardsSkip", "insaneAeBoostClasses")
                .group("extendedae_plus_super_machines", "superMachineCards", "superMachineCardsSkip");
        feature("quantum", "ae", "advanced_ae:quantum_crafter minecraft:crafter").master("quantumCrafterCraftingCard");
        feature("variant", "ae", "foxstweaks:me_variant_crafter minecraft:stonecutter")
                .group("tags", "ae2VariantCustomTags");
        feature("tagpattern", "ae", "foxstweaks:tag_pattern minecraft:paper")
                .group("limits", "tagPatternMaxRecipes")
                .group("remembered_by_its_screen", "tagPatternWidth", "tagPatternRows");
        feature("tagbus", "ae", "extendedae:tag_export_bus minecraft:name_tag").master("tagBusEditor");
        feature("lnet", "ae", "logisticsnetworks:logistics_node minecraft:repeater").master("lnetFoxsUi");

        // ---- Gear & magic
        feature("research", "gear", "relics:researching_table minecraft:nether_star")
                .group("research", "autoSolveOnPickup", "autoSolveButton", "relicRightClickOpen");
        feature("reliclevel", "gear", "minecraft:experience_bottle").master("relicAutoLevel")
                .group("levelling", "relicAutoLevelMinXp", "relicAutoUnlock", "relicAutoRankup");
        feature("relicfx", "gear", "minecraft:elytra")
                .group("on_your_screen", "relicParticleToggle", "hideRelicWings", "hideRelicPostEffects", "hideAllRelicParticles");
        feature("affix", "gear", "minecraft:enchanted_book")
                .group("tooltip_panel", "affixTooltipPanel", "curiosTooltipWorkaround")
                .group("switching_off", "affixToggleGui", "enchantToggle", "enchantToggleBlacklist");
        feature("rarity", "gear", "apotheosis:mythic_material minecraft:amethyst_shard")
                .group("patches", "ascensionCompat", "ancientReforgingCompat", "ragnarokAncientReforging");
        feature("guns", "gear", "minecraft:crossbow")
                .group("damage", "gunDamageScaling", "gunDamageMaxMultiplier")
                .group("tacz", "ammoBoxReset", "taczAttachmentTooltipNumbers");
        feature("nearby", "gear", "minecraft:chest")
                .group("point_blank_printer", "printerNearbyStorage", "printerStorageRange")
                .group("tacz_gunsmith_table", "taczWorkbenchNearbyStorage", "taczWorkbenchStorageRange");
        feature("infuser", "gear", "enchantinginfuser:advanced_enchanting_infuser minecraft:lapis_lazuli").master("infuserApothic")
                .group("infusing", "infuserStatCap", "infuserLapisCost", "infuserMoreEnchantments", "infuserCurses");
        feature("mektools", "gear", "mekanism:atomic_disassembler minecraft:netherite_pickaxe").master("mekanismToolsEnchantable");
        feature("raven", "gear", "foxstweaks:raven_bookshelf minecraft:bookshelf")
                .group("how_it_comes_alive",
                        "ravenShelfShuffle", "ravenShelfTitles", "ravenShelfEye", "ravenShelfOrbit", "ravenShelfRunes",
                        "ravenShelfFamiliar", "ravenShelfAwakening", "ravenShelfEndless", "ravenShelfMoods", "ravenShelfSounds",
                        "ravenShelfDistance")
                .group("what_it_may_give",
                        "ravenShelfMaxEterna", "ravenShelfMaxQuanta", "ravenShelfMaxArcana", "ravenShelfTreasure",
                        "ravenShelfStability", "ravenShelfClues");
        feature("source", "gear", "ars_nouveau:source_jar minecraft:dragon_breath")
                .group("feeds_a_sourcelink",
                        "botanyPotsSource", "apotspawnerSource", "hostileNetworksSource", "extraHnnSource",
                        "hostileNeuralIndustrializationSource");
        feature("spawner", "gear", "minecraft:spawner")
                .group("fixes", "apotspawnerOwnXpFluid", "apotspawnerDropMissingItems");

        // ---- World
        feature("copy", "world", "minecraft:crying_obsidian").master("overworldCopy")
                .group("portal",
                        "overworldCopyPortalFrame", "overworldCopyPortalDye", "overworldCopyInstantTeleport",
                        "overworldCopyFlatSurface");
        feature("structures", "world", "minecraft:chiseled_stone_bricks")
                .group("new_chunks", "structureOverlapFix", "structureOverlapMoving");
        feature("fauna", "world", "minecraft:dragon_egg").master("faunaSpawnChecks");
        feature("rumors", "world", "minecraft:map")
                .group("fixes", "tavernsLocateWaitMs", "chickensRadiationKeepLoot");

        // ---- Holograms
        feature("holo", "holo", "foxstweaks:hologram_wand").master("hologramsEnabled")
                .group("on_your_screen", "hologramRenderCap", "hologramsRenderDistanceScale", "hologramScreenFxWithShaders", "hologramFakeLights");
        feature("hololight", "holo", "minecraft:lantern").master("hologramLightsEnabled")
                .group("limits", "hologramLightMaxPerHologram");
        feature("hololimits", "holo", "minecraft:scaffolding")
                .group("in_the_world", "hologramsMaxPerDimension", "hologramsMaxRenderDistance", "hologramsEditRange")
                .group("structures", "hologramStructureMaxDimension", "hologramStructureMaxBlocks", "hologramStructureMaxBytes")
                .group("timeline_pictures_and_music",
                        "hologramTimelineMaxTracks", "hologramTimelineMaxKeys", "hologramImageMaxLayers",
                        "hologramAudioMaxPerValue", "hologramAudioMaxPerHologram");
        feature("uploads", "holo", "minecraft:painting")
                .group("who_and_from_where", "assetUploadEveryone", "hologramAllowExternalUrls")
                .group("size",
                        "assetMaxFileMb", "assetMaxWorldMb", "assetMaxPerPlayer", "assetMaxDimension", "assetMaxFps",
                        "assetMaxSeconds");
        feature("video", "holo", "minecraft:jukebox").master("mediaFfmpegEnabled")
                .group("ffmpeg", "mediaFfmpegPath", "mediaConvertTimeoutSeconds");

        // ---- Screens & HUD
        feature("effects", "screen", "minecraft:potion").master("effectsEnabled").links("effects_look", "effects_hud", "effects")
                .group("on_the_hud",
                        "effectsHudLook", "effectsHudSpot", "effectsHudX", "effectsHudY", "effectsHudScale",
                        "effectsHudInfinite", "effectsHudNever")
                .group("beside_the_inventory", "effectsPanelLook", "effectsPanelInfinite", "effectsPanelNever")
                .group("everywhere", "effectsAnimate", "effectsPinned")
                .group("remembered_by_its_screen",
                        "effectsPanelAnchorX", "effectsPanelAnchorY", "effectsPanelX", "effectsPanelY", "effectsPanelColumns",
                        "effectsPanelExtra", "effectsPanelHeight", "effectsHidden", "effectsPanelHidden");
        feature("search", "screen", "minecraft:spyglass").master("searchAssist")
                .group("help", "searchAssistAutocorrect", "searchAssistContext")
                .group("which_boxes", "searchAssistExtraBoxes", "searchAssistSkipBoxes");
        feature("cards", "screen", "minecraft:redstone_torch").master("perfTabOverlay").links("perf_cards")
                .group("cards", "perfOverlayServerCard", "perfOverlayClientCard", "perfMiniHud")
                .group("place", "perfOverlayPlacement", "perfOverlayOffsetX", "perfOverlayOffsetY", "perfOverlayGuiScale")
                .group("what_the_server_sends", "perfOverlayEnabled", "perfOverlayOpOnly");
        feature("look", "screen", "minecraft:light_blue_stained_glass")
                .group("look", "spawnWardTheme", "guiGlass", "guiGlassBlur", "spawnWardGuiScale");
        feature("emifill", "screen", "minecraft:crafting_table")
                .group("works_in", "ae2EmiQuickFill", "sbEmiFill");
        feature("dh", "screen", "minecraft:grass_block")
                .group("fixes", "distantHorizonsRefresh", "distantHorizonsNoStreaks");
        feature("comfort", "screen", "minecraft:cake")
                .group("switches",
                        "noPauseOnFocusLoss", "allowEmoteWhileMoving", "irisSettingsSearch", "ipnSidebarButtons",
                        "guidemeTooltipFix", "iconPickerCache");

        // ---- Speed
        feature("memory", "speed", "ae2:cell_component_1k minecraft:quartz")
                .group("always", "voxelShapeDedup", "bakedQuadVertexDedup", "staticSpriteMipRelease")
                .group("per_mod", "jeiMemoryFix", "emiShareTagLists", "emiInternPatches", "owoDerivedComponentUnwrap");
        feature("drawfast", "speed", "minecraft:firework_rocket")
                .group("per_mod",
                        "backpackRenderInfoCache", "hatsFieldLookupCache", "grillingSkewerCache", "taczFastModelRender",
                        "transmogInventoryFastPath", "curiosCacheHandlerFix", "gpushiftClassifierCache", "drawerDisplayCulling",
                        "disableFloraLuckParticles");
        feature("tickfast", "speed", "minecraft:piston")
                .group("per_mod", "scrollShelfCache", "faunaRoostCache", "mekmmWindCheck", "architecturyFastEvents");

        // ---- Tools
        feature("workbench", "tools", "minecraft:smithing_table").master("dataWorkbenchEnabled").links("workbench")
                .group("saving", "dataWorkbenchOutput", "dataWorkbenchPermission");
        feature("ticks", "tools", "minecraft:observer").master("entityMonitorEnabled").links("tick_monitor")
                .group("who", "entityMonitorPermission");
        feature("fps", "tools", "minecraft:blaze_powder").master("fpsHighlighterSparkHook").links("fps_report");
        feature("debug", "tools", "minecraft:spider_eye")
                .group("debugging", "debugLogLootRolls");
    }

    /** Which mods a setting needs, when a change works, and whom one in the common file is for. */
    private static void about() {
        needs("Relics", "relics",
                "autoSolveOnPickup", "autoSolveButton", "relicRightClickOpen", "relicAutoLevel", "relicAutoLevelMinXp",
                "relicAutoUnlock", "relicAutoRankup", "relicParticleToggle", "hideRelicWings", "hideRelicPostEffects",
                "hideAllRelicParticles");
        needs("Apotheosis", "apotheosis",
                "affixTooltipPanel", "affixToggleGui", "curiosTooltipWorkaround", "spawnAnchorsApotheosisTier",
                "spawnAnchorsTierPlayerRange");
        needs("Apothic Ascension", "apothic_ascension", "gunDamageScaling", "gunDamageMaxMultiplier", "ascensionCompat");
        needs("Ancient Reforging", "ancientreforging", "ancientReforgingCompat", "ragnarokAncientReforging");
        needs("Apotheosis Modern Ragnarok", "apotheosis_modern_ragnarok", "ragnarokAncientReforging");
        needs("Vic's Point Blank", "pointblank", "printerNearbyStorage", "printerStorageRange");
        needs("TACZ", "tacz",
                "taczWorkbenchNearbyStorage", "taczWorkbenchStorageRange", "ammoBoxReset", "taczFastModelRender",
                "taczAttachmentTooltipNumbers");
        needs("JEI", "jei", "jeiMemoryFix");
        needs("owo-lib", "owo", "owoDerivedComponentUnwrap");
        needs("spark", "spark", "fpsHighlighterSparkHook");
        needs("Kaleidoscope Flora", "kaleidoscope_flora", "disableFloraLuckParticles");
        needs("EZActions", "ezactions", "iconPickerCache");
        needs("EMI", "emi", "emiShareTagLists", "emiInternPatches", "ae2EmiQuickFill", "sbEmiFill");
        needs("Sophisticated Backpacks", "sophisticatedbackpacks", "backpackRenderInfoCache", "sbEmiFill");
        needsMarked("Hats", "hats", "com/astryxion/hats/client/compat/FreshAnimationsHatCompat.class", "hatsFieldLookupCache");
        needs("Kaleidoscope Grilling", "kaleidoscope_grilling", "grillingSkewerCache");
        needs("Scroll Shelf", "scrollshelf", "scrollShelfCache");
        needs("Fauna Engine", "faunaengine", "faunaRoostCache", "faunaSpawnChecks");
        needs("Mekanism-MoreMachine", "mekmm", "mekmmWindCheck");
        needs("Transmog", "transmog", "transmogInventoryFastPath");
        needs("Architectury", "architectury", "architecturyFastEvents");
        needs("Curios Performance Fix", "curiosperformancefix", "curiosCacheHandlerFix");
        needs("GPUShift", "gpushift", "gpushiftClassifierCache");
        needs("AE2", "ae2",
                "ae2EmiQuickFill", "ritualAutocrafting", "searchAssistContext", "universalAccelerationCards",
                "universalAccelerationCardsSkip", "craftingTimes", "ae2VariantCustomTags", "tagPatternWidth", "tagPatternRows",
                "ritualEffects", "ritualStyle", "ritualStuckWarning", "ritualOutputPreview", "ritualRefusalMarks",
                "ritualFinishBurst", "ritualFinishSound", "ritualFinishSoundVolume", "magnetAeNeedsRange",
                "tagPatternMaxRecipes", "wiresAutocraft");
        needs("Functional Storage", "functionalstorage", "drawerDisplayCulling");
        needs("GuideME", "guideme", "guidemeTooltipFix");
        needs("Distant Horizons", "distanthorizons", "distantHorizonsRefresh", "distantHorizonsNoStreaks");
        needs("Curios", "curios", "curiosTooltipWorkaround", "temporalPouchCurio", "magnetWorksInInventory");
        needs("Emotecraft", "emotecraft", "allowEmoteWhileMoving");
        needs("Shrink", "shrink", "shrinkHotkey");
        needs("Gadgets Against Grind", "gag", "temporalPouchCurio");
        needs("Ars Nouveau", "ars_nouveau",
                "botanyPotsSource", "apotspawnerSource", "hostileNetworksSource", "extraHnnSource",
                "hostileNeuralIndustrializationSource", "wiresBasic.wireSource", "wiresIron.wireSource", "wiresGold.wireSource",
                "wiresDiamond.wireSource", "wiresNetherite.wireSource");
        needs("Botany Pots", "botanypots", "botanyPotsSource");
        needs("ApotSpawner", "apotspawner", "apotspawnerSource", "apotspawnerOwnXpFluid", "apotspawnerDropMissingItems");
        needsMarked("Taverns & Adventurers", "adventurersguild",
                "com/theeclipsedspire/adventurersguild/expedition/RumorService.class", "tavernsLocateWaitMs");
        needs("Hostile Neural Networks", "hostilenetworks", "hostileNetworksSource");
        needs("ExtraHNN", "extrahnn", "extraHnnSource");
        needs("Hostile Neural Industrialization", "hostile_neural_industrialization", "hostileNeuralIndustrializationSource");
        needs("Modern Chickens", "chickens", "chickensRadiationKeepLoot");
        needs("Mekanism", "mekanism",
                "chickensRadiationKeepLoot", "mekanismToolsEnchantable", "wiresBasic.wireChemicals", "wiresIron.wireChemicals",
                "wiresGold.wireChemicals", "wiresDiamond.wireChemicals", "wiresNetherite.wireChemicals");
        needs("Iris", "iris", "irisSettingsSearch", "hologramScreenFxWithShaders");
        needs("Inventory Profiles Next", "inventoryprofilesnext", "ipnSidebarButtons");
        needs("FTB Library", "ftblibrary", "ipnSidebarButtons");
        needs("ExtendedAE", "extendedae", "tagBusEditor");
        needs("ExtendedAE Plus", "extendedae_plus", "superMachineCards", "superMachineCardsSkip");
        needs("AdvancedAE", "advanced_ae", "quantumCrafterCraftingCard");
        needs("InsaneAE", "insaneae", "insaneAeBoostClasses");
        needs("Create", "create", "largeToolboxRows");
        needs("Logistics Networks", "logisticsnetworks", "lnetFoxsUi");
        needs("Apothic Enchanting", "apothic_enchanting",
                "ravenShelfShuffle", "ravenShelfTitles", "ravenShelfEye", "ravenShelfOrbit", "ravenShelfRunes",
                "ravenShelfFamiliar", "ravenShelfAwakening", "ravenShelfEndless", "ravenShelfMoods", "ravenShelfSounds",
                "ravenShelfDistance", "infuserApothic", "infuserStatCap", "infuserLapisCost", "infuserMoreEnchantments",
                "infuserCurses", "ravenShelfMaxEterna", "ravenShelfMaxQuanta", "ravenShelfMaxArcana", "ravenShelfTreasure",
                "ravenShelfStability", "ravenShelfClues");
        needs("TorchMaster", "torchmaster", "spawnWardMaxRange");
        needs("Enchanting Infuser", "enchantinginfuser",
                "infuserApothic", "infuserStatCap", "infuserLapisCost", "infuserMoreEnchantments", "infuserCurses");
        when(When.GAME,
                "voxelShapeDedup", "superMachineCards", "superMachineCardsSkip",
                "universalAccelerationCards", "universalAccelerationCardsSkip", "quantumCrafterCraftingCard",
                "insaneAeBoostClasses");
        when(When.WORLD,
                "ascensionCompat", "ancientReforgingCompat", "ragnarokAncientReforging", "overworldCopy", "structureOverlapFix",
                "structureOverlapMoving", "jeiMemoryFix", "ae2VariantCustomTags");
        when(When.EMI,
                "emiShareTagLists", "emiInternPatches");
        when(When.RESOURCES,
                "bakedQuadVertexDedup", "staticSpriteMipRelease", "taczFastModelRender");
        scope(Scope.YOU,
                "autoSolveButton", "relicRightClickOpen", "relicParticleToggle", "hideRelicWings", "hideRelicPostEffects",
                "hideAllRelicParticles", "affixTooltipPanel", "jeiMemoryFix", "bakedQuadVertexDedup", "staticSpriteMipRelease",
                "perfTabOverlay", "perfMiniHud", "perfOverlayPlacement", "perfOverlayGuiScale", "perfOverlayOffsetX",
                "perfOverlayOffsetY", "perfOverlayServerCard", "perfOverlayClientCard", "fpsHighlighterSparkHook",
                "iconPickerCache", "emiShareTagLists", "emiInternPatches", "backpackRenderInfoCache", "hatsFieldLookupCache",
                "grillingSkewerCache", "taczFastModelRender", "transmogInventoryFastPath", "curiosCacheHandlerFix",
                "gpushiftClassifierCache", "ae2EmiQuickFill", "drawerDisplayCulling", "guidemeTooltipFix",
                "distantHorizonsRefresh", "distantHorizonsNoStreaks", "curiosTooltipWorkaround", "taczAttachmentTooltipNumbers",
                "allowEmoteWhileMoving", "sbEmiFill", "irisSettingsSearch", "searchAssist", "searchAssistAutocorrect",
                "searchAssistContext", "searchAssistExtraBoxes", "searchAssistSkipBoxes", "ipnSidebarButtons", "tagBusEditor",
                "noPauseOnFocusLoss", "hologramRenderCap", "hologramsRenderDistanceScale", "hologramScreenFxWithShaders",
                "hologramFakeLights");
        scope(Scope.WORLD,
                "autoSolveOnPickup", "relicAutoLevelMinXp", "relicAutoUnlock", "relicAutoRankup", "overworldCopy",
                "structureOverlapFix", "structureOverlapMoving", "enchantToggleBlacklist", "gunDamageScaling",
                "gunDamageMaxMultiplier", "ascensionCompat", "ancientReforgingCompat", "ragnarokAncientReforging",
                "printerNearbyStorage", "printerStorageRange", "taczWorkbenchNearbyStorage", "taczWorkbenchStorageRange",
                "ammoBoxReset", "disableFloraLuckParticles", "scrollShelfCache", "faunaRoostCache", "mekmmWindCheck",
                "ritualAutocrafting", "faunaSpawnChecks", "botanyPotsSource", "apotspawnerSource", "apotspawnerOwnXpFluid",
                "apotspawnerDropMissingItems", "tavernsLocateWaitMs", "hostileNetworksSource", "extraHnnSource",
                "hostileNeuralIndustrializationSource", "chickensRadiationKeepLoot", "superMachineCards",
                "superMachineCardsSkip", "universalAccelerationCards", "universalAccelerationCardsSkip", "insaneAeBoostClasses",
                "debugLogLootRolls", "ae2VariantCustomTags");
        scope(Scope.BOTH,
                "relicAutoLevel", "affixToggleGui", "enchantToggle", "voxelShapeDedup", "owoDerivedComponentUnwrap",
                "architecturyFastEvents", "shrinkHotkey", "temporalPouchCurio", "quantumCrafterCraftingCard", "craftingTimes",
                "mekanismToolsEnchantable", "attributeDial");
    }
}
