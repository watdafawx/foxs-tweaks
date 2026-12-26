package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.RING;
import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;

/** A square ring with a count, and cards with a burning fuse. */
final class LookCards extends EffectsLook {
    private static final int GUTTER = 8;

    @Override
    int size() {
        return RING;
    }

    @Override
    int stack() {
        return RING + 3 + 4 * (TILE + 2) + 11;
    }

    @Override
    void hud(Hud h) {
        boolean ring = !h.kept.isEmpty();

        if (ring) {
            EffectsDraw.ring(h.g, h.motion, h.kept, 0, 0);
            h.cover(0, 0, RING, RING);
        }

        for (int i = 0; i < Math.min(6, h.pins.size()); i++) {
            Entry e = h.pins.get(i);
            int[] p = h.put("pin " + e.id, h.x(RING + GUTTER + i * (TILE + 2), TILE), 2, TILE, TILE);
            EffectsDraw.iconTile(h.g, e, p[0], p[1], false, 1, null);
        }

        rows(h, ring ? RING + 3 : 0, EffectsHud.CARD, TILE, 2, (e, x, y) -> EffectsDraw.card(h.g, e, x, y, EffectsHud.CARD, false, 1, null));
        h.dots(ring || h.timed.isEmpty() ? RING + 2 : EffectsHud.CARD + 2, 1);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        EffectsDraw.iconTile(g, e, x, y, lit, alpha, screen);
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        EffectsDraw.card(g, e, x, y, w, lit, alpha, screen);
    }
}
