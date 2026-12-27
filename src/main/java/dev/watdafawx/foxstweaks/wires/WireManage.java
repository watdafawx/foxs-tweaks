package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;

/** What a player does with a network rather than inside its graph. Runs on the server; every right is asked here. */
public final class WireManage {
    /** So one player cannot fill the save file. */
    public static final int MAX_NETWORKS = 50;

    public enum Op {
        /** name text (empty: numbered). */
        CREATE,
        /** name text. */
        RENAME,
        /** dye text. */
        COLOR,
        /** on: everyone on the server may edit. */
        EVERYONE,
        /** on: the owner's FTB team may edit. */
        TEAM,
        /** other: a player who is online. */
        ADD_MEMBER,
        /** other: a member; everyone may take themselves out. */
        REMOVE_MEMBER,
        DELETE,
        /** other: the network whose boxes shall be usable here. */
        LINK,
        /** other: a linked network. Its boxes leave this chart. */
        UNLINK,
        /** other: a network that uses boxes of this one. They stay on its chart, but their wires stop. */
        CUT
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires." + key, args);
    }

    /**
     * Does it, if that player may.
     *
     * @param id the network, ignored for {@code CREATE}
     * @return why not, or null when it is done
     */
    public static @Nullable Component run(ServerPlayer player, UUID id, Op op, String typed, @Nullable UUID other, boolean on) {
        var store = WireStore.get(player.server);
        var me = player.getUUID();
        var myName = player.getGameProfile().getName();

        if (op == Op.CREATE) {
            if (store.ownedBy(me).size() >= MAX_NETWORKS)
                return text("too_many_networks", MAX_NETWORKS);

            store.use(player, store.create(me, myName, typed));
            return null;
        }

        var net = store.net(id);

        if (net == null)
            return text("gone");

        if (!WireAccess.canEdit(net, player))
            return text("no_access", net.name());

        var manage = WireAccess.canManage(net, player);
        var there = store.net(other);

        switch (op) {
            case RENAME -> {
                var name = WireNet.clean(typed, WireNet.NAME_LENGTH);

                if (name.isEmpty())
                    return text("no_name");

                net.rename(name);
            }
            case COLOR -> {
                var color = DyeColor.byName(typed, null);

                if (color != null)
                    net.color(color);
            }
            case EVERYONE, TEAM, ADD_MEMBER, DELETE -> {
                if (!manage)
                    return text("owner_only", net.ownerName);

                if (op == Op.EVERYONE) {
                    net.everyone(on);
                } else if (op == Op.TEAM) {
                    net.team(on);
                } else if (op == Op.DELETE) {
                    delete(player, net);
                } else {
                    var friend = other == null ? null : player.server.getPlayerList().getPlayer(other);

                    if (friend == null)
                        return text("not_online");

                    if (net.owner.equals(other) || net.members.containsKey(other))
                        return null;

                    if (net.members.size() >= WireNet.MAX_MEMBERS)
                        return text("too_many_members");

                    net.members.put(other, friend.getGameProfile().getName());
                    net.touch();
                    friend.sendSystemMessage(text("invited", myName, net.name()));
                }
            }
            case REMOVE_MEMBER -> {
                if (!manage && !me.equals(other))
                    return text("owner_only", net.ownerName);

                net.members.remove(other);
                net.touch();
            }
            case LINK -> {
                if (there == null)
                    return text("gone");

                if (there == net)
                    return null;

                if (!WireAccess.canEdit(there, player))
                    return text("no_access", there.name());

                if (!net.links.containsKey(there.id) && net.links.size() >= WireNet.MAX_LINKS)
                    return text("too_many_links");

                // Also for a link that is there: from now on it rests on this player's access.
                net.links.put(there.id, new WireNet.Link(me, myName, there.name()));
                net.touch();
            }
            case UNLINK -> {
                net.links.remove(other);
                net.graph.boxes().values().stream().filter(b -> b.remote().filter(r -> r.network().equals(other)).isPresent()).map(Box::id).toList()
                        .forEach(net.graph::removeLinked);
                net.touch();
            }
            case CUT -> {
                if (there != null && there.links.remove(net.id) != null)
                    there.touch();
            }
            case CREATE -> {
            }
        }

        store.setDirty();
        WireHub.refresh();
        return null;
    }

    /** Changes the graph, if that player may. Returns why not, or null when it is done. */
    public static @Nullable Component edit(ServerPlayer player, WireNet net, WireEdit edit) {
        if (!WireAccess.canEdit(net, player))
            return text("no_access", net.name());

        var store = WireStore.get(player.server);

        switch (edit.op()) {
            case CONNECT -> {
                var refused = usable(player, net, edit.a());
                refused = refused == null ? usable(player, net, edit.b()) : refused;

                if (refused != null)
                    return refused;
            }
            case UPDATE -> {
                var old = edit.wire().map(w -> net.graph.wires().get(w.id())).orElse(null);

                if (old == null)
                    return null;

                var refused = usable(player, net, old.from());
                refused = refused == null ? usable(player, net, old.to()) : refused;

                if (refused != null) {
                    if (!old.enabled() || edit.wire().get().enabled())
                        return refused;

                    // Stopping it is always allowed, and nothing else with it.
                    edit = WireEdit.update(old.switchedOff());
                }
            }
            case ADD_LINKED -> {
                var other = store.net(edit.node().orElse(null));

                if (other == null)
                    return text("gone");

                if (!WireAccess.canEdit(other, player))
                    return text("no_access", other.name());

                if (WireAccess.link(player.server, net, other.id) != LinkState.OK)
                    return text("link_paused", other.name());

                var box = other.graph.boxes().get(edit.a());

                // Only its own boxes: what it borrowed itself is not its to give.
                if (box == null || box.remote().isPresent())
                    return text("box_gone");

                net.graph.addLinked(other.id, box.icon().isEmpty() ? box.withIcon(other.graph.nodes().get(box.nodes().getFirst()).block().toString()) : box);
            }
            default -> {
            }
        }

        store.apply(net, edit);
        return null;
    }

    /** A box of another network may only be wired by someone who may edit that network too. Null when it may. */
    private static @Nullable Component usable(ServerPlayer player, WireNet net, int id) {
        var remote = java.util.Optional.ofNullable(net.graph.boxes().get(id)).flatMap(Box::remote).orElse(null);

        if (remote == null)
            return null;

        var other = WireStore.get(player.server).net(remote.network());

        if (other == null)
            return text("gone");

        if (!WireAccess.canEdit(other, player))
            return text("no_access", other.name());

        return WireAccess.link(player.server, net, remote) == LinkState.OK ? null : text("link_paused", other.name());
    }

    private static void delete(ServerPlayer player, WireNet net) {
        var store = WireStore.get(player.server);
        var nodes = List.copyOf(net.graph.nodes().values());
        WireHub.deleted(net, player);
        store.delete(net);

        // The loaded nodes come off their blocks now, the others when they are loaded.
        for (var node : nodes) {
            var level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));

            if (level != null && level.getEntity(node.id()) instanceof WireNodeEntity entity)
                entity.removeAndDrop(null);
        }
    }

    private WireManage() {
    }
}
