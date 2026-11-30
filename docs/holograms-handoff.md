# Holograms — session handoff

Written at the end of the 1.37.0 batch (2026-11-24). Read this before touching the hologram code;
it is the whole state of the feature, including the parts that are unproven.

Repo: `X:\Dev\Minecraft\foxs-tweaks` (branch `main`, clean, `v1.37.0` released).
`AGENTS.md` in that repo is the source of truth for conventions — this file only covers holograms.

---

## 1. What this is

A craftable **Hologram Wand** projects blocks/entities/particles into the world as decoration:
no collision, no light, no chunk ticket, no ticking. One hologram = one `SavedData` row per
dimension + one draw per frame while on screen.

Status: shipped in 1.37.0 and working. Not finished — see §10.

```
ab1a97f  Add in-world block holograms with an editor, effects, parts and a benchmark
203c888  Holograms: carry block entity data so BER-only blocks draw
9fc323b  Add in-world holograms ... (1.37.0)      <- version bump + changelog
```

Release: https://github.com/watdafawx/foxs-tweaks/releases/tag/v1.37.0
(`foxstweaks-1.37.0+neoforge-1.21.1.jar`, 929 KB, not a prerelease).

**Known wrong line in the published notes**: the 1.37.0 body still says "no block entity" — a
hologram does carry one, it just never enters the level. Published releases are never edited; fix the
wording in the next version's changelog.

---

## 2. Rules that will bite you

- **Build with `build.bat build`** (it points `JAVA_HOME` at the portable JDK 21 in `toolchain\`).
  Never bare `gradlew` — there is no system JDK.
- **Anything that opens the game window runs on rig, never on FOX**:
  ```
  pwsh X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Command "build.bat runHologramCheck" -ExcludeDirs "run-anchor,run-anchor-tier,run-perf,run-portal,run-relics,run-grilling,run-shrink,run-toggle,run-search,run-search-emi,run-search-jei,run-search-ae2,run-tacz,run-emi,run-lite,run-server,run-config"
  ```
  Read the report from `\\Rig\g\rig-run\foxs-tweaks\run-hologram\foxstweaks-hologram-check.txt`
  and screenshots from `...\run-hologram\screenshots\`. Always
  `pwsh X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Stop` when done.
  Do **not** pipe the run through `Select-Object -Last N`: it buffers and looks like a hang.
- **A dev client needs jars in its own run dir.** `run-hologram\mods\` must contain
  `appliedenergistics2-*.jar` + `guideme-*.jar` for the AE2 half (copy from `run-search-ae2\mods\`,
  which is gitignored). Keep the client muted (`soundCategory_master:0.0`).
- **Commits**: no `Co-Authored-By` / AI attribution of any kind.
- **Releases**: ask "Release this for a Hopper update, or not?" and wait for a yes. Then follow
  `X:\Dev\Minecraft\hopper-release-kit\README.md`: bump `mod_version` in `gradle.properties`, rename
  the changelog's top section to `## <version>`, commit, `git tag v<version>`,
  `git push origin HEAD v<version>`. Tag push runs `.github/workflows/release.yml`, which builds,
  checks the jar name + embedded version, and publishes using the changelog section as the body.

---

## 3. Verify a change

```
cd X:\Dev\Minecraft\foxs-tweaks
.\build.bat build                       # must be clean
pwsh X:\Dev\tools\run-on-rig.ps1 -Project X:\Dev\Minecraft\foxs-tweaks -Command "build.bat runHologramCheck" -ExcludeDirs "<list above>"
# ~6 min later:
Get-Content \\Rig\g\rig-run\foxs-tweaks\run-hologram\foxstweaks-hologram-check.txt
```

Last run: **57 PASS, 0 FAIL**. The check is the only coverage — there is no unit test framework here.

---

## 4. File map

Server / shared (`src/main/java/dev/watdafawx/foxstweaks/hologram/`):

| File | Responsibility |
|---|---|
| `HologramSpec` | The record. Every visual field, NBT round-trip, `at()` / `withX()` helpers |
| `HologramData` | Per-dimension `SavedData` (`foxstweaks_holograms.dat`) |
| `Holograms` | Create/remove/list, BE data capture, sync, config caps, login/dimension sync |
| `HologramStates` | Block + property values ↔ `BlockState`; `blockName` (air-safe) vs `nameOf` (air = "") |
| `HologramEffect` | One effect layer + its list codec |
| `HologramAnim` | **All motion maths as pure functions** (appear, flicker, tremor, wobble, jump, tint) |
| `HologramPart` | One content part: BLOCK / ENTITY / PARTICLE, fractional offsets |
| `HologramPick` | Ray vs stored boxes (used by server for clicks, client for the outline) |
| `HologramItem` | The wand: place / edit / sneak-delete / sneak-paste |
| `HologramCommand` | `/foxstweaks hologram add\|remove\|list\|edit\|tp` |
| `HologramNetwork` | Payload registration + server-side edit/delete/create handling |
| `HologramSyncPayload` / `HologramOpenPayload` / `HologramActionPayload` | Wire types (registrar version "1", `optional()`) |

Client (`src/main/java/dev/watdafawx/foxstweaks/client/`):

| File | Responsibility |
|---|---|
| `HologramClient` | Mirror of the server list, editor preview, appear progress, particle emission, hover pick |
| `HologramRenderer` | The single render pass + the anchored preview + outline + pass timing |
| `HologramScreen` | Two-panel editor, 5 tabs |
| `HologramClipboard` | Session-only copy buffer |
| `HologramEntities` | Entity instances for entity parts (never added to the level) |
| `HologramBlockEntities` | Block entity instances rebuilt from captured NBT |
| `TintedBuffer` | `MultiBufferSource` that multiplies vertex colours (the TINT effect) |
| `dev/HologramCheck` | The whole dev check incl. the 5-round benchmark |

---

## 5. Data model (one row)

`HologramSpec`: id, pos (`BlockPos`), block + props, scale 0.25–8, yaw/pitch/roll, spin ±360 deg/s,
spinAxis Y/X/Z, hover 0–4 + period 0.5–120 s, fullbright, enabled, renderDistance 8–512,
owner + ownerName, `effects` (≤4), appearRadius 0–64, appearSeconds 0–10, `parts` (≤4), `data`
(`CompoundTag`, ≤64 KB).

- Block is stored **by registry name + property strings**, never as a `BlockState`, so a world saved
  with a mod still loads without it.
- `data` holds a captured block entity tag (see §8). Empty means "no block entity".
- `HologramSpec` is a record: **adding a field means updating 6 call sites** — `create()`, `at()`,
  `withRenderDistance()`, `withEffects()`, `withParts()`, `withData()`, plus
  `HologramScreen.buildSpec()`. Miss one and it silently drops the field.

---

## 6. Editor (`HologramScreen`)

Two panels pinned to the screen edges, middle empty on purpose. Panel widths and the grid's column
count come from screen width; the check asserts the gap stays ≥ 90 px.

- **Left = Block**: search, icon grid (scrolls), then one row per blockstate property. Click cycles
  forward, right-click back, wheel cycles. This is how AE2's controller variants work — no AE2 code.
- **Right = Adjust**, tabs:

| Tab | Rows |
|---|---|
| Look | Size, Yaw, Pitch, Roll, Glow, Range |
| Move | Spin, Axis, Hover, Period |
| FX | Add effect, up to 4 effect rows, Appear radius |
| Parts | Add row, up to 4 part rows |
| Share | Copy settings, Paste settings, Paste as new, Preview in front |

- Every numeric row takes the **wheel**; `-`/`+` do one notch; clicking the row also steps.
  `Step x1/x2/x5/x10` multiplies all of them (base steps: size 0.25, angles 15°, range 8, hover 0.25,
  period 1 s, effect strength 0.1, part offset 0.25).
- **Never reinstate `Screen#renderBackground`** — vanilla blurs the world, which is the one thing this
  screen must not do, and drawing into the blur stratum washes the panel out.
- Live preview: the editor pushes an edited copy through `HologramClient.setPreview`; the renderer
  substitutes it by id. Done = save, Delete = remove, Esc = drop local edits.

---

## 7. Effects and appear

`HologramEffect.Type` = TINT, FLICKER, TREMOR, WOBBLE, JUMP. Layers stack (≤4).

- **No alpha fade anywhere.** Most block render types do not blend, so alpha is ignored. FLICKER hides
  whole frames; the walk-in is geometry (grow + settle).
- **TINT** multiplies vertex colours via `TintedBuffer` — one multiply per vertex, no second pass.
- `HologramAnim` holds every curve as a pure function so the check can assert them. Keep it that way;
  an appear radius that never reaches 1.0 is invisible in a screenshot.
- Appear is **client-side per player** (`HologramClient.updateAppear`): nearest player distance vs
  `appearRadius`, eased over `appearSeconds`, tracked per hologram id.

---

## 8. Content parts and block entities

**Parts** (`HologramPart`): a hologram can hold a block **and** an entity **and** particles, with
fractional offsets in blocks (the parent is `BlockPos`, parts are not — that is the whole point).
Parts inherit the parent's transform/effects/appear radius; scale is absolute per part.

- Entity parts: `HologramEntities` caches one instance per type, `setPos` + synthetic `tickCount`,
  `setNoGravity`, `EntityRenderDispatcher#prepare` before `render` (nametag renderers read the camera).
  Never added to the level.
- Particle parts: spawned from the client tick at 10/s (`HologramClient.emitParticles`), not from the
  render pass. Only `SimpleParticleType` is offered.
- Base block can be `minecraft:air` → entity/particle-only hologram.

**Block entities (Tier 2)**: a hologram whose block has no model (chest, sign, bed, banner, shulker
box, modded machines) draws through a `BlockEntityRenderer`.

- Server captures `saveWithoutMetadata` from the block the wand was aimed at (`Holograms.capture`,
  capped at `MAX_DATA_BYTES` = 64 KB), so a chest keeps its contents and open state.
- Client (`HologramBlockEntities`) creates it with `EntityBlock#newBlockEntity(pos, state)` (not
  `BlockEntityType#create`, which needs the type id), `setLevel(clientLevel)`, `loadWithComponents`,
  caches per hologram id + tag hash, and ticks it via `EntityBlock#getTicker`.
- It calls `BlockEntityRenderer#render` **directly**. The dispatcher's own `render` translates by
  `be pos - camera`, which fights the pose the hologram already built; the renderer wants a pose at
  the block's corner, exactly like a model.

Verified: chest with items renders and round-trips. Unverified: **capability/grid-backed state** —
AE2's drive captures only `inv` + `priority` because LED status is derived from the grid at render
time, so whether a *powered* drive's lights reproduce is still open.

---

## 9. Performance (measured on rig, 1920×1080, all in view)

| Round | Hologram pass |
|---|---|
| 48 identical blocks | ~120–141 µs/frame |
| 48 with 4 effect layers each | ~116–138 µs |
| 48 distinct models | ~160–188 µs |
| 48 behind you (frustum culled) | ~2–3 µs |
| after removal | ~2–4 µs |

≈ **2.7 µs of CPU per visible hologram**. The whole frame reads 8.4 ms in every round because the
window is vsynced — that is why `HologramRenderer#lastPassNanos` exists and why the benchmark measures
the pass, not the frame. **Do not** replace it with whole-frame timing.

Batching by state was tried and rejected: distinct models cost +30–50% purely from more quads and more
render types, so model lookup is not the cost. Frustum culling is what actually pays.

---

## 10. Next steps, ranked

1. **Settle the AE2 drive question** — flat world + controller + energy + a driven drive, capture it,
   compare real vs hologram LED by LED. If it works, say so; if not, document the per-mod limit.
   This is the only claim in the changelog that is currently hedged.
2. **Per-mod data shims** if §1 fails: inject cells into the BE's own inventory, or read the LED
   status directly. Keep any AE2 type behind `ModList.isLoaded("ae2")` and in one class.
3. **Editor UI for `data`**: currently capture-only at placement. A `Data: none / captured N bytes`
   row plus "re-capture from the block at this position" would make signs/machines usable after the
   fact. Also needs a way to clear it.
4. **Free float offsets per part** — currently wheel = Y only, click cycles centre/4 sides. X/Z need
   their own controls.
5. **Copy/paste of parts**: the clipboard already carries them; verify `Paste as new` keeps BER data.
6. **Frustum culling for parts/entities** is inherited from the hologram, fine; but entity parts do not
   check `EntityRenderer#shouldRender`, so an entity culled by its own logic still draws.
7. Consider **distance-based LOD** (skip effects beyond N blocks) only if a pack ever makes this hurt.

---

## 11. Traps this batch already hit

- **Screenshots capture the previous frame.** A tab switch and `Screenshot.grab` in the same check
  step photograph the state *before* the switch. Give the screenshot its own step.
- **Flicker aliases with screenshot spacing.** FLICKER at 7 Hz hides ~30% of frames; 3 shots 3 ticks
  apart landed in the same hidden window every time. Space them ≥5 ticks or clear the effects first.
- **A 2.5× hologram at 3 blocks fills the screen** and hides anything standing on it. Stand back and
  shrink for part screenshots.
- **Brigadier `StringArgumentType.string()` rejects `:`** — `minecraft:oak_stairs` needs
  `greedyString()`.
- **`Item#use` returns `InteractionResultHolder<ItemStack>`** in 1.21.1, not `InteractionResult`.
- **`Property<?>` generics**: name a value through a raw `Property` + `(Comparable)` cast; the
  wildcard will not compile otherwise (`HologramStates.nameOf`).
- **PowerShell `.Replace` with `\n` in a double-quoted string inserts a literal backslash-n** and
  corrupts Java. Prefer the edit tool for multi-line source changes.
- `build\libs` accumulates every past jar locally; a fresh CI checkout only produces the current one,
  so the release workflow is fine, but do not be alarmed by 30 jars in the folder.
