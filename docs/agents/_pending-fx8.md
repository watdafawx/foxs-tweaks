### Added
- Eight new hologram screen effects, in the Creator's Screen effects grid. Like the gravity lens they change the
  picture behind them, follow the part's position, size and spin, leave anything in front alone and work with Iris
  shader packs (off with `hologramScreenFxWithShaders`):
  - **Vortex**: whirlpool (swirling arms) or timewarp (swirl with colour fringes). Option: arms.
  - **Chromatic split**: burst (rays) or tear (bands). Option: rays.
  - **Glitch**: slices or blocky corruption. Option: slices.
  - **Zoom blur**: warp or impact (with a flash). Option: blur steps.
  - **Frosted glass**: frosted (grainy blur) or focus (blurs what is further behind). Option: grain.
  - **Colour zone**: mono, invert, thermal or sepia, with an optional colour mix. Option: posterize levels.
  - **Portal**: a tunnel with a glowing rim, or a kaleidoscope. Option: wedges.
  - **Pixelate**: pixel or CRT (bulge and scanlines). Option: cells.
  Each has field, strength, speed and pulse sliders, plus colour/glow and turn where they apply.
- The Creator's Screen effects row is now a grid of small cards (4 columns, 3 on narrow screens).

### Fixed
- Hologram screen effects (gravity lens, shockwave, heat haze) no longer show through walls. A wall closer to the
  effect than its field radius (a big lens a few blocks behind a wall) used to get the effect painted on it; the depth
  margin is now about a block. If the depth buffer cannot be read, the effects are skipped instead of drawn without
  occlusion. Checked with stone walls at 5/28/60 blocks in vanilla, Sodium, Iris (BSL, Complementary Unbound) and
  Distant Horizons.
