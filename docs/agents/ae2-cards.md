# AE2 upgrade cards

Scope: `compat/AccelCards`, `compat/Ae2HelpersImports`, `mixin/Ae2HelpersCard*`, `mixin/Ae2ProviderCardQuickMoveMixin`,
`mixin/InsaneAeBulkImportMixin`, `compat/OmniImportCard`, `compat/OmniConversions`, `mixin/OmniUpgradesMixin`, `mixin/NeoEcoOverclockMixin`, `dev/AccelCheck`,
`dev/AccelAllCheck`, `client/dev/AccelGuiCheck`.
The super machine card copy and the InsaneAE tick boost mixin are in [server-perf.md](server-perf.md).

## Universal acceleration cards (`universalAccelerationCards`, default on)
- At load complete an item that takes `ae2:speed_card` also takes InsaneAE's five cards (blocks also AE2 Overclocked's
  capacity and super energy cards), but only when `AccelCards#speedsUp`: its part or block entity class is
  `IGridTickable` + `IUpgradeableObject` and not in `NO_GAIN` or a generator. Skip list
  `universalAccelerationCardsSkip` (default: Matter Cannon, Vibration Chamber).
- InsaneAE registers its own cards on some machines; those are its business and are not filtered.
- Speed comes from InsaneAE's burst (extra `tickingRequest` calls). A machine with its own InsaneAE mixin is detected by
  `MixinMerged` annotations and never boosted as well; `TileExMolecularAssembler` is named, its hook is on its threads.
- The burst only runs while `tickingRequest` answers `FASTER`/`URGENT`, which no class check can see: run
  `runAccelAll` after adding an addon and put what gains nothing in `NO_GAIN`.
- ECO Integrated Working Station also takes AE2 Overclocked's overclock card (`NeoEcoOverclockMixin`). Its parallel
  cards are per-machine code upstream and are not added. The ECO Large station has no acceleration slots.
- Not proven for unknown addons: a machine that does work per call without paying for it would be multiplied. Add it to
  the skip list.

## ae2helpers import card
- Proposed upstream as Rearth/ae2helpers#13. When the installed ae2helpers has `ae2helpers$expectResults`
  (`Ae2HelpersImports#fixedUpstream`), all of the card fixes here stand aside; once a release has it, delete them.
- Its panel moves below the upgrade column when the two overlap (`client/compat/Ae2HelpersCardPanel`). The slot keeps
  ae2helpers' own semantic: in `SlotSemantics.UPGRADE` it made ExtendedAE Plus skip its own upgrade slots.
  No slot on the ECO Large station's pattern bus or InsaneAE's Quantum CPU (`Ae2HelpersImports#neverImports`).
- An upstream fix that differs from the PR: the panel only moves on a real overlap, and bulk results are only added
  when ae2helpers did not note the push itself.
- InsaneAE's `pushPatternBulk` skips `pushPattern`; `Ae2HelpersImports` adds the expected results by reflection.
- Shift-click into a pattern provider tries upgrade slots first: the return inventory precedes them and AE2
  Overclocked's `quickMoveStack` goes by slot order.
- AppFlux's induction card cannot work on the ECO bus: AppFlux reads its own hidden inventory, not the bus's.

## Omni Upgrades (`compat/OmniImportCard`, `compat/OmniConversions`, `mixin/OmniUpgradesMixin`)
- Its AE2 handler takes every card with an AE2 `Upgrades` entry, but only fills `IUpgradeableObject` inventories. The
  import card's slot is ae2helpers' own, so we add it (needed with or without the upstream fixes).
- `runAccelCheck` sneak-clicks through the real event when the jar is in `run-accel/mods`; `runAccelDump` lists every
  upgrade-like item as `OMNI-YES`/`OMNI-NO`.
- `OmniConversions` adds ExpandedAE, Applied Create and ME Router conversion upgrades, one exact source each, batch only.
  Always match the target before `useOn`: Omni fills until an install fails, and some of these items report success on
  the client without changing anything. AE2 Crystal Science's converters are not added (in neither pack).

## Checks
- `build.bat runAccelCheck` (headless, FOX): registration, hook detection, station speed and exact input/output counts,
  no power = no output, bulk push. `run-accel/foxstweaks-accel-check.txt`.
- `build.bat runAccelGuiCheck` (rig, shaders): card slot below the column, shift-click, no overlapping slots, ECO and Quantum CPU screens.
- `build.bat runAccelAll -Pneo_version=21.1.268` (headless): a real job through every machine that takes the cards, with
  none, turbo and warp, counting every item in and out. `run-accel-all/foxstweaks-accel-all.txt`; `LOSS` or `ERROR` is a
  failure, `UNTESTED` has no job written (essentia buses, Quantum Crafter). `run-accel-all/mods` holds every AE2 addon
  from the ATM10 and TNP packs with dependencies, plus popular ones from Modrinth. Left out because they stop that dev
  server loading: AE2 Crafting Time, Omnisequence, AE2 Lightning Tech (conflicts with NeoECO), Replication bridge,
  ProjectCell. The 21.1.248 pin is too old for several of them.
- The blood altar case puts crafts straight into the machine's queue (its recipes need a whole Blood Magic setup).
- Mods for `run-accel*/mods`: see the run config comments in `build.gradle`, plus MEGA Cells (InsaneAE needs it).
