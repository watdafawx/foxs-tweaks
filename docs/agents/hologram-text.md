# Holograms: text layers

Scope: HologramText, HologramTextRenderer, looks, fonts. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### Text layers (`hologram/HologramText`, `client/HologramTextRenderer`)

`HologramLayer.Kind.TEXT`: `id` is the text (the two characters `\n` = newline), everything else is string props with
client-side defaults, normalised and capped in the common `HologramText` (`MAX_TEXT` 400, 8 lines, 48 props). The looks (see "Looks are JSON files" below; formerly the `PRESETS` list)
(sign = shop fascia, cafe, diner, cyberpunk, cyberticker, hacker, neon, billboard, ticker, led, marquee, retro, hazard, wooden, hanging, plain, and the board-less neontext, cybertext, shoptext, plus gold, frost, inferno, graffiti, bubble, horror, outrun, subtitle, glitch, hotel (stacked), terminal, synthwave, chrome, starry, tubeneon, circus (arc), poster (per-line), club (music): several carry a built-in `lfx` letter effect) are just prop maps; the Creator's Look chip
replaces the style and keeps the text unless it is still the preset's sample. Works on any server (no assets).

- **Bake, then quads.** `HologramTextRenderer` paints with Java2D on the render thread into DynamicTextures: a **panel**
  (background pattern, frame, badge, unlit LED dots), a **strip** (the text, glow, outline) and, for broken neon, a second
  **flick** strip. Per frame it only emits quads: scroll = UV offset on the repeating strip (LED boards step whole dots),
  edge fade / rainbow / blink / pulse / flicker = per-vertex colour and alpha. Bake cache keyed by id + sorted props,
  10 entries, failures remembered; `HologramTextRenderer.clear()` (from `HologramClient`'s clear hook) frees the textures.
  `q` picks pixels-per-block (1-4 = 64 / 96 / 128 / 192, default 128) and the bake steps it down when panel or strip would exceed the texture caps.
- **Draw order is explicit.** `drawFace` emits panel (z 0), bulbs (0.003), strip (0.004), flick (0.006), and `flush` runs
  `bufferSource().endBatch()` after each pass: the buffer source otherwise draws started types in its own order, and the
  text came out before its board (the board then covered it). `endBatch(type)` alone left the batch pending, so use the
  no-argument form. Slab and mounts flush before the faces.
- **Glow/strip render types (`TextTypes.glass`) are linear-filtered and do not write depth** (`COLOR_WRITE`); the panel type
  writes depth. Do not make glass write depth: letter cells overlap by their glow margin, and a transparent halo that wrote
  depth cut notches out of the next letter (and left streaks). Hard-edged nearest filtering made the glow blocky.
- **Letter atlas:** with letter effects each glyph is inked into its own padded cell of an atlas (`Baked.gu0/gu1` = atlas u,
  `gx0/gx1` extended by the glow margin), so moving letters have no square seams. If the atlas would exceed `MAX_STRIP_W`
  the bake falls back to slicing the strip (`gu = gx / sw`).
- **Render type is `entityTranslucent`** for every quad (the emissive type washes out under Iris); `lit` = `FULL_BRIGHT`.
  The text goes through `TintedBuffer`, so hologram effects tint it. Mounts and the slab are flat-colour boxes on the white texture.
- **`sides` without a slab** splits the two faces by 0.024 blocks; on one plane the back face showed through the front
  (a ticker's badge appeared mirrored at the far end). Since nothing hides the far face either, `drawLayer` also skips the
  face whose normal points away from the camera (camera-relative pose: skip when `normal . position > 0`); otherwise the
  front letters show mirrored through the back one. With a slab both faces draw (the slab occludes).
- **Glow (`bloom`) is its own texture** (`Baked.glow`, `glowFlick`; same size and atlas layout as the strip). `ink(img, glow, ...)` draws the letters into `img` and `bloom` writes only light into `glow` (colour in RGB, strength in alpha). `drawFace` draws it first as pass 0 through `TextTypes.add` (eyes shader, `ADDITIVE_TRANSPARENCY`, colour write only, no lightmap tint), then the letters as pass 1. Bloom maths: strokes dilated twice, three triple-box blurs (0.30/0.62/0.86 of `haloR` = fontPx*maxMul*0.24), combined as light (1 - product of gaps): a saturating core (0.78 cap) plus two LINEAR skirts (caps 0.30, 0.16); linear skirts stop dense text plateauing into a pad or showing per-letter circles. Cell margin 2.7*haloR+2 so the kernel never clips. The depth pass uses the letters only. Neon branch of `ink()` honours `edge` (stroke outside the tube) and the gradient; body is the colour mixed 45% (30% on a gradient) toward white. Tinted fills weaken glow x0.7. Old `halo()` remains for frame/LED glow. Prototype in a scratch Java2D file first, then confirm under shaders.
- **Wrap and hologram finish** (looks `hologram`, `holoring`, `holotower`). Props: `wrap` 0..360 degrees, `facets` (3..16 flat
  panels, 0 = smooth), `bevel` 0..0.45 (angled corner panels, full turn only), `taper` -0.8..0.8 (top wider by this
  fraction), `hback` (brightness of the panels facing away, default 0.55), `holo` 0..1 with `hlines` (line size),
  `hspeed`, `hglitch`. The board's own opacity `bga` is the glass: under 0.95 a wrapped board uses the no-depth-write
  type (`boardType`), otherwise its near side would hide the far panels.
  `bendR` makes `vtx` map the board's x onto the layer-space circle round the origin (radius `pw / wrap`, z = distance
  outside it); with `facets` it maps onto the facet tables built by `buildFacets` (`FU/FL/FX/FZ/FSIN/FCOS`; bevel = an
  equiangular 2n-gon with alternating side lengths, which always closes; a flat panel, not a corner, faces the front).
  `quad` cuts every quad on facet edges / into ~6 degree columns first and emits each cell (`bendPanel` says which
  facet). `bendTaper` scales x/z by height. `backDim` dims cells whose normal points away from the camera. One face only
  (nothing culls, so inside the ring the text reads mirrored). A scrolling full ring rounds its window to a whole number of
  text periods so the seam never cuts a word (so `w` is only a hint; one copy of a short text is normal). `holo` =
  `scanBegin/scanEnd`: rows of `scanPitch` (odd rows dimmed to `1 - 0.5*holo`) crawl up, rare bursts shift rows sideways
  (0.07 blocks; 0.16 tore text apart on a bright sky), alpha x(1-0.18*holo) with an occasional waver. They apply to the
  strip/flick/letter quads only, not the board; `localBounds`/`estimate` take in the ring. Checked under Complementary
  Unbound + Euphoria on sky, black concrete, white concrete and bricks (`-PcloseNames=holotower-sky,holotower-dark,...`:
  suffixes `-sky`, `-dark`, `-white` pick the backdrop, rings and towers are filmed from 8 blocks).
- **Depth pass** (`depth` prop, default on): the glass types do not write depth, so a pack's clouds (drawn after holograms, depth-tested
  against a buffer that never saw the text) painted over the letters. `drawLayer` re-runs `drawFace` with `depthOnly` after
  the colour passes: no board, no scanlines, strip/flick/letter quads through `TextTypes.depth` (alpha-cut entity shader,
  `DEPTH_WRITE` only). Done last so it cannot notch a neighbour's glow. The bloom is a separate texture, so
  the depth pass sees the letters only. Checked under Complementary at night and by day.
- **Glow texture is taller than the strip** (`Baked.glowPad`, `gsh`, `glowPxH`): `bloom` pads the letters by the cell margin above and below, and the glow quad overhangs the text window by the same, so the bloom is round, not cut at the line (not for vertical scroll or LED boards). Scanlines are off for the glow pass. In the depth-only pass `quad()` skips cells dimmed by `hback` (far side of a wrap). The glow render type is the eyes shader with additive blending; the entity shader was tried and turns the glow into an opaque pad. Clouds can still eat the glow over open sky under Complementary (no depth write).
- **Gallery previews:** `drawPropsPreview(g, props, text, ...)` bakes a still of arbitrary props on the layer's own text, cached with the look thumbnails (160 entries) and limited to 3 new bakes per GUI tick.
- **Close-up check:** `build.bat runHologramTextClose` (run on rig, **with shaders: see "Anything you can see is tested with shaders" in AGENTS.md**; `-PcloseNames=a,b` runs only those entries; `HologramTextCheck` stage 60/61, `CLOSE` array, entries
  ending `-back` view the sign from behind with the wall removed) writes 18-frame sequences `close-<name>-NN.png` under
  `run-hologram-text/screenshots/`; use it with Iris + a pack to look at shader output.
- Billboard facing (`bb`) rebuilds the pose the way `drawImage` does.
- **Curved text** (`arc`, degrees, -300..300): still text only (no scroll, typing, broken neon, stacked or matrix), drawn
  through the per-letter path (`drawLetters` places each glyph on a circle of radius `textWidth / arc` and leans it).
  The bake adds the sagitta of the end letters to the board height (`sagD`) and forces valign top (arc > 0) or bottom.
  `HologramText.estimate` adds the same so the reach box fits.
- **Per-line styles** (`lsize` / `lcolor`, `|`-separated, one entry per line; size 0.3..3, empty colour = layer colour):
  each line gets its own font size and baseline in the bake. Not for stacked or matrix text. Creator: LINES section in
  the Text tab (S/M/L/XL chips, colour swatch), written by `setListProp`.
- **Music board** (`bsync` none/beat/bass/level): `musicLevel` samples `AudioHub` (AUTO, at `HologramAudioEval.listenAt()`)
  with its own attack/release envelope per layer; it brightens the board and scales the shimmer/scan/chase overlays.
  `AudioHub.usesAudio` must count it, or the tap never copies audio. `HologramTextRenderer.devMusic` (>= 0) overrides
  the signal for checks; rig has no audio device.
- **Tube font** (`font=tube`): the glyph mask is thinned to a skeleton (Zhang-Suen), short spurs pruned, then stroked
  with a round brush (body, bright core, halo) in `tubeInk`. Never bold.
- **Look grid** (Creator ▦ next to the Look chip, `lookGrid`): `HologramTextRenderer.drawPreview(g, preset, ...)` bakes
  a still, motion-free copy of each preset (prop `_pv`, q=1, first line only) into a 64-entry cache freed by `clear()`.
  Tooltips `Look tile: <name>`.
- **Looks are JSON files** (`hologram/HologramLookStore`, common code; client side `client/HologramLooks`). The built-in
  looks are `assets/foxstweaks/looks/<name>.json` (`{"name", "sample", "props"}`) in the order of `_order.json`; the
  hand-written `PRESETS` list is gone. Order of merging: built-in < `config/foxstweaks/looks/*.json` on this machine (a
  config look of the same name replaces the built-in one in place) < the server's own config looks (only add new names;
  they never change what a player's own look means). A bad file or name (`[a-z0-9_-]{1,24}`) is warned and skipped.
  The client reads built-ins through the resource manager (a resource pack can replace or add looks: names missing
  from `_order.json` follow in file order) on every resource reload and from the Creator's ↻ button; common code (the
  `/foxstweaks hologram text` command, `HologramText.preset/normalize`, a dedicated server) reads the same files from
  the jar classpath and installs them lazily. **Sync:** `HologramLooksNetwork` sends the server's config looks on join
  (`foxstweaks:hologram_looks`, registrar "1", `optional()`, skipped for a client without the channel, cap 64 looks /
  64 KB, re-validated by the client); they show as "(server)" / an `S` tile marker and are dropped on disconnect. A
  dedicated server re-reads its folders on `ServerAboutToStartEvent`. **Save look** (Creator "+" next to the Look chip,
  `HologramLooks.save`) writes the layer's style props (no text, no `pre`) to `config/foxstweaks/looks/<first word>[-n].json`
  and reloads; config tiles carry a `C`. Adding a look = drop one JSON file and list it in `_order.json`.
- **Custom fonts** (`client/HologramFonts`): a `font` value with a prefix is not a built-in. `g:<Family>` is a Google
  Fonts family (CSS2 API with a non-browser user agent, which answers with TTF links; the family name is case-sensitive),
  downloaded once on a daemon worker (`foxstweaks-fonts`) to `<gamedir>/foxstweaks/fonts/google/` (only https from
  `fonts.gstatic.com`, 8 MB cap; a missing bold leaves a `-700.none` marker); `sys:<Family>` is an installed font;
  `file:<name>` is `config/foxstweaks/fonts/<name>.ttf|otf` (`<name>-Bold` is its bold). `get` never blocks: while a
  font loads (or when it never arrives, e.g. another player lacks the PC font) the bake uses the built-in in `fontf` and
  marks the `Baked` `pending`; `HologramFonts.generation()` (also moved by a background picture arriving, `assetGen()`)
  makes `baked()`, `FAST` and the look previews re-bake. The Google catalogue (`fonts.google.com/metadata/fonts`, latin
  only, by popularity) is cached 7 days as `catalog.json`. Creator: the dock's font row ends in a *More…* chip and the
  Text tab has *More fonts…*; both open the fonts side panel (tabs Google / This PC / Files, search box `fontSearch`,
  ↓ = not downloaded yet). Picking a Google font also sets `fontf` from its category. `fsx` (0.5-2) squeezes or widens
  every font except `led` via an `AffineTransform`; `worn` (0-1) erodes the baked strip with value noise and speckles.
- **Background picture** (`bgimg` = asset hash, `bgfit` cover/contain/stretch/tile, `bgia` opacity, `bgdim` darken):
  frame 0 of a library asset is painted into the panel after the board pattern and under the frame, clipped to the
  rounded board. It counts as a use in `AssetNetwork.imageUses`, and every save path refuses a hash missing from the
  library (`HologramNetwork.imageProblem`). Creator Board tab, PICTURE section: *Choose picture…* opens
  `HologramAssetScreen` in chooser mode (`chooser(...)`: one click picks, no streams or models). Also new on the board:
  `bg=grunge` (worn paint blotches, scratches, vignette from `bgc`/`bgc2`) and `frame=inset` (thin line inset from the
  edge). The `station` look (GRAND CENTRAL) uses all of them with `g:Playfair Display`.
- **Fonts panel extras:** a fourth tab *★ Mine* lists favourites then recent (`HologramFonts.favourites/recent/toggleFavourite/noteUsed`,
  saved in `<gamedir>/foxstweaks/fonts/mine.json`; `pickFont` notes a pick; right-click a row stars it). Rows draw the
  name in its own font (`HologramFonts.nameTexture`, 64-entry LRU of DynamicTextures, render thread): never for a Google
  font that is not on disk (no download just for a preview), and not when the face cannot draw its own name.
- **Word colour:** while the text box has a selection, `swatches` for key `color` becomes *Word* (tooltip `Word: #hex`)
  and wraps the selection in `[c=hex]..[/c]` (`colourSelection`, one undo step). The selection survives the click
  because `EditBox#setFocused(false)` does not clear it.
- **Relief** (`rel` none/emboss/engrave, `rlf` 0..1, default 0.6): `HologramTextRenderer.relief` shades letter-body
  pixels (alpha >= 96) from the alpha gradient lit from the top left, after `wear`; glow pixels are left alone.
  Checked in `runHologramTextCheck` (top/bottom edge brightness vs flat) and `runHologramSimpleMoreCheck`.
- **Looks keep the picture:** `applyLook` copies `bgimg/bgfit/bgia/bgdim` over the look (`pictureProps`), and look tiles
  call `drawPreview(g, preset, extra, ...)` with those props (cache key includes them).
- **Side panels in simple mode:** *All* (looks) and the fonts panel open in the slot the All settings drawer uses
  (`sidePanel`, right side, `rightX`/`rightW`), never over the middle; opening one from the drawer hides the drawer and
  closing it (✕ / Esc) brings the drawer back (`sideFromDrawer`). Checked in `runHologramSimpleCheck` (`devSide`,
  `devSideX`, `devFontSearch`, Google list + downloads) and the picture in `runHologramSimpleMoreCheck`
  (`HologramAssetScreen.devChooser/devChoose`).
- **Minecraft font** (`font=mc`, first choice in the Creator, label "Minecraft"; the look of sign, wooden, hanging, plain):
  `client/HologramMcFont` reads the game's bitmap font (`font/default.json` and its `reference`s, `bitmap` and `space`
  providers, through the resource manager so packs apply; ttf/unihex are skipped) and turns each lit pixel into a unit
  square, merged per glyph into one `Path2D`. The unit is `max(1, round(px/9))` texture pixels and pen/baseline are rounded
  to whole pixels, so letters are pixel-crisp (check: an mc strip holds <= 3 alpha levels with glow/edge/shadow off, an OS
  font many). `HologramTextRenderer.Line` hides whether a line is an AWT `GlyphVector` or an mc `Laid`, so glow, outline,
  per-letter styles, letter effects, stacked text, arcs and per-line sizes work unchanged. Advance = vanilla's
  (`(int)(0.5 + width * scale) + 1`); bold = the glyph drawn twice one font pixel apart (+1 advance); italic = shear.
  Characters the bitmaps lack fall back to an OS font sized to match. `HologramText.estimate` uses ~0.6 board widths per
  em per character for mc. `HologramMcFont.clear()` runs from `HologramTextRenderer.clear()` (resource reload).
  Dev hook `HologramTextRenderer.devBakeStrip(layer, ppb)` returns the strip image. Not verified: other resource packs'
  fonts, glyph-heavy ttf/unihex text (CJK uses the OS fallback, anti-aliased).
- Check stages 100-109, 140, 141 (`idea-*.png`, text vs. no text on a fixed black board) cover these: arc ends lower than the middle, top line taller than the bottom
  on a fixed black board, loud board brighter than quiet; Creator stages 120-139 click the grid, a tile, a line size and
  colour, the tube font and Music.
- **Per-letter styles** (`hologram/HologramTextMarkup`, pure Java): `[c=hex]`, `[e=hex]`, `[wave]`, `[bounce]`, `[shake]`, `[rainbow]`, `[drop]`, `[pulse]`, `[type]`, `[glitch]`, `[flip]`, `[fire]`, `[flicker]`, `[jelly]`, `[swing]`, `[sweep]`, `[zoom]` tags (bit mask = 1 << index in `FX_NAMES`; `fire` and `rainbow` glyphs bake white and take their colour from the vertex colour; scale effects pulse and flip shrink the quad about its centre), parsed by `HologramTextRenderer.Cfg`; unknown tags stay literal. Bake: glyphs of equal colour+outline are inked together (own glow each); per-glyph styles only when every glyph is one char (`aligned`), else tags are ignored. Letter motion (`lfx`, `lfxs`, `lfxa` props, or tags): only for still text (scroll none, not LED/type/broken); the bake keeps one strip rect per non-space glyph (`Baked.g*`) and `drawLetters` emits one moving quad each. **Back face (`sides`) must use the front letter in the same column (`gmirror`)**, or the two faces leave different gaps and the back text shows through the front (seen as ghost rows). Creator: LETTERS section, `wrapText` wraps the EditBox selection. Check: `runHologramTextCheck` stages 30-39, 40-51 and 53-56.
- **Stacked text** (`dir=v`): each line is a column of letters, columns run left to right, `align` places letters
  inside a column, `ls` is the gap between letters. `valign` (top/middle/bottom) only matters when `h` is larger than
  the text. `HologramText.estimate` must stay in step with the bake's layout (the reach box uses it).
- **Backgrounds** (`bg`): flat ones are painted once into the panel; the patterned ones listed in
  `HologramTextRenderer.tileable` are a tile on a REPEAT-wrapped texture (`Baked.base`/`marks`, `tileW/H`, `radius`), so
  `banim=scroll|rise` move them by UV with no rebake. `banim` shimmer/scan/chase/breathe are quads/tint at draw time
  (`drawShimmer`, `drawScan`, `drawChase`, `boardCol`), speed `bas`. The marks layer and overlay draw as glass at z
  0.001/0.002 over the base (panel type, writes depth).
- **Readability floors**: off-phases never go fully dark (broken neon 0.22, blink 0.28, letter flicker dims to 0.25);
  under a shader pack anything lower made whole words vanish in screenshots. Don't lower them.
- Creator: `T` button, `renderTextShape`: text box, Look row (◂ chip ▸), then five tabs (`TEXT_TABS`, static `textTab`,
  `devTextTab`): Text, Motion, Letters, Board, More. Controls are `seg` (segmented choice, tooltip `Label: value`, or
  `key: value` when unlabeled, e.g. `bg: stripes`), `toggles` (`Label (on/off)`) and `swatches` (`Label: #RRGGBB`);
  dependent rows (speed, colour 2, badge colour, mount length) only render when they apply, so a check must click the
  parent first and wait a frame. Command `/foxstweaks hologram text <preset> [text...]`.
- **Dev check**: (`-PcreatorOnly` runs just the Creator's text tabs, `checks.py` picks that part) `build.bat runHologramTextCheck` (`run-hologram-text/`, run on rig with `-Wait`): draws every preset against
  an empty baseline, checks the ticker scrolls, letter effects move, stacked text is taller than wide, valign moves the
  text, every board animation changes between two frames, walks every Creator tab, then closes the Creator (its live
  preview would replace the close-up layers) and records the close-ups. Screenshots in `run-hologram-text/screenshots/`. Not verified: shader packs,
  the Creator panel in a live client, many text layers at once.

**The Creator's text field shows letters, not codes** (`hologram/HologramTextEdit`): each visible letter carries its
`HologramTextMarkup.Style`, `↵` stands for `\n`, and `raw()` writes the tags back, so what is stored is unchanged. `textTyped`
carries styles over an edit, `styleLetters` restyles the selection, `textLetters` (the box's formatter) colours them and
underlines animated or outlined ones. The *Codes* chip switches the field to the stored text. Selection indices in checks are
visible letters (`devSelectText`), also with tags in the text.
