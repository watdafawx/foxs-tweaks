# Pending: hologram lens / 32x (merge into CHANGELOG.md and the AGENTS.md table, then delete this file)

## CHANGELOG text

- Holograms can now be up to **32x** their size (was 8x): root, groups, parts and timeline size keys. The size
  sliders keep fine steps below 1x and get coarse above 8x; typed values and the mouse wheel reach 32. Older saves
  load unchanged.
- New **screen-effect parts** in the Creator ("Screen effects" row under the add cards):
  - **Gravity lens** (black hole, white hole, glass): bends what is behind it around a dark core with a glowing ring.
  - **Shockwave** (wave, pulse): expanding rings that push the picture outward.
  - **Heat haze** (heat, mirage): rising shimmer.
  They follow the hologram's position, size and spin, leave anything in front of them alone, and are off (with a
  one-line notice in the editor) while an Iris shader pack is on.
- Why a block-entity hologram (for example Molecular Manipulator's black hole) ignores size: its renderer only queues
  a position and draws its effect later at a fixed size. Use the Gravity lens part instead.

## AGENTS.md table row

Add `hologram/HologramLens`, `client/HologramScreenFx` and `assets/foxstweaks/shaders/core/hologram_distort.*` to the
"Holograms: generated (FX/circle/pixel), music-reactive, 3D models" row, renamed:

| Holograms: generated (FX/circle/pixel), screen effects (lens/ripple/haze), music-reactive, 3D models | `client/HologramProcedural`, `client/HologramPixel`, `hologram/HologramLens`, `client/HologramScreenFx`, `client/audio/`, `hologram/HologramAudioMod`, `hologram/model/`, `client/HologramModels` | [hologram-media.md](docs/agents/hologram-media.md) |

Also add `runHologramLensCheck` to any list of dev checks if one is kept.

## Follow-up: CHANGELOG text (range, Iris)

- A big hologram no longer disappears while you stand in or next to it: its distance is now measured from its
  edge, not its centre (1x holograms behave exactly as before).
- Hologram ranges go up to 1024 blocks (per hologram, server `hologramsMaxRenderDistance`, client `hologramRenderCap`;
  defaults unchanged).
- New client option **Hologram Range Grows With Size** (`hologramsRenderDistanceScale`, 0 to 1, default 0 = off): bigger
  holograms are drawn from further away.
- The Range control's tooltip shows the range that actually applies on your client.
- Screen effects tested with real Iris + Sodium (BSL, Complementary): skipped cleanly with the notice; the notice no
  longer gets cut off at large GUI scales.

## Follow-up: AGENTS.md

- Table row "Holograms: core" (holograms.md) gains `hologram/HologramRange`.
- Item 19 config sections: new common key `hologramsRenderDistanceScale` (holograms section), label added in en_us.json.
