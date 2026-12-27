package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Keeps players up to date: everyone with a chart open gets a new snapshot in the tick something in it changed, whoever did it, and
 * every client knows which networks its player may edit. A player who loses access, by leaving a team or being taken off the list or
 * because the network is gone, is moved to one of their own, and the nodes disappear for them.
 */
public final class WireHub {
    /** A chart asks once a second; without that for so long, it is gone. */
    private static final int LEFT = 200;

    private static final class Viewer {
        final UUID net;
        final String name;
        int ack, seen;
        boolean open, send = true;
        Object stamp;
        @Nullable Component gone;

        Viewer(WireNet net) {
            this.net = net.id;
            this.name = net.name();
        }
    }

    private static final Map<UUID, Viewer> viewers = new HashMap<>();
    private static final Map<UUID, WireNetwork.Networks> known = new HashMap<>();
    private static boolean refresh;

    static void init() {
        NeoForge.EVENT_BUS.addListener(WireHub::tick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            // A new client knows nothing, also when the player was here a moment ago.
            known.remove(event.getEntity().getUUID());
            viewers.remove(event.getEntity().getUUID());
            refresh = true;
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            viewers.clear();
            known.clear();
        });
    }

    /** The list of networks, or who may edit one, changed: tell the clients now rather than within the next second. */
    static void refresh() {
        refresh = true;
    }

    /** That player looks at that network from now on. */
    static void show(ServerPlayer player, WireNet net, boolean open, int number) {
        var old = viewers.get(player.getUUID());
        var viewer = new Viewer(net);
        viewer.open = open || old != null && old.open;
        viewer.ack = Math.max(number, old == null ? 0 : old.ack);
        viewer.seen = player.server.getTickCount();
        viewers.put(player.getUUID(), viewer);
    }

    /** That player's chart is still open and wants to know what is new. */
    static void keep(ServerPlayer player, int number) {
        var viewer = viewers.get(player.getUUID());
        var store = WireStore.get(player.server);

        if (viewer == null || !store.current(player).id.equals(viewer.net) && lost(player, viewer) == null) {
            show(player, store.current(player), false, number);
            return;
        }

        viewer.ack = Math.max(viewer.ack, number);
        viewer.seen = player.server.getTickCount();
        viewer.send = true;
    }

    static void close(ServerPlayer player) {
        viewers.remove(player.getUUID());
    }

    /** Before a network is deleted: who looks at it learns why it is gone. */
    static void deleted(WireNet net, ServerPlayer by) {
        for (var viewer : viewers.values())
            if (viewer.net.equals(net.id))
                viewer.gone = Component.translatable("foxstweaks.wires.deleted", net.name(), by.getGameProfile().getName());
    }

    /** Why that player can no longer look at what they look at, or null while they can. */
    private static @Nullable Component lost(ServerPlayer player, Viewer viewer) {
        var net = WireStore.get(player.server).net(viewer.net);

        if (net == null)
            return viewer.gone != null ? viewer.gone : Component.translatable("foxstweaks.wires.gone");

        return WireAccess.canEdit(net, player) ? null : Component.translatable("foxstweaks.wires.lost_access", net.name());
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var now = server.getTickCount();

        for (var id : List.copyOf(viewers.keySet())) {
            var player = server.getPlayerList().getPlayer(id);

            if (player == null || now - viewers.get(id).seen > LEFT)
                viewers.remove(id);
            else
                update(player);
        }

        if (!refresh && now % 20 != 0)
            return;

        refresh = false;
        known.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        Set<UUID> moved = new HashSet<>();
        List.copyOf(server.getPlayerList().getPlayers()).forEach(player -> networks(player, moved));
        moved.forEach(net -> track(server, net));
    }

    private static void update(ServerPlayer player) {
        var store = WireStore.get(player.server);
        var viewer = viewers.get(player.getUUID());
        var why = lost(player, viewer);

        if (why != null) {
            show(player, store.current(player), false, viewer.ack);
            viewer = viewers.get(player.getUUID());
        }

        var net = store.net(viewer.net);
        var stamp = stamp(net, player);

        if (viewer.send || !stamp.equals(viewer.stamp)) {
            WireNetwork.send(player, new WireNetwork.Snapshot(WireSnapshot.of(net, player, viewer.open, viewer.ack)));
            viewer.open = viewer.send = false;
            viewer.stamp = stamp;
        }

        // After the picture of the other network, which clears the chart's message line.
        if (why != null)
            WireNetwork.tell(player, why);
    }

    /** Changes whenever what that player's chart shows does, except for the statuses. */
    private static Object stamp(WireNet net, ServerPlayer player) {
        var store = WireStore.get(player.server);
        List<Object> stamp = new ArrayList<>(List.of(net.revision(), net.graph.revision(), WireAccess.canManage(net, player)));

        for (var id : net.links.keySet()) {
            var other = store.net(id);
            stamp.add(WireAccess.link(player.server, net, id));

            if (other != null)
                stamp.addAll(List.of(other.revision(), other.graph.revision(), WireAccess.canEdit(other, player)));
        }

        store.usersOf(net.id).forEach(user -> stamp.addAll(List.of(user.id, user.revision())));
        return stamp;
    }

    // ---- which networks a player knows

    private static void networks(ServerPlayer player, Set<UUID> moved) {
        var store = WireStore.get(player.server);
        var list = store.nets().stream().filter(net -> WireAccess.canEdit(net, player))
                .map(net -> new WireNetwork.Networks.Entry(net.id, net.name(), net.color(), net.ownerName, net.owner.equals(player.getUUID()),
                        !WireAccess.shared(net, player.getUUID()))).toList();
        var now = new WireNetwork.Networks(list, Optional.ofNullable(store.currentOf(player)).map(net -> net.id));
        var before = known.put(player.getUUID(), now);

        if (Objects.equals(now, before))
            return;

        WireNetwork.send(player, now);

        if (before == null)
            return;

        // Whose nodes this player starts or stops seeing.
        var had = ids(before);
        var has = ids(now);
        had.stream().filter(id -> !has.contains(id)).forEach(moved::add);
        has.stream().filter(id -> !had.contains(id)).forEach(moved::add);
    }

    private static Set<UUID> ids(WireNetwork.Networks networks) {
        return networks.all().stream().map(WireNetwork.Networks.Entry::id).collect(Collectors.toSet());
    }

    /** Asks anew who gets to see the loaded nodes of a network: the game itself only does when someone moves. */
    private static void track(MinecraftServer server, UUID network) {
        var net = WireStore.get(server).net(network);

        if (net == null)
            return;

        for (var node : net.graph.nodes().values()) {
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));

            if (level != null && level.getEntity(node.id()) instanceof WireNodeEntity entity) {
                level.getChunkSource().removeEntity(entity);
                level.getChunkSource().addEntity(entity);
            }
        }
    }

    private WireHub() {
    }
}
