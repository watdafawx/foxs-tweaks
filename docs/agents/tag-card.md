# Tag Card

Scope: `tagcard/*`, `tag/TagExpression`, `mixin/Ae2TagCard*`, `client/tagbus/TagCard{Slots,Target}`,
`client/dev/TagCardCheck`,
`client/TagGhostIcons`, `mixin/TagCardGhostIconMixin`. Split out of [AGENTS.md](../../AGENTS.md); read that first.

## What it is
`foxstweaks:tag_card`, an AE2 upgrade card (registered only with AE2): the device filters by tag. Recipe: advanced
card + paper + string. ExtendedAE is not needed.

## Rules (`TagCardFilter` component, evaluated by `TagPartitionList`)
- Every filter slot is a rule: the exact item, or the term picked for it. Picks are keyed by **item id**, not slot.
- The include expression is one more rule; exclude picks and the exclude expression veto. "Match all" requires every
  rule; otherwise any. No positive rule: everything not vetoed.
- A blank card does nothing. A broken include matches nothing; a broken exclude vetoes everything.
- Inverter card flips the result. Fuzzy card applies to exact slots only.

## Editing
- On a device with the card: wheel over a filled filter slot cycles `TagOptions.options` (exact, tags, `c:*/x`),
  right-click toggles exclude, the slot tooltip lists the choices, title-row buttons Any/All and Editor
  (`TagCardSlots`, payload `tag_card_installed`).
- Card in hand: right-click opens the tag bus editor on it (`TagCardTarget`); sneak + right-click clears it.
  The editor's wording for a card is `foxstweaks.tagbus.card.*`.

## Devices and seams (AE2 19.2)
| Device | Seam |
|---|---|
| Import bus | `IOBusPart#getFilter` |
| Export bus | same, plus `ExportBusPart#doBusWork`: with a card it walks the network's stock, not the slots |
| Storage bus | `StorageBusPart#createFilter` |
| Storage / portable cells | `BasicCellInventory` constructor |
| View cell | `ViewCellItem#createFilter` |

Not built: formation plane, level emitter, ME Interface. ExtendedAE's `ex_*` buses do not take the card.

AE2 facts the screen code depends on: ghost slots return a **new stack on every `getItem()`** (compare by value).

## Art and ghost icons
`textures/item/tag_card.png`: AE2-style card with a grey `#`, static.
A filter slot with a picked tag draws each matching item / fluid in turn (`mixin/TagCardGhostIconMixin` on
`renderSlotContents` -> `client/TagGhostIcons`, filled in by `TagCardSlots`). The slot's real item and tooltip are
unchanged.

## JEI / EMI drags

Dragging from the list onto an AE2 filter slot is not ours: EMI works with AE2 alone, JEI needs AE2 JEI Integration.
The card leaves it as it is.

## Dev check
`build.bat runTagCardCheck` on rig (`run-tagcard/mods`: AE2, GuideME, Iris, Sodium 0.8.13 + shader pack). Writes
`run-tagcard/foxstweaks-tagcard-check.txt`: the three buses, cells, view cell, both editors, wheel / right-click /
Any-All with real input. Not covered: fluid slots, the cell workbench screen.
`build.bat runTagCardEmiCheck` (`run-tagcard-emi/mods`: the same with EMI) repeats it with EMI. With EMI, or JEI plus
`ae2jeiintegration` in `run-tagcard/mods`, both end with a real drag onto a filter slot.
