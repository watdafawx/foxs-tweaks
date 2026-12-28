package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.magnet.FilterList.Full;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Server side of the magnet: pulls items in (tick) and decides where each picked-up stack goes (void, ME network,
 * inventory). The routing sits on the pickup event, so it also covers items walked over while the magnet is on.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class MagnetHandler {
    private static final double PULL_SPEED = 0.6;
    private static final double HOVER_SQR = 2.25;
    private static final int WORKING_HOLD = 20;
    /** Per player: the HUD state the client has, and until when it counts as working. */
    private static final Map<UUID, Integer> SENT = new HashMap<>(), WORKING_UNTIL = new HashMap<>();

    /** A block or mob drop's delay; {@link ItemEntity#setDefaultPickUpDelay()}. */
    private static final int DROP_DELAY = 10;
    /** Players whose Instant magnet worked in their last tick, so a new drop needs no Curios lookup. */
    private static final Map<UUID, Active> INSTANT = new HashMap<>();
    /** Drops and orbs caught before they entered the world, handed over when the tick ends. */
    private static final List<Caught> CAUGHT = new ArrayList<>();
    private static boolean handing;
    /** The magnet whose drops are being handed over; spares the pickup event a lookup per drop. */
    private static Active current;
    /** For client/dev/MagnetCheck, which times Instant with and without this. */
    public static boolean devCatch = true;

    private record Active(ServerPlayer player, ItemStack magnet, MagnetSettings settings, AABB box) {
    }

    private record Caught(UUID player, ServerLevel level, Entity entity) {
    }

    private MagnetHandler() {
    }

    /** The worn magnet, or one carried in the inventory where that is allowed. Empty if none. */
    public static ItemStack findEquipped(ServerPlayer player) {
        boolean curios = ModList.get().isLoaded(FoxsTweaks.CURIOS);

        if (curios) {
            ItemStack worn = MagnetCurios.findEquipped(player);
            if (!worn.isEmpty())
                return worn;
        }

        if (!curios || ServerConfig.magnetWorksInInventory()) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++)
                if (inventory.getItem(i).getItem() instanceof MagnetItem)
                    return inventory.getItem(i);
        }

        return ItemStack.EMPTY;
    }

    /** The magnet a menu edits: the held one if asked for and there is one, else the worn one. */
    public static ItemStack findForMenu(ServerPlayer player, boolean held) {
        if (held) {
            if (player.getMainHandItem().getItem() instanceof MagnetItem)
                return player.getMainHandItem();
            if (player.getOffhandItem().getItem() instanceof MagnetItem)
                return player.getOffhandItem();
        }

        return findEquipped(player);
    }

    public static void toggle(ServerPlayer player, ItemStack magnet) {
        if (magnet.isEmpty()) {
            player.displayClientMessage(Component.translatable("foxstweaks.magnet.none"), true);
            return;
        }

        MagnetSettings s = MagnetItem.settings(magnet);
        magnet.set(FoxsTweaksComponents.MAGNET.get(), s.withFlags(s.flags().toggled(0)));
        boolean on = !s.flags().enabled();
        player.displayClientMessage(Component.translatable(on ? "foxstweaks.magnet.on" : "foxstweaks.magnet.off"), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.3F, on ? 1.4F : 0.6F);
    }

    /** Whether the magnet does anything for this player where they stand. */
    private static boolean working(ServerPlayer player, ItemStack magnet) {
        return !magnet.isEmpty() && MagnetItem.settings(magnet).flags().enabled() && player.isAlive() && !player.isSpectator()
                && !MagnetZones.get(player.server).blocked(player.level(), player.position(), player.getUUID());
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player))
            return;

        report(player, tick(player));
    }

    /** What the HUD icon should show after this tick. */
    private static int tick(ServerPlayer player) {
        INSTANT.remove(player.getUUID());
        ItemStack magnet = findEquipped(player);

        if (magnet.isEmpty() || !player.isAlive() || player.isSpectator())
            return MagnetNetwork.HUD_HIDDEN;

        MagnetSettings s = MagnetItem.settings(magnet);

        if (!s.flags().enabled())
            return MagnetNetwork.HUD_OFF;

        if (!working(player, magnet))
            return MagnetNetwork.HUD_BLOCKED;

        if (s.flags().sneakPauses() && player.isShiftKeyDown())
            return MagnetNetwork.HUD_SNEAK;

        boolean pulled = false;
        MagnetZones zones = MagnetZones.get(player.server);
        AABB box = player.getBoundingBox().inflate(Math.min(s.range(), ServerConfig.magnetMaxRange()));
        boolean instant = s.flags().instant() && ServerConfig.magnetAllowInstant();
        boolean noDelay = s.flags().noDelay() && ServerConfig.magnetAllowInstant();

        if (instant)
            INSTANT.put(player.getUUID(), new Active(player, magnet, s, box));

        List<ItemEntity> items = player.level().getEntitiesOfClass(ItemEntity.class, box, item -> wanted(player, s, item)
                && !zones.blocked(item.level(), item.position(), player.getUUID()));

        for (ItemEntity item : items) {
            if (!s.flags().follow() && !canTake(player, magnet, s, item))
                continue;

            // Block and mob drops wait half a second by default. A thrown item keeps its delay unless asked not to,
            // or dropping something would put it straight back.
            if (item.hasPickUpDelay() && (noDelay || instant && item.thrower == null))
                item.setNoPickUpDelay();

            if (instant) {
                if (!item.hasPickUpDelay()) {
                    item.playerTouch(player);
                    pulled |= !item.isAlive();
                }
            }

            if (item.isAlive()) {
                // Items already hovering at the player (follow with a full inventory) do not count as work.
                pulled |= item.distanceToSqr(player) > HOVER_SQR;
                pull(player, item);
            }
        }

        if (!s.flags().xp())
            return pulled ? MagnetNetwork.HUD_WORKING : MagnetNetwork.HUD_ON;

        for (ExperienceOrb orb : player.level().getEntitiesOfClass(ExperienceOrb.class, box,
                orb -> orb.isAlive() && !zones.blocked(orb.level(), orb.position(), player.getUUID()))) {
            if (instant) {
                absorb(player, orb);
                pulled |= !orb.isAlive();
            }

            if (orb.isAlive()) {
                pulled |= orb.distanceToSqr(player) > HOVER_SQR;
                pull(player, orb);
            }
        }

        return pulled ? MagnetNetwork.HUD_WORKING : MagnetNetwork.HUD_ON;
    }

    /** Vanilla hands out a stacked orb one part per touch. */
    private static void absorb(ServerPlayer player, ExperienceOrb orb) {
        for (int before = orb.count + 1; orb.isAlive() && orb.count < before;) {
            before = orb.count;
            player.takeXpDelay = 0;
            orb.playerTouch(player);
        }
    }

    /**
     * Catches a new drop or orb for the nearest Instant magnet, before it enters the world. Called by the Magnetar's join
     * handler, which has the first say. It is only set aside here: whoever spawns it may be in the middle of using up the
     * item in the player's hand, and a drop put into that slot now would be overwritten.
     */
    static void onSpawn(EntityJoinLevelEvent event, ServerLevel level) {
        if (INSTANT.isEmpty() || handing || !devCatch)
            return;

        Entity entity = event.getEntity();

        // Only what blocks and mobs drop. A throw, or a delay another mod chose, is left to the tick.
        if (entity instanceof ItemEntity item && (item.pickupDelay != DROP_DELAY || item.thrower != null))
            return;

        Active nearest = null;
        for (Active a : INSTANT.values())
            if (a.player().level() == level && a.box().contains(entity.position()) && takes(a, entity)
                    && (nearest == null || entity.distanceToSqr(a.player()) < entity.distanceToSqr(nearest.player())))
                nearest = a;

        if (nearest == null)
            return;

        CAUGHT.add(new Caught(nearest.player().getUUID(), level, entity));
        event.setCanceled(true);
    }

    private static boolean takes(Active a, Entity entity) {
        ServerPlayer player = a.player();

        if (!entity.isAlive() || MagnetZones.get(player.server).blocked(entity.level(), entity.position(), player.getUUID()))
            return false;

        return entity instanceof ItemEntity item
                ? wanted(player, a.settings(), item) && canTake(player, a.magnet(), a.settings(), item)
                : a.settings().flags().xp();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        handOver(event.getServer());
    }

    // Before the last save: what is still set aside is in no world yet.
    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        INSTANT.clear();
        handOver(event.getServer());
    }

    private static void handOver(MinecraftServer server) {
        if (CAUGHT.isEmpty())
            return;

        List<Caught> caught = List.copyOf(CAUGHT);
        CAUGHT.clear();
        Map<UUID, Integer> got = new HashMap<>();

        for (Caught c : caught) {
            Active a = INSTANT.get(c.player());

            // Looked at again: the spawner may have changed it since, and the drops before it may have filled the inventory.
            if (a != null && a.player().level() == c.level() && !a.player().hasDisconnected() && a.player().isAlive()
                    && !(c.entity() instanceof ItemEntity item && item.thrower != null) && takes(a, c.entity())) {
                current = a;
                try {
                    if (c.entity() instanceof ItemEntity item) {
                        int count = item.getItem().getCount();
                        item.setNoPickUpDelay();
                        item.playerTouch(a.player());
                        if (!item.isAlive() || item.getItem().getCount() < count)
                            got.merge(c.player(), 1, (x, y) -> x | y);
                    } else if (c.entity() instanceof ExperienceOrb orb) {
                        absorb(a.player(), orb);
                        if (!orb.isAlive())
                            got.merge(c.player(), 2, (x, y) -> x | y);
                    }
                } finally {
                    current = null;
                }
            }

            if (c.entity().isAlive()) {
                handing = true;
                try {
                    c.level().addFreshEntity(c.entity());
                } finally {
                    handing = false;
                }
            }
        }

        got.forEach((id, what) -> {
            ServerPlayer player = INSTANT.get(id).player();
            WORKING_UNTIL.put(id, server.getTickCount() + WORKING_HOLD);
            // Clients play the pickup sound for an item they know. These they never saw, so once for the lot.
            var random = player.getRandom();
            if ((what & 1) != 0)
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS,
                        0.2F, (random.nextFloat() - random.nextFloat()) * 1.4F + 2.0F);
            if ((what & 2) != 0)
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS,
                        0.1F, (random.nextFloat() - random.nextFloat()) * 0.35F + 0.9F);
        });
    }

    /** Sends the HUD state when it changes. "Working" is held for a moment so it does not flicker between drops. */
    private static void report(ServerPlayer player, int state) {
        UUID id = player.getUUID();

        if (state == MagnetNetwork.HUD_WORKING)
            WORKING_UNTIL.put(id, player.server.getTickCount() + WORKING_HOLD);
        else if (state == MagnetNetwork.HUD_ON && WORKING_UNTIL.getOrDefault(id, 0) > player.server.getTickCount())
            state = MagnetNetwork.HUD_WORKING;

        if (SENT.getOrDefault(id, MagnetNetwork.HUD_HIDDEN) == state || !player.connection.hasChannel(MagnetNetwork.Hud.TYPE))
            return;

        SENT.put(id, state);
        PacketDistributor.sendToPlayer(player, new MagnetNetwork.Hud(state));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
        WORKING_UNTIL.remove(event.getEntity().getUUID());
        INSTANT.remove(event.getEntity().getUUID());
    }

    private static boolean wanted(ServerPlayer player, MagnetSettings s, ItemEntity item) {
        // Foreign PreventRemoteMovement: the convention Create and others use to say "leave this item alone".
        // A delay of 32767 marks an item that is never meant to be picked up.
        return item.isAlive() && item.pickupDelay != Short.MAX_VALUE
                && !MagnetHold.foreign(item)
                && (item.target == null || item.target.equals(player.getUUID()))
                && !(s.flags().ignoreOwn() && player.getUUID().equals(item.thrower))
                && pulls(player, pick(s, item.getItem()), item.getItem());
    }

    private static MagnetFilter pick(MagnetSettings s, ItemStack stack) {
        return s.filters().pick(stack, ServerConfig.magnetAllowVoid());
    }

    private static boolean pulls(ServerPlayer player, MagnetFilter filter, ItemStack stack) {
        if (!filter.pulls())
            return false;

        // Counting what is carried is the slow part, so only where there is a number to compare it with.
        int most = filter.most(stack);
        return most == 0 || carried(player, stack) < most;
    }

    /** Whether taking an item the magnet wants would do anything with it right now. */
    private static boolean canTake(ServerPlayer player, ItemStack magnet, MagnetSettings s, ItemEntity item) {
        ItemStack stack = item.getItem();
        MagnetFilter filter = pick(s, stack);

        return filter.action() == Action.VOID || room(player, stack) > 0
                || filter.action() == Action.AE2 && ae2(player, magnet)
                || s.filters().full() == Full.AE2 && ae2(player, magnet) && MagnetAe2.online(player, magnet)
                || overflows(player, magnet, s, filter, item);
    }

    /**
     * Whether what there is no room for may be destroyed: only what the magnet itself brings, never something a player threw,
     * and an item meant for the network only while the network is there and really full.
     */
    private static boolean overflows(ServerPlayer player, ItemStack magnet, MagnetSettings s, MagnetFilter filter, ItemEntity item) {
        ItemStack stack = item.getItem();

        return s.filters().full() == Full.VOID && ServerConfig.magnetAllowVoid() && !s.filters().spares(stack) && item.thrower == null
                && pulls(player, filter, stack)
                && (filter.action() != Action.AE2 || ae2(player, magnet) && MagnetAe2.full(player, magnet, stack));
    }

    private static void pull(ServerPlayer player, Entity entity) {
        Vec3 to = player.position().add(0, player.getBbHeight() * 0.4, 0).subtract(entity.position());
        double distance = to.length();
        Vec3 motion = distance < 1.0 ? to.scale(0.3) : to.scale(PULL_SPEED / distance);

        if (entity.horizontalCollision)
            motion = motion.add(0, 0.3, 0);

        entity.setDeltaMovement(motion);
        entity.hasImpulse = true;
        entity.hurtMarked = true;
    }

    private static boolean ae2(ServerPlayer player, ItemStack magnet) {
        return ModList.get().isLoaded("ae2") && MagnetAe2.linked(player, magnet);
    }

    /** How many of the stack the main inventory and offhand can still hold. */
    private static int room(ServerPlayer player, ItemStack stack) {
        Inventory inventory = player.getInventory();
        int room = 0;

        for (ItemStack slot : inventory.items)
            if (slot.isEmpty())
                room += stack.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(slot, stack))
                room += Math.max(0, slot.getMaxStackSize() - slot.getCount());

        ItemStack off = inventory.offhand.getFirst();
        if (ItemStack.isSameItemSameComponents(off, stack))
            room += Math.max(0, off.getMaxStackSize() - off.getCount());

        return room;
    }

    private static int carried(ServerPlayer player, ItemStack stack) {
        Inventory inventory = player.getInventory();
        int count = 0;

        for (int i = 0; i < inventory.getContainerSize(); i++)
            if (inventory.getItem(i).is(stack.getItem()))
                count += inventory.getItem(i).getCount();

        return count;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || !event.canPickup().isDefault())
            return;

        ItemEntity item = event.getItemEntity();

        if (item.hasPickUpDelay() || item.target != null && !item.target.equals(player.getUUID()))
            return;

        boolean known = current != null && current.player() == player;
        ItemStack magnet = known ? current.magnet() : findEquipped(player);

        if (!known && !working(player, magnet)
                || MagnetZones.get(player.server).blocked(item.level(), item.position(), player.getUUID()))
            return;

        MagnetSettings s = MagnetItem.settings(magnet);
        // Changed in place: the vanilla pickup that follows holds this same stack object.
        ItemStack stack = item.getItem();
        int original = stack.getCount();
        ItemStack kind = stack.copy();
        MagnetFilter filter = pick(s, stack);
        boolean voids = filter.action() == Action.VOID;

        if (voids)
            stack.setCount(Math.min(stack.getCount(), Math.max(0, filter.amount(stack) - carried(player, stack))));
        else if (filter.action() == Action.AE2 && ae2(player, magnet)) {
            // The amount stays with the player; only what is over it goes to the network.
            int stays = Math.max(0, filter.amount(stack) - carried(player, stack));
            if (stack.getCount() > stays)
                stack.shrink(MagnetAe2.insert(player, magnet, stack, stack.getCount() - stays));
        }

        int over = stack.getCount() - room(player, stack);

        // What a void filter keeps is meant for the inventory, so that never goes to the network.
        if (over > 0 && !voids && s.filters().full() == Full.AE2 && ae2(player, magnet))
            stack.shrink(MagnetAe2.insert(player, magnet, stack, over));
        else if (over > 0 && overflows(player, magnet, s, filter, item))
            stack.shrink(over);

        int consumed = original - stack.getCount();

        if (consumed == 0 || !stack.isEmpty())
            return;

        player.take(item, original);
        item.discard();
        player.awardStat(Stats.ITEM_PICKED_UP.get(kind.getItem()), consumed);
        event.setCanPickup(TriState.FALSE);
    }
}
