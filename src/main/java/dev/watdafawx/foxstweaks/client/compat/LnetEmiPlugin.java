package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.widget.Bounds;
import dev.watdafawx.foxstweaks.client.lnet.LnetClient;
import net.neoforged.fml.ModList;

/** Keeps EMI's item and favourite panels out of what we draw beside Logistics Networks' screens. */
@EmiEntrypoint
public final class LnetEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        // LnetClient names Logistics Networks types.
        if (!ModList.get().isLoaded("logisticsnetworks"))
            return;

        registry.addGenericExclusionArea((screen, consumer) -> {
            for (var area : LnetClient.covered(screen))
                consumer.accept(new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
        });
    }
}
