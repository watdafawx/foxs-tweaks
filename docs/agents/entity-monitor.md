# Entity Monitor

Scope: `entitymon/*`, `mixin/ServerLevelEntityTimeMixin`, `client/EntityMonitor*`. Split out of [AGENTS.md](../../AGENTS.md).

Key `open_entity_monitor` (unbound) or client command `/foxstweaks entities`. A screen laid out like the Data Workbench (same
header rows, dark list panel, foldable dimension headers, row buttons, `Tip`-style tooltips, status line, and the Workbench's own
GUI scale pref via `HologramEditorScale.ownScale`), showing what entities cost per tick, where, with Kill and Tp.

- **Measuring** (`entitymon/EntityMonitor`): the mixin times `ServerLevel#tickNonPassenger` (passengers tick inside their
  vehicle's call, so their cost counts toward it; players are skipped). It only runs while `EntityMonitor.active`, which a
  request sets (`touch`) and which switches itself off 100 ticks after the last request, so a closed screen costs one volatile
  read per entity. Costs are summed over a 40-tick window and published as one JSON snapshot: per dimension `loaded`,
  `ticking`, `ms`, top 80 `types` and top 60 `chunks` (each with its top 3 types). The screen shows nothing for the first ~2 s.
- **Network** (`EntityMonitorNetwork`, registrar "1", `optional()`): `Request(action, json)`, `Reply(json)`; actions SNAPSHOT 0
  (the screen sends one a second), KILL 1, TELEPORT 2. Every reply carries `enabled`, `permitted`, `level` and the newest
  `snapshot`. Everything needs `entityMonitorPermission` (default 2), including viewing: it lists positions.
- **Kill** removes with `discard()` (no drops, no XP): targets are `{dim, type}` or `{dim, cx, cz}` (every entity in that chunk),
  re-resolved on the server, 400 targets max. Players are never removed. `keepNamed` (the *Keep named* toggle, default on)
  spares custom-named, tamed (`OwnableEntity` with an owner) and leashed mobs. Row Kill and *Kill all* are two clicks (arm, then
  confirm within 3-4 s). *Kill all* sends every row the list shows (dimension tab and search apply), including folded ones.
- **Tp** (Places view only) teleports to the middle of the chunk, in any dimension, at the heightmap.
- Dev only: a file `foxstweaks-open-entity-monitor` in the game dir opens the screen (`EntityMonitorKeyHandler`), for clients driven through mc-mcp. Verified on rig (runClientLite): Types and Places views, row Kill, Tp, mixin applied.
- Not covered yet: Nether/other-dimension rows (no entities ticked there in the test), a dev check (`run*Check`), per-entity (not per-type/chunk) rows, block entities.

## Row icons and own GUI scale

- Row icon = a cached client-side `LivingEntity` made with `type.create(level)` and drawn with `InventoryScreen.renderEntityInInventoryFollowsAngle`, scissored to 16x16. Types that cannot be created or are not `LivingEntity` (items, arrows, XP orbs) or that throw while rendering fall back to `iconFor()` (spawn egg, etc.) and are remembered in `noModel`.
- Own GUI scale: `Scale` button + slider (copied from the Data Workbench), pref in `EntityMonitorPrefs` (`config/foxstweaks-entitymon.properties`, key `guiScale`: -1 Auto, 0 Game, 1-6 fixed). Applied by `HologramEditorScale.ownScale` (fit size shared with the Workbench). The pref is read once per session (cached), so editing the file needs a restart. Not click-verified on rig (mc-mcp `click` did not reach the button); the Workbench's identical code is.
