package dev.watdafawx.foxstweaks.client.quantum;

import dev.watdafawx.foxstweaks.quantum.CrafterStatus;

/** Colours and lamps of a state, shared by the slot in the rack and its tooltip. Numbers as in the approved mock (art/quantum-crafter/rack). */
enum RackLook {
    CRAFT(0xFFFFFFFF, 0xFFC79BFF, 0xFF6B3FB8, 0xFFCFA8FF, 0xFF8672C4),
    WAIT(0xFFE9FEFF, 0xFF5CDCFF, 0xFF265A7C, 0xFF6FE0FF, 0xFFA3B6CD),
    BAD(0xFFFFD9D2, 0xFFFF5B4B, 0xFF6E2836, 0xFFFF8A7A, 0xFFB6A5B6),
    CPU(0xFFFFF3CC, 0xFFFFBD45, 0xFF6B4C2A, 0xFFFFCF5E, 0xFFB9B0B2),
    LIMIT(0xFFE0FFEC, 0xFF62DD9F, 0xFF2C7057, 0xFF86EAB4, 0xFFA8BBC0),
    OFF(0xFFFFFFFF, 0xFF8B8C98, 0xFF4A485E, 0xFFB4B5C0, 0xFF8D8FA6),
    /** Nothing in the slot, or a pattern the crafter cannot use. */
    EMPTY(0xFFFFFFFF, 0xFF8B8C98, 0xFF363446, 0xFFB4B5C0, 0xFFADB0C4);

    static final int LAMPS = 5;
    private static final int BAD_DIM = 0xFFA33A3A;

    /** Brightest, normal and unlit, the tooltip's words, and what lies under the item. */
    final int hi, mid, lo, text, face;

    RackLook(int hi, int mid, int lo, int text, int face) {
        this.hi = hi;
        this.mid = mid;
        this.lo = lo;
        this.text = text;
        this.face = face;
    }

    static RackLook of(CrafterStatus.State state) {
        return switch (state) {
            case NONE, INVALID -> EMPTY;
            case CRAFTING -> CRAFT;
            case WAITING -> WAIT;
            case NO_RECIPE, MISSING, LOOP, MINIMUM, LOCKED -> BAD;
            case NO_CPU, STOPPED -> CPU;
            case LIMIT -> LIMIT;
            case OFF, REDSTONE, FULL, OFFLINE -> OFF;
        };
    }

    /** The broken frame's colour now. */
    int blink(long t) {
        return t % 24 < 15 ? mid : BAD_DIM;
    }

    /** What lamp i of the five shows at tick t; 0 where it is missing. */
    int lamp(int i, long t, CrafterStatus status) {
        return switch (this) {
            case CRAFT -> {
                var filled = t / 3 % 7;
                yield i >= filled ? lo : i == filled - 1 ? hi : mid;
            }
            case WAIT -> {
                var in = t / 4 % 4;
                var out = Math.abs(i - 2);
                yield out == 2 - in ? hi : out == 3 - in ? mid : lo;
            }
            case BAD -> i == 2 ? 0 : blink(t);
            case CPU -> {
                // Runs out until the next try.
                var left = status.b() <= 0 ? LAMPS : (status.a() * LAMPS + status.b() - 1) / status.b();
                yield i >= left ? lo : i == left - 1 && t % 10 < 5 ? hi : mid;
            }
            case LIMIT -> mid;
            case OFF, EMPTY -> lo;
        };
    }
}
