package dev.watdafawx.foxstweaks.wires;

import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Who may edit a network, asked on the server for every packet. Nothing is remembered here, so a change counts at once. */
public final class WireAccess {
    /** Whether networks can be shared with an FTB team. */
    public static boolean teams() {
        return ModList.get().isLoaded("ftbteams");
    }

    /** Also right for players who are offline. */
    private static boolean op(MinecraftServer server, UUID player, String name) {
        return server.getProfilePermissions(new GameProfile(player, name)) >= 2;
    }

    /** By being owner, invited, on a server where everyone may, or in the owner's team. */
    static boolean shared(WireNet net, UUID player) {
        return net.owner.equals(player) || net.members.containsKey(player) || net.everyone()
                || net.team() && teams() && WireTeams.same(net.owner, player);
    }

    public static boolean canEdit(MinecraftServer server, WireNet net, UUID player, String name) {
        return shared(net, player) || op(server, player, name);
    }

    public static boolean canEdit(WireNet net, ServerPlayer player) {
        return canEdit(player.server, net, player.getUUID(), player.getGameProfile().getName());
    }

    /** Deletes the network and decides who else may edit it. */
    public static boolean canManage(WireNet net, ServerPlayer player) {
        return net.owner.equals(player.getUUID()) || op(player.server, player.getUUID(), player.getGameProfile().getName());
    }

    /** Whether the wires of that network may use those boxes of another. */
    public static LinkState link(MinecraftServer server, WireNet net, Box.Remote remote) {
        var state = link(server, net, remote.network());

        if (state != LinkState.OK)
            return state;

        var there = WireStore.get(server).net(remote.network()).graph.boxes();
        return remote.boxes().stream().anyMatch(there::containsKey) ? LinkState.OK : LinkState.BOX_GONE;
    }

    /** The same for the link as a whole. */
    public static LinkState link(MinecraftServer server, WireNet net, UUID network) {
        var other = WireStore.get(server).net(network);
        var link = net.links.get(network);

        if (other == null)
            return LinkState.DELETED;

        if (link == null)
            return LinkState.UNLINKED;

        return canEdit(server, other, link.by(), link.byName()) && canEdit(server, net, link.by(), link.byName()) ? LinkState.OK : LinkState.NO_ACCESS;
    }

    private WireAccess() {
    }
}
