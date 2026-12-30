package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.widget.Bounds;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesBar;
import net.neoforged.fml.ModList;

/** Keeps EMI's lists out of the line under AE2's crafting screens. */
@EmiEntrypoint
public final class CraftTimesEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        // It names AE2 types.
        if (!ModList.get().isLoaded("ae2"))
            return;

        registry.addGenericExclusionArea((screen, consumer) -> {
            var area = CraftTimesBar.area(screen);

            if (area != null)
                consumer.accept(new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
        });
    }
}
