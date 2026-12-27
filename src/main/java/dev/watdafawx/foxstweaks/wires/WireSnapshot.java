package dev.watdafawx.foxstweaks.wires;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.item.DyeColor;

/**
 * What the chart draws: one network, its graph, the nodes whose chunk is not loaded and what each wire is doing. Boxes of linked
 * networks are described in {@link WireGraph#linked()}.
 *
 * @param missing what is missing for crafting, by wire
 * @param open the chart should open; false only refreshes one already open
 * @param ack  the last change of this player that is in here, see {@link WireNetwork}
 */
public record WireSnapshot(Info info, WireGraph graph, Set<UUID> unloaded, Map<Integer, Status> status, Map<Integer, Component> missing, boolean open,
        int ack) {
    /**
     * A link of the shown network.
     *
     * @param by     who made it
     * @param access the player may edit the other network too
     */
    public record LinkInfo(UUID id, String name, DyeColor color, LinkState state, String by, boolean access) {
        static final Codec<LinkInfo> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(LinkInfo::id),
                Codec.STRING.fieldOf("name").forGetter(LinkInfo::name),
                DyeColor.CODEC.fieldOf("color").forGetter(LinkInfo::color),
                LinkState.CODEC.fieldOf("state").forGetter(LinkInfo::state),
                Codec.STRING.fieldOf("by").forGetter(LinkInfo::by),
                Codec.BOOL.fieldOf("access").forGetter(LinkInfo::access))
                .apply(i, LinkInfo::new));
    }

    /**
     * The network itself.
     *
     * @param teams  the server has FTB Teams
     * @param manage the player may delete it and decide who edits it
     * @param links  networks whose boxes can be used here
     * @param users  networks that use boxes of this one
     * @param tier   the level of the whole network
     */
    public record Info(UUID id, String name, DyeColor color, UUID owner, String ownerName, Map<UUID, String> members, boolean everyone, boolean team,
            boolean teams, boolean manage, List<LinkInfo> links, List<LinkInfo> users, Tier tier) {
        static final Codec<Info> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(Info::id),
                Codec.STRING.fieldOf("name").forGetter(Info::name),
                DyeColor.CODEC.fieldOf("color").forGetter(Info::color),
                UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(Info::owner),
                Codec.STRING.fieldOf("ownerName").forGetter(Info::ownerName),
                Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.STRING).fieldOf("members").forGetter(Info::members),
                Codec.BOOL.fieldOf("everyone").forGetter(Info::everyone),
                Codec.BOOL.fieldOf("team").forGetter(Info::team),
                Codec.BOOL.fieldOf("teams").forGetter(Info::teams),
                Codec.BOOL.fieldOf("manage").forGetter(Info::manage),
                LinkInfo.CODEC.listOf().fieldOf("links").forGetter(Info::links),
                LinkInfo.CODEC.listOf().fieldOf("users").forGetter(Info::users),
                Tier.CODEC.fieldOf("tier").forGetter(Info::tier))
                .apply(i, Info::new));
    }

    private static final Codec<Integer> NUMBER = Codec.STRING.xmap(Integer::parseInt, String::valueOf);

    public static final Codec<WireSnapshot> CODEC = RecordCodecBuilder.create(i -> i.group(
            Info.CODEC.fieldOf("info").forGetter(WireSnapshot::info),
            WireGraph.CODEC.fieldOf("graph").forGetter(WireSnapshot::graph),
            Codec.unboundedMap(NUMBER, Linked.CODEC).fieldOf("linked").forGetter(s -> s.graph.linked()),
            UUIDUtil.STRING_CODEC.listOf().fieldOf("unloaded").forGetter(s -> List.copyOf(s.unloaded)),
            Codec.unboundedMap(NUMBER, Codec.STRING.xmap(Status::valueOf, Status::name)).fieldOf("status").forGetter(WireSnapshot::status),
            Codec.unboundedMap(NUMBER, ComponentSerialization.CODEC).fieldOf("missing").forGetter(WireSnapshot::missing),
            Codec.BOOL.fieldOf("open").forGetter(WireSnapshot::open),
            Codec.INT.fieldOf("ack").forGetter(WireSnapshot::ack))
            .apply(i, (info, graph, linked, unloaded, status, missing, open, ack) -> {
                graph.linked(linked);
                return new WireSnapshot(info, graph, new HashSet<>(unloaded), new HashMap<>(status), new HashMap<>(missing), open, ack);
            }));

    /** Taken now, for that player. */
    static WireSnapshot of(WireNet net, net.minecraft.server.level.ServerPlayer player, boolean open, int ack) {
        var server = player.server;
        var store = WireStore.get(server);
        var graph = net.graph.copy();
        var linked = new HashMap<Integer, Linked>();
        var unloaded = new HashSet<UUID>();
        graph.boxes().values().forEach(box -> box.remote().ifPresent(remote -> linked.put(box.id(), linked(net, box, remote, player))));
        graph.linked(linked);

        java.util.stream.Stream.concat(graph.nodes().values().stream(), linked.values().stream().flatMap(l -> l.nodes().stream()))
                .filter(node -> !loaded(server, node)).forEach(node -> unloaded.add(node.id()));

        Function<WireNet, LinkInfo> user = n -> new LinkInfo(n.id, n.name(), n.color(), WireAccess.link(server, n, net.id), n.links.get(net.id).byName(),
                WireAccess.canEdit(n, player));
        var links = net.links.entrySet().stream().map(e -> {
            var other = store.net(e.getKey());
            return new LinkInfo(e.getKey(), other == null ? e.getValue().name() : other.name(), other == null ? DyeColor.GRAY : other.color(),
                    WireAccess.link(server, net, e.getKey()), e.getValue().byName(), other != null && WireAccess.canEdit(other, player));
        }).toList();
        var info = new Info(net.id, net.name(), net.color(), net.owner, net.ownerName, Map.copyOf(net.members), net.everyone(), net.team(),
                WireAccess.teams(), WireAccess.canManage(net, player), links, store.usersOf(net.id).stream().map(user).toList(), net.tier());
        return new WireSnapshot(info, graph, unloaded, new HashMap<>(store.status(net.id)), new HashMap<>(store.missing(net.id)), open, ack);
    }

    static boolean loaded(net.minecraft.server.MinecraftServer server, NodeRef node) {
        var level = server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, node.dimension()));
        return level != null && level.isLoaded(node.pos());
    }

    private static Linked linked(WireNet net, Box box, Box.Remote remote, net.minecraft.server.level.ServerPlayer player) {
        var other = WireStore.get(player.server).net(remote.network());
        var state = WireAccess.link(player.server, net, remote);

        if (other == null) {
            var link = net.links.get(remote.network());
            return new Linked(remote.network(), link == null ? "?" : link.name(), DyeColor.GRAY, box.name(), box.icon(), List.of(), 0, state, false);
        }

        var access = WireAccess.canEdit(other, player);
        var there = remote.boxes().stream().map(other.graph.boxes()::get).filter(java.util.Objects::nonNull).toList();
        var nodes = there.stream().flatMap(b -> b.nodes().stream()).map(other.graph.nodes()::get).filter(java.util.Objects::nonNull).toList();
        // A lone box keeps its name; parts of a group that was taken apart are still that group here.
        var first = there.size() == 1 ? there.getFirst() : box;
        var icon = !first.icon().isEmpty() ? first.icon() : nodes.isEmpty() ? box.icon() : nodes.getFirst().block().toString();
        return new Linked(other.id, other.name(), other.color(), first.name(), icon, access ? nodes : List.of(), nodes.size(), state, access);
    }

    /** The boxes of a network, for choosing which to use in another. */
    static Map<Integer, Linked> boxes(WireNet net) {
        var all = new java.util.LinkedHashMap<Integer, Linked>();

        for (var box : net.graph.boxes().values()) {
            if (box.remote().isPresent())
                continue;

            var nodes = box.nodes().stream().map(net.graph.nodes()::get).filter(java.util.Objects::nonNull).toList();
            all.put(box.id(), new Linked(net.id, net.name(), net.color(), box.name(), box.icon(), nodes, nodes.size(), LinkState.OK, true));
        }

        return all;
    }
}
