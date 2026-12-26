package dev.watdafawx.foxstweaks.raven;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One request: "set this shelf to these values". The server checks reach, build rights and caps before it listens. */
public final class RavenShelfNetwork {
    private RavenShelfNetwork() {
    }

    public record SetShelf(BlockPos pos, RavenShelfSettings settings) implements CustomPacketPayload {
        public static final Type<SetShelf> TYPE = new Type<>(RavenShelf.id("raven_shelf_set"));
        public static final StreamCodec<ByteBuf, SetShelf> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetShelf::pos,
                RavenShelfSettings.STREAM_CODEC, SetShelf::settings,
                SetShelf::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToServer(SetShelf.TYPE, SetShelf.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                apply(player, payload);
        }));
    }

    /** Also what the dev check calls. False: refused, nothing changed. */
    public static boolean apply(ServerPlayer player, SetShelf payload) {
        var level = player.serverLevel();
        var pos = payload.pos();
        if (player.isSpectator() || !player.mayBuild() || !level.isLoaded(pos) || !player.canInteractWithBlock(pos, 4.0) || !level.mayInteract(player, pos))
            return false;
        if (!(level.getBlockEntity(pos) instanceof RavenShelfBlockEntity shelf))
            return false;

        shelf.setSettings(payload.settings());
        return true;
    }
}
