package dev.watdafawx.foxstweaks.client;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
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
 * height stays as it was, stretched if the corners are further apart than that.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class MagnetBlockerPicker {
    /** How far away a corner can be aimed at. */
    private static final double AIM = 64;

    private static MagnetNetwork.MagnetBlockerState picking;
    private static BlockPos first;

    private MagnetBlockerPicker() {
    }

    static void start(MagnetNetwork.MagnetBlockerState state) {
        picking = state;
        first = null;
        Minecraft.getInstance().setScreen(null);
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
        if (picking == null)
            return;

        if (first == null) {
            first = pos;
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
        mc.setScreen(new MagnetBlockerScreen(reopen));
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (picking == null || !(event.isUseItem() || event.isAttack()))
            return;

        event.setCanceled(true);
        event.setSwingHand(false);

        if (event.isAttack()) {
            picking = null;
            Minecraft.getInstance().player.displayClientMessage(Component.empty(), true);
        } else if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            corner(aimed(Minecraft.getInstance()));
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        if (picking != null && mc.player != null)
            mc.player.displayClientMessage(
                    Component.translatable("foxstweaks.magnet_blocker.pick." + (first == null ? "first" : "second")), true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        picking = null;
    }
}
