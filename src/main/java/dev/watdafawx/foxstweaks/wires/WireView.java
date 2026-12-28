package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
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

    /** One node: the side it was put on, and its box. */
    public record Point(BlockPos pos, Direction face, int box) {
        static final StreamCodec<ByteBuf, Point> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Point::pos, Direction.STREAM_CODEC, Point::face,
                ByteBufCodecs.VAR_INT, Point::box, Point::new);
    }

    /** What a link is to carry; empty: what both ends support. */
    static final StreamCodec<ByteBuf, Optional<Kind>> KIND = ByteBufCodecs.VAR_INT.map(
            i -> i < 1 || i > Kind.values().length ? Optional.empty() : Optional.of(Kind.values()[i - 1]).filter(Kind::available),
            kind -> kind.map(k -> k.ordinal() + 1).orElse(0));

    /** One wire. An end in another dimension, or one the player may not know, has no points. Not running: switched off or paused. The level is the one that counts. */
    public record Line(int id, int from, int to, Kind kind, boolean running, Tier tier) {
        static final StreamCodec<ByteBuf, Line> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Line::id, ByteBufCodecs.VAR_INT, Line::from,
                ByteBufCodecs.VAR_INT, Line::to, ByteBufCodecs.idMapper(i -> Kind.values()[Math.floorMod(i, Kind.values().length)], Kind::ordinal), Line::kind,
                ByteBufCodecs.BOOL, Line::running,
                ByteBufCodecs.idMapper(i -> Tier.values()[Math.floorMod(i, Tier.values().length)], Tier::ordinal), Line::tier, Line::new);
    }

    /** @param network whose links these are */
    public record Links(Optional<UUID> network, List<Point> points, List<Line> lines) implements CustomPacketPayload {
        public static final Links NONE = new Links(Optional.empty(), List.of(), List.of());
        public static final Type<Links> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_links"));
        public static final StreamCodec<ByteBuf, Links> CODEC = StreamCodec.composite(ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Links::network,
                Point.CODEC.apply(ByteBufCodecs.list()), Links::points,
                Line.CODEC.apply(ByteBufCodecs.list()), Links::lines, Links::new);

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
            else if (seen.containsKey(player.getUUID())) {
                WireHand.stop(player.getUUID());
                hand(player, seen.get(player.getUUID()), null);
            }
    }

    private static void update(ServerPlayer player) {
        var last = seen.computeIfAbsent(player.getUUID(), id -> new Seen());
        var held = WireHand.held(player);
        hand(player, last, held);

        var store = WireStore.get(player.server);
        var net = held != null ? store.net(held.network()) : store.currentOf(player);
        var dimension = player.level().dimension().location();
        var still = net == null ? Set.<Integer>of() : stopped(store, net);
        Object stamp = net == null ? List.of() : List.of(net.id, dimension, still, WireHub.stamp(net, player));

        if (stamp.equals(last.stamp))
            return;

        last.stamp = stamp;
        WireNetwork.send(player, net == null ? Links.NONE : links(net, player, dimension, still));
    }

    private static void hand(ServerPlayer player, Seen last, @Nullable Held held) {
        var hand = new Hand(Optional.ofNullable(held));

        if (hand.equals(last.hand))
            return;

        last.hand = hand;
        WireNetwork.send(player, hand);
    }

    /** A signal wire runs while there is a signal. */
    private static Set<Integer> stopped(WireStore store, WireNet net) {
        var status = store.status(net.id);
        var still = new HashSet<Integer>();

        for (var wire : net.graph.wires().values())
            if (!wire.enabled() || status.get(wire.id()) == Status.PAUSED || !wire.kind().moves() && status.get(wire.id()) != Status.MOVING)
                still.add(wire.id());

        return still;
    }

    private static Links links(WireNet net, ServerPlayer player, ResourceLocation dimension, Set<Integer> still) {
        var points = new ArrayList<Point>();
        var here = new HashSet<Integer>();

        for (var box : net.graph.boxes().values())
            for (var node : nodes(net, box, player))
                if (node.dimension().equals(dimension)) {
                    points.add(new Point(node.pos(), node.face(), box.id()));
                    here.add(box.id());
                }

        var lines = net.graph.wires().values().stream().filter(w -> w.kind().available() && (here.contains(w.from()) || here.contains(w.to())))
                .map(w -> new Line(w.id(), w.from(), w.to(), w.kind(), !still.contains(w.id()), w.kind().moves() ? w.tier().max(net.tier()) : Tier.BASIC)).toList();
        return new Links(Optional.of(net.id), List.copyOf(points), lines);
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
