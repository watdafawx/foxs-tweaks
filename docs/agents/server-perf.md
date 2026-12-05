# Server and perf patches

Scope: Scroll Shelf, Fauna Engine, mekmm, Grilling, Transmog/Architectury/Curios/GPUShift, Lootr vs Chickens, Taverns rumor. Split out of [AGENTS.md](../../AGENTS.md), which holds the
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
