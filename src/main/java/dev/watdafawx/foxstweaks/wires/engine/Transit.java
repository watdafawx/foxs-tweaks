package dev.watdafawx.foxstweaks.wires.engine;

import java.util.*;
import dev.watdafawx.foxstweaks.wires.*;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.fluids.FluidStack;

/** An insert can change after simulation, and output-only slots can reject rollback. */
final class Transit extends SavedData {
    private record Pending(Endpoint target, Object stack, int count) {}
    private final List<Pending> pending = new ArrayList<>();

    static Transit get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(Transit::new, Transit::load), "foxstweaks_wire_transit");
    }

    void hold(Endpoint.Offer offer, Endpoint dest, int count) {
        pending.add(new Pending(dest, offer.stack(), count));
        setDirty();
    }

    void retry(MinecraftServer server) {
        var it = pending.listIterator();
        while (it.hasNext()) {
            var p = it.next();
            if (!p.target.open(server)) continue;
            // The block it was for is gone, so nothing will ever take it: into the world with it.
            var world = server.getLevel(ResourceKey.create(Registries.DIMENSION, p.target.node.dimension()));
            if (p.stack instanceof ItemStack item && world.isEmptyBlock(p.target.node.pos())) {
                for (int left = p.count; left > 0; left -= item.getMaxStackSize())
                    Block.popResource(world, p.target.node.pos(), item.copyWithCount(Math.min(left, item.getMaxStackSize())));
                it.remove();
                setDirty();
                continue;
            }
            int sent = p.target.put(p.stack, p.count, false);
            if (sent <= 0) continue;
            if (sent == p.count) it.remove();
            else it.set(new Pending(p.target, p.stack, p.count - sent));
            setDirty();
        }
    }

    private static Transit load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new Transit();
        for (var entry : tag.getList("pending", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            var node = NodeRef.CODEC.parse(NbtOps.INSTANCE, row.get("node")).getOrThrow();
            var kind = Kind.valueOf(row.getString("kind"));
            var dest = new Endpoint(node, kind, Optional.ofNullable(Direction.byName(row.getString("side"))));
            Object stack = switch (kind) {
                case ITEM -> ItemStack.parse(registries, row.get("stack")).orElseThrow();
                case FLUID -> FluidStack.parse(registries, row.get("stack")).orElseThrow();
                case ENERGY -> Kind.ENERGY;
            };
            data.pending.add(new Pending(dest, stack, row.getInt("count")));
        }
        return data;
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
            if (p.stack instanceof ItemStack i) row.put("stack", i.copyWithCount(1).save(registries));
            if (p.stack instanceof FluidStack f) row.put("stack", f.save(registries));
            rows.add(row);
        }
        tag.put("pending", rows);
        return tag;
    }
}
