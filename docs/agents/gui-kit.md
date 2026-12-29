# AE2-Style GUI Kit

How to reproduce the Spawn Ward screen's AE2-native look (light, AE2 Darkmode, and procedural fallback when AE2 is absent or polarity is overridden) in any other screen of this mod (or another NeoForge 1.21.1 mod) without compiling against AE2 classes.

Shared widgets live in `Fox-UI/src/main/java/io/github/watdafawx/foxui/`. This mod bundles the pinned Maven artifact in `gradle/fox-ui`. Popovers, the display menu, preferences and GUI scale are Fox UI classes too (since 1.3.0); the only kit file here is the adapter `client/kit/FoxKit`: `FoxKit.POPOVERS` (this mod's `KitPopovers`, with all its NeoForge event hooks in `FoxKit.init()`), `FoxKit.PREFS` (theme in `ClientConfig.SPAWN_WARD_THEME`, glass in `guiGlass`, per-screen scales in `config/foxstweaks-screen-scale.properties`). Load a theme with `FoxKit.PREFS.load()`. Consumer guide: `Fox-UI/docs/popovers.md`. Never copy a library class back into this mod. Fox UI is inspired by Applied Energistics 2 by Team AppliedEnergistics and the AE2 Darkmode 1.4 resource pack.

### Fox UI setup and updates

Fox UI is its own repo, `X:\Dev\Minecraft\Fox-UI` ([watdafawx/Fox-UI](https://github.com/watdafawx/Fox-UI)). This mod never compiles its source: `build.gradle` reads `io.github.watdafawx:fox-ui-neoforge:${fox_ui_version}` from the local Maven folder `gradle/fox-ui` (an `exclusiveContent` repository) and ships it jar-in-jar, so players need no separate download. A fresh clone builds with nothing extra; the source zip beside the pin rebuilds Fox UI offline.

To take a new Fox UI version:

1. In `Fox-UI`, check the branch and that `version` in its `gradle.properties` is the one you want (never rebuild a published version with different code).
2. Build it with this mod's JDK: `JAVA_HOME=X:/Dev/Minecraft/foxs-tweaks/toolchain/jdk-21.0.12.1+1 ./gradlew bundle` (writes `build/repo`).
3. `pwsh -NoProfile -File scripts/Sync-FoxUI.ps1 ../foxs-tweaks` copies the jar, pom and source zip into `gradle/fox-ui` and sets `fox_ui_version`. For a version that is already released, pin the published files instead (jar and pom from the `maven` branch of the Fox-UI repo, zip from its GitHub release): a local rebuild has the same classes but can differ in text-file line endings, so its hash does not match.
4. `git rm` the previous version's folder and source zip under `gradle/fox-ui`, then `build.bat build` (add `--offline` if a Maven host times out) and check `META-INF/jarjar/fox-ui-neoforge-<version>.jar` is in the built jar.
5. Fix any API changes in `client/kit/FoxKit` and the screens, bump `mod_version`, and note the Fox UI version in the CHANGELOG.

Wider changes to a widget's look belong in Fox UI, not here; screens pick them up on the next sync.
- `KitColorPicker.java` (Fox UI 1.8.0): colour wheel, brightness, hex field, optional Mix and typeable hue / saturation / brightness. A widget for any screen or `KitPopover`; an immediate-mode screen calls `draw(g, x, y, host)` and supplies hit boxes and slider rows, as the Hologram Creator's colour popover does.
- `GuiKitTheme.java`: skin resolution (`AE2_TEXTURES` / `PROCEDURAL_LIGHT` / `PROCEDURAL_DARK`), AE2 palette & surface pixel sampling, WCAG AA contrast solver, reusable `PillColors` presets, and panel/overlay/button/field/divider/inset/pill/scrollbar drawing helpers.
- `KitButton.java`: beveled button with WCAG contrast, zero drop shadow, `isHovered()` hover state, keyboard-only focus ring, optional crosshair icon, optional `selected`/`primary` accent, and optional scroll-wheel handler.
- `KitToggleButton.java`: left-aligned label + right-aligned 12 px backlit status pill (`ON`/`OFF` or custom on/off words, optional `warnWhenOff` border).
- `KitValueButton.java`: left-aligned label + right-aligned semantic coloured pill via caller-provided `Supplier<Component>` and `Supplier<GuiKitTheme.PillColors>`.
- `KitEditBox.java`: AE2 `text_field.png` / procedural beveled text box with shadowless text, blinking cursor, selection highlight, and optional placeholder text.
- `KitSlider.java`: recessed horizontal integer slider with coloured progress fill, shadowless WCAG-checked label/value readout, drag and scroll-wheel nudging (`Shift = 5`).
- `KitSwitch.java`: AE2's 22x12 sliding switch (the `checkbox.png` "checkbox" sprites: knob left = off, blue track + knob right = on) with an optional label. Use for a setting that is on or off.
- `KitCheckbox.java`: AE2's 14x14 tick box (the `checkbox.png` "radio" sprites) with an optional label. Use for an item you tick in a list or form.
- `KitScrollbar.java`: draggable vertical scrollbar with AE2's fixed 15 px scroller thumb (`BIG_W` 12 px or `SMALL_W` 7 px), track click jumps, wheel via `scroll(delta)`. `setRange(min, max, wheelStep)` then `setValue` each frame to follow a list that scrolls other ways. Add it with `addWidget` and call `render` yourself when the list is drawn after `super.render`.
- `KitTrackSlider.java`: `[label][track with draggable handle][value]` slider; the handle is a themed button, so AE2's own button sprite on AE2. `KitSlider` stays the compact progress-bar flavour.
- `KitRail.java` + `KitRailButton.java`: a rail of icon (or icon + label) buttons: kit button plates in a recessed gutter, lit selected entry with an accent bar on the content-facing edge. Use for any column or row of icon-only switches that would otherwise read as floating icons (the Data Workbench sidebar).
- `KitIconButton.java`: button showing one AE2 icon; always give it a tooltip (it is also the narration text).
- Kit-owned icons (`KitSprites.Icon` SUN, MOON, STAR, STAR_OUTLINE, SLIDERS): `textures/gui/kit_icons_mono.png`, a 96x16 sheet (six 16 px columns) of white and grey glyphs, 9 to 10 px each so there are always 3 to 4 px of padding in the cell (never crowd a button edge), drawn by `Fox-UI/scripts/icons/make_kit_icons_mono.py` in AE2's flat monochrome style tinted with the supplied foreground colour, including gold for bookmarked stars. COG and SETTINGS share the eight-tooth gear in kit_controls.svg. Icon buttons are never smaller than 15 px (`KitDisplayMenu#trigger`), and a header's controls share one height so they line up (the Asset screen uses 16 for all of them). The Attribute Dial's inventory button is a kit `KitIconButton` with the SLIDERS glyph.
- `KitPopover.java` (Fox UI): floating panel anchored to a widget with a caret pointing at it. `addMenuItem(label, action)` stacks full-width buttons; `add(widget, relX, relY)` hosts any kit widgets; `content(renderer)` draws free-form content; `toggle(anchor, Side.BELOW, width, height)` opens it. Modal while open: a click outside closes it and goes no further, Esc closes it before the screen. In `init()` a screen calls `.attach(FoxKit.POPOVERS, this)`; `FoxKit` draws it after the screen and gives it mouse, key and typed-character events first. Shown on `KitShowcaseScreen`.
- `KitDisplayMenu.java` (Fox UI): the cog button. `new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, screen, theme, onTheme, binding)` opens a popover with Light / Dark, the Frosted Glass switch and the screen's own GUI scale. Ctrl+click on the cog flips light/dark, Shift+click steps the scale; the hover tooltip lists both and is hidden while the popover is open. `addButton(label, action)` adds a screen-only row. The screen `implements KitScaled` and returns the same `KitScaleBinding` from `scaleBinding()`: `HologramEditorScale.*Binding()` for screens that keep their scale in the client config, `FoxKit.PREFS.scales().forScreen(key, fitW, fitH)` for the rest. The library's `KitScale` swaps the window scale while the screen is open and restores the game's on close.
- `KitTrackSlider.java` also takes `formatter(IntFunction<String>)` for named steps and `onCommit(IntConsumer)` (fires on release, or at once for wheel/keys).
- `KitSprites.java`: the shared sprite helpers. `Icon` enum = cells of AE2's `states.png` (16x16 each) with an original pixel-mask fallback; `drawIcon`, `drawMask`, `drawSlot` (AE2's 18x18 item slot cell), `drawButtonRail` (AE2's `vertical_buttons_bg`, nine-sliced 2 px top / 4 px bottom).
- `client/dev/KitShowcaseScreen.java`: every component on one screen (dev only). `GuiKitPreviewCheck` opens it in light and dark and drives each widget; `KitShowcaseAe2Shot` (`build.bat runKitAe2Shot`, game dir `run-ward/`) renders it on AE2's real textures with and without the Darkmode pack.

Reference screens using the kit:
- `client/SpawnWardScreen.java` (modal panel + top-down preview + `SpawnWardPicker` + `KitDisplayMenu`)
- `client/AttributeDialScreen.java` (two-column panel + recessed attribute list + slider + preset chips)
- `client/SpawnAnchorScreen.java` (compact modal panel + recessed chunk grid + semantic tier pill)
- `client/ToggleScreen.java` (compact floating tooltip overlay via `drawOverlayBox` + backlit pills + vanilla slots)
- `client/terraform/FlattenWandScreen.java` & `client/terraform/BiomeWandScreen.java` (side-docked panels keeping live 3D world previews unblurred)

### 1. Zero compile-time AE2 dependency

Do not import `appeng.*` classes. Instead, read AE2's resources through `Minecraft.getInstance().getResourceManager()` and vanilla's `GuiGraphics`:
- Panel: `ae2:textures/guis/background.png` (256x256, nine-sliced with a 4 px border).
- Buttons: `WidgetSprites` pointing at `ae2:button`, `ae2:button_disabled`, `ae2:button_highlighted`, drawn with `gg.blitSprite(...)`. Minecraft's GUI sprite atlas applies AE2's `.mcmeta` 3 px nine-slice automatically and picks up any resource pack override (such as AE2 Darkmode).
- Text fields: `ae2:textures/guis/text_field.png` (128x128 sheet containing three 128x12 horizontal strips: `y=0` active, `y=12` disabled, `y=24` focused), nine-sliced with borders `L=2, R=2, T=3, B=1`.
- Palette: `ae2:screens/common/palette.json` (`DEFAULT_TEXT_COLOR`, `MUTED_TEXT_COLOR`, `ERROR`, `TEXTFIELD_TEXT`, `SELECTION_COLOR`).
- Check presence via `rm.getResource(AE2_PANEL).isPresent() && rm.getResource(AE2_PALETTE).isPresent()`.

### 2. Automatic Light / Dark + Live Toggle

Keep one shared 3-state client config enum (`ClientConfig.SPAWN_WARD_THEME`: `AUTO`, `LIGHT`, `DARK`) and resolve into 3 skins (never fall back to vanilla's mismatched grey `popup/background` / `widget/button` widgets):
- `AE2_TEXTURES`: used whenever AE2 is installed and the desired polarity matches the active resource pack (`AUTO`, or `LIGHT` over light AE2, or `DARK` over Darkmode).
- `PROCEDURAL_LIGHT` / `PROCEDURAL_DARK`: original code-drawn beveled rectangles (`GuiGraphics#fill`) matching AE2's 1 px outer border + 1 px top/left highlight + 2 px bottom/right bevel, used when the player forces the opposite polarity OR when AE2 is not installed (`AUTO` defaults to `PROCEDURAL_DARK`; never bundle third-party Darkmode textures).
- The cog menu offers Light and Dark; Ctrl+click on the cog flips them. `AUTO` stays the default until a player picks one.
- Pass a `Supplier<GuiKitTheme>` (e.g. `this::currentTheme`) to every kit widget so a theme or glass change flips the entire screen live without rebuilding widgets. A screen that caches its theme must also compare `theme.glass` with `FoxKit.PREFS.glass()`, because glass can change on another screen.
- **Per-screen GUI scale** lives in the cog menu, not in a button of its own (see `KitDisplayMenu` above). `0 = Game, -1 = Auto, 1..n = fixed`.

### 3. Typography & Contrast Rules (No Dark-Shadow Eyesores)

- **Never use drop shadow (`shadow = false`)** on titles, subtitles, labels, buttons, fields, sliders, or pills. Drop shadow on dark text over a light silver panel makes text look muddy and double-struck, and our dark skins have >= 5:1 contrast without shadows.
- **Left-align the header** (`left + 10, top + 8` title, `top + 19` subtitle) so the top-right scale + theme controls never collide with titles.
- **Sample real surface pixels at load time** (`NativeImage.read` on the center of `background.png`, `button*.png`, `text_field.png`) and pass every foreground colour through the WCAG AA solver (`GuiKitTheme.ensureContrast(fg, actualBg, minRatio)` >= 4.5:1):
  - AE2 Light's raw `MUTED_TEXT_COLOR` (`#878fa5` on `#cbccd4`) is only 2.02:1 and raw `AE2Button` white (`#f2f2f2` on `#9a9fb4`) is 2.35:1; Darkmode's raw `ERROR` (`#ce2401` on `#42434b`) is 1.82:1; `button_highlighted.png` is bright icy blue (`#9cd3ff`) in BOTH light and dark packs. Sampling the actual surfaces fixes all four automatically for any resource pack.
- **Match AE2's button bevel depth**: on 18 px buttons (top bevel 2 px, bottom bevel 3 px, 13 px fill), place 7 px glyph baselines at `getY() + 5 + yOff` and 12 px status pills at `getY() + 3 + yOff`, with `yOff = 0` (normal), `+1` (hovered or disabled). Place adjacent 16 px `KitEditBox` fields at `rowY + 1` with `textY = getY() + 4` and row/axis labels at `rowY + 5` so every label, field, and button on a row shares one exact pixel baseline.
- **Hover & focus**: drive hover state with `isHovered()` (not `isHoveredOrFocused()`), and only draw a keyboard focus ring when `Minecraft.getInstance().getLastInputType().isKeyboard()` is true so mouse clicks never leave a stuck outline.

### 4. Widgets & Layout Rhythm

- **Toggle & cycle buttons (`KitToggleButton` / `KitValueButton`)**: left-aligned label (`getX() + 6`) + right-aligned 12 px recessed jewel-toned status pill (`PILL_ON` `#6EFF92` on `#14341D` = 10.6:1; `PILL_OFF` `#FF9696` on `#3D1619` = 7.6:1; semantic presets `PILL_SAPPHIRE`, `PILL_TEAL`, `PILL_AMBER`, `PILL_VIOLET`, `PILL_SLATE`; dimmed `PILL_DIS_ON`/`OFF`/`NEUTRAL` when disabled). 12 px height gives lowercase descenders (`y`, `g`, `p`) clean breathing room above the pill border while matching the label baseline.
- **Section dividers**: 2 px etched groove (`drawDivider` / `drawVerticalDivider`: `dividerDark` 1 px over `dividerLight` 1 px).
- **Inset displays / lists / previews**: `drawInsetFrame` draws a 1 px top/left shadow + 1 px bottom/right highlight frame around `#151822` (ME monitor cutout) or `theme.wellBg` (scrollable list well).
- **Floating overlays**: for tooltip-style popups (like `ToggleScreen`), use `drawOverlayBox` instead of a full modal panel, and leave any vanilla item slots with vanilla slot art.
- **Compact sizing**: keep panels comfortably within `640 x 360` (1920x1080 @ GUI scale 3) and `960 x 540` (GUI scale 2); keep standard modals <= `344 x 238` where possible so even 854x480 @ scale 2 fits with zero clipping.
- **Draft state**: hold editable values in a small mutable `Draft` object outside `init()` so window resizes, GUI scale changes, and temporary in-world pickers never lose typed edits.

### 5. Screens that use the kit

Spawn Ward / Rain Shield, Attribute Dial (draggable `KitScrollbar`, as in the Biome wand and FPS report lists), Mob & Chunk Loader, enchant/affix toggle overlay, Terrain Flattener and Biome Changer wands, Tick Monitor, FPS report and perf overlay, Large Toolbox (+ equip wheel text), Tag bus editor, Data Workbench chrome and Recipe Studio (through `WorkbenchLook`/`WorkbenchUi`, which read the kit theme so every Workbench tab follows it), the small Hologram screens (`HologramUi` is backed by the kit) and the three big Hologram screens.

**The big Hologram screens (`HologramCreatorScreen`, `HologramScreen`, `HologramPickerScreen`)** are drawn in immediate mode with their own flat palette, not kit widgets. `HologramSimpleTheme.refresh()` recomputes that palette (panel, surfaces, text, accent, outlines, danger) from `GuiKitTheme` (light or dark, contrast-checked); each screen copies it into its non-final palette fields in `refreshPalette()`, called at the top of `init()` and after the theme changes (Creator menu: Editor > Theme). To skin another immediate-mode screen the same way: make its colour constants non-final, assign them from `HologramSimpleTheme` in a `refreshPalette()`. The sweep also moved the toolbar, right rail, hairlines, accent and danger colours onto the theme (`panelA`/`wellA`/`hair`/`accentA` helpers); decorative colours (cards, swatches, axis and timeline colours) stay fixed on purpose.

### 6. AE2 small-element sprites (for adding a component)

All of these are read from `ae2:*` by whichever pack is active, only when `GuiKitTheme.skin == AE2_TEXTURES`; every one has an original fallback. Never bundle AE2 Darkmode art.
- **Scrollers**: GUI sprites `ae2:big_scroller` (12x15), `ae2:small_scroller` (7x15) and their `_disabled` variants, drawn with `blitSprite` at exactly that size (no nine-slice).
- **Switch and checkbox**: `ae2:textures/guis/checkbox.png` (64x64). Switch 22x12: off `(0,28)`, off + focus `(22,28)`, on `(0,40)`, on + focus `(22,40)`. Tick box 14x14: off `(28,0)`, off + focus `(42,0)`, on `(28,14)`, on + focus `(42,14)`.
- **Icons and slot**: `ae2:textures/guis/states.png` (256x256, 16x16 cells). Only invalid uses a native icon cell. Arrows, clear, check, locks and help use the paths in `Fox-UI/scripts/icons/kit_controls.svg` on every skin. Export at 480x48 to `textures/gui/kit_controls.png` (ten 48 px cells rendered at 16 GUI px). The checkbox keeps its own original tick mask in procedural mode. **Many cells are empty** (magenta in the montage), e.g. `(16,128)` is not a tick, so check a cell on the real sheet before adding it. Item slot cell: `(192,192)` 18x18. Other cells seen: sort by name/amount `(0/16, 64)`, priority `(144,64)`, fullness `(0/16/32, 80)`, fuzzy modes `(0..64, 96)`, whitelist/blacklist `(32/48, 128)`; 8x8 `S_*` icons start at `(224,192)`.
- **Button rail**: GUI sprite `ae2:vertical_buttons_bg` (21x26, nine-slice border top 2, bottom 4, left/right 0). It is framed on top, left and bottom and **open on its right**, so it goes against the LEFT edge of a panel (width = button + 6, buttons 3 px in); on a right edge it shows its open side outward.
- **Tabs** are not a component: use `KitButton.setSelected(true)` (light blue key).
- **States** (Fox UI 1.7.0): a state recolours the whole key and never its shape: selected = light blue (`btnSelected*`), hovered = lighter
  grey, disabled = flat and faint, primary = dark blue with white text (`setPrimary`, one per screen). A chosen button stays active; do not
  use `active = false` for "chosen". Draw your own keys with `drawButtonBg` / `drawPrimaryButton`, never a lit edge or underline.
- **Blur** (Fox UI 1.7.0, `guiGlassBlur`): `FoxKit.frost` blurs the world once per frame; `KitScaled` screens get it by themselves, others call
  it. A screen that needs the world sharp returns false from `blursWorld()`. `GameRendererBlurMixin` holds back vanilla's blur meanwhile.
- Not worth copying: `extra_panels.png` (inset panel and 3x3 grid panel) and `pattern_modes.png`; `drawInsetFrame` and `drawPanel` already cover them.

### 7. Fix it in one place (what every screen must call)

Layout facts live in the kit, not in screens, so changing one spot changes every screen:
- **Button text position**: `theme.buttonTextY(y, h, active, hovered)` (never `y + 5 + ...` or `(h - 8) / 2`). It is centred on the *lit surface* of AE2's button for that state (disabled aligns with resting, hover moves down 1 px). `theme.centredTextY(y, h)` for flat, unbevelled boxes. `buttonTextYOffset` is the single source both use.
- **Text fields**: `KitEditBox` (AE2 field look) or `PlainEditBox` (vanilla field a screen paints its own background for). Since Fox UI 1.3.0 `PlainEditBox` looks vanilla (shadowed) until `setShadowless(true)`: call it on every one made here. A shadowless one draws itself, so mixins into `EditBox.renderWidget` do not run on it.
- **Centred text**: `HologramUi.drawCentered` or `drawString(..., false)`. `drawCenteredString` and the 5-argument `drawString` always shadow. `uv run python scripts/lint-gui-text.py` fails on any of those outside its allow list (add a file there only with a reason: light text on a fixed dark surface, world overlays, other mods' screens).
- **Insets and corners**: `drawInsetFrame`, `drawPanel`, `drawButtonBg`, `drawSlot`, `drawButtonRail` in `GuiKitTheme` / `KitSprites`.
- A screen that drew its own button label with a hand-tuned offset must be moved onto `buttonTextY`, otherwise it will not follow a change to the kit.
- **Dev checks run at 1920x1080.** `client/dev/Dev1080p` sizes the window for every `foxstweaks.*Check`, `*Shot` and `*Preview` task, so overlaps show up at the size screens are judged at. `GuiKitPreviewCheck` fails when an icon button overlaps any other widget on a previewed screen.
- `KitWindowDrag` (Fox UI 1.6.0): drags a panel around its screen and remembers the place; right click puts it back. Get one from `FoxKit.windowDrag(key)` (used by the Magnetar screen).
