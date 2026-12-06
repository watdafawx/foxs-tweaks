# Enchanting Infuser × Apothic Enchanting Compatibility Research (NeoForge 1.21.1)

## 10-Line Summary

1. **Recipe ownership:** "Infusion Enchanting" (`apothic_enchanting:infusion`) belongs solely to **Apothic Enchanting**, not Enchanting Infuser (which has no recipe system or JEI/EMI plugin).
2. **Existing Raven Table:** Apothic Enchanting `1.6.4` already ships the **Enchanting Table of the Raven** (`apothic_enchanting:raven_enchanting_table`) with draggable Eterna/Quanta/Arcana sliders and JEI recipe transfer — but Apotheosis gates its recipe behind late-game Perfect Royal Gem + God-Forged Pearls, and it is a separate block from the Infuser.
3. **`InfuserApothCompat` (`1.3.6`) is broken for infusions:** Its `InfuserContainerHandler` ticks every tick, computes **wrong** stats (0 base Quanta instead of 15, no `maxEterna` step-ladder, ignores `MAX_ETERNA` attribute), has **no stat sliders** (so recipes with `max_requirements` fail on maxed setups), and transmutes items **instantly for 0 XP and 0 lapis** with no button.
4. **License trap:** `InfuserApothCompat`'s `NeoForge-MC-1.21.1` branch switched from MIT to **DLB Non-Commercial License 1.0**, which forbids standalone re-uploads and forces copyleft non-commercial terms on forks — do not copy its code into MIT-licensed Fox's Tweaks.
5. **Mekanism compat jar:** `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` *is* CurseForge mod `mekanism-enchanting` (`1731521`, author `CireinCroinSea`, `mods.toml` author `OpenAI`, MIT, 5.7 KB): 2 mixins forcing `isEnchantable -> true` on `ItemAtomicDisassembler` and `ItemMekaTool` + 5 vanilla `#minecraft:enchantable/*` tags (including pointless `durability` on energy tools, and missing MekaSuit armor).
6. **Recipe viewer in ATM10:** Installed pack (`ATM10 8.5`, `neoforge-21.1.265`) runs **JEI `19.70.0.469`**, not EMI (though Fox's Tweaks compiles against both and EMI wraps JEI categories).
7. **Key architectural gift:** `InfuserBlockEntity` extends vanilla `EnchantingTableBlockEntity`, so NeoForge `AttachmentType` cleanly persists per-Infuser stat settings with zero NBT mixins.
8. **Recommended option:** **Option A** — build an optional, clean-room MIT integration inside **Fox's Tweaks** adding an Apothic **Infusion mode + Eterna/Quanta/Arcana sliders** (with server-side validation, Apothic XP/lapis costs, JEI catalyst + `+` transfer handler, and optional Mekanism tool enchantability) to **replace both `infuserapothcompat-1.3.6.jar` and `mekanism-enchanting-infuser-compat-1.0.0 (2).jar`**.
9. **Effort & fit:** Effort **M**, Risk **Low–Medium**; obeys every `foxs-tweaks/AGENTS.md` optional-dependency rule (`required: false` string-targeted mixins, `ModList.isLoaded` guards, `optional()` payloads, no new blocks/entities).
10. **Quick alternative:** If you only want free stat sliders for infusion (not inside the Infuser itself), **Option C** (a 5-line KubeJS recipe tweak making Apothic's existing Raven Table cheaper) solves it immediately.

---

## Verification Legend

- **[Verified: source]** — read directly from cloned upstream git source at the cited branch/commit and line numbers.
- **[Verified: jar/bytecode]** — extracted read-only from the installed ATM10 `.jar` and inspected via `javap` / JSON / `neoforge.mods.toml` / `hopper.json`.
- **[Inferred]** — reasoned from verified APIs/code, not yet executed in-game.

---

## 1. How Each Mod Models Enchanting

### 1.1 Enchanting Infuser (`Fuzss/enchantinginfuser`, branch `1.21.1` @ `ff39219`, installed `21.1.4`)

**Important clarification [Verified: source & jar]:** Enchanting Infuser defines **no** crafting or infusion recipe types and ships **no** JEI/EMI plugin. The "Infusion Enchanting" category shown in JEI/EMI (`apothic_enchanting:enchanting`) is entirely Apothic Enchanting's.

#### Block, BlockEntity, Menu, Screen Flow [Verified: source]
- **Blocks & types:** `ModRegistry.java:22-41` registers two blocks (`enchanting_infuser`, `advanced_enchanting_infuser`) using `InfuserBlock` with `InfuserType.NORMAL` / `InfuserType.ADVANCED`, sharing one `BlockEntityType<InfuserBlockEntity>` (`enchantinginfuser:enchanting_infuser`) and two `MenuType<InfuserMenu>` registrations (`infusing`, `advanced_infusing`).
- **BlockEntity (`InfuserBlockEntity.java:24-118`):**
  - `public class InfuserBlockEntity extends EnchantingTableBlockEntity implements WorldlyContainer, TickingBlockEntity, ListBackedContainer`.
  - Holds a 1-slot `NonNullList<ItemStack>` (`items`, size 1).
  - `canTakeItemThroughFace` (`InfuserBlockEntity.java:106-109`) only allows automated extraction when `index == 0 && (itemStack.isEnchanted() || itemStack.getItem() instanceof EnchantedBookItem)`.
- **Menu (`InfuserMenu.java:56-489`):**
  - **Slots:** Slot `0` (`ENCHANT_ITEM_SLOT`) wraps `enchantSlots` with `getMaxStackSize() { return 1; }` (`InfuserMenu.java:88-94`); followed by 4 armor slots, 36 player inventory slots, and offhand slot (`InfuserMenu.java:95-113`). **There is no lapis/fuel slot.**
  - **Synced state:** 3 `DataSlot`s (`enchantmentPower`, `enchantingCost`, `repairCost`, `InfuserMenu.java:60-70, 114-116`) + PuzzlesLib packets `ClientboundInfuserEnchantmentsMessage` (`Common/.../network/ClientboundInfuserEnchantmentsMessage.java:15-33`) and `ServerboundEnchantmentLevelMessage` (`Common/.../network/client/ServerboundEnchantmentLevelMessage.java:16-63`).
  - **Bookshelf scan (`InfuserMenu.java:178-191`, `InfuserBlock.java:65-73`):** On `slotsChanged`, iterates vanilla `EnchantingTableBlock.BOOKSHELF_OFFSETS`. `InfuserBlock.isValidBookShelf` accepts a shelf when `EnchantingBehavior.get().getEnchantmentPower(...) != 0.0F` and the intermediate block's collision shape `!= Shapes.block()`. Total power is `(int) Math.min(Math.max(0.0F, enchantingPower), maximumBookshelves * maxPowerScale)`, where `maxPowerScale` is the **maximum** `getEnchantmentPowerLimitScale` of any surrounding shelf (not Apothic's step-ladder).
  - **Item eligibility (`InfuserMenu.java:162-176`, `ModifiableItems.java:7-18`):** Checks `allowBooks` for `BOOK`/`ENCHANTED_BOOK`, otherwise `allowModifyingEnchantments.predicate.test(itemStack)` (`UNENCHANTED` = `ItemStack::isEnchantable`; `ALL` = `isEnchantable || (Item::isEnchantable && isEnchanted)`; `FULL_DURABILITY` = `!isDamaged && ALL`).
  - **Available enchantments (`ModEnchantmentHelper.java:24-40`):** Streams only the tag `infuserType.getAvailableEnchantments()` (`#enchantinginfuser:in_enchanting_infuser` / `#enchantinginfuser:in_advanced_enchanting_infuser`, both of which default solely to `#minecraft:in_enchanting_table` in `Common/src/generated/resources/data/enchantinginfuser/tags/enchantment/*.json`), filtering by `CommonAbstractions.INSTANCE.canApplyAtEnchantingTable(holder, stack)` (or `holder.value().canEnchant(stack)` when `allowAnvilEnchantments` is true).
  - **Power gating (`EnchantmentPowerHelper.java:18-184`):** Maps each enchantment level's power linearly between weighted `minPower` and `maxPower` of the item's enchantment pool (`getRelativePowerForLevel`, line 119-124), scaled to `powerLimit` minus a small `enchantmentValue` bonus; curses ×3, treasures ×2. **Known upstream bug (`EnchantmentPowerHelper.java:123`):** `Fraction.getFraction(powerForLevel - minPower, maxPower - minPower)` throws `ArithmeticException` when `maxPower == minPower` (e.g., an item with only 1 applicable enchantment).
  - **XP cost (`InfuserMenu.java:280-299, 336-358`, `EnchantmentCostHelper.java:17-88`):** Sums anvil costs scaled so applying the maximum compatible set of enchantments in `scalingNamespaces` costs `maximumCost * getMaximumCostMultiplier()`. Applying (`clickEnchantButton`, `InfuserMenu.java:249-290`) calls `player.giveExperienceLevels(-enchantingCost)` (or spawns `ExperienceOrb`s if removing enchantments produces negative cost).
- **Screen (`InfuserScreen.java:43-463`):** `220×185` container screen with `EditBox` search bar (`+67, +6`), `EnchantmentSelectionList` (`+30, +18`, `160×70`), `InfuserEnchantButton` (`+7, +44` or `+55`), optional `InfuserRepairButton` (`+7, +66`), and a bottom-right bookshelf `powerWidget` (`+196, +161`). **Known upstream quirk:** `refreshSearchResults()` is only called from `ClientboundInfuserEnchantmentsMessage`, not `init()`, so returning from a JEI screen empties the displayed list until reopened.

#### Extension Points [Verified: source]
- **`EnchantingBehavior` (`Common/.../world/item/enchantment/EnchantingBehavior.java:18-100`):** Global static singleton (`EnchantingBehavior.get()` / `set()`).
  - **Built-in Apotheosis support already exists** in `NeoForge/.../integration/apotheosis/ApotheosisEnchantingBehavior.java:16-62`, auto-installed in `EnchantingInfuserNeoForge.java:38-46` when `apothic_enchanting` is loaded and `apotheosis_integration = true`:
    - `getScalingNamespaces()` → `{"minecraft", "apothic_enchanting"}`
    - `getEnchantmentPowerLimit(...)` → `50` (note: Apothic's max Eterna is `100`, so Infuser reaches max power at 50 Eterna)
    - `getEnchantmentPower(...)` → `EnchantingStatRegistry.getEterna(state, level, pos)`
    - `getEnchantmentPowerLimitScale(...)` → `EnchantingStatRegistry.getMaxEterna(state, level, pos) / 15.0F`
    - `getMaximumCostMultiplier()` → `2.5F`
    - `getMaxLevel` / `getMinCost` / `getMaxCost` → `ApothicEnchanting.getEnchInfo(enchantment)`
- **Enchantment tags:** `#enchantinginfuser:in_enchanting_infuser`, `#enchantinginfuser:in_advanced_enchanting_infuser` (plus built-in optional datapack `treasure_enchantments`).
- **Config (`ServerConfig.java:9-76`):** Per-tier `normalInfuser` / `advancedInfuser` configs (`maximumBookshelves`, `allowModifyingEnchantments`, `allowBooks`, `allowRepairing`, `increaseAnvilRepairCost`, `allowAnvilEnchantments`, `costs`, `repair`) and `apotheosis_integration`.
- **Missing extension points:** No NeoForge/custom events, no recipe registry, no API hooks for custom modes, extra buttons, or Infusion recipes.

---

### 1.2 Apothic Enchanting (`Shadows-of-Fire/Apothic-Enchanting`, branch `1.21` @ `eebc552`, installed `1.6.4`)

Confirmed via jar inspection that `ApothicEnchanting-1.21.1-1.6.4.jar` contains **all** classes verified below, including `RavenEnchantingTableBlock`, `RavenEnchantmentMenu`, `RavenEnchantmentScreen`, `RavenTableStats`, `SetRavenStatsPayload`, and `RavenTransferHandler` **[Verified: jar/bytecode]**.

#### Stat Storage & Shelf Computation [Verified: source]
- **`EnchantingStatRegistry` (`table/EnchantingStatRegistry.java:32-179`):** Placebo `DynamicRegistry<BlockStats>` backed by datapack folder `enchanting_stats`. Maps `Block` → `Stats(float maxEterna, float eterna, float quanta, float arcana, int clues)` (line 125).
  - Public static getters: `getEterna`, `getMaxEterna`, `getQuanta`, `getArcana`, `getBonusClues` (`EnchantingStatRegistry.java:66-114`). If a block has no JSON stat entry, `getEterna` falls back to `state.getEnchantPowerBonus(level, pos) * 2` and the rest delegate to `((EnchantmentStatBlock) block)` (an interface mixed onto `Block` via `BlockMixin`, `api/EnchantmentStatBlock.java:27-132`).
- **`EnchantmentTableStats` (`table/EnchantmentTableStats.java:33-229`):**
  - Immutable record: `EnchantmentTableStats(float eterna, float quanta, float arcana, int clues, Set<Holder<Enchantment>> blacklist, boolean treasure, boolean stable)`. Clamps Eterna/Quanta/Arcana to `[0, 100]` and rounds to 2 decimals (`round`, lines 49-51, 64-66).
  - **`gatherStats(LevelReader, BlockPos)` (lines 106-156):** Scans `EnchantingTableBlock.BOOKSHELF_OFFSETS` where the intermediate block is in `#minecraft:enchantment_power_transmitter` (`canReadStatsFrom`, line 124).
  - **`Builder` (lines 161-227):** Starts with **base Quanta = `15F` and base Clues = `1`** (lines 173-176). Eterna uses a **step-ladder** sorted ascending by each block's `maxEterna`: `eterna = Math.min(max, eterna + sumForMax)` (lines 212-223). Also reads `getBlacklistedEnchantments`, `allowsTreasure`, and `providesStability` from `EnchantmentStatBlock`.
  - **Per-player Eterna cap (`EnchantmentTableStats.java:79-81`, `Ench.java:131`):** `stats.eterna(player)` returns `Math.min(this.eterna, (float) player.getAttributeValue(Ench.Attributes.MAX_ETERNA))`. `apothic_enchanting:max_eterna` defaults to `100.0` (range `0..100`, syncable) and is restricted by Apotheosis World Tiers.
- **BlockEntity attachments (`Ench.java:101-102`, `table/RavenTableStats.java:17-62`):** Apothic Enchanting does **not** create a custom `TableTileEntity` subclass; it attaches NeoForge `AttachmentType`s directly to vanilla `EnchantingTableBlockEntity`:
  - `EnchantmentTableItemHandler.TYPE` (persists the lapis/fuel slot)
  - `RavenTableStats.TYPE` (`Codec` of `int eterna, quanta, arcana` in `[0, 100]`, mutable in place)

#### Built-in Stat-Settable Table: "Enchanting Table of the Raven" [Verified: source & jar]
- **`RavenEnchantingTableBlock` (`table/RavenEnchantingTableBlock.java:23-70`):** Already exists in `ApothicEnchanting-1.21.1-1.6.4.jar`. Opens `RavenEnchantmentMenu` with `tile.getData(RavenTableStats.TYPE)`.
- **How it overrides shelf stats (`table/RavenEnchantmentMenu.java:46-78`):**
  - `gatherStats()` still calls `EnchantmentTableStats.gatherStats(world, pos)` for `clues`, `blacklist`, `treasure`, `stable`, then constructs a new `EnchantmentTableStats` substituting `this.ravenStats.eterna()`, `quanta()`, `arcana()` (lines 48-57).
  - `setPlayerStats(e, q, a)` (lines 67-78) validates server-side via `Mth.clamp(eterna, 0, (int) player.getAttributeValue(Ench.Attributes.MAX_ETERNA))` and `Mth.clamp(q/a, 0, 100)`, writes into the `RavenTableStats` attachment, and calls `this.slotsChanged(this.enchantSlots)`.
- **Client sliders (`table/RavenEnchantmentScreen.java:26-254`):** Extends `ApothEnchantmentScreen`, makes the 3 bars (`BAR_X=59, BAR_W=110`, Y=`75/85/95`) draggable with `4×7` handles from `apothic_enchanting:textures/gui/enchanting_table.png`, throttles network commits to 1 packet/tick via `SetRavenStatsPayload` (`payloads/SetRavenStatsPayload.java:21-73`), and flushes on mouse release.
- **JEI auto-fill (`compat/RavenTransferHandler.java:24-73`):** Implements `IRecipeTransferHandler<RavenEnchantmentMenu, InfusionRecipe>`: moves the input item AND sets the Raven sliders to `Mth.ceil(requirements.{eterna, quanta, arcana})` via `SetRavenStatsPayload`.
- **ATM10 crafting recipe [Verified: jar]:** `Apotheosis-1.21.1-8.9.0.jar` (`data/apotheosis/recipe/raven_enchanting_table.json`) crafts it from `apothic_enchanting:apothic_enchanting_table` + 1 Perfect Gem of the Royal Family (`apotheosis:overworld/royalty`, purity `perfect`) + 2 `apotheosis:god_fused_pearl` + 3 `#c:obsidians` (very late-game).

#### Infusion Recipes (`InfusionRecipe` & `KeepNBTInfusionRecipe`) [Verified: source & jar]
- **Recipe type & serializers (`Ench.java:98-99`, `table/infusion/InfusionRecipe.java:22-160`, `KeepNBTInfusionRecipe.java:13-63`):**
  - `RecipeType`: `Ench.RecipeTypes.INFUSION` (`apothic_enchanting:infusion`)
  - Serializers: `apothic_enchanting:infusion` (`InfusionRecipe.SERIALIZER`) and `apothic_enchanting:keep_nbt_infusion` (`KeepNBTInfusionRecipe.SERIALIZER`, copies input's `DataComponentPatch` onto result via `applyComponentsAndValidate`, e.g. `library` → `ender_library`).
  - JSON schema (`InfusionRecipe.java:93-98`): `result` (`ItemStack`), `input` (`Ingredient`, supports `neoforge:components` e.g. `occult_ender_lead.json`), `requirements` (`Stats`), optional `max_requirements` (`Stats`, default `NO_MAX = (-1, -1, -1, -1, -1)` meaning unbounded).
  - Real examples in `ApothicEnchanting-1.21.1-1.6.4.jar` (`data/apothic_enchanting/recipe/infusion/*.json`):
    - `budding_amethyst.json`: `amethyst_block` → `budding_amethyst`, req E=60 Q=30 A=50, **max Q=50**.
    - `ender_library.json` (`keep_nbt_infusion`): `library` → `ender_library`, req E=100 Q=45 A=100, **max E=100 Q=50 A=100**.
    - `infused_breath.json`: `dragon_breath` → 3× `infused_breath`, req E=80 Q=15 A=60, **max Q=30**.
    - `carrot.json`: `carrot` → `golden_carrot`, req E=20 Q=10 A=0, **max E=20 Q=30**.
    - `occult_ender_lead.json`: `ender_lead` (witch component) → `occult_ender_lead`, req E=75 Q=85 A=60, **max A=85**.
    - `xp_bottle_3.json`: `honey_bottle` → **32×** `experience_bottle`, req E=100 Q=25 A=25.
- **Matching (`InfusionRecipe.java:52-59, 120-134`):**
  - `matches(input, eterna, quanta, arcana)`: checks `max > -1 && stat > max` → false; then `input.test(input) && stat >= min` for all three stats.
  - `findMatch(level, input, eterna, quanta, arcana)`: streams all `Ench.RecipeTypes.INFUSION` recipes, **sorts by highest `requirements.eterna()` descending**, returns first matching recipe (so `xp_bottle_3` beats `xp_bottle_2`/`xp_bottle` at E=100).
  - `findItemMatch(level, stack)`: returns first recipe whose `input.test(stack)` is true (used to permit non-enchantable items in slot 0).
- **Table execution & exact cost (`table/ApothEnchantmentMenu.java:120-272`, `util/MiscUtil.java:60-66`):**
  - Infusion only occupies **slot 2** (`enchantSlot == 2`, `ApothEnchantmentMenu.java:266-270`), displaying fake enchantment `Ench.Enchantments.INFUSION`.
  - **Level requirement (`ApothEnchantmentMenu.java:205-209`):** `recipeLevel = Math.max((int) Math.ceil(infusionMatch.getRequirements().eterna()), 3)`; `costs[2] = Math.min(costs[2], recipeLevel)`.
  - **Gate (`ApothEnchantmentMenu.java:130-133`):** Requires `player.experienceLevel >= costs[2]` AND at least **3** `#c:enchanting_fuels` (lapis) in slot 1 (unless creative).
  - **Actual XP charged (`ApothEnchantmentMenu.java:142`, `MiscUtil.java:60-66`):** `EnchantmentUtils.chargeExperience(player, MiscUtil.getExpCostForSlot(level, 2))` — deducts `XP(L) + XP(L-1) + XP(L-2) - 1` experience **points** (i.e. 3 levels' worth of XP points at level `L`, matching vanilla enchanting's 3-level consumption rather than consuming all `L` levels).
  - **Commit (`ApothEnchantmentMenu.java:144-169`):** Replaces slot 0 with `match.assemble(toEnchant, eterna, quanta, arcana)`, shrinks lapis by 3, fires `Ench.Triggers.ENCHANTED` + `CriteriaTriggers.ENCHANTED_ITEM`, plays `ENCHANTMENT_TABLE_USE`.
- **JEI Integration (`compat/EnchJEIPlugin.java:33-105`, `compat/InfusionRecipeCategory.java:40-207`):** Registers category `InfusionRecipeCategory.TYPE` (`apothic_enchanting:enchanting`), catalysts (`ENCHANTING_TABLE`, `APOTHIC_ENCHANTING_TABLE`, `RAVEN_ENCHANTING_TABLE`), and `RavenTransferHandler`. Displays required level as `(int) stats.eterna()`, solid min bars and blended max-range bars (`InfusionRecipeCategory.java:106-137`). **No native EMI plugin** in `Apothic-Enchanting` (EMI bridges JEI plugins automatically when EMI is installed).

#### Public Apothic APIs Reusable Directly [Verified: source]
- `InfusionRecipe.findMatch(Level, ItemStack, float, float, float)` / `findItemMatch(Level, ItemStack)` / `assemble(...)` / `getRequirements()` / `getMaxRequirements()`
- `EnchantmentTableStats.gatherStats(LevelReader, BlockPos)` and `new EnchantmentTableStats(...)`
- `EnchantingStatRegistry.getEterna/getMaxEterna/getQuanta/getArcana/getBonusClues`
- `Ench.Attributes.MAX_ETERNA`, `Ench.RecipeTypes.INFUSION`, `Ench.Triggers.ENCHANTED`
- `MiscUtil.getExpCostForSlot(int level, int slot)` & Placebo's `EnchantmentUtils.chargeExperience(Player, int)`
- `InfusionRecipeCategory.TYPE` (JEI) and `ApothEnchantmentScreen.TEXTURES` (`apothic_enchanting:textures/gui/enchanting_table.png`)

---

## 2. Analysis of `InfuserApothCompat` (`08shiro80/InfuserApothCompat`)

- **Installed jar:** `infuserapothcompat-1.3.6.jar` (CurseForge project `1446225`, file `8980522`, author `Kasch_X`). Matches GitHub branch `NeoForge-MC-1.21.1` @ `b859afb` (2026-09-26) **[Verified: jar/bytecode & source]**. Note: its `neoforge.mods.toml` inside the `1.3.6` jar still declares `version = "1.3.5"`.
- **Maintenance:** Actively updated (1.3.4 → 1.3.6 in Sep 2026, plus a `NeoForge-MC-26.1.2` branch; 0 open issues, 0 stars via `gh api`).
- **License (CRITICAL):** GitHub API reports `MIT License` (from default branch `main` @ `3ff55e9`), **but** `NeoForge-MC-1.21.1`'s `LICENSE` file (`LICENSE:1-88`) and `neoforge.mods.toml` switched to **DLB Non-Commercial License Version 1.0 — 2026**: non-commercial only, no standalone re-upload, and any fork must carry the same DLB Non-Commercial terms (`LICENSE:43-46`). **Do not copy code from it into MIT-licensed Fox's Tweaks.**
- **1.21.1 compatibility:** Loads and runs on 1.21.1 with `EnchantingInfuser 21.1.4` and `ApothicEnchanting 1.6.4` (mixins use `defaultRequire: 0` and `@Pseudo` on helpers). Compiled against `ApothicEnchanting 1.5.0` (`gradle.properties:8`).

### What It Actually Does [Verified: source]
1. **Registry-wide enchantment scan (`mixin/ModEnchantmentHelperMixin.java:22-48`):** Injects at `RETURN` of `ModEnchantmentHelper.getEnchantmentsForItem`, scans all `Registries.ENCHANTMENT` holders and merges any passing `itemStack.isPrimaryItemFor(holder)` (bypassing Infuser's tag restriction so modded enchants like Soulbound/Reactive show up), gating `TREASURE` behind `TreasureShelfHelper.treasureShelfPresent` and `CURSE` behind config `allowCursedEnchantments`.
2. **Single-enchant crash fix (`mixin/EnchantmentPowerHelperMixin.java:12-23`):** Redirects `Fraction.getFraction(int, int)` in `getRelativePowerForLevel` to return `Fraction.ZERO` when `denominator == 0`.
3. **JEI screen-return fix (`mixin/client/InfuserScreenMixin.java:13-23`):** Calls `this.refreshSearchResults()` at `RETURN` of `InfuserScreen#init` so returning from JEI (`U`/`R`) does not blank the list.
4. **Jade tooltip (`compat/JadeInfuserPlugin.java:17-117`):** Displays Eterna / Quanta / Arcana on `InfuserBlock` in Jade.
5. **Minimal infusion hook (`mixin/InfuserMenuMixin.java:75-85`, `InfusionHelper.java:14-139`, `InfuserContainerHandler.java:19-100`):**
   - `InfuserMenuMixin#allowInfusionItems` forces `mayEnchantStack` → `true` when `InfusionHelper.findMatchingInfusion` finds a recipe.
   - `InfuserContainerHandler#onPlayerTick` (`PlayerTickEvent.Post`) reflects into `InfuserMenu.enchantSlots` & `levelAccess` every server tick; if slot 0 changed and `findMatchingInfusion` returns a match with `canInfuse()`, it immediately replaces slot 0 with `result.output().copy()` and plays `ENCHANTMENT_TABLE_USE`.

### Gaps & Bugs [Verified: source]
1. **No stat sliders or manual control:** Always reads physical surrounding shelves. On an endgame Infuser setup (e.g., high Eterna/Quanta/Arcana), any infusion recipe with `max_requirements` (`budding_amethyst`, `ender_library`, `infused_breath`, `carrot`, `occult_ender_lead`, `trident`, `extraction_tome`, `improved_scrap_tome`) **cannot match** without dismantling bookshelves.
2. **Broken stat math in both `InfusionHelper` and `JadeInfuserPlugin`:**
   - Starts Quanta at **`0.0F`** instead of Apothic's base **`15.0F`** (`InfusionHelper.java:72`, `JadeInfuserPlugin.java:50` vs `EnchantmentTableStats.java:174`).
   - Does **not** call `EnchantmentTableStats.gatherStats(...)`: sums raw `getEterna` without Apothic's step-ladder `maxEterna` caps (`InfusionHelper.java:78-82` clamps only at 100; `JadeInfuserPlugin.java:69-79` clamps at the single highest shelf `maxEterna`).
   - Ignores `player.getAttributeValue(Ench.Attributes.MAX_ETERNA)` (bypasses Apotheosis World Tiers).
3. **Free, instant, unconfirmed transmutation (`InfuserContainerHandler.java:79-94`):**
   - Charges **0 XP** and **0 lapis** — completely bypasses infusion costs.
   - No UI preview, no Infuse button, no confirmation, no `Ench.Triggers.ENCHANTED` or `CriteriaTriggers.ENCHANTED_ITEM`.
   - Any item that is both enchantable and an infusion input gets silently transmuted on tick before the player can enchant it.
4. **Multiplayer race & inconsistency in `TreasureShelfHelper.java:10-29`:**
   - Stores `treasureShelfPresent` in a single `public static boolean` mutated per menu call (not thread/player isolated); client-side `InfuserMenuMixin:51-66` scans an `8×4×8` box around the player for *any* infuser!
   - Checks `"treasure_shelf".equals(blockId.getPath())` instead of `EnchantmentStatBlock#allowsTreasure` and requires `isAir()` between blocks (inconsistent with `Shapes.block()` in `InfuserBlock`/`JadeInfuserPlugin`).
5. **No JEI/EMI catalyst or recipe transfer handler** for Infuser.
6. **Hard dependency on Jade (`[15.0.0,)`)** in `neoforge.mods.toml`, even though Jade is purely a client tooltip extra.
7. **Does not touch Mekanism tools.**

---

## 3. Mekanism Compat Jar & CurseForge `mekanism-enchanting`

### Exact Provenance & Contents [Verified: jar/bytecode & `hopper.json`]
- `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` (5,783 bytes) **is** the download from CurseForge project **`1731521`** ("Mekanism Enchanting", `https://www.curseforge.com/minecraft/mc-mods/mekanism-enchanting`, file `9087468`, CF author `CireinCroinSea`).
- **`META-INF/neoforge.mods.toml`:** `modId = "mekanism_enchanting_infuser_compat"`, `displayName = "Mekanism Enchanting Infuser Compat"`, `authors = "OpenAI"`, `license = "MIT"`, `version = "${file.jarVersion}"` (note: `MANIFEST.MF` omits `Implementation-Version`), no source URL. Hard-requires `mekanism [10.7.19,11)` and `enchantinginfuser [21.1.4,22)`.
- **Complete contents:**
  1. `ru.compat.mekanisminfusercompat.MekanismInfuserCompat` — empty `@Mod` stub.
  2. `ru.compat.mekanisminfusercompat.mixin.AtomicDisassemblerMixin` — `@Mixin(targets = "mekanism.common.item.gear.ItemAtomicDisassembler")` → `@Inject(method = "isEnchantable", at = @At("HEAD"), cancellable = true)` → `cir.setReturnValue(true)`.
  3. `ru.compat.mekanisminfusercompat.mixin.MekaToolMixin` — identical `@Inject` on `mekanism.common.item.gear.ItemMekaTool`.
  4. Five data tags (`data/minecraft/tags/item/enchantable/{durability,mining,mining_loot,vanishing,weapon}.json`) adding `mekanism:atomic_disassembler` and `mekanism:meka_tool`.

### Why It Works & Its Gaps [Verified: bytecode on `Mekanism-1.21.1-10.7.19.85.jar`]
- Both `ItemAtomicDisassembler` and `ItemMekaTool` explicitly override `isEnchantable(ItemStack)` to return `false` (`iconst_0; ireturn`), and their `isBookEnchantable`, `isPrimaryItemFor`, and `supportsEnchantment` overrides all gate on `this.isEnchantable(stack) && super.<method>(...)`. Flipping `isEnchantable` to `true` unlocks Infuser, Anvil books, and enchantment compatibility in one step.
- `ItemMekaTool#getEnchantmentLevel` takes `Math.max(moduleLevel, super.getEnchantmentLevel(stack, ench))` and `getAllEnchantments` merges module enchantments with item enchantments, so real enchantments on MekaTool are honored alongside modules.
- **Weaknesses of the jar:**
  - Adds `minecraft:enchantable/durability` (Unbreaking/Mending) to energy tools that have **no durability** (clutters the Infuser list with useless enchantments).
  - Omits **MekaSuit armor** (`ItemMekaSuitArmor` extends `ItemSpecialArmor`, whose `isEnchantable` returns `material.enchantmentValue() > 0 && maxStackSize == 1` — MekaSuit's armor material has 0 enchantability, so it stays unenchantable).
  - Leaves `getEnchantmentValue()` at `0` (works in Infuser, but Apothic/vanilla Enchanting Table requires `enchantmentValue > 0` in `ApothEnchantmentHelper.selectEnchantment:86`).
  - Hard-depends on both Mekanism and Enchanting Infuser with no config toggle.

### Replacement Options
1. **Absorb into Fox's Tweaks (Recommended, Effort S):** Add string-targeted optional mixins (`required: false`) on `ItemAtomicDisassembler` & `ItemMekaTool` (and optionally `ItemMekaSuitArmor` + `getEnchantmentValue` override) behind a `Config` boolean, plus optional datapack tags using `{"id": "mekanism:...", "required": false}` (dropping the useless `durability` tag). Zero extra jar, works cleanly whether Mekanism or Infuser is installed.
2. **KubeJS alone (Not viable):** KubeJS can add item tags, but **cannot** override hardcoded `isEnchantable() -> false` in Java; a mixin is required.

---

## 4. Concrete Options to Meet the Goal

### Option A (RECOMMENDED): Add Apothic Infusion Mode + Stat Sliders to Enchanting Infuser inside Fox's Tweaks

Replaces **both** `infuserapothcompat-1.3.6.jar` and `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` with a single clean-room MIT optional integration in `foxs-tweaks`.

#### Design Sketch
- **Persistent state (no NBT mixins):** Register a plain NeoForge `AttachmentType<InfuserApothState>` in `FoxsTweaks` (stores `boolean infusionMode, boolean manualStats, int eterna, int quanta, int arcana` — zero Apothic class imports!). Attached lazily to `InfuserBlockEntity` (which extends `EnchantingTableBlockEntity`, so `BlockEntity#getData` works out of the box).
- **Server-side logic (`compat/InfuserApothCompat` + `mixin/InfuserMenuApothMixin`, string-targeted on `fuzs.enchantinginfuser.world.inventory.InfuserMenu`):**
  - On menu open / `slotsChanged`: compute true shelf stats using `EnchantmentTableStats.gatherStats(level, pos)`.
  - Determine effective `(eterna, quanta, arcana)`:
    - Auto mode: `(stats.eterna(player), stats.quanta(), stats.arcana())`.
    - Manual mode: clamp slider values to `[0, maxEterna]` / `[0, maxQuanta]` / `[0, maxArcana]`, where caps are controlled by a `ServerConfig` enum:
      - `SHELF_CAPPED` (balanced default? or `PLAYER_CAPPED`): sliders can dial **down** anywhere from `0` up to surrounding shelf stats (and `player.getAttributeValue(Ench.Attributes.MAX_ETERNA)` for Eterna) — lets a maxed 100/100/100 room hit any bounded recipe without breaking shelves while preserving shelf progression.
      - `RAVEN_FREE` (Raven-Table style): Eterna capped only by `player.getAttributeValue(Ench.Attributes.MAX_ETERNA)`, Quanta/Arcana `0..100` freely.
  - Inject into `mayEnchantStack` (`HEAD`, cancellable): when `infusionMode` is active (or `InfusionRecipe.findItemMatch(level, stack) != null`), allow the item.
  - Run `InfusionRecipe.findMatch(level, stack, effEterna, effQuanta, effArcana)` server-side; sync mode, manual toggle, shelf caps, effective stats, matched output `ItemStack`, required level, and lapis requirement to client via an `optional()` S2C payload (`InfuserApothSyncPayload`).
  - **Custom `optional()` C2S payloads (`InfuserApothNetwork`):**
    1. `SetInfuserStatsPayload(int containerId, boolean infusionMode, boolean manualStats, int eterna, int quanta, int arcana)` — **server validates** `player.containerMenu.containerId == containerId`, `instanceof InfuserMenu`, `stillValid(player)`, clamps all 3 stats against server-computed caps + `MAX_ETERNA`, writes attachment + `blockEntity.setChanged()`, recalculates match, and syncs back.
    2. `RunInfuserInfusionPayload(int containerId)` — **server validates** everything fresh: re-runs `InfusionRecipe.findMatch` on server, computes exact Apothic level `L = Math.max((int) Math.ceil(recipe.getRequirements().eterna()), 3)`, checks `player.experienceLevel >= L` (unless creative), checks & consumes lapis (`infusionLapisCost`, default `3` `#c:enchanting_fuels` from player inventory — avoids mutating `InfuserMenu`'s slot indices!), charges XP via `EnchantmentUtils.chargeExperience(player, MiscUtil.getExpCostForSlot(L, 2))`, sets slot 0 to `match.assemble(...)` (handling `count > 1` cleanly — see Unknown #4), fires `Ench.Triggers.ENCHANTED` + `CriteriaTriggers.ENCHANTED_ITEM`, plays `ENCHANTMENT_TABLE_USE`.
  - **Clean-room QoL fixes (replacing `InfuserApothCompat` without copying its code):**
    - `EnchantmentPowerHelperMixin`: guard `maxPower - minPower == 0` → `Fraction.ZERO`.
    - `ModEnchantmentHelperMixin` (config-gated): optional registry-wide enchantment scan using proper `EnchantmentTableStats.gatherStats(level, pos).treasure()` (no static global boolean race!).
    - `InfuserScreenApothMixin`: call `refreshSearchResults()` on `init()` so JEI return keeps the list.
    - Optional Jade tooltip provider (if Jade loaded) delegating directly to Apothic's own `TooltipUtil.appendTableStats(mergedStats, tooltip::add)`.
    - Optional Mekanism mixins (`ItemAtomicDisassembler`, `ItemMekaTool`, optional `ItemMekaSuitArmor`) + `required: false` item tags replacing `mekanism-enchanting-infuser-compat`.
- **Client UI (`client/compat/InfuserApothScreen` + `mixin/InfuserScreenApothMixin` on `InfuserScreen`):**
  - Adds a compact mode toggle button ("Enchant" / "Infuse") on `InfuserScreen` (shown only when `apothic_enchanting` is loaded and server supports the optional channel).
  - In **Infusion mode**: hides/replaces the `EnchantmentSelectionList` area (`+30, +18`, `160×70`) with:
    - 3 draggable stat bars (Eterna / Quanta / Arcana) reusing `ApothEnchantmentScreen.TEXTURES` bar & handle sprites (same throttled-per-tick drag pattern as `RavenEnchantmentScreen`) + "Auto / Manual" toggle button + numeric labels (`E: 60/100`, `Q: 30%`, `A: 50%`).
    - Matched recipe preview slot (output `ItemStack` icon + name + hover tooltip, or "No matching infusion" hint showing the nearest recipe's required ranges for the inserted item!).
    - Dedicated **Infuse** button showing required level `L` + lapis count (green if affordable, red if missing XP/lapis).
- **JEI / EMI Display & Recipe Transfer:**
  - **JEI plugin** (`client/compat/InfuserJeiPlugin`, gated on `jei` + `enchantinginfuser` + `apothic_enchanting`):
    - `registerRecipeCatalysts`: registers `enchantinginfuser:enchanting_infuser` and `enchantinginfuser:advanced_enchanting_infuser` on `InfusionRecipeCategory.TYPE`.
    - `registerRecipeTransferHandlers`: registers `InfuserInfusionTransferHandler` for `InfuserMenu` + `InfusionRecipeCategory.TYPE` (exact analog of `RavenTransferHandler`): transfers the input item into slot 0 and sends `SetInfuserStatsPayload` switching to Infusion + Manual mode with `ceil(requirements.{eterna, quanta, arcana})`!
  - **EMI (optional):** EMI automatically bridges JEI categories and catalysts; an optional `EmiRecipeHandler<InfuserMenu>` can mirror the `+` transfer if EMI is installed.
- **Fox's Tweaks optional-dependency compliance:** **YES.** All target mixins use string `targets = "..."` in `foxstweaks.mixins.json` (`required: false`); all Apothic/Infuser/JEI types stay isolated in `compat/` and `client/compat/` behind `ModList.get().isLoaded(...)`; payloads use `.optional()`; zero blocks/entities added.
- **Effort:** **M** | **Risk:** **Low–Medium** (must remove `infuserapothcompat-1.3.6.jar` or guard against its `InfuserContainerHandler` firing first).

### Option B: Standalone "Infusion Altar" / Stat-Settable Table Block in Fox's Tweaks
- **Sketch:** Register a new block, block entity, `MenuType`, `AbstractContainerScreen`, model/texture/recipe, and JEI catalyst/transfer handler that wraps `InfusionRecipe.findMatch` / `assemble` with 3 stat sliders.
- **Why NOT recommended:**
  1. **Duplicates `apothic_enchanting:raven_enchanting_table`**, which is already installed in ATM10 (`ApothicEnchanting-1.21.1-1.6.4.jar`) and already has sliders, server validation, Jade tooltip, and JEI `+` transfer (`RavenTransferHandler`).
  2. Does **not** enable infusion on Enchanting Infuser (forces keeping two stations).
  3. Breaks Fox's Tweaks' no-new-blocks norm (`AGENTS.md:347`) for redundant content.
- **Effort:** **M–L** | **Risk:** **Low** (no mixins), **Poor fit** for the stated goal.

### Option C: Datapack / KubeJS-Only Approach
- **Sketch:** Add a KubeJS server script in `ATM10/kubejs/server_scripts/` replacing `apotheosis:raven_enchanting_table`'s expensive recipe with an earlier-game recipe, plus datapack enchantment tags for `#enchantinginfuser:in_enchanting_infuser`.
- **Limitations:** Cannot add Infusion recipes, stat sliders, or UI to Enchanting Infuser (no hooks/events exist), and cannot replace `mekanism-enchanting-infuser-compat` (Java `isEnchantable() -> false` needs a mixin).
- **Effort:** **S** | **Risk:** **Low** | **Does not meet the Infuser goal** (only shortcuts access to Apothic's own Raven Table).

### Option D: Extend `InfuserApothCompat` via Upstream PR
- **Sketch:** Fork `08shiro80/InfuserApothCompat` (`NeoForge-MC-1.21.1`), replace `InfuserContainerHandler` tick loop with proper networking, UI sliders, server validation, XP/lapis charging, and JEI transfer, then submit a PR.
- **Drawbacks:**
  1. **License:** `NeoForge-MC-1.21.1` is under **DLB Non-Commercial 1.0**, restricting redistribution and forcing any fork to remain under that license.
  2. Still requires rewriting almost all of its infusion code, fixing its static `TreasureShelfHelper` race, and removing its hard Jade dependency.
  3. Out of scope for replacing `mekanism-enchanting-infuser-compat`.
  4. Blocked on upstream maintainer review/releases.
- **Effort:** **M** | **Risk:** **Medium** | **Not recommended** given Fox's Tweaks already exists and is owned by the user.

### Recommendation

**Implement Option A inside Fox's Tweaks** (and remove `infuserapothcompat-1.3.6.jar` and `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` from the instance once verified on rig). It directly solves the user's problem inside the Infuser UI, fixes every bug in `InfuserApothCompat` with real server validation and authentic Apothic XP/lapis costs, adds JEI `+` transfer matching Raven Table UX, cleanly absorbs Mekanism tool enchantability under MIT, and needs zero new blocks.

### Unknowns to Verify In-Game on Rig
1. **Slot 0 max stack size (`1`) vs multi-item infusion outputs:** `InfuserMenu.java:91` overrides `Slot#getMaxStackSize()` to `1`, whereas `InfusionRecipe` outputs up to `32` items (`xp_bottle_3` = 32, `extraction_tome` = 4, `infused_breath` = 3). Need to test picking up / shift-clicking a count>1 result from slot 0 (or delivering overflow into player inventory / widening `getMaxStackSize` only for extraction).
2. **`InfuserScreen` layout & overlay clearance:** Verify mode button + 3 sliders + output preview inside the `160×70` list region at GUI scales 2–4 with JEI open on the right and Apotheosis tooltips active.
3. **Hopper/pipe extraction of non-enchanted infused items:** `InfuserBlockEntity#canTakeItemThroughFace` (`InfuserBlockEntity.java:108`) currently rejects extracting non-enchanted outputs (`infused_hellshelf`, `budding_amethyst`); verify whether manual-only UI extraction is sufficient or if a small mixin on `canTakeItemThroughFace` is wanted.
4. **Coexistence safety if `InfuserApothCompat` is still present:** Confirm whether Fox's Tweaks should disable its Infuser integration with a log warning when `ModList.isLoaded("infuserapothcompat")`, or cancel `InfuserContainerHandler` via MixinSquared.
5. **Special infusion recipe types:** Verify `KeepNBTInfusionRecipe` (`library` → `ender_library`) preserves stored enchantments and `neoforge:components` inputs (`occult_ender_lead` with trapped witch) transfer cleanly via JEI `+`.
6. **Mekanism tool enchantment behavior in-game:** Confirm Fortune/Silk Touch/Looting/Sharpness/Efficiency applied to `atomic_disassembler` and `meka_tool` work as expected in ATM10 (bytecode confirms `ItemMekaTool` takes `Math.max(module, enchant)`, and check whether user also wants MekaSuit armor included).
7. **EMI vs JEI:** Confirm if the user only uses JEI (as installed in ATM10) or also tests with EMI, before deciding whether to add a dedicated `EmiRecipeHandler` alongside the JEI plugin.
8. **Gradle `compileOnly` coordinates:** Verify `dev.shadowsoffire:ApothicEnchanting:1.21.1-1.6.4` (Shadows Maven, already configured in `foxs-tweaks/build.gradle:597`) and `curse.maven:enchanting-infuser-551151:7844709` + `curse.maven:puzzles-lib-495476:9331322` (CurseMaven, already configured in `build.gradle:631`) resolve cleanly.

---

## 5. Exact Version Facts (ATM10 Instance)

Verified from `G:\Games\Minecraft\Curse\Instances\All the Mods 10 - ATM10\mods`, `manifest.json`, `hopper.json`, and each jar's `META-INF/neoforge.mods.toml`:

| Component | Jar Filename | Mod ID | Version | CF Project / File ID | License | Loader / Key Dep Range |
|---|---|---|---|---|---|---|
| Modpack / Loader | `manifest.json` / `hopper.json` | ATM10 v8.5 | MC `1.21.1`, **NeoForge `21.1.265`** | `925200` / `9431424` | — | `foxs-tweaks` targets NeoForge `21.1.248` |
| Enchanting Infuser | `EnchantingInfuser-v21.1.4-1.21.1-NeoForge.jar` | `enchantinginfuser` | `21.1.4` | `551151` / `7844709` | MPL-2.0 | `neoforge [21.1.21,)`, `puzzleslib [21.1.38,)` |
| Puzzles Lib | `puzzleslib-v21.1.66-mc1.21.1+neoforge.jar` | `puzzleslib` | `21.1.66` | `495476` / `9331322` | MPL-2.0 | `neoforge [21.1.21,)` |
| Apothic Enchanting | `ApothicEnchanting-1.21.1-1.6.4.jar` | `apothic_enchanting` | `1.6.4` | `1063926` / `9095862` | MIT | `neoforge [21.1.187,)`, `placebo [9.9.0,)`, `apothic_attributes [2.4.0,)` |
| Apotheosis | `Apotheosis-1.21.1-8.9.0.jar` | `apotheosis` | `8.9.0` | `313970` / `8993983` | MIT (code) / ARR (assets) | `neoforge [21.1.235,)`, `apothic_enchanting [1.6.2,)`, `placebo [9.9.2,)` |
| Apothic Attributes | `ApothicAttributes-1.21.1-2.11.0.jar` | `apothic_attributes` | `2.11.0` | `898963` / `9006294` | MIT | `neoforge [21.1.235,)`, `placebo [9.9.0,)` |
| Placebo | `Placebo-1.21.1-9.9.4.jar` | `placebo` | `9.9.4` | `283644` / `9153039` | MIT | `neoforge [21.1.187,)` |
| Infuser Apoth Compat | `infuserapothcompat-1.3.6.jar` | `infuserapothcompat` | `1.3.6` (`mods.toml` says `1.3.5`) | `1446225` / `8980522` | **DLB Non-Commercial 1.0** | `apothic_enchanting [1.5.0,)`, `enchantinginfuser *`, **`jade [15.0.0,)`** |
| Mekanism Enchanting | `mekanism-enchanting-infuser-compat-1.0.0 (2).jar` | `mekanism_enchanting_infuser_compat` | `1.0.0` (`${file.jarVersion}` unexpanded) | `1731521` / `9087468` | MIT | `mekanism [10.7.19,11)`, `enchantinginfuser [21.1.4,22)` |
| Mekanism | `Mekanism-1.21.1-10.7.19.85.jar` | `mekanism` | `10.7.19.85` | — | MIT | NeoForge 1.21.1 |
| JEI | `jei-1.21.1-neoforge-19.70.0.469.jar` | `jei` | `19.70.0.469` | `238222` / `9393327` | MIT | (EMI is **not** installed in this ATM10 instance) |
| Jade | `Jade-1.21.1-NeoForge-15.10.6.jar` | `jade` | `15.10.6` | — | — | NeoForge 1.21.1 |
| Fox's Tweaks | `foxstweaks-1.99.1+neoforge-1.21.1.jar` | `foxstweaks` | `1.99.1` | — | MIT | `neoforge [21.1.0,)` |

### Mod Loader APIs Involved
- **NeoForge Data Attachments (`NeoForgeRegistries.Keys.ATTACHMENT_TYPES`, `AttachmentType<T>`):** Persisting per-`InfuserBlockEntity` slider/mode state without custom BE subclasses or NBT mixins.
- **NeoForge Networking (`RegisterPayloadHandlersEvent`, `PayloadRegistrar#optional()`):** Optional C2S/S2C custom packets preserving Fox's Tweaks' vanilla/optional-client compatibility invariant.
- **SpongePowered Mixin (0.8+, `required: false`, string `targets`):** Optional patching of `InfuserMenu`, `InfuserScreen`, `EnchantmentPowerHelper`, `ModEnchantmentHelper`, and Mekanism gear items.
- **JEI Common API (`mezz.jei.api.IModPlugin`, `IRecipeCatalystRegistration`, `IRecipeTransferHandler`):** Already in `foxs-tweaks/build.gradle:687` (`19.70.0.469`, exact match to ATM10).
- **NeoForge `Tags.Items.ENCHANTING_FUELS` & `DataComponents`:** Lapis fuel lookup and component preservation in `KeepNBTInfusionRecipe`.

---

## Sources & Commits Referenced

- `Fuzss/enchantinginfuser` (`https://github.com/Fuzss/enchantinginfuser`), branch `1.21.1` @ `ff3921953ce4cf1294e9cd502aca69adfe0c6e5b`
- `Shadows-of-Fire/Apothic-Enchanting` (`https://github.com/Shadows-of-Fire/Apothic-Enchanting`), branch `1.21` @ `eebc5529567c0576715a525919bb0e588029cef9`
- `08shiro80/InfuserApothCompat` (`https://github.com/08shiro80/InfuserApothCompat`), branch `NeoForge-MC-1.21.1` @ `b859afb9bb7c032ef523559c612ba703af6245bf` (and `main` @ `3ff55e98b022a035302be520d85c2ca3493aced3`)
- CurseForge `mekanism-enchanting`: `https://www.curseforge.com/minecraft/mc-mods/mekanism-enchanting` (project `1731521`, file `9087468`)
- Local ATM10 instance: `G:\Games\Minecraft\Curse\Instances\All the Mods 10 - ATM10\` (`mods/`, `manifest.json`, `hopper.json`)
- Fox's Tweaks repo: `X:\Dev\Minecraft\foxs-tweaks\` (`AGENTS.md`, `build.gradle`, `gradle.properties`, `src/main/resources/foxstweaks.mixins.json`, `src/main/java/dev/watdafawx/foxstweaks/FoxsTweaks.java`)
