# Ritual autocrafting: AE2 pattern providers on ritual machines

Scope: `ritual/`, `dev/RitualCheck`, `dev/ritual/`. Read [AGENTS.md](../../AGENTS.md) first. Built against the mod versions of ATM10 8.8
(`gradle.properties`) and AE2 19.2.20.

## What it does
A pattern provider (block or cable part) that touches a ritual machine hands it a whole processing pattern: any order, fewer items than
pedestals, no buffer chest. The result, what is not used up, and after a failure everything else goes back into the provider. One craft per
pattern. Common config `integrations.ritualAutocrafting` (default on). Stands aside for `ritual_automation`, which does the same.

## Engine
- `Rituals`: registers AE2's `CRAFTING_MACHINE` capability per block entity type, collects refusals, tells the player.
- `Ritual`: the adapter. `plan` (where each item goes, or why not), `run` (start it or keep it going; returns what it waits for), `result`,
  `working` (its empty places mean nothing), `catches` (an item it throws into the world is its result).
- `RitualJobs` (`SavedData` per dimension, `foxstweaks_rituals`): looks every 5 ticks. A job ends with a result, when a block of it is
  broken, or 5 s after its items are gone with nothing going on. Otherwise it waits as long as it takes: the items are safe where they lie.
- `Match`: which item is which ingredient. The pattern's order never matters. The result must be exactly the pattern's, components included,
  or AE2 would wait for ever: it is refused (`other_result`).
- **Shown to the player:** a yellow line over the hotbar of everyone within 16 blocks after 2 s, repeated, and the same line in the tooltip
  of the machine's group in the Pattern Access Terminal. Keys `foxstweaks.ritual.*`. No screen, no block of ours.

## Machines

| Mod | Machines (provider touches) | Needs, else it waits or refuses |
|---|---|---|
| Mystical Agriculture | infusion altar, awakening altar | pedestals; awakening: its essence vessels are filled from the pattern |
| MA Plus | the same altar: grand (also with blocks), cage and FE infusion | pedestals in the recipe's pattern; FE |
| Ars Nouveau (+ addons' recipes) | enchanting apparatus, imbuement chamber | Source. Imbuement: pedestal items may lie there for good, or come with the pattern and go back |
| Actually Additions | empowerer | power in the display stands |
| Powah | energizing orb | power in the rods |
| Draconic Evolution | fusion crafting core | injectors (number, tier), power |
| Nature's Aura | natural altar, offering table, any wooden stand of the tree ritual | aura, catalyst. Tree: the pattern brings the sapling and the gold powder the ring lacks (16 for an empty one) |
| Neo Vitae | Ara Vitae, hellfire forge, Tabula Vitae | tier and blood; Spiritus; orb |
| Occultism | golden sacrificial bowl | pentacle, bowls; waits for a sacrifice or a used item |
| Theurgy | sulfuric flux emitter of a reformation array | mercury flux; the target lies on its pedestal for good |
| Forbidden & Arcanus | Hephaestus forge | its 9 x 9 floor, tier, enhancers, essences |
| Roots Classic | altar, mortar | standing stones, braziers; no pestle needed |
| EvilCraft | blood infuser, environmental and sanguinary accumulator | blood, tier; weather, and a rest between two |
| Reliquary | alkahestry altar, apothecary mortar, apothecary cauldron | exactly the redstone it costs, day, open sky (no provider on top); heat, three vials, water or a bucket of it |
| Astral Sorcery | altars, focus relays, starlight infuser | tier, relays, night, starlight, focus, fluid |

### Not possible
- **Results that are no item, or not known beforehand:** Occultism's summoning, familiar, upgrade and resurrection rituals, spirits with a
  random name; Roots' engraved sword with bark modifiers; MA Plus' black hole.
- **The result is one of its own ingredients:** AE2 plans no job for it. MA Plus seed copies, Ars warp scroll copies.
- **Neo Vitae's alchemy array:** the block is used up by each craft, so nothing is left for a provider to touch.
- **Not rituals**, they have slots and work with a provider or pipes as they are, or are used by hand: Theurgy's athanor, Aether's altar (a
  furnace), Ice and Fire's dragon forge, Oritech, Iron's Spells' cauldron, Cataclysm's Altar of Amethyst (one item, one recipe, no item
  access). Mahou Tsukai's circles have no recipes in its data. Mystical Agradditions brings recipes, no machine. Ars Ocultas' altar only feeds Occultism's bowl.

## A new machine
1. A class `<Mod>Rituals` in `ritual/`, registered in `Rituals.capabilities` with a **lambda**. A method reference loads the class even
   without the mod and crashes the game (`ritualNoneCheck`).
2. A rig in `dev/ritual/` and its lane in `RitualCheck`. A recipe nobody can feed in a check: `RitualRig.recipe` makes an own one.
3. A reason for every "no": a key in `en_us.json`.

## Traps
- **The job is saved before the items are placed:** some machines start, or throw something out, as soon as the last item lies there.
- **Cucumber** (`BaseInventoryTileEntity#saveAdditional`) does not call super, so NeoForge attachments of its blocks are not saved. MA Plus
  keeps its grand ritual there and the altar is already empty: after a restart everything would be gone. `MysticalPlusRituals#goesOn` puts it
  back.
- **Items with an entity of their own** (EvilCraft's potentia) are swapped by NeoForge as they enter the world. `RitualJob#throwIn` makes
  that entity itself, otherwise it looks as if the machine had taken the item.
- **The Hephaestus forge** only learns its pedestals while its floor is complete.
- **Forbidden & Arcanus destroys** the pedestal items of a ritual that is interrupted and only gives back the main item. That is the mod.
- **Nature's Aura and Roots** drop what is in a block only when a player breaks it.
- A provider that touches another inventory too puts there what the machine refuses. That is AE2; the provider should touch only the machine.

## Checks
- `ritualCheck` (headless, `run-ritual/mods`; `-PritualOnly=naturesaura+powah` for some mods). Each machine on its own ME network, items
  counted from the blocks' saved data, item entities and the storage, not through the adapters: something in the way (nothing taken, player
  told), crafted, reloaded in the middle, broken in the middle, short of power, blood and so on, provider as a cable part. Night machines go
  last. The reload saves jobs and block entities and reads them back within one run; it is not a restart of the server.
- `ritualNoneCheck` (`run-ritual-none/mods`, AE2 and GuideME only): nothing is registered, nothing crashes.
- `run-ritual/mods`: AE2, GuideME, the mods above with Mystical Agradditions, and their libraries: Cucumber, Patchouli, SmartBrainLib,
  Architectury, Cloth Config, Curios **9.5.1** (9.6.1 needs a newer NeoForge than the dev one), Cyclops Core, GeckoLib, Modonomicon,
  ObserverLib, Brandon's Core, CodeChicken Lib, PolyLib, Valhelsia Core.
- Seen red: without the taking of leftovers, the look for things in the way and `goesOn`; with jobs not saved.
