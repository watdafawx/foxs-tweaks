package dev.watdafawx.foxstweaks.client;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/**
 * Occlusion fields for the fake hologram lights: how far light has to travel through air to reach each block around a
 * light, so {@link HologramLightFx}'s shader can stop a glow at walls.
 *
 * <p>For every light (up to {@link #SLOTS}) a 64x64x64 block cube around the light's block is flood-filled with
 * Dijkstra over 26 neighbours (weights 1, sqrt 2, sqrt 3; a diagonal step is refused when a cell it squeezes past is
 * solid, so light never leaks through a corner gap). Solid, opaque blocks stop it; glass, leaves, slabs, open doors and
 * every other block that does not fill a whole face let it through. The fill stops at the light's reach. What is stored
 * per cell is the <i>excess</i> path length: how much longer the way through air is than the straight line (minus the
 * 12.6% a 26-neighbour fill can overshoot by in open space). In open air that is exactly 0, so an unobstructed light is
 * shaded exactly as before; behind a wall the cell is unreachable (255) or far longer than the straight line, and the
 * shader adds it to the distance, so the glow dies at the wall and fades round a corner or through a doorway instead of
 * cutting off hard. A solid cell next to reachable air copies that air's value (the lit surface is the block's face), and
 * the shader samples half a block in front of the surface along its normal.
 *
 * <p>Cubes are packed as 8x8 slices of 64x64 texels into one 512x512 tile of a 2048x1024 R8 atlas (one tile per slot),
 * sampled by hand-made trilinear filtering: the atlas is a plain 2D texture because the shader stack only binds 2D
 * samplers. Cost: a rebuild only when a light's block, reach or surrounding blocks change (rebuild at most one moved
 * light per frame and every 100 ms; a changed block is found by re-reading the inspected cells in the background, a
 * quarter second between passes, 8192 cells per frame), one 256 KB texture upload per rebuild, nothing at all when no fake
 * light is on screen. Unloaded chunks count as solid (nothing is drawn there, and it stops light from reaching in from a
 * void). Cells further than 31 blocks from the light's block are not covered: reach is capped there for walls.
 */
final class HologramLightField {
    static final int SLOTS = 8;
    static final int N = 64;
    static final int HALF = 32;
    static final int TILE = 512;
    static final int ATLAS_W = 2048;
    static final int ATLAS_H = 1024;
    private static final int CELLS = N * N * N;
    /** A 26-neighbour fill overshoots the straight line by up to 12.6% (worst direction about (1, .5, .35)); anything under this ratio is "no detour". */
    private static final float TOLERANCE = 1.13F;
    private static final long MIN_REBUILD_MS = 100L;
    private static final long CYCLE_MS = 250L;
    private static final int VALIDATE_BUDGET = 8192;
    private static final int BLOCKED_BIT = 1 << 20;

    // ---- per slot (index = atlas tile) ----
    private static final boolean[] has = new boolean[SLOTS];
    private static final int[] kx = new int[SLOTS], ky = new int[SLOTS], kz = new int[SLOTS], kcap = new int[SLOTS];
    private static final long[] builtAt = new long[SLOTS];
    private static final long[] cycleAt = new long[SLOTS];
    private static final int[] claimed = new int[SLOTS];
    private static final boolean[] dirty = new boolean[SLOTS];
    private static final int[][] inspected = new int[SLOTS][];
    private static final int[] inspectedN = new int[SLOTS];
    private static final int[] cursor = new int[SLOTS];
    private static final boolean[] moved = new boolean[SLOTS];
    private static final boolean[] fresh = new boolean[SLOTS];
    private static final int[] NONE = new int[0];

    // ---- shared scratch, allocated on the first rebuild ----
    @Nullable
    private static float[] dist;
    @Nullable
    private static byte[] open;
    @Nullable
    private static byte[] out;
    @Nullable
    private static int[] inspScratch;
    @Nullable
    private static long[] heap;
    @Nullable
    private static ByteBuffer staging;
    private static int heapN;

    private static int atlas;
    private static boolean broken;
    private static int frame;
    private static int rebuildsThisFrame;
    @Nullable
    private static WeakReference<ClientLevel> levelRef;
    private static final BlockPos.MutableBlockPos MUT = new BlockPos.MutableBlockPos();
    private static int lastCx = Integer.MIN_VALUE, lastCz = Integer.MIN_VALUE;
    private static boolean lastLoaded;

    // neighbour offsets
    private static final int[] DX = new int[26], DY = new int[26], DZ = new int[26], NZ = new int[26];
    private static final float[] DW = new float[26];

    // dev counters
    static int devRebuilds;
    static int devUploads;
    static int devLastBuildCells;
    static long devLastBuildNanos;

    static {
        int k = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0)
                        continue;
                    DX[k] = dx;
                    DY[k] = dy;
                    DZ[k] = dz;
                    NZ[k] = (dx != 0 ? 1 : 0) | (dy != 0 ? 2 : 0) | (dz != 0 ? 4 : 0);
                    int n = Integer.bitCount(NZ[k]);
                    DW[k] = n == 1 ? 1.0F : n == 2 ? 1.41421356F : 1.7320508F;
                    k++;
                }
        Arrays.fill(inspected, NONE);
    }

    private HologramLightField() {
    }

    static int atlasTexture() {
        return atlas;
    }

    /** World X of the cube's low corner for a slot (block coordinates). */
    static int minX(int slot) {
        return kx[slot] - HALF;
    }

    static int minY(int slot) {
        return ky[slot] - HALF;
    }

    static int minZ(int slot) {
        return kz[slot] - HALF;
    }

    private static int lastSlot = -1;

    /** Dev check: the stored value (quarter blocks, 255 unreachable) of the block at world coordinates in the slot built last, or -1. */
    static int devQ(int wx, int wy, int wz) {
        if (lastSlot < 0 || out == null)
            return -1;
        int x = wx - minX(lastSlot), y = wy - minY(lastSlot), z = wz - minZ(lastSlot);
        if (x < 0 || y < 0 || z < 0 || x >= N || y >= N || z >= N)
            return -1;
        return out[idx(x, y, z)] & 0xFF;
    }

    /** Excess read straight from a built field, for dev checks: not used while drawing. */
    static boolean isBroken() {
        return broken;
    }

    /**
     * Makes sure every light has an uploaded field. {@code slotOut[i]} is the atlas tile for light i, or -1 for none (the
     * shader then draws that light unoccluded, as before).
     */
    static void prepare(ClientLevel level, int n, double[] wx, double[] wy, double[] wz, float[] reach, int[] slotOut) {
        frame++;
        rebuildsThisFrame = 0;
        for (int i = 0; i < n; i++)
            slotOut[i] = -1;
        if (broken || n <= 0)
            return;
        ClientLevel prev = levelRef == null ? null : levelRef.get();
        if (prev != level) {
            Arrays.fill(has, false);
            levelRef = new WeakReference<>(level);
        }
        long now = System.nanoTime() / 1_000_000L;

        // phase 1: exact key matches keep their slot
        for (int i = 0; i < n; i++) {
            int bx = floor(wx[i]), by = floor(wy[i]), bz = floor(wz[i]);
            int cap = capFor(reach[i]);
            for (int s = 0; s < SLOTS; s++) {
                if (has[s] && claimed[s] != frame && kx[s] == bx && ky[s] == by && kz[s] == bz && kcap[s] == cap) {
                    claimed[s] = frame;
                    slotOut[i] = s;
                    moved[s] = false;
                    fresh[s] = false;
                    break;
                }
            }
        }
        // phase 2: a light that moved a little keeps its old slot (stale field until the rebuild is due)
        for (int i = 0; i < n; i++) {
            if (slotOut[i] >= 0)
                continue;
            int bx = floor(wx[i]), by = floor(wy[i]), bz = floor(wz[i]);
            int best = -1, bestD = 17;
            for (int s = 0; s < SLOTS; s++) {
                if (!has[s] || claimed[s] == frame)
                    continue;
                int dx = kx[s] - bx, dy = ky[s] - by, dz = kz[s] - bz;
                int d = dx * dx + dy * dy + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = s;
                }
            }
            if (best >= 0) {
                claimed[best] = frame;
                slotOut[i] = best;
                moved[best] = true;
                fresh[best] = false;
            }
        }
        // phase 3: new lights take a free slot, else the one built longest ago
        for (int i = 0; i < n; i++) {
            if (slotOut[i] >= 0)
                continue;
            int pick = -1;
            for (int s = 0; s < SLOTS && pick < 0; s++)
                if (!has[s] && claimed[s] != frame)
                    pick = s;
            if (pick < 0) {
                long oldest = Long.MAX_VALUE;
                for (int s = 0; s < SLOTS; s++)
                    if (claimed[s] != frame && builtAt[s] < oldest) {
                        oldest = builtAt[s];
                        pick = s;
                    }
            }
            if (pick < 0)
                continue;
            claimed[pick] = frame;
            slotOut[i] = pick;
            has[pick] = false;
            moved[pick] = false;
            fresh[pick] = true;
        }

        // builds
        for (int i = 0; i < n; i++) {
            int s = slotOut[i];
            if (s < 0)
                continue;
            int bx = floor(wx[i]), by = floor(wy[i]), bz = floor(wz[i]);
            int cap = capFor(reach[i]);
            boolean build = false;
            if (fresh[s]) {
                build = true;
            } else if ((moved[s] || dirty[s]) && rebuildsThisFrame < 1 && now - builtAt[s] >= MIN_REBUILD_MS) {
                build = true;
            }
            if (build) {
                if (!rebuild(level, s, bx, by, bz, cap, now)) {
                    has[s] = false;
                    slotOut[i] = -1;
                }
                fresh[s] = false;
                moved[s] = false;
            }
        }
        if (broken) {
            for (int i = 0; i < n; i++)
                slotOut[i] = -1;
            return;
        }
        // background validation: one pass per slot every CYCLE_MS, VALIDATE_BUDGET cells a frame in total
        int budget = VALIDATE_BUDGET;
        for (int i = 0; i < n && budget > 0; i++) {
            int s = slotOut[i];
            if (s < 0 || !has[s] || dirty[s])
                continue;
            if (cursor[s] == 0 && now - cycleAt[s] < CYCLE_MS)
                continue;
            if (cursor[s] == 0)
                cycleAt[s] = now;
            budget -= validate(level, s, budget);
        }
    }

    private static int capFor(float reach) {
        // Path length the fill may go to: the reach plus the 13% overshoot, plus a block of slack.
        return Math.min(48, (int) Math.ceil(reach * TOLERANCE + 1.0F));
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    // ------------------------------------------------------------------ cell layout

    private static int idx(int x, int y, int z) {
        return (((z >> 3) << 6) + y) << 9 | ((z & 7) << 6) + x;
    }

    private static int cx(int idx) {
        return (idx & 511) & 63;
    }

    private static int cy(int idx) {
        return (idx >> 9) & 63;
    }

    private static int cz(int idx) {
        return ((idx >> 9) >> 6) * 8 + ((idx & 511) >> 6);
    }

    // ------------------------------------------------------------------ world reads

    private static void resetChunkCache() {
        lastCx = Integer.MIN_VALUE;
        lastCz = Integer.MIN_VALUE;
        lastLoaded = false;
    }

    /** Does the block at world (x,y,z) stop light? Unloaded chunks do. */
    private static boolean blockedAt(ClientLevel level, int x, int y, int z) {
        int ccx = x >> 4, ccz = z >> 4;
        if (ccx != lastCx || ccz != lastCz) {
            lastCx = ccx;
            lastCz = ccz;
            lastLoaded = level.getChunkSource().hasChunk(ccx, ccz);
        }
        if (!lastLoaded)
            return true;
        MUT.set(x, y, z);
        BlockState s = level.getBlockState(MUT);
        if (s.isAir())
            return false;
        if (s.isSolidRender(level, MUT))
            return true;
        // A closed door fills its doorway; doors do not "render solid", so they are named here.
        return s.getBlock() instanceof DoorBlock && !s.getValue(DoorBlock.OPEN);
    }

    // ------------------------------------------------------------------ rebuild

    private static boolean rebuild(ClientLevel level, int slot, int bx, int by, int bz, int cap, long now) {
        try {
            long t0 = System.nanoTime();
            if (dist == null) {
                dist = new float[CELLS];
                open = new byte[CELLS];
                out = new byte[CELLS];
                inspScratch = new int[CELLS];
                heap = new long[1 << 19];
                staging = BufferUtils.createByteBuffer(CELLS);
            }
            float[] dist = HologramLightField.dist;
            byte[] open = HologramLightField.open;
            byte[] out = HologramLightField.out;
            int[] insp = inspScratch;
            Arrays.fill(dist, Float.POSITIVE_INFINITY);
            Arrays.fill(open, (byte) 0);
            Arrays.fill(out, (byte) 255);
            resetChunkCache();
            int inspN = 0;
            int ox = bx - HALF, oy = by - HALF, oz = bz - HALF;

            int start = idx(HALF, HALF, HALF);
            open[start] = 1; // the light's own cell is always open, even inside a block
            dist[start] = 0.0F;
            heapN = 0;
            push(0.0F, start);
            int reached = 0;
            while (heapN > 0) {
                long top = pop();
                float d = Float.intBitsToFloat((int) (top >>> 32));
                int c = (int) top;
                if (d > dist[c])
                    continue;
                reached++;
                int x = cx(c), y = cy(c), z = cz(c);
                for (int k = 0; k < 26; k++) {
                    int nx = x + DX[k], ny = y + DY[k], nz = z + DZ[k];
                    if (nx < 0 || ny < 0 || nz < 0 || nx >= N || ny >= N || nz >= N)
                        continue;
                    float nd = d + DW[k];
                    if (nd > cap)
                        continue;
                    int ni = idx(nx, ny, nz);
                    if (nd >= dist[ni])
                        continue;
                    // target cell open?
                    int st = open[ni];
                    if (st == 0) {
                        boolean b = blockedAt(level, ox + nx, oy + ny, oz + nz);
                        st = b ? 2 : 1;
                        open[ni] = (byte) st;
                        insp[inspN++] = ni | (b ? BLOCKED_BIT : 0);
                    }
                    if (st != 1)
                        continue;
                    // no corner cutting: every cell the diagonal squeezes past must be open too
                    int nz26 = NZ[k];
                    if (nz26 != 1 && nz26 != 2 && nz26 != 4) {
                        boolean ok = true;
                        for (int m = 1; m < 7 && ok; m++) {
                            if ((m & ~nz26) != 0 || m == nz26)
                                continue;
                            int mx = x + ((m & 1) != 0 ? DX[k] : 0), my = y + ((m & 2) != 0 ? DY[k] : 0),
                                    mz = z + ((m & 4) != 0 ? DZ[k] : 0);
                            int mi = idx(mx, my, mz);
                            int ms = open[mi];
                            if (ms == 0) {
                                boolean b = blockedAt(level, ox + mx, oy + my, oz + mz);
                                ms = b ? 2 : 1;
                                open[mi] = (byte) ms;
                                insp[inspN++] = mi | (b ? BLOCKED_BIT : 0);
                            }
                            if (ms != 1)
                                ok = false;
                        }
                        if (!ok)
                            continue;
                    }
                    dist[ni] = nd;
                    push(nd, ni);
                }
            }

            // excess path length per reached cell, in quarter blocks
            for (int c = 0; c < CELLS; c++) {
                float d = dist[c];
                if (d == Float.POSITIVE_INFINITY)
                    continue;
                int x = cx(c) - HALF, y = cy(c) - HALF, z = cz(c) - HALF;
                float e = (float) Math.sqrt(x * x + y * y + z * z);
                float ex = d - TOLERANCE * e;
                out[c] = (byte) (ex <= 0.0F ? 0 : Math.min(250, Math.round(ex * 4.0F)));
            }
            // a solid cell next to (26-neighbour) reachable air takes that air's value: the lit face belongs to the solid block
            for (int j = 0; j < inspN; j++) {
                int e = insp[j];
                if ((e & BLOCKED_BIT) == 0)
                    continue;
                int c = e & ~BLOCKED_BIT;
                int x = cx(c), y = cy(c), z = cz(c);
                int best = 255;
                // 26 neighbours, not 6: the lit face's neighbours under a wall's foot are only diagonal to air, and the
                // shader's trilinear taps reach into them
                for (int f = 0; f < 26; f++) {
                    int nx = x + DX[f], ny = y + DY[f], nz = z + DZ[f];
                    if (nx < 0 || ny < 0 || nz < 0 || nx >= N || ny >= N || nz >= N)
                        continue;
                    int ni = idx(nx, ny, nz);
                    if (open[ni] == 1 && dist[ni] != Float.POSITIVE_INFINITY)
                        best = Math.min(best, out[ni] & 0xFF);
                }
                out[c] = (byte) best;
            }

            if (!upload(slot, out))
                return false;

            inspected[slot] = Arrays.copyOf(insp, inspN);
            inspectedN[slot] = inspN;
            cursor[slot] = 0;
            cycleAt[slot] = now;
            builtAt[slot] = now;
            dirty[slot] = false;
            kx[slot] = bx;
            ky[slot] = by;
            kz[slot] = bz;
            kcap[slot] = cap;
            has[slot] = true;
            lastSlot = slot;
            rebuildsThisFrame++;
            devRebuilds++;
            devLastBuildCells = reached;
            devLastBuildNanos = System.nanoTime() - t0;
            return true;
        } catch (Throwable t) {
            broken = true;
            org.slf4j.LoggerFactory.getLogger(HologramLightField.class).warn("Hologram light occlusion failed; lights ignore walls", t);
            return false;
        }
    }

    // heap of (distance bits << 32 | cell), smallest first; floats are >= 0 so their bit patterns order like the values
    private static void push(float d, int cell) {
        long[] h = heap;
        if (heapN >= h.length)
            return; // full: drop the push (the region behind stays dark rather than crashing)
        long key = ((long) Float.floatToRawIntBits(d) << 32) | (cell & 0xFFFFFFFFL);
        int i = heapN++;
        while (i > 0) {
            int p = (i - 1) >> 1;
            if (h[p] <= key)
                break;
            h[i] = h[p];
            i = p;
        }
        h[i] = key;
    }

    private static long pop() {
        long[] h = heap;
        long top = h[0];
        long last = h[--heapN];
        int i = 0;
        int half = heapN >> 1;
        while (i < half) {
            int c = 2 * i + 1;
            if (c + 1 < heapN && h[c + 1] < h[c])
                c++;
            if (h[c] >= last)
                break;
            h[i] = h[c];
            i = c;
        }
        if (heapN > 0)
            h[i] = last;
        return top;
    }

    // ------------------------------------------------------------------ validation

    /** Re-reads up to {@code max} inspected cells; marks the slot dirty on the first that changed. Returns cells read. */
    private static int validate(ClientLevel level, int slot, int max) {
        int[] list = inspected[slot];
        int n = inspectedN[slot];
        int ox = kx[slot] - HALF, oy = ky[slot] - HALF, oz = kz[slot] - HALF;
        resetChunkCache();
        int c = cursor[slot];
        int end = Math.min(n, c + max);
        int read = 0;
        for (; c < end; c++, read++) {
            int e = list[c];
            int cell = e & ~BLOCKED_BIT;
            boolean was = (e & BLOCKED_BIT) != 0;
            if (blockedAt(level, ox + cx(cell), oy + cy(cell), oz + cz(cell)) != was) {
                dirty[slot] = true;
                cursor[slot] = 0;
                return read + 1;
            }
        }
        cursor[slot] = c >= n ? 0 : c;
        return read;
    }

    // ------------------------------------------------------------------ GL

    private static boolean upload(int slot, byte[] data) {
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int prevRow = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int prevSkipP = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int prevSkipR = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int prevPbo = GL11.glGetInteger(GL21Const.PIXEL_UNPACK_BUFFER_BINDING);
        try {
            while (GL11.glGetError() != GL11.GL_NO_ERROR) {
                // drain stale errors so the check below is ours
            }
            if (prevPbo != 0)
                org.lwjgl.opengl.GL15.glBindBuffer(GL21Const.PIXEL_UNPACK_BUFFER, 0);
            if (atlas == 0) {
                atlas = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R8, ATLAS_W, ATLAS_H, 0, GL11.GL_RED,
                        GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            }
            ByteBuffer buf = staging;
            buf.clear();
            buf.put(0, data, 0, CELLS);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, (slot & 3) * TILE, (slot >> 2) * TILE, TILE, TILE, GL11.GL_RED,
                    GL11.GL_UNSIGNED_BYTE, buf);
            devUploads++;
            if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                broken = true;
                org.slf4j.LoggerFactory.getLogger(HologramLightField.class).warn("Hologram light occlusion upload raised a GL error; lights ignore walls");
                return false;
            }
            return true;
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevAlign);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevRow);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevSkipP);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevSkipR);
            if (prevPbo != 0)
                org.lwjgl.opengl.GL15.glBindBuffer(GL21Const.PIXEL_UNPACK_BUFFER, prevPbo);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL13.glActiveTexture(prevActive);
        }
    }

    private static final class GL21Const {
        static final int PIXEL_UNPACK_BUFFER = 0x88EC, PIXEL_UNPACK_BUFFER_BINDING = 0x88EF;
    }
}
