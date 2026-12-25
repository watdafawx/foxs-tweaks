# Tag bus editor (ExtendedAE)

Scope: `client/tagbus/*`, `mixin/ExtendedAeTagBusScreenMixin`, `client/compat/TagBus{Jei,Emi}Plugin`,
`client/dev/{TagBusCheck,RecipeDrag}`. Split out of [AGENTS.md](../../AGENTS.md), which holds the rules every change follows
(optional dependencies, builds, rig). Read that first.

### What it is

An *Editor* button on ExtendedAE's Tag Storage Bus and Tag Export Bus screens opens a large editor for the bus's two
filter expressions (whitelist, blacklist). Client-side only; toggle `tagBusEditor` (integrations section). Written
against ExtendedAE 2.2.44 (`curse.maven:extendedae-892005:9884657`, compile only, plus Glodium for its widget's
superclass).

### Simple slot view (`TagBusSimple`)

The default look of both bus screens: 18 include and 9 exclude slots drawn over ExtendedAE's two boxes, which are only
hidden (`visible = false`, focus cleared, re-applied every frame). The data stays the two expression strings, so there is
no server side: slots read a flat `a | b | c` list and write one back through `foxstweaks$setFilter`. Anything else
(`&`, `!`, brackets, problems, too many terms) shows the text boxes and greys out the toggle. The Text / Slots toggle
sits at GUI (134, 115), right of "Inventory" (the title row is full); the choice lasts for the session.
Drawing is `ContainerScreenEvent.Render.Foreground` (above AE2's labels, below tooltips); clicks and the wheel are
cancelled over the whole panel, or `GuiTagStorageBus.mouseClicked` would clear a hidden box on right-click.
JEI (ghost handler registered by class name) and EMI (generic drag-drop handler) drop onto `TagBusSimple.targets`.
The option list and cycling icon are shared with the Tag Card (`TagPickUi`). Gated by `tagBusEditor` like the Editor.
`SOURCES` remembers which item a term came from; after a restart the first item the term covers stands in.

### How it reaches ExtendedAE (and nothing else does)

- `mixin/ExtendedAeTagBusScreenMixin` (client list, string targets `GuiTagStorageBus` + `GuiTagExportBus`,
  `remap = false`) shadows both screens' private final `filterInputs` / `filterInputs2` (`MultilineTextFieldWidget`)
  and makes the screen implement `TagBusScreenAccess`. It is the only class that names an ExtendedAE type; without
  ExtendedAE the targets are missing and Mixin skips it (`required: false`).
- `TagBusClient` (registered from `FoxsTweaks` behind `isLoaded("extendedae")`) adds the button on
  `ScreenEvent.Init.Post` when `screen instanceof TagBusScreenAccess`. Neither bus screen overrides `init()`.
  Button: 40x12 at GUI-relative (108, 3), between the title and AE2's priority tab (152, -5, 20x20).
- **Saving** = `foxstweaks$setFilter` -> the box's own `setValue`: it filters to the box's character set, cuts to
  1024 and fires the responder, which sends ExtendedAE's `CEAEGenericPacket("set", text, white)`. No new packet.
  The server menu copies it to the part (`setTagFilter`) when the menu closes.

### Screen lifecycle

The editor replaces the bus screen with `setScreen(editor)` and keeps it as `parent`. That runs the client menu's
`removed()` but sends no close packet, so the server container stays open (JEI's recipe screen does the same).
Done / Esc save and `setScreen(parent)`; the bus screen re-inits and its boxes keep their values. Left any other way,
`removed()` still saves and `TagBusClient.watchMenu` closes the container once no screen (or an unrelated one) is
showing, so the server is never left with an orphan menu.

### Filter language (`TagExpression`)

Reproduces ExtendedAE's `TagPriorityList` + `TagExpParserV2` exactly, but keeps token positions for colouring:
all whitespace is removed first (so `a b` is ONE term `ab`: warned as "glued"); `&&`/`||` collapse; terms are
`[a-z0-9_\-./:*]`; `!` > `&` > `^` > `|`; any structural error makes the expression invalid and **an invalid active
list accepts nothing**. A term matches an input when equal, or as a regex with `*` -> `.*` (`.` matches any char).
Inputs: item tags + block tags (block items) + item id; fluid tags + fluid id; other key types never match.
Bus decision: both lists blank -> everything; whitelist active needs eval 1; blacklist active needs eval -1.
The vanilla box blocks `-` (valid in ids): the editor stores it as `.` and lowers upper case; other characters
are refused with a status message; paste is sanitised and cut to 1024 with a warning.

### Editor (`TagBusEditorScreen`)

- Own GUI scale via `HologramEditorScale` (`tagBusBinding()`, returned by the screen's `scaleBinding()`; Auto fits
  520x330, `TAG_FIT_*`), pref in `config/foxstweaks-tagbus.properties` (`TagBusEditorPrefs`).
- Text: a `MultilineTextField` subclass (`TagTextField`) for cursor/selection/wrap; the screen draws the text itself
  (colours per token, wavy underlines red = error / yellow = warning with a tooltip, matched parentheses,
  selection). Unknown exact terms and wildcards matching nothing are warnings.
- Autocomplete (`TagUniverse`, built off-thread, dropped on `TagsUpdatedEvent`): bare word -> namespaces then
  tags/ids; `ns:path` -> tags/ids + a `prefix*` wildcard; after a finished term + space -> operators. Tab/Enter
  accepts, Up/Down, Esc, Tab / Ctrl+Space opens it.
- Chips (one per term, `!` folded into the chip): click selects the term in the text, left badge toggles NOT,
  x / right-click removes it with its operator, drag onto another term swaps; operator pills cycle AND/OR/XOR.
- Preview (off-thread, generation counter): what the open list matches (count + icons), and what the bus takes
  with both lists.
- Undo/redo per list (typing coalesced within 600 ms), Revert, Save, Saved/Unsaved pill.
- Drops: JEI (`TagBusJeiPlugin`: screen handler so JEI draws on a plain screen + ghost ingredient handler), EMI
  (`TagBusEmiPlugin`: bounds provider + drag-drop handler), the inventory strip and preview icons all call
  `acceptDrop(ItemStack, FluidStack)`, which opens the picker: exact id first, then tags fewest members first,
  multi-select, join OR/AND via `TagExpression.append` (wraps the old expression in parentheses when needed).
  With JEI or EMI loaded the panel leaves 150 px on the right for their list.
- Drawing helpers shared with the Data Workbench and Entity Monitor: `client/WorkbenchUi` (tag pill, fit, Tip).

### Dev check

`build.bat runTagBusCheck` (game dir `run-ae/`, report `run-ae/foxstweaks-tagbus-check.txt`, shots in
`run-ae/screenshots/`). Needs in `run-ae/mods`: ExtendedAE 2.2.44, AE2 19.2.x, GuideME, Glodium, ae2wtlib (carries
`ae2wtlib_api`, which ExtendedAE requires) and JEI (for the real drag). Copy them from the ATM10 instance; never
commit them. Run on rig:

```bat
pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Command "build.bat runTagBusCheck" -Wait
```

It places both buses on stone (on a chest, `useItemOn` opens the chest instead), drives typing/keys through `KeyboardHandler` and clicks/drags through
`MouseHandler`, and checks: button present and clear of AE2's widgets and the title; autocomplete accept;
operators after a term; chips; preview; undo/redo; error underline; drop -> picker -> Add (shared drop path);
blacklist; scales 2/3/4 on 1920x1080 without overlapping regions; Done writes the boxes (a); the server parts
after the menu closes (b); reopening shows the edit (c); export bus (d); blacklist (e); a real JEI drag onto the
editor; the picker offers block tags for a block item and the real `TagPriorityList` (reflection) lists the item for
every option; no stale footer status under the picker.

It then checks the slot view (`20`-`24` shots): complex expression stays text, click removes, cursor drop, wheel,
right-click, a real JEI/EMI drag onto a slot (`RecipeDrag`), Text / Slots, and the server part after closing.
These runs need Iris, Sodium 0.8.13, the shader pack and its config in the run dir too.

**EMI run:** `build.bat runTagBusEmiCheck` (game dir `run-ae-emi/`): the same check with `emi-1.1.24+1.21.1+neoforge.jar`
(needs only NeoForge) instead of JEI (never both). It does a real EMI drag: press on an index stack, move events
(EMI sets `draggedStack` from `mouseDragged` a tick or two later), release over the editor; asserts the picker opens
for that item and Esc keeps the text.

EMI facts (NeoForge, 1.1.24) that `TagBusEmiPlugin` works around: EMI draws its sidebars (ScreenEvent.Render.Post) and
forwards mouse events (MouseMixin) only for `AbstractContainerScreen`, and its keyboard hook is the same, so a bounds
provider alone gives an empty strip and a dead index. The plugin draws background/render/foreground itself after the
editor, forwards press/release/drag/scroll to `EmiScreenManager`, forwards typing to EMI's search box while it is
focused, and re-runs `addWidgets` when the screen size changes. Known cosmetic: EMI centres its search box and the
EMI/recipe-tree buttons at the bottom of the screen, where they overlap the editor's bottom bar.

**Block tags in the picker are correct, do not filter them.** ExtendedAE's `TagExpParserV2.evaluate` builds the
tag list for an `Item` key from the item's tags AND, for a `BlockItem`, its block's tags (`assocateHolder`), plus the
registry id. So `minecraft:parrots_spawnable_on` really does match an oak log in a bus; the "block tag" label tells the
user the tag comes from the block side.
