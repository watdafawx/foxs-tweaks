package dev.watdafawx.foxstweaks.wires.engine;

import appeng.api.stacks.AEKey;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.chemical.ChemicalStack;

/** Applied Mekanistics. */
final class MeChemicals implements MeKeys {
    @Override
    public AEKey key(Object what) {
        return MekanismKey.of((ChemicalStack) what);
    }

    @Override
    public Object what(AEKey key) {
        return key instanceof MekanismKey chemical ? chemical.withAmount(1) : null;
    }
}
