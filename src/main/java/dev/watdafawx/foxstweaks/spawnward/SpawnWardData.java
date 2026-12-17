package dev.watdafawx.foxstweaks.spawnward;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Every Spawn Ward in one dimension, saved with the world.
 *
 * <p>The wards live here, not in a block entity, so a ward whose chunk is unloaded still protects the loaded chunks its box
 * reaches into (a box can be hundreds of blocks wide), the same reason TorchMaster keeps its lights in saved data.
 */
public final class SpawnWardData extends SavedData {
    private static final String NAME = "foxstweaks_spawn_wards";
    private static final String RAIN_NAME = "foxstweaks_rain_shields";
    public static final Factory<SpawnWardData> FACTORY = new Factory<>(() -> new SpawnWardData(false),
            (tag, registries) -> load(false, tag), null);
    public static final Factory<SpawnWardData> RAIN_FACTORY = new Factory<>(() -> new SpawnWardData(true),
            (tag, registries) -> load(true, tag), null);

    private final Map<Long, Ward> wards = new HashMap<>();
    /** True for the Rain Shield's own saved data: same shape as a ward, a different block and different defaults. */
    private final boolean rain;

    private SpawnWardData(boolean rain) {
        this.rain = rain;
    }

    public static SpawnWardData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /** The Rain Shields of a dimension. A shield reuses {@link Ward}: {@code mega} = stops rain and snow, {@code dread} = stops lightning. */
    public static SpawnWardData getRain(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(RAIN_FACTORY, RAIN_NAME);
    }

    public static SpawnWardData of(ServerLevel level, boolean rain) {
        return rain ? getRain(level) : get(level);
    }

    /** One ward: what it blocks and the box it blocks in (inclusive block coordinates, always min <= max). */
    public static final class Ward {
        public final BlockPos pos;
        @Nullable
        public UUID owner;
        public String ownerName = "";
        public boolean mega = true;
        public boolean dread = true;
        /** True for a Rain Shield (see {@link #getRain}). */
        public final boolean rain;
        public SpawnWardAccess access = SpawnWardAccess.PRIVATE;
        public WardChunks chunks;
        public int minX, maxX, minY, maxY, minZ, maxZ;

        Ward(BlockPos pos, boolean rain) {
            this.pos = pos;
            this.rain = rain;
            // A new shield stops rain and lets lightning through; a new ward switches both halves on.
            this.dread = !rain;
        }

        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX + 1 && y >= minY && y < maxY + 1 && z >= minZ && z < maxZ + 1
                    && (chunks == null || chunks.contains(pos, x, z));
        }

        /** Puts the corners in order. */
        public void normalise() {
            if (minX > maxX) { int t = minX; minX = maxX; maxX = t; }
            if (minY > maxY) { int t = minY; minY = maxY; maxY = t; }
            if (minZ > maxZ) { int t = minZ; minZ = maxZ; maxZ = t; }
        }

        /** A cube of {@code radius} blocks each way around the ward, like TorchMaster's own torches. */
        public void centreOn(int radius, int worldMinY, int worldMaxY) {
            chunks = null;
            minX = pos.getX() - radius;
            maxX = pos.getX() + radius;
            minZ = pos.getZ() - radius;
            maxZ = pos.getZ() + radius;
            minY = Math.max(worldMinY, pos.getY() - radius);
            maxY = Math.min(worldMaxY, pos.getY() + radius);
        }
    }

    public static final int DEFAULT_RADIUS = 64;

    /** The ward at {@code pos}, made with the default 64-block cube when it has none yet. */
    public Ward getOrCreate(ServerLevel level, BlockPos pos) {
        Ward ward = wards.get(pos.asLong());
        if (ward == null) {
            ward = new Ward(pos.immutable(), rain);
            ward.centreOn(DEFAULT_RADIUS, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
            wards.put(pos.asLong(), ward);
            setDirty();
        }
        return ward;
    }

    @Nullable
    public Ward get(BlockPos pos) {
        return wards.get(pos.asLong());
    }

    public void remove(BlockPos pos) {
        if (wards.remove(pos.asLong()) != null)
            setDirty();
    }

    public boolean isEmpty() {
        return wards.isEmpty();
    }

    public Iterable<Ward> all() {
        return wards.values();
    }

    /** Wards whose box holds the point; usually none, so the common case allocates nothing. */
    public List<Ward> at(double x, double y, double z) {
        List<Ward> out = null;
        for (Ward ward : wards.values()) {
            if (ward.contains(x, y, z)) {
                if (out == null)
                    out = new ArrayList<>(2);
                out.add(ward);
            }
        }
        return out == null ? List.of() : out;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Ward ward : wards.values()) {
            CompoundTag t = new CompoundTag();
            t.put("pos", NbtUtils.writeBlockPos(ward.pos));
            if (ward.owner != null)
                t.putUUID("owner", ward.owner);
            t.putString("ownerName", ward.ownerName);
            t.putBoolean("mega", ward.mega);
            t.putBoolean("dread", ward.dread);
            t.putString("access", ward.access.name());
            t.putInt("minX", ward.minX);
            t.putInt("maxX", ward.maxX);
            t.putInt("minY", ward.minY);
            t.putInt("maxY", ward.maxY);
            t.putInt("minZ", ward.minZ);
            t.putInt("maxZ", ward.maxZ);
            if (ward.chunks != null) t.putByteArray("chunks", ward.chunks.bytes());
            list.add(t);
        }
        tag.put("wards", list);
        return tag;
    }

    private static SpawnWardData load(boolean rain, CompoundTag tag) {
        SpawnWardData data = new SpawnWardData(rain);
        ListTag list = tag.getList("wards", 10);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            BlockPos pos = NbtUtils.readBlockPos(t, "pos").orElse(null);
            if (pos == null)
                continue;
            Ward ward = new Ward(pos, rain);
            if (t.hasUUID("owner"))
                ward.owner = t.getUUID("owner");
            ward.ownerName = t.getString("ownerName");
            ward.mega = t.getBoolean("mega");
            ward.dread = t.getBoolean("dread");
            ward.access = SpawnWardAccess.of(t.getString("access"));
            ward.minX = t.getInt("minX");
            ward.maxX = t.getInt("maxX");
            ward.minY = t.getInt("minY");
            ward.maxY = t.getInt("maxY");
            ward.minZ = t.getInt("minZ");
            ward.maxZ = t.getInt("maxZ");
            ward.chunks = WardChunks.decode(t.getByteArray("chunks"));
            ward.normalise();
            data.wards.put(pos.asLong(), ward);
        }
        return data;
    }
}
