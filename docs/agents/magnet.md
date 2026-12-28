# Item Magnet

Scope: `magnet/*`, `client/Magnet{Window,Client,Screen,Hud,HudScreen}`, `client/{MagnetarScreen,AreaEditor,Stepper,TextButton,SidePopover,FilterPanel,ItemButton,ZoneAdjuster}`, `client/MagnetBlocker{Screen,Picker}`, `client/dev/Magnet{Check,RulesCheck,Show}`. Split out of [AGENTS.md](../../AGENTS.md), which holds the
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
  enchanted, durability, exact components) and one `Action`: TAKE, AE2, VOID or LEAVE. `amount` is "stop at" for TAKE and "keep on me" for AE2
  and VOID, counted over the whole inventory; `most` and `still` ("only what I walk over") exist only for migrated settings that need them.
  A void filter that may not void an item (`magnetAllowVoid` off, `protect` and a changed item) is passed over, so the filters after it decide.
  `rest` is never VOID: `FilterList#sanitised` turns it into LEAVE whatever a client sends.
- **Full** is one choice (LEAVE, AE2, VOID), so AE2 and Void overflow can never both be on. Void deletes only when the target is reachable and
  really full: never while AE2 is offline or unlinked, never when the block a Magnetar fills is gone, and never a changed item while
  `protect` is on. The magnet (not the Magnetar) also spares what a player threw. A network counts as full only for an item it already holds (`MagnetAe2.full`, `CollectorAe2.Output.full`):
  refusing a new kind of item may just mean that no cell is partitioned for it.
- **Old settings** (`OldFilters`): what was saved before 1.177.0 (lists with modes, void list, AE2 list, priorities, overflow switches) becomes a
  `FilterList` that does the same. Entries with the same action, amount, conditions and side share a filter. No entry is dropped: more than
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
  picks the wording). `MagnetCheck` lists buttons without one in its report.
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
  opens it, sneak + right-click toggles. No container menu: filters are filled from a drawn copy of the inventory.
- **HUD icon** (`client/MagnetHud`, `MagnetHudScreen` = drag editor, ClientConfig `magnetHud`): the server sends
  `MagnetNetwork.Hud` only when the state changes (`MagnetHandler#report`; "working" is held 20 ticks, items hovering at
  the player do not count). Position is a `MagnetHudSpot` plus offsets; a drag re-hangs it from the nearest spot.
  `gui/magnet_hud.png` is frame 0 of the item art without its spark.
- **Art:** `textures/item/magnet{,_off}.png`; the off model is picked by the `foxstweaks:off` item property.
- **Check:** `build.bat runMagnetCheck` on rig (game dir `run-magnet/`: curios, ae2, guideme, iris + sodium; for the  booster card steps `aeinfinitybooster`; for the XP steps
  sophisticatedcore and pneumaticcraft; for the other-magnet
  steps also Simple Magnets + supermartijn642 core/config lib, Draconic Evolution + BrandonsCore + CodeChickenLib, Artifacts). Writes
  `foxstweaks-magnet-check.txt`. `resourcepacks/AE2-darkmode-1.4.zip` for the dark shots. Three runs, side by side:
  `runMagnetUiCheck` (every screen, tab, popover and tooltip, zones, the HUD editor), `runMagnetRulesCheck` (which filter decides, Rest, Full,
  old settings, levels, the experience tank) and `runMagnetCheck` (everything else the magnet does). An access point only connects on its back,
  so the test network is a shell around it.
- **Demo:** `runMagnetFilterShow` plays the filters through (`MagnetShow`); `tools/magnet-gif.py` makes a GIF with captions and a mouse of its pictures.

**Magnetar output:** a TAKE filter may carry a side (a neighbour of the Magnetar), `rest` too; none = the block it is mounted on; `Dest.AUTO` (only
`rest`) = ME while connected or linked, else the mounted block. `chest` sends what was meant for ME into the mounted block while ME cannot take it.

**Experience** (`CollectorXp`, `XpOrbs`, `LevelPoints`, tab XP of `MagnetarScreen`): independent of `collects`, off by default. Orbs are taken at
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
**Store and Retrieve** (`CollectorXpMove`, `CollectorXp#move`): only the player who pressed, who must be allowed to save this Magnetar. Levels
are counted in points on both sides, keeping how far the bar is; `LevelPoints` must agree with vanilla's `getXpNeededForNextLevel`.

With AE2, Magnetar exposes a one-channel in-world node through the conditional capability in `CollectorAe2`.
Placement already accepts any face. A powered cable takes precedence over the wireless link. Link the block item
in a Wireless Access Point. Vanilla block components retain `magnet_link` on placement and the loot table copies it
back on break. The active AP must be loaded. Same dimension has unlimited range, cross-dimension needs a Dimension Card.
`StorageHelper.poweredInsert` accounts for energy and returns the accepted count. Only that count leaves the stack.
`MagnetCheck` exercises both connections, link drops, mixed routing and overflow when storage refuses items.

## Layout of the magnet's and the Magnetar's window

Both extend `MagnetWindow`: 176 px wide like the inventory screen, a title with the look menu and the power button, and a `KitRail` of pages at
the right. The first page is `FilterPanel` (`WIDTH` 162 = nine slots, 7 px margins, `HEIGHT` 231 with a slot open, at most 236 to fit the smallest GUI size). All pages start at the
same height (`MagnetWindow.place`), so the rail does not move.

- **Front page:** the six slots (picture and badge), Rest and Full, two lines of help. A slot opens when the button comes up over it, as dragging
  reorders; right click pauses. Arrows appear only with more than six filters (old settings). Rest and Full open a popover (`openRest`, `openFull`).
- **Slot page** (`FilterPanel#open`, 231 tall): Back, Pause and Clear in the title line (no room there for the look menu and the power button), the actions,
  the amount and a Magnetar's side, a line that is a tick box (Void, old settings), a warning, a refusal or a hint, a 9x3 grid of entries, the
  line for `#tag`, `@mod`, an id or `*`, the inventory. Nothing moves when the action changes. More than 27 entries scroll by the wheel or the
  thin bar in the margin. A new filter without entries lives only while its page is open (`tidy`); the server drops empty ones too.
- **Entry menu** (`openMenu`): `Rule#item` keeps the example item, so an entry can go from item to tag to mod and back with its conditions. A typed
  tag or mod has no example and only offers itself. At most five tags in sight, with a bar of their own, so Conditions and Remove stay
  on screen. It opens to the side with more room; on 320x240 long tag names slide to and fro in their row.
  **Conditions belong to one entry** (`openConditions`); a new entry does not take over those of the others.
- **A setting is a tick box with a name** (`MagnetWindow#tick`), **a choice is a row of words** (`TextButton`), **a tool is a sign** (`ItemButton`).
  Each has an explanation under its language key plus `.tip`; `fits` fails on one without.
  Tools: `mono`, white 12 px signs in `textures/gui/magnet_blocker` drawn in the label's colour (new ones in `tools/filter-icons/make.py`), lit while on, no slash.
  Things that are items use `item(stack)` at 16 px, never scaled. Where no picture is understood: `word`.
  Do not bring back a coloured picture per setting: 18 such icon sets were tried and none was liked.
- **Redstone mode** (`AreaEditor#redstoneArt`): gunpowder, unlit torch, lit torch, repeater, as in Modular Routers, LaserIO and Refined Storage.
- **Names:** `ItemButton.titled(screen, title)` puts the hovered button's name in the window title, so pictures can be learned without
  waiting for a tooltip.
- **Magnetar:** one window; the Area tab holds mode, steppers, marking and shaping in the world, with shape, presets and the owner's magnet in a popover, through `AreaEditor`. Centred, can be dragged.
- **Set once = popover:** what is rarely changed sits in a `KitPopover` behind one picture button (`MagnetarScreen#opener`; the reach of "Zone
  around me"). Popover widgets do not rebuild the screen, so buttons behind it must read `area.settings` when pressed, not a copy from `init`.
  `init()` calls `POPOVERS.forget(this)`; the panel gets no mouse position while one is open. `MagnetCheck#popoverFits` checks them.
- **Output side** (`SidePopover`): the block unfolded as in Mekanism's side configuration, output only. The middle is the side facing the player,
  turned by `player.getDirection()`. ME and "when ME is full" stand in a column apart. A pick closes it. Do not bring back a row of U/D/N/S/W/E.
- **Zones:** a list (nearest first, arrow relative to where the player looks) and a page per zone. The server only adds and removes, so
  a change is remove + add (`MagnetScreen#put`), only for own zones in the current dimension; `awaited` counts the answers.
- **Areas are shaped in the world** (`ZoneAdjuster`, for zones and the Magnetar): look at a side, scroll. A zone map and the Magnetar's
  drawings from above and from the side were dropped: a diagram says less than the box itself. Only the old blocker still has them.
- **Numbers** are `Stepper`s: typed or stepped. Leaving the filter, the page or the window commits what was typed.
- **XP side:** `SidePopover` greys out a block that does not take the fluid (`takesFluid`), items-only chests included.
- **Not usable** buttons are drawn under a veil by `ItemButton`; vanilla's own disabled look did not show on the light theme.
- **Text** drawn by hand goes through `drawClippedText`, labels must fit their button and lines their place (`FilterPanel#words`): `MagnetCheck#fits` fails on a cut label, an
  overlap or anything outside the window, for every tab in light, AE2 darkmode, GUI scale 4 and 320x240.

## JEI and EMI

`MagnetScreen` and `MagnetarScreen` are plain screens, which both viewers skip unless registered: they implement
`client/GhostFilters`, and `client/compat/TagBusJeiPlugin` / `TagBusEmiPlugin` show the list beside them and drop items on the
grid of an open slot, or on a slot of the row. The drag and typing steps in `MagnetCheck` run only with a JEI or EMI jar in `run-magnet/mods` (never both).
