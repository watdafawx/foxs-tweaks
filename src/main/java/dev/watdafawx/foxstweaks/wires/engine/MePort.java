package dev.watdafawx.foxstweaks.wires.engine;

import java.util.List;
import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.misc.InterfaceBlockEntity;
import dev.watdafawx.foxstweaks.wires.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

record MePort(IGrid grid, IActionSource source) implements Endpoint.Network {
    static Endpoint.Network open(ServerLevel world, NodeRef node) {
        if (!(world.getBlockEntity(node.pos()) instanceof InterfaceBlockEntity be)
                || !be.getMainNode().isActive()) return null;
        return new MePort(be.getMainNode().getGrid(), IActionSource.ofMachine(be));
    }

    public void offers(Endpoint endpoint, List<Endpoint.Offer> out, Wire wire) {
        if (wire.deny() || wire.filter().isEmpty()) return;
        var storage = grid.getStorageService();
        var contents = wire.keep() > 0 ? storage.getInventory().getAvailableStacks() : storage.getCachedInventory();
        for (var entry : contents) {
            if (entry.getLongValue() <= 0) continue;
            Object stack = switch (entry.getKey()) {
                case AEItemKey i when wire.kind() == Kind.ITEM -> i.toStack(1);
                case AEFluidKey f when wire.kind() == Kind.FLUID -> f.toStack(1);
                default -> null;
            };
            if (stack != null && WireEngine.matches(wire, stack))
                out.add(new Endpoint.Offer(endpoint, grid, 0, stack, entry.getLongValue()));
        }
    }

    public int transfer(Object stack, int amount, boolean simulate, boolean extract) {
        AEKey key = stack instanceof ItemStack i ? AEItemKey.of(i) : AEFluidKey.of((FluidStack) stack);
        var mode = simulate ? Actionable.SIMULATE : Actionable.MODULATE;
        var inventory = grid.getStorageService().getInventory();
        return (int) (extract
                ? StorageHelper.poweredExtraction(grid.getEnergyService(), inventory, key, amount, source, mode)
                : StorageHelper.poweredInsert(grid.getEnergyService(), inventory, key, amount, source, mode));
    }
}
