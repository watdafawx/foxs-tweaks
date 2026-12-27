# Wires (Fox's own logistics)

Scope: `wires/*`, `client/wires/*`, `dev/WiresCheck`, `client/dev/WiresShot`. Rules every change follows:
[AGENTS.md](../../AGENTS.md).

Our own wiring system, written from scratch. Logistics Networks is All Rights Reserved: follow how it attaches a
node to a block, never copy its code or art. No new textures: reuse vanilla (or an installed mod's) icons.

## Model (`wires/`)
- One `WireGraph` per player, saved in `WireStore`. No networks, no channels.
- **Node** (`NodeRef`): an entity pinned to a block; its UUID is the node id. **Box**: one node or a named group.
  **Wire**: box to box, one `Kind` (item, fluid, energy). It moves only between those two boxes.
- `WireGraph` keeps the invariants: every node in exactly one box, wires join two existing boxes.
- The chart edits through `WireEdit` packets; the server applies them to the sender's own graph and answers with a
  `WireSnapshot`. The engine reads graphs and writes `Status` per wire into `WireStore#status`.
- Server limits are in `ServerConfig` section `wires`.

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
`build.bat runWiresCheck` (headless, engine, `foxstweaks-wires-check.txt`), `build.bat runWiresShot` (chart, on rig).

## The chart (`client/wires/`)
- `WiresClient` receives snapshots, `WiresScreen` is input and side panel, `WireChart` is the drawing, the view and hit tests,
  `WireLook` names and icons, `WireSlots` the filter grid and the inventory picker.
- An edit is applied to the local graph and sent (`edit`). Every request and edit is answered by one snapshot; while answers are
  outstanding older snapshots are skipped, or they would undo the newest change for a moment.
- The side panel is rebuilt only when what it shows changed (`source`), never while a popover is open; text being typed survives it.
- Zoom has fixed steps so that a font pixel is a whole number of screen pixels. Below that, boxes show only their icon.
- The ground is dark in the light theme too: the wire colours cannot be told apart on light grey.
- Items are drawn near their box in depth and the depth buffer is cleared between boxes that overlap; without it a covered item shines through.
- JEI and EMI do not show here: the chart fills the screen, so their list has no room. The filter takes stacks from the inventory picker, or typed ids and `#tags`.
- A second drag between two boxes adds a wire of the next free kind (item, fluid, energy).
- `run-wires-gui/mods`: Iris, Sodium 0.8.13, and AE2 + GuideME for the interface row and the AE2 skin.
