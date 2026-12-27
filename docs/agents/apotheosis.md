# Apotheosis integration

Scope: affix panel, enchant/affix toggles, rarity patches, gun damage. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### The affix tooltip panel

`client/AffixTooltipHandler` hooks `RenderTooltipEvent.Pre` and reproduces vanilla's own
measurement from `GuiGraphics#renderTooltipInternal` — including the `-2` height quirk when there is
exactly one component — then calls the very positioner the game is about to use. This yields the
finished tooltip's exact geometry so the panel can sit flush against its edge.

NeoForge 1.21.1 has **no** `RenderTooltipEvent.Post`; only `Pre`, `Color` and `GatherComponents`
exist, and none of the others know the final position. Do not go looking for one.

`fit` tries the panel at the full GUI scale first, then one screen pixel per GUI pixel smaller each time (steps of
`1 / guiScale` keep the font sharp) until it is shorter than the screen and clear of the main tooltip. If no size is
clear, the biggest that fits covers part of the tooltip; past the smallest size lines are cut and counted. A scaled
panel is drawn from (0, 0) under a scaled pose because the vanilla positioner clamps in unscaled pixels (`pushed`).

Two traps:

- **Re-entrancy.** Rendering a tooltip fires the same event again. The `rendering` flag is what stops
  the first hover recursing until the stack overflows. Do not remove it.
- **Use `AttributeUtil.applyModifierTooltips`, not `addAttributeTooltips`.** The latter also posts
  `AddAttributeTooltipsEvent`, which is where Apotheosis injects its gem-socket marker line — that
  duplicates the socket rows the panel adds itself. The chosen path still posts
  `GatherSkippedAttributeTooltipsEvent`, so affix-granted attributes stay hidden in the attribute
  block and are described by the affix lines instead.

The panel deliberately mirrors Apotheosis' own ordering (name → affixes → durability → attributes →
sockets) and is built with Apotheosis' own helpers, so it stays in step if their formatting changes.
It also carries its own caption line (`foxstweaks.affix_panel.caption`) right under the name, because
the panel uses the same dark tooltip styling as the main tooltip and can end up beside or touching it
— without a caption there is nothing to tell them apart. `FRAME` in `AffixTooltipHandler` carries
extra slack beyond vanilla's own padding for the same reason: `mainWidth`/`mainHeight` only measure
the plain content box, and a rarity-tier item's decorative Apotheosis border is drawn outside it, so
the plain-box geometry alone can still let that border visually touch the panel.

### Toggling enchantments and affixes (`enchant/`, `client/ToggleScreen`)

`key.foxstweaks.toggle_affixes` (unbound by default; the pack's only new key) opens `ToggleScreen`: the
item's own tooltip look (vanilla tooltip box via `TooltipRenderUtil`) made clickable. Top to bottom: a
strip of the six equipment slots (HEAD..FEET, MAINHAND, OFFHAND, each with an amber count of switched-off
entries), the item name, enchantments two per line, affixes one per line, gem sockets (read-only), a hint.
The box sizes itself to its content; when the item is taller than the screen only the affix block scrolls
(mouse wheel). The key also works with any container screen open (`ToggleKeyHandler#onScreenKey`): the
box opens over it, the parent dims behind, and closing returns to it (`ToggleScreen.parent`).

Rows come from data, never from reading tooltip text back: `EnchantToggle.list` and, for affixes,
`client/compat/ApothicRows` (label = `ApothicTooltip#tooltipBody`, the same live description the tooltip
shows). `ApothicRows` is the only door from the screen into Apotheosis (also `gems()`); it is only reached
after `ModList.isLoaded("apotheosis")`.

**Enchantments** (`enchant/EnchantToggle`): disabling really removes the enchantment from the item's
enchantment component (`EnchantmentHelper.updateEnchantments`) - a cosmetic flag would do nothing for
effects that run in vanilla or other mods - and stores id + level in `FoxsTweaksComponents.DISABLED_ENCHANTS`
so re-enabling restores the exact level. Re-enabling is refused when
`EnchantmentHelper.isEnchantmentCompatible` fails against the live set (Silk Touch + Fortune); the screen
shows that row locked with a red reason. `Config.ENCHANT_TOGGLE_BLACKLIST` (default: curses) is never toggleable.
Gated by `enchantToggle`.

**Affixes** (`compat/ApothicAffixToggle`): most affixes are Apotheosis' own behaviour and never pass through
this mod, so the only way to stop one is to remove it from Apotheosis' `ItemAffixes` component
(`Apoth.Components.AFFIXES`) via the public `ItemAffixes.Builder`/`AffixHelper.setAffixes` API, no mixin.
The removed id and level go in `FoxsTweaksComponents.DISABLED_AFFIXES` (our component, no Apotheosis type) so
re-enabling restores the level instead of re-rolling. Gated by `affixToggleGui`.

**Network**: one payload for both, `ToggleEntryPayload(slot, affix, id, enable)`, registered by
`ToggleNetwork` on an optional registrar (version "3"). The server acts on `player.getItemBySlot(slot)`;
the enchant branch needs `enchantToggle`, the affix branch needs `affixToggleGui` and Apotheosis loaded.
The screen also changes the client stack immediately so the row flips this frame.

**Tooltips**: a disabled entry is invisible once removed, so the normal item tooltip would hide it.
`EnchantTooltip` (enchants) and `AffixTooltipHandler` -> `ApothicTooltip#insertDisabledLines` (affixes,
`RenderTooltipEvent.GatherComponents`, priority `LOWEST`) put a red X line back where the entry used to be.
For affixes that means building the tooltip of a copy with the disabled affixes restored (the "ghost",
cached on `ItemStack.hashItemAndComponents`) and inserting after the nearest line above that also exists in
the real tooltip. The X and check are bitmap glyphs in the `foxstweaks:icons` font
(`ToggleIcons`; PUA U+E000 / U+E001): the default font has no emoji. The icon component must be an unstyled
root with siblings, otherwise appended text inherits the icon font and renders as boxes.

`AffixInstance#getName(true)` is the plain name ("Infernal"); `getName(false)` is the possessive fragment
Apotheosis stitches into the item title ("of Great Fortune"). Never match tooltip text against either - the
title contains them. Skip index 0 (the title) when matching ghost lines.

**Dev check**: `build.bat runToggleShot` (game dir `run-toggle/`; put Apotheosis, ApothicAttributes and
Placebo in `run-toggle/mods` to cover affixes and gems). It builds a flat creative world, an endgame sword, an
offhand pickaxe and a helmet, clicks real rows and tabs, checks the result on the server, screenshots GUI
scales 2-4 and the over-inventory case, and writes `run-toggle/foxstweaks-toggle-check.txt`.
`ToggleScreen.forcedMouse`, `reveal`, `centerOfRow` and `centerOfTab` exist only for it (a real cursor cannot
be moved on an unfocused window).

### Recovering the hovered item on a broken screen

`AffixTooltipHandler#recoverHoveredStack` falls back to the generic `AbstractContainerScreen`
`hoveredSlot` field (widened by the access transformer) when `RenderTooltipEvent.Pre#getItemStack()`
comes back empty. This works around Curios' `CuriosScreen#renderTooltip`, which calls the
`GuiGraphics#renderTooltip` overload that takes no `ItemStack` instead of the one vanilla's own
`AbstractContainerScreen` uses — see [TheIllusiveC4/Curios#536](https://github.com/TheIllusiveC4/Curios/issues/536)
under [Known upstream bugs](../../AGENTS.md#known-upstream-bugs-not-ours--do-not-fix-them-here) below.

It reads a vanilla field rather than a Curios type, so it fixes any screen with the same bug and adds
no reference to Curios at all — no optional-dependency concerns here, unlike the Relics integration.
It is gated behind `Config.CURIOS_TOOLTIP_WORKAROUND` (`curiosTooltipWorkaround`, default on) so it
can be turned off once Curios ships [#625](https://github.com/TheIllusiveC4/Curios/pull/625) rather
than the two fixes interacting. It also only ever restores **our own** panel — Apotheosis' own
tooltip content reads the same broken event from Apotheosis' own code, which this cannot reach.

### Rarity compat patches (`apotheosis/RarityPatcher`)

An Apotheosis affix exists only at rarities it lists a value for. Mods that add rarities (Apothic
Ascension: 13 above Mythic; Ancient Reforging and Ragnarok: one `ancient` each) are therefore invisible
to every affix pack written before them. `RarityPatcher` fixes the JSON in memory:

- **Ragnarok -> Ancient Reforging.** Wherever `apotheosis_modern_ragnarok:ancient` appears as a rarity
  (map key or list entry) in an affix, `ancientreforging:ancient` is added with a copy of the same
  value. Without this, a gun reforged at the Ancient Reforging table matches no affix at all. Other
  AR-companion packs (`apothic_compats`, `wolfsancientiron`) ship separate `.../ancient/` affix files
  instead; copying in place was chosen here because it needs no extra files and cannot double weights.
- **Any pack -> Apothic Ascension.** Ascension hand-tunes only the vanilla affixes and deliberately
  does no "automatic foreign json mutation" (its own `apothic_ascension-compatibility.json`). For every
  other rarity map keyed at `apotheosis:mythic` (or Ragnarok's `ancient`, if present) we extrapolate
  13 new entries. `CURVE` is the fraction of the way from the top tier to Ascension's endpoint - it was
  read back out of Ascension's own data and is identical across its affixes. The endpoint multipliers
  are Ascension's *median* per attribute operation; they are heuristics, not Ascension's numbers, and
  the per-key rules (cooldowns shrink, durations grow, amplifiers/levels add, proportions cap at 95%)
  are ours. Unrecognised value shapes are copied unscaled, which still makes the affix available.

It runs from `mixin/DynamicRegistryMixin`, a `HEAD` injection on Placebo's
`DynamicRegistry#apply(Map, ResourceManager, ProfilerFiller)`: that is the one point where a
registry's JSON is fully merged (every mod's and datapack's files) but not yet decoded, and Placebo
offers no event there. The config is `required: false` and the target
only exists with Placebo, so a pack without it is unaffected.

Both patches are on by default (`ascensionCompat`, `ragnarokAncientReforging`). They change server
data only, which Placebo syncs to clients, so clients do not need this mod.

Not handled, deliberately: `rarity_override` files for third-party categories (Ascension's default
rarity rules apply there instead of the pack's own per-tier counts), boss stats (Ascension has its own
fallback), and `sort_index` collisions - Ascension `legendary`, Ancient Reforging `ancient` and
Ragnarok `ancient` all sit at 800.

### Ancient Reforging tier for any affix pack (`ancientReforgingCompat`)

`RarityPatcher#extend` adds two things from an affix's top tier: Ascension's 13 rarities and, separately,
`ancientreforging:ancient`. The latter sits at sort index 800, level with Ascension `legendary`, so it gets
`CURVE[0]`. It is skipped when the affix already lists it (Ragnarok's, via the alias). Found through a real
failure: Apothic Point Blank affixes stop at `apotheosis:mythic`, and the server log showed
`Failed to execute AffixLootRule (no affixes available) ...ancientreforging:ancient... apothic_pointblank:gun`.

A range with `min == max` and no step (Apothic PB's `{min: 3, max: 3}`) is one level; scaling widens it, and
`scaleRange` must then set the step to exactly the new width or Placebo rejects the affix (`Failed to
interpolate step function bounds`). Scaled ranges are only safe if `(max-min)/step` is whole to ~1e-4.

**Regression check** (no test framework here): run `RarityPatcher.alias` + `extend` over every
`*/affixes/*.json` in every jar of a server's `mods/` and apply Placebo's rule to each range. On the TNP pack
that was 1054 affixes, 447 patched, 0 invalid ranges. Worth redoing when the scaling code changes.

### Gun damage scaling (`apotheosis/GunDamageHandler`)

A gun's damage is fixed by its gun pack (TACZ) or its own base stat (Point Blank) and never grows with
rarity; Ascension's mobs are tuned for melee gear. `GunDamageHandler` multiplies
`LivingIncomingDamageEvent` amounts when the source is a player and either:

- the damage type is in `tacz:bullets` (TACZ's bullets plus Ragnarok's fire/ice) or Ragnarok's
  `bugfix/armor_piercing_parts` (TACZ splits one hit into normal + armor-ignoring events; miss the
  second and half the hit is unscaled - the tag also holds a mob type, hence the player check); or
- Point Blank is loaded, the target isn't the shooter, and the shooter's main hand holds a `GunItem`.
  Point Blank doesn't tag its damage type - `HurtingItem#hurtEntity` deals plain
  `player.damageSources().playerAttack(player)` - so it is recognised the same way Apothic-PB's own
  `GunDamageHandler` does it (verified by reading that mod's source): gate on the main-hand item, and
  exclude the shooter as target so an explosive launcher's self-splash isn't scaled as if it were a hit
  landed on someone else. The Point Blank type is confined to `pointblank/compat/PointBlankGunLookup`.

The multiplier uses the *held* stack's Ascension rarity and `RarityPatcher.CURVE`, so 1x below Legendary
and `gunDamageMaxMultiplier` at Apotheotic. The Apotheosis type is confined to `compat/ApothicRarityLookup`.
The default max (20x) is a guess, not measured against Ascension's mobs. It never touches anything a
tooltip reads - only the amount at the moment `LivingIncomingDamageEvent` fires.
