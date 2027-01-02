package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;

/** An insert can change after simulation, and output-only slots can reject rollback. */
final class Transit extends SavedData {
    private record Pending(Endpoint target, Object what, int count) {
    }

    private final List<Pending> pending = new ArrayList<>();
    /** What could not be read, most likely as its mod is not installed now. Written back as it was. */
    private final List<Tag> unread = new ArrayList<>();

    static Transit get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(Transit::new, Transit::load), "foxstweaks_wire_transit");
    }

    void hold(Object what, Endpoint dest, int count) {
        pending.add(new Pending(dest, what, count));
        setDirty();
    }

    void retry(MinecraftServer server) {
        var it = pending.listIterator();

        while (it.hasNext()) {
            var p = it.next();

            if (!p.target.open(server))
                continue;

            var world = p.target.level(server);

            // The block it was for is gone, so nothing will ever take it: into the world with it.
            if (p.what instanceof ItemStack item && world.isEmptyBlock(p.target.node.pos())) {
                for (var left = p.count; left > 0; left -= item.getMaxStackSize())
                    Block.popResource(world, p.target.node.pos(), item.copyWithCount(Math.min(left, item.getMaxStackSize())));

                it.remove();
                setDirty();
                continue;
            }

            var sent = p.target.put(p.what, p.count, false);

            if (sent <= 0)
                continue;

            if (sent == p.count)
                it.remove();
            else
                it.set(new Pending(p.target, p.what, p.count - sent));

            setDirty();
        }
    }

    private static Transit load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new Transit();

        for (var entry : tag.getList("pending", Tag.TAG_COMPOUND)) {
            var read = read((CompoundTag) entry, registries);

            if (read != null) {
                data.pending.add(read);
            } else {
                data.unread.add(entry);
                LogUtils.getLogger().warn("Wires: something on its way could not be read and waits: {}", entry);
            }
        }

        return data;
    }

    private static @Nullable Pending read(CompoundTag row, HolderLookup.Provider registries) {
        var kind = Kind.moving().stream().filter(k -> k.name().equals(row.getString("kind"))).findFirst();
        var node = NodeRef.CODEC.parse(NbtOps.INSTANCE, row.get("node")).result();

        if (kind.isEmpty() || node.isEmpty())
            return null;

        var what = Carrier.of(kind.get()).load(row.get("stack"), registries);
        var side = Optional.ofNullable(Direction.byName(row.getString("side")));
        // Written without one that fits, it would land in any slot.
        var rules = row.contains("slots") ? SlotRules.LIST.parse(NbtOps.INSTANCE, row.get("slots")).result() : Optional.<List<SlotRules.Rule>>empty();

        if (what.isEmpty() || row.contains("slots") && rules.isEmpty())
            return null;

        var pick = rules.map(r -> new SlotPick(node.get(), side, r, false)).orElse(null);
        return new Pending(new Endpoint(node.get(), kind.get(), side, pick), what.get(), row.getInt("count"));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var rows = new ListTag();

        for (var p : pending) {
            var row = new CompoundTag();
            row.put("node", NodeRef.CODEC.encodeStart(NbtOps.INSTANCE, p.target.node).getOrThrow());
            row.putString("kind", p.target.kind.name());
            p.target.side.ifPresent(side -> row.putString("side", side.getName()));
            row.putInt("count", p.count);

            if (p.target.pick != null)
                row.put("slots", SlotRules.LIST.encodeStart(NbtOps.INSTANCE, p.target.pick.rules).getOrThrow());

            row.put("stack", Carrier.of(p.target.kind).save(p.what, registries));
            rows.add(row);
        }

        rows.addAll(unread);
        tag.put("pending", rows);
        return tag;
    }
}
