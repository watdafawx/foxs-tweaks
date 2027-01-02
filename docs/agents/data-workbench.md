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
- **Screen**: sidebar pages, item id box + Inspect / Pick item / Held. Inspect, Pot crop, Recipes, Tags, Market and Broken are
  *simplified pages* (see Frame below); each keeps its rarer controls in a second view: Inspect *All details* (every tag, block
  tag and recipe id), Pot crop *Light & yield*, *Preview drops* and *Files & reset...* (`cropView`), Recipes *Code & files*
  (id, JSON, Live/File, output; `recipeCode`), Tags *Review & add...* (`tgSuggest`) and *Names & IDs* (`tgNaming`). Switching page
  closes them. The crop form has one drop row per filled drop plus *+ Add drop* (four at most); chance is typed in percent and
  kept as 0 to 1. Key works in the world (held item) and over container screens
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
    Undo, Remove, Save. *Visual*, *+ New* (any recipe type from a template) and *Rules* (removal rules) open the recipe
    studio: see [workbench-recipes.md](workbench-recipes.md).
- **Missing tab** (`BotanyPotsMissing`, actions `MISSING_LIST` = 9, `FIX_MISSING` = 10, reply kind `missing`): every item
  a crop generator accepts that no crop or soil takes (same match as above, so uncached custom crops count, unlike
  Botany Pots' own `debug missing seeds`), leaves skipped, saplings flagged and hidden by default on the client. `PLUGINS`
  is a Bookshelf `CachedSupplier` (not on the compile classpath), read by reflection. Rows carry only ids (the server has
  no lang): `kind` seed/sapling/flower/plant, `block`, `soil`, `noDrops` (block-derived with no `drops` key and empty
  block loot). Scans are rate-limited to 1/s per player, 3000 rows max. Fix never trusts the client's JSON: it sends item
  ids (or `all:true` + `saplings` when the search is empty, which avoids the 32 KB packet cap), the server re-checks
  `stillMissing`, regenerates, validates, writes each at `newCropId`, reloads once and replies with a fresh list.
  `MAX_FIX` 2000. *Fix all* is two clicks (arm, confirm within 4 s). *Edit* opens the item on the Pot crop tab.
  - **Marked rows** (`own: "data" | "hook"` on a row, tag *Own data* / *Own hook*): a crop entry keyed by the item id would be
    wrong, so the row stays listed but *Fix* is greyed (its tooltip and a click say why), *Fix all (N)* counts and sends only
    unmarked rows, and the server refuses them too (`fixMissing`: explicit ids are reported as skipped, `all:true` skips them
    silently), so a modified client cannot write a misleading file. *Edit* still works (hand-made crop). Only certain rules
    (`BotanyPotsMissing.ownReason`), unknown = unmarked:
    - `data`: a live `botanypots:crop` recipe, re-encoded with `Recipe.CODEC`, has an object with both `components` and `items`
      (a `neoforge:components` ingredient) naming the item. The item's default stack matches no crop, so it is listed, but
      the pack already handles it per stack. `componentCropItems` walks every crop once per list/fix.
    - `hook`: the item path is in `OWN_HOOK_PATHS` (any namespace; now `everything_crop`, Mystical Everything's crop item).
      Add a path there when another mod makes its crop itself.
    Not detected: seeds whose per-stack identity no crop mentions (creative-tab variants, NBT chosen at craft time): they
    are still listed as fixable. The client's Missing screenshot hook is `devMissingOwn`, `devHoverMissing(id)`.
- Dev check `build.bat runDataWorkbenchCheck` (run on rig with `-Wait`; game dir `run-datawb/`, needs botanypots,
  bookshelf, prickle and, for the default KubeJS output, kubejs + rhino + architectury in `mods/`): cobweb crop added
  through the editor, file + server + client recipe manager, a real pot grows it to harvest, bad block refused, delete
  (pot loses it), World output (pack enabled), wheat override + restore, key over an inventory (survival: creative swaps
  the inventory screen), client command, then recipes: a fixture script (`kubejs/server_scripts/foxstweaks_check_fixture.js`,
  deleted after) changes torch, removes ladder and adds `kubejs:dirt_diamond`, and the check asserts the Changed / Added /
  Removed lists, torch's origin, original and script line, a new KubeJS recipe on server and client, override + Remove +
  Undo, World save / remove / undo, refused bad recipes, and the *+ New* template. The fixture also removes Botany Pots' poppy and dandelion crops: the
  Missing tab lists them (not wheat seeds, no saplings by default), Edit opens poppy with the generator's suggestion,
  row Fix writes poppy, search + two-click Fix all writes dandelion. It also removes azure bluet and cornflower; a fixture
  crop (`foxstweaks_check:own_data`) takes cornflower only with a custom name, so cornflower is marked *Own data* (azure
  bluet is the unmarked control): Fix is refused in the UI, a forced Fix is refused by the server and writes no file, and
  *Fix all* counts only the unmarked rows. Screenshots `datawb-missing-own-hover` / `-own-fixhover`. Layout of all four tabs at GUI 2/3/4 on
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
- **Market tab** (`datawb/MarketWorkbench`, actions `MARKET_LIST` 15, `MARKET_ADD` 16, `MARKET_REMOVE` 17, reply kind `market`; screen tab
  6, shown only when `ModList.isLoaded("farmingforblockheads")` on the client, and the server answers with an error when it is
  missing there): puts items into Farming for Blockheads' Market. A market entry is a plain recipe of type
  `farmingforblockheads:market`, so **no FFB class is imported**: recipes are read through the `RecipeManager`, matched by their
  type id, encoded with `Recipe.CODEC` and written as JSON.
  - **Unsold list**: every input item of a `botanypots:crop` recipe (its `input` ingredient decoded with `Ingredient.CODEC`, only when
    Botany Pots is loaded) plus the tags `c:seeds`, `c:crops`, `minecraft:saplings`, `minecraft:flowers`, `c:mushrooms` (an empty or
    missing tag is skipped), minus every item a market recipe already has as its `result` and minus items written but not reloaded
    yet (`PENDING`, cleared when the recipe manager changes). Rows carry `item`, `category` (suggested: saplings, flowers, mushrooms ->
    other, else seeds) and `src` (crop / seed / crop item / sapling / flower / mushroom). **Sold list** (mode toggle): the live market
    recipes by result item with recipe id, category, price and `ours` (id under `foxstweaks:workbench/market/`), plus pending ones.
    The scan is cached per `RecipeManager`; list requests are limited to 1/s per player (a refused one is answered with
    `limited: true` and the screen asks again after 22 ticks), 3000 rows max, `query` word match on the server (id, path words, item
    name; a dedicated server has no mod lang, so mostly the id) and again on the client (id + display name).
  - **Add** (`items: [ids]`, or `all: true` + `query`; the screen sends ids up to 400 rows, else `all`): `category` ("auto" = each
    item's suggestion, or any `ns:path`), `payment` (item id, default emerald) and `count` (1-64). The server builds the recipe itself
    (`neoforge:item_exists` condition on the result, `type`, `category`, `preset`, `payment`, `result`, `sortIndex`), decodes it with
    `Recipe.CODEC` (`RecipeWorkbench.validate`), writes one file per item at `foxstweaks:workbench/market/<ns>/<path>` in the chosen
    output (`DataWorkbench.writeRecipe`, so pack.mcmeta and path safety are the same; KubeJS means `kubejs/data`, not the recipe script)
    and reloads once through `afterWrite`; `MAX_FIX` 2000. *Add all* is two clicks like Fix all.
  - **The preset trap**: FFB's recipe needs a `preset`, and a recipe whose preset is unknown **or has `"enabled": false`** is
    switched off (`MarketPresetRegistry.isRecipeEnabled`; its own `seed_crops`, `flowers`, `mushrooms`, `soil`, `crops` presets are disabled
    by default, only `seeds`, `saplings` and `bone_meal` are on). An entry that names one of those is written fine and never shows in the
    market. So every recipe we write names our own `foxstweaks:workbench` preset, a one-emerald preset file
    (`data/foxstweaks/market_presets/workbench.json`, written once per output); the price is always explicit in the recipe.
  - **Remove** (`ids: [recipe ids]`, max 200): a file of ours is deleted (in every available output); any other market recipe gets a
    recipe file at its own id holding only a `neoforge:false` condition (same as Recipes -> Remove; *Delete file* brings it back).
  - Screen: row 1 search / Unsold|Sold / output / Refresh, row 2 category cycle (Auto + the server's categories) / payment item box /
    price cycle (x1..x64) / *Add all (N)*. Rows: icon, name, mod + source (or price), category tag, *Add* / *Remove*. The category,
    payment and price are static, so they survive reopening, and the Inspect tab uses them: with FFB loaded it shows the item's market
    state and an *Add to market* button (status row, bottom right) when it is not sold.
  - **Any item scope** (`MarketWorkbench.AnyQuery`, `list(.., any)`, `unsoldAny`, `suggestFor`; body keys `scope: "any"`, `limit`, `first`,
    `extra`): the *Plants | Any item* button (static `marketScope`, default Plants, which is exactly the list above) searches the whole item
    registry instead, one row per item (blocks as their item). The server keeps one index per registry size (every non-air item sorted by
    id, with a lowercase `id + path words + name` text), so a request is a word match over it plus map lookups against the scan's sold
    map; rows are ranked path equals query, starts with, contains, other, then id order; `first` (the inspected or held item) goes to the
    top. Rows are capped at `limit` (page 100, grows by a page when the list is scrolled to its end, hard max 1000, then "refine your
    search"); the reply's `total` is the match count and `unsoldTotal` the unsold matches (what *Add all* counts). Modes there: *Unsold*,
    *All* (unsold first, then sold ones with a Remove button and a "Sold" mark in the sub line), *Sold*. A dedicated server has no mod lang,
    so the client sends `extra` (up to 200 ids whose display name has every word, built from a once-per-registry-size name table) and the
    server unions them. Auto category (`suggestFor`): plant candidates as before (saplings, flowers, mushrooms -> other, else seeds),
    everything else `farmingforblockheads:other`. The written recipe is the same one (own preset, `neoforge:item_exists`), so Add, Add all
    and Remove need no other path; *Add all* in Any sends ids only when the loaded rows are the whole match (<= 400), else `all` + query +
    `extra`. A reply whose query differs from the box is dropped and re-asked (a write's reply is kept). *Held* switches to Any, searches
    the held item's name, lists it first and flips Unsold to All so an already-sold item still shows; opening the tab (or switching to Any)
    with an empty search and an inspected item pre-fills its name and lists it first (Any only; Plants is untouched). Limits: a dedicated
    server finds a non-English name only through the client's `extra`; very broad searches show the first 1000 matches.
  - Dev check: with `farmingforblockheads` + `balm` in `run-datawb/mods`, `runDataWorkbenchCheck` also adds two unsold items (row Add,
    then search + two-click Add all), asserts the files, the preset, the live recipe type and the lists, removes both and checks the
    layout at GUI 2/3/4. Not covered: that the entry shows in FFB's own Market screen, the Inspect button, a non-KubeJS output, removing an
    entry that is not ours.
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
  1-6 fixed): applied through `HologramEditorScale.workbenchBinding()` and Fox UI's `KitScale` (`isEditor` does not cover the workbench, since the studio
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
- Not covered yet: recipe edits in a non-KubeJS pack checked against a real modded recipe type, a missing-soils list, and other Botany Pots crop types than
  block-derived (their files are only overridden, never built from scratch).

#### Tags tab (`datawb/TagWorkbench`, `DataWorkbenchScreen` tab 6, always shown after Market/Broken)

Item-tag editor that unifies items from different mods under one tag. Output is plain tag data
(`<ns>/tags/<registry>/<path>.json` in the selected output), never a script. Built on a `registry` string, `item` or `block`
(`TagWorkbench.reg` returns the registry as `Registry<Object>`, so list, members, suggestions, save and undo are one code path;
block files go to `tags/block/`). Item mode is the default.

- **Network** (`DataWorkbenchNetwork`): `TAG_LIST=18`, `TAG_ITEM=19`, `TAG_MEMBERS=20`, `TAG_SAVE=21`, `TAG_UNDO=22`, `TAG_REPLACE=23`; replies
  `tags`, `tagMembers`, `tagItem`. List requests are rate limited like Missing (`limited:true`, client retries after 22 ticks).
  Save body `{registry, tag, add[], remove[], replace}`, at most 200 ids per list; ids are validated against the live registry
  (unknown ones are skipped and reported). `remove` may also hold `#ns:tag` strings (tag references, see Files). One reload through `afterWrite`; the reply carries fresh data.
- **Files**: one per tag, with a `"foxstweaks_workbench": true` marker. Only marked files count as ours: Save refuses to merge
  into an unmarked file (tells you to edit it by hand), Undo deletes only marked files. Removing a member we did not add goes in
  the file's NeoForge `remove` array; removing one of ours just drops it from `values`; an emptied file is deleted (or
  turned into an empty marker, see Stale tags).
  **Compound entries**: entries of our `values` that are not plain id strings (`"#ns:tag"` references, `{id, required:false}`
  objects) are kept as they are on every save, in order after the plain ids. Tag references show in the member list as read-only
  `#ns:tag` rows ahead of the live members (flag `ref`, tag "Tag", counted in `membersTotal`) whose Remove button drops the entry
  (`TagWorkbench.save` `removeRefs`); removing an id that is an object entry drops that object. Foreign tag files are never read for this
  (their references are already flattened into the live members).
- **Suggestions** (top 30, `inTarget` flag, `reason` text): items sharing a small tag (skipped above 60 members, +3) or name
  words (plural-stemmed, generic words ignored, +2 each), +1 for another namespace. Suggested target names: existing tags holding
  the shared word, else `c:<category>/<word>`, else `c:<word>`.
- **Smart target** (`datawb/TagSmart`, called at the end of `TagWorkbench.fill`; by item and by tag, items and blocks). Requests
  (`TAG_ITEM`, `TAG_MEMBERS`) carry `checked[]` (the ticked ids, cap 40) so the answer follows the selection; the reply adds
  `candidates[]` (top 5: `tag`, `isNew`, `count`, `score`, `inGroup`, `of`, `reason`), `pick` (the top candidate when its score
  is at least 0.5, else `""`: "nothing" beats a wrong guess), `typed` (`tag`, `exists`, `members`, `selTotal`, `selIn`, `near`
  = an existing tag with the same words, plural or singular) and, on every suggestion row, `fit: "auto"|"no"` + `fitWhy`.
  Optional payload, JSON only: an old client ignores the new fields, an old server leaves them out and the screen shows nothing new.
  - *Candidates* come from: tags the group (the ticked items, else the item and its top suggestions) already shares, weighted
    by group share, `c:` over other namespaces, small tags over big ones, skipping tags over 300 members, the noisy generic ones
    (`TagSmart.noisy`: `c:foods`, `c:seeds`, `minecraft:doors` and the like) and tags all of the group is already in; existing tags
    named like the item (words folded: plural, `ies` to `y`; equal 0.5, subset 0.3); a new `c:<folder>/<name>` next to the item's own
    tags when the folder exists at run time with 3+ children (fruit/veg/berries/nuts/grains go to `c:crops/` when it exists, `c:seeds`
    to `c:seeds/`; no material list in code); and, while typing a tag that does not exist, existing tags containing what was typed.
    A new pattern is never offered when an existing tag in that folder already carries the name.
  - *Kind* (`kindOf`/`mismatch`): food (`DataComponents.FOOD`) vs a structural kind (door, planks, logs, slabs, ... by the id's last
    word). A suggestion of a different kind (an Olive Door next to the Olive food) gets `fit:"no"`, "Not checked: looks like a door,
    not food." and sorts last. Unknown kinds never mismatch.
  - *Auto-check* (`fit:"auto"`, "Checked for you: ..."): only a compatible, not-yet-in-the-tag row with real evidence
    (`strong`): shares a small non-generic tag with the item, already sits in a sibling tag of the typed target's folder, or has
    exactly the item's name and kind. More than 8 such rows = a generic group: none are auto-checked. Never more than 12.
  - *Client* (`DataWorkbenchScreen.tgApplySmart`): an empty box is filled once per item with `pick` (then re-requested), "Pick for me"
    (`tgPickBtn`) does it on demand and says which tag; chips under the box show `tag · count|new` with a hover tooltip (reason,
    members, group share) and a click fills the box; the live line says exists/new and how much of the selection is in it, with a
    clickable near-duplicate hint. Auto-checked rows are ticked, tagged "Auto" and listed in "Uncheck auto (N)" (one click undoes all;
    `tgUserOn`/`tgUserOff` remember hand choices so a refresh does not redo or undo them; each `registry|item|tag` is auto-checked once).
    Nothing is written until Add / All is clicked. Changing the ticked set re-asks the server (debounced).
    `tgAuto` (static, default true; `devTagAuto`) turns the whole thing off for the older Tags steps.
  - Limits: kind detection is word and component based (a "Door of Sorrow" food would pass as a door kind mismatch wrongly,
    modded food with no FOOD component is "unknown"); candidates depend on the tags the loaded pack really has, so a pack without
    `c:crops/` children gets no `c:crops/<name>` chip; vanilla-only pick results are logged by the check, not asserted.
- **Stale tags / Undo of a tag we created**: vanilla only rebinds tags found in data, so a tag whose last file was deleted keeps
  its old members in the registry until restart. So Undo (and a Save that removes the last member) goes through
  `TagWorkbench.retire`: after deleting our file, when no other pack defines the tag (`stale`, resource manager) **and** the tag
  is bound live, it writes our marker file with `"replace": true` and empty `values` instead, and the reload rebinds the tag
  empty. The marker stays ours: a later Save merges into it (replace stays on), the list shows the tag with an "Emptied" tag and
  count 0 (`emptied` flag), Undo is off on it (`undo` returns 0 when every file of ours is an empty marker). Undo of an edit to a
  tag another pack defines still just deletes the file; a tag that never reached the registry (Auto: off) too. The marker goes to
  the selected output (or the one that had our file). `TagWorkbench.stale` still hides members of a tag nobody defines.
- **Registry switch** (*Items* / *Blocks* button, left of By tag / By item): every request carries `registry`; the screen drops
  replies for the other one. In By item mode the inspected item maps to its block (`Block.byItem`; none = "That item places no
  block"), and `item` in replies is the block id. Suggestions use the same shared-small-tag and name-word scoring over the block
  registry. Rows show the block's item icon and name (barrier when it has no item).
- **Replace in recipes** (`datawb/TagReplace`, `TAG_REPLACE`, item tags only; button under the target row, enabled when the tag
  has members): body `{registry, tag, all|items[], preview, target}`. Items must be live members of the tag (so Add and reload
  first; more than 200 members is refused). The plan walks `RecipeManager.getRecipes()`: a recipe is a candidate when one of its
  `getIngredients()` lists a member; its result must not be a member (crates, "makes the item" recipes are skipped); the recipe is
  re-encoded with `Recipe.CODEC`, every `{"item": member}` object (and, inside an ingredient slot key, a bare id string) outside
  `result*`/`output*` keys becomes `{"tag": "<tag>"}`, and it only counts when `RecipeWorkbench.validate` decodes it again.
  First click sends `preview: true` and the reply carries `repPreview: N` ("N recipes will change ..."; the button turns into
  *Confirm (N recipes)* for 8 s), second click writes each as an override at the same id with `RecipeWorkbench.save` (so the
  Recipes tab shows them as Yours and Undo per recipe works), one `afterWrite` reload. Cap 300 per run (say so, run again for the
  rest). The client always sends `all`; `items[]` is supported by the server but has no UI. Flow: Unify (Add / All), then
  Replace in recipes. Not covered: recipes with no readable `getIngredients()`, custom ingredient types that name items inside
  their own fields, recipes defined only in a script the KubeJS output regenerates on the next reload.
- **Server-side name search** (Market list, on a dedicated server) only matches ids, not display names: the server has no mod lang.
  The screen filters by display name again on the client. Left as it is.
- **Client**: main view = tag list on the left (By item: the item's tags; By tag: search, counts, mark for tags we edited), on the
  right the picked tag's members with *Remove* (the inspected item first), the number of suggestions, *Review & add...*, *Pick
  items* (the item grid) and *Replace in recipes*. Review view = suggestions with checkboxes, *Add (n)*, *All (n)* (two clicks).
  Naming view = tag box, *Pick for me*, *Names* cycle. Output and *Undo* are on all three. The Inspect page's *Tags...* button jumps here. Dev hooks: `devTag*`, `devHoverTags`. Check steps (`tagSteps` plus the per-scale layout steps) unify three seeds under
  `foxstweaks_check:seeds_all`, assert file and live membership, remove a foreign member (`minecraft:cod` from `minecraft:fishes`)
  via `remove`, undo both (the created tag must stay bound empty: file is a `replace: true` marker, the live tag lost its members,
  the list says Emptied), a compound file (`#minecraft:fishes` + `{id, required:false}`: both survive a Save, the reference row
  is removable), a block tag (`oak_log` + `stripped_oak_log` under `foxstweaks_check:logs_all`, file in `tags/block`, live block
  tag, Undo marker, vanilla `minecraft:logs` by tag), Replace in recipes (three fixture recipes `foxstweaks_check:rep_a/b/self`: preview
  counts 2, confirm writes the store, the live recipes accept any member, the seed-making one is untouched, per-recipe undo), and
  layout at GUI 2/3/4. `smartSteps` runs with the smart flow on (`devTagAuto(true)`, off again at the end; the old steps run with it off):
  fixtures `foxstweaks_check:pack_a|pack_b|pack_c|mixed|crops/kelps` and `c:foxcheck` (+ `/a|b|c`) written by `writeFixture`, removed by `cleanFiles`;
  painting picks `pack_b` and fills the box, kelp offers the existing `crops/kelps` and typing `crops/kelp` shows the near-duplicate
  (clicking it uses the plural), apple marks `oak_door` "other kind" and auto-checks nothing unrelated, debug stick has no signal (box stays
  empty), spyglass typed as `c:foxcheck/spyglass` auto-checks clock/compass/shears, Uncheck auto drops them, a hand re-check survives a refresh,
  Pick for me and a chip click fill the box, nothing is written to disk, plus layout and screenshots at GUI 2/3/4 (`datawb-gui<N>-tags-smart`).
  Dev run needs `run-datawb/mods` in the worktree too (gitignored: copy it from the main checkout). With Actually Additions, Croptopia (+ EpheroLib) and Tropicraft in `run-datawb/mods` (copied from the TNP
  pack into `run-datawb/mods-pack`, gitignored, never committed; copy them into `mods` for that run and remove them after) the
  check runs in "pack mode" instead (only the pack steps, because Croptopia's seeds make `c:seeds` too big for the vanilla
  suggestion steps): it unifies the three mods' coffee beans under `c:crops/coffee` and, with Farming for
  Blockheads, adds and removes `actuallyadditions:coffee_beans` in the Market (server RecipeManager sees the market recipe; FFB's own
  Market screen is not driven). Bakeries is not among the pack's jars.

## Frame (sidebar, item grid, context column, looks)

- `DataWorkbenchScreen.layout()` sets `px`/`pw` to the open page's column. `simpleTab()` pages (all but Missing and the plug-in
  tabs) have no item column: `pageFrame()` puts them in one panel with a title and subtitle, and *Pick item* in the header shows
  the grid in place of the page. Missing and the plug-in tabs keep the grid beside them when there is room.
  The sidebar is a list of page names under group headings in every look (`initSidebar`, `WorkbenchNavButton`, headings
  drawn from `renderBackground`): one-colour 9x9 glyphs, not item pictures or button plates, which read as an inventory
  column. It is as wide as the longest name (82 at least from 700 GUI px); a screen too short for the headings leaves gaps.
- **Header** (`initHeader`, every page): picked item (its name only where the id box stays 90 wide), id box, *Inspect*, *Pick
  item*, *Held*, then *Auto*, *Reload* and *Options* (the Fox UI display menu: its cog is not added, it only anchors the menu).
- **A simplified page**, top to bottom: title (`pageHeading`, `pageSub`), tool row (`contentTop`; `placeTools`, `button`,
  `dropdown`, `outputDropdown`), body (to `contentBottom`; `WorkbenchLook.card` for boxed rows), bottom bar (`actionBarY`): status
  line, or the page's `footer()` while there is nothing to report, between what `bottomLeftW` and `bottomRightW` reserve. Under
  330 GUI px high (`compact`) the subtitle goes and rows are tighter. Pick a value from a list with `dropdown` (a Fox UI
  popover, a down chevron), not a cycling button.
  Plug-in tabs lay out through `PanelHost`: `bodyTop()`, `tools(...)`, `actionBarY()`, `reserveBottomRight(...)`; their
  `contentBottom()` is already the frames' end. Multi-line text boxes are `WorkbenchTextBox` (follows the theme, scroll bar `BAR`
  px outside its width). The smallest size that must work is 480x270 (1080p at the workbench's GUI scale 4);
  `devLayoutProblems` lists overlaps there, and the check's `tour` walks every view at GUI 2, 3 and 4.
- Looks (`client/WorkbenchLook`, pref `look`): Vanilla, Cartographer (`parchment`), Workbench, Bare; game textures only.
  `mixin/WorkbenchButtonSkinMixin` reskins buttons only while `WorkbenchLook.skinning(true)` wraps a workbench render.
  Draw sunken areas with `WorkbenchLook.inset`. Same four looks as effortless-building-multi's `HudLook`.
- Plug-in tabs: a `client/datawb/WorkbenchPanel` plus a `datawb/feature/WorkbenchFeature` of the same id, registered in
  `WorkbenchPanels` / `WorkbenchFeatures`. Sidebar labels must not repeat a tab button's label (the check presses by label).

**Colours:** draw text with `WorkbenchUi.text(g, ...)` and rows with `WorkbenchUi.fill(g, ...)`, not `g.drawString`/`g.fill`. The
literal colours are the dark theme's; on the light theme (`WorkbenchLook.light()`) those helpers darken text until it reads and turn
lightening rows into shading ones. Only popups that stay dark (tooltips, the loot hint list, the tooltip preview) use plain calls.
The status line's colour comes from `WorkbenchUi.statusColor` (amber for "Warning:" and "wins over it"). Light screenshots:
`datawb-light-<tab>` in `runDataWorkbenchCheck`.
