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

Limits (the Creator tooltip says the same): it is a glow on what you see, not light; walls between the light and a surface do not stop it; no shadows and no game light level change; under an Iris pack it lights the finished picture (no pack lighting, no bloom from it) and is off if `hologramScreenFxWithShaders` is off; Sodium is unaffected (a post pass).

Settings: server `hologramLightsEnabled`, `hologramLightMaxPerHologram`; client `hologramFakeLights`.

## Creator

Add menu: the **Light** tile (last in the Screen effects grid, which is captioned "SCREEN EFFECTS & LIGHT"). Other parts: the collapsed **EMITS LIGHT** section after PLACE. Both use `renderLightRows` (mode chip Off/Normal/Fake, Brightness, and for fake Reach and Glow colour, plus a one-line notice when the server or Fake switch is off).

## Dev check

`build.bat runHologramLightCheck` (on rig; `client/dev/HologramLightCheck`, report `run-hologram-light/foxstweaks-hologram-light-check.txt`, shots `light-off.png`/`light-fake.png`). Covers: place, level, block light, move, retune, off, block part, a real block in the way, cap, kill switch, orphans after a crash-style removal, `Holograms.remove`, persisted data, NBT round trip, fake light (no block, drawn, frame changes red), forced Iris on/off. Not covered: a real Iris pack, a world reload.
