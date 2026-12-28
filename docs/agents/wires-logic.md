# Wires: redstone (built) and logic (spec, not built)

The redstone wire kind is built since 1.176.0; how it works is in [wires.md](wires.md#redstone-kindredstone-enginewiresignals). The conditions and gates
below are proposals until the user confirms them: do not build them before.

## Redstone wire kind (approved, built)

- A sixth wire kind. Reads the redstone signal at the source block, powers the target block with the same strength (0-15).
- Many into one target: the strongest wins. One source may feed many targets.
- Chosen under "Carries" (or by scrolling while pulling). "Auto" never picks it.
- Nodes are entities, so powering the target needs a hook into the game's signal lookup, with block updates on change only.
- Loaded chunks only. Two wires feeding each other must not latch themselves on (check in the in-game test).

## Conditions (proposed, stage 1)

A sentence on a wire, set on the chart screen: "Run when [block] [test] [amount] [thing]".

| Test | Reads |
|---|---|
| has at least / less than N of an item or tag | block's item storage |
| is empty / has anything / is full | items, fluids, chemicals |
| fill above / below N % | items, fluids, chemicals, power |
| redstone on / off / at least N | signal at the block |
| is working / idle | the block's `lit` or `active` state, only where it has one |
| ME system has at least / less than N | AE2 network the block or wrench is linked to |

- Any wire kind can have a condition. A redstone wire with a condition outputs 15 while true, 0 while false.
- Extra redstone output choice: "strength = how full the block is" (like a comparator).

## Logic gates (proposed, stage 2)

Small boxes on the chart, not in the world. Inputs are conditions or redstone signals; the output drives wires
("run when this gate is on") or a redstone wire.

| Gate | Does |
|---|---|
| All (AND) | on when every input is on |
| Any (OR) | on when at least one input is on |
| Not | flips |
| Keep between | on below X, off above Y: stock keeping without flicker |
| Pulse | short blink when the input turns on |
| Delay | follows the input after N seconds |

## Rules

- Conditions are checked every 10 ticks (server config) and act only on change.
- A gate loop steps once per check, so it can blink but never hang the server.
- An unloaded or missing block makes its condition off.
- The chart shows each condition and gate live: lit when on, with the current amount ("41 / 64").
