# Settings screen (`client/settings/`)

Fox's own config screen: features by kind at the left, features in the middle, the chosen one's settings at the right.
`ConfigScreenKeys` opens it from the Mods list "Config" button and `FoxsTweaksKeys.OPEN_CONFIG` (unbound). NeoForge's generated
screen is unchanged and one press away: the cog, then "Plain list of all settings" (`ConfigScreenKeys.generated`).

| Class | What |
|---|---|
| `SettingsCatalogue` | The contents: every config value once, under a feature. Also which mods it needs, when a change works, whom it is for |
| `Setting` | One value: control kind, range, choices, label and help, all read from the `ModConfigSpec` and `foxstweaks.configuration.<key>` |
| `SettingsSession` | Values while the screen is open, saving, what changed, what is locked |
| `SettingRows` | A setting's row and its controls |
| `HudSpotPicker` | The small picture of the screen for the three HUD positions; places come from the HUD classes themselves |
| `SettingsLinks` | The features' own screens |
| `SettingsScreen` | Columns, search, "Changed", "Not installed", the review window |

**A new config value** needs, besides its `foxstweaks.configuration.<key>` label: its name in a `group` (or as `master`) in
`SettingsCatalogue`, `needs(...)` for its mods, `when(...)` unless a change works at once, and `scope(...)` if it is in the common file.
A forgotten one shows under "Other" and fails `runSettingsCheck`. New texts are `foxstweaks.settings.*`; an enum that is not a
`TranslatableEnum` needs `foxstweaks.settings.option.<key>.<value>`.

Traps:

- **Saving.** `set` works at once, the files are written when the screen goes away (`removed()`, so also when another screen opens over
  it). FML reads a file again about a second after a save and drops what was set in between; `SettingsSession` therefore keeps each
  change until its own save.
- **The world file** can only be changed in a singleplayer world that is not open to LAN; NeoForge forbids the rest. From the main menu it
  is not loaded, so the defaults are shown, locked.
- **Fox UI rows** measure a filling child's height at the whole row's width, so wrapped text next to a control overlaps the line below.
  Give the text a fixed width (`SettingRows.beside`).
- **The wheel** goes straight to the lists: sliders and steppers would take it and change settings.
- `Setting` and `SettingsCatalogue` use no Minecraft client class, so the check runs on a server.

Checks: `build.bat runSettingsCheck` (headless, no mods: each value exactly once, all texts there). `build.bat runSettingsShot` (rig,
`run-settings/`: the mods of `run-quantum-packs-ui` plus Curios, Relics, OctoLib, Architectury, Apotheosis, Placebo, Apothic Attributes and
Enchanting, Enchanting Infuser, Puzzles Lib, Mekanism, Create, Botany Pots, Bookshelf, Prickle, Logistics Networks, Ars Nouveau, Shrink,
PolyLib, TorchMaster, FTB Library): pictures at GUI scales 2 and 3, and whether changes land in the right file.
