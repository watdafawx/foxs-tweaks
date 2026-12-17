# Spawn Ward

Scope: `spawnward/*`, `client/SpawnWardScreen`, `client/dev/SpawnWardCheck`, the ward half of `dev/FaunaTorchCheck`.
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

### The screen and its network

`OpenSpawnWardPayload` (S2C, sent by the block's right-click when the client has the channel) and `UpdateSpawnWardPayload`
(C2S), registrar version "1", `optional()`. Nothing is sent until **Apply** or **Done**. The screen has the two switches,
Corner A / Corner B (X and Z each, plus a "Here" button that takes the player's block), a height range with a "Full"
button, a radius + "Centre on block" shortcut that fills the corners with a TorchMaster-style cube, a size line, and a
top-down preview. A viewer who may not edit gets every control disabled except Done.

`SpawnWardNetwork.apply` trusts nothing: player within 12 blocks, the block really is a ward, `canEdit` (the placer or any
operator; a ward nobody placed is open to everyone), corners clamped to `spawnWardMaxRange` of the block (ServerConfig,
section `spawnWard`, default 512, 16-2048), Y clamped to the world, corners put in order. That function is also what the
dev check calls with a `FakePlayer`.

### Not done

No in-world outline of the box (the screen's top view is the only picture of it), and a ward's settings are not carried
on the dropped item, so a picked-up ward comes back as the default cube.

### Dev checks

- `build.bat runFaunaTorchCheck` (game dir `run-torch/`, rig, headless, see fauna-spawns.md) also runs `wardChecks`: both
  switches, the box (swapped corners, moved box, box below the spawn height), plain position checks for a creeper and a cow,
  the NBT round trip, the update path (clamping, not-the-owner, too far) and breaking the block - 22 lines, all PASS.
- `build.bat runSpawnWardCheck` (game dir `run-ward/`, rig; put the TorchMaster jar in `run-ward/mods`): opens the screen
  through the block's real right-click, clicks its widgets, asserts the server's ward changed, checks the read-only state, and
  screenshots to `run-ward/screenshots/`. Report: `run-ward/foxstweaks-spawnward-check.txt`.
