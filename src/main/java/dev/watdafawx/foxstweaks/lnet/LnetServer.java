package dev.watdafawx.foxstweaks.lnet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import me.almana.logisticsnetworks.filter.FilterItemData;
import me.almana.logisticsnetworks.data.ChannelData;
import me.almana.logisticsnetworks.data.ChannelMode;
import me.almana.logisticsnetworks.data.ChannelType;
import me.almana.logisticsnetworks.data.LogisticsNetwork;
import me.almana.logisticsnetworks.data.NetworkRegistry;
import me.almana.logisticsnetworks.entity.LogisticsNodeEntity;
import me.almana.logisticsnetworks.logic.NodeAccessPolicy;
import me.almana.logisticsnetworks.menu.NodeMenu;
import me.almana.logisticsnetworks.menu.NodeMenuSync;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.network.PacketDistributor;

/** The only server class that names Logistics Networks types; reached only through {@link LnetNetwork}. */
public final class LnetServer {
    private static final String NAME_KEY = "foxstweaksName";
    private static final int ITEMS = 3;
    /** What each sending channel last had, so an emptied slot does not blank the picture. */
    private static final Map<String, List<ItemStack>> LAST = new HashMap<>();

    private LnetServer() {
    }

    private static LogisticsNodeEntity find(ServerPlayer player, UUID id) {
        for (ServerLevel level : player.server.getAllLevels())
            if (level.getEntity(id) instanceof LogisticsNodeEntity node)
                return node;

        return null;
    }

    private static boolean allowed(ServerPlayer player, LogisticsNetwork network) {
        return network != null && NodeAccessPolicy.canAccess(network.getOwnerUuid(), player);
    }

    private static LogisticsNodeEntity editable(ServerPlayer player, UUID id) {
        LogisticsNodeEntity node = find(player, id);

        if (node == null || node.getNetworkId() == null
                || !allowed(player, NetworkRegistry.get(player.serverLevel()).getNetwork(node.getNetworkId())))
            return null;

        return node;
    }

    /** What the channel's filters let through; without that, the first few kinds a sender could give from its side. */
    private static List<ItemStack> items(LogisticsNodeEntity node, int index, ChannelData channel) {
        List<ItemStack> found = new ArrayList<>();
        List<ItemStack> refused = new ArrayList<>();

        // The slots hold the mod's filter items, so what matters is inside them.
        for (ItemStack filter : channel.getFilterItems()) {
            if (!FilterItemData.isFilterItem(filter))
                continue;

            for (int i = 0; i < FilterItemData.getCapacity(filter); i++) {
                ItemStack entry = FilterItemData.getEntry(filter, i);

                if (entry.isEmpty())
                    continue;

                if (FilterItemData.isBlacklist(filter))
                    refused.add(entry);
                else if (found.size() < ITEMS && found.stream().noneMatch(f -> f.is(entry.getItem())))
                    found.add(entry.copyWithCount(1));
            }
        }

        if (!found.isEmpty() || channel.getMode() != ChannelMode.EXPORT || !channel.hasType(ChannelType.ITEM))
            return found;

        var handler = node.level().getCapability(Capabilities.ItemHandler.BLOCK, node.getAttachedPos(), channel.getIoSide().direction());

        for (int slot = 0; handler != null && slot < handler.getSlots() && found.size() < ITEMS; slot++) {
            ItemStack stack = handler.extractItem(slot, 1, true);

            if (!stack.isEmpty() && found.stream().noneMatch(f -> f.is(stack.getItem()))
                    && refused.stream().noneMatch(r -> r.is(stack.getItem())))
                found.add(stack.copyWithCount(1));
        }

        String key = node.getUUID() + "/" + index;

        if (found.isEmpty())
            return LAST.getOrDefault(key, found);

        LAST.put(key, found);
        return found;
    }

    static void request(ServerPlayer player, LnetNetwork.Request request) {
        NetworkRegistry registry = NetworkRegistry.get(player.serverLevel());
        List<LnetView.Net> mine = new ArrayList<>();

        for (LogisticsNetwork network : registry.getNetworksForPlayer(player.getUUID()))
            mine.add(new LnetView.Net(network.getId(), network.getName()));

        UUID wanted = request.node().map(id -> find(player, id)).map(LogisticsNodeEntity::getNetworkId)
                .or(request::network).orElse(mine.isEmpty() ? null : mine.getFirst().id());
        LogisticsNetwork network = wanted == null ? null : registry.getNetwork(wanted);

        if (allowed(player, network))
            PacketDistributor.sendToPlayer(player, new LnetNetwork.Data(view(player, network, mine)));
    }

    public static LnetView view(ServerPlayer player, LogisticsNetwork network, List<LnetView.Net> mine) {
        List<String> names = new ArrayList<>();

        for (int i = 0; i < LnetView.CHANNELS; i++)
            names.add(network.getChannelName(i));

        List<LnetView.Node> nodes = new ArrayList<>();
        int unloaded = 0;

        for (UUID id : network.getNodeUuids()) {
            LogisticsNodeEntity node = find(player, id);

            if (node == null) {
                unloaded++;
                continue;
            }

            List<LnetView.Chan> channels = new ArrayList<>();

            for (int i = 0; i < LnetView.CHANNELS; i++) {
                ChannelData channel = node.getChannel(i);
                channels.add(new LnetView.Chan(channel.isEnabled(), channel.getMode() == ChannelMode.EXPORT, channel.getTypes(),
                        channel.isEnabled() ? items(node, i, channel) : List.of()));
            }

            var block = node.level().getBlockState(node.getAttachedPos()).getBlock();
            nodes.add(new LnetView.Node(id, node.getPersistentData().getString(NAME_KEY), node.getNodeLabel(),
                    BuiltInRegistries.BLOCK.getKey(block).toString(), node.getAttachedPos(),
                    node.level().dimension().location().toString(), node.isHighlighted(), channels));
        }

        return new LnetView(network.getId(), network.getName(), names, nodes, unloaded, mine);
    }

    static void open(ServerPlayer player, LnetNetwork.Open request) {
        LogisticsNodeEntity node = editable(player, request.node());

        // The mod only takes edits from the node's owner, and finds the node in the player's own dimension.
        if (node == null || !node.isOwnedBy(player) || node.level() != player.level()) {
            player.displayClientMessage(Component.translatable("foxstweaks.lnet.cannot_open"), true);
            return;
        }

        int channel = Math.clamp(request.channel(), 0, LnetView.CHANNELS - 1);
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> {
            var menu = new NodeMenu(id, inventory, node, null);
            menu.setSelectedChannel(channel);
            menu.setRemoteAccess(true);
            return menu;
        }, Component.translatable("gui.logisticsnetworks.node_config")), buf -> NodeMenuSync.write(buf, node, channel));

        if (player.containerMenu instanceof NodeMenu menu)
            menu.sendNetworkListToClient(player);
    }

    static void rename(ServerPlayer player, LnetNetwork.Rename request) {
        LogisticsNodeEntity node = editable(player, request.node());

        if (node == null)
            return;

        String name = request.name().strip();

        if (name.isEmpty())
            node.getPersistentData().remove(NAME_KEY);
        else
            node.getPersistentData().putString(NAME_KEY, name.substring(0, Math.min(32, name.length())));
    }

    static void highlight(ServerPlayer player, LnetNetwork.Highlight request) {
        LogisticsNodeEntity node = editable(player, request.node());

        if (node != null)
            node.setHighlighted(!node.isHighlighted());
    }
}
