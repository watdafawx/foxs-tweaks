package dev.watdafawx.foxstweaks.client.wires;

import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the links in the world: flat shapes that face the camera, in one draw per {@link Layer}, however many there are. The bloom of a
 * shader pack is not needed for the glow and not relied on.
 *
 * <p>Soft edges come from a texture and never from corners of different strength: Complementary, and others, give a whole face the colour
 * of one of its corners. For the same reason light is dimmed in its colour and not in its alpha, which packs cut off when it is low.
 */
final class WirePen {
    /** Further than {@link #GONE} nothing is drawn, from {@link #FULL} on it fades. */
    static final double FULL = 20, GONE = 56;
    private static final int DARK = 0x07080D, INK = 0x10131C, WHITE = 0xFFFFFF;
    /** What blocks hide is this strong. */
    private static final float HIDDEN = 0.22F;
    /** Blocks per second, and between two dots of the same train. */
    private static final double SPEED = 1.5, NEXT = 0.17;
    private static final int POINTS = 700;

    /** In the order they are drawn. */
    private enum Layer {
        /** Seen through blocks. */
        THROUGH, UNDER, GLOW, OVER, PICTURES
    }

    /** How a link is doing, as the picture shows it. */
    enum Mood {
        MOVING, CRAFTING, WAITING, FULL, NO_CRAFT, OFF;

        boolean live() {
            return this == MOVING || this == CRAFTING;
        }

        boolean stuck() {
            return this == FULL || this == NO_CRAFT;
        }
    }

    /**
     * One link to draw.
     *
     * @param alpha  how much it stands back, 1 for not at all. What is stuck keeps its mark in full
     * @param loud   it is what the player looks at
     * @param rich   worth the small things: strands, rings, pictures
     * @param train  dots that run together, one more for each speed level
     * @param cargo  rides along instead of the dots, or null
     * @param motion each kind moves in its own way
     * @param age    seconds since it was made
     * @param share  how much of its light it gives, less where several meet: light adds up to white, and then no colour is left to read
     */
    record Link(WireCurve curve, Kind kind, int color, Mood mood, float alpha, boolean loud, boolean rich, int train, WireCargo.@Nullable Picture cargo, boolean motion, double age, int seed, float share) {
    }

    /** How long a new link takes to reach its end, and the flash there. */
    static final double SHOT = 0.35, FLASH = 0.45;

    private final Matrix4f pose;
    private final Vec3 eye;
    private final double time;
    private final float ux, uy, uz, lx, ly, lz;
    private final BufferBuilder[] into = new BufferBuilder[Layer.values().length];
    private static final ByteBufferBuilder[] memory = new ByteBufferBuilder[Layer.values().length];

    // The piece of a curve that is being drawn, seen from the camera: points, the way across each, half a line's width and the fading there.
    private static final float[] px = new float[POINTS], py = new float[POINTS], pz = new float[POINTS], sx = new float[POINTS], sy = new float[POINTS], sz = new float[POINTS],
            half = new float[POINTS], fade = new float[POINTS], run = new float[POINTS];
    private int n;
    private float share = 1;

    WirePen(Matrix4f pose, Camera camera, double time) {
        this.pose = pose;
        this.time = time;
        eye = camera.getPosition();
        ux = camera.getUpVector().x;
        uy = camera.getUpVector().y;
        uz = camera.getUpVector().z;
        lx = camera.getLeftVector().x;
        ly = camera.getLeftVector().y;
        lz = camera.getLeftVector().z;
    }

    private BufferBuilder buffer(Layer layer) {
        var i = layer.ordinal();

        if (into[i] == null) {
            if (memory[i] == null)
                memory[i] = new ByteBufferBuilder(1 << 18);

            into[i] = new BufferBuilder(memory[i], VertexFormat.Mode.QUADS, layer == Layer.PICTURES || layer == Layer.GLOW ? DefaultVertexFormat.POSITION_TEX_COLOR : DefaultVertexFormat.POSITION_COLOR);
        }

        return into[i];
    }

    /** Puts all of it on the screen. */
    void finish() {
        RenderSystem.enableBlend();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        for (var layer : Layer.values()) {
            var mesh = into[layer.ordinal()] == null ? null : into[layer.ordinal()].build();

            if (mesh == null)
                continue;

            if (layer == Layer.THROUGH)
                RenderSystem.disableDepthTest();
            else
                RenderSystem.enableDepthTest();

            RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, layer == Layer.GLOW ? DestFactor.ONE : DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);
            Supplier<ShaderInstance> shader = layer == Layer.PICTURES || layer == Layer.GLOW ? GameRenderer::getPositionTexColorShader : GameRenderer::getPositionColorShader;
            RenderSystem.setShader(shader);

            if (layer == Layer.PICTURES)
                RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
            else if (layer == Layer.GLOW)
                RenderSystem.setShaderTexture(0, light());

            BufferUploader.drawWithShader(mesh);
        }

        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static @Nullable DynamicTexture light;

    /** A round light, white in its middle and black at its rim. */
    private static int light() {
        if (light == null) {
            var size = 64;
            var image = new NativeImage(size, size, false);

            for (var x = 0; x < size; x++)
                for (var y = 0; y < size; y++) {
                    var away = Math.min(1, Math.hypot(x - (size - 1) / 2.0, y - (size - 1) / 2.0) / (size / 2.0 - 1));
                    var grey = (int) Math.round(255 * Math.pow(1 - away, 1.4));
                    image.setPixelRGBA(x, y, 0xFF000000 | grey << 16 | grey << 8 | grey);
                }

            light = new DynamicTexture(image);
            light.setFilter(true, false);
        }

        return light.getId();
    }

    // ---- a link, today's look

    void classic(Link link) {
        var curve = link.curve;
        var length = curve.length();
        var shown = grown(link, length);
        var thick = link.loud ? 1.4F : 1;
        var live = link.mood != Mood.OFF && (link.kind.moves() || link.mood == Mood.MOVING);
        var alpha = link.alpha * (live ? 1 : 0.45F);
        body(link, 0, shown);
        ribbon(Layer.UNDER, thick * 2, INK, alpha * 0.45F, false);
        ribbon(Layer.UNDER, thick, link.color, alpha * 0.75F, false);
        ribbon(Layer.THROUGH, thick, link.color, alpha * 0.75F * HIDDEN, false);

        if (shown < length)
            return;

        var bright = FastColor.ARGB32.lerp(0.55F, link.color, 0xFFFFFFFF);
        var count = Math.max(1, (int) Math.round(length / 1.6));
        var gap = length / count;
        // Stopped links keep their dots, but they stand.
        var start = live ? stepped(link, time * SPEED) % gap : gap / 2;

        for (var i = 0; i < count; i++) {
            var at = start + i * gap;
            var size = (0.05 + far(curve, at) * 0.0022) * (0.75 + 0.25 * thick);

            // The tail points back, so the direction shows in a still picture too.
            path(curve, Math.max(0, at - 0.55), at, 0.14);
            ribbon(Layer.UNDER, (float) (size / half[n - 1]), bright, alpha * 0.8F, true);

            if (link.cargo != null && link.rich) {
                picture(link, at, alpha, false);
                continue;
            }

            // One more dot for each level, smaller towards the end.
            for (var k = Math.min(link.train - 1, (int) (at / NEXT)); k >= 0; k--) {
                var strong = place(curve, at - k * NEXT) * alpha;
                disc(Layer.OVER, size * (1 - 0.07 * k) * 1.35, INK, strong * 0.6F);
                disc(Layer.OVER, size * (1 - 0.07 * k), bright, strong);
                disc(Layer.THROUGH, size * (1 - 0.07 * k), bright, strong * HIDDEN);
            }
        }
    }

    // ---- a link that glows

    void glow(Link link) {
        share = link.share;
        glowing(link);
        share = 1;
    }

    private void glowing(Link link) {
        var curve = link.curve;
        var color = link.color;
        var mood = link.mood;
        var length = curve.length();
        var shown = grown(link, length);
        var alpha = link.alpha;
        var wide = link.loud ? 1.25F : 1;
        var flick = mood.stuck() ? (float) (0.55 + 0.45 * Math.abs(Math.sin(time * 11 + link.seed) * Math.sin(time * 4.3 + link.seed))) : 1;

        if (mood == Mood.OFF) {
            dashes(link, wide, alpha);
        } else {
            var core = (mood.live() ? 1.15F : mood == Mood.WAITING ? 0.6F : 0.8F) * wide;
            // Where many cross, their light adds up.
            var light = link.rich ? 1 : 0.3F;
            var beat = mood.live() ? (float) (1 + 0.12 * Math.sin(time * 5.5 + link.seed)) : 1;
            body(link, 0, shown);
            ribbon(Layer.UNDER, core * 2.1F, DARK, alpha * 0.5F, false);
            ribbon(Layer.UNDER, core, color, alpha * (mood == Mood.WAITING ? 0.55F : 0.9F) * flick, false);
            ribbon(Layer.THROUGH, core, color, alpha * HIDDEN, false);
            halo(core * (mood == Mood.WAITING ? 5 : 8 * beat), full(color), alpha * light * (mood == Mood.WAITING ? 0.22F : 0.55F * flick));

            if (mood != Mood.WAITING)
                ribbon(Layer.GLOW, core * 0.3F, WHITE, alpha * 0.4F * flick, false);

            if (mood.live() && link.rich && shown == length)
                twist(curve, color, alpha * 0.8F);
        }

        if (shown < length) {
            place(curve, shown);
            glare(0.45, color, alpha);
            glare(0.2, WHITE, alpha);
            return;
        }

        if (mood.live())
            comets(link, wide, alpha);
        else if (mood != Mood.NO_CRAFT)
            standing(link, alpha);

        if (link.rich && mood != Mood.OFF)
            ports(link, alpha * flick);

        if (mood != Mood.OFF)
            arrow(curve, color, alpha);

        marks(link);
    }

    /** The whole line up to there, or as far as a new one has come. */
    private void body(Link link, double from, double to) {
        var motion = link.motion && link.mood.live() && link.rich;

        if (motion && link.kind == Kind.ENERGY) {
            path(link.curve, from, to, 0.13);
            // Jumps ten times a second.
            var turn = (long) (time * 11);
            displace(i -> (hash(i + link.seed * 31L + turn * 7919) - 0.5F) * 0.16F);
        } else if (motion && link.kind == Kind.FLUID) {
            path(link.curve, from, to, 0.1);
            displace(i -> (float) Math.sin(run[i] * 6 - time * 6) * 0.05F);
        } else if (from <= 0 && to >= link.curve.length()) {
            whole(link.curve, link.rich ? 1 : 2);
        } else {
            path(link.curve, from, to, 0.12);
        }
    }

    private static double grown(Link link, double length) {
        if (link.age >= SHOT)
            return length;

        var left = 1 - link.age / SHOT;
        return length * (1 - left * left);
    }

    /** Items tick along from place to place, the rest flows. */
    private static double stepped(Link link, double way) {
        if (!link.motion || link.kind != Kind.ITEM)
            return way;

        var step = 0.4;
        var part = way / step - Math.floor(way / step);
        return (Math.floor(way / step) + Mth.smoothstep(Mth.clamp((part - 0.55) / 0.45, 0, 1))) * step;
    }

    /** From 1 to 0 after each time a comet or dot of it has reached its end: they start and end together. */
    float arrived(Link link, boolean glow) {
        var length = link.curve.length();
        var gap = length / Math.max(1, (int) Math.round(length / (!glow ? 1.6 : link.rich ? 2.2 : 3.5)));
        return (float) Math.max(0, 1 - stepped(link, time * SPEED) % gap / SPEED / 0.45);
    }

    private void comets(Link link, float wide, float alpha) {
        var length = link.curve.length();
        var count = Math.max(1, (int) Math.round(length / (link.rich ? 2.2 : 3.5)));
        var gap = length / count;
        var start = stepped(link, time * SPEED) % gap;

        for (var i = 0; i < count; i++) {
            var at = start + i * gap;
            path(link.curve, Math.max(0, at - (link.rich ? 0.9 : 0.6)), at, link.rich ? 0.12 : 0.3);
            var size = token(link.curve, at);
            fan(Layer.GLOW, (float) (size * 2.4 / half[n - 1]), full(link.color), alpha * (link.rich ? 0.75F : 0.25F));
            var strong = place(link.curve, at) * alpha;
            glare(size * 4.5, full(link.color), strong * (link.rich ? 0.65F : 0.2F));

            if (link.cargo != null && link.rich) {
                picture(link, at, alpha, false);
            } else {
                shape(link.kind, size, link.color, strong, false);
                disc(Layer.THROUGH, size * 0.8, link.color, strong * HIDDEN);
            }

            if (link.rich)
                for (var k = 1; k < link.train && at - size - k * NEXT > 0; k++) {
                    var faint = place(link.curve, at - size - k * NEXT) * alpha;
                    disc(Layer.OVER, size * 0.42, INK, faint * 0.6F);
                    disc(Layer.OVER, size * 0.3, WHITE, faint);
                }
        }
    }

    /** Hollow and still while there is nothing to do, in a queue before a full target. */
    private void standing(Link link, float alpha) {
        var length = link.curve.length();

        if (link.mood == Mood.FULL) {
            for (var i = link.rich ? 2 : 0; i >= 0; i--) {
                var at = length - end(link) - 0.3 - i * 0.24;

                if (at < length * 0.3)
                    continue;

                var shake = 0.012 * Math.sin(time * 17 + i * 2);
                var strong = place(link.curve, at + shake) * alpha;

                if (link.cargo != null && link.rich)
                    picture(link, at + shake, alpha, false);
                else
                    shape(link.kind, token(link.curve, at) * 0.9, link.color, strong, false);
            }

            return;
        }

        // Its sign is in the middle.
        if (link.mood == Mood.OFF || !link.rich)
            return;

        var count = Math.max(1, (int) Math.round(length / 2.2));

        for (var i = 0; i < count; i++) {
            var at = (i + 0.5) * length / count;

            if (link.cargo != null)
                picture(link, at, alpha, true);
            else
                shape(link.kind, token(link.curve, at) * 0.8, link.color, place(link.curve, at) * alpha, true);
        }
    }

    private void dashes(Link link, float wide, float alpha) {
        var length = link.curve.length();
        var count = Math.max(2, (int) Math.round(length / (link.rich ? 0.36 : 0.8)));

        for (var i = 0; i < count; i++) {
            path(link.curve, i * length / count, (i + 0.5) * length / count, 0.2);
            ribbon(Layer.UNDER, wide * 1.7F, DARK, alpha * 0.45F, false);
            ribbon(Layer.UNDER, wide * 0.8F, link.color, alpha * 0.65F, false);
            ribbon(Layer.THROUGH, wide * 0.8F, link.color, alpha * 0.65F * HIDDEN, false);
        }
    }

    /** Two thin strands around the beam. */
    private void twist(WireCurve curve, int color, float alpha) {
        path(curve, 0, curve.length(), 0.11);

        for (var side = -1; side <= 1; side += 2)
            for (var i = 1; i < n; i++) {
                float a = turn(i - 1, side, curve), b = turn(i, side, curve);
                piece(buffer(Layer.GLOW), i - 1, i, a - half[i - 1] * 0.3F, a + half[i - 1] * 0.3F, b - half[i] * 0.3F, b + half[i] * 0.3F, tone(Layer.GLOW, color, alpha * fade[i - 1]),
                        tone(Layer.GLOW, color, alpha * fade[i]), false);
            }
    }

    private float turn(int i, int side, WireCurve curve) {
        return side * (float) (Math.sin(run[i] * 5.2 - time * 7) * Math.sin(Math.PI * Mth.clamp(run[i] / curve.length(), 0, 1))) * (0.055F + half[i] * 0.9F);
    }

    /** A ring where it leaves and one where it arrives; while it works they go out from the first and into the last. */
    private void ports(Link link, float alpha) {
        var live = link.mood.live();
        var steady = alpha * (link.mood == Mood.WAITING ? 0.4F : 0.9F);

        for (var last : new boolean[] { false, true }) {
            var out = last ? link.curve.toOut : link.curve.fromOut;

            if (out.equals(Vec3.ZERO))
                continue;

            var strong = place(link.curve, last ? link.curve.length() : 0);
            ring(out, 0.12, 0.014, link.color, strong * steady);

            for (var i = 0; live && i < 2; i++) {
                var u = (time * 1.1 + i / 2.0) % 1;
                ring(out, last ? 0.32 - u * 0.2 : 0.12 + u * 0.2, 0.012, link.color, (float) (strong * alpha * (last ? u : 1 - u)));
            }

            if (last && live)
                glare(0.34, full(link.color), (float) (strong * alpha * (0.5 + 0.3 * Math.sin(time * 8))));
        }

        // Sparks off a full target.
        if (link.mood == Mood.FULL) {
            var out = link.curve.toOut;

            for (var i = 0; i < 6; i++) {
                var u = (time * 2 + i / 6.0) % 1;
                var angle = i * 2.4 + Math.floor(time * 2 + i / 6.0);
                var strong = place(link.curve, link.curve.length());
                var up = 0.08 + u * 0.3;
                shift(out.x * up + lx * Math.cos(angle) * u * 0.25, out.y * up + ly * Math.cos(angle) * u * 0.25 + uy * u * 0.05, out.z * up + lz * Math.cos(angle) * u * 0.25);
                glare(0.05 * (1 - u) + 0.015, WHITE, (float) (strong * alpha * (1 - u)));
            }
        }

        if (link.age < SHOT + FLASH) {
            var k = (link.age - SHOT) / FLASH;
            var strong = place(link.curve, link.curve.length()) * alpha;
            glare(0.25 + 0.6 * k, WHITE, (float) (strong * (1 - k)));

            if (!link.curve.toOut.equals(Vec3.ZERO))
                ring(link.curve.toOut, 0.15 + 0.6 * k, 0.03, link.color, (float) (strong * (1 - k)));
        }
    }

    private void arrow(WireCurve curve, int color, float alpha) {
        var length = curve.length();
        var size = token(curve, length) * 1.25;
        path(curve, Math.max(0, length - size * 1.7), length, size);
        fan(Layer.OVER, (float) (size * 1.3 / half[n - 1]), INK, alpha * 0.8F, true);
        fan(Layer.OVER, (float) (size * 0.8 / half[n - 1]), color, alpha, true);
    }

    /** How far from its end the sign of a stuck link is. */
    private static double end(Link link) {
        return Math.min(0.5, link.curve.length() * 0.25);
    }

    /** White signs: never the colour of a kind, and never faded. */
    private void marks(Link link) {
        var length = link.curve.length();

        switch (link.mood) {
            case FULL -> plate(link, length - end(link), true);
            case NO_CRAFT -> plate(link, end(link), true);
            case OFF -> {
                if (link.rich)
                    plate(link, length / 2, false);
            }
            case CRAFTING -> {
                var strong = place(link.curve, end(link)) * Math.max(link.alpha, 0.5F);
                var size = token(link.curve, end(link)) * 1.9;

                for (var half = 0; half < 2; half++)
                    for (var i = 0; i < 5; i++) {
                        double a = time * 3.3 + half * Math.PI + i * 0.4, b = a + 0.42;
                        arc(size * 1.25, size * 0.75, a, b, INK, strong * 0.8F);
                        arc(size * 1.12, size * 0.88, a, b, WHITE, strong);
                    }
            }
            default -> {
            }
        }
    }

    private void plate(Link link, double at, boolean problem) {
        var strong = place(link.curve, at) * (problem ? 1 : link.alpha);
        var size = token(link.curve, at) * (problem ? 1.7 : 1.3);

        for (var layer : new Layer[] { Layer.THROUGH, Layer.OVER }) {
            var a = layer == Layer.THROUGH ? strong * (problem ? 0.6F : HIDDEN) : strong;
            rect(layer, -size * 1.18, -size * 1.18, size * 1.18, size * 1.18, WHITE, a);
            rect(layer, -size, -size, size, size, INK, a);

            if (problem) {
                rect(layer, -size * 0.16, -size * 0.18, size * 0.16, size * 0.72, WHITE, a);
                rect(layer, -size * 0.16, -size * 0.7, size * 0.16, -size * 0.38, WHITE, a);
            } else {
                rect(layer, -size * 0.45, -size * 0.55, -size * 0.13, size * 0.55, WHITE, a);
                rect(layer, size * 0.13, -size * 0.55, size * 0.45, size * 0.55, WHITE, a);
            }
        }
    }

    private void picture(Link link, double at, float alpha, boolean still) {
        var strong = place(link.curve, at) * alpha;
        var size = (0.15 + far(link.curve, at) * 0.0065) * (link.loud ? 1.2 : 1) * (still ? 0.8 : 1);
        disc(Layer.OVER, size * 0.86, link.color, strong * (still ? 0.5F : 0.95F));
        disc(Layer.OVER, size * 0.76, INK, strong * 0.95F);
        disc(Layer.THROUGH, size * 0.7, link.color, strong * HIDDEN);
        var corners = link.cargo.corners();
        var buffer = buffer(Layer.PICTURES);
        var wide = size * 1.15;

        for (var i = 0; i < corners.length; i += 4) {
            float x = (float) (-corners[i] * wide), y = (float) (corners[i + 1] * wide);
            var color = link.cargo.colors()[i / 16];
            buffer.addVertex(pose, cx + lx * x + ux * y, cy + ly * x + uy * y, cz + lz * x + uz * y).setUv(corners[i + 2], corners[i + 3])
                    .setColor(FastColor.ARGB32.color((int) (Mth.clamp(strong * (still ? 0.6F : 1), 0, 1) * 255), color & 0xFFFFFF));
        }
    }

    // ---- blocks

    /** The twelve edges of a box, thick enough to be seen beside a node's own frame, and its sides tinted. */
    void frame(AABB box, int color, float alpha) {
        box(Layer.OVER, box, color, alpha, 0.16F, 1.8F);
        box(Layer.THROUGH, box, color, alpha * HIDDEN, 0.16F, 1.8F);
    }

    /** Something has arrived in it. */
    void pulse(AABB box, int color, float alpha) {
        box(Layer.GLOW, box.inflate(0.02), color, alpha, 0.5F, 2.2F);
        box(Layer.OVER, box.inflate(0.02), WHITE, alpha * 0.7F, 0, 1.2F);
    }

    private void box(Layer layer, AABB box, int color, float alpha, float sides, float wide) {
        var buffer = buffer(layer);
        var x = new float[8];
        var y = new float[8];
        var z = new float[8];

        for (var i = 0; i < 8; i++) {
            x[i] = (float) (((i & 1) == 0 ? box.minX : box.maxX) - eye.x);
            y[i] = (float) (((i & 2) == 0 ? box.minY : box.maxY) - eye.y);
            z[i] = (float) (((i & 4) == 0 ? box.minZ : box.maxZ) - eye.z);
        }

        if (sides > 0)
            for (var side : SIDES)
                for (var corner : side)
                    buffer.addVertex(pose, x[corner], y[corner], z[corner]).setUv(0.5F, 0.5F).setColor(tone(layer, color, alpha * sides));

        for (var i = 0; i < 8; i++)
            for (var bit = 1; bit < 8; bit <<= 1)
                if ((i & bit) == 0) {
                    n = 2;

                    for (var end = 0; end < 2; end++) {
                        var c = end == 0 ? i : i | bit;
                        px[end] = x[c];
                        py[end] = y[c];
                        pz[end] = z[c];
                        half[end] = half(c(x[c], y[c], z[c]));
                        fade[end] = 1;
                    }

                    across();
                    ribbon(layer, wide, color, alpha, false);
                }
    }

    private static final int[][] SIDES = { { 0, 1, 3, 2 }, { 4, 5, 7, 6 }, { 0, 1, 5, 4 }, { 2, 3, 7, 6 }, { 0, 2, 6, 4 }, { 1, 3, 7, 5 } };

    // ---- the piece of a curve at hand

    private static double c(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Half as wide as a line looks good there: not thinner than about a pixel far away. */
    private static float half(double far) {
        return (float) (0.016 + far * 0.0011);
    }

    private static float fade(double far) {
        return (float) Mth.clamp((GONE - far) / (GONE - FULL), 0, 1);
    }

    private double far(WireCurve curve, double at) {
        var i = curve.piece(at);
        return c(curve.x[i] - eye.x, curve.y[i] - eye.y, curve.z[i] - eye.z);
    }

    private double token(WireCurve curve, double at) {
        return 0.062 + far(curve, at) * 0.003;
    }

    private void point(WireCurve curve, double at) {
        var i = curve.piece(at);
        var t = Mth.clamp((at - curve.at[i]) / Math.max(1e-6, curve.at[i + 1] - curve.at[i]), 0, 1);
        point(Mth.lerp(t, curve.x[i], curve.x[i + 1]), Mth.lerp(t, curve.y[i], curve.y[i + 1]), Mth.lerp(t, curve.z[i], curve.z[i + 1]), at);
    }

    private void point(double x, double y, double z, double at) {
        if (n == POINTS)
            return;

        px[n] = (float) (x - eye.x);
        py[n] = (float) (y - eye.y);
        pz[n] = (float) (z - eye.z);
        run[n] = (float) at;
        var far = c(px[n], py[n], pz[n]);
        half[n] = half(far);
        fade[n++] = fade(far);
    }

    /** All of a curve, by its own points. */
    private void whole(WireCurve curve, int stride) {
        n = 0;

        for (var i = 0; i < curve.at.length - 1; i += stride)
            point(curve.x[i], curve.y[i], curve.z[i], curve.at[i]);

        point(curve.x[curve.at.length - 1], curve.y[curve.at.length - 1], curve.z[curve.at.length - 1], curve.length());
        across();
    }

    private void path(WireCurve curve, double from, double to, double step) {
        n = 0;
        var pieces = Mth.clamp((int) Math.ceil((to - from) / step), 1, POINTS - 1);

        for (var i = 0; i <= pieces; i++)
            point(curve, from + (to - from) * i / pieces);

        across();
    }

    private interface Aside {
        float at(int i);
    }

    /** Moves the points sideways, not at the two ends. */
    private void displace(Aside aside) {
        for (var i = 1; i < n - 1; i++) {
            var way = aside.at(i) * Math.min(1, Math.min(i, n - 1 - i) / 4F);
            px[i] += sx[i] * way;
            py[i] += sy[i] * way;
            pz[i] += sz[i] * way;
        }

        across();
    }

    /** The same hue with less white in it: light adds up to white soon enough. */
    private static int full(int color) {
        int r = FastColor.ARGB32.red(color), g = FastColor.ARGB32.green(color), b = FastColor.ARGB32.blue(color), low = Math.min(r, Math.min(g, b)) * 3 / 4;
        return FastColor.ARGB32.color(255, (r - low) * 255 / (255 - low), (g - low) * 255 / (255 - low), (b - low) * 255 / (255 - low));
    }

    private static float hash(long seed) {
        seed = (seed ^ seed >>> 31) * 0x7FB5D329728EA185L;
        seed = (seed ^ seed >>> 27) * 0x81DADEF4BC2DD44DL;
        return (seed >>> 40) / (float) (1 << 24);
    }

    /** For each point the way across the line as the camera sees it, longer in a corner so that the line keeps its width. */
    private void across() {
        for (var i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            float tx = px[b] - px[a], ty = py[b] - py[a], tz = pz[b] - pz[a];
            float x = ty * pz[i] - tz * py[i], y = tz * px[i] - tx * pz[i], z = tx * py[i] - ty * px[i];
            var length = (float) Math.sqrt(x * x + y * y + z * z);

            // Straight at the camera there is none.
            if (length < 1e-6F) {
                sx[i] = i == 0 ? lx : sx[i - 1];
                sy[i] = i == 0 ? ly : sy[i - 1];
                sz[i] = i == 0 ? lz : sz[i - 1];
                continue;
            }

            var grow = 1F;

            if (i > 0 && i < n - 1) {
                float ox = px[i] - px[a], oy = py[i] - py[a], oz = pz[i] - pz[a];
                var both = (float) Math.sqrt((ox * ox + oy * oy + oz * oz) * (tx * tx + ty * ty + tz * tz));
                grow = both < 1e-6F ? 1 : 1 / Math.max(0.5F, (ox * tx + oy * ty + oz * tz) / both);
            }

            sx[i] = x / length * grow;
            sy[i] = y / length * grow;
            sz[i] = z / length * grow;
        }
    }

    private static int argb(int color, float alpha) {
        return FastColor.ARGB32.color((int) (Mth.clamp(alpha, 0, 1) * 255), color & 0xFFFFFF);
    }

    private int tone(Layer layer, int color, float alpha) {
        if (layer != Layer.GLOW)
            return argb(color, alpha);

        alpha = Mth.clamp(alpha, 0, 1) * share;
        return FastColor.ARGB32.color(255, (int) (FastColor.ARGB32.red(color) * alpha), (int) (FastColor.ARGB32.green(color) * alpha), (int) (FastColor.ARGB32.blue(color) * alpha));
    }

    /** @param v across the light, 0.5 for its middle. Layers without a texture leave it out by themselves. */
    private void vertex(BufferBuilder buffer, int i, float aside, int color, float v) {
        buffer.addVertex(pose, px[i] + sx[i] * aside, py[i] + sy[i] * aside, pz[i] + sz[i] * aside).setUv(0.5F, v).setColor(color);
    }

    private void piece(BufferBuilder buffer, int a, int b, float a0, float a1, float b0, float b1, int ca, int cb, boolean soft) {
        vertex(buffer, a, a0, ca, soft ? 0 : 0.5F);
        vertex(buffer, a, a1, ca, soft ? 1 : 0.5F);
        vertex(buffer, b, b1, cb, soft ? 1 : 0.5F);
        vertex(buffer, b, b0, cb, soft ? 0 : 0.5F);
    }

    /** @param tail narrow and faint at its beginning */
    private void ribbon(Layer layer, float wide, int color, float alpha, boolean tail) {
        if (alpha <= 0.004F)
            return;

        var buffer = buffer(layer);

        for (var i = 1; i < n; i++) {
            float ta = tail ? (i - 1F) / (n - 1) : 1, tb = tail ? (float) i / (n - 1) : 1;
            float a = half[i - 1] * wide * ta, b = half[i] * wide * tb;
            piece(buffer, i - 1, i, -a, a, -b, b, tone(layer, color, alpha * fade[i - 1] * ta), tone(layer, color, alpha * fade[i] * tb), false);
        }
    }

    /** Light around the line: bright in its middle, nothing at its edges. */
    private void halo(float wide, int color, float alpha) {
        soft(wide, color, alpha, false);
    }

    /** The same for the tail of a comet. */
    private void fan(Layer layer, float wide, int color, float alpha) {
        soft(wide, color, alpha, true);
    }

    /** Wide at its beginning, a tip at its end. */
    private void fan(Layer layer, float wide, int color, float alpha, boolean head) {
        var buffer = buffer(layer);
        int last = n - 1, c = argb(color, alpha * fade[last]);
        vertex(buffer, 0, -half[0] * wide, c, 0.5F);
        vertex(buffer, 0, half[0] * wide, c, 0.5F);
        vertex(buffer, last, 0, c, 0.5F);
        vertex(buffer, last, 0, c, 0.5F);
    }

    private void soft(float wide, int color, float alpha, boolean tail) {
        if (alpha <= 0.004F)
            return;

        var buffer = buffer(Layer.GLOW);

        for (var i = 1; i < n; i++) {
            float ta = tail ? (i - 1F) / (n - 1) : 1, tb = tail ? (float) i / (n - 1) : 1;
            float a = half[i - 1] * wide * ta, b = half[i] * wide * tb;
            piece(buffer, i - 1, i, -a, a, -b, b, tone(Layer.GLOW, color, alpha * fade[i - 1] * ta), tone(Layer.GLOW, color, alpha * fade[i] * tb), true);
        }
    }

    // ---- shapes around one point

    private float cx, cy, cz;

    /** Goes there. Returns how much is left of a colour at that distance. */
    private float place(WireCurve curve, double at) {
        n = 0;
        point(curve, at);
        cx = px[0];
        cy = py[0];
        cz = pz[0];
        return fade[0];
    }

    private void shift(double x, double y, double z) {
        cx += (float) x;
        cy += (float) y;
        cz += (float) z;
    }

    /** That far to the right and up from the point, on the screen. */
    private void corner(BufferBuilder buffer, double right, double up, int color) {
        float r = (float) -right, u = (float) up;
        buffer.addVertex(pose, cx + lx * r + ux * u, cy + ly * r + uy * u, cz + lz * r + uz * u).setColor(color);
    }

    private void rect(Layer layer, double x0, double y0, double x1, double y1, int color, float alpha) {
        var buffer = buffer(layer);
        var c = argb(color, alpha);
        corner(buffer, x0, y0, c);
        corner(buffer, x1, y0, c);
        corner(buffer, x1, y1, c);
        corner(buffer, x0, y1, c);
    }

    private static final float[] COS = new float[13], SIN = new float[13];

    static {
        for (var i = 0; i < 13; i++) {
            COS[i] = (float) Math.cos(i * Math.PI / 6);
            SIN[i] = (float) Math.sin(i * Math.PI / 6);
        }
    }

    private void disc(Layer layer, double size, int color, float alpha) {
        var buffer = buffer(layer);
        var c = argb(color, alpha);

        for (var i = 0; i < 12; i += 2) {
            corner(buffer, 0, 0, c);

            for (var k = i; k <= i + 2; k++)
                corner(buffer, COS[k] * size, SIN[k] * size, c);
        }
    }

    /** A soft light. */
    private void glare(double size, int color, float alpha) {
        var buffer = buffer(Layer.GLOW);
        var c = tone(Layer.GLOW, color, alpha);

        for (var i = 0; i < 4; i++) {
            int u = i == 1 || i == 2 ? 1 : 0, v = i / 2;
            float x = (float) ((1 - u * 2) * size), y = (float) ((v * 2 - 1) * size);
            buffer.addVertex(pose, cx + lx * x + ux * y, cy + ly * x + uy * y, cz + lz * x + uz * y).setUv(u, v).setColor(c);
        }
    }

    private void arc(double outer, double inner, double from, double to, int color, float alpha) {
        var buffer = buffer(Layer.OVER);
        var c = argb(color, alpha);
        corner(buffer, Math.cos(from) * inner, Math.sin(from) * inner, c);
        corner(buffer, Math.cos(from) * outer, Math.sin(from) * outer, c);
        corner(buffer, Math.cos(to) * outer, Math.sin(to) * outer, c);
        corner(buffer, Math.cos(to) * inner, Math.sin(to) * inner, c);
    }

    /** Lies on the side of a block. */
    private void ring(Vec3 out, double radius, double thick, int color, float alpha) {
        var buffer = buffer(Layer.GLOW);
        var c = tone(Layer.GLOW, color, alpha);
        // A block's side always lies along two axes.
        float ax = out.x != 0 ? 0 : 1, ay = out.x != 0 ? 1 : 0, by = out.z != 0 ? 1 : 0, bz = out.z != 0 ? 0 : 1;

        for (var i = 0; i < 12; i++)
            for (var corner = 0; corner < 4; corner++) {
                var k = corner == 0 || corner == 1 ? i : i + 1;
                var r = (float) (corner == 0 || corner == 3 ? radius - thick : radius + thick);
                buffer.addVertex(pose, cx + ax * COS[k] * r, cy + (ay * COS[k] + by * SIN[k]) * r, cz + bz * SIN[k] * r).setUv(0.5F, 0.5F).setColor(c);
            }
    }

    /** One for each kind, so that colour is not all that tells them apart. Pieces of four corners each: right, up. */
    private static final float[][][] SHAPES = {
            { { -0.8F, -0.8F, 0.8F, -0.8F, 0.8F, 0.8F, -0.8F, 0.8F } },
            { { 0, 1.35F, 0.72F, -0.1F, 0, -0.35F, -0.72F, -0.1F }, { -0.72F, -0.1F, 0.72F, -0.1F, 0.6F, -0.75F, -0.6F, -0.75F }, { -0.6F, -0.75F, 0.6F, -0.75F, 0.25F, -1.05F, -0.25F, -1.05F } },
            { { 0.3F, 1.4F, -0.85F, -0.2F, -0.05F, -0.2F, 0.05F, 0.3F }, { -0.05F, -0.2F, -0.3F, -1.4F, 0.85F, 0.3F, 0.05F, 0.3F } },
            { { 0, 1.1F, -1, -0.8F, 1, -0.8F, 1, -0.8F } },
            { { 0, 1.35F, -0.78F, 0, 0, -1.35F, 0.78F, 0 } },
            { { -0.35F, -1.1F, 0.35F, -1.1F, 0.35F, 1.1F, -0.35F, 1.1F }, { -1.1F, -0.35F, -0.35F, -0.35F, -0.35F, 0.35F, -1.1F, 0.35F }, { 0.35F, -0.35F, 1.1F, -0.35F, 1.1F, 0.35F, 0.35F, 0.35F } } };

    private void shape(Kind kind, double size, int color, float alpha, boolean hollow) {
        shape(kind, size, 1.55, INK, alpha * 0.85F);
        shape(kind, size, 1.2, color, alpha);
        shape(kind, size, hollow ? 0.72 : 0.78, hollow ? INK : WHITE, alpha);
    }

    /** Grown outwards by the same everywhere rather than scaled, or the thin arms of a cross would keep a thin edge. */
    private void shape(Kind kind, double size, double grow, int color, float alpha) {
        var buffer = buffer(Layer.OVER);
        var c = argb(color, alpha);
        var more = (float) Math.max(0, grow - 1);
        size *= Math.min(1, grow);

        for (var part : SHAPES[kind.ordinal()]) {
            float mx = (part[0] + part[2] + part[4] + part[6]) / 4, my = (part[1] + part[3] + part[5] + part[7]) / 4;

            for (var i = 0; i < 8; i += 2)
                corner(buffer, (part[i] + Math.signum(part[i] - mx) * more * 0.8F) * size, (part[i + 1] + Math.signum(part[i + 1] - my) * more * 0.8F) * size, c);
        }
    }
}
