<p align="center">
  <img src="src/main/resources/foxstweaks.png" alt="Fox's Tweaks" width="180" />
</p>

# Fox's Tweaks

A bundle of handy extras for **modded Minecraft 1.21.1 (NeoForge)**: decorations, building tools, AE2 helpers, gear tweaks and small fixes.

**You don't need any other mods.** Features made for another mod (AE2, Create, Apotheosis and so on) only switch on if you have that mod.

## How to install

1. Install **NeoForge 21.1.248 or newer** for Minecraft 1.21.1.
2. Download the `.jar` from the [Releases page](https://github.com/watdafawx/foxs-tweaks/releases).
3. Drop it in your `mods` folder.
4. Playing on a server? Put it on the **server and every player's game**.

## Keys and settings

- **Most hotkeys start with no key.** Pick your own in `Options → Controls → Key Binds`, under **Fox's Tweaks**.
- **Turn things on or off** in `Mods → Fox's Tweaks → Config`.
- **Recipes:** look up any item below in JEI or EMI.

![Settings screen](docs/screenshots/config-screen.png)

## What's inside

| Build and decorate | AE2 storage | Gear | World and tools |
| --- | --- | --- | --- |
| [Holograms](#holograms) | [Tag Pattern](#tag-pattern-ae2) | [Item Magnet](#item-magnet) | [Second Overworld](#second-overworld) |
| [Biome Wand](#biome-changer-wand) | [Tag Card](#tag-card-ae2) | [Apotheosis](#apotheosis-gear) | [Mob & Chunk Loader](#mob--chunk-loader) |
| [Terrain Flattener](#terrain-flattener) | [Tag Bus Editor](#tag-bus-editor-extendedae) | [Relics](#relics) | [Spawn Ward & Rain Shield](#spawn-ward-and-rain-shield) |
| [Large Toolbox](#large-toolbox-create) | [ME Variant Crafter](#me-variant-crafter-ae2) | [Enchanting Infuser](#enchanting-infuser) | [Data Workbench](#data-workbench) |
| | | [Attribute Dial](#attribute-dial) | [Lag and FPS tools](#lag-and-fps-tools) |

Plus [lots of small extras](#small-extras-and-fixes).

---

## Holograms

Decorations made of light. Show a block, item, mob, picture, video, 3D model or text anywhere. You can't bump into them and they don't cause lag from ticking.

1. Craft the **Hologram Wand**.
2. **Right-click a block** to make a hologram and open the editor.
3. **Right-click a hologram** to edit it. **Sneak + right-click** to remove it.
4. **Right-click the air** to see all holograms nearby.

![Picking what to show](docs/screenshots/hologram-picker.png)

![The hologram editor](docs/screenshots/hologram-creator.png)

**Make signs.** Choose a ready-made style, type your words, done.

| Shop sign | Café board | Diner neon |
| --- | --- | --- |
| ![Shop sign](docs/text-holograms/sign.png) | ![Cafe](docs/text-holograms/cafe.png) | ![Diner](docs/text-holograms/diner.png) |
| **Cyberpunk** | **Billboard** | **LED board** |
| ![Cyberpunk](docs/text-holograms/cyberpunk.png) | ![Billboard](docs/text-holograms/billboard.png) | ![LED](docs/text-holograms/led.png) |

**You can also:**

- Make them move, spin, follow a path or bounce to music.
- Wear them: a halo, something on your back, a pet that follows you.
- Stick them on **Create** trains and contraptions, so they ride along.

![A hologram riding a Create contraption](docs/screenshots/hologram-create-rotating.png)

---

## Biome Changer Wand

Change the biome of an area, so the grass, water and sky change colour.

1. **Right-click blocks** to pick the area.
2. **Right-click the air** to apply.
3. **Shift + right-click** to choose the biome and other options.
4. Made a mistake? **Ctrl+Z** undoes it.

| Choose | Result |
| --- | --- |
| ![Biome wand menu](docs/screenshots/biome-wand-gui.png) | ![Biome changed](docs/screenshots/biome-wand-applied.png) |

## Terrain Flattener

Flatten ground for a base without digging it by hand. It tries not to touch your builds.

- **Right-click** to flatten where you aim.
- **Shift + scroll** changes the size. **Alt + scroll** changes the height.
- **Shift + right-click** opens the menu. **Ctrl+Z** undoes.

| Aim | Done |
| --- | --- |
| ![Flattener preview](docs/screenshots/terrain-flattener-preview.png) | ![Flattened ground](docs/screenshots/terrain-flattener-applied.png) |

---

## Tag Pattern (AE2)

**One pattern instead of dozens.** "Any log becomes its stripped log", or "8 cables + any dye", takes a single slot in your pattern provider. Every result still shows up in the terminal on its own, and the craft uses the exact item you asked for.

1. In the **Pattern Encoding Terminal**, set up one example (crafting or processing).
2. Press the small **#** button. (Or right-click a pattern you already have.)
3. Check the list, untick anything you don't want, then **Save**.

To change what varies, click an ingredient at the top and scroll its tag.

| The button | One pattern, 16 colours |
| --- | --- |
| ![The # button in the encoding terminal](docs/screenshots/tag-pattern-terminal.png) | ![Tag Pattern editor](docs/screenshots/tag-pattern-editor.png) |

Works in AE2 and AdvancedAE pattern providers and the ExtendedAE Assembler Matrix. One ingredient can vary per pattern; stonecutting and smithing patterns aren't covered.

## Tag Card (AE2)

An upgrade card that makes a bus or storage cell **filter by tag**: "all ingots" instead of one slot per ingot.

1. Craft it (Advanced Card + paper + string) and put it in an import, export or storage bus, a cell or a view cell.
2. Put an item in a filter slot and **scroll the mouse wheel** over it to pick one of its tags.
3. **Right-click** a slot to exclude it instead. **Editor** is there for more complicated rules.

![Picking a tag with the wheel](docs/screenshots/tag-card.png)

## ME Variant Crafter (AE2)

Lets your AE2 system craft **every decorative version of a block**, without making any patterns.

1. Craft the **ME Variant Crafter** and connect it to your AE2 network.
2. Open it and put the blocks you care about in the grid.
3. Order any version from your terminal.

**Good to know:**

- **Shift + right-click** a block in the grid to get **everything from that block's mod**. The slot shows an `@`.
- The top button switches between **your list**, **only what you have in storage**, and **everything**.
- Break it and place it somewhere else: it **remembers its settings**.
- Works with Chipped, Rechiseled, Chisel Reborn, Factory Blocks, BetterBlockZ and the stonecutter.

![ME Variant Crafter](docs/screenshots/me-variant-crafter-gui.png)

## Tag Bus Editor (ExtendedAE)

The Tag Storage Bus and Tag Export Bus show **simple slots** instead of a text box: drop an item in (from your inventory, JEI or EMI) and scroll to pick its tag. **Text** switches back to typing.

For anything complicated, the **Editor** button opens a big screen: pick items instead of typing tag names, and see exactly what the bus will accept.

| Simple slots | Editor |
| --- | --- |
| ![Tag bus slot view](docs/screenshots/tag-bus-slots.png) | ![Tag bus editor](docs/screenshots/tag-bus-editor.png) |

---

## Large Toolbox (Create)

Like Create's Toolbox, but with **16 compartments** instead of 8. Comes in all 16 colours.

- Craft it from a normal Create toolbox. Your items come with it.
- Set the **Large Toolbox Wheel** key to grab items from a nearby box without opening it.

![Inside the Large Toolbox](docs/screenshots/large-toolbox.png)

---

## Item Magnet

Pulls dropped items (and XP) to you. Wear it in the **charm** slot with Curios, or just carry it.

- **Right-click** for the menu, **Sneak + right-click** to turn it on or off.
- **Filters:** nine slots. Each holds items, tags or whole mods and does one thing: take, send to **AE2**, **void** or leave alone.
  The first one that matches decides. *Others* and *No room* say what happens to everything else and when it does not fit.
- **Numbers:** turn the mouse wheel over an item in a filter to say where to stop, or how many to keep.
- **No-go zones** so it leaves your farms alone.
- **No pickup delay** (the clock beside Instant pickup) if you want items the instant it reaches them, thrown ones too.
- **Magnetar:** one block that keeps magnets out of an area you choose (other mods' magnets too), collects the drops
  there into the chest it sits on, or both.

![Item Magnet menu](docs/screenshots/item-magnet.png)

![Magnetar menu](docs/screenshots/magnetar.png)

![Magnetar with a filter and its outputs open](docs/screenshots/magnetar-outputs.png)

## Apotheosis gear

- **Hold Left Ctrl** over an item to see its affixes and gems in a tidy side panel.
- **Turn single enchantments or affixes off:** set the *Toggle Enchantments & Affixes* key, hold the item, press it and click a line.
- Affixes from other add-on mods work with Apothic Ascension and Ancient Reforging.
- Stronger-rarity guns (TACZ, Point Blank) hit harder.

![Turning affixes on and off](docs/screenshots/apotheosis-affix-toggle.png)

## Relics

- The research star puzzle **solves itself** (or gives you a button to do it).
- **Right-click** a relic to open its research screen.
- Click the star next to an ability and it **levels up by itself**.

## Enchanting Infuser

With **Enchanting Infuser** and **Apothic Enchanting**, the Infuser can also do Apothic's infusion recipes. Drag the three sliders (or press **Fit**), then press **Infuse**. The **+** button in JEI or EMI sets it up for you.

![Infusion sliders](docs/screenshots/infuser.png)

## Attribute Dial

Too fast? Reach too long? Turn your own stats **down** without taking your gear off.

Open it with the button in your inventory, drag a slider, done. It never goes above what your gear gives.

![Attribute Dial](docs/screenshots/attribute-dial.png)

---

## Second Overworld

A fresh copy of the Overworld to mine and explore. Build a portal like a Nether portal, but out of the frame block set in the config, and you're there. **Use dye** on portals to colour them.

![A dyed portal](docs/screenshots/overworld-copy-portal.png)

## Structures that don't clash

Structures no longer generate into each other: of two that would, one is left out (small ones give way to large ones, underground ones to both), or moved aside if you turn that on. The same seed always gives the same result. Already generated chunks are not touched, so in an existing world a new structure may clip an old one at the edge of explored terrain. It does nothing if another overlap mod is installed.

## Mob & Chunk Loader

Keeps your farm running while you're away: the area stays loaded, crops grow, spawners work and mobs don't vanish.

Place it, **right-click** to turn it on or change the size, **sneak + left-click** to pick it up.

![Mob & Chunk Loader](docs/screenshots/spawn-anchor-gui.png)

---

## Spawn Ward and Rain Shield

Two blocks that protect **a box you choose**. Right-click one, set the corners (type them, pick them in the world, or select chunks on a map), and press **Apply**.

- **Spawn Ward** (needs TorchMaster): a Mega Torch, a Dread Lamp or both, for when their fixed radius is wrong.
- **Rain Shield:** no rain or snow inside the box, and no lightning if you like. Needs no other mod.

| Spawn Ward | Rain Shield |
| --- | --- |
| ![Spawn Ward screen](docs/screenshots/spawn-ward.png) | ![Rain Shield screen](docs/screenshots/rain-shield.png) |

---

## Data Workbench

For pack owners and admins: change the game's data **without writing files by hand**.

Set the **Open Data Workbench** key (or type `/foxstweaks workbench`). Look up any item, then edit recipes, loot, villager trades and tooltips. Anyone can look; changing things needs operator rights.

![Recipe editor](docs/screenshots/recipe-editor.png)

## Lag and FPS tools

- **Server lag?** Type `/foxstweaks ticks` to see what is slowing the server down, find it in the world and remove it.
- **Low FPS?** The Tab list and a small corner display show FPS and memory, and a report shows what is eating your frames.

![Tick Monitor](docs/screenshots/tick-monitor.png)

![Performance display](docs/screenshots/perf-tab-overlay.png)

---

## Small extras and fixes

**Search boxes get smarter.** Typos still find things, and `Tab` finishes the word for you. Works in EMI, JEI, AE2 and more.

| You type | It finds what you meant |
| --- | --- |
| ![Typo](docs/search-assist/emi-1-misspelled.png) | ![Autocomplete](docs/search-assist/emi-2-autocomplete.png) |

**Other handy things** (each needs the mod it names):

- **Point Blank and TACZ** workbenches use items from nearby chests and AE2.
- **TACZ:** sneak + right-click the air to reset an ammo box. Guns draw faster.
- **EMI** uses less memory, and its `+` button works with Sophisticated Backpacks.
- **Ars Nouveau** gets source from Botany Pots, spawners and mob simulations.
- **TorchMaster:** the Mega Torch and Dread Lamp now stop Book of Dragons dragons from spawning.
- **Gadgets Against Grind:** wear the Temporal Pouch in its own slot.
- **Shrink:** one key to shrink yourself or a mob.
- **Emotecraft:** keep emoting while you walk.
- **Inventory Profiles Next** buttons move into FTB's sidebar.
- **Iris:** search your shader settings.
- Quiet fixes for crashes and lag in several other mods.

---

## For developers

```bat
build.bat build
```

The jar lands in `build/libs/`. `build.bat` uses the portable JDK 21 in `toolchain/`; with your own JDK 21, `./gradlew build` works too. Dependencies download by themselves. See [AGENTS.md](AGENTS.md) for the details.
