package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** Words only: a coloured pip for each effect that is kept, a line for each countdown. */
final class LookText extends EffectsLook {
    private static final int WIDTH = 134, SIZE = 9, LINE = 10, A_ROW = 14;

    @Override
    int size() {
        return SIZE;
    }

    @Override
    int stack() {
        return SIZE + 4 * LINE + 11;
    }

    @Override
    void hud(Hud h) {
        int n = h.kept.size(), down = 0;

        for (int i = 0; i < n; i++) {
            Entry e = h.kept.get(i);
            int[] p = h.put("pip " + e.id, h.x(1 + i % A_ROW * 7, 6), h.y(1 + i / A_ROW * 7, 6), 6, 6);
            float pulse = EffectsDraw.animate() ? 0.84F + 0.16F * Mth.sin(EffectsDraw.time() * 1.6F - i * 0.785F) : 1;
            h.g.fill(p[0], p[1], p[0] + 6, p[1] + 6, EffectsDraw.BLACK);
            h.g.fill(p[0] + 1, p[1] + 1, p[0] + 5, p[1] + 5, EffectsDraw.dim(EffectsDraw.colour(e), pulse));
        }

        if (n > 0)
            down = Mth.positiveCeilDiv(n, A_ROW) * 7 + 3;

        for (int i = 0; i < Math.min(4, h.pins.size()); i++, down += LINE) {
            Entry e = h.pins.get(i);
            line(h, e, h.put("pin " + e.id, h.x(0, WIDTH), h.y(down, LINE), WIDTH, LINE), "");
        }

        rows(h, down, WIDTH, LINE, 0, (e, x, y) -> line(h, e, new int[] {x, y}, e.steady && !e.infinite() ? "" : EffectsDraw.time(e.left)));
        h.dots(n > 0 ? Math.min(n, A_ROW) * 7 + 4 : h.timed.isEmpty() ? 0 : WIDTH + 2, 2);
    }

    private static void line(Hud h, Entry e, int[] at, String time) {
        var font = Minecraft.getInstance().font;
        int gap = time.isEmpty() ? 0 : font.width(time) + 5;
        String name = EffectsDraw.cut(font, EffectsDraw.name(e).getString(), WIDTH - 8 - gap);
        int c = e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e), x = at[0], y = at[1];
        int timeColour = EffectsDraw.flash(e) ? 0xFFFFFFFF : e.harmful || EffectsDraw.soon(e) ? EffectsDraw.timeColour(e) : 0xFFFFFFFF;
        int tick = h.right ? x + WIDTH - 3 : x + 1;
        h.g.fill(tick, y, tick + 2, y + 9, c);

        if (h.right) {
            EffectsDraw.worldText(h.g, time, x + WIDTH - 6 - font.width(time), y + 1, timeColour);
            EffectsDraw.worldText(h.g, name, x + WIDTH - 6 - gap - font.width(name), y + 1, e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME);
        }
        else {
            EffectsDraw.worldText(h.g, time, x + 6, y + 1, timeColour);
            EffectsDraw.worldText(h.g, name, x + 6 + gap, y + 1, e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME);
        }
    }

    /** The panel still needs something to point at, so here the icons stay, without a frame. */
    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        g.fill(x, y, x + TILE, y + TILE, lit ? 0xFF2D3040 : 0xFF1B1C25);
        EffectsDraw.icon(g, e, x + 2, y + 2, EffectsDraw.flash(e) ? alpha * 0.35F : alpha, screen);
        EffectsDraw.levelAt(g, e, x + TILE - 1, y + 13);
    }

    @Override
    int rowHeight() {
        return 13;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        g.fill(x, y, x + w, y + 13, lit ? 0xFF2D3040 : 0xFF1B1C25);
        g.fill(x, y, x + 2, y + 13, e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e));
        var font = Minecraft.getInstance().font;
        String time = e.steady && !e.infinite() ? "" : EffectsDraw.time(e.left);
        g.drawString(font, time, x + w - 2 - font.width(time), y + 3, EffectsDraw.timeColour(e), false);
        g.drawString(font, EffectsDraw.cut(font, EffectsDraw.name(e).getString(), w - 11 - font.width(time)), x + 5, y + 3,
                e.look == Look.COUNTDOWN && e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME, false);
    }
}
