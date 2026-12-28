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

## Status display (`QuantumCrafterClient`)
Payload `foxstweaks:quantum_crafter_status`, optional, sent to a player with the screen open when something changed. Each pattern slot gets a
frame and corner mark, and a tooltip in place of the pattern's own (Shift shows that one). Approved mock: `art/quantum-crafter/`.

| Colour, mark | States |
|---|---|
| green `>` | crafting |
| teal `~` | waiting on AE2: what and how many |
| red `!` | no recipe, missing for the plan, loop, minimum, locked |
| amber `?` | no free CPU, job stopped: seconds to the next try |
| grey `=` | stock limit, no room, redstone, offline |
| faded, no mark | switched off |

## Checks
- `quantumCrafterCheck` (headless, `run-quantum/mods`): every rule on a real network, counting items. `quantumCrafterPacksCheck` the same beside
  the other addons, with a locked recipe; `quantumCrafterAddonCheck` that we stand aside. Mod lists: comment in `build.gradle`.
- `quantumCrafterUiCheck` (rig, shaders): nine patterns in nine states, frames by pixel, all tooltips.
- A sprinting server never unloads chunks: the save step stops the sprint and waits until the old block entity is removed.
