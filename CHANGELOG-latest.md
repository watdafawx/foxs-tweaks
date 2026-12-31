## 1.191.0

- AE2 autocrafting on ritual altars: put a pattern provider against the altar and encode the recipe as a processing pattern, in any order. No buffer
  chest, no filters, and it does not matter if the recipe uses fewer pedestals than you have. The result comes back into the provider.
- Works with Mystical Agriculture and MA Plus, Ars Nouveau, Actually Additions, Powah, Draconic Evolution, Nature's Aura, Neo Vitae, Occultism,
  Theurgy, Forbidden & Arcanus, Roots Classic, EvilCraft, Reliquary and Astral Sorcery.
- A craft of ours is marked in the world: a ritual circle, data cubes, a scan, motes in orbit, or all four (`ritualStyle`). It turns red when it is
  stuck, the item being made floats over the machine, a flash and a chime end it, and a machine that refuses a pattern shows what is in the way.
  Each of these has its own client setting, and `ritualEffects` turns off all of them.
- Something missing (power, Source, blood, night, a pedestal)? It is shown over your hotbar near the altar and in the Pattern Access Terminal.
- Whatever goes wrong, a broken pedestal, altar or provider, a restart, a second provider on the same pedestals, every item ends up in the network, in
  its block or on the floor, once. Items that players put or throw there are left alone.
- Patterns for several crafts at once keep going into the slots of machines that take them (natural altar, Ara Vitae, blood infuser and others).
- Only the server needs it (`ritualAutocrafting`, on by default). It stands aside for Magic/Ritual Automation.

## 1.190.0

- Wires: picking a side now shows the block in 3D. Click a face to take from it or put into it; drag to turn it. Each face says its direction, and Front or
  Back where the block has one. Colours and gliding arrows show which faces the box's wires take from, put into, or both.
- The eye in its corner shows the blocks around it as faint ghosts (off by default).
- An end that stands for a whole AE2 network says "Network", as sides do nothing there.

