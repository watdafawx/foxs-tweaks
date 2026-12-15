package dev.watdafawx.foxstweaks.mem;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.mixin.BakedQuadAccessor;
import net.minecraft.client.renderer.block.model.BakedQuad;

import javax.annotation.Nullable;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java weak canonical pool for {@code BakedQuad} vertex {@code int[]} arrays.
 * Identical baked quad vertex buffers share one canonical {@code int[]} while live, and
 * automatically drop out of the pool on GC / resource reload via {@link ReferenceQueue}.
 */
public final class BakedQuadVertexPool {
    private static final ReferenceQueue<int[]> QUEUE = new ReferenceQueue<>();
    private static final ConcurrentHashMap<WeakKey, WeakKey> POOL = new ConcurrentHashMap<>(16384);

    private BakedQuadVertexPool() {
    }

    public static void internQuad(@Nullable BakedQuad quad) {
        if (quad == null || !Config.enabledOrDefaultTrue(Config.BAKED_QUAD_VERTEX_DEDUP))
            return;
        int[] raw = quad.getVertices();
        int[] canon = intern(raw);
        if (canon != raw) {
            ((BakedQuadAccessor) quad).foxstweaks$setVertices(canon);
        }
    }

    public static int[] intern(int[] vertices) {
        if (vertices == null || vertices.length == 0 || !Config.enabledOrDefaultTrue(Config.BAKED_QUAD_VERTEX_DEDUP))
            return vertices;

        expungeStale();

        int hash = Arrays.hashCode(vertices);
        WeakKey probe = new WeakKey(vertices, hash, QUEUE);
        while (true) {
            WeakKey existing = POOL.putIfAbsent(probe, probe);
            if (existing == null)
                return vertices;
            int[] arr = existing.get();
            if (arr != null)
                return arr;
            // Existing entry was cleared by GC; remove stale key and retry.
            POOL.remove(existing, existing);
        }
    }

    private static void expungeStale() {
        WeakKey dead;
        int drained = 0;
        while (drained < 64 && (dead = (WeakKey) QUEUE.poll()) != null) {
            POOL.remove(dead, dead);
            drained++;
        }
    }

    private static final class WeakKey extends WeakReference<int[]> {
        final int hash;

        WeakKey(int[] referent, int hash, ReferenceQueue<int[]> queue) {
            super(referent, queue);
            this.hash = hash;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (!(o instanceof WeakKey other) || this.hash != other.hash)
                return false;
            int[] a = this.get();
            int[] b = other.get();
            return a != null && b != null && Arrays.equals(a, b);
        }
    }
}
