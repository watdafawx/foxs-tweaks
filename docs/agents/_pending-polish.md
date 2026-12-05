# Pending polish (changelog text for the next release; not yet in CHANGELOG.md)

## Tag filter editor
- Fixed: the tag picker no longer shows a leftover footer message (for example "'#' cannot be stored in a bus filter")
  from an earlier action while it is open.
- EMI now works on the editor: its item list is drawn beside the editor, scrolls and pages, its search box takes
  typing, and dragging an item from it onto the editor opens the tag picker. (Before, EMI left an empty strip and its
  list was dead, because EMI only draws and reacts on container screens.)
- Not changed on purpose: the picker keeps listing block tags for block items. ExtendedAE's own matcher checks a block
  item's block tags, so they really match.
- Known: with EMI, its search box and the EMI/recipe-tree buttons sit at the bottom of the screen over the editor's
  bottom bar.

## Dev checks (no player-facing change)
- `runTagBusEmiCheck` (new): the tag bus check with EMI instead of JEI, including a real EMI drag.
- `runTagBusCheck` also asserts the picker's block tags against ExtendedAE's real `TagPriorityList`.
- `runHologramTypedCheck`: the failing "Start: Sign" click was a stale test step (identical failure on v1.93.0); it now
  checks that an existing hologram opens without start cards. 240 of 240 pass.
- `runHologramLensCheck`: new "inside the 32x box but far from its centre" step (stays drawn) and an explicit
  "far outside is hidden" distance assert.
