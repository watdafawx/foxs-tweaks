# Wires (Fox's own logistics)

Scope: `wires/*`, `client/wires/*`, `dev/Wire*Check`, `dev/ScriptedPlayer`, `client/dev/Wires{Shot,Guest}`, `client/dev/WireWorldShot`, `tools/wires`. Rules every change follows:
[AGENTS.md](../../AGENTS.md).

Our own wiring system, written from scratch. Logistics Networks is All Rights Reserved: follow how it attaches a
node to a block, never copy its code or art. The items' textures are our own: `tools/wires/icons.py` makes the animated PNGs from the drawings in
`tools/wires/svg` (change those and run it, never the PNGs: `uv run --no-project --with pillow python tools/wires/icons.py [preview.png]`); in the chart use vanilla's or an
installed mod's icons.

## Model (`wires/`)
- `WireNet` is a network: id, name, dye colour, owner, members, the switches `everyone` and `team`, links, and its own `WireGraph`.
  `WireStore` saves them all with the overworld, plus the network each player used last (`current`). No channels.
- That last used network is kept per player on the server, not on the item, so Wire Nodes stay stackable. Opening a chart or
  switching in it changes it; `WireNodeItem` puts new nodes there. Tooltip and action bar name it.
- A player without a network gets "<name>'s network" the first time one is needed. One who was invited before that starts in the network
  they were invited to instead.
- **Node** (`NodeRef`): an entity pinned to a block; its UUID is the node id. **Box**: one node or a named group.
  **Wire**: box to box, one `Kind` (item, fluid, energy, chemical, source, redstone) and one `Tier`. It moves only between those two boxes.
- `WireGraph` keeps the invariants: every node in exactly one box, wires join two existing boxes.
- The engine reads graphs and writes `Status` per wire into `WireStore#status`.
- Server limits are in `ServerConfig` section `wires`.

## Kinds (`Kind`, `wires/carry/`)
- A `Carrier` is all the engine, the filters, saving and the chart know about a kind: capability, identity, name, icon, what an item in
  the hand stands for. `Store` is one side of a block. A new kind needs a `Carrier`, a colour in `WireChart.KIND`, a column in `ServerConfig`.
- Chemicals need Mekanism, Source needs Ars Nouveau. Their types are only in classes `Carrier` creates once the mod is there, `client/wires/ChemicalIcon`
  and `engine/MeKeys` (which also asks for Applied Mekanistics / Ars Energistique). `Kind#usable` is what the player may see and choose.
- Wires of an absent kind stay in the save with filter and upgrade; no edit, chart or engine touches them (`runWireNodesCheck`).
- **Filters** (`WireFilter`): up to six slots, each a list of up to 64 entries: ids, `#tags`, `@mods`. One whitelist or blacklist for the wire. The slots only
  keep order. In the engine (`engine/Filter`) a thing goes by the entry that names it itself, wherever that is, else by the first tag or mod that
  covers it. A wire with one slot and no own amounts is saved as before 1.188.0 (`filter`), else as `filters`; both load.
- **Keep and Stock** (`WireAmounts`; in a wire `keep` and `craft`): "Keep in source" and "Stock in target", 0 = off, up to 10T. An entry may have its own,
  -1 = the wire's; of a tag or a mod they are for *each* thing in it. Stock needs a whitelist with entries (`Wire#canStock`); without, it is saved and does nothing.
- Source has one type, so no filter list, and leaves an ME storage without one. Everything else needs an allow list there.
- Sides: a block may show its contents on a side that gives nothing (Mekanism's input sides). `Route#from` goes on to the next side until
  one *gives*; do not stop at the first that shows something.

## Speed levels (`Tier`, `Upgrade`, `WireManage`)
- Basic, iron, gold, diamond, netherite; numbers in `ServerConfig.WIRE_TIERS` (`wiresBasic` ... `wiresNetherite`), Logistics Networks' defaults.
  Power moves every tick at every level, as in Logistics Networks, whose guide says that energy ignores the delay.
- Netherite power is 137,438,953,408 FE an operation, 64 calls of an int each (`ServerConfig.WIRES_POWER_CALLS`): `Route#from` calls again until nothing moves. The old
  default 2147483647 in a config file is read as the new one (`Tier#amount`), other numbers stay.
- **Batch and Delay** (`WirePace`): a wire can be set slower than its level. 0 = what the level does, so wires from before stay as they were and one at full pace gets
  faster with the network. Another upgrade resets both. The server and the engine limit them to the level; a longer delay is not made up for by more at once.
- A wire has one level, a network one that all its wires get at least: the higher counts (`WireNet#tier`). Across a link it is the network
  the wire belongs to, never the other one.
- `Upgrade` is the level plus the item paid for it, so exactly that comes back: ours, or Logistics Networks' (by id, `Tier#of`), or nothing
  when it was put on in creative.
- Everyone who may edit can put upgrades on wires, and whoever takes one off, replaces it or deletes the wire gets it. The network's level is for
  `canManage`. What comes off when a network is deleted goes to its owner; offline it waits in `WireStore` ("owed").
- Every way a wire disappears goes through `WireGraph` and leaves its upgrade in a list which `WireManage` hands out. Grouping keeps the higher of two
  and returns the other; ungrouping leaves the upgrade on one of the wires. Do not remove wires around it.
- A client says which level, never which item or how many. The server takes the items first, then changes the graph; the chart does not
  predict this edit but waits for the snapshot.
- With the wrench: "Faster" in the menu of a link. One that would not be better than what the network has is refused, not used up.

## Sharing (`WireAccess`, `WireManage`, `WireHub`)
- `WireAccess` decides everything, on the server, for every packet: `canEdit` (owner, member, everyone switch, the owner's FTB team, or
  operator level 2) and `canManage` (owner or operator: delete, members, switches). Members may rename and recolour, and take
  themselves off. Nothing is remembered, so a change counts at once. `WireTeams` is the only class with FTB Teams types.
- Changes of a graph are `WireEdit`s (`WireManage#edit`), changes of a network `WireManage#run`. Both return why not, or null.
- `WireHub` sends a new `WireSnapshot` at the end of a tick to everyone whose chart shows something that changed (`stamp`), whoever did
  it. A chart asks once a second (`Look.KEEP`), which keeps it registered and fetches the statuses. Who loses access or whose network is
  deleted is moved to one of their own and told.
- Each edit has a number and a snapshot the last number in it (`ack`): the chart skips older pictures. New ids are counted from a random
  `seed` in the edit, so two players who add a wire in the same tick both keep the ids their charts already show.
- `Networks` tells each client which networks its player may edit, also without a chart: for the menu, the tooltip and the frames.
- `WireNodeEntity#broadcastToPlayer` keeps nodes from clients that may not edit them. The game only asks that when someone moves, so
  `WireHub#track` asks again when access changes.
- Placing asks `mayInteract`, `mayUseItemAt`, container locks, and `RightClickBlock`: `WireNodeEvents` runs last and
  takes a claim's "no" to the block as a "no" to the node.

## Links
- `WireNet#links`: networks whose boxes may be used here, each with who made the link. It works while that player may edit both networks.
- A box of another network is a `Box` with a `Remote` (network and box ids) and no nodes. The engine reads its nodes from the other graph
  each time a plan is built; `WireEngine#elsewhere` notices changes there. `WireGraph#relink` follows grouping in the other network.
- `LinkState` says why such wires are `PAUSED`: unlinked by the other side (`CUT`), network deleted, no access, box gone. `UNLINK` from this
  side takes the boxes and wires away instead. Nothing is held in between, so nothing can be lost.
- Wiring or changing such a wire needs access to the other network too; switching it off does not. Without that access the
  snapshot has the name and the number of nodes, not their places (`Linked`).

## Frames on blocks
`ClientConfig.WIRE_FRAMES`: always, while holding a wire item (default), never. Changed by the button beside the display menu and the
key `wire_frames` (unbound). `NodeRef#hidden` hides one node's frame for everyone who holds no wire item. The rule is `WiresClient#showsFrame`.

## Wiring in the world: the Wire Tool (`WireHand`, `WireLinks`, `WireWheel`, `WireUndo`, `WireView`; client: `WirePull`, `WireWheelScreen`, `WireHandClient`, `WireLines`, `WirePen`)
**A node has no in/out mode. Direction belongs to the wire.** The labels IN / OUT on a node are only read from its wires.
**Group pulls** (`client/wires/WireGroups`): while the `wire_group` / `wire_area` key is held, `WirePull#ends` adds the touching / nearby blocks of
the same sort to whichever end has more. The server lets such a block be out of reach if one of its sort in the pull is within reach and at most
`WireWheel.GROUP_REACH` away; rights and claims are asked per block as before. Power in ME storage needs Applied Flux (`engine/MeFlux`).

**Reverse** (`WireEdit.Op.REVERSE`, `WireGraph#reverse`) swaps the ends of the wires it names, all or none: the Wire Tool's link menu and the
window of a wire, one wire or every wire between the same two boxes. Sides swap with the ends. **Keep and Stock swap too**, of the wire and of each entry, "like the wire"
included: every number stays with its block. `WireAmounts#reversed` alone decides that. Twice is exactly the same wire again, so both have the same range and only a
single order to AE2 is limited (`Wire.MAX_ORDER`). Where Stock can mean nothing (blacklist, no filter, power, Source) the numbers stay where they are.
**Nothing stays switched on**, with one exception that shows a banner. Players found "held" states confusing; do not bring them back.

| Move | Does |
|---|---|
| hold right on a block, let go on another | one link, from the first to the last. Nodes are placed as needed (inventory, then ME) |
| ... over more blocks of the same sort | each of them is linked to the last one; Shift: any block |
| ... tap left meanwhile / scroll | turns it round / picks what it carries, for this pull only |
| ... let go over the floor or the air | nothing |
| click right on a block, a link, the floor or air | the round menu for that |
| click left on a link / a block | takes the link off / the node with its links. The tool breaks no blocks at all (`canAttackBlock`) |

- The game repeats a held right button and tells no one about its release, so `WirePull` watches it every frame. It looks along the whole way of
  the crosshair since the last frame in steps of 1.5 degrees: a fast turn passes several blocks in one frame. On the same block, or shorter
  than 150 ms with a still hand, it was a click, which then goes out as the game's own packet (so claim mods see it).
- `WireWheel` has the packets: `Pull` (at most 64 blocks), `Act` (a choice in the menu; also a click on a line, which the server cannot see) and
  `Menu` (what the menu shows). A pull is asked about block by block like a click there (`WireHand#clicked`): reach, loaded, `mayInteract`,
  `mayUseItemAt`, the claim event, the node's network. What fails is counted and the rest is linked.
- A block nobody would link (`WireNodePlacement#suits`: no storage, no redstone, no block entity) counts as floor.
- **Collect / Send to** is the exception: for blocks too far apart to pull across. The server keeps it (`WireHand#held`), `WireView` ends it when the
  tool leaves the inventory. Switching slots or dimensions keeps it. The banner returns with the tool.
  Click floor or air to stop. Shift-right-click uses the block (except an ME access point, which still unlinks the tool).
  With the Wire Tool in hand, `WaystoneWireToolMixin` skips Waystones' Shift-to-edit action so the destination list opens.
- `WireLinks#link` makes one link. Everything that can refuse it is asked before a node is placed: a refused link leaves none behind.
- Filter on a block changes all of its wires of the first kind that takes a filter.
- **`WireUndo`**: per player the last 20 moves, each a list of `Act`s, until logout. Undoing does the opposite through the same doors as the
  move (`WireManage#edit`, `putBack`, `removeAndDrop`), rights asked again, so items are paid and returned as always and nothing can be made up. A
  step that lacks a Wire Node or is too far away stays for another try; one that others built on leaves that alone.
- Placing for the item and the tool is one method, `WireNodePlacement#put` (`refusal` asks without doing it).
- The left click comes in as `LeftClickBlock`, which the game posts **before** it looks at reach and spawn protection: `WireHand#remove` asks itself.
- Auto takes the first kind both have (what the block is for before a tank's bucket slots, then items first) and never adds a second wire to a pair; a
  chosen kind does. Never redstone.
- Between networks: the wire goes into the network that links the other one, the source's first; the box is added there when missing.
- The line above the action bar (`WireHandClient#state`) is always there with the tool in hand and says what the buttons do now.
- `WireView` sends links only to players with the tool in hand, only for the network they work with, only
  points in their dimension, and those of a linked network only with access to it. Resent when `WireHub#stamp` changes. What a wire is at
  (`Doing`: status, cargo, what it lacks) goes separately as `States` every 4 ticks, only for wires where it changed. `MOVING` is held for 24 ticks after the last
  thing moved (`WireEngine.Trace`: the engine's status only says how the last try went) and the cargo stays for 40, so slow or mixed wires neither
  flicker nor send all the time.
- `WireLines`: which links, how strong, the labels, the link under the crosshair (`aimed`, up to 16 blocks, not through blocks, not with Shift). Nodes
  of a group get one line each to the nearest on the other side. Lines fade from 20 to 56 blocks, at most 160. With a node or link aimed at, the
  others step back. Not tied to the frames setting.
- `WireCurve`: the way of a link, once per change. The bezier handles lie exactly on the face normals and the lane to the side is `sin^2(pi t)`: anything
  else in the handles bends the line right at the block. Cut until a piece turns less than 6 degrees.
- Light adds up to white, and white says nothing about the kind: links that meet at one block share their light (`WireLines.share`).
- **What it costs** (`WireInk`, `WireBuffers`, `WirePen#ready`): this runs in every frame, so make no objects, streams or boxed numbers in `render`.
  The line itself, its halo and dashes stay on the graphics card (a `Shelf`, one place per `Link`) and any choice of them is one multi draw. A flat
  line that faces the camera is made anew when the camera moved a fifth of its distance to the line's own straight, at most 24 a frame; at once when
  the link looks different (loud, rich, state). What changes for a whole line, how far it stands back, its beat and flicker (8 phases), is the tint
  of the draw (`ColorModulator`), so aiming about builds nothing. What runs along it (comets, dots, strands, rings, signs) is written anew each frame,
  straight into memory: the game's `BufferBuilder` with Iris on it took more than half of the time before. Only what is on the screen is written, with
  fewer corners the smaller it is.
- Only vanilla's `position_color` and `position_tex_color` shaders: Iris replaces those, and leaves out a mod's own unless the player allows it.
- Under Complementary every pixel of a glow runs the whole pack's lighting. Light is cut off where it is less than 1/512 (`WirePen#reach`).
- A strand (`WireLines.Strand`) is kept from one `Links` packet to the next while its way is the same: curves are only worked out for new ones.
- 10 seconds after the tool was put away the graphics card is cleared.
- `WirePen`: draws them in five layers (seen through blocks, dark edges, light, tokens, pictures). Two styles, `classic` and `glow`. **State never
  uses the colour of a kind**: moving = bright, strands and comets; waiting = thin, hollow tokens; stuck = flickers, white `!` at the end with the problem, never
  faded; crafting = turning ring; off, paused, not loaded = dashes. From 40 links on the healthy ones step back and lose the small things.
- **Soft edges need a texture.** Complementary passes the vertex colour flat, so corners of different alpha show as saw teeth. Light is dimmed in its
  colour, not its alpha.
- `WireCargo`: an item as in the inventory, as flat faces of the block atlas, so shader packs don't light it and all of them are one draw. Items with a
  renderer of their own (chests) show their particle texture.
- Style and extras: `ClientConfig`, section wires; the page `LINES` of the menu writes them.
  The IN / OUT labels are projected onto the screen and drawn with the HUD (shader packs darken text drawn in the world); one that would cover a
  nearer one is left out.
- Portals use Glow even with Classic selected for ordinary links. `Links.away` sends dimension ids by accessible box, never remote
  coordinates. Captions use the same `Doing` and `States` as the wire. The chart shows the remote dimension even if the chunk is unloaded.
- Same dimension: `WireLines.close` checks the client chunks when the camera moves two blocks or every ten ticks. If a chunk is missing or
  either end reaches `WirePen.GONE` (56 blocks), two short strands replace the long one. Both ends must be back within 48 blocks to
  restore it. At least 112 blocks apart, only the portal strands are built. Each caption names the other block by its coordinates.

## Redstone (`Kind.REDSTONE`, `engine/WireSignals`)
A signal is a state, nothing travels: no `Carrier`, no rate, no upgrade, no filter (`Kind#moves` is false; `Kind#moving` are the others). Later plans:
[wires-logic.md](wires-logic.md); `WireSignals.Link#gives` is where a condition would go.

- Each tick: read each source without what wires give it (`without`), spread from the strongest down, tell a target (`neighborChanged`) only when its
  strength or its block changed. As everything is worked out anew from real sources, wires that feed each other go off with them. A loop through real
  components (a repeater, or dust that runs from a target back to its source) can hold itself, as in vanilla.
- `SignalGetterWireMixin` adds the strength to `SignalGetter#getSignal`: who asks a neighbour for a signal is itself the block behind the direction it
  names. `RedStoneWireBlockWireMixin` does the same for Lithium's own dust code. Only the target itself is powered, not what lies behind it.
- Torches, repeaters, levers and the like give only their own signal; dust and other blocks pass on what a wire gives them.
- Only where the game ticks blocks (`runs`). Not merely "loaded": `getBlockState` renews a chunk's load ticket, so a look each tick would keep it
  loaded for good.
- What each block was told last is saved (`foxstweaks_wire_signals`): a target that was not loaded when its wire went hears of it later.

## Soul (`Kind.SOUL`, `engine/WireSouls`, `engine/MeSouls`)

Only with Industrial Foregoing Souls; `WireSouls` and `MeSouls` name its classes, so nothing may load them without the check in `Wires`.
It moves nothing (`Kind.moves()` is false, so sites that mean redstone must ask for `REDSTONE`). `Wire.boost` (1 to 6) is how many Soul Surges it
works as on **each** block at its end; values come from IF Souls' config. Cost as a surge: one soul each, good for `SOUL_TIME` ticks, per wire and
block, kept across edits (else editing would be free) but not across restarts. Raising the number charges the difference. Surges facing a block and
all soul wires to it share a cap of 6; ME Soul Card's lock is taken reflectively (**untested**: it needs a newer NeoForge than the dev client).
Souls come from any block with IF's soul capability (Soul Laser Base, an ME Interface that stocks them through Soulplied) or, with "Use storage
network", straight from ME storage. Auto picks Soul when the start is a Soul Laser Base. Any block may be the end, as for redstone.
The look follows the mod's own: teal bars like the surges' animated texture (`WirePen.bars`), and the `sculk_soul` particles its pipes spawn,
drifting along the line (`WireLines.wisps`). Level sync to the client: `WireView.Doing.cargo` holds the number.
Check: `runWireSoulsCheck` (headless). Pictures: `runWireSoulsShot` (on rig, shaders).

## Folders
| Part | Where |
|---|---|
| Node entity, items, placing and removing, world look | `wires/node/`, `client/wires/node/`, `client/wires/WireHighlight` |
| What can be moved, per kind | `wires/carry/` |
| Moving it; AE2 | `wires/engine/` (AE2 types only in classes loaded behind `isLoaded("ae2")`) |
| The chart screen | `client/wires/` |

## Engine
`WireEngine` rebuilds routes on graph revision changes. Source boxes share a tick phase so priority order holds.
A netherite wire works every tick, so an operation keeps its lists, goes through slots only as far as it needs, offers what was refused once no
second time, and a wire with nothing to do waits longer each time. `WireLevelsCheck#load` measures 392 of them; big modded setups: "Benchmark" below.

- What one operation learns, it keeps until its end, never longer: `Endpoint#put` which type a block refused (a hundred full machines are not asked
  again for each stack), `Items.Slots` which slots at the start are done with. Both hold only for as much or less than was refused (a cauldron takes a
  bucket or nothing). Putting in must end in the same slots as NeoForge's `insertItemStacked`: `WireLevelsCheck#slots` compares them at random.
- **Budget** (`wiresTickBudget`, 20 ms): the groups there is no time left for go into `WireEngine.queue` and are the first in the next tick, longest
  waiting first. In list order instead, some never got a turn. One group is never cut: priority order holds inside it.
- **Do not spread sleeping wires over the ticks.** They wake together, which looks like a spike worth removing, but in a chain of blocks each wire then
  waits for the next one to wake: tried, and the 392 wires of `load` went from 99 moving to 5.
`Endpoint` caches sided capabilities. `MePort` uses powered ME operations and requires an allow list to export.
`Transit` saves rejected inserts that cannot return to their source and retries once per second.

## Chosen slots (`SlotRules`, `SlotView`, `engine/Slot*`, `engine/BlockSlots`; client: `WireSlotPanel`, `WirePick`)

Item wires only. `Wire#slots` holds a list of `Rule` for each end; empty = any slot, saved and run exactly as before there were any.

- **A rule** is for all blocks of a box or for one (`node`); that one's goes before the shared one for the same slot, and `use` false leaves a shared
  slot out. With a rule only chosen slots count for that block. Each has a filter of its own; the wire's filter counts too.
- **Which slot:** `slot` is the block's own number (`size` 0) where that is known: vanilla containers and Mekanism. Else it is the index in what `face`
  shows, with the number of slots seen then. Another block, another count or a slot no side shows any more: the rule stops with `Status.SLOT_GONE`.
  **Never fall back to another slot.** Everything goes through the handler of a side, so its rules about putting in and taking out hold.
- **Sides:** some machines show the same slots on every side but take a thing only through some (Mystical Agriculture's fuel). `sides` has those that
  surely show the same slot, and `SlotPick` tries them. "Looks alike" is no proof: `SlotTwin` makes a copy of the block entity in no world, puts a
  marked stick into every slot and sees where the marks come out. A failed copy only means "unknown". Titanium machines look at the world to
  find their sides, so they get it for that one question and never while marks are put in.
- **Asking** (`SlotProbe`, packets `Ask` and `Slots`): the server looks, the client never does. Mod machines have to be in chunks the player has loaded.
- **Pick in machine** (`Pick`, `Picking`): the server opens the block's menu the way a click with an empty hand does (reach aside; same dimension,
  `WireHand.mayOpen`, `RightClickBlock`, locks), sends what each menu slot is (`SlotMatch`) and **closes the menu in the same tick**. So no click of
  any client can move anything. The client keeps the screen and swallows all input (`WirePick`). `SlotMatch` only trusts the same place in the same inventory, or a mark in the
  twin; else the slot is grey and says why. `HIDDEN`: no side reaches it. `UNSURE`: cannot be told.
- Roles ("Fuel", "Extra") come from vanilla's blocks, Mekanism's side setup, AE2's slot semantics, or the class of the screen's slot. They are only
  names, but for one thing: an "out" slot of a target cannot be chosen.

Tried on real machines (`runWireMachinesCheck`), filling, taking out and picking:

| Works | Notes |
|---|---|
| Brewing stand, Iron Furnaces, Mekanism osmium compressor, purification chamber, combiner, metallurgic infuser, infusing factory | |
| AE2 inscriber | top, bottom, middle and out told apart |
| Ender IO sag mill, alloy smelter, slice and splice | the capacitor too |
| Mystical Agriculture reprocessor, soul extractor | fuel only through some sides, see above |
| Industrial Foregoing dissolution chamber, enchantment applicator | |
| Modern Industrialization boiler, mixer | its fluid slots cannot be told apart and stay grey |
| **Botany Pots hopper pot: does not work** | soil and seed are on no side |

## AE2 (`wires/me/`, `engine/WireCrafts`)
`MeLink` is the only door: it has no AE2 types and says "no link" without AE2. Behind it are `MeReach` (link, range, storage) and `MeJob`
(a crafting job), which nothing else may name; `MePort` in the engine makes `MeJob`s too. `MeStore` and `MeCraft` are their AE2-free sides.

- **Link:** `GlobalPos` of an access point in the component `wire_tool_link`, set by AE2's `GridLinkables` (the slot) or a click
  (`MeLink#click`). In reach = any active access point of that grid in the player's dimension within its range, as for a wireless terminal;
  a quantum bridge makes one grid. AEInfinityBooster's cards count (`MagnetAe2#boosted`).
- **Orders hold no items.** AE2 jobs are submitted without a requester, as a terminal does: AE2 runs them alone, over restarts too, and puts
  everything into the ME storage. `WireOrders` only waits for the end and then pays from the storage with the same code as a click
  (`WireHand#deliver`, `WireManage#deliver`), after asking all rights again, the claim event included. So an order may be dropped at any
  moment and nothing is lost. Never let an order carry a stack.
- An order is saved once its job runs (by AE2's crafting id). Unstarted ones end at logout. Busy CPUs: waits up to 5 minutes. A left click on
  the block or Undo cancels the order, not the job. An order remembers the links it was for (`Then`); whichever node comes last makes them.
- `WireManage#pay` takes from the ME storage first, then the inventory: only the storage can give less than it showed.
- **Stock in target**: `Route#craft` counts all targets (all must be loaded), and `offer` moves no more than the stock. What an entry names by id is crafted, with
  that entry's own amounts; tags and mods are only filled up, as nobody means to craft every member. One order is a million at most.
  `WireCrafts` has one job per network, wire and id, kept outside `Route` because routes are rebuilt with every change of the chart. After
  a failure it waits 200 ticks, doubling to 6000 (missing, cancelled), or 40 to 100 (no pattern, no CPU, busy); a change of the wire resets that.
- Wire jobs use `CRAFT_LESS`: with ingredients for a part, that part is made.
- Crafting CPUs of addons (AdvancedAE) have no id we can read: their orders and jobs work, but are not recognised after a restart. The items
  are in the ME storage then, and a wire may order once more.
- The storage list of AE2 lags a tick: ask with a simulated `extract` when it matters.
- A block entity is null when asked for off the server thread: make the `IActionSource` before a plan starts.

## Benchmark (`runWireBench`, `dev/WireBench`)
Headless, on FOX, not a check: how long the engine takes in barrels, 2000-slot inventories, Mekanism ore lines and halls, AE2 inscribers, wires by tag
from 2000 types, power and fluid. About 2 minutes. Mods in `run-wires-bench/mods`: AE2, GuideME, Mekanism. `-PbenchOnly=<regex>` runs some of the setups,
`-PbenchTicks=<n>` measures longer. Writes `run-wires-bench/wire-bench.txt` and `wires.jfr` (`jfr print --events jdk.ExecutionSample wires.jfr`).

- "engine" is `WireEngine` alone. Compare medians, and p99 where most ticks have nothing to do; "alloc" hardly depends on what else the computer does.
  Compare versions back to back, each twice: other builds change the times by a third.
- A line with DEAD moved less than its setup has to, so its time says nothing. What killed setups before: a Mekanism machine placed with `setBlock` has
  every side switched off (the sides come from the item: `applyComponentsFromItemStack`); slow machines need speed upgrades and a long start; an ME network without
  a controller has 8 channels; a cell holds 63 types.
- Most of what is left when wires are busy is `BlockEntity#setChanged` (comparators), twice per stack, and Mekanism looking up its slots for each side:
  a wire with its side set costs a third of one on Auto.

## Checks
- `runWireSlotsCheck` (headless, `run-wires-slots/`: Mekanism): five furnaces, scopes, sides, a changed side setup, slots that are gone, old saves,
  forged and refused picks. `runWireMachinesCheck` (headless, `run-wires-machines/`: Mekanism, AE2, GuideME, Industrial Foregoing, Titanium, Ender IO,
  Iron Furnaces, Mystical Agriculture, Cucumber, Botany Pots, Bookshelf, Prickle, Modern Industrialization, all in the ATM10 instance): the table above. Each
  has its own port in `server.properties`, so both run at once.
- `runWireSlotsShot` (on rig, `run-wires-gui/`): the panel with real clicks (five furnaces in 14), every size and theme, picking in a furnace, Mekanism
  machines and the inscriber. The smallest the window fits with a panel is 480x270 (1080p at scale 4), as before with an open filter.
- `runWiresMeCheck` (headless, `run-wires-me/`: AE2, GuideME): `dev/WireMeCheck` on a real network from `dev/MeWorkshop`, whose "machine" is a chest
  that works only when told, so a job hangs as long as a case needs. Every failure with a count of all items, and a real reload of the chunk
  and our files with jobs running. The last report line is `done`.
- `runWiresMeShot` (on rig, `run-wires-me-world/`: AE2, GuideME, Iris, Sodium): link, node from ME, crafted node, stocked chest, real clicks.
- `runWiresCheck` (headless, `run-wires/`): the engine, then `WireNetsCheck`: access rules, forged packets, several players at once, FTB
  Teams, links and every way they break, another dimension, saving. Its players are `ScriptedPlayer`s: logged in for real, with
  a connection that ends in memory. `run-wires/mods`: AE2, GuideME, FTB Teams, FTB Library, Architectury.
  `WireLevelsCheck`: every level's rate for every kind, upgrades (every way on and off, forged packets, Logistics
  Networks' items), real Mekanism tanks, Ars jars, ME storage for both, the load. Also in the folder: Mekanism, Ars Nouveau, geckolib,
  Curios (9.5.1; newer ones need a newer NeoForge), Applied Mekanistics, Ars Energistique, Logistics Networks. A server that crashes while loading leaves no
  report, and the check then says PASS: look at the date of `foxstweaks-wires-check.txt`.
- `runWireNodesCheck` (headless, `run-wire-nodes/`, no mods, so also that nothing needs FTB Teams, Mekanism, Ars or AE2, and that saved wires of absent kinds survive): placing, claims, locks, taking off.
- `WireHandCheck` is a part of `runWiresCheck`: clicks through `ServerPlayerGameMode`, pulls and menu choices as packets, forged ones, claims, access, Undo with a
  count of all items, two networks. `WireSignalsCheck` is the last one: redstone strengths, loops, everything that can be taken away, chunks, a restart.
  It runs at 100 ticks a second and takes about a minute. After it `WireSettingsCheck`: what the window of a wire sets, saves of 1.187.0, Reverse twice for every kind,
  what a changed client could send.
- `runWireWorldShot` (on rig, `run-wires-world/`, Iris + Sodium; AE2, GuideME, Mekanism, Applied Mekanistics, Ars Nouveau, Arseng, geckolib and Curios for their kinds): a survival player with a real
  mouse: held, moved, scrolled, let go. Five furnaces in one pull, one within a tick, each menu, Undo, Collect far away, a lever and a lamp, the items in
  hand. Leaves frames `clip1-*` (the pull) and `clip2-*` (the menu of a link): `tools/wires/clip.py` makes GIFs of them.
- `runWireLinesShot -PwirePortals` (on rig with Iris and Sodium): real forced chunks, barrels feeding chests across dimensions and
  256 blocks apart in the Overworld. Checks received state and screenshots both ends moving and with the targets full.
- `runWireLinesShot` (on rig, same folder `run-wires-world/`): how links look. The links are made up (`WireLines#devShow`): every kind and state in both styles,
  each extra alone, the Lines menu with real clicks, 160 links, night. Then what 40, 160, 500 and 1000 links cost (`WireLinesCost`, `INFO` lines): the settings take
  turns in short pieces, so load on rig hits all alike; compare medians, and only with the "without the tool" row of the same run. `-PwireCost` runs only this
  part, `-PwireLinks=160` only that many, `-PwireProfile` adds where time and garbage come from. `clip3-*` Glow, `clip4-*` a new link.
- `runWiresShot` (on rig, `run-wires-gui/`): the chart with real clicks, the window of a wire, tabs, resizing, links, frames in the world, 400 wires (`WiresScreen#devCost`, ms a frame). It also starts a
  second client (`WiresGuest`, folder `run-wires-gui/guest`) that joins as a real second player, is invited, wires, and is taken off.
  It has four parts that also run alone, each building its own blocks (`-PwireShotChart`, `-PwireShotHands`, `-PwireShotLevels`,
  `-PwireShotNetworks`; `wiresShot:<part>` in `scripts/checks.toml`): the chart itself; wiring by hand and Show; speed levels (Mekanism,
  Ars Nouveau); networks, the second client, frames and 400 wires. Alone, the report is `foxstweaks-wires-shot-<parts>-check.txt`.
  A part must not lean on what an earlier one left behind.
- **What is headless and what is not:** what wires do is in the headless checks above. The `*Shot` checks keep every assertion that
  follows a real click, key or picture, also those that then ask the server what was saved: sending the packet instead would no
  longer prove that the screen sends it.
- To work on the screens, live ([live-reload.md](live-reload.md)): `tools\live.ps1 -Start -Screen wires -Dir run-wires-gui`, then
  `-Open` one of `wires` (the chart), `wires-item`, `-fluid`, `-power`, `-chemical`, `-source`, `-redstone`, `-soul` (the window of
  such a wire), `wires-sides*` (picking a side), `wires-slots` (the slot panel). Real blocks, nodes and statuses, made by
  `client/dev/WiresLive`.

## The chart (`client/wires/`)
Made to stay calm with many wires: the overview shows only which box feeds which, one box up close shows its wires, a window over the chart
what one wire does, the side panel one thing at a time. Keep it that way: no wire labels on the overview, no full list of wires.

- `WiresClient` receives snapshots, `WiresScreen` is input and side panel, `WireChart` the overview (drawing, view, hit tests),
  `WireLayout` where its boxes lie, `WireFocus` one box up close, `WireLook` names and icons, `WireNetTabs` the networks along the top, `WireLevels` the network's row of five speed keys, `WirePath` the curve of one wire.
- A centred window. Its corner is dragged to resize it (`resizeTo`, at least 440 x 240); the size is in `ClientConfig` (`wiresChartWidth`,
  `wiresChartHeight`), and is only cut to the screen when shown, never saved that way.
- State is `focus` (box up close, -1 = overview), `selected` (boxes), `selectedWire`, and `picking` (the other end of a new wire
  is being chosen on the overview). Panel: one box, else several boxes, else the network (`showsNetwork`).
- **The window of a wire** (`WireSettingsScreen`, with `WireStepper`, `WireUpgradeMenu`, `AmountText`) is a GUI layer over `WiresScreen`, which stays in sight, ticks on and keeps the
  data. It opens whenever a wire is chosen (a line, a lane, a problem, a new wire). A click beside it or Escape goes back; Escape first drops a typed amount, then closes the open filter.
  - **One line and one height for every setting**, also in the panel of a filter. What does not fit is a tooltip: the status row has the rate alone while things move, else a word or
    two (`gui.short.*`, at most 80 pixels) with the whole reason in its tooltip. The right column is exactly an inventory wide. `devMess` checks all of it.
  - Between the two boxes: a tab per wire, "+ Add". Amounts are stored when their field is left (Enter, a click elsewhere, closing), never while typing.
  - A click on something in the inventory makes a filter of it, or puts it into the open one and out again. An entry with own amounts has a strip below its icon.
  - What the ME storage has of the upgrades is asked for while the list is open (`WireNetwork.AskStored`).
- `WireNetPanel` is that last one: Network, Players, Links. Everything about sharing stays in there, off the chart. Its Network tab ends with the
  stuck wires; the button with "!" and their number in the title row is there whatever the panel shows, and each click goes to the next one.
- Buttons lie on the chart's bottom left, the legend on its bottom right (`WireChart#legend`: only what this network has). `STRIP` keeps "Fit" off them.
- On the overview all wires between two boxes are one line (`Line`), with a strand per kind that moves or is stuck. Moving = dashes in the
  colour of the kind, stuck = colour of the problem and a "!", else grey. The statuses come once a second, so `moving` holds on for 2.5 s,
  or slow wires would blink. Lines are laid out once (`layoutLines`) and drawn inside `drawManaged`: `GuiGraphics#fill` flushes each time otherwise.
- The port on a box's right is hollow when nothing leaves it, but always there: a new wire is dragged from it.
- Boxes of a linked network have a strip in its colour and "from <network>"; `WireLook#linked` has what is known about them.
- An edit is applied to the local graph and sent (`edit`). Snapshots from before it (`ack`) are skipped, or they would undo the
  newest change for a moment; what comes in during a drag waits until the mouse is released. The engine forgets all statuses on
  a change, so `update` keeps the last known one while a wire reads `IDLE`.
- Side picking is `WireSideView` in the panel beside the window (`picking`): the view is remade with every change of the wire, so what moves lives in its
  `Motion`, which the screen keeps. The eye on it is a screen button lying on the view, which ignores that corner. An end whose box is all storage
  nodes is `whole`: the engine asks the grid and never a face (power without AppFlux still does), so no side is offered. Live screens: `wires-sides*`.
- The side panel is rebuilt only when what it shows changed (`source`), never while a popover is open; text being typed survives it.
- **Places of boxes.** A box still on the spot `WireGraph#addNode` gave it (`WireGraph#placedByHand` is false) is arranged by
  `WireLayout`; its place is worked out on the client and never saved. Dragging a box saves its place and only its own. Tidy
  sends `MOVE` to `WireGraph.NOWHERE` for the boxes placed by hand, so they are arranged again; "Undo tidy" sends the old places
  back (until the next drag, or until the chart closes).
- `WireLayout`: flow order (sources first, sinks last; in a loop the box already fed with the most connections goes next), then
  each box one column right of what feeds it, columns ordered and levelled by their neighbours. Wires against that order are
  *returns*: a bent arrow on the box, drawn only with "All wires" or while pointing at the box. A wire over several
  columns gets a free lane in between, so arranged lines run under no box. Boxes without wires lie in rows below.
- `WireFocus` has its own zoom: where the chart is narrower than 400 GUI pixels it is drawn smaller, in whole screen pixels.
- Only `FULL`, `UNLOADED`, `PAUSED` and the failures of crafting (`NO_PATTERN`, `MISSING`, `NO_CPU`, `CANCELLED`) are problems (`WireLook#problem`); beside them only what moves gets a colour on the overview.
- Levels show in three places: the window of a wire, the row in the network's panel, and arrow heads on the lanes up close, one per level.
  The overview stays without them.
- Zoom has fixed steps so that a font pixel is a whole number of screen pixels. Below that, boxes show only their icon.
- The ground is dark in the light theme too: the wire colours cannot be told apart on light grey.
- Items are drawn near their box in depth and the depth buffer is cleared between boxes that overlap; without it a covered item shines through.
- JEI and EMI do not show here: it is no container screen. A filter takes stacks from the inventory in the window, or typed ids, `#tags` and `@mods`.
- A second wire between the same two boxes is of the next free kind both can hold.
- `WireNodeEntity` refreshes a node's block only when the block changed: it must not reset the storage network switch.
- `run-wires-gui/mods`: Iris, Sodium 0.8.13, AE2 + GuideME for the interface row and the AE2 skin, FTB Teams + FTB Library + Architectury for the team switch, and the mods of the other kinds as in `run-wires`; shaders as in AGENTS.md.
  The check runs at 1920x1080, builds a base of real blocks and nodes, and uses the engine's own statuses.
