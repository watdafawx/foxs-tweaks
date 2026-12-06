package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import net.neoforged.fml.ModList;

/**
 * EMI side of the Enchanting Infuser x Apothic Enchanting integration. Apothic Enchanting ships a JEI category but no
 * EMI one, so on an EMI-only pack (no JEI, so no JEMI bridge) infusion recipes were invisible: {@link InfuserEmiApoth}
 * adds an "Infusion Enchanting" category with the enchanting tables and both infusers as workstations, and "+" on it
 * fills the open Infuser. With JEI also installed, EMI already shows Apothic's JEI category through JEMI, and our JEI
 * plugin supplies the catalysts and the transfer there, so this adds nothing. EMI finds this class by its annotation.
 */
@EmiEntrypoint
public final class InfuserEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        if (!ModList.get().isLoaded("apothic_enchanting"))
            return;
        if (ModList.get().isLoaded("enchantinginfuser"))
            InfuserEmiApoth.registerExclusion(registry);
        if (!ModList.get().isLoaded("jei"))
            InfuserEmiApoth.register(registry);
    }
}
