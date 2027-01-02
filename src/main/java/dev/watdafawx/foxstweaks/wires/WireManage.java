package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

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

                    var goal = WireOrders.Goal.upgrade(-1, tier);

                    if (!putOn(player, net, goal))
                        return ask(player, net, goal);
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
                } else {
                    // The chart does not send more than the level can do. Someone else may have taken it off in the meantime.
                    var now = edit.wire().get();
                    edit = WireEdit.update(now.withPace(now.pace().at(old.tier().max(net.tier()), now.kind())));
                }
            }
            case REVERSE -> {
                for (var id : edit.boxes()) {
                    var wire = net.graph.wires().get(id);

                    if (wire == null)
                        continue;

                    var refused = usable(player, net, wire.from());
                    refused = refused == null ? usable(player, net, wire.to()) : refused;

                    if (refused != null)
                        return refused;
                }

                if (!net.graph.canReverse(edit.boxes()))
                    return text("gui.note.reverse_taken");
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

                var goal = WireOrders.Goal.upgrade(wire.id(), tier);
                return putOn(player, net, goal) ? null : ask(player, net, goal);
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

    private static int cost(WireOrders.Goal goal) {
        return goal.wire() == -1 ? ServerConfig.WIRES_NETWORK_UPGRADE_COST.get() : 1;
    }

    /** Pays for a level and puts it on a wire or the network; what was there comes back. The rights were asked. False: they cannot pay. */
    private static boolean putOn(ServerPlayer player, WireNet net, WireOrders.Goal goal) {
        var paid = pay(player, goal.tier(), cost(goal));

        if (paid == null)
            return false;

        // One that was ordered for this place is not needed there any more.
        WireOrders.cancel(player, net.id, goal);

        if (goal.wire() == -1) {
            var before = net.upgrade();
            net.upgrade(paid);
            before.ifPresent(u -> WireStore.give(player, List.of(u)));
        } else {
            net.graph.upgrade(goal.wire(), paid);
            WireStore.give(player, net.graph.takeRefunds());
        }

        WireStore.get(player.server).setDirty();
        return true;
    }

    /** For taking back that an upgrade came off: like putting it on, but nothing is crafted for it. Returns why not, or null. */
    static @Nullable Component putBack(ServerPlayer player, WireNet net, int id, Tier tier) {
        var wire = net.graph.wires().get(id);

        if (wire == null || wire.tier() == tier)
            return null;

        if (!WireAccess.canEdit(net, player))
            return text("no_access", net.name());

        var refused = usable(player, net, wire.from());
        refused = refused == null ? usable(player, net, wire.to()) : refused;

        if (refused != null)
            return refused;

        return putOn(player, net, WireOrders.Goal.upgrade(id, tier)) ? null : text("hand.undo.no_upgrade", tier.icon().getHoverName());
    }

    /** How many upgrades of a level that player can use now, and whether the ME network would craft one. */
    static WireWheel.Stock stock(ServerPlayer player, @Nullable MeLink.Found me, Tier tier) {
        if (player.hasInfiniteMaterials())
            return new WireWheel.Stock(-1, false);

        var stored = stored(me, tier);
        return new WireWheel.Stock((int) Math.min(Integer.MAX_VALUE, (long) inInventory(player, tier) + stored.count()), stored.craftable());
    }

    /** The same of the ME storage alone. */
    static WireWheel.Stock stored(@Nullable MeLink.Found me, Tier tier) {
        var craft = ServerConfig.WIRES_AUTOCRAFT.get() && me != null && me.store() != null && items(tier).stream().anyMatch(me.store()::craftable);
        return new WireWheel.Stock((int) Math.min(Integer.MAX_VALUE, inStorage(me, tier)), craft);
    }

    /** Has the ME network of the player's Wire Tool craft what is missing. Returns what to tell them. */
    private static Component ask(ServerPlayer player, WireNet net, WireOrders.Goal goal) {
        var tier = goal.tier();
        var cost = cost(goal);
        var lacks = goal.wire() == -1 ? text("needs_upgrades", cost, tier.icon().getHoverName()) : text("needs_upgrade", tier.icon().getHoverName());
        var there = inInventory(player, tier) + inStorage(MeLink.find(player), tier);
        return WireOrders.ask(player, items(tier), (int) Math.max(1, cost - there), net, goal, WireOrders.Then.NOTHING, lacks);
    }

    /** What was ordered for a wire or the network is crafted: puts it on, if that player still may. */
    public static WireOrders.Result deliver(ServerPlayer player, WireNet net, WireOrders.Goal goal) {
        var whole = goal.wire() == -1;
        var wire = net.graph.wires().get(goal.wire());

        if (!WireAccess.canEdit(net, player))
            return WireOrders.Result.no(text("no_access", net.name()));

        if (whole && !WireAccess.canManage(net, player))
            return WireOrders.Result.no(text("owner_only", net.ownerName));

        if (!whole && wire == null)
            return WireOrders.Result.no(MeLink.text("wire_gone"));

        if ((whole ? net.tier() : wire.tier()) == goal.tier())
            return WireOrders.Result.no(text("hand.tier.has", goal.tier().title()));

        if (!whole) {
            var refused = usable(player, net, wire.from());
            refused = refused == null ? usable(player, net, wire.to()) : refused;

            if (refused != null)
                return WireOrders.Result.no(refused);
        }

        // Forgets the order as well, which is what called this.
        if (!putOn(player, net, goal))
            return WireOrders.Result.notThere();

        WireNetwork.tell(player, MeLink.text(whole ? "upgraded_all" : "upgraded", goal.tier().icon().getHoverName(), net.name()));
        return WireOrders.Result.DONE;
    }

    /** The items that give a level and exist here, ours first. */
    private static List<Item> items(Tier tier) {
        return tier.items().stream().flatMap(id -> BuiltInRegistries.ITEM.getOptional(id).stream()).toList();
    }

    private static int inInventory(ServerPlayer player, Tier tier) {
        var inventory = player.getInventory();
        var there = 0;

        for (var i = 0; i < inventory.getContainerSize(); i++)
            if (Tier.of(inventory.getItem(i)) == tier)
                there += inventory.getItem(i).getCount();

        return there;
    }

    private static long inStorage(@Nullable MeLink.Found me, Tier tier) {
        return me == null || me.store() == null ? 0 : items(tier).stream().mapToLong(me.store()::count).sum();
    }

    /**
     * Takes the items for a level out of a player's inventory, and what is missing there out of the ME storage their Wire Tool is linked to.
     * All or none. In creative it costs nothing, and nothing comes back.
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

        var there = inInventory(player, tier);
        var rest = Math.max(0, count - there);
        var me = rest == 0 ? null : MeLink.find(player);

        if (inStorage(me, tier) < rest)
            return null;

        // From the storage first: it can give less than it shows, and then nothing has happened yet.
        if (rest > 0) {
            var taken = new ArrayList<ItemStack>();

            for (var item : items(tier)) {
                var got = rest == 0 ? 0 : me.store().take(item, rest);
                rest -= got;

                if (got > 0)
                    taken.add(new ItemStack(item, got));
            }

            if (rest > 0) {
                taken.forEach(stack -> MeLink.give(player, stack));
                return null;
            }

            taken.forEach(stack -> paid.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum));
            count = Math.min(count, there);
        }

        var inventory = player.getInventory();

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
    /** Why that player may not use a box now, as one of a linked network, or null. */
    static @Nullable Component usable(ServerPlayer player, WireNet net, int id) {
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
