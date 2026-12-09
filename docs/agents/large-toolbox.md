# Large Toolbox

Scope: toolbox/*, client/toolbox/*, client/dev/LargeToolboxCheck. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Large Toolbox (`toolbox/`, `client/toolbox/`)

A separate block that copies Create's Toolbox and goes up from 8 compartments to **16** (`LargeToolboxInventory.COMPARTMENTS`).
It was built as its own block rather than a patch of Create's because Create's compartment count, packets and inventory
fields are hard-coded or package-private. Rules that are easy to break:

- **No Create class is imported, anywhere.** Create is reached by resource id only (model `create:block/toolbox/*`, texture
  `create:block/toolbox/black`, GUI textures `create:textures/gui/*`, tag `create:toolboxes`, ingredient
  `create:brass_ingot`). `FoxsTweaks` registers the whole feature (`LargeToolbox.init`) only when `ModList.isLoaded("create")`,
  and `LargeToolboxClient.init` is called from there, so with Create absent no toolbox class loads. Keep new classes out of
  `@EventBusSubscriber` for the same reason. The one exception is the dev check, which imports nothing from Create either
  but only installs when Create is loaded.
- **Compartment model is Create's:** compartment `c` is slots `c*4 .. c*4+3` of one flat `ItemStackHandler`; four stacks of one
  item type plus a filter; `settle()` packs them (full stacks first, at most one partial); only the first stack is a menu slot's
  worth of UI. An empty click clears the filter. `distributeToCompartment` refuses an empty-filter compartment (as Create does),
  so tests and callers fill through `insertItem`/`setStackInSlot`, which set the filter.
- **Two views, one menu.** The menu's compartment slots are never active (`isActive()=false`, parked at -10000) and the screen
  draws and hit-tests them itself, sending `slotClicked(slot, c*STACKS, button, PICKUP|QUICK_MOVE)`. Circle = Create's ring of
  8 per page, scroll or the arrows turn the page; rows = 2 x 8 at once. The toggle (bottom-left of the panel) is saved in the
  CLIENT config `toolbox.largeToolboxRows`.
- **Look and feel:** panel/button/slot art is drawn from Create's own textures (`ToolboxGui`), window geometry is Create's
  (30px left margin, shifted 11px left). The block body is `create:block/toolbox/block`; the lid and two drawers are standalone
  models (`foxstweaks:block/large_toolbox_<colour>_lid`/`_drawer`) drawn by `LargeToolboxRenderer`, registered through
  `ModelEvent.RegisterAdditional`, with Create's pivots (lid 135 degrees about (0,6/16,12/16), drawers out .175/.35). The item model is
  `create:block/toolbox/item`. `LargeToolboxScreen#renderToolbox` draws the same three models as the 3D preview beside the panel.
- **Open state:** the menu calls `box.openStart()` / `openStop()` on the **server** only; the count is sent as block event 1 and
  the client block entity animates (`clientTick`, lid linear 0.2/tick, drawers eased) and plays Create's sounds. A screen
  closed with `setScreen(null)` does not close the server menu; only `onClose()` (what Esc does) does.
- **Contents survive pickup:** data component `foxstweaks:toolbox_contents` (sparse `LargeToolboxContents`); the loot table copies
  it with `minecraft:copy_components`; punching the box picks it up like Create's. The whole inventory also rides the block
  entity update tag (throttled to every 4 ticks, `syncNow()` after a filter change) because the equip wheel and HUD need it
  outside the menu.
- **Hotbar equip** (Create's behaviour): `LargeToolboxLinks`, a synced `copyOnDeath` attachment (`LargeToolbox.LINKS`, `Link(hotbar,
  dimension, pos, compartment)`). `LargeToolboxHandler#onPlayerTick` keeps the linked slot at `(maxStack+1)/2` (tops up from or
  deposits into the compartment), only within `RANGE` (10 blocks), and drops the link when the box is gone, the compartment is
  empty or the slot holds something else. `equip` only records the link; the slot fills on the player's next tick. The menu
  being open on that box pauses the top-up. Equip, unequip and deposit-all travel as optional C2S payloads (`LargeToolboxNetwork`).
- **Equip wheel:** `LargeToolboxWheel`, opened by the hold key `key.foxstweaks.large_toolbox_wheel` (unbound by default) for the
  nearest box in range: 8 compartments per page, scroll turns the page, release/click picks, centre unlinks, number keys change
  the hotbar slot. The HUD (`LargeToolboxClient#renderMarkers`) outlines linked hotbar slots, grey when out of range.
- **Recipe:** shaped `BCB/CTC/BCB`, B = brass ingot, C = brass casing, T = any Create toolbox (`create:toolboxes`), behind a
  `mod_loaded create` condition. Its type is `foxstweaks:large_toolbox_upgrade` (`LargeToolboxUpgradeRecipe`, a `ShapedRecipe`
  subclass registered in `LargeToolbox.RECIPE_SERIALIZERS`), whose `assemble` copies the grid toolbox's contents and custom name
  into the result. It reads Create's `create:toolbox_inventory` component by registry id: the value is an `IItemHandler` (slots
  line up one to one with ours, compartment i to i, the other eight empty) and the filters of empty compartments come from the
  component's own codec (`filters` list). No Create import. Hotbar links are not carried. The result takes the old box's colour
  (item id `create:<colour>_toolbox`).
- **Colours:** all 16 dye colours, one block + item each (`LargeToolbox.block/item(DyeColor)`, `LargeToolboxBlock#color`, codec
  carries it). Black keeps the 1.114.0 id `large_toolbox`; the rest are `large_<colour>_toolbox`. One block entity type is valid for
  all; code needing "a box" must not assume `LargeToolbox.BLOCK` (that is only the black one). Per colour resources (blockstate,
  item model, `block/large_toolbox_<colour>[_lid|_drawer]`, loot table, axe tag, lang) were generated from a script; textures are
  Create's `create:block/toolbox/<colour>`. `foxstweaks:large_toolbox_dyeing` (`LargeToolboxDyeingRecipe`, a `CustomRecipe`): box +
  one dye of another colour = same box recoloured, components kept.

Dev check: `build.bat runLargeToolboxCheck` (game dir `run-create/`, needs the Create jar in `run-create/mods`; **run it on rig**)
fills a box, animates it open and shut, opens the real screen, scrolls the page, toggles to rows, clicks and shift-clicks,
round-trips the item to a placed copy, places all 16 colours and tests the dyeing recipe (`toolbox-8b-colours.png`), equips a hotbar slot and checks top-up, opens the wheel, unlinks. Writes
`run-create/foxstweaks-largetoolbox-check.txt` and `screenshots/toolbox-*.png`. Current state: all PASS. Not covered: the
dispose-all button, the equip payloads from a real wheel click, and a run without Create (`@EventBusSubscriber`-free by design but
not yet launched that way).
