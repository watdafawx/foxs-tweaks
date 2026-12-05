# TACZ tweaks

Scope: ammo box reset, attachment tooltip numbers, model fast path. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### TACZ ammo box reset (`tacz/AmmoBoxResetHandler`)

TACZ's ammo box (`IAmmoBox`/`AmmoBoxItemDataAccessor`, a real public TACZ API - unlike everything else
TACZ-related in this mod, which pokes private classes) locks to whichever ammo `setAmmoId` was last
called with (right-clicking it on a stack of that ammo) and offers no way to change it afterwards.
`AmmoBoxItem` has no `use()` override, so right-clicking it in the air currently does nothing at all -
free real estate. Sneak + right-click claims that gesture and removes the `AmmoId`/`AmmoCount` NBT keys
from the stack's `CUSTOM_DATA` component, which is exactly what an unset box looks like
(`getAmmoId`'s default falls back to `DefaultAssets.EMPTY_AMMO_ID` when the tag is absent).

Deliberately **not** using the real `IAmmoBox` API or a compile dependency: TACZ has no confirmed
Modrinth NeoForge/1.21.1 coordinate to point `compileOnly` at (its Modrinth listing only has Forge/1.20.x
builds), so this reaches TACZ by the ammo box item's runtime class name
(`com.tacz.guns.item.AmmoBoxItem`) and hardcodes the two NBT tag key strings (`AmmoId`, `AmmoCount`,
verified via `javap` against TACZ 1.1.8-hotfix-r6) instead - plain vanilla `DataComponents`/`CustomData`,
no TACZ type at compile time or runtime. No mixin needed either, since nothing is intercepted - this is
a normal event listener. Toggle: `ammoBoxReset`.

### TACZ attachment tooltip numbers (`mixin/TaczAttachmentTooltipMixin`)

TACZ's attachment tooltip lists which stats an attachment changes ("+ ADS Time") but not by how much. Each
modifier type's `JsonProperty.initComponents()` adds `tooltip.tacz.attachment.<stat>.increase|decrease`
lines once, and `ClientAttachmentItemTooltip` reads them via `JsonProperty.getComponents()`. The mixin hooks
`getComponents` (RETURN) and returns a per-instance cached copy with the numbers appended: it matches each
line's translation key, picks that stat's `Modifier` out of `getValue()` (the value itself; `Pair` left/right
for recoil pitch/yaw and sound distance; the `InaccuracyType` map entry; or a `MoveSpeed` getter) and prints
addend in the refit screen's unit (s, kg, m, m/s, rpm, % for armor ignore), `percent` and `multiplier` as a
% change, and "scripted" when a `function` is set. TACZ types are reached only by reflection (`Pair` is
fastutil's), so no TACZ compile dependency; anything it can't read is left unchanged. Against TACZ
1.1.8-hotfix-r6; re-check the modifier classes' keys and value shapes on update. Client section. Toggle:
`taczAttachmentTooltipNumbers`.

### TACZ model fast path (`mixin/TaczBedrockCubeMixin`, `client/compat/TaczBedrockQuads`)

Ported from our TACZ fork (`watdafawx/TACZ-1.21.1`, branch `perf`) so the pack can run upstream TACZ. TACZ draws
every model cube through `BedrockCubeBox`/`BedrockCubePerFace#compile` each frame: a `Vector3f` per quad, a
`Vector4f` per vertex, and all six sides even when a side has zero area (empty per-face UV, flat side of a
zero-thickness cube) - about 25% of the default gun pack's quads. The mixin (both classes, by name) reads the
private `polygons` field reflectively once at constructor TAIL, keeps the non-zero-area quads as a flat
`float[]` (`@Unique foxstweaks$quads`) and replaces `compile` (HEAD, cancel) with an allocation-free loop. Null
copy = TACZ's own `compile` runs (toggle off at load, or the shape didn't match: one warn, then off for all
cubes). TACZ builds models on its `ClientAssetLoadDispatcher` worker pool, hence the volatile publication of the
cached reflection fields. Toggle `taczFastModelRender`, read when a model is built (F3+T to apply).

**Verify with `build.bat runTaczCheck`** (game dir `run-tacz/`, gitignored): put the upstream TACZ jar in
`run-tacz/mods` and set `EnableLazyClientAssetLoad = false` in `run-tacz/config/tacz-client.toml` (otherwise gun
models are built on first draw and the check sees only ~200 cubes). `client/dev/TaczModelCheck` (dev only,
system property `foxstweaks.taczCheck`) builds every gun display plus a few hand-made box-UV cubes, draws each
cube both ways under a rotated, non-uniformly scaled pose, and requires the fast path's quads to be TACZ's in
order (positions/normals to 1e-5 relative, colour/uv/light exact) with every skipped quad zero-area on screen.
Report: `run-tacz/foxstweaks-tacz-check.txt`. Against TACZ 1.1.8-hotfix-r7: 62,513 cubes, 375,078 → 280,880
quads, draw loop ~2x faster; a swapped normal-matrix term fails parity on ~49k cubes.
