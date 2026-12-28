package dev.watdafawx.foxstweaks.client.wires;

import org.lwjgl.system.MemoryUtil;

/**
 * Corners of flat shapes, written straight into memory in the layout of the game's POSITION_COLOR or POSITION_TEX_COLOR, four for each shape. The game's
 * own builder does the same with checks for every number, which is most of what thousands of small shapes per frame cost.
 */
final class WireInk {
    static final int PLAIN = 16, TEXTURED = 24;

    final int stride;
    int count;
    private long memory, next;
    private int capacity = 1 << 10;

    WireInk(boolean textured) {
        stride = textured ? TEXTURED : PLAIN;
        memory = next = MemoryUtil.nmemAllocChecked((long) capacity * stride);
    }

    void clear() {
        count = 0;
        next = memory;
    }

    /** Asked before a shape is written, with the number of its corners. */
    void room(int corners) {
        if (count + corners <= capacity)
            return;

        capacity = Math.max(capacity * 2, count + corners);
        memory = MemoryUtil.nmemReallocChecked(memory, (long) capacity * stride);
        next = memory + (long) count * stride;
    }

    /** @param color as the graphics card reads it: {@link #color} */
    void add(float x, float y, float z, float u, float v, int color) {
        MemoryUtil.memPutFloat(next, x);
        MemoryUtil.memPutFloat(next + 4, y);
        MemoryUtil.memPutFloat(next + 8, z);

        if (stride == TEXTURED) {
            MemoryUtil.memPutFloat(next + 12, u);
            MemoryUtil.memPutFloat(next + 16, v);
            MemoryUtil.memPutInt(next + 20, color);
        } else {
            MemoryUtil.memPutInt(next + 12, color);
        }

        next += stride;
        count++;
    }

    void append(WireInk other) {
        room(other.count);
        MemoryUtil.memCopy(other.memory, next, (long) other.count * stride);
        next += (long) other.count * stride;
        count += other.count;
    }

    /** From the alpha, red, green and blue of the game's colours. */
    static int color(int argb) {
        return argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >>> 16 & 0xFF;
    }

    long address() {
        return memory;
    }
}
