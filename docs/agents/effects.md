# Effects

Scope: `client/effects/*`, `client/FoxConfigSection`, `client/compat/{EffectsJeiPlugin,EffectsEmiPlugin,EffectsJeed,FtbMinimapArea}`,
`client/dev/EffectsCheck*`. Split out of [AGENTS.md](../../AGENTS.md), which holds the rules every change follows. Read that first.

Replaces vanilla's effect list on inventory screens and its HUD icons. Client only: it reads the player's own effects, so it
works on any server. Call it "Effects", never "Auras". Off switch: `effectsEnabled` in the client config (section `effects`).

- **What an effect is** (`EffectTracker`, no Minecraft types, fed once a tick): the client gets a new `MobEffectInstance` per
  packet, so a new object whose time jumped up is a top-up. Two top-ups before it ran out = `KEPT` (a ring segment). No refresh for
  one interval plus 50-100 ticks = `COUNTDOWN` again. Up to 50 ticks long and not repeated = `DOT`, shown at least 30 ticks, and
  it moves nothing. The server repeats every effect's time each 600 ticks (`isSync`), which is not a top-up. Harmful effects
  never enter the ring. `order` is given once per session, so a returning effect takes its old place.
- **Hooks:** the vanilla HUD layer is **wrapped** (`RegisterGuiLayersEvent.wrapLayer`), not cancelled through
  `RenderGuiLayerEvent.Pre`: JourneyMap draws its minimap from that layer's Pre and Post, so cancelling takes the minimap away.
  Ours is its own layer above, because map mods shift the vanilla one. The inventory list is `RenderInventoryMobEffects`, cancelled.
- **Panel** (`EffectsPanel`): drawn in `ContainerScreenEvent.Render.Foreground`, clicked through `ScreenEvent` at HIGH; there are
  no widgets. `layout` is the one source of positions, for drawing, clicks, JEI and EMI. It hangs from the nearest screen or window edge
  (`effectsPanelAnchorX/Y` plus an offset), which is how it survives resizes. `effectsPanelColumns` 0 = automatic.
  Manual width keeps the whole columns plus `effectsPanelExtra` GUI pixels (zero for old saves). Tiles are centred,
  cards fill the width. Moving or resizing above or below the inventory snaps a near match to its left edge and width.
- **Looks** (`EffectsLook` + eight `Look*` classes, enum `ClientConfig.EffectsStyle`): `effectsHudLook` and `effectsPanelLook` are separate,
  default Medallion, picked in `EffectsLookScreen` (live preview from `EffectsSample`; hovering previews, a click sets). A look only draws: what is a countdown, where things hang and
  what a click does is the same for all. On the HUD, offsets count from the screen edge (`Hud.x/y`), so a look never asks which side it is on;
  `Hud.put` both reports the covered place and glides. Two shapes are shared: `rows` (cards, bars, soft, text) and `coins` (medallion, vials,
  honeycomb, frames; name shown for the first 3.5 s of a countdown). In the panel a look gives a 22 px `tile`, a `row` and its `rowHeight`.
  Round shapes are painted pixel by pixel through `Pixels.paint`, one quad per run of equal colour. **A new look** = enum value, class, entry in
  `EffectsLook.ALL`, lang `foxstweaks.effects.look.<name>` and `.tip`; the picker and the dev check pick it up from the enum.
- **HUD** (`EffectsHud`): placed by one square (the look's `size()`), which hangs from one of nine screen points. AUTO is top right, left of the
  minimap (`MinimapArea`: JourneyMap and Xaero by reflection, FTB Chunks by its config), top left if the position cannot be read.
- **Pins and filters** are client config. `EffectFilter` holds one set for the HUD and one for the panel: a snooze list (back
  once it is really ending, `staysHidden`), a never list and an infinite-effects switch. Harmful effects ignore them all.
  `showAll` (unbound key `effects_show_all`, not saved) lifts everything. The panel stays up while any effect exists, so its
  cog is reachable when all are filtered. UI: right-click / Ctrl+right-click in the panel, `EffectsFilterScreen` under the cog.
- **Other mods:** icons and text go through `IClientMobEffectExtensions`. JEI's own effect handler is disabled for the whole session, so
  `EffectsJeiPlugin` also reports the vanilla list's area while the feature is off. EMI offers no such switch: it still keeps clear of
  the vanilla list's area as well as of our panel. Jeed: Shift+click or middle click opens its page, its recipe key works on the hovered icon. With EMI, Jeed's own click only finds effects
  that other effects give, so `EffectsJeedEmi` opens the page.

**Dev check:** `build.bat runEffectsCheck` (Iris + Sodium only), `runEffectsJeiCheck` (JEI + mezz_config, Jeed, JourneyMap, Iron's
Spellbooks), `runEffectsEmiCheck` (EMI, Jeed, FTB Chunks), `runEffectsXaeroCheck` (Xaero's Minimap). One script, game dirs `run-effects*/`,
on rig. Writes `foxstweaks-effects-check.txt`, screenshots (`look-<name>-{hud,corner,panel,narrow}` for each look), and film frames in `screenshots/film/` and `film-looks/`. Curios must be 9.5.1:
9.6.1 needs a newer NeoForge than the dev client.
