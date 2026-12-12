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

