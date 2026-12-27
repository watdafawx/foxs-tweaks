package dev.watdafawx.foxstweaks.wires;

import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The chart's three packets: ask for it, change it, here it is. All optional. */
public final class WireNetwork {
    /** Set by the client half; runs on the client thread. */
    public static Consumer<WireSnapshot> onSnapshot = snapshot -> {
    };

    public record Request(boolean open) implements CustomPacketPayload {
        public static final Type<Request> TYPE = named("wires_request");
        public static final StreamCodec<ByteBuf, Request> CODEC = ByteBufCodecs.BOOL.map(Request::new, Request::open);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Edit(WireEdit edit) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = named("wires_edit");
        public static final StreamCodec<ByteBuf, Edit> CODEC = ByteBufCodecs.fromCodec(WireEdit.CODEC).map(Edit::new, Edit::edit);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    public record Snapshot(WireSnapshot data) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = named("wires_snapshot");
        // A full graph is far past the default NBT size limit.
        public static final StreamCodec<ByteBuf, Snapshot> CODEC = ByteBufCodecs
                .fromCodec(WireSnapshot.CODEC, () -> net.minecraft.nbt.NbtAccounter.unlimitedHeap()).map(Snapshot::new, Snapshot::data);

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                send(player, payload.open());
        }));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player))
                return;

            var store = WireStore.get(player.server);
            payload.edit().apply(store.graph(player.getUUID()));
            store.setDirty();
            send(player, false);
        }));
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC,
                (payload, context) -> context.enqueueWork(() -> onSnapshot.accept(payload.data())));
    }

    /** Sends a player their own chart. */
    public static void send(ServerPlayer player, boolean open) {
        if (!player.connection.hasChannel(Snapshot.TYPE))
            return;

        var store = WireStore.get(player.server);
        var owner = player.getUUID();
        var graph = store.graph(owner);
        var unloaded = new HashSet<UUID>();

        for (var node : graph.nodes().values()) {
            var level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));

            if (level == null || !level.isLoaded(node.pos()))
                unloaded.add(node.id());
        }

        PacketDistributor.sendToPlayer(player, new Snapshot(new WireSnapshot(graph, unloaded, store.status(owner), open)));
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path));
    }

    private WireNetwork() {
    }
}
