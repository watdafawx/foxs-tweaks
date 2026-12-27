package dev.watdafawx.foxstweaks.wires;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import net.minecraft.core.registries.BuiltInRegistries;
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
        CUT,
        /** level text for the whole network, {@code BASIC} to take it off. */
        UPGRADE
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
            case EVERYONE, TEAM, ADD_MEMBER, DELETE, UPGRADE -> {
                if (!manage)
                    return text("owner_only", net.ownerName);

                if (op == Op.EVERYONE) {
                    net.everyone(on);
                } else if (op == Op.TEAM) {
                    net.team(on);
                } else if (op == Op.UPGRADE) {
                    // Only the owner: otherwise anyone who may edit could walk off with what it cost.
                    var tier = Tier.byName(typed);

                    if (tier == null || tier == net.tier())
                        return null;

                    var paid = pay(player, tier, ServerConfig.WIRES_NETWORK_UPGRADE_COST.get());

                    if (paid == null)
                        return text("needs_upgrades", ServerConfig.WIRES_NETWORK_UPGRADE_COST.get(), tier.icon().getHoverName());

                    var before = net.upgrade();
                    net.upgrade(paid);
                    before.ifPresent(u -> WireStore.give(player, List.of(u)));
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
                WireStore.give(player, net.graph.takeRefunds());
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
        var touched = switch (edit.op()) {
            case UPDATE -> edit.wire().map(Wire::id).orElse(0);
            case DISCONNECT, UPGRADE -> edit.a();
            default -> 0;
        };

        // No chart shows it, and it is to be there when its mod is back.
        if (net.graph.wires().get(touched) instanceof Wire wire && !wire.kind().available())
            return null;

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
            case UPGRADE -> {
                var wire = net.graph.wires().get(edit.a());
                var tier = Tier.byName(edit.text());

                if (wire == null || tier == null || tier == wire.tier())
                    return null;

                // Taking it off is always allowed, as is removing the wire.
                var refused = tier == Tier.BASIC ? null : usable(player, net, wire.from());
                refused = refused == null && tier != Tier.BASIC ? usable(player, net, wire.to()) : refused;

                if (refused != null)
                    return refused;

                var paid = pay(player, tier, 1);

                if (paid == null)
                    return text("needs_upgrade", tier.icon().getHoverName());

                net.graph.upgrade(wire.id(), paid);
                WireStore.give(player, net.graph.takeRefunds());
                store.setDirty();
                return null;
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
        WireStore.give(player, net.graph.takeRefunds());
        return null;
    }

    /**
     * Takes the items for a level out of a player's inventory, all or none. In creative it costs nothing, and nothing comes back.
     *
     * @return null when they do not have them; empty for {@code BASIC}, which needs none
     */
    @SuppressWarnings("OptionalAssignedToNull")
    private static @Nullable Optional<Upgrade> pay(ServerPlayer player, Tier tier, int count) {
        if (tier == Tier.BASIC)
            return Optional.empty();

        var paid = new HashMap<String, Integer>();

        if (player.hasInfiniteMaterials())
            return Optional.of(new Upgrade(tier, paid));

        var inventory = player.getInventory();
        var there = 0;

        for (var i = 0; i < inventory.getContainerSize(); i++)
            if (Tier.of(inventory.getItem(i)) == tier)
                there += inventory.getItem(i).getCount();

        if (there < count)
            return null;

        for (var i = 0; i < inventory.getContainerSize() && count > 0; i++) {
            var stack = inventory.getItem(i);

            if (Tier.of(stack) != tier)
                continue;

            var taken = Math.min(count, stack.getCount());
            paid.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), taken, Integer::sum);
            stack.shrink(taken);
            count -= taken;
        }

        inventory.setChanged();
        return Optional.of(new Upgrade(tier, paid));
    }

    /** A box of another network may only be wired by someone who may edit that network too. Null when it may. */
    private static @Nullable Component usable(ServerPlayer player, WireNet net, int id) {
        var remote = Optional.ofNullable(net.graph.boxes().get(id)).flatMap(Box::remote).orElse(null);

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
