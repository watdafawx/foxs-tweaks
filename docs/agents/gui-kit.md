# AE2-Style GUI Kit

How to reproduce the Spawn Ward screen's AE2-native look (light, AE2 Darkmode, and procedural fallback when AE2 is absent or polarity is overridden) in any other screen of this mod (or another NeoForge 1.21.1 mod) without compiling against AE2 classes.

Reference implementation:
- `src/main/java/dev/watdafawx/foxstweaks/client/SpawnWardTheme.java`
- `src/main/java/dev/watdafawx/foxstweaks/client/SpawnWardScreen.java`

### 1. Zero compile-time AE2 dependency

Do not import `appeng.*` classes. Instead, read AE2's resources through `Minecraft.getInstance().getResourceManager()` and vanilla's `GuiGraphics`:
- Panel: `ae2:textures/guis/background.png` (256x256, nine-sliced with a 4 px border).
- Buttons: `WidgetSprites` pointing at `ae2:button`, `ae2:button_disabled`, `ae2:button_highlighted`, drawn with `gg.blitSprite(...)`. Minecraft's GUI sprite atlas applies AE2's `.mcmeta` 3 px nine-slice automatically and picks up any resource pack override (such as AE2 Darkmode).
- Text fields: `ae2:textures/guis/text_field.png` (128x128 sheet containing three 128x12 horizontal strips: `y=0` active, `y=12` disabled, `y=24` focused), nine-sliced with borders `L=2, R=2, T=3, B=1`.
- Palette: `ae2:screens/common/palette.json` (`DEFAULT_TEXT_COLOR`, `MUTED_TEXT_COLOR`, `ERROR`, `TEXTFIELD_TEXT`, `SELECTION_COLOR`).
- Check presence via `rm.getResource(AE2_PANEL).isPresent() && rm.getResource(AE2_PALETTE).isPresent()`.

### 2. Automatic Light / Dark + Live Toggle

Keep a 3-state client config enum (`AUTO`, `LIGHT`, `DARK`) and resolve into 3 skins (never fall back to vanilla's mismatched grey `popup/background` / `widget/button` widgets):
- `AE2_TEXTURES`: used whenever AE2 is installed and the desired polarity matches the active resource pack (`AUTO`, or `LIGHT` over light AE2, or `DARK` over Darkmode).
- `PROCEDURAL_LIGHT` / `PROCEDURAL_DARK`: original code-drawn beveled rectangles (`GuiGraphics#fill`) matching AE2's 1 px outer border + 1 px top/left highlight + 2 px bottom/right bevel, used when the player forces the opposite polarity OR when AE2 is not installed (`AUTO` defaults to `PROCEDURAL_DARK`; never bundle third-party Darkmode textures).
- Cycle order on the top-right 16x16 icon button: `AUTO -> opposite of active pack -> same as active pack -> AUTO`, so the first click always visibly flips light/dark. Icons live in `assets/foxstweaks/textures/gui/spawn_ward_theme_icons.png` (36x24: three 12x12 native 1:1 pixel-art sprites for Auto, Sun, Moon; row 0 for dark buttons, row 1 for light and bright hover buttons).
- **Per-screen GUI scale button**: place a compact `62x16` `Scale: Game / Auto / Nx` button directly left of the theme toggle (`left + W - 92, top + 7`), backed by a `ClientConfig` int (`0 = Game, -1 = Auto, 1..6 = fixed`) and registered in `HologramEditorScale` (`ownScale` + `target`) so the window swaps scale only while the screen is open and restores the player's vanilla scale on close.

### 3. Typography & Contrast Rules (No Dark-Shadow Eyesores)

- **Never use drop shadow (`shadow = false`)** on titles, subtitles, labels, buttons, fields, or pills. Drop shadow on dark text over a light silver panel makes text look muddy and double-struck, and our dark skins have >= 5:1 contrast without shadows.
- **Left-align the header** (`left + 10, top + 8` title, `top + 19` subtitle) so the top-right scale + theme controls (`left + W - 92..W - 10, top + 7`) never collide with titles.
- **Sample real surface pixels at load time** (`NativeImage.read` on the center of `background.png`, `button*.png`, `text_field.png`) and pass every foreground colour through a WCAG AA solver (`ensureContrast(fg, actualBg, minRatio)` >= 4.5:1):
  - AE2 Light's raw `MUTED_TEXT_COLOR` (`#878fa5` on `#cbccd4`) is only 2.02:1 and raw `AE2Button` white (`#f2f2f2` on `#9a9fb4`) is 2.35:1; Darkmode's raw `ERROR` (`#ce2401` on `#42434b`) is 1.82:1; `button_highlighted.png` is bright icy blue (`#9cd3ff`) in BOTH light and dark packs. Sampling the actual surfaces fixes all four automatically for any resource pack.
- **Match AE2's button bevel depth**: on 18 px buttons (top bevel 2 px, bottom bevel 3 px, 13 px fill), place 7 px glyph baselines at `getY() + 5 + yOff` and 12 px status pills at `getY() + 3 + yOff`, with `yOff = 0` (normal), `+1` (hovered or disabled). Place adjacent 16 px `WardEditBox` fields at `rowY + 1` with `textY = getY() + 4` and row/axis labels at `rowY + 5` so every label, field, and button on a row shares one exact pixel baseline.
- **Hover & focus**: drive hover state with `isHovered()` (not `isHoveredOrFocused()`), and only draw a keyboard focus ring when `Minecraft.getInstance().getLastInputType().isKeyboard()` is true so mouse clicks never leave a stuck outline.

### 4. Widgets & Layout Rhythm

- **Toggle & cycle buttons (`WardToggleButton` / `WardValueButton`)**: left-aligned label (`getX() + 6`) + right-aligned 12 px recessed jewel-toned status pill (`ON` `#6EFF92` on `#14341D` = 10.6:1; `OFF` `#FF9696` on `#3D1619` = 7.6:1; distinct semantic pills for cycling values such as `Only me` sapphire `#A2C8FF` on `#1C2947`, `My FTB team` teal `#72F0F5` on `#12363A`, `Anyone` amber `#FFD26E` on `#3E290D`; dimmed `#242731` pill when disabled). 12 px height gives lowercase descenders (`y`, `g`, `p`) clean breathing room above the pill border while matching the label baseline.
- **Section dividers**: 2 px etched groove (`dividerDark` 1 px over `dividerLight` 1 px).
- **Inset displays / previews**: 1 px top/left shadow + 1 px bottom/right highlight frame around `#151822` fill (recessed ME monitor look).
- **Compact sizing**: keep standard modal panels <= `344 x 238` so they fit cleanly at GUI scale 3 (1920x1080), GUI scale 2 (1920x1080), and smaller windows (854x480 @ scale 2 = 427x240) with zero clipping.
- **Draft state**: hold editable values in a small mutable `Draft` object outside `init()` so window resizes, GUI scale changes, and temporary in-world pickers never lose typed edits.
