package dev.watdafawx.foxstweaks.magnet;

import appeng.api.AECapabilities;
import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

final class CollectorAe2 {
    private final IManagedGridNode node;

    CollectorAe2(ItemCollectorBlockEntity collector) {
        node = GridHelper.createManagedNode(collector, (owner, n) -> owner.setChanged())
                .setInWorldNode(true).setFlags(GridFlags.REQUIRE_CHANNEL)
                .setVisualRepresentation(MagnetBlocks.ITEM_COLLECTOR.get());
    }

    void create(ItemCollectorBlockEntity collector) {
        node.create(collector.getLevel(), collector.getBlockPos());
    }

    void destroy() {
        if (node.getNode() != null)
            node.destroy();
    }

    void save(net.minecraft.nbt.CompoundTag tag) {
        node.saveToNBT(tag);
    }

    void load(net.minecraft.nbt.CompoundTag tag) {
        node.loadFromNBT(tag);
    }

    static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, MagnetBlocks.COLLECTOR.get(),
                (be, context) -> side -> be.ae.node.getNode());
    }

    record Output(IGrid grid, IActionHost host, String status) {
        int insert(ItemStack stack) {
            if (grid == null || stack.isEmpty())
                return 0;
            return (int) StorageHelper.poweredInsert(grid.getEnergyService(), grid.getStorageService().getInventory(),
                    AEItemKey.of(stack), stack.getCount(), IActionSource.ofMachine(host), Actionable.MODULATE);
        }

        /** Millibuckets the network took. */
        int insert(net.minecraft.world.level.material.Fluid fluid, int amount) {
            if (grid == null)
                return 0;
            return (int) StorageHelper.poweredInsert(grid.getEnergyService(), grid.getStorageService().getInventory(),
                    appeng.api.stacks.AEFluidKey.of(fluid), amount, IActionSource.ofMachine(host), Actionable.MODULATE);
        }

        /** Reachable, and really without room for this item. */
        boolean full(ItemStack stack) {
            return grid != null && MagnetAe2.full(grid, stack, IActionSource.ofMachine(host));
        }

        long held(ItemStack stack) {
            return grid == null ? 0 : grid.getStorageService().getInventory().getAvailableStacks().get(AEItemKey.of(stack));
        }
    }

    Output resolve(ItemCollectorBlockEntity collector) {
        var n = node.getNode();
        boolean wired = n != null && !n.getConnections().isEmpty();
        if (wired && n.isActive())
            return new Output(n.getGrid(), node::getNode, "cable");

        var pos = collector.components().get(dev.watdafawx.foxstweaks.FoxsTweaksComponents.MAGNET_LINK.get());
        var level = (ServerLevel) collector.getLevel();
        var remote = pos == null ? null : level.getServer().getLevel(pos.dimension());
        if (remote != null && remote.isLoaded(pos.pos())
                && remote.getBlockEntity(pos.pos()) instanceof IWirelessAccessPoint point
                && point.isActive() && point.getGrid() != null && (remote == level || MagnetAe2.boosted(level, point)))
            return new Output(point.getGrid(), point, "wireless");
        return new Output(null, null, wired || pos != null ? "offline" : "unlinked");
    }
}
