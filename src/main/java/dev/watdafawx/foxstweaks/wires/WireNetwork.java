package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.engine.SlotProbe;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * The chart's packets, all optional. A client says which network it looks at ({@link Request}), what to change in its graph
 * ({@link Edit}) and what to do with the network itself ({@link Manage}); the server answers with a {@link Snapshot}, also when
 * someone else changed something. Every change has a number, and a snapshot says up to which one it goes ({@link WireSnapshot#ack}):
 * that is how a chart knows an older picture from a newer one. Nothing a client sends is believed, see {@link WireAccess}.
 */
public final class WireNetwork {
    /** Set by the client half; they run on the client thread. */
    public static Consumer<WireSnapshot> onSnapshot = snapshot -> {
    };
    public static Consumer<Networks> onNetworks = networks -> {
    };
    public static BiConsumer<UUID, Map<Integer, Linked>> onBoxes = (network, boxes) -> {
    };
    public static Consumer<Component> onNotice = text -> {
    };
    public static Consumer<WireView.Links> onLinks = links -> {
    };
    public static Consumer<WireView.States> onStates = states -> {
    };
    public static Consumer<WireView.Hand> onHand = hand -> {
    };

    public static Consumer<List<WireWheel.Stock>> onStored = levels -> {
    };
    public static Consumer<SlotView.Slots> onSlots = slots -> {
    };
    public static Consumer<SlotView.Picking> onPicking = picking -> {
    };
    public static Consumer<WireWheel.Menu> onMenu = menu -> {
    };

    public enum Look {
        /** Refresh what is on screen. */
        KEEP, OPEN, CLOSE
    }

    /** @param network empty: the one used last */
    public record Request(Look look, Optional<UUID> network, int number) implements CustomPacketPayload {
        public static final Type<Request> TYPE = named("wires_request");
        public static final StreamCodec<ByteBuf, Request> CODEC = ByteBufCodecs.fromCodec(RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.xmap(Look::valueOf, Look::name).fieldOf("look").forGetter(Request::look),
                UUIDUtil.STRING_CODEC.optionalFieldOf("network").forGetter(Request::network),
                Codec.INT.fieldOf("number").forGetter(Request::number))
                .apply(i, Request::new)));

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Edit(UUID network, int number, WireEdit edit) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = named("wires_edit");
        public static final StreamCodec<ByteBuf, Edit> CODEC = ByteBufCodecs.fromCodec(RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Edit::network),
                Codec.INT.fieldOf("number").forGetter(Edit::number),
                WireEdit.CODEC.fieldOf("edit").forGetter(Edit::edit))
                .apply(i, Edit::new)));

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    /** See {@link WireManage.Op} for what the fields mean. */
    public record Manage(UUID network, int number, WireManage.Op op, String text, Optional<UUID> other, boolean on) implements CustomPacketPayload {
        public static final Type<Manage> TYPE = named("wires_manage");
        public static final StreamCodec<ByteBuf, Manage> CODEC = ByteBufCodecs.fromCodec(RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Manage::network),
                Codec.INT.fieldOf("number").forGetter(Manage::number),
                Codec.STRING.xmap(WireManage.Op::valueOf, WireManage.Op::name).fieldOf("op").forGetter(Manage::op),
                Codec.STRING.fieldOf("text").forGetter(Manage::text),
                UUIDUtil.STRING_CODEC.optionalFieldOf("other").forGetter(Manage::other),
                Codec.BOOL.fieldOf("on").forGetter(Manage::on))
                .apply(i, Manage::new)));

        @Override
        public Type<Manage> type() {
            return TYPE;
        }
    }

    /** Asks for the boxes of a network, to use some of them in another. */
    public record Browse(UUID network) implements CustomPacketPayload {
        public static final Type<Browse> TYPE = named("wires_browse");
        public static final StreamCodec<ByteBuf, Browse> CODEC = UUIDUtil.STREAM_CODEC.map(Browse::new, Browse::network);

        @Override
        public Type<Browse> type() {
            return TYPE;
        }
    }

    public record Boxes(UUID network, Map<Integer, Linked> boxes) implements CustomPacketPayload {
        public static final Type<Boxes> TYPE = named("wires_boxes");
        public static final StreamCodec<ByteBuf, Boxes> CODEC = big(RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(Boxes::network),
                Codec.unboundedMap(Codec.STRING.xmap(Integer::parseInt, String::valueOf), Linked.CODEC).fieldOf("boxes").forGetter(Boxes::boxes))
                .apply(i, Boxes::new)));

        @Override
        public Type<Boxes> type() {
            return TYPE;
        }
    }

    /** Asks what the ME storage the player's Wire Tool is linked to has of the upgrades. */
    public record AskStored() implements CustomPacketPayload {
        public static final Type<AskStored> TYPE = named("wires_ask_stored");
        public static final StreamCodec<ByteBuf, AskStored> CODEC = StreamCodec.unit(new AskStored());

        @Override
        public Type<AskStored> type() {
            return TYPE;
        }
    }

    /** One of each of {@link Tier#UPGRADES}. */
    public record Stored(List<WireWheel.Stock> levels) implements CustomPacketPayload {
        public static final Type<Stored> TYPE = named("wires_stored");
        public static final StreamCodec<ByteBuf, Stored> CODEC = WireWheel.Stock.CODEC.apply(ByteBufCodecs.list()).map(Stored::new, Stored::levels);

        @Override
        public Type<Stored> type() {
            return TYPE;
        }
    }

    public record Snapshot(WireSnapshot data) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = named("wires_snapshot");
        public static final StreamCodec<ByteBuf, Snapshot> CODEC = big(WireSnapshot.CODEC).map(Snapshot::new, Snapshot::data);

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }
    }

    /** The networks a player may edit and the one their wire items work with. Known without an open chart: for the frames on blocks. */
    public record Networks(List<Entry> all, Optional<UUID> current) implements CustomPacketPayload {
        /** @param operator only editable because the player is an operator */
        public record Entry(UUID id, String name, DyeColor color, String owner, boolean mine, boolean operator) {
            static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                    UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(Entry::id),
                    Codec.STRING.fieldOf("name").forGetter(Entry::name),
                    DyeColor.CODEC.fieldOf("color").forGetter(Entry::color),
                    Codec.STRING.fieldOf("owner").forGetter(Entry::owner),
                    Codec.BOOL.fieldOf("mine").forGetter(Entry::mine),
                    Codec.BOOL.fieldOf("operator").forGetter(Entry::operator))
                    .apply(i, Entry::new));
        }

        public static final Type<Networks> TYPE = named("wires_networks");
        public static final StreamCodec<ByteBuf, Networks> CODEC = big(RecordCodecBuilder.create(i -> i.group(
                Entry.CODEC.listOf().fieldOf("all").forGetter(Networks::all),
                UUIDUtil.STRING_CODEC.optionalFieldOf("current").forGetter(Networks::current))
                .apply(i, Networks::new)));

        @Override
        public Type<Networks> type() {
            return TYPE;
        }
    }

    /** Something to tell the player: in the chart while it is open. */
    public record Notice(Component text) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = named("wires_notice");
        public static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = ComponentSerialization.TRUSTED_STREAM_CODEC.map(Notice::new, Notice::text);

        @Override
        public Type<Notice> type() {
            return TYPE;
        }
    }

    /** From the server: a full graph is far past the default size limit. */
    private static <T> StreamCodec<ByteBuf, T> big(Codec<T> codec) {
        return ByteBufCodecs.fromCodec(codec, NbtAccounter::unlimitedHeap);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("5").optional();
        toServer(registrar, Request.TYPE, Request.CODEC, WireNetwork::handle);
        toServer(registrar, Edit.TYPE, Edit.CODEC, WireNetwork::handle);
        toServer(registrar, Manage.TYPE, Manage.CODEC, WireNetwork::handle);
        toServer(registrar, Browse.TYPE, Browse.CODEC, WireNetwork::handle);
        toServer(registrar, AskStored.TYPE, AskStored.CODEC, WireNetwork::handle);
        toServer(registrar, SlotView.Ask.TYPE, SlotView.Ask.CODEC, WireNetwork::handle);
        toServer(registrar, SlotView.Pick.TYPE, SlotView.Pick.CODEC, WireNetwork::handle);
        toServer(registrar, WireView.Choose.TYPE, WireView.Choose.CODEC, WireHand::handle);
        toServer(registrar, WireWheel.Pull.TYPE, WireWheel.Pull.CODEC, WireHand::handle);
        toServer(registrar, WireWheel.Act.TYPE, WireWheel.Act.CODEC, WireHand::handle);
        registrar.playToClient(WireWheel.Menu.TYPE, WireWheel.Menu.CODEC, (payload, context) -> context.enqueueWork(() -> onMenu.accept(payload)));
        registrar.playToClient(WireView.Links.TYPE, WireView.Links.CODEC, (payload, context) -> context.enqueueWork(() -> onLinks.accept(payload)));
        registrar.playToClient(WireView.States.TYPE, WireView.States.CODEC, (payload, context) -> context.enqueueWork(() -> onStates.accept(payload)));
        registrar.playToClient(WireView.Hand.TYPE, WireView.Hand.CODEC, (payload, context) -> context.enqueueWork(() -> onHand.accept(payload)));
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (payload, context) -> context.enqueueWork(() -> onSnapshot.accept(payload.data())));
        registrar.playToClient(Networks.TYPE, Networks.CODEC, (payload, context) -> context.enqueueWork(() -> onNetworks.accept(payload)));
        registrar.playToClient(Boxes.TYPE, Boxes.CODEC, (payload, context) -> context.enqueueWork(() -> onBoxes.accept(payload.network(), payload.boxes())));
        registrar.playToClient(Stored.TYPE, Stored.CODEC, (payload, context) -> context.enqueueWork(() -> onStored.accept(payload.levels())));
        registrar.playToClient(SlotView.Picking.TYPE, SlotView.Picking.CODEC, (payload, context) -> context.enqueueWork(() -> onPicking.accept(payload)));
        registrar.playToClient(SlotView.Slots.TYPE, SlotView.Slots.CODEC, (payload, context) -> context.enqueueWork(() -> onSlots.accept(payload)));
        registrar.playToClient(Notice.TYPE, Notice.CODEC, (payload, context) -> context.enqueueWork(() -> onNotice.accept(payload.text())));
    }

    private static <T extends CustomPacketPayload> void toServer(net.neoforged.neoforge.network.registration.PayloadRegistrar registrar,
            CustomPacketPayload.Type<T> type, StreamCodec<ByteBuf, T> codec, BiConsumer<ServerPlayer, T> handler) {
        registrar.playToServer(type, codec, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                handler.accept(player, payload);
        }));
    }

    public static void handle(ServerPlayer player, Request payload) {
        if (payload.look == Look.CLOSE) {
            WireHub.close(player);
            return;
        }

        var store = WireStore.get(player.server);
        var net = store.net(payload.network.orElse(null));

        if (net != null && WireAccess.canEdit(net, player))
            store.use(player, net);
        else if (payload.look == Look.OPEN && payload.network.isPresent())
            tell(player, Component.translatable(net == null ? "foxstweaks.wires.gone" : "foxstweaks.wires.no_access", net == null ? "" : net.name()));

        // A refresh of a network that is gone or out of reach is answered by the hub, which also says why.
        if (payload.look == Look.OPEN)
            WireHub.show(player, store.current(player), true, payload.number);
        else
            WireHub.keep(player, payload.number);
    }

    public static void handle(ServerPlayer player, Edit payload) {
        var net = WireStore.get(player.server).net(payload.network);
        var refused = net == null ? Component.translatable("foxstweaks.wires.gone") : WireManage.edit(player, net, payload.edit);
        answer(player, payload.number, refused);
    }

    public static void handle(ServerPlayer player, Manage payload) {
        var refused = WireManage.run(player, payload.network, payload.op, payload.text, payload.other.orElse(null), payload.on);

        // The chart goes to the network that was just made.
        if (refused == null && payload.op == WireManage.Op.CREATE)
            WireHub.show(player, WireStore.get(player.server).current(player), false, payload.number);

        answer(player, payload.number, refused);
    }

    public static void handle(ServerPlayer player, Browse payload) {
        var net = WireStore.get(player.server).net(payload.network);

        if (net != null && WireAccess.canEdit(net, player))
            send(player, new Boxes(net.id, WireSnapshot.boxes(net)));
    }

    public static void handle(ServerPlayer player, AskStored payload) {
        var me = MeLink.find(player);
        send(player, new Stored(Tier.UPGRADES.stream().map(tier -> WireManage.stored(me, tier)).toList()));
    }

    public static void handle(ServerPlayer player, SlotView.Pick payload) {
        var net = WireStore.get(player.server).net(payload.of().network());
        var wire = net == null || !WireAccess.canEdit(net, player) ? null : net.graph.wires().get(payload.of().wire());

        if (wire != null && wire.kind() == Kind.ITEM && WireManage.usable(player, net, wire.from()) == null && WireManage.usable(player, net, wire.to()) == null)
            SlotProbe.pick(player, net, wire, payload.of());
        else
            send(player, new SlotView.Picking(payload.of(), -1, List.of(), List.of()));
    }

    public static void handle(ServerPlayer player, SlotView.Ask payload) {
        var net = WireStore.get(player.server).net(payload.network());
        var wire = net == null || !WireAccess.canEdit(net, player) ? null : net.graph.wires().get(payload.wire());

        if (wire != null && wire.kind() == Kind.ITEM && WireManage.usable(player, net, wire.from()) == null && WireManage.usable(player, net, wire.to()) == null)
            send(player, SlotProbe.answer(player, net, wire, payload));
    }

    private static void answer(ServerPlayer player, int number, @Nullable Component refused) {
        if (refused != null)
            tell(player, refused);

        WireHub.keep(player, number);
    }

    public static void tell(ServerPlayer player, Component text) {
        send(player, new Notice(text));
    }

    /** Opens the chart for a player: that network, or the one they used last. */
    public static void open(ServerPlayer player, @Nullable WireNet net) {
        var store = WireStore.get(player.server);

        if (net != null)
            store.use(player, net);

        WireHub.show(player, net != null ? net : store.current(player), true, 0);
    }

    public static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection != null && player.connection.hasChannel(payload.type()))
            PacketDistributor.sendToPlayer(player, payload);
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path));
    }

    private WireNetwork() {
    }
}
