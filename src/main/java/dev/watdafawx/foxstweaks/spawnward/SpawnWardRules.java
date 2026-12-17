package dev.watdafawx.foxstweaks.spawnward;

import java.lang.reflect.Method;
import java.util.List;

import com.mojang.logging.LogUtils;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * What a Spawn Ward refuses. The species lists are TorchMaster's own (Mega Torch: its hostile list, Dread Lamp: its friendly
 * list), so a ward blocks exactly what the matching torch does, including every {@code +}/{@code -} override from
 * {@code torchmaster.toml} and the Fauna Engine species {@code FaunaSpawnCheck} adds. They are read by reflection, so this
 * mod needs no TorchMaster jar to compile.
 */
public final class SpawnWardRules {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static boolean resolved;
    private static Object megaList;
    private static Object dreadList;
    private static Method contains;

    private SpawnWardRules() {
    }

    /**
     * TorchMaster treats these as the player's own doing and never blocks them; so does a ward. (Natural spawns, chunk
     * generation, patrols, spawners, structures, reinforcements and jockeys are blocked.)
     */
    public static boolean isIntentional(MobSpawnType type) {
        return switch (type) {
            case SPAWN_EGG, BREEDING, DISPENSER, BUCKET, CONVERSION, TRIGGERED, COMMAND, EVENT, TRIAL_SPAWNER -> true;
            default -> false;
        };
    }

    /** True when a ward whose box holds {@code pos} blocks {@code type} there. */
    public static boolean blocks(ServerLevel level, EntityType<?> type, Vec3 pos, MobSpawnType spawnType) {
        SpawnWardData data = SpawnWardData.get(level);
        if (data.isEmpty())
            return false;
        List<SpawnWardData.Ward> wards = data.at(pos.x, pos.y, pos.z);
        if (wards.isEmpty())
            return false;
        ResourceLocation id = EntityType.getKey(type);
        for (SpawnWardData.Ward ward : wards) {
            if (!stillThere(level, ward))
                continue;
            if (ward.mega && listed(true, id))
                return true;
            if (ward.dread && listed(false, id))
                return true;
        }
        return false;
    }

    /** True when a ward whose box holds {@code pos} has its Mega Torch half on (village sieges follow that one). */
    public static boolean megaAt(ServerLevel level, Vec3 pos) {
        SpawnWardData data = SpawnWardData.get(level);
        if (data.isEmpty())
            return false;
        for (SpawnWardData.Ward ward : data.at(pos.x, pos.y, pos.z))
            if (ward.mega && stillThere(level, ward))
                return true;
        return false;
    }

    /** A ward whose block was removed without us hearing (world edit, a command) stops counting once its chunk loads. */
    private static boolean stillThere(ServerLevel level, SpawnWardData.Ward ward) {
        if (!level.isLoaded(ward.pos))
            return true;
        if (level.getBlockState(ward.pos).is(SpawnWard.BLOCK.get()))
            return true;
        SpawnWardData.get(level).remove(ward.pos);
        return false;
    }

    private static boolean listed(boolean mega, ResourceLocation id) {
        if (!resolve())
            return false;
        try {
            return (boolean) contains.invoke(mega ? megaList : dreadList, id);
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("Spawn Ward: could not ask TorchMaster's species list: {}", e.toString());
            resolved = true;
            contains = null;
            return false;
        }
    }

    private static boolean resolve() {
        if (resolved)
            return contains != null;
        resolved = true;
        try {
            Class<?> torchmaster = Class.forName("net.xalcon.torchmaster.Torchmaster");
            megaList = torchmaster.getField("MegaTorchFilterRegistry").get(null);
            dreadList = torchmaster.getField("DreadLampFilterRegistry").get(null);
            contains = megaList.getClass().getMethod("containsEntity", ResourceLocation.class);
        } catch (ClassNotFoundException e) {
            // Nothing to read; the block is only registered with TorchMaster, so this is a removed jar at worst.
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Spawn Ward: TorchMaster's species lists moved, wards will block nothing: {}", e.toString());
        }
        return contains != null;
    }
}
