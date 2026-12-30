package dev.watdafawx.foxstweaks.wires.engine;

import com.buuz135.soulplied_energistics.applied.SoulKey;

import appeng.api.networking.security.IActionSource;
import appeng.api.storage.StorageHelper;
import appeng.api.config.Actionable;
import appeng.blockentity.misc.InterfaceBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Souls in ME storage, through Soulplied Energistics. Only loaded with it. */
final class MeSouls {
    static int take(ServerLevel level, BlockPos pos, int amount) {
        if (!(level.getBlockEntity(pos) instanceof InterfaceBlockEntity machine) || !machine.getMainNode().isActive())
            return 0;

        var grid = machine.getMainNode().getGrid();
        return (int) StorageHelper.poweredExtraction(grid.getEnergyService(), grid.getStorageService().getInventory(), SoulKey.INSTANCE, amount,
                IActionSource.ofMachine(machine), Actionable.MODULATE);
    }

    private MeSouls() {
    }
}
