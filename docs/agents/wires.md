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
