package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import net.minecraft.client.renderer.texture.DynamicTexture;

/** Packs four opening masks into one distance texture for the screen-effect pass. */
final class HologramSkyMasks {
    private static final int SIZE = HologramSkyMask.SIZE;
    private static final String[] SLOTS = new String[4];
    private static DynamicTexture atlas;

    static int texture(int slot, String encoded) {
        if (atlas == null)
            atlas = new DynamicTexture(SIZE, SIZE * SLOTS.length, false);
        if (encoded.equals(SLOTS[slot]))
            return atlas.getId();
        var mask = HologramSkyMask.decode(encoded);
        if (mask == null)
            return -1;
        // A chamfer distance transform finds the nearest painted/unpainted boundary in two sweeps.
        float[] inside = distances(mask, true);
        float[] outside = distances(mask, false);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int i = y * SIZE + x;
                float distance = mask.get(i) ? inside[i] - 0.5F : 0.5F - outside[i];
                int gray = Math.clamp(Math.round(128 + distance * 8), 0, 255);
                atlas.getPixels().setPixelRGBA(x, slot * SIZE + y, 0xFF000000 | gray);
            }
        }
        SLOTS[slot] = encoded;
        atlas.upload();
        atlas.setFilter(true, false);
        return atlas.getId();
    }

    private static float[] distances(java.util.BitSet mask, boolean fromOutside) {
        float[] values = new float[SIZE * SIZE];
        for (int i = 0; i < values.length; i++) {
            if (mask.get(i) == fromOutside) {
                int x = i % SIZE, y = i / SIZE;
                values[i] = fromOutside ? Math.min(Math.min(x + 1, SIZE - x), Math.min(y + 1, SIZE - y)) : SIZE;
            }
        }
        for (int i = 0; i < values.length; i++)
            sweep(values, i, -1);
        for (int i = values.length - 1; i >= 0; i--)
            sweep(values, i, 1);
        return values;
    }

    private static void sweep(float[] values, int i, int dir) {
        int col = i % SIZE;
        int otherRow = i + dir * SIZE;
        if (col + dir >= 0 && col + dir < SIZE)
            values[i] = Math.min(values[i], 1 + values[i + dir]);
        if (otherRow >= 0 && otherRow < values.length) {
            values[i] = Math.min(values[i], 1 + values[otherRow]);
            if (col > 0)
                values[i] = Math.min(values[i], 1.4142F + values[otherRow - 1]);
            if (col < SIZE - 1)
                values[i] = Math.min(values[i], 1.4142F + values[otherRow + 1]);
        }
    }

    private HologramSkyMasks() {
    }
}
