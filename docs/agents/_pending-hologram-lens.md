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
