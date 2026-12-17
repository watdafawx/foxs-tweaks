package dev.watdafawx.foxstweaks.spawnward;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent;
import net.neoforged.neoforge.event.village.VillageSiegeEvent;

/**
 * Hooks a Spawn Ward answers: the position check every natural spawn goes through (and that
 * {@code FaunaSpawnCheck} posts for Fauna Engine creatures), phantoms and village sieges. Registered by hand from
 * {@link SpawnWard#init}, only when TorchMaster is present.
 */
final class SpawnWardEvents {
    private SpawnWardEvents() {
    }

    static void init(IEventBus bus) {
        bus.addListener(EventPriority.HIGH, SpawnWardEvents::onPositionCheck);
        bus.addListener(EventPriority.HIGH, SpawnWardEvents::onPhantoms);
        bus.addListener(EventPriority.NORMAL, SpawnWardEvents::onSiege);
    }

    private static void onPositionCheck(MobSpawnEvent.PositionCheck event) {
        MobSpawnType spawnType = event.getSpawnType();
        if (spawnType == null || SpawnWardRules.isIntentional(spawnType))
            return;
        // Another mod forced this spawn on purpose; the same courtesy TorchMaster gives it.
        if (event.getResult() == MobSpawnEvent.PositionCheck.Result.SUCCEED)
            return;
        if (!(event.getLevel().getLevel() instanceof ServerLevel level))
            return;
        Mob mob = event.getEntity();
        if (SpawnWardRules.blocks(level, mob.getType(), new Vec3(event.getX(), event.getY(), event.getZ()), spawnType))
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }

    private static void onPhantoms(PlayerSpawnPhantomsEvent event) {
        if (event.getResult() == PlayerSpawnPhantomsEvent.Result.ALLOW)
            return;
        if (!(event.getEntity().level() instanceof ServerLevel level))
            return;
        if (SpawnWardRules.blocks(level, EntityType.PHANTOM, event.getEntity().position(), MobSpawnType.NATURAL))
            event.setResult(PlayerSpawnPhantomsEvent.Result.DENY);
    }

    private static void onSiege(VillageSiegeEvent event) {
        if (event.getLevel() instanceof ServerLevel level && SpawnWardRules.megaAt(level, event.getAttemptedSpawnPos()))
            event.setCanceled(true);
    }
}
