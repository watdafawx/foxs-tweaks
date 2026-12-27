# Item Magnet

Scope: `magnet/*`, `client/Magnet{Client,Screen,Hud,HudScreen}`, `client/{MagnetarScreen,AreaEditor,Stepper,SidePopover,FilterPanel,ItemButton,ZoneAdjuster}`, `client/MagnetBlocker{Screen,Picker}`, `client/dev/MagnetCheck`. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows. Read that first.

- **Item** `foxstweaks:item_magnet`, Curios `charm` slot (`data/curios/tags/item/charm.json`,
  `data/foxstweaks/curios/entities/magnet.json`). Without Curios, or with `magnetWorksInInventory`, it works from the
  inventory. Curios types live only in `MagnetCurios`.
- **Settings** are the `foxstweaks:magnet` component (`MagnetSettings`). Flags are one int; `Flags.pack` order is the bit
  number the screen toggles, so only append. Filter entries are `mod:item`, `#tag`, `@modid`.
- **Two halves** (`MagnetHandler`): the player tick only *moves* items (and calls `playerTouch` for instant pickup); where a
  stack goes (void, ME, inventory) is decided on `ItemEntityPickupEvent.Pre`, so walked-over items follow the same rules.
  The stack must be shrunk **in place**: vanilla already holds that object, and `setItem` with a copy would duplicate.
- **Void** `keep` counts that item in the whole inventory. A rule'd item never goes to the network. "Keep named/enchanted"
  skips any stack with a component patch.
- **Pickup delay:** instant zeroes it on drops with no thrower; the `noDelay` flag (bit 10) zeroes it on anything
  wanted, throws included, with or without instant. Both are gated by `magnetAllowInstant`; 32767 is never touched.
- **Instant catches drops at spawn** (`MagnetHandler.onSpawn`, called from the Magnetar's `Drops.onJoin`, which goes first): a drop with
  the default delay of 10 and no thrower, or an orb, is cancelled out of `EntityJoinLevelEvent`, kept in `CAUGHT` and handed over at
  `ServerTickEvent.Post`; what is left over is added to the world then. **Never put it in the inventory inside the join event:** the
  spawner may be using up the item in the player's hand, the drop lands in that empty slot and the game writes over it. `INSTANT`
  holds the magnets that worked in their player's last tick, so a drop costs no Curios lookup. `current` does the same for the pickup
  event. `MagnetHandler.devCatch = false` gives the old way, for the timing in `MagnetCheck#instantSteps`.
- **Skipped items:** `PreventRemoteMovement` data, pickup delay 32767, another player's target, own throws (optional).
- **AE2** (`MagnetAe2`, only behind `isLoaded("ae2")`): the magnet registers with `GridLinkables` (links in a Wireless Access
  Point); unlinked, it uses a linked wireless terminal from the inventory or Curios (rescanned every 40 ticks). The resolved
  link is cached per player per tick. A carried terminal on that network is asked first (`getMenuHost().getLinkStatus()`), so its range add-ons count.
  Without one, `magnetAeNeedsRange` requires an active access point of that network in range, or one holding an AEInfinityBooster
  card (read by item id: that mod only patches the terminal signal, not `getRange()`).
  "Send to AE2" (`aeOn`) governs the list only; Overflow is independent of it.
- **Zones** (`MagnetZones`, SavedData on the overworld): a box per owner, optionally for everyone. A magnet does nothing when
  the player is inside, and ignores items inside.
- **Other mods' magnets** (`MagnetHold`): items and XP orbs inside an active blocker or an everyone-zone get
  `PreventRemoteMovement` + `AllowMachineRemoteMovement` (checked on join and every 5 ticks, taken off again only where
  our `FoxsMagnetHeld` mark is). Most magnets honour that tag. `mixin/OtherMagnetsMixin` also wraps their entity query:
  it returns no items while the query box's centre (the holder) is in a blocked area, and never a held one. Covered:
  Simple Magnets, Draconic, Sophisticated, Actually Additions, Reliquary, Silent Gear, PneumaticCraft, Mekanism,
  Ender IO, Artifacts, Angel Ring, Reliquified Artifacts. `require = 0`, so an update that renames a method fails
  silently: recheck with `javap`. "My own magnet works here" only covers our magnet: the tag cannot name an exception.
  Our magnet and collector treat only a tag without our mark as foreign (`MagnetHold.foreign`).
  Server config `magnetBlockerStopsOtherMods`.
- **Tooltips:** a button's explanation is its label's lang key plus `.tip` (`client/Tips`; the blocker screen's `text()`
  applies the collector's wording). `MagnetCheck` lists buttons without one in its report.
- **Magnet Blocker** (block `foxstweaks:magnet_blocker`): its settings are a `MagnetBlocker` record kept in
  `MagnetZones` keyed by position, not in a block entity, so it works with its chunk unloaded. The field is `size`
  (blocks per axis) moved by `offset`; `MagnetBlocker.low` says where it starts (an even size reaches one further up),
  and cylinder/sphere are the ellipses that fill that box. A save goes through `edited`, which clamps and keeps position
  and owner; only the owner or an op may save, from up to three times the maximum range away (corner marking).
  `lit` is "field active". Redstone is ignored/low/high, or pulse (a rising edge flips `enabled`, in `neighborChanged`).
  Icons are white 16x16 tinted like the button label (`art/magnet_blocker/mono_*`, not in git); text buttons show their middle 12x12. `MagnetBlockerScreen` has a simple and a "More options" layout (both draggable, `KitWindowDrag`); `MagnetBlockerPicker` turns
  two right-clicked corners into size and offset. The world drawing is in `MagnetClient` (`surface` faces, then `wire`
  edges). Textures, models and blockstate are written by `art/magnet_blocker/make.py` (not in git). The block model
  is only the base: the magnet on it is `block/magnet_blocker_head(_off)`, drawn by `MagnetHeadRenderer` and turned
  toward the nearest player by `MagnetHeadBlockEntity` (client only, holds still when not `lit`). The full model
  `block/magnet_blocker` is for the item.
- **Magnetar** = the Item Collector plus blocking (same ids and classes: `item_collector`, `ItemCollector*`). The area
  record's `magnets` / `collects` pick the modes. Blocking is an entry in `MagnetZones` that the block entity keeps in
  step (`zone()`); areas saved before the modes only collect. New ones do both. The `magnet_blocker` block still works
  but has no recipe (old one + hopper makes a Magnetar). `HintItem` tooltips name the old blocks for item search.
  A pulse collects once, or toggles `enabled` when not collecting.
- **Collecting** (`ItemCollectorBlock` + `ItemCollectorBlockEntity`): `facing`
  points at the inventory it is mounted on; drops go straight into that item handler, nothing is stored. Its area is a
  `MagnetBlocker` record kept in the block entity (same screen, picker and world drawing; wording overrides are
  `foxstweaks.item_collector.*`). At `EntityJoinLevelEvent` a block or mob drop (pickup delay 10, no thrower) is
  inserted right away and the join cancelled, so it never exists; anything else is queued for the next tick, because
  `/give`'s leftover is made fake only after joining and a container spill (delay 0) must not refill a breaking chest. a sweep every 8 ticks (20 when full) catches
  items that move in. Pickup delay is ignored except 32767 and `PreventRemoteMovement`. `MagnetarScreen` edits
  the filter, destroy list and keep named/enchanted switch (`CollectorFilters` payload). The magnet on top looks at what it last took (block event).
- **Filters** (`Rule`, shared by the magnet and collector; `client/FilterPanel` draws them): item, tag, mod or any,
  narrowed by name, enchanted, durability and exact components. `amount` means "stop at" in a whitelist, "keep in
  inventory" for AE2, "keep" in void/destroy lists.
- **Menu:** `MagnetNetwork`; key `key.foxstweaks.magnet` (unbound) toggles, with Shift opens. Right-click the held magnet
  opens it, sneak + right-click toggles. No container menu: filters are filled from a drawn copy of the inventory.
- **HUD icon** (`client/MagnetHud`, `MagnetHudScreen` = drag editor, ClientConfig `magnetHud`): the server sends
  `MagnetNetwork.Hud` only when the state changes (`MagnetHandler#report`; "working" is held 20 ticks, items hovering at
  the player do not count). Position is a `MagnetHudSpot` plus offsets; a drag re-hangs it from the nearest spot.
  `gui/magnet_hud.png` is frame 0 of the item art without its spark.
- **Art:** `textures/item/magnet{,_off}.png`; the off model is picked by the `foxstweaks:off` item property.
- **Check:** `build.bat runMagnetCheck` on rig (game dir `run-magnet/`: curios, ae2, guideme, iris + sodium; for the  booster card steps `aeinfinitybooster`; for the XP steps
  sophisticatedcore and pneumaticcraft; for the other-magnet
  steps also Simple Magnets + supermartijn642 core/config lib, Draconic Evolution + BrandonsCore + CodeChickenLib, Artifacts). Writes
  `foxstweaks-magnet-check.txt`. `resourcepacks/AE2-darkmode-1.4.zip` for the dark shots. **For work on the look run
  `build.bat runMagnetUiCheck`**: every screen, tab and tooltip, zones and the HUD editor, none of what the magnet does. `runMagnetCheck`
  leaves the screens to it; the two run side by side. An access point only connects on its back, so the test network is a shell around it.

Output routing (`magnet/Routing`, Output tab of `MagnetarScreen`): each rule may carry a `side` (a neighbour of
the collector); unmatched items use `rest`; empty = the mounted block. All matching rules are tried, highest
`Rule.priority` first (list order between equals); what none can take stays on the ground.

**Experience** (`CollectorXp`, `XpOrbs`, tab XP of `MagnetarScreen`): independent of `collects`, off by default. Orbs are taken at
`EntityJoinLevelEvent` or by a sweep into a buffer of *points*; `drawn` is the fluid already given out of the next point, so pulls smaller
than a point neither lose nor make XP. Changing the fluid drops a started point. Offered fluids = sources in our fluid tag
`foxstweaks:experience` (`#c:experience`, `#c:xpjuice`, and Create Enchantment Industry's, which is in neither). Rates: 20 mB a
point unless listed in `magnetarXpRates`; there is no common API for them, check the mod's code before adding a default.
Clumps keeps an orb's worth in its own map, `value * count` is wrong with it: always go through `XpOrbs`. It is reached by
reflection and is not in `run-magnet/mods`: put it there and run the check again after touching orbs.
Broken, the points stay in the item as `foxstweaks:stored_xp` (implicit component + loot table); its settings do not. The buffer's
number goes out as `CollectorXpState` to players near it, not as a block update.

With AE2, Magnetar exposes a one-channel in-world node through the conditional capability in `CollectorAe2`.
Placement already accepts any face. A powered cable takes precedence over the wireless link. Link the block item
in a Wireless Access Point. Vanilla block components retain `magnet_link` on placement and the loot table copies it
back on break. The active AP must be loaded. Same dimension has unlimited range, cross-dimension needs a Dimension Card.
Default routing follows ME when connected or linked. Explicit sides override this. Old routes with rules or a side
keep their previous destinations. `me` selects ME for a rule or the rest, `fallback` enables mounted overflow.
`StorageHelper.poweredInsert` accounts for energy and returns the accepted count. Only that count leaves the stack.
`MagnetCheck` exercises both connections, link drops, mixed routing and overflow when storage refuses items.

## Layout of the magnet's and the Magnetar's window

`MagnetScreen` and `MagnetarScreen` are 176 px wide like the inventory screen (`FilterPanel.WIDTH` 162 = nine slots, 7 px
margins) and as tall as the tab needs, at most 236 so they fit the smallest GUI size. `init()` first works out the height, then
places the window. Its top is the same for all tabs (`MagnetScreen.place`), so tab buttons do not move.

- **A setting is a tick box with a name, a tool is a sign** (`ItemButton`). Settings: `toggles(...).tick(label, width)`, on a line of their own
  (short names in `foxstweaks.magnet.short.*` / `*.short`, the full name and the explanation in the tooltip; `fits` fails on a button without one).
  Tools: `mono`, white 12 px signs in `textures/gui/magnet_blocker` drawn in the label's colour (new ones in `tools/filter-icons/make.py`), lit while on, no slash.
  Tabs (`tab(open)`, 20 px high) and things that are items use `item(stack)` at 16 px, never scaled. Where no picture is understood: `word`.
  Do not bring back a coloured picture per setting: 18 such icon sets were tried and none was liked.
- **Redstone mode** (`AreaEditor#redstoneArt`): gunpowder, unlit torch, lit torch, repeater, as in Modular Routers, LaserIO and Refined Storage.
- **Names:** `ItemButton.titled(screen, title)` puts the hovered button's name in the window title, so pictures can be learned without
  waiting for a tooltip.
- **Tool buttons of a list** stand at the start of its header line: `panel.tools(count)`, `FilterPanel.TOOL` px apart.
- **Magnetar:** one window; the Area tab holds mode, steppers, marking and shaping in the world, with shape, presets and the owner's magnet in a popover, through `AreaEditor`, which the
  old Magnet Blocker's screen shares. `MagnetBlockerScreen.of(state)` picks the screen. Centred, can be dragged.
- **Set once = popover:** what is rarely changed sits in a `KitPopover` behind one picture button (`MagnetarScreen#opener`; the reach of "Zone
  around me"). Popover widgets do not rebuild the screen, so buttons behind it must read `area.settings` when pressed, not a copy from `init`.
  `init()` calls `POPOVERS.forget(this)`; the panel gets no mouse position while one is open. `MagnetCheck#popoverFits` checks them.
- **Output side** (`SidePopover`): the block unfolded as in Mekanism's side configuration, output only. The middle is the side facing the player,
  turned by `player.getDirection()`. ME and "when ME is full" stand in a column apart. A pick closes it. Do not bring back a row of U/D/N/S/W/E.
- **Zones:** a list (nearest first, arrow relative to where the player looks) and a page per zone. The server only adds and removes, so
  a change is remove + add (`MagnetScreen#put`), only for own zones in the current dimension; `awaited` counts the answers.
- **Areas are shaped in the world** (`ZoneAdjuster`, for zones and the Magnetar): look at a side, scroll. A zone map and the Magnetar's
  drawings from above and from the side were dropped: a diagram says less than the box itself. Only the old blocker still has them.
- **Filter grid:** one row of nine, unfolded to all `MAX_ENTRIES` by its header (`FilterPanel.unfolded`, kept while the game runs). Rows that do
  not fit are reached with the arrows in the header or the wheel, which only ever scrolls. If fewer than
  `FEW_ROWS` rows fit above the inventory, the unfolded grid takes the inventory's place. The pattern is Logistics Networks'
  `FilterScreen`: 176 px, nine a row, the window grows by whole rows, an entry's settings are a page with a back button.
- **Header** (`FilterPanel.headline`): Include, Exclude or Off and the count; an Off list is drawn faded. A line that cannot be added stays in
  the field with the reason (`refuse`). On a Destroy or Void list no number means all of it, so no 0 is drawn.
- **Amount and priority** are `Stepper`s on the entry's page: typed or stepped. Leaving the page commits what was typed (`commit`).
- **Output tab:** its own row says where everything else goes, and entries carry their side's letter.
- **XP side:** `SidePopover` greys out a block that does not take the fluid (`takesFluid`), items-only chests included.
- **Not usable** buttons are drawn under a veil by `ItemButton`; vanilla's own disabled look did not show on the light theme.
- **Open entry:** replaces the tab's switches, the field and the inventory; only the Output tab keeps its side button, on the line of the list's header.
- **Inventory:** `slotX`/`slotY` are the only place that knows where an inventory index is drawn (hotbar 4 px apart).
- **Text** drawn by hand goes through `drawClippedText`, labels must fit their button: `MagnetCheck#fits` fails on a cut label, an
  overlap or anything outside the window, for every tab in light, AE2 darkmode, GUI scale 4 and 320x240.

## JEI and EMI

`MagnetScreen` and `MagnetarScreen` are plain screens, which both viewers skip unless registered: they implement
`client/GhostFilters`, and `client/compat/TagBusJeiPlugin` / `TagBusEmiPlugin` show the list beside them and drop items on the
entry slots. The drag and typing steps in `MagnetCheck` run only with a JEI or EMI jar in `run-magnet/mods` (never both).
