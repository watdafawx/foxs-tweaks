# Nearby-storage crafting

Scope: storage/*, Point Blank printer, TACZ gunsmith table, AE2 reading. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Nearby-storage crafting (`storage/NearbyStorage`, `storage/compat/Ae2NearbyStorage`)

Shared by the Point Blank printer and TACZ's gunsmith table (below) - a scan-a-box-and-pull utility,
the same idea as Ars Nouveau's scribe's table: chests, barrels, any block with an item inventory, plus
AE2 through `Ae2NearbyStorage` (see the reusable AE2 section further down). It knows nothing about
either gun mod; each feature's own mixins own that dependency and only ever touch `NearbyStorage`'s
generic `Source`/`count`/`take`/`tally` API.

A scan is centred on whatever `begin(level, pos, range)` was last called with; callers bracket the
whole span of a craft with `begin`/`end`, `active()` tells other code a scan is in scope, and each
feature gates calling `begin` behind its own config toggle (`NearbyStorage` has no toggle of its own).
`count`/`take` read that bracketed state; `tally(level, pos, range, wanted)` takes its own explicit
`level`/`pos`/`range` instead, since it is also called with no bracket in scope (from
`PrinterNetwork#tick`, and from `NearbyBackedItemHandler#wrap` below).

Prefers ME storage over the item handler at the same block (no double count), and sums plain
inventories but takes only the *best* ME source, so it can under-count split stock across two
configured interfaces, never over-count.

### Point Blank printer storage (`mixin/PointBlankInventoryUtilsMixin`, `mixin/PrinterBlockEntityMixin`)

Point Blank (closed source, All Rights Reserved) crafts server-side in `PrinterBlockEntity#createCraftingItem`
when the print finishes: `PointBlankRecipe#canBeCrafted` -> `InventoryUtils#hasIngredient`, then
`removeIngredients` -> `InventoryUtils#removeItem`. Both helpers take only a `Player` and read
`getInventory().items`. `PrinterBlockEntityMixin` marks the span of `createCraftingItem`
(`NearbyStorage.begin` with the printer's position); `PointBlankInventoryUtilsMixin` then tops up
`hasIngredient` and drains the shortfall in `removeItem` from whatever `NearbyStorage` finds within
range. Outside that span the client is a separate case, below. Both mixins target by string; the
compile-only Point Blank dependency (`pointblank_version`, a Modrinth version id) is only for the
`PointBlankIngredient` type. Written against Point Blank 2.2.0 - re-check the method names on update.

**The Craft button is enabled client-side.** `CraftingScreen` sets `craftButton.active` from
`CraftingContainerMenu#updateIngredientSlots`, which calls `hasIngredient` with the *client* player - so
without more, the button stays disabled and a server-side pull is never reached. The client cannot see the
storage, so `PrinterBlockEntityMixin` hooks `serverTick()V` and `PrinterNetwork#tick` sends a
`NearbyItemsPayload` (item -> count, for every item any Point Blank recipe asks for) every 10 ticks to
players within 8 blocks whose `containerMenu` is Point Blank's `CraftingContainerMenu`. `NearbyCounts`
keeps it for 3 s, and the client branch of the `hasIngredient` mixin counts it. The payload is `optional()`
and only registered when `pointblank` is loaded; `sendToPlayer` is skipped for a client without the channel.

Oddity found, not ours and not touched: `PointBlankRecipe#canBeCrafted` is `anyMatch(hasIngredient)`,
which reads as "craftable if any one ingredient is present".

### TACZ gunsmith table storage (`mixin/GunSmithTable{BlockEntity,Menu,Screen}Mixin`, `tacz/*`)

Every gun pack's own workbench (Applied Armorer, Ars Armorer, ...) is the *same* TACZ block entity
(`GunSmithTableBlockEntity`, type `tacz:workbench_a/b/c`), told apart only by a data-driven `BlockId`
recipe filter - so one patch on TACZ's own classes covers every pack's workbench, with no per-pack code.

TACZ's crafting is architecturally different from Point Blank's, and both differences shaped the
approach:

- **No block position reaches the craft.** `GunSmithTableMenu#doCraft(ResourceLocation, Player)` gets
  only the player - unlike Point Blank's printer, which is itself a block entity. So
  `GunSmithTableBlockEntityMixin` records which table each player last opened
  (`GunSmithTableBlockEntity#createMenu`, the only place `this.getBlockPos()` and the opening `Player`
  are both in scope) in `tacz/WorkbenchOpenTracker`, a plain per-player `BlockPos` map with no explicit
  cleanup (chisel: a stale entry can only be read via a craft packet with no menu open, which TACZ's own
  container-id check already rejects). `GunSmithTableMenuMixin#doCraft`'s `@Inject(HEAD)` reads it back
  to call `NearbyStorage.begin`.
- **One capability call, not two split helpers.** `doCraft` fetches
  `player.getCapability(Capabilities.ItemHandler.ENTITY, null)` *once*, then hands that single
  `IItemHandler` into a lambda (`lambda$doCraft$3`) that does all of TACZ's own ingredient matching and
  extraction by walking its slots directly by index (into an `Int2IntArrayMap`, first read-only to
  check sufficiency, then a real `extractItem` pass) - no `hasIngredient`/`removeItem`-style pair to
  hook individually, the way Point Blank's `InventoryUtils` has. So instead of hooking consumption,
  `GunSmithTableMenuMixin` `@Redirect`s that one `getCapability` call to return
  `tacz/NearbyBackedItemHandler#wrap` - the real handler plus one extra read-only virtual slot per
  distinct item type nearby (`NearbyStorage#tally`). TACZ's own logic then walks those slots completely
  unmodified: real slots first, then the extras. This is why nothing in `NearbyBackedItemHandler` or
  `WorkbenchOpenTracker` imports a TACZ type at all - the mixins are the only place doing so, and only
  by string target, so a pack without TACZ never applies them.

`begin`/`end` still bracket the *whole* `doCraft` call (not just the redirect), because extraction
happens later, inside the lambda captured from whichever handler the redirect returned.

**No Craft-button payload needed, unlike Point Blank** - `GunSmithTableScreen#addCraftButton` never
disables the button on ingredient sufficiency; clicking it always sends the packet and the server alone
decides pass/fail. But `getPlayerIngredientCount` (client-side) drives the ingredient-count *text*
rendered in the UI, reading only the local player's own `Inventory#items`. Left alone, that text would
say "not enough" for something the craft above would actually accept - easy to miss, since a player has
no reason to click Craft on something the game is telling them they can't afford.

Fixed the same way as the server side: `GunSmithTableScreenMixin` (client) `@Redirect`s the single
`Inventory.items` field read inside `getPlayerIngredientCount` to a list with nearby stock appended
(`NearbyCounts#asStacks`, one `ItemStack` per item type) - so TACZ's own unmodified
`Ingredient#test`/`ItemStack#getCount` counting logic adds nearby storage in as if it were more
inventory. Zero TACZ types touched here either, same reasoning as the server-side redirect.
`updateIngredientCount()` only ever calls `getPlayerIngredientCount` internally, so this is the one
place that needs it.

`NearbyCounts`/`NearbyItemsPayload` are the same classes the printer already used for its Craft-button
problem, moved out of `pointblank/` into `storage/` since they were never Point-Blank-specific; the
network channel id changed from `printer_nearby_items` to the now-accurate `nearby_items`.
`tacz/WorkbenchNetwork` sends the report - TACZ's table has no block-entity tick to piggyback on the
way the printer did, so this rides a `PlayerTickEvent.Post` listener instead (`@EventBusSubscriber`,
safe unconditionally since it touches no TACZ type either), filtered to players looking at a
`GunSmithTableMenu`.

Toggle: `taczWorkbenchNearbyStorage` / `taczWorkbenchStorageRange`. Written against TACZ
1.1.8-hotfix-r6 (jar read directly, no compile dependency needed - no TACZ Java type is ever referenced
outside the three mixins' target strings) - re-check the method names and the redirected call/field
descriptors on update. **Untested in-game as of writing** - built from the jar via `javap`, not observed
working.

### Reading AE2 storage from a patch (AE2 interface capability) - reusable

Verified against AE2 19.2.17 by reading its jar (`appeng.init.InitCapabilityProviders`,
`appeng.helpers.InterfaceLogic`). Reused by both the Point Blank and TACZ storage patches above; reuse
it again for any future patch that wants "items from the player's network".

- **An ME Interface has two capability views, and they differ.**
  - `Capabilities.ItemHandler.BLOCK` is only the interface's **9 stock slots** (AE2's
    `registerGenericAdapters` wraps `AECapabilities.GENERIC_INTERNAL_INV` = `InterfaceLogic#getStorage`).
    Empty on an unconfigured interface. A generic "scan for item handlers" loop - which is all Ars
    Nouveau's scribe's table does; it has **no** AE2 code - therefore sees stock slots, never the network.
  - `AECapabilities.ME_STORAGE` is `InterfaceLogic#getInventory`: the **whole network** when the interface
    has no config set (`hasConfig` false), or its local stock when it has one. Read this one.
- **Query it like any block capability:** `level.getCapability(AECapabilities.ME_STORAGE, pos, null)`; a part
  on a cable bus only answers per side, so fall back to the six `Direction`s. It is marked proxyable.
- **Counting/taking:** `MEStorage#getAvailableStacks()` (a `KeyCounter`; keys are `AEKey`, items are
  `AEItemKey`, `toStack()` for matching), `MEStorage#extract(key, amount, Actionable.MODULATE,
  IActionSource.empty())`. `Actionable.SIMULATE` for a dry run.
- **Never sum ME sources.** Every unconfigured interface on one network shows the entire network, so adding
  them counts it N times. Take the best one, or dedupe by grid.
- **Never read a block as both** `ME_STORAGE` and `ItemHandler` - an interface's stock slots are part of its
  ME view, so both would double count.
- **Addons need nothing extra** if they build on AE2's `InterfaceLogic` (ExtendedAE, Advanced AE and the
  like expose the same capability); not verified per addon.
- **Optional dependency rules apply:** keep `appeng.*` imports in one class that is only reached behind
  `ModList.get().isLoaded("ae2")` (`Ae2NearbyStorage` is the model), and expose it through an AE2-free
  interface (`NearbyStorage.Source`). Compile-only via `ae2_version` (a Modrinth version id).
- **Verified in-game** for the Point Blank printer, against an ExtendedAE ME Extended Interface with
  nothing configured. The TACZ gunsmith table path reuses the same `NearbyStorage`/`Ae2NearbyStorage`
  code and is expected to behave the same, but has not itself been separately observed working.
