package dev.watdafawx.foxstweaks.wires.engine;

import java.util.*;
import dev.watdafawx.foxstweaks.wires.*;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.items.*;

final class Endpoint {
    final NodeRef node;
    final Kind kind;
    final Optional<Direction> side;
    private ServerLevel level;
    private final List<BlockCapabilityCache<?, Direction>> caches = new ArrayList<>();
    private final List<Object> handlers = new ArrayList<>();
    private boolean furnace;
    interface Network {
        Object grid();
        void offers(Endpoint endpoint, List<Offer> out, Wire wire);
        int transfer(Object stack, int amount, boolean simulate, boolean extract);
    }
    Network me;

    Endpoint(NodeRef node, Kind kind, Optional<Direction> side) {
        this.node = node;
        this.kind = kind;
        this.side = side;
    }

    boolean sameBlock(Endpoint other) {
        return node.dimension().equals(other.node.dimension()) && node.pos().equals(other.node.pos());
    }

    boolean open(MinecraftServer server) {
        var world = server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));
        handlers.clear();
        me = null;
        if (world == null || !world.hasChunkAt(node.pos())) return false;
        if (node.storageNetwork() && kind != Kind.ENERGY) {
            if (ModList.get().isLoaded("ae2")) me = MePort.open(world, node);
            return true;
        }
        if (level != world) {
            level = world;
            caches.clear();
            for (var face : Direction.values()) {
                if (side.isPresent() && side.get() != face) continue;
                caches.add(switch (kind) {
                    case ITEM -> BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, world, node.pos(), face);
                    case FLUID -> BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK, world, node.pos(), face);
                    case ENERGY -> BlockCapabilityCache.create(Capabilities.EnergyStorage.BLOCK, world, node.pos(), face);
                });
            }
        }
        furnace = kind == Kind.ITEM && side.isEmpty()
                && world.getBlockEntity(node.pos()) instanceof AbstractFurnaceBlockEntity;
        for (var cache : caches) {
            var handler = cache.getCapability();
            if (handler != null && !handlers.contains(handler)) handlers.add(handler);
        }
        return true;
    }

    record Offer(Endpoint source, Object handler, int slot, Object stack, long count) {
        Object type() {
            return stack instanceof ItemStack i ? i.getItem() : stack instanceof FluidStack f ? f.getFluid() : Kind.ENERGY;
        }

        int take(int amount, boolean simulate) {
            if (handler instanceof IItemHandler h) {
                if (!ItemStack.isSameItemSameComponents(h.getStackInSlot(slot), (ItemStack) stack)) return 0;
                return h.extractItem(slot, amount, simulate).getCount();
            }
            if (handler instanceof IFluidHandler h)
                return h.drain(((FluidStack) stack).copyWithAmount(amount),
                        simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE).getAmount();
            if (handler instanceof IEnergyStorage h) return h.extractEnergy(amount, simulate);
            return source.me.transfer(stack, amount, simulate, true);
        }
    }

    void offers(List<Offer> out, Wire wire) {
        if (me != null) {
            me.offers(this, out, wire);
            return;
        }
        // Sided wrappers can expose the same slots on every face. Count one view per block.
        for (var handler : handlers) {
            int before = out.size();
            if (handler instanceof IItemHandler h) {
                for (int i = 0; i < h.getSlots(); i++) {
                    var stack = h.getStackInSlot(i);
                    if (!stack.isEmpty() && WireEngine.matches(wire, stack))
                        out.add(new Offer(this, h, i, stack.copy(), stack.getCount()));
                    if (furnace) break; // DOWN exposes result first, then bucket/fuel.
                }
            } else if (handler instanceof IFluidHandler h) {
                for (int i = 0; i < h.getTanks(); i++) {
                    var stack = h.getFluidInTank(i);
                    if (!stack.isEmpty() && WireEngine.matches(wire, stack))
                        out.add(new Offer(this, h, i, stack.copy(), stack.getAmount()));
                }
            } else if (handler instanceof IEnergyStorage h && h.canExtract() && h.getEnergyStored() > 0)
                out.add(new Offer(this, h, 0, Kind.ENERGY, h.getEnergyStored()));
            if (furnace || out.size() != before) return;
        }
    }

    int put(Object stack, int amount, boolean simulate) {
        if (me != null) return me.transfer(stack, amount, simulate, false);
        for (var handler : handlers) {
            int accepted;
            if (handler instanceof IItemHandler h)
                accepted = amount - ItemHandlerHelper.insertItemStacked(h,
                        ((ItemStack) stack).copyWithCount(amount), simulate).getCount();
            else if (handler instanceof IFluidHandler h)
                accepted = h.fill(((FluidStack) stack).copyWithAmount(amount),
                        simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE);
            else accepted = ((IEnergyStorage) handler).receiveEnergy(amount, simulate);
            if (accepted > 0) return accepted;
        }
        return 0;
    }
}
