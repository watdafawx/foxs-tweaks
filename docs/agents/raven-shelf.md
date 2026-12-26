# Bookshelf of the Raven (`raven/`, `client/raven/`)

One bookshelf that stands in for a whole shelf setup: Eterna, Quanta and Arcana sliders (0-100, free) plus treasure,
stability and all-clues switches, stored per block. Exists only when Apothic Enchanting is loaded.

## Rules that bite

- **`RavenShelfBlock` implements an Apothic interface** (`EnchantmentStatBlock`), so nothing may touch `raven/RavenShelf` or
  `client/raven/*` unless `ModList.isLoaded("apothic_enchanting")`. `FoxsTweaks` holds the only guarded call. The recipe,
  loot table and tags are conditional or `required: false`.
- **Nothing special reads it.** Tables, the Raven table, our Enchanting Infuser integration and Create: Enchantment Industry's
  infuser all go through `EnchantmentTableStats.gatherStats`, which asks the block. CEI calls it on `infuserPos.below()`.
  Apothic's base Quanta of 15 is subtracted so that a table with only this shelf shows exactly what the sliders say. Weaker
  shelves cannot push Eterna past the slider; Quanta and Arcana from other shelves (and from a second one of these) still add up, as
  they do for every Apothic shelf.
- Server caps (`ServerConfig`, section `ravenShelf`): `ravenShelfMax{Eterna,Quanta,Arcana}` and
  `ravenShelf{Treasure,Stability,Clues}`. `RavenShelfSettings.capped()` runs on every write **and** every read, so lowering a
  cap also reaches shelves already placed.
- `RavenShelfNetwork.apply` checks spectator, build rights, reach, protection and that the block is a shelf. Ownership is not checked.
- Settings survive in the dropped item (data component `foxstweaks:raven_shelf`, copied by the loot table), shown by `RavenShelfItem`.
- **Busy** (for the familiar): the server looks every 5 ticks at blocks in `#foxstweaks:raven_shelf_readers` and any
  `EnchantingTableBlock` near it. A table counts while a player near it has an enchanting menu open; Create's infuser while its
  public `running` field says so (read by name). The result is one synced `BlockPos`. Only blocks that really read shelves belong in the
  tag: CEI's blaze enchanters do not.
- **Awakening** is an event, not a state: a finished enchantment beside the shelf. Players: their `ENCHANT_ITEM` statistic rose while
  they were the shelf's user (Apothic's tables, the Enchanting Infuser and our infusion mode all award it), at most every 20 s.
  Create's infuser: its `processingTicks` started over, at most every 5 min so a factory does not flash all day. Sent with
  `blockEvent`, whose parameter is the shelf's average stat and sets the size of the burst.
- **Create's infuser rereads its shelves only every 10 s** (its own `gameTime % 200`), so a slider move reaches it late.

## Effects

Client only, never synced; `RavenShelfFx` advances once a tick, `RavenShelfRenderer` only reads it. Config: `ClientConfig`
section `ravenShelf`, one switch per effect plus `ravenShelfSounds` and `ravenShelfDistance`.

| Effect | Where | Notes |
|---|---|---|
| Shuffle, spine colours | `RavenBooks` | the books fly out and trade places in plain sight, more often in lively moods and right after you turn to the shelf; never while the eye is open or someone looks into the library |
| Title | `RavenMagic` | glyphs resolve left to right; 100 titles from a bag, none repeats before all were shown |
| Eye | `RavenEye` | grid coloured by formula; the middle books make room |
| Orbit, jitter | `RavenBooks` | tipped ring, high in front so it never hides the opening; Quanta adds a smooth tremble (`wander`), never per-tick jumps, which look like dropped frames |
| Runes | `RavenMagic` | two strands per stat, count follows the slider; all stats share one light budget, so three full sliders are no louder than one |
| Familiar | `RavenTome`, `RavenMagic` | flies to `busy()`; circles wider when a pipe or tank stands on the machine |
| Awakening | `RavenMagic` | see Awakening above; about 17 s, then it fades |
| Endless library | `RavenLibrary` | a 3x3 corridor of vanilla block textures from the atlas (resource packs apply), projected on the CPU onto the back wall; no portal shader or stencil. Near faces are cut into pieces because textures warp under that projection. In it: veils of mist per block of depth (so it has no visible end), enchanting runes winding out of the mist, and the shelf's own 3D books crossing the hall and dealing themselves along the walls |
| Moods | `RavenMood` | from the in-game day and the position; steers eye and books |

**Everything that shines uses vanilla's `eyes` shader** (`RavenDraw`). Iris maps it to `gbuffers_spidereyes`. Packs wash
`entityTranslucentEmissive` out to white. Complementary raises the colour to a power, so self-lit colours look brighter and more
saturated in game than in code: tune them under the pack, not by eye in the source.

## Art

Every texture, the model, blockstate, loot table, recipe and tags come from `tools/raven-shelf/make_assets.py`; edit that, not the output:

```
uv run --with pillow python tools/raven-shelf/make_assets.py [preview.png]
```

The block is the bird: head and crown in front, folded wings on the sides, tail fan on the back, a grimoire on a bed of feathers on top, the raven's seal underneath. Wings and tail
are three flat layers at different depths in a recess 0.6 px deep, each with a dark copy just behind it that reads as its
thickness. The outermost layer sits 0.04 px outside the block; the layers need the `cutout` render type.

The grimoire is real boxes (`book_boxes`: an arched page block, gold corners, a ribbon) up to 0.6 px above the lid. Pages and seal are drawn at
64 px, because the enchanting letters (`SGA`) do not fit at 32; the ring spells RAVEN OF NIGHT. What glows (`LIT`: the eye, the letters, the moon) is
its own plane with NeoForge's `neoforge_data` light. `design("parchment")` gives the same book with light pages.

## Dev check and films

`runRavenShelfCheck` (game dir `run-raven/`, mods listed at the run config in `build.gradle`), **on rig, with the shader pack**:

```
pwsh -NoProfile -File X:\Dev\tools\run-on-rig.ps1 -Project <dir> -Command "build.bat runRavenShelfCheck" -Label "raven shelf" -Wait
```

- Writes `foxstweaks-raven-check.txt` (39 checks: table, Enchanting Infuser and CEI readings, a real enchantment and a real CEI infusion (basin, experience, three
  items), awakening, caps, refused payloads, saving, the
  screen's layout at GUI scale 2-4 and its real sliders/switches, busy detection, titles, shuffling) and one `.mjpeg` per clip.
- `-Pclips=none` checks only, `-Pclips=3,6` films those, `-Pdraft` films every tenth frame.
- The film runs on a fake clock (`Util.timeSource`) at 1/30 s per frame, so it is smooth however slow the machine is. Clicks
  and block breaking are cancelled meanwhile, because a stray click on rig once took the set apart.
- `tools/raven-shelf/encode.py <pulled dir> <out dir>` makes the MP4s with captions; `--sheet` makes contact sheets.
- `RavenShelfDev` is the check's only way in (force the eye, title, mood, "watched").

The mod versions in `run-raven/mods` are ATM10's, except Sodium (0.8.13, see AGENTS.md).
