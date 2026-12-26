# AE2 upgrade cards

Scope: `compat/AccelCards`, `compat/Ae2HelpersImports`, `mixin/Ae2HelpersCard*`, `mixin/Ae2ProviderCardQuickMoveMixin`,
`mixin/InsaneAeBulkImportMixin`, `mixin/NeoEcoOverclockMixin`, `dev/AccelCheck`, `client/dev/AccelGuiCheck`.
The super machine card copy and the InsaneAE tick boost mixin are in [server-perf.md](server-perf.md).

## Universal acceleration cards (`universalAccelerationCards`, default on)
- At load complete every item that takes `ae2:speed_card` also takes InsaneAE's five cards; blocks also AE2 Overclocked's
  capacity and super energy cards. Skip list `universalAccelerationCardsSkip` (default: Matter Cannon, Vibration Chamber).
- Speed comes from InsaneAE's burst (extra `tickingRequest` calls), only for `IGridTickable` + `IUpgradeableObject`
  machines. A machine with its own InsaneAE mixin is detected by `MixinMerged` annotations and never boosted as well.
  Machines that tick another way take the cards and do not speed up.
- ECO Integrated Working Station also takes AE2 Overclocked's overclock card (`NeoEcoOverclockMixin`). Its parallel
  cards are per-machine code upstream and are not added. The ECO Large station has no acceleration slots.
- Not proven for unknown addons: a machine that does work per call without paying for it would be multiplied. Add it to
  the skip list.

## ae2helpers import card
- Its slot joins AE2's upgrade column when AppFlux or ExtendedAE Plus is loaded (its own panel overlapped theirs).
  Hidden on the ECO Large station's pattern bus. It keeps its own inventory, so installed cards survive.
- InsaneAE's `pushPatternBulk` skips `pushPattern`; `Ae2HelpersImports` adds the expected results by reflection.
- Shift-click into a pattern provider tries upgrade slots first: the return inventory precedes them and AE2
  Overclocked's `quickMoveStack` goes by slot order.
- AppFlux's induction card cannot work on the ECO bus: AppFlux reads its own hidden inventory, not the bus's.

## Checks
- `build.bat runAccelCheck` (headless, FOX): registration, hook detection, station speed and exact input/output counts,
  no power = no output, bulk push. `run-accel/foxstweaks-accel-check.txt`.
- `build.bat runAccelGuiCheck` (rig, shaders): merged slot, shift-click, no overlapping slots, ECO screens.
- Mods for `run-accel*/mods`: see the run config comments in `build.gradle`, plus MEGA Cells (InsaneAE needs it).
