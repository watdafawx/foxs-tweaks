package dev.watdafawx.foxstweaks.lnet;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Payloads of Fox's screens for Logistics Networks. Registered only when that mod is loaded. */
public final class LnetNetwork {
    private LnetNetwork() {
    }

    /** Set by the client; the server never calls it. */
    public static Consumer<LnetView> client = view -> {
    };

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, name));
    }

    /** The network of {@code node} if given, else {@code network}, else the player's first. */
    public record Request(Optional<UUID> network, Optional<UUID> node) implements CustomPacketPayload {
        public static final Type<Request> TYPE = id("lnet_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Request::network,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Request::node, Request::new);

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Data(LnetView view) implements CustomPacketPayload {
        public static final Type<Data> TYPE = id("lnet_data");
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC = LnetView.CODEC.map(Data::new, Data::view);

        @Override
        public Type<Data> type() {
            return TYPE;
        }
    }

    /** Opens the mod's own node screen on a channel, from anywhere in the node's dimension. */
    public record Open(UUID node, int channel) implements CustomPacketPayload {
        public static final Type<Open> TYPE = id("lnet_open");
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Open::node, ByteBufCodecs.VAR_INT, Open::channel, Open::new);

        @Override
        public Type<Open> type() {
            return TYPE;
        }
    }

    /** A name of our own. Unlike the mod's label it never copies settings between nodes. */
    public record Rename(UUID node, String name) implements CustomPacketPayload {
        public static final Type<Rename> TYPE = id("lnet_rename");
        public static final StreamCodec<RegistryFriendlyByteBuf, Rename> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Rename::node, ByteBufCodecs.STRING_UTF8, Rename::name, Rename::new);

        @Override
        public Type<Rename> type() {
            return TYPE;
        }
    }

    public record Highlight(UUID node) implements CustomPacketPayload {
        public static final Type<Highlight> TYPE = id("lnet_highlight");
        public static final StreamCodec<RegistryFriendlyByteBuf, Highlight> CODEC =
                StreamCodec.composite(UUIDUtil.STREAM_CODEC, Highlight::node, Highlight::new);

        @Override
        public Type<Highlight> type() {
            return TYPE;
        }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(LnetNetwork::register);
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (p, c) -> LnetServer.request((ServerPlayer) c.player(), p));
        registrar.playToServer(Open.TYPE, Open.CODEC, (p, c) -> LnetServer.open((ServerPlayer) c.player(), p));
        registrar.playToServer(Rename.TYPE, Rename.CODEC, (p, c) -> LnetServer.rename((ServerPlayer) c.player(), p));
        registrar.playToServer(Highlight.TYPE, Highlight.CODEC, (p, c) -> LnetServer.highlight((ServerPlayer) c.player(), p));
        registrar.playToClient(Data.TYPE, Data.CODEC, (p, c) -> client.accept(p.view()));
    }
}
