package dev.watdafawx.foxstweaks.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Where each hologram came off a contraption: hologram id -> the world block (one of the contraption's own blocks)
 * it rode on, plus where the hologram itself was put down.
 *
 * <p>Assembly only grabs holograms touching a contraption block, so a sign floating two blocks over a train roof, or
 * one attached by hand, stayed behind when the train was disassembled and assembled again. With this, assembly also
 * takes a hologram back when its home block is part of the new contraption and the hologram has not been moved since.
 * Plain vanilla types, so it is safe to load without Create; only {@link CreateHologramCompat} uses it.
 */
public final class ContraptionHomes extends SavedData {
    private static final String NAME = "foxstweaks_contraption_homes";

    public record Home(BlockPos block, BlockPos placedAt) {
    }

    private final Map<String, Home> homes = new HashMap<>();

    public static ContraptionHomes get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(ContraptionHomes::new, ContraptionHomes::load, null), NAME);
    }

    @Nullable
    public Home get(String hologramId) {
        return this.homes.get(hologramId);
    }

    public boolean isEmpty() {
        return this.homes.isEmpty();
    }

    public void put(String hologramId, Home home) {
        this.homes.put(hologramId, home);
        setDirty();
    }

    public void remove(String hologramId) {
        if (this.homes.remove(hologramId) != null)
            setDirty();
    }

    /** Drops homes of holograms that no longer exist. */
    public void retain(java.util.Set<String> ids) {
        if (this.homes.keySet().retainAll(ids))
            setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag all = new CompoundTag();
        this.homes.forEach((id, home) -> {
            CompoundTag t = new CompoundTag();
            t.putLong("block", home.block().asLong());
            t.putLong("placed", home.placedAt().asLong());
            all.put(id, t);
        });
        tag.put("homes", all);
        return tag;
    }

    private static ContraptionHomes load(CompoundTag tag, HolderLookup.Provider registries) {
        ContraptionHomes data = new ContraptionHomes();
        CompoundTag all = tag.getCompound("homes");
        for (String id : all.getAllKeys()) {
            CompoundTag t = all.getCompound(id);
            data.homes.put(id, new Home(BlockPos.of(t.getLong("block")), BlockPos.of(t.getLong("placed"))));
        }
        return data;
    }
}
