# TorchMaster vs Fauna Engine creatures

Scope: letting spawn blockers stop Fauna Engine's creatures (Book of Dragons). Split out of
[AGENTS.md](../../AGENTS.md), which holds the rules every change follows. Read that first.

## Why it was broken

`net.magister.liberanimalium.spawn.FaunaSpawner` is its own spawner: `spawnOne` does `EntityType#create`,
`finalizeSpawn`, `addFreshEntityWithPassengers` and never posts `MobSpawnEvent.PositionCheck`, the only event
TorchMaster 21.1 listens to. Separately, TorchMaster's mega torch list holds only non-friendly mob categories and
every dragon is `CREATURE` (the dread lamp's list does include them).

## The patch (`compat/FaunaSpawnCheck`, COMMON `integrations.faunaSpawnChecks`, default on)

- `FaunaSpawnerSpawnCheckMixin`: before `finalizeSpawn` in `spawnOne`, posts `PositionCheck` with `NATURAL`; only an
  explicit `FAIL` cancels. Deliberately not `EventHooks.checkSpawnPosition`, which would apply the mob's vanilla light
  and obstruction rules when nobody answers and change where Fauna's cave and sky rules spawn. Any mod listening to
  that event gets a say, not only TorchMaster.
- `TorchmasterFaunaListMixin`: at the `TAIL` of `VanillaCompat.registerTorchEntities`, adds every entity type with a
  Fauna spawn rule to the mega torch list (all Fauna mods, not only dragons). TorchMaster applies config overrides
  afterwards, so `-modid:entity` still exempts one.
- Both are `@Pseudo` + `require = 0`: an update that renames a target turns the patch off silently.
- Not blocked, on purpose: Book of Dragons' lightning Skrill and Hooligan Drifter (`MobSpawnType.EVENT`, which
  TorchMaster treats as deliberate), spawn eggs, breeding. Flying dragons spawned outside the radius can still enter.

Against Fauna Engine 1.3, Book of Dragons 1.4.2, TorchMaster 21.1.13. On a Fauna update check that `spawnOne` is still
the only way its spawner (chunk passes and beacons) adds a creature.

## Dev check

`build.bat runFaunaTorchCheck` (`dev/FaunaTorchCheck`, headless, game dir `run-torch/`, gitignored). Needs in
`run-torch/mods`: bookofdragons, faunaengine, torchmaster; `eula.txt`; and in `run-torch/config/torchmaster.toml`
`megaTorchEntityBlockListOverrides = ["-bookofdragons:terrible_terror"]`. It runs every spawn rule near and 1000 blocks
from each torch and writes `run-torch/foxstweaks-faunatorch-check.txt`.

It calls `FaunaSpawner.spawnGroup` directly: a headless server has no player for Fauna's own passes to spawn around.
