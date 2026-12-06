# Pending changelog: screen effects 2 (merge into CHANGELOG.md at release)

- **Seven new screen effects** for holograms (Creator > Add > Screen effects):
  - **Heat shimmer**: rising heat waves for lava and forges (styles waves, forge).
  - **Underwater caustics**: blue-green tint with moving light bands (pool, deep).
  - **Night vision**: green night vision with grain, vignette, scanlines and bloom, or a thermal-camera palette (night, thermal).
  - **Rain on glass**: raindrops that run down and flip the picture, with a light blur (drizzle, downpour).
  - **Hex shield dome**: a sphere with a hex grid, rim glow, a pulse ripple, and a bright line where it meets the ground and walls (hex, energy).
  - **Lightning flash**: a whiteout flash that decays and returns every few seconds, optional storm gloom and bolts (flash, storm).
  - **VHS / anaglyph**: tape tracking noise, colour bleed and a jitter line, or red-cyan 3D (vhs, anaglyph).
  All keep the per-part sliders, work under Iris, and never touch geometry in front of them or behind walls. The limit of 4
  effects on screen at once still applies.
- **One grouped picker** replaces the screen-effect button grid. Click "Screen effects" under the add cards to see all 18
  effects in four groups (Lens & distortion, Colour & glass, Glitch & retro, Impact & energy), each with an icon, a name
  and a one-line description, plus a search box (name, description, group, style).
- Saved holograms are unaffected (new kinds only append). An older build skips the new effects.
