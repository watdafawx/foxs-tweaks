# Data Workbench: recipe studio

Scope: `client/datawb/{RecipeStudioScreen,RecipeLayout,ItemPickerScreen,RecipeTemplateScreen,RemovalRulesScreen,StudioScreen,StudioJei,WorkbenchSubScreen}`,
`client/compat/RecipeStudioJei`, `datawb/{RecipeSlots,RecipeRules}`, `datawb/feature/RecipeStudioFeature`, `client/dev/RecipeStudioCheck`.
The Recipes tab itself is in [data-workbench.md](data-workbench.md); read that first.

- **Entry points** (Recipes tab): *Visual* (id row) opens the editor on the text box's recipe; *+ New* opens the type
  picker (the old shaped template is its *Blank shaped* button); *Rules* opens removal rules. The sub screens are plain
  `Screen`s implementing `WorkbenchSubScreen`: `DataWorkbenchScreen.receive` hands them replies while they are current,
  and `HologramEditorScale` gives them the workbench's own GUI scale (no jump when switching).
- **Saving goes through the Recipes tab.** The editor never writes: Save calls `DataWorkbenchScreen.studioApply(id, json,
  true)`, which fills the text box and presses the tab's Save (server `Recipe.CODEC` check, KubeJS store or datapack file,
  Undo as before). *Text* does the same without saving. Server ops of the studio are feature `recipestudio`
  (`types`, `template`, `rules`, `impact`, `addRule`, `deleteRule`; replies echo `op`). Only those replies go to a sub
  screen; every other reply (a batched reload, an inspect) still reaches the workbench underneath.
- **KubeJS Undo** drops the store entry; only when there was none does it delete `kubejs/data/<ns>/recipe/<id>.json`.
  Before, it deleted both, so undoing an edit of a recipe a pack ships in `kubejs/data` deleted the pack's file.
- **Unknown keys survive** because the editor edits the JSON in place (`RecipeSlots` only rewrites the keys a slot owns;
  stack `components` stay). The live JSON is codec-encoded and has already lost unknown keys, so *Visual* starts from the
  file when the text box still holds the untouched live recipe and the origin is `file` (live == file); otherwise from
  the text box.
- **Slots** (`RecipeSlots`, shared with the server): objects with `id` (stacks; `item` too in outputs), `item`/`tag`
  (ingredients), arrays of those (alternatives, unless under a plural key: then one slot per element), `{type, items|tag|
  children|...}` (custom, replaced whole), `{"item": <ingredient>, "count"}` (TaCZ materials), bare id strings under
  result/ingredient-like keys. Keys containing `result`/`output` are outputs. Fluids (`amount` without `count`, `fluid`)
  are skipped. A plural list gets a "+" cell that appends a copy of its last element (chance dropped).
- **Shaped grid** (`RecipeLayout.ShapedGrid`): pattern + key <-> 9 cells; writing trims to the bounding box, equal
  ingredients share a letter, old letters stay with their old ingredient. Patterns over 3x3 fall back to the row layout.
- **Removal rules** (`RecipeRules`): kinds `output`/`input` (item or `#tag`)/`type` (serializer id)/`mod` (id
  namespace)/`id`. The impact list is our own matcher over the live manager: result item, the codec-encoded JSON's slots,
  and `getIngredients()` (tag input = an ingredient accepting any tag member). KubeJS output: rules in
  `kubejs/config/foxstweaks-workbench-removals.json` (the per-id store file is unchanged), emitted as
  `event.remove({kind: value})` **before** the per-id entries, so a recipe saved by id survives a rule on its output.
  KubeJS decides the real removal there, so for modded types it may differ from the list. Datapack outputs: one
  `neoforge:false` file per hit, ids listed in `<pack>/foxstweaks-removal-rules.json` (outside `data/`); a hit with no
  pack file (script/code made) cannot be removed that way (`nofile`); an existing file is never overwritten (`taken`)
  unless another rule wrote it (`share`); delete removes only files no other rule lists and that are still the bare
  disabled file. 3000 files max per rule.
- **JEI** (`client/compat/RecipeStudioJei`, only class touching JEI; runtime from `TagBusJeiPlugin`): category by the
  recipe type id as JEI uid, else the category that lists a recipe of this id. The edited recipe is decoded on the client
  and drawn with `createRecipeLayoutDrawable`. A JEI slot maps to our cell by 3x3 position (nine input slots), else by
  shared items, else by order. Slots JEI shows that the JSON has no place for are refused with a message.
- **Dev check** `gradlew runRecipeStudioCheck` on rig (game dir `run-studio/`, mods: the `run-datawb` set, plus
  `create` and `jei` jars for those steps). Fixtures `kubejs/data/foxstweaks_check/recipe/studio_{shaped,smelt}.json`.
  Report `run-studio/foxstweaks-studio-check.txt`, screenshots `studio-*.png`.
- Not covered: TaCZ gun smith recipes in game (the slot finder handles their shape, not run), fluids, NBT-less custom
  ingredient editing beyond replacing, KubeJS removal for modded types without a KubeJS schema.
