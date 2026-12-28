package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * For headless checks: a player the server really logged in, in its player list, with a connection that ends in memory instead of at
 * a client. What the server sends can be read back. The game drops it after about 15 seconds, as nobody answers its
 * pings, unless {@link #stay} is called every tick.
 */
final class ScriptedPlayer {
    final ServerPlayer player;
    private final EmbeddedChannel channel;
    private final Connection connection;
    private final List<Object> received = new ArrayList<>();

    ScriptedPlayer(MinecraftServer server, String name) {
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name), false);
        player = new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
        connection = new Connection(PacketFlow.SERVERBOUND);
        channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        received.clear();
    }

    UUID id() {
        return player.getUUID();
    }

    void leave() {
        player.server.getPlayerList().remove(player);
    }

    private void drain() {
        channel.runPendingTasks();

        for (Object message; (message = channel.readOutbound()) != null;)
            add(message);
    }

    private void add(Object message) {
        if (message instanceof BundlePacket<?> bundle)
            bundle.subPackets().forEach(this::add);
        else if (message instanceof ClientboundCustomPayloadPacket custom)
            received.add(custom.payload());
        else if (message instanceof ClientboundAddEntityPacket || message instanceof ClientboundSystemChatPacket || message instanceof ClientboundKeepAlivePacket)
            received.add(message);
    }

    /** Answers the pings that came in. */
    void stay() {
        drain();
        received.removeIf(message -> {
            if (!(message instanceof ClientboundKeepAlivePacket ping))
                return false;

            player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(ping.getId()));
            return true;
        });
    }

    /** What came in of that type since this was last asked, oldest first. */
    <T> List<T> take(Class<T> type) {
        drain();
        var found = received.stream().filter(type::isInstance).map(type::cast).toList();
        received.removeAll(found);
        return found;
    }

    /** Everything so far is of no interest. */
    void forget() {
        drain();
        received.clear();
    }

    /** The same for one with texts in it. */
    <T extends CustomPacketPayload> T arrives(StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, T> codec, T payload) {
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        codec.encode(buffer, payload);
        var read = codec.decode(buffer);

        if (buffer.isReadable())
            throw new IllegalStateException("not all read of " + payload);

        return read;
    }

    /** As it arrives after the way through the network. */
    static <T extends CustomPacketPayload> T sent(StreamCodec<ByteBuf, T> codec, T payload) {
        var buffer = Unpooled.buffer();
        codec.encode(buffer, payload);
        var read = codec.decode(buffer);

        if (buffer.isReadable())
            throw new IllegalStateException("not all read of " + payload);

        return read;
    }
}
