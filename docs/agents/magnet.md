# Item Magnet

Scope: `magnet/*`, `client/Magnet{Window,Client,Screen,Hud,HudScreen}`, `client/{MagnetarScreen,OutputsPanel,AreaEditor,Stepper,TextButton,FilterPanel,ItemButton,ZoneAdjuster}`, `client/{MagnetBlockerPicker,GhostFilters}`, `client/compat/{MagnetTrashSlot,FtbSidebarHide}`, `dev/Magnet{World,Check,RulesCheck}`, `client/dev/{MagnetUi,MagnetUiCheck,MagnetarUiCheck,MagnetShow}`. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows. Read that first.

- **Item** `foxstweaks:item_magnet`, Curios `charm` slot (`data/curios/tags/item/charm.json`,
  `data/foxstweaks/curios/entities/magnet.json`). Without Curios, or with `magnetWorksInInventory`, it works from the
  inventory. Curios types live only in `MagnetCurios`.
- **Settings** are the `foxstweaks:magnet` component (`MagnetSettings`). Flags are one int; `Flags.pack` order is the bit
  number the screen toggles, so only append. Filter entries are `mod:item`, `#tag`, `@modid`.
- **Two halves** (`MagnetHandler`): the player tick only *moves* items (and calls `playerTouch` for instant pickup); where a
  stack goes (void, ME, inventory) is decided on `ItemEntityPickupEvent.Pre`, so walked-over items follow the same rules.
  The stack must be shrunk **in place**: vanilla already holds that object, and `setItem` with a copy would duplicate.
- **Filters** (`FilterList`, shared with the Magnetar): a list of `MagnetFilter`s, `rest` and `full`. **The first filter that is not paused and
  matches decides** (`FilterList#pick`), there is no priority. A filter holds up to a page of `Rule`s (item, tag, mod or any, narrowed by name,
  enchanted, durability, exact components) and one `Action`: TAKE, AE2, VOID or LEAVE. **The number belongs to the entry** (`Rule#amount`, 0 is
  none; a filter has none): "stop at" for TAKE, "keep" for AE2 and VOID; on a Magnetar AE2 stops too. It is counted per kind of item over the whole
  inventory, so a tag with 64 means 64 of each. If several entries of a filter match an item, the narrowest sets its number (`Rule#breadth`: item, tag,
  mod, any; with conditions before without), then the first: entries cannot be reordered. Always ask `MagnetFilter#amount(stack)` or `#most(stack)`.
  The numbers survive a change of the action. `Rule#limit` and `still` ("only what I walk over") exist only for migrated settings that need them.
  A void filter that may not void an item (`magnetAllowVoid` off, `protect` and a changed item) is passed over, so the filters after it decide.
  `rest` is never VOID: `FilterList#sanitised` turns it into LEAVE whatever a client sends.
- **`full`** (No room on screen; `rest` is Others) is one choice (LEAVE, AE2, VOID), so AE2 and Void overflow can never both be on. Void deletes only when the target is reachable and
  really full: never while AE2 is offline or unlinked, never when the block a Magnetar fills is gone, and never a changed item while
  `protect` is on. The magnet (not the Magnetar) also spares what a player threw. A network counts as full only for an item it already holds (`MagnetAe2.full`, `CollectorAe2.Output.full`):
  refusing a new kind of item may just mean that no cell is partitioned for it.
- **Old settings** (`OldFilters`): what was saved before 1.177.0 (lists with modes, void list, AE2 list, priorities, overflow switches) becomes a
  `FilterList` that does the same. Entries with the same action, conditions and side share a filter, each with its own number. Only where
  the first of two entries for an item was the wider one and their numbers differ (`outranks`) do they stay in two. No entry is dropped: more than
  `FilterList.SLOTS` filters are paged. `MagnetRulesCheck` compares 6000 random old magnets and 6000 old Magnetars with an evaluator of the old
  rules; change neither without the other.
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
  An AE2 filter while the network is offline: the item goes into the inventory.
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
- **Tooltips:** a button's explanation is its label's lang key plus `.tip` (`client/Tips`; `MagnetarScreen#text`
  picks the wording). `MagnetUi` lists buttons without one in its report.
- **Magnetar** (block `foxstweaks:item_collector`, classes `ItemCollector*`) blocks magnets, collects, or both: the area record's
  `magnets` / `collects`. New ones do both; areas saved before the modes only collect. The area is a `MagnetBlocker` record in the
  block entity; while it blocks, `zone()` keeps a copy in `MagnetZones`, so blocking works with its chunk unloaded. The field is `size`
  (blocks per axis) moved by `offset`; `MagnetBlocker.low` says where it starts (an even size reaches one further up),
  and cylinder/sphere are the ellipses that fill that box. A save goes through `edited`, which clamps and keeps position
  and owner; only the owner or an op may save, from up to three times the maximum range away (corner marking).
  `lit` is "active and doing something". Redstone is ignored/low/high, or pulse (collects once, or flips `enabled` when not collecting).
  `MagnetBlockerPicker` turns two right-clicked corners into size and offset. The world drawing is in `MagnetClient` (`surface` faces,
  then `wire` edges). Models are written by `art/magnet_blocker/make.py` (not in git): `block/magnet_blocker_base` is the still foot,
  `block/item_collector_head(_off)` the magnet, drawn by `MagnetHeadRenderer` and turned by `MagnetHeadBlockEntity` (client only).
- **The Magnet Blocker block is gone** (1.173.0); only its name lives on in classes, language keys and pictures. `MagnetBlocks` has registry
  aliases from `magnet_blocker` to the Magnetar, and `ItemCollectorBlockEntity#adopt` takes the old settings out of `MagnetZones`,
  the only place they were. Keep both: worlds still hold the old id.
- **Collecting** (`ItemCollectorBlock` + `ItemCollectorBlockEntity`): `facing`
  points at the inventory it is mounted on; drops go straight into that item handler, nothing is stored. Its area is a
  `MagnetBlocker` record kept in the block entity (same screen, picker and world drawing; wording overrides are
  `foxstweaks.item_collector.*`). At `EntityJoinLevelEvent` a block or mob drop (pickup delay 10, no thrower) is
  inserted right away and the join cancelled, so it never exists; anything else is queued for the next tick, because
  `/give`'s leftover is made fake only after joining and a container spill (delay 0) must not refill a breaking chest. a sweep every 8 ticks (20 when full) catches
  items that move in. Pickup delay is ignored except 32767 and `PreventRemoteMovement`. `MagnetarScreen` sends
  the whole `FilterList` (`CollectorFilters` payload). The magnet on top looks at what it last took (block event).
- **Menu:** `MagnetNetwork`; key `key.foxstweaks.magnet` (unbound) toggles, with Shift opens. Right-click the held magnet
  opens it, sneak + right-click toggles. Both windows are `AbstractContainerScreen`s over `MagnetMenu` (two `MenuType`s: the 36 slots of
  the player and nothing else), so **only the server opens them**: `MagnetNetwork#sendState(player, true, …)` and `openMagnetBlocker`, or from the
  client `MagnetWindow#askOpen`. What they show at first comes with the opening; afterwards `State` and the setting payloads go beside the menu as before.
  Without our mod on the other side nothing opens (`hasChannel`), as the payloads are optional.
  - The magnet in hand is a locked slot (`MagnetMenu#locked`): number keys and the off hand key are refused in `clicked`. Of magnets that are only
    in the inventory all are locked, as the first one is the one being set.
  - **Leaving for the world or another screen** (HUD editor, `ZoneAdjuster`, corner marking): the container is closed on both sides and
    `comeBack()` asks the server for a new one, which takes over panels and scroll from the old window (`before()`/`resume()`). A recipe viewer
    keeps the container open and shows the same window again.
- **HUD icon** (`client/MagnetHud`, `MagnetHudScreen` = drag editor, ClientConfig `magnetHud`): the server sends
  `MagnetNetwork.Hud` only when the state changes (`MagnetHandler#report`; "working" is held 20 ticks, items hovering at
  the player do not count). Position is a `MagnetHudSpot` plus offsets; a drag re-hangs it from the nearest spot.
  `gui/magnet_hud.png` is frame 0 of the item art without its spark.
- **Art:** `textures/item/magnet{,_off}.png`; the off model is picked by the `foxstweaks:off` item property.
- **Check:** four, picked by checks.py. Without a window on FOX ([headless-checks.md](headless-checks.md), `run-magnet-server/`, mods copied from
  `run-magnet/mods`): `magnetCheck` (what magnet and Magnetar do, zones, AE2, XP, the HUD's state) and `magnetRulesCheck` (which filter decides,
  Others, No room, old settings, what a click on a face does, levels, the tank). On rig (`run-magnet/`): `magnetUiCheck` (the magnet's window and
  panels, filters by mouse, zones, tooltips, the HUD editor) and `magnetarUiCheck` (the Magnetar's window, Outputs, levels, area).
  Reports: `foxstweaks-magnet{,-rules,-ui,ar-ui}-check.txt`. Shared: `dev/MagnetWorld` (world, network, filters), `client/dev/MagnetUi` (screens).
  `run-magnet/mods`: curios, ae2, guideme, iris + sodium; for the booster card steps `aeinfinitybooster`; for the XP steps sophisticatedcore and
  pneumaticcraft; for the container steps trashslot + balm (ATM10's), Mouse Tweaks and
  JEI 19.70.0 (19.76 wants mezz_config and dies at load); for a second look EMI instead of JEI with IPN, libIPN, kotlinforforge, ftb-library and architectury
  from `run-ipn/mods` (`checks.py run magnetUiCheck magnetarUiCheck --why "…"`); for the other-magnet steps Simple Magnets + supermartijn642 core/config lib, Draconic Evolution + BrandonsCore +
  CodeChickenLib, Artifacts. `resourcepacks/AE2-darkmode-1.4.zip` for the dark shots. An access point only connects on its back,
  so the test network is a shell around it. The pictures named `show-*` are both screens as someone would have set them up.
- **Changing the look:** `tools/live.ps1` swaps changed screen code into an open client, see [live-reload.md](live-reload.md).
- **Demo:** `runMagnetFilterShow` plays the filters through (`MagnetShow`); `tools/magnet-gif.py` makes a GIF with captions and a mouse of its pictures.

**Magnetar output:** a TAKE filter may carry a side (a neighbour of the Magnetar), `rest` too; none = the block it is mounted on; `Dest.AUTO` (only
`rest`) = ME while connected or linked, else the mounted block. **Outputs** (`magnet/Outputs`, no Minecraft client in it) is what the panel shows and what a click changes; a filter,
`rest` and the XP each have at most one face. `chest` sends what was meant for ME into the mounted block while ME cannot take it.

**Experience** (`CollectorXp`, `XpOrbs`, `LevelPoints`): independent of `collects`, off by default. Orbs are taken at
`EntityJoinLevelEvent` or by a sweep into a buffer of *points*; `drawn` is the fluid already given out of the next point, so pulls smaller
than a point neither lose nor make XP. `drawnRate` is the rate it went out at: with another fluid it is converted, rounded up (`owed`).
The tank always says what it holds: the picked fluid, else the first offered one (`fluid()`), so Jade and pipes see it. **Pushing uses
`picked()` only**: nothing leaves on its own until a fluid is chosen. Without an XP fluid in the pack it has no tank. Fluid amounts are ints,
so a store worth more than 2,147,483 buckets reports that. Offered fluids = sources in our fluid tag
`foxstweaks:experience` (`#c:experience`, `#c:xpjuice`, and Create Enchantment Industry's, which is in neither). Rates: 20 mB a
point unless listed in `magnetarXpRates`; there is no common API for them, check the mod's code before adding a default.
Clumps keeps an orb's worth in its own map, `value * count` is wrong with it: always go through `XpOrbs`. It is reached by
reflection and is not in `run-magnet/mods`: put it there and run the check again after touching orbs.
Broken, the points stay in the item as `foxstweaks:stored_xp` (implicit component + loot table); its settings do not. The buffer's
number goes out as `CollectorXpState` to players near it, not as a block update.
`Settings.to` is the face XP leaves through, empty = it stays stored; saved as `to`. `side` and `me` are how 1.176.0 saved it and are only read.
**Store and Retrieve** (`CollectorXpMove`, `CollectorXp#move`): only the player who pressed, who must be allowed to save this Magnetar. Levels
are counted in points on both sides, keeping how far the bar is; `LevelPoints` must agree with vanilla's `getXpNeededForNextLevel`.

With AE2, Magnetar exposes a one-channel in-world node through the conditional capability in `CollectorAe2`.
Placement already accepts any face. A powered cable takes precedence over the wireless link. Link the block item
in a Wireless Access Point. Vanilla block components retain `magnet_link` on placement and the loot table copies it
back on break. The active AP must be loaded. Same dimension has unlimited range, cross-dimension needs a Dimension Card.
`StorageHelper.poweredInsert` accounts for energy and returns the accepted count. Only that count leaves the stack.
`MagnetCheck` exercises both connections, link drops, mixed routing and overflow when storage refuses items.

## Layout of the magnet's and the Magnetar's window

Design: approved mocks, in short: everything on one page, one row of filters, panels only for what is opened. Both extend `MagnetWindow`: a window
of 176 px like the inventory screen (magnet 195 high, Magnetar 236, which just fits 320x240) and up to two panels 2 px beside it, **the open filter at the
left** (`FilterPanel`, 122 wide), **the device's own at the right** (108 wide for Outputs, 126 for zones: `sideWidth()`). From 430 px of screen both fit; below that opening
one closes the other (`toggleSide`, `opening`). The window moves over as far as an open panel needs. Escape closes the panels first.

- **Title line:** name (points at status and owner), the AE2 dot (green linked, gray not linked, gold offline, none without AE2), look menu, power,
  the button of the right panel. A refusal ("Already in there") stands over the title for three seconds. The arrows for more than nine filters
  (old settings only) are here too; the wheel over them or the row does the same, except over a slot with one entry (see Numbers).
- **Switches are pictures** (`MagnetWindow#icon`), lit while on, each with a name and an explanation (`<key>` and `<key>.tip`): real items through
  `item(stack)` or `mono`, white 12 px signs in `textures/gui/magnet_blocker` drawn in the label's colour (new ones
  in `tools/filter-icons/make.py`). Choices with words are `TextButton`s; Others and No room go to the next choice on a click.
- **Row of nine** (`renderRow`): picture, badge for the action below. A slot opens when the button comes up over it, as dragging reorders; the same slot
  again closes it; right click pauses. The nine slots stand apart from the inventory by the two buttons, which is what keeps them from looking
  like more inventory slots. Inventory: Shift-click adds to the open filter or makes a new one, a drag goes into the slot or grid it ends on, a plain
  click picks the item up for real, to be clicked onto a slot or the grid (it stays carried) or moved. The slots
  are the game's, so everything else is too. `MagnetWindow` only steps in where our parts are: a press on them never reaches the slots, Shift-click
  (`slotClicked`, QUICK_MOVE) goes to `FilterPanel#put`, and `hasClickedOutside` counts both panels as inside. The typed line completes tags and mods (`FilterSuggest`).
- **Filter panel:** Pause and Clear, the action, a grid six wide and as tall as the window allows (magnet 7 rows, Magnetar 9, which is all 54; more
  scroll by the thin bar in the margin, or the wheel over it or an empty cell), the line for `#tag`, `@mod`, an id or `*`. Two footprints beside Pause: "only what I walk over", from old settings. Nothing moves when the action
  changes. A new filter without entries lives only while its panel is open (`tidy`); the server drops empty ones too.
- **Entry menu** (`openMenu`): its number first (not for LEAVE). `Rule#item` keeps the example item, so an entry can go from item to tag to mod and back with its conditions. A typed
  tag or mod has no example and only offers itself. At most five tags in sight, with a bar of their own, so Conditions and Remove stay
  on screen. It opens to the side with more room; on 320x240 long tag names slide to and fro in their row.
  **Conditions belong to one entry** (`openConditions`); a new entry does not take over those of the others.
- **Outputs** (`OutputsPanel`): the block unfolded as in Mekanism's side configuration, output only, plus AE2. The middle is the side facing the
  player, turned by `player.getDirection()`. A click goes through nothing, the selected filter (its number), Others (O), XP, All; AE2 takes no XP.
  `before` keeps what was there when the face was first clicked, so clicking through one does not take things off other faces for good. The orange dot is the
  block it is mounted on, where items without a face go; a red ! means that nothing there takes it. A filter that stores nothing (Skip, Void with 0)
  has no face. Below: extra XP, the fluid, and for all filters at once `protect` and `chest`. "Send XP to AE2" (from before
  1.177.0) is in the fluid's popover.
- **Magnetar:** W H D and X Y Z steppers (`AreaEditor#steppers`), eight switches, the XP bar. Ready-made areas are on a right click on the shape button.
  The world is not dimmed once the area was changed or is outlined. The window can be dragged, a right click puts it back.
- **Redstone mode** (`AreaEditor#redstoneArt`): gunpowder, unlit torch, lit torch, repeater, as in Modular Routers, LaserIO and Refined Storage.
- **Zones:** a list (nearest first; everyone and remove in the row) and a page per zone behind its name. Rows are sorted by distance, then by the zone's `number` (given once per owner by `MagnetZones`, which also names
  an unnamed one "Zone 3"). The server only adds and removes, so
  a change is remove + add (`MagnetScreen#put`), only for own zones in the current dimension; `awaited` counts the answers.
- **Areas are shaped in the world** (`ZoneAdjuster`, for zones and the Magnetar): look at a side, scroll. A zone map and the Magnetar's
  drawings from above and from the side were dropped: a diagram says less than the box itself.
- **Numbers** are `Stepper`s: typed or stepped. Leaving the menu, the filter or the window commits what was typed, so whatever a menu's button does
  must start from the entry as it is then, not from the one the menu was opened with.
- **An entry's number** is drawn on it in yellow, in thousands from 1000 on (`FilterPanel#count`), also in the row if it is a filter's only one. The wheel
  over an entry sets it, or over a slot with one entry (`scrolled`): 1, Shift 16, Ctrl 64, to the next multiple (`Stepper#counted`, shared with the
  menu's - and +). Shift may arrive as a sideways wheel, so go through `Stepper#wheel`. Checks hold no keys: `FilterPanel.devHold`.
- **Popover** widgets do not rebuild the screen, so buttons behind it must read `area.settings` when pressed, not a copy from `init`.
  `init()` calls `POPOVERS.forget(this)`; the panels get no mouse position while one is open. `MagnetUi#popoverFits` checks them.
- **Not usable** buttons are drawn under a veil by `ItemButton`; vanilla's own disabled look did not show on the light theme.
- **Text** drawn by hand goes through `drawClippedText`, labels must fit their button and lines their place (`FilterPanel#words`): `MagnetUi#fits` fails on
  a cut label, a missing tooltip, an overlap or anything outside its panel, in light, AE2 darkmode, GUI scale 4 and 320x240.

## Other mods on these windows

`GhostFilters#panels` says where the window and its open panels are. Whatever places something beside the window must ask it:
- **JEI, EMI** (`client/compat/TagBusJeiPlugin`, `TagBusEmiPlugin`): the panels are exclusion areas; recipe keys work on the slots by themselves.
  EMI also gets TrashSlot's place (`MagnetTrashSlot#spot`); JEI hears that from TrashSlot.
- **TrashSlot** (`client/compat/MagnetTrashSlot`): beside the window at the lower right, steps aside for an open panel, and is away where there is no
  room (320x240 with a panel). `MagnetUi#fits` fails if it covers a panel.
- **FTB Library's sidebar** is off here (`client/compat/FtbSidebarHide`): it would lie on the filter panel.
- **Inventory Profiles Next**: annotations on the menu and the screens say "player's side only", put its sort buttons just below the window
  (`MagnetWindow.IPN_BELOW`) and the others off the screen (`hide` is not heeded for
  those), as they would lie on our buttons; its editor and settings icons give way in `IpnOwnButtons`. The Magnetar on 320x240 has no room there, its sort key still works.
- **Mouse Tweaks** needs nothing (loaded in the check, its own drags are not played there).

Both viewers also drop items on the
grid of the open filter, or on a slot of the row. The drag and typing steps (`MagnetUi#viewerDrag`) run only with a JEI or EMI jar in `run-magnet/mods` (never both).
