package dev.watdafawx.foxstweaks.client.wires;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;

/**
 * What {@link WirePen} keeps on the graphics card. A {@link Shelf} holds the parts of links that stand still, each in its place until it changes, and draws
 * any choice of them at once. A {@link Stream} takes what is new in every frame. Both are drawn with the game's own shaders, the only ones shader packs
 * replace: Iris may leave out one of ours.
 */
final class WireBuffers {
    private abstract static class Store {
        final int stride;
        private int points, format;

        Store(boolean textured) {
            stride = textured ? WireInk.TEXTURED : WireInk.PLAIN;
        }

        /** For writing. */
        void open() {
            if (points == 0)
                points = GlStateManager._glGenBuffers();

            GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, points);
        }

        /** For drawing, with corners for at least that many shapes. Returns the type of their numbers. */
        int show(int most) {
            // The game remembers what it bound last by itself.
            BufferUploader.invalidate();

            if (format == 0) {
                format = GlStateManager._glGenVertexArrays();
                GlStateManager._glBindVertexArray(format);
                open();
                (stride == WireInk.TEXTURED ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR).setupBufferState();
            } else {
                GlStateManager._glBindVertexArray(format);
            }

            var numbers = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            numbers.bind(most / 4 * 6);
            return numbers.type().asGLType;
        }

        void free() {
            if (points != 0)
                GlStateManager._glDeleteBuffers(points);

            if (format != 0)
                GlStateManager._glDeleteVertexArrays(format);

            points = format = 0;
        }
    }

    /** Things in fixed places. */
    static final class Shelf extends Store {
        private int capacity, used;
        private long emptied;
        /** Another one once everything on it is gone. */
        int age = 1;

        Shelf(boolean textured, int capacity) {
            super(textured);
            this.capacity = capacity;
        }

        /**
         * Puts corners where the old ones were if they fit, else behind the last. When there is no room, everything is taken off, which {@link #age}
         * tells: then what is still needed has to be put again.
         *
         * @return where they are now
         */
        int put(WireInk ink, int from, int room) {
            open();

            if (used == 0 && from < 0)
                GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) capacity * stride, GL15C.GL_DYNAMIC_DRAW);

            if (from < 0 || ink.count > room) {
                if (used + ink.count > capacity) {
                    // Full again so soon: it is too small, and not only full of old things.
                    if (Util.getMillis() - emptied < 10_000)
                        capacity *= 2;

                    capacity = Math.max(capacity, ink.count * 2);
                    emptied = Util.getMillis();
                    clear();
                    return -1;
                }

                from = used;
                used += ink.count;
            }

            GL15C.nglBufferSubData(GL15C.GL_ARRAY_BUFFER, (long) from * stride, (long) ink.count * stride, ink.address());
            return from;
        }

        void clear() {
            used = 0;
            age++;
        }

        void draw(Pick pick) {
            var type = show(pick.longest);
            GL32C.nglMultiDrawElementsBaseVertex(GL15C.GL_TRIANGLES, pick.counts, type, pick.zeros, pick.n, pick.firsts);
        }

        @Override
        void free() {
            super.free();
            clear();
        }
    }

    /** Some of what is on a shelf. */
    static final class Pick {
        private int n, longest, capacity = 64;
        private long counts = MemoryUtil.nmemAllocChecked(capacity * 4L), firsts = MemoryUtil.nmemAllocChecked(capacity * 4L), zeros = MemoryUtil.nmemCallocChecked(capacity, 8);

        void clear() {
            n = longest = 0;
        }

        boolean isEmpty() {
            return n == 0;
        }

        void add(int first, int corners) {
            if (corners == 0)
                return;

            if (n == capacity) {
                capacity *= 2;
                counts = MemoryUtil.nmemReallocChecked(counts, capacity * 4L);
                firsts = MemoryUtil.nmemReallocChecked(firsts, capacity * 4L);
                MemoryUtil.nmemFree(zeros);
                zeros = MemoryUtil.nmemCallocChecked(capacity, 8);
            }

            MemoryUtil.memPutInt(counts + n * 4L, corners / 4 * 6);
            MemoryUtil.memPutInt(firsts + n * 4L, first);
            longest = Math.max(longest, corners);
            n++;
        }
    }

    /** New in every frame. */
    static final class Stream extends Store {
        private final WireInk[] parts;
        private final int[] firsts;

        Stream(boolean textured, WireInk... parts) {
            super(textured);
            this.parts = parts;
            firsts = new int[parts.length];
        }

        void send() {
            var all = 0;

            for (var i = 0; i < parts.length; i++) {
                firsts[i] = all;
                all += parts[i].count;
            }

            if (all == 0)
                return;

            open();
            // New memory each time: the card may still be reading the last.
            GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) all * stride, GL15C.GL_STREAM_DRAW);

            for (var i = 0; i < parts.length; i++)
                if (parts[i].count > 0)
                    GL15C.nglBufferSubData(GL15C.GL_ARRAY_BUFFER, (long) firsts[i] * stride, (long) parts[i].count * stride, parts[i].address());
        }

        void draw(int part) {
            var corners = parts[part].count;

            if (corners == 0)
                return;

            var type = show(corners);
            GL32C.nglDrawElementsBaseVertex(GL15C.GL_TRIANGLES, corners / 4 * 6, type, 0, firsts[part]);
        }
    }

    // ---- shaders

    /** The shader set last, ready to draw with. Until {@link #done} only {@link #tint} changes. */
    static ShaderInstance use(Matrix4f view) {
        var shader = RenderSystem.getShader();
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, view, RenderSystem.getProjectionMatrix(), Minecraft.getInstance().getWindow());
        shader.apply();
        return shader;
    }

    /** Every colour is multiplied with this. */
    static void tint(ShaderInstance shader, float light, float alpha) {
        if (shader.COLOR_MODULATOR == null)
            return;

        shader.COLOR_MODULATOR.set(light, light, light, alpha);
        shader.COLOR_MODULATOR.upload();
    }

    static void done(ShaderInstance shader) {
        tint(shader, 1, 1);
        shader.clear();
    }

    private WireBuffers() {
    }
}
