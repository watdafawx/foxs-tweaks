package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import dev.watdafawx.foxstweaks.magnet.MagnetZones.Zone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Shapes one of the magnet's zones where it stands: the menu is closed, the side of the box that is looked at lights up and
 * the wheel pulls it out or pushes it in. A Magnetar's area is shaped the same way, as a zone of that size. A right click takes the result back to the menu, a left click drops it.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class ZoneAdjuster {
    /** How far away a side can be looked at. */
    private static final double AIM = 256;

    private static @Nullable Zone zone;
    /** Gets the zone, or null if it was left as it was. */
    private static @Nullable Consumer<@Nullable Zone> done;

    private ZoneAdjuster() {
    }

    /** What a zone may become: the server's limits for one, a Magnetar's reach for its area. */
    private static Predicate<Zone> allowed = z -> true;

    static void start(Zone start, Consumer<@Nullable Zone> then) {
        start(start, z -> z.max().getX() - z.min().getX() < MagnetZones.MAX_SIZE && z.max().getZ() - z.min().getZ() < MagnetZones.MAX_SIZE,
                then);
    }

    static void start(Zone start, Predicate<Zone> limit, Consumer<@Nullable Zone> then) {
        allowed = limit;
        zone = start;
        done = then;
        Minecraft.getInstance().setScreen(null);
    }

    static @Nullable Zone zone() {
        return zone;
    }

    static AABB box(Zone z) {
        return new AABB(z.min().getX(), z.min().getY(), z.min().getZ(), z.max().getX() + 1, z.max().getY() + 1, z.max().getZ() + 1);
    }

    /** The side looked at, from outside or, standing in the zone, from inside. Null when looking past it. */
    static @Nullable Direction side() {
        var player = Minecraft.getInstance().player;
        if (zone == null || player == null)
            return null;

        Vec3 eye = player.getEyePosition(), far = eye.add(player.getViewVector(1).scale(AIM));
        AABB box = box(zone);
        // The clip finds where a line enters, so from inside it is followed backwards.
        var hit = box.contains(eye) ? AABB.clip(List.of(box), far, eye, BlockPos.ZERO) : AABB.clip(List.of(box), eye, far, BlockPos.ZERO);
        return hit == null ? null : hit.getDirection();
    }

    /** Moves the side looked at by that many blocks outwards, or the whole zone away from the player, as far as is allowed. */
    public static void pull(int by, boolean whole) {
        Direction side = whole ? Direction.getNearest(Minecraft.getInstance().player.getViewVector(1)) : side();
        if (side == null)
            return;

        for (int i = 0; i < Math.abs(by); i++) {
            int step = Integer.signum(by);
            boolean far = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            BlockPos min = whole || !far ? zone.min().relative(side, step) : zone.min();
            BlockPos max = whole || far ? zone.max().relative(side, step) : zone.max();
            Zone next = zone.between(min, max);

            if (min.get(side.getAxis()) > max.get(side.getAxis()) || !allowed.test(next))
                return;

            zone = next;
        }
    }

    public static void finish(boolean keep) {
        Zone result = keep ? zone : null;
        var then = done;
        stop();
        Minecraft.getInstance().player.displayClientMessage(Component.empty(), true);
        then.accept(result);
    }

    private static void stop() {
        zone = null;
        done = null;
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (zone == null)
            return;

        event.setCanceled(true);
        // Shift turns the wheel sideways on some systems.
        double amount = event.getScrollDeltaY() != 0 ? event.getScrollDeltaY() : event.getScrollDeltaX();
        if (amount != 0)
            pull((int) Math.signum(amount) * (Screen.hasShiftDown() ? 5 : 1), Screen.hasControlDown());
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (zone == null || !(event.isUseItem() || event.isAttack()))
            return;

        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack() || event.getHand() == InteractionHand.MAIN_HAND)
            finish(event.isUseItem());
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var player = Minecraft.getInstance().player;
        if (zone == null || player == null)
            return;

        // Gone to another dimension: there is nothing to look at any more.
        if (player.level().dimension() != zone.dimension()) {
            stop();
            return;
        }

        player.displayClientMessage(Component.empty().append(zone.size()).append("  ")
                .append(Component.translatable("foxstweaks.magnet.zone.adjust." + (side() == null ? "aim" : "scroll"))), true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stop();
    }
}
