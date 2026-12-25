package dev.watdafawx.foxstweaks.magnet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.network.chat.Component;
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
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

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

        List<ItemEntity> items = player.level().getEntitiesOfClass(ItemEntity.class, box, item -> wanted(player, s, item)
                && !zones.blocked(item.level(), item.position(), player.getUUID()));

        for (ItemEntity item : items) {
            if (!s.flags().follow() && !canTake(player, magnet, s, item.getItem()))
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
                player.takeXpDelay = 0;
                orb.playerTouch(player);
                pulled |= !orb.isAlive();
            }

            if (orb.isAlive()) {
                pulled |= orb.distanceToSqr(player) > HOVER_SQR;
                pull(player, orb);
            }
        }

        return pulled ? MagnetNetwork.HUD_WORKING : MagnetNetwork.HUD_ON;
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
    }

    private static boolean wanted(ServerPlayer player, MagnetSettings s, ItemEntity item) {
        // Foreign PreventRemoteMovement: the convention Create and others use to say "leave this item alone".
        // A delay of 32767 marks an item that is never meant to be picked up.
        return item.isAlive() && item.pickupDelay != Short.MAX_VALUE
                && !MagnetHold.foreign(item)
                && (item.target == null || item.target.equals(player.getUUID()))
                && !(s.flags().ignoreOwn() && player.getUUID().equals(item.thrower))
                && s.pickup().passes(item.getItem())
                && (s.pickup().amount(item.getItem()) == 0 || carried(player, item.getItem()) < s.pickup().amount(item.getItem()));
    }

    private static boolean canTake(ServerPlayer player, ItemStack magnet, MagnetSettings s, ItemStack stack) {
        return s.flags().voidOn() && MagnetSettings.first(s.voids(), stack) != null || room(player, stack) > 0 || routesToAe(player, magnet, s, stack)
                || s.flags().aeOn() && s.flags().aeOverflow() && ae2(player, magnet) && MagnetAe2.online(player, magnet);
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

    private static boolean routesToAe(ServerPlayer player, ItemStack magnet, MagnetSettings s, ItemStack stack) {
        // Whitelist: listed items go to the network. Blacklist: listed items stay in the inventory.
        return s.flags().aeOn() && s.ae().passes(stack) && ae2(player, magnet);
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

        ItemStack magnet = findEquipped(player);

        if (!working(player, magnet)
                || MagnetZones.get(player.server).blocked(item.level(), item.position(), player.getUUID()))
            return;

        MagnetSettings s = MagnetItem.settings(magnet);
        // Changed in place: the vanilla pickup that follows holds this same stack object.
        ItemStack stack = item.getItem();
        int original = stack.getCount();
        ItemStack kind = stack.copy();
        boolean special = !stack.getComponentsPatch().isEmpty();
        Rule rule = s.flags().voidOn() && ServerConfig.magnetAllowVoid() && !(s.flags().protect() && special)
                ? MagnetSettings.first(s.voids(), stack) : null;

        if (rule != null)
            stack.setCount(Math.min(stack.getCount(), Math.max(0, rule.amount() - carried(player, stack))));

        // A void rule's "keep" is what stays in the inventory, so those never go to the network.
        if (rule == null && !stack.isEmpty()) {
            if (routesToAe(player, magnet, s, stack)) {
                // A listed amount stays with the player; only what is over it goes to the network.
                int stays = Math.max(0, s.ae().amount(stack) - carried(player, stack));
                if (stack.getCount() > stays)
                    stack.shrink(MagnetAe2.insert(player, magnet, stack, stack.getCount() - stays));
            }
            else if (s.flags().aeOn() && s.flags().aeOverflow() && ae2(player, magnet))
                stack.shrink(MagnetAe2.insert(player, magnet, stack, stack.getCount() - room(player, stack)));
        }

        int consumed = original - stack.getCount();

        if (consumed == 0 || !stack.isEmpty())
            return;

        player.take(item, original);
        item.discard();
        player.awardStat(Stats.ITEM_PICKED_UP.get(kind.getItem()), consumed);
        event.setCanPickup(TriState.FALSE);
    }
}
