# Spawn Ward

Scope: `spawnward/*`, `client/SpawnWard*`, `client/dev/SpawnWard*Check`, the ward half of `dev/FaunaTorchCheck`.
Split out of [AGENTS.md](../../AGENTS.md), which holds the rules every change follows. Related:
[fauna-spawns.md](fauna-spawns.md) (how Fauna Engine creatures reach a spawn blocker at all).

### What it is

One block (`foxstweaks:spawn_ward`) that works as TorchMaster's Mega Torch, its Dread Lamp or both, over a box the
player picks in the block's screen, instead of TorchMaster's fixed 64-block cube (`megaTorchRadius` /
`dreadLampRadius`, which are global and so affect every player). Registered only when TorchMaster is loaded
(`FoxsTweaks`, a plain `ModList` gate; nothing imports a TorchMaster class). Recipe is conditional on TorchMaster too:
Mega Torch + Dread Lamp + Nether Star + Eye of Ender + 5 Obsidian.

### How it blocks

- **No block entity.** `SpawnWardData` (`SavedData`, one per dimension, name `foxstweaks_spawn_wards`) holds a `Ward` per
  block position: owner, the two switches and an inclusive box (`minX..maxX`, `minY..maxY`, `minZ..maxZ`). Saved data, not a
  block entity, so a ward in an unloaded chunk still protects the loaded chunks its box reaches (the same reason
  TorchMaster keeps its lights in saved data). `onPlace` creates the default 64-block cube, `setPlacedBy` records the owner,
  `onRemove` deletes the entry, and `SpawnWardRules.stillThere` drops an entry whose block vanished without a callback
  (world edit) the next time its chunk is loaded and a spawn lands in its box.
- **`SpawnWardEvents`** (registered by hand from `SpawnWard.init`) answers `MobSpawnEvent.PositionCheck` at HIGH priority,
  `PlayerSpawnPhantomsEvent` (phantoms) and `VillageSiegeEvent` (only the Mega Torch half). It skips the same
  "intentional" spawn types as TorchMaster (egg, breeding, dispenser, command, event, ...) and leaves a `SUCCEED` another
  mod forced alone. Fauna Engine creatures arrive through the same position check because `FaunaSpawnCheck` posts it
  (`faunaSpawnChecks`), so the ward needed nothing Fauna-specific.
- **Species come from TorchMaster's own lists** (`Torchmaster.MegaTorchFilterRegistry` for the Mega Torch half,
  `DreadLampFilterRegistry` for the Dread Lamp half), read by reflection in `SpawnWardRules`: every `+`/`-` override in
  `torchmaster.toml` applies, and the Fauna species `TorchmasterFaunaListMixin` adds to the Mega Torch list are covered.
  If TorchMaster moves those fields the ward logs one warning and blocks nothing.

### Who may edit (access modes)

`SpawnWardAccess` on each ward: **PRIVATE** (placer + operators, the default), **TEAM** (the placer's FTB Teams team, via
`SpawnWardTeams`, the only class that imports FTB Teams; `compileOnly dev.ftb.mods:ftb-teams-neoforge`, reached only behind
`ModList.isLoaded("ftbteams")`; without FTB Teams the mode is not offered and a request for it is stored as PRIVATE) and
**PUBLIC** (anyone). Operators can always edit. A ward nobody placed is open to everyone. Only the placer or an operator can
change the access mode itself (`SpawnWardNetwork.canChangeAccess`), so a team member who may edit the box cannot lock the owner
out. Not exercised with a real party (the headless check only proves the FTB call answers and refuses a stranger).

### The area drawn in the world (`client/SpawnWardOutline`)

Client-only. The server only answers `RequestSpawnWardBoxesPayload` with `SpawnWardBoxesPayload` (the wards in the player's
dimension within `2 * spawnWardMaxRange + 64` blocks, nearest 64). The client asks every 3 s while it wants to draw anything, and
right after an Apply. The look is **TorchMaster's own volume overlay** (`VolumeRendererOverlay`): a tinted, scrolling
`textures/misc/forcefield.png` on the six faces (depth tested), a wireframe, and an additive glowing cube on the ward, in
colours by what the ward blocks (red hostile, blue friendly, green both, grey none). Added on top:

- **Through terrain and past the render distance**: the wireframe and a faint 8-block grid (within 32 blocks of a wall, floor
  or ceiling) are drawn a second time with the depth test off **and a deeper far plane** (the projection matrix's `m22`/`m32`
  recomputed for `far = farthest corner + 64`, up to 16384). These shaders (`position_color`, `position_tex`) apply no fog, so
  nothing else needs switching. Without that second pass an underground ward showed nothing, and an 800-block box vanished at
  the far plane. The depth-tested pass keeps the original projection because the depth buffer was written with it.
- **The ward marker grows with distance** (one block per 120 away) so a ward far off is a cube, not a dot.
- **HUD** (`RegisterGuiLayersEvent`, above the hotbar): inside a shown box, the distance to each wall (W/E/N/S/up/down);
  outside, how many blocks away the nearest point is and the compass direction.
- **Visibility** is client-side. Holding either item shows nearby areas by default. Explicit Off hides this block immediately,
  including the live draft, held-item overlay and HUD. On pins it. Closing the screen has no extra timer.
  The editor map always shows the selection. Pin and hide choices clear on disconnect or dimension change.

Dev check: `build.bat runSpawnWardOutlineCheck` (game dir `run-ward-outline/`, needs the TorchMaster jar): screenshots from
inside, outside, under the ground, 300 blocks from an 800-block box, and inside it. Nothing to assert beyond "the client has
the box"; look at the pictures.

### The screen and its network

`OpenSpawnWardPayload` (S2C, sent by the block's right-click when the client has the channel) and `UpdateSpawnWardPayload`
(C2S) (plus `RequestSpawnWardBoxesPayload` C2S and `SpawnWardBoxesPayload` S2C for the outline), registrar version "3",
`optional()`. Nothing is sent until **Save** or **Save & close**. The screen has the two switches (named by what they block, not after TorchMaster's blocks),
Corner A / Corner B (X and Z each, plus a "Pick" button, see below), a height range with a "Full"
button, a radius + "Centre on block" shortcut that fills the corners with a TorchMaster-style cube, a size line, and a
clickable map. Read-only viewers can still change their own visibility and display settings.

`SpawnWardNetwork.apply` trusts nothing: player within 12 blocks, the block really is a ward, `canEdit` (the placer or any
operator; a ward nobody placed is open to everyone), corners clamped to `spawnWardMaxRange` of the block (ServerConfig,
section `spawnWard`, default 512, 16-2048), Y clamped to the world, corners put in order. That function is also what the
dev check calls with a `FakePlayer`.

### Chunk areas

The mini map (`WardMapScreen.preview`) draws `Ground`, colours read from the loaded chunks and kept for 2 s, with FTB
Chunks tiles on top when that mod is there.

`client/WardMapScreen` opens from the mini map or Edit chunks. Wheel zooms at the pointer, right or middle drag pans.
Drag replaces, Shift adds, Ctrl removes, and double-click toggles one chunk. Undo/redo keep 64 area edits.
Select all and Expand include only whole chunks inside the horizontal block limit. Use area returns to the draft.
Cancel or Escape discards map edits. Save and Save & close save within 12 blocks of the ward. Over distance the draft stays open.
Changing X/Z, confirming a world pick, or using Centre on block switches back to an exact box. Height edits preserve holes.

`WardChunks` stores a 257-wide bit grid relative to the block's chunk, covering the maximum 2048-block reach.
Missing mask means the original inclusive box. The server derives X/Z bounds from the mask and rejects out-of-range cells.
Masks travel with editor, outline and weather payloads. Update both ends together. Chunk outlines skip shared walls.
`client/compat/FtbWardTerrain` reads the current dimension's existing FTB Chunks textures only when installed.
The fallback samples surface colours from already loaded client chunks. No claim operations or forced chunk loads.

Theme and look use Fox UI. The display cog sets theme and per-screen scale. See [gui-kit.md](gui-kit.md).

Picker: `client/SpawnWardPicker`. "Pick" closes the screen (typed values kept in the screen's `Draft`), raycasts up to 128
blocks, highlights the target, updates the live outline every tick, consumes the click (no block is placed or used) and
reopens the screen with the corner set. Esc reopens unchanged; death, disconnect, dimension change or another screen cancel it.
Shift-click on Pick uses the block you stand on.

### Not done

A ward's settings are not carried on the dropped item, so a picked-up ward comes back as the default cube (fine by the owner).

### Dev checks

- `build.bat runFaunaTorchCheck` (game dir `run-torch/`, rig, headless, see fauna-spawns.md) also runs `wardChecks`: both
  switches, the box (swapped corners, moved box, box below the spawn height), plain position checks for a creeper and a cow,
  the NBT round trip, the update path (clamping, not-the-owner, too far) and breaking the block - 22 lines, all PASS.
- `build.bat runSpawnWardCheck` (game dir `run-ward/`, rig; put the TorchMaster jar in `run-ward/mods`): opens the screen
  through the block's real right-click, clicks its widgets, asserts the server's ward changed, checks the read-only state, and
  screenshots to `run-ward/screenshots/`. Report: `run-ward/foxstweaks-spawnward-check.txt`.
