# Rain Shield (`spawnward/Rain*`, `mixin/*RainShield*`, `client/RainShieldClient`)

A block that stops rain and snow (and, if switched on, thunderstorm lightning) over a box set in its screen. Needs no other
mod. It is the Spawn Ward's twin: same saved data class, payloads, screen, picker and outline, selected by a `rain` flag.
Read [spawn-ward.md](spawn-ward.md) for those; this file is only what differs.

## What is shared with the Spawn Ward

- `SpawnWardData.getRain(level)` is a second saved-data instance (`foxstweaks_rain_shields`) of the same class. A shield is a
  `Ward` with `rain == true`; its `mega` means "stop rain and snow", its `dread` means "stop lightning". New shields default to
  rain on, lightning off (lightning passes through).
- `SpawnWardBlock` takes a `rain` flag; `RainShieldBlock` is the subclass. `SpawnWardNetwork.apply` finds the right data by the
  payload's `rain` field and refuses a payload whose kind does not match the block (a Spawn Ward update cannot edit a shield).
- `OpenSpawnWardPayload`, `UpdateSpawnWardPayload` and `SpawnWardBoxesPayload.Box` each carry `rain`. The screen's differing texts
  go through `SpawnWardScreen#k(suffix)` (`screen.foxstweaks.rain_shield.*`); everything else is shared.
- The payload registrar and the area outline are wired up by `RainShield.init` (always), not `SpawnWard.init` (TorchMaster only).
  Outline colours for a shield: cyan = rain only, violet = rain and lightning, yellow = lightning only.
- Config: `rainShieldMaxRange` (ServerConfig, section `rainShield`, default 512, 16-2048). Recipe: 3 phantom membrane, 2
  lightning rods, a heart of the sea, 3 obsidian.

The shared [chunk editor](spawn-ward.md#chunk-areas) applies to rain, snow and lightning. Each weather sync page
holds at most 64 shields. The client swaps the active list only after the final page. Outline visibility has no effect
on weather. The Rain Shield shot exercises a hole on both client and server without FTB Chunks installed.

## How the weather is stopped

Weather is decided on both sides, so the shield boxes reach the client: `RainShieldSyncPayload` sends every shield of the
dimension (cap 256) on login, dimension change, respawn and whenever one is placed, edited or broken (`RainShieldSync`); the
client keeps them in `RainShields.client` and drops them on logout. `RainShields.blocksRain/blocksLightning` answer from the
saved data on the server and from that list on the client.

| Hook | What it does |
|---|---|
| `LevelRainShieldMixin#isRainingAt` (both sides) | "no" under a shield: nothing gets wet, crops are not watered, fire is not put out |
| `LevelRainShieldMixin#getRainLevel/getThunderLevel` (client) | zero while the **camera** is inside a rain-stopping box, so sky, fog, sound and falling rain all clear |
| `LevelRendererRainShieldMixin` (client, `renderSnowAndRain`, `tickRain`) | `getPrecipitationAt` answers NONE for a column inside a box: no drops, splashes or rain sound when looking in from outside |
| `ServerLevelRainShieldMixin#tickChunk` | vanilla gates lightning on `isRainingAt(target)`, which a shield makes false, so the call is wrapped: asked with `RainShields.bypass` set (shields ignored), then refused only if a shield set to stop lightning covers the target. This is what makes "let lightning through" possible |
| `ServerLevelRainShieldMixin#tickPrecipitation` | cancelled under a shield: no snow layers, no ice, cauldrons do not fill |

Known limits: a lightning rod outside the box can still pull a bolt out of a shielded area's chunk (the strike is judged where it
lands); rain high above a box's top is still drawn when the camera is above it (columns are tested at the height vanilla
passes); the sky is only cleared while the camera is inside a box; weather mods that draw their own rain are not covered.
`RainShields.bypass` is a plain static: it is only ever set and read on the server thread inside one call.

## Dev checks

- `build.bat runRainShieldCheck` (game dir `run-rain/`, headless on FOX, flat world, no mods): forces rain and thunder, then asks
  `isRainingAt` and forces a thunder roll through `tickChunk` (the level's random is seeded so its next `nextInt(100000)` is 0)
  with no shield, every switch combination and outside the box; cauldron under a shield; sync payload codec; the update path;
  breaking the block. Report `run-rain/foxstweaks-rainshield-check.txt`. 22 lines, all PASS.
- `build.bat runRainShieldShot` (game dir `run-rain-shot/`, **rig**, no mods): rain with no shield, inside one, outside looking in,
  lightning blocked, the screen; asserts the synced list, rain level zero inside, rain outside, list empty after breaking.
  Screenshots in `run-rain-shot/screenshots/`, report `run-rain-shot/foxstweaks-rainshield-shot.txt`.
