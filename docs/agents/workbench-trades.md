# Data Workbench: Trades tab

Scope: `client/datawb/Trade*`, `datawb/feature/Trade*`, `client/TradeNames`, `client/dev/TradesCheck`. The tab plugs
into the workbench ([data-workbench.md](data-workbench.md)) as feature id `trades`.

- **Trades are not data in 1.21.1.** NeoForge rebuilds `VillagerTrades.TRADES` / `WANDERING_TRADER_TRADES` from its
  vanilla snapshot on every server data load (`/reload` included) and posts `VillagerTradesEvent` /
  `WandererTradesEvent`; `TradeApply` edits the lists there at `LOWEST`. A save rewrites the one table in place, so
  nothing needs a reload. Villagers that already rolled offers keep them.
- **Changes live in `config/foxstweaks-trades.json`** (all worlds), differences only. Removing an entry, or the file,
  restores the original. An unreadable file applies nothing and is never overwritten.
- **A built-in or modded trade is named by its content** (`TradeKeys`: class plus field values), not by list index.
  When the content changes, the saved change matches nothing and is shown as "Not found"; it never hits a neighbour.
  A listing with no fields (a bare lambda) is keyed by the offer it gives with a `null` trader and fixed seed; if it
  needs the trader, identical-class ones are told apart only by order (`#2`, `#3`).
- **Offers are samples** (`TradeSampler`, 8 seeds, a never-spawned villager in the player's biome). Editing a random
  offer freezes the shown sample. Listings holding a structure `TagKey` (explorer maps) are never sampled, because
  rolling one searches the world; they can be turned off or removed only. A modded map listing without such a field
  would still be sampled.
- **A price with components** asks for exactly those (`DataComponentPredicate`).
- The wandering trader picks its rare offer by index, so an emptied rare table gets a no-offer placeholder.
- The **Trade Rebalance** experiment uses its own tables, which are not edited (the tab warns).

Dev check: `gradlew runTradesCheck` (game dir `run-trades/`, no extra mods, on rig) writes
`run-trades/foxstweaks-trades-check.txt` and `screenshots/trades-*.png`.
