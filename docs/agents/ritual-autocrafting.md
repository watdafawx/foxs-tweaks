# Ritual autocrafting: AE2 pattern providers on ritual machines

Scope: `ritual/`, `mixin/RitualBatchMixin`, `mixin/HephaestusForgeUpdateMixin`, `dev/RitualCheck`, `dev/ritual/`. Read [AGENTS.md](../../AGENTS.md) first. Built against the mod versions of ATM10 8.8
(`gradle.properties`) and AE2 19.2.20; Malum 1.8.2 as in TNP Limitless 8.

## What it does
A pattern provider (block or cable part) that touches a ritual machine hands it a whole processing pattern: any order, fewer items than
pedestals, no buffer chest. The result, what is not used up, and after a failure everything else goes back into the provider. One craft per
pattern; for several at once see [Batches](#batches). Common config `integrations.ritualAutocrafting` (default on). Stands aside for `ritual_automation`, which does the same.

## Engine
- `Rituals`: registers AE2's `CRAFTING_MACHINE` capability per block entity type, collects refusals, tells the player.
- `Ritual`: the adapter. `plan` (where each item goes, or why not), `run` (start it or keep it going; returns what it waits for), `result`,
  `working` (its empty places mean nothing), `catches` (an item it throws into the world is its result).
- `RitualJobs` (`SavedData` per dimension, `foxstweaks_rituals`): looks every 5 ticks. A job ends with a result, when its machine is broken
  or another, when a pedestal is broken while the machine is not `working`, or 5 s after its items are gone with nothing going on. Otherwise it
  waits as long as it takes: the items are safe where they lie. A broken pedestal does not end a ritual that still runs: its result would come
  with nobody waiting.
- `RitualJob#watch`, **every tick**: which places no longer hold our item (`gone`, saved) and whether the machine is still the same block entity
  (`broken`, saved). What lies in a `gone` place later is a player's and is never taken. `Ritual#watch` is the adapter's part of it.
- `RitualJobs#taken`: a plan that needs a block of another job is refused as occupied until that is over.
- **Dropping:** a job is removed before its items are dropped, and `dropping` keeps any other from catching them. Items with a thrower are never caught.
- **Other outputs of the pattern** must be in `Plan.back`, what the ritual is sure to give back (buckets, imbuement pedestal items, ...). Else it is
  refused (`also`): AE2 would wait for them for ever. A new machine that gives something back says so with `Plan#gives`.
- **An adapter that throws**, as after an update of its mod: logged, the pattern is refused (`error`) or the job given up with its items handed
  back. Never out of the tick: the job is saved, so the server would crash at every start.
- **A refusal holds 15 ticks** per machine and pattern: AE2 asks every tick.
- Stacks over 99 are saved as one item and an `amount`: `ItemStack#save` throws above 99, and that takes the server down.
- `Match`: which item is which ingredient. The pattern's order never matters. The result must be exactly the pattern's, components included,
  or AE2 would wait for ever: it is refused (`other_result`).
- **Shown to the player:** a yellow line over the hotbar of everyone within 16 blocks after 2 s, repeated, and the same line in the tooltip
  of the machine's group in the Pattern Access Terminal. Keys `foxstweaks.ritual.*`. No screen, no block of ours.

### Batches
A pattern of several crafts (8 to 8 on a blood infuser) is no ritual, but worked before: AE2 filled the slots, a pipe took out the results.
AE2 falls back to a block's slots only when its `CRAFTING_MACHINE` does not `acceptsPlans()`, and it asks that without naming the pattern. So
`RitualBatchMixin` wraps that one call in AE2's and AdvancedAE's `pushPattern` and says no for a pattern that `Rituals#leaves`: the machine is
marked `Ritual#batches`, the whole pattern is no recipe there, but it divided by a whole number is. AE2 then does what it did without us, its
blocking mode included. Such an adapter tells `NO_RECIPE` before `OCCUPIED`, or a filled machine would hide the batch. While a ritual is under way
there the batch waits. Marked: natural altar, Ara Vitae, hellfire forge, Tabula Vitae, both EvilCraft machines, imbuement chamber, Astral infuser.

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
| Malum | spirit altar, spirit crucible (its lower block), runic workbench, weeping well (the conduit in its middle) | empty item stands or pedestals; crucible: its impetus lies in it for good; the workbench needs no player |

### Not possible
- **Results that are no item, or not known beforehand:** Occultism's summoning, familiar, upgrade and resurrection rituals, spirits with a
  random name; Roots' engraved sword with bark modifiers; MA Plus' black hole.
- **The result is one of its own ingredients:** AE2 plans no job for it. MA Plus seed copies, Ars warp scroll copies.
- **Neo Vitae's alchemy array:** the block is used up by each craft, so nothing is left for a provider to touch.
- **Malum's others:** soul binding gives an effect, no item; what the repair pylon gives back depends on the worn item; the totem's transmutation
  changes blocks in the world.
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
- **The Hephaestus forge** only learns its pedestals while its floor is complete. When a ritual fails because a pedestal changed, it throws the
  main item out **and keeps it in its slot**: `ArcanusRituals#watch` empties the slot.
- **MA Plus** starts its grand ritual in the altar's own tick and the altar is empty from then on: `begun` is set in that tick, not at the next look.
- **The tree ritual** gives up without a word when the ring or the trunk has a gap. Only the saved `recipe` of a wooden stand says that it runs. A
  stand is not needed in the second half.
- **Malum's altar** takes items from every stand, pedestal, crucible and workbench within 4 blocks (3 up and down) and goes for the recipe that uses the
  most of what it finds. So a plan is refused while one of its items lies in reach, or something that makes another recipe of it, and stands in reach of
  another altar at work are left alone. What it has taken is inside it until the end: it throws that out when it loses its recipe, but not when it lost
  it in a restart (`Altar#run` takes it out then).
- **Malum's crucible** does not look for its recipe after a restart until something in it changes: `Crucible#run` makes it look. A provider on its upper half
  only fills the slots.
- **Malum's workbench and well** forget in a restart what they work on (the workbench even fails to load). The job holds the real items and they get copies.
- Malum's altar and crucible go on while there is enough, so a pattern of several crafts is a ritual there, not a [batch](#batches).
- **Occultism's result** appears in the exact middle of the bowl, or in an empty bowl that hangs up to 3 above it. An interrupted ritual drops what
  it has used in the bowl's own block. Only that is caught, and no more than was used.
- **Forbidden & Arcanus destroys** the pedestal items of a ritual that is interrupted and only gives back the main item. That is the mod.
- **Forbidden & Arcanus disconnected players** near the forge when a craft of ours was done: it sends the running ritual along, the client keeps it and
  later fails it without a position. `HephaestusForgeUpdateMixin` leaves it out of the update. Only a client shows this (`runRitualModsShot`).
- **Nature's Aura and Roots** drop what is in a block only when a player breaks it.
- A provider that touches another inventory too puts there what the machine refuses. That is AE2; the provider should touch only the machine.

## Checks
- `ritualCheck` (headless, `run-ritual/mods`; `-PritualOnly=naturesaura+powah` for some mods). Each machine on its own ME network, items
  counted from the blocks' saved data, item entities and the storage, not through the adapters: something in the way (nothing taken, player
  told), crafted, reloaded in the middle, broken in the middle, short of power, blood and so on, provider as a cable part. Night machines go
  last. The reload saves jobs and block entities and reads them back within one run; it is not a restart of the server.
- **What goes wrong** has cases of its own, in `RitualRig#more` of the machine it was found on: provider gone while it runs, pedestal broken or
  emptied, items of players on pedestals or thrown, altar replaced, saved in the tick it begins, a second provider on the same ring, other outputs,
  batches with a pipe, stacks of 128, an adapter that throws (`RitualFault` stands before the real one). `RitualLane#settled` counts: the result
  once and no ingredients, or all ingredients and no result.
- AdvancedAE is not in `run-ritual/mods`: that the batch mixin gets into its provider was looked at once, in the exported class (1.6.12).
- `ritualNoneCheck` (`run-ritual-none/mods`, AE2 and GuideME only): nothing is registered, nothing crashes.
- `run-ritual/mods`: AE2, GuideME, the mods above with Mystical Agradditions, and their libraries: Cucumber, Patchouli, SmartBrainLib,
  Lodestone (Malum's), Architectury, Cloth Config, Curios **9.5.1** (9.6.1 needs a newer NeoForge than the dev one), Cyclops Core, GeckoLib, Modonomicon,
  ObserverLib, Brandon's Core, CodeChicken Lib, PolyLib, Valhelsia Core.
- Seen red: without the taking of leftovers, the look for things in the way and `goesOn`; with jobs not saved. The cases under "what goes
  wrong" failed before their fix, except: the forge without its provider and a promised bucket that does come back (both were fine), an adapter
  that throws in `plan` (not run alone; `run` took the server down), and two written with the fix (`set` throws halfway, a batch during a ritual).

## Effects

`RitualShow` (optional payload, players within 56 blocks) tells clients of a ritual: RUNNING or STUCK (waiting for as long as the player is told after),
DONE or FAILED, and REFUSED with the blocks in the way (sent with each telling of a refusal; only for "occupied" are blocks around the machine that
hold something marked too, a best guess). `client/wires/RitualLines` draws them; flat colours only, see the class comment. Settings: client
`ritualEffects`, `ritualStyle`, `ritualStuckWarning`, `ritualOutputPreview`, `ritualRefusalMarks`, `ritualFinishBurst`, `ritualFinishSound`, `ritualFinishSoundVolume`.
`runRitualShot` (`run-ritual-shot`, needs AE2, Mystical Agriculture, shaders) films a refusal and a craft; the stuck look there is sent by hand,
the infusion altar has nothing to run out of. Frames are `screenshots/film-*.png`, joined with ffmpeg.

The circle goes around `Ritual#centre`: the machine, unless the pedestals stand around another block (the tree ritual's sapling, Theurgy's target
pedestal). It runs through the pedestals when they are about equally far away, and outside all of them when they fill a square or stand right at the
machine, where they would hide it. It steps up onto an edge one block high (the marble around an Astral altar). When the pedestals are all far away on
one side (Occultism allows 8 blocks), the circle is only as large as around a machine without any, and each pedestal gets a small ring.

`runRitualModsShot` (`run-ritual-mods-shot`, on rig, about seven minutes; `-PritualOnly=malum+powah` for some mods) builds every machine of `ritualCheck`
on the ground with its network, orders one craft and takes pictures 6, 14, 30, 60 and 100 ticks in: `screenshots/NN-<machine>-TTT.png`. The report says
`ON SCREEN` per machine once the result is in the network; whether the effect looks right is for you to see. Gradle fills its folder from
`run-ritual/mods` and the shaders of `run-ritual-shot`. FML loads with one thread there (`fml.toml`): CodeChicken Lib and Sodium wait for each other's
classes otherwise, and the game hangs while loading.
