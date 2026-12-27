# FPS hotspots and Tab perf cards

Scope: client/perf/*, perf/*, PerfOverlay*. Split out of [AGENTS.md](../../AGENTS.md), which holds the
rules every change follows (optional dependencies, builds, rig). Read that first.

### FPS hotspots (`client/perf/FpsProfiler`, `FpsOverlayRenderer`, `FpsReportScreen`, `FpsActions`)

`/foxstweaks fps [seconds|stop|clear|report]` (or `/sparkc profiler`, via `SparkCommandHookMixin`) times every
`EntityRenderDispatcher#render` / `BlockEntityRenderDispatcher#render` (two mixins, one volatile read when off).
Data is per-instance `Hotspot`s plus per-type `Group`s; shares and "+FPS" need the whole-frame time, measured between
`RenderFrameEvent.Pre`s (gaps over 1 s ignored). Rules that are easy to break:

- **The local player and camera entity are never hotspots** (`playerMicros()` reports them): in first person only a shader
  pack's shadow pass draws them. Entities not in `mc.level` (`getEntity(id) != entity`) are dropped: GUI paper-dolls share ids.
- **Times are self time** (child stack per depth), so nested dispatcher calls are not counted twice.
- **Labels**: ranked, top 20 within 160 blocks, drawn on the HUD with a dark plate, one size at every GUI scale (in the world, shaders faded them into the sky). Not every box has a label by design. Labels are laid out in window space before drawing (`FpsOverlayRenderer#place`): a lower rank moves up at most 2 lines, else it is counted as "+n" on the label in its way. Labels outside the window do not count to the 20.
- **Chat buttons run client commands** (`/foxstweaks fps look|tp|show ...`, 1-based rank in `getInstances()`/`getGroups()`).
  The report screen opens a tick later (`pendingReport`) because the chat screen closes itself after a command.
- Teleport = real `/tp @s x y z facing ...` to a collision-free spot (`FpsActions.findSpot`), only when `hasPermissions(2)`.
- **Verified in game** (rig, `build.bat runFpsCheck`, `client/dev/FpsCheck`): scan, player excluded from hotspots, by-type groups, report screen at GUI scale 2 and 3, show type / item beam, `look` / `tp` / `show off` / `clear` through real client commands, ignore type. Labels checked under Complementary Unbound.

### Tab performance cards (`perf/PerfOverlayRenderer`, `client/PerfOverlayMover`, `client/PerfOverlayScreen`)

The Obsidian Glass performance overlay is drawn from `RenderGuiLayerEvent.Post(TAB_LIST)` and positioned by
`Config.perfOverlayPlacement`: `bottomCenter` (default) docks a compact horizontal Server | Client bar cleanly above
the hotbar/status bars so it never shifts when the Tab player list grows; `topCenter` docks horizontally at the top;
corner values (`topLeft`, `topRight`, `bottomLeft`, `bottomRight`) render a compact unified stacked card; `flank`
draws slim Server/Client wings beside the player list (falling back below it when too narrow). Holding `Shift` while
holding Tab expands a detail drawer with full 4-dimension bars and min/max/heap/GC breakdowns; when spiking or lagging,
the footer swaps to an automatic bottleneck callout. `perfOverlayGuiScale` (`0` = linked to game by default, `1`–`4` =
fixed) scales only the overlay and Mini-HUD via `GuiGraphics` pose scaling. `perfOverlayOffsetX/Y` nudge pinned
placements, and `perfOverlayServerCard`/`perfOverlayClientCard` hide either half.

Moving & scaling it in game: while holding Tab, `+` (`=` / Numpad `+`), `-` (Numpad `-`), and `0` (reset to Game)
adjust `perfOverlayGuiScale` on the spot and are blocked from all other keybinds via `mixin/PerfScaleKeyMixin`.
`key.foxstweaks.move_perf_overlay` (unbound) — pressed while the Tab overlay is up it cycles the seven presets and
writes them with `Config.setPerfOverlayPosition` (which also `SPEC.save()`s), and pressed anywhere else it opens
`PerfOverlayScreen`, where the scaled stand-in is dragged (or arrow-keyed, Shift = 1px), scaled with `-` / `Scale` / `+`
buttons or mouse wheel, and released; release snaps to the nearest edge/corner preset and stores the remainder as a
pixel offset. A pinned placement also draws a `Move <key>` chip under the block.

Minecraft hides and locks the cursor while no screen is open, which is why dragging happens in a screen rather
than on the HUD; there is no mouse position to drag with on the Tab overlay itself.

Dev check: `build.bat runConfigCheck` opens `PerfOverlayScreen`, drags the block, and asserts the config took the
new placement. The cards' own rendering is not covered — it needs a live world and a held Tab.
