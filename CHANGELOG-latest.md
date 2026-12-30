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

