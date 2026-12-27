package dev.watdafawx.foxstweaks.wires;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Every player's {@link WireGraph}, saved with the overworld. Call {@link #setDirty()} after changing a graph. */
public final class WireStore extends SavedData {
    private static final String NAME = "foxstweaks_wires";
    private static final Factory<WireStore> FACTORY = new Factory<>(WireStore::new, WireStore::load);

    private final Map<UUID, WireGraph> graphs = new HashMap<>();
    private final Map<UUID, Map<Integer, Status>> status = new HashMap<>();

    public static WireStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public Map<UUID, WireGraph> graphs() {
        return graphs;
    }

    public WireGraph graph(UUID owner) {
        return graphs.computeIfAbsent(owner, id -> new WireGraph());
    }

    /** The owner of the graph that knows this node, or null. */
    public UUID ownerOf(UUID node) {
        return graphs.entrySet().stream().filter(e -> e.getValue().nodes().containsKey(node)).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /** What the engine last saw, per wire id. Written by the engine, read for the chart. */
    public Map<Integer, Status> status(UUID owner) {
        return status.computeIfAbsent(owner, id -> new HashMap<>());
    }

    private static WireStore load(CompoundTag tag, HolderLookup.Provider registries) {
        var store = new WireStore();
        var all = tag.getCompound("graphs");

        for (var key : all.getAllKeys()) {
            WireGraph.CODEC.parse(NbtOps.INSTANCE, all.get(key))
                    .resultOrPartial(error -> com.mojang.logging.LogUtils.getLogger().error("Wires: {}", error))
                    .ifPresent(graph -> store.graphs.put(UUID.fromString(key), graph));
        }

        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var all = new CompoundTag();
        graphs.forEach((owner, graph) -> all.put(owner.toString(), WireGraph.CODEC.encodeStart(NbtOps.INSTANCE, graph).getOrThrow()));
        tag.put("graphs", all);
        return tag;
    }
}
