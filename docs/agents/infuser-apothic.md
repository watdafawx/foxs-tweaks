# Enchanting Infuser x Apothic Enchanting, Mekanism tools

Optional integration between Fuzs' **Enchanting Infuser** (21.1.4) and **Apothic Enchanting** (1.6.4), plus the
Mekanism tool enchantability fix. Replaces two third-party jars (see [Jars this replaces](#jars-this-replaces)).
Background research: `docs/research/enchanting-infuser-apothic-compat.md` (option A). The `infuserapothcompat` mod
is under the DLB licence: this code is a clean-room rewrite from observed behaviour. Do not copy code from it.

## Paths

| What | Where |
|---|---|
| Stats record + codec, attachment type | `infuser/InfuserStats`, `infuser/InfuserApoth` (`foxstweaks:infuser_stats` on the Infuser block entity) |
| Network (Set, Infuse, Fill, Sync), optional registrar "1" | `infuser/InfuserApothNetwork` |
| Mixin glue without Apothic types | `infuser/InfuserHooks`, `infuser/InfuserMenuAccess`, `infuser/InfuserScreenAccess`, `infuser/InfuserSyncState` |
| Server logic (Apothic types) | `compat/InfuserApothServer` |
| Screen UI | `client/infuser/InfuserClient` (buttons, mode switch), `client/infuser/InfuserPanel` (sliders + preview), `client/infuser/InfuserFill` |
| Client recipe lookup | `client/compat/InfuserApothRecipes` |
| JEI | `client/compat/InfuserJeiPlugin` (`@JeiPlugin`), `client/compat/InfuserJeiApoth` |
| EMI | `client/compat/InfuserEmiPlugin` (`@EmiEntrypoint`), `client/compat/InfuserEmiApoth` |
| Mixins | `mixin/InfuserMenuMixin`, `mixin/InfuserEnchantmentListMixin`, `mixin/InfuserPowerFractionMixin`, `mixin/InfuserScreenMixin` (client), `mixin/MekanismEnchantableMixin` |
| Mekanism tags | `data/minecraft/tags/item/enchantable/{mining,mining_loot,weapon,vanishing}.json` (`required: false`) |
| Dev check | `client/dev/InfuserCheck` (+ `InfuserCheckApoth`, `InfuserCheckEmi`, `InfuserCheckJei`) |

## Design

- **Optional everything.** Every Infuser mixin uses string targets with `remap = false`. The mixin config is
  `required: false`, so without the Infuser or Mekanism the mixins are skipped. No eager class names an Apothic,
  Infuser, JEI or EMI type:
  - Apothic types live only in `compat/InfuserApothServer`, `client/compat/InfuserApothRecipes` and the viewer
    classes, all reached behind `ModList.isLoaded` checks.
  - `InfuserApothNetwork.active()` = Apothic loaded && server config loaded && `infuserApothic`.
  - The client part (`InfuserClient.init`) is registered from `FoxsTweaks` only when both mods are loaded.
- **Stats live on the block entity** as a NeoForge data attachment (`InfuserStats`: infusion flag + E/Q/A, -1 = follow
  the shelves). It is saved with the block entity, so it survives chunk unload and restart. The client never writes
  it. A `Set` payload asks, and the server clamps:
  - `SHELVES` cap = floor of the shelf stats.
  - `FREE` cap = E min(100, Max Eterna), Q 100, A 100.
  - A negative value means auto.
  The server then answers with a `Sync`.
- **Sync** is sent at HEAD of `InfuserMenu#slotsChanged` (server only), so it reaches the client before the Infuser's
  own `ClientboundInfuserEnchantmentsMessage`. The client list extension needs its flags (extras, treasure, curses)
  when it rebuilds. It carries:
  - the stored values
  - the shelf stats (Apothic's `EnchantmentTableStats.gatherStats`)
  - the caps
  - the lapis cost
  - the flags
  - a status key, set when the last action was refused
- **Infusion** (`InfuserApothServer.plan/infuse`) uses Apothic's own `InfusionRecipe.findMatch` on the effective stats.
  - Level = max(ceil(required Eterna), 3), like Apothic's table.
  - XP cost = `MiscUtil.getExpCostForSlot(level, 2)` charged through Placebo's `EnchantmentUtils.chargeExperience`, the
    same points the Apothic table takes for its third slot.
  - Lapis cost = `infuserLapisCost` (default 3), any `#c:enchanting_fuels` item from the player's main inventory (the
    Infuser has no lapis slot).
  - Creative skips both costs.
  - The `ENCHANTED` trigger and the enchant stat are awarded.
  - Refusals leave everything untouched and set a status key: noItem / noRecipe / outOfRange / needLevel / needLapis.
- **More enchantments** (`InfuserHooks.extend`, `infuserMoreEnchantments`): with Apothic, the Infuser's list also gets
  every registry enchantment the item can take, not only `#minecraft:in_enchanting_table`.
  - Treasure enchantments only when a shelf around the Infuser allows treasure.
  - Curses by `infuserCurses`.
  - Apothic's fake `apothic_enchanting:infusion` enchantment is skipped.
  - The static helper does not know its menu, so `InfuserMenuMixin` sets a ThreadLocal around
    `initializeEnchantmentMaps`.
- **Divide by zero:** `InfuserPowerFractionMixin` returns `Fraction.ZERO` for `Fraction.getFraction(x, 0)` in
  `EnchantmentPowerHelper`. Enchantments with a max cost of 0 (modded ones the extension adds) crashed it.
- **UI** (`InfuserClient`): nothing changes until a Sync arrives, so a server without Fox's Tweaks leaves the Infuser
  alone, apart from a list refresh on init. That refresh fixes the Infuser's empty list after returning from a recipe
  viewer. Then:
  - **Mode button** (enchanted book / amethyst shard) at panel +6,+72, in the left column under the Infuser's own
    button. It does not go on the right: the column there is the list's scroll bar, and the list widget spans it and
    takes the click first.
  - In infusion mode, `InfuserScreenMixin#hideEnchanting` hides the Infuser's list, search box and buttons.
    `InfuserPanel` (160x70 at +30,+18) draws instead:
    - three Raven sliders (Apothic's own sprites, lang keys and colours; 1 px = 1 point, dragged)
    - a coloured line under each bar showing the input recipe's range
    - a preview: the output plus "Level N, M lapis", or why it can't infuse
  - Next to it: an **Infuse** button (+148,+64) and an **Auto** button (bookshelf, +6,+14) that goes back to following
    the shelves.
  - The screen is re-inited (`resize`) whenever the synced mode differs from the one it was built for.
- **Recipe viewers.** In both, "+" calls `InfuserFill`, which sends `Fill(recipe id)`. The server then sets infusion
  mode, sets the sliders to the recipe minimums (clamped to the caps), moves one matching input from the inventory into
  the slot and returns the old item.
  - **JEI:** Apothic already registers its category (`apothic_enchanting:enchanting`). We add both infusers as
    catalysts and one transfer handler for `InfuserMenu`. Register exactly **one** handler: JEI keys handlers by
    (menu class, recipe type), so a second registration (e.g. one per menu type) silently replaces the first.
  - **EMI** (Apothic has no EMI plugin): our own category `foxstweaks:apothic_infusion`, drawn like Apothic's JEI
    category. Its workstations are the vanilla, Apothic and Raven tables and both infusers. It has a recipe handler per
    infuser menu type. It registers only when JEI is absent, because EMI would otherwise also show JEI's category.
- **Mekanism** (`mekanismToolsEnchantable`, COMMON, default on):
  - `MekanismEnchantableMixin` makes `isEnchantable` true for the Atomic Disassembler and the Meka-Tool.
  - The enchantable tags add them to `mining`, `mining_loot`, `weapon` and `vanishing`.
  - Config off = Mekanism's own behaviour again (the tags stay, but without `isEnchantable` tables and the Infuser
    refuse them).

## Config

Server (`infuser` section): `infuserApothic` (on), `infuserStatCap` (`FREE` | `SHELVES`, default `FREE`),
`infuserLapisCost` (3), `infuserMoreEnchantments` (on), `infuserCurses` (off). Common: `mekanismToolsEnchantable` (on).
All have `foxstweaks.configuration.*` labels.

## Jars this replaces

Remove both from a pack that has this version of Fox's Tweaks:

- `infuserapothcompat-1.3.6.jar` (Infuser Apoth Compat). With it still installed, both would extend the list.
  `InfuserApothServer.warnOldMod` logs a warning when it is loaded.
- `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` (Mekanism Enchanting Infuser Compat).

## Verifying

`build.bat runInfuserCheck` (EMI), `runInfuserJeiCheck` (JEI), `runInfuserBareCheck` (Infuser without Apothic),
`runInfuserNoEiCheck` (Apothic + Mekanism without the Infuser). Each has its own `run-infuser*/` game dir (gitignored).
The mods (copy from ATM10's `mods/`, EMI from TNP Limitless 8) are listed in the comment above the runs in
`build.gradle`. Run on rig:

```bat
pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project <repo> -Command "build.bat runInfuserCheck" -Wait
```

Report: `run-infuser*/foxstweaks-infuser-check.txt`, screenshots in `run-infuser*/screenshots/infuser-*.png`.

**What the checks cover:**
- The infuser on 15 bookshelves opened by a real right-click.
- Plain enchant flow (Efficiency on a pickaxe through `clickMenuButton`, levels charged).
- Shelf stats equal to Apothic's `gatherStats`, and the free caps.
- Treasure gating (Mending only with a treasure shelf, server and client).
- Mode switch through the button, sliders set by a real drag, server clamping (free and shelves).
- A real infusion: budding amethyst, 3 lapis, the exact XP points.
- Refusals: out of range, short level, no lapis, each with nothing charged.
- Attachment save/load.
- The viewer "+" fill: EMI through `EmiRecipeFiller.performFill`, JEI through the registered transfer handler.
- Mekanism on/off.

The check sets the slot on the server, so it calls `broadcastChanges()` before `slotsChanged`. Without that the
Infuser's list message reaches the client before the slot contents, and the client builds an empty list. That is a
test artifact; a real click has the item on the client already.

## Known limits

- No Jade/WTHIT line for the stored stats.
- The infusion result is put into the Infuser's slot (max stack 1). A recipe whose output count is above 1 would be
  capped to the slot.
- The EMI category shows the cost from the synced server config. It reads 3 lapis before the config arrives.
- Not exercised in a dedicated-server + separate-client setup (the checks use the integrated server). The payloads
  are the same ones, and everything is server-validated.
