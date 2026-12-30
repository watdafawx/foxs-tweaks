package dev.watdafawx.foxstweaks.wires.engine;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.me.MeCraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What wires that stock their target have ordered from AE2: at most one job per wire and thing. Kept apart from the {@link Route}s, which are
 * made anew on every change of a chart, and saved, so that neither that nor a restart orders anything twice. The items themselves are never
 * here: AE2 puts them into its storage, and the wire takes them from there like any others.
 */
final class WireCrafts extends SavedData {
    private static final Factory<WireCrafts> FACTORY = new Factory<>(WireCrafts::new, WireCrafts::load);
    /** Pauses in ticks: after a job until its items surely show, before asking again for a pattern or a CPU, and after a failure. */
    private static final int SETTLE = 20, LOOK = 40, BUSY = 100, FIRST = 200, LONGEST = 6000;

    /** @param type the item or fluid id, as in the filter */
    record Key(UUID net, int wire, String type) {
    }

    /** What came of a look at one thing. */
    record Answer(Status status, @Nullable Component missing) {
    }

    private static final class Entry {
        /** The settings it was asked for: after a change of those it is tried again at once. */
        @Nullable Wire wire;
        @Nullable MeCraft craft;
        /** The running job, also while {@link #craft} is not made yet after a restart. */
        @Nullable UUID job;
        int wait, pause = FIRST;
        @Nullable Answer failed;
    }

    private final Map<Key, Entry> entries = new LinkedHashMap<>();

    static WireCrafts get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "foxstweaks_wire_crafts");
    }

    /**
     * Goes on with what is ordered for that, or orders so much when nothing is.
     *
     * @param lacks how much is needed and not in the storage; 0 only looks after a job that is there
     * @return null when there is nothing to say
     */
    @Nullable Answer want(Endpoint.Network me, Key key, Wire wire, Object type, long lacks, int now) {
        var entry = entries.get(key);

        if (entry == null) {
            if (lacks <= 0)
                return null;

            entries.put(key, entry = new Entry());
        }

        if (!wire.equals(entry.wire)) {
            entry.wire = wire;
            entry.wait = 0;
            entry.pause = FIRST;
        }

        if (entry.craft == null && entry.job != null)
            entry.craft = me.resume(type, entry.job);

        if (entry.craft == null) {
            if (lacks <= 0)
                return null;

            if (now < entry.wait)
                return entry.failed;

            if (!ServerConfig.WIRES_AUTOCRAFT.get())
                return null;

            // One plan at a time for each wire: working them out is what costs.
            if (entries.entrySet().stream().anyMatch(e -> e.getKey().wire == key.wire && e.getKey().net.equals(key.net) && e.getValue().craft != null
                    && e.getValue().job == null))
                return entry.failed;

            entry.craft = me.craft(type, lacks);
        }

        var state = entry.craft.tick();

        if (state.working()) {
            if (entry.craft.job() != null && !entry.craft.job().equals(entry.job)) {
                entry.job = entry.craft.job();
                setDirty();
            }

            // While it only works out whether it can now, the last answer stands: else a problem would blink with every try.
            if (state == MeCraft.State.CALCULATING && entry.failed != null)
                return entry.failed;

            entry.failed = null;
            return new Answer(Status.CRAFTING, null);
        }

        var status = switch (state) {
            case NO_PATTERN -> Status.NO_PATTERN;
            case MISSING -> Status.MISSING;
            case NO_CPU -> Status.NO_CPU;
            case CPU_BUSY -> Status.CPU_BUSY;
            case CANCELLED -> Status.CANCELLED;
            // The items are on their way into the storage.
            default -> Status.CRAFTING;
        };
        entry.failed = new Answer(status, entry.craft.missing());
        entry.craft = null;

        if (entry.job != null) {
            entry.job = null;
            setDirty();
        }

        if (state == MeCraft.State.DONE) {
            entry.pause = FIRST;
            entry.wait = now + SETTLE;
        } else if (state == MeCraft.State.MISSING || state == MeCraft.State.CANCELLED) {
            entry.wait = now + entry.pause;
            entry.pause = Math.min(LONGEST, entry.pause * 2);
        } else {
            // A free CPU that may not be used by machines is only noticed after planning.
            entry.wait = now + (state == MeCraft.State.CPU_BUSY ? BUSY : LOOK);
        }

        return entry.failed;
    }

    /** Forgets what is no longer asked for. A job that is running goes on, and its items stay in the storage. */
    void tidy(WireStore store) {
        if (entries.entrySet().removeIf(e -> {
            var net = store.net(e.getKey().net);
            var wire = net == null ? null : net.graph.wires().get(e.getKey().wire);

            if (wire != null && stocks(wire, e.getKey().type))
                return false;

            if (e.getValue().craft != null)
                e.getValue().craft.drop();

            return true;
        }))
            setDirty();
    }

    private static boolean stocks(Wire wire, String type) {
        return wire.filters().slots().stream().anyMatch(s -> s.stream().anyMatch(e -> wire.stock(e) > 0 && ResourceLocation.tryParse(e.id()) instanceof ResourceLocation id && id.toString().equals(type)));
    }

    /** What is still being worked out would keep a thread of AE2 waiting. */
    void stop() {
        entries.values().stream().filter(e -> e.craft != null).forEach(e -> e.craft.drop());
    }

    /** How many jobs run, for the dev checks. */
    int running() {
        return (int) entries.values().stream().filter(e -> e.job != null).count();
    }

    private static WireCrafts load(CompoundTag tag, HolderLookup.Provider registries) {
        var all = new WireCrafts();

        for (var saved : tag.getList("jobs", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) saved;
            var entry = new Entry();
            entry.job = row.getUUID("job");
            all.entries.put(new Key(row.getUUID("network"), row.getInt("wire"), row.getString("type")), entry);
        }

        return all;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();
        entries.forEach((key, entry) -> {
            if (entry.job == null)
                return;

            var row = new CompoundTag();
            row.putUUID("network", key.net);
            row.putInt("wire", key.wire);
            row.putString("type", key.type);
            row.putUUID("job", entry.job);
            rows.add(row);
        });
        tag.put("jobs", rows);
        return tag;
    }
}
