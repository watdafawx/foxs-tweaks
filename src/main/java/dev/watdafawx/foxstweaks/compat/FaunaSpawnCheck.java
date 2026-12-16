package dev.watdafawx.foxstweaks.compat;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ServerLevelAccessor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

/**
 * Fauna Engine (Book of Dragons) has its own spawner that adds creatures to the world without firing
 * {@link MobSpawnEvent.PositionCheck}, so TorchMaster and other spawn blockers never hear of them.
 */
public final class FaunaSpawnCheck {
    private FaunaSpawnCheck() {}

    /**
     * Whether a listener refuses this spawn. Posts the event itself instead of calling
     * {@code EventHooks.checkSpawnPosition}: that falls back to the mob's vanilla light and obstruction rules
     * when nobody has an opinion, which would silently change where Fauna's cave and sky rules can spawn.
     */
    public static boolean denied(Mob mob, ServerLevelAccessor level) {
        if (!Config.enabled(Config.FAUNA_SPAWN_CHECKS)) {
            return false;
        }

        var event = new MobSpawnEvent.PositionCheck(mob, level, MobSpawnType.NATURAL, null);
        NeoForge.EVENT_BUS.post(event);
        return event.getResult() == MobSpawnEvent.PositionCheck.Result.FAIL;
    }

    /**
     * Puts every entity Fauna has a spawn rule for on the mega torch's block list. TorchMaster only lists
     * hostile mob categories there, and Fauna creatures (dragons included) are {@code CREATURE}. Runs before
     * TorchMaster applies its config overrides, so a {@code -modid:entity} entry still lets one through.
     *
     * @param filterList TorchMaster's {@code EntityFilterList}
     */
    public static void addToMegaTorch(Object filterList) {
        if (!Config.enabled(Config.FAUNA_SPAWN_CHECKS)) {
            return;
        }

        try {
            Class<?> rules = Class.forName("net.magister.liberanimalium.spawn.SpawnRules");
            Method type = Class.forName("net.magister.liberanimalium.spawn.SpawnRule").getMethod("type");
            Method register = filterList.getClass().getMethod("registerEntity", ResourceLocation.class);
            for (Object host : (Collection<?>) rules.getMethod("hosts").invoke(null)) {
                for (Object rule : (List<?>) rules.getMethod("of", String.class).invoke(null, host)) {
                    register.invoke(filterList, EntityType.getKey((EntityType<?>) type.invoke(rule)));
                }
            }
        } catch (ClassNotFoundException e) {
            // No Fauna Engine: nothing to add.
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().warn("Could not add Fauna Engine creatures to the TorchMaster mega torch list", e);
        }
    }
}
