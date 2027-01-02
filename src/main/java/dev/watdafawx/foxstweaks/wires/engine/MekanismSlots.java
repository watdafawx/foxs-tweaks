package dev.watdafawx.foxstweaks.wires.engine;

import java.util.List;
import java.util.Locale;

import mekanism.api.inventory.IInventorySlot;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Which slot of a Mekanism machine a side shows: that changes with its side configuration. Only loaded with Mekanism. */
final class MekanismSlots {
    static boolean is(BlockEntity be) {
        return be instanceof TileEntityMekanism tile && tile.hasInventory();
    }

    static int number(BlockEntity be, Direction face, int index) {
        var tile = (TileEntityMekanism) be;
        var shown = tile.getInventorySlots(face);
        return index < shown.size() ? number(tile.getInventorySlots(null), shown.get(index)) : -1;
    }

    static boolean owns(net.minecraft.world.inventory.Slot slot) {
        return slot instanceof mekanism.common.inventory.container.slot.InventoryContainerSlot;
    }

    /** The same for a slot of its screen, -1 when it is none of the machine. */
    static int number(BlockEntity be, net.minecraft.world.inventory.Slot slot) {
        return slot instanceof mekanism.common.inventory.container.slot.InventoryContainerSlot ours ? number(((TileEntityMekanism) be).getInventorySlots(null), ours.getInventorySlot()) : -1;
    }

    private static int number(List<IInventorySlot> all, IInventorySlot slot) {
        for (var i = 0; i < all.size(); i++)
            if (all.get(i) == slot)
                return i;

        return -1;
    }

    static String role(BlockEntity be, int number) {
        var all = ((TileEntityMekanism) be).getInventorySlots(null);

        // The second thing a machine needs: what the combiner adds, or what is turned into the gas of a compressor.
        if (number < all.size() && be instanceof mekanism.common.tile.interfaces.ISideConfiguration sides
                && sides.getConfig().getConfig(mekanism.common.lib.transmitter.TransmissionType.ITEM) instanceof mekanism.common.tile.component.config.ConfigInfo items
                && items.getSlotInfo(mekanism.common.tile.component.config.DataType.EXTRA) instanceof mekanism.common.tile.component.config.slot.InventorySlotInfo extra
                && extra.hasSlot(all.get(number)))
            return "extra";

        var name = number < all.size() ? all.get(number).getClass().getSimpleName().toLowerCase(Locale.ROOT) : "";
        return name.contains("output") ? "out" : name.contains("input") ? "in" : name.contains("energy") ? "power" : name.contains("fuel") ? "fuel"
                : name.contains("fluid") ? "fluid" : name.contains("chemical") ? "chemical" : "";
    }

    private MekanismSlots() {
    }
}
