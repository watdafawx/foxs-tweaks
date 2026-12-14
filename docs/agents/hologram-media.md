# Holograms: generated, music, 3D model layers

Scope: HologramProcedural, HologramPixel, client/audio/*, hologram/model/*. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Generated layers (`client/HologramProcedural`, `client/HologramPixel`)

Three layer kinds that need no upload and store only an id plus string props (so they work on any server):

- **FX** (`HologramProcedural.particle`): pure function of time and a seeded hash, drawn as glow billboards
  (`entityTranslucentEmissive`). Styles vortex, fountain, helix, galaxy, burst, rain, orb. Props count, radius, height,
  size, speed, seed, color, color2.
- **CIRCLE**: three counter-rotating Java2D-painted textures (rings, ticks, spikes, star polygons, runes, nodes), cached
  per style and colour. Styles seal, arcane, sun, clock.
- **PIXEL** (`HologramPixel`): plays a baked PixelFX sheet (`assets/foxstweaks/pixelfx/<name>.png` + `.json` with
  `w h n ms cols`) as a camera-facing billboard. Props size (height in blocks), speed, hue (15 degree steps, recoloured on the
  CPU at load and cached, 12 sheets max), glow. PixelFX is MIT (Patch, Hugo Duprez): `PIXELFX-LICENSE.txt` and
  `PIXELFX-NOTICE.md` must stay in that folder. **Render type must be `entityTranslucent`, not the emissive one**: under
  Iris the emissive type washes every sprite to white. `clean()` drops dark, not-quite-opaque pixels: PixelFX bakes its
  shadow pool into the colour layer and it shows as a black blob at night.
- **Adding an effect**: in a PixelFX clone run `node tools/render.mjs <id> --sheet --no-actor --bg none --out DIR`, write
  the small `.json` (cell w/h from `frames[0].frame`, `n` frame count, `ms` = `duration`, `cols` = image width / cell w),
  and add the name to `HologramPixel.NAMES` and the `pixel` command suggestions. `heal` was left out: it bakes in an actor.
- Creator: header buttons `▦ ✦ ◎`, `renderGeneratedShape` has the chips and sliders. Commands `/foxstweaks hologram pixel|fx|circle`.
- Checked on rig (`runHologramQa`, Iris + Sodium + Complementary Unbound): all seven sheets, hue shift, Creator buttons,
  effect chip and sliders. Not checked: other shader packs, dedicated servers, many pixel layers at once.

### Music-reactive holograms (`client/audio/*`, `hologram/HologramAudioMod`)

**Tap**: mixins on the sound engine feed streamed (`AnalysingAudioStream`) and static (`StaticSoundCache`) buffers into
`AudioTap`, a ring buffer per playing sound with its position and category (RECORDS = the Jukebox/Note Blocks slider, so
any mod playing through vanilla's sound engine in that category counts; MUSIC). Nothing is copied or analysed unless a
visible hologram or an open audio screen asked for that source this frame; `runHologramAudioCheck` asserts the idle path
(no analyse calls, no copy, capture idle).

**Analyser** (`AudioAnalyser`): 1024-point FFT, Hann window, 60 Hz hops -> level, bass, mid, high, plus a beat from
spectral flux with an adaptive threshold, all auto-gained to 0..1. **System audio** (`SystemAudio`): WASAPI loopback
(`WasapiCapture`) with OpenAL capture as the fallback. Off by default, per player in `config/foxstweaks-audio.json`
(device, on/off, listen at player or hologram); only the five levels ever exist, nothing is recorded or sent.
`devUseFake` swaps in a synthetic backend for checks.

**Modulation** (`HologramAudioMod`, evaluated by `HologramAudioEval`): `value += amount x signal` with attack/release
envelopes, an optional beat step and a clamp; several on one value add up. Effect modulations live on the
`HologramEffect`; root/group/layer modulations are timeline audio links. Presets (`HologramAudioMod.Preset`) only touch
the params they use, so applying one twice changes nothing; FLASH_BEAT and GLOW both drive brightness, so the later one
wins. Server caps `hologramAudioMaxPerValue` (4) and `hologramAudioMaxPerHologram` (64), enforced on editor and web saves.

**Not covered**: mods that play sound outside vanilla's `SoundEngine` (WaterMedia/VLC, Simple Voice Chat); only system
audio hears them. A SPIN with both a trigger and an audio link keeps the trigger's clock.

**Dev check**: `build.bat runHologramAudioCheck` (game dir `run-hologram-audio/`, no extra mods): analyser bands on
generated tones, a 120 BPM click track, the live path through the fake backend, presets, NBT round trips, caps, the
Creator/panel/settings UI, server save, the over-cap refusal and the lost-device status with Retry. Controls are
laid out per frame, so a check can click a control only one frame after it appears. Rig has no audio device: a real
jukebox and real system audio are verified only by hand.

### 3D model layers (`hologram/model/*`, `hologram/HologramModelSettings`, `client/HologramModels`)

A model is an asset like a picture: uploaded as `AssetPayload.MODE_MODEL` (3), sanitised on the worker thread
(`AssetStore.prepareModel`), committed with metadata type `MODEL` (`frameCount` = animation count, no delays) and
refcounted by `AssetNetwork.imageUses`. The stored blob is **FTM1** (`ModelData`, pure Java, hard caps: 4096 nodes,
262,144 vertices, 524,288 triangles, 64 textures at 2048 px / 8 MiB, 32 skins, 1024 joints, 128 animations,
16,384 channels, 400k keys, 600 s); the original file is never kept. Nothing under `hologram/model/` imports Minecraft, so
`build.bat modelSelfTest` runs the readers, round trip and posing in a bare JVM.

- **Model**: node tree (parents first, TRS with quaternion rotation), prims (pos/nrm/uv/16-bit idx, optional 4 joints +
  weights, texture index, colour, alphaMode, doubleSided), skins (joint nodes + column-major inverse binds), animations
  (channels that REPLACE the rest value of translation/rotation/scale; LINEAR or STEP; ONCE/LOOP/HOLD).
- **`GlbReader`**: glTF 2.0, `.glb` or self-contained `.gltf` (data URIs). Triangles only, bounds-checked accessors,
  CUBICSPLINE sampled to its values, textures re-encoded to PNG by `ModelTextures` (ImageIO, ≤ 2048). Ignored: morph
  targets, sparse accessors, cameras, lights, KHR extensions.
- **`BlockbenchReader`**: units are 1/16 block; a group node sits at `origin - parentOrigin`; cube geometry is
  `from/to - cube origin`; an unrotated, unanimated cube merges into its group node. Euler order is ZYX
  (`ModelPose.eulerZyx`); animation Euler is baked to quaternion keys (extra keys for turns over 60° per segment).
  Face corners: u runs along the viewer's right seen from outside; up TL = (from.x, from.z), down TL = (from.x, to.z).
  A vanilla block-model `.json` (no outliner) is rewritten to that shape by `adaptVanilla` and drawn untextured (its textures are
  resource names). Catmull-Rom/Bezier play as linear. **The Euler order and face orientation were derived, not compared with a real
  Blockbench render.**
- **`ModelPose`**: `evaluate(anim, time)` then `pose(node, prim, outPos, outNrm)` (rigid or skinned), `bounds`, `wrap`.
- **Format 3**: textures may be a vertical frame strip with a play order in ticks (mcmeta animation, no
  `interpolate` blending); prims may be `emissive`; `blockAnchored` models are in block space and drawn there
  (height 1 = own size) instead of bottom-centred and scaled by bounds. Versions 1 and 2 still decode.
  `validate()` checks each texture is a PNG of the declared size: blobs can be uploaded ready-made.
- **Layer**: `HologramModelSettings` (`h` height in blocks, 0 = native; `anim` name; `play`; `speed`; `start`) in the
  layer's string `props`, normalised in `HologramLayer`'s constructor. The server never loads the model, so
  `HologramSpec`'s reach box is a generous column of the drawn height. `HologramNetwork.MAX_MODEL_LAYERS` = 4.
- **Drawing**: `HologramModels.draw` keeps one runtime per asset hash (decoded model, `DynamicTexture`s, scratch arrays;
  64 kept and 64M texture pixels, freed in `HologramAssets.clearMemory`), poses every prim on the CPU per frame and emits through the layer's
  own buffer (`entityCutout`/`NoCull`/`Translucent` per texture, white texture when untextured), so tint, glow and
  shader packs behave like other layers. Clock is `mediaClock`, so the timeline playhead scrubs animations. A faint
  box shows while the asset loads. Bottom-centred, scaled so the rest-pose height is `h`.
- **Editors**: `HologramAssetScreen` (3D tile, `HologramLayer.model`), `HologramAssetImport` (`.glb/.gltf/.bbmodel` or
  sniffed content, no image fitting), Creator `renderModelShape` (animation cycle, loop, speed, height); the library listing adds `animations` names once
  the game has decoded the model (first listing may be empty: reload). No face-camera option on models yet.
- **Dev check**: `build.bat runHologramModelCheck` (game dir `run-hologram-model/`, run on rig with `-Wait`): uploads a
  Blockbench cube and a skinned glb through the real asset channel, refuses garbage, checks stored metadata, client
  decode, 12 triangles drawn, and that the picture changes between two animation times. Report
  `run-hologram-model/foxstweaks-hologram-model-check.txt`. Uploads must be ≥ 1 s apart (server rate limit).
  Not verified: textured glb, skinned meshes in motion on screen, shader packs, GeckoLib-style rigs, large models.

### Import from mod jars (`hologram/model/jar/*`, `client/asset/{HologramJarImport,GameAssetSource}`)

Drop or type a `.jar` path in the library. The jar is only read as a zip (with its jar-in-jar assets), never loaded
as code, on one worker thread, and closed on Back, Esc, a tab change or when the screen goes. The result is an
ordinary model upload (`ModelData.encode()`), so the server and other players do not need the source mod. Vanilla
and installed mods' parents and textures come from the game's `ResourceManager`. The package is pure Java, so
`modelSelfTest` covers it.

- **Importers** (`JarImporters.ALL`, one category tab each): `BlockImporter` (`variants` with x/y and uvlock;
  `multipart` states worked out from `when`, max 64; doors and tall plants get both halves), `ItemImporter` (element
  models; `builtin/generated` and `neoforge:item_layers` extruded; `builtin/entity` refused), `GeckoImporter`
  (`geo/` and `geckolib/models/`, textures guessed by name, keyframes and simple Molang; non-linear easings play
  linear).
- **Loaders** (`LoaderBakers.ALL`): `neoforge:composite`, `neoforge:obj` (no vertex colours),
  `neoforge:separate_transforms`. Mod-specific loaders and anything drawn by a block entity renderer cannot be read.
- **Tint** is code in the game: none, grass, foliage or water is picked in the browser.
- Set `JAR_SURVEY=1` on `modelSelfTest` to bake every block and item of vanilla and `run*/mods` and render samples to
  `build/jar-import-check/`.
- **Known limits**: a GeckoLib model whose texture has an unrelated name is refused (11 of Ars Nouveau's 83); it is
  placed 1 block tall like other 3D models. A hologram holds 4 model layers.

### Freeze to model (`client/HologramFreeze`, `client/HologramBlockBaker`)

Creator action on a block part: bakes the installed block's `BakedModel` (tint, animated and atlas-only textures,
emissive faces) into a block-anchored model, uploads it, and swaps the part only after the server accepts, in one
undo step. Block entity renderers and fluids cannot be captured; chests and other code-drawn blocks are refused.

Dev check for both: `build.bat runHologramJarCheck` (game dir `run-jarcheck/`, run on rig with `-Wait`; Create,
Mekanism and Ars Nouveau jars go in `run-jarcheck/jars/`, not `mods/`). It compares imported and frozen models with
the real blocks pixel by pixel. Not verified: shader packs, Sodium, freezing modded dynamic models.

### Screen-effect layers (`hologram/HologramLens`, `client/HologramScreenFx`)

Eighteen layer kinds that change what is behind them instead of drawing geometry: **LENS** ("Gravity lens", styles hole,
white, glass), **RIPPLE** ("Shockwave", wave, pulse), **HAZE** ("Heat haze", heat, mirage), and since 1.99
**VORTEX** ("Vortex", whirlpool, timewarp), **CHROMA** ("Chromatic split", burst, tear), **GLITCH** ("Glitch", slices,
blocks), **ZOOM** ("Zoom blur", warp, impact), **FROST** ("Frosted glass", frost, focus), **TINT** ("Colour zone",
mono, invert, thermal, sepia), **KALEIDO** ("Portal", portal, kaleido) and **PIXELATE** ("Pixelate", pixel, crt), and since 1.99.2 **SHIMMER** ("Heat shimmer", waves, forge), **CAUSTICS**
("Underwater caustics", pool, deep), **SCANNER** ("Night vision", night, thermal), **RAIN** ("Rain on glass", drizzle,
downpour), **SHIELD** ("Hex shield dome", hex, energy), **LIGHTNING** ("Lightning flash", flash, storm), **VHS**
("VHS / anaglyph", vhs, anaglyph), and since 1.107.0 **GODRAYS** ("Godrays", rays, beam, holy, volumetric, volumetric_cone), **SONAR** ("Sonar pulse",
radar, scan), **FLARE** ("Lens flare", cinema, star), **MIST** ("Volumetric mist", fog, embers), **AURORA** ("Aurora curtains",
curtain, plasma), **STARFIELD** ("Cosmic window", nebula, void), **BUBBLE** ("Iridescent bubble", soap, aura; exact sphere
depth), **RIFT** ("Dimensional rift", tear, void), **AETHER** ("Aether wisps", wisps, fireflies), **ARC** ("Arcane lightning",
tesla, tether), **ENCHANT** ("Mana convergence", vortex, bloom), **ORRERY** ("Arcane gyros (3D)", rings, armillary), **ORB**
("Energy sphere (3D)", plasma, crystal; exact sphere depth), **HELIX** ("Magic helix (3D)", dna, tornado), **HYPERCUBE**
("4D Tesseract (3D)", tesseract, prism), **SLINGRING** ("Eldritch portal", portal, mandala) and **SPARKS** ("Sparks",
fountain, shower, swirl). Every screen effect also carries a global `shape` prop (`circle`, `square`, `diamond`, `hex`,
`star`, `arch`; passed in `LensE.z`). The Creator's Screen Effects picker is left-docked with group filter tabs and
live in-world hover preview (right-click cycles styles). `runHologramWallCheck` skips the plain pass when Iris +
shaderpacks are present (opt-in `-Dfoxstweaks.hologramWallIncludePlain=true`) and supports `-PwallFilter=KIND1,KIND2`;
`runHologramLensCheck` supports `-PuiOnly=true`.

Volumetric godrays point down the part's local Y axis. Rotate the part to aim and place the emitter on the light side
of the opening. Volumetric makes parallel rays and Volume cone spreads from a point. The inspector exposes reach,
half-width, haze density, edge softness and tint. Effective reach is capped at 32 blocks and half-width at 12 blocks
after scaling. The client traces local light-space depth from block outline shapes and samples the leaf sprite alpha
at the entry face. Glass and glass panes with the common tags pass light. Tinted glass and the frame block it. The
shader integrates the visible part of the beam against scene depth. Run `build.bat runHologramWallCheck -PvolumetricGodrays`
on rig with the active Iris pack to compare glass, leaves and a solid wall, plus a cone through glass panes and
parallel shafts under a canopy. The report and captures are under `run-hologram-wall/`.

**Skybox** has an Opening style for a wall or ceiling and a Dome style for a local space.
Place the opening slightly in front of the surface. A dome appears from inside, with nearby geometry preserved at
its normal depth. Skybox can render a generated atmosphere or blend two 2:1 equirectangular panoramas from the
world's image library. The local clock follows world time, freezes at a chosen tick, or loops between two ticks.
Panoramas preserve the look of their source capture. The generated atmosphere has its own sun and drifting clouds.
Clouds at the boundary, fade, tint and sky rotation are adjustable independently of layer rotation.
To capture the active shader pack, use `/foxstweaksc asset capturesky` in first person from an unobstructed spot.
Hold still during capture. It saves a 2:1 PNG to `foxstweaks/upload/` for the panorama picker. The capture includes
terrain and any other world objects in view. Capture again at a second world time to set the end panorama.
Opening also has a **Draw mask** canvas. Paint the visible area, erase holes, then apply to preview in the world.
The drawing follows Opening width, height and rotation. Edge fade and clouds follow painted edges. Remove the
mask to return to the shape preset. The mask is a 64 × 64 bitmap stored with the layer.
The Skybox inspector exposes the hologram's shared render range, subject to the server and client caps. The
Opening uses the bounds of its plane for distance checks. **Pick corners** raycasts up to 128 blocks with a live
cyan plane preview, projecting corner 2 onto corner 1's face plane so stepped arches or walls fit cleanly in two clicks.
**World brush** paints or erases directly on the opening's plane with a 3D circle cursor, scroll-resizable radius,
`C`/`F` clear/fill, and automatic opening expansion + mask remapping when painting outside the current border.
Both tools require a stationary, ungrouped Opening.
`build.bat runHologramWallCheck -Pskybox` checks the opening, local clock, dome, panorama asset and capture under Iris.

`screenEffect()` is `ordinal() >= LENS.ordinal()`, so screen-effect kinds must stay last in the enum. Like FX/CIRCLE/PIXEL
they store only an id (the style) and string props, so they need no upload and work on any server; an older build
skips the unknown kind name in `HologramLayer.listFromTag` and loads the rest of the hologram.

- **Data** (`HologramLens`): keys core, field, strength, halo, color, rot, pulse, speed, count. `count` is the
  per-kind option (`countLabel`: Arms, Rays, Slices, Steps, Grain, Levels, Wedges, Cells), whole numbers, range per
  kind in `range(kind, key)` (vortex 1-8, chroma 2-24, glitch 2-48, zoom 4-16, frost 2-16, tint 2-32 with 32 = no
  posterize, kaleido 2-16, pixelate 4-48); `normalize` clamps it to the widest range (1-48) and `get` to the kind's.
  `title`/`glyph`/`defaultColor` per kind. `range(key)` is the one clamp
  used by the record (`normalize`, called from the `HologramLayer` constructor) and by the Creator sliders; unknown
  keys pass through, unparsable and non-finite values are dropped, so a hostile save cannot put a huge radius into
  every viewer's shader. Radii are in blocks before scale; the effect sits at the part's local (0, 0.5, 0) and
  follows root, group and part size, spin and position. `field(layer)` is the reach used for the cull box
  (`HologramSpec.boxForRoot`).
- **Render** (`HologramScreenFx`): the hologram pass only records each effect (`submit`, between
  `beginCollect`/`endCollect` around `renderPass`). At `AFTER_LEVEL` it projects the nearest 4, copies main colour +
  depth inside the screen rectangle they can read (each field x 2, `CopyRect` uniform; the shader clamps every sample
  into it) into a scratch `TextureTarget` with two framebuffer blits and draws one NDC quad per effect with core shader `foxstweaks:hologram_distort` (`assets/foxstweaks/shaders/core/`,
  original GLSL, registered in `RegisterShadersEvent` from `FoxsTweaks`' client block). Lens: point-mass deflection
  (bend ~ field^2 / r), black core, photon ring and glow, optional swirl; white style pushes outward. Ripple:
  gaussian-derivative push in 1 or 3 rings. Haze: rising value noise. The 1.99 kinds (`applyNewFx`, shader kinds
  3..17) add fields to the `Acc` accumulator that `main` applies after the offset sample: `split` (RGB channel
  offsets; a split tap landing in front drops the split), `streak` + `steps` (radial zoom streak, at most 16 taps
  <= 6 px apart, jittered, each depth-checked), `blur` (frost disc, 8 golden-angle taps, depth-checked; focus blurs by
  depth behind the centre), `tintMode`/`tintAmt`/`tintCol` (mono/invert/thermal/sepia), `levels` (posterize), `scan`
  (CRT scanlines). Vortex: angular swirl with arms; timewarp adds chroma. Chroma: burst rays / tear bands. Glitch:
  time-stepped slice or block offsets, blocks posterize to 3 levels. Kaleido: wedge mirror around the centre; portal
  is a tunnel (repeating zoom rings) with a coloured rim. Pixelate: cell snap; crt adds bulge, scanlines and a small
  RGB split. The 1.100.0 kinds (shader kinds 11..17): Shimmer = noise and bands that scroll UP, warp strongest at the bottom of the field (forge adds a warm bottom glow);
  Caustics = saturated water multiply tint (colour pushed away from grey) + wobble + sharp bright light lines (pow 7, x3.2) (deep adds fog); Scanner = night: gain, grain,
  vignette, scanlines, 8-tap bloom, a sweep bar; thermal reuses `heatPalette` with a different look from Colour zone's;
  Rain = `slideDrops` (cells 3 widths tall: a drop with a long wobbling trail above it; the trail is a narrow lens that
  mirrors a sliver of the picture; downpour = more, bigger, 2.4x faster) + `staticDrops` (small, swell and shrink), both
  returning a `Drop` (off, mask, glint, dark lower edge), plus a light blur; Shield = exact sphere maths (focal = field x projection / R, contact line where geometry
  cuts the sphere, hex or energy shell, ring wave from `Pulse`, fresnel rim) with its own exact depth margin (the
  sphere's front, narrow band) instead of the capped margin, so walls in front stay clear and the contact line follows
  the geometry; Lightning = hash12-timed strikes every Gap time units (flash fades in ~0.5), storm darkens between
  flashes and adds a bolt, deterministic from the clock (`HologramScreenFx.devSeconds` pins it for checks); VHS =
  tracking bands, colour bleed (`acc.bleed`: main() reads red and blue from the left, farther where the picture read is
  brighter, depth-checked, so they smear right of bright things), tape-noise bands crawling up, a thick wobbling jitter
  line that shoves the picture sideways, grain, desaturation; anaglyph = red/cyan split = clamp(effect distance /
  fragment distance, 0..2) x strength (nearer = wider, far = none, no constant offset; a flat wall splits by its
  distance, ground gets wider fringes toward you; green is taken from the blue tap, `acc.ana`). New `Acc` fields: `mulCol`/`mulAmt` (multiply tint), `gain`, `bloom`/`bloomR`,
  `grain`/`grainT`, `desat`, `vig`, `ana`, `bleed`. Depth: depth is linearised with `m22`/`m32`
  of the projection; geometry in front of the effect is left alone, and a bent sample that lands on it falls back to
  the pixel's own colour, so nothing in front gets smeared in. "In front" = nearer than the centre minus a margin:
  the front of the effect's ball at that pixel, **capped at clamp(0.35 x field blocks, 0.5, 1.5)**. Up to 1.98 the
  margin was a whole field radius, so a wall a few blocks in front of a big effect got the effect painted on it (it
  showed through walls); don't widen the cap again. Glass: clear glass is cutout (no depth where it is see-through),
  so the effect shows through the panes and the frame stays sharp in front; stained glass and other translucent
  blocks write depth and hide the effect behind them (vanilla, BSL; Complementary hides it behind clear glass too).
  The effect fades out when the camera comes within
  ~field of it (the projected radius would cover the screen).
- **GL state**: `draw` reads the read/draw framebuffer bindings, viewport, depth test/write, blend, cull, colour mask
  and current shader back from GL (not the `GlStateManager` caches, which another renderer can leave stale) and
  restores them in a `finally`; it sets its own state through `RenderSystem` *and* raw GL. `devLastDrawErrors()` counts
  GL errors raised by the pass after the depth blit.
- **Never crash**: a shader that fails to load leaves `shader` null and the effects off (one log line); any exception
  while drawing is logged once and the frame is left as it was. If the depth blit fails (another mod changed the main
  target's depth format) nothing is drawn that frame (one log line, `devDepthOk()` false, `devLastDrawn()` 0): an
  unprotected effect would show through walls. The shader's `DepthOk` fallback likewise treats everything as in front.
- **Iris**: on by default with a shader pack. `AFTER_LEVEL` is posted right after `LevelRenderer#renderLevel`
  returns, and Iris runs the pack's composite and final passes at the end of `renderLevel` (its
  `MixinLevelRenderer` at RETURN), hand included. So at `AFTER_LEVEL` the main target already holds the pack's
  finished picture and its depth buffer the world depth plus the hand: the effects bend the pack's output (after its
  fog, bloom and tonemap, so the added ring glow is not bloomed), and the hand reads as "in front" and is left alone.
  Same approach as Molecular Manipulator's black hole (no Iris API in the draw path). Iris also posts render stages
  from its shadow pass; `HologramRenderer.onRenderLevel` returns there (`IrisShadowPass.active()`), so nothing is
  recorded from it. Kill switch: COMMON config `holograms.hologramScreenFxWithShaders` (default true); off + a pack on
  = `disabledReason()`, shown in the Creator (add cards; inspector, wrapped). Checked with Iris 1.8.14 + Sodium 0.8.13
  under BSL 10.1.8, Complementary Reimagined r5.10, Complementary Unbound r5.10, Photon 1.4 and Bliss 2.1.2 (default
  pack settings): all PASS, see the Iris dev check below. Not tested: other packs, non-default pack settings, Distant
  Horizons (changes the far plane used to linearise depth), Iris packs with a render scale other than 1.
- **Creator**: one "Screen effects" tile under the add cards opens a grouped picker of all 18 (see
  [hologram-creator.md](hologram-creator.md)), `renderScreenFxShape` for the inspector (style chips, wrapping to two
  columns when the names don't fit; lens/ripple/haze: Core / Field / Strength / Ring glow / Colour / Swirl / Speed /
  Pulse; 1.99 kinds via `newScreenFxSliders`: Field, Strength, the count slider, glow + Colour where the kind uses
  colour (not chroma, glitch, pixelate, VHS), Turn for vortex/kaleido, Speed, Pulse), the change chip cycles styles.
  Command-free: added only through the Creator or `devAddLayer`. No timeline/music keys for screen-effect params
  (the lens never had any); the part's own position/size/spin tracks still move them.
- **Adding a kind**: enum constant at the end of `HologramLayer.Kind`, styles/defaults/ranges/title/glyph/count label
  in `HologramLens`, a branch in `applyNewFx` keyed by `LensB.w = kind * 8 + style` (shader kind = ordinal -
  `LENS.ordinal()`; up to 8 styles), `LensE.y` = count, an entry in `FX_ENTRIES` (group, one-line blurb, icon colours), the exhaustive
  switches the compiler lists, and a case in `HologramLensCheck.NEW_KINDS`.
- **Dev check**: `build.bat runHologramLensCheck` (game dir `run-hologram-lens/`, no extra mods, run on rig with
  `-Wait`). Checker wall + red pillar in front of a lens: frames without and with the lens are diffed around the
  projected centre (ring changes, core black, nothing far away, pillar untouched); ripple and haze; 1x/8x/32x from 40
  blocks against a big far wall (field px x distance ratio 8 and 4, bent area grows, cull box covers 32x); forced Iris
  flag (`devForceIris`: still drawn, no notice; plus `devSwitchOff`: nothing drawn, frame equals the no-lens frame,
  notice shown); first-person hand (gold block held over a big lens placed low-right: hand pixels unchanged, wall
  around bent); codecs (round trip, unknown kind skipped, hostile props clamped,
  32x clamps, timeline keys, slider mapping); Creator cards and inspector at GUI 2/3/4 (text fits, no overlap,
  clicking a card adds the layer). Report `run-hologram-lens/foxstweaks-hologram-lens-check.txt`, screenshots in
  `run-hologram-lens/screenshots/`. Not verified here: other post-processing mods, Fabulous graphics, more than 4
  effects at once (real packs: the Iris check).
- **Iris/Sodium dev check**: `build.bat runHologramLensIrisCheck` (game dir `run-hologram-lens-iris/`, gitignored). Copy
  `iris-neoforge-*.jar` + `sodium-neoforge-*.jar` into its `mods/` (Sodium alone for the Sodium-only run), the packs in
  `HologramLensCheck.PACKS` (`BSL_v10.1.8.zip`, `ComplementaryReimagined_r5.10.zip`, `ComplementaryUnbound_r5.10.zip`,
  `photon_v1.4.zip`, `Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip`; the ATM10 instance's `shaderpacks/` has them)
  into `shaderpacks/` (missing ones are logged and skipped), and `config/iris.properties` with `enableShaders=false` +
  `shaderPack=BSL_v10.1.8.zip`. The check switches packs itself (`Iris.getIrisConfig()` + `Iris.reload()`, nested
  `IrisCtl` so Iris classes load only when present). Per pack: detection true, no reason with the switch on, switch
  off draws nothing; with it on: drawn, depth copy ok, no GL error from the pass, copy rectangle covers the effect and
  is smaller than the screen, frame not black/flat, ring/bend/black core, and "far away" / "pillar in front" unchanged
  within the pack's own frame-to-frame noise (TAA, animated sky: measured from a second no-effect frame); then the hand
  case. Under the last pack the editor notice shows only with the switch off; with shaders off again (fresh baseline:
  the first one can miss a late chunk column) the strict vanilla diffs pass. Report
  `foxstweaks-hologram-lens-iris-check.txt`, screenshots `iris-<n>-<pack>-{off,off2,lens}.png`, `hand-<pack>-*.png`.
  Sodium alone: lens draws, depth copy works, no GL error, same diffs and hand case pass.
- **Iris/Sodium coverage of the newer features** (checked with Iris 1.8.14 + Sodium 0.8.13; no Distant Horizons this
  time). `client/dev/IrisSetups` is the shared helper: "plain" (Iris off) then every file in the run dir's
  `shaderpacks/` (BSL 10.1.8, Complementary Reimagined r5.10 / Unbound r5.10, Photon 1.4, Bliss 2.1.2), switched through
  nested `Iris` calls. Thresholds are same-pack baselines (two no-effect frames), so pack noise never fails a check.
  Tasks (all on rig, `-Wait`): `runHologramLensIrisCheck` (315 PASS / 0 FAIL), `runHologramWallCheck` (all kinds, all
  setups: 1734 / 0), `runHologramLightIrisCheck` (fake light + occlusion per pack, `run-hologram-light-iris/`: 260 / 0),
  `runHologramCropIrisCheck` (`run-hologram-crop-iris/`: 149 / 0, plus the Creator crop UI under the last pack),
  `runHologramLightSodiumCheck` / `runHologramCropSodiumCheck` / `runHologramWallSodiumCheck` (Sodium only: 70 / 54 /
  289, all PASS). Plain no-mod: `runHologramLightCheck` 70 / 0, `runHologramCropCheck` 54 / 0.
  Looked at the screenshots (Complementary Reimagined and BSL): shimmer, caustics, night vision, thermal, rain, hex
  shield, lightning and VHS all draw, the red pillar in front stays untouched, and both packs look the same. Fake
  light is a post-pass, so it is identical under every pack.
  Old flaky issues re-checked: lens hand case (stale lens position, drawn=0) and zoom "middle changes" under
  Bliss/Complementary were test timing (impact phase now pinned via `clockPin`, `waitFor` polls until drawn, one
  retry on a camera glitch); Photon lightning behind the wall is within its own noise now (margin raised); BSL "no
  pixel far from the lens changes" and Bliss far-pixel count are pack cloud/TAA noise (threshold 100 + 3 x noise).
  No product bug found. Limits / not verified: Distant Horizons, other post mods, Fabulous graphics; crop under a
  pack shows the pack's own floor reflection of the block, so the crop check allows 8000 px and 60 px of height there
  (plain stays strict); the first plain wall cases need a 120-tick warm-up for the wall chunk meshes.
- **Wall dev check**: `build.bat runHologramWallCheck` (game dir `run-hologram-wall/`, gitignored; property
  `foxstweaks.hologramWallCheck`). A 25x21 wall 3 blocks in front of the camera, checker backdrop behind. Per setup:
  stone wall with a lens 5 blocks away at 2x (wall inside the field), 28/8x, 60/16x, 28/1x: whole frame equals the
  no-effect frame within noise; no wall at 28/8x and 5/2x: drawn and bent (controls); clear and light-blue stained
  glass at 28/8x are logged only. Setups: "plain" (Iris off), then every pack in its `shaderpacks/` (Iris switched
  by `IrisCtl`). Put `iris`/`sodium` (and Distant Horizons if wanted) in its `mods/`, or nothing for vanilla. Report
  `foxstweaks-hologram-wall-check.txt`, screenshots `wall-<setup>-<block|open>-<dist>-<scale>x-{off1,off2,on}.png`.
  Last run: Iris 1.8.14 + Sodium 0.8.13 + DH 3.4.0, plain / BSL 10.1.8 / Complementary Reimagined r5.10 / Unbound
  r5.9.3 + Euphoria 1.10.5: ALL PASS; Sodium alone: ALL PASS (before the margin fix the 5-block 2x case failed in
  every setup).
- **1.99 kinds check** (`fxCases` in `HologramLensCheck`, run by both the lens check as "vanilla" and the wall check
  per setup): every style of every new kind at 2x, checker wall + red pillar: drawn, depth copy ok, no GL error; the
  middle changes (best of 3 frames: glitch/tear/impact animate; mono gets colour mix 1, else a b/w wall looks the
  same); a ring 1.25-2.5 x field outside unchanged (mean within noise; changed pixels: the quietest of the 3 frames
  against the closer of two no-effect frames 20 ticks apart, packs allowed 300 + 2 x noise for drifting clouds); pillar
  untouched. Screenshots `fx8-<setup>-<kind>-<style>-{off,on,on3}.png`. Also in the lens check: per kind/style NBT
  round trip with count, bad style falls back, count/field clamped, and `fx8-ui-<kind>-gui<n>.png` inspector shots
  (fits, style chips + 5 controls, no overlap).
  The 1.100.0 kinds are in `NEW_KINDS` (so every check above covers them); lightning is pinned just after its first strike
  (`lightningPin()` mirrors the shader's hash12). The wall check also runs `WALL_KINDS` (stone wall at 5 blocks 2x and 28
  blocks 8x must show nothing, no wall at 5 blocks must draw; the shield's near case is a 1x dome 9 blocks away because a
  bigger dome legitimately encloses the wall). The lens check asserts the picker: lists every screen effect once in 4
  groups, scrolls to SHIELD, search "rain" finds only Rain on glass, no overlaps, text fits at GUI 2/3/4
  (`fx-picker-gui<n>.png`, `-end-`, `-search-`).
