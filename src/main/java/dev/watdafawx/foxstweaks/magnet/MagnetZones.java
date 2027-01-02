package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/** Areas where magnets do nothing, saved with the world. A zone stops its owner's magnet, or everyone's. */
public final class MagnetZones extends SavedData {
    public static final int MAX_PER_PLAYER = 32;
    public static final int MAX_SIZE = 512;

    /** {@code number} is what an unnamed zone is called by: its owner's, given once, so that no change to a zone moves it in the list. */
    public record Zone(UUID owner, ResourceKey<Level> dimension, BlockPos min, BlockPos max, boolean everyone, String name, int number) {
        public static final int NAME = 24;
        static final Codec<Zone> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Zone::owner),
                ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(Zone::dimension),
                BlockPos.CODEC.fieldOf("min").forGetter(Zone::min),
                BlockPos.CODEC.fieldOf("max").forGetter(Zone::max),
                Codec.BOOL.fieldOf("everyone").forGetter(Zone::everyone),
                Codec.STRING.optionalFieldOf("name", "").forGetter(Zone::name),
                Codec.INT.optionalFieldOf("number", 0).forGetter(Zone::number)
        ).apply(i, Zone::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, Zone> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

        public static Zone of(UUID owner, ResourceKey<Level> dimension, BlockPos a, BlockPos b, boolean everyone) {
            BlockPos min = BlockPos.min(a, b);
            BlockPos max = BlockPos.max(a, b);
            max = new BlockPos(Math.min(max.getX(), min.getX() + MAX_SIZE - 1), max.getY(), Math.min(max.getZ(), min.getZ() + MAX_SIZE - 1));
            return new Zone(owner, dimension, min, max, everyone, "", 0);
        }

        public Zone between(BlockPos min, BlockPos max) {
            return new Zone(owner, dimension, min, max, everyone, name, number);
        }

        public Zone forEveryone(boolean everyone) {
            return new Zone(owner, dimension, min, max, everyone, name, number);
        }

        public Zone named(String name) {
            return new Zone(owner, dimension, min, max, everyone, name.length() > NAME ? name.substring(0, NAME) : name, number);
        }

        public Zone numbered(int number) {
            return new Zone(owner, dimension, min, max, everyone, name, number);
        }

        /** Width, height and depth, as "7x5x7". */
        public String size() {
            return (max.getX() - min.getX() + 1) + "x" + (max.getY() - min.getY() + 1) + "x" + (max.getZ() - min.getZ() + 1);
        }

        boolean covers(Level level, Vec3 pos, UUID player) {
            return (everyone || owner.equals(player)) && level.dimension() == dimension
                    && pos.x >= min.getX() && pos.x < max.getX() + 1
                    && pos.y >= min.getY() && pos.y < max.getY() + 1
                    && pos.z >= min.getZ() && pos.z < max.getZ() + 1;
        }
    }

    private final List<Zone> zones = new ArrayList<>();
    /** MagnetBlocker blocks, kept here so they work with their chunk unloaded. */
    private final Map<GlobalPos, MagnetBlocker> blockers = new HashMap<>();

    public static MagnetZones get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(MagnetZones::new, MagnetZones::load), "foxstweaks_magnet_zones");
    }

    private static MagnetZones load(CompoundTag tag, HolderLookup.Provider registries) {
        MagnetZones data = new MagnetZones();
        // Added one by one: zones saved before they had numbers get theirs here.
        Zone.CODEC.listOf().parse(NbtOps.INSTANCE, tag.get("zones")).result().ifPresent(list -> list.forEach(z -> data.zones.add(data.withNumber(z))));
        MagnetBlocker.CODEC.listOf().parse(NbtOps.INSTANCE, tag.get("blockers")).result()
                .ifPresent(list -> list.forEach(d -> data.blockers.put(d.at(), d)));
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        Zone.CODEC.listOf().encodeStart(NbtOps.INSTANCE, zones).result().ifPresent(value -> tag.put("zones", value));
        MagnetBlocker.CODEC.listOf().encodeStart(NbtOps.INSTANCE, List.copyOf(blockers.values())).result()
                .ifPresent(value -> tag.put("blockers", value));
        return tag;
    }

    public boolean blocked(Level level, Vec3 pos, UUID player) {
        for (Zone zone : zones)
            if (zone.covers(level, pos, player))
                return true;

        for (MagnetBlocker blocker : blockers.values())
            if (blocker.covers(level, pos, player))
                return true;

        return false;
    }

    /** In a field that stops every magnet: what other mods' magnets, which have no owner to us, must leave alone. */
    public boolean blocksEveryone(Level level, Vec3 pos) {
        for (Zone zone : zones)
            if (zone.everyone() && zone.covers(level, pos, MagnetBlocker.NOBODY))
                return true;

        for (MagnetBlocker blocker : blockers.values())
            if (blocker.active() && level.dimension() == blocker.at().dimension() && blocker.inside(pos))
                return true;

        return false;
    }

    public MagnetBlocker blocker(GlobalPos at) {
        return blockers.get(at);
    }

    public void put(MagnetBlocker blocker) {
        blockers.put(blocker.at(), blocker);
        setDirty();
    }

    public void removeMagnetBlocker(GlobalPos at) {
        if (blockers.remove(at) != null)
            setDirty();
    }

    /** The zones a player sees: their own and the ones that apply to everyone. */
    public List<Zone> visibleTo(UUID player) {
        return zones.stream().filter(z -> z.everyone() || z.owner().equals(player)).toList();
    }

    public boolean add(Zone zone) {
        if (zones.stream().filter(z -> z.owner().equals(zone.owner())).count() >= MAX_PER_PLAYER)
            return false;

        zones.add(withNumber(zone));
        setDirty();
        return true;
    }

    /** The zone with its own number if its owner has no other of that one, else with the lowest free one. */
    private Zone withNumber(Zone zone) {
        var taken = zones.stream().filter(z -> z.owner().equals(zone.owner())).mapToInt(Zone::number).boxed().collect(Collectors.toSet());
        if (zone.number() > 0 && !taken.contains(zone.number()))
            return zone;

        int free = 1;
        while (taken.contains(free))
            free++;

        return zone.numbered(free);
    }

    /** Owners remove their own zones; operators any. */
    public void remove(Zone zone, UUID player, boolean op) {
        if ((op || zone.owner().equals(player)) && zones.remove(zone))
            setDirty();
    }
}
