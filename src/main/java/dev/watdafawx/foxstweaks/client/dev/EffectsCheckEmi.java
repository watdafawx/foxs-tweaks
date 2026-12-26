package dev.watdafawx.foxstweaks.client.dev;

import java.util.List;

import dev.emi.emi.api.widget.Bounds;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;

/** {@link EffectsCheck}'s look into EMI; only loaded with it. */
final class EffectsCheckEmi {
    private EffectsCheckEmi() {
    }

    @SuppressWarnings("unchecked")
    static void exclusions(boolean on, EffectsCheckJei.Check check) {
        var screen = Minecraft.getInstance().screen;
        List<Bounds> areas;

        try {
            var base = Class.forName("dev.emi.emi.screen.EmiScreenBase");
            areas = (List<Bounds>) Class.forName("dev.emi.emi.registry.EmiExclusionAreas").getMethod("getExclusion", base)
                    .invoke(null, base.getMethod("getCurrent").invoke(null));
        } catch (ReflectiveOperationException e) {
            check.that("EMI's exclusion areas can be read", false, e.toString());
            return;
        }

        if (on) {
            var panel = EffectsPanel.area(screen);
            check.that("EMI keeps clear of the panel", areas.stream()
                    .anyMatch(b -> EffectsCheck.same(new Rect2i(b.x(), b.y(), b.width(), b.height()), panel)), areas.toString());
        }
        else
            check.that("off: EMI still keeps clear of the vanilla list", !areas.isEmpty(), areas.toString());
    }
}
