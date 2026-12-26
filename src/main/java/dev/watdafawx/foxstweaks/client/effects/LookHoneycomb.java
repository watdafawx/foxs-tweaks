package dev.watdafawx.foxstweaks.client.effects;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** Six-sided cells: a comb of small ones for what is kept, big ones with a rim that runs down for countdowns. */
final class LookHoneycomb extends EffectsLook {
    private static final int SIZE = 34, BIG = 26, CELL = 14, CELL_HIGH = 16, STEP = 13;

    @Override
    int size() {
        return SIZE;
    }

    @Override
    void hud(Hud h) {
        int n = h.kept.size();

        // Two rows filled column by column, so a new effect adds to the inner end and no other cell moves.
        for (int i = 0; i < n; i++) {
            Entry e = h.kept.get(i);
            int in = i / 2 * CELL + i % 2 * CELL / 2;
            int[] p = h.put("cell " + e.id, h.x(in, CELL), i % 2 * STEP, CELL, CELL_HIGH);
            float pulse = EffectsDraw.animate() ? 0.84F + 0.16F * Mth.sin(EffectsDraw.time() * 1.6F - i * 0.785F) : 1;
            hex(h.g, p[0], p[1], CELL, CELL_HIGH, 1.1F, EffectsDraw.dim(EffectsDraw.colour(e), pulse), 1, EffectsDraw.WELL);
            EffectsDraw.small(h.g, e, p[0] + 3, p[1] + 4, 1);
        }

        int from = n == 0 ? 0 : (n + 1) / 2 * CELL + CELL / 2 + 8;
        coins(h, from, BIG, 30, 3, (e, x, y) -> cell(h.g, e, x, y, BIG, 30, false, 1, null, true));
        h.dots(from == 0 ? h.timed.isEmpty() ? 0 : h.timed.size() * (BIG + 3) : from - 7, 1);
    }

    private static void hex(GuiGraphics g, int x, int y, int w, int h, float band, int rim, float left, int well) {
        float a = w / 2F, cx = (w - 1) / 2F, cy = (h - 1) / 2F;

        Pixels.paint(g, x, y, w, h, (i, j) -> {
            float dx = Math.abs(i - cx), dy = Math.abs(j - cy);
            // The distance to the nearest side.
            float in = a - Math.max(dx, 0.5F * dx + 0.866F * dy);

            if (in < 0)
                return 0;

            if (in < 1)
                return EffectsDraw.BLACK;

            if (in >= 1 + band)
                return well;

            return left >= 1 || 1 - Pixels.turn(i - cx, j - cy) <= left ? rim : EffectsDraw.TRACK;
        });
    }

    private static void cell(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen,
            boolean level) {
        int rim = lit || EffectsDraw.flash(e) ? 0xFFFFFFFF : e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e);
        hex(g, x, y, w, h, 2, rim, e.look == Look.COUNTDOWN ? EffectsDraw.left(e) : 1, e.harmful ? 0xFF2C1518 : EffectsDraw.WELL);
        EffectsDraw.icon(g, e, x + (w - 18) / 2, y + (h - 18) / 2, alpha, screen);

        if (level)
            EffectsDraw.levelAt(g, e, x + w - 1, screen == null && e.look == Look.COUNTDOWN ? y + 1 : y + h - 10);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        cell(g, e, x + 1, y - 1, 20, 23, lit, alpha, screen, true);
    }

    @Override
    int rowHeight() {
        return 25;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        twoLines(g, e, x, y, w, 25, lit, screen);
        cell(g, e, x + 2, y, 22, 25, false, alpha, screen, false);
    }
}
