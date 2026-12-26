package dev.watdafawx.foxstweaks.client.effects;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;

/** Shapes given pixel by pixel, on the GUI's own pixel grid, so they sit beside vanilla's art at any GUI scale. */
final class Pixels {
    interface Shade {
        /** ARGB, or 0 for nothing. */
        int at(int x, int y);
    }

    private static final Map<Integer, float[]> FAR = new HashMap<>(), TURN = new HashMap<>();

    private Pixels() {
    }

    /** One quad for each run of equal pixels: a coin is some hundred of them instead of seven hundred. */
    static void paint(GuiGraphics g, int x, int y, int w, int h, Shade shade) {
        g.drawManaged(() -> {
            for (int j = 0; j < h; j++)
                for (int i = 0; i < w;) {
                    int from = i, colour = shade.at(i, j);

                    do
                        i++;
                    while (i < w && shade.at(i, j) == colour);

                    if (colour != 0)
                        g.fill(x + from, y + j, x + i, y + j + 1, colour);
                }
        });
    }

    /** Each pixel's distance from the middle of a square with side {@code d}. */
    static float[] far(int d) {
        return FAR.computeIfAbsent(d, k -> {
            float[] out = new float[d * d];
            float c = (d - 1) / 2F;

            for (int i = 0; i < out.length; i++)
                out[i] = (float) Math.hypot(i % d - c, i / d - c);

            return out;
        });
    }

    /** Each pixel's angle: 0..1, clockwise from the top. */
    static float[] turn(int d) {
        return TURN.computeIfAbsent(d, k -> {
            float[] out = new float[d * d];
            float c = (d - 1) / 2F;

            for (int i = 0; i < out.length; i++)
                out[i] = turn(i % d - c, i / d - c);

            return out;
        });
    }

    static float turn(float dx, float dy) {
        float a = (float) (Math.atan2(dx, -dy) / (Math.PI * 2));
        return a < 0 ? a + 1 : a;
    }
}
