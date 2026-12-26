package dev.watdafawx.foxstweaks.client;

import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Sets a Magnet Blocker's area from two corners right-clicked in the world. The clicked blocks give width and depth; the
 * height stays as it was, stretched if the corners are further apart than that. The magnet's zones are marked the same way.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class MagnetBlockerPicker {
    /** How far away a corner can be aimed at. */
    private static final double AIM = 64;

    private static MagnetNetwork.MagnetBlockerState picking;
    /** Set instead while a zone of the magnet is being marked. */
    private static Consumer<MagnetZones.Zone> zone;
    /** Corners clicked on the floor still make a zone that holds what lies and bounces there. */
    private static final int ZONE_HEIGHT = 5;
    private static BlockPos first;

    private MagnetBlockerPicker() {
    }

    static void start(MagnetNetwork.MagnetBlockerState state) {
        zone = null;
        picking = state;
        first = null;
        Minecraft.getInstance().setScreen(null);
    }

    /** Closes the screen; the zone between the next two corners goes to {@code done}. */
    static void startZone(Consumer<MagnetZones.Zone> done) {
        picking = null;
        zone = done;
        first = null;
        Minecraft.getInstance().setScreen(null);
    }

    private static MagnetZones.Zone zoneBetween(BlockPos a, BlockPos b) {
        int low = Math.min(a.getY(), b.getY()), high = Math.max(Math.max(a.getY(), b.getY()), low + ZONE_HEIGHT - 1);
        var player = Minecraft.getInstance().player;
        return MagnetZones.Zone.of(player.getUUID(), player.level().dimension(), a.atY(low), b.atY(high), false);
    }

    /** The zone as it would be if the second corner were clicked now, or null. */
    static @Nullable MagnetZones.Zone zonePreview() {
        Minecraft mc = Minecraft.getInstance();

        if (zone == null || mc.player == null)
            return null;

        BlockPos aimed = aimed(mc);
        return zoneBetween(first == null ? aimed : first, aimed);
    }

    private static void stop() {
        picking = null;
        zone = null;
        first = null;
    }

    /** The area as it would be if the second corner were clicked now, or null. */
    static @Nullable MagnetBlocker preview() {
        Minecraft mc = Minecraft.getInstance();

        if (picking == null || mc.player == null)
            return null;

        BlockPos aimed = aimed(mc);

        return between(first == null ? aimed : first, aimed);
    }

    /** The block looked at; looking at nothing means where the player stands. */
    private static BlockPos aimed(Minecraft mc) {
        return mc.player.pick(AIM, 1.0F, false) instanceof BlockHitResult hit && hit.getType() == BlockHitResult.Type.BLOCK
                ? hit.getBlockPos() : mc.player.blockPosition();
    }

    private static MagnetBlocker between(BlockPos a, BlockPos b) {
        MagnetBlocker now = picking.blocker();
        BlockPos at = now.at().pos();
        int height = Math.max(now.size().getY(), Math.abs(a.getY() - b.getY()) + 1);
        int[] x = axis(Math.min(a.getX(), b.getX()) - at.getX(), Math.abs(a.getX() - b.getX()) + 1);
        int[] y = axis(Math.min(a.getY(), b.getY()) - at.getY(), height);
        int[] z = axis(Math.min(a.getZ(), b.getZ()) - at.getZ(), Math.abs(a.getZ() - b.getZ()) + 1);

        return now.shaped(MagnetBlocker.Shape.BOX).area(new Vec3i(x[0], y[0], z[0]), new Vec3i(x[1], y[1], z[1]));
    }

    /** Size and offset for a run of {@code size} blocks starting at {@code low}, held within the blocker's reach. */
    private static int[] axis(int low, int size) {
        int fitted = Math.min(size, picking.maxRange() * 2 + 1);

        return new int[] {fitted, Mth.clamp(low + (fitted - 1) / 2, -picking.maxRange(), picking.maxRange())};
    }

    /** Takes a corner; after the second the area is saved and the screen comes back. */
    public static void corner(BlockPos pos) {
        if (picking == null && zone == null)
            return;

        if (first == null) {
            first = pos;
            return;
        }

        if (zone != null) {
            var done = zone;
            var marked = zoneBetween(first, pos);
            stop();
            Minecraft.getInstance().player.displayClientMessage(Component.empty(), true);
            done.accept(marked);
            return;
        }

        MagnetBlocker next = between(first, pos);
        Minecraft mc = Minecraft.getInstance();

        if (next.size().getX() < Math.abs(first.getX() - pos.getX()) + 1 || next.size().getZ() < Math.abs(first.getZ() - pos.getZ()) + 1)
            mc.player.displayClientMessage(Component.translatable("foxstweaks.magnet_blocker.pick.far"), false);

        PacketDistributor.sendToServer(new MagnetNetwork.MagnetBlockerSave(next));
        if (MagnetClient.pinned.containsKey(next.at()))
            MagnetClient.pinned.put(next.at(), next);
        var reopen = new MagnetNetwork.MagnetBlockerState(true, next, picking.canEdit(), picking.maxRange());
        picking = null;
        mc.player.displayClientMessage(Component.empty(), true);
        mc.setScreen(MagnetBlockerScreen.of(reopen));
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (picking == null && zone == null || !(event.isUseItem() || event.isAttack()))
            return;

        event.setCanceled(true);
        event.setSwingHand(false);

        if (event.isAttack()) {
            stop();
            Minecraft.getInstance().player.displayClientMessage(Component.empty(), true);
        } else if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            corner(aimed(Minecraft.getInstance()));
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        if ((picking != null || zone != null) && mc.player != null)
            mc.player.displayClientMessage(
                    Component.translatable("foxstweaks.magnet_blocker.pick." + (first == null ? "first" : "second")), true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stop();
    }
}
