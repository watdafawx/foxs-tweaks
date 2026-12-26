package dev.watdafawx.foxstweaks.client.effects;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** A round ring that shows its effects one after another, and coins whose rim runs down. */
final class LookMedallion extends EffectsLook {
    private static final int SIZE = 34, COIN = 26;

    @Override
    int size() {
        return SIZE;
    }

    @Override
    void hud(Hud h) {
        int from = 0;

        if (!h.kept.isEmpty()) {
            medallion(h);
            h.cover(0, 0, SIZE, SIZE);
            from = SIZE + 8;
        }

        coins(h, from, COIN, COIN, 4, (e, x, y) -> coin(h.g, e, x, y, COIN, false, 1, null, true));
        h.dots(from == 0 ? h.timed.isEmpty() ? 0 : h.timed.size() * (COIN + 4) : SIZE + 1, 1);
    }

    private static void medallion(Hud h) {
        var arcs = h.motion.arcs(h.kept);
        int n = h.kept.size();
        float beat = EffectsDraw.time() / 1.6F, part = beat - Mth.floor(beat);
        // Standing still it could only ever show the first one, so then it shows how many there are.
        Entry shown = EffectsDraw.animate() ? h.kept.get(Math.floorMod(Mth.floor(beat), n)) : null;
        float[] far = Pixels.far(SIZE), turn = Pixels.turn(SIZE);
        float gap = n > 1 && n <= 16 ? 0.011F : 0;

        Pixels.paint(h.g, 0, 0, SIZE, SIZE, (i, j) -> {
            float r = far[j * SIZE + i], a = turn[j * SIZE + i];

            if (r >= 17.2F)
                return 0;

            if (r < 11.6F)
                return EffectsDraw.WELL;

            if (r < 12.2F || r >= 16.1F)
                return EffectsDraw.BLACK;

            for (var arc : arcs)
                if (a < arc.to())
                    return a - arc.from() < gap || arc.to() - a < gap ? EffectsDraw.BLACK
                            : EffectsDraw.dim(EffectsDraw.colour(arc.entry()), shown == null || arc.entry() == shown ? 1 : 0.62F);

            return EffectsDraw.BLACK;
        });

        String count = String.valueOf(n);
        int w = Minecraft.getInstance().font.width(count);

        if (shown == null) {
            EffectsDraw.worldText(h.g, count, (SIZE - w + 1) / 2, 13, 0xFFFFFFFF);
            return;
        }

        EffectsDraw.icon(h.g, shown, 8, 8, n == 1 ? 1 : Mth.clamp(Math.min(part, 1 - part) * 7, 0, 1), null);

        if (n > 1) {
            h.g.pose().pushPose();
            h.g.pose().translate(0, 0, 1);
            EffectsDraw.label(h.g, count, h.right ? SIZE - w - 3 : 0, SIZE - 9, w + 3, 9, 0xFFFFFFFF, EffectsDraw.BLACK);
            h.g.pose().popPose();
        }
    }

    static void coin(GuiGraphics g, Entry e, int x, int y, int d, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen,
            boolean level) {
        float[] far = Pixels.far(d), turn = Pixels.turn(d);
        float half = d / 2F, left = e.look == Look.COUNTDOWN ? EffectsDraw.left(e) : 1;
        int rim = lit || EffectsDraw.flash(e) ? 0xFFFFFFFF : e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e);
        int well = e.harmful ? 0xFF2C1518 : EffectsDraw.WELL;

        Pixels.paint(g, x, y, d, d, (i, j) -> {
            float r = far[j * d + i];
            return r >= half + 0.2F ? 0 : r >= half - 0.9F ? EffectsDraw.BLACK : r < half - 3.1F ? well
                    : 1 - turn[j * d + i] <= left ? rim : EffectsDraw.TRACK;
        });

        EffectsDraw.icon(g, e, x + (d - 18) / 2, y + (d - 18) / 2, alpha, screen);

        if (level)
            EffectsDraw.levelAt(g, e, x + d - 1, screen == null && e.look == Look.COUNTDOWN ? y : y + d - 9);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        coin(g, e, x, y, 22, lit, alpha, screen, true);
    }

    @Override
    int rowHeight() {
        return 24;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        twoLines(g, e, x, y, w, 24, lit, screen);
        coin(g, e, x + 1, y + 1, 22, false, alpha, screen, false);
    }
}
