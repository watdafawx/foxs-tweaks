# Pending changelog: hologram light (not yet in CHANGELOG.md)

- Holograms can give light. Two ways, both in the Creator:
  - **Light** part (Add ▸ Light tile): an invisible part that only lights its surroundings. It follows the hologram's position and size like any part, and shows nothing in the world.
  - **Emits light** section on every other part (block, text, picture, model, mob, ...): turn any part into a light.
- Two modes, per part:
  - **Normal**: real light. The server places vanilla light blocks (level = Brightness 0-15) in empty air at the part's spot, so the area is lit and mobs cannot spawn there. Applied when you press Done; removed again when the part moves, is edited, switched off or the hologram is deleted. A real block in the way is never replaced (a free neighbour is used). Follows the part's saved position only, not animation.
  - **Fake**: a coloured glow on the nearby surfaces, drawn on screens only. Nothing in the world changes, so mobs spawn as usual and the light level does not change. Colour, Reach and Brightness sliders. It follows animation. It is a screen effect: it works with Sodium, and with Iris packs under the same switch as the screen effects; walls between the light and a surface do not block it.
- New settings: `hologramLightsEnabled` (server, on) is the kill switch for Normal lights, `hologramLightMaxPerHologram` (server, 16) caps light blocks per hologram, `hologramFakeLights` (client, on) turns the glow off. Old saves load unchanged.
