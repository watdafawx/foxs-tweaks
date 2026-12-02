# Batch 4-A (editor): world pick, part lock, gizmo readout, align / distribute

For the parent agent to merge. Version bump and CHANGELOG are the parent's job.

## AGENTS.md paragraph (add after "Simple-mode H", or as "Batch J")

**Simple-mode J (unreleased):** pick, lock, readout, arrange.
(1) **World pick:** a left click on the 3D view (not over a panel, popover or control: `overWorld`, the same test as
`gizmoCovered`) selects the part whose `HologramSpec#partBox` the studio-camera ray hits first
(`HologramScreen#creatorPickPart`; box inflated 0.03, hidden and locked parts skipped, solo-excluded parts skipped). The click
is **release-based** (`HologramCreatorScreen#worldPick`): the press is remembered in `mouseClicked` only when the point is not covered
and no gizmo handle took it, the pick happens in `mouseReleased` when the mouse moved <= 3 px, so orbit drags with the same
button still work. Gizmo handles win over parts (the press goes to the gizmo first). Shift/Ctrl+click toggles in the
multi-selection (`creatorToggleLayerSelection`), a click on empty world does nothing. Hovering a pickable part sets
`HologramRenderer.hoverLayer`, i.e. the same gold outline as hovering its row (`worldHover`).
(2) **Lock:** `HologramLayer.locked` (NBT `lock`, written only when true, default false, in every `with*` helper, equality,
duplicate and clipboard). A locked part is not pickable, not moved by the gizmo (`creatorPrimaryLocked` hides the handles,
`gizmoCenter`/`multiBegin` skip it when the gizmo follows a multi-selection) and is skipped by Align/Distribute. Toggle: pixel padlock
on the part row (`lockIcon`, tooltip `Lock part: <name> ...` / `Unlock part: <name> ...`, `noUndo` hit, name width reserves
`rowReserve`) and "Lock"/"Unlock" in the part menu (tip `Lock: ...`). `HologramScreen#creatorToggleLocked` acts on the **whole
selection** (new state = opposite of the clicked part's), one undo step. A check that wants one part locked must select it alone first.
(3) **Gizmo readout:** `HologramGizmo#readout()` while a drag runs: Move `+1.25, 0, -0.5`, Turn `15°`, Size `×1.50`
(fields `curOffsetX/Y/Z`, `curAngle`, `curScale`, set in `beginDrag`/`updateDrag`). `HologramCreatorScreen#drawGizmoReadout` puts it
at pivot + (14, 14), clamped on screen, and skips drawing when a corner is `gizmoCovered` (never over a panel). `noteFit("readout", ...)`.
(4) **Align / distribute:** part menu "Arrange ▸" (enabled with >= 2 arrangeable parts, shown with 2+ selected) -> Align X/Y/Z ▸ (Min,
Centre, Max) and Distribute X/Y/Z (3+), each level swapped in by `swapCtxMenu` (`openArrangeMenu`, `openAlignMenu`, `backToPartMenu`).
`HologramScreen#creatorAlign(axis, mode)` / `creatorDistribute(axis)` move offsets of `arrangeIndices()` (selected, not covered by a
selected group, not locked), return false and push **no** undo when nothing changes, else one undo step, `tlAutoKey()` and `refresh()`.
Distribute keeps the outer two and spaces the others evenly in their current order.
Dev check `build.bat runHologramSimpleJCheck` (`run-hologram-simple-j/`, 225 checks): world pick (plain, Shift, empty, drag, over a panel,
hover), hidden/locked not pickable, lock icon/menu/undo/redo, gizmo refused, multi-selection skip, readout for Move/Turn/Size, handles
beat parts, Align/Distribute direct and through the menu, locked and covered parts skipped, readout/menu fit at GUI 2/3/4 on 1920x1080,
server spec equals the editor's and keeps `lock` on one part. Hooks: `devPickAt`, `devWorldClick`, `devWorldHoverPart`,
`devReadoutShown/Rect`, `devOpenPartMenu`, `devMenuLabels/Pick/Rect`, `devAlign`, `devDistribute`, `devToggleLocked`, `devPartScreen`.
Note for checks: a gizmo handle under a side panel is not clickable, so after changing the GUI scale re-frame with F (wait ~20 ticks).

## CHANGELOG bullets

- Click a part in the world to select it in the editor. Shift or Ctrl+click adds or removes it. Hovering a part outlines it like its row.
- Lock a part (padlock on its row, or Lock in the right-click menu): it can no longer be picked in the world or moved with the handles, and Align/Distribute leave it alone. Saved with the hologram.
- A number label follows the handles while you drag: Move shows the offset, Turn the angle, Size the factor.
- Arrange (right-click a part with several selected): align X/Y/Z to min, centre or max, and distribute three or more parts evenly. One undo step.
