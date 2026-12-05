- **ExtendedAE Plus super machines take the ExtendedAE machines' cards.** The Super Crystal Assembler and Super Circuit
  Cutter now accept every upgrade card the ExtendedAE Crystal Assembler / Circuit Cutter accept, with the same limits (read
  from AE2's upgrade registry at startup), e.g. InsaneAE's Turbo, Overclock, Hypersonic and Warp acceleration cards and AE2
  Overclocked's Capacity and Super Energy cards. AE2 Overclocked's Overclock and Parallel cards are left out by default:
  the super machines ignore them. New config keys under Mod Integrations: `superMachineCards` (on/off) and
  `superMachineCardsSkip` (cards not copied). A KubeJS script that already registers a card is respected (no duplicate
  tooltip lines), so such a script can be removed.
- **InsaneAE acceleration cards now speed up the super machines.** InsaneAE only ticks its own short list of machines
  faster; `insaneAeBoostClasses` (Mod Integrations, default: Super Crystal Assembler and Super Circuit Cutter) adds more.
  Measured over 200 ticks: Turbo about x8 per tick, Overclock x64, Hypersonic and Warp x256 (InsaneAE's
  `machineTickBurst` cap); in practice limited by how fast the 64-item output slot is emptied. Restart after editing the
  list.
