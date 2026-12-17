package dev.watdafawx.foxstweaks.spawnward;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional payloads for the Spawn Ward screen and outline; a client without them cannot use those and nothing else breaks. */
public final class SpawnWardNetwork {
    private SpawnWardNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        // Version 3 adds chunk masks and paged weather sync.
        var registrar = event.registrar("3").optional();

        registrar.playToClient(OpenSpawnWardPayload.TYPE, OpenSpawnWardPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (FMLEnvironment.dist.isClient())
                        dev.watdafawx.foxstweaks.client.SpawnWardScreen.open(payload);
                }));

        registrar.playToClient(SpawnWardBoxesPayload.TYPE, SpawnWardBoxesPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (FMLEnvironment.dist.isClient())
                        dev.watdafawx.foxstweaks.client.SpawnWardOutline.receive(payload);
                }));

        registrar.playToClient(RainShieldSyncPayload.TYPE, RainShieldSyncPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> RainShields.receive(payload)));

        registrar.playToServer(UpdateSpawnWardPayload.TYPE, UpdateSpawnWardPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        apply(player, payload);
                }));

        registrar.playToServer(RequestSpawnWardBoxesPayload.TYPE, RequestSpawnWardBoxesPayload.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        sendBoxes(player);
                }));
    }

    public static boolean teamsInstalled() {
        return ModList.get().isLoaded("ftbteams");
    }

    /**
     * Who may change a ward's switches and box: operators, its placer, anyone for a PUBLIC ward, the placer's FTB team for a
     * TEAM ward. A ward nobody placed (a command, a dispenser) is open to everyone.
     */
    public static boolean canEdit(ServerPlayer player, SpawnWardData.Ward ward) {
        if (ward.owner == null || ward.owner.equals(player.getUUID()) || player.hasPermissions(2))
            return true;
        return switch (ward.access) {
            case PUBLIC -> true;
            case TEAM -> teamsInstalled() && SpawnWardTeams.sameTeam(ward.owner, player.getUUID());
            case PRIVATE -> false;
        };
    }

    /** Only the placer and operators may open or close the doors; a team member who may edit the box may not lock them out. */
    public static boolean canChangeAccess(ServerPlayer player, SpawnWardData.Ward ward) {
        return ward.owner == null || ward.owner.equals(player.getUUID()) || player.hasPermissions(2);
    }

    /** Applies an update from a client, trusting nothing in it. Returns the ward when it was changed. */
    public static SpawnWardData.Ward apply(ServerPlayer player, UpdateSpawnWardPayload p) {
        ServerLevel level = player.serverLevel();
        if (player.distanceToSqr(p.pos().getX() + 0.5, p.pos().getY() + 0.5, p.pos().getZ() + 0.5) > 12.0 * 12.0) {
            player.displayClientMessage(Component.translatable("screen.foxstweaks.spawn_ward.too_far"), true);
            return null;
        }
        if (!(level.getBlockState(p.pos()).getBlock() instanceof SpawnWardBlock block) || block.isRain() != p.rain())
            return null;
        SpawnWardData data = SpawnWardData.of(level, p.rain());
        SpawnWardData.Ward ward = data.getOrCreate(level, p.pos());
        if (!canEdit(player, ward)) {
            player.displayClientMessage(Component.translatable("message.foxstweaks.spawn_ward.not_yours", ward.ownerName), true);
            return null;
        }

        int range = p.rain() ? ServerConfig.rainShieldMaxRange() : ServerConfig.spawnWardMaxRange();
        int[] bounds = p.chunks() == null ? null : p.chunks().bounds(p.pos(), range);
        if (p.chunks() != null && bounds == null) return null;
        ward.chunks = p.chunks();
        ward.mega = p.mega();
        ward.dread = p.dread();
        ward.minX = bounds != null ? bounds[0] : clamp(p.minX(), p.pos().getX(), range);
        ward.maxX = bounds != null ? bounds[1] : clamp(p.maxX(), p.pos().getX(), range);
        ward.minZ = bounds != null ? bounds[2] : clamp(p.minZ(), p.pos().getZ(), range);
        ward.maxZ = bounds != null ? bounds[3] : clamp(p.maxZ(), p.pos().getZ(), range);
        ward.minY = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, p.minY()));
        ward.maxY = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, p.maxY()));
        ward.normalise();
        if (canChangeAccess(player, ward)) {
            SpawnWardAccess access = SpawnWardAccess.of(p.access());
            ward.access = access == SpawnWardAccess.TEAM && !teamsInstalled() ? SpawnWardAccess.PRIVATE : access;
        }
        data.setDirty();
        if (p.rain())
            RainShieldSync.broadcast(level);
        return ward;
    }

    /** Sends the player the boxes of the wards near them in their dimension, nearest first, at most 64. */
    public static void sendBoxes(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        double reach = Math.max(ServerConfig.spawnWardMaxRange(), ServerConfig.rainShieldMaxRange()) * 2.0 + 64.0;
        List<SpawnWardData.Ward> near = new ArrayList<>();
        for (SpawnWardData data : new SpawnWardData[] {SpawnWardData.get(level), SpawnWardData.getRain(level)})
            for (SpawnWardData.Ward w : data.all())
                if (player.distanceToSqr(w.pos.getX() + 0.5, player.getY(), w.pos.getZ() + 0.5) <= reach * reach)
                    near.add(w);
        near.sort(Comparator.comparingDouble(w -> player.distanceToSqr(w.pos.getX() + 0.5, player.getY(), w.pos.getZ() + 0.5)));
        List<SpawnWardBoxesPayload.Box> out = new ArrayList<>();
        for (SpawnWardData.Ward w : near) {
            if (out.size() >= 64)
                break;
            out.add(new SpawnWardBoxesPayload.Box(w.pos, w.mega, w.dread, w.minX, w.maxX, w.minY, w.maxY, w.minZ, w.maxZ, w.rain, w.chunks));
        }
        PacketDistributor.sendToPlayer(player, new SpawnWardBoxesPayload(out));
    }

    private static int clamp(int value, int centre, int range) {
        return Math.max(centre - range, Math.min(centre + range, value));
    }
}
