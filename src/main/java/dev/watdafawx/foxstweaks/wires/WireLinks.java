package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.MeStore;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodeItem;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Makes a link between two blocks for a player with the Wire Tool, with the nodes it needs: from their inventory, else from the ME storage
 * the tool is linked to, else crafted there. {@link WireHand} decides which blocks and asks whether they may be clicked at all.
 */
final class WireLinks {
    /** Names of filter entries in a message. */
    private static final int NAMES = 3;
    private static final Set<String> WAITS = Set.of("foxstweaks.wires.me.crafting", "foxstweaks.wires.me.crafting_some", "foxstweaks.wires.me.queued", "foxstweaks.wires.me.already");

    /**
     * What a block can carry.
     *
     * @param main what it is for, see {@link WireNodePlacement#purpose}: Auto looks at this first
     */
    record Can(Set<Kind> all, Set<Kind> main) {
        static @Nullable Kind auto(Can a, Can b) {
            var both = first(a.main, b.main);
            return both != null ? both : first(a.all, b.all);
        }

        private static @Nullable Kind first(Set<Kind> a, Set<Kind> b) {
            return Kind.moving().stream().filter(k -> a.contains(k) && b.contains(k)).findFirst().orElse(null);
        }

        /** Any block may give or get a signal: it is up to the player to know which make something of it. */
        boolean carries(Kind kind) {
            return !kind.moves() || all.contains(kind);
        }
    }

    /**
     * One end of a link, as it is now.
     *
     * @param node null while there is none on the block; then so is {@code net}
     */
    record End(GlobalPos at, Direction face, @Nullable NodeRef node, @Nullable WireNet net, Can can, Component name) {
        Box box() {
            return net.graph.boxOf(node.id());
        }
    }

    /**
     * How it went.
     *
     * @param refused why there is no link; also when it only waits for a node to be crafted
     * @param made    it is new; else it was there before
     * @param extra   what the player should know about it, maybe empty
     */
    record Result(@Nullable Component refused, boolean waits, @Nullable WireNet host, @Nullable Wire wire, boolean made, Component extra) {
        private static Result no(Component why) {
            return new Result(why, false, null, null, false, Component.empty());
        }
    }

    // ---- ends

    /** The block there. Null after telling the player why not: its node is not theirs. */
    static @Nullable End end(ServerPlayer player, ServerLevel level, WireWheel.Spot spot, Component[] refused) {
        var node = WireNodePlacement.findAt(level, spot.pos());
        var at = GlobalPos.of(level.dimension(), spot.pos().immutable());

        if (node == null)
            return new End(at, spot.face(), null, null, new Can(WireNodePlacement.kinds(level, spot.pos()), WireNodePlacement.purpose(level, spot.pos())),
                    blockName(BuiltInRegistries.BLOCK.getKey(level.getBlockState(spot.pos()).getBlock())));

        if (!node.canEdit(player)) {
            refused[0] = Component.translatable("foxstweaks.wires.not_yours");
            return null;
        }

        var net = WireStore.get(player.server).net(node.network());

        // Its network was deleted, or did not know it yet; the node sorts that out itself within a second.
        if (net == null || !net.graph.nodes().containsKey(node.getUUID())) {
            refused[0] = Component.translatable("foxstweaks.wires.gone");
            return null;
        }

        return end(player.server, net, net.graph.nodes().get(node.getUUID()), null);
    }

    /** @param before what it could carry when it was last loaded */
    static End end(MinecraftServer server, WireNet net, NodeRef node, @Nullable Can before) {
        var can = can(server, net, net.graph.boxOf(node.id()));
        return new End(place(node), node.face(), node, net, before != null && can.all.isEmpty() ? before : can, title(net, node.id()));
    }

    static GlobalPos place(NodeRef node) {
        return GlobalPos.of(ResourceKey.create(Registries.DIMENSION, node.dimension()), node.pos());
    }

    // ---- nodes

    /** What came of putting a node somewhere. {@code waits}: it is being crafted and {@code why} says so. */
    record Put(@Nullable WireNodeEntity node, @Nullable Component why, boolean waits) {
    }

    /** A wait is no refusal. */
    static boolean waits(@Nullable Component why) {
        return why != null && why.getContents() instanceof TranslatableContents t && WAITS.contains(t.getKey());
    }

    /** Puts a node there, paid with a Wire Node from anywhere in the inventory, else from the linked ME storage. */
    static Put put(ServerPlayer player, ServerLevel level, GlobalPos at, Direction face, ItemStack tool, @Nullable WireNet into, boolean signal, WireOrders.Then then,
            WireUndo.Step step) {
        var mine = nodeItems(player);
        var orders = mine.isEmpty() && !player.hasInfiniteMaterials() && MeLink.linked(player);
        var net = into != null ? into : WireStore.get(player.server).current(player);
        var why = orders ? fromStorage(player, at, face, tool, net, signal, then) : WireNodePlacement.put(player, at.pos(), face, tool, mine, net, signal);
        var waits = waits(why);

        if (waits)
            step.add(new WireUndo.Ordered(net.id, WireOrders.Goal.node(at, face)));

        if (why != null)
            return new Put(null, why, waits);

        var node = WireNodePlacement.findAt(level, at.pos());
        step.add(new WireUndo.Placed(at, face, node.getUUID()));
        return new Put(node, null, false);
    }

    /** Returns why there is no node there now, or null. */
    private static @Nullable Component fromStorage(ServerPlayer player, GlobalPos at, Direction face, ItemStack tool, WireNet net, boolean signal, WireOrders.Then then) {
        var refused = WireNodePlacement.refusal(player, at.pos(), face, tool, means(player), signal);

        if (refused != null)
            return refused;

        if (!WireAccess.canEdit(net, player))
            return Component.translatable("foxstweaks.wires.no_access", net.name());

        var found = MeLink.find(player);

        if (found != null && found.store() != null) {
            var result = pay(player, found.store(), at, face, tool, net, signal);

            if (!result.retry())
                return result.refused();
        }

        return WireOrders.ask(player, List.of(WireNodes.WIRE_NODE_ITEM.get()), 1, net, WireOrders.Goal.node(at, face), then,
                Component.translatable("foxstweaks.wires.no_node_item"));
    }

    /** Takes a Wire Node out of the storage and puts it on the block. One that cannot be placed after all goes back. */
    static WireOrders.Result pay(ServerPlayer player, MeStore store, GlobalPos at, Direction face, ItemStack tool, WireNet net, boolean signal) {
        var paid = new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), store.take(WireNodes.WIRE_NODE_ITEM.get(), 1));

        if (paid.isEmpty())
            return WireOrders.Result.notThere();

        try {
            var refused = WireNodePlacement.put(player, at.pos(), face, tool, paid, net, signal);
            return refused == null ? WireOrders.Result.DONE : WireOrders.Result.no(refused);
        } finally {
            // Used up when it was placed, except in creative.
            paid.shrink(store.put(paid));

            if (!paid.isEmpty())
                MeLink.give(player, paid);
        }
    }

    /** For taking back that a node came off: from wherever the player is, but crafting none for it. Returns why not, or null. */
    static @Nullable Component putBack(ServerPlayer player, GlobalPos at, Direction face, WireNet net) {
        var level = player.server.getLevel(at.dimension());

        // Placing works in the world the player is in.
        if (level != player.serverLevel())
            return WireHand.text("undo.not_loaded");

        var tool = WireHand.tool(player);

        if (!WireHand.clickAllowed(player, at.pos(), face, tool))
            return WireHand.text("not_allowed");

        if (!WireAccess.canEdit(net, player))
            return Component.translatable("foxstweaks.wires.no_access", net.name());

        var mine = nodeItems(player);
        var found = mine.isEmpty() && !player.hasInfiniteMaterials() ? MeLink.find(player) : null;

        if (found == null || found.store() == null)
            return WireNodePlacement.put(player, at.pos(), face, tool, mine, net, true);

        var result = pay(player, found.store(), at, face, tool, net, true);
        return result.retry() ? Component.translatable("foxstweaks.wires.no_node_item") : result.refused();
    }

    /** What a node could be paid with: an own one, or with a linked tool one that stands for what the storage may have. */
    static ItemStack means(ServerPlayer player) {
        var mine = nodeItems(player);
        return mine.isEmpty() && MeLink.linked(player) ? new ItemStack(WireNodes.WIRE_NODE_ITEM.get()) : mine;
    }

    private static ItemStack nodeItems(ServerPlayer player) {
        var inventory = player.getInventory();

        for (var i = 0; i < inventory.getContainerSize(); i++)
            if (inventory.getItem(i).getItem() instanceof WireNodeItem)
                return inventory.getItem(i);

        return ItemStack.EMPTY;
    }

    private static int nodeCount(ServerPlayer player) {
        return player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get());
    }

    // ---- a link

    /** Where a wire between two boxes is kept: in one of their networks, which may know the other box only as a linked one. */
    private record Place(WireNet host, int from, int to) {
    }

    /**
     * Has one end feed the other. Everything that can go wrong is asked before a node is placed: a refused link leaves none behind.
     *
     * @param chosen what it is to carry; null: what both ends support
     * @param step   gets what was done
     */
    static Result link(ServerPlayer player, ItemStack tool, End from, End to, @Nullable Kind chosen, WireUndo.Step step) {
        if (from.at.equals(to.at))
            return Result.no(WireHand.text("itself"));

        if (from.node != null && to.node != null && from.net == to.net && from.box().id() == to.box().id())
            return Result.no(from.box().nodes().size() > 1 ? WireHand.text("same_group") : WireHand.text("itself"));

        // From a Soul Laser Base the obvious thing is its souls.
        var souls = chosen == null && from.can.all.contains(Kind.SOUL);
        var signal = souls || chosen != null && !chosen.moves();
        var lacks = 0;

        for (var end : List.of(from, to)) {
            if (end.node != null)
                continue;

            lacks++;
            var refused = WireNodePlacement.refusal(player, end.at.pos(), end.face, tool, means(player), signal);

            if (refused != null)
                return Result.no(refused);
        }

        if (lacks == 2 && !player.hasInfiniteMaterials() && !MeLink.linked(player) && nodeCount(player) < 2)
            return Result.no(WireHand.text("need_nodes", 2));

        if (from.node != null && to.node != null && from.net != to.net && hosts(player.server, from.net, to.net).isEmpty())
            return Result.no(WireHand.text("not_linked", from.net.name(), to.net.name()));

        if (chosen == Kind.SOUL && !from.can.all.contains(Kind.SOUL))
            return Result.no(WireHand.text("no_kind", from.name, word(chosen)));

        if (chosen != null && !(from.can.carries(chosen) && to.can.carries(chosen)))
            return Result.no(WireHand.text("no_kind", from.can.carries(chosen) ? to.name : from.name, word(chosen)));

        var kind = chosen != null ? chosen : souls ? Kind.SOUL : Can.auto(from.can, to.can);

        if (kind == null)
            return Result.no(WireHand.text(from.can.all.isEmpty() || to.can.all.isEmpty() ? "nothing_stored" : "nothing_shared", from.name, to.name));

        if (lacks > 0) {
            var into = from.net != null ? from.net : to.net != null ? to.net : WireStore.get(player.server).current(player);
            var mine = new WireUndo.Step();
            Component waits = null;

            for (var end : List.of(from, to)) {
                if (end.node != null)
                    continue;

                var other = end == from ? to : from;
                var then = new WireOrders.Then(List.of(new WireOrders.Then.Link(other.at, other.face, end == from, Optional.ofNullable(chosen))));
                var put = put(player, player.serverLevel(), end.at, end.face, tool, into, signal, then, mine);

                if (put.waits) {
                    waits = put.why;
                } else if (put.why != null) {
                    mine.rollBack(player);
                    return Result.no(put.why);
                }
            }

            mine.moveTo(step);

            // Whichever node comes last makes the link: WireHand#deliver.
            if (waits != null)
                return new Result(waits, true, null, null, false, Component.empty());

            var refused = new Component[1];
            from = from.node != null ? from : end(player, player.serverLevel(), new WireWheel.Spot(from.at.pos(), from.face), refused);
            to = to.node != null ? to : end(player, player.serverLevel(), new WireWheel.Spot(to.at.pos(), to.face), refused);

            if (from == null || to == null)
                return Result.no(refused[0]);
        }

        return join(player, from, to, kind, chosen == null, step);
    }

    /** Both have a node. */
    private static Result join(ServerPlayer player, End from, End to, Kind kind, boolean auto, WireUndo.Step step) {
        Box source = from.box(), target = to.box();
        var old = existing(player.server, from.net, source, to.net, target, kind, auto);

        if (old != null)
            return new Result(null, false, old.getKey(), old.getValue(), false, Component.empty());

        // A box added for this wire goes again when the wire cannot be made.
        var added = new ArrayList<Integer>();
        var refused = new Component[1];
        var place = from.net == to.net ? new Place(from.net, source.id(), target.id()) : across(player, from.net, source, to.net, target, added, refused);

        if (place == null)
            return Result.no(refused[0] != null ? refused[0] : WireHand.text("full"));

        var loop = reaches(place.host.graph, place.to, place.from, kind);
        refused[0] = WireManage.edit(player, place.host, WireEdit.connect(place.from, place.to, kind));
        var wire = find(place.host.graph, place.from, place.to, kind);

        if (wire == null) {
            added.forEach(place.host.graph::removeLinked);
            return Result.no(refused[0] != null ? refused[0] : WireHand.text("full"));
        }

        step.add(new WireUndo.Linked(place.host.id, wire.id(), List.copyOf(added)));
        var extra = Component.empty();

        if (loop)
            extra.append(" ").append(WireHand.text("loop").withStyle(ChatFormatting.YELLOW));

        // The engine takes from a storage network only what a list names.
        if (kind.filterable() && storage(from.net, source))
            extra.append(" ").append(WireHand.text("needs_filter").withStyle(ChatFormatting.YELLOW));

        return new Result(null, false, place.host, wire, true, extra);
    }

    /** "Barrel sends items to Chest, only Iron Ingot". */
    static MutableComponent sentence(Wire wire, Component from, Component to) {
        var what = word(wire.kind());

        if (wire.filter().isEmpty() || !wire.kind().filterable())
            return WireHand.text("links", from, what, to);

        return WireHand.text(wire.deny() ? "links.but" : "links.only", from, what, to, names(wire.kind(), wire.filter()));
    }

    static Component names(Kind kind, List<String> filter) {
        var names = Component.empty();

        for (var entry : filter.subList(0, Math.min(NAMES, filter.size())))
            names.append(names.getSiblings().isEmpty() ? "" : ", ").append(entryName(kind, entry));

        if (filter.size() > NAMES)
            names.append(" ").append(WireHand.text("more", filter.size() - NAMES));

        return names;
    }

    static Component word(Kind kind) {
        return WireHand.text("word." + WireHand.lower(kind));
    }

    private static Component entryName(Kind kind, String entry) {
        var type = entry.startsWith("#") ? null : Carrier.of(kind).byId(ResourceLocation.tryParse(entry));
        return type == null ? Component.literal(entry) : Carrier.of(kind).name(type);
    }

    // ---- between two networks

    /** Which of the two may use boxes of the other: there a wire between them can be. */
    private static List<WireNet> hosts(MinecraftServer server, WireNet net, WireNet there) {
        var hosts = new ArrayList<WireNet>();

        if (WireAccess.link(server, net, there.id) == LinkState.OK)
            hosts.add(net);

        if (WireAccess.link(server, there, net.id) == LinkState.OK)
            hosts.add(there);

        return hosts;
    }

    /** The box that stands for one of another network, or null. */
    private static @Nullable Box stands(WireNet host, WireNet other, Box box) {
        return host.graph.boxes().values().stream()
                .filter(b -> b.remote().filter(r -> r.network().equals(other.id) && r.boxes().contains(box.id())).isPresent()).findFirst().orElse(null);
    }

    private static @Nullable Place across(ServerPlayer player, WireNet from, Box source, WireNet to, Box target, List<Integer> added, Component[] refused) {
        var hosts = hosts(player.server, from, to);

        if (hosts.isEmpty())
            return null;

        var host = hosts.getFirst();
        var other = host == from ? to : from;
        var foreign = host == from ? target : source;
        var shown = stands(host, other, foreign);

        if (shown == null) {
            refused[0] = WireManage.edit(player, host, WireEdit.addLinked(other.id, foreign.id()));
            shown = stands(host, other, foreign);

            if (shown == null)
                return null;

            added.add(shown.id());
        }

        return host == from ? new Place(host, source.id(), shown.id()) : new Place(host, shown.id(), target.id());
    }

    /** The wire that is there already in that direction. With Auto, one of another kind counts too: Auto never adds a second. */
    private static @Nullable Map.Entry<WireNet, Wire> existing(MinecraftServer server, WireNet net, Box source, WireNet there, Box target, Kind kind, boolean auto) {
        Map.Entry<WireNet, Wire> found = null;

        for (var host : there == net ? List.of(net) : hosts(server, net, there)) {
            var from = host == net ? source : stands(host, net, source);
            var to = host == there ? target : stands(host, there, target);

            if (from == null || to == null)
                continue;

            for (var wire : host.graph.wires().values())
                if (wire.from() == from.id() && wire.to() == to.id()) {
                    if (wire.kind() == kind)
                        return Map.entry(host, wire);

                    // A signal is no answer to "whatever fits": Auto still adds what moves something.
                    if (auto && found == null && wire.kind().moves())
                        found = Map.entry(host, wire);
                }
        }

        return found;
    }

    static @Nullable Wire find(WireGraph graph, int from, int to, Kind kind) {
        return graph.wires().values().stream().filter(w -> w.from() == from && w.to() == to && w.kind() == kind).findFirst().orElse(null);
    }

    /** Whether something can already travel from one box to the other over wires of that kind. */
    private static boolean reaches(WireGraph graph, int from, int to, Kind kind) {
        var seen = new HashSet<Integer>(Set.of(from));
        var open = new ArrayDeque<Integer>(seen);

        while (!open.isEmpty()) {
            int box = open.poll();

            if (box == to)
                return true;

            for (var wire : graph.wires().values())
                if (wire.from() == box && wire.kind() == kind && wire.enabled() && seen.add(wire.to()))
                    open.add(wire.to());
        }

        return false;
    }

    // ---- boxes

    /** The nodes of a box, for one of another network those of the boxes it stands for: ask that network's graph for them. */
    static List<UUID> nodes(WireNet of, Box box) {
        if (box.remote().isEmpty())
            return box.nodes();

        return box.remote().get().boxes().stream().map(of.graph.boxes()::get).filter(java.util.Objects::nonNull).flatMap(b -> b.nodes().stream()).toList();
    }

    /** The same with the network they are in, which is null when it is gone. */
    private static @Nullable WireNet home(MinecraftServer server, WireNet net, Box box) {
        return box.remote().isEmpty() ? net : WireStore.get(server).net(box.remote().get().network());
    }

    /** What the loaded blocks of a box can hold. */
    static Can can(MinecraftServer server, WireNet net, Box box) {
        var can = new Can(EnumSet.noneOf(Kind.class), EnumSet.noneOf(Kind.class));
        var home = home(server, net, box);

        if (home == null)
            return can;

        for (var id : nodes(home, box)) {
            var node = home.graph.nodes().get(id);
            var level = node == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));

            if (can.main.size() < Kind.moving().size() && level != null && level.isLoaded(node.pos())) {
                can.all.addAll(WireNodePlacement.kinds(level, node.pos()));
                can.main.addAll(WireNodePlacement.purpose(level, node.pos()));
            }
        }

        return can;
    }

    private static boolean storage(WireNet net, Box box) {
        return box.nodes().stream().map(net.graph.nodes()::get).anyMatch(NodeRef::storageNetwork);
    }

    static Component blockName(ResourceLocation block) {
        return BuiltInRegistries.BLOCK.getOptional(block).map(b -> (Component) b.getName()).orElseGet(() -> Component.literal(block.toString()));
    }

    /** What a node is called: the name of its box, or its block. A group says so, as what happens to one happens to all. */
    static Component title(WireNet net, UUID node) {
        var box = net.graph.boxOf(node);
        var name = box.name().isEmpty() ? blockName(net.graph.nodes().get(node).block()) : Component.literal(box.name());
        return box.nodes().size() > 1 ? WireHand.text("group", name, box.nodes().size()) : name;
    }

    /** The same for a box that may be of another network; what the player may not know of that is only its name. */
    static Component title(MinecraftServer server, WireNet net, int id) {
        var box = net.graph.boxes().get(id);
        var home = home(server, net, box);
        var nodes = home == null ? List.<UUID>of() : nodes(home, box);

        if (!nodes.isEmpty())
            return title(home, nodes.getFirst());

        return Component.literal(box.name().isEmpty() ? "?" : box.name());
    }

    private WireLinks() {
    }
}
