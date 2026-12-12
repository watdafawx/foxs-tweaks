# Data Workbench: Loot tab

Scope: `datawb/feature/Loot*`, `client/datawb/Loot*`, `client/LootNames`, `client/dev/LootCheck`. A plug-in tab of the
[Data Workbench](data-workbench.md) (feature id `loot`, body `op`: list / get / save / undo / preview).

- **The editor works on the winning file's JSON**, not the decoded table: unknown keys survive, and pools that
  `LootTableLoadEvent` adds are not written into the file (they would be added twice). Only a table with no file is
  encoded from memory. Our own file is preferred over the resource manager's, so a save with Auto off is not lost.
- **Ours = top-level `"foxstweaks_workbench": true`** (the codec ignores it). A file without it is replaced only after a
  second click and is kept as `<name>.json.bak`; Undo moves it back.
- **The form edits the JSON object in place.** It owns only rolls, bonus_rolls, entry name/weight/quality and one plain
  `set_count` (no conditions, not `add`, constant or uniform integers), inserted first so looting and limits act on the
  new size. Anything else is shown as a `+N` badge or a greyed box.
- **`LootTable.DIRECT_CODEC` is not enough on its own**: an unknown `type` is silently "generic" (refused here), and
  unknown nested tables or tags decode fine (reported as warnings).
- **Preview** rolls with `getRandomItemsRaw` (no global loot modifiers), an explicit random source (the table's saved
  sequence stays untouched) and the EMPTY param set, which requires nothing while NeoForge lets every parameter through.
  `exploration_map` is stripped first: each roll would search for a structure and save a new map. Typed JSON is rolled
  only for players who may save; pools over 1000 rolls are refused and a run stops after 1.5 s.
- **A reload can outrank the override**: it enables every pack not disabled, so in a world created with
  `WorldDataConfiguration.DEFAULT` (dev checks) vanilla's `trade_rebalance` wins over KubeJS for some chests. The save
  status says "another pack's file wins".
- "Drops it" walks every encoded table once per reload (entries by item, tag and nested table). Global loot modifiers
  and LootJS are invisible to it.
- Dev check `runLootCheck` (rig; `run-loot/mods`: kubejs, rhino, architectury), report
  `run-loot/foxstweaks-loot-check.txt`. Not covered: a non-op player, a dedicated server, non-KubeJS outputs, modded
  entry types, Auto off.
