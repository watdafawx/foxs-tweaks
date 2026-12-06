# Hologram light (`hologram/HologramLight*`, `client/HologramLightFx`)

A part can emit light in one of two modes. The settings are props keys (no record or packet change), so every part kind carries them and old saves load unchanged; `Kind.LIGHT` is just a part with nothing else to draw.

| Key | Meaning |
|---|---|
| `_ft_lm` | `n` normal, `f` fake; absent = off (a LIGHT part: absent = fake) |
| `_ft_ll` | brightness 0-15, default 12 |
| `_ft_lc` | glow colour `rrggbb` (fake), default `ffd9a0` |
| `_ft_lr` | glow reach in blocks 1-32 (fake), default level + 1 |

`HologramLayer`'s constructor lifts the light keys out of `props` before the per-kind normalisers (image, model, text) drop unknown keys and merges them back, so they survive every `withContent`/`withProps`. `Kind.LIGHT` must sit before `LENS` (`screenEffect()` is an ordinal test). `HologramLight` holds the pure rules (mode, level, colour, `normalCells`, `cullPad`); `HologramSpec#cullBox` widens by `cullPad` so a glow past the hologram's box is not culled.

## NORMAL: `hologram/HologramLightManager` (server)

One idempotent **reconcile**: wanted cells (from the saved holograms, `HologramLight.normalCells`, capped by `hologramLightMaxPerHologram`) against the cells placed (`LightData`, SavedData file `foxstweaks_hologram_lights`, position -> level, per dimension). Place missing, retune changed, remove unwanted. Runs every 20 ticks and on the next tick after `Holograms.save`/`remove` call `touch(level)`. Because it only diffs, every cause (move, edit, off, delete, kill switch, hand-edited save, a crash that left blocks) is the same code path, with no event hooks.

Rules: place only into air (or a water source, as a waterlogged light) and never over another block; use the nearest free neighbour when the cell is taken; a light block it did not place counts as occupied; remove only a block that is still `minecraft:light`; a cell in an unloaded chunk waits (nothing is loaded or forced); at most 128 block changes per pass. Previews (`PREVIEW`) never place anything: only saved holograms count, so Done applies it. Holograms that move on their own (path, attached, contraption) place none; the timeline is not followed (the server has no hologram clock). The creative/permission rule is the existing one: whoever may save the hologram (`canEdit`) may make it light.

## FAKE: `client/HologramLightFx` + `shaders/core/hologram_light.*`

A deferred point light at `AFTER_LEVEL` (the same stage and Iris rules as `HologramScreenFx`, shares `hologramScreenFxWithShaders`): copy depth into a scratch target, rebuild each pixel's view-space position from depth, take the normal from screen derivatives, add colour by distance and facing with blend ONE, ONE. `HologramRenderer.drawLayerCopy` records one light per FAKE part (`HologramLightFx.submit`) before its kind switch; `beginCollect`/`endCollect` bracket the world pass like the screen effects. The nearest 8 lights draw. All GL state is read back and restored. No depth copy = draws nothing.

**Walls (`client/HologramLightField`)**: a surface that real light would not reach behind solid blocks is not lit. Per light, a 64x64x64 block cube around the light's block is flood-filled (Dijkstra, 26 neighbours, weights 1/sqrt2/sqrt3, no squeezing diagonally past a solid cell) through everything that is not an opaque full block. Blocking = `state.isSolidRender(level, pos)` or a closed `DoorBlock`; glass, leaves, slabs, stairs, fences, open doors, water let light through. The cell value is the **excess** path length (path through air minus 1.13 x the straight line, in quarter blocks; 255 = unreachable): 0 in open air, so an unobstructed light renders bit-identical to before (checked: mean abs diff 0.000). The shader (`hologram_light.fsh`, `LightC` + `FieldTex`) adds the excess to the distance, so the glow dies at a wall and fades round a corner or through a doorway rather than cutting off. The 13% is the 26-neighbour overshoot (worst direction about 1.126); do not lower it or open-air lights dim. The cubes are tiled into one 2048x1024 R8 atlas (8x8 slices of 64x64 per light, tile = slot), sampled with two bilinear taps = trilinear, half a block in front of the surface along its camera-facing normal. A solid cell takes the min value of its 26 neighbouring reachable air cells (the lit face belongs to the block; 6 neighbours is not enough, the cell under a wall's foot darkens the wall's lowest half block). Cost: a rebuild (1.5-10 ms CPU at default reach, one 256 KB upload) only when a light's block or reach changes (moved lights: max one rebuild per frame and 100 ms apart, old field is drawn meanwhile; a new light builds at once) or a block it read changed (every 250 ms a slot re-reads its inspected cells, 8192 cells per frame total, no allocation); nothing at all when no fake light is on screen. Unloaded chunks count as solid. Dev flags: `HologramLightFx.devOcclusionOff` (old behaviour), `devSkipDraw`.

Limits (the Creator tooltip says the same): it is a glow on what you see, not light; walls stop it (opaque full blocks and closed doors only; a trapdoor, slab or panel lets it through; the cube covers 31 blocks from the light's block, so reach beyond that is cut there; a surface the 0.35-block normal offset misjudges at a sharp depth edge can light or darken one pixel row); no shadows from entities or holograms and no game light level change; under an Iris pack it lights the finished picture (no pack lighting, no bloom from it) and is off if `hologramScreenFxWithShaders` is off; Sodium is unaffected (a post pass).

Settings: server `hologramLightsEnabled`, `hologramLightMaxPerHologram`; client `hologramFakeLights`.

## Creator

Add menu: the **Light** tile (last in the Screen effects grid, which is captioned "SCREEN EFFECTS & LIGHT"). Other parts: the collapsed **EMITS LIGHT** section after PLACE. Both use `renderLightRows` (mode chip Off/Normal/Fake, Brightness, and for fake Reach and Glow colour, plus a one-line notice when the server or Fake switch is off).

## Dev check

`build.bat runHologramLightCheck` (on rig; `client/dev/HologramLightCheck`, report `run-hologram-light/foxstweaks-hologram-light-check.txt`, shots `light-off.png`/`light-fake.png`). Covers: place, level, block light, move, retune, off, block part, a real block in the way, cap, kill switch, orphans after a crash-style removal, `Holograms.remove`, persisted data, NBT round trip, fake light (no block, drawn, frame changes red), forced Iris on/off. Occlusion scenes (`occ1..occ7`, shots `occN-*-base/occluded/unoccluded.png`; camera on a stone divider's axis, light on one side, a back wall on both): open air identical with and without occlusion, stone divider darkens the far side (and rebuilds on the block change), glass lets it through, a doorway lets it through, closed doors block again, a moved light swaps the sides, a stepped light rebuilds, no light = no GL pass/rebuild/upload, steady light = no rebuild. Not covered: a real Iris pack, a world reload.
