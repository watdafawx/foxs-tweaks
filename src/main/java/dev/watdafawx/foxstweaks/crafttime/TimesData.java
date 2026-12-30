package dev.watdafawx.foxstweaks.crafttime;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import appeng.api.stacks.AEKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** What was learned, per network and item, and how long each product took last time. */
final class TimesData extends SavedData {
    /** The least recently made ones go. */
    private static final int MOST_KEYS = 4000, MOST_NETS = 256;

    record Last(long amount, long ticks) {
    }

    static final class Net {
        final Map<AEKey, Learned> items = new HashMap<>();
        final Map<AEKey, Last> jobs = new HashMap<>();
        long used;
    }

    private final Map<UUID, Net> nets = new HashMap<>();

    static TimesData of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(TimesData::new, TimesData::load), "foxstweaks_crafting_times");
    }

    Net net(UUID id, long now) {
        var net = nets.computeIfAbsent(id, i -> new Net());
        net.used = now;
        return net;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var all = new ListTag();
        nets.entrySet().stream().filter(e -> !e.getValue().items.isEmpty())
                .sorted(Comparator.comparingLong((Map.Entry<UUID, Net> e) -> e.getValue().used).reversed()).limit(MOST_NETS).forEach(e -> {
            var net = new CompoundTag();
            net.putUUID("id", e.getKey());
            net.putLong("used", e.getValue().used);
            var items = new ListTag();
            e.getValue().items.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<AEKey, Learned> i) -> i.getValue().used).reversed())
                    .limit(MOST_KEYS).forEach(i -> {
                var item = i.getValue().save();

                // One item that cannot be written must not cost the others.
                try {
                    item.put("key", i.getKey().toTagGeneric(registries));
                } catch (RuntimeException broken) {
                    return;
                }

                var last = e.getValue().jobs.get(i.getKey());
                if (last != null) {
                    item.putLong("jobAmount", last.amount);
                    item.putLong("jobTicks", last.ticks);
                }
                items.add(item);
            });
            net.put("items", items);
            all.add(net);
        });
        tag.put("nets", all);
        return tag;
    }

    private static TimesData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new TimesData();

        for (var t : tag.getList("nets", Tag.TAG_COMPOUND)) {
            var saved = (CompoundTag) t;

            if (!saved.hasUUID("id"))
                continue;

            var net = data.net(saved.getUUID("id"), saved.getLong("used"));

            for (var i : saved.getList("items", Tag.TAG_COMPOUND)) {
                var item = (CompoundTag) i;
                AEKey key;

                try {
                    // Null for an item of a mod that is gone.
                    key = AEKey.fromTagGeneric(registries, item.getCompound("key"));
                } catch (RuntimeException broken) {
                    continue;
                }

                var learned = Learned.load(item);
                if (key == null || learned == null)
                    continue;

                net.items.put(key, learned);
                if (item.getLong("jobAmount") > 0)
                    net.jobs.put(key, new Last(item.getLong("jobAmount"), item.getLong("jobTicks")));
            }
        }

        return data;
    }
}
