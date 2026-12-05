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
refcounted by `AssetNetwork.imageUses`. The stored blob is **FTM1** (`ModelData`, pure Java, hard caps: 512 nodes,
65,536 vertices, 131,072 triangles, 8 textures at 2048 px / 8 MiB, 8 skins, 256 joints, 64 animations, 4096 channels,
120k keys, 600 s); the original file is never kept. Nothing under `hologram/model/` imports Minecraft, so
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
- **Layer**: `HologramModelSettings` (`h` height in blocks, 0 = native; `anim` name; `play`; `speed`; `start`) in the
  layer's string `props`, normalised in `HologramLayer`'s constructor. The server never loads the model, so
  `HologramSpec`'s reach box is a generous column of the drawn height. `HologramNetwork.MAX_MODEL_LAYERS` = 4.
- **Drawing**: `HologramModels.draw` keeps one runtime per asset hash (decoded model, `DynamicTexture`s, scratch arrays;
  8 kept, freed in `HologramAssets.clearMemory`), poses every prim on the CPU per frame and emits through the layer's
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

### Screen-effect layers (`hologram/HologramLens`, `client/HologramScreenFx`)

Three layer kinds that bend what is behind them instead of drawing geometry: **LENS** ("Gravity lens", styles hole,
white, glass), **RIPPLE** ("Shockwave", wave, pulse) and **HAZE** ("Heat haze", heat, mirage). Like FX/CIRCLE/PIXEL
they store only an id (the style) and string props, so they need no upload and work on any server; an older build
skips the unknown kind name in `HologramLayer.listFromTag` and loads the rest of the hologram.

- **Data** (`HologramLens`): keys core, field, strength, halo, color, rot, pulse, speed. `range(key)` is the one clamp
  used by the record (`normalize`, called from the `HologramLayer` constructor) and by the Creator sliders; unknown
  keys pass through, unparsable and non-finite values are dropped, so a hostile save cannot put a huge radius into
  every viewer's shader. Radii are in blocks before scale; the effect sits at the part's local (0, 0.5, 0) and
  follows root, group and part size, spin and position. `field(layer)` is the reach used for the cull box
  (`HologramSpec.boxForRoot`).
- **Render** (`HologramScreenFx`): the hologram pass only records each effect (`submit`, between
  `beginCollect`/`endCollect` around `renderPass`). At `AFTER_LEVEL` (after Fabulous' composite, before the hand) it
  projects the nearest 4, copies main colour + depth into a scratch `TextureTarget` with two framebuffer blits and
  draws one NDC quad per effect with core shader `foxstweaks:hologram_distort` (`assets/foxstweaks/shaders/core/`,
  original GLSL, registered in `RegisterShadersEvent` from `FoxsTweaks`' client block). Lens: point-mass deflection
  (bend ~ field^2 / r), black core, photon ring and glow, optional swirl; white style pushes outward. Ripple:
  gaussian-derivative push in 1 or 3 rings. Haze: rising value noise. Depth: depth is linearised with `m22`/`m32`
  of the projection; geometry in front of the effect is left alone, and a bent sample that lands on it falls back to
  the pixel's own colour, so nothing in front gets smeared in. The effect fades out when the camera comes within
  ~field of it (the projected radius would cover the screen).
- **Never crash**: a shader that fails to load leaves `shader` null and the effects off (one log line); any exception
  while drawing is logged once and the frame is left as it was. If the depth blit fails (another mod changed the main
  target's depth format) the effects ignore occlusion (`devDepthOk()`).
- **Iris**: off while an Iris shader pack is active (`IrisState.shadersActive()`): packs replace the main target and
  composite after this stage. `disabledReason()` is shown in the Creator (add cards; inspector, wrapped). Tested with
  real Iris 1.8.14 + Sodium 0.8.13 and BSL 10.1.8 / Complementary Reimagined r5.10 (`runHologramLensIrisCheck`):
  detection true, effects skipped, no GL error, scene normal, effects back once shaders are off. With the dev-only
  `devIgnoreIris` flag the pass also drew correctly under both packs (depth copy fine, no GL error, ring and bend
  right; pack fog/bloom then apply before it, so the ring looks flatter). Default stays off: other packs and
  settings (TAA, different depth formats, packs that composite later) were not tested.
- **Creator**: a compact "SCREEN EFFECTS" row under the add cards (`SCREEN_CARDS`, tooltips "Add: <title> - ..."),
  `renderScreenFxShape` for the inspector (style chips, Core / Field / Strength / Ring glow / Colour / Swirl / Speed
  / Pulse, per kind), the change chip cycles styles. Command-free: added only through the Creator or `devAddLayer`.
- **Adding a kind**: enum constant in `HologramLayer.Kind` (make `screenEffect()` true), styles/defaults/ranges in
  `HologramLens`, a branch in the fragment shader keyed by `LensB.w = kind * 4 + style`, the kind index in
  `HologramScreenFx.draw`, a card in `SCREEN_CARDS`, the exhaustive switches the compiler lists.
- **Dev check**: `build.bat runHologramLensCheck` (game dir `run-hologram-lens/`, no extra mods, run on rig with
  `-Wait`). Checker wall + red pillar in front of a lens: frames without and with the lens are diffed around the
  projected centre (ring changes, core black, nothing far away, pillar untouched); ripple and haze; 1x/8x/32x from 40
  blocks against a big far wall (field px x distance ratio 8 and 4, bent area grows, cull box covers 32x); forced Iris flag (nothing drawn,
  frame equals the no-lens frame, notice shown); codecs (round trip, unknown kind skipped, hostile props clamped,
  32x clamps, timeline keys, slider mapping); Creator cards and inspector at GUI 2/3/4 (text fits, no overlap,
  clicking a card adds the layer). Report `run-hologram-lens/foxstweaks-hologram-lens-check.txt`, screenshots in
  `run-hologram-lens/screenshots/`. Not verified: Iris pack actually on (only the forced flag), other post-processing
  mods, Fabulous graphics, more than 4 effects at once.
- **Iris/Sodium dev check**: `build.bat runHologramLensIrisCheck` (game dir `run-hologram-lens-iris/`, gitignored). Copy
  `iris-neoforge-*.jar` + `sodium-neoforge-*.jar` into its `mods/` (Sodium alone for the Sodium-only run),
  `BSL_v10.1.8.zip` + `ComplementaryReimagined_r5.10.zip` into `shaderpacks/`, and `config/iris.properties` with
  `enableShaders=false` + `shaderPack=BSL_v10.1.8.zip`. The check switches packs itself (`Iris.getIrisConfig()` +
  `Iris.reload()`, nested `IrisCtl` so Iris classes load only when present). Report
  `foxstweaks-hologram-lens-iris-check.txt`. Sodium alone: lens draws, depth copy works, no GL error, same diffs pass.
