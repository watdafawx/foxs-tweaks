package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/** No boxes: small icons in a row, then plain lines on a shadow that fades out into the game. */
final class LookSoft extends EffectsLook {
    private static final int WIDTH = 134, HIGH = 15, ROW = 19, A_ROW = 10;

    @Override
    int size() {
        return HIGH;
    }

    @Override
    int stack() {
        return HIGH + 3 + 4 * (ROW + 2) + 11;
    }

    @Override
    void hud(Hud h) {
        int n = h.kept.size(), down = 0;

        for (int r = 0; r < Mth.positiveCeilDiv(n, A_ROW); r++)
            shade(h, Math.min(A_ROW, n - r * A_ROW) * 12 + 24, r * HIGH, HIGH);

        for (int i = 0; i < n; i++) {
            Entry e = h.kept.get(i);
            int[] p = h.put("cell " + e.id, h.x(2 + i % A_ROW * 12, 11), h.y(i / A_ROW * HIGH, HIGH), 11, HIGH);
            float pulse = EffectsDraw.animate() ? 0.82F + 0.18F * Mth.sin(EffectsDraw.time() * 1.6F - i * 0.785F) : 1;
            EffectsDraw.small(h.g, e, p[0] + 1, p[1] + 2, 1);
            h.g.fill(p[0] + 1, p[1] + 12, p[0] + 10, p[1] + 13, EffectsDraw.dim(EffectsDraw.colour(e), pulse));
        }

        if (n > 0)
            down = Mth.positiveCeilDiv(n, A_ROW) * HIGH + 3;

        if (!h.pins.isEmpty())
            shade(h, Math.min(5, h.pins.size()) * TILE + 24, down, TILE);

        for (int i = 0; i < Math.min(5, h.pins.size()); i++) {
            Entry e = h.pins.get(i);
            int[] p = h.put("pin " + e.id, h.x(i * TILE, TILE), h.y(down, TILE), TILE, TILE);
            tile(h.g, e, p[0], p[1], false, 1, null);
        }

        if (!h.pins.isEmpty())
            down += TILE + 2;

        rows(h, down, WIDTH, ROW, 2, (e, x, y) -> line(h, e, x, y));
        h.dots(n > 0 ? Math.min(n, A_ROW) * 12 + 4 : h.timed.isEmpty() ? 0 : WIDTH + 2, 4);
    }

    private static void shade(Hud h, int width, int down, int height) {
        fade(h.g, h.x(0, width), h.y(down, height), width, height, h.right);
    }

    /** Vanilla only draws gradients that run downwards. */
    private static void fade(GuiGraphics g, int x, int y, int w, int height, boolean right) {
        g.drawManaged(() -> {
            for (int i = 0; i < w; i++) {
                float solid = Mth.clamp((right ? i : w - i) / (w * 0.6F), 0, 1);
                g.fill(x + i, y, x + i + 1, y + height, (int) (solid * 0xBC) << 24 | 0x08090E);
            }
        });
    }

    /** Icon at the screen's edge, words running away from it. */
    private static void line(Hud h, Entry e, int x, int y) {
        var g = h.g;
        var font = Minecraft.getInstance().font;
        int c = e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e);
        String time = e.steady && !e.infinite() ? "" : EffectsDraw.time(e.left);
        String name = EffectsDraw.cut(font, EffectsDraw.name(e).getString(), WIDTH - 32 - font.width(time));
        int burnt = Math.round((WIDTH - 26) * EffectsDraw.left(e));
        fade(g, x, y, WIDTH, ROW, h.right);
        int nameColour = e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.TIME, timeColour = e.harmful ? 0xFFFF8A82 : EffectsDraw.soon(e) ? EffectsDraw.SOON : 0xFFFFFFFF;

        if (h.right) {
            EffectsDraw.icon(g, e, x + WIDTH - 19, y, 1, null);
            int at = x + WIDTH - 23 - font.width(time);
            EffectsDraw.worldText(g, time, at, y + 5, timeColour);
            EffectsDraw.worldText(g, name, at - 5 - font.width(name), y + 5, nameColour);
        }
        else {
            EffectsDraw.icon(g, e, x + 1, y, 1, null);
            EffectsDraw.worldText(g, time, x + 23, y + 5, timeColour);
            EffectsDraw.worldText(g, name, x + 28 + font.width(time), y + 5, nameColour);
        }

        if (!EffectsDraw.flash(e))
            g.fill(h.right ? x + WIDTH - 22 - burnt : x + 22, y + 17, h.right ? x + WIDTH - 22 : x + 22 + burnt, y + 18, c);
    }

    @Override
    void back(GuiGraphics g, GuiKitTheme theme, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xE60A0B11);
        g.fill(x, y, x + w, y + 1, 0xFF5A5D6C);
    }

    @Override
    boolean dark() {
        return true;
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        if (lit)
            g.fill(x, y, x + TILE, y + TILE, 0x30FFFFFF);

        EffectsDraw.icon(g, e, x + 2, y + 1, alpha, screen);
        int c = e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e), w = e.look == Look.COUNTDOWN ? Math.round(18 * EffectsDraw.left(e)) : 18;
        g.fill(x + 2, y + 20, x + 20, y + 21, EffectsDraw.TRACK);
        g.fill(x + 2, y + 20, x + 2 + w, y + 21, EffectsDraw.flash(e) ? 0xFFFFFFFF : c);
        EffectsDraw.levelAt(g, e, x + TILE - 1, y + 11);
    }

    @Override
    int rowHeight() {
        return 20;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        if (lit)
            g.fill(x, y, x + w, y + 20, 0x30FFFFFF);

        EffectsDraw.icon(g, e, x + 1, y + 1, alpha, screen);
        g.fill(x + 23, y + 17, x + w - 1, y + 18, EffectsDraw.TRACK);
        g.fill(x + 23, y + 17, x + 23 + Math.round((w - 24) * EffectsDraw.left(e)), y + 18,
                EffectsDraw.flash(e) ? 0xFFFFFFFF : e.harmful ? EffectsDraw.HARM : EffectsDraw.colour(e));

        if (EffectsDraw.ownText(g, e, x + 23, y - 1, screen))
            return;

        var font = Minecraft.getInstance().font;
        String time = e.steady && !e.infinite() ? "" : EffectsDraw.time(e.left);
        g.drawString(font, time, x + w - 1 - font.width(time), y + 6, EffectsDraw.timeColour(e), false);
        g.drawString(font, EffectsDraw.cut(font, EffectsDraw.name(e).getString(), w - 28 - font.width(time)), x + 23, y + 6,
                e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME, false);
    }
}
