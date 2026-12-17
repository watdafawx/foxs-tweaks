package dev.watdafawx.foxstweaks.spawnward;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps every client's copy of the Rain Shield boxes current: on join, on changing dimension, and whenever one changes. */
public final class RainShieldSync {
    private RainShieldSync() {
    }

    public static RainShieldSyncPayload build(ServerLevel level) {
        List<SpawnWardBoxesPayload.Box> out = new ArrayList<>();
        for (SpawnWardData.Ward w : SpawnWardData.getRain(level).all()) {
            if (out.size() >= RainShieldSyncPayload.MAX)
                break;
            out.add(new SpawnWardBoxesPayload.Box(w.pos, w.mega, w.dread, w.minX, w.maxX, w.minY, w.maxY, w.minZ, w.maxZ, true, w.chunks));
        }
        return new RainShieldSyncPayload(out);
    }

    /** Sends the dimension's shields to everyone in it. */
    public static void broadcast(ServerLevel level) {
        RainShieldSyncPayload payload = build(level);
        for (ServerPlayer player : level.players())
            if (player.connection.hasChannel(RainShieldSyncPayload.TYPE))
                send(player, payload);
    }

    // 64 worst-case masks fit below the clientbound payload limit.
    private static void send(ServerPlayer player, RainShieldSyncPayload payload) {
        var list = payload.boxes();
        for (int i = 0; i == 0 || i < list.size(); i += 64) {
            int end = Math.min(i + 64, list.size());
            PacketDistributor.sendToPlayer(player, new RainShieldSyncPayload(list.subList(i, end), i == 0, end == list.size()));
        }
    }

    public static void sendTo(ServerPlayer player) {
        if (player.connection.hasChannel(RainShieldSyncPayload.TYPE))
            send(player, build(player.serverLevel()));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player)
            sendTo(player);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player)
            sendTo(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player)
            sendTo(player);
    }
}
