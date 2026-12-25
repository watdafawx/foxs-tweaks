package dev.watdafawx.foxstweaks.magnet;

import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Holds what lies in a Magnet Blocker's field (or a zone that stops everyone) against other mods' magnets. Most of them
 * honour the {@code PreventRemoteMovement} tag (Simple Magnets, Draconic Evolution, Sophisticated, Actually Additions,
 * ...); those that do not are filtered by {@code mixin/OtherMagnetsMixin}. Machines that read
 * {@code AllowMachineRemoteMovement} (belts, block-mounted collectors) still may move the item.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class MagnetHold {
    /** Ours, so that only a tag we put there is ever taken off again. */
    private static final String MARK = "FoxsMagnetHeld";
    private static final String PREVENT = "PreventRemoteMovement", MACHINES = "AllowMachineRemoteMovement";

    private MagnetHold() {
    }

    public static boolean held(Entity entity) {
        return entity.getPersistentData().getBoolean(MARK);
    }

    /** Another mod asked for the entity to be left alone. Our own mark is judged by the zones, which know the owner. */
    public static boolean foreign(Entity entity) {
        return entity.getPersistentData().contains(PREVENT) && !held(entity);
    }

    /** A query result without the held items and orbs; the same list when there are none. */
    public static <T> List<T> free(List<T> found) {
        for (T t : found)
            if (t instanceof Entity e && held(e))
                return new java.util.ArrayList<>(found.stream().filter(o -> !(o instanceof Entity other && held(other))).toList());

        return found;
    }

    // Before other join handlers: some magnets claim an item the moment it appears.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        update(event.getEntity());
    }

    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (event.getEntity().tickCount % 5 == 0)
            update(event.getEntity());
    }

    private static void update(Entity entity) {
        if (!(entity instanceof ItemEntity || entity instanceof ExperienceOrb)
                || !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread())
            return;

        var data = entity.getPersistentData();
        boolean hold = ServerConfig.magnetBlocksOthers()
                && MagnetZones.get(level.getServer()).blocksEveryone(level, entity.position());

        if (hold && !data.contains(PREVENT)) {
            data.putBoolean(PREVENT, true);
            data.putBoolean(MACHINES, true);
            data.putBoolean(MARK, true);
        } else if (!hold && data.getBoolean(MARK)) {
            data.remove(PREVENT);
            data.remove(MACHINES);
            data.remove(MARK);
        }
    }
}
