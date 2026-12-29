package dev.watdafawx.foxstweaks.wires.engine;

import com.glodblock.github.appflux.common.me.key.FluxKey;
import com.glodblock.github.appflux.common.me.key.type.EnergyType;

import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.wires.Kind;

/** Applied Flux: FE in storage cells. */
final class MeFlux implements MeKeys {
    @Override
    public AEKey key(Object what) {
        return FluxKey.of(EnergyType.FE);
    }

    @Override
    public Object what(AEKey key) {
        return key instanceof FluxKey flux && flux.getEnergyType() == EnergyType.FE ? Kind.ENERGY : null;
    }
}
