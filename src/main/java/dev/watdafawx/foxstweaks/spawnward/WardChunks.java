package dev.watdafawx.foxstweaks.spawnward;

import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

/** Chunk offsets from the ward. A null mask means the original, block-precise box. */
public final class WardChunks {
    private static final int HALF = 2048 / 16, SIDE = HALF * 2 + 1;
    private static final int BYTES = (SIDE * SIDE + 7) / 8;
    private final BitSet cells;

    public WardChunks(BitSet selection) {
        if (selection.isEmpty() || selection.length() > SIDE * SIDE)
            throw new IllegalArgumentException("Invalid ward selection");
        cells = (BitSet) selection.clone();
    }

    public static int index(BlockPos pos, int x, int z) {
        int i = x - (pos.getX() >> 4) + HALF, j = z - (pos.getZ() >> 4) + HALF;
        return i < 0 || i >= SIDE || j < 0 || j >= SIDE ? -1 : i + j * SIDE;
    }

    public static int x(BlockPos pos, int i) { return (pos.getX() >> 4) + i % SIDE - HALF; }
    public static int z(BlockPos pos, int i) { return (pos.getZ() >> 4) + i / SIDE - HALF; }
    public BitSet copy() { return (BitSet) cells.clone(); }
    public int count() { return cells.cardinality(); }
    public int next(int from) { return cells.nextSetBit(from); }
    public boolean has(BlockPos pos, int x, int z) {
        int i = index(pos, x, z);
        return i >= 0 && cells.get(i);
    }

    public boolean contains(BlockPos pos, double x, double z) {
        return has(pos, (int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
    }

    /** Derive inclusive bounds from the mask. Reject partial chunks at the range limit. */
    public int[] bounds(BlockPos pos, int range) {
        int a = Integer.MAX_VALUE, b = Integer.MIN_VALUE, c = a, d = b;
        for (int i = next(0); i >= 0; i = next(i + 1)) {
            int x = x(pos, i) << 4, z = z(pos, i) << 4;
            a = Math.min(a, x);
            b = Math.max(b, x + 15);
            c = Math.min(c, z);
            d = Math.max(d, z + 15);
        }
        if (a < pos.getX() - range || b > pos.getX() + range || c < pos.getZ() - range || d > pos.getZ() + range)
            return null;
        return new int[]{a, b, c, d};
    }

    byte[] bytes() { return cells.toByteArray(); }
    static WardChunks decode(byte[] bytes) {
        return bytes.length == 0 ? null : new WardChunks(BitSet.valueOf(bytes));
    }

    static void write(FriendlyByteBuf buf, WardChunks chunks) {
        if (chunks == null) {
            buf.writeVarInt(0);
            return;
        }
        // Small selections near the centre would otherwise send 4 KiB of leading zeroes.
        int offset = chunks.next(0);
        buf.writeVarInt(offset + 1);
        buf.writeByteArray(chunks.cells.get(offset, chunks.cells.length()).toByteArray());
    }

    static WardChunks read(FriendlyByteBuf buf) {
        int start = buf.readVarInt();
        if (start == 0) return null;
        if (start < 1 || start > SIDE * SIDE) throw new IllegalArgumentException("Invalid chunk offset");
        BitSet packed = BitSet.valueOf(buf.readByteArray(BYTES));
        if (!packed.get(0) || start - 1 + packed.length() > SIDE * SIDE)
            throw new IllegalArgumentException("Invalid chunk mask");
        BitSet cells = new BitSet();
        for (int i = packed.nextSetBit(0); i >= 0; i = packed.nextSetBit(i + 1))
            cells.set(start - 1 + i);
        return new WardChunks(cells);
    }
}
