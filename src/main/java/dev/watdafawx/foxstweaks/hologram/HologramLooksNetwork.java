package dev.watdafawx.foxstweaks.hologram;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;

/**
 * Sends the server's own look files to a player who joins ({@link HologramLooksPayload}). Own optional registrar, so a
 * client without the mod joins as before and a client with it joins a server without it (it just gets no looks). Nothing
 * here touches a client class except through {@code FMLEnvironment.dist} checks.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class HologramLooksNetwork {
    private HologramLooksNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(HologramLooksPayload.TYPE, HologramLooksPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (FMLEnvironment.dist.isClient())
                        dev.watdafawx.foxstweaks.client.HologramLooks.acceptServer(payload.looks());
                }));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.connection.hasChannel(HologramLooksPayload.TYPE))
            return;
        List<HologramLookStore.Look> looks = HologramLookStore.forSync();
        if (!looks.isEmpty())
            PacketDistributor.sendToPlayer(player, new HologramLooksPayload(looks));
    }

    /**
     * A dedicated server re-reads its config folder as it starts. An integrated server shares the client's list (the
     * client installs the merged one), so it must not replace it.
     */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        if (event.getServer().isDedicatedServer())
            HologramLookStore.reloadLocal();
    }
}
