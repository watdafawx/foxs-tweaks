# Pending changelog: Enchanting Infuser x Apothic Enchanting (not yet in CHANGELOG.md)

- **Enchanting Infuser + Apothic Enchanting**: the Infuser can now do Apothic's infusion recipes (budding amethyst, infused shelves, tomes...). A mode button on the Infuser's screen switches to an Infuse panel with Eterna / Quanta / Arcana sliders in the Raven table's look. Drag them to the recipe's range (a coloured line under each bar shows it), check the preview and press Infuse. It costs the same XP as Apothic's table plus 3 lapis from your inventory (`infuserLapisCost`). The bookshelf button goes back to following the shelves.
  - The slider values are saved on the Infuser itself, so they survive leaving and restarting.
  - `infuserStatCap` (server): `FREE` (default) lets the sliders go anywhere from 0 to 100, like the Raven table (Eterna still capped by Max Eterna). `SHELVES` only lets you dial down from what the shelves give.
  - JEI and EMI list the Infuser for infusion recipes, and their "+" puts the input in the Infuser and sets the sliders to the recipe's minimums.
  - With Apothic, the Infuser also offers modded enchantments outside its tag (`infuserMoreEnchantments`). Treasure ones need a treasure shelf nearby, curses are off by default (`infuserCurses`).
  - Fixes the Infuser's empty enchantment list after coming back from a recipe viewer, and a divide-by-zero crash with enchantments that have no cost.
- **Mekanism**: the Atomic Disassembler and Meka-Tool can be enchanted (Infuser, anvil, table) again: `mekanismToolsEnchantable` (on).
- **Remove these jars** if your pack has them, Fox's Tweaks replaces both: `infuserapothcompat-1.3.6.jar` and `mekanism-enchanting-infuser-compat-1.0.0.jar`.
