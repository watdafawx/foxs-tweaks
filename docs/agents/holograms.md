# Holograms: core

Scope: spec, renderer, effects, parts, structures, timeline, assets, video, images, entity life. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Holograms (`hologram/*`, `client/Hologram{Client,Renderer,Screen}`)

A hologram is a block drawn in world as decoration: no collision, no light, no block entity, no tick, nothing
to break. That is not a special case - it is the whole design. `HologramSpec` is one saved row, `HologramData`
is a per-dimension `SavedData`, and `HologramRenderer` draws it with a single `BlockRenderDispatcher#renderSingleBlock`
call. An idle hologram costs nothing; a visible one costs one model draw.

**Render stage split (`HologramSplit`).** Holograms used to draw after the translucent chunk pass, so glass, stained
glass, ice and water had already written depth and a hologram behind them vanished. The traversal now runs once at
`AFTER_BLOCK_ENTITIES` (before the translucent pass) and `HologramSplit.Router` is the `MultiBufferSource` every layer
draws into:

- **Early** (drawn at once, so vanilla glass and water blend over it): render types on an allow-list by name -
  `solid`, `cutout`, `cutout_mipped`, `entity_solid`, `entity_cutout`, `entity_cutout_no_cull`,
  `entity_cutout_no_cull_z_offset`, `entity_smooth_cutout`, `armor_cutout_no_cull`. The name is parsed once from
  `RenderType#toString` and cached per type.
- **Late** (alpha-blended, drawn at `AFTER_TRANSLUCENT_BLOCKS` as before): everything else, so translucent block
  faces, glass-block holograms, FX, particles, images, PIXEL and any unknown modded type. A render type is one unit
  and is never split: one that is both opaque and blended, or whose name is not on the list, counts as blended and
  draws late, which is exactly what happened before the split. Late geometry goes into own per-type builders (a shared
  buffer source would draw as soon as the type changes), drawn in first-use order, sorted for `sortOnUpload` types.
  Cached VBO draws (`HologramStructureMesh`, `HologramModels`) that are not early are queued with a copy of the
  modelview matrix and drawn first in the late stage. The pose is camera-relative and the modelview is the same across
  the level pass, so the deferred data stays valid.
- **TEXT layers are forced fully early** (`HologramSplit.forceEarly`): `HologramTextRenderer.flush` ends the shared
  buffer between board, bulbs, text and flicker, so splitting it would reorder them. Consequence: a text sign's glow
  draws early, so glass blends over the glow too.
- Outline and path overlays, WaterMedia URL images and anything drawn into the shared `buffer` stay early.
- **Iris:** shader packs already draw holograms at `AFTER_BLOCK_ENTITIES` into the pack's own targets, so Iris keeps the
  old single-stage path (no split, no queue). The shadow-pass early return is unchanged.
- Screen effects (`AFTER_LEVEL`), fake light, crop clipping and the depth copies are untouched.
- No holograms: `flushLate` is one boolean test. Late builders idle for 120 frames are freed once there are over 48.
- Dev switch: `-Dfoxstweaks.hologram.lateStage=true` (`HologramRenderer.forceLateStage`) restores the old
  single late stage, for baseline comparisons.
- Check: `build.bat runHologramGlassCheck` (run on rig; `run-hologram-glass/`; drop Sodium / Iris jars into `mods/` and
  shader packs into `shaderpacks/` for the other setups, every pack zip is tried). Report
  `foxstweaks-hologram-glass-check.txt`, screenshots `glass-<setup>-<obstacle>-...png`. Water animates, so it compares
  mean colour over masks, not pixels. The dark sign board under blue water is not asserted (see the screenshot).
- **Limits:** FX, images, PIXEL, translucent block faces and glass-block holograms are still hidden behind stained glass,
  ice and water in vanilla/Sodium (they rely on blending order; moving them early would break their own blending).
  Clear glass panes have transparent texels that write no depth, so even the old stage showed holograms through them.

**Everything is server-authoritative and nothing in the world exists to click.** `HologramPick` ray-tests the
player's eye/look against the stored `AABB`s, and both sides run it: the server to decide what a right-click did,
the client to draw the outline. That is why there is no marker entity (unlike the Mob & Chunk Loader's armor
stand) and no client-sent id the server has to trust.

**The state picker is generic, and that is the point.** `HologramStates` turns a block name plus
property/value pairs back into a `BlockState` and lists its properties one at a time. Never enumerate
`BlockState`s: redstone wire has 1296 of them and glow lichen 1024. AE2's controller is the shape this was
built for - `state` (`offline`/`online`/`conflicted`) x `type` (`block`/`column_x|y|z`/`inside_a|b`), a plain
multipart model, with the pulsing lights baked into `controller_lights.png.mcmeta`. Its animation therefore
runs anywhere the model is drawn, with no AE2 code and no block entity renderer. Verified against AE2 19.2.18.

**Not covered (next phase):** block entity renderers. `HologramScreen` filters the picker to
`RenderShape.MODEL` blocks, so chests/signs/ber-only blocks are simply absent rather than drawing nothing.
A BE tier needs a fake `ClientLevel`, `BlockEntityType#create(pos, state)` and manual ticking; treat it as
risky and keep it behind its own toggle.

**Live preview, no packet per click.** The open editor pushes its edited copy through
`HologramClient#setPreview`, which the world renderer substitutes for the saved row by id. `Done` sends
`HologramActionPayload` (registrar `"1"`, `optional()`), `Delete` sends the same payload with `DELETE`, and
closing with Esc drops the preview. The client is never trusted for identity: the server rebuilds the spec
from the stored row and only takes the presentation fields.

**The editor is two small edge panels, and the middle of the screen is deliberately empty.** One window
wide enough for a block grid plus every control covered half the screen at a normal GUI scale, which
defeats the point of editing something you are looking at. So: block grid + its blockstate properties on the
left, values on the right (`Look` / `Motion` / `Display` tabs), and the hologram visible between them. Both
panel widths and the grid's column count come from the screen width (`HologramScreen#init`), and the dev
check asserts the gap stays >= 90px, because a layout that only fits one GUI scale is a bug waiting for
someone to play at scale 4.

Two more things that are not cosmetic:

- **`renderBackground` is overridden to a light tint on purpose.** Vanilla's screen background blurs the
  world, which makes the live preview unreadable. If a future change reinstates `renderBackground`, the
  editor goes back to being useless. (Drawing into the blur stratum also washes the panel out, since the
  blur is applied at the next flush.)
- **Every numeric row takes the mouse wheel**, and one `Step` multiplier (x1/x2/x5/x10) scales all of them:
  the natural increment differs per field (size 0.25, angles 15 degrees, range 8 blocks), so scrolling must
  be fast when roughing in and fine when fixing. Property rows in the block panel cycle under the wheel too.
  `Display > Preview in front` additionally draws the edited hologram a few blocks in front of the camera
  (`HologramRenderer#drawAnchoredPreview`), for when the real one is behind you or out of view.

**Effects are pose and colour maths, not a shader.** `HologramEffect` is a list of layers (TINT, FLICKER,
TREMOR, WOBBLE, JUMP) and `HologramAnim` is every curve as a pure function of time, kept out of the renderer
so the dev check can assert the maths directly. Deliberate limits, all of them because a real post-process
would need a framebuffer per hologram and would fight every shader pack:

- **No alpha fade.** Most block render types do not blend, so alpha is ignored. `FLICKER` hides whole frames
  instead, and the walk-in animation is geometry (grow + settle), not transparency.
- **TINT is a vertex-colour multiply** (`client/TintedBuffer` wraps the `MultiBufferSource` and scales
  `setColor`). One multiply per vertex, no second pass, no render-type swap.
- **No true distortion/warp.** `WOBBLE` oscillates scale and `TREMOR` jitters rotation; both read as a
  wobbling projection without needing to sample the screen.

**Walk-in reveal is client-side.** `appearRadius` (0 = always visible) plus a fixed 0.6 s grow-in:
`HologramClient#updateAppear` advances a per-hologram progress toward whether any player is inside the
radius, and the renderer scales/raises the hologram by the eased progress. Nothing is sent to the server -
each client animates its own copy, which is the only correct behaviour when different players are near
different holograms.

**Measured cost** (`runHologramCheck`, rig, 1920x1080, 48 holograms all in view at once):
`48 plain 132 us/frame`, `48 with 4 effect layers each 135 us/frame`, `after removal 4 us` - i.e. ~2.7 us of
CPU per visible hologram, and the effect layers are inside the noise. Measure the pass, not the frame: the
frame sat at 8.44 ms in every round because the window is vsynced/GPU-bound, which made whole-frame timing
useless. `HologramRenderer#lastPassNanos` is what the benchmark reads.

**Content parts: one hologram can hold a block, an entity and particles at once.** `HologramPart` is a list on
the spec, and offsets are **fractional blocks** (`float`), unlike the hologram's own `BlockPos` - that is the
whole reason the type exists, because "a zombie standing on a pedestal, with sparks at its feet" cannot be
expressed with three holograms a block apart, and three separate holograms cannot stay in step when they
flicker or grow in. The parent keeps transform, effects and appear radius; a part only says what it is, where
it sits, how big and which way it faces (`HologramPart.MAX_PARTS` = 4).

- **The base block stays special** (`block` + `props`, driven by the block grid). A hologram whose base is
  `minecraft:air` is legal and draws only its parts - that is how you make an entity-only display
  (`/foxstweaks hologram add minecraft:air`, then add an entity part). `HologramStates#blockName` exists for
  that: `nameOf` answers `""` for air, which would make `fromTag` reject the row.
- **Entity parts are real entities that are never added to the level** (`client/HologramEntities`): one cached
  instance per type, `setPos` + a synthetic `tickCount` for idle animation, `setNoGravity`, and
  `EntityRenderDispatcher#prepare` called before `render` because nametag renderers read the camera. No AI, no
  ticking, no collisions, nothing saved. Creating an instance per draw would allocate at frame rate.
- **Particle parts spawn from the client tick, not the render pass** (`HologramClient#emitParticles`): particles
  are stateful, so adding them per frame would multiply the count by the frame rate. Every other tick is 10/s
  per part. Only `SimpleParticleType` entries are offered; block/item particles need an options object the
  editor cannot fill in yet.
- **Editor**: the Parts tab has one "Add" row (wheel picks the entry, right-click changes block/entity/particle,
  click adds) and one row per part (wheel = 0.25-block vertical nudge, click = cycle centre/4 sides, right-click
  = remove). New parts start on top of the base (`offsetY = scale`) because a 2.5x hologram swallows anything
  placed at y=1.

**Batching was measured, not assumed - and it would not pay.** 48 identical blocks cost ~120 us/frame of CPU;
the same 48 with 48 *distinct* models cost ~160-188 us. The difference is more quads per model and more render
types, not model lookup, so batching by state (which can only merge identical states) has nothing to give back.
Per-draw cost is vertex emission: ~2.5 us per visible hologram. What *does* pay is **frustum culling**
(`event.getFrustum().isVisible(spec.box())` before any pose work): 48 holograms behind the player cost ~2 us,
i.e. nothing. The dev check measures all four rounds and fails if the numbers move the wrong way.

**Block entities: the hologram carries data, not just a block id.** Chests, signs, beds, banners, shulker boxes
and most modded machines draw **only** through a `BlockEntityRenderer`, so `renderSingleBlock` gives nothing.
`HologramSpec#data` is a `CompoundTag` captured with `saveWithoutMetadata` from the block the wand was pointed
at, and `client/HologramBlockEntities` turns it back into an instance on the client:

- created via `EntityBlock#newBlockEntity(pos, state)` (not `BlockEntityType#create`, which needs the type id),
- `setLevel(clientLevel)` so renderers that ask for a level work, `loadWithComponents(data, registries)`,
- cached per hologram id and rebuilt when the tag's hash changes,
- ticked by hand through `EntityBlock#getTicker` so chest lids open and machine LEDs blink,
- rendered by calling `BlockEntityRenderer#render` **directly**: the dispatcher's own `render` translates by
  `be pos - camera`, which fights the pose the hologram already built. The renderer expects a pose at the
  block's corner, exactly like a model, so both paths share the same pose.

`Holograms.MAX_DATA_BYTES` (64 KB) caps what is kept: a chest hologram otherwise copies its whole contents
into the world file and syncs them to every client for a decoration. The picker now offers
`ENTITYBLOCK_ANIMATED` blocks, which it previously filtered out entirely.

**Verified**: a chest with diamonds in it round-trips its contents and renders; the same block placed next to
its hologram looks identical. **Not verified**: capability/grid-backed state. AE2's drive captures only
`inv` + `priority` (its LED status is derived at render time from the grid, not saved), so a *powered* drive's
lights reproducing is still open - that needs a networked AE2 setup to settle, and is the per-mod work this
approach cannot avoid. Its casing builds, renders and draws through its own renderer.

**Why a BE hologram ignores size.** Our pose (scale, rotation, offset) reaches a `BlockEntityRenderer` only as
the `PoseStack` it is handed. Anything the renderer draws *through that pose* in `render` scales with the
hologram. Some renderers draw nothing there: they record a position and draw later, in a world-level pass
(`RenderLevelStageEvent`, a post shader) with their own fixed sizes. That deferred part keeps only the
position. Example, Molecular Manipulator's `black_hole` (`CosmicSingularityBlock`): the block's render shape is
`INVISIBLE` with an empty model; `CosmicSingularityRenderer.render` culls at 64 blocks, translates
(0.5, 0.5, 0.5) and calls `CosmicSingularityPostRenderer.enqueue(pose, isWhiteHole, time, distSq)`, which
forwards constant radii (core 0.3, field 1.25). At `AFTER_LEVEL`, `SingularityLensProjection.centerInViewSpace`
transforms only the origin through the pose, so the translation survives and the matrix scale is never read.
That is why the lens follows the hologram's position but never its size. (Its multiblock `SingularityRenderer`
builds its own `localPose(PoseStack, BlockPos, Direction)` from the block pos, so inside a hologram it would be
offset twice.) Nothing on our side can fix that without patching the other mod, which we don't do. Use our own
screen-effect layers instead (`LENS`/`RIPPLE`/`HAZE`, see [Screen effects](hologram-media.md#screen-effect-layers-hologramhologramlens-clienthologramscreenfx)),
which take the full hologram pose. Same test for any mod: if its BE renderer only enqueues a position, its size
cannot follow ours.

**Size limit: 32x.** `HologramSpec.MAX_SCALE` (32) is the one ceiling for root, group, part and timeline `SCALE`
keys; `MIN_ROOT_SCALE` 0.25, `MIN_GROUP_SCALE` 0.1, `MIN_LAYER_SCALE` 0.05 are the floors. Records clamp in their
compact constructors, so older saves (max 8) load unchanged, and a hostile 40 becomes 32. Stretch stays 0.1..8.
Culling: `boxForRoot` scales with the root, and when a timeline keys `SCALE` above 1 the renderer pads the cull
box by `maxBoxSize * (maxKeyedScale - 1)` (`HologramTimelineEval.maxKeyedScale`, cached in
`HologramTimeline.cullScale`).

**When a hologram disappears (`hologram/HologramRange`).** One rule for the renderer, the particle pass and the
Creator tooltip. Distance is measured to the nearest point of the cull box shrunk per axis by `halfExtent / size`
(`size` = root size x largest part size, group included). At 1x or smaller that is the centre, exactly the old rule,
so old saves behave the same; at 32x it is 31/32 of the box, so standing in or next to a giant hologram never hides
it. Holograms on an active path keep the full-box distance. Allowed range = `min(own range, hologramRenderCap)` x
`1 + hologramsRenderDistanceScale * (size - 1)`, capped by `hologramRenderCap` again. Ranges: per-hologram 8..1024
(`HologramSpec.MAX_RENDER_DISTANCE`, was 512), server `hologramsMaxRenderDistance` 16..1024 (default 256), client
`hologramRenderCap` 16..1024 (default 256), client `hologramsRenderDistanceScale` 0..1 (default 0 = off). The editor's
Range slider follows the server cap; its tooltip shows the effective range on this client
(`HologramCreatorScreen#rangeTooltip`). Vanilla's far plane (render distance x 64 blocks) still clips anything
beyond it. Checked in `runHologramLensCheck`: maths asserts, a 32x / range-16 hologram drawn from 3.6 blocks off
its box edge (25 from its centre, which the old rule hid), hidden 60 blocks further, tooltip text.

**Config**: server `hologramsEnabled`, `hologramsMaxPerDimension`, `hologramsMaxRenderDistance`; common
`hologramRenderCap` (a client-side ceiling over every hologram's own range). All four need labels, which the
config-check dev run asserts.

**Dev check**: `build.bat runHologramCheck` (game dir `run-hologram/`; put AE2 + GuideME in `mods/` for the
`ae2:controller` half). `client/dev/HologramCheck` creates a hologram through the real command, opens the real
editor through the real command, asserts the panel gap, the wheel+Step arithmetic, the property cycle, the
effect layers and the appear radius, saves, asserts the server took the change, walks out of and back into the
appear radius, then benchmarks 48 holograms (plain, with four effect layers, and after removal) and writes
the report. Screenshots: editor tabs, effect tab, world views, AE2. Report + screenshots: `run-hologram/`.
The screen exposes `current()`, `currentProperties()`, `devCycleProperty`, `devSetScale`, `devSetSpin`,
`devTab`, `devStepIndex`, `devRowCount`, `devScrollRow`, `devRemoveEffect`, `devGridCols` and `devFreeWidth`.
Screenshots land in `run-hologram/screenshots/`, not the run root.

**Animations (1.41.0).** Layers and groups hold a list of `HologramEffect`s that mixes FX, motion (SPIN, SWAY, BOB, ORBIT,
SLIDE, BREATHE, HEARTBEAT, FLIP, BOUNCE) and entity animations (WALK, ATTACK, HURT, DEATH, SNEAK); each has strength, speed,
axis and phase. `HologramAnim.motion(effects, seconds)` is the pure maths, `HologramEntities.applyAnimations` drives the
entity pose. Legacy `spin`/`hover` fields still render (saves are not migrated; the editor offers a convert button).
Entity age **must** come from the hologram clock for both ticks and partial tick, never the game timer's partial tick,
or idle animation stutters. The editor opens the studio camera framed on the hologram (`HologramCamera.frame`, key F; `clearSpot` picks the first collision-free spot with a clear ray to the hologram from a fan of angles/heights, pulls in before walls down to 1.5 blocks, else the player's eye; checked by the corridor/shaft steps of `runHologramSimpleCheck`);
chat opens through `HologramChatScreen`, which restores the same editor instance. `runHologramCheck` covers the editor UI
(`devClick` presses real buttons) and frame smoothness (`HologramRenderer.lastEntityTicks`).

**Triggers (1.42.0).** `HologramEffect.trigger()` (`Trigger`: ALWAYS, DAY, NIGHT, RAIN, THUNDER, JUKEBOX, MUSIC, MOB_DIED; NBT key
`when`, only written when not ALWAYS). `client/HologramTriggers.resolve(effects, spec, seconds)` turns an effect list into what to
draw now: strength scaled by an eased gate, dropped when the gate is shut, returns the same list when nothing has a trigger. It is
called wherever effects are read (renderer groups/layers/entity anims, particle emitter). State is per effect instance (identity), so
pasted copies that share an instance share state. A SPIN keeps its own clock (gate-time) so it holds its angle while shut. Jukebox
follows `SoundSource.RECORDS` sounds (the client block entity does not carry the disc), music follows `SoundSource.MUSIC`, both via
`PlaySoundEvent` and pruned by `SoundManager.isActive`; deaths are scanned from `deathTime` only while a MOB_DIED effect is drawn.
The rig has no audio device, so the check injects the record with `HologramTriggers.devRecord`.

**Create contraptions:** `compat/CreateHologramCompat` captures holograms touching a contraption on assembly and bakes them back on disassembly. `compat/ContraptionHomes` (SavedData) remembers, per hologram, the contraption block it rode on, so the next assembly of that block takes it back even when it floats away from the blocks or was attached by hand (trains reassembled at a station). Dev check `build.bat runCreateHologramCheck` (Create jar in `run-create/mods`) reassembles a bearing; a real train is not covered.

**Structures**: `HologramLayer.Kind.STRUCTURE`; the data is `HologramStructure` (palette of block states + index array +
per-position BE tags), saved under `structure` instead of `blockEntity`, and the layer id is its display name
("Structure WxHxD"), not a registry id. Server config `hologramStructureMaxDimension`/`MaxBlocks`/`MaxBytes`
(32 / 4096 / 256 KB), enforced on grab **and** on every editor/web save. `client/HologramStructureMesh` caches
neighbour-culled VBOs per render type, rebuilt on content or light change, freed on removal and resource reload; SCANLINE
and GRADIENT need per-vertex colour and fall back to uncached emission. `-Dfoxstweaks.hologram.uncachedStructure=true`
forces the naive path for comparison (16³ mixed: ~100 µs cached vs ~2,700 µs). Dev check
`runHologramStructureCheck` (`run-hologram-structure/`). Not verified: shader packs, modded BE models.

**Fluids** (1.44.0). Fluids never go through block models, so they compile separately into the same per-render-type
VBOs: `BlockRenderDispatcher#renderLiquid` over `StructureBlockGetter` (outside the structure is air, biome tint from
the hologram's `anchorPos`, which is part of the cache key), with `TranslatingFluidConsumer` undoing
`LiquidBlockRenderer`'s section-relative `(pos & 15)` coordinates. Water goes to `RenderType.translucent()`, lava to
`solid()`, so atlas animation runs without rebuilds. Translucent VBOs keep `MeshData.SortState` and re-upload only the
index buffer when the camera moves more than 0.5 blocks in structure space. The uncached path (SCANLINE/GRADIENT,
forced) and standalone BLOCK layers emit through `PoseFluidConsumer` into `RenderTypeHelper.getEntityRenderType(..., false)`
(writing `OverlayTexture.NO_OVERLAY`), so `TintedBuffer` multiplies biome tint by the hologram FX. A waterlogged block's
water spreads into air, so test scenes must wall it in. `runHologramStructureCheck` compares a 9x5x5 water/lava/kelp/
waterlogged scene against the real build (99% water / 98% lava pixel overlap) and benchmarks a half-water 16³ (~65 µs,
0 rebuilds). Not verified: shader packs on fluids, modded fluid renderers, fluid faces at the structure boundary.

**The old editors are gone (1.82.0).** The Studio (`HologramScreen` as a screen of its own), the Advanced Creator and the
browser Web companion (`client/web/*`, `web/`, protocol doc) were removed once the simple Creator had every feature
they had. `HologramScreen` stays as the Creator's state object (undo, preview, network, gizmo, camera) and is never
shown. Do not add an editor path that is not in `HologramCreatorScreen`.

**Edit sessions** (`hologram/HologramEditSessions`). The save/delete/preview distance gate in `HologramNetwork.handle` is
`BASE_LIMIT` (`REACH + 8` = 14) with no session, and `max(BASE_LIMIT, ServerConfig.hologramsEditRange())` while the
player has that hologram id open in that dimension. A session starts in `openEditor` or on the first PREVIEW from within
`BASE_LIMIT`; it ends on SAVE, DELETE and CANCEL (a refused SAVE or DELETE too, since the client closes the editor
anyway), on logout, dimension change, server stop, and after `IDLE_TICKS` (10 min) with no accepted packet. A new editor
path must call `openEditor`, or the player is held to 14 blocks again. A refused non-PREVIEW save sends a chat line.

**Timeline (1.44.0).** `HologramSpec.timeline` (`hologram/HologramTimeline`, NBT key `timeline`) holds tracks that target
ROOT, a group id or a layer **uid** (`HologramLayer.uid`, `[A-Za-z0-9_-]{1,24}`; the spec gives missing or repeated uids a
fresh `lN`). Effect tracks address an effect by index; `HologramCreatorScreen#tlEffectMap` shifts them on reorder and delete. A key's easing
shapes the segment that leaves it; CUBIC is CSS cubic-bezier (x clamped 0..1, y -2..3). `HologramTimelineEval` is pure and
allocation-free per frame; it binds track slots once per spec instance (cached on the timeline object, not part of
equality), and the renderer reads keyed values as *replacements* for the static base, then adds `HologramAnim.motion` on
top. Do not fold motion into the timeline or the reverse. The clock is `client/HologramTimelinePlayer`: game time, frozen
by the editor Pause, restarted by the start trigger; the strip's playhead (`setPlayhead`) overrides it for the edited
hologram only and is never saved. Caps (`hologramTimelineMaxTracks`/`MaxKeys`) are enforced in
`HologramNetwork.timelineProblem` (every save path). Registrar "4".

**Assets** (`hologram/asset/*`, `client/asset/HologramAssets`, details in `hologram/asset/README.md`). Stored as
`<world>/foxstweaks/assets/index.json` plus immutable `blobs/<sha256>`; a blob is a canonical FTAS bundle (PNG frames +
millisecond delays), so the hash dedupes. PNG/JPEG/GIF uploads are validated (magic, dimensions before decode, pixel and
frame budgets), downscaled and re-encoded on the server. `foxstweaks:asset` payload (own optional registrar "2"):
30,000-byte sequenced chunks (serverbound packets are capped at 32 KB), lazy downloads, one upload per player per second,
40 packets/s, 30 s expiry. File system errors are logged and sent to the client only as "Asset storage error" (their
message carries absolute server paths). `Holograms` retains/releases assets on save and removal; release never deletes.
Client: hash-verified 200 MiB disk LRU, 32 MiB compressed in RAM, `HologramAssets.texture(hash, seconds)` returns null
while loading and reuses one `DynamicTexture` per asset. JPEG frames (every converted video) decode through LWJGL's `STBImage`, never
ImageIO: ImageIO's JPEG reader failed in a real pack with an `Error` that left the frame blank and the thumbnail
unanswered, while working in dev runs (1.46.1). `runHologramImageCheck` asserts the JPEG bundle's thumbnail and texture. SERVER section `assets`. Dev check `runHologramAssetCheck`
(`run-hologram-asset/`). Not verified: non-op multiplayer, cache eviction under stress; ImageIO normalisation runs on the
server thread and can stall an upload tick.

**Video conversion** (`media/*`, plain Java, no Minecraft classes except `MediaConfig`, so `build.bat mediaSelfTest` runs
it in a bare JVM against a real ffmpeg). `FfmpegLocator`: `mediaFfmpegPath` (exe, folder or bare name), then PATH, then
common install folders; a candidate counts only after `ffmpeg -version` answers within 5 s, and the answer is cached.
`VideoConverter.convert` sniffs the container (mp4, EBML, GIF, AVI), runs ffmpeg from an argument list (never a shell)
with optional `-ss` before `-i` (clamped `VideoConverter.Trim`), `-t`, `fps`, `scale` and `-frames:v` caps, polls the temp folder for the byte cap (`-fs` caps each image2 file, not
the total), kills the process tree on timeout, and moves frames out only on full success. One conversion at a time, queue
of 4. Server section `media` (`mediaFfmpegEnabled`, `mediaFfmpegPath`, `mediaConvertTimeoutSeconds`). Only mp4 is
exercised by the self test (including `-ss`/`-t` middle-window trim on a color-band clip and hostile trim clamping); rotation metadata is untested.

**Image layers (1.44.0).** `HologramLayer.Kind.IMAGE`: the id is the asset's hash, and the settings are string props
parsed and clamped by `hologram/HologramImage` (`w`, `h` where 0 keeps the aspect ratio, `billboard` FIXED/FACE/FACE_Y,
`sides`, `play`, `speed`, `start`); the layer's `fullbright` flag means emissive. `HologramRenderer` draws one textured
quad per layer from `HologramAssets.texture(hash, t)`, with `t` from the timeline's clip time when there is a timeline
(`mediaClock`), so the timeline playhead scrubs animations. Every save path runs `HologramNetwork.imageProblem` (every hash in
the library, at most `hologramImageMaxLayers`). Uploads must be a second apart (server rate limit). Dev check `build.bat runHologramImageCheck`
(`run-hologram-image/`): PNG, GIF and frame-bundle uploads through the in-game asset channel (`HologramAssets.uploadBytes`),
library listing, thumbnails and delete (refused while used unless forced), the Creator's *Change picture*, NBT round trip, screenshots at two times (GIF changes, PNG does not), billboard after a camera
move, timeline scale, caps, 48-hologram benchmark (~5.9 µs each). The mp4 step is skipped when rig has no ffmpeg. Not
verified: non-op uploads, shader packs, dedicated servers.

**Entity life (1.44.0).** `client/HologramEntityLife` samples animation fields without calling `tick()` or `aiStep()`:
walk/run from the hologram clock, FLY/SWIM set ground/water/swimming flags and wing/tail/tentacle fields, and public
`AnimationState` fields (idle, fly, roar, sniff, croak, roll-up, sit) are restarted at the clock-derived age. Entity
instances are per owner and layer, never shared (shared instances made one layer's pose leak into another). Interpolation
endpoints (`xo`, `oFlap`, `...O`) must come from the clock too, or backward seeks and tick boundaries jump; reset the
axolotl's model history before sampling. `offered(id)` decides which mob-specific choices the editors show. The access
transformer widens the fields it writes. Dev check `runHologramEntityAnimCheck` (`run-hologram-entity-anim/`) verifies
real model poses, backward seeks, tick boundaries and instance isolation; the mob matrix is in
`docs/hologram-entity-animations.md`. Not verified: GeckoLib/AzureLib mobs.

**Part cropping (`hologram/HologramCrop`, `client/HologramCropClipper`, `client/HologramCropMesh`, `client/ClippingBuffer`).**
Every geometry layer (`BLOCK`, `STRUCTURE`, `MODEL`, `ENTITY`, `ITEM`) and 2D flat layer (`IMAGE`, `TEXT`) carries an
optional `HologramCrop` on `HologramLayer.crop` (NBT `crop`, omitted when default `NONE` so old saves and uncropped parts
stay unchanged): `enabled`, `minX/maxX`, `minY/maxY`, `minZ/maxZ` in `0..1` of the part's local bounds (so it follows
rotation, scale, stretch, spin and animations), plus `cap` (optional cut-face fill for `BLOCK` layers). Clipping is pure
CPU Sutherland-Hodgman against only the active planes (`min > 0` or `max < 1`), emitting through ordinary `RenderType`s
so Sodium, Iris shader packs and `TintedBuffer` FX work unchanged:
- `BLOCK` models clip once into `HologramCropMesh` (cached per part, invalidated on state/modelData/crop change or reload,
  zero per-frame allocations; optional `cap` slices `state.getShape` AABBs with each face's sprite and tint).
- `STRUCTURE` clips into its compiled per-render-type VBOs (`HologramStructureMesh`, crop in the cache key).
- `MODEL` clips triangles in model space (skipping the shared uncropped VBO).
- `IMAGE` (and WaterMedia URLs) crops its quad and UVs analytically in 2D (`X`/`Y`).
- `BLOCK` BEs/fluids/customStretch, `STRUCTURE` uncached/BEs, `ENTITY`, `ITEM` and `TEXT` stream through `ClippingBuffer`
  (zero-alloc reusable `MultiBufferSource`, inverse-pose local plane test, affine world-coord lerp, flushed in `finally`
  and before `HologramTextRenderer#flush`).
- Static on `HologramLayer` (not timeline-keyframed, as `HologramTimeline.Prop` is a fixed enum; follows all timeline
  transforms and animations). Not supported on `PARTICLE`, `FX`, `CIRCLE`, `PIXEL` or screen effects.
- Dev check: `build.bat runHologramCropCheck` (`run-hologram-crop/`); also `runHologramCropIrisCheck` (per shader pack, thresholds scaled to the pack baseline; packs add a floor reflection of the block, so the bottom-half allowance is looser there) and `runHologramCropSodiumCheck`. All PASS. See [Iris/Sodium coverage](hologram-media.md).
