# AGENTS.md

Guidance for AI agents working in this repository.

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
   on the star marks/unmarks, right or Shift click cycles the mode; payload channel version "2"), set by `AutoLevelPayload` from `AutoLevelWidget` on the
   ability screen). Dev check: `build.bat runRelicsShot` (game dir `run-relics/`, needs relics, curios, OctoLib,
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
    **owo-lib screens (Accessories' default `AccessoriesExperimentalScreen`)** broke the whole FTB sidebar:
    owo's UI adapter spans the screen, so it wins vanilla's release lookup (`getChildAt`) and FTB, which fires
    clicks on release, never sees them (`client/compat/FtbSidebarRelease` forwards the release); and the
    tooltip text got clipped by owo's scissors at the next `flush()` (`mixin/FtbSidebarTooltipFlushMixin`
    flushes as the sidebar finishes). Test with Accessories + owo-lib added to `run-lite/mods`.
15. **TACZ model fast path** — client-side; `mixin/TaczBedrockCubeMixin` + `client/compat/TaczBedrockQuads`
    draw TACZ's gun/attachment/ammo model cubes from a flat copy without zero-area quads. Replaces our
    TACZ fork's `perf` branch (its NBT half went upstream). See
    [TACZ model fast path](#tacz-model-fast-path-mixintaczbedrockcubemixin-clientcompattaczbedrockquads).
16. **EMI Slim** — client-side; `emi/*` + `mixin/EmiSlim*Mixin` cut EMI's duplicated item data (shared
    tag stack lists, interned component patches). Merged in from the standalone EMI Slim mod (0.1.1). See
    [EMI Slim](#emi-slim-emi-mixinemislimmixin).
17. **Kaleidoscope Grilling skewer cache** — `mixin/GrillingDataManagerMixin`, `mixin/SkewerRecipesMixin`
    (+ `GrillingDataManagerInvoker`) stop Grilling rebuilding its skewer recipe list for every item drawn. See
    [Kaleidoscope Grilling skewer cache](#kaleidoscope-grilling-skewer-cache-mixingrillingdatamanagermixin-mixinskewerrecipesmixin).
18. **Shrink hotkey** — `shrink/ShrinkNetwork` + `client/ShrinkKeyHandler`: a key shrinks the looked-at mob/player or
    yourself with a Shrink Shrinking Device from anywhere (inventory, Curios); Shift + key sets its scale. See [Shrink hotkey](#shrink-hotkey-shrinkshrinknetwork-clientshrinkkeyhandler).
19. **Settings screen** — `client/ConfigScreenKeys`: NeoForge's generated config screen, from the Mods list and a key.
    **Every new config key needs a `foxstweaks.configuration.<key>` label in `en_us.json`**, or the screen shows the
    raw key. Tooltips fall back to the value's `.comment(...)`.
    **Both config files are grouped into sections** (`BUILDER.push(...)` in `push`/`pop` static initializers), which
    NeoForge renders as one "Edit" row per section instead of a flat list: common = relics, world, apotheosis,
    storage, performance, integrations, misc, holograms; server = portal, performance, spawnAnchors, holograms, media, assets. Each section name needs
    its own `foxstweaks.configuration.<section>` label too. Moving a key into a section **changes its path in the
    toml**, so values written before that move are ignored and fall back to defaults - say so in the CHANGELOG.
    Dev check: `build.bat runConfigCheck` (game dir `run-config/`, no extra mods) reads the specs to assert the
    sections and that every section/key label resolves, opens the real screen, and screenshots it. NeoForge's
    config rows are list entries, not screen children, so a check cannot click into a section without widening
    `OptionsSubScreen#list`; assert on the spec instead.
20. **Iris shader settings search** — client-side; `client/compat/IrisSettingsSearch` + two Iris mixins put a search
    box under Iris' shader pack settings. See [Iris settings search](#iris-shader-settings-search-clientcompatirissettingssearch).
21. **Sophisticated Backpacks recipes in EMI** — client-side; `client/compat/SbEmiFill` + two string-targeted EMI
    mixins make EMI's "+" fill Sophisticated Core's split crafting recipes. See
    [Sophisticated recipes in EMI](#sophisticated-recipes-in-emi-clientcompatsbemifill).
22. **TrashSlot on slotless menus** — client-side; `mixin/TrashSlotGuiHandlerMixin` stops TrashSlot drawing its slot on
    container screens whose menu has no slots (Waystones' settings screens), which crashed GuiTween's render hook.
23. **Search box assist** — client-side; `mixin/EditBoxSearchAssistMixin` + `client/search/*` give every search box
    grey autocomplete and a "Did you mean" line. See [Search box assist](#search-box-assist-clientsearch-mixineditboxsearchassistmixin).
24. **Mob & Chunk Loader** — server-side; the craftable anchor dummy plus `/foxstweaks anchor add|remove|list|tp`
    force-load a chunk square, run random ticks (Dreadful Dirt, crops), activate spawners and stop mobs despawning.
    It can also carry its owner's Apotheosis world tier. See
    [Mob & Chunk Loader and Apotheosis tiers](#mob--chunk-loader-and-apotheosis-tiers-anchor-and-anchortier).
25. **Holograms** — the craftable *Hologram Wand* projects a block into the world as decoration: no collision, no
    light, no ticking. The editor exposes the block's own blockstate properties, so every variant is reachable,
    plus scale/rotation/spin/hover/glow/render distance. See
    [Holograms](#holograms-hologram-holograms-hologramitem-hologramclient-hologramrenderer-hologramscreen).
26. **Music-reactive holograms** — client-side analysis, server-capped data; `client/audio/*` + `hologram/HologramAudioMod`.
    Hologram values follow jukebox, music or (opt-in) system audio levels. See
    [Music-reactive holograms](#music-reactive-holograms-clientaudio-hologramhologramaudiomod).
27. **3D model holograms** - `HologramLayer.Kind.MODEL`; `.glb`/`.gltf`/`.bbmodel` go through the asset pipeline as
    mode 3 and are stored as one canonical FTM1 blob. See [3D model layers](#3d-model-layers-hologrammodel-hologrammodelsettings-clienthologrammodels).

28. **Attribute Dial** - `attribute/AttributeDial`, `attribute/AttributeDialNetwork`, `client/AttributeDialScreen`,
    `client/AttributeDialClient`. A screen (inventory button or the `open_attribute_dial` key) that turns any of the
    player's own attributes down from what gear gives to its vanilla default. See [Attribute Dial](#attribute-dial-attributeattributedial-clientattributedialscreen).

29. **Generated hologram layers** - `HologramLayer.Kind.FX` (maths particles), `CIRCLE` (procedural magic circle) and `PIXEL`
    (baked PixelFX sprite sheets). See [Generated layers](#generated-layers-clienthologramprocedural-clienthologrampixel).

30. **Text holograms** - `HologramLayer.Kind.TEXT`: signs, neon, billboards, tickers, LED boards. See
    [Text layers](#text-layers-hologramhologramtext-clienthologramtextrenderer).

31. **Data Workbench** - `datawb/*`, `client/DataWorkbench{Screen,KeyHandler}`: a screen (key `open_data_workbench`, or
    `/foxstweaks workbench [item]`) that inspects an item (tags, block tags, recipes using/making it, Botany Pots crop and
    soil status), edits its Botany Pots crop, lists and fixes seeds/plants with no pot crop (Missing tab), and browses/edits recipes (what scripts and datapacks changed, added or
    removed), lists broken recipe files with suggested fixes (Broken tab), writing KubeJS (default) or datapack files and reloading (or, with Auto off, reminding to /reload). See
    [Data Workbench](#data-workbench-datawb-clientdataworkbenchscreen).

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
most likely to bite; don't grow a second copy of the rules there, add them here.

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
  pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Command "build.bat runToggleShot" -Wait
  pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Stop
  ```

  Always `-NoProfile -File`: without it pwsh can hang for hours loading the user profile and never reach rig.
  `-Wait` is for checks that quit by themselves (the `run*Shot`/`run*Check` tasks); an interactive
  client needs the rig-windows MCP tools or the tunnel instead.

  The script mirrors this folder to `G:\rig-run\foxs-tweaks\` (FOX is the source of truth; `build`,
  `.gradle`, `.git` are skipped), runs the command in rig's desktop session and streams
  `G:\rig-run\foxs-tweaks\_rig-run.log`. Gradle's reports and the `run-*/foxstweaks-*-check.txt` files
  therefore appear under `G:\rig-run\foxs-tweaks\run-*` - read them from `\\Rig\g\rig-run\foxs-tweaks\`.
  `run-*/mods` copies with the source, so hand-placed jars travel. `-Stop` kills the game and its
  tunnels; always call it when the check is done. `-Tunnel 47861:47860` forwards rig's mc-mcp if an
  agent needs to drive the window (screenshot, click).
- **Keep dev clients muted**: master volume 0 (`soundCategory_master:0.0` in the run dir's
  `options.txt`), unmute only when the change under test makes sound.
- One dev client per game directory at a time - Gradle and the world lock the dir, and two of the same
  check overwrite each other's report.
- New in-game checks copy the pattern in `.claude/skills/neoforge-ingame-selftest/SKILL.md` (dev-only
  class behind a system property, own `run-*/` dir, PASS/FAIL text report, screenshots, quits at the
  end) and get their own run config + section here.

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

### The affix tooltip panel

`client/AffixTooltipHandler` hooks `RenderTooltipEvent.Pre` and reproduces vanilla's own
measurement from `GuiGraphics#renderTooltipInternal` — including the `-2` height quirk when there is
exactly one component — then calls the very positioner the game is about to use. This yields the
finished tooltip's exact geometry so the panel can sit flush against its edge.

NeoForge 1.21.1 has **no** `RenderTooltipEvent.Post`; only `Pre`, `Color` and `GatherComponents`
exist, and none of the others know the final position. Do not go looking for one.

Two traps:

- **Re-entrancy.** Rendering a tooltip fires the same event again. The `rendering` flag is what stops
  the first hover recursing until the stack overflows. Do not remove it.
- **Use `AttributeUtil.applyModifierTooltips`, not `addAttributeTooltips`.** The latter also posts
  `AddAttributeTooltipsEvent`, which is where Apotheosis injects its gem-socket marker line — that
  duplicates the socket rows the panel adds itself. The chosen path still posts
  `GatherSkippedAttributeTooltipsEvent`, so affix-granted attributes stay hidden in the attribute
  block and are described by the affix lines instead.

The panel deliberately mirrors Apotheosis' own ordering (name → affixes → durability → attributes →
sockets) and is built with Apotheosis' own helpers, so it stays in step if their formatting changes.
It also carries its own caption line (`foxstweaks.affix_panel.caption`) right under the name, because
the panel uses the same dark tooltip styling as the main tooltip and can end up beside or touching it
— without a caption there is nothing to tell them apart. `FRAME` in `AffixTooltipHandler` carries
extra slack beyond vanilla's own padding for the same reason: `mainWidth`/`mainHeight` only measure
the plain content box, and a rarity-tier item's decorative Apotheosis border is drawn outside it, so
the plain-box geometry alone can still let that border visually touch the panel.

### Toggling enchantments and affixes (`enchant/`, `client/ToggleScreen`)

`key.foxstweaks.toggle_affixes` (unbound by default; the pack's only new key) opens `ToggleScreen`: the
item's own tooltip look (vanilla tooltip box via `TooltipRenderUtil`) made clickable. Top to bottom: a
strip of the six equipment slots (HEAD..FEET, MAINHAND, OFFHAND, each with an amber count of switched-off
entries), the item name, enchantments two per line, affixes one per line, gem sockets (read-only), a hint.
The box sizes itself to its content; when the item is taller than the screen only the affix block scrolls
(mouse wheel). The key also works with any container screen open (`ToggleKeyHandler#onScreenKey`): the
box opens over it, the parent dims behind, and closing returns to it (`ToggleScreen.parent`).

Rows come from data, never from reading tooltip text back: `EnchantToggle.list` and, for affixes,
`client/compat/ApothicRows` (label = `ApothicTooltip#tooltipBody`, the same live description the tooltip
shows). `ApothicRows` is the only door from the screen into Apotheosis (also `gems()`); it is only reached
after `ModList.isLoaded("apotheosis")`.

**Enchantments** (`enchant/EnchantToggle`): disabling really removes the enchantment from the item's
enchantment component (`EnchantmentHelper.updateEnchantments`) - a cosmetic flag would do nothing for
effects that run in vanilla or other mods - and stores id + level in `FoxsTweaksComponents.DISABLED_ENCHANTS`
so re-enabling restores the exact level. Re-enabling is refused when
`EnchantmentHelper.isEnchantmentCompatible` fails against the live set (Silk Touch + Fortune); the screen
shows that row locked with a red reason. `Config.ENCHANT_TOGGLE_BLACKLIST` (default: curses) is never toggleable.
Gated by `enchantToggle`.

**Affixes** (`compat/ApothicAffixToggle`): most affixes are Apotheosis' own behaviour and never pass through
this mod, so the only way to stop one is to remove it from Apotheosis' `ItemAffixes` component
(`Apoth.Components.AFFIXES`) via the public `ItemAffixes.Builder`/`AffixHelper.setAffixes` API, no mixin.
The removed id and level go in `FoxsTweaksComponents.DISABLED_AFFIXES` (our component, no Apotheosis type) so
re-enabling restores the level instead of re-rolling. Gated by `affixToggleGui`.

**Network**: one payload for both, `ToggleEntryPayload(slot, affix, id, enable)`, registered by
`ToggleNetwork` on an optional registrar (version "3"). The server acts on `player.getItemBySlot(slot)`;
the enchant branch needs `enchantToggle`, the affix branch needs `affixToggleGui` and Apotheosis loaded.
The screen also changes the client stack immediately so the row flips this frame.

**Tooltips**: a disabled entry is invisible once removed, so the normal item tooltip would hide it.
`EnchantTooltip` (enchants) and `AffixTooltipHandler` -> `ApothicTooltip#insertDisabledLines` (affixes,
`RenderTooltipEvent.GatherComponents`, priority `LOWEST`) put a red X line back where the entry used to be.
For affixes that means building the tooltip of a copy with the disabled affixes restored (the "ghost",
cached on `ItemStack.hashItemAndComponents`) and inserting after the nearest line above that also exists in
the real tooltip. The X and check are bitmap glyphs in the `foxstweaks:icons` font
(`ToggleIcons`; PUA U+E000 / U+E001): the default font has no emoji. The icon component must be an unstyled
root with siblings, otherwise appended text inherits the icon font and renders as boxes.

`AffixInstance#getName(true)` is the plain name ("Infernal"); `getName(false)` is the possessive fragment
Apotheosis stitches into the item title ("of Great Fortune"). Never match tooltip text against either - the
title contains them. Skip index 0 (the title) when matching ghost lines.

**Dev check**: `build.bat runToggleShot` (game dir `run-toggle/`; put Apotheosis, ApothicAttributes and
Placebo in `run-toggle/mods` to cover affixes and gems). It builds a flat creative world, an endgame sword, an
offhand pickaxe and a helmet, clicks real rows and tabs, checks the result on the server, screenshots GUI
scales 2-4 and the over-inventory case, and writes `run-toggle/foxstweaks-toggle-check.txt`.
`ToggleScreen.forcedMouse`, `reveal`, `centerOfRow` and `centerOfTab` exist only for it (a real cursor cannot
be moved on an unfocused window).

### Recovering the hovered item on a broken screen

`AffixTooltipHandler#recoverHoveredStack` falls back to the generic `AbstractContainerScreen`
`hoveredSlot` field (widened by the access transformer) when `RenderTooltipEvent.Pre#getItemStack()`
comes back empty. This works around Curios' `CuriosScreen#renderTooltip`, which calls the
`GuiGraphics#renderTooltip` overload that takes no `ItemStack` instead of the one vanilla's own
`AbstractContainerScreen` uses — see [TheIllusiveC4/Curios#536](https://github.com/TheIllusiveC4/Curios/issues/536)
under [Known upstream bugs](#known-upstream-bugs-not-ours--do-not-fix-them-here) below.

It reads a vanilla field rather than a Curios type, so it fixes any screen with the same bug and adds
no reference to Curios at all — no optional-dependency concerns here, unlike the Relics integration.
It is gated behind `Config.CURIOS_TOOLTIP_WORKAROUND` (`curiosTooltipWorkaround`, default on) so it
can be turned off once Curios ships [#625](https://github.com/TheIllusiveC4/Curios/pull/625) rather
than the two fixes interacting. It also only ever restores **our own** panel — Apotheosis' own
tooltip content reads the same broken event from Apotheosis' own code, which this cannot reach.

### Where the puzzle answer comes from

Nothing is hardcoded per relic. A relic declares its constellation in its ability template, which is
part of the item definition and therefore present on the client too — this is how Relics' own hint
button knows which line to reveal. `relics/client/ResearchSolver` reads it through the public
`IRelicItem` API:

```text
IRelicItem -> RelicData -> AbilitiesData -> AbilityData -> AbilityTemplate -> ResearchTemplate.getLinks()
```

Because it goes through the interface, relics added by *other* addons work with no extra data.

### Rarity compat patches (`apotheosis/RarityPatcher`)

An Apotheosis affix exists only at rarities it lists a value for. Mods that add rarities (Apothic
Ascension: 13 above Mythic; Ancient Reforging and Ragnarok: one `ancient` each) are therefore invisible
to every affix pack written before them. `RarityPatcher` fixes the JSON in memory:

- **Ragnarok -> Ancient Reforging.** Wherever `apotheosis_modern_ragnarok:ancient` appears as a rarity
  (map key or list entry) in an affix, `ancientreforging:ancient` is added with a copy of the same
  value. Without this, a gun reforged at the Ancient Reforging table matches no affix at all. Other
  AR-companion packs (`apothic_compats`, `wolfsancientiron`) ship separate `.../ancient/` affix files
  instead; copying in place was chosen here because it needs no extra files and cannot double weights.
- **Any pack -> Apothic Ascension.** Ascension hand-tunes only the vanilla affixes and deliberately
  does no "automatic foreign json mutation" (its own `apothic_ascension-compatibility.json`). For every
  other rarity map keyed at `apotheosis:mythic` (or Ragnarok's `ancient`, if present) we extrapolate
  13 new entries. `CURVE` is the fraction of the way from the top tier to Ascension's endpoint - it was
  read back out of Ascension's own data and is identical across its affixes. The endpoint multipliers
  are Ascension's *median* per attribute operation; they are heuristics, not Ascension's numbers, and
  the per-key rules (cooldowns shrink, durations grow, amplifiers/levels add, proportions cap at 95%)
  are ours. Unrecognised value shapes are copied unscaled, which still makes the affix available.

It runs from `mixin/DynamicRegistryMixin`, a `HEAD` injection on Placebo's
`DynamicRegistry#apply(Map, ResourceManager, ProfilerFiller)`: that is the one point where a
registry's JSON is fully merged (every mod's and datapack's files) but not yet decoded, and Placebo
offers no event there. The config is `required: false` and the target
only exists with Placebo, so a pack without it is unaffected.

Both patches are on by default (`ascensionCompat`, `ragnarokAncientReforging`). They change server
data only, which Placebo syncs to clients, so clients do not need this mod.

Not handled, deliberately: `rarity_override` files for third-party categories (Ascension's default
rarity rules apply there instead of the pack's own per-tier counts), boss stats (Ascension has its own
fallback), and `sort_index` collisions - Ascension `legendary`, Ancient Reforging `ancient` and
Ragnarok `ancient` all sit at 800.

### Ancient Reforging tier for any affix pack (`ancientReforgingCompat`)

`RarityPatcher#extend` adds two things from an affix's top tier: Ascension's 13 rarities and, separately,
`ancientreforging:ancient`. The latter sits at sort index 800, level with Ascension `legendary`, so it gets
`CURVE[0]`. It is skipped when the affix already lists it (Ragnarok's, via the alias). Found through a real
failure: Apothic Point Blank affixes stop at `apotheosis:mythic`, and the server log showed
`Failed to execute AffixLootRule (no affixes available) ...ancientreforging:ancient... apothic_pointblank:gun`.

A range with `min == max` and no step (Apothic PB's `{min: 3, max: 3}`) is one level; scaling widens it, and
`scaleRange` must then set the step to exactly the new width or Placebo rejects the affix (`Failed to
interpolate step function bounds`). Scaled ranges are only safe if `(max-min)/step` is whole to ~1e-4.

**Regression check** (no test framework here): run `RarityPatcher.alias` + `extend` over every
`*/affixes/*.json` in every jar of a server's `mods/` and apply Placebo's rule to each range. On the TNP pack
that was 1054 affixes, 447 patched, 0 invalid ranges. Worth redoing when the scaling code changes.

### Gun damage scaling (`apotheosis/GunDamageHandler`)

A gun's damage is fixed by its gun pack (TACZ) or its own base stat (Point Blank) and never grows with
rarity; Ascension's mobs are tuned for melee gear. `GunDamageHandler` multiplies
`LivingIncomingDamageEvent` amounts when the source is a player and either:

- the damage type is in `tacz:bullets` (TACZ's bullets plus Ragnarok's fire/ice) or Ragnarok's
  `bugfix/armor_piercing_parts` (TACZ splits one hit into normal + armor-ignoring events; miss the
  second and half the hit is unscaled - the tag also holds a mob type, hence the player check); or
- Point Blank is loaded, the target isn't the shooter, and the shooter's main hand holds a `GunItem`.
  Point Blank doesn't tag its damage type - `HurtingItem#hurtEntity` deals plain
  `player.damageSources().playerAttack(player)` - so it is recognised the same way Apothic-PB's own
  `GunDamageHandler` does it (verified by reading that mod's source): gate on the main-hand item, and
  exclude the shooter as target so an explosive launcher's self-splash isn't scaled as if it were a hit
  landed on someone else. The Point Blank type is confined to `pointblank/compat/PointBlankGunLookup`.

The multiplier uses the *held* stack's Ascension rarity and `RarityPatcher.CURVE`, so 1x below Legendary
and `gunDamageMaxMultiplier` at Apotheotic. The Apotheosis type is confined to `compat/ApothicRarityLookup`.
The default max (20x) is a guess, not measured against Ascension's mobs. It never touches anything a
tooltip reads - only the amount at the moment `LivingIncomingDamageEvent` fires.

### Nearby-storage crafting (`storage/NearbyStorage`, `storage/compat/Ae2NearbyStorage`)

Shared by the Point Blank printer and TACZ's gunsmith table (below) - a scan-a-box-and-pull utility,
the same idea as Ars Nouveau's scribe's table: chests, barrels, any block with an item inventory, plus
AE2 through `Ae2NearbyStorage` (see the reusable AE2 section further down). It knows nothing about
either gun mod; each feature's own mixins own that dependency and only ever touch `NearbyStorage`'s
generic `Source`/`count`/`take`/`tally` API.

A scan is centred on whatever `begin(level, pos, range)` was last called with; callers bracket the
whole span of a craft with `begin`/`end`, `active()` tells other code a scan is in scope, and each
feature gates calling `begin` behind its own config toggle (`NearbyStorage` has no toggle of its own).
`count`/`take` read that bracketed state; `tally(level, pos, range, wanted)` takes its own explicit
`level`/`pos`/`range` instead, since it is also called with no bracket in scope (from
`PrinterNetwork#tick`, and from `NearbyBackedItemHandler#wrap` below).

Prefers ME storage over the item handler at the same block (no double count), and sums plain
inventories but takes only the *best* ME source, so it can under-count split stock across two
configured interfaces, never over-count.

### Point Blank printer storage (`mixin/PointBlankInventoryUtilsMixin`, `mixin/PrinterBlockEntityMixin`)

Point Blank (closed source, All Rights Reserved) crafts server-side in `PrinterBlockEntity#createCraftingItem`
when the print finishes: `PointBlankRecipe#canBeCrafted` -> `InventoryUtils#hasIngredient`, then
`removeIngredients` -> `InventoryUtils#removeItem`. Both helpers take only a `Player` and read
`getInventory().items`. `PrinterBlockEntityMixin` marks the span of `createCraftingItem`
(`NearbyStorage.begin` with the printer's position); `PointBlankInventoryUtilsMixin` then tops up
`hasIngredient` and drains the shortfall in `removeItem` from whatever `NearbyStorage` finds within
range. Outside that span the client is a separate case, below. Both mixins target by string; the
compile-only Point Blank dependency (`pointblank_version`, a Modrinth version id) is only for the
`PointBlankIngredient` type. Written against Point Blank 2.2.0 - re-check the method names on update.

**The Craft button is enabled client-side.** `CraftingScreen` sets `craftButton.active` from
`CraftingContainerMenu#updateIngredientSlots`, which calls `hasIngredient` with the *client* player - so
without more, the button stays disabled and a server-side pull is never reached. The client cannot see the
storage, so `PrinterBlockEntityMixin` hooks `serverTick()V` and `PrinterNetwork#tick` sends a
`NearbyItemsPayload` (item -> count, for every item any Point Blank recipe asks for) every 10 ticks to
players within 8 blocks whose `containerMenu` is Point Blank's `CraftingContainerMenu`. `NearbyCounts`
keeps it for 3 s, and the client branch of the `hasIngredient` mixin counts it. The payload is `optional()`
and only registered when `pointblank` is loaded; `sendToPlayer` is skipped for a client without the channel.

Oddity found, not ours and not touched: `PointBlankRecipe#canBeCrafted` is `anyMatch(hasIngredient)`,
which reads as "craftable if any one ingredient is present".

### TACZ gunsmith table storage (`mixin/GunSmithTable{BlockEntity,Menu,Screen}Mixin`, `tacz/*`)

Every gun pack's own workbench (Applied Armorer, Ars Armorer, ...) is the *same* TACZ block entity
(`GunSmithTableBlockEntity`, type `tacz:workbench_a/b/c`), told apart only by a data-driven `BlockId`
recipe filter - so one patch on TACZ's own classes covers every pack's workbench, with no per-pack code.

TACZ's crafting is architecturally different from Point Blank's, and both differences shaped the
approach:

- **No block position reaches the craft.** `GunSmithTableMenu#doCraft(ResourceLocation, Player)` gets
  only the player - unlike Point Blank's printer, which is itself a block entity. So
  `GunSmithTableBlockEntityMixin` records which table each player last opened
  (`GunSmithTableBlockEntity#createMenu`, the only place `this.getBlockPos()` and the opening `Player`
  are both in scope) in `tacz/WorkbenchOpenTracker`, a plain per-player `BlockPos` map with no explicit
  cleanup (chisel: a stale entry can only be read via a craft packet with no menu open, which TACZ's own
  container-id check already rejects). `GunSmithTableMenuMixin#doCraft`'s `@Inject(HEAD)` reads it back
  to call `NearbyStorage.begin`.
- **One capability call, not two split helpers.** `doCraft` fetches
  `player.getCapability(Capabilities.ItemHandler.ENTITY, null)` *once*, then hands that single
  `IItemHandler` into a lambda (`lambda$doCraft$3`) that does all of TACZ's own ingredient matching and
  extraction by walking its slots directly by index (into an `Int2IntArrayMap`, first read-only to
  check sufficiency, then a real `extractItem` pass) - no `hasIngredient`/`removeItem`-style pair to
  hook individually, the way Point Blank's `InventoryUtils` has. So instead of hooking consumption,
  `GunSmithTableMenuMixin` `@Redirect`s that one `getCapability` call to return
  `tacz/NearbyBackedItemHandler#wrap` - the real handler plus one extra read-only virtual slot per
  distinct item type nearby (`NearbyStorage#tally`). TACZ's own logic then walks those slots completely
  unmodified: real slots first, then the extras. This is why nothing in `NearbyBackedItemHandler` or
  `WorkbenchOpenTracker` imports a TACZ type at all - the mixins are the only place doing so, and only
  by string target, so a pack without TACZ never applies them.

`begin`/`end` still bracket the *whole* `doCraft` call (not just the redirect), because extraction
happens later, inside the lambda captured from whichever handler the redirect returned.

**No Craft-button payload needed, unlike Point Blank** - `GunSmithTableScreen#addCraftButton` never
disables the button on ingredient sufficiency; clicking it always sends the packet and the server alone
decides pass/fail. But `getPlayerIngredientCount` (client-side) drives the ingredient-count *text*
rendered in the UI, reading only the local player's own `Inventory#items`. Left alone, that text would
say "not enough" for something the craft above would actually accept - easy to miss, since a player has
no reason to click Craft on something the game is telling them they can't afford.

Fixed the same way as the server side: `GunSmithTableScreenMixin` (client) `@Redirect`s the single
`Inventory.items` field read inside `getPlayerIngredientCount` to a list with nearby stock appended
(`NearbyCounts#asStacks`, one `ItemStack` per item type) - so TACZ's own unmodified
`Ingredient#test`/`ItemStack#getCount` counting logic adds nearby storage in as if it were more
inventory. Zero TACZ types touched here either, same reasoning as the server-side redirect.
`updateIngredientCount()` only ever calls `getPlayerIngredientCount` internally, so this is the one
place that needs it.

`NearbyCounts`/`NearbyItemsPayload` are the same classes the printer already used for its Craft-button
problem, moved out of `pointblank/` into `storage/` since they were never Point-Blank-specific; the
network channel id changed from `printer_nearby_items` to the now-accurate `nearby_items`.
`tacz/WorkbenchNetwork` sends the report - TACZ's table has no block-entity tick to piggyback on the
way the printer did, so this rides a `PlayerTickEvent.Post` listener instead (`@EventBusSubscriber`,
safe unconditionally since it touches no TACZ type either), filtered to players looking at a
`GunSmithTableMenu`.

Toggle: `taczWorkbenchNearbyStorage` / `taczWorkbenchStorageRange`. Written against TACZ
1.1.8-hotfix-r6 (jar read directly, no compile dependency needed - no TACZ Java type is ever referenced
outside the three mixins' target strings) - re-check the method names and the redirected call/field
descriptors on update. **Untested in-game as of writing** - built from the jar via `javap`, not observed
working.

### Reading AE2 storage from a patch (AE2 interface capability) - reusable

Verified against AE2 19.2.17 by reading its jar (`appeng.init.InitCapabilityProviders`,
`appeng.helpers.InterfaceLogic`). Reused by both the Point Blank and TACZ storage patches above; reuse
it again for any future patch that wants "items from the player's network".

- **An ME Interface has two capability views, and they differ.**
  - `Capabilities.ItemHandler.BLOCK` is only the interface's **9 stock slots** (AE2's
    `registerGenericAdapters` wraps `AECapabilities.GENERIC_INTERNAL_INV` = `InterfaceLogic#getStorage`).
    Empty on an unconfigured interface. A generic "scan for item handlers" loop - which is all Ars
    Nouveau's scribe's table does; it has **no** AE2 code - therefore sees stock slots, never the network.
  - `AECapabilities.ME_STORAGE` is `InterfaceLogic#getInventory`: the **whole network** when the interface
    has no config set (`hasConfig` false), or its local stock when it has one. Read this one.
- **Query it like any block capability:** `level.getCapability(AECapabilities.ME_STORAGE, pos, null)`; a part
  on a cable bus only answers per side, so fall back to the six `Direction`s. It is marked proxyable.
- **Counting/taking:** `MEStorage#getAvailableStacks()` (a `KeyCounter`; keys are `AEKey`, items are
  `AEItemKey`, `toStack()` for matching), `MEStorage#extract(key, amount, Actionable.MODULATE,
  IActionSource.empty())`. `Actionable.SIMULATE` for a dry run.
- **Never sum ME sources.** Every unconfigured interface on one network shows the entire network, so adding
  them counts it N times. Take the best one, or dedupe by grid.
- **Never read a block as both** `ME_STORAGE` and `ItemHandler` - an interface's stock slots are part of its
  ME view, so both would double count.
- **Addons need nothing extra** if they build on AE2's `InterfaceLogic` (ExtendedAE, Advanced AE and the
  like expose the same capability); not verified per addon.
- **Optional dependency rules apply:** keep `appeng.*` imports in one class that is only reached behind
  `ModList.get().isLoaded("ae2")` (`Ae2NearbyStorage` is the model), and expose it through an AE2-free
  interface (`NearbyStorage.Source`). Compile-only via `ae2_version` (a Modrinth version id).
- **Verified in-game** for the Point Blank printer, against an ExtendedAE ME Extended Interface with
  nothing configured. The TACZ gunsmith table path reuses the same `NearbyStorage`/`Ae2NearbyStorage`
  code and is expected to behave the same, but has not itself been separately observed working.

### TACZ ammo box reset (`tacz/AmmoBoxResetHandler`)

TACZ's ammo box (`IAmmoBox`/`AmmoBoxItemDataAccessor`, a real public TACZ API - unlike everything else
TACZ-related in this mod, which pokes private classes) locks to whichever ammo `setAmmoId` was last
called with (right-clicking it on a stack of that ammo) and offers no way to change it afterwards.
`AmmoBoxItem` has no `use()` override, so right-clicking it in the air currently does nothing at all -
free real estate. Sneak + right-click claims that gesture and removes the `AmmoId`/`AmmoCount` NBT keys
from the stack's `CUSTOM_DATA` component, which is exactly what an unset box looks like
(`getAmmoId`'s default falls back to `DefaultAssets.EMPTY_AMMO_ID` when the tag is absent).

Deliberately **not** using the real `IAmmoBox` API or a compile dependency: TACZ has no confirmed
Modrinth NeoForge/1.21.1 coordinate to point `compileOnly` at (its Modrinth listing only has Forge/1.20.x
builds), so this reaches TACZ by the ammo box item's runtime class name
(`com.tacz.guns.item.AmmoBoxItem`) and hardcodes the two NBT tag key strings (`AmmoId`, `AmmoCount`,
verified via `javap` against TACZ 1.1.8-hotfix-r6) instead - plain vanilla `DataComponents`/`CustomData`,
no TACZ type at compile time or runtime. No mixin needed either, since nothing is intercepted - this is
a normal event listener. Toggle: `ammoBoxReset`.

### EZActions icon picker (`mixin/IconPickerScreenMixin`, `client/compat/IconNameCache`)

EZActions' `IconPickerScreen` already caches its item index in statics for the session, but builds it
at 320 items/tick and names at 64/tick (60k items on a 1000-mod pack = 10s + 30s+), rebuilt every
launch. The mixin lifts those budgets (`@ModifyVariable` on `pumpVanillaBuild` /
`processHydrationBudget`), short-circuits `nextBackgroundHydrationEntry` (it rescans the full list
twice a frame once everything is hydrated), and wraps `safeName(Item)` with `IconNameCache`, a disk
cache. Each name is trusted only while its item's namespace (mod id) is at the version it was saved
under. Language and resource packs are deliberately ignored (a language switch needs the file deleted).

It targets the class **by string** (`@Mixin(targets=...)`) and every injection names a private member
without a descriptor, so EZActions is not a compile dependency and an EZActions update that renames
things fails soft (the picker just goes back to being slow) — the mixin config is `required: false`.
It sits in the `client` section. Against EZActions 2.0.3.5; re-check the member names on update.
Toggle: `iconPickerCache`.

### GuideME hotkey tooltip (`mixin/GuideMeHotkeyMixin`)

GuideME's `OpenGuideHotkey.handleTooltip` keeps one global state (`previousItemId`, `guidebookPages`,
hold progress). It refreshes that state only for the first tooltip built after each client tick
(`newTick`) and reuses it for every other tooltip that tick. So when any other mod builds a tooltip for a
different item every tick, the hovered item's "Hold [G] to open guide" line flickers, or shows the other
item's guide (upstream: GuideME#81, closed without a fix). The mixin hides the line on a tooltip for an
untracked item unless that tooltip is the tick's first. When the first tooltip is for an item with no
guide page, it puts the previous state back, including the unused tick, so an item with no guide can't
take over the hovered item's line. Targets by string with `@Shadow`s on GuideME's private statics, so it
needs no GuideME compile dependency. Against GuideME 21.1.19; re-check the field names on update. Client
section. Toggle: `guidemeTooltipFix`.

### Sophisticated Backpacks render info cache (`mixin/BackpackRenderInfoMixin`)

`BackpackRenderInfo.fromPhysicalStack` builds a new render info from the stack on every call, deep-copying
the render tag and decoding each upgrade item through the `ItemStack` codec. The item model override
(`BackpackItemOverrideList.resolve`), `BackpackItemStackRenderer` and `BackpackLayerRenderer` all call it
per draw, so backpacks in the hotbar or on a back cost ~2.5% of frame time in a spark profile. All three
only read the result, so the mixin caches it by the `sophisticatedcore:render_info_tag` component
instance (identity, Guava `weakKeys`, bounded to 256): components are immutable and replaced whenever the
render data changes, so a changed backpack gets a new key. Stacks without that component (legacy data,
which `deserialize` migrates onto the stack) are not cached. The component type is looked up by id in
`BuiltInRegistries.DATA_COMPONENT_TYPE`, so there's no Sophisticated Core/Backpacks compile dependency.
Against Sophisticated Backpacks 3.26.3; re-check that `fromPhysicalStack` still has only read-only callers
on update. Client section. Toggle: `backpackRenderInfoCache`.

### Hats field lookup cache (`mixin/HatsFreshAnimationsLookupMixin`)

Hats 3.0.0's `FreshAnimationsHatCompat.readString(Object, String)` walks a model part's class chain with
`Class.getDeclaredField(name)` and treats `NoSuchFieldException` as "try the superclass". Without Fresh Animations
it misses on nearly every part, every draw (`ModelPart.translateAndRotate` hook `captureFreshHead`, and
`HatRenderLayer.attachToHead` > `findVisualHeadChain`), so a spark profile of an ATM10 client showed
`Throwable.fillInStackTrace` at ~8-13% total and Hats at ~8% inclusive. The mixin `HEAD`-injects `readString`
(by string, `remap=false`), caches the resolved `Field` per (class, name) in a `ClassValue`, caches misses as a
sentinel, and reads only the live value. Same result as the original (first String-typed declared field up the
chain, else null); any unexpected exception falls through to the original. Against Hats 3.0.0; re-check the
method name/signature on update. Client section. Toggle: `hatsFieldLookupCache`.

### Scroll Shelf, Fauna Engine and MoreMachine server patches (`compat/ScrollShelfCache`, `compat/FaunaRoostCache`, `compat/MekmmWindCheck`)

Both from a spark profile of an ATM10 server with lag spikes (`--only-ticks-over 60`). Server side, common section.

- **Scroll Shelf** (`ScrollShelfHandlerMixin`, `ScrollShelfBlockEntityMixin`): the shelf's anonymous `IItemHandler`
  rebuilds a scroll `ItemStack` on every `getStackInSlot`, and `ItemHandlerHelper.insertItemStacked` calls it for every
  slot (O(N^2)). `ScrollShelfCache` keeps the slot list and one stack per slot (returns copies, never the cached
  instance), both dropped together on any change. Toggle `scrollShelfCache`.
- **Fauna Engine** (`FaunaRoostsMixin`): `Roosts.nearest` (radius 96 default, limit `MAX_VALUE`) rescans POIs for every
  spawn rule. `FaunaRoostCache` fetches a chunk-centred square superset (radius + 16) once per (chunk, radius), keeps it
  40 ticks, and filters/sorts/limits per call exactly like `findAllClosestFirstWithType`. Radius under 32 (roost
  tenancy, radius 8) is not touched. Toggle `faunaRoostCache`.
- **Mekanism-MoreMachine Large Wind Generator** (`MekmmLargeWindGeneratorMixin`, `compat/MekmmWindCheck`): mekmm up to
  1.4.2 answers `checkSameBlockNearby` by reading every block of 5x5 chunks at all heights (~2M lookups per check).
  The mixin (HEAD, cancellable) answers from the loaded chunks' block entities, which is what mekmm 1.4.3 does. It
  checks the loaded mekmm version (`<= 1.4.2`, parsed from the leading digits) and does nothing for 1.4.3 and newer, so
  it can stay in once the pack updates. Toggle `mekmmWindCheck`. Written against mekmm 1.4.2 (the 1.4.3 build is only a
  rolling SNAPSHOT pre-release on GitHub as of Dec 2026).
- Every mixin is `@Pseudo` + `require = 0`, so an update that renames a target turns the patch off silently.
  `dev/PerfPatchCheck` proves they apply and match the original.
  Check needs mekanism, mekanismgenerators and mekmm 1.4.2 too (it places `mekmm:large_wind_generator` blocks and
  compares the original scan with the patch).
- **Dev check:** `build.bat runPerfCheck` (headless, game dir `run-server/`, property `foxstweaks.perfCheck`). Needs in
  `run-server/mods`: scrollshelf, faunaengine, irons_spellbooks, irons_lib, caelus, player-animation-lib, curios,
  geckolib. Writes `run-server/foxstweaks-perf-check.txt`. First run, Scroll Shelf 1.0.5 + Fauna Engine 1.3: all
  PASS; 200 full shelf reads 52 ms -> 2.7 ms, 3000 `nearest(96)` calls 685 ms -> 7 ms (synthetic, 40 POIs).
  Remove the jars afterwards.

### Shrink hotkey (`shrink/ShrinkNetwork`, `client/ShrinkKeyHandler`)

Shrink (gigabit101, 2.0.1.47) shrinks only on use of the Shrinking Device from the hand (sneak-use = self,
right-click a mob = that mob). `TOGGLE_SHRINK` (unbound) sends `ShrinkPayload` (channel version "2", optional; the
client checks `hasChannel` first, so a server without Fox's Tweaks just ignores the key). Plain press: target = the
living entity under the crosshair (`mc.hitResult`); if that is a block or miss, `ShrinkKeyHandler.pickLiving` picks again
along the view, clipping only at blocks with collision (`ClipContext.Block.COLLIDER`), so a shrunk mob inside grass
or flowers is still found; else `SELF` (-1). Shift + press: `OPEN_MENU`; the server opens
Shrink's own menu as `use` does (`shrink/ShrinkMenu`, Architectury `MenuRegistry.openExtendedMenu`). That menu reads
and saves the **main-hand** item in three places, each redirected to `ShrinkNetwork.deviceFor` (main hand if it is
the device, else `findDevice`) by a `require = 0` `@WrapOperation` on `Player.getItemInHand`:
`ShrinkDeviceContainerMixin` (`<init>`, energy bar, both sides), `ShrinkScreenMixin` (client, `buildGui`, starting
scale; it casts the stack to the device, so without the mixin a non-device main hand crashes the client) and
`ShrinkDevicePacketMixin` (`PacketShrinkDevice.lambda$handle$0`, the save). If a Shrink update moves those reads,
check that Shift still works with a non-device main hand before shipping. The server finds the device by id
`shrink:shrinking_device` (main hand, offhand, any Curios slot via `shrink/ShrinkCurios` when Curios is loaded, then
inventory). Toggle: a non-self target must be alive and pass `canInteractWithEntity(target, 3.0)` (vanilla's interact slack) (a far or stale id
is dropped, never turned into self); then `ItemShrinkDevice#use`'s logic: `hasPower` (creative always true),
then add `createModifier(getScale(stack))` when the scale attribute has no modifiers at all (Shrink's own
`isEntityShrunk` test), else remove `SHRINKING_DEVICE_ID`, then `usePower`. Those members are looked up by
reflection once; if a Shrink update renames them the key logs once and does nothing. Toggle: `shrinkHotkey`.
The device has its own Curios slot, pure data like the Temporal Pouch one: `curios/slots/shrinking_device.json` +
`curios/entities/shrinking_device.json` (behind `neoforge:mod_loaded` on `shrink`), tag
`data/curios/tags/item/shrinking_device.json` (`required: false`), icon `textures/slot/shrinking_device.png` (a
silhouette of Shrink's item texture), name `curios.identifier.shrinking_device`. Compact Machines' Personal
Shrinking Device is a different item with its own `psd` slot; it does not change size.
Dev check: `build.bat runShrinkCheck` (game dir `run-shrink/`, needs shrink, architectury, polylib, curios in its
`mods/`) presses the real keys (shrink on, off, survival without power, no device, device in the Curios slot on/off,
looked-at NoAI pig on/off, the pig at -0.9 hidden in tall grass grown back, out-of-reach pig id ignored, Shift path (`ShrinkKeyHandler.press(mc, true)`) opening
Shrink's menu with a stick in the main hand and the device only in the Curios slot, the screen's `SCALE` read from
that device, Shrink's own `PacketShrinkDevice` saving to it, settings screen) and writes
`run-shrink/foxstweaks-shrink-check.txt` + screenshots of Shrink's menu and the settings screen.

### Kaleidoscope Grilling skewer cache (`mixin/GrillingDataManagerMixin`, `mixin/SkewerRecipesMixin`)

Grilling's `GeneratedSkewerModelMixin` hooks `ItemRenderer.getModel` `RETURN` and calls
`SkewerRecipes.usesGeneratedModel(stack)` for every item drawn. That calls the private `recipes()`, which rebuilds
the whole recipe list from `GrillingDataManager.skewersForDisplay()`, which merges three maps into a new `HashMap`
and `Map.copyOf`s it. A base full of Functional Storage drawers paid that hundreds of times a frame: 6.6% of frame
time with shaders, 13% without, in a spark profile (ATM10 + DrunkGamblers, Nov 2026). Three caches, all by
identity, so nothing is hashed:

- `skewersForDisplay()` (`GrillingDataManagerMixin`, `HEAD` cancel, re-implements the merge) while the `SKEWERS`
  (datapack, replaced whole in `apply`) and `SCRIPT_SKEWERS` (KubeJS/synced, replaced whole in
  `commitScriptThreadingRecipes`/`replaceSyncedSkewerRecipes`) fields hold the same instances. `BUILT_IN_SKEWERS`
  is a constant.
- `recipes()` (`SkewerRecipesMixin`, `@WrapMethod`) by the display map instance, read through
  `GrillingDataManagerInvoker` before the original runs, so the list is never older than its key.
- `usesGeneratedModel` per `Item` for as long as the recipe list is the same instance; the answer only depends
  on the item's id. Every other `SkewerRecipes` helper gets the cached list too.

Everything targets by string with `@Shadow`s typed `Map`/`List`, so Grilling is no compile dependency. Common
section (the helpers also run on the server). Against Kaleidoscope Grilling 1.1.1; on update re-check that the two
maps are still only replaced whole, never mutated, and that `usesGeneratedModel` still reads only the item id.
Dev check: `build.bat runGrillingCheck` (game dir `run-grilling/`, needs kaleidoscope_grilling and
kaleidoscope_cookery in its `mods/`) checks parity for every item, rebuild on replace and timing, and writes
`run-grilling/foxstweaks-grilling-check.txt` (first run: 1638 items match, lookup 8152 ns → 192 ns).
Toggle: `grillingSkewerCache`.

### TACZ attachment tooltip numbers (`mixin/TaczAttachmentTooltipMixin`)

TACZ's attachment tooltip lists which stats an attachment changes ("+ ADS Time") but not by how much. Each
modifier type's `JsonProperty.initComponents()` adds `tooltip.tacz.attachment.<stat>.increase|decrease`
lines once, and `ClientAttachmentItemTooltip` reads them via `JsonProperty.getComponents()`. The mixin hooks
`getComponents` (RETURN) and returns a per-instance cached copy with the numbers appended: it matches each
line's translation key, picks that stat's `Modifier` out of `getValue()` (the value itself; `Pair` left/right
for recoil pitch/yaw and sound distance; the `InaccuracyType` map entry; or a `MoveSpeed` getter) and prints
addend in the refit screen's unit (s, kg, m, m/s, rpm, % for armor ignore), `percent` and `multiplier` as a
% change, and "scripted" when a `function` is set. TACZ types are reached only by reflection (`Pair` is
fastutil's), so no TACZ compile dependency; anything it can't read is left unchanged. Against TACZ
1.1.8-hotfix-r6; re-check the modifier classes' keys and value shapes on update. Client section. Toggle:
`taczAttachmentTooltipNumbers`.

### TACZ model fast path (`mixin/TaczBedrockCubeMixin`, `client/compat/TaczBedrockQuads`)

Ported from our TACZ fork (`watdafawx/TACZ-1.21.1`, branch `perf`) so the pack can run upstream TACZ. TACZ draws
every model cube through `BedrockCubeBox`/`BedrockCubePerFace#compile` each frame: a `Vector3f` per quad, a
`Vector4f` per vertex, and all six sides even when a side has zero area (empty per-face UV, flat side of a
zero-thickness cube) - about 25% of the default gun pack's quads. The mixin (both classes, by name) reads the
private `polygons` field reflectively once at constructor TAIL, keeps the non-zero-area quads as a flat
`float[]` (`@Unique foxstweaks$quads`) and replaces `compile` (HEAD, cancel) with an allocation-free loop. Null
copy = TACZ's own `compile` runs (toggle off at load, or the shape didn't match: one warn, then off for all
cubes). TACZ builds models on its `ClientAssetLoadDispatcher` worker pool, hence the volatile publication of the
cached reflection fields. Toggle `taczFastModelRender`, read when a model is built (F3+T to apply).

**Verify with `build.bat runTaczCheck`** (game dir `run-tacz/`, gitignored): put the upstream TACZ jar in
`run-tacz/mods` and set `EnableLazyClientAssetLoad = false` in `run-tacz/config/tacz-client.toml` (otherwise gun
models are built on first draw and the check sees only ~200 cubes). `client/dev/TaczModelCheck` (dev only,
system property `foxstweaks.taczCheck`) builds every gun display plus a few hand-made box-UV cubes, draws each
cube both ways under a rotated, non-uniformly scaled pose, and requires the fast path's quads to be TACZ's in
order (positions/normals to 1e-5 relative, colour/uv/light exact) with every skipped quad zero-area on screen.
Report: `run-tacz/foxstweaks-tacz-check.txt`. Against TACZ 1.1.8-hotfix-r7: 62,513 cubes, 375,078 → 280,880
quads, draw loop ~2x faster; a swapped normal-matrix term fails parity on ~49k cubes.

### EMI Slim (`emi/*`, `mixin/EmiSlim*Mixin`)

Merged in from the standalone EMI Slim mod (`watdafawx/emi-slim` 0.1.1, now retired). Against EMI 1.1.24.

- **Tag lists shared** (`emiShareTagLists`): `EmiTags#getValues` is wrapped so every `TagEmiIngredient` of a tag
  holds one `SharedTagList`. EMI and plugins mutate stacks they got from an ingredient (`setRemainder`,
  `setAmount`, `setChance`, `comparison`), so `EmiSlimStackMixin` calls `TagShare.beforeChange` first: the
  ingredient the stack was reached through (thread-local `LAST`, set in `getEmiStacks` of `TagEmiIngredient` and
  `ListEmiIngredient`) gets its own list still holding the stack, and the shared list gets an unchanged copy in
  that slot. `ListEmiIngredient`'s flat `fullList` is rebuilt when `TagShare.epoch` moved.
- **Component patches interned** (`emiInternPatches`): `ItemEmiStack`'s `componentChanges` goes through a weak
  Guava interner. Stacks themselves are never shared.
- **Toggles are latched per EMI reload** (`EmiSlim.latch`, from `EmiStackList#clear` HEAD), not read live:
  switching sharing off mid-load would stop owner tracking while shared lists exist. Sharing also stays off if
  `EmiStack`, `TagEmiIngredient` or `ListEmiIngredient` don't implement our interfaces, i.e. their mixins didn't
  apply; sharing without owner tracking would leak one recipe's remainder into every recipe of that tag.
- The `emi/` classes import EMI types and are only reached from EMI mixins.

**Verify with `build.bat runEmiSlimCheck`** (game dir `run-emi/`, gitignored, EMI jar in `run-emi/mods`).
`client/dev/EmiSlimCheck` (dev only, property `foxstweaks.emiSlimCheck`) makes a flat world and checks sharing,
that a change through an owner reaches only that owner (direct, picked-out stack, via `ListEmiIngredient`), patch
interning, and that real recipe tag inputs mostly share. Report: `run-emi/foxstweaks-emislim-check.txt`. Proven
able to fail: both toggles off fails the 5 sharing/interning checks; disabling owner tracking fails the 3 owner
checks. Measured as the standalone mod on TNP Limitless 8 (live heap 60 s after "Reloaded EMI"): 14,209 → 13,739
MB, `ItemEmiStack` 12.49 M → 6.35 M, `DataComponentPatch` 2.59 M → 0.16 M. The log line `EMI Slim: tag lists
built ...` after each EMI bake shows it working in a pack.

### Iris shader settings search (`client/compat/IrisSettingsSearch`)

Iris' shader pack screen nests its settings in sub-menus and offers no search, so finding one option
means remembering which menu it lives in. `IrisShaderScreenSearchMixin` adds an `EditBox` under the
settings list (list top +20, height -20, so nothing overlaps) and `IrisOptionListSearchMixin` replaces
the list's `rebuild` (`@Inject` on the `OptionMenuConstructor.constructAndApplyToScreen` call,
`cancellable`, `require = 0`) with search results while the query is not blank.

- Results are Iris' **own** option widgets gathered from every `OptionMenuElementScreen` (main screen
  plus `subScreens`), so a click changes the setting exactly as in its menu and still waits for
  Apply/Done. Rows are grouped under the menu each one lives in, capped at 80.
- Matching: every word must hit the option's name, its id (`COLORED_LIGHTING`), its description or its
  menu name - substring first, else letters in order (`clrlight`). A grey inline completion suggests the
  best prefix match; Esc clears the query before it closes the screen.
- One screen is open at a time, so the query lives in a static (`IrisSettingsSearch.query`) and is reset
  in the screen's constructor `TAIL`. The search box is only added while the settings (not the pack
  list) are open, i.e. `optionMenuOpen`.
- Iris types are compile-only (`iris_version`) and appear both in the mixins and in `IrisSettingsSearch`/
  `IrisSearchList`; both mixins are `remap = false` and `require = 0`, so an Iris update drops the
  feature instead of crashing. Toggle: `irisSettingsSearch`. Client section.

### FPS hotspots (`client/perf/FpsProfiler`, `FpsOverlayRenderer`, `FpsReportScreen`, `FpsActions`)

`/foxstweaks fps [seconds|stop|clear|report]` (or `/sparkc profiler`, via `SparkCommandHookMixin`) times every
`EntityRenderDispatcher#render` / `BlockEntityRenderDispatcher#render` (two mixins, one volatile read when off).
Data is per-instance `Hotspot`s plus per-type `Group`s; shares and "+FPS" need the whole-frame time, measured between
`RenderFrameEvent.Pre`s (gaps over 1 s ignored). Rules that are easy to break:

- **The local player and camera entity are never hotspots** (`playerMicros()` reports them): in first person only a shader
  pack's shadow pass draws them. Entities not in `mc.level` (`getEntity(id) != entity`) are dropped: GUI paper-dolls share ids.
- **Times are self time** (child stack per depth), so nested dispatcher calls are not counted twice.
- **Labels**: ranked, top 20 within 160 blocks, constant screen size (`0.003 * clamp(dist, 2, 120)`). Not every box has a label by design.
- **Chat buttons run client commands** (`/foxstweaks fps look|tp|show ...`, 1-based rank in `getInstances()`/`getGroups()`).
  The report screen opens a tick later (`pendingReport`) because the chat screen closes itself after a command.
- Teleport = real `/tp @s x y z facing ...` to a collision-free spot (`FpsActions.findSpot`), only when `hasPermissions(2)`.
- **Verified in game** (rig, `build.bat runFpsCheck`, `client/dev/FpsCheck`): scan, player excluded from hotspots, by-type groups, report screen at GUI scale 2 and 3, show type / item beam, `look` / `tp` / `show off` / `clear` through real client commands, ignore type. Labels use a drop shadow, not the font backdrop (it z-fought and dimmed the text tail). Not checked: label size under a shader pack.

### Tab performance cards (`perf/PerfOverlayRenderer`, `client/PerfOverlayMover`, `client/PerfOverlayScreen`)

The two cards (Server / Client) are drawn from `RenderGuiLayerEvent.Post(TAB_LIST)` and positioned by
`Config.perfOverlayPlacement`: `flank` (default) puts Server left of the player list and Client right, falling
back to centred below it when the list is too wide, and every other value (`topLeft` … `bottomRight`) pins the
pair to that edge or corner as a stacked block and ignores the player list entirely. `perfOverlayOffsetX/Y` move
the pinned block (`anchorX`/`anchorY` give the base position, `clampX`/`clampY` keep it on screen), and
`perfOverlayServerCard`/`perfOverlayClientCard` hide either card.

Moving it in game: `key.foxstweaks.move_perf_overlay` (unbound) — pressed while the Tab overlay is up it cycles
the seven presets and writes them with `Config.setPerfOverlayPosition` (which also `SPEC.save()`s), and pressed
anywhere else it opens `PerfOverlayScreen`, where the block is dragged (or arrow-keyed, Shift = 1px) and released;
release snaps to the nearest edge/corner preset and stores the remainder as a pixel offset, so the config stays
readable. A pinned placement also draws `Move: <key>` under the block, so the key is discoverable.

Minecraft hides and locks the cursor while no screen is open, which is why dragging happens in a screen rather
than on the HUD; there is no mouse position to drag with on the Tab overlay itself.

Dev check: `build.bat runConfigCheck` opens `PerfOverlayScreen`, drags the block, and asserts the config took the
new placement. The cards' own rendering is not covered — it needs a live world and a held Tab.

### Mob & Chunk Loader and Apotheosis tiers (`anchor/`, `compat/ApothicAnchorTier`, two mixins)

The anchor (`SpawnAnchorItem`, the craftable dummy, and `/foxstweaks anchor add|remove|list|tp`) registers a
force-tick ticket per chunk square and answers the proximity checks `ChunkMap`, `ServerLevel` and
`NaturalSpawner` ask (`ChunkMapAnchorMixin`, `ServerLevelAnchorMixin`, `NaturalSpawnerAnchorMixin`), so a loaded
farm keeps spawning, random-ticking and not despawning with nobody around.

**Apotheosis has no such notion.** It takes the world tier from the nearest player *in the dimension*
(`ApothMobEvents#finalizeMobSpawns`, `getNearestPlayer(x,y,z,-1,false)`), and that one value drives everything:
tier augments, elites and invaders. With nobody in the dimension the handler bails out at its first line; with
someone 600 blocks away it uses their tier and rejects invader (boss) spawns as too far. `AnchorTier` therefore
hands Apotheosis a stand-in player at the spawn that carries the anchor's tier:

- `AnchorTier.replace(real, level, pos)` — keeps the real player when one is within
  `spawnAnchorsTierPlayerRange` (128), otherwise asks `compat/ApothicAnchorTier` for a stand-in for the nearest
  tier-carrying anchor.
- `ApothicAnchorTier.forAnchor` uses `FakePlayerFactory.get(level, profile)` and sets
  `Apoth.Attachments.WORLD_TIER` directly — **never** `WorldTier.setTier`, which sends a packet, runs tier
  augments and awards a statistic on any `ServerPlayer`. The stand-in is moved to the spawn position, so
  Apotheosis' own distance checks pass, and marked creative so `AdventureConfig.bossAutoAggro` does not target it.
- **Profile UUID matters.** `WorldTier.getTier(FakePlayer)` looks the real player up by UUID and overwrites the
  attachment, which is how "follow the owner" works for free. A tier pinned with `/foxstweaks anchor tier` must
  therefore use an anchor-derived UUID (`UUID.nameUUIDFromBytes("foxstweaks:anchor:" + name)`), or an online
  owner's live tier would silently replace the pin — that bug cost a debugging round.

**Three hooks, all `require = 0` and targeted by string** (`ApothMobEventsTierMixin`, `ApothSurfaceTypeTierMixin`):

| Hook | Why |
|---|---|
| `ApothMobEvents#finalizeMobSpawns`, the `getNearestPlayer` call | the tier/elite/boss decision itself |
| `ApothMobEvents#delayedEliteMobs`, `getPlayerByUUID` + `getNearestPlayer` | elites transform on entity join, by UUID; a stand-in is not a real player, so an offline owner's elite would never transform (it keeps `apoth.miniboss` as a String) |
| `SurfaceType#skyOrSameVerticalSlice`, its own `getNearestPlayer` | that method dereferences the result with no null check. Unreachable while Apotheosis' bail-out protects it, but hook 1 deliberately gets past the bail-out, so a roofed farm with nobody online would NPE (Overworld's default surface rule is this one). Answering with the stand-in also makes its 8-block vertical-slice test pass. |

`AdventureEvents#applyMissedTierAugments` is *not* hooked: it only runs for mobs that never went through
`finalizeMobSpawns`, which is not the farm path.

**Config**: `spawnAnchorsApotheosisTier` (default on) and `spawnAnchorsTierPlayerRange` (128, 0 = the anchor
always wins). **Commands**: `/foxstweaks anchor tier <name> <haven|frontier|ascent|summit|pinnacle|owner|off>`
(`owner` follows the placer again), and `anchor list` shows each anchor's tier and mode. **GUI**: the loader screen
has a `Tier:` button that cycles off → haven → … → pinnacle → follows owner (disabled and labelled
`needs Apotheosis` without it) and a `Name: shown/hidden` toggle for the floating nametag
(`SpawnDummyEvents.applyState` sets `setCustomNameVisible`; the tag is `foxstweaks_anchor_hide_name`). Both controls
send `UpdateAnchorPayload`, whose registrar is version **"2"** since the payloads grew those fields; a v1 client
simply cannot open the screen and nothing breaks. An unscoreable tier string in an update is *ignored* (the anchor
keeps its own) rather than rejecting the whole update, so radius/name/status still apply - that distinction cost a
round: rejecting the update made the name toggle look broken on a pack without Apotheosis. Anchors that existed
before 1.36.0 carry no tier until one is set; a player-placed dummy captures the placer and their tier on
placement (`SpawnDummyEvents.initDummy`, tags `foxstweaks_anchor_owner|owner_name|tier|follow_owner`).
`SpawnDummyEvents.applyState` rebuilds the anchor record on every GUI click, so it must carry those tags over or
a radius change silently clears the owner. Screen code must stay on the **client thread**: opening it from a
`onServer(...)` block makes the render thread draw a screen whose `minecraft` field is still null (that crashed
the tier check once).

**Not carried**: luck, game stages, and the owner's invader cooldown only when they are online. That last one is
deliberate — the stand-in shares the owner's cooldown instead of handing each anchor a fresh one, so an offline
farm cannot spawn invaders faster than the owner could standing there.

**Telling the owner when it breaks** (`anchor/AnchorTierNotice`, `compat/ApothicHookProbe`): because every hook is
`require = 0`, an Apotheosis update that renames or moves a target would otherwise turn the feature off without a
word. On `ServerStartedEvent` the mod probes the three targets by reflection (class present, method name and
event parameter unchanged), resolves `Apoth.Attachments.WORLD_TIER` and `WorldTier.values()`, and:

- logs `Spawn anchor Apotheosis tier support fits Apotheosis <version> (N anchor(s) carrying a tier)` when healthy;
- logs a `WARN` naming the part that moved when not, and sends that same line once per operator
  (permission 2+, once per session) in chat on join - `[Fox's Tweaks] Apotheosis <version> no longer fits ...`;
- still speaks up if the feature is switched off or Apotheosis was removed while anchors carry a tier
  (info level, no chat).

The probe verifies declarations, not bytecode: a method that kept its name and signature but lost the
`getNearestPlayer` call inside it looks fine to it, which is what `runAnchorTierCheck` is for. `-PfakeBreak`
(`-Dfoxstweaks.anchorTier.fakeBreak=true`) makes the probe report a fabricated break so the warning and the chat
line can be checked without waiting for a real update; it must be removed from `AnchorTier.probe` only if the probe
itself is rewritten.

**Dev check**: `build.bat runAnchorTierCheck` (game dir `run-anchor-tier/`; put Apotheosis, ApothicAttributes and
Placebo in its `mods/`). `client/dev/AnchorTierCheck` builds a roofed farm, pins the anchor to Pinnacle, moves the
only player 600 blocks away and runs the exact call Dreadful Dirt makes
(`EventHooks.finalizeMobSpawn(..., MobSpawnType.NATURAL, null)`), then asserts the `apotheosis:pinnacle/armor`
modifier appears (300/300), that an invader spawns (`apoth.boss`), that turning the tier off stops it, and that it
still works with the player in the Nether. It also clicks the GUI's `Tier:` button and asserts the anchor data
changed, which is the only coverage of that payload with Apotheosis present. `-PtierOff`
(`-Dfoxstweaks.anchorTier.off=true`) runs the same check with the path disabled and must fail all three tier
assertions - it does. Report: `run-anchor-tier/foxstweaks-anchortier-check.txt`. `runAnchorCheck` (game dir
`run-anchor/`, no mods) covers the rest of the screen: it clicks the name toggle and asserts the tier button is
disabled without Apotheosis.

Two things that cost time and are easy to trip over again: **spawn the test mobs across a floor, not stacked in
one block** — Apotheosis' boss placement runs `checkSpawnObstruction`, which is false when a mob already occupies
the spot, so a single-block pile reports zero bosses and looks like a broken hook; and **`Apotheosis.LOGGER.debug`
is filtered**, so its `APOTH_DEBUG_MOBS` branch prints nothing useful — reproduce the gates in the check instead
(the `invader sample` line does that).

### Holograms (`hologram/*`, `client/Hologram{Client,Renderer,Screen}`)

A hologram is a block drawn in world as decoration: no collision, no light, no block entity, no tick, nothing
to break. That is not a special case - it is the whole design. `HologramSpec` is one saved row, `HologramData`
is a per-dimension `SavedData`, and `HologramRenderer` draws it with a single `BlockRenderDispatcher#renderSingleBlock`
call at `AFTER_TRANSLUCENT_BLOCKS`. An idle hologram costs nothing; a visible one costs one model draw.

**Everything is server-authoritative and nothing in the world exists to click.** `HologramPick` ray-tests the
player's eye/look against the stored `AABB`s, and both sides run it: the server to decide what a right-click did,
the client to draw the outline. That is why there is no marker entity (unlike the Mob & Chunk Loader's armor
stand) and no client-sent id the server has to trust.

**The state picker is generic, and that is the point.** `HologramStates` turns a block name plus
property/value pairs back into a `BlockState` and lists its properties one at a time. Never enumerate
`BlockState`s: redstone wire has 1296 of them and glow lichen 1024. AE2's controller is the shape this was
built for - `state` (`offline`/`online`/`conflicted`) x `type` (`block`/`column_x|y|z`/`inside_a|b`), a plain
multipart model, with the pulsing lights baked into `controller_lights.png.mcmeta`. Its animation therefore
runs anywhere the model is drawn, with no AE2 code and no block entity renderer. Verified against AE2 19.2.18.

**Not covered (next phase):** block entity renderers. `HologramScreen` filters the picker to
`RenderShape.MODEL` blocks, so chests/signs/ber-only blocks are simply absent rather than drawing nothing.
A BE tier needs a fake `ClientLevel`, `BlockEntityType#create(pos, state)` and manual ticking; treat it as
risky and keep it behind its own toggle.

**Live preview, no packet per click.** The open editor pushes its edited copy through
`HologramClient#setPreview`, which the world renderer substitutes for the saved row by id. `Done` sends
`HologramActionPayload` (registrar `"1"`, `optional()`), `Delete` sends the same payload with `DELETE`, and
closing with Esc drops the preview. The client is never trusted for identity: the server rebuilds the spec
from the stored row and only takes the presentation fields.

**The editor is two small edge panels, and the middle of the screen is deliberately empty.** One window
wide enough for a block grid plus every control covered half the screen at a normal GUI scale, which
defeats the point of editing something you are looking at. So: block grid + its blockstate properties on the
left, values on the right (`Look` / `Motion` / `Display` tabs), and the hologram visible between them. Both
panel widths and the grid's column count come from the screen width (`HologramScreen#init`), and the dev
check asserts the gap stays >= 90px, because a layout that only fits one GUI scale is a bug waiting for
someone to play at scale 4.

Two more things that are not cosmetic:

- **`renderBackground` is overridden to a light tint on purpose.** Vanilla's screen background blurs the
  world, which makes the live preview unreadable. If a future change reinstates `renderBackground`, the
  editor goes back to being useless. (Drawing into the blur stratum also washes the panel out, since the
  blur is applied at the next flush.)
- **Every numeric row takes the mouse wheel**, and one `Step` multiplier (x1/x2/x5/x10) scales all of them:
  the natural increment differs per field (size 0.25, angles 15 degrees, range 8 blocks), so scrolling must
  be fast when roughing in and fine when fixing. Property rows in the block panel cycle under the wheel too.
  `Display > Preview in front` additionally draws the edited hologram a few blocks in front of the camera
  (`HologramRenderer#drawAnchoredPreview`), for when the real one is behind you or out of view.

**Effects are pose and colour maths, not a shader.** `HologramEffect` is a list of layers (TINT, FLICKER,
TREMOR, WOBBLE, JUMP) and `HologramAnim` is every curve as a pure function of time, kept out of the renderer
so the dev check can assert the maths directly. Deliberate limits, all of them because a real post-process
would need a framebuffer per hologram and would fight every shader pack:

- **No alpha fade.** Most block render types do not blend, so alpha is ignored. `FLICKER` hides whole frames
  instead, and the walk-in animation is geometry (grow + settle), not transparency.
- **TINT is a vertex-colour multiply** (`client/TintedBuffer` wraps the `MultiBufferSource` and scales
  `setColor`). One multiply per vertex, no second pass, no render-type swap.
- **No true distortion/warp.** `WOBBLE` oscillates scale and `TREMOR` jitters rotation; both read as a
  wobbling projection without needing to sample the screen.

**Walk-in reveal is client-side.** `appearRadius` (0 = always visible) plus a fixed 0.6 s grow-in:
`HologramClient#updateAppear` advances a per-hologram progress toward whether any player is inside the
radius, and the renderer scales/raises the hologram by the eased progress. Nothing is sent to the server -
each client animates its own copy, which is the only correct behaviour when different players are near
different holograms.

**Measured cost** (`runHologramCheck`, rig, 1920x1080, 48 holograms all in view at once):
`48 plain 132 us/frame`, `48 with 4 effect layers each 135 us/frame`, `after removal 4 us` - i.e. ~2.7 us of
CPU per visible hologram, and the effect layers are inside the noise. Measure the pass, not the frame: the
frame sat at 8.44 ms in every round because the window is vsynced/GPU-bound, which made whole-frame timing
useless. `HologramRenderer#lastPassNanos` is what the benchmark reads.

**Content parts: one hologram can hold a block, an entity and particles at once.** `HologramPart` is a list on
the spec, and offsets are **fractional blocks** (`float`), unlike the hologram's own `BlockPos` - that is the
whole reason the type exists, because "a zombie standing on a pedestal, with sparks at its feet" cannot be
expressed with three holograms a block apart, and three separate holograms cannot stay in step when they
flicker or grow in. The parent keeps transform, effects and appear radius; a part only says what it is, where
it sits, how big and which way it faces (`HologramPart.MAX_PARTS` = 4).

- **The base block stays special** (`block` + `props`, driven by the block grid). A hologram whose base is
  `minecraft:air` is legal and draws only its parts - that is how you make an entity-only display
  (`/foxstweaks hologram add minecraft:air`, then add an entity part). `HologramStates#blockName` exists for
  that: `nameOf` answers `""` for air, which would make `fromTag` reject the row.
- **Entity parts are real entities that are never added to the level** (`client/HologramEntities`): one cached
  instance per type, `setPos` + a synthetic `tickCount` for idle animation, `setNoGravity`, and
  `EntityRenderDispatcher#prepare` called before `render` because nametag renderers read the camera. No AI, no
  ticking, no collisions, nothing saved. Creating an instance per draw would allocate at frame rate.
- **Particle parts spawn from the client tick, not the render pass** (`HologramClient#emitParticles`): particles
  are stateful, so adding them per frame would multiply the count by the frame rate. Every other tick is 10/s
  per part. Only `SimpleParticleType` entries are offered; block/item particles need an options object the
  editor cannot fill in yet.
- **Editor**: the Parts tab has one "Add" row (wheel picks the entry, right-click changes block/entity/particle,
  click adds) and one row per part (wheel = 0.25-block vertical nudge, click = cycle centre/4 sides, right-click
  = remove). New parts start on top of the base (`offsetY = scale`) because a 2.5x hologram swallows anything
  placed at y=1.

**Batching was measured, not assumed - and it would not pay.** 48 identical blocks cost ~120 us/frame of CPU;
the same 48 with 48 *distinct* models cost ~160-188 us. The difference is more quads per model and more render
types, not model lookup, so batching by state (which can only merge identical states) has nothing to give back.
Per-draw cost is vertex emission: ~2.5 us per visible hologram. What *does* pay is **frustum culling**
(`event.getFrustum().isVisible(spec.box())` before any pose work): 48 holograms behind the player cost ~2 us,
i.e. nothing. The dev check measures all four rounds and fails if the numbers move the wrong way.

**Block entities: the hologram carries data, not just a block id.** Chests, signs, beds, banners, shulker boxes
and most modded machines draw **only** through a `BlockEntityRenderer`, so `renderSingleBlock` gives nothing.
`HologramSpec#data` is a `CompoundTag` captured with `saveWithoutMetadata` from the block the wand was pointed
at, and `client/HologramBlockEntities` turns it back into an instance on the client:

- created via `EntityBlock#newBlockEntity(pos, state)` (not `BlockEntityType#create`, which needs the type id),
- `setLevel(clientLevel)` so renderers that ask for a level work, `loadWithComponents(data, registries)`,
- cached per hologram id and rebuilt when the tag's hash changes,
- ticked by hand through `EntityBlock#getTicker` so chest lids open and machine LEDs blink,
- rendered by calling `BlockEntityRenderer#render` **directly**: the dispatcher's own `render` translates by
  `be pos - camera`, which fights the pose the hologram already built. The renderer expects a pose at the
  block's corner, exactly like a model, so both paths share the same pose.

`Holograms.MAX_DATA_BYTES` (64 KB) caps what is kept: a chest hologram otherwise copies its whole contents
into the world file and syncs them to every client for a decoration. The picker now offers
`ENTITYBLOCK_ANIMATED` blocks, which it previously filtered out entirely.

**Verified**: a chest with diamonds in it round-trips its contents and renders; the same block placed next to
its hologram looks identical. **Not verified**: capability/grid-backed state. AE2's drive captures only
`inv` + `priority` (its LED status is derived at render time from the grid, not saved), so a *powered* drive's
lights reproducing is still open - that needs a networked AE2 setup to settle, and is the per-mod work this
approach cannot avoid. Its casing builds, renders and draws through its own renderer.

**Config**: server `hologramsEnabled`, `hologramsMaxPerDimension`, `hologramsMaxRenderDistance`; common
`hologramRenderCap` (a client-side ceiling over every hologram's own range). All four need labels, which the
config-check dev run asserts.

**Dev check**: `build.bat runHologramCheck` (game dir `run-hologram/`; put AE2 + GuideME in `mods/` for the
`ae2:controller` half). `client/dev/HologramCheck` creates a hologram through the real command, opens the real
editor through the real command, asserts the panel gap, the wheel+Step arithmetic, the property cycle, the
effect layers and the appear radius, saves, asserts the server took the change, walks out of and back into the
appear radius, then benchmarks 48 holograms (plain, with four effect layers, and after removal) and writes
the report. Screenshots: editor tabs, effect tab, world views, AE2. Report + screenshots: `run-hologram/`.
The screen exposes `current()`, `currentProperties()`, `devCycleProperty`, `devSetScale`, `devSetSpin`,
`devTab`, `devStepIndex`, `devRowCount`, `devScrollRow`, `devRemoveEffect`, `devGridCols` and `devFreeWidth`.
Screenshots land in `run-hologram/screenshots/`, not the run root.

**Animations (1.41.0).** Layers and groups hold a list of `HologramEffect`s that mixes FX, motion (SPIN, SWAY, BOB, ORBIT,
SLIDE, BREATHE, HEARTBEAT, FLIP, BOUNCE) and entity animations (WALK, ATTACK, HURT, DEATH, SNEAK); each has strength, speed,
axis and phase. `HologramAnim.motion(effects, seconds)` is the pure maths, `HologramEntities.applyAnimations` drives the
entity pose. Legacy `spin`/`hover` fields still render (saves are not migrated; the editor offers a convert button).
Entity age **must** come from the hologram clock for both ticks and partial tick, never the game timer's partial tick,
or idle animation stutters. The editor opens the studio camera framed on the hologram (`HologramCamera.frame`, key F; `clearSpot` picks the first collision-free spot with a clear ray to the hologram from a fan of angles/heights, pulls in before walls down to 1.5 blocks, else the player's eye; checked by the corridor/shaft steps of `runHologramSimpleCheck`);
chat opens through `HologramChatScreen`, which restores the same editor instance. `runHologramCheck` covers the editor UI
(`devClick` presses real buttons) and frame smoothness (`HologramRenderer.lastEntityTicks`).

**Triggers (1.42.0).** `HologramEffect.trigger()` (`Trigger`: ALWAYS, DAY, NIGHT, RAIN, THUNDER, JUKEBOX, MUSIC, MOB_DIED; NBT key
`when`, only written when not ALWAYS). `client/HologramTriggers.resolve(effects, spec, seconds)` turns an effect list into what to
draw now: strength scaled by an eased gate, dropped when the gate is shut, returns the same list when nothing has a trigger. It is
called wherever effects are read (renderer groups/layers/entity anims, particle emitter). State is per effect instance (identity), so
pasted copies that share an instance share state. A SPIN keeps its own clock (gate-time) so it holds its angle while shut. Jukebox
follows `SoundSource.RECORDS` sounds (the client block entity does not carry the disc), music follows `SoundSource.MUSIC`, both via
`PlaySoundEvent` and pruned by `SoundManager.isActive`; deaths are scanned from `deathTime` only while a MOB_DIED effect is drawn.
The rig has no audio device, so the check injects the record with `HologramTriggers.devRecord`.

**Simple mode (1.73.0).** The Creator opens in simple mode by default (`HologramEditorPrefs.simpleEditor`, `renderSimple`): start cards on a fresh hologram (one effect-less BLOCK layer, `looksFresh`), a parts list, Move/Turn/Size, and one bottom bar per part kind (`simpleDock`, `textDock`). Since 1.82.0 it is the only editor (Advanced and the Studio are gone). Dev check `build.bat runHologramSimpleCheck` (`run-hologram-simple/`).
**Batch 2 (1.83.0):**
- **Part names:** `HologramLayer.name` (NBT `name`, `MAX_NAME` 32, `shortName()` prefers it). Double-click a part row (350 ms) or F2 starts `startRenamePart`; the rename reuses `groupBox` (`renamingLayer` vs `renamingGroup`, `renaming()`), Enter/click-away commits through `HologramScreen#creatorRenameLayer` (one undo), Esc cancels. `HologramScreen#copyName` numbers duplicates ("X 2").
- **Drawer order:** kind section first (`shapeTitle`), then *SIZE & STRETCH* (`renderPartSize`: Part size, Stretch W/H/D, Glow, Visible; W/H/D hidden when meaningless, `flatInDepth`), PLACE, then LOOKS/COLOUR/EFFECTS (all three skipped on PARTICLE), MOTION, STACK, MUSIC, REPEAT. REVEAL is root-only. Circle/FX palette is `paletteRow` in COLOUR; `ownColoursLine` is the kind-aware None caption. Kind sections use kind words, never a second "Size"/"Width"/"Glow".
- **Vocabulary (player-facing):** "part" never "layer", root = "Whole hologram", text presets = "Styles", LOOK FX = "EFFECTS", text tab "Extras", trigger "Always". No "Simple" tooltip prefixes: checks click by tooltip prefix, so a renamed tooltip means updating every `devClick`/`click(...)` that uses it (grep the dev checks).
- **Layout:** parts list from `panelTop`, width 18% clamped 110-170; `dockCompact()` (drawer open but not beside the dock) draws only each dock's first row; text dock font row is `fontRow` (◂ name ▸, *All fonts…*).
- **Audio panel:** editor font, body below the meter scrolls (`bodyScroll`, scissor, wheel), footer button "Back". Hooks `devScrollBody`, `devBodyMax`.
- Checked in `runHologramSimpleHCheck` section 6b (rename/undo/Esc/F2, duplicate suffix, SIZE & STRETCH rows, audio scroll at GUI 4, autoScale values; the server spec compare includes names).
**Batch 3 (1.84.0):**
- **Part menu:** right-click on a part row calls `openPartMenu` (selects the row first when it is not in the selection; every entry acts on the selection through the `creator*Selection` bridges). Drawn by `renderCtxMenu` after the `···` menu, at the mouse (`lastMouseX/Y`, set in `mouseClicked`); entry tooltips are `Menu: <tip>` (checks click `Menu: Remove`). A click outside closes it and is swallowed; Esc closes it first; `gizmoCovered` lists its rect. Only Delete removes parts (Backspace is the timeline's key-delete only).
- **Hit flags, not tooltip text:** `Hit.cycles` (`.cyc()`) marks controls whose right-click steps backwards; `Hit.menuToggle` marks the `···` button so its click is not taken as "outside the menu". Never key behaviour on tooltip wording again.
- **Gizmo keys:** 1-3 only; pressing the lit mode again sets OFF. Key 4 is gone.
- **Wheel undo:** `mouseScrolled` pushes one undo per burst: same control key (tooltip@x,y + target), < 700 ms since the last notch, and `creatorUndoTop()` still the step it pushed.
- **Toasts:** `mixin/HologramToastDeferMixin` cancels `ToastComponent#render` while `HologramEditorScale.isEditor(screen)`; toasts queue and show after the editor closes.
- **Timeline box:** `tlBoxValue` parses (time: `parseNumber`, optional `s`; TINT hex; VISIBLE on/off/yes/no/1/0); bad text = red border, Enter keeps it open; `tlCommitBox` clamps time to 0..length and value to the prop's range with a "limited" toast.
- **Curve graph range** (`tlCurveLo/Hi`) is recomputed from the handles and 61 eased samples whenever no drag runs (frozen during a drag so the graph does not move under the mouse).
- **Names:** `HologramLayer.assetNames` (hash -> library name) is filled by `HologramAssets.rememberNames` from every listing; the Creator asks once per session (`learnNames`) when the hologram has picture/model parts and no other listing is pending. TEXT `shortName` strips markup (`HologramTextMarkup.strip`).
- Motion presets sit under a *Presets* caption with plain chip labels ("~" is the mixed-value hint).
- Checked by `runHologramSimpleHCheck` section 7d (Backspace, keys 1-4, part menu + Esc, wheel burst = one undo, text names), `runHologramSimpleGCheck` (menu Remove on a selected / unselected row), `runHologramTimeline2Check` (bad text red, clamped time + undo) and `runHologramSimpleECheck` (graph range follows y1 = 3, y2 = -2). Toast deferral is not asserted (no hook on the toast queue).
**Batch 4-A (1.85.0):** pick, lock, readout, arrange.
(1) **World pick:** a left click on the 3D view (not over a panel, popover or control: `overWorld`, the same test as
`gizmoCovered`) selects the part whose `HologramSpec#partBox` the studio-camera ray hits first
(`HologramScreen#creatorPickPart`; box inflated 0.03, hidden and locked parts skipped, solo-excluded parts skipped). The click
is **release-based** (`HologramCreatorScreen#worldPick`): the press is remembered in `mouseClicked` only when the point is not covered
and no gizmo handle took it, the pick happens in `mouseReleased` when the mouse moved <= 3 px, so orbit drags with the same
button still work. Gizmo handles win over parts (the press goes to the gizmo first). Shift/Ctrl+click toggles in the
multi-selection (`creatorToggleLayerSelection`), a click on empty world does nothing. Hovering a pickable part sets
`HologramRenderer.hoverLayer`, i.e. the same gold outline as hovering its row (`worldHover`).
(2) **Lock:** `HologramLayer.locked` (NBT `lock`, written only when true, default false, in every `with*` helper, equality,
duplicate and clipboard). A locked part is not pickable, not moved by the gizmo (`creatorPrimaryLocked` hides the handles,
`gizmoCenter`/`multiBegin` skip it when the gizmo follows a multi-selection) and is skipped by Align/Distribute. Toggle: pixel padlock
on the part row (`lockIcon`, tooltip `Lock part: <name> ...` / `Unlock part: <name> ...`, `noUndo` hit, name width reserves
`rowReserve`) and "Lock"/"Unlock" in the part menu (tip `Lock: ...`). `HologramScreen#creatorToggleLocked` acts on the **whole
selection** (new state = opposite of the clicked part's), one undo step. A check that wants one part locked must select it alone first.
(3) **Gizmo readout:** `HologramGizmo#readout()` while a drag runs: Move `+1.25, 0, -0.5`, Turn `15°`, Size `×1.50`
(fields `curOffsetX/Y/Z`, `curAngle`, `curScale`, set in `beginDrag`/`updateDrag`). `HologramCreatorScreen#drawGizmoReadout` tries,
in order, the four corners 14 px from the pivot, then spots just outside the handles' screen bounds (`HologramGizmo#handleBounds`),
and takes the first that is on screen, not `gizmoCovered` and touches no handle line, ring, tip or axis letter
(`HologramGizmo#overlapsHandles`, from the last render's segments + `tipBoxes`, 2 px slack); if none, pivot + (14, 14) clamped.
Never over a panel. `noteFit("readout", ...)`; `devReadoutOverHandles` is asserted for Move/Turn/Size and at GUI 2/3/4 (1.86.1).
(4) **Align / distribute:** part menu "Arrange ▸" (enabled with >= 2 arrangeable parts, shown with 2+ selected) -> Align X/Y/Z ▸ (Min,
Centre, Max) and Distribute X/Y/Z (3+), each level swapped in by `swapCtxMenu` (`openArrangeMenu`, `openAlignMenu`, `backToPartMenu`).
`HologramScreen#creatorAlign(axis, mode)` / `creatorDistribute(axis)` move offsets of `arrangeIndices()` (selected, not covered by a
selected group, not locked), return false and push **no** undo when nothing changes, else one undo step, `tlAutoKey()` and `refresh()`.
Distribute keeps the outer two and spaces the others evenly in their current order.
Dev check `build.bat runHologramSimpleJCheck` (`run-hologram-simple-j/`, 225 checks): world pick (plain, Shift, empty, drag, over a panel,
hover), hidden/locked not pickable, lock icon/menu/undo/redo, gizmo refused, multi-selection skip, readout for Move/Turn/Size, handles
beat parts, Align/Distribute direct and through the menu, locked and covered parts skipped, readout/menu fit at GUI 2/3/4 on 1920x1080,
server spec equals the editor's and keeps `lock` on one part. Hooks: `devPickAt`, `devWorldClick`, `devWorldHoverPart`,
`devReadoutShown/Rect`, `devOpenPartMenu`, `devMenuLabels/Pick/Rect`, `devAlign`, `devDistribute`, `devToggleLocked`, `devPartScreen`.
Note for checks: a gizmo handle under a side panel is not clickable, so after changing the GUI scale re-frame with F (wait ~20 ticks).
**Batch 4-C (1.86.0):**
- **Shortcut sheet** (`HologramCreatorScreen#openShortcuts`, `renderShortcuts`, list `SHORTCUTS`): `?` (Shift+/) opens it when no text box has focus (`textFocused`; a `?` typed into a box is a letter), and so does the `···` entry *Shortcuts*. A centred overlay of the editor's real keys in five groups (Parts, Gizmo, Camera, Timeline, Editing). It is **modal** like the discard prompt (`modalUp`: other hits, keys and clicks are dead, listed in `gizmoCovered`); Esc, the *Close* button or a click outside shut it; a second `?` does nothing; it scrolls when the window is small. **`SHORTCUTS` is a hand-kept list**: when a key is added or changed (the sibling batches add some), edit the list in the same change, and never list a key that does not work.
- **Styles search** (`lookSearch`, `filteredLooks`, `sideLooks`): a box at the top of the *All styles* side panel filters the tiles by name (substring, case-insensitive). Esc clears the query first, the next Esc closes the panel; closing also clears it. Hooks `devLookSearch`, `devLookNames`, `devLookSearchText`, `devLookSearchFocused`.
- **Blueprints** (`HologramEditorPrefs.blueprints/addBlueprint/removeBlueprint`, `MAX_BLUEPRINTS` 24; `HologramScreen#creatorBlueprintTag/creatorBlueprintName/creatorApplyBlueprint`; UI `startCards` + `blueprintRow`): `···` *Save as blueprint* stores the whole hologram content (parts, groups, timeline, root settings; **not** id, position, attachment) as a spec tag in the editor prefs file (`config/foxstweaks-hologram-editor.nbt`, list `blueprints`), named after the first part or "Blueprint n", 32 chars max; the 25th drops the oldest. On a fresh hologram the start cards show a *Blueprints* row (newest first). A click replaces the content in **one undo step** (`creatorApplyBlueprint`: pushUndo + loadFromSpec, keeps the attachment) and closes the cards. Right-click asks ("Delete? right-click again", armed for a few seconds), a second right-click deletes (`bpArmed`). A blueprint holding a picture/model/background picture the client has not seen in a library listing toasts "may be missing"; the **server stays the authority**: `HologramNetwork.imageProblem` refuses the save with a chat line, the editor does not crash. Blueprints are per player, never synced.
- **Grouped `···` menu** (`MenuItem`, `barMenuItems`, `renderBarMenu`): section captions *Edit*, *Copy & paste*, *View*, *Editor* (`MenuItem.caption`, no tooltip, not clickable). Entries, tooltips and behaviour unchanged, so checks that click by tooltip prefix still work. The menu scrolls (`barMenuScroll`, wheel) when it is taller than the window (GUI 4 on 1080p). `devBarMenu()` lists captions as "[Edit]".
- **ATTACH and PATH are collapsible sections** (`Section.ATTACH`, `Section.PATH`, both collapsed by default like REPEAT). **They used to be inline blocks inside the root "Whole hologram" drawer** (`renderAttach`, `renderPath`); the controls and tooltips are unchanged, only wrapped in `section(...)`. Hooks `devSetSection(name, open)`, `devSectionOpen(name)` (static; section headers have no tooltip).
- **Editor font default** (`HologramEditorPrefs.defaultUiFont/resolveUiFont`): Smooth in production, the game font in dev runs (pattern of `HologramEditorScale` auto, `FMLLoader.isProduction()`). A saved choice always wins (`uiFontSet`, written only once someone picks). An old prefs file that holds `uiFont` 0 without the flag is treated as "never chose" (before this batch the file always wrote `uiFont`, so 0 was the unchosen default); a non-zero old value counts as a choice. `devForgetUiFont()` lets a check assert both defaults without production mode.
- **Dev check** `build.bat runHologramSimpleKCheck` (`run-hologram-simple-k/`, 194 checks): font defaults, ATTACH/PATH collapsed then opened (a waypoint added and undone), styles search (filter, `?` typed into the box, two-step Esc, a filtered tile applies), shortcut sheet (opens by key, `···` entry and Shift+slash; lists the real keys; Del/Ctrl+D/F2 dead behind it; Esc, click outside and Close shut it; fits at GUI 2/3/4 and scrolls), the listed keys work (Ctrl+D, Del, undo), grouped menu (caption order, entries under their captions, tooltips, text fit at GUI 2/3/4, scrolls at GUI 4), Save as blueprint (name, toast, content, not tied to the hologram), blueprint cards on a new hologram (apply = one undo step, redo), the ghost-picture blueprint (toast, server refuses, no crash), card fit at GUI 2/3/4, two-step right-click delete, cap of 24, numbering, server spec after Done. The check deletes every blueprint it made. Hooks: `devShortcutsOpen/Rect/Scroll`, static `devShortcutRows`, `devBlueprints` (index -> label), `devBarMenu/Open/Scroll/Rect`, `devKey`, `devChar`, `devToast`.
**Simple timeline strip** (`HologramCreatorScreen#timelineStrip`, bridge `HologramScreen#creatorTimeline*`): *◆ Timeline* under the parts list replaces the bottom bar with a strip (play/pause, length, mode, start trigger, ruler, one lane for ROOT plus one per layer uid). A diamond is a key **column**: every pose/VISIBLE key of that target at that time, so moving, easing and deleting act on the column. **Key rule:** *◆ Key* (K) records all 7 pose props (OFFSET_X/Y/Z, ROT_X/Y/Z = pitch/yaw/roll, SCALE) of the selected target at the playhead; after that, any handle edit of a prop that **has a track** keys it at the paused playhead (the web editor's stopwatch rule, `tlAutoKey`), and an edit of an untracked prop only changes the static base. While paused, `creatorTimelineSync` mirrors the sampled pose into the static fields every frame (keyed values replace the base when drawn, so the base of a keyed prop is dead data), which is how the handles and undo stay on what is shown. No auto-key while playing (`tlTime` is NaN). The eye button keys VISIBLE (with a key at 0 keeping the old state when the track is new) and forces static `visible` on, since the renderer drops a statically hidden layer before the timeline. Preview time goes through `HologramTimelinePlayer.setPlayhead` (PAUSE/PLAY); `saveAndClose`/`cancelAndClose`/`deleteAndClose`/`onClose` clear it (`tlEnd`). Every change runs `checkCaps` against the synced `hologramTimelineMaxTracks/MaxKeys` first and toasts "Timeline full" instead of applying. Closing the strip drops an empty timeline. Selection is NaN-guarded (`!(abs(..) < eps)`): a NaN comparison counted as "already selected" once. Dev check `build.bat runHologramTimelineCheck` (`run-hologram-timeline/`, 87 checks: length/mode/start chips, Key, auto-key, evaluated pose, key drag, easing, delete + undo, eye, play/pause, text fit at GUI 2/3/4, track cap, server timeline equals the editor's).
**Strip, second batch** (all in `timelineStrip` and the `tl*` helpers below it): a part row folds open (`tlExpanded`, static) into **sub-lanes**, one per single-value track (Tint, `FX<n> <type>`, pose props, Visible); their diamonds are single keys (TINT diamonds filled with the key colour), the main row stays the column. *+ Track* (per lane, and in the tool row) lists the untracked props (`tlUntracked`) and keys the current base value at the playhead; right-click a sub-lane label removes that track. **EFFECT tracks key strength, EFFECT_SPEED tracks key speed** (see third batch); `creatorSetEffects` remaps both kinds' indices on reorder/delete (`tlEffectMap`: same instance first, else same index and type; the port of `web/src/anim.ts`) and auto-keys a tracked strength while paused. The EFFECT base clamps to 0..2 for FX types (`isFx`), else `minAmount..maxAmount`. **Selection** is `tlPicked` (`TlRef` = target, prop, effect, time): click selects (a press on a key already in a bigger selection narrows to it on release unless it moved, `tlNarrowOnRelease`), Shift toggles, Shift-drag on lanes is a box select; arrows nudge by the snap step (Shift = 0.01 s); Ctrl+C/V and the Copy/Paste chips paste relative to the earliest copied key at the playhead onto the selected target (`TlClip`); the `t` / `v` chips open one shared `EditBox` (`tlBox`): Enter applies, Esc cancels, a click elsewhere commits. Snap (`tlSnapMode`, static: off/0.05/0.1/0.25/beat at `tlBpm`), *Fit* zooms the ruler to the keys (`tlView0/1`; click again for the whole clip), *Clock* switches the preview to the live game clock (playhead LIVE). **Curve popover** (`tlCurvePopover`): presets Linear/In/Out/Smooth/Hold/Back/Bounce/Elastic (Back = CUBIC .34,1.56,.64,1) and a 120x70 graph with two handles (x 0..1, y -2..3, `tlDragHandle`); cycling the Ease chip keeps a key's handles, so CUBIC comes back as it was. Esc closes menu, then curve, then the strip. Key hits are `noUndo`; a drag pushes one undo at its first real move. Audio links have no strip UI: they are edited in the MUSIC drawer (root/group/layer), and the strip marks a row with audio links with ♪. Dev check `build.bat runHologramTimeline2Check` (`run-hologram-timeline2/`, 129 checks: tint keys and OKLab blend, effect track + auto-key + reorder + delete + undo, Shift-click, box select, nudge, exact entry with Enter/Esc, copy/paste, snap/BPM, remove + undo, Fit, clock, curve presets, CUBIC handle drag equals the bezier, ease cycling keeps handles, track cap, text fit at GUI 2/3/4, server timeline equals the editor's). Hooks: `devSelectedKeyCount`, `devShift`, `devKey`, `devTypeBox`, `devBoxSelect`, `devDragHandle`, `devSnapMode`, `devView`, `devExpand`, `devSetEffects`.
**Strip, third batch:** `HologramTimeline.Prop.EFFECT_SPEED` (0.05..20, `isEffect()` covers it and EFFECT; NBT `fx` byte, web field `effect`) keys an effect's speed: sub-lane `FX<n> speed`, *+ Track* lists it after each strength, auto-key while paused, `tlEffectMap` remap on reorder/delete. `HologramTimelineEval` has `PROPS + 2*MAX_EFFECTS` slots (speed at `MAX_EFFECTS + i`) and `HologramTriggers.resolve` applies a keyed speed (`withSpeed`). Eases `BOUNCE` and `ELASTIC` (Penner out-curves, `bounceOut`/`elasticOut`, mirrored in `web/src/anim.ts`) sit before CUBIC, in the Ease chip cycle and as popover presets; they have no handles. **Typed strip values:** `tlTyped` gives Length and BPM (right-click; left click still cycles) and the playhead readout (double- or right-click) the shared `numberBox`; BPM and playhead use `Num(..., noUndo=true)`. **Mixed curves:** the popover edits `tlCurveRef` (the key it was opened from, `tlCurvePrimary`, while still selected). When the selected keys' curves differ (`tlCurveMixed`) the title and Ease chip say *Mixed*, a preset sets every key, and a handle drag edits only the primary key; with one shared curve a drag edits all. One undo step per drag either way. Web protocol 8. Known limit: `HologramWebJson.read` refuses a TEXT layer (its id is the text, not a resource id), so text holograms cannot round-trip through the web companion; older than this batch. Dev check `build.bat runHologramTimeline3Check` (`run-hologram-timeline3/`, 103 checks: speed track add/auto-key/eval/resolve/undo/NBT/web/reorder/delete, Bounce/Elastic shapes and chip cycle, Mixed label, primary-only and shared drags + undo, presets over a mixed selection, typed Length/BPM/playhead with clamp, bad text and Esc, text fit at GUI 2/3/4, server timeline equals the editor's). Hooks: `devCurveMixed`, `devHasTooltip`. (Typed curve handles and double-click on Length/BPM: see Simple-mode E.)
**Strip, fourth batch (1.86.0, curves + resize):** the tool row has a *Curves* chip (`tlCurves`, session-only, off on open). While on, the lanes area is a value graph (`tlCurvesView`) instead of diamonds. It plots every numeric single-value track of the selected target (OFFSET_X/Y/Z, ROT_X/Y/Z, SCALE, EFFECT strength, EFFECT_SPEED; never TINT or VISIBLE) as a polyline sampled through the real evaluator (`HologramTimelineEval.sample`, ~2 px per sample, so every easing incl. CUBIC/BOUNCE/ELASTIC is what plays). X red, Y green, Z blue. Each track is normalised to its own min/max (`tlValueRange`: its keys plus 160 clip samples, padded 8 %, frozen during a dot drag so the graph does not move under the mouse). A legend row per track shows label + range; clicking a row solos that track (`tlSolo`, `tlToggleSolo`, click again clears). Clicking a sub-lane label in the diamond view also selects the part and sets the solo, so *Curves* opens already on that track. Keys are dots: click selects into `tlPicked` (Shift toggles, same as lanes); a drag is `tlDotDrag` (3 px dead zone per axis, one undo at the first real change, `noUndo` hit): vertical = value clamped to the prop's range, horizontal = time snapped by `tlSnapMode` and clamped 0..length. Ruler, playhead, Ctrl+wheel zoom and pan behave as in the lane view. Esc order: `···`/tl menu, curve popover, Curves (off), strip.

**Resizable strip:** the strip's top edge is a 5 px grip (`tlGrip`, hit tooltip `Resize: ...`, drawn as a line only on hover or while dragging). Height lives in the static `tlHeightPx` (-1 = reload from `HologramEditorPrefs.tlHeight`, NBT `tlHeight`) and is saved on mouse release. Min = the default strip height, max = 60 % of the screen minus the top bar; in Curves mode the minimum is raised (up to 75 % of the screen) so the graph has room. `layoutStrip` sets `dockY/dockH`, and the parts list, drawer and `gizmoCovered` all follow `dockY`, so nothing overlaps the strip. Lanes still scroll inside it.

Limits: no cursor-shape change on the grip (GLFW cursor swap not wired); the grip line shows only on hover/drag; sub-lane rows are not drawn in Curves mode (solo comes from the legend there); dots of different tracks that land on the same pixel resolve to the topmost (last drawn) track.

Dev check `build.bat runHologramTimeline4Check` (`run-hologram-timeline4/`, 135 checks): Curves chip + toggle, polyline samples equal the evaluator (BOUNCE and CUBIC segments, independent bezier oracle, overshoot), axis colours, ranges, dots, select/Shift, vertical drag + undo/redo, horizontal drag with snap, value and time clamps, legend solo, sub-lane-only plot, Ctrl+wheel zoom, Esc order, resize drag (min/max clamp, grip band, kept after reopening and in the prefs file, no overlap with parts list/drawer, `gizmoCovered`), text fit at GUI 2/3/4 on 1920x1080 (normal and tall strip, with Curves), server timeline equals the editor's after Done. Hooks: `devCurves`, `devPlots`, `devDots`, `devGraph`, `devSolo`, `devStrip`, `devStripLimits`, `devPartsRect`, `devDrawerRect`, `devGizmoCovered`, `devGripHeight`, `devGripDrag`, `devGripRect`, `devDragDot`, `devClickDot`, `devForgetHeight`, `devClickMatching`. Note for checks: devs must pick dots that do not share a pixel (Move X and Move Y keyed at the same time overlap), and `devTooltips()` is cut at 24 chars and stale for a frame after a state change (use `devHasTooltip`).

Existing checks needed no change. The sub-lane label click now also selects and solos; no existing check clicked it.
**All settings drawer (1.74.0):** in simple mode `renderRight` draws as a right-side drawer (static `simpleDrawer`, no footer, `renderTextShape` skips its own text box and look row because the dock owns the one `textBox`). The dock moves left of it when there is room (`drawerSide`), else the drawer ends above the dock. `HologramLayer.stretchX/Y/Z` (NBT `sx/sy/sz`, web `stretchX..`, default 1, 0.1-8) multiply the layer pose and `HologramSpec.layerMatrix`; for PARTICLE they shape the emission box instead (spawn spread per axis in `HologramClient`). Flat layers (circle) show no Y stretch.
**Simple-mode groups:** `HologramCreatorScreen#simpleParts` lists groups as foldable headers (`groupHeader`; fold state is the static `groupsCollapsed`) with their parts indented under them. A part whose `groupId` names no existing group is listed as ungrouped. Group actions go through `HologramScreen`'s `creator*Group*` bridges, which push undo: `creatorAddGroup` (null at `MAX_GROUPS`, toasts "Groups full"), `creatorRemoveGroup` (also drops the group's timeline tracks in the same undo step), `creatorRenameGroup`, `creatorSetLayerGroup`, `creatorUpdateGroup` (no undo; the caller pushes it). `creatorEffects`/`creatorSetEffects` keep a GROUP target (`ensureEffectTarget`) and no longer force a layer.
- Part rows are a `noUndo` drag. The press selects the part. Releasing after moving more than 3 px drops it on the `DropRow` under the mouse (`finishPartDrag`): a header puts the part in that group, a part row of the same group reorders, any other row moves the part into that row's group.
- The timeline strip has a lane per group (`tlRows`, `TargetKind.GROUP`). Group visibility keys go through `tlKeyVisibleGroup`.
- Renaming uses a third `EditBox`, `groupBox`. A click elsewhere commits the rename; Esc cancels it.
- Dev check: `build.bat runHologramGroupsCheck` (`run-hologram-groups/`, hooks `devDragTo`, `devTypeRename`, `devGroups`).
- Dragging a group header reorders `HologramSpec.groups` (`groupDragFrom`, `groupDropAt`, `finishGroupDrag` -> `HologramScreen#creatorMoveGroup`, one undo step): upper half of a header = before it, lower half = after it, a part row of a group = after that group, an ungrouped part row = the end. The header's press still selects it (its `drag` runs the select on the first call, like part rows).
- The 3D gizmo works on a selected group header (see Simple-mode D).
**Simple-mode parity (unreleased):** everything the Studio/web editor had is now in the simple Creator. Top bar: `simpleBar` adapts (`barNeed`), compact labels and a `…` popover (`renderBarMenu`: Frame, T=0, `HologramEditorScale.cycle`, copy/paste part and hologram via `HologramClipboard`, wand repeat, `creatorPlaceCopyBesideMe`; the server opens the copy in a fresh editor, so a check must switch to the new screen/id). Drawer: legacy convert chip (`creatorConvertLegacyMotion`), static `stackClip` copy/paste of an effect stack (root has no stack), swatch rows for a shadowed TINT, `renderImageShape` (w/h/sides/play/speed/start), model Start slider (shown once `HologramModels.animations` is non-empty, i.e. after the client decoded it), root REVEAL `Ease` (`appearSeconds`) and root MUSIC presets + `HologramAudioScreen`. The drawer's timeline line opens the strip. Dev check `build.bat runHologramSimpleMoreCheck` (`run-hologram-simple-more/`, 120 checks) presses real controls, compares the editor spec and the server's after Done, uploads a real PNG and Blockbench cube (the server refuses IMAGE/MODEL layers whose asset is not in the library; uploads need >= 1 s apart) and asserts text fit at GUI 2/3/4 on 1920x1080 (`devRecordChipFits` also records chip/button labels wider than their control).
**Typed numbers (unreleased):** every simple-mode slider with a `Num(min, max, cur, apply)` can be typed: double-click or right-click its value text (right-click on the bar too) and the one shared `numberBox` (like `groupBox`, owned by the slider drawing the row whose key is `numKey`) opens over it. Enter applies, Esc closes only the box (it is first in `keyPressed`), a click elsewhere applies then does its own job, text that is not a number gets a red border, stays open on Enter and changes nothing. `parseNumber` accepts `1.5`, `-3`, `45°`, `2x`, `1,5`. `Num.apply` receives the exact value clamped to the widest range the slider's wheel accepts and must not push undo: `commitNumber` pushes one step. A new slider gets typing by passing a `Num` (name the lambda parameter `nv`, `x` clashes with the row's x). Dev check `build.bat runHologramTypedCheck` (`run-hologram-typed/`, 240 checks, 26 typed edits on bar, place, group, effect, root and reveal sliders; clamping, bad text, Esc, click-away, undo/redo, group reorder, server spec after Done, text fit incl. the *Ungroup* label and screenshots at GUI 2/3/4). A check must wait a frame between opening the box and typing, as the box only takes keys once drawn. Typed values for the timeline strip with several parts selected: see Simple-mode G (the colour wheel's Hue/Sat/Bright rows are typed, see Simple-mode D).
**Simple-mode D (unreleased):** three gaps closed. (1) **LOOKS** section in the simple drawer (`renderLooks`, open by default, parts and groups): 7 built-in look tiles (`applyBuiltin`: replaces FX only, keeps motion, one undo), the player's saved looks (`applySaved`: replaces the whole stack as in Advanced, right-click deletes, ★ marker) and a *+ Save* tile (`saveLook`, `HologramEditorPrefs.addLook`). (2) **Gizmo on a group**: it already acted on whatever `getTarget*` points at, so a selected group header drags the group's own transform; one undo per drag, Esc undoes it (`creatorGizmoCancel` restores timeline keys too), `tlAutoKey` re-keys a keyed group while paused. (3) **Typed colour**: Hue/Sat/Bright rows under the wheel (`setHsv`, `Num`); `hsvTyped` keeps the shown HSV through `commitNumber`, so hue survives brightness 0. Redo/undo re-derive HSV from the 8-bit RGB (0.2 % drift). Dev check `build.bat runHologramSimpleDCheck` (`run-hologram-simple-d/`, 203 checks: look apply/undo/redo on part and group, save/apply/delete, group gizmo move/scale/turn + Esc + keyed drag, typed colour incl. clamp and bad text, server spec after Done, text fit at GUI 2/3/4). Hooks: `devGizmoPoint/Press/Move/Release/Dragging`, `devOverWorld`, `devEscape`, `devHsv`. (Handles under a panel and the gizmo on several parts: see Simple-mode E.)
**Simple-mode E (unreleased):** five gaps closed before the Studio and web editors go. (1) **Gizmo on several parts:** Shift/Ctrl-click on part rows builds a selection (`HologramScreen.multi`, uids; the primary is `selectedLayer`; the PARTS header shows "· N selected", shortened to "· N" or "N" when narrow). Handles sit at the average pivot (`gizmoCenter`). During a drag every extra part starts from its own pose (`multiBegin`) and gets the primary's delta: Move = the same offset delta (±16), Turn = the same yaw/pitch/roll delta around **each part's own pivot** (offsets do not orbit), Size = each part's own scale × the same factor (0.25..8). One undo step per drag; Esc restores all parts (`creatorGizmoCancel`, one `undo()`); `tlAutoKey` keys every keyed part while paused. Toggling the primary hands the primary role to the next picked part; the last part cannot be removed; `selectLayer`/`creatorAddLayer` clear the selection. Drawer and bottom-bar edits stay **primary-only**. (2) **Handles under a panel:** `HologramCreatorScreen#gizmoCovered` is the one predicate for what a panel/strip/card hides; it clips drawing (`HologramGizmo.setClip`, tips, centre and line pixels), hit-testing (`hitTest` returns -1 when covered) and pivot visibility. A pivot that is covered or off screen shows the chip "Gizmo hidden - F to frame" (`gizmoHiddenChip`), which re-frames like F. (3) **Typed curve handles:** the curve popover has four chips (Curve x1/y1/x2/y2, x 0..1, y -2..3, clamped with the usual toast); mixed curves edit the primary key only, a shared curve all selected keys; one undo step (`tlCurveSetHandle`/`tlCurveCommit`). (4) **Double-click Length/BPM:** `tlDoubleClickChip`: the first click cycles as before, a second within 400 ms restores the pre-click value and opens the typed box on it, so Esc leaves the value as before the first click. The first click's undo entry stays (a no-op step). (5) **Web TEXT layers:** `HologramWebJson.read` accepts TEXT (id must equal `HologramText.cleanText(id)`, props capped like the editor's: `MAX_PROPS`, key/value lengths); protocol stays 8, the Preact app shows TEXT with a `T` badge and "line / line" names (assets rebuilt). Known leftover: `HologramWebJson` still maps FX/CIRCLE/PIXEL ids to `minecraft:<id>`. Dev check `build.bat runHologramSimpleECheck` (`run-hologram-simple-e/`, 205 checks: multi move/turn/size + Esc + undo/redo + keyed re-key, single and toggled selection, panel press, hidden chip frame, typed curve handles incl. clamp/bad text/Esc/mixed/shared, double-click Length/BPM, server spec after Done, text fit at GUI 2/3/4 on 1920x1080); add `-PclipOff` to prove it fails when the panel clip is off. `runHologramWebCheck` round-trips a TEXT layer. (Gizmo on a mixed group+part selection and drawer / bottom-bar edits on several parts, once "not covered": see Simple-mode F, which also supersedes E's "drawer and bottom-bar edits stay primary-only".)
**Simple-mode F (unreleased):** edits reach the whole selection, and groups join it. Engine: `client/HologramMultiEdit` (pure, no screen state: `Change`, `diff`, `apply`, `sameKind`, `Effects`); wiring: `HologramScreen` (`multi` = part uids, `multiGroups` = group ids, `multiStart` = start poses of a drag, `replicating`). (1) **Diff and replicate.** Every slider, chip, tile and typed value ends in `updateCurrentLayer`/`updateCurrentGroup`, which diff the primary before/after into a `Change` and `fanOut` it to the other selected items; nothing in the Creator is multi-aware per control, so a new control is covered for free as long as it writes through those two methods (a write that bypasses them, e.g. `tlSync`, is not replicated on purpose). Pose = deltas (Move: same offset delta; Turn: same yaw/pitch/roll delta around each item's own pivot; Size: same factor, each clamped to its own range, so clamping can make factors differ slightly); shared settings (visible, glow, stretch X/Y/Z, effects) = the same value; part-only fields (text/image/model/entity/FX props, block properties, `id`) go only to selected parts of the same kind, a BLOCK also needs the same block id (`sameKind`). Effects have three modes (`Effects`): `EDIT` (one effect added/changed/removed, matched by type and rank, so a part with its own motion keeps it), `ALL` (whole stack replaced: saved looks, stack paste) and `FX` (look FX replaced, motion kept: built-in looks). `ALL` and `FX` fan out even when the primary already wears the look (`updateCurrentLayer` checks the mode, not only `after != before`). One undo step: the Creator pushes it once, `commitNumber` pushes one for a typed value. (2) **Covered parts.** A part whose own group is also selected is "covered": skipped for pose and shared changes (the group already moves/glows it, so no double transform) but still gets part-only ones. `pruneMulti` normalises the primary: when the primary part's group is selected, the group becomes primary and the part is covered. (3) **Gizmo on a mixed selection** (`multiBegin`/`multiFollow`, keys `L:<uid>` / `G:<id>` in `multiStart`): pivot = average of all selected items' pivots, groups move/turn/scale their own transform, covered parts are not followed, `replicating` keeps the diff hook quiet during the drag, Esc restores everything (`creatorGizmoCancel`), one undo per drag, `tlAutoKey` keys every keyed part and group. Shift/Ctrl-click on a group header (`groupDragMulti`, `creatorToggleGroupSelection`) toggles it in the same selection; the PARTS header says "2 parts, 1 group" (shortened "2p 1g", "3", via `noteFit`). (4) **Timeline.** `tlAutoKey` compares every track with `tlSynced`, so a replicated base that has a track is keyed while paused and one without a track only changes the base. (5) **UI.** `drawMultiBanner` shows "Editing N parts" (or "2 parts, 1 group"; tiers "Editing 2p 1g" / "×3" when narrow) at the top of the drawer and in the dock; the dock banner adds `appliesLine` ("Applies to 2 of 3 parts (this block)", or the kind name, `1 of 3 (text)`) when it fits. **Mixed hint:** a control shows " ~" after its value and the tooltip suffix `mixTip` when the items the edit would reach do not all agree. The compare is exact: numbers differ by more than 1e-4, effect lists compare whole (`HologramScreen.Mixed`: offsets, angles, scale, visible, glow, stretch, effects; covered parts are left out for pose and shared, groups have no stretch). It always shows the primary's value. **Primary-only** in F (group membership, duplicate/remove and the eye now act on the whole selection, see Simple-mode G): rename, reorder (part up/down, group drag) and timeline-strip key editing (select, drag, ease, curve, copy/paste). Any `foxstweaks.multiPrimaryOnly` run (`-PprimaryOnly`) switches fan-out off for dev checks. Dev check `build.bat runHologramSimpleFCheck` (`run-hologram-simple-f/`, 186 checks on a sign + two oak stairs + a group: slider drag and typed size on all three, glow/visible/colour/typed hue/Neon look/effect tile/Float chip/saved look on all, a block property on the 2 of 3 same-block parts with the "applies" line, the sign as primary ("1 of 3"), banners and `~` hints, typed Y with auto-key on the keyed parts only, mixed part+group gizmo Move/Turn/Size with no double transform, Esc, one undo/redo each, shared glow on a mixed selection, keyed mixed drag, text fit and banners at GUI 2/3/4 on 1920x1080, server spec after Done). `-PprimaryOnly` fails 22 of them (every multi-edit check; the gizmo checks keep passing, the gizmo follows by itself). Hooks: `devClickGroup`, `devGroupSelected`, `devBanner`, `devAppliesLine`, `devClickTile`, `devHint`, `devHasTooltipStart`; `devClickPart` finds same-named parts by display order. Music: `audioSetTargetMods`/`audioApplyPreset` write the same links to every other selected target (`otherTargets`); effect-level audio links go through the effect edit like any effect field. Not covered: the Studio and web editors (primary-only, going away); kind-specific controls follow the primary's kind (a text control is only offered while the primary is text); `ROOT` selected means no multi-selection. (Music fan-out coverage, the `-PprimaryOnly` gizmo and the other gaps once listed here: Simple-mode G.)
**Simple-mode G (unreleased):** closes what F left open. (1) **Kind chip row.** With 2+ kinds selected the multi banner (`drawMultiBanner`, in the dock and the drawer) gets one chip per kind in part-list order: "Text (1) · Block (2) · Fx (1)" (blocks of different ids split, "Block oak_stairs (2)"; a "Group (n)" chip when groups are selected; covered parts are not counted; fewer than 2 chips = no row). A chip (`creatorKindChips`, `creatorMakePrimaryPart/Group`, tooltip `Kind: <label>`, `noUndo`) makes the first selected item of that kind the primary and keeps the selection, so that kind's own controls show and edits fan out to the same-kind parts as in F. The shown chip is starred in `devKindChips()`. (2) **Bulk actions** (`HologramScreen.creatorRemoveSelection/DuplicateSelection/AddGroupFromSelection/SetSelectionGroup/ToggleLayerEye/ToggleGroupEye`): Remove (button, Del, row right-click on a selected row), Duplicate (copies become the selection), *+ Group*, *Into ▸*, *Ungroup*, drag of a selected row onto a header and the per-row eye act on every selected part (covered parts follow their group) with one undo step; a right-click on an unselected row removes only it, and the eye of an unselected group touches only that group. Dragging a selected row narrows the selection on release only when it was a plain click (`partDragKeep`); part reorder is off under a multi-selection. Still single on purpose: rename, reorder, group drag, and timeline keys (they keep their own key selection, below). A group primary with parts also selected ignores Del/Ctrl+D (use the buttons). (3) **Music fan-out** now works from the ♪ panel too: `multiEditsOn` only counted the Creator as the active screen, so panel edits (`audioSetTargetMods`, preset chips there) reached only the primary; `audioFromCreator` lets the panel count. Every selected part and group gets the same link list (replacing theirs), covered parts and unselected parts get none, one undo step per action. (4) **Timeline typed values.** Rule: typing acts on the **picked keys** (`tlSelection`), whichever parts or groups are selected, and no other key changes: typed `t` moves every picked key by (typed - earliest picked time), `v` sets every picked key (offered only while all picked keys share one property), typed curve handles set the picked keys (primary key only when the curves differ), Length, BPM and playhead touch no key and no part pose. Part selection and key selection are independent. (5) **Gizmo vs `-PprimaryOnly`**: `multiBegin` now returns early, so the other parts no longer follow the primary in a mutation run. (6) Chip order is the part-list order (`creatorKindChips` sorts), so the first Block chip pick is stable.
Dev check `build.bat runHologramSimpleGCheck` (`run-hologram-simple-g/`, 323 checks on a sign + two oak stairs + a vortex + a group: chip row and switching, same-kind fan-out of a block property and shared glow, Duplicate/Remove/+ Group/Into/Ungroup/drag/eyes with one undo each, selected-group and unselected-group eyes, three-part gizmo Move + undo, music preset chip and panel preset/add/amount with 3 parts and a group selected (one part covered), undo/redo, timeline typed t, curve preset and handle, single-key typed v across two lanes, typed Length/BPM/playhead with the selection in place, text fit and chip row at GUI 2/3/4 on 1920x1080 (3 kinds and with a group), server spec after Done). `-PprimaryOnly` fails 26 of them (bulk actions, kind fan-out, gizmo and music; the typed-key checks keep passing, they never depend on part selection). Hooks: `devKindChips`, `devClickPart(index, shift)`, `devPressPart(index, shift, button)`, `devDragPartToGroup`, `devEnsureUids`, `devTlScroll` (the strip scrolls its lanes; a check must scroll, wait a frame, then click). Note for checks: clicking a part row reopens the drawer and Esc closes the drawer first; a part gets its id only after a timeline/copy/`devEnsureUids`; the FX layer glows by default and a text part has no Glow chip. Not covered: the Studio and web editors (primary-only, going away); kind-specific controls follow the primary's kind; the Studio's own ♪ panel path does not fan out by design (`audioFromCreator`).
**Simple-mode H (unreleased):** the last gaps before the old editors go. Motion presets: `renderMotionPresets` (chips `~<name>`, tooltip `Motion preset: <name>`, from `HologramEffect.PRESETS`/`preset`) in the part and group MOTION sections; `applyMotionPreset` sends `HologramMultiEdit.Effects.MOTION` (target's non-motion effects kept, primary's motion appended), so it fans out. `renderGroup` also shows `HologramEntityLife.offered` tiles for the group's ENTITY layers. *Revert to saved* (`···` menu) = `HologramScreen.creatorRevertToSaved` (clears the multi-selection, one undo). Timeline: `,`/`.` = `tlJumpKey` over every track, Shift = ±0.05 s, Home/End; `tlWheel` (ruler and lanes): Ctrl = `tlZoom` at `tlWheelX` (span 0.25 s..clip, full clip resets the view), Shift = `tlPan`, plain = scrub 0.1 s; middle-drag inside the strip = `tlPanning`; jumps call `tlFollow` so a zoomed view keeps the playhead. Model height (slider label `Tall`, since the SHAPE section also has the stretch `Height`) to `HologramModelSettings.MAX_HEIGHT` (32) and speed ±8 by wheel/typing (the drag bars keep 0..16 / ±4). *Re-grab* = `HologramGrab.beginRecapture` -> `HologramScreen.recaptureLayer` (the first grabbed BLOCK replaces the part's block, props and data via `withContent`; pose, effects, group and uid stay; one undo); the Studio's server-side `sendRecapture` is not used because it reopens the editor and loses unsaved edits. *Clear data* empties the part's `data`. WebP: `HologramAssetImport.isVideo` sends WebP (and AVIF, an ftyp file) to the server's ffmpeg (`VideoConverter.Container.WEBP`); ffmpeg 6.x cannot decode animated WebP, so a failed conversion of a VP8X-animated file says so (`animatedWebp`). `build.bat mediaSelfTest` covers both. Dev check `build.bat runHologramSimpleHCheck` (`run-hologram-simple-h/`): typed model height + clamp, Coin/Float with TINT kept and fan-out, group Walk tile, Revert + undo, jumps/zoom/pan, Re-grab of a chest + undo/redo + Clear data, text fit at GUI 2/3/4, server spec after Done. Hooks: `devCtrl`, `devWheel`, `devMiddleDrag`.
**Batch I (1.82.0):**
- **Outline**: while the editor camera is on, `HologramRenderer` outlines the edited (preview) spec every frame. It used to outline only the wand's hover pick, which follows the player's eye, not the studio camera, so the box came and went as the camera moved. `HologramSpec#boxForRoot` now walks the group and layer repeat end copies, so the box covers every copy.
- **Hover**: a part row or group header under the mouse sets `HologramRenderer.hoverLayer`/`hoverGroup` (reset at the top of `render`, and whenever the outlined spec is not the preview). `drawOutline` draws a gold box from `HologramSpec#partBox(level, pt, IntPredicate)`, and the row gets a gold edge.
- **Bounds**: `HologramSpec.bounds` is a `hologram/HologramBounds` (extra blocks per axis, 0..32, NBT on the spec). It only widens culling and the editor outline (a second box); picking and reach use the plain box. Edit it in the root drawer's BOUNDS section.
- **Group stretch**: `HologramGroup.stretchX/Y/Z` (0.1..8) go into the group matrix like a layer's. Group drawer: Width/Height/Depth.
- **Repeat**: `hologram/HologramRepeat` (count 1..16, step ±16 per axis in the parent's frame, delay 0..30 s, chain) is on `HologramLayer.repeat` and `HologramGroup.repeat` (NBT `rep`).
  - The renderer loops copies in `drawLayerCopy` and in the group loop. `time(k, s)` gives each copy its own clock: together mode = `s - k*delay`; chain mode shows only the active copy (others NaN, skipped).
  - PARTICLE layers ignore it in the box. Drawer section REPEAT starts collapsed. It writes through `creatorUpdateLayerOnly`/`creatorUpdateGroupOnly`, so it does not fan out to a multi-selection: a row of copies is a layout choice.
- **Pixel effects**: `HologramLayer.PIXEL_EFFECTS` = the 7 PixelFX sheets plus 10 Minecraft-style ones (soul-fire, enchant, redstone, ender, bubbles, hearts, xp, sculk, leaves, snow). The 10 are generated by `tools/pixelfx-mc/gen.py` (`uv run --with pillow python tools/pixelfx-mc/gen.py`; seamless loops, `cols` 8).
  - `HologramPixel` props: `fps` (0 = the sheet's own), `start` (0..1), `play` (loop/bounce/once; once ends at -1 = not drawn), `tint` (hex, vertex colour), `glow` (opacity), `flip`.
  - Creator: a 3-column tile grid (tooltip `Pixel effect: <label>`).
- **Editor font** (`client/HologramUiFont`, prefs `uiFont`/`uiFontSize` in `HologramEditorPrefs`, `···` menu: `Editor font:`, `Smooth font size:`):
  - Minecraft = the game font. Smooth = Segoe UI (else SansSerif) rasterised by Java2D at the current GUI scale (oversample = scale), in a `FontSet` of its own. Unicode = vanilla `minecraft:uniform`.
  - Only `Style.DEFAULT_FONT` is swapped (the AT widens `Font#getFontSet` so other ids still resolve). Editor screens set `this.font` in `init()`; the Creator also does it every frame. Glyphs keep vanilla's frame (baseline 7), so the 8 px layouts hold.
- **Top bar icons**: `barLabel` adds ↶ ↷ ✕ ☰ ❚❚/▶ to the full-width bar; the compact bar keeps words only. `barNeed` measures the same labels.
- Dev check `build.bat runHologramSimpleICheck` (`run-hologram-simple-i/`): the outline drawn every sampled frame; hover part/group boxes (`devHoverPart`, `devHoverGroup`, `devHoverOff`: a virtual mouse, since a real cursor cannot move on an unfocused window); part repeat (typed copies, Forward grows the outline, delay, Chain clock, undo/redo); group repeat and stretch; typed bounds; pixel tile/FPS/once/flip plus every effect drawn once; the font cycle with text fit at GUI 2/3 under Smooth; server spec after Done.
**Create contraptions:** `compat/CreateHologramCompat` captures holograms touching a contraption on assembly and bakes them back on disassembly. `compat/ContraptionHomes` (SavedData) remembers, per hologram, the contraption block it rode on, so the next assembly of that block takes it back even when it floats away from the blocks or was attached by hand (trains reassembled at a station). Dev check `build.bat runCreateHologramCheck` (Create jar in `run-create/mods`) reassembles a bearing; a real train is not covered.

**Creator (1.43.0).** `client/HologramCreatorScreen` is the editor (saved looks live in `HologramEditorPrefs`). It owns no
state: it wraps a `HologramScreen` instance (never shown itself) and edits through that screen's package-private
`creator*` bridge methods, so undo, preview and saving stay in one place.
It is immediate-mode: every control registers a `Hit` per frame with its own `clipTop`/`clipBottom`, and a click outside the
clip is ignored - without that, a half-scrolled row stole clicks from the footer (Done stopped working). Looks replace FX only,
never motion. Axis chips colour by `axisLabel` (X red, Y green, Z blue), not by axis index. PLACE (collapsed by default, so the panel does not grow at GUI 3) and the "Whole hologram" root row go through `creatorPlace`/`creatorSelectRoot`; never call `creatorEffects`/`creatorScale` while the root is selected, they force the target back to a layer. The 3D gizmo (1.47.3) is `HologramScreen`'s own `HologramGizmo`,
reached through `creatorGizmo*` bridge methods (mode row under the top bar, keys 1-4, Esc undoes a drag); it acts on the selected layer. Any
new editor feature must go through the bridge too. `HologramCamera.isActive` has
to list every hologram screen (chat, picker, Creator) or the studio camera switches off when one opens.
**Pictures (1.47.3):** `client/HologramAssetScreen` (simple-editor look via package-private `client/HologramUi`; library grid from `HologramAssets.requestListing`, tiles draw `HologramAssets.texture` with duration badges from `durationMs`, click = `creatorAddLayer(HologramLayer.image(..))`) and `client/asset/HologramAssetImport` (path, `file:` or http(s) -> worker thread -> `HologramAssets.uploadBytes`, so the server validates as for any upload). A file dropped on the Creator opens it and uploads (`Screen#onFilesDrop`). Fitting runs in game too: `client/asset/HologramAssetFit` (ImageIO + pure-Java APNG decoder) scales/re-encodes oversized stills and thins/trims animations into an FTAS bundle (`MODE_BUNDLE`) against `AssetLimits.current()`; it falls back to the original bytes when it cannot read them. **In-game trim (`client/HologramTrimScreen`, `client/asset/VideoDuration`):** animations (GIF/APNG) or videos longer than the server's `maxSeconds` (or any animation/video via the library's `Trim` button) open `HologramTrimScreen` before upload: start/length sliders (drag + scroll), interactive timeline bar, client-decoded start/end frame previews for animations, duration readout, Upload / Cancel. Animations trim client-side in `HologramAssetFit.fitAnimationRange`; videos carry optional 12-byte `"TRIM"` (`startMs`, `lengthMs`) metadata in `AssetPayload.BEGIN`'s `bytes` (backward-compatible with registrar `"2"` — old servers ignore it, old clients send empty bytes) so `VideoConverter` seeks (`-ss` before `-i`, `-t` length) after server-side validation and clamping (`start >= 0`, `length <= maxSeconds`). `HologramEditorScale.isEditor` lists both `HologramAssetScreen` and `HologramTrimScreen`. Limits come from the library listing (`dimension`/`fps`/`seconds`/`maxBytes`, `HologramAssetImport.serverLimits`), else the synced config; the server still validates. Sources up to 64 MiB are opened (video 16 MiB); WebP is refused up front. The library screen has a search box and two-step right-click delete (`requestDelete`). Checked by the 5000x3000 PNG, fast GIF, WebP, search and delete steps in `runHologramCreatorCheck`, and by `build.bat runHologramTrimCheck` (`run-hologram-trim/`, run on rig with `-Wait`: 16 s color-band GIF auto-opens trimmer, trimmed to middle `[6s, 9s)`, verifies stored frame count/duration/first-frame pixel color on the server, explicit Trim + Cancel on a short 3 s GIF, screenshots at GUI scales 2-4 on 1920x1080).
Dev check `build.bat runHologramCreatorCheck` (`run-hologram-creator/`); `devClick`/`devDrag` press controls by tooltip
prefix and return false for a control outside its clip, so a check must `devReveal` (scroll) first.

**Block browser** (`client/HologramPickerScreen`, + `HologramBlockColors`, `HologramPickerFamilies`, `HologramPickerFavorites`,
`HologramSimpleTheme`): opened by Browse / B and the Creator's +; `returnTo(screen)` decides where Esc and a pick go back to.
Favourites and recent are JSON on the client. It has the simple editor's look: one centred panel over the world (light tint,
no blur), header with title + kind tabs (Blocks/Mobs/Particles/Items/Effects) + close, search box + mod chip, wrapping filter
chips (Recent, Favourites, colours, shapes, families), a tile grid (icon + name wrapped to 2 lines, ellipsised, right-click =
favourite), and on the right the preview, name/id, star, **Pick** / **Add as new** / **Cancel** (hit labels `btn:replace` /
`btn:add` / `btn:cancel`; Pick replaces the layer being edited, else adds; Enter = Pick, Shift+Enter = Add as new) and the scrolling
variants. `HologramSimpleTheme` holds the Creator's palette (duplicated, because the Creator file is not shared): a Creator
palette change must be mirrored there. The panel is at most 720x460 and every chip row wraps, so GUI 2-4 on 1920x1080 fit; chips
ellipsise instead of cutting. Dev hooks: `devLayoutProblems()` (panel off screen, hits outside the panel, tabs over the close
button, < 2 grid columns, chip text cut), `devPick`, `devCanReplace`, `devCurrentTitle`, `devRegionHeight`, `devTileRect`,
`devSearchText`. Dev check `runHologramPickerCheck` (`run-hologram-picker/`) walks tabs, search, favourites (right-click and the
star), Pick / Add as new / Enter / Cancel / Esc and asserts the layout at GUI 3, 2 and 4.

**Grab** (`client/HologramGrab`, `hologram/HologramGrabber`, `HologramGrab(Reply)Payload`): a mode over the world, entered from
the Creator (`begin(editor, returnTo)`); the client sends only what was clicked (block pos, entity id, or two
corners), the server reads the world, checks range, loaded chunks, `hologramsEnabled`, a per-player token bucket and the
caps, and replies with layers that `HologramScreen#addGrabbedLayers` adds. Entity layers carry NBT
(`HologramEntities` loads it). Dev check `runHologramGrabCheck` (`run-hologram-grab/`).

**Structures**: `HologramLayer.Kind.STRUCTURE`; the data is `HologramStructure` (palette of block states + index array +
per-position BE tags), saved under `structure` instead of `blockEntity`, and the layer id is its display name
("Structure WxHxD"), not a registry id. Server config `hologramStructureMaxDimension`/`MaxBlocks`/`MaxBytes`
(32 / 4096 / 256 KB), enforced on grab **and** on every editor/web save. `client/HologramStructureMesh` caches
neighbour-culled VBOs per render type, rebuilt on content or light change, freed on removal and resource reload; SCANLINE
and GRADIENT need per-vertex colour and fall back to uncached emission. `-Dfoxstweaks.hologram.uncachedStructure=true`
forces the naive path for comparison (16³ mixed: ~100 µs cached vs ~2,700 µs). Dev check
`runHologramStructureCheck` (`run-hologram-structure/`). Not verified: shader packs, modded BE models.

**Fluids** (1.44.0). Fluids never go through block models, so they compile separately into the same per-render-type
VBOs: `BlockRenderDispatcher#renderLiquid` over `StructureBlockGetter` (outside the structure is air, biome tint from
the hologram's `anchorPos`, which is part of the cache key), with `TranslatingFluidConsumer` undoing
`LiquidBlockRenderer`'s section-relative `(pos & 15)` coordinates. Water goes to `RenderType.translucent()`, lava to
`solid()`, so atlas animation runs without rebuilds. Translucent VBOs keep `MeshData.SortState` and re-upload only the
index buffer when the camera moves more than 0.5 blocks in structure space. The uncached path (SCANLINE/GRADIENT,
forced) and standalone BLOCK layers emit through `PoseFluidConsumer` into `RenderTypeHelper.getEntityRenderType(..., false)`
(writing `OverlayTexture.NO_OVERLAY`), so `TintedBuffer` multiplies biome tint by the hologram FX. A waterlogged block's
water spreads into air, so test scenes must wall it in. `runHologramStructureCheck` compares a 9x5x5 water/lava/kelp/
waterlogged scene against the real build (99% water / 98% lava pixel overlap) and benchmarks a half-water 16³ (~65 µs,
0 rebuilds). Not verified: shader packs on fluids, modded fluid renderers, fluid faces at the structure boundary.

**Closing and keys (1.82.1).** Esc / *Cancel* go through `HologramCreatorScreen#requestCancel`: with changes since open
(`creatorChangedSinceOpen`) it raises the discard prompt (`confirmDiscard`; its hits are `modal`, every other hit and key is
dead while it is up; Esc = keep editing, Enter = save). `onClose()` itself still cancels at once, so checks that call it
close directly. Esc order: text boxes, gizmo drag, timeline menu, curve popover, side panel, drawer, then the prompt.
`gizmoCovered` must list every popover rect (`···` menu, `tlMenu`, curve popover, prompt). With the strip open Delete
is always consumed (keys only). K adds a waypoint only on the root. Camera: Ctrl held = no flying (shortcuts), Left Alt =
fast, Space is a timeline shortcut while the strip is open (`HologramCamera.setSpaceIsShortcut`). Covered by section 7b/7c
of `runHologramSimpleHCheck`.

**The old editors are gone (1.82.0).** The Studio (`HologramScreen` as a screen of its own), the Advanced Creator and the
browser Web companion (`client/web/*`, `web/`, protocol doc) were removed once the simple Creator had every feature
they had. `HologramScreen` stays as the Creator's state object (undo, preview, network, gizmo, camera) and is never
shown. Do not add an editor path that is not in `HologramCreatorScreen`.

**Edit sessions** (`hologram/HologramEditSessions`). The save/delete/preview distance gate in `HologramNetwork.handle` is
`BASE_LIMIT` (`REACH + 8` = 14) with no session, and `max(BASE_LIMIT, ServerConfig.hologramsEditRange())` while the
player has that hologram id open in that dimension. A session starts in `openEditor` or on the first PREVIEW from within
`BASE_LIMIT`; it ends on SAVE, DELETE and CANCEL (a refused SAVE or DELETE too, since the client closes the editor
anyway), on logout, dimension change, server stop, and after `IDLE_TICKS` (10 min) with no accepted packet. A new editor
path must call `openEditor`, or the player is held to 14 blocks again. A refused non-PREVIEW save sends a chat line.
**Text fit:** `HologramCreatorScreen` records fits (`TextFit`, `devFits()`) and `HologramCreatorCheck.assertFits` asserts
them; GUI 3/4 checks must set a 1920x1080 window (854x480 caps the GUI scale at 2) and assert the real scale.
**Own GUI scale:** `client/HologramEditorScale` swaps `Window#setGuiScale` while an editor screen (`isEditor`, also used by `HologramCamera.isActive`) is open: `ScreenEvent.Opening` runs before the new screen lays out, and a tick check resizes after a window resize/options change. Pref `HologramEditorPrefs.guiScale` (`AUTO` = -1, 0 game, 1-4; NBT `editorScale`). Auto (`autoScale`) = the largest scale leaving >= 640x400 GUI px; it is the default only in production (`FMLLoader.isProduction()`), dev runs default to Game so the GUI 3/4 text-fit checks still run at 3/4. A new editor screen class must be added to `isEditor`. Checked in `runHologramCreatorCheck` (game 3, editor 2) and `runHologramSimpleHCheck` (autoScale values).
**Names:** `HologramBlockNames.disambiguate` is the one place duplicate block names get "(wall)" or "(path)" (picker).

**Timeline (1.44.0).** `HologramSpec.timeline` (`hologram/HologramTimeline`, NBT key `timeline`) holds tracks that target
ROOT, a group id or a layer **uid** (`HologramLayer.uid`, `[A-Za-z0-9_-]{1,24}`; the spec gives missing or repeated uids a
fresh `lN`). Effect tracks address an effect by index; `HologramCreatorScreen#tlEffectMap` shifts them on reorder and delete. A key's easing
shapes the segment that leaves it; CUBIC is CSS cubic-bezier (x clamped 0..1, y -2..3). `HologramTimelineEval` is pure and
allocation-free per frame; it binds track slots once per spec instance (cached on the timeline object, not part of
equality), and the renderer reads keyed values as *replacements* for the static base, then adds `HologramAnim.motion` on
top. Do not fold motion into the timeline or the reverse. The clock is `client/HologramTimelinePlayer`: game time, frozen
by the editor Pause, restarted by the start trigger; the strip's playhead (`setPlayhead`) overrides it for the edited
hologram only and is never saved. Caps (`hologramTimelineMaxTracks`/`MaxKeys`) are enforced in
`HologramNetwork.timelineProblem` (every save path). Registrar "4".

**Assets** (`hologram/asset/*`, `client/asset/HologramAssets`, details in `hologram/asset/README.md`). Stored as
`<world>/foxstweaks/assets/index.json` plus immutable `blobs/<sha256>`; a blob is a canonical FTAS bundle (PNG frames +
millisecond delays), so the hash dedupes. PNG/JPEG/GIF uploads are validated (magic, dimensions before decode, pixel and
frame budgets), downscaled and re-encoded on the server. `foxstweaks:asset` payload (own optional registrar "2"):
30,000-byte sequenced chunks (serverbound packets are capped at 32 KB), lazy downloads, one upload per player per second,
40 packets/s, 30 s expiry. File system errors are logged and sent to the client only as "Asset storage error" (their
message carries absolute server paths). `Holograms` retains/releases assets on save and removal; release never deletes.
Client: hash-verified 200 MiB disk LRU, 32 MiB compressed in RAM, `HologramAssets.texture(hash, seconds)` returns null
while loading and reuses one `DynamicTexture` per asset. JPEG frames (every converted video) decode through LWJGL's `STBImage`, never
ImageIO: ImageIO's JPEG reader failed in a real pack with an `Error` that left the frame blank and the thumbnail
unanswered, while working in dev runs (1.46.1). `runHologramImageCheck` asserts the JPEG bundle's thumbnail and texture. SERVER section `assets`. Dev check `runHologramAssetCheck`
(`run-hologram-asset/`). Not verified: non-op multiplayer, cache eviction under stress; ImageIO normalisation runs on the
server thread and can stall an upload tick.

**Video conversion** (`media/*`, plain Java, no Minecraft classes except `MediaConfig`, so `build.bat mediaSelfTest` runs
it in a bare JVM against a real ffmpeg). `FfmpegLocator`: `mediaFfmpegPath` (exe, folder or bare name), then PATH, then
common install folders; a candidate counts only after `ffmpeg -version` answers within 5 s, and the answer is cached.
`VideoConverter.convert` sniffs the container (mp4, EBML, GIF, AVI), runs ffmpeg from an argument list (never a shell)
with optional `-ss` before `-i` (clamped `VideoConverter.Trim`), `-t`, `fps`, `scale` and `-frames:v` caps, polls the temp folder for the byte cap (`-fs` caps each image2 file, not
the total), kills the process tree on timeout, and moves frames out only on full success. One conversion at a time, queue
of 4. Server section `media` (`mediaFfmpegEnabled`, `mediaFfmpegPath`, `mediaConvertTimeoutSeconds`). Only mp4 is
exercised by the self test (including `-ss`/`-t` middle-window trim on a color-band clip and hostile trim clamping); rotation metadata is untested.

**Image layers (1.44.0).** `HologramLayer.Kind.IMAGE`: the id is the asset's hash, and the settings are string props
parsed and clamped by `hologram/HologramImage` (`w`, `h` where 0 keeps the aspect ratio, `billboard` FIXED/FACE/FACE_Y,
`sides`, `play`, `speed`, `start`); the layer's `fullbright` flag means emissive. `HologramRenderer` draws one textured
quad per layer from `HologramAssets.texture(hash, t)`, with `t` from the timeline's clip time when there is a timeline
(`mediaClock`), so the timeline playhead scrubs animations. Every save path runs `HologramNetwork.imageProblem` (every hash in
the library, at most `hologramImageMaxLayers`). Uploads must be a second apart (server rate limit). Dev check `build.bat runHologramImageCheck`
(`run-hologram-image/`): PNG, GIF and frame-bundle uploads through the in-game asset channel (`HologramAssets.uploadBytes`),
library listing, thumbnails and delete (refused while used unless forced), the Creator's *Change picture*, NBT round trip, screenshots at two times (GIF changes, PNG does not), billboard after a camera
move, timeline scale, caps, 48-hologram benchmark (~5.9 µs each). The mp4 step is skipped when rig has no ffmpeg. Not
verified: non-op uploads, shader packs, dedicated servers.

**Entity life (1.44.0).** `client/HologramEntityLife` samples animation fields without calling `tick()` or `aiStep()`:
walk/run from the hologram clock, FLY/SWIM set ground/water/swimming flags and wing/tail/tentacle fields, and public
`AnimationState` fields (idle, fly, roar, sniff, croak, roll-up, sit) are restarted at the clock-derived age. Entity
instances are per owner and layer, never shared (shared instances made one layer's pose leak into another). Interpolation
endpoints (`xo`, `oFlap`, `...O`) must come from the clock too, or backward seeks and tick boundaries jump; reset the
axolotl's model history before sampling. `offered(id)` decides which mob-specific choices the editors show. The access
transformer widens the fields it writes. Dev check `runHologramEntityAnimCheck` (`run-hologram-entity-anim/`) verifies
real model poses, backward seeks, tick boundaries and instance isolation; the mob matrix is in
`docs/hologram-entity-animations.md`. Not verified: GeckoLib/AzureLib mobs.

### Text layers (`hologram/HologramText`, `client/HologramTextRenderer`)

`HologramLayer.Kind.TEXT`: `id` is the text (the two characters `\n` = newline), everything else is string props with
client-side defaults, normalised and capped in the common `HologramText` (`MAX_TEXT` 400, 8 lines, 48 props). The looks (see "Looks are JSON files" below; formerly the `PRESETS` list)
(sign = shop fascia, cafe, diner, cyberpunk, cyberticker, hacker, neon, billboard, ticker, led, marquee, retro, hazard, wooden, hanging, plain, and the board-less neontext, cybertext, shoptext, plus gold, frost, inferno, graffiti, bubble, horror, outrun, subtitle, glitch, hotel (stacked), terminal, synthwave, chrome, starry, tubeneon, circus (arc), poster (per-line), club (music): several carry a built-in `lfx` letter effect) are just prop maps; the Creator's Look chip
replaces the style and keeps the text unless it is still the preset's sample. Works on any server (no assets).

- **Bake, then quads.** `HologramTextRenderer` paints with Java2D on the render thread into DynamicTextures: a **panel**
  (background pattern, frame, badge, unlit LED dots), a **strip** (the text, glow, outline) and, for broken neon, a second
  **flick** strip. Per frame it only emits quads: scroll = UV offset on the repeating strip (LED boards step whole dots),
  edge fade / rainbow / blink / pulse / flicker = per-vertex colour and alpha. Bake cache keyed by id + sorted props,
  10 entries, failures remembered; `HologramTextRenderer.clear()` (from `HologramClient`'s clear hook) frees the textures.
  `q` picks pixels-per-block (1-4 = 64 / 96 / 128 / 192, default 128) and the bake steps it down when panel or strip would exceed the texture caps.
- **Draw order is explicit.** `drawFace` emits panel (z 0), bulbs (0.003), strip (0.004), flick (0.006), and `flush` runs
  `bufferSource().endBatch()` after each pass: the buffer source otherwise draws started types in its own order, and the
  text came out before its board (the board then covered it). `endBatch(type)` alone left the batch pending, so use the
  no-argument form. Slab and mounts flush before the faces.
- **Glow/strip render types (`TextTypes.glass`) are linear-filtered and do not write depth** (`COLOR_WRITE`); the panel type
  writes depth. Do not make glass write depth: letter cells overlap by their glow margin, and a transparent halo that wrote
  depth cut notches out of the next letter (and left streaks). Hard-edged nearest filtering made the glow blocky.
- **Letter atlas:** with letter effects each glyph is inked into its own padded cell of an atlas (`Baked.gu0/gu1` = atlas u,
  `gx0/gx1` extended by the glow margin), so moving letters have no square seams. If the atlas would exceed `MAX_STRIP_W`
  the bake falls back to slicing the strip (`gu = gx / sw`).
- **Render type is `entityTranslucent`** for every quad (the emissive type washes out under Iris); `lit` = `FULL_BRIGHT`.
  The text goes through `TintedBuffer`, so hologram effects tint it. Mounts and the slab are flat-colour boxes on the white texture.
- **`sides` without a slab** splits the two faces by 0.024 blocks; on one plane the back face showed through the front
  (a ticker's badge appeared mirrored at the far end). Since nothing hides the far face either, `drawLayer` also skips the
  face whose normal points away from the camera (camera-relative pose: skip when `normal . position > 0`); otherwise the
  front letters show mirrored through the back one. With a slab both faces draw (the slab occludes).
- **Close-up check:** `build.bat runHologramTextClose` (run on rig; `HologramTextCheck` stage 60/61, `CLOSE` array, entries
  ending `-back` view the sign from behind with the wall removed) writes 18-frame sequences `close-<name>-NN.png` under
  `run-hologram-text/screenshots/`; use it with Iris + a pack to look at shader output.
- Billboard facing (`bb`) rebuilds the pose the way `drawImage` does.
- **Curved text** (`arc`, degrees, -300..300): still text only (no scroll, typing, broken neon, stacked or matrix), drawn
  through the per-letter path (`drawLetters` places each glyph on a circle of radius `textWidth / arc` and leans it).
  The bake adds the sagitta of the end letters to the board height (`sagD`) and forces valign top (arc > 0) or bottom.
  `HologramText.estimate` adds the same so the reach box fits.
- **Per-line styles** (`lsize` / `lcolor`, `|`-separated, one entry per line; size 0.3..3, empty colour = layer colour):
  each line gets its own font size and baseline in the bake. Not for stacked or matrix text. Creator: LINES section in
  the Text tab (S/M/L/XL chips, colour swatch), written by `setListProp`.
- **Music board** (`bsync` none/beat/bass/level): `musicLevel` samples `AudioHub` (AUTO, at `HologramAudioEval.listenAt()`)
  with its own attack/release envelope per layer; it brightens the board and scales the shimmer/scan/chase overlays.
  `AudioHub.usesAudio` must count it, or the tap never copies audio. `HologramTextRenderer.devMusic` (>= 0) overrides
  the signal for checks; rig has no audio device.
- **Tube font** (`font=tube`): the glyph mask is thinned to a skeleton (Zhang-Suen), short spurs pruned, then stroked
  with a round brush (body, bright core, halo) in `tubeInk`. Never bold.
- **Look grid** (Creator ▦ next to the Look chip, `lookGrid`): `HologramTextRenderer.drawPreview(g, preset, ...)` bakes
  a still, motion-free copy of each preset (prop `_pv`, q=1, first line only) into a 64-entry cache freed by `clear()`.
  Tooltips `Look tile: <name>`.
- **Looks are JSON files** (`hologram/HologramLookStore`, common code; client side `client/HologramLooks`). The built-in
  looks are `assets/foxstweaks/looks/<name>.json` (`{"name", "sample", "props"}`) in the order of `_order.json`; the
  hand-written `PRESETS` list is gone. Order of merging: built-in < `config/foxstweaks/looks/*.json` on this machine (a
  config look of the same name replaces the built-in one in place) < the server's own config looks (only add new names;
  they never change what a player's own look means). A bad file or name (`[a-z0-9_-]{1,24}`) is warned and skipped.
  The client reads built-ins through the resource manager (a resource pack can replace or add looks: names missing
  from `_order.json` follow in file order) on every resource reload and from the Creator's ↻ button; common code (the
  `/foxstweaks hologram text` command, `HologramText.preset/normalize`, a dedicated server) reads the same files from
  the jar classpath and installs them lazily. **Sync:** `HologramLooksNetwork` sends the server's config looks on join
  (`foxstweaks:hologram_looks`, registrar "1", `optional()`, skipped for a client without the channel, cap 64 looks /
  64 KB, re-validated by the client); they show as "(server)" / an `S` tile marker and are dropped on disconnect. A
  dedicated server re-reads its folders on `ServerAboutToStartEvent`. **Save look** (Creator "+" next to the Look chip,
  `HologramLooks.save`) writes the layer's style props (no text, no `pre`) to `config/foxstweaks/looks/<first word>[-n].json`
  and reloads; config tiles carry a `C`. Adding a look = drop one JSON file and list it in `_order.json`.
- **Custom fonts** (`client/HologramFonts`): a `font` value with a prefix is not a built-in. `g:<Family>` is a Google
  Fonts family (CSS2 API with a non-browser user agent, which answers with TTF links; the family name is case-sensitive),
  downloaded once on a daemon worker (`foxstweaks-fonts`) to `<gamedir>/foxstweaks/fonts/google/` (only https from
  `fonts.gstatic.com`, 8 MB cap; a missing bold leaves a `-700.none` marker); `sys:<Family>` is an installed font;
  `file:<name>` is `config/foxstweaks/fonts/<name>.ttf|otf` (`<name>-Bold` is its bold). `get` never blocks: while a
  font loads (or when it never arrives, e.g. another player lacks the PC font) the bake uses the built-in in `fontf` and
  marks the `Baked` `pending`; `HologramFonts.generation()` (also moved by a background picture arriving, `assetGen()`)
  makes `baked()`, `FAST` and the look previews re-bake. The Google catalogue (`fonts.google.com/metadata/fonts`, latin
  only, by popularity) is cached 7 days as `catalog.json`. Creator: the dock's font row ends in a *More…* chip and the
  Text tab has *More fonts…*; both open the fonts side panel (tabs Google / This PC / Files, search box `fontSearch`,
  ↓ = not downloaded yet). Picking a Google font also sets `fontf` from its category. `fsx` (0.5-2) squeezes or widens
  every font except `led` via an `AffineTransform`; `worn` (0-1) erodes the baked strip with value noise and speckles.
- **Background picture** (`bgimg` = asset hash, `bgfit` cover/contain/stretch/tile, `bgia` opacity, `bgdim` darken):
  frame 0 of a library asset is painted into the panel after the board pattern and under the frame, clipped to the
  rounded board. It counts as a use in `AssetNetwork.imageUses`, and every save path refuses a hash missing from the
  library (`HologramNetwork.imageProblem`). Creator Board tab, PICTURE section: *Choose picture…* opens
  `HologramAssetScreen` in chooser mode (`chooser(...)`: one click picks, no streams or models). Also new on the board:
  `bg=grunge` (worn paint blotches, scratches, vignette from `bgc`/`bgc2`) and `frame=inset` (thin line inset from the
  edge). The `station` look (GRAND CENTRAL) uses all of them with `g:Playfair Display`.
- **Fonts panel extras:** a fourth tab *★ Mine* lists favourites then recent (`HologramFonts.favourites/recent/toggleFavourite/noteUsed`,
  saved in `<gamedir>/foxstweaks/fonts/mine.json`; `pickFont` notes a pick; right-click a row stars it). Rows draw the
  name in its own font (`HologramFonts.nameTexture`, 64-entry LRU of DynamicTextures, render thread): never for a Google
  font that is not on disk (no download just for a preview), and not when the face cannot draw its own name.
- **Word colour:** while the text box has a selection, `swatches` for key `color` becomes *Word* (tooltip `Word: #hex`)
  and wraps the selection in `[c=hex]..[/c]` (`colourSelection`, one undo step). The selection survives the click
  because `EditBox#setFocused(false)` does not clear it.
- **Relief** (`rel` none/emboss/engrave, `rlf` 0..1, default 0.6): `HologramTextRenderer.relief` shades letter-body
  pixels (alpha >= 96) from the alpha gradient lit from the top left, after `wear`; glow pixels are left alone.
  Checked in `runHologramTextCheck` (top/bottom edge brightness vs flat) and `runHologramSimpleMoreCheck`.
- **Looks keep the picture:** `applyLook` copies `bgimg/bgfit/bgia/bgdim` over the look (`pictureProps`), and look tiles
  call `drawPreview(g, preset, extra, ...)` with those props (cache key includes them).
- **Side panels in simple mode:** *All* (looks) and the fonts panel open in the slot the All settings drawer uses
  (`sidePanel`, right side, `rightX`/`rightW`), never over the middle; opening one from the drawer hides the drawer and
  closing it (✕ / Esc) brings the drawer back (`sideFromDrawer`). Checked in `runHologramSimpleCheck` (`devSide`,
  `devSideX`, `devFontSearch`, Google list + downloads) and the picture in `runHologramSimpleMoreCheck`
  (`HologramAssetScreen.devChooser/devChoose`).
- **Minecraft font** (`font=mc`, first choice in the Creator, label "Minecraft"; the look of sign, wooden, hanging, plain):
  `client/HologramMcFont` reads the game's bitmap font (`font/default.json` and its `reference`s, `bitmap` and `space`
  providers, through the resource manager so packs apply; ttf/unihex are skipped) and turns each lit pixel into a unit
  square, merged per glyph into one `Path2D`. The unit is `max(1, round(px/9))` texture pixels and pen/baseline are rounded
  to whole pixels, so letters are pixel-crisp (check: an mc strip holds <= 3 alpha levels with glow/edge/shadow off, an OS
  font many). `HologramTextRenderer.Line` hides whether a line is an AWT `GlyphVector` or an mc `Laid`, so glow, outline,
  per-letter styles, letter effects, stacked text, arcs and per-line sizes work unchanged. Advance = vanilla's
  (`(int)(0.5 + width * scale) + 1`); bold = the glyph drawn twice one font pixel apart (+1 advance); italic = shear.
  Characters the bitmaps lack fall back to an OS font sized to match. `HologramText.estimate` uses ~0.6 board widths per
  em per character for mc. `HologramMcFont.clear()` runs from `HologramTextRenderer.clear()` (resource reload).
  Dev hook `HologramTextRenderer.devBakeStrip(layer, ppb)` returns the strip image. Not verified: other resource packs'
  fonts, glyph-heavy ttf/unihex text (CJK uses the OS fallback, anti-aliased).
- Check stages 100-109, 140, 141 (`idea-*.png`, text vs. no text on a fixed black board) cover these: arc ends lower than the middle, top line taller than the bottom
  on a fixed black board, loud board brighter than quiet; Creator stages 120-139 click the grid, a tile, a line size and
  colour, the tube font and Music.
- **Per-letter styles** (`hologram/HologramTextMarkup`, pure Java): `[c=hex]`, `[e=hex]`, `[wave]`, `[bounce]`, `[shake]`, `[rainbow]`, `[drop]`, `[pulse]`, `[type]`, `[glitch]`, `[flip]`, `[fire]`, `[flicker]`, `[jelly]`, `[swing]`, `[sweep]`, `[zoom]` tags (bit mask = 1 << index in `FX_NAMES`; `fire` and `rainbow` glyphs bake white and take their colour from the vertex colour; scale effects pulse and flip shrink the quad about its centre), parsed by `HologramTextRenderer.Cfg`; unknown tags stay literal. Bake: glyphs of equal colour+outline are inked together (own glow each); per-glyph styles only when every glyph is one char (`aligned`), else tags are ignored. Letter motion (`lfx`, `lfxs`, `lfxa` props, or tags): only for still text (scroll none, not LED/type/broken); the bake keeps one strip rect per non-space glyph (`Baked.g*`) and `drawLetters` emits one moving quad each. **Back face (`sides`) must use the front letter in the same column (`gmirror`)**, or the two faces leave different gaps and the back text shows through the front (seen as ghost rows). Creator: LETTERS section, `wrapText` wraps the EditBox selection. Check: `runHologramTextCheck` stages 30-39, 40-51 and 53-56.
- **Stacked text** (`dir=v`): each line is a column of letters, columns run left to right, `align` places letters
  inside a column, `ls` is the gap between letters. `valign` (top/middle/bottom) only matters when `h` is larger than
  the text. `HologramText.estimate` must stay in step with the bake's layout (the reach box uses it).
- **Backgrounds** (`bg`): flat ones are painted once into the panel; the patterned ones listed in
  `HologramTextRenderer.tileable` are a tile on a REPEAT-wrapped texture (`Baked.base`/`marks`, `tileW/H`, `radius`), so
  `banim=scroll|rise` move them by UV with no rebake. `banim` shimmer/scan/chase/breathe are quads/tint at draw time
  (`drawShimmer`, `drawScan`, `drawChase`, `boardCol`), speed `bas`. The marks layer and overlay draw as glass at z
  0.001/0.002 over the base (panel type, writes depth).
- **Readability floors**: off-phases never go fully dark (broken neon 0.22, blink 0.28, letter flicker dims to 0.25);
  under a shader pack anything lower made whole words vanish in screenshots. Don't lower them.
- Creator: `T` button, `renderTextShape`: text box, Look row (◂ chip ▸), then five tabs (`TEXT_TABS`, static `textTab`,
  `devTextTab`): Text, Motion, Letters, Board, More. Controls are `seg` (segmented choice, tooltip `Label: value`, or
  `key: value` when unlabeled, e.g. `bg: stripes`), `toggles` (`Label (on/off)`) and `swatches` (`Label: #RRGGBB`);
  dependent rows (speed, colour 2, badge colour, mount length) only render when they apply, so a check must click the
  parent first and wait a frame. Command `/foxstweaks hologram text <preset> [text...]`.
- **Dev check**: `build.bat runHologramTextCheck` (`run-hologram-text/`, run on rig with `-Wait`): draws every preset against
  an empty baseline, checks the ticker scrolls, letter effects move, stacked text is taller than wide, valign moves the
  text, every board animation changes between two frames, walks every Creator tab, then closes the Creator (its live
  preview would replace the close-up layers) and records the close-ups. Screenshots in `run-hologram-text/screenshots/`. Not verified: shader packs,
  the Creator panel in a live client, many text layers at once.

### Generated layers (`client/HologramProcedural`, `client/HologramPixel`)

Three layer kinds that need no upload and store only an id plus string props (so they work on any server):

- **FX** (`HologramProcedural.particle`): pure function of time and a seeded hash, drawn as glow billboards
  (`entityTranslucentEmissive`). Styles vortex, fountain, helix, galaxy, burst, rain, orb. Props count, radius, height,
  size, speed, seed, color, color2.
- **CIRCLE**: three counter-rotating Java2D-painted textures (rings, ticks, spikes, star polygons, runes, nodes), cached
  per style and colour. Styles seal, arcane, sun, clock.
- **PIXEL** (`HologramPixel`): plays a baked PixelFX sheet (`assets/foxstweaks/pixelfx/<name>.png` + `.json` with
  `w h n ms cols`) as a camera-facing billboard. Props size (height in blocks), speed, hue (15 degree steps, recoloured on the
  CPU at load and cached, 12 sheets max), glow. PixelFX is MIT (Patch, Hugo Duprez): `PIXELFX-LICENSE.txt` and
  `PIXELFX-NOTICE.md` must stay in that folder. **Render type must be `entityTranslucent`, not the emissive one**: under
  Iris the emissive type washes every sprite to white. `clean()` drops dark, not-quite-opaque pixels: PixelFX bakes its
  shadow pool into the colour layer and it shows as a black blob at night.
- **Adding an effect**: in a PixelFX clone run `node tools/render.mjs <id> --sheet --no-actor --bg none --out DIR`, write
  the small `.json` (cell w/h from `frames[0].frame`, `n` frame count, `ms` = `duration`, `cols` = image width / cell w),
  and add the name to `HologramPixel.NAMES` and the `pixel` command suggestions. `heal` was left out: it bakes in an actor.
- Creator: header buttons `▦ ✦ ◎`, `renderGeneratedShape` has the chips and sliders. Commands `/foxstweaks hologram pixel|fx|circle`.
- Checked on rig (`runHologramQa`, Iris + Sodium + Complementary Unbound): all seven sheets, hue shift, Creator buttons,
  effect chip and sliders. Not checked: other shader packs, dedicated servers, many pixel layers at once.

### Music-reactive holograms (`client/audio/*`, `hologram/HologramAudioMod`)

**Tap**: mixins on the sound engine feed streamed (`AnalysingAudioStream`) and static (`StaticSoundCache`) buffers into
`AudioTap`, a ring buffer per playing sound with its position and category (RECORDS = the Jukebox/Note Blocks slider, so
any mod playing through vanilla's sound engine in that category counts; MUSIC). Nothing is copied or analysed unless a
visible hologram or an open audio screen asked for that source this frame; `runHologramAudioCheck` asserts the idle path
(no analyse calls, no copy, capture idle).

**Analyser** (`AudioAnalyser`): 1024-point FFT, Hann window, 60 Hz hops -> level, bass, mid, high, plus a beat from
spectral flux with an adaptive threshold, all auto-gained to 0..1. **System audio** (`SystemAudio`): WASAPI loopback
(`WasapiCapture`) with OpenAL capture as the fallback. Off by default, per player in `config/foxstweaks-audio.json`
(device, on/off, listen at player or hologram); only the five levels ever exist, nothing is recorded or sent.
`devUseFake` swaps in a synthetic backend for checks.

**Modulation** (`HologramAudioMod`, evaluated by `HologramAudioEval`): `value += amount x signal` with attack/release
envelopes, an optional beat step and a clamp; several on one value add up. Effect modulations live on the
`HologramEffect`; root/group/layer modulations are timeline audio links. Presets (`HologramAudioMod.Preset`) only touch
the params they use, so applying one twice changes nothing; FLASH_BEAT and GLOW both drive brightness, so the later one
wins. Server caps `hologramAudioMaxPerValue` (4) and `hologramAudioMaxPerHologram` (64), enforced on editor and web saves.

**Not covered**: mods that play sound outside vanilla's `SoundEngine` (WaterMedia/VLC, Simple Voice Chat); only system
audio hears them. A SPIN with both a trigger and an audio link keeps the trigger's clock.

**Dev check**: `build.bat runHologramAudioCheck` (game dir `run-hologram-audio/`, no extra mods): analyser bands on
generated tones, a 120 BPM click track, the live path through the fake backend, presets, NBT round trips, caps, the
Creator/panel/settings UI, server save, the over-cap refusal and the lost-device status with Retry. Controls are
laid out per frame, so a check can click a control only one frame after it appears. Rig has no audio device: a real
jukebox and real system audio are verified only by hand.

### 3D model layers (`hologram/model/*`, `hologram/HologramModelSettings`, `client/HologramModels`)

A model is an asset like a picture: uploaded as `AssetPayload.MODE_MODEL` (3), sanitised on the worker thread
(`AssetStore.prepareModel`), committed with metadata type `MODEL` (`frameCount` = animation count, no delays) and
refcounted by `AssetNetwork.imageUses`. The stored blob is **FTM1** (`ModelData`, pure Java, hard caps: 512 nodes,
65,536 vertices, 131,072 triangles, 8 textures at 2048 px / 8 MiB, 8 skins, 256 joints, 64 animations, 4096 channels,
120k keys, 600 s); the original file is never kept. Nothing under `hologram/model/` imports Minecraft, so
`build.bat modelSelfTest` runs the readers, round trip and posing in a bare JVM.

- **Model**: node tree (parents first, TRS with quaternion rotation), prims (pos/nrm/uv/16-bit idx, optional 4 joints +
  weights, texture index, colour, alphaMode, doubleSided), skins (joint nodes + column-major inverse binds), animations
  (channels that REPLACE the rest value of translation/rotation/scale; LINEAR or STEP; ONCE/LOOP/HOLD).
- **`GlbReader`**: glTF 2.0, `.glb` or self-contained `.gltf` (data URIs). Triangles only, bounds-checked accessors,
  CUBICSPLINE sampled to its values, textures re-encoded to PNG by `ModelTextures` (ImageIO, ≤ 2048). Ignored: morph
  targets, sparse accessors, cameras, lights, KHR extensions.
- **`BlockbenchReader`**: units are 1/16 block; a group node sits at `origin - parentOrigin`; cube geometry is
  `from/to - cube origin`; an unrotated, unanimated cube merges into its group node. Euler order is ZYX
  (`ModelPose.eulerZyx`); animation Euler is baked to quaternion keys (extra keys for turns over 60° per segment).
  Face corners: u runs along the viewer's right seen from outside; up TL = (from.x, from.z), down TL = (from.x, to.z).
  A vanilla block-model `.json` (no outliner) is rewritten to that shape by `adaptVanilla` and drawn untextured (its textures are
  resource names). Catmull-Rom/Bezier play as linear. **The Euler order and face orientation were derived, not compared with a real
  Blockbench render.**
- **`ModelPose`**: `evaluate(anim, time)` then `pose(node, prim, outPos, outNrm)` (rigid or skinned), `bounds`, `wrap`.
- **Layer**: `HologramModelSettings` (`h` height in blocks, 0 = native; `anim` name; `play`; `speed`; `start`) in the
  layer's string `props`, normalised in `HologramLayer`'s constructor. The server never loads the model, so
  `HologramSpec`'s reach box is a generous column of the drawn height. `HologramNetwork.MAX_MODEL_LAYERS` = 4.
- **Drawing**: `HologramModels.draw` keeps one runtime per asset hash (decoded model, `DynamicTexture`s, scratch arrays;
  8 kept, freed in `HologramAssets.clearMemory`), poses every prim on the CPU per frame and emits through the layer's
  own buffer (`entityCutout`/`NoCull`/`Translucent` per texture, white texture when untextured), so tint, glow and
  shader packs behave like other layers. Clock is `mediaClock`, so the timeline playhead scrubs animations. A faint
  box shows while the asset loads. Bottom-centred, scaled so the rest-pose height is `h`.
- **Editors**: `HologramAssetScreen` (3D tile, `HologramLayer.model`), `HologramAssetImport` (`.glb/.gltf/.bbmodel` or
  sniffed content, no image fitting), Creator `renderModelShape` (animation cycle, loop, speed, height); the library listing adds `animations` names once
  the game has decoded the model (first listing may be empty: reload). No face-camera option on models yet.
- **Dev check**: `build.bat runHologramModelCheck` (game dir `run-hologram-model/`, run on rig with `-Wait`): uploads a
  Blockbench cube and a skinned glb through the real asset channel, refuses garbage, checks stored metadata, client
  decode, 12 triangles drawn, and that the picture changes between two animation times. Report
  `run-hologram-model/foxstweaks-hologram-model-check.txt`. Uploads must be ≥ 1 s apart (server rate limit).
  Not verified: textured glb, skinned meshes in motion on screen, shader packs, GeckoLib-style rigs, large models.

### Search box assist (`client/search/*`, `mixin/EditBoxSearchAssistMixin`)

One mixin on vanilla `EditBox` (every mod's search field is one, or a subclass) instead of a patch per mod.
`SearchAssist.isSearchBox` decides: the box's message, hint or their translation keys, or its class name,
contain "search"/"filter"/"find" (`searchAssistExtraBoxes` adds names, `searchAssistSkipBoxes` removes them;
default skip: `ShaderPackScreen`, which has its own). Found by scanning ATM10 and TNP Limitless 8 jars: ~150
mods use `EditBox` near a "search" string (EMI, JEI, AE2/RS terminals, Create, Patchouli, Modonomicon, creative...).

- **Autocomplete**: after each change `SearchVocab.complete` sets `EditBox#setSuggestion` (grey text; vanilla
  only draws it with the cursor at the end). Tab takes it. A suggestion another mod set is never replaced
  (`foxstweaks$ours` remembers ours).
- **Did you mean**: `SearchVocab.correct` fixes each plain word of 4+ letters that is not a known word (and
  is not a still-growing prefix on the last word): same first letter, optimal-string-alignment distance 1
  (2 from 8 letters), most common candidate wins. Any search syntax (`@ # $ / " - |` ...) skips the whole
  query. Shown under the focused box; Tab takes it.
- **Autocorrect** (`searchAssistAutocorrect`): `@ModifyArg` on the `responder.accept` call inside
  `onValueChange` hands the listener the corrected text; the box keeps what was typed. Boxes that read
  `getValue()` themselves only get the suggestion. `getValue` is deliberately not hooked: mods write it back.
- **Vocabulary** (`SearchVocab`): item, entity, mob effect and mod display names in the current language,
  rebuilt when `Language.getInstance()` changes. It does not know mod-specific words (setting names, quest
  titles), so those boxes get fewer suggestions; a word absent from it is never "corrected" unless a known
  word is within the distance above.
- Targets the private `EditBox#onValueChange(String)`, `keyPressed`, `renderWidget` (Mojang names, checked
  with `javap`); `require = 0`, so an upstream rename drops the feature silently. Client section, toggle
  `searchAssist`.
- **Dev check**: `build.bat runSearchAssistCheck` (game dir `run-search/`, no extra mods, run it on rig). Needs no
  world: `client/dev/SearchAssistCheck` types into real `EditBox`es on the title screen and checks the listener text,
  suggestion, did-you-mean, Tab, search syntax, prefix words and a non-search box. Report
  `run-search/foxstweaks-search-check.txt` (21 checks, all PASS).
- **Real-mod checks**: `runSearchEmiCheck`, `runSearchJeiCheck`, `runSearchAe2Check` (`client/dev/SearchAssistModsCheck`, reflection
  only; game dirs `run-search-emi|jei|ae2`, drop the mod jars in each `mods/` first: EMI; JEI; AE2 + GuideME). They build a
  flat creative world, open the viewer (AE2: place an `ae2:terminal` part, open it), type `diamnod`, then `iron ing`, check
  the corrected text reaches the mod (EMI/JEI results, AE2 repo search string) and that Tab completes, and write
  screenshots + `foxstweaks-search-<mode>.txt`. All PASS (EMI, JEI, AE2). Screenshots in README come from these (`docs/search-assist/`).
- **Prefixes**: EMI, JEI (default prefix mode) and AE2 agree: `@` mod, `#` tag, `$` tooltip (JEI adds `%` tab, `^` colour, `&` id; AE2 `^` id). `SearchVocab.completePrefixed` completes after the prefix with that kind of thing only: `@` mod ids, `#` item tag paths (rebuilt when the tag count changes; empty on the title screen), `$` the most common name word. `correctMods` fixes `@` ids only. The mod checks type `@minec`, `#ingo`, `$diam` in a world (all complete). Other prefixes are left alone.
- **Gotchas**: EMI sets its own suggestion to `""`, so empty counts as unset. AE2's box has no "search" label: the default
  `searchAssistExtraBoxes` is `["MEStorageScreen"]`, matched against the screen's class chain (parents too). JEI's box shows the corrected
  filter text. An AE2 terminal with no network has zero results, so that check uses the repo search string instead.

### Sophisticated recipes in EMI (`client/compat/SbEmiFill`)

EMI's "+" (and its craft keybinds, both of which end in `EmiRecipeFiller`) refused Sophisticated
Backpacks' tier upgrades and dyeing with *"Current workstation does not support recipe"*:
Sophisticated Core shows those recipes **split**, one EMI recipe holding only the ingredients, another
only the results, so EMI's handler never sees a complete 3x3 craft.

`SbEmiFill.forFill` builds a plain `EmiCraftingRecipe` from the split halves and hands it to EMI
instead: `CraftingSpecEmiRecipe`'s `gridInputs` + `spec.getOutputStacks(variants)`, or
`GroupedCraftingEmiRecipe`'s `recipeHolder.value().getInputSlots()/getResultStacks()`. The replacement
is cached per EMI recipe (weak keys, so an EMI reload drops it).

- **Self-disabling:** only recipes from
  `net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.emi.` that still return
  `supportsRecipeTree() == false` are swapped. Once Sophisticated Core ships whole recipes nothing
  matches. Anything unexpected (renamed fields, a grid that isn't 9 slots, empty ingredients) leaves the
  recipe alone and warns once.
- The Sophisticated Core side is reached by reflection and by class-name prefix only; the EMI side is
  `compileOnly` (`emi_version`) and the two mixins (`SbEmiFillButtonMixin`, `SbEmiFillerMixin`) target
  `RecipeFillButtonWidget`/`EmiRecipeFiller` by string, `require = 0`. Toggle: `sbEmiFill`. Client.

### TrashSlot on slotless menus (`mixin/TrashSlotGuiHandlerMixin`)

Waystones' settings screens are `AbstractContainerScreen`s over a menu with no slots. TrashSlot still
draws its slot there, and GuiTween's `renderSlot` hook then calls `menu.getSlot(index)` on the empty
list and crashes. `TrashSlotGuiHandlerMixin` `@Inject`s `TrashSlotGuiHandler.onScreenDrawn` at `HEAD`
(cancellable, by string target, `require = 0`) and skips drawing when the open container menu has no
slots - a screen with no slots has nothing to trash. No config: it is three lines of crash guard, not a
feature. Client.

### GAG Temporal Pouch curio (`gag/TemporalPouchCurio`, `gag/TemporalPouchNetwork`, `client/TemporalPouchKeyHandler`)

The slot is pure data: `data/foxstweaks/curios/slots/temporal_pouch.json` and `.../curios/entities/temporal_pouch.json`
(both behind a `neoforge:mod_loaded` condition on `gag`, which Curios honours) plus the item tag
`data/curios/tags/item/temporal_pouch.json` holding `gag:time_sand_pouch` (`required: false`). Icon:
`textures/slot/temporal_pouch.png`, picked up by Curios' blocks-atlas `slot/` source. Slot name lang key:
`curios.identifier.temporal_pouch`.

GAG's `TemporalPouchItem` only gains time in `inventoryTick`, which Curios never calls, so
`TemporalPouchCurio` (an `ICurioItem` registered with `CuriosApi.registerCurio` in common setup, only when both
GAG and Curios are loaded) runs `ItemStack.inventoryTick` from `curioTick` every 20 ticks. GAG's own
anti-stacking check (zero the smaller of two pouches) only scans the main inventory, so the equipped pouch
skips ticking while another pouch is in the inventory.

The hotkey (`key.foxstweaks.use_temporal_pouch`, unbound) sends an empty `UsePouchPayload` when the client
is looking at a block. The server ray-traces itself (`player.pick` at `blockInteractionRange`, then
`canInteractWithBlock` and `mayInteract`), finds the equipped pouch with `findFirstCurio`, and calls
`useOn` with a `UseOnContext` built on the curio stack: `TemporalPouchItem.useOn` takes its stack from
`ctx.getItemInHand()`, so no hand swapping is needed. Curios types live only in `TemporalPouchCurio`;
`TemporalPouchNetwork` reaches it behind `isAvailable()`. Curios is a `compileOnly` dependency; GAG is not
needed at compile time (looked up by id). Against GAG 5.2.0 and Curios 9.5.1. Toggle: `temporalPouchCurio`
(filling + hotkey; the slot itself is data and stays).

### Ars Nouveau source from simulated growth and kills (`ars/compat/ArsSourcelinks`, three mixins)

Ars' Agronomic and Vitalic sourcelinks listen for `CropGrowEvent.Post` and `LivingDeathEvent`. Crops in
pots never grow in the world, and a simulated kill has no death, so those listeners never fire. Each
mixin reports its event through `SourcelinkEventQueue.addManaEvent`, the call Ars' own listeners make,
with the same amounts (crop 20, magic plant 45, sapling 50, magic sapling 100, death 200). That keeps the
15-block range, the "is it full" check and the particle as Ars' own. The queue gives each event to the
**first** sourcelink of that type in range, so a test with two sourcelinks near one source can look like
one of them gets nothing.

- **`BotanyPotsCropMixin`** (`botanyPotsSource`) hooks `BasicCrop#onHarvest`. That is the only `Crop`
  implementation in the pack (`BlockDerivedCrop` extends it without overriding), and every pot mod
  (Botany Pots, Tiers, Power Pots, Dimensional Pots, Botany Gardens) calls it, so one hook covers them
  all. `BotanyPotContext` has no position. Botany Pots' own `BlockEntityContext` gives the pot, and any
  other context (Botany Gardens' `CellContext`) is asked for its loot `ORIGIN`. Botany Gardens calls
  `onHarvest` once per loot roll, so its yield upgrades also raise the source.
- **`ApotSpawnerKillMixin`** (`apotspawnerSource`) hooks the `HEAD` of `SpawnerEventHandler#generateDeathRewards`
  (once per simulated kill). The last parameter is a private type, so the arguments are taken with
  MixinExtras `@Local(argsOnly = true)`. The caller catches `RuntimeException` and logs
  `Virtual kill failed for spawner at ...`, so a throw in our code shows up there.
- **HNN and its addon machines** all go through `ars/compat/HnnSimulations#finished(machine, modelStack)`.
  Every one of them updates the data model stack once per finished simulation, so each mixin grabs that
  stack and nothing else. The helper reads the mobs from it: a plain HNN model holds one, and ExtraHNN's
  merged model holds up to four in its `extrahnn:extra_data_model` component, read by registry id so
  ExtraHNN is not a compile dependency. Only `EntityDataModel` counts, since a block data model is not a
  kill, and each mob is still checked against Ars' vitalic death blacklist.
  - `SimChamberMixin` (`hostileNetworksSource`): `@ModifyArg` on `setIters` in HNN's
    `SimChamberTileEntity#serverTick`, which runs in both inference and training mode.
  - `ExtraHnnSimMixin` / `ExtraHnnModelingMixin` (`extraHnnSource`): the same, in ExtraHNN's
    `UltimateSimChamberTileEntity#setResult` and `SimulationModelingTileEntity#result`. The target is
    only the name `setIters`, so it matches both `DataModelItem`'s and `ExtraDataModelItem`'s. The
    Ultimate chamber's version multiplier (more drops per run) does not add deaths, but a 4-mob merged
    model counts 4, which matches the 4 prediction matrices it uses up.
  - `HniSimChamberMixin` (`hostileNeuralIndustrializationSource`): `@ModifyExpressionValue` on
    `getUpdatedModel` in `onCraft` of both Hostile Neural Industrialization machines, the electric one
    and the multiblock. `setIters` itself lives in HNI's interface default method, which a mixin cannot
    hook, and the return value is a plain `ItemStack`, so no Modern Industrialization type is needed.

Ars types appear only in `ArsSourcelinks`, and HNN types only in `HnnSimulations` and HNN-only mixins.
The mixins target by string and do nothing until `ArsSourcelinks.loaded()` is true. Compile-only:
`ars_nouveau_version`, `botanypots_version` (Modrinth version ids) and `hnn_version` (Shadows' maven).
A wrong target **method** name crashes the game at load even with `required: false`, because
`defaultRequire` is 1 (that happened with `SimulationModelingTileEntity`, whose method is `result`, not
`serverTick`). A missing target **class** only logs a warning.

**Verified on a headless dev server** (`runServer` with RCON, blocks set up by NBT): 5 wheat harvests in
a hopper pot gave 100 source, 2 in a garden cell gave 40, 5 HNN simulations gave 1000, 41 ApotSpawner
kills gave 8200, 5 ExtraHNN Ultimate runs of a 4-mob model gave 4000, 2 Simulation Modeling runs gave
400, and 4 HNI electric chamber recipes gave 800. The HNI multiblock was only checked for the mixin
being applied, not run. Tested against Ars 5.13.1, Botany Pots 21.1.44, HNN 6.5.1, ApotSpawner 1.2.0,
ExtraHNN 2.2.5 and HNI 1.0.16. Re-check the hooked member names when any of these update.

### ApotSpawner XP fluid (`mixin/ApotSpawnerXpFluidMixin`)

When Create Enchantment Industry is installed, ApotSpawner's `ExperienceFluidCompat#exportedFluid()` switches
the spawner's fluid output to CEI's `create_enchantment_industry:experience` (1 mB per XP) instead of its own
`apotspawner:liquid_experience` (20 mB per XP). CEI's fluid is not in `c:experience`, so Just Dire Things'
Experience Holder (and any other tank that checks `c:experience`) refuses it. Tagging it with KubeJS would not
fix that: the holder always counts 20 mB as 1 XP, so it would keep only 1/20 of the XP. The mixin makes
`exportedFluid()` return ApotSpawner's own fluid. `millibucketsPerXp()` derives the rate from the same method,
so it becomes 20 too. The spawner stores XP as points, not fluid, so switching loses nothing. The catch: CEI
machines can no longer take XP straight from a spawner. Toggle: `apotspawnerOwnXpFluid` (default on).
Verified on the dev server by draining the spawner's fluid capability straight into the holder's. With the
toggle on, 1000 mB of `apotspawner:liquid_experience` became 50 XP in the holder and 50 XP left the spawner.
With it off, CEI's fluid was offered and 0 was accepted. Against ApotSpawner 1.2.0, CEI 2.4.2 and Just Dire
Things 1.5.7.

### ApotSpawner missing items (`mixin/ApotSpawnerMissingItemsMixin`)

ApotSpawner keeps each spawner's stored loot (`NeoForgeData.apotspawner.items`) and drop statistics
(`...statistics.items`) as raw NBT, and `SpawnerStorage` re-parses every entry on each read through
`root()`. Its item handler reads constantly while a hopper or pipe is attached. An entry whose item came
from a removed mod never parses and is never dropped, so it logs `Tried to load invalid item` on every
read. On a live server that was ~1,300 lines a minute from 13 spawners. The mixin hooks `root()`'s
`RETURN` and, the first time each spawner is read this session (a weak set of block entities), removes
every entry that fails `ItemStack.parse`. `root()` returns the live tag, so the removal is in place and
`setChanged()` saves it. Toggle: `apotspawnerDropMissingItems` (default on).
Verified on the dev server with a spawner holding `pointblank:gunmetal_nugget` plus diamonds, a hopper
underneath. With the toggle on, each bad entry logged once and was gone, and the diamonds went on into the
chest. With it off, 167 errors in 10 s and the entry stayed. Against ApotSpawner 1.2.0.

### Data Workbench (`datawb/*`, `client/DataWorkbenchScreen`)

In-game fix for "this seed won't grow in a Botany Pot": inspect the item, edit its crop, save, and the server reloads
data like `/reload`. Everything crosses the network as JSON (`DataWorkbenchNetwork`: `Request(action, stack, json)`,
`Reply(json)`, registrar "1", `optional()`), so new sections need no protocol change. The client handler names the
screen class only inside the lambda, so a dedicated server never loads it.

- **Botany Pots crops are recipes, not tags** (type `botanypots:crop`). `datawb/compat/BotanyPotsWorkbench` and
  `datawb/compat/BotanyPotsMissing` are the only classes importing Botany Pots, reached behind `isLoaded("botanypots")`. A crop matches an item the way the pot's cache
  does (`CacheableRecipe#isCacheKey`, else `couldMatch(stack, null, level)`). The editor writes
  `botanypots:block_derived_crop` (block, soil tag, `grow_time` ticks, `light_level`, `yield`, optional
  `botanypots:items` drop list) on top of the item's current crop JSON (encoded with `Recipe.CODEC`), else Botany Pots'
  the suggestion, so keys it does not show survive. The suggestion is what Botany Pots' own crop generators write
  (`BotanyPotsMissing.generate`: plugins' generators, then its `MissingCropGenerator`), else our block guess. The server decodes the result with `Recipe.CODEC` and
  requires a `Crop` whose input accepts the item before anything is written.
- **Where files go** (`DataWorkbench.Target`, config `dataWorkbenchOutput`, default `auto` = first available of):
  KubeJS `kubejs/data/` (every world), Open Loader `config/openloader/packs/foxstweaks-workbench/`, Paxi
  `config/paxi/datapacks/foxstweaks-workbench/`, World `<world>/datapacks/foxstweaks-workbench/`. Non-KubeJS targets
  get a `pack.mcmeta` (format 48). A crop that already exists is overridden at its own recipe id (Delete file brings the
  mod's back); a new one goes to `foxstweaks:workbench/crop/<ns>/<path>`. Paths are normalised and must stay inside the
  target's data folder.
- **Reload** = `ReloadCommand`'s logic (`repo.reload()`, add available packs that are not disabled, `reloadResources`), so
  a new world datapack is enabled too. One reload at a time (`isReloading`); the reply re-inspects when it completes.
- **Permission**: `dataWorkbenchPermission` (default 2); everyone may inspect. `dataWorkbenchEnabled` turns it off.
  File errors are logged; the player only sees "File error (see server log)" (no absolute paths).
- **Screen**: tabs Inspect / Pot crop / Recipes / Missing, item id box + Inspect / Held. The crop form shows as many drop rows as fit
  (`shownDropRows`), hidden filled rows are kept and noted. Key works in the world (held item) and over container screens
  (hovered slot, then carried, then held). The command opens a tick later (the chat screen closes itself after it).
  An output picked by hand is kept in `pickedTarget`: every reply re-runs `loadEditor`, which otherwise resets to the
  default and made *Delete file* after a World save hit KubeJS. Botany Pots writes a one-entry `items` list as a bare
  object; `readDropRows` takes both shapes.
- **Recipes tab** (`datawb/RecipeWorkbench`, actions `RECIPE_LIST`..`UNDO_RECIPE` = 4..8, kinds `recipes`/`recipe`):
  - **Origin** compares the live `RecipeManager` with the files from `ResourceManager.listResources("recipe")`: no file =
    *added*, a file but no live recipe = *removed* (*disabled* when the file has `neoforge:conditions`), live recipe
    (`Recipe.CODEC` encoded) differing from the file decoded and re-encoded = *changed*, else *file*. Cached per
    `RecipeManager` instance. Comparing the raw file JSON instead would mark every recipe with defaults as changed.
  - **Script hits**: `kubejs/server_scripts/**/*.js` (not our own script) searched for the id in quotes, file:line, cached
    by mtime, 40 max plus a `{more:n}` entry.
  - **KubeJS output** is not a data file (a datapack cannot undo what a script did, since scripts run after data):
    `kubejs/config/foxstweaks-workbench-recipes.json` maps id -> `{recipe}` or `{remove:true}`, and
    `kubejs/server_scripts/foxstweaks_workbench.js` (`// priority: -1000`, so it runs after the pack's scripts) is
    regenerated from it: `event.remove({id})` then `event.custom(json).id(id)`. Empty store = script deleted. *Undo*
    drops the store entry (and any old data file at that id).
  - **Datapack outputs** write the JSON at the id; a removal is a file holding only a `neoforge:false` condition. A
    datapack edit of a recipe a script touches is saved but warned about (the script still wins).
  - Every save is decoded with `Recipe.CODEC` (conditions stripped) before anything is written. The client also
    refuses text that is not JSON.
  - Screen: modes Item / All / Changed / Added / Removed, search (8-tick debounce), rows F/C/A/R/D + `*` edited +
    `>` makes / `<` uses, right pane id + origin + scripts + Live / File (original) + `MultiLineEditBox` + output,
    Undo, Remove, Save, and *+ New* (shaped template for the item, id `kubejs:workbench/<path>`).
- **Missing tab** (`BotanyPotsMissing`, actions `MISSING_LIST` = 9, `FIX_MISSING` = 10, reply kind `missing`): every item
  a crop generator accepts that no crop or soil takes (same match as above, so uncached custom crops count, unlike
  Botany Pots' own `debug missing seeds`), leaves skipped, saplings flagged and hidden by default on the client. `PLUGINS`
  is a Bookshelf `CachedSupplier` (not on the compile classpath), read by reflection. Rows carry only ids (the server has
  no lang): `kind` seed/sapling/flower/plant, `block`, `soil`, `noDrops` (block-derived with no `drops` key and empty
  block loot). Scans are rate-limited to 1/s per player, 3000 rows max. Fix never trusts the client's JSON: it sends item
  ids (or `all:true` + `saplings` when the search is empty, which avoids the 32 KB packet cap), the server re-checks
  `stillMissing`, regenerates, validates, writes each at `newCropId`, reloads once and replies with a fresh list.
  `MAX_FIX` 2000. *Fix all* is two clicks (arm, confirm within 4 s). *Edit* opens the item on the Pot crop tab.
- Dev check `build.bat runDataWorkbenchCheck` (run on rig with `-Wait`; game dir `run-datawb/`, needs botanypots,
  bookshelf, prickle and, for the default KubeJS output, kubejs + rhino + architectury in `mods/`): cobweb crop added
  through the editor, file + server + client recipe manager, a real pot grows it to harvest, bad block refused, delete
  (pot loses it), World output (pack enabled), wheat override + restore, key over an inventory (survival: creative swaps
  the inventory screen), client command, then recipes: a fixture script (`kubejs/server_scripts/foxstweaks_check_fixture.js`,
  deleted after) changes torch, removes ladder and adds `kubejs:dirt_diamond`, and the check asserts the Changed / Added /
  Removed lists, torch's origin, original and script line, a new KubeJS recipe on server and client, override + Remove +
  Undo, World save / remove / undo, refused bad recipes, and the *+ New* template. The fixture also removes Botany Pots' poppy and dandelion crops: the
  Missing tab lists them (not wheat seeds, no saplings by default), Edit opens poppy with the generator's suggestion,
  row Fix writes poppy, search + two-click Fix all writes dandelion. Layout of all four tabs at GUI 2/3/4 on
  1920x1080. Report `run-datawb/foxstweaks-datawb-check.txt`.
- **Broken tab** (`datawb/BrokenRecipes`, actions `BROKEN_LIST` 11, `BROKEN_DETAIL` 12, `BROKEN_FIX` 13, reply kinds
  `broken`/`brokenDetail`): every `recipe/*.json` (paths with a `_` segment skipped) that has no live recipe and fails
  `Recipe.CONDITIONAL_CODEC` under our own `ConditionalOps` (condition context built from the live registries' tags: the
  reload's own context is gone by then). Files whose conditions are off are not faults, and neither are files with
  Bookshelf's `bookshelf:load_conditions` that fail (`LoadConditions.canLoad` by reflection; Botany Pots ships ~1000
  compat crops gated that way, which all looked broken before). Scan cached per `RecipeManager`, sorted by full id,
  list capped at 500 rows, so the search runs **on the server** too (same word match as the client, `query` in every
  list/fix body, 8-tick debounce) and *Fix all* sends `all:true` + query. Fixes, in order: `repair` (up to 6 rounds of:
  `No key id|count|amount in MapLike[...]` renames `item`/`fluid`/`FluidName`/`name` to `id` (or count/amount) in equal
  objects; `Unknown registry key ... ns:path` swaps for the same path in another namespace, else the closest id in the
  same namespace by optimal string alignment within min(3, len/4), at least 1; must decode afterwards), `mod`
  (`neoforge:mod_loaded` for unloaded namespaces from the error and the JSON, not `minecraft`/`c`/`neoforge`/`forge`/
  `common`), `disable` (`neoforge:false`, never the row's best). A fix is a data file at the same id in the chosen
  output, which overrides the broken file (the KubeJS output writes `kubejs/data`, not the recipe script: a script cannot
  add what failed to parse); an existing target file is copied once to `.json.bak`.
- **Reload reminder**: every write path ends in `DataWorkbenchNetwork.afterWrite`. Body `"reload": false` (client toggle
  *Auto: off*, static `autoReload`) skips the reload, remembers the `RecipeManager` it was written under (`pendingFor`)
  and sends a gold chat line with a clickable `/reload`; every reply carries `unreloaded` (pending manager is still the
  live one, so any `/reload` clears it) and the screen's *Reload* button turns into *Reload\** (action `RELOAD` 14,
  reply kind `reload`, which drops every cached list). After a fix the screen only marks the inspected item stale and
  re-inspects when an item tab opens: an immediate inspect could land in the server's 250 ms inspect gap, which drops
  the request without a reply and left the screen waiting.
- Dev check: three fixture files in `kubejs/data/foxstweaks_check/recipe/` (1.20 result, `nosuchmod:thing`,
  `minecraft:diamnod`) cover list, best fix, server search, detail, Apply repair + reload + `.bak`, row Fix with Auto off
  (status, `unreloaded`, *Reload\**, not live), Reload now (live, 3 flint), two-click *Fix all* (mod guard), and the tab
  at GUI 2/3/4.
- **Own GUI scale** (`client/DataWorkbenchPrefs`, key `guiScale` in `config/foxstweaks-datawb.properties`: -1 Auto, 0 Game,
  1-6 fixed): applied by `HologramEditorScale` (its `ownScale` covers the workbench; `isEditor` does not, since the studio
  camera reads it). Auto fits `WB_FIT_W` x `WB_FIT_H` (540x360) GUI px. UI: *Scale* button top right toggles the settings
  panel (static `settingsOpen`, kept across the resize a change causes, reset on open); its `AbstractSliderButton` is
  `addWidget`-only and drawn over the panel, and commits on release/arrow key (a resize mid-drag would rebuild it under
  the mouse). Esc closes the panel first; a click outside closes it and is swallowed. `devLayoutProblems` skips the
  slider for overlaps. Check steps at the end of `runDataWorkbenchCheck` (game at 4: slider to 2, Auto, Esc, close to
  world restores 4, reopen keeps 2); the check resets the pref to 0 at start and end.
- **Display text** (`client/DataWorkbenchNames`): every id, pack id and decode error is turned into words there (mod display
  name, item name, `recipeType`, `source`, `problem`, `fixName`); anything sent back to the server keeps the raw id. Lists
  are grouped (`Entry`/`Placed`, `group`/`place`/`scrollTo`, fold state in the static `folded`, keys `b:`/`r:` + group);
  tooltips are `Tip`s (title, `Label: value` fields, raw id last in grey) drawn by `drawTip`. Broken rows carry an `icon`
  (the result, else the first item id in the file). Dev hooks `devHover(x, y)` (forced mouse; a real cursor cannot move on
  an unfocused window), `devHoverBroken`, `devHoverRecipe`, `devHoverMissing`; the check saves `*-hover.png` screenshots.
- Not covered yet: recipe edits in a non-KubeJS pack checked against a real modded recipe type, a tag editor, a missing-soils list, and other Botany Pots crop types than
  block-derived (their files are only overridden, never built from scratch).

### Attribute Dial (`attribute/AttributeDial`, `attribute/AttributeDialNetwork`, `client/AttributeDialScreen`)

Lowers an attribute without touching gear. One `ADD_MULTIPLIED_TOTAL` modifier per attribute
(`foxstweaks:dial/<ns>/<path>`), which vanilla applies after every other modifier, so the result is `floor + (gear - floor) * ratio`.
Rules that are easy to break:

- **The ratio lives in a player attachment** (`AttributeDial.RATIOS`, `copyOnDeath`, serialised) and the modifier is
  **transient**, re-applied on login, respawn and every 10 ticks. Nothing is left in the save if the mod is removed.
- **The floor is the vanilla default, not 0.** `floor = min(sanitize(base), gear)`: reach 4.5 dials between 4.5 and gear, luck
  (base 0) between 0 and gear, so "Off" means "vanilla" and the UI labels it (first chip "Base" unless the floor is 0, slider
  left label, "Vanilla default" line). The ratio is a share of `gear - floor`, and `Entry.at(ratio)` is that maths.
- **The target is absolute, so it is re-fitted.** The attribute's min/max is applied after our multiply, so a raw total
  above the cap (200 reach on a 64 cap) would ignore the dial. `refresh` therefore sets
  `amount = target / raw - 1` (raw = unclamped total without our modifier) and re-fits it as gear changes (10-tick refresh;
  creative's +0.5 reach lands a tick after respawn, so a respawned player is briefly at the floor/old gear). `total()` re-implements vanilla's formula
  (add, multiply-base, multiply-total) minus our own modifier; keep it in step if vanilla changes it.
- **Lower only.** The server clamps `ratio >= 0` and treats `>= 0.9999` as "remove"; there is no raising.
- **Client never trusted for values.** It sends `(attribute id, ratio)`; the server answers with the whole table
  (`State`: base, floor, gear, ratio, current; registrar "2") for every attribute the player has. The screen applies its own last change
  locally (`pendingId`) until that answer arrives so the slider never snaps back.
- **No Apothic dependency.** The screen is our own; it lists the player's attribute registry itself, so Apothic's
  panel is not patched. Attribute ids in 1.21.1 are `minecraft:player.block_interaction_range`,
  `minecraft:generic.attack_damage` etc.: take them from `BuiltInRegistries.ATTRIBUTE`, never type them from memory.
- **Hover tooltip** on a list row (`tooltipFor`): current, base, min/max, every modifier of the client player's own
  `AttributeInstance` (ours excluded, id + signed amount, capped at 12) and our dial line. Apothic's panel does the same with
  item icons; modifiers here only carry an id, so no icon.
- **Search** is substring per word, else letters in order; **Hide unchanged** hides rows where `gear == base` and the
  dial is untouched (Apothic's own panel hides `base == value`).
- The inventory button only attaches to `InventoryScreen` (survival). Creative's inventory is a different screen and
  has no button; the key works there.
- Not covered: effects that are not attributes (many affix procs, enchantment/potion effects), per-source dials
  (the ratio applies to the total), raising above gear.

Dev check: `build.bat runAttributeDialCheck` (run on rig, game dir `run-attribute-dial/`, Placebo + ApothicAttributes in `mods/` for the survival inventory). Fake gear is
a transient +100 on block interaction range (raw 104.5, cap 64) and attack damage; the check opens the screen with the
real key, types into the search box, clicks rows, drags the slider, clicks presets, the filter and Reset, then proves
values on the **server** player (50% -> 34.25 = 4.5 + half of 59.5, Base chip -> 4.5, gear swapped while dialled, reset, respawn, inventory button).
Report + screenshots: `run-attribute-dial/foxstweaks-attributedial-check.txt`, `screenshots/`. 45 checks, all PASS (hover tooltip lines, chip label, respawn included).

### Client vs server

- The **auto-solve button** is client-only. It invents no packet: it calls
  `AbilityResearchScreen#addLink`/`removeLink`, which send Relics' own `PacketManageLink`. The server
  applies those without validating correctness, so the button works against any Relics server.
- **Solve-on-pickup requires the mod server-side.** `ResearchData.complete()` writes a
  server-authoritative data attachment and refuses anything that is not a `ServerPlayer`.
  Singleplayer runs an integrated server in-process, so a client-only install still works there.
- The mod adds **no blocks and no entities**. It does add two craftable items with recipes (the Mob & Chunk
  Loader dummy and the Hologram Wand) and ships some data: the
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
  reach - see [Recovering the hovered item on a broken screen](#recovering-the-hovered-item-on-a-broken-screen).

## Conventions

- Match the surrounding style: blank line after a guard clause, `var` where the type is obvious.
- Comments explain **why**, especially where the code looks odd — the re-entrancy flag, the
  `applyModifierTooltips` choice, the two AT lines. Those exist because of a specific trap; a future
  reader will otherwise "simplify" them back into a bug.
- The panel and the auto-solve button reuse Relics' and Apotheosis' own textures and helpers rather
  than reimplementing them. Prefer that over lookalike art or copied formatting.

### AE2 EMI quick fill (`mixin/Ae2EmiQuickFillMixin`, `mixin/EmiCraftablesScanMixin`, `client/compat/EmiCraftableScan`)

Replaces the "AE2: EMI Quick Fill" mod (`ae2_emi_quick_fill` 1.0.0), which froze the client whenever an
ME terminal was open. AE2's `AbstractRecipeHandler#canCraft` runs its own transfer check only for EMI's
`FILL_BUTTON` context; EMI's craft binds (shift-click etc.) use `CRAFTABLE`, which falls to EMI's plain
inventory check, so they can't fill a pattern encoder. That mod redirected `CRAFTABLE` → `FILL_BUTTON`
everywhere, including `EmiPlayerInventory#getCraftables` - which asks `canCraft` for every recipe that
takes any stack in the inventory (with AE2 exposing the network: most of the pack), and reruns on every
inventory change, i.e. every ME repo update, while the craftables sidebar is visible. Each call became a
full AE2 transfer. Here the swap is the same, but `EmiCraftablesScanMixin` (`@WrapMethod` on
`getCraftables`) flags the rebuild and the swap is skipped inside it. Craft binds still go through
`getPreferredRecipe`/`performFill`, which get AE2's check. Both target by string; EMI is `compileOnly`
only for the `EmiCraftContext.Type` enum. Against AE2 19.2.17 / EMI 1.1.24. Client. Toggle: `ae2EmiQuickFill`.

### Performance patches (`mixin/TransmogInventoryMixin`, `ArchitecturyEventInvokeMixin`, `CuriosCacheHandlerMixin`, `GpuShiftClassifierMixin`)

Four patches found by spark-profiling a large pack (TNP Limitless 8). Each targets its mod by string (or, for
Transmog, by MixinSquared `@TargetHandler` with `require = 0`), so a pack without that mod never applies it, and
each reads its toggle through `Config.enabled(...)`, which returns false (original path) while the COMMON config
is not loaded yet - Architectury events fire during mod construction, before it is.

- **Transmog** (`transmogInventoryFastPath`, client): Transmog's `getInventory` hook copies all 41 slots into a new
  `Inventory` per call while rendering; ~10% of frame time. Skipped when no stack has `transmog:appearance_item`,
  since the copy would then equal the original. Against Transmog 1.6.0.
- **Architectury** (`architecturyFastEvents`, both sides): `EventFactory.invokeMethod` unreflected and
  `invokeWithArguments`-ed per listener per fire. Replaced by `Method#invoke`, cause unwrapped from
  `InvocationTargetException` and sneaky-rethrown so callers see the same exception as before; an
  `IllegalAccessException` falls back to the original. Against Architectury 13.0.11.
- **Curios Performance Fix** (`curiosCacheHandlerFix`, client): `getFromHandler` rebuilds its snapshot whenever the
  handler instance differs, and Curios makes a new `CurioInventoryCapability` per lookup. The handler argument is
  swapped for one remembered per wearer for up to 1 s (the cache's own `SAFETY_REFRESH_NANOS`). Against CPF 1.0.4.
- **GPUShift** (`gpushiftClassifierCache`, client): `ParticleCategoryClassifier.classify` result cached per particle
  class in a `ClassValue`; calls with a null `ModPresence` are not cached. Against GPUShift 1.2.8-bugfix.2.

Considered and left out: skipping Iris' redundant `glBindFramebuffer` calls needs the current binding, and a
`glGet` for it stalls under NVIDIA threaded optimization; AsyncParticles' O(n) `anIterator.remove` under Smart
Particles' limit stops mattering once `particleLimit` is raised.

### Lootr vs Modern Chickens (`mixin/ChickensRadiationLootMixin`, `mixin/LootRollLoggerMixin`, `debug/LootRollLog`)

Structure chests were left as plain chests full of loot instead of becoming Lootr chests. Lootr converts only
while a container's loot table is still attached; vanilla rolls the table the first time anything calls
`getItem`. Modern Chickens' Mekanism radiation compat (`MekanismRadiationCompat.onLevelTick`, once a second, every
container in loaded chunks) read them through `RadioactiveContentHelper.hasRadioactiveItems` seconds after
generation. The patch answers false for a `RandomizableContainer` whose loot table is unrolled (it is empty, so
nothing radioactive). Verified on TNP Limitless 8: 3 fresh villages, 57 Lootr containers, 0 pre-rolled.
Toggle: `chickensRadiationKeepLoot`. Against Modern Chickens 2.7.8.

`debugLogLootRolls` (default 0) logs a stack trace for the first N loot rolls of any `RandomizableContainer`,
with the player (if any) and level type - the tool that found this. State lives in `LootRollLog` because an
interface mixin may not declare fields (Mixin rejects it with `InvalidInterfaceMixinException`).

### Taverns & Adventurers rumor locate (`mixin/AdventurersGuildRumorLocateMixin`)

`RumorService.locate(ServerLevel, List, BlockPos)` (every rumor, dungeon and map path ends there) calls
`ChunkGenerator#findNearestMapStructure` on the server thread; DrunkGamblers crashed three times on 2026-11-26 with the
watchdog parked in `StructureCheck.tryLoadFromStorage` / ReTerraForged `CellSampler`. The mixin `@WrapOperation`s that one
call: one daemon worker thread runs it, the tick waits up to `tavernsLocateWaitMs` (4000), a timeout returns null (the mod
then tries another rumor) and a search still running makes later ones return null at once. The mod is closed source:
decompiled with `javap -c` from 0.4.5. `require = 0`, so an update that moves the call just drops the fix.

**The tick must not just block on the worker.** The search loads chunks, and `ServerChunkCache#getChunk` called off-thread
queues the load onto the chunk cache's main-thread executor and joins it, so a blocked tick deadlocks it (proven: 60 s with a
plain `Future.get`). `managedBlock` alone is not enough either: the server polls the chunk cache's queue only while the tick
still has time (`haveTime`), so the wait loop also calls `level.getChunkSource().pollTask()`.

Dev check: `build.bat runRumorCheck` (headless, game dir `run-rumor/`, gitignored; put the Taverns jar in `run-rumor/mods` and
edit its `neoforge.mods.toml` range to `[21.1.200,)` because the dev NeoForge is older than the jar wants; `eula.txt`,
`max-tick-time=-1` in `server.properties`). `dev/RumorLocateCheck` calls `locate` by reflection: worker path finds a village
(~0.8 s vs 0.6 s direct), a 1 ms wait gives up in 2 ms, a follow-up is refused at once, searches work again once the stuck one
ends, wait 0 uses the original call. Report `run-rumor/foxstweaks-rumor-check.txt`, all PASS. Not verified: the real hang
(chunk IO that never finishes) - it could not be reproduced here, so whether 4 s is the right wait on the live pack is open.
