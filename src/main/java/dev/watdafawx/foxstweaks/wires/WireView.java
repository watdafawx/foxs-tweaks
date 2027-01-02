package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.engine.WireEngine;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * What a player with the Wire Tool in hand sees in the world: the links of the network they work with, and the node they hold. Sent
 * only to them, only for networks they may edit, only for their dimension, and only when it changed.
 */
public final class WireView {
    /** Often enough to feel immediate after a click. */
    private static final int EVERY = 2;
    /** The same for what the wires are at. In a big network something always changes: half as many packets with twice as much in each are cheaper. */
    private static final int STATES = 4;
    /** In ticks: how long a wire counts as moving after it did, and how long the picture of what it moves stays the same. */
    private static final int HOLD = 24, CARGO = 40;

    /** One node: the side it was put on, and its box. */
    public record Point(BlockPos pos, Direction face, int box) {
        static final StreamCodec<ByteBuf, Point> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Point::pos, Direction.STREAM_CODEC, Point::face,
                ByteBufCodecs.VAR_INT, Point::box, Point::new);
    }

    /** What a link is to carry; empty: what both ends support. */
    static final StreamCodec<ByteBuf, Optional<Kind>> KIND = ByteBufCodecs.VAR_INT.map(
            i -> i < 1 || i > Kind.values().length ? Optional.empty() : Optional.of(Kind.values()[i - 1]).filter(Kind::available),
            kind -> kind.map(k -> k.ordinal() + 1).orElse(0));

    /**
     * What a wire is at now.
     *
     * @param status {@link Status#MOVING} stays for a second after the last thing moved, or a slow wire would flicker
     * @param cargo  the last thing it moved, else what its filter names first: an id or a tag, empty for neither
     * @param why    what it lacks for crafting
     */
    public record Doing(Status status, String cargo, Optional<Component> why) {
        static final StreamCodec<RegistryFriendlyByteBuf, Doing> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Status.values()[Math.floorMod(i, Status.values().length)], Status::ordinal), Doing::status,
                ByteBufCodecs.STRING_UTF8, Doing::cargo, ByteBufCodecs.optional(ComponentSerialization.TRUSTED_STREAM_CODEC), Doing::why, Doing::new);
    }

    /** One wire. An end in another dimension, or one the player may not know, has no points. The level is the one that counts. */
    public record Line(int id, int from, int to, Kind kind, Tier tier, Doing doing) {
        static final StreamCodec<RegistryFriendlyByteBuf, Line> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Line::id, ByteBufCodecs.VAR_INT, Line::from,
                ByteBufCodecs.VAR_INT, Line::to, ByteBufCodecs.idMapper(i -> Kind.values()[Math.floorMod(i, Kind.values().length)], Kind::ordinal), Line::kind,
                ByteBufCodecs.idMapper(i -> Tier.values()[Math.floorMod(i, Tier.values().length)], Tier::ordinal), Line::tier, Doing.CODEC, Line::doing, Line::new);

        /** Not switched off or paused; a redstone wire runs while there is a signal. */
        public boolean running() {
            return doing.status != Status.OFF && doing.status != Status.PAUSED && (kind.moves() || doing.status == Status.MOVING);
        }

        public Line with(Doing now) {
            return new Line(id, from, to, kind, tier, now);
        }
    }

    /** What some of the wires of that network are at now. The rest did not change. */
    public record States(UUID network, Map<Integer, Doing> wires) implements CustomPacketPayload {
        public static final Type<States> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_states"));
        public static final StreamCodec<RegistryFriendlyByteBuf, States> CODEC = StreamCodec.composite(UUIDUtil.STREAM_CODEC, States::network,
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.VAR_INT, Doing.CODEC), States::wires, States::new);

        @Override
        public Type<States> type() {
            return TYPE;
        }
    }

    /** @param network whose links these are */
    public record Links(Optional<UUID> network, List<Point> points, List<Line> lines, Map<Integer, List<ResourceLocation>> away) implements CustomPacketPayload {
        public Links(Optional<UUID> network, List<Point> points, List<Line> lines) {
            this(network, points, lines, Map.of());
        }

        public static final Links NONE = new Links(Optional.empty(), List.of(), List.of());
        public static final Type<Links> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_links"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Links> CODEC = StreamCodec.composite(ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Links::network,
                Point.CODEC.apply(ByteBufCodecs.list()), Links::points,
                Line.CODEC.apply(ByteBufCodecs.list()), Links::lines,
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.VAR_INT, ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list())), Links::away, Links::new);

        @Override
        public Type<Links> type() {
            return TYPE;
        }
    }

    /** The node a player collects into or sends from. {@code sends}: blocks clicked next receive from it, else they feed it. */
    public record Held(UUID network, ResourceLocation dimension, BlockPos pos, Direction face, Component name, boolean sends) {
        static final StreamCodec<RegistryFriendlyByteBuf, Held> CODEC = StreamCodec.composite(UUIDUtil.STREAM_CODEC, Held::network,
                ResourceLocation.STREAM_CODEC, Held::dimension, BlockPos.STREAM_CODEC, Held::pos, Direction.STREAM_CODEC, Held::face,
                ComponentSerialization.TRUSTED_STREAM_CODEC, Held::name, ByteBufCodecs.BOOL, Held::sends, Held::new);
    }

    public record Hand(Optional<Held> held) implements CustomPacketPayload {
        public static final Type<Hand> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_hand"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Hand> CODEC = ByteBufCodecs.optional(Held.CODEC).map(Hand::new, Hand::held);

        @Override
        public Type<Hand> type() {
            return TYPE;
        }
    }

    /** From the client, while it collects or sends: what the next links carry. */
    public record Choose(Optional<Kind> kind) implements CustomPacketPayload {
        public static final Type<Choose> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_choose"));
        public static final StreamCodec<ByteBuf, Choose> CODEC = KIND.map(Choose::new, Choose::kind);

        @Override
        public Type<Choose> type() {
            return TYPE;
        }
    }

    /** What a client was told last. */
    private static final class Seen {
        Object stamp;
        Hand hand = new Hand(Optional.empty());
        /** By wire: what the client believes, and since when it shows that cargo. */
        final Map<Integer, Doing> doing = new HashMap<>();
        final Map<Integer, Integer> since = new HashMap<>();
    }

    private static final Map<UUID, Seen> seen = new HashMap<>();

    static void init() {
        NeoForge.EVENT_BUS.addListener(WireView::tick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> seen.remove(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> seen.remove(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> seen.clear());
    }

    public static boolean holdsTool(Player player) {
        return player.getMainHandItem().is(WireNodes.WIRE_TOOL_ITEM.get()) || player.getOffhandItem().is(WireNodes.WIRE_TOOL_ITEM.get());
    }

    private static void tick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % EVERY != 0)
            return;

        for (var player : List.copyOf(event.getServer().getPlayerList().getPlayers()))
            if (holdsTool(player))
                update(player);
            else if (WireHand.hasHeld(player.getUUID())
                    && player.getInventory().items.stream().noneMatch(stack -> stack.is(WireNodes.WIRE_TOOL_ITEM.get()))) {
                WireHand.stop(player.getUUID());
                hand(player, seen.computeIfAbsent(player.getUUID(), id -> new Seen()), null);
            }
    }

    private static void update(ServerPlayer player) {
        var last = seen.computeIfAbsent(player.getUUID(), id -> new Seen());
        var held = WireHand.held(player);
        hand(player, last, held);

        var store = WireStore.get(player.server);
        var net = held != null ? store.net(held.network()) : store.currentOf(player);
        var dimension = player.level().dimension().location();
        Object stamp = net == null ? List.of() : List.of(net.id, dimension, WireHub.stamp(net, player));

        if (stamp.equals(last.stamp)) {
            // Not all players in the same tick.
            if (net != null && (player.server.getTickCount() / EVERY + player.getId()) % (STATES / EVERY) == 0)
                states(player, last, store, net);

            return;
        }

        last.stamp = stamp;
        last.doing.clear();
        last.since.clear();
        WireNetwork.send(player, net == null ? Links.NONE : links(net, player, dimension, last));
    }

    /** Only what changed: in a big network something always does. */
    private static void states(ServerPlayer player, Seen last, WireStore store, WireNet net) {
        Map<Integer, Doing> changed = null;
        var look = new Look(player.server, store, net, last);

        for (var before : last.doing.entrySet()) {
            var wire = net.graph.wires().get(before.getKey());
            var now = wire == null ? null : look.at(wire, before.getValue());

            if (now != null && now != before.getValue()) {
                before.setValue(now);

                if (changed == null)
                    changed = new HashMap<>();

                changed.put(wire.id(), now);
            }
        }

        if (changed != null)
            WireNetwork.send(player, new States(net.id, changed));
    }

    /** What the wires of a network are at, for one player in one tick. */
    private static final class Look {
        private final int now;
        private final Seen last;
        private final Map<Integer, Status> status;
        private final Map<Integer, Component> missing;
        private final Map<Integer, WireEngine.Trace> traces;

        Look(MinecraftServer server, WireStore store, WireNet net, Seen last) {
            now = server.getTickCount();
            this.last = last;
            status = store.status(net.id);
            missing = store.missing(net.id);
            traces = WireEngine.traces(net.id);
        }

        /** @return {@code before} itself when nothing changed */
        Doing at(Wire wire, @Nullable Doing before) {
            var status = wire.enabled() ? this.status.getOrDefault(wire.id(), Status.IDLE) : Status.OFF;
            var trace = traces.get(wire.id());

            if (trace != null && now - trace.at < HOLD && status != Status.OFF && status != Status.PAUSED && status != Status.SLOT_GONE)
                status = Status.MOVING;

            var cargo = wire.kind() == Kind.SOUL ? Integer.toString(wire.boost()) : trace != null && !trace.cargo.isEmpty() ? trace.cargo : wire.kind().filterable() && !wire.deny() && !wire.filter().isEmpty() ? wire.filter().getFirst() : "";

            // A wire that empties a full chest moves something else every time.
            if (before != null && !cargo.equals(before.cargo)) {
                if (now - last.since.getOrDefault(wire.id(), now - CARGO) < CARGO)
                    cargo = before.cargo;
                else
                    last.since.put(wire.id(), now);
            }

            if (before != null && status == before.status && status != Status.MISSING && status != Status.SLOT_GONE && cargo.equals(before.cargo))
                return before;

            var next = new Doing(status, cargo, status == Status.MISSING || status == Status.SLOT_GONE ? Optional.ofNullable(missing.get(wire.id())) : Optional.empty());
            return next.equals(before) ? before : next;
        }
    }

    private static void hand(ServerPlayer player, Seen last, @Nullable Held held) {
        var hand = new Hand(Optional.ofNullable(held));

        if (hand.equals(last.hand))
            return;

        last.hand = hand;
        WireNetwork.send(player, hand);
    }

    private static Links links(WireNet net, ServerPlayer player, ResourceLocation dimension, Seen last) {
        var store = WireStore.get(player.server);
        var points = new ArrayList<Point>();
        var here = new HashSet<Integer>();
        var away = new HashMap<Integer, List<ResourceLocation>>();

        for (var box : net.graph.boxes().values())
            for (var node : nodes(net, box, player))
                if (node.dimension().equals(dimension)) {
                    points.add(new Point(node.pos(), node.face(), box.id()));
                    here.add(box.id());
                } else {
                    // Same access check as local points. Never send remote positions or load chunks.
                    var dimensions = away.computeIfAbsent(box.id(), id -> new ArrayList<>());
                    if (!dimensions.contains(node.dimension()))
                        dimensions.add(node.dimension());
                }

        var look = new Look(player.server, store, net, last);
        var lines = net.graph.wires().values().stream().filter(w -> w.kind().available() && (here.contains(w.from()) || here.contains(w.to())))
                .map(w -> new Line(w.id(), w.from(), w.to(), w.kind(), w.kind().moves() ? w.tier().max(net.tier()) : Tier.BASIC, look.at(w, null))).toList();
        lines.forEach(line -> last.doing.put(line.id(), line.doing()));
        return new Links(Optional.of(net.id), List.copyOf(points), lines, away);
    }

    /** The nodes of a box as far as that player may know them: those of another network only with access there. */
    private static List<NodeRef> nodes(WireNet net, Box box, ServerPlayer player) {
        var from = net;

        if (box.remote().isPresent()) {
            from = WireStore.get(player.server).net(box.remote().get().network());

            if (from == null || !WireAccess.canEdit(from, player))
                return List.of();
        }

        var there = from;
        return WireLinks.nodes(there, box).stream().map(there.graph.nodes()::get).filter(java.util.Objects::nonNull).toList();
    }

    private WireView() {
    }
}
