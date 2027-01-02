# Changelog

## 1.193.11

- Data Workbench: Inspect, Pot crop, Recipes, Tags, Market and Broken are much calmer. Each shows what you usually need; the rest is one click
  further (All details, Light & yield, Files & reset, Code & files, Review & add, Names & IDs).
- "Pick item" at the top opens the item grid. The picked item's name stands beside its icon, and the settings cog is now "Options".
- Values you used to click through (soil, drops, output, filters, category) are now lists.
- Pot crop: pick the block and the drops from a list, and type chances in percent. Market: type the price, any number from 1 to 64.
- Nothing you could do before is gone.

## 1.193.9

- "Pick in machine" for a block in another dimension now says so, instead of telling you to go closer.

## 1.193.8

- Wires: choose the slots an item wire takes from and puts into, each with a filter of its own. One wire can keep lava buckets in the fuel slot of
  five furnaces and give each furnace a different ore.
- New "Slots" row in a wire's window. It opens a panel with the machine's real slots: set one for all blocks of a box, or for a single one.
- "Pick in machine" opens the machine's own screen so you can click the slot you mean. Nothing in it is moved. Works in the same dimension.
- The wire's window lists every chosen slot. Click a line to change it.
- Works with machines that need two things in two slots, such as Mekanism's Metallurgic Infuser and Combiner, AE2's Inscriber and Ender IO's
  Sag Mill. Hopper Botany Pots cannot take soil or seeds this way: no side of theirs lets anything into those slots.
- If a chosen slot is gone, because a machine or the setup of its sides changed, the wire stops filling it and says so, instead of using another slot.
- Wires without chosen slots work as before.
- Server and players need this version together to open the Wires windows.

## 1.193.7

- Magnet zones: eight rows at a time, each with how far it is and which way, and unnamed ones are numbered ("Zone 3").
- A zone's page shows its corners as a small table, and Move is its middle.
- Fixed: changing a zone, such as making it stop everyone's magnets, moved it in the list.

## 1.193.6

- The Magnet and Magnetar windows are now real inventory screens. They look the same, but everything you know from other
  inventories works in them: spreading a stack by dragging, double click to gather, TrashSlot, Mouse Tweaks, sorting mods,
  and JEI's and EMI's recipe keys.
- Shift-click still adds an item to a filter, and an item carried or dragged onto a filter is still only named there.
- TrashSlot's slot is on from the start in both windows and moves aside when a panel opens.
- The magnet you are editing cannot be moved while its window is open.
- Server and players need the same version again: both sides have to update.

## 1.193.5

- Magnet and Magnetar filters: the #tag or @mod line now lists matching tags and mods as you type.
- The inventory in the Magnet and Magnetar windows works like any other: pick up and move items, drop key, number keys, off hand key.
- Shift-click adds an item to a filter straight away, or carry it there.
- Items there show their full tooltip, mod name included.
- A filter entry's menu is tidier: item, mod and name at the top, the tags in their own list.
- The tooltip of a filter with several entries no longer splits them apart.
- Pictures on the Magnet's and Magnetar's buttons are a little smaller, with room around them.

## 1.193.4

- Data Workbench: new layout. Every page has the same title bar (page name, item, Auto, Reload, settings), its own controls under it, and its
  Save, Undo and file buttons in one bar at the bottom. The sidebar lists the pages by name under Item, Data, World and Fix.
  Texts cut on a small window show in full when you point at them, and the light theme is easier to read. Every button and shortcut is still there.

## 1.193.3

- Magnet and Wires filter boxes: autocorrect no longer changes what you add or the name you save.
- Search boxes: words can be typed in any order, underscores count as spaces, and the closest name is listed first.
- The recipe browser finds recipes by item name, and no longer cuts the closest ones off its list.
- Tag Bus editor: large tags are no longer missing from suggestions, and "c:iron" finds c:ingots/iron.
- Settings search suggests setting names. Shader settings search only skips letters when nothing else matches.
- Hologram picker: "craft" no longer lists every vanilla block.

## 1.193.2

- Attribute Dial: searching lists only attributes containing what you typed. Skipped letters ("blkrng") are tried only when nothing else matches.

## 1.193.1

- Settings: help texts checked against what the settings do now and rewritten where wrong or hard to read; restart and reload badges corrected (Hats lookup cache applies at once, TACZ fast model render needs a resource reload, Variant Crafter tags need a world reload).

## 1.193.0

- A settings screen of our own: every setting sorted by feature instead of by file, with on/off switches, search, a list of what you changed with undo,
  and a picture of the screen to place HUD icons. Settings for mods you do not have are hidden. NeoForge's plain list is still in the cog menu.
  Your saved settings are unchanged.

## 1.192.0

- AE2 autocrafting on ritual altars now works with Malum: spirit altar (spirits and stand items come with the pattern, several crafts at once too), spirit
  crucible (the impetus stays in it), runic workbench and weeping well.
- The ritual circle is no longer hidden under pedestals that stand close together (MA Plus' grand infusion, Draconic Evolution, the imbuement chamber),
  and lies around the sapling of Nature's Aura's tree ritual and Theurgy's target pedestal instead of beside them.
- Fixed: players near a Forbidden & Arcanus Hephaestus forge were disconnected when an AE2 craft on it was done.

## 1.191.1

- Ritual autocrafting: the finish chime has a volume setting (`ritualFinishSoundVolume`, up to 4 times as loud).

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

## 1.189.2

- ae2helpers: the import card no longer takes away ExtendedAE Plus's upgrade slots or covers them. Its slot now sits below the other upgrade slots.
- No import card slot on InsaneAE's Quantum CPU, which never pushes into a neighbour.
- All of this stands aside once ae2helpers fixes it itself.

## 1.189.1

- Structures no longer generate into each other. Of two that would clash one is left out, large surface structures before small
  ones, small ones before underground ones. The same seed always gives the same result. On by default, existing worlds too: generated chunks are not touched
  (`structureOverlapFix`: ON, AUTO for new worlds only, OFF). `structureOverlapMoving` (off) tries to move the loser up to 64 blocks instead.
- Stands down when Overlapless, Structurify or another overlap mod is installed.

## 1.188.0

- Wires: click a wire in the chart and its settings open in a window over it, with your inventory beside them. Everything takes one line, tooltips explain the rest.
- Wires have six filters, each a list of items, `#tags` and now `@mods`. Click something in your inventory to filter it. Wires you have keep their filter.
- "Keep in source" and "Stock in target" can be set for each entry of a filter too. For a tag or a mod the amount counts for each of its items; an item listed itself goes before its tag.
- Batch and Delay: set how much a wire sends at once and how often, up to what its upgrade can do. Wires you have stay as fast as they were. Another upgrade resets both.
- Reverse and Reverse all now swap Keep and Stock, so every amount stays with its block. Before, the stock was switched off.
- Netherite wires move 137,438,953,408 RF per tick, as in Logistics Networks. A server config with the old default (2147483647) gets the new number by itself.
- "Stock in target" now works for all kinds with a filter and takes up to 10T; AE2 is asked for at most a million at once. Tags and mods are filled up but never crafted.
- Server and clients both need this version for wires.

## 1.187.0

- Wires cost the server less, most of all with big storages, with one wire for many machines and with full targets. All wires together now use at most
  20 ms of a tick; what does not fit goes first in the next one (`wiresTickBudget` in the server settings, 0 for no limit).

## 1.186.0

- AE2 crafting times: the list of CPUs shows how long each of them still needs, or that it is stuck. Also with AdvancedAE's and NeoECO's CPUs
  and on their own screens.
- AE2 crafting times: point at something craftable in a terminal to see how long one and 64 of it take, how long the last order took, and
  what is being made of it now. Nothing is shown for what the network never made.
- AE2 crafting times: ME Requester's rows show how long an order still needs or that it is stuck. Point at the item for the time of a batch.

## 1.185.1

- AE2 crafting times: the buttons keep clear of the frame around them.

## 1.185.0

- AE2 autocrafting shows how long things take. The crafting plan and the crafting status have a time under each item and one for all of it below
  the window. The times are learned from what your network makes, so the first craft of an item has none yet.
- An item that is stuck says so in red. Point at it for the reason: nothing comes out, an ingredient or a pattern is missing, or no power.
- Click an item to outline its pattern providers in the world, through walls. "Show machines" and "Show ... stuck" do it for all at once.
- Works with AdvancedAE's quantum computer, NeoECO's computation system and its own screens, Applied Enhancements' plan, fluids, Mekanism
  chemicals and Applied Flux power, and next to AE Crafting Tracker. It only watches AE2 and changes nothing in it. Off switch: "AE2
  crafting times" in the settings.

## 1.184.1

- Wires chart: a wire's filter says "Whitelist" and "Blacklist".

## 1.184.0

- Wires chart: "+" beside "Carries" adds another wire of the same kind between the same two, for other sides and with its own filter, such as ore into the
  top of a furnace and coal into its side.

## 1.183.0

- Wires: soul wires, with Industrial Foregoing Souls. Link a Soul Laser Base to a machine or crop and it is sped up as by 1 to 6 Soul Surges, at the
  same cost: one soul per surge every 15 seconds. Set the number with "Surges" in the Wire Tool's menu or in the chart. Surges already beside a
  block count towards the 6. With Soulplied Energistics the souls can also come from ME storage.
- Wires chart: a new side panel for a wire. Both ends and the status have their own lines, settings are grouped, On, Reverse and Delete stay at the
  bottom, and "Carries" asks before it clears a filter. Reverse asks which wires when there is more than one between two boxes.

## 1.182.0

- Wire Tool: hold Ctrl while pulling a link and every touching block of the same sort comes along, such as a row of furnaces; hold Alt for all of
  them within 8 blocks. Works from the row to a chest and from a chest to the row. Up to 64 blocks. Both keys can be changed under Controls.
- Wires: with Applied Flux, "Use storage network" on an ME Interface now also moves power stored in ME cells.

## 1.181.0

- Wires: turn a link round without making it again. "Reverse" is in the Wire Tool's menu of a link and on a selected wire in the chart;
  "Reverse all" turns every wire between the same two boxes. Filter and upgrade stay. Keeping a stock by autocrafting is switched off by it.

## 1.180.0

- Wires: the chart is a window now. Drag its bottom right corner to resize it; it opens again at that size.
- Wires: your networks are tabs along the top, with a + for a new one. With more than fit, use the arrows or the mouse wheel.
- Wires: the five speed levels are a row of buttons, for a wire and for the whole network, instead of a list.
- Wires: name, frame colour, speed, players and links of a network show whenever nothing is selected. Stuck wires are listed below, and a
  warning button at the top counts them; click it to go from one to the next.
- Wires: new look for the chart. Wires that are moving something run in the colour of what they carry, quiet ones are grey, stuck ones have a
  "!". A legend in the corner says what the colours mean. Tidy, All wires and Fit are on the chart itself.
- The Hologram Creator's colour picker now comes from Fox UI 1.8.0, so other screens can use it. It looks and works as before.

## 1.179.0

- Wire Tool: distant and cross-dimension links show a glowing portal at each end, the other end’s coordinates or dimension, and the live transfer status. The chart keeps the remote dimension visible even when a node is unloaded.
- Wire Tool: Collect and Send to survive hotbar changes. Shift-right-click a waystone or teleport pad to use it mid-link.
- Resize the Effects panel one pixel at a time. Above or below the inventory, it snaps to the inventory’s width and left edge.
- Item Magnet and Magnetar: no more coloured line under the buttons, so they keep their bevel.
- Magnetar: Store and Retrieve are now a + and a - key either side of the XP bar.

## 1.178.1

- Quantum Crafter with a Crafting Card: the switches under the patterns sit below the rail instead of being covered by it.

## 1.178.0

- The Quantum Crafter (AdvancedAE) takes AE2's Crafting Card, in a new sixth upgrade slot. With the card it has AE2 craft whatever its patterns are
  short of and carries on by itself, for all nine patterns at once. Without the card it works as before.
- An ingredient that has no recipe, like a farmed nether star, does not hold up the rest: the other ingredients for one batch are made ready, and it
  crafts as the farmed item arrives.
- It respects the minimum you keep and the limit of each pattern, uses any substitute that can be crafted, and never takes a product apart to make
  the same product again. Patterns that need the same ingredient take turns.
- The nine patterns sit in a dark rail, and each lights up with what it is doing, in its own colour and motion: crafting runs like the crafter's
  own face, waiting on AE2 climbs up the sides, no recipe is a broken red frame, no free crafting CPU counts down to the next try, stock limit
  reached is lit and still. Switched off, stopped by redstone, no room or offline is dark and faded.
- Point at a pattern to read it: what AE2 still has to bring, how much there is of what is needed, or what one craft takes. Shift shows the
  pattern itself.
- Crafting jobs survive a restart, and end when you take the card out or break the crafter.
- Setting "Crafting Card in the Quantum Crafter", on by default. If AdvancedAE Addon is installed, its own version of this is used.

## 1.177.0

- New screens for the Item Magnet and the Magnetar: everything on one page. One row of nine filter slots, switches as pictures that say what they
  do when you point at them, and your inventory below. Click a slot and the filter opens beside the window. Each filter holds items,
  tags and whole mods, mixed as you like, and does one thing: Take, AE2, Void or Leave. On the Magnetar these are Store, AE2, Void and Skip.
- The first filter that matches decides. Drag a filter to change the order, right-click it to pause it. A paused filter keeps its items.
- Drag an item from your inventory onto a slot, or Shift-click it to start a new filter. With a filter open, a click puts an item in and another one
  takes it out. Dragging from JEI or EMI works too, and so does typing a #tag or @mod. There is room for 54 entries.
- Click an entry to choose what it stands for: only this item, everything with one of its tags, or its whole mod. You can change it back any
  time. Right-click removes it.
- Each entry has its own conditions: name, enchanted, durability and exact data.
- Each entry can have its own number: with Take where to stop, with AE2 and Void how many to keep. It is shown in yellow on the entry and counted
  for each kind of item, so 64 for a tag means 64 of each. Turn the mouse wheel over an entry to set it, or over a slot that holds just one:
  1 at a time, with Shift to the next 16, with Ctrl to the next 64. 0 is no number. You can also type it in the entry's menu.
- Others says what happens to everything that is in no filter. It can never be Void.
- No room says what happens when it does not fit: leave it, send it to AE2 or void it. Void only deletes when the storage is really full, never
  because AE2 is offline or the chest is gone. It spares named and enchanted items if you want. The magnet also
  spares anything a player threw.
- Magnetar: the barrel in its title opens Outputs, the block unfolded with AE2 beside it. Click a face to choose what goes there: the selected
  filter, Others, XP or all of them. What has no face goes into the block it sits on, and XP stays in the Magnetar.
- Magnetar: store your own levels in it and take them back. Click for 1 level, Shift for 10, Ctrl for all. A bar shows how much is stored.
- The barrier in the magnet's title opens your no-magnet zones. On a wide enough screen both panels stay open together.
- A dot beside the title says whether AE2 is linked (green), not linked (gray) or offline (gold).
- Fixed: Jade called the Magnetar's tank empty while it held experience. It now shows the amount, also before you pick a fluid, and pipes can
  pull it. Nothing is sent anywhere until you pick a fluid.
- Your magnets and Magnetars keep doing what they did. Their old lists become filters; if that makes more than nine, the row gets pages.
- Removed: the Include, Exclude and Off lists, the separate Void and AE2 lists, and priorities (the order of the row replaces them).
  Clicking your items in the magnet's window no longer moves them.
- What was called Destroy on the magnet and the Magnetar is now called Void.
- Links in the world cost far less FPS while you hold the Wire Tool, in both styles, with and without shaders. A network with
  a thousand links takes less from each frame now than one with 160 did. They look the same as before.
- Aiming at links, the labels on blocks and the line above the action bar are cheaper too, and changing one link in a big network no longer works
  out all the others again.
- The server sends what links are at half as often, with the same information. Without the Wire Tool in hand nothing is sent or drawn.

## 1.176.0

- New controls for the Wire Tool. Hold right on a block, pull to another one and let go: they are linked, first to last, with the Wire Nodes they
  need. Pull across several blocks of the same sort to link them all at once, five furnaces into a chest for example; with Shift any block
  counts. While pulling, tap left to turn the direction round and scroll to pick what it carries. Letting go over the floor does nothing.
- Click right for a small round menu. On a block: Collect, Send to, Filter, Remove. On a link: Filter, Faster, Carries, Remove. On the floor or
  in the air: Undo, Network, Chart and, with AE2, ME link. Left-click a link or a block to take it off.
- Nothing stays switched on after a link any more. Only Collect and Send to do, for blocks that are too far apart to pull across; a yellow
  banner says so until you click the floor or put the tool away.
- Undo takes back your last moves with the Wire Tool, up to 20, and gives back or takes what they cost.
- The filter is picked from your inventory and the upgrade from a list. Holding them in the off hand, Shift+right-click to hold a block and Shift+scroll are gone.
- New kind of wire: redstone. It powers the target as strongly as the source is powered, also far away or in another dimension. The strongest
  of several wins, and one source can feed many. Pick it under Carries or by scrolling while you pull.
- Links look different in the world: smooth beams that glow. Moving links light up, waiting ones are thin, switched-off ones dashed. A white !
  sits at the end where something is wrong, a full target for example; aim at the link and the text says what. Each kind has its own shape.
- Click right on the floor and choose Lines to change that. Glow or Classic, and one switch each for: the item or fluid riding along (Cargo), each
  kind moving in its own way (Motion), new links shooting out (Snap), the whole chain lighting up when you aim at a block (Chain), and
  blocks lighting up when something arrives (Pulse). The same settings are in the client config, section wires.
- Hold Shift to click a block that a link hangs in front of.
- New animated high-tech item art for the Wire Tool, the Wire Node and the four wire upgrades.
- Update the server and all players together: the wires of older versions don't understand this one.

## 1.175.0

- Wires and AE2: link the Wire Tool to your ME network. Right-click an ME Wireless Access Point with it, or put it in the access point's slot
  like a wireless terminal. Shift+right-click an access point to unlink. The tooltip says what it is linked to. Range and power work as for
  a wireless terminal.
- With a linked Wire Tool, Wire Nodes and Wire Upgrades you don't carry come out of the ME storage. If there are none, they are autocrafted
  and put on by themselves when done, also if you log out in between. If something is in the way by then, the item stays in the ME storage
  and you are told why. Left-click the block to call a crafting Wire Node off.
- Wire Nodes and upgrades you take off go into the ME storage when your inventory is full.
- New wire option "Craft when out", for item and fluid wires from an ME storage: keeps the amount you choose in the target and autocrafts
  what the storage lacks. The chart says when it is crafting, and what is wrong when it cannot: no pattern, which ingredient is missing,
  no crafting CPU. It needs a list of items or fluids; tags are filled up but not crafted.
- Server config: "Start AE2 autocrafting" (section wires) switches the crafting off.
- Update the server and all players together: wires of 1.174.0 and 1.175.0 don't understand each other.

## 1.174.0

- Wires, a logistics system of our own. Wire chests, tanks and machines right in the world with the Wire Tool, or on a chart.
- Wires carry items, fluids and power, Mekanism chemicals, and Ars Nouveau Source. Each shows up only when its mod is installed.
- Wire Tool: right-click a block to add it (costs a Wire Node). Shift+right-click it to hold it: it sends to the blocks you click next; once
  more and it takes from them; once more lets go. Shift+scroll picks what the link carries, and an item in your off hand becomes the filter.
  Left-click takes a Wire Node off again and never breaks the block. Right-click the air to let go, or to open the chart.
- With the Wire Tool in hand you see the links as coloured lines with dots running the way things go, IN and OUT on every block, a
  preview of the next link, and a line above the hotbar with network, held block, direction and kind.
- Drag from one box to another to wire them. No channels: only wired boxes exchange anything.
- Each wire has a filter (items or tags), a keep amount, a priority, a way of sharing and block sides. Boxes can be grouped and named.
- Speed levels, as fast as those of Logistics Networks: craft Iron, Gold, Diamond and Netherite Wire Upgrades and put one on a wire, or one on a
  whole network so that every wire in it gets at least that speed. Choose it in the chart, or hold an upgrade in your off hand while linking.
  Take it off or delete the wire and you get it back. Upgrades of Logistics Networks fit too. No upgrade is needed for other dimensions.
- The numbers of every level and the price for a network are in the server config, section "wires".
- The chart shows the factory from left to right and marks only problems. Click a box to see what comes in and what goes out.
- Works with AE2: a node on an ME Interface can use the whole storage network, with Applied Mekanistics and Ars Energistique also for chemicals and Source.
- Made for playing together: wiring lives in named networks. Invite friends, or let your FTB team or everyone on the server edit one, and
  you all see each other's changes while the chart is open. You get your first network by itself; the button at the top left switches,
  makes and changes them. New Wire Nodes join the network you used last. Right-click one with the Wire Tool to open its network.
- Networks exchange nothing until you link them. Then you can add boxes of the other network to your chart and wire them; they carry its
  colour and name. If the link ends, those wires pause and say why, and no items are lost.
- Node frames have the colour of their network, and only players who can edit it see them. Show them always, while you hold a wire item,
  or never (button in the chart, or a key you can set), and hide single nodes in their box panel.

## 1.173.0

- Removed the Magnet Blocker block; the Magnetar does its job. Blockers you already placed turn into Magnetars that only block magnets,
  with the same area, owner and redstone mode, and Magnet Blocker items turn into Magnetars.
- Item Magnet and Magnetar: calmer, clearer screens. Settings are tick boxes with a name instead of pictures: everything on the General
  tab, Send to AE2, Overflow, Destroy and Protect, and on the Magnetar Collect, Block magnets, Collect XP and Void extra.
- The tabs show real items at full size, which follow your resource pack, and tools are plain one-colour signs. "Exact" is a word now.
- The redstone button of the Magnetar shows gunpowder (ignored), a torch that is off (low) or lit (high), or a
  repeater (pulse).

## 1.171.0

- Magnetar: collects experience. The new Experience tab switches it on, shows how much it holds (up to 2,147,483,647 XP), and lists every
  XP fluid your mods add. Pick one and it is pushed into the block you choose or the ME network; pipes can pull it from any side.
  The rate follows the fluid's own mod (20 mB for 1 XP for most, 1 mB for Create Enchantment Industry), and can be set in the server config.
- Magnetar: when the XP buffer is full, more orbs are destroyed, or stay on the ground if you switch off Destroy overflow. Breaking the
  block keeps the XP in the item.
- XP collecting is off until you switch it on, also on Magnetars you already placed.
- Item Magnet: Instant takes what blocks and mobs drop, and their XP, before it appears in the world, like the Magnetar does. Filters,
  no-go zones and Void still apply, and what does not fit lands on the ground.
- Item Magnet: the General tab writes a short name next to every switch, and says which key toggles the magnet or that none is set.
- Item Magnet and Magnetar lists: the wheel only scrolls, it no longer changes an entry's amount or priority. Those are now typed or
  stepped on the entry's own page. The header says Include, Exclude or Off, an entry that is refused says why, and the red 0 on
  Destroy and Void lists is gone: no number means all of it is deleted.
- Item Magnet: the AE2 tab writes the link status next to its title.
- Magnetar: the Output tab says where everything else goes, and each entry shows the letter of its side.
- Zones without a name show their position. Size presets read S, M and L. Disabled buttons look disabled in the light theme.
- Fixed: a name typed into a list entry was lost when you then changed how the entry matches.

## 1.170.0

- Buttons say what state they are in: the chosen one is light blue, the one under the mouse is a lighter grey, one you cannot
  use is flat and faint, and a screen's main action is dark blue. Before, hovering looked the same as chosen.
- Ticked boxes show a tick instead of a dash.
- Frosted Glass has a Blur slider in the cog menu. All the way left turns the blur off.
- Tick Monitor: Kill all is red, shows about how many mobs it will remove, and leaves villagers alone unless you tick a box.
- Magnet and Magnetar: the window title names the button you point at, the - and + of number fields can be seen, the zone list has
  a scrollbar, and the area pictures of the Magnet Blocker follow the light theme.
- Magnet HUD editor: the spot in use is lit.
- "Did you mean" stands inside the search box where there is room, so it no longer covers what is below.
- Settings show words instead of names like WINDOW_TOP, and the effects options say "Inventory" where they mean that panel.
  Filters say Include and Exclude. The wands and the hologram list lost their jargon.
- The Effects look screen lights the look in use; the hologram list and sky mask screens are no longer dimmed twice.
- Affix panel: long lines wrap instead of running off the screen. A panel taller than the screen is drawn smaller until it fits. It lists a disabled affix once, not twice.
- Spawn Ward and Rain Shield: the small map shows the ground without FTB Chunks too.
- Data Workbench: the column about an item updates when you save, and the removal rules text no longer runs under the cog.
- Search boxes in our own screens only suggest and correct to words that are in the list you are searching.
- Data Workbench: the light theme covers the lists and panes too, not just the frame. Market prices name the item when a recipe
  uses the default payment, instead of "1 x ?". A save that another pack overrides is amber, not green, and the message goes away
  when you change tab or item. The tooltip rule buttons are labelled Action, Where and When.
- Hologram Creator: the text field shows coloured words in their colour instead of codes, and Enter starts a new line. The Codes
  button shows the codes. The hotbar and other overlays are hidden while it is open, the hint line can be read in the light theme,
  Turn curves are dashed, the Move tab is now Motion, and an item part says "Change item".
- Hologram picker: pointing at another mob or block no longer shows its picture beside the settings of the selected one, and no
  tooltip covers the Pick button.
- Spawn Ward: the two switches say what they do (Block hostile spawns, Block friendly spawns), the height fields read "from ... to"
  and put themselves in order, and the buttons are Save and Save & close. The Rain Shield shares the last two.
- Tag Pattern: the items without a match are listed after the others. Click "20 without a match" to jump to them. Unticked rows
  can be read in the light theme.
- FPS highlights: labels in the world no longer cover each other. One that has no room is counted on the label in its place ("+3"). They have a dark background and stay readable with shaders.
- Logistics flow picture: has a title, a Back button and the cog menu. Every box says where its block is, so three chests can be told
  apart; point at a box for the whole list.
- Attribute Dial: an attribute your gear does not raise says so instead of showing Full at 100%. A search selects its first result.
- Enchanting Infuser: "Out of range" now names the stat, like "Quanta is 60, needs 30-50". Fit is called Set sliders, Shelves is
  called Use shelves.
- Relics auto-level star: moved off the gold cap, and its corner shows the mode: this ability's turn as a number, or a loop for
  round robin.
- Inventory Profiles Next's own two buttons are hidden while ours are in FTB's sidebar, where they used to lie on top of each other.
- Terrain Flattener: works near the bottom of the world, where "natural blocks only" refused every column, and never replaces bedrock.

## 1.168.1

- Item Magnet: AE2 Overflow now works on its own. Before, it did nothing unless Send to AE2 was on too.
- The inventory in the magnet and Magnetar filter screens now works like a normal one: move, split, swap and throw items.
  Shift+click an item, or drag it onto the filter slots, to add it.
- The magnet and Magnetar screens are redone in the style of other tech mods: as wide as the inventory, small picture
  buttons that are lit when on and crossed out when off, and a tooltip on each that says what it does. The whitelist and
  blacklist switch is a white or black sheet of paper.
- The filter list is one row until you click its header, which opens all 54 slots. An entry's settings open as a page.
- The hotbar in those screens is set apart from the rest of the inventory, as everywhere else.
- The Magnetar has one window with four tabs (Area, Collect, Destroy, Output) instead of three separate screens.
  Its area is shaped in the world, too: look at a side of the box and scroll.
- Where the Magnetar puts items is picked on the unfolded block, as in Mekanism: click the side, or the ME network.
  Shape and size presets, and the reach of a new zone, open from a button instead of always being on screen.
- Magnet zones: a list with names, distance and direction. New zones are made around you or from two corners, and shaped in
  the world the same way.

## 1.168.0

- Magnetars can send drops to ME storage through a cable or linked Wireless Access Point. Choose ME per output rule and send overflow to the mounted inventory or leave it on the ground.
- New block: Bookshelf of the Raven (needs Apothic Enchanting). One shelf replaces a whole setup: set Eterna, Quanta and
  Arcana with sliders and switch treasure, stability and all clues on or off. Works with every Apothic table, the
  Enchanting Infuser and Create: Enchantment Industry's infuser. Servers can cap each value.
- The shelf is alive: its books fly out and trade places, an eye follows you, books orbit it, runes stream to the table, a
  winged tome helps while you enchant or Create's infuser works, a finished enchantment awakens a raven constellation, a
  library of real blocks, mist and flying books runs on behind the books, and it has a new mood every day. Each effect has its own client setting.
- Effects filters, separate for the HUD and the inventory: hide an effect until it runs out or for good, hide infinite
  effects, and a bindable "show everything" key. Right-click in the panel changes the HUD, Ctrl+right-click the
  inventory, and the cog's Filters page lists and searches them.
- New: Effects. The status effect list beside your inventory and the icons on the HUD are readable now, however many you have.
  Effects your gear keeps refreshing are gathered in one place; effects that will really end get a countdown with their time, harmful ones first in red.
  Click an effect in the inventory to pin it to the HUD, right-click to hide it until it runs out. Drag the panel by its title and
  resize it at its corner; the cog opens settings and the HUD editor. Works on any server. Turn it off with "Fox's effects display"
  in the mod's settings.
  Eight looks to choose from, separately for the HUD and the inventory: Medallion, Cards, Colour bars, Soft fade, Vials, Honeycomb,
  Vanilla frames (follows your resource pack) and Plain text. Pick one with a live preview under the cog, "Choose a look".

## 1.167.1

- The Item Magnet reaches the AE2 network wherever your wireless terminal does (booster cards, quantum bridge card,
  range add-ons). A magnet linked on its own also counts AEInfinityBooster's Infinity and Dimension cards.

## 1.167.0

- Omni Upgrades can install ae2helpers' import card into pattern providers, one or all connected ones with Sneak +
  Right-Click.
- Omni Upgrades' Sneak + Right-Click also converts connected machines with ExpandedAE's and Applied Create's pattern
  provider upgrades and ME Router's router upgrades.
- Fox's Tweaks leaves ae2helpers' import card alone once ae2helpers has these fixes itself
  (Rearth/ae2helpers#13), so bulk results are not expected twice.

## 1.166.0

- AE2 machines from any addon that the Acceleration Card speeds up through AE2's network tick now take InsaneAE's
  acceleration cards too (ECO Integrated Working Station included). Blocks also take AE2 Overclocked's capacity and super
  energy cards; the ECO station also its overclock card. Machines a card would do nothing for are not offered it. New
  settings `universalAccelerationCards` and `universalAccelerationCardsSkip`.
- ae2helpers' import card: its slot now sits in the upgrade column instead of on top of it, and is gone from the ECO
  Large station's pattern bus, where it did nothing. Results pushed in bulk by InsaneAE's Quantum CPU are imported.
- Shift-clicking an upgrade card into a pattern provider installs it instead of dropping it in the return inventory.

## 1.164.0

- The magnet's and the Magnetar's filter screens show JEI or EMI beside them, and items can be dragged from the list
  onto the filter. Favourites drag too, and EMI's favourite key now works on these screens and the tag bus editor.

## 1.163.0

- Magnetar: the Item Collector and the Magnet Blocker are now one block with two switches, "Block magnets" and "Collect
  items". With both on, it keeps magnets out of an area and collects only what its filter lists. Placed collectors keep
  working as before. Placed Magnet Blockers keep working but are no longer craftable: craft one with a hopper into a
  Magnetar.

## 1.162.0

- Tag Pattern: the "#" button is in AE2 WCWT's all-in-one terminal too. It does not auto upload the pattern.
- Fixed: the Tag Pattern editor was still slow to open in large packs, mostly for crafting patterns. Pattern providers
  work out crafting Tag Patterns faster too.

## 1.161.1

- Fixed: opening the Tag Pattern editor could freeze the game for a minute in large packs.
- Tag Pattern editor: pointing at the tag lists every tag with how many patterns it makes, scroll to choose. Drag the
  corner to resize, the cog sets light or dark and the GUI scale, and it uses the same widgets as the other screens.

## 1.161.0

- Logistics Networks: "Flow", a picture of the whole network from left to right, with what each box sends drawn as a
  coloured line. Nodes on the same kind of block, wired the same way, become one box ("8x Furnace"). Click a box to open
  one of its nodes, right-click to name it.
- Logistics Networks: one line above a node's screen says where the open channel goes. Point at another channel tab to
  see where that one goes; click the far end to open that node.
- Logistics Networks: a channel list beside the node screen, with each channel's name, direction, items, source and destination.
  Click a row to switch to it, or its other end to open that node.
- Logistics Networks: "Flow" opened from a node starts lit on that node's channel; pointing at a box lights its chain.
- With JEI or EMI, their favourites stay visible above these, and their panels do not overlap them.
- A button beside those screens turns all of it off. Needed on the server as well as the client.

## 1.160.1

- Item Magnet: new "No pickup delay" switch (off by default), the clock on the end of "Instant pickup". The magnet takes items at once, thrown ones included;
  "Instant pickup" alone still waits on thrown items. Servers turn it off with magnetAllowInstant.

## 1.159.1

- Tag Pattern (AE2): hold an encoded pattern and right-click to make it stand for every item of a tag. One
  "any log -> stripped log" pattern takes a single provider slot, and each log is still craftable on its own. Works
  with processing and crafting patterns in AE2 and AdvancedAE providers and the ExtendedAE assembler matrix.
  Vary the dye in "8 cables + dye" and one pattern covers every colour; the editor picks the dye itself.
  The new # button in the pattern encoding terminal encodes the grid and makes it a Tag Pattern in one go.
- Fixed: the magnet HUD icon no longer stretches while animating.

## 1.158.0

- The Magnet Blocker (and no-go zones set to stop everyone) now stops other mods' magnets too: Simple Magnets,
  Draconic Evolution, Sophisticated, Actually Additions, Artifacts, Mekanism, Ender IO and others.
  Standing inside the area, those magnets pull nothing in from outside either. Belts and collector blocks can still
  move those items. Turn it off with "Blockers stop other mods' magnets" in the
  server settings.
- Every button on the Item Magnet, Magnet Blocker and Item Collector screens has a tooltip saying what it does.

## 1.157.0

- The Tag Storage Bus and Tag Export Bus (ExtendedAE) have a simple slot view: drop an item from your inventory, JEI or
  EMI, scroll to pick which of its tags it stands for, right-click to move it between include and exclude, click to
  remove it.
  - "Text" switches back to the expression boxes, "Editor" opens the full editor. Expressions too complex for slots
    show as text.
- New: **Tag Card**, an AE2 upgrade card for import, export and storage buses, storage cells, portable cells and view
  cells. With it, scroll over a filter slot to pick which of the item's tags it stands for; right-click to exclude.
  A slot set to a tag shows each item the tag covers in turn.
  Right-click the card in hand (or the device's Editor button) for full include / exclude expressions.
  Recipe: advanced card + paper + string.

## 1.155.0

- The Item Magnet has a HUD icon showing whether it is on, off, pulling, paused by sneaking or blocked by a no-go zone
  or Magnet Blocker.
  - "Move HUD icon..." in the magnet menu: drag it anywhere or pick a preset, set its size, animation or hide it.

## 1.154.8

- New 3D models for the Hologram Wand, Biome Changer Wand and Terrain Flattener, with animated cores that glow in the
  dark.
- The Hologram Wand no longer has the enchanted shimmer.

## 1.154.6

- New **Item Magnet**, worn in the Curios charm slot (crafted from iron, redstone, lapis and an ender pearl).
  - Hotkey toggles it, Shift + hotkey opens its menu (bind "Item Magnet on/off" in Controls). Right-click the held
    magnet for the menu too.
  - Range, instant pickup, XP, follow you while your inventory is full, pause while sneaking, ignore what you throw.
  - Pickup whitelist/blacklist, and a void filter with a "keep this many" count per entry. Named and enchanted items are
    kept.
  - AE2: send listed (or unlisted) items to your network, and overflow when full. Link the magnet in a Wireless Access
    Point, or carry a linked wireless terminal.
  - No-go zones: boxes where magnets do nothing, for you or for everyone, with outlines.
- New **Magnet Blocker** block: item magnets do nothing in the area you set (iron, copper, an ender pearl and a
  redstone block).
  - Small, Medium or Large, size and move on each axis, or right-click two opposite corners in the world. "More
    options" adds box, cylinder or sphere and draggable views from above and the side.
  - Redstone mode: ignored, low, high or pulse. You can let your own magnet keep working there.
- New **Item Collector** block (hopper, iron, an ender pearl and a redstone block): place it on a chest or any other
  inventory and drops in its area go straight into it. Block and mob drops never appear on the ground.
  - Same area controls as the Magnet Blocker, with a collect whitelist/blacklist and a list of items to destroy
    (named and enchanted items are kept unless you switch that off).
  - **Output** tab: send items to any of the six neighbouring blocks, with a default for everything else. Each entry
    has a priority: higher is filled first, negative last, and what does not fit moves on to the next matching entry.
- Filters for the magnet and the collector match an item, one of its tags, its whole mod or anything, narrowed by name,
  enchanted, durability left or exact data, with an amount to stop at or keep.
- New `[magnet]` server config section. Fox UI 1.6.0.

## 1.150.3

- **ME Variant Crafter: large autocrafting jobs no longer stall.** A job stopped at "Scheduled" for good as soon as the variants in ME storage changed, or in In-Stock mode when it took the last of the stock. Jobs already stuck need cancelling and ordering again.
- **ME Variant Crafter jobs survive a restart or chunk reload.** AE2 could not read the saved patterns back.
- **Activity panel** beside the ME Variant Crafter screen, styled like AE2's crafting CPU list: recent outputs with their counts (the one being crafted is highlighted, scroll for up to 24), the total crafted since loading, items waiting to enter storage, and a red heading for no power, no channel or storage full.
- **New animated ME Variant Crafter texture:** a laser recarves one block through six finishes, inside AE2's own frame, so AE2 Darkmode restyles it too.

## 1.149.0

- **Frosted Glass looks like AE2 now** (Fox UI 1.4.0): the same raised buttons, sunken fields, slots and light-blue selection as the solid theme, with see-through surfaces. With an AE2 resource pack active it takes the pack's colours.

## 1.148.0

- **Fox UI 1.3.1.** A stack held on the cursor now draws above an open popover; before, the popover hid its icon and left only the count. The display cog, its popover, the glass switch and per-screen GUI scale now come from the shared library. Saved theme, glass and per-screen scales carry over. In the cog menu, Frosted Glass is a switch above the scale slider, the menu has no drop shadow, and the cog's tooltip hides while the menu is open.
- **"Did you mean" shows on every search box that offers it**, including boxes with the mod's own look, where Tab already took the correction but the line was missing. The line has a dark backing, so it stays readable over light panels and other buttons.
- Developer-only: dev checks click through the cog menu on every previewed screen (theme, glass, scale, reopen), a popover over the Large Toolbox while carrying an item, and the "Did you mean" line on four kinds of box.

## 1.147.1

- **Relics 0.12.14 compatibility: fixes being kicked on join ("Internal server error").** Relics 0.12.14 removed ability upgrades and `AbilityData.getLockData()` (the five-click unlock counter), so the auto-unlock step threw `NoSuchMethodError` on every player tick for anyone holding a relic, and the server dropped them. Now the mod checks which Relics it is running with (`RelicsCompat`): on 0.12.14 and newer, auto-unlock opens the research lock the way Relics' own unlock packet does, and auto-level, auto rank-up and the star button on the ability screen are switched off (nothing left to upgrade). On older Relics everything works as before.

## 1.147.0

- **Data Workbench: the left rail looks like buttons.** Fox UI 1.2.2 adds a rail widget (`KitRail`, `KitRailButton`): every entry is an ordinary raised button (the same as the kit's other buttons) in a recessed gutter, the open one is lit with an accent bar on the edge facing the content, hover presses a button, and the keyboard focus ring and disabled look follow the kit. The Workbench uses it in the Vanilla look, labelled and icon-only (the icon-only rail is 6 px wider, with larger buttons so the icons have room); the other three looks keep their own buttons.
- Fox UI 1.1.0 to 1.2.2 (1.2.0 added smoked glass surfaces and world blur).
- **Also in this release: 1.143.0 to 1.146.0, which were never released on their own.** Sign and text hologram work: a soft bloom glow drawn as a separate additive pass, neon that honours edge and gradient, glow no longer cut flat, far-side depth fix, Board and Frame picked from pictures, a Shape row (Flat, Ring, Tower), and the Parts row that copies, pastes and resets one part of a sign. Their sections are below.
- Developer-only: dev check clients quit after 60 seconds on the title or narrator screen when the check never started (it needs mods that are not installed); several checks fixed (Create hologram, portal, Creator, timeline, groups, lens).

## 1.146.0

- **Parts: copy a part of a sign onto another sign.** A new Parts row on the Text tab (closed by default) lists the sign's seven parts, Font, Ink, Board, Frame, Shape, Mount and Motion, with what each is set to. Copy keeps one part for the session, Paste writes it onto the sign you are editing (settings the source never set are cleared, so the part really matches) in one undo step, and the cross resets that part to its defaults. The text and every other part are untouched, and a copied part also pastes onto a different hologram. Clicking a part's name opens the tab that edits it.
- Developer-only: `build.bat runHologramTextCheck -PcloseNames=none` skips the 20-minute close-up filming; the check clicks a tab by scrolling to it first, and waits longer for a screenshot to reach disk.
## 1.145.0

- **Board and Frame are picked from pictures.** The Board tab shows every background and frame as a small render of your own sign (your text, colours and font), instead of a list of names. Tiles bake a few per tick and only for what is on screen, so opening a gallery does not stall.
- **One Shape row instead of five sliders.** The Text tab has Flat / Ring / Tower chips: a click sets every wrap prop at once (a tower is 4 facets, bevel 0.25, taper 0.2) and only the sliders that shape uses show; Flat clears them all. Curve and Hologram are unchanged.
- **Glow is no longer cut flat above and below the text**, scanlines no longer slice the glow into bars, and the far side of a see-through wrap no longer punches grey cut-outs through the sky (it writes no depth). Broken neon tubes keep a visible body and only lose their light, and the ring and tower looks repeat with a tighter gap and a fainter back side. Hologram letters get a slightly thinner dark rim.
- Known: under Complementary, night clouds can still eat the top of a glow over open sky (the glow writes no depth, so the pack draws its clouds over it).

## 1.144.0

- **Neon glow is real light now.** The bloom is baked apart from the letters and drawn as an additive pass under them, so it lights the wall or sky behind instead of painting a pale film over it, neighbouring halos can no longer discolour a finished letter, and the depth pass that stops clouds painting over text now sees only the letters (no more dark cutout in the clouds round tube neon). Thumbnails in the Creator still show it.
- **Neon honours the look's outline and gradient.** Neon text used to ignore both. Frost now has its navy outline and blue gradient, outrun and cyberpunk their gradients, and the tube keeps more of its hue (body 45% white, 30% on a gradient, down from 93%).
- Hologram letters get a thicker, darker rim so they stay readable on a bright sky. Looks: `holotower` has a visible glass board (alpha 0.45, back side 0.25), `outrun` and `glitch` pulse less so letters stop colliding.

## 1.143.3

- **Text glow rebuilt as a soft bloom.** The glow no longer flattens into a box-shaped pad behind a word or shows a circle per letter (frost). A tight hot core hugs the strokes and two wide skirts fade linearly to nothing, so light stays strongest at the tube and the letters keep their shape. Checked under Complementary Unbound + Euphoria Patches by day and at night on twelve looks.

## 1.143.2

- **Clouds no longer paint over text holograms.** Under shader packs (Complementary's clouds, at night especially) clouds drew on top of the letters, because the glow-friendly text layers never wrote depth. After drawing, a text layer now writes its solid letters into the depth buffer only, so clouds and other late passes stop behind them. Switch it off per layer with the `depth` prop set to 0. A faint pale patch can show in the clouds where the glow is.

## 1.143.1

- **Hologram text reads better on bright backdrops.** Hologram letters get a thin dark rim and stay solid (the glass, not the letters, is see-through), scanlines dim less, and the far side of a wrapped board shows at 0.35 instead of 0.55. `holoring` is wider. Checked under Complementary Unbound + Euphoria Patches by day, on white and at night.
- Developer-only: close-up names ending `-night` film at night (and set the time of day for every close-up).

## 1.143.0

- **Glow no longer swallows the letters.** The halo around glowing and neon text used to saturate to an opaque slab around dense text, so letters read as hollow outlines or holes inside their own glow (worst on gradient neon like `cyberpunk`). It now falls off softly and never goes past a translucent cap, and neon letters are a hot near-white body with a coloured rim. Dead tubes of a "broken" neon sign now stay visible (0.4, was 0.22). Checked under Iris with Complementary Unbound + Euphoria Patches.
- **Wrap text round an object.** New Text-tab sliders: **Wrap** (bend the whole text round a vertical axis at the layer, up to a full 360 ring that scrolls round whatever stands there), **Facets** (3-12 flat glass panels instead of a smooth curve: a square tower, a hexagon), **Bevel** (angled corner panels), **Taper** (wider at the top or bottom) and **Back side** (how bright the far panels show through; their text reads mirrored).
- **Hologram finish.** **Hologram** adds scanlines crawling up the text, a little see-through, flicker and rare sideways glitches; **Line size**, **Line speed** and **Glitch** tune it. The board's Opacity is the glass.
- New looks: `hologram` (flat), `holoring` (scrolling ring) and `holotower` (bevelled, tapered glass tower).
- Developer-only: `runHologramTextClose -PcloseNames=a,b` runs just those close-ups, with `-sky` / `-dark` / `-white` backdrops. Shader setup for every visual check is now in AGENTS.md.

## 1.142.1

- **Distant Horizons: pillars in big roofed rooms, second pass.** On Medium vertical quality the fix now takes over DH's whole layer reduction for columns with open space under a roof, not just its last steps, so no step of DH's can join a roof to the floor.
- If a pillar still appears, the log says which reduction made it: look for `DH streak made by` in `latest.log` (at most 20 lines per session).
- Developer-only: `runDhRoomShot` reproduces a reported room from real region files on rig.

## 1.142.0

- Bundles Fox UI 1.1.0. Screens match AE2 and AE2 Darkmode more closely: no green outline on primary buttons, selected buttons and tabs use AE2's light-blue face, and switches, tick boxes, slots and scrollbars follow AE2's own artwork.
- **Frosted glass.** The cog menu on every screen has a new Frosted glass switch: panels, buttons and fields turn translucent, in the Light or Dark look. Also in the settings screen as Frosted Glass Screens (client config `guiGlass`).
- **Distant Horizons: no more pillars in big roofed rooms.** A large room under a roof (a dug-out base, a mega-build interior) no longer shows roof-to-floor pillars in the LODs. The pillars appeared where the room's upper air caught a little sky light and only the bottom few blocks were dark. Already-built LODs redraw when DH rebuilds them; `/foxstweaks dh refresh` or rejoining forces it.

## 1.141.0

- **Chunk area editor for the Spawn Ward and Rain Shield.** The top view is now a clickable area map. Click it, or press Edit chunks, for a full-screen map with zoom (wheel, at the pointer), pan (right or middle drag), Replace / Add / Remove tools (also Drag, Shift + drag, Ctrl + drag, double-click to toggle), undo/redo, Select all in range, Expand by 1 chunk, Fit area, Centre and Other areas. Holes stay unprotected, so areas can be any shape. Terrain comes from FTB Chunks' map when installed (read only, no claims touched), otherwise from loaded chunks.
- The Rain Shield uses the same editor, and its rain, snow and lightning respect holes on both client and server.
- The area map shows a scale and chunk grid, so different sizes no longer look identical.
- **Keep area shown: Off** now hides that ward's outline at once, including the live draft and the held-item overlay. On pins it. There is no leftover timer.
- Saving more than 12 blocks from the ward no longer fails silently: the draft stays open and says so.
- Update the server and clients together: the ward and rain shield payloads changed (registrar version 3).
- Developer-only: new `WardMapCheck`; the Spawn Ward and Rain Shield checks cover chunk holes, cancel, reopen, range limits and visibility.

## 1.140.1

- Bundles [Fox UI 1.0.0](https://github.com/watdafawx/Fox-UI/releases/tag/v1.0.0). No separate library download is needed.
- The display menu, theme settings, and screen scales keep working as before.
- The interface takes inspiration from Applied Energistics 2 by Team AppliedEnergistics and the AE2 Darkmode 1.4 resource pack. Both are optional.

## 1.140.0

- Settings buttons now share an eight-tooth gear with an open center. Arrows, clear, check, locks and help use thinner strokes, with dark icons on light buttons and light icons on dark buttons.
- Disabled buttons line up with resting buttons. Slider values align with the right edge. Checkboxes and switches keep their original AE2 and AE2 Darkmode artwork.

## 1.139.0

- **New cog and icons.** The display cog is now AE2's settings gear (eight teeth), drawn white on light and dark screens alike like AE2's own icons. Every kit icon (gear, sun, moon, stars) is smaller in its button, leaving clear padding on all sides, and the cog button is never smaller than 15 px.
- **Attribute Dial inventory button.** The button in the player inventory is now a kit button with a new three-sliders icon, in the Light or Dark look you chose, above the crafting grid. Same click, same shortcut.
- **Asset library header.** Tabs, search, action button, cog and close now share one row height, and the search box always ends before the cog instead of running under it.
- Developer-only: every in-game check and screenshot task runs at 1920x1080, the GUI kit preview fails when an icon button overlaps another widget, and two stale check expectations were fixed (config sections, showcase layout). Known: the Hologram Trim and Hologram Creator checks still have the failures they had before.

## 1.138.0

- **A display cog on every screen.** Every Fox's Tweaks screen now has a cog (gear) button that opens a small popover with the theme (Light or Dark, with sun and moon icons) and that screen's own GUI scale (Game, Auto, or 1x up to what the window allows). It replaces the old theme icon and the separate scale buttons and panels, and is on the Attribute Dial, Spawn Ward, Rain Shield, FPS report, Perf overlay, Mob & Chunk Loader, Biome and Flatten wands, Large Toolbox, Toggle overlay, Tick Monitor, Tag bus editor, Data Workbench and its Studio screens, and every hologram screen including the Creator (its top bar, where the old Theme and GUI scale entries in the "···" menu were removed). Ctrl+click on the cog flips light and dark at once; Shift+click steps to the next GUI scale; hover for the reminder. A scale change reopens the popover on the rebuilt screen.
- **Per-screen scale file.** Screens that had no scale setting of their own keep theirs in the new `config/foxstweaks-screen-scale.properties` (default Game, so nothing changes until you set one). Screens that already had a scale setting keep using it.
- **New AE2-style popover and icons** in the shared GUI kit (`docs/agents/gui-kit.md`): a floating panel with a caret that stays on screen, and a black/white icon sheet (sun, moon, gear, stars) tinted to the theme. The Attribute Dial's bookmark star uses it too.
- Known: the Hologram Creator, Simple-K and Simple-More dev checks have failures that were already there before this change (start cards and the Picture card); they do not affect play.


## 1.137.0

- **Attribute Dial bookmarks.** A star on each row bookmarks that attribute; the star button next to "Hide unchanged" shows only bookmarked rows. The screen now remembers the last attribute you had selected, "Hide unchanged", "Bookmarked only" and your bookmarks between openings (saved in the client config, new section `attributeDial`; also editable in Settings). Search text and scroll position are not remembered.

## 1.136.1

- **Screen text and alignment fixes.** Text in search boxes, hints and centred messages no longer has a dark drop shadow on light panels (Hologram picker, Creator, Asset screen and the Data Workbench panels). The Hologram Asset screen's search and path fields now use the same themed field as the rest. Button text is centred on the lit face of Applied Energistics 2's buttons in every screen (it sat 1 px low), and the same goes for the AE2 icons, the Toggle label and its ON/OFF pill (inset matches the label). Scrollbar tracks lose a stray light pixel in their top-right corner. The padlock icon no longer shows dots, and the button rail in the shared GUI kit now goes on a panel's left edge as AE2 draws it.

## 1.136.0

- **One look for the mod's screens.** Attribute Dial, Mob & Chunk Loader, the enchant/affix toggle overlay, the Terrain Flattener and Biome Changer wands, Tick Monitor, FPS report and its overlay, Large Toolbox, Tag bus editor, Data Workbench (all tabs) and Recipe Studio, and the Hologram screens (the small ones, the editor, the Creator and the block picker) now use the Spawn Ward's Applied Energistics 2 look: AE2's own textures (and the AE2 Dark Mode pack) when AE2 is installed, an original light or dark skin when it is not. Each has the light/dark button and its own scale setting; the Creator has Editor > Theme. Text is checked for readable contrast against the surface it sits on. The Creator's toolbar, side rail and thin lines follow the theme in light mode too.
- **Draggable scrollbars.** The lists in the Attribute Dial, Biome Changer and FPS report now have an AE2-style scrollbar you can drag or click; other lists get a raised thumb. Recipe Studio's grid slots use the same slot look.
- **Shared GUI kit.** New switch, tick box, scrollbar, handle slider, icon button, slot and button rail pieces for building further screens, documented in `docs/agents/gui-kit.md`. Developer-only showcase and checks (`runGuiKitPreview`, `runKitAe2Shot`); nothing to configure.
- Known: the Hologram Creator dev check has 4 failures that were already there before this change (start cards and the Picture card); they do not affect play.

## 1.135.0

- **Rain Shield: a block that stops rain over an area you choose.** Right-click it (same screen as the Spawn Ward: corners, Pick, height, radius, who may edit, area shown in the world) and rain and snow stop inside the box: none is drawn or heard, nothing gets wet, crops are not watered, cauldrons do not fill and no snow or ice forms. Inside the box the sky and fog clear too. A second switch, "Stop lightning", decides whether thunderstorm lightning may still strike inside (off by default). The box is cyan (rain), violet (rain and lightning) or yellow (lightning only). Needs no other mod. Recipe: 3 phantom membrane, 2 lightning rods, a heart of the sea, 3 obsidian. Range limit: `rainShieldMaxRange` (server config, 512 by default). Known limits: a lightning rod outside the box can still draw a bolt, and the sky only clears while you are inside the box.

## 1.134.0

- **Spawn Ward: see the whole area, choose who may edit it, and pick corners in the world.** The area is drawn like TorchMaster's own volume (force-field walls and a wireframe), also underground, and from far away as an outline through the terrain with a "N blocks away, to the SE" line above the hotbar; inside it shows how far each wall is. It shows while you hold the ward, while its screen is open, for a while after, or always if you switch on "Keep area shown". Green = both halves, red = hostile only, blue = friendly only. "Editors" is Only me, My FTB team (needs FTB Teams) or Anyone; operators can always edit. The screen uses Applied Energistics 2's look (and follows the AE2 Dark Mode pack) with a light/dark button, its own scale setting, and tooltips. "Pick" replaces "Here": the screen closes, you walk or fly anywhere, right-click a block within normal reach to set the corner, Esc cancels. New block art.

## 1.133.0

- **Spawn Ward: a Mega Torch and Dread Lamp in one block, over a box you choose.** Right-click it to switch the Mega Torch half (hostile mobs) and the Dread Lamp half (friendly mobs, dragons) on or off, set two corners in X and Z (a "Here" button takes the block you stand on), set the height range, or type a radius and press "Centre on block". It blocks exactly what the matching TorchMaster torch does, including your `torchmaster.toml` overrides and the Book of Dragons dragons, but only inside its own box, so TorchMaster's global radius stays as it was for everyone else. The placer or an operator can change it; anyone else can look. Corners can be at most `spawnWardMaxRange` blocks from the ward (server config, 512 by default). Needs TorchMaster. Recipe: Mega Torch, Dread Lamp, Nether Star, Eye of Ender, 5 Obsidian.

## 1.132.0

- **TorchMaster now stops Book of Dragons dragons.** Fauna Engine, the library the dragons are built on, spawns creatures without telling any spawn blocker, so the mega torch and dread lamp did nothing. It now asks first, and the mega torch also covers Fauna creatures (by itself it only lists hostile mobs). Toggle: `faunaSpawnChecks` (Integrations, on by default). Dragons that spawn outside a torch's range can still fly in, and spawn eggs and other deliberate spawns still work.

## 1.131.0

- **ME Variant Crafter: mod slots.** Shift + right-click a filled filter slot to turn it into a mod slot (blue tint and an "@"). In Family Filter mode it then stands for every variant family from that item's mod (e.g. one BetterBlockZ block exposes all BetterBlockZ variants), while plain slots still expose only their own block's family. Shift + right-click again to switch back. Mod slots are saved with the block, travel with the dropped item and memory card, and clear themselves when the slot is emptied.

## 1.130.0

- **ME Variant Crafter keeps its settings when moved.** Breaking or dismantling it now drops an item that carries the filter grid, the filter mode and the source toggles, and placing that item restores them. An AE2 memory card copies them too (previously a moved crafter came back blank). A crafter placed from an item made before this version still starts with defaults.

## 1.129.0

- **ME Variant Crafter: stocked variants now substitute for the base block (all sources).** Patterns always took the family's canonical base block (e.g. `ambercore_blockz_0`) as input, so a network holding only other variants could not convert them. Each pattern now also lists the family members currently in ME storage as accepted inputs, after the base, and the crafter rebuilds its patterns when that stocked set changes (it now watches stock in every mode, not only In-Stock). Variants are still never crafted from each other, so there are no crafting cycles.

## 1.128.0

- **ME Variant Crafter: BetterBlockZ support.** New toggle (on by default) that turns each BetterBlockZ block family (e.g. `ambercore_blockz_0..N`, Zoea, Reactor, CyberLight bars) into one equivalence group, built from its 1:1 stonecutting recipes. Any texture variant can be crafted from any other in stock, not only through the `_0` hub. Needs no BetterBlockZ dependency; BetterBlockZ recipes no longer appear under the Stonecutter toggle when it is installed.

## 1.127.0

- **Fixed: invisible Create connected-texture blocks (e.g. Andesite Scaffolding)** caused by `BakedQuad Vertex Pool` intercepting `BakedQuad.<init>`, which aliased the fresh vertex array copied by Create's `BakedQuadHelper.clone(...)` before Create mutated its UVs in-place. Vertex interning now runs only when finished quads are added to `SimpleBakedModel.Builder`.
- **Tab performance overlay polish:**
  - Replaced stepped sparkline bars with smooth 1px-interpolated, auto-scaled area waves.
  - Renamed `Heap` to `RAM` across the cards, Shift detail drawer, and bottleneck callouts.
  - Blocked the bound `Move Performance Overlay` hotkey from firing other mods' keybinds while holding Tab or inside the Move/Scale placement screen, and added a brief placement toast when cycling.

## 1.126.0

- **Four pure-Java memory optimizations** (all under `Performance`, on by default):
  - **VoxelShape & BlockState Cache Dedup (`voxelShapeDedup`):** deduplicates `ArrayVoxelShape`, `SliceShape`, `SubShape`, `BitSetDiscreteVoxelShape`, coordinate lists, and `BlockStateBase$Cache` during startup, then releases all interning pools on `TitleScreen` / `ServerStartedEvent` (~189 MiB live heap on large packs even alongside FerriteCore).
  - **BakedQuad Vertex Pool (`bakedQuadVertexDedup`):** interns identical `BakedQuad` vertex `int[]` arrays in a weak canonical pool (~125–155 MiB live heap, client-side).
  - **owo-lib DerivedComponentMap Unwrap (`owoDerivedComponentUnwrap`):** when owo-lib is installed, skips wrapping `ItemStack` in `DerivedComponentMap` + duplicate `PatchedDataComponentMap` for `Item` subclasses that do not override `deriveStackComponents` (~130 MiB live heap; mods that override it keep full owo-lib behavior).
  - **Static Sprite Mipmap Release (`staticSpriteMipRelease`):** closes CPU-side mipmap images above level 0 for non-animated sprites after atlas upload, keeping mip 0 untouched for Distant Horizons and shader packs (~111 MiB off-heap + ~15 MiB heap, client-side).

## 1.125.0

- **Faster hologram rendering (client):**
  - Stopped flushing the shared world buffer when no holograms drew, avoiding wasted mid-frame flushes under Iris shaders.
  - Added per-block-entity distance (`getViewDistance`) and frustum culling inside block and structure holograms.
  - Added conservative solid-wall occlusion culling for holograms behind full opaque blocks more than 8 blocks away (glass, water, fences, and slabs never occlude).
  - Paused 20 Hz client ticking for hologram block entities that are off-screen or occluded, and cached their tickers.

## 1.124.0

- **Redesigned Tab performance overlay and Mini-HUD.** Now uses a sleek Obsidian Glass style with calm neutral numbers (reserving green/amber/red for status badges, bars, area-filled sparklines, and actual warnings).
  - **Bottom Dock default:** docks a compact horizontal Server | Client bar cleanly above the hotbar/status bars so it never jumps when the Tab player list grows. Corner placements render a single unified stacked card; `flank` renders slim wings.
  - **Hold `Shift` while holding `Tab`** to expand a detail drawer with full 4-dimension bars and `min/max`, heap, GC, and GPU breakdowns.
  - **Automatic bottleneck callout:** swaps the calm footer for the top culprit when the server or client is spiking or lagging.
  - **Independent GUI scale:** `Performance > Tab Performance Overlay GUI Scale` (linked to the game's GUI scale by default). Adjust live while holding `Tab` with `+` (`=`), `-`, and `0` (reset to Game) — blocked from other keybinds — or with the quick scale controls / scroll wheel in the Move Performance Overlay screen.

## 1.123.0

Update the server and every client together.

- **New: hologram models from mod jars.** Drop a mod's `.jar` into the hologram library (or type its path) and pick a block, item or GeckoLib model from it. The mod does not need to be installed: only the chosen model and its textures are uploaded, and the jar is closed afterwards. Animated textures and GeckoLib animations play. Blocks drawn by the mod's own code cannot be taken.
- **New: Freeze to model.** On a hologram's block part in the Creator, turns the block into a stored model that looks the same and stays if the mod is removed.
- A hologram may draw up to 64 different models at once without reloading them (was 8).
- **Fixed:** an already-converted model upload could claim a smaller texture than it carried.

## 1.122.0

- **Less memory with JEI:** about 0.3 GB in All the Mods 10. MineColonies' recipe pages share identical item stacks instead of copying them, and JEI's stack cache is emptied when idle. Nothing is removed from JEI. Client only, setting `Performance > JEI Memory Fix`, on by default.

## 1.121.0

- **Fixed: Ad Astra's radio spinning a CPU core** and flooding memory after picking a station that is offline, sometimes until the game was restarted. Client only.

## 1.120.0

- **Fixed: raised strips of forest and wall-like glitches in the distance** caused by 1.119.0's Distant Horizons streak fix. The fix now only touches columns with open sky under something, and avoids a Distant Horizons error on flowing water that stopped whole sections from drawing. Rejoin the world to redraw.
- **Fixed: quarries and large dug-out caverns drawn as solid walls** by Distant Horizons. Unlit spaces taller than 16 blocks now stay open, under the same `Distant Horizons Streak Fix` setting.

## 1.119.0

- **Fixed: Distant Horizons streaks** running from floating islands, overhangs and dug-out terrain down to the ground at lower Vertical Quality settings. Columns with too many layers now lose thin ones instead of filling the air between them. Client only, setting `Mod Integrations > Distant Horizons Streak Fix`, on by default. Rejoin the world to redraw.

## 1.118.0

- **New: `/foxstweaks dh refresh [radius]`** hands every loaded chunk within `radius` chunks (default: all of them) back to Distant Horizons, to fix areas that were already stale. Client command: it works on any server, and with the automatic refresh off.

## 1.117.0

- **New: Distant Horizons auto-refresh.** On a server without Distant Horizons, terrain removed or built by quarries, machines and other players stayed stale in the distance until the chunk was loaded again. Changed chunks are now handed back to Distant Horizons a few seconds later (every 10 seconds under a running quarry). Client only, sends nothing to the server. Only chunks your client has loaded can be seen. Setting `Mod Integrations > Distant Horizons Auto-Refresh`, on by default.

## 1.116.0

- **Data Workbench: new layout for big packs.** It now fills the window: tabs in a sidebar, a grid of every item (search by name, `@mod` or `#tag`; right-click pins; Ctrl+click collects several to tag or sell), and a column showing what the picked item is used in, made by and tagged with. Small windows show the grid behind a Search button.
  - **Four looks:** Vanilla (default), Cartographer, Workbench and Bare, under the **View** button.
  - The workbench's GUI scale now defaults to **Auto** (2 at 1920x1080). "Game" is still there under View.
- **New: Loot tab.** Browse and edit entity, block and chest loot tables, with a drop preview before saving. Changes are data pack files; Undo removes them.
- **New: Trades tab.** Add, change, remove and disable villager and wandering trader trades (`config/foxstweaks-trades.json`). Villagers that already rolled their offers keep them.
- **New: Tooltips tab.** Add, replace or hide item tooltip lines by item or tag (`config/foxstweaks-tooltips.json`), with a live preview.
- **New: visual recipe editor** (the *Visual* button on the Recipes tab): slot layouts for crafting, cooking and other recipe types, new recipes from a copy of any type, and the recipe's JEI layout when JEI is installed.
- **New: removal rules.** Remove recipes by output, input, type, mod or id, after seeing which ones the rule hits.
- **Fix:** Undo on a recipe edit with KubeJS could delete a recipe file the pack itself shipped in `kubejs/data`. It now removes only the edit.

## 1.115.1

- **Fix: the Large Toolbox GUI preview came apart** when the placed box did not face south: the body turned with the box while the lid and drawers did not, so the lid floated off a squashed body. The preview now always draws the three parts the same way round.

## 1.115.0

- **Large Toolbox now comes in all 16 colours**, the same ones as Create's toolboxes, with matching lid and drawers, item and creative tab entries.
  - Upgrading a coloured Create toolbox gives the Large Toolbox in the **same colour** (contents still carried over).
  - **Recolour with a dye:** a Large Toolbox plus one dye in the crafting grid gives the box in that colour, everything inside kept.
  - Boxes from 1.114.0 are unchanged: the original black one keeps its id.

## 1.114.0

- **New: Large Toolbox** (needs Create). A copy of Create's Toolbox with **16 compartments** instead of 8, so one box does the work of two. It looks and opens like Create's: the same black-and-brass box with a lid and drawers that open, the same GUI with a 3D box beside it, the same four-stacks-per-compartment filters and hotbar equip.
  - A button at the bottom left of the GUI switches between **Circle** (Create's ring of eight, scroll or use the arrows to turn to the next page) and **Rows** (all 16 at once in two rows). Your choice is remembered (setting `Toolbox > Large toolbox rows`).
  - Equip works as in Create: linked hotbar slots stay topped up from the box within 10 blocks. A hold-to-open **Large Toolbox wheel** key (unbound by default, under Fox's Tweaks controls) opens a wheel for the nearest box; gold outlines on the hotbar show linked slots.
  - Punching the box picks it up with everything inside. Recipe: any Create toolbox in the middle, brass ingots in the corners and brass casings on the sides. **Crafting it carries over everything in the old toolbox** (and its custom name) into the first eight compartments; the other eight start empty.

## 1.113.0

- **All settings in the hologram editor now has tabs** down the right edge of the screen, so you see one group of settings at a time. The tabs are always there: with All settings folded they are a slim strip, a click on a tab opens the settings on it, and a click on the open tab folds them again. The top bar's "All settings" button is gone, the tabs replace it:
  - Part: **Part** (what it is, Glow, Visible), **Pose** (size, stretch, place, crop, repeat), **Look** (looks, colour, effects, light), **Move** (motion, music). Groups use the same tabs; screen effects have no Look.
  - The whole hologram has one tab, **Whole**: its page (placement, size, range, attach, path, music, reveal, bounds) fits on one screen.
  - **Whole size and range from any part:** a small bar at the bottom centre, shown while All settings is open, holds the whole hologram's Size and Range, so they are one drag away whatever is selected. Click "Whole" to open its settings. It hides when the room is too narrow (GUI scale 3 and up), while the timeline is open, and on the whole hologram itself.
  - A dot on a tab means something there is switched on. The open tab is remembered while you click through parts.
  - The effect stack is under both Look and Move, next to the buttons that add to it.
- **Less clutter inside the drawer:**
  - LOOKS, CROP, REPEAT and EMITS LIGHT start folded.
  - Stretch W/H/D sit under a "Stretch" heading you can fold. It starts open.
  - The bottom bar hides while All settings is open (the timeline stays); only the small Whole size/range bar remains. The drawer now holds what only the bar had: the text box, "Change block/mob/picture/model/particle…" and "All styles".
  - Screen effects no longer show a Glow button or react to G; they never used it.
  - COLOUR shows only the mode, the current colour and the presets. Click the current colour for the wheel, hex, mix, hue, saturation and brightness in a popover beside the drawer (Esc or × closes it).
  - Screen effects no longer show LOOKS, COLOUR or EFFECTS, which never changed them. Their own colour row gained a "…" button that opens the same popover for any colour.

## 1.112.3

- Fixed Skybox openings flickering while walking or sprinting on the ground with View Bobbing enabled: the shader now reconstructs skybox rays and scene depth through the full inverse view-projection matrix (`InvViewProj`) so view bobbing, hurt-cam tilt, and TAA jitter stay locked to the depth buffer.

## 1.112.2

- **Fixed long Skybox openings flickering & fading over long distances:**
  - Square Skybox openings now compute `Edge fade` in world blocks relative to the shorter side (eliminating giant fade dead zones on long tunnels) and sample `Edge clouds` in isotropic world-plane coordinates (no stretched streaks).
  - Replaced the bounding-cube screen projection for Skybox openings with exact 4-corner quad projection, preventing near-plane sign flips that flickered or culled long openings while moving.
  - Scaled skybox depth bias gently with distance to prevent grazing-angle Z-fighting under Iris/TAA shaders while keeping foreground walls and pillars opaque.

## 1.112.1

- Fixed long Skybox openings being refused on save when flying far down a tunnel to pick Corner 2: server edit distance checks now measure to the nearest point on the hologram bounds, including the incoming skybox bounds during an open edit session.

## 1.112.0

- **Skybox Pick corners overhaul:** raycasts up to 128 blocks with a live 3D block/face highlight, cyan rectangle preview, and HUD dimensions, no longer requires holding the wand in main hand, and projects Corner 2 onto Corner 1's plane so arched or stepped ceilings fit cleanly in two clicks (right-click undoes Corner 1, Esc cancels).
- **Skybox World brush auto-expansion & controls:** painting outside the current opening border now automatically expands the opening and remaps the existing mask in world space. Initializes unmasked openings from their current shape, draws a 3D plane wireframe and live brush circle cursor, and adds scroll/`[` `]` brush sizing (`0.5–16` blocks), `C` clear, `F` fill, and `Shift + LMB` / `Enter` to apply.

## 1.111.0

- Set render range directly in the Skybox inspector. Long openings now stay visible near either end because the range check uses the nearest point on their bounds.
- Use **Pick corners** with the Hologram Wand to fit one opening across a ceiling or wall.
- Use **World brush** to paint and erase an opening's mask in place. Shift + left-click applies it and returns to the Creator.

## 1.110.0

- Added **Skybox** holograms as wall or ceiling openings and walk-in domes. Each layer can follow world time, hold a fixed time, or loop between two selected times.
- Capture the active shader pack's view with `/foxstweaksc asset capturesky`. Use the resulting 360° panorama in a Skybox layer, or blend two captures with the layer's clock. A generated atmosphere is also available.
- Paint custom opening masks with a brush and eraser. Edge fade and drifting cloud wisps follow the painted boundary, including holes and separate openings.

## 1.109.0

- Added **Volumetric** and **Volume cone** hologram godrays for parallel shafts and spotlights. Glass lets beams through, while window frames, trunks, and leaf cutouts shape shadows in the haze.
- Aim the light with the part's rotation and tune reach, half-width, haze density, edge softness, and tint in the Creator.

## 1.108.0

- **Terrain Flattener — quick undo shortcuts:** **Shift + Left-Click** (cancels block break) and **Ctrl + Z** (intercepted at `KeyboardHandler.keyPress` so other mods' `Ctrl + Z` bindings never fire while holding a terraform wand), plus an optional rebindable **Terraform Wand Quick Undo** keybind. Undoing mid-edit now cancels and reverts the active job immediately, undo history increased to 10 snapshots, actionbar shows remaining undo count with a chime, and clicking **Undo** in the GUI keeps the panel open.
- **Terrain Flattener — Natural Terrain mode (`Natural` preset + `Natural Noise` slider + `Roll` button):** adds world-coordinate-deterministic 2D domain-warped 3-octave Perlin fBm noise tuned to Minecraft rolling hills and organic contours, feathered cleanly into surrounding terrain with seamless multi-stamp blending and matching live 3D preview.
- **Terrain Flattener — preview, HUD, and GUI polish:** 3D wireframe preview now auto-refreshes live during edits and immediately after undo, adds a dashed inner feather ring in Brush mode, shows live color-coded `+fill / -cut` counts and undo hints on the in-world HUD pill, adds hover tooltips across the settings panel, and supports mouse-wheel nudging on Custom Y.

## 1.107.0

- **17 new hologram screen effects** (all depth-occluded and compatible with vanilla, Sodium, Distant Horizons, and Iris shader packs):
  - **Eye candy:** **Godrays** (subtle AAA depth-occluded volumetric light shafts: `Rays`, `Beam`, `Holy`), **Sonar pulse** (3D depth-hugging rings sweeping across world geometry: `Radar`, `Scan`), **Lens flare** (occlusion-aware anamorphic cinema streak & starburst: `Cinema`, `Starburst`), **Volumetric mist** (depth-softened `Fog` and `Embers`), **Aurora curtains** (`Curtain`, `Plasma`), **Cosmic window** (parallax `Nebula` and `Void`), and **Iridescent bubble** (exact-sphere thin-film rainbow `Soap` and `Aura` with world contact seam).
  - **Arcane & Doctor Strange:** **Eldritch portal** (blazing sling-ring `Portal` with discrete tangential ballistic sparks + razor-crisp golden `Mandala` shield with angular rune glyphs, nested squares, satellite mini-mandalas and falling embers), **Sparks** (standalone ballistic sparks with gravity & velocity tails: `Fountain`, `Shower`, `Swirl`), **Dimensional rift** (`Tear`, `Void`), **Aether wisps** (`Wisps`, `Fireflies`), **Arcane lightning** (`Tesla`, `Tether`), and **Mana convergence** (`Vortex`, `Bloom`).
  - **True 3D effects:** **Arcane gyros (3D)** (tilted rotating 3D `Rings` / `Armillary` clipped by blocks), **Energy sphere (3D)** (volumetric raymarched `Plasma` / `Crystal` orb with contact seam), **Magic helix (3D)** (`DNA` / `Tornado`), and **4D Tesseract (3D)** (4D-rotating `Tesseract` / nested `Prism`).
- **Global Shape option for all screen effects:** every screen effect now has a `Shape` selector (`Circle`, `Square`, `Diamond`, `Hexagon`, `Star`, `Arch`) in the Creator inspector that reshapes its boundary.
- **Screen Effects picker with live in-world preview:** the picker is now left-docked so the 3D hologram stays visible on the right, adds `[All] [Lens] [Colour] [Glitch] [Energy]` group filter tabs, previews any hovered effect live in the world (including under Iris shaders), and lets you right-click a hovered card to cycle styles live before adding it.

## 1.106.4

- **Create contraptions — no auto-capture of unattached holograms:** assembling a Create contraption or train no longer grabs unrelated world holograms sitting on or next to it. Only holograms explicitly attached by a player (and remembered across disassemble/reassemble via `ContraptionHomes`) attach to contraptions, and manually detaching clears that record so they stay detached.

## 1.106.3

- **Hologram Creator — gizmo center on cropped & Immersive Furniture parts:** `HologramScreen.layerCenter()` now centers the Move / Turn / Size / Ctrl+drag Stretch handles on the visible cropped bounds (and Immersive Furniture's real multi-block bounds) instead of staying stuck at the uncropped 1×1×1 base corner.

## 1.106.2

- **Cropped & Immersive Furniture bounding boxes (picking, outline, frustum culling):** `HologramSpec.boxForRange()` now uses Immersive Furniture's real multi-block mesh bounds (via common/server-safe `ImmersiveFurnitureCompat`) and applies active `HologramCrop` bounds instead of staying stuck on an uncropped 1×1×1 base block. Fixes the stray bottom outline box, lets you right-click the visible cropped section directly with the Hologram Wand, and stops tall/cropped holograms from frustum-culling when looking up close.

## 1.106.1

- **Hologram fake light culling fix:** restored `HologramLight.cullPad` inflation in `HologramClient.SpecMeta.ensureStaticBoxes()` so static holograms emitting fake light are no longer frustum-culled the moment their small origin box leaves the camera view while their glow still lights nearby surfaces.
- **Immersive Furniture multi-block crop bounds:** `HologramRenderer` and the Creator's crop gizmo now use `FurnitureData.meshBoundingBox()` (with `FACING` rotation and `SubOffset`) instead of a hardcoded 1×1×1 block box, so tall/wide Immersive Furniture pieces can be cropped across their full dimensions.
- **Hologram Creator — Ctrl+drag gizmo stretch:** holding **Ctrl** while dragging any gizmo handle now switches to local **W / H / D** stretch axes for unlocked parts and groups (`0.1×..8.0×`, `0.05×` snap, **Ctrl+Shift** for unsnapped), with live readout and undo support.

## 1.106.0

- **Functional Storage drawer display culling (`performance.drawerDisplayCulling`, on by default):** skips rendering Functional Storage drawer displays (items, counts, upgrades, fluids) when the drawer is outside the active camera frustum or its display face points away from the active camera. Fixes Sodium's section-level block-entity pass rendering behind-camera drawers in the player's own or grazing 16×16×16 chunk sections while preserving custom `UP`/`DOWN` facings, third-person/camera mods, holograms, Iris shadow pass, and drawer block interactions. Client-side only; optional-mod safe.

## 1.105.3

- **Holograms list — content-based titles:** the nearby/attached Holograms list now titles each row by what the hologram actually contains (named group, custom part name, real translated block/mob/item name with `×N` / `+N`, real image/model library filename instead of raw SHA hash, stripped text, light mode, or effect name) rather than its initial clicked-block ID, while keeping the hologram ID in the subtitle and searchable.

## 1.105.2

- **Hologram Creator — Grab replaces starter block:** picking **Grab from world** on a brand-new hologram now automatically removes the wand's initial clicked-block placeholder (just like the other start cards) and keeps your newly grabbed group selected.
- **Hologram Creator stutter fix:** cached the live `HologramSpec` snapshot in `HologramScreen` (eliminating 5 full spec rebuilds + layer-list copies per frame) and switched hover-picking (`creatorPickPart`) from $O(N^2)$ `partBox` scans to $O(N)$ via `HologramSpec#layerBox`, removing frame stutters on multi-part holograms.

## 1.105.1

- **Hologram Grab HUD clarity:** top bar now displays all three grab modes side by side (`[4/Tab] Single | Structure | Area->Parts`) with the active mode highlighted, and the bottom hint names `Structure / Area->Parts`.
- **No more vertical part stacking:** newly added parts (`+ Add`, Picker, single Grab) now spawn at the center of the existing parts' bounding box instead of stacking vertically above the highest part; `Area->Parts` grabs rest at hologram origin (`Y = 0`); and Shift-clicking multiple blocks in `Single` mode preserves their real 3D relative world layout (and auto-groups them) instead of forming a vertical tower.

## 1.105.0

- **Hologram Grab — Area -> Parts mode:** press `4` or `Tab` in Grab from world to cycle **Single -> Structure (1 part) -> Area->Parts (1 part per block)**. Box-select any area (e.g. a wall of cabinets) to import every non-air block as its own editable `BLOCK` part with its exact relative 3D layout, blockstate, and block entity contents (such as bottles/items) preserved, automatically grouped into a new `HologramGroup` so you can move the whole wall together or tweak individual blocks.
- **Hologram part cap raised:** `HologramLayer.MAX_LAYERS` increased from 16 to 64 parts per hologram.

## 1.104.1

- **Hologram Creator gizmo fix:** fixed X and Z Move handles dragging in the opposite (or swapped) direction whenever the hologram root or parent group was rotated (e.g. `yaw = 180°`) or scaled, by converting world-space drag deltas into the target's parent space. Also guarded axis ray projection against behind-camera grazing-angle sign flips.

## 1.104.0

- **Hologram light updates:**
  - **Live Creator preview for Normal (real) lights:** `Light (normal)` parts now show a soft warm-white preview glow while you position them and adjust Brightness in the Hologram Creator; pressing Done replaces the preview with the real `minecraft:light` block.
  - **Fake light animations (works under Iris / shader packs):** added an **Animation** cycler and **Speed** slider (`-5..5`, negative reverses) for Fake hologram lights in the Creator:
    - **Steady** (default, unchanged)
    - **Rotate** — twin opposing sweeping beams in the chosen glow colour
    - **Prism** — rotating rainbow spectral bands across walls and floors
    - **Disco** — rotating multi-colour crystal-ball spots across the room
    - **Cycle** — smooth full-room rainbow hue cycle
    All run in the `AFTER_LEVEL` post-pass with wall occlusion intact, so they work identically with vanilla, Sodium, and Iris shader packs.

## 1.103.0

- **Enchanting Infuser × Apothic Enchanting redesign:**
  - **Collapsible left side panel:** replaced the overlapping mode/auto buttons and list-hiding infusion mode with a docked amethyst tab on the left edge of the Infuser GUI that expands a vanilla-styled side panel (`Infusion`), leaving the enchantment list, search box, Enchant button and Advanced Infuser's Repair button untouched and visible at all times. On narrow windows, `leftPos` shifts right like vanilla's recipe book so the panel never overlaps the Infuser. Auto-opens when an infusable item is placed in slot 0; JEI and EMI exclude the tab/panel bounds.
  - **Apothic-native sliders:** drawn directly on the panel surface with Apothic Enchanting's own orb icons, shaded capsule bar tracks, bright fill bars, Raven handles, and recipe range marks underneath. Includes a one-click **Fit** button that snaps (or cycles, for multi-recipe inputs) the sliders to the item's matching infusion recipe, and a vanilla output preview slot with full item tooltip.
  - **Enchant button infuses directly:** when slot 0 matches an infusion recipe and no normal enchant edits are pending, the Infuser's own green XP orb Enchant button arms with the infusion level and runs the infusion on click (even with the side panel collapsed).
  - **Bulk infusion:** Shift-clicking either **Infuse** or the Infuser's own **Enchant** button infuses slot 0 plus up to 63 more matching inputs from your inventory (up to a stack per click) while XP and lapis last, placing all results into your inventory. Multi-item infusion outputs also spill overflow safely into your inventory instead of clipping to slot 0.
  - **Sliders drive enchanting power:** effective Eterna now feeds `InfuserMenu#getAvailablePower`, so dialing Eterna adjusts the Infuser's enchanting power live (and maxed Apothic shelves reach full enchanting power).
  - **Config defaults changed:** `infuserStatCap` now defaults to `SHELVES` (adjust from `0` up to surrounding shelves' max; `FREE` remains selectable) and `infuserLapisCost` now defaults to `0` (no lapis required; still configurable).
  - **Network:** bumped the optional Infuser Apothic channel from version `"1"` to `"2"`.

## 1.102.0

- **New setting `noPauseOnFocusLoss`** (client, off by default, Misc): alt-tabbing or clicking another window does not open the pause menu, in singleplayer and on servers. It leaves the vanilla Pause on Lost Focus option (F3+P) alone; Esc still pauses.
- **Data Workbench, Missing tab:** rows that a plain crop entry cannot fix are now marked instead of offered a misleading fix. A row gets an *Own data* tag when a crop already takes the item only with specific stack data, and an *Own hook* tag when another mod makes the item's crop itself (Mystical Everything's `everything_crop`). Fix is greyed with a tooltip that says why, Fix all skips those rows (and its count excludes them), and the server refuses them too. Edit still opens the crop editor for a hand-made entry.
- **Screen effect tuning** (shader only, no setting or save changes):
  - Heat shimmer now clearly rises: the noise and wave bands scroll upward and the warp is strongest near the bottom of the field (forge keeps its warm glow).
  - Rain on glass: static drops plus long thin trails running down behind sliding drops; each trail refracts and mirrors a sliver of the picture like water on a window. Downpour has more, bigger, much faster drops.
  - VHS: colour bleed is much easier to see on flat walls (red and blue smear to the right by a distance that grows with brightness), tape-noise bands crawl up the picture, and a thick wobbling jitter line shoves it sideways.
  - Anaglyph: the red/cyan split now follows depth (nearer = wider, far away = none), like real red/cyan 3D, instead of fringing only the edges.
  - Underwater caustics: more saturated water colour, sharper and brighter light bands.

## 1.101.0

- **Holograms behind glass and water.** Stained glass, ice and water no longer hide a hologram behind them. Opaque and cutout hologram parts (blocks, text signs, fullbright blocks, structures, models) now draw before the world's translucent pass, so the glass or water tints them like anything else. Translucent parts (glass-block holograms, FX, images) still draw afterwards and stay hidden behind stained glass and water as before. Shader packs (Iris) are unchanged: they already showed holograms through glass.
- **Tick Monitor** (upgraded from Entity Monitor; keybinding *Open Tick Monitor*, commands `/foxstweaks ticks` and `/foxstweaks entities`):
  - **General tick profiling tabs**: added **Overview** (TPS, average/max MSPT, stacked 50 ms tick-budget bar split across Entities, Block Entities, Random Ticks, Scheduled Ticks, Chunks & Spawning, and Other, plus per-dimension breakdown), **Block Entities** (per type and per chunk), and combined **Chunks** alongside **Entities**. All hooks remain off unless a monitor screen is open (one volatile check when closed), use `require = 0` + `try/finally`, and accumulate thread-safely.
  - **Stable rows (Freeze by default)**: rows stay in place while values smooth and update live; rows that drop out grey out with a `gone` tag and new rows append at the bottom with `+new`. Press **Re-sort** to refresh ordering or toggle **Freeze / Live**. Scroll position, fold state, and hover stay steady across scans.
  - **Better Kill UX**: per-row **Kill** turns into **Confirm?** in place (fixed width, shrinking countdown bar, `Esc` or click-away cancels) with zero row shift; **Kill all** opens a confirmation popup listing estimated count, `Keep named` state, and affected entity types.
  - **Dimension tab strip**: replaced the plain buttons with a colored dimension chip strip (`All`, Overworld, Nether, End, modded dims) showing live ms per dimension and scrolling cleanly at GUI scales 2–4.
  - **In-world Find & Tp highlights**: per-row **Find** draws a 15-second Sodium/Iris-safe 3D highlight without teleporting (chunk column + beacon beam + floating label for chunks, glowing outlines for up to 64 entities/block entities + beacon beam for types); **Tp** teleports across dimensions and highlights on arrival. Clear anytime via the **Clear** pill or `/foxstweaks ticks clear`.
  - **Network**: bumped the optional Entity/Tick Monitor channel from version `"1"` to `"2"`.

## 1.100.0

- Holograms can give light. Two ways, both in the Creator:
  - **Light** part (Add ▸ Light tile): an invisible part that only lights its surroundings. It follows the hologram's position and size like any part, and shows nothing in the world.
  - **Emits light** section on every other part (block, text, picture, model, mob, ...): turn any part into a light.
- Two modes, per part:
  - **Normal**: real light. The server places vanilla light blocks (level = Brightness 0-15) in empty air at the part's spot, so the area is lit and mobs cannot spawn there. Applied when you press Done; removed again when the part moves, is edited, switched off or the hologram is deleted. A real block in the way is never replaced (a free neighbour is used). Follows the part's saved position only, not animation.
  - **Fake**: a coloured glow on the nearby surfaces, drawn on screens only. Nothing in the world changes, so mobs spawn as usual and the light level does not change. Colour, Reach and Brightness sliders. It follows animation. It is a screen effect: it works with Sodium, and with Iris packs under the same switch as the screen effects. The glow is **blocked by walls** like real light: surfaces behind solid opaque blocks (stone, planks, closed doors...) stay dark, while glass, doorways, leaves, slabs and open doors let it through, and it fades softly round corners and through openings. Walls are read from the world on the client (a small flood fill around each light, redone only when the light or nearby blocks change).
- New settings: `hologramLightsEnabled` (server, on) is the kill switch for Normal lights, `hologramLightMaxPerHologram` (server, 16) caps light blocks per hologram, `hologramFakeLights` (client, on) turns the glow off. Old saves load unchanged.
- **Crop a hologram part.** Every geometry part (blocks, block entities, structures, 3D models, entities, items) and flat images/text/videos now has an optional local-space crop box (`0%` to `100%` along X, Y and Z, or X and Y on flat pictures and text). It follows the part's rotation, scale, stretch, spin and animations, leaves uncropped parts and old saves untouched, and works with Sodium and Iris shader packs.
  - **Creator drawer:** new collapsible **CROP** section with an On/Off toggle (keeps your bounds when toggled off), Reset, per-axis min/max sliders (drag, scroll or double-click to type), and a **Cap cut** toggle on blocks that fills sliced faces with the clipped block texture instead of leaving a hollow cut.
  - **World handles:** hold **Alt** and drag a handle along any axis to slide that crop plane directly in the world (`+` handle = max side, `-` handle or **Alt+Shift** on `+` = min side; snaps in 1/16-block pixel steps, Ctrl for fine). Shows the crop wireframe with the active face highlighted and undoes in one step.
- **Seven new screen effects** for holograms (Creator > Add > Screen effects):
  - **Heat shimmer**: rising heat waves for lava and forges (styles waves, forge).
  - **Underwater caustics**: blue-green tint with moving light bands (pool, deep).
  - **Night vision**: green night vision with grain, vignette, scanlines and bloom, or a thermal-camera palette (night, thermal).
  - **Rain on glass**: raindrops that run down and flip the picture, with a light blur (drizzle, downpour).
  - **Hex shield dome**: a sphere with a hex grid, rim glow, a pulse ripple, and a bright line where it meets the ground and walls (hex, energy).
  - **Lightning flash**: a whiteout flash that decays and returns every few seconds, optional storm gloom and bolts (flash, storm).
  - **VHS / anaglyph**: tape tracking noise, colour bleed and a jitter line, or red-cyan 3D (vhs, anaglyph).
  All keep the per-part sliders, work under Iris, and never touch geometry in front of them or behind walls. The limit of 4
  effects on screen at once still applies.
- **One grouped picker** replaces the screen-effect button grid. Click "Screen effects" under the add cards to see all 18
  effects in four groups (Lens & distortion, Colour & glass, Glitch & retro, Impact & energy), each with an icon, a name
  and a one-line description, plus a search box (name, description, group, style).
- Saved holograms are unaffected (new kinds only append). An older build skips the new effects.
- Reduced per-frame CPU overhead across the hologram renderer, especially when many holograms are loaded or off-screen (culled hologram pass ~61% faster, 48-hologram scenes ~20% faster, empty pass ~63% faster).
- Cached static hologram bounding boxes, render-distance scale factors, and parsed layer settings (blocks, items, images, models, screen effects, procedural/pixel FX, and motion paths) instead of recomputing them every frame.
- Expanded caches for baked text signs, procedural circles, and PixelFX sprite sheets so scenes with more than a handful of distinct signs or effects stop thrashing and re-baking every frame.
- Skipped redundant per-frame NBT/state comparisons on entity and block-entity holograms, and avoided idle client/server tick scans when no holograms use appear-radius, particles, or active asset transfers.
- Eliminated per-frame temporary vector, matrix, list, and off-heap buffer allocations across hologram rendering, animations, tinting, text signs, screen effects, and structures.
- **Enchanting Infuser + Apothic Enchanting**: the Infuser can now do Apothic's infusion recipes (budding amethyst, infused shelves, tomes...). A mode button on the Infuser's screen switches to an Infuse panel with Eterna / Quanta / Arcana sliders in the Raven table's look. Drag them to the recipe's range (a coloured line under each bar shows it), check the preview and press Infuse. It costs the same XP as Apothic's table plus 3 lapis from your inventory (`infuserLapisCost`). The bookshelf button goes back to following the shelves.
  - The slider values are saved on the Infuser itself, so they survive leaving and restarting.
  - `infuserStatCap` (server): `FREE` (default) lets the sliders go anywhere from 0 to 100, like the Raven table (Eterna still capped by Max Eterna). `SHELVES` only lets you dial down from what the shelves give.
  - JEI and EMI list the Infuser for infusion recipes, and their "+" puts the input in the Infuser and sets the sliders to the recipe's minimums.
  - With Apothic, the Infuser also offers modded enchantments outside its tag (`infuserMoreEnchantments`). Treasure ones need a treasure shelf nearby, curses are off by default (`infuserCurses`).
  - Fixes the Infuser's empty enchantment list after coming back from a recipe viewer, and a divide-by-zero crash with enchantments that have no cost.
- **Mekanism**: the Atomic Disassembler and Meka-Tool can be enchanted (Infuser, anvil, table) again: `mekanismToolsEnchantable` (on).
- **Remove these jars** if your pack has them, Fox's Tweaks replaces both: `infuserapothcompat-1.3.6.jar` and `mekanism-enchanting-infuser-compat-1.0.0.jar`.
- **Data Workbench Tags tab picks the target tag for you.** Open a tag by item with the box empty (or click **Pick for me**) and the workbench fills in the best tag: one the related items already share, an existing tag named like the item (plural or singular, never a near-duplicate), or a new `c:<folder>/<name>` that follows the pack's own pattern. If it has no real evidence it leaves the box empty instead of guessing.
  - **Candidate chips:** up to five ranked targets under the box, each showing its member count (or "new") and, on hover, why. Click one to use it. A live line says whether the typed tag exists, how many members it has and how many of your ticked items are already in it, and offers the existing tag when you typed a near-duplicate of it.
  - **Smarter ticks:** items that clearly belong are ticked for you and marked "Auto"; **Uncheck auto (N)** undoes them all in one click, and your own ticks are never overridden. Items of a different kind (an Olive Door next to the Olive food) are dimmed, left unticked and say why. Nothing is written until you press Add.
  - Works by item and by tag, for items and blocks. Replace in recipes is unchanged.
- Data Workbench, Market tab: sell any item, not only plants. A new *Plants | Any item* button searches the whole item registry (food, tools, blocks, buckets...), paged 100 rows at a time as you scroll, with *Unsold | All | Sold* views (All lists unsold first, then what the market already sells, marked Sold). Auto category files non-plants under Other. New *Held* button finds the item in your hand; in Any item the inspected item's name is pre-filled in the search and listed first. Plants stays the default and works as before.
- Hologram editor camera: Shift still flies the camera down, but not while the cursor is over a gizmo handle or a panel, during a drag, or after one with Shift still held (it stays the fine-step key until released). Q also goes down.
- Right click empties plain search boxes only (subclassed boxes from other mods keep their own behaviour).

**Fixed**

- Server crash when a Data Workbench edit reloaded a slow pack: the Workbench now reads `max-tick-time` from server.properties, turns Auto reload off and warns when the watchdog is set, and several edits made close together share one batched reload.

## 1.99.1

- Hologram screen effects retry the depth copy with `glCopyTexSubImage2D` when the depth blit fails, so they draw on setups where 1.99.0 drew nothing. Client only.

## 1.99.0

- Eight new hologram screen effects, in the Creator's Screen effects grid. Like the gravity lens they change the
  picture behind them, follow the part's position, size and spin, leave anything in front alone and work with Iris
  shader packs (off with `hologramScreenFxWithShaders`):
  - **Vortex**: whirlpool (swirling arms) or timewarp (swirl with colour fringes). Option: arms.
  - **Chromatic split**: burst (rays) or tear (bands). Option: rays.
  - **Glitch**: slices or blocky corruption. Option: slices.
  - **Zoom blur**: warp or impact (with a flash). Option: blur steps.
  - **Frosted glass**: frosted (grainy blur) or focus (blurs what is further behind). Option: grain.
  - **Colour zone**: mono, invert, thermal or sepia, with an optional colour mix. Option: posterize levels.
  - **Portal**: a tunnel with a glowing rim, or a kaleidoscope. Option: wedges.
  - **Pixelate**: pixel or CRT (bulge and scanlines). Option: cells.
  Each has field, strength, speed and pulse sliders, plus colour/glow and turn where they apply.
- The Creator's Screen effects row is now a grid of small cards (4 columns, 3 on narrow screens).

**Fixed**
- Hologram screen effects (gravity lens, shockwave, heat haze) no longer show through walls. A wall closer to the
  effect than its field radius (a big lens a few blocks behind a wall) used to get the effect painted on it; the depth
  margin is now about a block. If the depth buffer cannot be read, the effects are skipped instead of drawn without
  occlusion. Checked with stone walls at 5/28/60 blocks in vanilla, Sodium, Iris (BSL, Complementary Unbound) and
  Distant Horizons.

## 1.98.0

- **Hologram screen effects work with Iris shader packs.** Gravity lens, Shockwave and Heat haze layers now also draw while an Iris shader pack is on, instead of switching off. They bend the pack's finished picture; things in front of them, the first-person hand included, are left alone. Checked with BSL, Complementary Reimagined, Complementary Unbound, Photon and Bliss.
- New setting `hologramScreenFxWithShaders` (Holograms section, default on) turns them off under shader packs if a pack shows artifacts. The editor's "Screen effects are off while an Iris shader pack is on" notice now only appears when this setting is off.
- The effects copy only the part of the screen they cover instead of the whole frame, and put every GL binding and setting back as they found it.
- **Data Workbench:** the text box you are typing in no longer loses focus when a reply arrives, a tab switches or a filter updates (the item id box, every search box and the recipe editor).

## 1.97.0

- **ExtendedAE Plus super machines take the ExtendedAE machines' cards.** The Super Crystal Assembler and Super Circuit
  Cutter now accept every upgrade card the ExtendedAE Crystal Assembler / Circuit Cutter accept, with the same limits (read
  from AE2's upgrade registry at startup), e.g. InsaneAE's Turbo, Overclock, Hypersonic and Warp acceleration cards and AE2
  Overclocked's Capacity and Super Energy cards. AE2 Overclocked's Overclock and Parallel cards are left out by default:
  the super machines ignore them. New config keys under Mod Integrations: `superMachineCards` (on/off) and
  `superMachineCardsSkip` (cards not copied). A KubeJS script that already registers a card is respected (no duplicate
  tooltip lines), so such a script can be removed.
- **InsaneAE acceleration cards now speed up the super machines.** InsaneAE only ticks its own short list of machines
  faster; `insaneAeBoostClasses` (Mod Integrations, default: Super Crystal Assembler and Super Circuit Cutter) adds more.
  Measured over 200 ticks on the Super Crystal Assembler: Turbo about x14, Overclock about x96, Hypersonic and Warp about x192 (InsaneAE's
  `machineTickBurst` cap, then limited by how fast the 64-item output slot is emptied). Restart after editing the list.

## 1.96.0

- Tag bus editor: the tag picker no longer shows a leftover footer message (for example "'#' cannot be stored in a bus filter") from an earlier action.
- Tag bus editor with **EMI**: EMI's item list now draws beside the editor, scrolls and pages, its search box takes typing, and dragging an item from it onto the editor opens the tag picker. Before, EMI left an empty strip and its list was dead on this screen.
- The picker keeps listing block tags for block items: ExtendedAE's own matcher checks them, so they really match.
- Known: with EMI, its search box and buttons sit over the editor's bottom bar.

## 1.95.0

- Holograms can now be up to **32x** their size (was 8x): root, groups, parts and timeline size keys. The size sliders keep fine steps below 1x and get coarse above 8x; typed values and the mouse wheel reach 32. Older saves load unchanged.
- New **screen-effect parts** in the Creator ("Screen effects" row under the add cards): **Gravity lens** (black hole, white hole, glass), **Shockwave** (wave, pulse) and **Heat haze** (heat, mirage). They follow the hologram's position, size and spin, leave anything in front of them alone, and are off (with a one-line notice in the editor) while an Iris shader pack is on.
- Why a block-entity hologram (for example Molecular Manipulator's black hole) ignores size: its renderer only queues a position and draws its effect later at a fixed size. Use the Gravity lens part instead.
- A big hologram no longer disappears while you stand in or next to it: its distance is now measured from its edge, not its centre (1x holograms behave exactly as before).
- Hologram ranges go up to 1024 blocks (per hologram, server `hologramsMaxRenderDistance`, client `hologramRenderCap`; defaults unchanged). New client option **Hologram Range Grows With Size** (`hologramsRenderDistanceScale`, 0 to 1, default 0 = off). The Range control's tooltip shows the range that applies on your client.
- Screen effects tested with Iris + Sodium (BSL, Complementary): skipped cleanly with the notice.

## 1.94.0 (released in 1.95.0)

- **Tag bus editor** (new, needs ExtendedAE): an *Editor* button on the Tag Storage Bus and Tag Export Bus screens opens a large editor for both filter expressions (Whitelist / Blacklist tabs). Coloured syntax (tags, ids, operators, wildcards, matched parentheses), red underlines on errors and yellow on terms that match nothing, with the reason on hover and in the status line.
- Autocomplete while typing: namespaces first, then tags and ids with how many items each covers and an example icon, a `prefix*` wildcard, and the operators after a finished term. Tab/Enter accepts, Up/Down picks.
- The same expression as chips: click to edit, drag onto another to swap, x to remove, the `!` badge toggles NOT, operator pills switch AND/OR/XOR, `+` adds a term.
- Live preview of what the list matches (count and icons) and of what the bus takes with both lists. An expression with an error is flagged: ExtendedAE then accepts nothing.
- Drop an item or fluid from JEI or EMI onto the editor, or click one of your items or a preview icon, to pick its tags (most specific first, with member counts) or the exact item.
- Saves through the bus screen's own boxes on Done/Esc/Save (no new packets), with a Saved indicator, Revert and undo/redo. `-` is stored as `.` (the bus box does not accept `-`; `.` matches any character), and the 1024-character limit is enforced with a warning.
- Own GUI scale (*Scale* button, `config/foxstweaks-tagbus.properties`). Config: `tagBusEditor` (integrations, default on).

## 1.93.0

- Data Workbench, new *Market* tab (only with Farming for Blockheads installed): lists plants the market does not sell yet (every Botany Pots crop input, plus the seed, crop, sapling, flower and mushroom tags, minus what the market already sells) and adds them in one click or all at once. Pick the category (Auto files saplings, flowers, mushrooms and seeds by themselves), the payment item and the price. Entries are plain recipes written to the chosen output (KubeJS data, Open Loader, Paxi or the world) at `foxstweaks:workbench/market/<mod>/<item>`, guarded by an `item_exists` condition, then reloaded once. The *Sold* list shows what the market sells now, with *Remove* (deletes our own entry, or switches a mod's entry off with a false-condition recipe file).
- Inspect tab: with Farming for Blockheads loaded it shows whether the item is sold and offers *Add to market* when it is not.
- Our entries use their own market preset (`foxstweaks:workbench`) because Farming for Blockheads silently switches off entries whose preset is unknown or disabled by default (its `seed_crops`, `flowers` and `mushrooms` presets are).
- Tags tab: edit item tags in game. Pick a tag or an item, get suggestions of items from other mods that share a tag or name (e.g. four coffee beans), and unify them under one tag such as `c:crops/coffee` with Add checked / Add all. Writes one plain tag file per tag (no script), removes members of other packs through the tag's `remove` list, and Undo deletes our file (for a tag we created it leaves an empty replacing tag instead, so the reload really empties it; a later Save fills it again). The Inspect tab has a *Tags...* button.
- Tags tab: an *Items* / *Blocks* switch edits block tags too (written to `tags/block`), with the same suggestions. Tag references (`#ns:tag`) and optional entries already in our tag file are kept on every save and show as removable `#ns:tag` rows.
- Tags tab: *Replace in recipes* swaps the members of a unified item tag for the tag in every recipe that names them. The first click counts the recipes ("N recipes will change"), the second writes them as overrides at the same recipe ids (Undo per recipe in the Recipes tab), up to 300 at a time, with one reload. Recipes that make one of the items, or whose rewrite does not decode, are left alone.

## 1.92.0

- **Entity Monitor** (new): press the *Open Entity Monitor* key (unbound by default) or run `/foxstweaks entities` to see how many entities tick, what they cost per tick and how much of the server tick that is, across every dimension (tabs per dimension, foldable headers). *Types* lists the costliest entity types; *Places* lists the costliest chunks with coordinates and a *Tp* button. *Kill* removes a whole type or chunk, *Kill all* everything the list shows; both ask twice, and spare named, tamed and leashed mobs unless *Keep named* is off. Needs op (`entityMonitorPermission`); the server only measures while the screen is open.
- Entity Monitor rows show the live mob model as the icon (spawn egg when a type has no living model, e.g. items, arrows, XP orbs). It has its own GUI scale like the Data Workbench: *Scale* button top right, saved in `config/foxstweaks-entitymon.properties`.

## 1.91.0

- Data Workbench has its own GUI scale, separate from the game's: the *Scale* button top right opens a slider with Auto (the biggest scale the screen fits), Game (follow the game's setting) and fixed scales. The choice is saved in `config/foxstweaks-datawb.properties`; the game's own GUI scale and HUD are untouched.
- Closing a hologram editor straight back to the world now restores the game's GUI scale at once (it used to stay at the editor's scale until the next resize).

## 1.90.0 (released in 1.91.0)

- Data Workbench lists are easier to read: item icons on every row, rows grouped under foldable headers (Recipes by mod, or "Makes this item" / "Uses this item"; Broken by mod with "N broken · M fixable"), a name line plus a grey detail line, and coloured tags (Changed / Added / Removed, Repair / Mod check / Turn off, Sapling).
- Data Workbench speaks plainly: mod and item names instead of ids, "Crafting" / "Stonecutter" instead of recipe type ids, and errors as sentences ("Needs Bakeries, which is not installed", "Old 1.20 format: an entry has no "id" field"). Tooltips are laid out as labelled fields with the raw id last, in grey; the full error and the fix JSON are still one hover or click away.

## 1.89.1

- Fixed the log error `Couldn't parse element ... foxstweaks:blocks/me_variant_crafter - Unknown registry key` on packs without AE2: the ME Variant Crafter's loot table now only loads when AE2 is installed, like its block and recipe.

## 1.89.0 (released in 1.89.1)

- Data Workbench, new *Broken* tab: lists every recipe file that fails to load (the "Error parsing recipe" lines in the log), with the pack it came from and the error. Each row suggests a fix: **repair** (1.20-style `"item"` results and fluids renamed to the 1.21 `"id"` form, a misspelt or moved item id swapped for the closest real one), **guard** (wrap a recipe for a mod that is not installed in a `neoforge:mod_loaded` condition) or **disable**. *Fix* applies the suggestion, the detail pane shows every option with its JSON, and *Fix all* fixes everything the search shows. Fixes are written over the broken file at the same id (the original is kept once as `.json.bak`). Botany Pots' compat crops for mods you do not have are not listed: Bookshelf switches them off on purpose.
- Data Workbench: new *Auto: on/off* toggle next to the tabs. With it off, saves and fixes are written but not applied; the *Reload* button turns gold (*Reload\**) and chat shows a clickable `/reload` reminder until you reload. *Reload* reloads right away.

## 1.88.0 (released in 1.89.1)

- Data Workbench, new *Missing* tab: lists every seed, flower and plant that does not grow in a Botany Pot yet (the same items Botany Pots' own `/botanypots debug missing seeds` finds, plus a check against custom crop types). Each row has *Fix* (add the suggested crop and reload) and *Edit* (open it in the Pot crop editor first). *Fix all* adds a crop for everything the list shows (search and the *Saplings* toggle apply), in one reload. Rows whose block drops nothing are marked, since that crop would harvest nothing.
- Pot crop editor: the suggested crop now comes from Botany Pots' own crop generators (and those of its addons), so it matches what Botany Pots would write itself.

## 1.87.0

- **Data Workbench** (new): press the *Open Data Workbench* key (unbound by default) on a held or hovered item, or run `/foxstweaks workbench [item]`, to see its tags, block tags, recipes that use or make it, and its Botany Pots status.
- Data Workbench, *Pot crop* tab: make a seed grow in a Botany Pot without writing JSON. Pick the block it grows as, soil, grow time, light, yield and drops (block loot or your own item list), preview the drops, then *Save & reload*. Existing crops can be overridden and restored with *Delete file*.
- Data Workbench, *Recipes* tab: browse every recipe for the item or by search, or list only the ones KubeJS scripts and datapacks *changed*, *added* or *removed*. Each recipe shows where it came from, the script lines that mention it, and its live JSON next to the original file. Edit the JSON, make a new recipe (*+ New*), remove one, and *Undo* back to the original. In KubeJS your edits go into one generated script (`kubejs/server_scripts/foxstweaks_workbench.js`) that runs after the pack's own scripts.
- Pot crop editor: an output picked by hand (e.g. World) no longer jumps back to the default after a save, and a crop whose drop list holds a single entry opens correctly.
- Files go to KubeJS (`kubejs/data`, every world) by default, or Open Loader, Paxi or the world's datapacks folder. Server config `dataWorkbench` section: on/off, output and permission level (op by default; anyone can inspect).

## 1.86.10

- Content Picker: tooltips now avoid covering the 3D preview box (flipping left of the cursor when hovering right-side tiles, or snapping clear on narrow screens).
- Holograms (Book of Dragons / Fauna Engine): fixed Book of Dragons mobs rendering untextured (missing purple/black checkerboard) in the picker preview and as holograms by generating a deterministic wild genotype on client-created `FaunaBase` entities that lack one (grabbed dragons keep their captured genotype).

## 1.86.9

- Holograms (Immersive Furniture): fixed large custom furniture pieces (like `lil' train [Red]` whose full NBT exceeds the 64 KB layer data cap) being silently stripped to empty — now stores compact `FurnitureHash` (~40 bytes) and resolves the full `FurnitureData` through Immersive Furniture's hash cache/sync.

## 1.86.8

- Holograms (Immersive Furniture): fixed custom furniture holograms rendering invisible when that piece was already baked in the world's `DynamicAtlas.BAKED` — now always renders through `DynamicAtlas.ENTITY` with `uploadIfDirty()`, plus direct NBT fallback so pieces picked from the Furniture tab or offhand always draw immediately.

## 1.86.7

- Content Picker: added an optional **Furniture** tab (key `6`, shown when **Immersive Furniture** is installed) listing custom furniture from your inventory, the server/world registry, and local saved files — with live 3D thumbnails, orbitable 3D preview, search by name, and 1-click Pick / Add as new.

## 1.86.6

- Hologram Wand: holding any **Immersive Furniture** item in your offhand and right-clicking a surface now projects that exact custom furniture piece (with its model and name) flush on the clicked surface, instead of an empty `identifier=0` block. Also fixed offhand placement context for other modded blocks.
- Grab from world: moved the top control bar to top-left (clear of Jade/WAILA), raised the bottom hint above armor/health bars, hid the Wand hover banner while grabbing, resolved multi-block Immersive Furniture proxy cells, and displayed real Immersive Furniture piece names instead of raw translation keys.

## 1.86.5

- Updated the mod icon (`foxstweaks.png`) to a new Japanese woodblock-inspired Minecraft fox & holographic tweaks emblem.

## 1.86.4

- Hologram Wand: holding any block in your offhand and right-clicking a surface now places a hologram of that block flush on the exact clicked surface (top of slabs, carpets, tables, walls) off-grid, opening straight into the editor with no start-card popup.
- Editor: added **Copy state** and **Paste state** (`Ctrl+Shift+C` / `Ctrl+Shift+V`, part right-click menu, and `···` menu) to copy a part's size, stretch, rotation, glow, motion, effects, repeat and block edge mode and apply them onto any other part(s) (works across different holograms, one undo step).

## 1.86.3

- Holograms: added optional **Immersive Furniture** support — wand-clicking any furniture block (including multi-block proxy cells) or grabbing structures containing custom furniture now projects the full custom model, sub-block offset, active state and display items with hologram effects.
- Editor: re-editing an existing single-block hologram no longer opens the *"What do you want to make?"* start cards; those now appear only when creating a brand-new hologram with the wand.
- Editor: added an **Edges** mode (`Stretch` / `Frame` / `Tile`) under *SIZE & STRETCH* for block parts. **Frame** (9-slice) keeps 1px borders sharp when stretching glass cases and framed panels; **Tile** repeats the block texture cleanly per block.

## 1.86.2

- Editor camera: fixed the studio camera spawning inside the player's head when editing PixelFX (like portals) or other large/offset parts. Framing now targets the real visual centre and size of PixelFX, FX, magic circles, text and 3D models; if a part's centre sits inside a block, the camera steps out into open air instead of failing every sightline; candidate spots avoid the player's body; and the local player is no longer drawn around the camera when it is inside their hitbox.

## 1.86.1

- Editor: the number readout shown while dragging a handle (Move/Turn/Size) no longer sits on top of a handle. It used to cover the Z handle's tip in Size mode; it now picks a free spot beside the handles.

## 1.86.0

- Timeline strip: new **Curves** view. Plots the selected part's or group's moves, turns, size and effect strength/speed as real curves (with the easing they will play), per-track scaled, with a legend. Click a legend row to look at one track. Drag a dot up/down to change the value, left/right to change the time (snaps like the strip does). Esc leaves Curves before it closes the strip.
- Timeline strip: click a track name in the diamond view to pick that track for Curves.
- Timeline strip: **resizable**. Drag its top edge to make it taller (up to 60 % of the screen). The height is remembered between sessions.
- Editor: press `?` (or `···` > Shortcuts) for a sheet of every editor key, grouped by what it does.
- Editor: the *All styles* panel has a search box.
- Editor: `···` > Save as blueprint keeps the whole hologram on your machine (24 kept); new holograms show your blueprints on the start screen. Click one to load it (one undo), right-click twice to delete it. A picture or model the server does not have is refused on Done, as before.
- Editor: the `···` menu is grouped (Edit, Copy & paste, View, Editor) and scrolls on small screens.
- Editor: *Attach to me* and *Path* in the whole-hologram drawer are collapsible sections, closed by default.
- Editor: new installs use the Smooth font; an editor font you picked yourself is kept. (A prefs file that holds the old default, Minecraft font, with no saved choice is treated as "never picked" and switches to Smooth too.)

## 1.85.0

- Click a part in the world to select it in the editor. Shift or Ctrl+click adds or removes it. Hovering a part outlines it like its row.
- Lock a part (padlock on its row, or Lock in the right-click menu): it can no longer be picked in the world or moved with the handles, and Align/Distribute leave it alone. Saved with the hologram.
- A number label follows the handles while you drag: Move shows the offset, Turn the angle, Size the factor.
- Arrange (right-click a part with several selected): align X/Y/Z to min, centre or max, and distribute three or more parts evenly. One undo step.

## 1.84.0

- **Harder to lose parts by accident:** Backspace no longer deletes a part (Delete still does, and Ctrl+Z brings it back). Right-clicking a part row opens a small menu (Rename, Duplicate, Hide, Solo, Into a group / Ungroup / New group, Remove) instead of removing the part at once. A right-click on a row that is not selected selects it first; the menu acts on the whole selection.
- **Handle keys:** 1 / 2 / 3 pick Move / Rotate / Scale, and pressing the lit one again hides the handles. Key 4 no longer turns them off without a sign.
- **One undo per wheel burst:** scrolling a slider a few notches in a row is now one undo step, not one per notch. Scrolling over a slider's number (not its bar) can now be undone at all.
- **Toasts wait:** pop-up toasts no longer cover *Cancel* / *Done* while the editor is open; they show once you leave it.
- **Timeline key box:** typed key times and values accept `1,5`, `2s` and colour hex; text that is not a value turns the box red and Enter leaves it open; a time past the clip or a value out of range is limited, with a note.
- **Curve graph:** grows to show curve handles above 1.5 or below -0.5 instead of pinning them to the edge.
- **Plainer part names:** picture and 3D model parts show their file name once the library is known (instead of a hash); text parts drop `[c=..]` style tags.
- **Motion presets:** listed under a *Presets* caption; the chips no longer start with `~`, which already means "the selected parts differ".

## 1.83.0

- **Name your parts:** double-click a part in the list (or press F2) to rename it; Esc cancels. Duplicates get a number ("Chest 2"). Names are saved with the hologram.
- **Tidier settings:** a part's drawer now starts with its own controls (TEXT, PICTURE, 3D MODEL, MOB, ...), then one *SIZE & STRETCH* section with Part size, Stretch W / H / D, Glow and Visible. Controls that do nothing are hidden: no height stretch on a magic circle, no depth stretch on flat pictures, pixel effects and text without a slab, no looks, colour, effects or glow on particles. A magic circle's or effect's own colour pair is now the *Palette* row at the top of COLOUR.
- **Clearer names:** kind-specific sliders (*Letter size*, *Board width*, *Image height*, *Diameter*, *Effect size*); the top row of the parts list and its bar are called *Whole hologram* everywhere; "layer" is now "part"; text looks are *Styles* (*+ Save style*, *↻ Reload styles*); LOOK FX is *EFFECTS*; the text tab *More* is *Extras*; the effect trigger *Any* is *Always*. *REVEAL* lives on the whole hologram only.
- **Fits at big GUI scales:** the editor scale defaults to *Auto*, the largest scale that leaves the editor at least 640 x 400 (1920 x 1080 gives 2). **The editor scale setting was reset**: pick it again in the `···` menu if you had set one. The parts list starts at the top and is a little narrower; the bottom bar shrinks to one row when the settings drawer is open but not beside it; the text bar's font picker is one row (◂ font ▸, *All fonts…*).
- **Music panel:** uses the editor font, scrolls when it does not fit (mouse wheel), and its button says *Back*.

## 1.82.1

- **Ask before throwing changes away:** Esc or *Cancel* in the hologram editor now asks *Discard your changes?* when something changed (Keep editing / Discard / Save; Esc keeps editing, Enter saves). The *Done* button shows a dot while there are unsaved changes.
- **Delete in the timeline:** with the timeline open, Delete only deletes keys. With no key picked it says so instead of deleting the selected part.
- **K only adds a waypoint on *Everything*:** pressing K with a part selected no longer quietly turns a still hologram into a moving one.
- **Camera:** holding Ctrl (Ctrl+Z, Ctrl+D ...) no longer flies the camera; fast flying moved to Left Alt. Space no longer lifts the camera while the timeline is open (it plays / pauses).
- **Shortcuts:** B opens the browser for the selected part's kind (block, mob, particle, item; blocks otherwise); H hides a group; G makes a group glow. Esc closes the timeline menu and the curve popover before anything else.
- **Handles:** gizmo handles under the `···` menu, the timeline menu or the curve popover no longer take clicks; an axis label whose handle is covered is hidden. Scaling with the handles goes down to 0.05 (was stuck at the snap step).
- **Small fixes:** tooltips wrap instead of running off screen; the hint line matches the handle mode; the timeline line in the drawer also closes the timeline; *Zero position* is greyed out when already at 0, 0, 0; "1 part" caption; the model's *Play* chip says loop / once / ping-pong; a custom curve is called *Custom*; *Size* on Everything goes down to 0.25 like everywhere else; the reach box of text with `[c=..]` tags is no longer twice as wide; the Poster look tile no longer shows a stray `\`.

## 1.82.0

- **One editor:** the old Studio editor, the Advanced Creator and the browser Web companion are gone. Everything they could do is in the simple Creator, which is now the only hologram editor.
- **Outline stays on:** the editor's bounding box no longer comes and goes as the camera moves; it follows the hologram being edited and covers every repeated copy.
- **Hover highlight:** pointing at a part or group in the list draws a gold box around it in the world and marks the row.
- **Custom bounds:** *Everything > BOUNDS* adds extra blocks per axis to the hologram's box, so a large effect is not culled when its centre leaves the screen.
- **Stretch a group:** groups get Width / Height / Depth, like parts.
- **Repeat and chain:** *REPEAT* on a part or group makes up to 16 copies stepped forward, back or sideways, each starting a delay after the last, or one after another (*Chain*), so one effect ends where the next begins.
- **10 Minecraft-style pixel effects** (soul fire, enchant, redstone, ender, bubbles, hearts, XP, sculk, leaves, snow) and new controls for every pixel effect: FPS, start, loop / bounce / once, tint, glow, flip. Effects are picked from a tile grid.
- **Editor font:** the `···` menu picks the editor's font (Minecraft, Smooth, Unicode) and the Smooth font's size.
- **Icons on the top bar:** Undo, Redo, Cancel, All settings and Play / Pause carry icons when there is room.

- **Motion presets in the simple editor:** *Float*, *Coin*, *Orbit*, *Roll*, *Beat* and *Hop* chips in the MOTION section (parts and groups). One click replaces the motion and keeps the look, colour and mob animations; with several parts selected it applies to all of them.
- **Mob animations on a group:** a group holding mobs offers their animations (walk, attack, ...) in its MOTION section.
- **Revert to saved:** the `···` menu takes the hologram back to how it was when you opened the editor. Undo brings your changes back.
- **Timeline keys and zoom:** `,` / `.` jump to the previous / next key, Shift+`,` / `.` step 0.05 s, Home / End go to the start / end. Ctrl+scroll on the ruler or lanes zooms at the mouse, Shift+scroll or a middle-button drag pans.
- **Re-grab a block part:** *Re-grab* in a block part's settings copies a block from the world (with its contents: chest items, sign text) into that part and keeps its place, size and effects. *Clear data* forgets saved contents.
- **3D models:** height goes up to 32 blocks and speed to ±8 (type the value or use the wheel). The model height slider is now called *Tall*, so it is not mixed up with the stretch *Height* below it.
- **WebP and AVIF pictures in game:** the picture library now sends WebP and AVIF to the server's ffmpeg like a video instead of refusing them. Animated WebP needs a newer ffmpeg than 6.x; on older ones the upload says so and asks for a GIF.
- **More fonts for text:** pick any of about 2000 Google Fonts (searchable, downloaded once and then offline), any font installed on your PC, or `.ttf`/`.otf` files dropped in `config/foxstweaks/fonts` (*Open folder* button; `Name-Bold.ttf` is used for bold). The bottom bar's font row has a *More…* chip, and *All settings > Text* has *More fonts…*. While a font downloads the sign shows a similar built-in font. A PC or file font shows as that stand-in for players who do not have it.
- **Background pictures on text boards:** *All settings > Board > Choose picture…* puts a picture from the world's library (or a new upload) behind the text, with Cover / Contain / Stretch / Tile, opacity and darken.
- **New text settings:** *Width* squeezes or widens the letters (tall, narrow station lettering), *Worn* chips and scuffs them like old paint. New board *Grunge* (worn dark paint) and frame *Inset* (a thin line set in from the edge).
- **New look: Station** (GRAND CENTRAL): dark weathered board, thin gold inset line, tall cream serif letters.
- **Font names in their own font:** the fonts panel writes each font's name in that font (installed and file fonts, and Google fonts already downloaded), so you can see what you pick.
- **Favourite and recent fonts:** right-click a font in the fonts panel to star it. The new *★ Mine* tab lists your starred fonts and the last 8 you picked.
- **Colour one word:** select words in the text box and the colour row turns into *Word*: a swatch colours just the selection (writes a `[c=..]` tag).
- **Raised and carved letters:** *All settings > Text > Relief* gives letters a lit top edge and a shaded bottom (Raised) or the reverse (Carved), with a *Depth* slider.
- **Looks keep your board picture:** applying a look no longer drops the background picture, and the look tiles preview each look with your picture behind it.
- **Looks and fonts open at the side:** in the simple editor, *All* looks and the fonts panel now open on the right, where the settings drawer goes, instead of over the sign in the middle. Esc or ✕ closes them (and brings the drawer back if it was open).

## 1.78.2

- **Relic particles off now works for worn relics:** the mixin that hides a relic's particles while it sits in a Curios slot never applied (Mixin rejected its handler signature and logged a warning), so the "Show relic particles" switch did nothing for curio relics. Launchers that read crash logs could also blame Fox's Tweaks for unrelated later crashes because of that warning.

## 1.78.1

- **Attach to me in the simple editor:** selecting *Everything* now shows *Attach to me* and, once attached, the followed bone right in the bottom bar, plus *More ▸* for the first-person, scale and preset options. Before, attaching was only reachable through *All settings*.
- **Magic circles are round again:** the outer ring's glow ran past the edge of its texture and was cut off, which gave the circle four flat sides. The drawing now keeps a margin; the circle's size is unchanged.

## 1.78.0

- **Scroll Shelf, second patch:** the shelf's item handler still built a new scroll (spell lookup, container, count) on every `getStackInSlot` call even with the list cached, which was 22% of server time in a spark profile of slow ticks (Logistics Networks feeding a shelf). The stack built for each slot is now kept until the shelf changes, and callers get a copy. Same toggle: `scrollShelfCache`. Server side.
- **Fauna Engine roost cache:** its `near_roost` spawn condition rescanned the point-of-interest area (96 blocks) for every spawn rule and special on every spawn attempt, about 5% of server time. The roosts around a chunk are kept for 2 seconds and filtered exactly as before. Toggle: `faunaRoostCache` (default on). Server side. Does nothing without Fauna Engine.
- **Mekanism-MoreMachine Large Wind Generator scan:** up to mekmm 1.4.2 the generator looked for another one nearby by reading every block of 5x5 chunks at every height (about 2 million lookups per check), about 5% of server time. It now reads the loaded chunks' block entities, the same way mekmm 1.4.3 does, and switches itself off for mekmm 1.4.3 and newer. Toggle: `mekmmWindCheck` (default on). Server side. Does nothing without Mekanism-MoreMachine.

## 1.77.0

- **Kind chips in the multi banner:** with parts of different kinds picked, the banner shows chips like "Text (1) · Block (2) · Fx (1)". Click one to show that kind's own controls while keeping the selection; edits still reach the parts of that kind.
- **Remove, Duplicate, + Group, Into, Ungroup, drag onto a group and the eye work on the whole selection,** one undo step each. A right-click on an unselected row, or the eye of an unselected group, still touches only that one.
- **Fix:** music presets and changes made in the ♪ panel now reach every picked part and group, not just the main one.
- **Fix:** with several parts picked, the 3D handles no longer move the other parts when edits are set to main-part-only (dev setting).
- **Fix:** kind chips and the part they pick keep the part-list order.
- **Edit several parts at once:** with more than one part picked (Shift- or Ctrl-click the part rows), the side panel and the bottom bar now change all of them. Move, Turn and Size sliders (dragged, scrolled or typed) apply the same change to every picked part: Move shifts each by the same amount, Turn turns each around its own centre, Size scales each by the same factor from its own size. Colour, glow, visibility, looks (built-in and saved), effect tiles, the effect stack, motion chips, music presets and stretch set the same value on all of them. Settings that only make sense for one kind (text, picture, model, mob, effect settings, block properties) reach the picked parts of the same kind, and a line such as *Applies to 2 of 3 parts (text)* says so. One undo step per edit, typed values included; keyed parts get their keys updated while the timeline is paused. A banner (*Editing 3 parts*) shows in the bottom bar and the side panel, shortened on narrow screens, and a control shows a `~` when the picked parts do not all have the same value (it shows the main part's value). Renaming and reordering act on one part at a time; timeline keys follow their own key selection.
- **Groups join the selection:** Shift- or Ctrl-click a group header to pick it together with parts and other groups. The 3D handles then move, turn and scale the group and the picked parts together; a part that is inside a picked group is moved by the group only, never twice. One undo step per drag, Esc takes it back, and keyed groups and parts get their keys updated. Colour, glow, visibility, looks, effects and motion apply to the picked groups too. The PARTS header counts both (*2 parts, 1 group*).
- **Several parts at once with the 3D handles:** Shift- or Ctrl-click part rows to pick more than one. Move shifts them all by the same amount, Turn turns each around its own centre, Size scales each from its own size. One undo step per drag, Esc takes the whole drag back, and keyed parts get their keys updated. The PARTS header shows how many are selected.
- **Handles no longer hide under panels:** clicking where a panel covers a handle goes to the panel, and a handle is not drawn over it. When the centre of your selection is behind a panel or off screen, a *Gizmo hidden - F to frame* chip appears and re-frames on click.
- **Type curve handles:** the timeline curve editor has four boxes (x1, y1, x2, y2). Double-click or right-click one to type a value; it is clamped to the allowed range. Mixed selections change the primary key only, matching drag.
- **Double-click Length and BPM:** a double-click on the timeline's Length or BPM chip opens the typed box, starting from the value before your first click. A single click still cycles.
- **Text layers in the web editor:** text holograms now round-trip through the browser companion instead of being refused, with a `T` badge and their text as the layer name.
- **Look tiles in the simple editor:** a new *LOOKS* section in *All settings* (parts and groups) has tiles for the built-in looks (they replace the glow/colour effects and keep your motion), your saved looks (right-click deletes one) and *+ Save* to keep the current colour, effects and motion as a look. One undo step each.
- **Gizmo on a group:** select a group header and drag the 3D Move, Turn and Size handles to change the group itself. One undo step per drag, Esc takes a drag back, and a group with a keyed pose gets its key updated.
- **Type exact colours:** Hue, Sat and Bright rows under the colour wheel can be typed (double-click or right-click the value). Hue and saturation survive brightness 0.
- **Timeline: effect speed can be keyed.** *+ Track* now offers *FX<n> speed* next to each effect's strength; changing an effect's speed while paused keys it, and reordering or deleting effects keeps the track on its effect. Older saves load unchanged.
- **Timeline: Bounce and Elastic easing**, in the curve popover and the Ease chip cycle (also in the web editor).
- **Timeline: type exact values** for the clip length and BPM (right-click the chip) and the playhead time (double-click or right-click the time).
- **Timeline: curve editing with several keys selected.** When their curves differ the popover and Ease chip say *Mixed*; a preset sets them all, dragging a handle changes only the key you opened the popover from. When they share a curve, a drag changes them all. One undo step per drag.
- Web companion protocol 8 (effect speed tracks, new eases): update the page together with the mod.
- **Type exact numbers in the simple editor:** double-click (or right-click) the value next to any slider (move, turn, size, width/height/depth, group size, effect speed/mix/offset, image and model settings, reveal radius and ease) and type it, e.g. `1.5`, `-3`, `45°` or `2x`. Enter applies, Esc cancels, clicking elsewhere applies. Values outside the slider's range are limited and say so; text that is not a number turns the box red and changes nothing. One undo step per typed edit.
- **Drag groups to reorder them:** drag a group header above or below another group (or onto an ungrouped part to send it to the end). One undo step.
- **Fix:** the *Ungroup* button in the parts list is no longer cut off at GUI scale 3.
- **Groups in the simple editor:** groups show in the parts list as headers you can fold, with their parts indented under them. Select a part and press *+ Group* to put it in a new group, *Into ▸* to move it into another group (right-click goes back), or *Ungroup*. You can also drag a part onto a group's header; dragging it onto a part in the same group changes the order. Each header has hide/show and solo buttons. Double-click a header (or press ✎) to rename the group; deleting a group keeps its parts, ungrouped.
- Selecting a group opens *All settings* for it: glow, visibility, place (move and turn), size, colour, effects, motion and music. The bottom bar gets size, glow, spin and float for the group.
- With *◆ Timeline* open, each group has its own lane. *Key*, auto-key, moving keys and the eye button work there as they do for parts.
- Every group action can be undone. When a hologram already has 8 groups, adding another shows a message instead of being dropped without one.
- **Simple editor reaches what only the old editors had:** the top bar gets a visible Play/Pause and a *…* menu (Frame camera, Restart clock T=0, editor GUI scale, Copy/Paste part, Copy/Paste hologram, Wand paste ×N, Place copy beside me); at narrow widths the bar switches to short labels and moves the rest into the menu instead of running off the screen.
- **All settings, part:** a *Convert old spin/hover* chip for parts saved with the old fields, *Copy stack* / *Paste stack* for the effect stack, From/To colour swatches for a tint that sits next to a gradient, picture settings (width, height, front-only or both sides, play mode, speed, start) and a model *Start* offset.
- **All settings, whole hologram:** *Ease* (how long the walk-in reveal takes) and the music presets plus the full music panel for the whole hologram. The drawer's timeline line now says where keyframes are edited and opens the strip when clicked.
- **Timeline strip, more editing:** a part's row folds open into one lane per track. *+ Track* adds a tint, effect or single-value track (Move Y, Size, ...) to any row; right-click a lane's name removes it. Tint keys show their colour and blend smoothly between keys. Effect strength can be keyed; changing an effect's strength while paused keys it, and reordering or deleting effects keeps each track on its own effect.
- Select several keys with Shift-click or by Shift-dragging a box over the lanes; arrow keys nudge them (Shift for fine steps), Ctrl+C / Ctrl+V copy them to the playhead, also onto another part. The `t` and `v` chips take an exact time or value (Enter applies, Esc cancels). Snap to off, 0.05, 0.1, 0.25 s or the beat at a BPM; *Fit* zooms the ruler to the keys; *Clock* previews with the game clock.
- *Curve…* opens a curve editor: Linear, In, Out, Smooth, Hold and Back presets, plus two handles to drag for a custom curve. Cycling the ease no longer throws away a custom curve.
- **Fixes:** the Minecraft font chip and the *Letters* tab no longer cut their labels at large GUI scales; the whole-hologram timeline note no longer ends mid-word.

## 1.76.0

- **Keyframes in the simple editor:** *◆ Timeline* under the parts list opens a strip in place of the bottom bar: play/pause, a scrubber, the clip length, play mode (loop, ping-pong, once) and start trigger, and one row per part plus the whole hologram. Pose a part with Move/Turn/Size and press *Key* (or K) to record it at the playhead; after that, moving that part at another time keys it there by itself. Click a key to select it, drag to move it in time, right-click (or Del) to delete it; the selected key gets an easing chip. With the strip open the eye button hides or shows the part from the playhead on. A timeline over the server's track or key limit is refused with a message instead of failing on save.
- **Edit camera no longer starts inside walls:** opening the editor (or re-framing with F) now looks for an open spot with a clear view of the hologram: your side first, then other angles and heights, moving closer when a wall is in the way, and from your own eyes when nothing is free. A sign against a wall or under a low roof used to put the camera in the ceiling.

## 1.75.0

- **Part actions in the simple editor:** select a part and a strip under the list moves it up or down, duplicates it, hides or shows it, solos it (only that part shows while editing) or removes it. Hidden parts stay in the list, dimmed. Long part lists scroll with the mouse wheel.
- **New block browser:** the picker for blocks, mobs, particles, items and effects now matches the simple editor: one panel over the world, kind tabs, filter chips, a tile grid (right-click a tile for favourite) and *Pick* / *Add as new* / *Cancel*. Fits GUI scales 2 to 4 without cut text.
- **Trim pictures and videos in game:** GIFs, animated PNGs and videos longer than the server allows open a trim screen (start and length sliders, previews of the first and last frame) before upload. The *Trim* button in the picture library opens it for any clip. Server-side video conversion uses the chosen window.
- **Picture library restyled** to match the simple editor, with duration badges, hover playback and a highlighted two-step delete.
- **Fixes:** the hologram hint shown while holding the wand now sits under the crosshair instead of over modded health/armour bars; motion chips in the text bar no longer cut their names at large GUI scales.

## 1.74.1

- **Game particles stretch per axis too:** *Height* (bottom bar) and *Width* / *Depth* (All settings) now shape the area a game particle part emits from, so a tall thin column of smoke over a chimney or train works. *Size* still scales all three.
- **Delete in the simple editor:** a *Del* button in the top bar removes the whole hologram (click twice: the first click turns it into *Sure?*).

## 1.74.0

- **All settings in the simple editor:** *All settings* (top bar) or *More ▸* (bottom bar) opens a panel on the right with every option of the selected part: fonts, the Text / Motion / Letters / Board / More tabs, colour, look FX, motion, effect stack, place, music and reveal. Esc or ✕ closes it.
- **Font row in the bottom bar** for text parts (Minecraft first).
- **Stretch one axis:** parts can be stretched in width, height or depth alone (a tall smoke column, a long banner). *Height* sits next to *Size* in the bottom bar; *Width* and *Depth* are in All settings. Not available for game particles.
- **Game particle controls:** rate and speed sliders, and *Change particle…*, for vanilla/modded particle parts.
- **More to add:** the Add cards now offer Magic circle, Particle swirl, Sprite effect and Game particle separately (was one Magic effect card), and the card texts no longer get cut off.
- Changing a part's content (block, mob, style) no longer gives it a new timeline id.

## 1.73.0

- **Simple editor (new default):** the hologram editor now opens in a simple mode. A new hologram starts with "What do you want to make?" (Sign, Block display, Mob statue, Picture, Magic effect, Copy from world); after that there is a parts list, Move / Turn / Size handles and one bar at the bottom with the main settings of the selected part (text: words, looks as pictures, colour, size, motion; other parts: change, size, glow, spin, float). *Advanced ▸* opens the full editor on the same hologram and *◂ Simple* goes back; the choice is remembered.
- **Holograms stay on re-assembled contraptions:** a hologram that came off a Create contraption (a train taken apart at a station, a bearing stopped) goes back on when the same blocks are assembled again, even if it floats away from the blocks or was attached by hand. Before, only holograms touching a contraption block were picked up again.
- **Minecraft font:** new font choice *Minecraft* (`font=mc`, first in the Font row) draws the game's own pixel font, read from the font bitmaps (so a resource pack's font applies). Letters are pixel-crisp, look the same on every computer, and work with glow, outline, colour, letter effects, stacked text, curves and per-line sizes. Characters the game font lacks fall back to a normal font. The looks `sign`, `wooden`, `hanging` and `plain` now use it.
- **Looks are files:** every look is a small JSON file (`assets/foxstweaks/looks/<name>.json`), so a resource pack can change or add looks. Your own looks go in `config/foxstweaks/looks/*.json` (same name = replaces the built-in one). Bad files are skipped with a warning in the log.
- **Save look:** the `+` button next to the Look picker saves the current text style (not the text) as a look in `config/foxstweaks/looks`; the `↻` button re-reads the files without restarting. Server-side `config/foxstweaks/looks` files are sent to players when they join (shown as server looks, needs this mod on both sides).

## 1.72.0

- **Look grid:** the ▦ button next to the Look picker opens every text look as a small picture of itself; click one to use it.
- **Curved text:** new *Curve* slider (degrees) bends still text along an arc, like a round shop sign (positive) or a smile (negative). The board grows to fit.
- **Per-line styles:** text with several lines gets a LINES section: each line has its own size (S / M / L / XL) and colour, so a big title can sit over a small subtitle.
- **Music board:** Motion → *Music* (beat / bass / level) makes the board flash with music playing nearby (jukebox, music, or system audio when it is on); shine, scan and chase grow with it.
- **Tube font:** a new font that draws each letter as one bent glass neon tube.
- **Four new looks:** `tubeneon`, `circus` (arched name on a bulb-framed board), `poster` (title over subtitle) and `club` (tube letters on a board that flashes on the beat).

## 1.71.0

- **Creator text panel reworked:** the text controls are now five tabs (Text, Motion, Letters, Board, More) under the text box and the Look picker (◂ / ▸ step through looks). Choices are shown side by side instead of cycled one click at a time, colours are swatches, and rows such as scroll speed, frame colour or badge colour only appear when they apply. A dot marks tabs that hold active settings.
- **Vertical text:** Direction → *Down* stacks the letters in a column (hotel-sign style); several lines become side-by-side columns. New **V-align** (top / middle / bottom) places the text inside a board taller than it.
- **New backgrounds:** gradient, glass, wood, metal, marble, paper, grid, stripes, checker, hex, carbon, halftone, circuit, stars, CRT, brick, rays and synth (most take a second colour).
- **Board animations:** shimmer (a sheen sweeps across), scan (a CRT refresh bar), breathe (the board glows up and down), chase (lights run round the edge) and, on patterned boards, slide / rise (the pattern moves). Own speed setting.
- **Four new letter effects:** `[jelly]` (squash and stretch), `[swing]` (letters swing from their top like hanging signs), `[sweep]` (a spotlight walks the letters) and `[zoom]` (letters pop in, loops).
- **Five new looks:** `hotel` (vertical neon with chasing bulbs), `terminal` (green CRT, typed), `synthwave`, `chrome` (metal with a sheen) and `starry` (drifting starfield).
- **Readability (checked under Iris + Complementary):** blinking, flickering and broken-neon text no longer drops to nearly invisible on its off beats (`horror` lost whole letters); `hazard` pulses instead of blinking and has a heavy outline (its text vanished into the stripes); `frost` and `plain` got a thin outline so they read against a bright sky.

## 1.70.3

- **Fire and rainbow letters, again:** the neon tube body is darker and its halo weaker, so each letter keeps a clear outline inside the tint.

## 1.70.2

- **Fire and rainbow letters readable:** they melted into their own glow (a white-baked neon tube tinted by colour). The tube body is now a darker tint with a bright core and a weaker halo.

## 1.70.1

- **Text holograms, glow and board fixed:** the text was drawn before its board, so a letter's soft glow cut brick-coloured blobs (and holes where letters should be) out of the board. Each pass (board, bulbs, text, flicker) now draws in order, the glow no longer writes depth, and baked text is smoothed instead of nearest-filtered and baked at a higher resolution (`quality` 1-4 = 64 / 96 / 128 / 192 px per block, default 128).
- **Letter effects:** each letter now has its own padded glow cell, so wave/bounce/etc. no longer show square seams at letter edges.
- **Two-sided text without a board:** from the back, the front face's mirrored letters (and fire/wave ghosts) showed through. A two-sided sign with no slab now draws only the face that looks at you.
- **Creator:** slider labels no longer run into their bars; right-click on any cycle control goes back one (same as Shift+click).

## 1.70.0

- **More letter effects (text holograms):** new tags `[pulse]` (letters swell in turn), `[type]` (typewriter: letters appear one by one, then it starts over), `[glitch]` (bursts of horizontal jitter with cyan/magenta tint), `[flip]` (letters turn around their vertical axis), `[fire]` (flickering orange-red, rising a little) and `[flicker]` (each letter blinks on its own). They are also in the Creator's *All letters* list and as buttons in the Letters section. Same limits as the other letter effects: still text only.
- **Nine new looks:** `gold` (gold gradient on black, double frame), `frost` (pulsing icy neon), `inferno` (fiery block letters), `graffiti` (rainbow script with outline), `bubble` (bouncing round letters), `horror` (flickering blood red), `outrun` (pulsing pink-to-cyan neon), `subtitle` (dark caption bar, typed out in a loop) and `glitch` (glitching cyan with pink edge). All but `gold` and `subtitle` are board-less.

## 1.69.1

- Creator: the Colour and Outline tag buttons now have their own tooltips ("a colour tag" / "an outline tag"). Checked on a shader pack (Iris + Complementary Reimagined: letters, glow and wave draw as without), at GUI scale 3 and 4, and with a partial text selection.

## 1.69.0

- **Per-letter text styles and motion (text holograms):** inline tags style single letters or words: `[c=RRGGBB]` colour, `[e=RRGGBB]` outline, `[wave]`, `[bounce]`, `[shake]`, `[rainbow]` and `[drop]` (letters fall in one after another), each closed with `[/name]`. Letters of different colours get their own glow colour. New **Letters** section in the Creator: *All letters* (one effect for the whole text), *Letter speed*, *Amount*, and buttons that wrap the selected letters (or all the text) in a tag, plus *Clear tags*. Letter motion applies to still text only (no scroll, LED dots, type or broken-tube effect). Existing texts are unchanged: unknown or malformed tags stay as text.

## 1.68.0

- **Board-less text looks:** `neontext` (glowing neon letters), `cybertext` (pink-to-cyan neon letters) and `shoptext` (gold shop lettering) draw just the letters, with no background, frame, slab or mount. `plain` was already bare. Any look can also go bare by setting Background, Frame and Mount to `none` and Slab off.

## 1.67.0

- **Shop signs and cyberpunk looks (text holograms):** `sign` is now a painted shop fascia (gold lettering on a bevelled green board); the old wooden sign is `wooden`. New looks: `cafe` (chalkboard), `diner` (neon script in a bulb frame), `cyberpunk` (pink-to-cyan neon over a dark grid, broken-tube flicker), `cyberticker` (scrolling neon ad board with a NET badge) and `hacker` (green terminal that types itself).

## 1.66.1

- **Text hologram Creator panel:** shorter slider labels so they no longer sit under the slider track; the Creator panel is now covered by the text check (Look chip, Scroll, Background, Badge, `T` button).

## 1.66.0

- **Text holograms:** a new `T` button in the Creator adds a text layer: signs, hanging signs, neon signs, billboards, news tickers, LED dot-matrix boards, marquee boards, retro and hazard signs. Pick a **Look** preset, then change anything: font (sans, block, serif, mono, script, round), bold/italic, colour, solid/gradient/rainbow fill, outline, shadow, neon tube, glow, line gap; **scroll** left/right/up/down/bounce at any speed with a loop gap and faded edges; effects (blink, pulse, flicker, broken neon, typing); **board** background (solid, gradient, wood, metal, grid, stripes, checker) with opacity, rounding and padding; frames (line, double, bevel, tube, marquee bulbs); a ticker badge (BREAKING, LIVE, NEWS...); LED dots (round/square) with row count; mounts (post, posts, chains), a slab with sides, both-sided, and billboard facing. `\n` in the text is a new line. Stored as the text plus string settings, so it works on a server. Also `/foxstweaks hologram text <preset> [text...]`.


## 1.65.0

- **Pixel-art effects (hologram layer):** a new `▦` button in the Creator adds an animated pixel-art effect (campfire, fire ring, portal, rune circle, spell charge, lightning strike, frost nova), baked from [PixelFX](https://github.com/patch-gg/pixelfx) (MIT, Patch and Hugo Duprez; licence shipped in the jar). Pick the effect with the chip, set Size, Speed, Glow and a Hue slider to recolour it. The layer stores only the effect name and settings, so it works on a server. Also `/foxstweaks hologram pixel <effect> [size=5 hue=120]`. Drawn fullbright, checked under Iris + Sodium + Complementary Unbound.
- **Generated particles (hologram layer):** `✦` adds a particle effect made from maths, not sprites (vortex, fountain, helix, galaxy, burst, rain, orb) with style, colour pair, count, radius, height, particle size, speed and a reroll button. Also `/foxstweaks hologram fx <style> [key=value ...]`.
- **Magic circles (hologram layer):** `◎` adds a procedural circle of counter-rotating rings, runes and star polygons (seal, arcane, sun, clock) with colour, width, spin and glow. Also `/foxstweaks hologram circle <style> [key=value ...]`.

## 1.64.3

- **Shadows from overlays under shader packs (Iris):** the Terrain Flattener / Biome Changer preview lines, hologram outlines, paths and placeholder frames, Grab Mode highlights and the FPS hotspot overlay were also drawn into the shader pack's shadow map, so a grid of their lines showed up as a shadow on the terrain. Iris and Sodium post the level render stages from inside the shadow pass; those overlays now skip it. Holograms no longer cast shadows under a shader pack. Without a shader pack nothing changes.

## 1.64.2

- **Holograms under shader packs (Iris):** with a shader pack on, holograms are drawn with the solid entities instead of after the translucent pass. Shader packs composited that late pass washed out and see-through (3D models especially, against the sky). Without a shader pack nothing changes.

## 1.64.1

- **3D model holograms under shader packs:** a model whose material was marked "blend" but whose texture is fully opaque is now drawn as solid cutout instead of translucent, so shader packs no longer render it see-through. Models with real alpha still draw translucent.

## 1.64.0

- **Hologram Creator polish:**
  - Top bar wraps across the full width above the panels when the gap between them is too narrow (GUI scale 3-4), instead of running under the inspector.
  - Inspector header has a divider, so scrolled rows no longer peek out beneath the title.
  - 3D handles (and their X/Y/Z labels) are clipped to the free middle of the screen.
  - Music presets switch to one column when two would cut words off; the layer icons drop to their own row in a narrow panel; the selected button is brighter.
- **Paste a row:** the new **Paste ×N** button in the Creator bar sets how many copies Shift+RClick with the Wand pastes in one go, along the way you face, one footprint apart. No editor opens for each.
- **Wand on trains:** holograms riding a Create contraption can be edited and deleted with the Wand again. Create swallowed the click whenever the look ray touched a contraption block; the click now goes to the server directly.

## 1.63.0

- **Terrain Flattener rework:**
  - **Live brush + Stamp mode:** Brush shows a live circle and target-Y ring under the crosshair; with **Stamp: ON** a right-click flattens right where you aim (Box mode keeps its two-corner + confirm flow).
  - **Quick adjust without the menu:** `Shift + Scroll` changes brush radius, `Alt + Scroll` nudges Target Y; a HUD pill above the hotbar shows mode, radius, Y and key hints. `Shift + Right-click` opens the menu.
  - **Readable 3D preview:** perimeter ring, target-Y plane and vertical cut markers that rise above hills, colour-keyed Fill (green) / Cut (orange) / Flat (blue).
  - **Compact dark GUI:** presets (Build Pad, Gentle, Smooth, Crisp), segmented Mode / Stamp / Trees / Water buttons and a live `+fill / -cut` readout.

## 1.62.3

- **Relics visual effects hiding (wings, halo, screen shaders, sky overlays, and particles):**
  - Upgraded the per-relic **Show relic effects** checkbox in Relics' Options tab so turning it off also hides Relics' 3D **Wings + Halo** layer (`WingsLayer`, e.g. Ring of the Seven Deadly Sins / Immortality), full-screen post-processing shaders (`SevenDeadlySinsPostEffect`, `GlitchPostEffect`, `EntityGlitchPostEffect`), and the Midnight Mantle sky overlay for that relic — client-side, even on servers without Fox's Tweaks.
  - Added three global client-side toggles under **Settings → Relics**: **Hide Relic Wings & Halo** (`hideRelicWings`), **Hide Relic Screen Shaders** (`hideRelicPostEffects`), and **Hide All Relic Particles** (`hideAllRelicParticles`).

## 1.62.2

- **Create train client crash guard (`CreateTravellingPointMixin`):** guards `TravellingPoint#travel` against a null reverse `TrackEdge` from half-synced/asymmetric `TrackGraph` connections on multiplayer servers, preventing client crashes in `CarriageSyncData#approach` when ticking trains.

## 1.62.1

- **Fixed crash when typing in Searchables / Controlling search boxes (`StringIndexOutOfBoundsException`):** Search Assist now skips `com.blamejared.searchables.*` boxes (which have their own autocomplete and index responder text with the raw cursor range) and wraps silent autocorrect listener calls with an automatic fallback + per-box-class blocklist so no modded `EditBox` listener can ever crash from a length-changed autocorrected query.

## 1.62.0

- **Holograms on Create contraptions (optional Create integration):** holograms placed inside, on top of, or floating beside a Create contraption now automatically attach when it assembles (floor-standing holograms next to a contraption are left untouched), move and rotate smoothly with the contraption at zero per-tick server cost, and bake their rotated position and orientation back into world coordinates on disassembly.
  - Works on bearings, pistons, gantries, minecart contraptions, and trains (train holograms track `(trainId, carriageIndex)` so they survive chunk reloads and portals).
  - **Commands & UI:** `/foxstweaks hologram attach <id> contraption` attaches a hologram to the nearest contraption; `/foxstweaks hologram detach <id>` detaches it at its live world pose; the Nearby Holograms screen shows `On contraption` / `On train` status, supports **Shift+Attach** to attach to the nearest contraption, and **Detach** to release it.

## 1.61.6

- **Fixed missing modded particles in the hologram picker:** `HologramParticles` now uses a synthesizing DFU `DynamicOps` (wrapped with `RegistryOps`) to discover and fill custom required codec fields on demand while preserving optional field defaults, so parameterized modded particles (such as Create: Steam 'n' Rails smokestack smoke and Create's custom particles) appear in the picker and spawn safely.

## 1.61.5

- **Hologram picker — Items tab & item-frame hologram layers:** added an **Items** tab to the hologram browser (`@mod`, `#tip`, `$tag`, `&id` search, favourites/recents, and orbitable 3D preview) and a new `ITEM` layer kind that renders any item in-world like an item frame (`ItemDisplayContext.FIXED`) with full hologram transforms, spin/hover, fullbright, and FX support.

## 1.61.4

- **Redesigned wand item sprites (16×16 2D `item/handheld`):** replaced the blocky 3D swatch models for the **Hologram Wand**, **Biome Changer Wand**, and **Terrain Flattener** with crisp vanilla-style pixel art sprites (faceted amethyst/teal projector wand, oak & emerald biome wand, and forged-iron leveling bar with a diamond spirit-level vial).

## 1.61.3

- **Fixed `Whole Biome` mode jumping into wrong biomes past view distance:** `WholeBiomeScanner` now reads the actual saved biome palette from unloaded Anvil chunk NBT (`ChunkMap#read`) before falling back to live `BiomeSource` noise for truly ungenerated chunks, and runs the preview scan off-thread so even large saved biomes match the explored map accurately with zero TPS stutter.

## 1.61.2

- **Fixed patchy skipped columns in Terrain Flattener (`Natural: ON`):** added NeoForge `Tags.Blocks.ORES`, `STONES`, `GRAVELS`, `SANDS`, `SANDSTONE_BLOCKS`, `NETHERRACKS`, `END_STONES`, plus moss, glow lichen, cave vines, dripleaves, dripstone, and amethyst to the natural-block filter so underground ores and modded worldgen blocks no longer cause columns to be skipped while player builds remain protected.
- **Smarter `Custom Y` default:** switching `Target Y` to `Custom Y` now snaps to your clicked block's Y height instead of starting at `64`.

## 1.61.1

- **Custom 3D item models & 32×32 shaded textures** for all three tools:
  - **Hologram Wand:** dark-amethyst shaft with gold prongs cradling a floating cyan crystal & amethyst halo.
  - **Biome Changer Wand:** carved dark-oak scepter with brass cradle, living leaf accents, and an emerald-to-sky biome orb with an orbiting gold ring.
  - **Terrain Flattener:** leather-wrapped leveling hammer/staff with brushed steel head plate and glowing diamond spirit-level core.

## 1.61.0

- **Biome Changer Wand — `Whole Biome` mode:** flood-fills an entire biome in every direction past unloaded chunks without loading or generating a single chunk.
  - **Pure-math whole-biome scan (`WholeBiomeScanner`):** reads loaded chunks where present and Minecraft's `BiomeSource#getNoiseBiome(...)` everywhere else, up to `wholeBiomeMaxChunks` (default `4096` chunks ≈ 1,000×1,000 blocks).
  - **Full-biome map preview & huge-biome warning:** sends the full outer polygon to JourneyMap and FTB Chunks (even beyond render distance) and shows a clear warning for Oceans, Nether Wastes, or huge biomes (>500 chunks) while leaving confirmation up to you.
  - **Zero-lag lazy apply (`PendingBiomeChanges`):** loaded chunks change immediately; unloaded chunks are saved as compact stamps and automatically applied on `ChunkEvent.Load` before clients ever see them (and Undo cancels still-pending chunks too).

## 1.60.3

- **Live side-docked GUIs (no dim):** moved both the Biome Changer Wand and Terrain Flattener screens to the left edge with no dark backdrop, and updated the local preview immediately as you drag sliders or pick biomes so you can watch the 3D wireframe/outline change live without closing the GUI.
- **Extended reach while holding either tool:** holding the Biome Changer Wand or Terrain Flattener in your main hand grants `+28` block interaction reach (~32.5 blocks total) so you can pick distant corners and hills effortlessly.
- **Terrain Flattener water handling (`Water` mode):** scans real terrain through ponds/streams and lets you choose `Fill/Drain` (drains water/kelp/seagrass cleanly and fills to target surface), `Keep Water` (skips water columns), or `Smooth Pond` (flattens the bed and refills still water source blocks to eliminate flowing currents).

## 1.60.2

- **Biome Changer Wand — `Surface (Keep Caves)` mode (new default):** automatically paints from 8 blocks below each column's ground surface up to world top, so mountains, valleys, grass, and sky update without guessing Y-slice numbers while caves underneath stay untouched (`Full Y Column` and `Custom Y-Slice` remain available).
- **Bigger Flood-Fill range:** raised default `biomeWandMaxRadius` from `64` to `256` (configurable up to `512` in `foxstweaks-server.toml`), with adaptive flood-fill stepping for fast selection across loaded chunks.
- **FTB Chunks map preview polish:** replaced the rectangular bounding-box fill with a scanline polygon fill so irregular flood-fill and circular brush previews hug the exact outline.

## 1.60.1

- **Terrain Flattener safety toggle:** added independent `Protect BEs: ON/OFF` toggle (default `ON`) alongside `Natural: ON/OFF`, plus a live warning when disabled so chests/machines aren't accidentally overwritten without inventory restoration.

## 1.60.0

- **Biome Changer Wand (`foxstweaks:biome_wand`):** survival-craftable real-time biome painting tool with live grass, foliage, water, sky, and fog color updates.
  - **Three selection modes:** `Box` (`pos1` → `pos2`), `Radius Brush`, and `Flood-Fill Biome` (selects connected columns of the clicked biome).
  - **Exact 1×1×1 biome borders (`ExactBiomes` + `BiomeManagerMixin`):** interior 4×4×4 quart cells write directly to vanilla chunk storage while partial border cells store compact per-block overrides, solving vanilla's 4×4×4 bleed with zero cost on untouched chunks.
  - **Options & GUI:** searchable biome picker with live Grass | Sky color swatches, `Full Y Column` vs `Y-Slice` (preserves cave biomes), toggleable `1x1 Exact Edges`, optional `Clear Snow & Ice`, and disk-backed GZIP Undo.
  - **Performance-friendly 3D & map previews:** cached outer-perimeter 3D outline/ribbon (never per-block boxes) plus optional live polygon overlays on both **JourneyMap** and **FTB Chunks**.
- **Terrain Flattener (`foxstweaks:terrain_flattener`):** survival-craftable natural terrain flattening tool (`Box` and `Radius Brush`).
  - **Configurable gradual flattening:** `Flatness` (`0–100%`), `Smoothness` (`0–100%` blur), `Edge Feather` (`0–100%` smooth border blend), and `Target Y` (`Clicked Y` / `Area Average` / `Custom Y`).
  - **Generated-terrain look:** preserves surface and subsurface strata (grass/sand/podzol + dirt/sandstone/stone), configurable `Trees` mode (`Remove Trees` / `Keep Trees` / `Replant Saplings`), `Natural Blocks Only` safety filter, tick-budgeted execution, and color-coded 3D wireframe preview.
- **Zero-RAM persistent Undo (`TerraformUndoStore`):** both tools save up to 5 paletted GZIP-compressed undo snapshots per player under `<world>/data/foxstweaks_undo/`, using 0 bytes of idle server RAM and surviving server restarts.

## 1.59.3

- **Fixed tick-interpolated mob states & procedural animations:** directly drives renderer fields that normally only update in `tick()` so Creeper swell, Shulker peek, Iron Golem attack/flower, Ravager bite/stun/roar, Evoker/Illusioner spellcasting, Horse rear/eat, Sheep graze, Polar Bear stand, Panda sit/roll/on-back/sneeze, Fox crouch/interested, Cat lying, Wolf beg (plus auto-tame on collar), Allay dance, and Camel/Sniffer/Armadillo state-driven `AnimationState`s all animate visibly.
- **Hologram Wand & workflow polish:**
  - **2-step Shift+RClick delete** (3 s confirm) prevents accidental deletion when pasting near an existing hologram.
  - **Right-click any mob with the Wand** to project it directly into a hologram.
  - **Wand HUD pill** above the hotbar shows the aimed hologram (`RClick edit · Shift+RClick delete`) or active clipboard (`Shift+RClick block to paste`).
  - **Creator & Nearby Manager:** added blockstate property chips in Creator `SHAPE`, `Copy` button in Creator top bar, and `On/Off` visibility toggle + `Copy` button on every row in Nearby Manager.
- **Content Picker polish:** full tile hover tooltips, mod-tinted monogram badges for non-egg entities, 1-click `Reset filters` chip, auto-fit framing for huge/multipart boss mobs (using `getBoundingBoxForCulling()`), scroll-to-zoom (`0.2×`–`3.0×`, right-click resets) on the 3D preview, and clearer `STATE (<mob>)` header while hovering another mob.

## 1.59.2

- **Player-attached holograms: bone anchors, scale-with-player, presets & Iris/GUI pose fix.**
  - **Fixed Iris shadow pass & Inventory/Paper-doll pose corruption:** `HologramPlayerPose` now validates `PoseStack` scale and world-space distance to the player before caching, preventing GUI screens, Curios/Accessories, Paper-Doll HUDs, and Iris shadow passes from hijacking attached hologram transforms.
  - **All 6 player bones + Emotecraft part scale:** attach to `Position`, `Body`, `Head`, `R-Hand`, `L-Hand`, `R-Leg`, or `L-Leg` (preserving Emotecraft/playerAnimator/PAL root translation and part `xScale`/`yScale`/`zScale`), plus crouch-aware 1st-person fallback so F5 doesn't vertically snap.
  - **`Scale with me` toggle** (default on): keeps attached holograms and their offsets scaled cleanly with Shrink, Pehkui, and `Attributes.SCALE`.
  - **1-click attach presets** in Creator (`Halo`, `Back`, `R-Hand`, `L-Hand`, `Pet`) plus full bone/scale controls in the Web editor.
- **Hologram Path UX polish.**
  - Added `K` hotkey to drop waypoints while flying, `+ Origin` to anchor the path at `(0, 0, 0)`, 1-click shape presets (`Circle`, `Patrol`, `Fig-8`, `Square`), live length/duration readout (`N pts · X.Xm · Y.Ys`), `Flat Y` (snap to floor), `Reverse`, and a compact waypoint list with per-point delete.

## 1.59.1

- **Hologram Content Picker & Simple Editor UX polish.**
  - **Live mob state & animation preview in the Picker:** selecting a mob now exposes its animation clips and editable state chips right in the Picker's right panel with live 3D preview and applies them on Replace / + Add layer.
  - **Cleaner Mobs tab:** humanized raw unlocalized `entity.<mod>.<path>` mob names/monograms, added `All` / `Spawn eggs` filter chips, added a search clear (`×`) button, and bound `Shift+Enter` / `Ctrl+Enter` to add a new layer and `1`–`4` to switch tabs.
  - **Simple Editor (Creator) & Studio hotkeys:** `Del`/`Backspace` removes the selected layer, `Ctrl+D` duplicates, `Ctrl+S` saves & closes, `B` opens the picker, `H` hides/shows, `G` toggles glow, `P` pauses/plays, `Up`/`Down` selects layers, `Alt+Up`/`Alt+Down` reorders layers, double-clicking a layer row swaps it in the picker, and right-clicking a layer row toggles visibility.

## 1.59.0

- **Mob state & expanded animations for entity holograms.**
  - **Editable mob states** across the Creator (`Shape`), Studio (left panel under `Entities`), and Web editor (`Mob state & animation`): baby, tamed, sitting, angry, saddled, chest, pose, on fire, invisible, plus mob-specific variants and states (Sheep wool color & `jeb_` rainbow / sheared, Creeper charged / swelling, Wolf/Cat/Frog/Axolotl/Fox/Horse/Llama/Parrot/Rabbit/Panda/Mooshroom/Boat variants, collars & carpets, Villager job/biome/level, Bee pollen/stung, Goat horns/screaming, Snow/Iron Golem pumpkin/cracks/flower, Slime/Phantom size, Pufferfish puff, Shulker color/peek, Enderman/Ghast/Vex/Pillager/Evoker/Strider/Sniffer/Armadillo/Bat/Polar Bear/Camel/Allay/Tropical Fish/Armor Stand).
  - **Dynamic & procedural mob animations:** automatically discovers every `AnimationState` clip on vanilla and modded entities (Warden `sonic_boom`/`digging`/`emerge`, Breeze `shoot`/`inhale`/`long_jump`/`slide`, Camel `dash`/`sit`, Sniffer, Frog, Armadillo, etc.) plus procedural clips (`flap`, `swell`, `rear`, `eat`, `dance`, `scream`, `roll`, `sneeze`, `sit`, `sleep`, `crouch`, `stand`, `beg`) with playback speed control.
  - **Path auto-walk for entities:** entity holograms following a path automatically play a walk cycle when no explicit locomotion effect or clip is set.

## 1.58.0

- **ME Variant Crafter (AE2 block-variant autocrafting).** A single AE2 machine block (`foxstweaks:me_variant_crafter`, 1 channel) that exposes block-variant conversions directly to your ME autocrafting network with zero pattern encoding and zero external pattern providers:
  - **Built-in mod discovery (no hard dependencies):** Chipped (`ChippedRecipe`), Rechiseled (`ChiselingRecipeManager`, covering Rechiseled:AE2 / Create / Chipped automatically), Chisel Reborn (`ChiselGroupLookup`), Factory Blocks (`factory_blocks:factory`), optional vanilla Stonecutter, plus configurable `ae2VariantCustomTags` for any other variant mod.
  - **Three exposure modes** to keep your ME Terminal clean: **Family Filter** (default — drop any block into the 63-slot config grid to expose only that block's variant families), **In-Stock Only** (auto-exposes variants whose base block is in ME storage), and **All Variants**.
  - **Native AE2 GUI & Darkmode support:** extends `AEBaseScreen` using AE2's own `storagebus.png`, `states.png`, and `palette.json`, and uses a 2-layer block model over `ae2:block/crafting/unit`, so both vanilla AE2 and AE2 Darkmode resource packs theme it automatically.

## 1.57.2

- **Fixed disconnect during `All` batch zip uploads.** Tuned upload bursts to `6` chunks/tick (~3.6 MB/s) with Netty `channel().isWritable()` backpressure so `KeepAlive` packets never starve on busy modded servers, lowered the server `BEGIN` cooldown to `150 ms`, and added a `200 ms` breather (plus automatic rate-limit retry) between batch items.

## 1.57.1

- **Batch `All` import for `.zip` packs.** When viewing a dropped `.zip` pack in the Hologram Asset Library, click **`All`** (top-right) to import all visible models (the whole zip, or just your search filter) sequentially into the pack's folder, with a **`Stop`** button to cancel anytime.
- **Deleting a folder now deletes its children.** Right-clicking a folder twice removes the folder and deletes all unused assets inside it (any asset currently referenced by a placed hologram is safely kept).

## 1.57.0

- **Folders & drag-and-drop in the Hologram Asset Library.**
  - Importing models from a `.zip` pack now automatically organizes them into a folder named after the `.zip`. Uploading while inside an open folder also places new uploads directly into that folder.
  - Create folders via **`+ Dir`** (top-right on the `World` tab), **drag & drop** any asset tile onto a folder to move it in (or onto **`..`** inside a folder to move back to root), and **right-click a folder twice** to delete it (safely moves its assets back to root).
  - Folders sync across all players via the world asset index; update both client and server for moving/deleting folders.

## 1.56.0

- **Live animated body/head tracking for player-attached holograms (Emotecraft / playerAnimator / PAL).** Attached holograms in **Body** or **Head** follow mode now track the player's actual rendered `PlayerModel` body and head transforms each frame, so holograms spin, lean, flip, and dance in lockstep with Emotecraft emotes, `playerAnimator`/`PAL` animations, BetterCombat, sneaking, and swimming.
- **Emotecraft: allow emotes while moving.** Optional client patch (`integrations.allowEmoteWhileMoving`, default `true` in Settings) keeps Emotecraft emotes playing while walking, sprinting, or jumping instead of auto-cancelling on movement.

## 1.55.1

- **3D thumbnails for uploaded 3D models in the Hologram Asset Library.** Uploaded `.glb`/`.gltf`/`.obj`/`.fbx`/`.bbmodel` assets now render a cached `96×96` 3/4 isometric 3D preview thumbnail in the `World` library grid (baked once offscreen, max 1/frame so scrolling stays smooth).

## 1.55.0

- **`.gltf` (external files), `.obj`+`.mtl`, optional `.fbx`, and `.zip` asset pack support for 3D holograms.**
  - Dropping or pasting a local `.gltf` now automatically inlines its external `.bin` buffers and `baseColorTexture` images (searching the same folder and sibling `Textures/` / `../Textures/` folders).
  - Pure-Java `.obj` + `.mtl` converter turns Wavefront models (triangles, quads, n-gons, diffuse color/opacity, `map_Kd` textures, auto flat normals) into `.glb` on import.
  - Optional headless **Blender** bridge converts `.fbx` files to `.glb` automatically when Blender is installed.
  - **Drop-a-`.zip` Pack Browser:** drop any itch.io / Quaternius / Kenney `.zip` pack straight onto the Hologram Asset Library (no unzipping needed) to browse, search, and click-import deduplicated models (`GLB > glTF > OBJ > FBX`) with automatic `Textures/` resolution inside the archive.
- **16× faster hologram asset uploads (~9 MB/s on LAN).** Raised client upload burst from `1` chunk/tick (`560 KB/s`) to `16` chunks/tick (`~9 MB/s`), matching the `400 packets/sec` server budget.

## 1.54.4

- **GPU VBO fast path for 3D hologram models (huge FPS boost on high-poly `.glb` models).** Static, rest-pose, and paused 3D models are now compiled once into per-texture GPU `VertexBuffer`s and drawn via `drawWithShader` instead of submitting every triangle on the CPU each frame. High-poly models (100k–200k+ triangles) no longer tank FPS when looked at. Falls back to immediate mode only for actively playing animations or per-vertex Y-FX (scanline/gradient).

## 1.54.3

- **Fixed hologram models & assets over ~1.1 MB stalling forever on download.** Fast LAN/local downloads exceeded the server's `40 packets/sec` asset budget (`40 × 28 KB ≈ 1.1 MB`), silently dropping chunk #41 and leaving large 3D models stuck on `3D model (loading or no animations)`. Raised the server budget to `400 packets/sec` (~11 MB/s) and added automatic stalled-chunk re-requesting on the client. Update both client and server for full speed.

## 1.54.2

- **Fixed HTTP 403 when importing online images/GIFs.** `HologramAssetImport` now sends a proper `User-Agent` header when downloading from CDNs (Wikimedia Commons, Wallhaven, etc.) instead of Java's default client string.
- **Fixed dim/darkened hologram asset library panel.** Stopped `HologramAssetScreen` from double-drawing its translucent backdrop over the panel, tabs, and thumbnails when `super.render(...)` runs.

## 1.54.1

- **Fixed HTTP 401 in online Images & GIFs search.** Openverse rejects anonymous requests with `page_size > 20`; switched Images to **Wallhaven** (keyless SFW, 24 results) and GIFs to **Wikimedia Commons** (`filemime:image/gif` with proper project User-Agent), both falling back to **Openverse** with `page_size=20`.

## 1.54.0

- **Hologram Paths (walking 3D models & floating assets).** Any hologram can now follow a multi-waypoint path (up to 64 waypoints relative to its anchor) with **Loop** or **Ping-Pong** patrol, configurable speed (`0.1`–`20.0` blocks/sec), **Smooth** (Catmull-Rom) vs **Linear** segments, and optional **Face movement** yaw.
  - 3D model layers on an active path automatically play a `walk`/`run`/`move`/`swim`/`fly` (or first) animation when no explicit animation is chosen; blocks, structures, and images gently float along the path; particle layers follow the moving root.
  - While editing, the path curve and waypoints (green start, cyan middle, gold end) render live in the world.
  - Configure in **Whole hologram** (Creator), **Root** (Studio), or via `/foxstweaks hologram path <id> add|undo|clear|list|speed <v>|mode <loop|pingpong>|smooth <bool>|face <bool>`.
- **Online CDN Asset Lookup in the Hologram Asset Library.** Added keyless **Images**, **GIFs** (Openverse), and **3D** (Khronos glTF-Sample-Assets animated `.glb` + Poly Haven CC0 3D models, auto-bundled on import) search tabs inside the in-game Pictures/Models screen. Click any result to import it into the world library, or Shift+click (Images, GIFs, `.glb`) to stream the URL directly.

## 1.53.2

- **Higher 3D model limits & FTM1 v2 format.** Raised 3D hologram model ceilings to `262,144` vertices, `524,288` triangles, `4,096` bones/nodes, `1,024` joints per skin, `32` skins, `64` textures, and `128` animations (`400,000` keys). Upgraded FTM1 binary format to v2 (32-bit vertex indices when a mesh has >65,535 vertices, 16-bit joint/skin/texture indices) while staying backward-compatible with v1 blobs. Update client and server together for newly uploaded models.
- **3D model pose & skinning cache.** Static, rest-pose, and paused 3D models now cache `(anim, time)` and skip bone evaluation and CPU vertex skinning whenever the pose has not changed.

## 1.53.1

- **Live 3D Armor Stand preview in the Effects picker tab.** Selecting a `MobEffect` now renders a rotating 3D armor stand wearing that effect in the preview pane (with the effect's icon in the corner).
- **Fixed: adding Effects to existing holograms.** Adding a new entity/effect layer previously dropped its `effect` and `invisible` props; also clicking an effect while an Image, 3D Model, or Structure layer is selected now automatically adds it as a new aura layer instead of being ignored.

## 1.53.0

- **Parameterized modded & vanilla particles in holograms.** The Particle picker now unlocks parameterized `ParticleType`s (vanilla `dust`, `dust_color_transition`, `entity_effect`, `block`, `item`, plus modded spell/attack particles from Relics, Cataclysm, Iron's Spellbooks, Ars Nouveau, etc.) using default or layer-tinted options.
- **Status Effect (`MobEffect`) overlays & auras in the Hologram Picker.** New **Effects** tab listing every registered `MobEffect` with its icon: adding one creates a standalone invisible-body aura (so status-effect visuals like spinning stun stars or purple fire can float on their own or attach to a player), and replacing on an existing mob layer applies the effect directly onto that mob.

## 1.52.1

- **Hologram Picker (right-click air with the Hologram Wand or press the new Open Hologram Picker key).** Lists holograms attached to you at the top (even when hidden in first person) and nearby holograms within 32 m sorted by distance, with a search box, a **Nearby 32m / All in dim** toggle, and one-click **Edit**, **Attach / Detach**, and 2-click **Del** actions.

## 1.52.0

- **Higher hologram asset limits & auto-downscaling model textures.** Raised the per-asset ceiling (`assetMaxFileMb` max and transfer cap) from `16 MB` to `64 MB`, and 3D model imports now accept up to `64 MB` embedded textures and automatically downscale oversized textures (`1024 -> 512 -> 256 px`, ≤2 MB per PNG) so heavy `.glb`/`.bbmodel` files shrink cleanly.
- **Direct URL streaming for 3D models & optional WATERMeDIA video/live streams.** Hologram `MODEL` layers can now take `http(s)://` URLs directly (`.glb`, `.gltf`, `.bbmodel`, `.json`): clients download over HTTPS and cache canonical `FTM1` blobs on disk with zero Minecraft server bandwidth. Hologram `IMAGE` layers with `http(s)://` URLs play big videos and live streams (YouTube, Twitch, Kick, HLS/DASH, `.mp4`, etc.) with distance-attenuated audio when **WATERMeDIA** is installed (strictly optional). Add them via the new **Stream** button in the in-game Pictures/Models library, **Stream URL** in the web editor, or `/foxstweaks hologram url <id> <image|model> <url>`. Server toggle: `assets.hologramAllowExternalUrls` (default `true`).
- **Fixed: holding Shift on sliders in the hologram editor flew the camera down.** Camera WASD/Space/Shift movement is now blocked while the cursor is over any editor panel in both Creator and Studio, so holding Shift for fine slider scrolling/dragging no longer moves the camera away.

## 1.51.1

- **Attribute Dial: normal modifier names, formatted values and Apothic Attributes icons.** Hover tooltips now use Apothic Attributes' own `ModifierSource` icons (armor, hands, Curios, mob effects) and formatted modifier lines (`+8 Armor`, `+6% Attack Speed`) instead of raw internal IDs (`apotheosis:armor/attribute/ironforged`, `minecraft:armor.boots`), along with the attribute's `.desc` description. Percentage attributes now display with `%` in the list and editor, and the editor subtitle shows the description or mod name instead of the raw attribute ID (shown only with `F3+H` advanced tooltips).

## 1.51.0

- **Player-attached holograms.** Any hologram can now be attached to a player so it follows them across dimensions and relogs (and hides automatically while they are offline).
  - Three follow modes: **Position** (floats at offset, keeps its own rotation), **Body** (rotates with body yaw), and **Head** (follows head yaw and pitch, pivoting around eye height).
  - **1st person: Hide / Show** toggle (default Hide so it does not block your own camera, while staying visible in third person and while the hologram editor camera is open).
  - Toggle and configure from **Whole hologram** in Creator, **Root** in Studio, **Player Attachment** in the web editor, or `/foxstweaks hologram attach <id> [player] [position|body_yaw|head_look]` and `/foxstweaks hologram detach <id>`. Players can attach their own holograms to themselves; operators can attach to any player. Detaching drops the hologram back into the world at the player's current position.

## 1.50.1

- **Hologram asset size limits are now configured in MB instead of bytes.** In `serverconfig/foxstweaks-server.toml` under `[assets]`, `assetMaxFileBytes` is now `assetMaxFileMb` (default `2`, range `1`–`16`) and `assetMaxWorldBytes` is now `assetMaxWorldMb` (default `200`, range `1`–`4096`), making them easier to edit in the in-game settings screen. Because the key names changed, existing worlds fall back to the defaults (`2` MB per asset, `200` MB per world) until re-edited.

## 1.50.0

- **Attribute Dial: vanilla default is the floor.** The dial now goes down to the attribute's vanilla value instead of 0: block interaction range 4.5 dials between 4.5 and what your gear gives, luck (vanilla 0) still goes to 0. The first preset reads **Base** when vanilla is not 0 (**Off** otherwise), the slider's left end shows the value, and a "Vanilla default" line says it. Never below vanilla, never above gear. Percentages are now a share of that range (50% of 4.5..64 is 34.25). Network version bumped: update client and server together.
- **Attribute Dial: hover a row** to see where its value comes from, like Apothic's panel: current value, base, min/max, each modifier (id and amount) and the dial's own share.

## 1.49.0

- **Attribute Dial.** A new screen turns any of your own attributes down to 0-100% of what your gear gives you, so you can keep every item and still drop, say, a 200 block interaction range you do not want. Open it with the inventory button (top-right corner of the inventory) or the new **Attribute Dial** key (Controls, unbound by default). It has a search box (words in any order, or letters in order: `blkrng`), a **Hide unchanged** toggle like Apothic's panel, a slider, Off / 25% / 50% / 75% / Full presets, mouse-wheel fine steps, and **Reset all dials**. Dialled rows show the gear value struck through and your value in amber. Gear is never touched: the dial is one extra multiplier applied last, kept per player (survives death and relogs) and re-fitted to new gear every half second, so an attribute capped by its maximum (200 reach on a 64 cap) still responds to the dial. It can only lower, never raise past what you have. Works on any attribute in the registry, including Apothic Attributes' ones; it cannot change effects that are not attributes (many affix procs, enchantment and potion effects). Needs Fox's Tweaks on the server too. Config: `misc.attributeDial` (default on; off removes every dial).

## 1.48.0

- **3D models in holograms.** A hologram layer can now be a 3D model with animations, loaded like pictures: upload a `.glb` / `.gltf` (glTF 2.0, skinned or not, with its animations), a Blockbench `.bbmodel` (cubes, meshes, groups, keyframe animations) or a vanilla block-model `.json` (cubes only, drawn untextured) and it joins the world's asset library as a **3D** tile. Add it as a layer from the library (Creator: the ▣ button; web editor: the Images tab, double-click or +), or drop the file on the editor. Per layer: **Animation** (cycle the model's own clips), **Loop** (loop / once / ping-pong), **Speed** (negative plays backwards), **Height** in blocks (0 keeps the model's own size); Glow, Size, tint, effects, the timeline and the 3D handles work as for any layer. Models follow the hologram clock, so the timeline playhead scrubs them. At most 4 model layers per hologram; each model is capped at 65,536 vertices, 512 nodes, 8 textures. Drawn on the CPU each frame, so keep them modest. Server-side the file is re-read and re-encoded (never stored as sent). Web protocol 7. Blockbench Catmull-Rom/Bezier keyframes play as linear; glTF morph targets, sparse accessors and cameras/lights are ignored. Not yet checked: Blockbench's own rotation and face orientation against a real Blockbench render.
- **Pictures can always face you.** New **Faces** chip on picture layers in the simple editor: *as placed*, *you (upright)* (turns around the vertical axis only) or *you (always)* (full billboard). The web editor already had this (Facing).

## 1.47.3

- **New picture layers no longer glow.** Pictures were added with Glow on by default, in game and in the web editor, which nobody asked for. They now start with Glow off like every other layer; turn it on per layer if you want a self-lit picture. Layers you already made keep what they saved.

- **The hologram editor has its own GUI scale.** New **Scale: Game / 1 / 2 / 3 / 4** button in the simple editor's top bar (second row). Pick 2 and the editor uses scale 2 while vanilla menus stay at your Video Settings scale; the game's scale comes back when the editor closes. Applies to every editor screen (Studio, picker, pictures, audio) and is remembered. Default is Game (follow Video Settings).
- **Simple (Creator) hologram editor now has the 3D handles.** Move, Rotate and Scale arrows/rings appear on the selected layer, dragged with the left mouse button like in the full editor. Mode buttons sit in a second row under the top bar; keys 1-4 switch (Move, Rotate, Scale, Off); Esc during a drag undoes it. Same gizmo code as the full editor, so the maths is identical.
- **Simple editor: exact position and whole-hologram controls.** New collapsed **PLACE** section (X/Y/Z, yaw/pitch/roll sliders + Zero position; drag or scroll, Shift fine, Ctrl coarse) moves the same values as the handles. New **Whole hologram** row at the top of the layer list selects the root: place, Size, render Range and In-front preview for every layer at once, with the handles acting on it. Selected layer rows get ▲/▼ buttons to reorder. Not yet in the simple editor: groups, layer copy/paste, solo, blockstate properties.
- **Pictures in game.** The simple editor has a new ▣ button in the layer header that opens the world's picture library as a grid; click one to add it as an image layer. Add new pictures without the web editor: drag a file onto the game window, or type a file path or an http(s) address and press Upload. Pictures that are too big (over 4 MP / 4096 px or the byte cap) are scaled down and re-encoded before upload, and a GIF that is too long, too fast or too heavy is thinned into a frame bundle, so they go through instead of being refused. Status line says what changed. Source files up to 64 MiB are opened for fitting (the upload stays capped after fitting). The library now has a search box (name, type or hash start) and right-click twice on a picture to delete it. The fit uses the server's real caps (sent with the listing). WebP is refused with a clear message (use the web editor).

## 1.47.2

- **Taverns & Adventurers: rumor lookups can no longer freeze the server.** Its rumor and dungeon-map searches ran a structure search on the server thread, which on a big pack hung for a minute and tripped the watchdog (server crashes on DrunkGamblers). The search now runs on a helper thread and the tick waits at most `tavernsLocateWaitMs` (default 4000 ms, 0 = off) before treating it as "nothing found". New config key in the **performance** section; paths unchanged since it is a new key.

## 1.47.1

- **Web editor: animated WebP now animates in every browser.** Browsers without `ImageDecoder` (Firefox) used to keep only the first frame. The page now reads the WebP's frames itself (`web/src/webp.ts`), composites them with their blend and dispose rules, and sends the same frame bundle as for a GIF. Chrome and Edge still use `ImageDecoder`. Nothing changes on the server.

## 1.47.0

- **Web editor: delete pictures and videos from the Images tab.** Each card you may delete (operators: any; everyone else: what they uploaded) has a ✕. It asks first, and when holograms use the picture it says how many layers will turn empty. Web protocol 6.

## 1.46.1

- **Fixed: uploaded videos showed nothing**, in game and in the web editor's library (the preview stayed on "…"). Video frames are stored as JPEG, and the game's JPEG decoding failed silently; they are now decoded the way Minecraft decodes its own images. A frame that still cannot be decoded is logged once instead of failing silently, and the library shows the name instead of waiting forever.

## 1.46.0

- **Web editor: upload any picture, GIF or video, whatever its size or length.** Files over the server's limits are no longer refused: the page scales pictures down and lowers a video's or animation's frame rate and size until it fits. A video or animation longer than the server keeps (10 s by default) opens a dialog to pick which part to keep, with a looping preview.
- **Fixed: a 10-second video converted in the browser was refused** ("Animation duration limit exceeded"): its frames added up to 10.05 s.

## 1.45.0

- **Web editor: real icons.** The content browser, layer list and inspector header in the web editor now show the same block, item, entity and particle icons as the game instead of letter badges. The game draws them only for what is on screen, a few per frame, so scrolling through 48,000 blocks does not stall it. Web protocol 5; an older page still works without icons.

## 1.44.3

- **Hologram Creator: Del button.** The Creator's footer can now delete the hologram, as the Studio's Del does. The first click turns it into "Sure?", and a second click within 3 seconds deletes it.

## 1.44.2

- **Fixed: WASD (and Space/Shift/Q/E) did not fly the camera in the hologram Creator**, the default editor. It only worked in the Studio.

## 1.44.1

- **Fixed: dedicated servers would not start with 1.44.0** ("Attempted to load class com/mojang/blaze3d/vertex/VertexConsumer for invalid dist DEDICATED_SERVER"). A client-only reload listener for hologram structure meshes was registered on servers too.

## 1.44.0

- **Holograms: image layers.** A layer can now be a picture: PNG (with transparency), JPEG, animated GIF, WebP or a short video. Upload them from the web editor's new **Images** tab (button or drag and drop, with progress) into the world's asset library, where anyone editing a hologram can reuse them.
  - Each image layer sets its width (height follows the picture), facing (fixed panel, always facing the camera, or turning about Y only), single- or double-sided, emissive, and for animations playback (loop, once, ping-pong), speed and start time.
  - Video is converted by the server when it has ffmpeg (server config section `media`: `mediaFfmpegEnabled`, `mediaFfmpegPath`, `mediaConvertTimeoutSeconds`), and otherwise in the browser (WebCodecs). Frames are capped at 256 px, 15 fps and 10 s.
  - Storage limits live in the new server config section `assets` (2 MB per file, 200 MB per world, 100 assets per player by default). Only operators may upload unless `assetUploadEveryone` is on. `hologramImageMaxLayers` (8) caps image layers per hologram.
  - `/foxstweaks asset list|info|delete`; delete refuses an asset a hologram still uses unless you add `force`.
- **Holograms: timeline and keyframes (web editor).** The web editor's new Timeline dock animates the hologram, a group or a layer: offset, rotation, scale, visibility, tint (blended in OKLab) or an effect's strength, with linear, hold, ease or bezier keys and a graph editor. Clips run 0.5-120 s and loop, ping-pong or play once, and can wait for a start trigger (day, night, rain, a record playing, a mob dying...). Dragging the playhead scrubs the hologram in game without saving, Space plays, Auto-key keys whatever you change. Motion effects still play on top of the keyed pose, and image animations follow the timeline. The Studio and the Creator show a summary and keep the timeline when you save. Server caps: `hologramTimelineMaxTracks` (64), `hologramTimelineMaxKeys` (2048).
- **Holograms: music-reactive.** Holograms can react to jukeboxes (anything playing in the Jukebox/Note Blocks volume category, not only vanilla jukeboxes), game music, or, if you switch it on, whatever your PC plays.
  - Any effect value (strength, speed, offset, hue) and any hologram, group or layer value (position, rotation, scale, visibility, brightness, playback rate) can follow the level, bass, mid, high or beat, with smoothing, a beat step and a clamp. Several can stack on one value.
  - The Creator has a **Music** section with four presets (Pulse to the bass, Flash on the beat, Dance, Glow with the music); every Studio and Creator stack row has a **♪** button; the ♪ panel shows a live meter. The web editor has the same fields.
  - `/foxstweaks audio` opens the audio settings: system audio on/off, device picker with a level meter, listen at player or at the hologram.
  - System audio is off by default and set per player. Nothing is recorded or sent anywhere: the sound is turned into five levels on your PC and thrown away.
  - Sound from mods that play outside Minecraft's sound engine (WaterMedia/VLC, Simple Voice Chat) is only heard through system audio.
  - Server caps: `hologramAudioMaxPerValue` (4), `hologramAudioMaxPerHologram` (64).
- **Holograms: entities come alive.** Entity layers can walk, run, fly (bee, parrot, bat, chicken, phantom, allay...), swim (fish, squid, axolotl, frog, guardian...) and play some of their own vanilla animations: warden roar and sniff, sniffer sniff, frog croak, armadillo curl, sitting and resting. Every entity layer animates on its own, from the hologram's clock, so scrubbing works and nothing runs AI. The editors only offer what that mob can do.
- **Holograms: fluids.** Structures grabbed from the world, and single-block layers, now show water, lava, kelp, seagrass and waterlogged blocks, with the same face culling, flow and biome tint as the world, animated textures, and every colour effect. Water is translucent and sorted to the camera. A half-water 16x16x16 structure still draws in ~0.07 ms.
- **Holograms: editing from farther away.** Save, Delete and live preview now work from up to 64 blocks away while the editor is open (server option `holograms.hologramsEditRange`, 14-512). With no editor open the limit stays 14 blocks. A refused save now says so in chat and names the limit, instead of silently dropping the change.
- **Holograms: editor fixes.** Creator and Studio text fits at GUI 3 and 4 (the empty-stack hint wraps, long layer names are shortened with the full name in the tooltip, the "+ Save" tile is padded, the timeline label shortens). In the block browser an exact name match ranks first ("oak stairs" lists Oak Stairs first), and wall variants of signs and banners get a "(wall)" tag.
- **Holograms: web editor fixes.** It works in windows narrower than 720 px, no longer logs a favicon error, and once the session has ended it hides Undo/Redo/Cancel/Save and locks the page.
- Network version for holograms is now 4 and the web companion speaks protocol 4: a client and server must both be on 1.44.0 to edit holograms (joining still works either way).

## 1.43.0

- **Holograms: Creator, a simple editor.** The Hologram Wand now opens the Creator by default: layers on the left, and on the right Shape (size, glow), Colour, Look FX, Motion and Reveal. The full editor is one click away (**Studio ›**, and **< Simple** to come back), and your choice is remembered.
  - **Colour:** None, Solid or **Gradient** (two stops, swap, hex box, colour wheel, swatches). Gradient is a new effect and also works in the Studio.
  - **Looks:** one click sets a style (Holo, Ghost, Glitch, Shrine, Neon, Prism, Plain) without touching your motion. Save your own look; right-click a saved look to delete it.
  - **Effect stack:** drag to reorder, strength bar, axis and trigger chips, expand for speed and offset.
  - Undo/Redo, Frame, Pause in the top bar; Done saves, Cancel throws the edit away.
- **Holograms: block browser.** **Browse** (or **B**) in the Studio, and **+** in the Creator, open a full-screen picker: search, colour and shape filters, favourites, recent, variants, block families and swap chips.
- **Holograms: grab from the world.** **Grab** (⌖) lets you point at a block or mob and take it as a layer: `[1]` block, `[2]` its state, `[3]` its contents (chest items, sign text, mob NBT). Click to grab and return, Shift-click to grab several.
- **Holograms: structure grab.** In Grab mode, press `[4]` or Tab, click two corners and press Enter: the whole box becomes one layer that keeps every block's state and contents. Server limits (server config): 32 blocks per side, 4,096 blocks, 256 KB. Structures are drawn from a cached mesh: a 16x16x16 build costs ~0.1 ms per frame instead of ~2.7 ms. Scanline and gradient effects on a structure skip the cache.
- **Holograms: web editor (preview).** **Web** in the Studio and the Creator (or `/foxstweaks hologram web <id>`) opens an editor in your browser: outliner with groups, inspector, effect stack, content picker. It is served by your own game on 127.0.0.1 only, behind a one-time token; the game window stays the preview and the game checks every change. Timeline, images, video and audio come later.
- **Holograms:** the studio camera no longer switches off while the Creator or the block browser is open.
- Network version for holograms is now 3: a client and server must both be on 1.43.0 to edit holograms (joining still works either way).

## 1.42.1

- **FPS report:** the title and help text now sit on a dark panel, so they can be read over any world. The chat `[Open report]` button opens the report straight away instead of waiting for you to close the chat.

## 1.42.0

- **Holograms: triggers.** Every animation and FX can now play only when the world says so. Each card in the Anim and FX tabs has a small button (default **Any**); click it to cycle:
  - **Day / Night** follow the sun and ease through dusk and dawn.
  - **Rain / Thunder** follow the weather.
  - **Jukebox** plays while a music disc is playing within 24 blocks.
  - **Music** plays while the game's own background music is playing.
  - **Death** plays one cycle each time a mob dies within 24 blocks.
  - Effects fade in and out instead of snapping. A Spin that is switched off holds its angle and carries on from there.
  - Old holograms are unchanged (Any = always on). Costs nothing for holograms that use no trigger.
- Dev check `runHologramCheck` covers triggers: save round trip, music/jukebox/death/day/night gates, eased in/out, spin continuity.

## 1.41.0

- **Holograms: stackable animations on layers and groups.** The Anim tab is now a list instead of one Spin and one Hover:
  - Add as many as you like to a layer or a group: **Spin, Sway, Bob, Orbit, Slide, Breathe, Heartbeat, Flip, Bounce**. The same one can be added twice on different axes (Spin on X *and* Y), each with its own amount, speed (Hz), phase and axis. Up to 12 per target.
  - **Entity animations** for entity layers and groups: **Walk, Attack, Hurt, Death, Sneak** play the entity's own game animation.
  - **Presets** (`~Float`, `~Coin`, `~Orbit`, `~Roll`, `~Beat`, `~Hop`), **Copy / Paste anims** between layers and groups, and a button that converts an old single Spin/Hover into list entries. Old holograms keep working unchanged.
  - Editor top bar: **Pause / Play** and **T=0** to scrub the animation clock while editing.
- **Holograms: editor camera starts framed.** Creating or editing no longer drops the camera inside your head: it starts behind and above, looking at the hologram. **F** re-frames it.
- **Holograms: chat works while editing.** Press the chat key (or `/` for a command) in the editor; closing chat puts you back in the same editor with your edits and undo history.
- **Holograms: smoother animation.** Entity layers aged with the hologram clock but interpolated with the game's partial tick, so idle animations jumped back a few times a second. They now use one clock. Rig check: 710 frames, none backwards or stalled, age tracks real time within 1%.
- Dev check `runHologramCheck` grew an editor-UI section (real button clicks, camera framing, chat round trip) and a frame-smoothness section.

## 1.40.0

- **FPS hotspots: report screen, by-type totals, clickable chat, clearer overlay** (`/foxstweaks fps`):
  - **Report screen** (`/foxstweaks fps report`, the chat link, or the new unbound key *Open FPS Hotspot Report*): By type / Individual lists with % of frame, µs, "+FPS if it cost nothing", mod name, distance + direction, and buttons to show it in the world (all of a type, or one with a tall beam), look at it, teleport next to it (needs op), copy coordinates, ignore a type. Shows the spark link when the scan ran with `/sparkc profiler`.
  - **By type**: every instance of a block entity / entity type added together, so 200 cheap drawers show up as one big row instead of 200 hidden ones.
  - **You are no longer highlighted**: the local player (and camera entity) is kept out of the boxes and listed as one "You" line; entities that are not in the world (GUI paper-dolls, preview entities, the old `(0, 1, 0)` rows) are ignored; times are self time (nested draws no longer count twice).
  - **Heat colours by share of the frame**, not fixed µs, so they read the same at 30 and 300 FPS.
  - **Top-left list**: top 5 with rank, %, µs, distance and a direction arrow, plus your own cost.
  - **Labels**: numbered to match the list (`#3`), constant size on screen (they were huge up close), white text with a coloured rank (dark green was unreadable under shaders), range 160 blocks, top 20 in rank order.
  - **Chat**: top 3 with `[Look] [Go] [Show]`, the biggest type with `[Show all]`, `[Open report]`. New commands `show item|group <n>|off`, `look <n>`, `tp <n>`.

## 1.39.0

- **Holograms: unified Layers & Groups, independent animation/FX, Solo, live multiplayer edits, Undo/Redo, and Free Studio Camera**:
  - **Unified first-class Layers (`HologramLayer`, up to 16)**: replaced the split base-block + `parts[]` / `minecraft:air` override model with a single uniform layer list. Every Block, Entity, and Particle layer has its own position, pitch/yaw/roll, scale, spin, hover, fullbright, FX list, visibility, and block-entity NBT data. Particle layers add dedicated `Spread`, `Rate` (`/s`), and `Rise` speed controls and spawn from exact transformed world positions.
  - **Groups (`HologramGroup`, up to 8)**: create named groups to link transform, spin, hover, fullbright, and FX across member layers while ungrouped layers remain completely independent in the same hologram.
  - **Solo editing**: click `S` on any layer or group to isolate it locally while editing without modifying visibility flags for other players.
  - **Live multiplayer previews & safe Revert/Cancel**: edits stream live (throttled) to all players in the dimension before pressing `Done` so others can review in real time. `Done` saves permanently; `Cancel` / `Esc` / disconnect reverts everyone to the saved state; `Revert` restores the opened snapshot (undoable).
  - **Full Undo & Redo history**: 64-step history (`Ctrl+Z`, `Ctrl+Y` / `Ctrl+Shift+Z`, and toolbar buttons) covering layer/group transforms, content picks, FX, animations, and hierarchy edits.
  - **Free Studio Camera**: detached client-side camera while the editor is open (`W/A/S/D` + `Space`/`E` & `Shift`/`Q` to fly, scroll on viewport to dolly zoom, right-drag to look, middle-drag to pan, `F` / `Cam` to reset). Gizmo hotkeys moved to `1`–`4` (`Move`/`Rotate`/`Scale`/`Off`) so `S` flies backward cleanly.
  - **Backwards-compatible world migration**: existing saved holograms auto-migrate to the unified layer/group format on load.

## 1.38.3

- **Hologram Content Picker visual previews & hover zoom**:
  - **Live 3D entity icons** in the Entity picker list (auto-scaled to bounding box, scissored, lazily cached per visible row with crash guard and spawn-egg fallback).
  - **Animated particle sprite icons** in the Particle picker list (lazily resolved from `particles/<id>.json` and blitted directly).
  - **Docked hover zoom preview card** beside the left panel for Blocks (3× zoom), Entities (spinning 3D preview), and Particles (zoomed animated sprite) with name and `mod:id`.

## 1.38.2

- **Holograms: smooth animation, new FX, Reveal styles, JEI/AE2 search, 16 layers**:
  - **Fixed frozen Hover and stuttery/low-FPS animations**: replaced `(float)(gameTime + partial)` + `Mth.sin` (which lost sub-tick precision and overflowed `Mth.sin`'s int lookup table on older worlds, freezing Hover at 0) with monotonic wall-clock `double` time and modular `Math.sin`.
  - **JEI / AE2 search syntax in the Content Picker**: supports `@mod` (mod ID or display name), `#tooltip` (lazily cached item tooltip lines), `$tag` (block/entity tags), `&id`, `-term` negation, `|` OR branches, and `"quoted phrases"`.
  - **New & upgraded FX** (up to 6 stacked layers): added **Scanline** (sweeping horizontal sci-fi bands per vertex, shader-safe), **Glitch** (periodic horizontal offset bursts + cyan/magenta flash), **Pulse** (rhythmic energy brightness surge), and **Rainbow** (HSV chroma cycle); upgraded **Wobble** to squash-and-stretch.
  - **6 Walk-in Reveal styles** (`Animate > Walk-in Reveal`): `Rise`, `Pop` (elastic bounce), `Unfold` (teleporter beam), `Spin` (360° spin-in), `Drop` (landing squash), and `Glitch` (glitch-in).
  - **Raised extra layer (part) limit from 4 to 16** with a scrollable Layers list on the `More` tab.

## 1.38.1

- **Hologram editor 3D-studio UI overhaul**:
  - Unified flat dark-slate styling everywhere (no vanilla grey buttons), RGB axis indicators, cyan active accents, and floating top-center `Move / Rotate / Scale / Off / Undo / Zero` gizmo bar.
  - **Collapsible Content Picker** on the left (`<` / `Content >`): single-clicking any **Block**, **Entity**, or **Particle** directly sets what the hologram shows (entity/particle holograms now inherit main `Scale`, rotation, gizmos, spin, hover, and FX directly). Hovering block grid cells shows name + `mod:id` tooltips; optional `+ Stack Layer` button stacks up to 4 extra layers.
  - **4 clean Inspector tabs** (`Main | Animate | FX | More`): Position/Rotation/Scale/Range/Glow/Preview grouped under `Main`; Spin/Hover/Walk-in Reveal (`Appear` + `Ease`) under `Animate`; direct effect toggle pills + 9 clickable Tint color swatches + `Hz` speed under `FX`; Clipboard, BE Data, and stacked Layers under `More`.
  - **Direct number controls**: drag horizontally to scrub, click to type exact values, scroll wheel to step (`Shift` fine / `Ctrl` coarse), right-click to reset.
- **Hologram fixes & hardening**:
  - Fixed rotation/spin pivoting around the NW block corner instead of block center (now spins in place and aligns with 3D gizmos).
  - Non-glow lighting now samples at the hologram's offset position; server edit/delete/recapture reach checks distance to the offset box too.
  - Guarded entity part creation/rendering with `try/catch` + failed-id cache so exotic modded entities cannot crash the client; passed real `partialTick` for smooth entity animation.
  - Pruned deleted holograms from the client `BlockEntity` cache; cleared stale BE NBT when switching blocks in the picker; expanded hologram bounds to cover stacked parts.
  - Enforced server-side caps (`effects <= 4`, `parts <= 4`, `data <= 64 KB`), required op permissions on `/foxstweaks hologram tp` (and owner/op on `edit`), and teleported to the offset box center.

## 1.38.0

- **Hologram editor & renderer overhaul**:
  - **3D viewport controls**: right-click drag (or left-click drag empty viewport) turns the player camera while the editor is open; 3D Move (`G`), Rotate (`R`), and Scale (`S`) gizmos project over the hologram with `Shift` for free precision and `Ctrl+Z` undo.
  - **Origin offset**: holograms can now move freely off their anchor block (`offsetX/Y/Z`, ±16 blocks) via the 3D Move gizmo or the `Move` tab (`Zero` button / right-click resets to 0). Picking, outline, frustum culling, appear radius and particles all follow the offset.
  - **Entity & particle pickers**: the left panel now has **`Block` | `Entity` | `Partcl`** mode tabs with search, spawn-egg icons for entities, and double-click / `+ Add` to add parts.
  - **Working draggable scrollbar**: click track to jump, drag thumb to scroll, or scroll wheel over the track across all three pickers.
  - **Per-part & per-effect fine controls**: selecting a part on `Parts` exposes inline `X / Y / Z / Size / Yaw` controls; selecting an effect on `FX` exposes `Strength` plus **Tint color presets** (9 colours with swatch) or **Speed (Hz)** for animated effects.
  - **Fixed half-rendering / missing modded blocks (Ad Astra, BER + ModelData)**:
    - `EntityBlock`s picked fresh from the picker now instantiate a default client-side `BlockEntity` even with empty NBT so blocks with both a model and a BER (Ad Astra Oxygen Distributor, Gravity Normalizer, Energizer, etc.) draw both halves, and `RenderShape.INVISIBLE` `EntityBlock`s (flags, sliding doors, banners, beds) appear in the block picker.
    - Client-side hologram block entities now tick properly, pass `BlockEntity#getModelData()` to `renderSingleBlock`, invalidate cache on blockstate property changes, and guard modded BER/ticker calls against crashes.
    - Wand placement now preserves the clicked block's blockstate properties.
  - **Generic `getUpdateTag` capture & BE data controls**: server captures `BlockEntity#getUpdateTag` alongside `saveWithoutMetadata` and replays `handleUpdateTag` client-side, reproducing client visual state (including powered **AE2 Drives** and cell models) with no per-mod shims. `Share` tab now has `Re-capture BE data` and `Clear BE data`.
  - *(Note: the 1.37.0 release notes still said "no block entity" in one bullet; holograms do carry captured block entity data client-side without adding a block entity to the world.)*

## 1.37.0

- Added **holograms**: the craftable *Hologram Wand* projects a block into the world as decoration.
  - Right-click a block to project a hologram of it on the face you touched and open the editor; right-click an existing hologram to edit it; sneak + right-click it to remove it.
  - Show only by design: no collision, no light, no block entity, no tick, nothing to break. A hologram is one saved row and one model draw per frame while it is on screen.
  - The editor lists the block's own blockstate properties as clickable rows (`state: online`, `type: block`, `facing: north`, ...), so any block's variants are reachable - including **AE2's controller**, whose animated lights are an animated texture on its normal model and whose `offline`/`online`/`conflicted` states are two enum properties. No AE2-specific code.
  - Per-hologram scale, yaw/pitch/roll, spin speed and axis, hover height and period, glow, and render distance.
  - The editor is **two small panels on the screen edges** (block grid + blockstate properties on the left, values on the right under `Look`/`Move`/`FX`/`Share` tabs) with the middle left clear, so you can see the hologram while you edit it. Every value takes the **mouse wheel**, with a `Step x1/x2/x5/x10` multiplier, and `Share > Preview in front` draws a copy a few blocks ahead for when the real one is behind you.
  - **Copy/paste**: `Share > Copy settings` keeps a hologram's block, states, transform, effects and range; `Paste settings` applies it to the one you have open, `Paste as new` drops a copy in front of you, and **sneak + right-click a block** with the wand pastes one there directly. The clipboard is per-session.
  - **FX tab**: stack up to four effect layers - `Tint` (vertex-colour multiply, default cyan), `Flicker` (hides frames, like a failing projector), `Tremor` (rotation jitter), `Wobble` (slow scale breathing), `Jump` (mistimed vertical snap). Wheel changes a layer's strength, right-click removes it.
  - **Walk-in reveal**: `Appear radius` (0 = always on) grows the hologram in when a player comes within range and out again when they leave, with a 0.6 s ease. Client-side, so every player sees their own approach.
  - **Parts tab**: one hologram can hold a block **and** an entity **and** particles at the same time. Each part has fractional offsets (0.25-block nudges), its own scale and facing, and inherits the parent's transform, effects and appear radius - so a flickering display flickers as one object instead of three. Entity parts are real entities that are never added to the level (no AI, no ticking, no collisions); particles spawn client-side at 10/s per part. A base of `minecraft:air` gives an entity-only hologram.
  - **Batching: measured and rejected.** 48 identical blocks ~120 us/frame; 48 distinct models ~160-188 us - the cost is vertex emission, not model lookup, so state batching cannot help. What did help is **frustum culling**: 48 holograms behind you now cost ~2 us.
  - **Block entities**: chests, signs, beds, banners, shulker boxes and modded machines with status lights render only through a block entity renderer, so the hologram now carries the block's own data. Pointing the wand at a real block copies it (`saveWithoutMetadata`, capped at 64 KB): a chest hologram keeps its contents and open state, a sign its text. The instance is created client-side, never added to the level, and ticked by hand so animation runs.
  - Server config: `hologramsEnabled`, `hologramsMaxPerDimension`, `hologramsMaxRenderDistance`. Client config: `hologramRenderCap`.
  - Admin: `/foxstweaks hologram add|remove|list|edit|tp`.
  - **Perf** (dev check, rig, 48 holograms all in view): 132 us/frame of CPU plain, 135 us with four effect layers each, 4 us after removal - ~2.7 us per visible hologram, effects inside the noise.
  - Dev check: `build.bat runHologramCheck` (game dir `run-hologram/`; put AE2 + GuideME in `mods/` to cover `ae2:controller`). Report, screenshots and the perf numbers land in `run-hologram/`.
  - **Not yet**: block entity renderers (chests, signs, AE2 drive LEDs) draw nothing - only blocks with a real model are pickable; entities and particles are the next phase.

## 1.36.1

- The settings screen is now **grouped into sections** instead of one long list: common (Relics, World, Apotheosis, Nearby Storage, Performance, Mod Integrations, Misc) and server (Overworld Copy Portals, Performance, Mob & Chunk Loader), each opened from its own row. **Settings written by an older version fall back to their defaults once**, because every key moved under its section in the toml; set anything you had changed again.
- The **Tab performance cards are now placeable**: `perfOverlayPlacement` keeps `flank` (Server left of the player list, Client right) or pins the pair to any edge/corner (`topLeft` … `bottomRight`), `perfOverlayOffsetX`/`perfOverlayOffsetY` nudge them, and `perfOverlayServerCard`/`perfOverlayClientCard` hide either card.
  - **In game**: bind *Move Performance Overlay* (unbound by default) — pressed while Tab is up it cycles the presets on the spot; pressed otherwise it opens a drag-to-place screen (drag it, or arrow-key it, then Done saves). A pinned placement also shows `Move: <key>` under the cards.
- Dev check: `build.bat runConfigCheck` (game dir `run-config/`) asserts the sections and that every section and key has a real label, then screenshots the screen. `runServer` also catches a broken config spec headlessly - a `defineInList` with an immutable list crashes config creation, because NeoForge tests a missing key with `null`.
- The **Mob & Chunk Loader GUI** now does the Apotheosis tier too: a `Tier:` button cycles `off` → `haven` → … → `pinnacle` → `follows <owner>`, and the line under it shows what it is on. It reads `Tier: needs Apotheosis` and stays disabled when Apotheosis isn't installed. The tier button writes the same anchor data `/foxstweaks anchor tier` does.
- Added `Name: shown/hidden` to the loader GUI: hides the floating `Mob & Chunk Loader [NxN]` label without touching the anchor itself. Persists on the dummy.
- The GUI payloads grew those fields, so the channel went to version "2"; a client still on v1 keeps working, it just can't open this GUI (payloads stay optional).
- Fixed an update from the GUI being dropped entirely when its tier string could not be validated (no Apotheosis installed, or a tier this build doesn't know): the anchor now keeps its existing tier and still applies the status/radius/name changes.

## 1.36.0

- Added **Apotheosis world tier for the Mob & Chunk Loader** (`spawnAnchorsApotheosisTier`, default on):
  - An anchor remembers the player who placed it and hands Apotheosis a stand-in "player" at the spawn, so mobs spawning around a loaded farm are judged against the owner's world tier instead of nobody's. Bosses (invaders), elites and tier augments now happen with the owner thousands of blocks away or offline; while the owner is online their *live* tier is used.
  - A real player within `spawnAnchorsTierPlayerRange` (128 blocks) always keeps their own tier.
  - `/foxstweaks anchor tier <name> <haven|frontier|ascent|summit|pinnacle|owner|off>` pins a tier or goes back to following the owner; `anchor list` shows each anchor's tier. Anchors placed before this update carry no tier until one is set.
  - Three `require = 0` hooks into Apotheosis (`finalizeMobSpawns`, `delayedEliteMobs`, `SurfaceType#skyOrSameVerticalSlice`). An Apotheosis update that moves them makes the anchor stop carrying a tier rather than break the game.
  - **Tells you when that happens**: on server start the mod checks that every hook target still exists and logs a warning naming what moved, and every operator gets that warning once in chat on join. A healthy build logs one info line instead. Silent failure was the worst part of `require = 0`.
  - Dev check: `build.bat runAnchorTierCheck` (game dir `run-anchor-tier/`, needs Apotheosis + ApothicAttributes + Placebo in `mods/`). `-PtierOff` switches the path off to prove the assertions can fail; `-PfakeBreak` makes the startup probe report a broken hook to prove the warning renders.

## 1.35.0

- Added **In-World FPS Hotspot Highlighter** (Observable-style for client render time):
  - Automatically starts/stops alongside `/sparkc profiler` (toggle: `fpsHighlighterSparkHook`, default on) or run standalone via `/foxstweaks fps [seconds|stop|clear]`.
  - Times `BlockEntityRenderDispatcher#render` and `EntityRenderDispatcher#render` with zero overhead when inactive.
  - Highlights the heaviest BlockEntities and Entities in-world with through-wall heat-colored boxes (green → yellow → orange → red), floating `µs/frame` labels, a compact HUD badge, and a ranked Top-8 chat summary with coordinates.

## 1.34.5

- Added `disableFloraLuckParticles` (default on, server-side): stops Kaleidoscope Flora (`PlayerEvents#coronationMotes`) from orbiting yellow dust particles around any player or entity with the vanilla Luck effect.

## 1.34.4

- Fixed `/foxstweaks debug particles` and client-side relic particle suppression missing particles: `ClientLevel` overrides `addParticle` without calling `Level#addParticle`. Moved both to a new `ParticleEngineMixin` hooking `ParticleEngine#createParticle` and `ParticleEngine#add`, catching every client-side particle (including S2C packets and direct `ParticleEngine#add` calls).

## 1.34.3

- Fixed `ScrollShelfHandlerMixin` failing to apply at runtime (`@Shadow field this$0` descriptor mismatch on `ScrollShelfBlockEntity$1`), which left Scroll Shelf's O(N²) `getAvailableScrolls()` uncached. Also skips cache invalidation on simulated `insertItem`/`extractItem` calls.

## 1.34.2

- Renamed the Spawn Anchor item/GUI/nametag to **Mob & Chunk Loader** with clearer multi-line item tooltips and GUI subtitle explaining what it does (force-loads chunks, random ticks Dreadful Dirt/crops, activates spawners, prevents mob despawning).
- Added client-only `/foxstweaks debug particles [seconds]` command: logs the exact particle ID, calling class/method, and visible active MobEffects for particles spawned within 3 blocks of the player (printed to chat + `latest.log`).

## 1.34.1

- Scroll Shelf performance fix: caches `ScrollShelfBlockEntity`'s available-scrolls list until the shelf mutates. Previously `getStackInSlot(i)` rebuilt the full list on every slot lookup, making Logistics Networks / pipe stacked insertions O(N²) (300ms–1.25s server stalls, ~70% of server tick in a spark profile). Toggle: `scrollShelfCache` (default on). Server side.
- Performance overlay: moved JMX CPU sampling (`CpuSampler`) onto a 1 Hz background daemon thread so Windows PDH queries never stall the server or client tick thread (dropped from ~4.75% to 0%).

## 1.34.0

- Spawn Anchor: craftable armor-stand dummy (`foxstweaks:spawn_anchor` — Eye of Ender, 2 Gold Ingots, Armor Stand, 3 Obsidian) that force-loads chunks around it, runs random ticks (Dreadful/Delightful Dirt, crops), activates vanilla & Apotheosis spawners, allows natural mob spawns, and prevents mob despawning — with no fake-player side effects (doesn't block sleeping, quests, or Tab list).
- Right-click a placed Spawn Anchor dummy to open its GUI: live chunk-grid preview, ON/OFF toggle, `-`/`+` chunk radius (`1..spawnAnchorsMaxRadius`), and Pick Up button (or Sneak + Left-click anytime).
- Op commands (`/foxstweaks anchor add <name> [radius] | remove <name> | list | tp <name>`) and server config (`spawnAnchorsEnabled`, `spawnAnchorsMaxRadius`). Persists across restarts.
- Dev check: `build.bat runAnchorCheck` (game dir `run-anchor/`).

## 1.33.0

- Relics: added a native **Show relic particles** toggle to the **Relic Options** tab (right under *Show visual effects for flawless relics*). Turning it off suppresses particles spawned by that relic while worn (`curioTick`, client and server, across Relics, Reliquified Artifacts, MoreRelics, and any Curios relic addon) without affecting its abilities or stats. Stored on the relic item; optional network channel. Toggle: `relicParticleToggle` (default on).

## 1.32.0

- Tab performance overlay: holding Tab shows two live performance cards flanking the player list — **Server** on the left (TPS for 5s/10s/1m/5m/15m, tick duration sparkline + min/med/p95/max ms, CPU, heap & 1m GC pauses, loaded chunks/entities, and top 4 active dimensions with proportional bars) and **Client** on the right (FPS + 1% low, live frame-time sparkline + percentiles, CPU/GPU, heap & 1m GC, ping, view distance & client entities). Automatically falls back below the Tab list when the screen is too narrow to flank, and shows only the Client card on servers without Fox's Tweaks. Zero network traffic while Tab is closed (optional channel).
- Optional compact pinned mini-HUD toggled via the new "Toggle Performance Mini-HUD" key (Controls, unbound by default).
- Client/common toggles: `perfTabOverlay` (default on), `perfMiniHud` (default off). Server toggles (`serverconfig/foxstweaks-server.toml`): `perfOverlayEnabled` (default on), `perfOverlayOpOnly` (default off).
- Dev check: `build.bat runPerfShot` (game dir `run-perf/`).

## 1.31.3

- Fixed a client crash (`IllegalStateException: Pose stack not empty`) when breaking Farmer's Delight Canvas Rugs (or any block whose breaking overlay is cancelled early by a mixin) alongside Block Manipulator. Client side.

## 1.31.2

- Removed Drag Move (added in 1.31.0, fixed in 1.31.1). It is gone entirely: no keys, no settings, no client code. Everything else is as in 1.30.0. Update to drop it.

## 1.30.0

- Search boxes in AE2 terminals now suggest from what the network holds: items in stock first, then items it can auto-craft, then every name in the game. "Did you mean" also corrects to network items first. Toggle: `searchAssistContext`. Client side.
- Fixed a crash (`NullPointerException ... "cached" is null`) when typing a 4+ letter word with no close match in a search box.

## 1.29.1

- Search boxes: after a search prefix, only that kind of thing completes: `@` mod ids, `#` tag paths, `$` a tooltip word (Tab accepts). A misspelled `@mod` id still gets a "Did you mean". Other prefixes (`%`, `^`, `&`) are left as typed. Client side.

## 1.29.0

- Search boxes: `@mod` and `#tag` words now autocomplete too (Tab accepts): `@ae` finishes to the mod id, `#ingo` to a tag path, and a misspelled mod id gets a "Did you mean" fix. EMI, JEI and AE2 all use `@` for mod, `#` for tag and `$` for tooltip text; `$` words are left as typed. Client side.

## 1.28.0

- Search boxes: every search box (EMI, JEI, AE2 terminals, Refined Storage, creative inventory and any other whose label or class says search/filter/find) now shows a grey autocomplete of item, mob, effect and mod names (Tab accepts), and a "Did you mean" line for misspelled words (Tab accepts). With autocorrect on, the box's listener also gets the corrected text, so "diamnod" still finds diamonds. Client side. Toggles: `searchAssist`, `searchAssistAutocorrect`; `searchAssistExtraBoxes` / `searchAssistSkipBoxes` add or exclude boxes by class name.

## 1.27.0

- Relics: auto-level can now watch several abilities on one relic. Left-click the star to mark or unmark an ability; right-click or Shift-click it to switch the mode. "In order" (default) finishes the first marked ability before the next. "Round robin" gives each marked ability one upgrade in turn, so upgrade points and experience are shared evenly. Auto rank-up now waits until every marked ability is done. Relics you had marked before keep their one ability. Both client and server need this version (the auto-level packet changed). Toggles unchanged: `relicAutoLevel`, `relicAutoLevelMinXp`, `relicAutoRankup`.

## 1.26.1

- Hats: stops its Fresh Animations compatibility from throwing thousands of `NoSuchFieldException`s per frame while rendering models with a head (chests, mobs, players). It looked up a model part's name by reflection each draw, and a missing field is an exception every time, even without Fresh Animations. Each lookup is now remembered, misses included. In an ATM10 spark profile that exception cost was around 8-13% of the render thread. Client side, needs a restart. Toggle: `hatsFieldLookupCache`.

## 1.26.0

- Overworld copy: the portal frame, instant teleport, flat surface and dye settings are now per-world server settings (`<world>/serverconfig/foxstweaks-server.toml`), so the server's values apply and clients can't diverge. They start at their defaults: set the frame again if you changed it. `overworldCopy` (on/off) stays in `config/foxstweaks-common.toml`.
- Overworld copy: the default portal frame is now stone bricks (was crying obsidian).
- New command `/foxstweaks portal frame [set|add|remove|reset] <block>` changes the frame on a running server and saves it (op level 2).
- New command `/foxstweaks portal regenerate [cancel]` (op level 4) queues a regeneration of the overworld copy for the next server start. Refused while a player is in the copy. Same seed, so the terrain comes back and everything built there is gone.

## 1.25.2

- Relics: a relic's tooltip now says "Right-click to research" while right-click open is on and works (inventory screens, empty cursor). The matching key is now called "Open Relic Research" in Controls.

## 1.25.1

- Shrink: "Toggle Shrink" now finds a mob hidden in grass, flowers or other blocks you can walk through. A shrunk mob standing in grass couldn't be grown back with the key; the key hit the grass and changed your own size instead. Walls still block it.

## 1.25.0

- Shrink: the Shrinking Device gets its own Curios slot, and the "Toggle Shrink" key now also uses it from there. Not to be confused with Compact Machines' Personal Shrinking Device, which has its own slot and doesn't change your size.
- Shrink: "Toggle Shrink" now shrinks or unshrinks the mob or player you're looking at (within reach), or yourself when you aren't looking at one. Same power cost as using the device on them.
- Shrink: Shift + "Toggle Shrink" opens Shrink's own device menu to set the scale, wherever the device is (Curios slot or inventory, not just the main hand). Shrink's menu now also reads and saves that device instead of whatever is in your main hand.

## 1.24.0

- Shrink: new "Toggle Shrink" key (Controls, unbound by default) shrinks or unshrinks you with a Shrinking Device from anywhere in your inventory, same power cost and scale as sneak-using it. Needs Fox's Tweaks on the server. Toggle: `shrinkHotkey`.
- Settings screen: Fox's Tweaks now has an in-game settings screen, from the Mods list "Config" button or the new "Open Fox's Tweaks Settings" key (unbound by default).
- Dev check: `build.bat runShrinkCheck` (game dir `run-shrink/`).

## 1.23.2

- Kaleidoscope Grilling: no longer rebuilds its skewer recipe list for every item drawn. Rooms full of drawers, item frames or shelves lost 6-13% of frame time to it. Results are kept until datapacks reload or the server sends new skewer recipes. Toggle: `grillingSkewerCache`.
- Dev check: `build.bat runGrillingCheck` (game dir `run-grilling/`).

## 1.23.1

- Overworld copy: now generates with its own private copy of the vanilla overworld noise settings, density functions and noises (`foxstweaks:vanilla_overworld`), so a datapack that replaces `minecraft:overworld` (ReTerraForged and similar) no longer changes the copy.
- Overworld copy portals under shader packs: the portal texture is now vanilla purple with a low red channel. Packs like Complementary read the raw texture and ignore the block tint, so the portal came out solid white. Dye colours show without shaders; shader packs that ignore tint show every portal purple.

## 1.23.0

- Toggle enchantments: any enchantment on any equipped item can be switched off and back on at its exact level (Silk Touch vs Fortune, and so on). Switching off really removes it; a red X line shows where it was in the item tooltip. Curses are not toggleable (`enchantToggleBlacklist`). Re-enabling is refused while an incompatible enchantment is active. Toggle: `enchantToggle` (on by default).
- New one-key toggle screen replaces the affix overlay: the item's own tooltip look, clickable. Slot strip (head, chest, legs, feet, main hand, offhand) on top, enchantments two per line, affixes one per line with their real descriptions, gem sockets shown read-only. Sizes itself to the item; very long items scroll the affix block. Also opens over the inventory and any container screen. `key.foxstweaks.toggle_affixes` is the only key (unbound by default).
- Disabled affix and enchantment lines now show a drawn red X instead of the "❌" emoji, which the default font could not render.
- Dev check: `build.bat runToggleShot` (game dir `run-toggle/`).

## 1.22.0

- Overworld copy: a second, default overworld (`foxstweaks:overworld_copy`, vanilla noise settings, overworld dimension type and standard biomes) for packs whose main overworld uses a custom world type, so everything vanilla and other mods do to a normal overworld still generates somewhere. Reached by a portal: a frame of the configured block (default crying obsidian), lit with flint and steel or a fire charge, with the same size rules as a Nether portal (2-21 wide, 3-21 tall, corners optional). The portal leads to the other overworld at the same coordinates and back. Uses vanilla portal blocks and a vanilla frame block, so the mod stays optional on clients. Toggle: `overworldCopy` (on by default). Frame blocks or `#tags`: `overworldCopyPortalFrame`.
- Overworld copy: right-click a portal with a dye to colour it (`overworldCopyPortalDye`); needs the mod on the client to be seen, others see purple. Teleport is instant by default (`overworldCopyInstantTeleport`).
- Overworld copy: a portal built on arrival goes on the surface, on the flattest ground within 32 blocks, not in a cave. Optional `overworldCopyFlatSurface` (off by default) also levels a ~9x9 pad of surface around it with the biome's own surface block; terrain, caves and everything else are left as generated.
- Overworld copy: vanilla Nether travel ignores these portals when looking for a portal to arrive at.
- Dev check: `build.bat runPortalShot` (game dir `run-portal/`, no extra mods).

## 1.21.0

- Relics: right-click a relic in any inventory (empty cursor) to open its description screen at once, no more holding the research key. There is also an "Open Relic Description" key under Controls (unbound by default). Toggle: `relicRightClickOpen`.
- Relics: auto-level. A new star toggle under the upgrade / reroll / reset buttons on an ability's screen marks the ability that relic levels up by itself whenever you have the experience and upgrade points, costing exactly what a manual upgrade costs. Works on relics in your inventory and Curios slots; needs this mod on the server. Toggles: `relicAutoLevel`, `relicAutoLevelMinXp` (experience points always left over, default 0).
- Relics: auto rank-up. A relic with an auto-level ability ranks up once it is at max level and that ability can take no more upgrades. Ranking up resets ability levels and unspent points, as in Relics itself. Toggle: `relicAutoRankup`.
- Relics: abilities that are researched and high enough level are unlocked automatically, without the five card clicks. Applies to every carried relic. Toggle: `relicAutoUnlock`.

## 1.20.2

- Fixed: FTB Library's sidebar buttons (ours and FTB's own) did nothing on Accessories' default screen, and their tooltips drew an empty box. owo-lib's UI layer swallowed the mouse release FTB clicks on, and clipped the tooltip text. Both are worked around now; other screens are unaffected.

## 1.20.1

- Fixed: the stale mixin guard switched off Accessories' compat-layer config mixin, so Accessories failed to load ("No endec available for class ...SlotIdRedirect") and took dependent mods with it. The guard took a call into endec (a library owo-lib bundles) for a missing owo-lib internal. It now only treats a class as the patched mod's own when the first three package segments match, and checks every class loader before calling one missing.

## 1.20.0

- EMI Slim is now part of Fox's Tweaks: EMI shares one item list per tag across its recipes and keeps
  identical item data once, for several hundred MB less memory on big packs. Remove the separate
  `emislim` jar. Toggles: `emiShareTagLists`, `emiInternPatches` (replace the old
  `-Demislim.shareTags` / `-Demislim.internPatches` switches; apply on the next EMI reload).

## 1.19.0

- TACZ: gun, attachment and ammo models draw faster. Invisible zero-area sides are dropped when a
  model loads (about a quarter of the default gun pack's quads), and drawing no longer allocates per
  frame. Looks identical. Replaces the performance patch in our TACZ fork, so upstream TACZ can be
  used. Toggle: `taczFastModelRender` (F3+T to apply).

## 1.18.1

- Author is now watdafawx (was mtop); Java packages moved from dev.mtop to dev.watdafawx. No gameplay changes.

## 1.18.0

- Inventory Profiles Next: IPN's editor and settings buttons can now sit in FTB Library's sidebar,
  next to the FTB icons, instead of floating over each screen. Shift/Ctrl/Alt+click the editor button
  to toggle IPN for the current screen or container. Toggle: `ipnSidebarButtons`.
- Fixed a possible error when a screen opened before the config had loaded.
- Earlier 1.1x additions: search box for Iris shader settings (1.17.0), EMI "+" fills Sophisticated
  Backpacks upgrade recipes (1.16.0), Modern Chickens no longer fills structure chests before Lootr
  (1.15.0), and four performance patches found with spark (1.14.0).
