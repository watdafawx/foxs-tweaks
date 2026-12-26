package dev.watdafawx.foxstweaks.client.effects;

import java.util.function.IntUnaryOperator;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** Potion flasks: a big one with a layer for each effect that is kept, and one per countdown that empties. */
final class LookVials extends EffectsLook {
    private static final int SIZE = 36, BIG = 28, SMALL = 24, HIGH = 31;
    private static final int GLASS = 0xFF93A9BD, CORK = 0xFFB07A45;

    @Override
    int size() {
        return SIZE;
    }

    @Override
    void hud(Hud h) {
        int from = 0;

        if (!h.kept.isEmpty()) {
            var arcs = h.motion.arcs(h.kept);
            int x = h.x(0, BIG);
            flask(h.g, x, 0, BIG, SIZE, 1, 0, up -> {
                for (var arc : arcs)
                    if (up / 1000F < arc.to())
                        return EffectsDraw.dim(EffectsDraw.colour(arc.entry()), 0.85F);

                return arcs.isEmpty() ? 0 : EffectsDraw.dim(EffectsDraw.colour(arcs.get(arcs.size() - 1).entry()), 0.85F);
            });
            String count = String.valueOf(h.kept.size());
            int w = Minecraft.getInstance().font.width(count) + 3;
            EffectsDraw.label(h.g, count, x + (BIG - w) / 2, 17, w, 9, 0xFFFFFFFF, 0xC80B0B11);
            h.cover(x, 0, BIG, SIZE);
            from = BIG + 8;
        }

        coins(h, from, SMALL, HIGH, 4, (e, x, y) -> vial(h.g, e, x, y, SMALL, HIGH, false, 1, null, true));
        h.dots(from == 0 ? h.timed.isEmpty() ? 0 : h.timed.size() * (SMALL + 4) : BIG + 1, 1);
    }

    /**
     * A round flask with a neck.
     *
     * @param full   how much is in it, 0..1
     * @param phase  shifts the ripple, so neighbours do not move in step
     * @param liquid colour at a height, in thousandths from the bottom
     */
    private static void flask(GuiGraphics g, int x, int y, int d, int h, float full, int phase, IntUnaryOperator liquid) {
        float[] far = Pixels.far(d);
        float half = d / 2F, t = EffectsDraw.time();
        int belly = h - d, deep = d - 4, mid = d / 2;
        boolean move = EffectsDraw.animate();

        Pixels.paint(g, x, y, d, h, (i, j) -> {
            float r = j < belly ? 99 : far[(j - belly) * d + i];
            int side = i < mid ? mid - 1 - i : i - mid;

            if (r >= half - 1.9F && j < belly + 3) {
                // The neck, open into the belly.
                if (j < 3 && side < 3)
                    return j == 0 ? EffectsDraw.BLACK : CORK;

                if (side == 4 || j < 3 && side == 3)
                    return EffectsDraw.BLACK;

                if (side < 4)
                    return side == 3 ? GLASS : EffectsDraw.WELL;
            }

            if (r >= half + 0.2F)
                return 0;

            if (r >= half - 0.9F)
                return EffectsDraw.BLACK;

            if (r >= half - 1.9F)
                return GLASS;

            float up = h - 2 - j, top = full * deep + (move && full < 1 ? 0.7F * Mth.sin(i * 0.7F + t * 2.6F + phase) : 0);

            if (full <= 0 || up > top)
                return EffectsDraw.WELL;

            int c = liquid.applyAsInt(Math.round(Mth.clamp(up / deep, 0, 1) * 1000));
            // The surface, and a streak of light on the glass.
            return full < 1 && up > top - 1 ? EffectsDraw.dim(c, 1.7F) : i == 4 && j > belly + d / 3 && j < belly + d * 2 / 3 ? EffectsDraw.dim(c, 1.5F) : c;
        });
    }

    private static void vial(GuiGraphics g, Entry e, int x, int y, int d, int h, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen,
            boolean level) {
        int c = EffectsDraw.dim(e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e), lit || EffectsDraw.flash(e) ? 0.8F : 0.52F);
        flask(g, x, y, d, h, e.look == Look.COUNTDOWN ? EffectsDraw.left(e) : 1, e.order, up -> c);
        EffectsDraw.icon(g, e, x + (d - 18) / 2, y + h - d + (d - 18) / 2, alpha, screen);

        if (level)
            EffectsDraw.levelAt(g, e, x + d - 1, screen == null && e.look == Look.COUNTDOWN ? y + 4 : y + h - 9);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        vial(g, e, x + 1, y - 1, 20, 23, lit, alpha, screen, true);
    }

    @Override
    int rowHeight() {
        return 26;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        twoLines(g, e, x, y, w, 26, lit, screen);
        vial(g, e, x + 2, y + 1, 20, 24, false, alpha, screen, false);
    }
}
