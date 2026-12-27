# Tick Monitor (formerly Entity Monitor)

Scope: `entitymon/*`, `mixin/ServerLevelEntityTimeMixin`, `mixin/LevelBlockEntityTimeMixin`, `client/EntityMonitor*`, `client/TickMonitorHighlight`, `client/dev/TickMonitorCheck`. Split out of [AGENTS.md](../../AGENTS.md).

Key `open_entity_monitor` (unbound; display name *Open Tick Monitor*) or client commands `/foxstweaks ticks` (plus `/foxstweaks entities`, and `/foxstweaks ticks clear` / `/foxstweaks entities clear` to dismiss active highlights). A screen laid out like the Data Workbench (dark list panel, foldable dimension headers, `Tip`-style tooltips, status line, and its own GUI scale pref via `HologramEditorScale.monitorBinding()`) for finding what slows down a server tick.

## Tabs & Views

- **Overview** (`TAB_OVERVIEW`): TPS, average and max MSPT, and a stacked tick-budget bar against the 50 ms budget covering **Entities**, **Block Entities**, **Random Ticks**, **Scheduled Ticks** (block + fluid), **Chunks & Spawning** (`chunkSource.tick` minus `tickChunk` to avoid double-counting), and **Other** (`max(0, totalTick - measured)`). Below the bar: a clickable 2x3 phase legend and a per-dimension breakdown (players, entity count/ms, block-entity count/ms; clicking a row jumps to that dimension). If a hook did not apply (`require = 0`), its legend shows `n/a` rather than guessing.
- **Entities** (`TAB_ENTITIES`): **Types** (per entity type per dimension, with live mob model / spawn egg icon) and **Places** (costliest chunks with coordinates and top 3 types). Per-row actions: **Find**, **Tp**, and **Kill**.
- **Block Entities** (`TAB_BE`): **Types** (per block-entity type per dimension, block item icon) and **Places** (costliest BE chunks). Per-row actions: **Find** and **Tp** (no Kill).
- **Chunks** (`TAB_CHUNKS`): combined costliest chunks across both entities and block entities (`E: X ms · BE: Y ms`). Per-row actions: **Find** and **Tp**.

## Measuring & Thread Safety (`entitymon/EntityMonitor`)

- **Zero-cost idle**: every timing mixin is gated on `EntityMonitor.active` (one volatile boolean read when no screen is open). A client request calls `touch(server)` and measuring turns itself off `IDLE_TICKS` (100 ticks) after the last request, and resets on `ServerStoppingEvent`.
- **Mixins** (all `require = 0`, all wrapped in `try / finally` so thrown exceptions from modded ticks propagate unchanged):
  - `mixin/ServerLevelEntityTimeMixin` on `ServerLevel`: `@WrapMethod` on `tickNonPassenger` (players skipped; passengers count under their vehicle) and `tickChunk` (random ticks); `@WrapOperation` in `tick` around `LevelTicks#tick` (scheduled block/fluid ticks) and `ServerChunkCache#tick` (chunk management & spawning).
  - `mixin/LevelBlockEntityTimeMixin` on `Level`: `@WrapOperation` in `tickBlockEntities` around `TickingBlockEntity#tick` (server levels only).
- **Thread-safe accumulation**: ticks accumulate into lock-free `ConcurrentHashMap` + `LongAdder` structures inside an atomically swapped `Bucket` (`AtomicReference<Bucket>`), so modded servers that tick entities/chunks off-thread never corrupt shared maps or race with snapshot publication.
- **Window**: 40 ticks (2 s). Each snapshot carries a monotonic `seq`, `mspt`, `msptMax`, `tps`, `phases`, and per-dimension `loaded`, `players`, `ticking`, `ms`, `beTicking`, `beMs`, `dimMs`, top 80 `types`/`beTypes`, and top 60 `chunks`/`beChunks`/`allChunks`. Block-entity chunk indices are cached from the last window for on-demand `Find`/`Tp` without an access transformer.

## Stable Rows, Kill UX, Dimension Tabs & Highlights

- **Stable rows (Freeze default ON)**: rows keep their exact order across scans while values update in place with EMA smoothing (`alpha = 0.35`). Rows that drop out of a scan remain in place greyed out with a `gone` pill; newly appearing rows append to the bottom of their dimension group with a `+new` pill. Pressing **Re-sort** drops stale rows, clears `+new`, and sorts descending by cost; toggling **Freeze / Live** switches live sorting on/off. Routine 1 Hz snapshots never call `rebuildWidgets()`, so scroll position, fold state (`tab:view:dim`), search focus, and hover stay steady. Rows never reorder while an inline or modal confirm is open.
- **Kill UX**:
  - Per-row **Kill** uses a fixed 46 px button width so switching `"Kill"` → `"Confirm?"` with its 4.5 s shrinking countdown bar never shifts any button or row. `Esc` or clicking anywhere else cancels.
  - Top-bar **Kill ~N** (red; N = the mobs shown without villagers, an estimate: it can still count named, tamed and leashed ones, which are spared) opens a centered confirm modal listing estimated entity count, dimension scope, `Keep named` status, and top affected entity types (`Cancel` / `Esc` / click outside vs `Confirm Kill`). Villagers are spared unless "Also kill N villagers" is ticked.
  - `keepNamed` (default on) spares custom-named entities, tamed pets (`OwnableEntity` with owner), and leashed mobs; players are never removed.
- **Dimension tabs**: custom-drawn colored chip strip (`All`, Overworld emerald, Nether crimson, End violet, deterministic hue for modded dims) showing live ms per dimension, with `<` / `>` scroll arrows on overflow so chips never clip or overlap at GUI scale 2, 3, or 4.
- **In-world highlight (`client/TickMonitorHighlight`)**:
  - **Find** sends one `LOCATE` packet (`tp: false`); **Tp** sends `TELEPORT` (`tp: true`), which teleports across dimensions first (using safe cavern Y in ceiling dimensions like the Nether) and attaches the same highlight.
  - Server resolves up to 64 entities (UUID + fallback position/dimensions) or 64 block entity `BlockPos`es plus chunk bounds; zero per-tick network traffic.
  - Client tracks live in-range entities each tick for smooth interpolated boxes and draws translucent boxes, glowing `DEBUG_LINES` outlines, a vertical beacon beam, and a `SEE_THROUGH` floating label (`name · ms · dist · countdown`) in `RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS`, guarded by `IrisShadowPass.active()` so Vanilla, Sodium, and Iris work cleanly. Zero cost when inactive.
  - Auto-clears after 15 s, on logout, via the top-bar **Clear (Ns)** pill, or via `/foxstweaks ticks clear`.

## Network (`EntityMonitorNetwork`, registrar `"2"`, `optional()`)

- Bumped from registrar `"1"` to `"2"` when block entities, tick phases, and Locate/Highlight replies were added; stays `optional()`.
- `Request(action, json)` / `Reply(json)`: actions `SNAPSHOT = 0`, `KILL = 1`, `TELEPORT = 2`, `LOCATE = 3`.
- All actions require `entityMonitorPermission` (default 2) and `entityMonitorEnabled` (default true).

## Row Icons, Own GUI Scale & Dev Check

- Entity row icons use a cached unspawned client-side `LivingEntity` drawn with `InventoryScreen.renderEntityInInventoryFollowsAngle` (fallback: spawn egg / item icon in `noModel`). Block-entity row icons use the first valid block's item from `BuiltInRegistries.BLOCK_ENTITY_TYPE`.
- Own GUI scale: `Scale` button + slider, saved in `EntityMonitorPrefs` (`config/foxstweaks-entitymon.properties`, `guiScale`: -1 Auto, 0 Game, 1–6 fixed).
- Dev check: `build.bat runTickMonitorCheck` on rig (game dir `run-tickmon/`, vanilla-only, writes `foxstweaks-tickmon-check.txt` + screenshots `tickmon-*.png`). Covers Overview phase sums, 50 active hoppers in Block Entities, Chunks tab, 3-scan frozen stability + new row at bottom + Re-sort, scroll & fold persistence, zero Y-shift on inline & popup confirms, Kill + `keepNamed`, GUI 2/3/4 layout, Find highlight pixel diff + Clear button + timeout auto-clear, cross-dimension Overworld→Nether `Tp + Find`, and auto-off after closing.
