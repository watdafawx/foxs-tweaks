package dev.watdafawx.foxstweaks.datawb.feature;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class TooltipSync {
    public record State(String json) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.parse("foxstweaks:tooltip_rules"));
        public static final StreamCodec<ByteBuf, State> CODEC = ByteBufCodecs.stringUtf8(1 << 20).map(State::new, State::json);
        @Override public Type<State> type() { return TYPE; }
    }
    public static void install() {
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e) -> TooltipFeature.clear());
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) send(p);
        });
    }
    public static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1").optional().playToClient(State.TYPE, State.CODEC, (p, ctx) ->
            ctx.enqueueWork(() -> dev.watdafawx.foxstweaks.client.datawb.TooltipClient.receive(p.json())));
    }
    public static void send(ServerPlayer p) {
        if (!p.connection.hasChannel(State.TYPE)) return;
        try { PacketDistributor.sendToPlayer(p, new State(TooltipRules.json(TooltipFeature.rules(p.server)).toString())); }
        catch (Exception e) { com.mojang.logging.LogUtils.getLogger().error("Cannot load tooltip rules", e); }
    }
}
