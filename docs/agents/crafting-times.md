# Crafting times (AE2)

Scope: `crafttime/*`, `client/crafttime/*`, `client/compat/CraftTimes*Plugin`, `dev/CraftTimesCheck`, `client/dev/CraftTimesShot`. Split out of
[AGENTS.md](../../AGENTS.md); read that first. Built against AE2 19.2.20. What the mods AE2 Crafting Time (MIT) and AE Crafting Tracker (LGPL) do,
as our own design: no code or art of either is in here.

## What it does
- On AE2's crafting plan and crafting status screens each item that is made has its time under it; a red "Stuck" instead if nothing moves. Below AE2's
  tooltip is why. A click on an item outlines its pattern providers in the world for a minute, Ctrl+Alt+click forgets its time.
- One line under the window (`CraftTimesBar`): the time for all of it, how long it took last time, and buttons that outline all working or all
  held up machines.
- Common config `integrations.craftingTimes`. Needs the mod on the server too; the payloads are optional.
- It only observes. Priorities and automatic suspending (the Tracker has them) were left out on purpose: they are the one part that changes AE2's
  state and could leave jobs suspended.

## Why it cannot crash the way those two did
AE2 Crafting Time (through AE2 Crafting Core) and AE Crafting Tracker both `@Redirect` `ICraftingProvider.isBusy()` in
`CraftingCpuLogic.executeCrafting` and both require it. Mixin allows one redirect per call; the second fails, and a failed required injection is
fatal even in a config that says `"required": false`. Packs with dozens of AE2 addons are full of such chances.
- **No mixins and no access transformer lines. Keep it that way.** A wish that needs one is not worth it.
- Server: an AE2 grid service (`GridServices.register`, AE2's own extension point), one `GridTimes` per network, ticked by AE2.
- It *looks* at the CPUs of `getCpus()` instead of hooking into them. AE2, AdvancedAE and NeoECO have no common type for more than
  `ICraftingCPU`, but the same public methods on their logic object; `CpuReader` looks them up by name once per class. A CPU without them, or one
  that throws, is left alone and shows nothing.
- Pattern providers are found as `ICraftingProvider` node services, so every addon's count.
- Client: screen events only, no widget of ours in AE2's screen. `CraftTimesCells` works out which box holds what from the menu's list, the scroll
  bar and the table's own numbers (private fields, read by reflection).
- Addons that put their own screen in AE2's place are read by name in `CraftTimesAddons`, guarded as `ADDONS`: NeoECO's plan
  (`ECOCraftConfirmScreen`, used once one of its hosts is in the network) and Applied Enhancements' plan (`AelisCraftConfirmScreen`, its list, not its
  tree). **NeoECO's status is no AE2 menu at all** but an LDLib one, for every CPU of a network with a NeoECO host: `EcoStatus` finds its panel, on the
  server the picked CPU, on the client the items. An unknown subclass of AE2's screens is taken for AE2's own.
- Times outside a job's items (`Hints`, `CraftTimesHints`), each only read and drawn over, nothing of theirs changed:
  - The list of CPUs (`CPUS`): `Hints.Cpus`, with the numbers the menu gives its CPUs (`cpuSerialMap`, private). AE2's status, AdvancedAE's copy of
    it (`QuantumComputerMenu`) and NeoECO's list. A job's sum is worked out at most once a second and within the time budget, however many look.
  - A terminal and ME Requester (`HINTS`): the client asks (`Hints.Ask`) for the craftable item under the mouse, or for the rows it shows, once
    a second; the server knows nothing of ME Requester. Which job is a row's own is told by its size, as two requesters can want the same item.
  - Their words are a box of ours below AE2's tooltip: AE2 draws the tooltips of its lists without the event that lets others add lines.
- `Guard`: every entry point runs through it. The first error of a part (`LinkageError` too) is logged and turns off that part, until the game
  restarts. Everything else goes on.

## How times are learned (`GridTimes`, `Learned`)
- Each look compares what is left of an item (`getAllItems` minus `getStored`: on its way + still to be sent) with the last look. So many fewer in
  so many ticks is a sample. A standstill counts for at most `Learned#stall`, so a jammed machine does not spoil the numbers; suspended or
  without power nothing counts.
- Per network and item, old samples fade. The network's id is saved with its provider nodes; the times are in
  `data/foxstweaks_crafting_times.dat`.
- **AE2 never marks a player's job as done** (`ICraftingLink#isDone` stays false, only a machine's jobs have a nexus), but always marks a
  cancelled one. So: job gone from its CPU and not cancelled = done. A CPU that vanished with its job still in it was unloaded.
- Big jobs are looked at less often, not at all while `getLastModifiedOnTick` stands still, and all networks share 1.5 ms per tick.
- Total (`GridTimes#total`): items that wait for each other one after the other, the rest side by side. Not a sum.
- Not learned: a job that starts and ends within one tick: AE2 is looked at once per tick. Not outlined: a provider that is nowhere in the world.

## Looks
Buttons on the line keep `MARGIN` from its edge, so that they stay off the frame's bevel as AE2's do. If the window is as tall as the screen the line is
at its left.
The times use AE2's own text colour (`PaletteColor.DEFAULT_TEXT_COLOR`), the line the Fox UI theme, so both follow the AE2 Darkmode resource pack.
World labels are drawn on the HUD at the projected position: in the world shader packs tint them.

## Checks
- `craftTimesCheck` (headless): learning, plan, every state, clicks, fluids, saving, `Guard`. `run-craft-times/mods`: AE2, GuideME, Iris, Sodium.
- `craftTimesTnpCheck`, `craftTimesAtmCheck`: the same beside the AE2 addons of TNP Limitless 8 and ATM10 (AE Crafting Tracker among them), on
  the packs' NeoForge 21.1.268 (`-Pneo_version`), also on AdvancedAE's quantum computer, on NeoECO's computation system (`dev/NeoEcoCpu` has NeoECO build it) and with Applied Flux power and Mekanism chemicals.
  `run-craft-times-tnp/mods`, `run-craft-times-atm/mods`: every jar of the pack that touches AE2's crafting, with what it needs, plus Iris and Sodium 0.8.13.
- `craftTimesShot` and `craftTimesTnpShot` (EMI) / `craftTimesAtmShot` (JEI, AE2 Darkmode) on rig: pictures, that each time is in the box AE2
  has the item in, that nothing is covered, the list of CPUs, a terminal, ME Requester's screen and AdvancedAE's own; beside the packs' mods also the screens of NeoECO and Applied Enhancements. Not covered: Ctrl+Alt+click with real keys (the check sends its packet).
