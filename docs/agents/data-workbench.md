# Data Workbench

Scope: datawb/*, client/DataWorkbench*. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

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
