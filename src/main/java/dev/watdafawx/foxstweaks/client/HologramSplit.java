package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Splits one hologram traversal into an early pass (opaque and cutout geometry, drawn before the world's translucent
 * pass so glass and water blend over it) and a late pass (everything alpha-blended, drawn at
 * {@code AFTER_TRANSLUCENT_BLOCKS} where it always was).
 *
 * <p>The traversal runs once, at {@code AFTER_BLOCK_ENTITIES}. {@link Router} is the {@link MultiBufferSource} every layer
 * draws into: render types on the early list go straight to the shared buffer source (flushed at the end of the
 * traversal), all others are written into our own per-type builders and drawn by {@link #flushLate} later. Cached VBO
 * draws (structures, models) that cannot go through a buffer are queued the same way. A layer kind that depends on
 * immediate-mode ordering (TEXT: board, bulbs, text, flicker, each flushed in turn) opts out with {@link #forceEarly}.
 *
 * <p>Only active while the world pass runs ({@link #active()}); GUI previews and thumbnails never see it.
 * Shader packs (Iris) never use it, see {@link HologramRenderer#onRenderLevel}.
 */
public final class HologramSplit {

    private static boolean active;
    private static boolean forceEarly;
    private static boolean lateUsed;

    private static final Router ROUTER = new Router();
    private static final Late LATE = new Late();
    private static final IdentityHashMap<RenderType, Boolean> EARLY_CACHE = new IdentityHashMap<>();

    private HologramSplit() {
    }

    /** True while the world traversal is split; cached VBO draws queue instead of drawing when it is. */
    public static boolean active() {
        return active;
    }

    /** Starts a split traversal. Anything a frame that never reached the late stage left behind is dropped. */
    static MultiBufferSource begin(MultiBufferSource.BufferSource early) {
        LATE.discard();
        QUEUE_SIZE = 0;
        ROUTER.early = early;
        forceEarly = false;
        active = true;
        return ROUTER;
    }

    static void end() {
        active = false;
        forceEarly = false;
        ROUTER.early = null;
    }

    /** The next layer's render types all go to the early pass (it flushes its own batches in a fixed order). */
    static void forceEarly(boolean value) {
        forceEarly = value;
    }

    /**
     * Opaque and cutout geometry. Allow-list by name on purpose: an unknown (modded) type is blended until proven
     * otherwise, and drawing it late is exactly what happened before the split.
     */
    static boolean isEarly(RenderType type) {
        Boolean cached = EARLY_CACHE.get(type);
        if (cached != null)
            return cached;
        if (EARLY_CACHE.size() > 512)
            EARLY_CACHE.clear();
        boolean early = earlyName(nameOf(type));
        EARLY_CACHE.put(type, early);
        return early;
    }

    private static String nameOf(RenderType type) {
        // "RenderType[name:state]": the name field is protected and an access transformer is not worth it for a once-per-type parse.
        String s = type.toString();
        int open = s.indexOf('[');
        int colon = s.indexOf(':', open + 1);
        return open < 0 || colon < 0 ? s : s.substring(open + 1, colon);
    }

    private static boolean earlyName(String name) {
        return switch (name) {
            case "solid", "cutout", "cutout_mipped", "entity_solid", "entity_cutout", "entity_cutout_no_cull",
                 "entity_cutout_no_cull_z_offset", "entity_smooth_cutout", "armor_cutout_no_cull" -> true;
            default -> false;
        };
    }

    // ---- queued VBO draws -------------------------------------------------------------------------------------------

    private static final class Queued {
        VertexBuffer vbo;
        RenderType type;
        final Matrix4f mv = new Matrix4f();
        float r, g, b;
        boolean chunkOffset;
    }

    private static final List<Queued> QUEUE = new ArrayList<>();
    private static int QUEUE_SIZE;

    /** Queues a compiled VBO for the late pass; {@code mv} is copied. */
    static void queue(VertexBuffer vbo, RenderType type, Matrix4f mv, float r, float g, float b, boolean chunkOffset) {
        Queued q;
        if (QUEUE_SIZE < QUEUE.size()) {
            q = QUEUE.get(QUEUE_SIZE);
        } else {
            q = new Queued();
            QUEUE.add(q);
        }
        QUEUE_SIZE++;
        q.vbo = vbo;
        q.type = type;
        q.mv.set(mv);
        q.r = r;
        q.g = g;
        q.b = b;
        q.chunkOffset = chunkOffset;
        lateUsed = true;
    }

    // ---- the late pass ------------------------------------------------------------------------------------------------

    /** Draws everything the early traversal held back. Called at {@code AFTER_TRANSLUCENT_BLOCKS}. */
    static void flushLate(Matrix4f projection) {
        if (!lateUsed)
            return;
        lateUsed = false;
        for (int i = 0; i < QUEUE_SIZE; i++) {
            Queued q = QUEUE.get(i);
            q.type.setupRenderState();
            ShaderInstance shader = RenderSystem.getShader();
            try {
                if (shader != null) {
                    RenderSystem.setShaderColor(q.r, q.g, q.b, 1.0F);
                    if (q.chunkOffset && shader.CHUNK_OFFSET != null)
                        shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
                    q.vbo.bind();
                    q.vbo.drawWithShader(q.mv, projection, shader);
                    VertexBuffer.unbind();
                }
            } finally {
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                q.type.clearRenderState();
            }
            q.vbo = null;
            q.type = null;
        }
        QUEUE_SIZE = 0;
        LATE.flush();
    }

    // ---- routing ------------------------------------------------------------------------------------------------------

    private static final class Router implements MultiBufferSource {
        MultiBufferSource.BufferSource early;

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            if (forceEarly || isEarly(type))
                return early.getBuffer(type);
            lateUsed = true;
            return LATE.get(type);
        }
    }

    /** Own per-type builders for the late pass: the shared buffer source would draw them as soon as the type changes. */
    private static final class Late {
        private static final class Entry {
            final ByteBufferBuilder bytes;
            BufferBuilder builder;
            int usedFrame;

            Entry(RenderType type) {
                this.bytes = new ByteBufferBuilder(type.bufferSize());
            }
        }

        private final IdentityHashMap<RenderType, Entry> entries = new IdentityHashMap<>();
        /** Types written this frame, in first-use order: the order they are drawn in. */
        private final List<RenderType> used = new ArrayList<>();
        private int frame;

        VertexConsumer get(RenderType type) {
            Entry e = entries.get(type);
            if (e == null) {
                e = new Entry(type);
                entries.put(type, e);
            }
            if (e.builder == null) {
                e.builder = new BufferBuilder(e.bytes, type.mode(), type.format());
                e.usedFrame = frame;
                used.add(type);
            }
            return e.builder;
        }

        void flush() {
            for (int i = 0, n = used.size(); i < n; i++) {
                RenderType type = used.get(i);
                Entry e = entries.get(type);
                if (e == null || e.builder == null)
                    continue;
                MeshData mesh = e.builder.build();
                e.builder = null;
                if (mesh == null)
                    continue;
                if (type.sortOnUpload())
                    mesh.sortQuads(e.bytes, RenderSystem.getVertexSorting());
                type.draw(mesh);
            }
            used.clear();
            frame++;
            // Types created on the fly (modded, LRU-cached text) must not pin native buffers for ever.
            if (entries.size() > 48) {
                var it = entries.entrySet().iterator();
                while (it.hasNext()) {
                    Entry e = it.next().getValue();
                    if (e.builder == null && frame - e.usedFrame > 120) {
                        e.bytes.close();
                        it.remove();
                    }
                }
            }
        }

        /** Drops whatever a frame left unflushed. */
        void discard() {
            for (int i = 0, n = used.size(); i < n; i++) {
                Entry e = entries.get(used.get(i));
                if (e == null || e.builder == null)
                    continue;
                MeshData mesh = e.builder.build();
                e.builder = null;
                if (mesh != null)
                    mesh.close();
            }
            used.clear();
            lateUsed = false;
        }
    }
}
