# Logistics Networks UI

Scope: `lnet/*`, `client/lnet/*`, `client/dev/LnetCheck`. Rules every change follows: [AGENTS.md](../../AGENTS.md).

Logistics Networks is **All Rights Reserved**: compile against it and call it, never copy its code or art. Compiled
from CurseForge's maven (`logisticsnetworks_file` in `gradle.properties` = file id); its source is
github.com/Almana-mc/LogisticsNetworks, branch `1.21.1`.

- **How it routes:** channel numbers and names are network-wide. A sender on channel N feeds every receiver on channel N
  that shares a resource type (`LnetView.Node#linked`). Filters, priority and Server Rack links are not part of "linked".
- **Nothing of theirs is mixed into.** `LnetClient` draws over `NodeEditorScreen` / `ComputerScreen` with screen events;
  the flow picture is a GUI layer over them. In the world we draw nothing: the mod's `client/flow/WrenchFlowRenderer`
  already animates node-to-node flow while the wrench is held. `ClientConfig.LNET_FOXS_UI` leaves only the toggle button.
- **Optional:** `LnetView` and `LnetNetwork` name no type of theirs; `LnetServer`, `LnetClient` and the check do, and are
  reached only when the mod is loaded.
- **Internal API used** (recheck on update): `NetworkRegistry`, `LogisticsNetwork#getChannelName/getNodeUuids`,
  `LogisticsNodeEntity`, `ChannelData`, `NodeAccessPolicy`, `NodeMenu(id, inv, node, null)` + `NodeMenuSync.write` to open
  a node remotely, and the private `ComputerScreen.selectedNetworkId` by reflection (falls back to the first network).
- **Opening a node** needs its owner and the same dimension: their edit packets look the entity up in the player's level.
- **Names** are ours (`foxstweaksName` in the node entity's persistent data). Their "label" copies channel settings
  between nodes that share it, so never write it for naming.
- **Node screen** (`LnetClient`): pointing at one of their tabs (`guiLeft + 10 + i * 26`, `guiTop + 22`) previews it in the line above
  the window; we draw nothing on the tabs. Also that line, and its clickable counterparts. The open screen is their `NodeScreen` subclass; skipped on `NodeGraphScreen`, which
  extends it too. Only on the channel page (private `currentPage`, by reflection). Recheck positions on update.
- **Channel list:** left of the window under the buttons, channels any node of the network has on. Each row reads source
  on top, destination under it, whichever end this node is; only the far end is clickable. A row switches
  channel by calling the screen's own `mouseClicked` on that tab.
  `LnetClient.covered` gives JEI (`client/compat/LnetJeiPlugin`) and EMI (`LnetEmiPlugin`) the buttons and list as
  exclusion areas. With either installed, the node screen's buttons sit side by side at
  `FAVOURITES_H` with the list under them, so favourites stay (EMI hides the whole panel if it is squeezed). Check with `jei` + `mezz_config`, or `emi`, in `run-lnet/mods`.
- **The computer is never taken over**: it has its own table, IO monitor and graph. We only add the button.
- **Flow picture** (`LnetFlow`): nodes with the same block, name and wiring are one box; columns are the longest path
  from a source. `LnetMapScreen#arrows` gives everything one box sends alike one colour and its own upright lane, so
  lines never share a track. Unloaded nodes are not drawn.
  A box says its position, or how near the nearest of several is; the tooltip lists them all. The screen has the cog menu.
- **Check:** `build.bat runLnetCheck` on rig (game dir `run-lnet/`: the mod, Iris + Sodium, shader pack). Writes
  `foxstweaks-lnet-check.txt`: a small smelting line, a scaled one, and the same with names, with screenshots.
