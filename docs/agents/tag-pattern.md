# Tag Pattern (`tagpattern/`, `client/tagpattern/`, `mixin/TagPatternProviderMixin`)

One encoded AE2 pattern that stands for every item of a tag. AE2 only.

- **What it is:** a normal encoded processing or crafting pattern with the `foxstweaks:tag_pattern` component
  (`TagPatternRule`: example ingredient, tag, output mode, unticked items). Removing the component gives the plain
  pattern back. Right-click the held pattern (not sneaking: that is AE2's clear) to open `TagPatternScreen`.
- **Editor defaults:** the ingredient and tag that give the most different outputs (in "cables + dye", the dye).
- **Editor UI:** Fox UI widgets, resizable (size in client config `tagPattern`), Create-style scroll tooltip as the tag
  picker. Tag counts and recipe lookups are cached: the screen runs on the render thread, so never search all recipes
  per tag or per ingredient (that hung large packs). Never call `getRecipeFor` per tag member either: the expander keeps
  its own item -> crafting recipe index, and the check times the editor behind 50,000 dummy recipes.
- **Terminal button (`TagPatternTerminal`):** "#" in crafting and processing mode of any `PatternEncodingTermScreen`. It
  calls `menu.encode()`, waits for the encoded slot, and pushes the editor as a GUI layer so the terminal stays open.
- **WCWT** (`wcwt` mod): its screen is not a `PatternEncodingTermScreen`; reached by reflection. Encodes with upload off,
  and the pattern may land in its pattern cache, so `Save` takes a menu slot index (any AE2 menu). Check needs its jar.
- **Expansion:** `TagPatternExpander` builds real AE2 patterns in memory, so the planner, CPUs and terminals are
  untouched. `TagPatternProviderMixin` wraps the `AppEngInternalInventory#iterator()` call in `updatePatterns` of
  AE2's `PatternProviderLogic`, AdvancedAE's `AdvPatternProviderLogic` and ExtendedAE's assembler matrix pattern core.
  Another provider with its own reader only gets the example; add it to that mixin's targets. Cached until tags or
  recipes reload. Cap: server config `tagPatternMaxRecipes`.
- **Outputs (`TagPatternOutputs`):** AUTO tries RECIPE (recipe types that make the example), AXE (stripping), NAME
  (shared id words are the material); a rule counts only if it reproduces the example. SAME is manual only. Crafting
  patterns always go by the game's crafting recipes. Items with no result are skipped. Mekanism-style recipes without
  `getIngredients` cannot be read by RECIPE.
- **Items without a match** (`Result.misses`) are listed after the entries, without a tick box; the count under the list jumps
  to them.
- **Limits:** one ingredient varies per pattern; stonecutting and smithing patterns are not covered.
- **Related mods:** `aeallpattern` publishes all recipes of a bound machine as virtual patterns, without tag picking.
- **Check:** `build.bat runTagPatternCheck` (game dir `run-tagpattern/`: AE2, GuideME, ExtendedAE, Glodium, AdvancedAE,
  ae2addonlib, geckolib, ae2wtlib, JEI, Iris + Sodium + shaders). Runs real crafts; `foxstweaks-tagpattern-check.txt`.
