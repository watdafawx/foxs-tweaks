package dev.watdafawx.foxstweaks.dev;

import com.glodblock.github.appflux.common.AFSingletons;
import com.glodblock.github.appflux.common.me.key.FluxKey;
import com.glodblock.github.appflux.common.me.key.type.EnergyType;

import appeng.api.stacks.AEKey;
import net.minecraft.world.item.ItemStack;

/** Applied Flux for {@link MeWorkshop}; only loaded when the mod is there. */
final class MeFluxCells {
    static ItemStack cell() {
        return new ItemStack(AFSingletons.FE_CELL_1M);
    }

    static AEKey key() {
        return FluxKey.of(EnergyType.FE);
    }

    private MeFluxCells() {
    }
}
