package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** A strip of coloured cells, and bars filled with the effect's own colour that drain. */
final class LookBars extends EffectsLook {
    private static final int WIDTH = 130, CELL = 16, HIGH = 15, A_ROW = 8;

    @Override
    int size() {
        return HIGH;
    }

    @Override
    int stack() {
        return HIGH + 2 + 4 * 19 + 11;
    }

    @Override
    void hud(Hud h) {
        int n = h.kept.size(), down = 0;

        for (int i = 0; i < n; i++) {
            Entry e = h.kept.get(i);
            int[] p = h.put("cell " + e.id, h.x(1 + i % A_ROW * CELL, CELL), h.y(i / A_ROW * HIGH, HIGH), CELL, HIGH);
            float pulse = 0.42F + (EffectsDraw.animate() ? 0.08F * Mth.sin(EffectsDraw.time() * 1.6F - i * 0.785F) : 0);
            cell(h.g, e, p[0], p[1], CELL, HIGH, pulse, false);
            EffectsDraw.small(h.g, e, p[0] + 4, p[1] + 4, 1);
        }

        if (n > 0)
            down = Mth.positiveCeilDiv(n, A_ROW) * HIGH + 2;

        for (int i = 0; i < Math.min(5, h.pins.size()); i++) {
            Entry e = h.pins.get(i);
            int[] p = h.put("pin " + e.id, h.x(1 + i * (TILE + 1), TILE), h.y(down, TILE), TILE, TILE);
            tile(h.g, e, p[0], p[1], false, 1, null);
        }

        if (!h.pins.isEmpty())
            down += TILE + 2;

        rows(h, down, WIDTH, 18, 1, (e, x, y) -> row(h.g, e, x, y, WIDTH, false, 1, null));
        h.dots(n > 0 ? Math.min(n, A_ROW) * CELL + 4 : h.timed.isEmpty() ? 0 : WIDTH + 2, 1);
    }

    /** Colour fills it from the bottom of the black; the lighter line on top makes it read as glass. */
    private static void cell(GuiGraphics g, Entry e, int x, int y, int w, int h, float strength, boolean lit) {
        int c = e.harmful ? 0xFFE0483F : EffectsDraw.colour(e);
        g.fill(x, y, x + w, y + h, EffectsDraw.BLACK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, EffectsDraw.dim(c, strength));
        g.fill(x + 1, y + 1, x + w - 1, y + 2, lit ? 0xFFFFFFFF : c);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        cell(g, e, x, y, TILE, TILE, 0.36F, lit);

        if (e.look == Look.COUNTDOWN) {
            int gone = Math.round((TILE - 2) * (1 - EffectsDraw.left(e)));
            g.fill(x + 1, y + 1, x + TILE - 1, y + 1 + gone, EffectsDraw.flash(e) ? 0xFF55382A : EffectsDraw.WELL);
        }

        EffectsDraw.icon(g, e, x + 2, y + 2, alpha, screen);
        EffectsDraw.levelAt(g, e, x + TILE - 1, y + 13);
    }

    @Override
    int rowHeight() {
        return 18;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        int c = e.harmful ? 0xFFE0483F : EffectsDraw.colour(e), in = w - 19, full = Math.round(in * EffectsDraw.left(e));
        g.fill(x, y, x + w, y + 18, lit ? 0xFFFFFFFF : EffectsDraw.BLACK);
        g.fill(x + 1, y + 1, x + 17, y + 17, EffectsDraw.dim(c, 0.32F));
        g.fill(x + 17, y + 1, x + 18, y + 17, EffectsDraw.BLACK);
        g.fill(x + 18, y + 1, x + 18 + in, y + 17, EffectsDraw.dim(c, 0.2F));
        g.fill(x + 18, y + 1, x + 18 + full, y + 17, EffectsDraw.dim(c, EffectsDraw.flash(e) ? 0.75F : 0.48F));
        g.fill(x + 18, y + 1, x + 18 + full, y + 3, EffectsDraw.dim(c, 0.7F));

        if (full > 0 && full < in)
            g.fill(x + 17 + full, y + 1, x + 18 + full, y + 17, c);

        EffectsDraw.icon(g, e, x, y, alpha, screen);

        if (EffectsDraw.ownText(g, e, x + 22, y - 1, screen))
            return;

        var font = Minecraft.getInstance().font;
        String time = e.steady && !e.infinite() ? "" : EffectsDraw.time(e.left);
        EffectsDraw.worldText(g, time, x + w - 3 - font.width(time), y + 5, 0xFFFFFFFF);
        EffectsDraw.worldText(g, EffectsDraw.cut(font, EffectsDraw.name(e).getString(), w - 28 - font.width(time)), x + 21, y + 5, 0xFFFFFFFF);
    }
}
