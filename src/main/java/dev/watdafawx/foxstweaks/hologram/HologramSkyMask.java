package dev.watdafawx.foxstweaks.hologram;

import java.util.Base64;
import java.util.BitSet;

/** A bounded, self-contained opening mask stored on the layer. */
public final class HologramSkyMask {
    public static final String KEY = "skymask";
    public static final int SIZE = 64;
    private static final int BYTES = SIZE * SIZE / 8;
    private static final int ENCODED_SIZE = (BYTES + 2) / 3 * 4;

    public static BitSet decode(String raw) {
        if (raw == null || raw.length() != ENCODED_SIZE)
            return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(raw);
            return bytes.length == BYTES ? BitSet.valueOf(bytes) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String encode(BitSet pixels) {
        return Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(pixels.toByteArray(), BYTES));
    }

    /** Rasterises one of {@link HologramLens#SHAPES} into a 64x64 mask matching the shader's {@code shapeDist}. */
    public static BitSet fromShape(int shape) {
        BitSet bits = new BitSet(SIZE * SIZE);
        for (int row = 0; row < SIZE; row++) {
            float y = 1.0F - ((row + 0.5F) / SIZE) * 2.0F;
            for (int col = 0; col < SIZE; col++) {
                float x = ((col + 0.5F) / SIZE) * 2.0F - 1.0F;
                if (shapeDist(x, y, shape) < 1.0F)
                    bits.set(row * SIZE + col);
            }
        }
        return bits;
    }

    private static float shapeDist(float x, float y, int shape) {
        if (shape <= 0)
            return (float) Math.hypot(x, y);
        float ax = Math.abs(x), ay = Math.abs(y);
        if (shape == 1)
            return Math.max(ax, ay);
        if (shape == 2)
            return (ax + ay) * 0.70710678F;
        if (shape == 3)
            return Math.max(ax * 0.8660254F + ay * 0.5F, ay);
        if (shape == 4) {
            float r = (float) Math.hypot(x, y);
            double ang = Math.atan2(y, x);
            float star = (float) (0.76 + 0.24 * Math.cos(ang * 5.0 - 1.5708));
            return r / Math.max(star, 0.3F);
        }
        return y > 0.0F ? (float) Math.hypot(x, y) : Math.max(ax, ay);
    }

    private HologramSkyMask() {
    }
}
