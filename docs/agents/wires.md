# Wires (Fox's own logistics)

Scope: `wires/*`, `client/wires/*`, `dev/Wire*Check`, `dev/ScriptedPlayer`, `client/dev/Wires{Shot,Guest}`, `client/dev/WireWorldShot`, `tools/wires`. Rules every change follows:
[AGENTS.md](../../AGENTS.md).

Our own wiring system, written from scratch. Logistics Networks is All Rights Reserved: follow how it attaches a
node to a block, never copy its code or art. No new textures: reuse vanilla (or an installed mod's) icons.

## Model (`wires/`)
- `WireNet` is a network: id, name, dye colour, owner, members, the switches `everyone` and `team`, links, and its own `WireGraph`.
  `WireStore` saves them all with the overworld, plus the network each player used last (`current`). No channels.
- That last used network is kept per player on the server, not on the item, so Wire Nodes stay stackable. Opening a chart or
  switching in it changes it; `WireNodeItem` puts new nodes there. Tooltip and action bar name it.
- A player without a network gets "<name>'s network" the first time one is needed. One who was invited before that starts in the network
  they were invited to instead.
- **Node** (`NodeRef`): an entity pinned to a block; its UUID is the node id. **Box**: one node or a named group.
  **Wire**: box to box, one `Kind` (item, fluid, energy). It moves only between those two boxes.
- `WireGraph` keeps the invariants: every node in exactly one box, wires join two existing boxes.
- The engine reads graphs and writes `Status` per wire into `WireStore#status`.
- Server limits are in `ServerConfig` section `wires`.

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

## Wiring in the world: the Wire Tool (`WireHand`, `WireView`, client: `WireHandClient`, `WireLines`)
**A node has no in/out mode. Direction belongs to the wire.** The labels IN / OUT on a node are only read from its wires.

| Click | Does |
|---|---|
| right, block with storage | puts a node there, in the player's network; costs a Wire Node from anywhere in the inventory |
| right, node, nothing held | opens the chart of its network |
| Shift+right, node | holds it as "sends to"; again "takes from"; again lets go. On a block without a node it places one first |
| right while holding | wire between the held and the clicked one, node placed first if needed, in the held node's network |
| right, air | lets go, or opens the chart |
| left, node | takes it off. The tool breaks no blocks at all (`canAttackBlock`), so a long press can't take the chest too |
| Shift+scroll | kind: auto, items, fluids, power |

- The server keeps who holds what (`WireHand#held`); a client sends only the game's own click packets and `WireView.Choose`. Everything
  that can refuse a link is asked before a node is placed. Graph changes go through `WireManage#edit`, like the chart's.
- Placing for the item and the tool is one method, `WireNodePlacement#put` (`refusal` asks without doing it).
- The left click comes in as `LeftClickBlock`, which the game posts **before** it looks at reach and spawn protection: `WireHand#remove` asks itself.
- Auto takes the first kind both have (items first) and never adds a second wire to a pair; a chosen kind does. The same pair again adds the
  off-hand item to its filter. Wire Nodes and the tool in the off hand are no filter.
- Between networks: the wire goes into the network that links the other one, the held node's first; the box is added there when missing.
- The kind belongs to the client (only told to the server) and both start with Auto at login: no echo that could undo a fast scroll.
- `WireHandClient` lets a held mouse button act once: the game repeats it every few ticks, which would place and then open the chart.
- The line above the action bar (`WireHandClient#state`) is always there with the tool in hand; results are plain action bar messages.
- `WireView` sends links and the held node only to players with the tool in hand, only for the network they work with (the held node's), only
  points in their dimension, and those of a linked network only with access to it. Resent when `WireHub#stamp` changes.
- `WireLines`: line per wire in the colour of the chart's `KIND`, dots run in flow direction, standing dots: switched off or paused. Nodes of
  a group get one line each to the nearest on the other side. Lines fade from 20 to 56 blocks, at most 160; with a node held or aimed at,
  the others step back. Drawn twice: faintly through blocks, then depth tested. Not tied to the frames setting.
  The IN / OUT labels are projected onto the screen and drawn with the HUD (shader packs darken text drawn in the world); one that would cover a
  nearer one is left out. No preview line over a link that already exists.

## Folders
| Part | Where |
|---|---|
| Node entity, items, placing and removing, world look | `wires/node/`, `client/wires/node/`, `client/wires/WireHighlight` |
| Moving items, fluids, power; AE2 | `wires/engine/` (AE2 types only in classes loaded behind `isLoaded("ae2")`) |
| The chart screen | `client/wires/` |

## Engine
`WireEngine` rebuilds routes on graph revision changes. Source boxes share a tick phase so priority order holds.
`Endpoint` caches sided capabilities. `MePort` uses powered ME operations and requires an allow list to export.
`Transit` saves rejected inserts that cannot return to their source and retries once per second.

## Checks
- `runWiresCheck` (headless, `run-wires/`): the engine, then `WireNetsCheck`: access rules, forged packets, several players at once, FTB
  Teams, links and every way they break, another dimension, saving. Its players are `ScriptedPlayer`s: logged in for real, with
  a connection that ends in memory. `run-wires/mods`: AE2, GuideME, FTB Teams, FTB Library, Architectury.
- `runWireNodesCheck` (headless, `run-wire-nodes/`, no mods, so also that nothing needs FTB Teams): placing, claims, locks, taking off.
- `WireHandCheck` runs as the last part of `runWiresCheck`: every click through `ServerPlayerGameMode`, claims, access, forged packets, two networks.
- `runWireWorldShot` (on rig, `run-wires-world/`, Iris + Sodium): a survival player builds a factory with real clicks; pictures of each step,
  of 60 links, at night, behind a wall. Also leaves frames `clip1-*` (linking) and `clip2-*` (dots): `tools/wires/clip.py` makes GIFs of them.
- `runWiresShot` (on rig, `run-wires-gui/`): the chart with real clicks, the settings, links, frames in the world. It also starts a
  second client (`WiresGuest`, folder `run-wires-gui/guest`) that joins as a real second player, is invited, wires, and is taken off.

## The chart (`client/wires/`)
Made to stay calm with many wires: the overview shows only which box feeds which, one box up close shows its wires, the side
panel shows one thing at a time. Keep it that way: no wire labels on the overview, no full list of wires.

- `WiresClient` receives snapshots, `WiresScreen` is input and side panel, `WireChart` the overview (drawing, view, hit tests),
  `WireLayout` where its boxes lie, `WireFocus` one box up close, `WireLook` names and icons, `WireSlots` the filter grid and
  the inventory picker.
- State is `focus` (box up close, -1 = overview), `selected` (boxes), `selectedWire`, and `picking` (the other end of a new wire
  is being chosen on the overview). Panel: the network's settings (`settings`), else wire,
  else one box, else several boxes, else "Needs attention".
- The network button at the top left shows name and colour and opens the menu (switch, new, settings). `WireNetPanel` is the settings panel:
  Network, Players, Links. Everything about sharing stays in there, off the chart.
- Boxes of a linked network have a strip in its colour and "from <network>"; `WireLook#linked` has what is known about them.
- An edit is applied to the local graph and sent (`edit`). Snapshots from before it (`ack`) are skipped, or they would undo the
  newest change for a moment; what comes in during a drag waits until the mouse is released. The engine forgets all statuses on
  a change, so `update` keeps the last known one while a wire reads `IDLE`.
- The side panel is rebuilt only when what it shows changed (`source`), never while a popover is open; text being typed survives it.
- **Places of boxes.** A box still on the spot `WireGraph#addNode` gave it (`WireGraph#placedByHand` is false) is arranged by
  `WireLayout`; its place is worked out on the client and never saved. Dragging a box saves its place and only its own. Tidy
  sends `MOVE` to `WireGraph.NOWHERE` for the boxes placed by hand, so they are arranged again; "Undo tidy" sends the old places
  back (until the next drag, or until the chart closes).
- `WireLayout`: flow order (sources first, sinks last; in a loop the box already fed with the most connections goes next), then
  each box one column right of what feeds it, columns ordered and levelled by their neighbours. Wires against that order are
  *returns*: a bent arrow on the box, drawn dashed only with "Show every wire" or while pointing at the box. A wire over several
  columns gets a free lane in between, so arranged lines run under no box. Boxes without wires lie in rows below.
- `WireFocus` has its own zoom: where the chart is narrower than 400 GUI pixels it is drawn smaller, in whole screen pixels.
- Only `FULL`, `UNLOADED` and `PAUSED` are problems (`WireLook#problem`); nothing else gets a colour on the overview.
- Zoom has fixed steps so that a font pixel is a whole number of screen pixels. Below that, boxes show only their icon.
- The ground is dark in the light theme too: the wire colours cannot be told apart on light grey.
- Items are drawn near their box in depth and the depth buffer is cleared between boxes that overlap; without it a covered item shines through.
- JEI and EMI do not show here: the chart fills the screen, so their list has no room. The filter takes stacks from the inventory picker, or typed ids and `#tags`.
- A second wire between the same two boxes is of the next free kind (item, fluid, energy).
- `WireNodeEntity` refreshes a node's block only when the block changed: it must not reset the storage network switch.
- `run-wires-gui/mods`: Iris, Sodium 0.8.13, AE2 + GuideME for the interface row and the AE2 skin, and FTB Teams + FTB Library + Architectury for the team switch; shaders as in AGENTS.md.
  The check runs at 1920x1080, builds a base of real blocks and nodes, and uses the engine's own statuses.
