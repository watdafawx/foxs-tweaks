# GAG Temporal Pouch curio

Scope: gag/*. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### GAG Temporal Pouch curio (`gag/TemporalPouchCurio`, `gag/TemporalPouchNetwork`, `client/TemporalPouchKeyHandler`)

The slot is pure data: `data/foxstweaks/curios/slots/temporal_pouch.json` and `.../curios/entities/temporal_pouch.json`
(both behind a `neoforge:mod_loaded` condition on `gag`, which Curios honours) plus the item tag
`data/curios/tags/item/temporal_pouch.json` holding `gag:time_sand_pouch` (`required: false`). Icon:
`textures/slot/temporal_pouch.png`, picked up by Curios' blocks-atlas `slot/` source. Slot name lang key:
`curios.identifier.temporal_pouch`.

GAG's `TemporalPouchItem` only gains time in `inventoryTick`, which Curios never calls, so
`TemporalPouchCurio` (an `ICurioItem` registered with `CuriosApi.registerCurio` in common setup, only when both
GAG and Curios are loaded) runs `ItemStack.inventoryTick` from `curioTick` every 20 ticks. GAG's own
anti-stacking check (zero the smaller of two pouches) only scans the main inventory, so the equipped pouch
skips ticking while another pouch is in the inventory.

The hotkey (`key.foxstweaks.use_temporal_pouch`, unbound) sends an empty `UsePouchPayload` when the client
is looking at a block. The server ray-traces itself (`player.pick` at `blockInteractionRange`, then
`canInteractWithBlock` and `mayInteract`), finds the equipped pouch with `findFirstCurio`, and calls
`useOn` with a `UseOnContext` built on the curio stack: `TemporalPouchItem.useOn` takes its stack from
`ctx.getItemInHand()`, so no hand swapping is needed. Curios types live only in `TemporalPouchCurio`;
`TemporalPouchNetwork` reaches it behind `isAvailable()`. Curios is a `compileOnly` dependency; GAG is not
needed at compile time (looked up by id). Against GAG 5.2.0 and Curios 9.5.1. Toggle: `temporalPouchCurio`
(filling + hotkey; the slot itself is data and stays).
