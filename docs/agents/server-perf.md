# Server and perf patches

Scope: Scroll Shelf, Fauna Engine, mekmm, Grilling, Transmog/Architectury/Curios/GPUShift, Lootr vs Chickens, Taverns rumor,
ExtendedAE Plus super machine cards + InsaneAE tick boost. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Scroll Shelf, Fauna Engine and MoreMachine server patches (`compat/ScrollShelfCache`, `compat/FaunaRoostCache`, `compat/MekmmWindCheck`)

Both from a spark profile of an ATM10 server with lag spikes (`--only-ticks-over 60`). Server side, common section.

- **Scroll Shelf** (`ScrollShelfHandlerMixin`, `ScrollShelfBlockEntityMixin`): the shelf's anonymous `IItemHandler`
  rebuilds a scroll `ItemStack` on every `getStackInSlot`, and `ItemHandlerHelper.insertItemStacked` calls it for every
  slot (O(N^2)). `ScrollShelfCache` keeps the slot list and one stack per slot (returns copies, never the cached
  instance), both dropped together on any change. Toggle `scrollShelfCache`.
- **Fauna Engine** (`FaunaRoostsMixin`): `Roosts.nearest` (radius 96 default, limit `MAX_VALUE`) rescans POIs for every
  spawn rule. `FaunaRoostCache` fetches a chunk-centred square superset (radius + 16) once per (chunk, radius), keeps it
  40 ticks, and filters/sorts/limits per call exactly like `findAllClosestFirstWithType`. Radius under 32 (roost
  tenancy, radius 8) is not touched. Toggle `faunaRoostCache`.
- **Mekanism-MoreMachine Large Wind Generator** (`MekmmLargeWindGeneratorMixin`, `compat/MekmmWindCheck`): mekmm up to
  1.4.2 answers `checkSameBlockNearby` by reading every block of 5x5 chunks at all heights (~2M lookups per check).
  The mixin (HEAD, cancellable) answers from the loaded chunks' block entities, which is what mekmm 1.4.3 does. It
  checks the loaded mekmm version (`<= 1.4.2`, parsed from the leading digits) and does nothing for 1.4.3 and newer, so
  it can stay in once the pack updates. Toggle `mekmmWindCheck`. Written against mekmm 1.4.2 (the 1.4.3 build is only a
  rolling SNAPSHOT pre-release on GitHub as of Dec 2026).
- Every mixin is `@Pseudo` + `require = 0`, so an update that renames a target turns the patch off silently.
  `dev/PerfPatchCheck` proves they apply and match the original.
  Check needs mekanism, mekanismgenerators and mekmm 1.4.2 too (it places `mekmm:large_wind_generator` blocks and
  compares the original scan with the patch).
- **Dev check:** `build.bat runPerfCheck` (headless, game dir `run-server/`, property `foxstweaks.perfCheck`). Needs in
  `run-server/mods`: scrollshelf, faunaengine, irons_spellbooks, irons_lib, caelus, player-animation-lib, curios,
  geckolib. Writes `run-server/foxstweaks-perf-check.txt`. First run, Scroll Shelf 1.0.5 + Fauna Engine 1.3: all
  PASS; 200 full shelf reads 52 ms -> 2.7 ms, 3000 `nearest(96)` calls 685 ms -> 7 ms (synthetic, 40 POIs).
  Remove the jars afterwards.

### Kaleidoscope Grilling skewer cache (`mixin/GrillingDataManagerMixin`, `mixin/SkewerRecipesMixin`)

Grilling's `GeneratedSkewerModelMixin` hooks `ItemRenderer.getModel` `RETURN` and calls
`SkewerRecipes.usesGeneratedModel(stack)` for every item drawn. That calls the private `recipes()`, which rebuilds
the whole recipe list from `GrillingDataManager.skewersForDisplay()`, which merges three maps into a new `HashMap`
and `Map.copyOf`s it. A base full of Functional Storage drawers paid that hundreds of times a frame: 6.6% of frame
time with shaders, 13% without, in a spark profile (ATM10 + DrunkGamblers, Nov 2026). Three caches, all by
identity, so nothing is hashed:

- `skewersForDisplay()` (`GrillingDataManagerMixin`, `HEAD` cancel, re-implements the merge) while the `SKEWERS`
  (datapack, replaced whole in `apply`) and `SCRIPT_SKEWERS` (KubeJS/synced, replaced whole in
  `commitScriptThreadingRecipes`/`replaceSyncedSkewerRecipes`) fields hold the same instances. `BUILT_IN_SKEWERS`
  is a constant.
- `recipes()` (`SkewerRecipesMixin`, `@WrapMethod`) by the display map instance, read through
  `GrillingDataManagerInvoker` before the original runs, so the list is never older than its key.
- `usesGeneratedModel` per `Item` for as long as the recipe list is the same instance; the answer only depends
  on the item's id. Every other `SkewerRecipes` helper gets the cached list too.

Everything targets by string with `@Shadow`s typed `Map`/`List`, so Grilling is no compile dependency. Common
section (the helpers also run on the server). Against Kaleidoscope Grilling 1.1.1; on update re-check that the two
maps are still only replaced whole, never mutated, and that `usesGeneratedModel` still reads only the item id.
Dev check: `build.bat runGrillingCheck` (game dir `run-grilling/`, needs kaleidoscope_grilling and
kaleidoscope_cookery in its `mods/`) checks parity for every item, rebuild on replace and timing, and writes
`run-grilling/foxstweaks-grilling-check.txt` (first run: 1638 items match, lookup 8152 ns → 192 ns).
Toggle: `grillingSkewerCache`.

### Performance patches (`mixin/TransmogInventoryMixin`, `ArchitecturyEventInvokeMixin`, `CuriosCacheHandlerMixin`, `GpuShiftClassifierMixin`)

Four patches found by spark-profiling a large pack (TNP Limitless 8). Each targets its mod by string (or, for
Transmog, by MixinSquared `@TargetHandler` with `require = 0`), so a pack without that mod never applies it, and
each reads its toggle through `Config.enabled(...)`, which returns false (original path) while the COMMON config
is not loaded yet - Architectury events fire during mod construction, before it is.

- **Transmog** (`transmogInventoryFastPath`, client): Transmog's `getInventory` hook copies all 41 slots into a new
  `Inventory` per call while rendering; ~10% of frame time. Skipped when no stack has `transmog:appearance_item`,
  since the copy would then equal the original. Against Transmog 1.6.0.
- **Architectury** (`architecturyFastEvents`, both sides): `EventFactory.invokeMethod` unreflected and
  `invokeWithArguments`-ed per listener per fire. Replaced by `Method#invoke`, cause unwrapped from
  `InvocationTargetException` and sneaky-rethrown so callers see the same exception as before; an
  `IllegalAccessException` falls back to the original. Against Architectury 13.0.11.
- **Curios Performance Fix** (`curiosCacheHandlerFix`, client): `getFromHandler` rebuilds its snapshot whenever the
  handler instance differs, and Curios makes a new `CurioInventoryCapability` per lookup. The handler argument is
  swapped for one remembered per wearer for up to 1 s (the cache's own `SAFETY_REFRESH_NANOS`). Against CPF 1.0.4.
- **GPUShift** (`gpushiftClassifierCache`, client): `ParticleCategoryClassifier.classify` result cached per particle
  class in a `ClassValue`; calls with a null `ModPresence` are not cached. Against GPUShift 1.2.8-bugfix.2.

Considered and left out: skipping Iris' redundant `glBindFramebuffer` calls needs the current binding, and a
`glGet` for it stalls under NVIDIA threaded optimization; AsyncParticles' O(n) `anIterator.remove` under Smart
Particles' limit stops mattering once `particleLimit` is raised.

### Lootr vs Modern Chickens (`mixin/ChickensRadiationLootMixin`, `mixin/LootRollLoggerMixin`, `debug/LootRollLog`)

Structure chests were left as plain chests full of loot instead of becoming Lootr chests. Lootr converts only
while a container's loot table is still attached; vanilla rolls the table the first time anything calls
`getItem`. Modern Chickens' Mekanism radiation compat (`MekanismRadiationCompat.onLevelTick`, once a second, every
container in loaded chunks) read them through `RadioactiveContentHelper.hasRadioactiveItems` seconds after
generation. The patch answers false for a `RandomizableContainer` whose loot table is unrolled (it is empty, so
nothing radioactive). Verified on TNP Limitless 8: 3 fresh villages, 57 Lootr containers, 0 pre-rolled.
Toggle: `chickensRadiationKeepLoot`. Against Modern Chickens 2.7.8.

`debugLogLootRolls` (default 0) logs a stack trace for the first N loot rolls of any `RandomizableContainer`,
with the player (if any) and level type - the tool that found this. State lives in `LootRollLog` because an
interface mixin may not declare fields (Mixin rejects it with `InvalidInterfaceMixinException`).

### Taverns & Adventurers rumor locate (`mixin/AdventurersGuildRumorLocateMixin`)

`RumorService.locate(ServerLevel, List, BlockPos)` (every rumor, dungeon and map path ends there) calls
`ChunkGenerator#findNearestMapStructure` on the server thread; DrunkGamblers crashed three times on 2026-11-26 with the
watchdog parked in `StructureCheck.tryLoadFromStorage` / ReTerraForged `CellSampler`. The mixin `@WrapOperation`s that one
call: one daemon worker thread runs it, the tick waits up to `tavernsLocateWaitMs` (4000), a timeout returns null (the mod
then tries another rumor) and a search still running makes later ones return null at once. The mod is closed source:
decompiled with `javap -c` from 0.4.5. `require = 0`, so an update that moves the call just drops the fix.

**The tick must not just block on the worker.** The search loads chunks, and `ServerChunkCache#getChunk` called off-thread
queues the load onto the chunk cache's main-thread executor and joins it, so a blocked tick deadlocks it (proven: 60 s with a
plain `Future.get`). `managedBlock` alone is not enough either: the server polls the chunk cache's queue only while the tick
still has time (`haveTime`), so the wait loop also calls `level.getChunkSource().pollTask()`.

Dev check: `build.bat runRumorCheck` (headless, game dir `run-rumor/`, gitignored; put the Taverns jar in `run-rumor/mods` and
edit its `neoforge.mods.toml` range to `[21.1.200,)` because the dev NeoForge is older than the jar wants; `eula.txt`,
`max-tick-time=-1` in `server.properties`). `dev/RumorLocateCheck` calls `locate` by reflection: worker path finds a village
(~0.8 s vs 0.6 s direct), a 1 ms wait gives up in 2 ms, a follow-up is refused at once, searches work again once the stuck one
ends, wait 0 uses the original call. Report `run-rumor/foxstweaks-rumor-check.txt`, all PASS. Not verified: the real hang
(chunk IO that never finishes) - it could not be reproduced here, so whether 4 s is the right wait on the live pack is open.

### ExtendedAE Plus super machine cards + InsaneAE tick boost (`compat/SuperMachineCards`, `compat/InsaneAeBoost`, `mixin/InsaneAeTickBoostMixin`)

ExtendedAE Plus' Super Crystal Assembler (SCA, `extendedae_plus:crystal_assembler_plus`,
`com.extendedae_plus.content.crystal.SuperCrystalAssemblerBlockEntity`) and Super Circuit Cutter (SCS,
`extendedae_plus:circuit_cutter_plus`, `...content.cutter.SuperCircuitCutterBlockEntity`) register only AE2's Acceleration
Card. The ExtendedAE machines they replace (`extendedae:crystal_assembler`, `extendedae:circuit_cutter`) also take InsaneAE's
four speed cards and AE2 Overclocked's capacity / super energy / overclock / 5 parallel cards.

- **Cards** (`SuperMachineCards`, COMMON `integrations.superMachineCards`, default on): at `FMLLoadCompleteEvent`
  (enqueued, after every mod's common setup and after a KubeJS `StartupEvents.postInit`) it walks the item registry and copies
  each card `Upgrades.getMaxInstallable(card, eaeMachine) > 0` onto the super machine with the same max. No hardcoded card
  list. Skips a card the target already takes (`Upgrades.add` appends, a second add lists the machine twice in the card
  tooltip; verified with the old KubeJS script present: no duplicate lines) and anything in `superMachineCardsSkip`.
  Only needs ExtendedAE Plus (it pulls in ExtendedAE and AE2).
- **Speed** (`InsaneAeTickBoostMixin`): InsaneAE speeds most machines by multiplying progress in per-machine mixins; the
  super machines have none. Its fallback is `TickBoost.burst` (InsaneAE's `TickManagerServiceMixin` at the `RETURN` of
  `unsafeTickingRequest`): up to `min(multiplier, machineTickBurst) - 1` extra `tickingRequest(node, 1)` calls while the
  machine answers `URGENT`/`FASTER`, but only for classes its private `TickBoost.lookup(Class)` accepts (Inscriber, Reaction
  Chamber). The mixin is `@Pseudo` on that string target, `RETURN`, `require = 0`, and turns a `false` into `true` for
  classes (or parents, full or simple name) in `integrations.insaneAeBoostClasses` (default: SCA + SCS). `lookup` sits
  behind InsaneAE's per-class cache, so it costs nothing per tick, and list edits need a restart. Multipliers: turbo x8,
  overclock x64, hypersonic x512, warp x4096, all capped by InsaneAE's `machineTickBurst` (256 in ATM10).
- **Not copied by default** (`superMachineCardsSkip`): AE2 Overclocked's `overclock_card` and the five `parallel_card*`.
  They only work through AE2 Overclocked mixins on `TileCrystalAssembler`/`TileCircuitCutter`; on the super machines they
  install and do nothing (measured below). Capacity and super energy are copied: AE2 Overclocked applies those generically
  (`AppEngInternalInventory#getSlotLimit` for any host with the card, `AEBasePoweredBlockEntity` buffer).

Per-card result, headless server, every card mirrored (`superMachineCardsSkip = []`), one machine per card, inputs topped
up and output emptied every tick, 200 ticks. SCA: lattra recipe (4 entro + 4 redstone + 4 ghast tear + 100 mB water -> 8),
SCS: quartz block -> 4 printed calculation. Consumed-per-output identical on every machine (0.5 of each item + 12.5 mB per
lattra, 0.25 block per print), so no dupes.

| Card | SCA out (x) | SCS out (x) | Effect |
|---|---|---|---|
| none | 64 | 32 | |
| ae2 speed_card (1) | 128 (x2) | 64 (x2) | native, speed 2 -> 3 |
| insaneae turbo | 896 (x14) | 480 (x15) | yes, ~8 ticks per tick |
| insaneae overclock | 6144 (x96) | 3904 (x122) | yes |
| insaneae hypersonic | 12288 (x192) | 12288 (x384) | yes, burst cap 256 |
| insaneae warp | 12288 (x192) | 12288 (x384) | yes, same as hypersonic (cap) |
| ae2_overclocked capacity | 64 | 32 | slot limit 64 -> 2^31 (input buffer); no speed, SCA tank stays 16000 mB, output still 64 per craft |
| ae2_overclocked super_energy | 64 | 32 | buffer 64k -> 1e9 AE; no speed |
| ae2_overclocked overclock | 64 | 32 | none -> skipped |
| ae2_overclocked parallel x2/x8/x64/x1024/max | 64 | 32 | none -> skipped |

The ceiling at hypersonic/warp is the test, not the boost: the output slot holds 64, the battery empties it once a tick, and
the super machine resets `progress` to 0 and answers `SLOWER` when the output is full, which ends the burst. In a base the
same applies unless something empties the output during the burst (the machine's own auto-export runs at the start of every
`tickingRequest`, so with auto-export on a burst can do several crafts a tick; not measured). Controls: with
`insaneAeBoostClasses = []` every InsaneAE card gives x1 (the speed-up is this mixin); AE2 Inscriber (InsaneAE's own list)
1 -> 55 printed silicon with turbo. Power scales with the calls (10 x speed x parallel ops AE per call).

Dev check (no harness in the repo): `build.bat runServer` with `run-server/mods` = AE2, MEGA Cells, GuideME, InsaneAE,
ExtendedAE, Glodium, ExtendedAE Plus, AE2 Overclocked, KubeJS, Rhino, Architectury; flat world; a throwaway KubeJS server
script places one SCA/SCS + creative energy cell per card, installs it, tops up, counts output for 200 ticks and stops the
server. Also loaded without InsaneAE (cards: capacity + super energy only) and without ExtendedAE Plus / AE2 Overclocked: both
start clean.

Client check: `build.bat runSuperMachineCheck` (`client/dev/SuperMachineCheck`, game dir `run-smc/`, run it on rig) with
`run-smc/mods` = AE2, GuideME, ExtendedAE, Glodium, ExtendedAE Plus, InsaneAE, MEGA Cells, AE2 Overclocked (no KubeJS).
Writes `run-smc/foxstweaks-supermachine-check.txt` + `screenshots/smc-*.png`. First run (Dec 2026, ATM10 jars): all PASS.
- Compatible Upgrades tooltip (the screen's own supplier + hover shot): SCA/SCS list acceleration x4, turbo, overclock accel,
  hypersonic, warp, capacity, super energy; the ExtendedAE screens list the same plus AE2 Overclocked's overclock/parallel
  cards. No duplicate lines; card tooltips name each super machine once.
- Real clicks and shift-clicks install the cards; skipped cards are refused by the upgrade slots. A shift-clicked refused card
  lands in the machine's input slots (AE2 quick move, the super machines' inputs take any item), not lost. Cards stay after
  Escape and reopening, client slots match the server.
- Auto-export into a chest above, 240 ticks: SCA fluix recipe no card 128 out, Warp 384 out (all inputs used up in 3 ticks,
  up to 3 crafts of 8 per tick); SCS no card 64, Warp 256 (4 ticks). Inputs consumed = outputs exactly (water too): no dupes.
- Capacity card: 192 in one input slot through the side item handler. Removing the card keeps all 192 (shown on the client),
  shift-click moves all 192 to the player. Breaking a machine holding 192 in survival drops all 192 plus cards and machine.
- `runSuperMachineNoInsaneCheck` (`run-smc-noinsane/`, no InsaneAE/MEGA Cells: screens show capacity, x4, super energy only)
  and `runSuperMachineNoEaepCheck` (`run-smc-noeaep/`, no ExtendedAE Plus: world loads) are clean. Logs only show upstream
  noise (ExtendedAE `ex_emc_interface` loot table, `advanced_ae` recipe).
Not verified: a dedicated server + client pair, export into an ME network, a real ATM10 world.
