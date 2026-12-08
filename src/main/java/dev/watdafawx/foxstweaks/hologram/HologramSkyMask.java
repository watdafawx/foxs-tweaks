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

    private HologramSkyMask() {
    }
}
