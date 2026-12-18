# Small client patches

Scope: EZActions, GuideME, Sophisticated render cache, Hats, Iris search, TrashSlot, Distant Horizons refresh. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### EZActions icon picker (`mixin/IconPickerScreenMixin`, `client/compat/IconNameCache`)

EZActions' `IconPickerScreen` already caches its item index in statics for the session, but builds it
at 320 items/tick and names at 64/tick (60k items on a 1000-mod pack = 10s + 30s+), rebuilt every
launch. The mixin lifts those budgets (`@ModifyVariable` on `pumpVanillaBuild` /
`processHydrationBudget`), short-circuits `nextBackgroundHydrationEntry` (it rescans the full list
twice a frame once everything is hydrated), and wraps `safeName(Item)` with `IconNameCache`, a disk
cache. Each name is trusted only while its item's namespace (mod id) is at the version it was saved
under. Language and resource packs are deliberately ignored (a language switch needs the file deleted).

It targets the class **by string** (`@Mixin(targets=...)`) and every injection names a private member
without a descriptor, so EZActions is not a compile dependency and an EZActions update that renames
things fails soft (the picker just goes back to being slow) — the mixin config is `required: false`.
It sits in the `client` section. Against EZActions 2.0.3.5; re-check the member names on update.
Toggle: `iconPickerCache`.

### GuideME hotkey tooltip (`mixin/GuideMeHotkeyMixin`)

GuideME's `OpenGuideHotkey.handleTooltip` keeps one global state (`previousItemId`, `guidebookPages`,
hold progress). It refreshes that state only for the first tooltip built after each client tick
(`newTick`) and reuses it for every other tooltip that tick. So when any other mod builds a tooltip for a
different item every tick, the hovered item's "Hold [G] to open guide" line flickers, or shows the other
item's guide (upstream: GuideME#81, closed without a fix). The mixin hides the line on a tooltip for an
untracked item unless that tooltip is the tick's first. When the first tooltip is for an item with no
guide page, it puts the previous state back, including the unused tick, so an item with no guide can't
take over the hovered item's line. Targets by string with `@Shadow`s on GuideME's private statics, so it
needs no GuideME compile dependency. Against GuideME 21.1.19; re-check the field names on update. Client
section. Toggle: `guidemeTooltipFix`.

### Sophisticated Backpacks render info cache (`mixin/BackpackRenderInfoMixin`)

`BackpackRenderInfo.fromPhysicalStack` builds a new render info from the stack on every call, deep-copying
the render tag and decoding each upgrade item through the `ItemStack` codec. The item model override
(`BackpackItemOverrideList.resolve`), `BackpackItemStackRenderer` and `BackpackLayerRenderer` all call it
per draw, so backpacks in the hotbar or on a back cost ~2.5% of frame time in a spark profile. All three
only read the result, so the mixin caches it by the `sophisticatedcore:render_info_tag` component
instance (identity, Guava `weakKeys`, bounded to 256): components are immutable and replaced whenever the
render data changes, so a changed backpack gets a new key. Stacks without that component (legacy data,
which `deserialize` migrates onto the stack) are not cached. The component type is looked up by id in
`BuiltInRegistries.DATA_COMPONENT_TYPE`, so there's no Sophisticated Core/Backpacks compile dependency.
Against Sophisticated Backpacks 3.26.3; re-check that `fromPhysicalStack` still has only read-only callers
on update. Client section. Toggle: `backpackRenderInfoCache`.

### Hats field lookup cache (`mixin/HatsFreshAnimationsLookupMixin`)

Hats 3.0.0's `FreshAnimationsHatCompat.readString(Object, String)` walks a model part's class chain with
`Class.getDeclaredField(name)` and treats `NoSuchFieldException` as "try the superclass". Without Fresh Animations
it misses on nearly every part, every draw (`ModelPart.translateAndRotate` hook `captureFreshHead`, and
`HatRenderLayer.attachToHead` > `findVisualHeadChain`), so a spark profile of an ATM10 client showed
`Throwable.fillInStackTrace` at ~8-13% total and Hats at ~8% inclusive. The mixin `HEAD`-injects `readString`
(by string, `remap=false`), caches the resolved `Field` per (class, name) in a `ClassValue`, caches misses as a
sentinel, and reads only the live value. Same result as the original (first String-typed declared field up the
chain, else null); any unexpected exception falls through to the original. Against Hats 3.0.0; re-check the
method name/signature on update. Client section. Toggle: `hatsFieldLookupCache`.

### Iris shader settings search (`client/compat/IrisSettingsSearch`)

Iris' shader pack screen nests its settings in sub-menus and offers no search, so finding one option
means remembering which menu it lives in. `IrisShaderScreenSearchMixin` adds an `EditBox` under the
settings list (list top +20, height -20, so nothing overlaps) and `IrisOptionListSearchMixin` replaces
the list's `rebuild` (`@Inject` on the `OptionMenuConstructor.constructAndApplyToScreen` call,
`cancellable`, `require = 0`) with search results while the query is not blank.

- Results are Iris' **own** option widgets gathered from every `OptionMenuElementScreen` (main screen
  plus `subScreens`), so a click changes the setting exactly as in its menu and still waits for
  Apply/Done. Rows are grouped under the menu each one lives in, capped at 80.
- Matching: every word must hit the option's name, its id (`COLORED_LIGHTING`), its description or its
  menu name - substring first, else letters in order (`clrlight`). A grey inline completion suggests the
  best prefix match; Esc clears the query before it closes the screen.
- One screen is open at a time, so the query lives in a static (`IrisSettingsSearch.query`) and is reset
  in the screen's constructor `TAIL`. The search box is only added while the settings (not the pack
  list) are open, i.e. `optionMenuOpen`.
- Iris types are compile-only (`iris_version`) and appear both in the mixins and in `IrisSettingsSearch`/
  `IrisSearchList`; both mixins are `remap = false` and `require = 0`, so an Iris update drops the
  feature instead of crashing. Toggle: `irisSettingsSearch`. Client section.

### TrashSlot on slotless menus (`mixin/TrashSlotGuiHandlerMixin`)

Waystones' settings screens are `AbstractContainerScreen`s over a menu with no slots. TrashSlot still
draws its slot there, and GuiTween's `renderSlot` hook then calls `menu.getSlot(index)` on the empty
list and crashes. `TrashSlotGuiHandlerMixin` `@Inject`s `TrashSlotGuiHandler.onScreenDrawn` at `HEAD`
(cancellable, by string target, `require = 0`) and skips drawing when the open container menu has no
slots - a screen with no slots has nothing to trash. No config: it is three lines of crash guard, not a
feature. Client.

### Functional Storage drawer display culling (`client/compat/DrawerDisplayCulling`, `mixin/FunctionalStorageDrawerCullingMixin`, `mixin/FunctionalStorageFluidDrawerCullingMixin`)

Sodium's `SodiumWorldRenderer#renderBlockEntities` iterates block entities per visible 16x16x16 chunk
section without NeoForge's per-block-entity frustum check (`ClientHooks#isBlockEntityRendererVisible`),
so drawers behind the camera in the player's own or a grazing section still run full `BaseDrawerRenderer`
/ `FluidDrawerRenderer` work (items, counts, upgrades, fluids — 35.7% of render thread in spark profile
`tlFuOaltD0`). Both mixins `@Inject` at `HEAD` of the typed `render(...)` methods (by string target,
`remap = false`, `@Coerce BlockEntity`, `require = 0`, no Functional Storage compile dep) and skip when
`DrawerDisplayCulling.shouldSkip(tile)` returns true:

- **Frustum**: reuses `LevelRenderer#getFrustum()` (the active camera's un-shifted `cullingFrustum` or
  debug `capturedFrustum`) against the drawer block box padded by `0.125` on all sides (covering the
  `-0.03125` front offset and protruding 3D item/upgrade models).
- **Conservative backface**: resolves the drawer's outward display normal from `tile.getBlockState()`
  (`Drawer.FACING_HORIZONTAL_CUSTOM` `"subfacing"`, covering all 6 directions including custom `UP`/`DOWN`,
  else `RotatableBlock.FACING_HORIZONTAL`, else `ControllableDrawerTile#getFacingDirection()` via cached
  `MethodHandle`, fail-open if unknown) and skips only when the active camera (`getMainCamera().getPosition()`)
  is at least `0.125` blocks behind the block's center plane (`0.625` blocks behind the front face plane)
  along `-facing`.
- **Guards**: skips culling (fails open) for non-world renders (`tile.getLevel() != mc.level`: GUI/ISTER,
  Ponder, Create contraptions), Fox's Tweaks holograms (`HologramRenderer.isRenderingBlockEntity()`), and
  Iris shadow pass (`IrisShadowPass.active()`). Drawer block models, collision, and interactions are untouched.
- Against Functional Storage 1.21.1-1.5.8 + Sodium 0.8.13. Client section. Toggle: `drawerDisplayCulling`
  (`performance` section). Dev check: `build.bat runDrawerCullingCheck` (run on rig; `run-drawer-cull/`,
  needs `functionalstorage`, `titanium`, `sodium` in `mods/`).

### Distant Horizons streaks and quarry walls (`mixin/Dh{ColumnReduce,CaveCull,FlowDirection}Mixin`, `client/compat/DistantHorizons{Columns,Caves}`)

Against DH 3.4.1, string targets with `require = 0`, one toggle: `distantHorizonsNoStreaks`. The stored LOD data is
correct in both cases, so refreshing does nothing: both happen when DH turns data into what it draws.

- **Streaks.** DH caps layers per column (`verticalQuality`: MEDIUM is 6, 4 from detail level 3) and
  `RenderDataPointReducingList.reduce` fits a column under the cap. Plants drawn as models and water block its merges of
  touching layers, and its later steps then stretch a layer across any air gap: floating islands get pillars to the
  ground. In columns over the cap with a gap over 16 blocks, the mixin replaces all of `reduce` (from 1.142.1 at HEAD,
  so DH's merge steps cannot join a roof and floor either): hide model layers, close gaps of at most 8 blocks,
  otherwise drop the thinnest layer. Ordinary terrain stays with DH. A cap of 1 (height map mode) is left alone.
  `DhRefreshCheck` asserts it. A tracer logs (first 20 per session, `WARN`) any reduced column, ours or DH's, with a
  layer spanning a former gap over 16 blocks: `DH streak made by <ours|dh> reduction ...`, with the layers before and
  after. Ask for those lines before guessing at a new streak report.
- **Room repro.** `build.bat runDhRoomShot` on rig (game dir `run-dh-room/`, gitignored: DH in `mods/`, real `.mca`
  region files from the affected world in `region-src/`, copied into a fresh flat world before any of their chunks
  load). Stands at `-Dfoxstweaks.dhRoom.pos=x,y,z,yaw,pitch` on Medium and screenshots the LODs with the fix on, off
  and on again; the report counts how often the fix ran. DH Turbo needs `-Pneo_version=21.1.268` (it requires
  NeoForge 21.1.253+). Offline, real LOD columns can be read from the client's
  `Distant_Horizons_server_data/<server>/<dim>/DistantHorizons.sqlite` (`FullData` table, `Data`/`Mapping` blobs in
  DH's own format: decode them with DH's private `FullDataSourceV2DTO#readBlobToDataSourceDataArrayV2` by
  reflection, compression mode 4 is Z_STD_BLOCK).
- **Quarry and cavern walls.** DH's cave culling fills everything with sky light 0 below y 60 from the block above, so a
  dug-out space turns into walls. The mixin reports sky light 1 for an unlit point whose see-through run (air and other
  non-solid blocks, lit or not) is taller than 16 blocks. Counting only the unlit part was wrong: DH stretches the last
  block it drew (the roof) down to the culled point, skipping lit air, so a big roofed room whose upper air catches a
  little sky light got roof-to-floor pillars wherever its bottom dark layer was 16 blocks or less (fixed in 1.142.0).
- **DH crash the first fix exposes.** `ColumnRenderBufferBuilder.makeLodRenderData` indexes `textures[6 + direction]`
  for flowing water on an array of 8, so directions 2 and 3 throw and the whole section fails to draw: stale data shows
  as raised strips. Reshaped water columns reach it. The redirect returns no flow direction for those two (drawn still).
  Check: no `adjacent data, Error` lines in `latest.log`.

### Distant Horizons refresh (`client/DhRefreshQueue`)

On a remote server without DH, the client builds LODs itself and only rebuilds a chunk when it loads or the player
clicks a block in it (`NeoforgeClientProxy`; DH has no block-update hook). `mixin/LevelChunkDhRefreshMixin` notes
every client `setBlockState` that changes the block (not just its properties), `DhRefreshQueue` debounces per chunk
(2 s quiet, or 10 s while it keeps changing, or at chunk unload), and `client/compat/DistantHorizonsRefresh` (the only
class importing DH) submits it with `DhApi.Delayed.terrainRepo.overwriteChunkDataAsync`. Singleplayer is skipped: DH
follows the integrated server there. `/foxstweaks dh refresh [radius]` (client command) queues every loaded chunk in
range, nearest first, ignoring the toggle; being forced too, it repairs areas that were already stale.

DH still drops an update whose chunk hash is unchanged, and `getBlockBiomeHashCode` samples only every second block
or fewer plus each column's top, so `mixin/DhUnchangedChunkMixin` overrides that comparison for submitted chunks. It
targets DH internals by string with `require = 0`: after a DH update, rerun the check. Toggle:
`distantHorizonsRefresh`. Against DH 3.4.1.

**Check** (needs a remote server, so two processes): `build.bat runDhRefreshServer` headless on FOX (game dir
`run-dh-server/`: `eula.txt`, `online-mode=false`, `server-port=25599`, `level-type=flat`, `Dev` in `ops.json` as the
offline UUID `380df991-f603-344c-a090-369bad2a924a`, no DH), then `build.bat runDhRefreshCheck` on rig with the DH jar
in `run-dh/mods`, `run-on-rig.ps1 -ExcludeDirs run-dh-server` and `ssh -N -R 25599:127.0.0.1:25599 rig`. Report:
`run-dh/foxstweaks-dh-check.txt`. Stop the server and the ssh tunnel afterwards.

### Ad Astra radio end of stream (`mixin/AdAstraRadioEofMixin`)

Ad Astra's `RadioStream` download loop never checks for end of stream (1.16.26): a dead station (404/403 pages sent
chunked, so its Content-Length check passes them) spins one core allocating 8 KB buffers, about 21 GB/s, and if the
stream ends before the 64 KB pre-buffer fills, the constructor never returns. The redirect marks the stream `closed`
when a read returns 0, which the loop and the constructor already handle. It must not throw: `close()` joins that
future on the sound thread. Test with sound on: at master volume 0 Minecraft never opens the stream.

### JEI memory (`client/compat/JeiStackSharing`, `mixin/MineColoniesRecipeStacksMixin`, `mixin/JeiTypedStackCacheAccessor`)

Against JEI 19.70.0.469 and MineColonies 1.1.1411 in ATM10, `jeiMemoryFix` toggles both:

- MineColonies' `GenericRecipe` copies every ingredient stack per recipe (1.56M stacks, about 250 MB). The mixin swaps
  in shared stacks and lists after construction, on the client thread only. Lists become unchangeable; MineColonies'
  and JEI's readers copy before editing.
- JEI's `TypedItemStack.CACHE` expires entries after 1 s but Guava evicts only on use: 330k stacks stayed after
  loading. `cleanUp()` every 100 ticks drops them.

Measured: ItemStacks 4.04M to 2.14M, heap after GC about 7.1 GB against 7.4 GB (the first run on a fresh copy reads
high, discard it). All 179,976 MineColonies recipe lists match with the fix off; the only change is which of two equal
potion holders (NeoForge `DeferredHolder` or registry `Reference`) 563 of them carry. Largest holders left: ModernFix's ingredient soft references
(reclaimable), JEI's `AnvilRecipe` outputs, Sophisticated Core's `CraftingDisplaySpec`, Just Enough Stuff's loot.

Existing JEI mods tried on the same pack (2026-12-14): JEIOptimizer 1.2.2 faster load, no memory change; Just Enough
Freezes 2.4 drops most anvil recipes; Just Enough Threads 0.15.0 and JEI/EMI Optimizations 1.0.5 load JEI off-thread,
which C2ME rejects (broken categories, or no JEI at all); LazyRAM 1.0.1 crashes next to FerriteCore.
