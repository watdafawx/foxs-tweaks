package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.widget.Bounds;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;

/** Keeps EMI's panels out of our effects panel. EMI has no way to drop the room it keeps for the vanilla list as well. */
@EmiEntrypoint
public final class EffectsEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        registry.addGenericExclusionArea((screen, consumer) -> {
            var area = EffectsPanel.area(screen);

            if (area != null)
                consumer.accept(new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
        });
    }
}
