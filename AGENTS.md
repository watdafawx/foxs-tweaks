# AGENTS.md

Guidance for AI agents working in this repository.

## Feature docs: read the one you need

This file holds what every change needs: what the mod is, the build, the rig rules, the optional-dependency
invariant, conventions. Each feature's details live in its own file under `docs/agents/`. **Before changing
or testing code under a path below, read that row's doc.** Skip the others: they cost context and say nothing
about your task. A change that spans features reads each doc it touches. New feature = new row + new doc;
keep feature detail out of this file.

| Feature | Main paths | Doc |
|---|---|---|
| AE2 upgrade cards (universal acceleration cards, ae2helpers import card) | `compat/AccelCards`, `compat/Ae2HelpersImports`, `mixin/Ae2HelpersCard*`, `mixin/Ae2ProviderCard*`, `mixin/InsaneAeBulk*`, `compat/Omni*`, `mixin/OmniUpgrades*`, `mixin/NeoEco*`, `dev/AccelCheck`, `dev/AccelAllCheck`, `client/dev/AccelGuiCheck` | [ae2-cards.md](docs/agents/ae2-cards.md) |
| Apotheosis tooltip panel, enchant/affix toggles, rarity patches, gun damage | `client/AffixTooltipHandler`, `client/ToggleScreen`, `enchant/`, `apotheosis/`, `compat/Apothic*`, `client/compat/Apothic*` | [apotheosis.md](docs/agents/apotheosis.md) |
| Relics research solver (auto-level: see item 1 below) | `relics/` | [relics.md](docs/agents/relics.md) |
| Nearby-storage crafting (Point Blank printer, TACZ gunsmith, AE2) | `storage/`, `pointblank/`, `tacz/Workbench*`, `tacz/NearbyBacked*`, `mixin/PointBlank*`, `mixin/Printer*`, `mixin/GunSmithTable*` | [storage.md](docs/agents/storage.md) |
| TACZ ammo box, attachment numbers, model fast path | `tacz/AmmoBoxResetHandler`, `mixin/Tacz*`, `client/compat/TaczBedrockQuads` | [tacz.md](docs/agents/tacz.md) |
| Small client patches (EZActions, GuideME, Sophisticated render cache, Hats, Iris search, TrashSlot, Functional Storage drawer culling, Distant Horizons refresh and streak fix, Ad Astra radio end of stream, JEI memory) | `client/DhRefreshQueue`, `client/compat/DistantHorizons*`, `mixin/AdAstraRadio*`, `client/compat/Jei*`, `mixin/Jei*`, `mixin/MineColonies*`, `mixin/*Dh*`, `mixin/IconPicker*`, `mixin/GuideMe*`, `mixin/BackpackRenderInfo*`, `mixin/Hats*`, `client/compat/Iris*`, `mixin/Iris*`, `mixin/TrashSlot*`, `client/compat/DrawerDisplayCulling`, `mixin/FunctionalStorage*` | [client-tweaks.md](docs/agents/client-tweaks.md) |
| Server/perf patches (Scroll Shelf, Fauna, mekmm, Grilling, Transmog, Architectury, Curios cache, GPUShift, Lootr vs Chickens, Taverns rumor, ExtendedAE Plus super machine cards + InsaneAE boost) | `compat/ScrollShelf*`, `compat/FaunaRoost*`, `compat/Mekmm*`, `mixin/Grilling*`, `mixin/SkewerRecipes*`, `mixin/Transmog*`, `mixin/Architectury*`, `mixin/CuriosCache*`, `mixin/GpuShift*`, `mixin/Chickens*`, `mixin/LootRoll*`, `mixin/AdventurersGuild*`, `compat/SuperMachineCards`, `compat/InsaneAeBoost`, `mixin/InsaneAe*` | [server-perf.md](docs/agents/server-perf.md) |
| Structure overlap fix (structures do not generate into each other, seed-only priority, optional moving) | `structures/`, `mixin/StructureOverlap*`, `dev/StructureOverlapCheck` | [structure-overlap.md](docs/agents/structure-overlap.md) |
| TorchMaster (and other spawn blockers) vs Fauna Engine creatures (Book of Dragons) | `compat/FaunaSpawnCheck`, `mixin/FaunaSpawnerSpawnCheck*`, `mixin/TorchmasterFaunaList*`, `dev/FaunaTorchCheck` | [fauna-spawns.md](docs/agents/fauna-spawns.md) |
| Spawn Ward (a Mega Torch + Dread Lamp block over a player-chosen box) | `spawnward/`, `client/SpawnWard*`, `client/dev/SpawnWard*Check` | [spawn-ward.md](docs/agents/spawn-ward.md) (GUI look: [gui-kit.md](docs/agents/gui-kit.md)) |
| Rain Shield (a block that stops rain, snow and optionally lightning over a chosen box; shares the Spawn Ward's screen) | `spawnward/Rain*`, `mixin/*RainShield*`, `client/RainShieldClient`, `client/dev/RainShieldShot`, `dev/RainShieldCheck` | [rain-shield.md](docs/agents/rain-shield.md) (+ [spawn-ward.md](docs/agents/spawn-ward.md)) |
| Shrink hotkey | `shrink/`, `client/ShrinkKeyHandler`, `mixin/Shrink*` | [shrink.md](docs/agents/shrink.md) |
| EMI patches (EMI Slim, Sophisticated recipes, AE2 quick fill) | `emi/`, `mixin/EmiSlim*`, `client/compat/SbEmiFill`, `mixin/SbEmi*`, `mixin/Ae2EmiQuickFill*`, `mixin/EmiCraftables*` | [emi.md](docs/agents/emi.md) |
| FPS hotspots, Tab perf cards | `client/perf/`, `perf/`, `client/PerfOverlay*` | [perf-overlay.md](docs/agents/perf-overlay.md) |
| Mob & Chunk Loader, Apotheosis tiers | `anchor/`, `compat/ApothicAnchorTier`, `compat/ApothicHookProbe`, `mixin/*Anchor*`, `mixin/Apoth*Tier*` | [anchor.md](docs/agents/anchor.md) |
| Holograms: data, renderer, effects, parts, structures, timeline data, assets, video, images, entity life | `hologram/`, `media/`, `client/Hologram{Client,Renderer,Entities,BlockEntities,Structure*,Timeline*,EntityLife}`, `client/asset/` | [holograms.md](docs/agents/holograms.md) |
| Holograms: the Creator editor (UI, timeline strip, picker, grab, editor scale) | `client/HologramCreatorScreen`, `client/HologramScreen`, `client/HologramPickerScreen`, `client/HologramGrab`, `client/HologramAssetScreen`, `client/HologramTrimScreen`, `client/HologramEditorScale` | [hologram-creator.md](docs/agents/hologram-creator.md) (+ [holograms.md](docs/agents/holograms.md)) |
| Holograms: text layers, looks, fonts | `hologram/HologramText*`, `hologram/HologramLookStore`, `client/HologramText*`, `client/HologramFonts`, `client/HologramMcFont`, `client/HologramLooks` | [hologram-text.md](docs/agents/hologram-text.md) |
| Holograms: generated (FX/circle/pixel), screen effects (lens/ripple/haze), music-reactive, 3D models | `client/HologramProcedural`, `client/HologramPixel`, `hologram/HologramLens`, `client/HologramScreenFx`, `client/audio/`, `hologram/HologramAudioMod`, `hologram/model/`, `client/HologramModels`, `client/HologramFreeze`, `client/HologramBlockBaker`, jar import (`client/asset/{HologramJarImport,GameAssetSource}`) | [hologram-media.md](docs/agents/hologram-media.md) |
| Hologram light: invisible Light part, "Emits light" on any part, normal (real light blocks) and fake (client glow) | `hologram/HologramLight*`, `client/HologramLightFx` | [hologram-light.md](docs/agents/hologram-light.md) |
| Search box assist | `client/search/`, `mixin/EditBoxSearchAssist*` | [search-assist.md](docs/agents/search-assist.md) |
| GAG Temporal Pouch curio | `gag/`, `client/TemporalPouchKeyHandler` | [gag-pouch.md](docs/agents/gag-pouch.md) |
| Ars Nouveau source from pots, spawners, HNN | `ars/`, `mixin/BotanyPots*`, `mixin/ApotSpawnerKill*`, `mixin/SimChamber*`, `mixin/ExtraHnn*`, `mixin/HniSim*` | [ars.md](docs/agents/ars.md) |
| ApotSpawner XP fluid, missing items | `mixin/ApotSpawnerXpFluid*`, `mixin/ApotSpawnerMissingItems*` | [apotspawner.md](docs/agents/apotspawner.md) |
| Data Workbench | `datawb/`, `client/DataWorkbench*`, `client/Workbench{Look,ItemGrid,Context,NavButton}` | [data-workbench.md](docs/agents/data-workbench.md) |
| Data Workbench: plug-in tabs (Loot, Trades, Tooltips) | `datawb/feature/`, `client/datawb/` | [workbench-loot.md](docs/agents/workbench-loot.md), [workbench-trades.md](docs/agents/workbench-trades.md), [workbench-tooltips.md](docs/agents/workbench-tooltips.md) |
| Data Workbench: visual recipe editor, removal rules | `client/datawb/{Recipe*,ItemPicker*,Studio*}`, `datawb/Recipe{Slots,Rules}`, `client/compat/RecipeStudioJei` | [workbench-recipes.md](docs/agents/workbench-recipes.md) |
| Variant Crafter (AE2 machine: block variants as autocrafting patterns), no doc yet | `ae2variant/` | read the class comments |
| Item Magnet (charm slot; filters, AE2, void, no-go zones, Magnetar block) | `magnet/`, `client/Magnet*`, `client/compat/{MagnetTrashSlot,FtbSidebarHide}`, `client/{FilterPanel,OutputsPanel,ItemButton,TextButton,AreaEditor,ZoneAdjuster,Stepper}`, `dev/Magnet*`, `client/dev/Magnet*`, `tools/magnet-gif.py`, `tools/filter-icons/` | [magnet.md](docs/agents/magnet.md) |
| Attribute Dial | `attribute/`, `client/AttributeDial*` | [attribute-dial.md](docs/agents/attribute-dial.md) |
| Tick Monitor (Overview, Entities, Block Entities, Chunks, Locate/Tp highlight, Kill) | `entitymon/`, `mixin/ServerLevelEntityTime*`, `mixin/LevelBlockEntityTime*`, `client/EntityMonitor*`, `client/TickMonitorHighlight`, `client/dev/TickMonitorCheck` | [entity-monitor.md](docs/agents/entity-monitor.md) |
| Large Toolbox (copy of Create's Toolbox: 16 compartments, circle/rows views, lid animation, hotbar equip wheel) | `toolbox/`, `client/toolbox/`, `client/dev/LargeToolboxCheck` | [large-toolbox.md](docs/agents/large-toolbox.md) |
| Tag bus editor (ExtendedAE Tag Storage/Export Bus) | `client/tagbus/`, `mixin/ExtendedAeTagBusScreenMixin`, `client/compat/TagBus*`, `client/WorkbenchUi` | [tag-bus-editor.md](docs/agents/tag-bus-editor.md) |
| Tag Card (AE2 upgrade card: filter by tags, wheel on the filter slots) | `tagcard/`, `tag/`, `mixin/Ae2TagCard*`, `client/tagbus/TagCard*`, `client/dev/TagCardCheck` | [tag-card.md](docs/agents/tag-card.md) |
| Wires: Fox's own nodes on blocks in named networks (shared with members, an FTB team or everyone; linkable), boxes/groups and wires on a chart, its own engine for items, fluids, power, Mekanism chemicals, Ars Source and redstone signals, speed upgrades, AE2 (linked Wire Tool, autocrafting), wiring in the world with the Wire Tool | `wires/`, `client/wires/`, `mixin/SignalGetterWire*`, `mixin/RedStoneWireBlock*`, `dev/Wire*Check`, `dev/MeWorkshop`, `dev/ScriptedPlayer`, `client/dev/Wires{Shot,Guest,MeShot}`, `client/dev/Wire{World,Lines}Shot` | [wires.md](docs/agents/wires.md) (planned conditions and gates: [wires-logic.md](docs/agents/wires-logic.md)) |
| Logistics Networks: flow picture, node screen line | `lnet/`, `client/lnet/`, `client/dev/LnetCheck` | [logistics-networks.md](docs/agents/logistics-networks.md) |
| Tag Pattern (one AE2 encoded pattern that stands for every item of a tag) | `tagpattern/`, `client/tagpattern/`, `mixin/TagPatternProvider*`, `client/dev/TagPatternCheck` | [tag-pattern.md](docs/agents/tag-pattern.md) |
| Crafting times (AE2 plan and status screens: time per item, what is held up, outlines of pattern providers; no mixins on purpose) | `crafttime/`, `client/crafttime/`, `client/compat/CraftTimes*`, `dev/CraftTimesCheck`, `client/dev/CraftTimesShot` | [crafting-times.md](docs/agents/crafting-times.md) |
| Quantum Crafter (AdvancedAE) with AE2's Crafting Card: orders missing ingredients, status per pattern | `quantum/`, `client/quantum/`, `mixin/QuantumCrafter*`, `dev/QuantumCrafterCheck`, `client/dev/QuantumCrafterUiCheck` | [quantum-crafter.md](docs/agents/quantum-crafter.md) |
| Ritual autocrafting (AE2 pattern providers craft on the altars and ritual machines of 15 mods) | `ritual/`, `mixin/RitualBatchMixin`, `mixin/HephaestusForgeUpdateMixin`, `dev/RitualCheck`, `dev/ritual/`, `client/dev/Ritual*Shot` | [ritual-autocrafting.md](docs/agents/ritual-autocrafting.md) |
| Enchanting Infuser x Apothic Enchanting (infusion mode, stat sliders, JEI/EMI fill), Mekanism tools enchantable | `infuser/`, `compat/InfuserApoth*`, `client/infuser/`, `client/compat/Infuser*`, `mixin/Infuser*`, `mixin/MekanismEnchantable*`, `client/dev/InfuserCheck*` | [infuser-apothic.md](docs/agents/infuser-apothic.md) |
| Bookshelf of the Raven (one adjustable Apothic bookshelf with its effects) | `raven/`, `client/raven/`, `client/dev/RavenShelf*`, `tools/raven-shelf/` | [raven-shelf.md](docs/agents/raven-shelf.md) |
| Settings screen (Fox's own config screen: catalogue of every config value, search, HUD position picker) | `client/settings/`, `client/ConfigScreenKeys`, `dev/SettingsCheck`, `client/dev/SettingsShot` | [settings-screen.md](docs/agents/settings-screen.md) |
| Effects (status effects as a ring and countdowns, on the HUD and beside inventories) | `client/effects/`, `client/FoxConfigSection`, `client/compat/Effects*`, `client/compat/FtbMinimapArea`, `client/dev/EffectsCheck*` | [effects.md](docs/agents/effects.md) |
| Checks without a window (server behaviour on FOX), how to move one | `dev/{ServerSteps,ScriptedPlayer,CheckReport}`, `headlessChecks` in `build.gradle` | [headless-checks.md](docs/agents/headless-checks.md) |
| Live reload and mocks: any screen, a new design included, in an open client on rig that shows every save | `tools/live*`, `client/dev/Live*`, `client/dev/ExampleMock` | [live-reload.md](docs/agents/live-reload.md) |

Features not in the table (overworld copy, IPN sidebar, settings screen, stale mixin guard, Bedrock Ores fix) are
fully described in this file.

## What this is

A NeoForge **1.21.1** mod (`foxstweaks`, "Fox's Tweaks") that is really a bundle of unrelated
quality-of-life features sharing a jar, among them:

1. **Relics integration** — auto-completes the constellation "star puzzle" research, both on pickup
   and via a button on the research screen.
   Also: right-click / key opens a relic's research screen (`relics/client/RelicQuickOpenHandler`);
   auto-level, rank-up, min XP and ability unlock run server-side in `relics/AutoLevelHandler` (marked abilities
   and mode live in the `auto_level` data component, an `AutoLevelSetting`: id list, round-robin flag, cursor; the old
   single-id `auto_level_ability` is still read as a one-ability list. Mode "in order" finishes the first ability before
   the next, "round robin" gives one upgrade each in turn. Rank-up waits until every marked ability is done. Left click
   on the star (above Relics' button column; its corner shows the turn number or a loop) marks/unmarks, right or Shift click cycles the mode; payload channel version "2"), set by `AutoLevelPayload` from `AutoLevelWidget` on the
   ability screen). **Relics API generations:** we compile against the old one (ability upgrades, `LockData`); Relics
   0.12.14+ removed both, so `relics/RelicsCompat.UPGRADES` gates every old-API call (auto-level, rank-up, the star widget,
   `choose`) and the new unlock (`mayUnlock` + `ResearchData#setLockOpen`) is reflective. Any new call into a Relics type must
   be checked against the 0.12.14 jar (`javap`) or gated the same way. Dev check: `build.bat runRelicsShot` (game dir `run-relics/`, needs relics, curios, OctoLib,
   architectury jars) writes `foxstweaks-relics-check.txt`.
   **Overworld copy** (`dimension/`, `mixin/NetherPortalBlockMixin`): datapack dimension `foxstweaks:overworld_copy`
   (gated by the `foxstweaks:overworld_copy` load condition, i.e. the `overworldCopy` config). Portals are vanilla
   nether_portal blocks in a frame of the configured block; a portal block is "ours" exactly when a complete
   `CopyShape` surrounds it, and the mixin then keeps it alive, sends it to the other overworld and zeroes the wait.
   Dye colours live in `PortalColors` (SavedData) and reach clients through `PortalColorsPayload`; the tint is a
   block colour handler on vanilla's portal block plus our model/texture override. Dev check:
   `build.bat runPortalShot` writes `run-portal/foxstweaks-portal-check.txt`.
   The frame, instant, flat and dye keys live in `ServerConfig` (SERVER type, `<world>/serverconfig/foxstweaks-server.toml`,
   synced to clients); `overworldCopy` stays in COMMON `Config` because the datapack condition reads it before any world
   loads. `OverworldCopyCommand`: `/foxstweaks portal frame [set|add|remove|reset]` writes the server config;
   `/foxstweaks portal regenerate [cancel]` (op 4, refused while a player is in the copy) drops a marker file, and
   `ServerAboutToStartEvent` deletes the copy's `dimensions/foxstweaks/overworld_copy` folder on the next start (live
   deletion is impossible: the region files are open). The portals themselves are verified by
   `build.bat runPortalShot` (`run-portal/foxstweaks-portal-check.txt`, all PASS: frame, dye, both ways,
   vanilla frames untouched, instant teleport, flat pad); `/foxstweaks portal regenerate` has not been
   exercised in game.
2. **Apotheosis integration** — a second tooltip panel, shown while a key is held, listing an item's
   affixes, attributes and gem sockets without touching the main tooltip.
3. **Apotheosis affix toggles** — a hotkey opens the held item's own tooltip as a clickable overlay
   (any item, not just the few Apotheosis itself lets you toggle); click an affix line to disable or
   re-enable it.
4. **Apotheosis rarity compat** — server-side data patches that make third-party affix packs work
   with Apothic Ascension's rarities, and Ragnarok's gun affixes work with Ancient Reforging.
5. **Gun damage scaling** — server-side; guns of Apothic Ascension rarities deal more damage.
6. **Point Blank printer storage** — server-side (+ client for the Craft button); the weapon printer
   can pull ingredients from nearby chests and AE2.
7. **TACZ gunsmith table storage** — server-side; every gun pack's own workbench can do the same.
8. **TACZ ammo box reset** — server-side; clears a creative ammo box's locked-in ammo type.
9. **EZActions icon picker cache** — client-side mixin that makes its icon picker open fast.
10. **Ars Nouveau source from simulations** — server-side; Botany Pots harvests feed Agronomic
    Sourcelinks; ApotSpawner kills and Hostile Neural Networks (plus ExtraHNN / HNI) simulations feed
    Vitalic ones.
11. **GAG Temporal Pouch curio** — a Curios slot for Gadgets Against Grind's Temporal Pouch, which keeps
    filling there, plus a hotkey that uses it on the looked-at block.
12. **Stale mixin guard** — `mixinguard/StaleMixinCanceller` switches off *other* mods' mixins that
    call a class the mod they patch has since deleted (e.g. ExtendedAE Plus's JEI bookmark mixin after
    JEI 19.64 removed `CombinedInputHandler`). Without it the target class fails to load and the parent
    mod breaks. Logs `Disabled mixin ...` per cancel. Runs through MixinSquared, bundled jar-in-jar.
13. **Bedrock Ores thread fix** — server-side; `mixin/BedrockOresCleanupMixin` hands Bedrock Ores'
    unconfigured-ore cleanup queueing to the server thread. Distant Horizons' server-side world gen
    adds bedrock ores from its own threads, which corrupted the queue and crashed the server tick
    ("pos is null" in `UnconfiguredOreCleanup.isLoaded`).
14. **IPN buttons in FTB's sidebar** — client-side; `client/compat/IpnSidebar` adds Inventory Profiles
    Next editor + settings buttons to FTB Library's sidebar via plain sidebar JSON
    (`assets/foxstweaks/sidebar_buttons/`) whose click is FTB's `static_method:` action. Shift/Ctrl/Alt+click
    on the editor toggles IPN ignore (screen / container) or player-side-only, saved the way IPN's own
    editor saves (`client/compat/IpnBridge`, the only class importing IPN). Needs FTB Library *and* IPN.
    Dev testing: `build.bat runClientLite` (game dir `run-lite/`, 1 GB heap) with just IPN, libIPN,
    Kotlin for Forge, FTB Library and Architectury in `run-lite/mods`. IPN 2.2.5 crashes on a near-empty
    mod list (cyclic static init, `Features.ENABLE_PROFILES$delegate` null); `IpnSidebar#devInitOrder`
    works around it in dev runs only.
    IPN's own editor/settings widgets are hidden while FTB draws ours (`mixin/IpnOwnButtonsMixin`: IPN sets their
    visibility from its config every frame). Dev check: `build.bat runIpnCheck` (`run-ipn/`, the same mods plus shaders).
    **owo-lib screens (Accessories' default `AccessoriesExperimentalScreen`)** broke the whole FTB sidebar:
    owo's UI adapter spans the screen, so it wins vanilla's release lookup (`getChildAt`) and FTB, which fires
    clicks on release, never sees them (`client/compat/FtbSidebarRelease` forwards the release); and the
    tooltip text got clipped by owo's scissors at the next `flush()` (`mixin/FtbSidebarTooltipFlushMixin`
    flushes as the sidebar finishes). Test with Accessories + owo-lib added to `run-lite/mods`.
15. **TACZ model fast path** — client-side; `mixin/TaczBedrockCubeMixin` + `client/compat/TaczBedrockQuads`
    draw TACZ's gun/attachment/ammo model cubes from a flat copy without zero-area quads. Replaces our
    TACZ fork's `perf` branch (its NBT half went upstream). See
    [TACZ model fast path](docs/agents/tacz.md#tacz-model-fast-path-mixintaczbedrockcubemixin-clientcompattaczbedrockquads).
16. **EMI Slim** — client-side; `emi/*` + `mixin/EmiSlim*Mixin` cut EMI's duplicated item data (shared
    tag stack lists, interned component patches). Merged in from the standalone EMI Slim mod (0.1.1). See
    [EMI Slim](docs/agents/emi.md#emi-slim-emi-mixinemislimmixin).
17. **Kaleidoscope Grilling skewer cache** — `mixin/GrillingDataManagerMixin`, `mixin/SkewerRecipesMixin`
    (+ `GrillingDataManagerInvoker`) stop Grilling rebuilding its skewer recipe list for every item drawn. See
    [Kaleidoscope Grilling skewer cache](docs/agents/server-perf.md#kaleidoscope-grilling-skewer-cache-mixingrillingdatamanagermixin-mixinskewerrecipesmixin).
18. **Shrink hotkey** — `shrink/ShrinkNetwork` + `client/ShrinkKeyHandler`: a key shrinks the looked-at mob/player or
    yourself with a Shrink Shrinking Device from anywhere (inventory, Curios); Shift + key sets its scale. See [Shrink hotkey](docs/agents/shrink.md#shrink-hotkey-shrinkshrinknetwork-clientshrinkkeyhandler).
19. **Settings screen** — `client/ConfigScreenKeys`, `client/settings/*`: Fox's own config screen, from the Mods list and a key, with
    NeoForge's generated one behind its cog menu. **Every new config value also needs a line in `SettingsCatalogue`** (`runSettingsCheck`
    fails otherwise); see [Settings screen](docs/agents/settings-screen.md). What follows is about the generated screen and the files.
    **Every new config key needs a `foxstweaks.configuration.<key>` label in `en_us.json`**, or the screen shows the
    raw key. Tooltips fall back to the value's `.comment(...)`.
    **Both config files are grouped into sections** (`BUILDER.push(...)` in `push`/`pop` static initializers), which
    NeoForge renders as one "Edit" row per section instead of a flat list: common = relics, world, apotheosis,
    storage, performance, integrations, misc, holograms; server = portal, performance, spawnAnchors, spawnWard, holograms, media, assets, infuser, ravenShelf. Each section name needs
    its own `foxstweaks.configuration.<section>` label too. Moving a key into a section **changes its path in the
    toml**, so values written before that move are ignored and fall back to defaults - say so in the CHANGELOG.
    Dev check: `build.bat runConfigCheck` (game dir `run-config/`, no extra mods) reads the specs to assert the
    sections and that every section/key label resolves, opens the real screen, and screenshots it. NeoForge's
    config rows are list entries, not screen children, so a check cannot click into a section without widening
    `OptionsSubScreen#list`; assert on the spec instead.
20. **Iris shader settings search** — client-side; `client/compat/IrisSettingsSearch` + two Iris mixins put a search
    box under Iris' shader pack settings. See [Iris settings search](docs/agents/client-tweaks.md#iris-shader-settings-search-clientcompatirissettingssearch).
21. **Sophisticated Backpacks recipes in EMI** — client-side; `client/compat/SbEmiFill` + two string-targeted EMI
    mixins make EMI's "+" fill Sophisticated Core's split crafting recipes. See
    [Sophisticated recipes in EMI](docs/agents/emi.md#sophisticated-recipes-in-emi-clientcompatsbemifill).
22. **TrashSlot on slotless menus** — client-side; `mixin/TrashSlotGuiHandlerMixin` stops TrashSlot drawing its slot on
    container screens whose menu has no slots (Waystones' settings screens), which crashed GuiTween's render hook.
23. **Search box assist** — client-side; `mixin/EditBoxSearchAssistMixin` + `client/search/*` give every search box
    grey autocomplete and a "Did you mean" line. See [Search box assist](docs/agents/search-assist.md#search-box-assist-clientsearch-mixineditboxsearchassistmixin).
24. **Mob & Chunk Loader** — server-side; the craftable anchor dummy plus `/foxstweaks anchor add|remove|list|tp`
    force-load a chunk square, run random ticks (Dreadful Dirt, crops), activate spawners and stop mobs despawning.
    It can also carry its owner's Apotheosis world tier. See
    [Mob & Chunk Loader and Apotheosis tiers](docs/agents/anchor.md).
25. **Holograms** — the craftable *Hologram Wand* projects a block into the world as decoration: no collision, no
    light, no ticking. The editor exposes the block's own blockstate properties, so every variant is reachable,
    plus scale/rotation/spin/hover/glow/render distance. See
    [Holograms](docs/agents/holograms.md).
26. **Music-reactive holograms** — client-side analysis, server-capped data; `client/audio/*` + `hologram/HologramAudioMod`.
    Hologram values follow jukebox, music or (opt-in) system audio levels. See
    [Music-reactive holograms](docs/agents/hologram-media.md#music-reactive-holograms-clientaudio-hologramhologramaudiomod).
27. **3D model holograms** - `HologramLayer.Kind.MODEL`; `.glb`/`.gltf`/`.bbmodel` go through the asset pipeline as
    mode 3 and are stored as one canonical FTM1 blob. Models can also be taken out of an uninstalled mod jar, or frozen
    from a placed block. See [3D model layers](docs/agents/hologram-media.md#3d-model-layers-hologrammodel-hologrammodelsettings-clienthologrammodels).

28. **Attribute Dial** - `attribute/AttributeDial`, `attribute/AttributeDialNetwork`, `client/AttributeDialScreen`,
    `client/AttributeDialClient`. A screen (inventory button or the `open_attribute_dial` key) that turns any of the
    player's own attributes down from what gear gives to its vanilla default. See [Attribute Dial](docs/agents/attribute-dial.md).

29. **Generated hologram layers** - `HologramLayer.Kind.FX` (maths particles), `CIRCLE` (procedural magic circle) and `PIXEL`
    (baked PixelFX sprite sheets). See [Generated layers](docs/agents/hologram-media.md#generated-layers-clienthologramprocedural-clienthologrampixel).

30. **Text holograms** - `HologramLayer.Kind.TEXT`: signs, neon, billboards, tickers, LED boards. See
    [Text layers](docs/agents/hologram-text.md#text-layers-hologramhologramtext-clienthologramtextrenderer).

31. **Data Workbench** - `datawb/*`, `client/DataWorkbench{Screen,KeyHandler}`: a screen (key `open_data_workbench`, or
    `/foxstweaks workbench [item]`) that inspects an item (tags, block tags, recipes using/making it, Botany Pots crop and
    soil status), edits its Botany Pots crop, lists and fixes seeds/plants with no pot crop (Missing tab), and browses/edits recipes (what scripts and datapacks changed, added or
    removed), lists broken recipe files with suggested fixes (Broken tab), writing KubeJS (default) or datapack files and reloading (or, with Auto off, reminding to /reload). It also edits
    loot tables, villager trades and item tooltips, and has a visual recipe editor and removal rules. See
    [Data Workbench](docs/agents/data-workbench.md#data-workbench-datawb-clientdataworkbenchscreen).

32. **Large Toolbox** - `toolbox/*`, `client/toolbox/*`: a Create-Toolbox lookalike block with 16 compartments, a circle/rows
    view toggle, an opening lid and drawers, and Create's hotbar equip, in all 16 Create colours. Only exists when Create is loaded. See
    [Large Toolbox](docs/agents/large-toolbox.md).

33. **Distant Horizons auto-refresh** - client-side; `client/DhRefreshQueue` hands chunks whose blocks changed back to
    DH, which without its server mod only rebuilds them on chunk load. See
    [Distant Horizons refresh](docs/agents/client-tweaks.md#distant-horizons-refresh-clientdhrefreshqueue).

34. **Rain Shield** - `spawnward/RainShield*`: a block that stops rain and snow (and, if you choose, lightning) over a box set in the
    same screen as the Spawn Ward; client and server weather mixins. Needs no other mod. See [Rain Shield](docs/agents/rain-shield.md).

35. **Item Magnet** - `magnet/*`: a configurable charm-slot magnet with pickup/void/AE2 filters, no-go zones, and the Magnetar block that stops magnets in an area and collects what drops there. See
    [Item Magnet](docs/agents/magnet.md).

36. **Tag Card** - `tagcard/*`: an AE2 upgrade card that makes buses and cells filter by tag, picked with the wheel on the
    filter slots or written in the tag editor. See [Tag Card](docs/agents/tag-card.md).

37. **Tag Pattern** - `tagpattern/*`: an encoded AE2 pattern that providers read as one pattern per item of a tag. See
    [Tag Pattern](docs/agents/tag-pattern.md).

38. **Logistics Networks UI** - `lnet/*`, `client/lnet/*`: the network as a left-to-right flow picture plus a line and a channel list on the node screen saying where each channel goes. See [Logistics Networks](docs/agents/logistics-networks.md).

39. **Bookshelf of the Raven** - `raven/*`, `client/raven/*`: one bookshelf with Eterna/Quanta/Arcana sliders that replaces a whole shelf
    setup, plus client-side effects. Only exists when Apothic Enchanting is loaded. See [Bookshelf of the Raven](docs/agents/raven-shelf.md).

40. **Effects** - `client/effects/*`: replaces vanilla's status effect list and HUD icons. What gear keeps refreshing becomes one ring,
    what really ends gets a countdown. Eight looks, chosen separately for HUD and inventory. Client only. See [Effects](docs/agents/effects.md).

41. **Quantum Crafter card** - `quantum/*`: AdvancedAE's Quantum Crafter takes AE2's Crafting Card and orders what its patterns are short of. See [Quantum Crafter](docs/agents/quantum-crafter.md).

42. **Crafting times** - `crafttime/*`, `client/crafttime/*`: how long each item and the whole job takes, on AE2's own crafting screens, and what holds it up. Only watches, no mixins. See [Crafting times](docs/agents/crafting-times.md).

43. **Structure overlap fix** - `structures/*`: of two structures that would clash, one is left out (or moved). On by default. See
    [Structure overlap fix](docs/agents/structure-overlap.md).

44. **Ritual autocrafting** - `ritual/*`: a pattern provider that touches a ritual altar crafts on it, for 15 mods. Server-side. See
    [Ritual autocrafting](docs/agents/ritual-autocrafting.md).

**Every parent mod is optional.** The mod must load and behave correctly with either, both, or
neither installed. This is the single most important invariant in the codebase — see
[Optional dependencies](#optional-dependencies).

## Building

```bat
build.bat build
```

Do **not** call `gradlew` directly unless you know a JDK 21 is on `PATH`. `build.bat` points
`JAVA_HOME` at the portable JDK in `toolchain/` and then delegates to `gradlew`.

Two environment facts that will otherwise waste your time:

- **This machine has no system JDK.** The `java` on `PATH` is an Adoptium **JRE 17**, and the launcher
  ships JREs too - none of them is a JDK. A JRE has no `javax.tools` compiler, so NeoForm cannot
  recompile Minecraft and the build dies with a confusing `JavaCompiler is null` NPE (and even a 17
  tools jar is the wrong version for a 21 build). Hence the portable JDK 21 in `toolchain/`, which
  `build.bat` picks up.
- **The Maven hosts publish AAAA records but IPv6 does not route here.** `gradle.properties` sets
  `systemProp.java.net.preferIPv4Stack=true`; without it dependency resolution stalls until it
  times out and falls back.

`toolchain/` is gitignored and absent from a fresh clone - see [Local setup](#local-setup). `libs/` is
gone for good: everything it held is now a normal Gradle dependency.

**Fox UI** (the shared GUI widgets, repo `X:\Dev\Minecraft\Fox-UI`) is bundled jar-in-jar from the local Maven
folder `gradle/fox-ui`, pinned by `fox_ui_version` in `gradle.properties`. Nothing to set up for a build; to take a
new version, follow [Fox UI setup and updates](docs/agents/gui-kit.md#fox-ui-setup-and-updates).

## Local setup

**Compiling needs nothing manual.** Every `compileOnly` dependency in `build.gradle` (Relics, Curios,
OctoLib, the Apotheosis family, Architectury, Point Blank, AE2, EMI, Iris, Ars Nouveau, Botany Pots,
HNN, IPN/libIPN, FTB Library) resolves from a real Maven repository: Shadows-of-Fire's own maven for
the Apotheosis family and HNN, TheIllusiveC4's own maven for Curios, Architectury's own maven, FTB's
for FTB Library, bawnorton's for MixinSquared, and Modrinth's Maven mirror
(`https://api.modrinth.com/maven`, group `maven.modrinth`, artifact = Modrinth slug, version = the
Modrinth *version id*, not the version number) for the rest, which have no maven of their own.
`build.bat build` downloads all of it on first run, same as any other Gradle dependency. NeoForge mod
jars for 1.21.1 ship in Mojang mappings, which is why a production jar works as a compile dependency
with no remapping.

There used to be a `libs/` folder of manually-downloaded jars for this. It is gone: everything it
held is now a normal Gradle dependency. Do not reintroduce it without a good reason - the whole point
was to stop hand-managing these.

**The dev client run still needs manual jars, and there is no way around that.** FML's mod discovery
(mixins, `neoforge.mods.toml`, all of it) only scans `run/mods/` and jar-in-jar - never the general
runtime classpath. ModDevGradle's `additionalRuntimeClasspath` was tried here for exactly this
purpose and does not work: it puts a jar's classes on the classpath (useful for a plain non-mod
library) but FML's `ModDiscoverer` still never sees it, so the "mod" never appears in the mod list,
and anything that depends on it (Relics needs Curios; `apothic_compats` needs Apotheosis and Placebo)
fails to load with "Missing or unsupported mandatory dependencies". Drop the real jars into
`run/mods/` by hand before running `build.bat runClient`:

- `relics-*.jar`, `curios-*.jar`, `OctoLib-*.jar` — for the Relics half
- `Apotheosis-*.jar`, `Placebo-*.jar`, `ApothicAttributes-*.jar` — for the Apotheosis half
- `architectury-*.jar` — OctoLib's own dependency

The versions in `gradle.properties` (`relics_version`, `curios_version`, etc.) tell you exactly what
to fetch - the same builds Gradle resolves for compiling.

Every other integration works the same way: TACZ, Shrink, EMI, Iris, Kaleidoscope Grilling and the rest
are reached only when their mod is loaded, so a general client needs their jars in `run/mods/` and each
dev check needs them in its own `run-*/mods` - the section for that feature says which.

**Headless check of the data patches:** `build.bat runServer` (game dir `run-server/`, gitignored)
loads datapacks without a window. Put the mods under test in `run-server/mods/` and read the log for
`Apothic Ascension: extended N ...` / `Ragnarok x Ancient Reforging: ...` and for any affix that
failed to parse. Placebo/Apotheosis log parse failures as `Failed to load ...` lines.

`apothic_compats` is not required to compile or run this mod, but drop it into `run/mods/` too before
testing Relics affixes specifically: without it, Relics' items resolve to no `LootCategory` at all
and Apotheosis refuses to affix or socket any of them (see the testhotbar diagnostic below and the
[known bug](#known-upstream-bugs-not-ours--do-not-fix-them-here) about its load order). It has no
Modrinth/CurseForge listing - build it from [ianm1647/apothic-compats](https://github.com/ianm1647/apothic-compats)
(branch `1.21.1`), or pull the `Package` artifact off its latest successful GitHub Actions run.

## Agent harnesses

This file is the single source of truth for every harness used here - Claude Code, Codex, OpenCode and
T3 Code all read it. `CLAUDE.md` is a stub that imports it (`@AGENTS.md`) and repeats the three traps
most likely to bite; don't grow a second copy of the rules there, add them here (general rules) or to
the feature's file in `docs/agents/` (feature detail; see [Feature docs](#feature-docs-read-the-one-you-need)).

Machine-wide rules (disk hygiene, `rig`, delegation to cheaper models, output style) live in
`~/.claude/CLAUDE.md`; Codex reads a synced copy at `~/.codex/AGENTS.md`. Read it before touching game
runs, other machines or subagents. Whoever edits it runs
`pwsh -NoProfile -File X:\Dev\tools\sync-agent-rules.ps1` right after.

### Where a build and a run may happen

- **Headless work stays on FOX**: `build.bat build`, `build.bat runServer`, `git`, reading reports.
- **Anything that opens the game window runs on rig (192.168.50.3), never on FOX.** A Minecraft client
  grabs keyboard and mouse even while unfocused, so a local dev client hijacks the machine the user is
  working on. That covers `runClient`, `runClientLite`, and every `run*Shot` / `run*Check` task.

  ```bat
  pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Command "build.bat runClientLite"
  pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Stop
  ```

  Always `-NoProfile -File`: without it pwsh can hang for hours loading the user profile and never reach rig.
  `-Wait` is for runs that quit by themselves; an interactive client needs the rig-windows MCP tools or the tunnel instead.

  The script mirrors this folder to `G:\rig-run\foxs-tweaks\` (FOX is the source of truth; `build`,
  `.gradle`, `.git` are skipped), runs the command in rig's desktop session and streams
  `G:\rig-run\foxs-tweaks\_rig-run.log`. `-Wait` (or `-Pull` later) copies the run's screenshots, check
  reports and `latest.log` to FOX and prints those paths: read and show those, never `G:\` rig paths.
  `run-*/mods` copies with the source, so hand-placed jars travel. `-Stop` kills the game and its
  tunnels; always call it when the check is done. `-Tunnel 47861:47860` forwards rig's mc-mcp if an
  agent needs to drive the window (screenshot, click). Pass `-Label '<task>'` (shown in the window
  title). If another session is running this project, the run goes to `foxs-tweaks-s2`/`-s3`; `-List`
  shows owners. A watchdog ends hung or over-time runs with exit 124.
- **Anything you can see is tested with shaders, always.** A render/GUI/hologram check without Iris + a shader pack
  proves nothing (glow, blending and depth all differ). Main pack: `ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.7`
  from the ATM10 instance (`G:\Games\Minecraft\Curse\Instances\All the Mods 10 - ATM10\shaderpacks\`, a folder, copy it whole
  with its `.txt`). Setup for any `run-*` dir (copy, don't symlink; they mirror to rig):
  - `mods/`: `iris-neoforge-1.8.14-beta.1+mc1.21.1.jar` from that instance **and Sodium 0.8.13**
    (`X:\Dev\Minecraft\hungry-loop\run\mods\sodium-neoforge-0.8.13+mc1.21.1.jar`). **Not the instance's Sodium 0.8.15**: it needs
    NeoForge 21.1.262 and the dev client is 21.1.248, so the client dies at load with "Mod sodium requires neoforge 21.1.262".
  - `shaderpacks/<pack folder>` (+ its `.txt`), and `config/iris.properties` with `enableShaders=true`, `allowUnknownShaders=true`,
    `shaderPack=<pack folder name>`.
  - Run on rig with `-Wait`, then look at the screenshots at the FOX paths it prints.
    Also try Complementary Reimagined, BSL and Photon from the same folder when the change is about blending or glow.
  If the log shows "Missing or unsupported mandatory dependencies", read the `Mod ID ... Requested by` lines: a version mismatch
  like the above is the usual cause.
- **Run only the checks your change needs, never the whole set.** `uv run --no-project X:/Dev/Minecraft/checks/checks.py` lists
  them with the reason, adding `run` runs them (rig clients in parallel, headless ones here) and remembers each pass, so a
  re-run after a fix starts only what is still open. `run-on-rig.ps1` refuses checks started any other way. The map is
  `scripts/checks.toml`: a new check, or a file it reports as covered by nothing, gets an entry there. How it works:
  `X:\Dev\Minecraft\checks\README.md`.
- **Keep dev clients muted**: master volume 0 (`soundCategory_master:0.0` in the run dir's
  `options.txt`), unmute only when the change under test makes sound.
- One dev client per game directory at a time - Gradle and the world lock the dir, and two of the same
  check overwrite each other's report.
- New in-game checks copy the pattern in `.claude/skills/neoforge-ingame-selftest/SKILL.md` (dev-only
  class behind a system property, own `run-*/` dir, PASS/FAIL text report, screenshots, quits at the
  end) and get their own run config + section here. **What the server does is checked without a window**, only screens and
  drawing need a client: [headless-checks.md](docs/agents/headless-checks.md).
- A `run*` task ends with an error when a `foxstweaks-*.txt` report written during it holds a FAIL line (`build.gradle`); use
  `--continue` to run several checks in one go.
- In-game GUI checks assert that our widgets are on screen and overlap neither each other nor the host window
  (`LnetCheck#fits`), and you look at the screenshots before saying done: a PASS report alone is not enough.

### Delegation

A child agent sees only its brief, so a brief must be self-contained: the absolute project path, the
files to read (including this file and any skill by path, since non-Claude harnesses cannot load Claude
skills), what to change, how to verify, and "build and test in the foreground, never end a turn while a
build runs, commit on your branch, no push". Review every child's report before merging or reporting the
work as done. The model/delegation table itself is in `~/.claude/CLAUDE.md`.

## Architecture

### Optional dependencies

FML loads `@EventBusSubscriber` classes **whether or not their dependencies exist**. Annotating a
class that imports `IRelicItem` would therefore hard-crash any pack without Relics.

Consequently:

- **Anything importing a Relics class must not use `@EventBusSubscriber`.** It is registered by hand
  from `FoxsTweaks`'s constructor, behind `ModList.get().isLoaded("relics")`, via
  `RelicsIntegration` (and `RelicsClientIntegration` for the client-only screen classes, kept
  separate so they only load on a client that has Relics).
- **Apotheosis code needs no such care**, because those handlers hang off vanilla events and only
  reach Apotheosis classes inside method bodies, which classload lazily. They are still guarded by a
  `ModList.isLoaded("apotheosis")` check before the first call.
- **All Apotheosis references are confined to a handful of `compat`/`client/compat` classes** —
  `client/compat/ApothicTooltip`, `compat/ApothicTestGear`, `compat/ApothicRarityLookup`,
  `compat/ApothicAffixToggle` and `client/compat/ApothicRows`. Keep it that way; touching an
  Apotheosis class from anywhere that gets loaded eagerly will throw `NoClassDefFoundError` on a pack
  without it. A new one is fine — the rule is "no eager class touches an Apotheosis type", not "these
  exact files".

When changing any of this, verify by launching a dev client with the relevant mods **removed** from
`run/mods/`. That is the only way to catch a violation; it compiles fine either way.

### Access transformer

`src/main/resources/META-INF/accesstransformer.cfg` widens `Screen#addRenderableWidget`, which is
`protected` and so unreachable when adding a widget to another mod's screen.

It widens the method on **both** `Screen` and `CreateWorldScreen`. `CreateWorldScreen` is the only
class in the game that overrides it, and Java forbids an override being less visible than what it
overrides — widening only the parent makes *Minecraft itself* fail to recompile with
"attempting to assign weaker access privileges". Both lines are required together.

### Client vs server

- The **auto-solve button** is client-only. It invents no packet: it calls
  `AbilityResearchScreen#addLink`/`removeLink`, which send Relics' own `PacketManageLink`. The server
  applies those without validating correctness, so the button works against any Relics server.
- **Solve-on-pickup requires the mod server-side.** `ResearchData.complete()` writes a
  server-authoritative data attachment and refuses anything that is not a `ServerPlayer`.
  Singleplayer runs an integrated server in-process, so a client-only install still works there.
- The mod adds one entity (the invisible Wire Node) and five blocks: the Large Toolbox (only when Create is loaded), the Spawn Ward (only with TorchMaster), the Bookshelf of the Raven (only with Apothic Enchanting), the Rain Shield and the Magnetar (both always). It does add craftable items with recipes (the Mob & Chunk
  Loader dummy, the Hologram Wand and the Item Magnet) and ships some data: the
  `foxstweaks:overworld_copy` dimension (datapack, behind the `overworldCopy` load condition), the two
  Curios slot definitions (behind `neoforge:mod_loaded`), and the stale-mixin guard. Config is `COMMON`
  plus a `SERVER` file (the portal frame, instant/flat/dye keys). Every network
  payload is registered `optional()` - `NearbyItemsPayload` (printer/TACZ counts), `ToggleEntryPayload`,
  `UsePouchPayload`, `AutoLevelPayload`, `ShrinkPayload`, `PortalColorsPayload` - and each network class
  is only reached behind `isAvailable()`/`hasChannel()` checks. Keep it that way: optional payloads are
  what let a client without this mod join, and a client-only install join a server without it. (The
  rarity patches rewrite data as it loads; they add no content and need nothing on the client.)

## Testing

`/foxstweaks testhotbar [sockets]` (op, `0–16`, default 4) fills hotbar slots 1–8 with relics rolled
at the highest loot rarity and filled with random `PERFECT`-purity gems. It also decorates a full
vanilla diamond kit (sword + full armor) the same way and equips it, in slot 0 and the armor slots -
a control group that is guaranteed a `LootCategory`, so it keeps getting affixes even on a Relics
install that doesn't (see below).

It doubles as a diagnostic: each line reports the `LootCategory` the item resolved to. Apotheosis
refuses to affix or socket anything mapping to no category, so `no loot category` lines explain
relics not receiving affixes - if the vanilla gear affixes fine alongside them, Apotheosis itself is
working and the gap is specific to Relics' items (see `apothic_compats` in
[Local setup](#local-setup)).

### Stale mixin guard

MixinSquared (the one bundled dependency) finds `StaleMixinCanceller` through
`META-INF/services` and asks it about each mixin **when the target class loads**, not at startup -
so the `Disabled mixin` line appears late (JEI's bookmark overlay loads on world join). The guard only
cancels when a target class exists, and a method/field owner in the same three-segment package root
as a target (`mezz/jei/common`, `appeng/api/...`) is missing from every class loader (Mixin's lookup
only sees the game layer; jar-in-jar libraries live elsewhere) - Mixin resolves every such owner while preparing,
so those mixins would crash anyway. It must touch nothing but Mixin and ASM: it runs before
Minecraft classes exist.

Dev runs load this mod from `build/classes`, so jar-in-jar is skipped: drop
`mixinsquared-neoforge-<version>.jar` into `run/mods/` to exercise the guard there.

## Known upstream bugs (not ours — do not "fix" them here)

- **Relics, creative inventory.** Solving fails with *"Working with a relic in this inventory is not
  possible"*. `DescriptionHandler` records the hovered slot as an index into whichever menu is open,
  and creative's `ItemPickerMenu` puts the hotbar at indices 45–53, while the server validates
  against `InventoryMenu` (0–45). Index 45 hits the offhand; 46–53 are out of range. Dragging the
  stars by hand fails identically.
- **apothic_compats, load order.** ~11 `affix_loot_entries` for its own curio items fail to parse
  with *"Items without a valid loot category are not permitted"*. Its curio `LootCategory`
  predicates are tag-based, and Apotheosis parses reloadable registries before item tags are bound.
  This is parse-time only; runtime affixing is unaffected.
- **Curios, screen tooltips.** While the Curios inventory screen (`CuriosScreen`) is open, hovering a
  slot shows neither our affix panel nor any of Apotheosis' own tooltip additions. `CuriosScreen`'s
  override of `renderTooltip` calls the `GuiGraphics#renderTooltip` overload that takes no
  `ItemStack`, so the hovered stack never reaches `RenderTooltipEvent.Pre#getItemStack()` - exactly
  the check `AffixTooltipHandler` bails out on. Tracked upstream as
  [TheIllusiveC4/Curios#536](https://github.com/TheIllusiveC4/Curios/issues/536), with a fix pending
  in [#625](https://github.com/TheIllusiveC4/Curios/pull/625). We work around the half of this we can
  reach - see [Recovering the hovered item on a broken screen](docs/agents/apotheosis.md#recovering-the-hovered-item-on-a-broken-screen).

## Conventions

- Match the surrounding style: blank line after a guard clause, `var` where the type is obvious.
- Comments explain **why**, especially where the code looks odd — the re-entrancy flag, the
  `applyModifierTooltips` choice, the two AT lines. Those exist because of a specific trap; a future
  reader will otherwise "simplify" them back into a bug.
- The panel and the auto-solve button reuse Relics' and Apotheosis' own textures and helpers rather
  than reimplementing them. Prefer that over lookalike art or copied formatting.
