### Fixed
- Hologram screen effects (gravity lens, shockwave, heat haze) no longer show through walls. A wall closer to the
  effect than its field radius (a big lens a few blocks behind a wall) used to get the effect painted on it; the depth
  margin is now about a block. If the depth buffer cannot be read, the effects are skipped instead of drawn without
  occlusion. Checked with stone walls at 5/28/60 blocks in vanilla, Sodium, Iris (BSL, Complementary Unbound) and
  Distant Horizons.
