package dev.watdafawx.foxstweaks.spawnward;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import dev.watdafawx.foxstweaks.ServerConfig;

/** Optional payloads for the Spawn Ward screen; a client without them cannot open it and nothing else breaks. */
public final class SpawnWardNetwork {
    private SpawnWardNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();

        registrar.playToClient(OpenSpawnWardPayload.TYPE, OpenSpawnWardPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (FMLEnvironment.dist.isClient())
                        dev.watdafawx.foxstweaks.client.SpawnWardScreen.open(payload);
                }));

        registrar.playToServer(UpdateSpawnWardPayload.TYPE, UpdateSpawnWardPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        apply(player, payload);
                }));
    }

    /** The placer, or any operator, may change a ward. A ward nobody placed (a command, a dispenser) is open to everyone. */
    public static boolean canEdit(ServerPlayer player, SpawnWardData.Ward ward) {
        return ward.owner == null || ward.owner.equals(player.getUUID()) || player.hasPermissions(2);
    }

    /** Applies an update from a client, trusting nothing in it. Returns the ward when it was changed. */
    public static SpawnWardData.Ward apply(ServerPlayer player, UpdateSpawnWardPayload p) {
        ServerLevel level = player.serverLevel();
        if (player.distanceToSqr(p.pos().getX() + 0.5, p.pos().getY() + 0.5, p.pos().getZ() + 0.5) > 12.0 * 12.0)
            return null;
        if (!level.getBlockState(p.pos()).is(SpawnWard.BLOCK.get()))
            return null;
        SpawnWardData data = SpawnWardData.get(level);
        SpawnWardData.Ward ward = data.getOrCreate(level, p.pos());
        if (!canEdit(player, ward)) {
            player.displayClientMessage(Component.translatable("message.foxstweaks.spawn_ward.not_yours", ward.ownerName), true);
            return null;
        }

        int range = ServerConfig.spawnWardMaxRange();
        ward.mega = p.mega();
        ward.dread = p.dread();
        ward.minX = clamp(p.minX(), p.pos().getX(), range);
        ward.maxX = clamp(p.maxX(), p.pos().getX(), range);
        ward.minZ = clamp(p.minZ(), p.pos().getZ(), range);
        ward.maxZ = clamp(p.maxZ(), p.pos().getZ(), range);
        ward.minY = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, p.minY()));
        ward.maxY = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, p.maxY()));
        ward.normalise();
        data.setDirty();
        return ward;
    }

    private static int clamp(int value, int centre, int range) {
        return Math.max(centre - range, Math.min(centre + range, value));
    }
}
