package dev.watdafawx.foxstweaks.ritual;

import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.codec.NeoForgeStreamCodecs;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Tells the players nearby about a ritual of ours, for the effects in the world: sent while it runs, once when everything is back in the
 * provider, and when a machine goes on refusing a pattern. {@code places} are the blocks in use, or for a refusal the ones in the way.
 * {@code centre} is the middle of its pedestals, mostly the machine itself. Nothing else depends on it.
 */
public record RitualShow(BlockPos machine, BlockPos centre, BlockPos provider, List<BlockPos> places, State state, ItemStack output) implements CustomPacketPayload {
    public enum State {
        RUNNING, STUCK, DONE, FAILED, REFUSED
    }

    public static final Type<RitualShow> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "ritual_show"));
    private static final StreamCodec<RegistryFriendlyByteBuf, RitualShow> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, RitualShow::machine,
            BlockPos.STREAM_CODEC, RitualShow::centre, BlockPos.STREAM_CODEC, RitualShow::provider, BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(256)), RitualShow::places,
            NeoForgeStreamCodecs.enumCodec(State.class), RitualShow::state, ItemStack.OPTIONAL_STREAM_CODEC, RitualShow::output, RitualShow::new);
    private static final double NEAR = 56;

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToClient(TYPE, CODEC, (show, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT)
                dev.watdafawx.foxstweaks.client.wires.RitualLines.receive(show);
        });
    }

    static void send(RitualJob job, boolean done) {
        // The same patience as before the player is told in words.
        var state = done ? job.made ? State.DONE : State.FAILED : job.waiting != null && job.polls >= RitualJobs.TELL ? State.STUCK : State.RUNNING;
        send(job.level, new RitualShow(job.pos, job.centre(), job.pos.relative(job.provider), job.places.stream().map(Ritual.Place::pos).distinct().limit(256).toList(),
                state, job.wanted.copyWithCount(1)));
    }

    static void send(ServerLevel level, RitualShow show) {
        var at = show.machine().getCenter();

        for (var player : level.players())
            if (player.distanceToSqr(at) < NEAR * NEAR && player.connection.hasChannel(TYPE))
                PacketDistributor.sendToPlayer(player, show);
    }

    @Override
    public Type<RitualShow> type() {
        return TYPE;
    }
}
