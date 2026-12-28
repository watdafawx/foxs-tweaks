# Quantum Crafter: AE2 Crafting Card

Scope: `quantum/*`, `client/quantum/*`, `mixin/QuantumCrafterMixin`, `dev/QuantumCrafterCheck`, `client/dev/QuantumCrafterUiCheck`.
Split out of [AGENTS.md](../../AGENTS.md); read that first. Built against AdvancedAE 1.6.12 and AE2 19.2.20.

## What it does
AdvancedAE's Quantum Crafter gets a sixth upgrade slot and takes one Crafting Card. With the card it orders whatever its enabled patterns
are short of from the network's crafting CPUs and crafts on by itself. Without the card nothing changes. Common config
`integrations.quantumCrafterCraftingCard` (default on); switched off, the slot stays (a card in it would be lost) and running jobs are cancelled.

## Rules (`QuantumOrders`)
- One order per ingredient, shared by all patterns that need it; up to `BATCH` = 64 crafts each, less if the output limit needs less, plus
  the minimum to keep. At most `MOST` = 9 orders, one always left for each enabled pattern without one.
- An ingredient with no recipe does not stop the others: one batch of them is ordered and waits.
- Any substitute that is craftable will do. `usableFirst` moves a substitute that can be used to the front: AdvancedAE settles for the first
  it finds any of, so one leftover plank of another wood would block the pattern.
- Never ordered: a plan that uses the pattern's own output (LOOP), or takes something below that pattern's minimum (MINIMUM).
  A pattern that did not ask but would undo the order (ingots back into blocks) leaves that ingredient alone (`held`).
- Refused: a failed plan waits 10 s, doubling to 60 s; no free CPU or a cancelled job, 10 s. CPUs too small: half the size (`smaller`).
- Turns: patterns that share a short ingredient get 64 crafts each in turn (`allowed`); CPUs go to the pattern served longest ago.
- Jobs are saved with the block and cancelled when the card or the block goes. A pattern that is switched off orders nothing new;
  its running job ends normally.

## Traps
- AE2 delivers into the network's storage: `insertCraftedItems` takes nothing. `link.cancel()` calls `jobStateChange` at once.
- `statuses()` looks too (open screen, every 5 ticks), so `tick()` has its own clock (`tried`). With a shared one an open screen kept it from
  ever ordering.
- Do not call typed methods of `QuantumCrafterEntity`/`QuantumCrafterMenu`: they need `ae2addonlib`, which we do not compile against.
- Every hook is `require = 0`; `QuantumCrafters.fits` looks by reflection whether they went in and otherwise offers no card, with one warning.
  A new hook or a new call into `CraftingJob` belongs in `fits` too.

## Beside other mods
- **AdvancedAE Addon** (`advancedae_addon`) brings its own card support and sixth slot: we do nothing at all.
- **Omnisequence** (`molecularmanipulator`): locked recipes are asked for through `RecipeLocks`, so nothing is ordered for them.
- **InsaneAE** only changes the speed.

## Status display (`client/quantum/`)
Payload `foxstweaks:quantum_crafter_status`, optional, sent to a player with the screen open when something changed; what `items`, `a` and `b`
mean per state is in `CrafterStatus`. Approved mock, numbers and all: `art/quantum-crafter/rack/` in the main checkout (untracked;
`mock.html#t=47&h=1` freezes it at tick 47 with slot 1 hovered). Change the look there first.

| `RackLook` | States | Look |
|---|---|---|
| CRAFT, purple | crafting | the block's running face, two lights go round, lamps fill |
| WAIT, blue | waiting on AE2 | light climbs both sides |
| BAD, red | no recipe, missing for the plan, loop, minimum, locked | broken blinking frame, dead circuit, no middle lamp |
| CPU, amber | no free CPU, job stopped | slow pulse, lamps count down to the next try |
| LIMIT, green | stock limit | all lit, still |
| OFF | switched off, redstone, no room, offline | dark lamps, faded item |
| EMPTY | no pattern, or one the crafter cannot use (red, as AdvancedAE does) | plain slot |

- `QuantumRack` draws rail, faces and lights in `ContainerScreenEvent.Render.Background`: above AE2's panel, below its buttons and the items. Only
  the fade of an OFF item comes after the items. It follows the slots' places, one rail per run of slots side by side.
- AdvancedAE marks an unusable pattern in its own background, which the rail covers, so INVALID draws that mark again.
- `RackTextures` makes the moving pictures from the installed AdvancedAE and AE2 block textures, again after a resource reload. No textures of ours.
- `QuantumTooltip`: the name stays a vanilla line for other mods, the rest is one component. The thin line is have / need of an ingredient, never
  the progress of a craft: AE2 does not tell. Shift shows the pattern's own tooltip.
- `drawManaged` around the little rectangles: outside of it each one is a draw call.

## Checks
- `quantumCrafterCheck` (headless, `run-quantum/mods`): every rule on a real network, counting items. `quantumCrafterPacksCheck` the same beside
  the other addons, with a locked recipe; `quantumCrafterAddonCheck` that we stand aside. Mod lists: comment in `build.gradle`.
- `quantumCrafterUiCheck` (rig, shaders): every state, all tooltips; frame and lamp colours against those read off the mock at the same tick
  (`QuantumCrafterClient.clock`), what moves and what stands still. Locked, unusable and more than five ingredients are told to the client by the
  check. `quantumCrafterPacksUiCheck` the same beside InsaneAE, ExtendedAE, Omnisequence, JEI and EMI. Shift is simulated (`shift`).
- A sprinting server never unloads chunks: the save step stops the sprint and waits until the old block entity is removed.
