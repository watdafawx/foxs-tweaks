<p align="center">
  <img src="src/main/resources/foxstweaks.png" alt="Fox's Tweaks" width="180" />
</p>

# Fox's Tweaks

A NeoForge **1.21.1** quality-of-life, building, and performance mod built as **independent optional integrations** — install whichever parent mods you use and the rest stays dormant. Every parent mod is optional; nothing is required beyond NeoForge `21.1.248+`.

## Contents

- [Holograms](#holograms) (Blocks, Items, Mobs, Particles, Auras, Structures, Images/Videos, 3D Models, Text, Paths, Player Bone Attach, Create Contraptions & Trains, Audio-Reactive)
- [Biome Changer Wand & Terrain Flattener](#biome-changer-wand--terrain-flattener)
- [ME Variant Crafter (AE2)](#me-variant-crafter-ae2)
- [Attribute Dial](#attribute-dial)
- [Overworld Copy & Dyed Portals](#overworld-copy--dyed-portals)
- [Mob & Chunk Loader (Spawn Anchors)](#mob--chunk-loader-spawn-anchors)
- [Performance HUD & FPS Hotspot Tools](#performance-hud--fps-hotspot-tools)
- [Search Box Assist](#search-box-assist)
- [Relics](#relics)
- [Apotheosis & Add-ons](#apotheosis--add-ons)
- [Vic's Point Blank & TACZ](#vics-point-blank--tacz)
- [Other Mod Integrations & Fixes](#other-mod-integrations--fixes)
- [Settings Screen](#settings-screen)
- [Which Side Needs What](#which-side-needs-what)
- [Building](#building)

---

## Holograms

Craft the **Hologram Wand** (`foxstweaks:hologram_wand`) to project decorative, zero-collision, zero-tick holograms anywhere in the world — or attach them to players and moving Create contraptions.

- **Layer types:**
  - **Blocks & Block Entities** (full blockstate properties, chest/sign/AE2 drive data capture, optional **Immersive Furniture** custom models & display items, plus **Edges** stretch mode: `Stretch` / `Frame` 9-slice / `Tile`).
  - **Items** (`ItemDisplayContext.FIXED` item-frame style layers with full transforms & FX).
  - **Mobs & Entities** (editable mob states — baby, sitting, sheared, sheep colors/`jeb_`, creeper charge/swell, villager jobs, frog/axolotl/wolf/cat/fox/horse/parrot/panda variants — plus auto-discovered `AnimationState` & procedural clips).
  - **Particles, Magic Circles & PixelFX** (vanilla & parameterized modded particles via DFU codec synthesis, procedural rotating magic circles, maths particle FX, and baked PixelFX + Minecraft-style sprite effects).
  - **Status Effect Auras** (`MobEffect` overlays & standalone invisible-body auras).
  - **Multi-Block Structures** (compiled GPU VBO mesh cache for fast rendering).
  - **Images, GIFs, Videos & Streams** (drag-and-drop upload, online Wallhaven / Wikimedia / Openverse search, billboard facing, plus optional **WATERMeDIA** direct URL video & live stream playback).
  - **3D Models** (`.glb`, `.gltf` with external `.bin`/textures, `.obj`+`.mtl`, `.bbmodel`, optional Blender `.fbx`, and drop-a-`.zip` pack browser with folders, batch import, 3D thumbnails, and GPU VBO fast path).
- **Editor & Management:** unified in-game **Creator** (Simple & Advanced modes, Smooth font, parts list & groups, 3D Move/Rotate/Scale gizmos with live number readout, world click-to-select, per-part Lock, Align/Distribute, **Copy/Paste part state** with `Ctrl+Shift+C`/`V`, **Blueprints**, `?` shortcut sheet, resizable **Timeline** strip with diamond keys & **Curves** view, text styles/fonts, and picture/model library), **Content Picker** (Blocks, Items, Mobs, Particles, Effects tabs with `@mod`, `#tip`, `$tag`, `&id` search & 3D preview), **Off-grid / slab placement** (hold any block in offhand + RClick any surface with the Wand), and **Nearby Holograms** manager (right-click air with Wand or press the hotkey).
- **Text Holograms:** shop signs, café chalkboards, diner and cyberpunk neon (plus a scrolling neon ad board and a hacker terminal), billboards, news tickers, LED boards, marquees, wooden and hanging signs, from one `T` layer. Pick a **Look**, then tune font, colour, gradient/rainbow fill, outline, glow, **scrolling** (any direction, bounce, loop gap, faded edges), effects (blink, pulse, flicker, broken neon, typing), **backgrounds** (solid, gradient, wood, metal, grid, stripes, checker), frames (line, double, bevel, tube, marquee bulbs), a ticker badge, LED dots, mounts (post, posts, chains), slab and billboard facing. Stored as text plus settings, so it works on any server. `/foxstweaks hologram text <preset> [text...]`.

| Shop sign | Café chalkboard | Diner neon |
| --- | --- | --- |
| ![Shop sign](docs/text-holograms/sign.png) | ![Cafe](docs/text-holograms/cafe.png) | ![Diner](docs/text-holograms/diner.png) |

| Cyberpunk | Cyber ticker | Hacker terminal |
| --- | --- | --- |
| ![Cyberpunk](docs/text-holograms/cyberpunk.png) | ![Cyber ticker](docs/text-holograms/cyberticker.png) | ![Hacker](docs/text-holograms/hacker.png) |

| Neon | Billboard | News ticker |
| --- | --- | --- |
| ![Neon](docs/text-holograms/neon.png) | ![Billboard](docs/text-holograms/billboard.png) | ![Ticker](docs/text-holograms/ticker.png) |

| LED board | Marquee | Creator: text panel |
| --- | --- | --- |
| ![LED](docs/text-holograms/led.png) | ![Marquee](docs/text-holograms/marquee.png) | ![Creator text panel](docs/text-holograms/creator-top.png) |

Just the lettering, no board (`plain`, `neontext`, `cybertext`, `shoptext`; any look also goes bare with Background, Frame and Mount set to `none` and Slab off):

| Neon text | Cyberpunk text | Shop lettering |
| --- | --- | --- |
| ![Neon text](docs/text-holograms/neontext.png) | ![Cyberpunk text](docs/text-holograms/cybertext.png) | ![Shop lettering](docs/text-holograms/shoptext.png) |

Looks with built-in letter motion or a new board (`gold`, `frost`, `inferno`, `graffiti`, `bubble`, `horror`, `outrun`, `subtitle`, `glitch`):

| Gold | Frost | Inferno |
| --- | --- | --- |
| ![Gold](docs/text-holograms/gold.png) | ![Frost](docs/text-holograms/frost.png) | ![Inferno](docs/text-holograms/inferno.png) |
| **Graffiti** | **Bubble** | **Horror** |
| ![Graffiti](docs/text-holograms/graffiti.png) | ![Bubble](docs/text-holograms/bubble.png) | ![Horror](docs/text-holograms/horror.png) |
| **Outrun** | **Subtitle** | **Glitch** |
| ![Outrun](docs/text-holograms/outrun.png) | ![Subtitle](docs/text-holograms/subtitle.png) | ![Glitch](docs/text-holograms/glitch.png) |

**Per-letter styles and motion.** Tags in the text style single letters or words: `[c=FF0000]red[/c]`, `[e=000000]outline[/e]`, and motion `[wave]`, `[bounce]`, `[shake]`, `[rainbow]`, `[drop]`, `[pulse]` (letters swell in turn), `[type]` (typewriter, loops), `[glitch]` (bursts of jitter and cyan/magenta tint), `[flip]` (letters turn around), `[fire]` (flickering orange) and `[flicker]` (letters blink on their own) (close with `[/wave]` and so on; tags nest, an unclosed tag lasts to the end, anything unrecognised stays literal text). The Creator's *Letters* section has the same as buttons: select letters in the text box and click, or click with nothing selected to wrap everything. *All letters* applies one effect to the whole text, with speed and amount sliders. Letter motion needs a still text (no scrolling, LED dots, type or broken-tube effect).

| Wave (`[wave]WAVY TEXT[/wave]`) | Colours, outline, rainbow |
| --- | --- |
| ![Wave](docs/text-holograms/letters-wave.png) | ![Letter colours](docs/text-holograms/letters-colour.png) |

![More letter effects](docs/text-holograms/letters-more.png)

- **Motion, Paths & Audio:** multi-waypoint **Hologram Paths** (Loop / Ping-Pong, Catmull-Rom Smooth, Face movement, auto-walk on entities & 3D models, `K` to drop waypoints while flying), **Walk-in Reveal** animations, and **Music/Audio-Reactive** modulation (jukebox, game music, or opt-in system audio).
- **Player-Attached Holograms:** attach to `Position`, `Body`, `Head`, `R-Hand`, `L-Hand`, `R-Leg`, or `L-Leg` with live Emotecraft / `playerAnimator` / PAL bone tracking, Shrink/Pehkui `Scale with me`, 1st-person hide toggle, and 1-click presets (`Halo`, `Back`, `R-Hand`, `L-Hand`, `Pet`).
- **Create Contraptions & Trains (optional Create integration):** holograms inside, on top of, or floating beside a Create contraption **auto-capture on assemble** (floor-standing holograms next to a contraption are never stolen), move and rotate smoothly via Create's own `applyLocalTransforms` at zero per-tick server cost, and bake their rotated position and orientation back to world space on **disassemble**. Works on bearings, pistons, gantries, minecart contraptions, and trains (tracks `(trainId, carriageIndex)` across chunk reloads and portals).
  - Commands & UI: `/foxstweaks hologram attach <id> contraption`, `/foxstweaks hologram detach <id>`, and **Shift+Attach** / **Detach** in the Nearby Holograms screen.

| Content Picker (Blocks / Items / Mobs / Particles / Effects) | Content Picker: Items tab (item-frame layers) |
| --- | --- |
| ![Hologram Picker](docs/screenshots/hologram-picker.png) | ![Item Holograms](docs/screenshots/hologram-items.png) |

| Creator (3D Gizmos, Parts List) | Creator Timeline Strip (Curves) |
| --- | --- |
| ![Hologram Creator](docs/screenshots/hologram-creator.png) | ![Hologram Timeline Curves](docs/screenshots/hologram-timeline.png) |

| Create Contraption (Auto-Captured & Rotating) | Create Contraption (Baked on Disassemble) |
| --- | --- |
| ![Create Contraption Rotating](docs/screenshots/hologram-create-rotating.png) | ![Create Contraption Disassembled](docs/screenshots/hologram-create-disassembled.png) |

---

## Biome Changer Wand & Terrain Flattener

Two survival-craftable terraforming tools with live side-docked no-dim GUIs, `+28` block extended interaction reach, cached 3D perimeter previews, and **zero-RAM persistent GZIP Undo** (`<world>/data/foxstweaks_undo/`, survives server restarts).

- **Biome Changer Wand (`foxstweaks:biome_wand`):**
  - **Four selection modes:** `Box`, `Radius Brush`, `Flood-Fill Biome` (up to 512 radius), and **`Whole Biome`** (pure-math scan across unloaded chunks using saved Anvil NBT + `BiomeSource` noise, with lazy `ChunkEvent.Load` apply and huge-biome warnings).
  - **Exact 1×1×1 biome borders:** writes directly to vanilla 4×4×4 quart cells inside the region and stores compact per-block overrides only on partial border cells (`BiomeManagerMixin`) — no 4-block bleed.
  - **Surface (Keep Caves)** default mode (paints from 8 blocks below ground to world top while preserving cave biomes), `Full Y Column`, `Custom Y-Slice`, optional `Clear Snow & Ice`, and live polygon map overlays on **JourneyMap** and **FTB Chunks**.
- **Terrain Flattener (`foxstweaks:terrain_flattener`):**
  - **Live brush + Stamp:** hover to see the circle and target-Y ring, right-click to flatten where you aim; `Shift+Scroll` = radius, `Alt+Scroll` = Target Y, `Shift+Right-click` = menu. Presets: Build Pad, Gentle, Smooth, Crisp.
  - **Gradual flattening:** configurable `Flatness`, `Smoothness`, `Edge Feather`, and `Target Y` (`Clicked Y` / `Area Average` / `Custom Y`).
  - **Natural terrain preservation:** keeps surface/subsurface strata, handles trees (`Remove` / `Keep` / `Replant Saplings`) and water (`Fill/Drain` / `Keep Water` / `Smooth Pond`), and protects player builds & block entities (`Natural: ON`, `Protect BEs: ON`).

| Biome Changer GUI (Live Preview) | Biome Changer Applied (1×1 Exact Edges) |
| --- | --- |
| ![Biome Changer GUI](docs/screenshots/biome-wand-gui.png) | ![Biome Changer Applied](docs/screenshots/biome-wand-applied.png) |

| Terrain Flattener GUI | Live Brush Preview | Applied |
| --- | --- | --- |
| ![Terrain Flattener GUI](docs/screenshots/terrain-flattener-gui.png) | ![Terrain Flattener Preview](docs/screenshots/terrain-flattener-preview.png) | ![Terrain Flattener Applied](docs/screenshots/terrain-flattener-applied.png) |

---

## ME Variant Crafter (AE2)

A single AE2 machine (`foxstweaks:me_variant_crafter`, 1 channel) that exposes block-variant conversions directly to ME autocrafting with **zero pattern encoding** and **zero external pattern providers**.

- **Automatic mod discovery (no hard deps):** Chipped, Rechiseled (including Rechiseled:AE2 / Create / Chipped), Chisel Reborn, Factory Blocks, BetterBlockZ, optional vanilla Stonecutter, plus configurable `ae2VariantCustomTags`.
- **Mod slots:** Shift + right-click a filter slot to make it stand for every variant from that block's mod.
- **Three exposure modes:** **Family Filter** (default — 63-slot config grid), **In-Stock Only** (auto-exposes variants of base blocks currently in ME storage), and **All Variants**.
- **Native AE2 styling:** uses AE2's own `AEBaseScreen` textures & palette, automatically theming with AE2 Darkmode resource packs.

| ME Variant Crafter in World | ME Variant Crafter GUI (Family Filter) |
| --- | --- |
| ![ME Variant Crafter Block](docs/screenshots/me-variant-crafter-block.png) | ![ME Variant Crafter GUI](docs/screenshots/me-variant-crafter-gui.png) |

---

## Attribute Dial

Turn any of your own attributes **down** between its vanilla default and what your gear gives you (e.g., drop a 200-block reach or excessive movement speed without unequipping gear).

- Open from the **inventory button** (top-right) or the **Attribute Dial** hotkey.
- Searchable list, **Hide unchanged** toggle, slider + `Base`/`Off` / `25%` / `50%` / `75%` / `Full` presets, mouse-wheel fine steps, and **Reset all dials**.
- Hover tooltips show current/base/min/max and every modifier with **Apothic Attributes** source icons and formatted lines. Persists across death and relogs; never raises past gear values.

![Attribute Dial](docs/screenshots/attribute-dial.png)

---

## Overworld Copy & Dyed Portals

Adds an optional second overworld dimension (`foxstweaks:overworld_copy`, gated by `overworldCopy` in common config) accessed through vanilla `nether_portal` blocks built in a configurable frame block.

- Instant teleportation, optional flat arrival pad, and **dyeable portals** synced to all clients (`PortalColors`).
- Admin commands: `/foxstweaks portal frame [set|add|remove|reset]` and `/foxstweaks portal regenerate [cancel]` (schedules clean dimension wipe on next server start).

![Dyed Overworld Copy Portal](docs/screenshots/overworld-copy-portal.png)

---

## Mob & Chunk Loader (Spawn Anchors)

Craftable virtual **Spawn Anchor** dummy (plus `/foxstweaks anchor add|remove|list|tp`) that force-loads a configurable chunk square, runs random ticks (crops, Dreadful Dirt), activates spawners, and prevents mob despawning — and can carry its owner's **Apotheosis world tier** so off-site mob farms keep spawning tiered loot.

![Spawn Anchor GUI](docs/screenshots/spawn-anchor-gui.png)

---

## Performance HUD & FPS Hotspot Tools

- **Tab Performance Overlay & Mini-HUD:** live client FPS / frame-time / memory / entity & chunk telemetry in the Tab list or a compact draggable corner Mini-HUD.
- **FPS Hotspot Profiler:** client-side entity, block-entity, and GPU shift breakdown to pinpoint what's actually eating frames in heavy modpacks.

| Tab Performance Overlay | Compact Mini-HUD |
| --- | --- |
| ![Tab Performance Overlay](docs/screenshots/perf-tab-overlay.png) | ![Performance Mini-HUD](docs/screenshots/perf-minihud.png) |

---

## Search Box Assist

Every search box (EMI, JEI, AE2 terminals, creative tab search, and more) gets:

- **Typo fix (`searchAssistAutocorrect`):** `diamnod` still finds `diamond` while keeping what you typed.
- **Autocomplete:** grey inline completion for items, mobs, effects, and mod names (`Tab` accepts).
- **Did you mean:** gold suggestion line under the box (`Tab` accepts).
- **Prefix-aware:** `@mod`, `#tag`, `$tooltip` complete only their matching category. Master toggle: `searchAssist`.

| | Typed `diamnod` | Typed `iron ing` |
| --- | --- | --- |
| EMI | ![EMI](docs/search-assist/emi-1-misspelled.png) | ![EMI](docs/search-assist/emi-2-autocomplete.png) |
| JEI | ![JEI](docs/search-assist/jei-1-misspelled.png) | ![JEI](docs/search-assist/jei-2-autocomplete.png) |
| AE2 | ![AE2](docs/search-assist/ae2-1-misspelled.png) | ![AE2](docs/search-assist/ae2-2-autocomplete.png) |

---

## Relics

- **Auto-solve star puzzle:** solves relic research on pickup (`autoSolveOnPickup = true`), or adds a one-click purple-star **Auto-Solve** button below the hint button when turned off. Reads `IRelicItem`'s own `ResearchTemplate` so every addon relic works automatically.
- **Quick Open:** right-click / hotkey opens a relic's research screen directly.
- **Auto-Level & Rank-Up:** mark abilities on the relic ability screen (left-click star to toggle, right/Shift-click to switch **In Order** vs **Round Robin**) to automatically level, unlock, and rank up server-side while respecting a minimum XP reserve.

---

## Apotheosis & Add-ons

- **Second Affix & Socket Tooltip Panel:** hold **Left Ctrl** (rebindable) over any affixed/socketed item to show its affixes, attributes, and gem sockets in a side panel without touching the main tooltip.
- **Clickable Affix Toggles Overlay:** press the hotkey to open any item's tooltip as a clickable overlay and disable/re-enable individual affixes on any item (not just the subset Apotheosis normally allows).
- **Rarity Compatibility Patches (server-side):**
  - **Apothic Ascension (`ascensionCompat`):** extrapolates third-party affix packs (Apothic Compats, Iron's Apothic, Fallen Gems, Ragnarok, etc.) across Ascension's 13 rarities.
  - **Ancient Reforging (`ancientReforgingCompat` & `ragnarokAncientReforging`):** maps third-party & Ragnarok gun affixes to `ancientreforging:ancient`.
  - **Gun Damage Scaling (`gunDamageScaling`):** scales TACZ and Vic's Point Blank bullet hits for Ascension-rarity guns up to `gunDamageMaxMultiplier` (default `20×`).
- **Diagnostic command:** `/foxstweaks testhotbar [sockets]` fills your hotbar with top-rarity socketed relics and reports each item's `LootCategory`.

![Apotheosis Affix Toggle Overlay](docs/screenshots/apotheosis-affix-toggle.png)

---

## Vic's Point Blank & TACZ

- **Nearby Storage Crafting (Point Blank Printer & TACZ Gunsmith Tables):** pulls ingredients from nearby chests, barrels, and **AE2 ME Interfaces** (including ExtendedAE / Advanced AE) within range (default 6 blocks), syncing availability to the client Craft button and ingredient counts. Covers all TACZ gun-pack workbenches automatically.
- **TACZ Ammo Box Reset (`ammoBoxReset`):** sneak + right-click in air to clear a locked creative/normal ammo box's ammo type.
- **TACZ Fast Model Render (`taczFastModelRender`):** draws gun/attachment/ammo cubes from a flat pre-baked copy without zero-area quads or per-frame allocations (vertex-for-vertex identical).

---

## Other Mod Integrations & Fixes

- **EMI Slim (`emiShareTagLists`, `emiInternPatches`):** shares tag stack lists (copy-on-write) and interns identical item component patches — saved ~470 MB heap on TNP Limitless 8.
- **Sophisticated Backpacks in EMI:** makes EMI's `+` recipe fill work with Sophisticated Core's split crafting recipes.
- **EZActions Icon Picker Cache (`iconPickerCache`):** caches resolved item names per mod in `cache/foxstweaks_icon_names.json` so the icon picker opens instantly.
- **IPN Buttons in FTB Library Sidebar (`ipnSidebarButtons`) + owo-lib Fix:** moves Inventory Profiles Next's editor & settings buttons into FTB's sidebar (Shift/Ctrl/Alt+click toggles ignore / container ignore / player-only) and fixes FTB sidebar clicks & tooltip clipping on owo-lib screens (e.g. Accessories).
- **Iris Shader Settings Search:** adds a live search box inside Iris' shader pack settings screen.
- **Ars Nouveau Source from Simulations:** Botany Pots harvests feed Agronomic Sourcelinks; ApotSpawner kills and Hostile Neural Networks (plus ExtraHNN / HNI) simulations feed Vitalic Sourcelinks.
- **GAG Temporal Pouch Curio:** adds a Curios slot where Gadgets Against Grind's Temporal Pouch keeps charging, plus a hotkey to use it on the looked-at block.
- **Shrink Hotkey:** shrinks the looked-at mob/player or yourself using a Shrinking Device from anywhere in your inventory or Curios (Shift+key sets scale).
- **Emotecraft Move While Emoting (`allowEmoteWhileMoving`):** keeps emotes playing while walking, sprinting, or jumping.
- **Stability & Performance Fixes:**
  - **Stale Mixin Guard (bundled MixinSquared):** automatically disables broken third-party mixins targeting removed classes (e.g. ExtendedAE Plus vs JEI 19.64) so the target mod still loads.
  - **Bedrock Ores Thread Fix:** marshals Distant Horizons' off-thread bedrock ore cleanup onto the server thread to stop `pos is null` server crashes.
  - **Kaleidoscope Grilling Skewer Cache:** stops Grilling from rebuilding its skewer recipe list on every drawn item.
  - **Taverns & Adventurers Rumor Locate Timeout (`tavernsLocateWaitMs`):** moves structure lookups off the server thread with a bounded wait so rumor maps never trip the server watchdog.
  - **TrashSlot Slotless Menu Guard:** prevents GuiTween crashes on slotless container screens (e.g. Waystones settings).

---

## Settings Screen

Open from the **Mods → Fox's Tweaks → Config** button or via its configurable hotkey. Both common and server configs are grouped into clean sections (`relics`, `world`, `apotheosis`, `storage`, `performance`, `integrations`, `misc`, `holograms`, `portal`, `spawnAnchors`, `media`, `assets`).

![Settings Screen](docs/screenshots/config-screen.png)

---

## Which Side Needs What

| Feature | Optional Parent Mod(s) | Side |
| --- | --- | --- |
| Holograms (all layers, paths, player attach, audio) | None (WATERMeDIA optional for streams; Create optional for contraptions; Immersive Furniture optional for custom furniture) | Both |
| Biome Changer Wand & Terrain Flattener | None (JourneyMap / FTB Chunks optional for map overlays) | Both |
| ME Variant Crafter | AE2 (+ Chipped / Rechiseled / Chisel Reborn / Factory Blocks / BetterBlockZ) | Both |
| Attribute Dial | None (Apothic Attributes optional for icons/tooltips) | Both |
| Overworld Copy & Dyed Portals | None | Both |
| Mob & Chunk Loader (Spawn Anchors) | None (Apotheosis optional for world tier) | Both |
| Performance Overlay, Mini-HUD & FPS Profiler | None | Client |
| Search Box Assist | None (EMI, JEI, AE2, vanilla, etc.) | Client |
| Relics auto-solve / auto-level / quick open | Relics | Both (auto-solve button & quick open: Client; pickup solve & auto-level: Server) |
| Apotheosis affix tooltip / affix toggles / rarity patches / gun scaling | Apotheosis (+ Ascension / Ancient Reforging / Ragnarok / TACZ / Point Blank) | Tooltip: Client; Toggles: Both; Patches & Scaling: Server |
| Point Blank & TACZ nearby storage | Vic's Point Blank / TACZ (+ AE2 optional) | Both |
| TACZ ammo box reset / fast model render | TACZ | Reset: Server; Fast render: Client |
| EMI Slim & Sophisticated Backpacks EMI fill | EMI (+ Sophisticated Core) | Client |
| EZActions icon picker cache | EZActions | Client |
| IPN FTB sidebar & owo-lib sidebar fix | FTB Library (+ IPN / Accessories) | Client |
| Iris shader settings search | Iris | Client |
| Ars Nouveau simulation source | Ars Nouveau (+ Botany Pots / ApotSpawner / HNN) | Server |
| GAG Temporal Pouch Curio + hotkey | GAG + Curios | Both |
| Shrink hotkey | Shrink (+ Curios optional) | Both |
| Emotecraft move while emoting | Emotecraft | Client |
| Stale Mixin Guard / Bedrock Ores / Grilling / Taverns / TrashSlot fixes | Respective mods | Both / Server / Client |

---

## Building

```bat
build.bat build
```

All optional parent-mod dependencies resolve automatically via Maven (Shadows-of-Fire, Curios, Architectury, FTB, JourneyMap, MixinSquared, and Modrinth Maven) — no manual `libs/` folder is needed. `build.bat` picks up a portable JDK 21 in `toolchain/` if no system JDK 21 is on `PATH`; otherwise `./gradlew build` works directly.

Output jar: `build/libs/foxstweaks-<version>+neoforge-1.21.1.jar`.
