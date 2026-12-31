package dev.watdafawx.foxstweaks.ritual;

import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Tells the players nearby that a ritual is one of ours at work, for the lines and the blink in the world: sent while it runs, and once
 * with {@code done} when everything is back in the provider. Nothing else depends on it.
 */
public record RitualShow(BlockPos machine, BlockPos provider, List<BlockPos> places, boolean done) implements CustomPacketPayload {
    public static final Type<RitualShow> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "ritual_show"));
    private static final StreamCodec<RegistryFriendlyByteBuf, RitualShow> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, RitualShow::machine,
            BlockPos.STREAM_CODEC, RitualShow::provider, BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(256)), RitualShow::places, ByteBufCodecs.BOOL, RitualShow::done, RitualShow::new);
    private static final double NEAR = 56;

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC, (show, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT)
                dev.watdafawx.foxstweaks.client.wires.RitualLines.receive(show);
        });
    }

    static void send(RitualJob job, boolean done) {
        var at = job.pos.getCenter();
        var show = new RitualShow(job.pos, job.pos.relative(job.provider), job.places.stream().map(Ritual.Place::pos).distinct().limit(256).toList(), done);

        for (var player : job.level.players())
            if (player.distanceToSqr(at) < NEAR * NEAR && player.connection.hasChannel(TYPE))
                PacketDistributor.sendToPlayer(player, show);
    }

    @Override
    public Type<RitualShow> type() {
        return TYPE;
    }
}
