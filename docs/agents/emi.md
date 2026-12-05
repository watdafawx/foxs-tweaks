# EMI patches

Scope: EMI Slim, Sophisticated recipes in EMI, AE2 EMI quick fill. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### EMI Slim (`emi/*`, `mixin/EmiSlim*Mixin`)

Merged in from the standalone EMI Slim mod (`watdafawx/emi-slim` 0.1.1, now retired). Against EMI 1.1.24.

- **Tag lists shared** (`emiShareTagLists`): `EmiTags#getValues` is wrapped so every `TagEmiIngredient` of a tag
  holds one `SharedTagList`. EMI and plugins mutate stacks they got from an ingredient (`setRemainder`,
  `setAmount`, `setChance`, `comparison`), so `EmiSlimStackMixin` calls `TagShare.beforeChange` first: the
  ingredient the stack was reached through (thread-local `LAST`, set in `getEmiStacks` of `TagEmiIngredient` and
  `ListEmiIngredient`) gets its own list still holding the stack, and the shared list gets an unchanged copy in
  that slot. `ListEmiIngredient`'s flat `fullList` is rebuilt when `TagShare.epoch` moved.
- **Component patches interned** (`emiInternPatches`): `ItemEmiStack`'s `componentChanges` goes through a weak
  Guava interner. Stacks themselves are never shared.
- **Toggles are latched per EMI reload** (`EmiSlim.latch`, from `EmiStackList#clear` HEAD), not read live:
  switching sharing off mid-load would stop owner tracking while shared lists exist. Sharing also stays off if
  `EmiStack`, `TagEmiIngredient` or `ListEmiIngredient` don't implement our interfaces, i.e. their mixins didn't
  apply; sharing without owner tracking would leak one recipe's remainder into every recipe of that tag.
- The `emi/` classes import EMI types and are only reached from EMI mixins.

**Verify with `build.bat runEmiSlimCheck`** (game dir `run-emi/`, gitignored, EMI jar in `run-emi/mods`).
`client/dev/EmiSlimCheck` (dev only, property `foxstweaks.emiSlimCheck`) makes a flat world and checks sharing,
that a change through an owner reaches only that owner (direct, picked-out stack, via `ListEmiIngredient`), patch
interning, and that real recipe tag inputs mostly share. Report: `run-emi/foxstweaks-emislim-check.txt`. Proven
able to fail: both toggles off fails the 5 sharing/interning checks; disabling owner tracking fails the 3 owner
checks. Measured as the standalone mod on TNP Limitless 8 (live heap 60 s after "Reloaded EMI"): 14,209 → 13,739
MB, `ItemEmiStack` 12.49 M → 6.35 M, `DataComponentPatch` 2.59 M → 0.16 M. The log line `EMI Slim: tag lists
built ...` after each EMI bake shows it working in a pack.

### Sophisticated recipes in EMI (`client/compat/SbEmiFill`)

EMI's "+" (and its craft keybinds, both of which end in `EmiRecipeFiller`) refused Sophisticated
Backpacks' tier upgrades and dyeing with *"Current workstation does not support recipe"*:
Sophisticated Core shows those recipes **split**, one EMI recipe holding only the ingredients, another
only the results, so EMI's handler never sees a complete 3x3 craft.

`SbEmiFill.forFill` builds a plain `EmiCraftingRecipe` from the split halves and hands it to EMI
instead: `CraftingSpecEmiRecipe`'s `gridInputs` + `spec.getOutputStacks(variants)`, or
`GroupedCraftingEmiRecipe`'s `recipeHolder.value().getInputSlots()/getResultStacks()`. The replacement
is cached per EMI recipe (weak keys, so an EMI reload drops it).

- **Self-disabling:** only recipes from
  `net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.emi.` that still return
  `supportsRecipeTree() == false` are swapped. Once Sophisticated Core ships whole recipes nothing
  matches. Anything unexpected (renamed fields, a grid that isn't 9 slots, empty ingredients) leaves the
  recipe alone and warns once.
- The Sophisticated Core side is reached by reflection and by class-name prefix only; the EMI side is
  `compileOnly` (`emi_version`) and the two mixins (`SbEmiFillButtonMixin`, `SbEmiFillerMixin`) target
  `RecipeFillButtonWidget`/`EmiRecipeFiller` by string, `require = 0`. Toggle: `sbEmiFill`. Client.

### AE2 EMI quick fill (`mixin/Ae2EmiQuickFillMixin`, `mixin/EmiCraftablesScanMixin`, `client/compat/EmiCraftableScan`)

Replaces the "AE2: EMI Quick Fill" mod (`ae2_emi_quick_fill` 1.0.0), which froze the client whenever an
ME terminal was open. AE2's `AbstractRecipeHandler#canCraft` runs its own transfer check only for EMI's
`FILL_BUTTON` context; EMI's craft binds (shift-click etc.) use `CRAFTABLE`, which falls to EMI's plain
inventory check, so they can't fill a pattern encoder. That mod redirected `CRAFTABLE` → `FILL_BUTTON`
everywhere, including `EmiPlayerInventory#getCraftables` - which asks `canCraft` for every recipe that
takes any stack in the inventory (with AE2 exposing the network: most of the pack), and reruns on every
inventory change, i.e. every ME repo update, while the craftables sidebar is visible. Each call became a
full AE2 transfer. Here the swap is the same, but `EmiCraftablesScanMixin` (`@WrapMethod` on
`getCraftables`) flags the rebuild and the swap is skipped inside it. Craft binds still go through
`getPreferredRecipe`/`performFill`, which get AE2's check. Both target by string; EMI is `compileOnly`
only for the `EmiCraftContext.Type` enum. Against AE2 19.2.17 / EMI 1.1.24. Client. Toggle: `ae2EmiQuickFill`.
