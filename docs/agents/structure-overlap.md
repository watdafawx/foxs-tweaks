# Structure overlap fix

Scope: `structures/`, `mixin/StructureOverlap*`, `dev/StructureOverlapCheck`. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows.

Keeps structures from generating into each other. Config, common `world` section: `structureOverlapFix` (AUTO / ON / OFF) and
`structureOverlapMoving` (off). ON is the default, existing worlds included (generated chunks are never touched). AUTO is on only for worlds created with it: at the overworld's `LevelEvent.Load`, before any chunk,
`overworldData().isInitialized()` is still false for a new world, and the answer is kept in the world
(`data/foxstweaks_structure_overlap.dat`). Server side only, vanilla classes only.

It stands down (and logs why) with `overlapless`, `structurify`, `nostructureoverlap`, `structurenooverlap`, or Structure Essentials
with `minimumStructureDistance` enabled. Spreading structures out stays Sparse Structures' job.

## Rules

- Decided from the world seed alone: rank = tier (large surface >= 48 wide, then small surface, then every non-surface step), then
  a hash of seed, set id and chunk. A start yields to a higher-ranked neighbour's **original** footprint, survivor or not. Never make
  the decision depend on what has generated, what survived, or on trying another entry of the set: order independence goes.
- Overlap = 64 shared blocks of volume, piece against piece. Scenery (one piece, at most 4 wide) neither blocks nor yields.
  Widths are of `StructureStart#getBoundingBox` (inflated by 12 with terrain adaptation), as measured.
- Neighbours are found by calling `ChunkGenerator#tryGenerateStructure` for their chunk, with the store captured. So every mixin on
  that method (StructBlend's marine platform rejection) applies to them too.
- Moving (only the loser, up to 4 chunks): generated again there, must clear every neighbour's original and where higher-ranked
  neighbours moved to, stay within 8 chunks of the holding chunk (plus StructBlend's 31), never an ocean monument (it rebuilds from
  its chunk on load). Stored as a start of the holding chunk, with the offset in the `foxstweaksMoved` tag for `/locate`.

## Mixins

Only `WrapOperation` / `WrapMethod` / inject. StructBlend `@Redirect`s `Structure.generate` in `tryGenerateStructure` and
`getBoundingBox` in `createReferences`; Overlapless redirects `setStartForStructure`.

## Cost

Looking ahead is the cost. What keeps it down: sets that only hold a one-feature jigsaw are never looked at; random spread placements
that keep vanilla's test are asked per grid cell, others once per 32x32 tile; a start built while looking ahead is handed to its
chunk instead of being built again.

## Testing

`build.bat runStructureOverlapCheck` (headless, vanilla, moving on). Order independence and the numbers against other overlap mods
were measured with the harness in `X:\Dev\Minecraft\structure-lab` on the TNP Limitless 8 mod set. Compare only boots with the same
TerraBlender region order: mods register regions from parallel setup, so the order (Oh The Biomes We've Gone against Yung's
Cave Biomes and Ars Nouveau here) varies from boot to boot and the same seed gives different biomes. Not handled here.
