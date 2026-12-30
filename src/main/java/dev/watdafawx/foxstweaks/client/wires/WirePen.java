package dev.watdafawx.foxstweaks.client.wires;

import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;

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
 * Draws the links in the world: flat shapes that face the camera, in a few draws, however many there are. The bloom of a
 * shader pack is not needed for the glow and not relied on.
 *
 * <p>Soft edges come from a texture and never from corners of different strength: Complementary, and others, give a whole face the colour
 * of one of its corners. For the same reason light is dimmed in its colour and not in its alpha, which packs cut off when it is low.
 *
 * <p>The line itself stays on the graphics card ({@link #build}). A flat line that faces the camera changes only when the camera has moved, and little
 * when it moved little, so it is made anew when that would show. How much it stands back, its beat and its flicker are one factor for the whole line and
 * go in as the tint of a draw. What runs along it is new in every frame. No objects are made while drawing.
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
    /** So many lines a frame are made anew only because the camera has moved. The others wait for the next frame. */
    private static final int FRESH = 24;
    /** From there the corners are counted anew: their numbers have too few digits far away. */
    private static final double FAR = 256;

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

    /** One link to draw. It lives as long as the link, with what the graphics card has of it. */
    static final class Link {
        final WireCurve curve;
        /** Only planned: never the same for two frames. */
        final boolean planned;
        final int seed;
        Kind kind;
        int color;
        Mood mood;
        /** How much it stands back, 1 for not at all. What is stuck keeps its mark in full. */
        float alpha;
        /** Loud: it is what the player looks at. Rich: worth the small things, strands, rings, pictures. Motion: each kind moves in its own way. */
        boolean loud, rich, motion, glow;
        /** Dots that run together, one more for each speed level. */
        int train = 1;
        /** Rides along instead of the dots, or null. */
        WireCargo.@Nullable Picture cargo;
        /** Seconds since it was made. */
        double age = 1000;
        /** How much of its light it gives, less where several meet: light adds up to white, and then no colour is left to read. */
        float share = 1;

        // What is on the shelves, and what it was made for.
        private int plainAge, softAge, plainAt = -1, plainRoom, softAt = -1, softRoom, base, flick, through, halo, shine, look;
        private double eyeX, eyeY, eyeZ;
        private float slack, sharing, trimmed;

        Link(WireCurve curve, Kind kind, int color, int seed, boolean planned) {
            this.curve = curve;
            this.kind = kind;
            this.color = color;
            this.seed = seed;
            this.planned = planned;
        }
    }

    /** How long a new link takes to reach its end, and the flash there. */
    static final double SHOT = 0.35, FLASH = 0.45;

    // ---- this frame

    private final Matrix4f view = new Matrix4f();
    private Vec3 eye = Vec3.ZERO;
    private @Nullable Vec3 origin;
    private double time;
    /** The camera as seen from the origin; up and to the left of it; how many pixels wide something is that is as wide as it is far away. */
    private float ox, oy, oz, ux, uy, uz, lx, ly, lz, pixels;
    private boolean glow;
    private int fresh;
    /** What the camera sees, from where it is. */
    private final FrustumIntersection sight = new FrustumIntersection();
    private final Matrix4f around = new Matrix4f();

    /** New in every frame. */
    private final WireInk through = new WireInk(false), under = new WireInk(false), over = new WireInk(false), light = new WireInk(true), pictures = new WireInk(true);
    private final WireBuffers.Stream plain = new WireBuffers.Stream(false, through, under, over), soft = new WireBuffers.Stream(true, light, pictures);

    /** The parts of one line that stand still. */
    private final WireInk lineBase = new WireInk(false), lineFlick = new WireInk(false), lineThrough = new WireInk(false), lineHalo = new WireInk(true), lineShine = new WireInk(true);
    private final WireBuffers.Shelf plainShelf = new WireBuffers.Shelf(false, 1 << 17), softShelf = new WireBuffers.Shelf(true, 1 << 16);

    /** How far lines stand back, the loudest last, on top. */
    private static final int LEVELS = 4, PHASES = 8;
    /** What needs the player never stands back further. */
    static final float STUCK = 0.7F;
    private final float[] levels = new float[LEVELS];
    private final WireBuffers.Pick[] bases = picks(LEVELS), throughs = picks(LEVELS), flicks = picks(LEVELS * PHASES), steady = picks(LEVELS), beats = picks(LEVELS * PHASES), flashes = picks(LEVELS * PHASES);

    private static WireBuffers.Pick[] picks(int count) {
        var all = new WireBuffers.Pick[count];
        java.util.Arrays.setAll(all, i -> new WireBuffers.Pick());
        return all;
    }

    // The piece of a curve that is being drawn, seen from the camera: points, the way across each, half a line's width and the fading there.
    private static final float[] px = new float[POINTS], py = new float[POINTS], pz = new float[POINTS], sx = new float[POINTS], sy = new float[POINTS], sz = new float[POINTS],
            half = new float[POINTS], fade = new float[POINTS], run = new float[POINTS];
    private int n;
    private float share = 1;
    /** How near the camera comes to the straight lines along the pieces at hand: the nearer, the sooner a step turns them. */
    private float beside;

    /** Before {@link #sees} is asked. */
    void look(Matrix4f pose, Matrix4f projection, Vec3 eye) {
        this.eye = eye;
        sight.set(around.set(projection).mul(RenderSystem.getModelViewMatrix()).mul(pose), false);
    }

    /** Whether something that big can be on the screen. */
    boolean sees(float x, float y, float z, float size) {
        return sight.testSphere((float) (x - eye.x), (float) (y - eye.y), (float) (z - eye.z), size);
    }

    /** @param quiet how much the lines stand back that the player does not look at, and {@code usual} while they look at none */
    void begin(Matrix4f pose, Matrix4f projection, Camera camera, double time, boolean glow, float quiet, float usual) {
        this.time = time;
        this.glow = glow;
        eye = camera.getPosition();

        if (origin == null || origin.distanceToSqr(eye) > FAR * FAR) {
            origin = Vec3.atLowerCornerOf(camera.getBlockPosition());
            plainShelf.clear();
            softShelf.clear();
        }

        ox = (float) (eye.x - origin.x);
        oy = (float) (eye.y - origin.y);
        oz = (float) (eye.z - origin.z);
        view.set(RenderSystem.getModelViewMatrix()).mul(pose).translate(-ox, -oy, -oz);
        pixels = projection.m11() * net.minecraft.client.Minecraft.getInstance().getWindow().getHeight() / 2;
        ux = camera.getUpVector().x;
        uy = camera.getUpVector().y;
        uz = camera.getUpVector().z;
        lx = camera.getLeftVector().x;
        ly = camera.getLeftVector().y;
        lz = camera.getLeftVector().z;

        for (var i = 0; i < ROUND.length; i++) {
            RX[i] = -lx * ROUND[i][0] + ux * ROUND[i][1];
            RY[i] = -ly * ROUND[i][0] + uy * ROUND[i][1];
            RZ[i] = -lz * ROUND[i][0] + uz * ROUND[i][1];
        }

        levels[0] = quiet;
        levels[1] = usual;
        levels[2] = STUCK;
        levels[3] = 1;
        fresh = FRESH;

        for (var ink : new WireInk[] { through, under, over, light, pictures })
            ink.clear();

        for (var all : new WireBuffers.Pick[][] { bases, throughs, flicks, steady, beats, flashes })
            for (var pick : all)
                pick.clear();
    }

    /** For the light with its colour {@code strong}: how far from its middle it can still be told from nothing, 1 for its rim. Every pixel of it goes through the whole shader pack. */
    private static float reach(float strong) {
        return strong <= LEAST ? 0 : 1 - (float) Math.pow(LEAST / strong, 1 / 1.4);
    }

    private static final float LEAST = 1 / 512F;

    private int level(Link link) {
        return link.alpha >= 1 ? 3 : link.alpha == levels[1] ? 1 : link.alpha == levels[0] ? 0 : 2;
    }

    /** Whether the line itself is another one in every frame. */
    private static boolean restless(Link link) {
        return link.planned || link.age < SHOT || link.motion && link.rich && link.mood.live() && (link.kind == Kind.ENERGY || link.kind == Kind.FLUID);
    }

    /**
     * Makes sure that the graphics card has the line as it looks now, or nearly so: asked for all that will be drawn, the most important first, before any
     * is drawn.
     *
     * @return false when the shelves were full: all have to be asked for once more
     */
    boolean ready(Link link) {
        if (restless(link))
            return true;

        var look = (((link.color * 31 + link.mood.ordinal()) * 31 + link.kind.ordinal()) << 3) + (link.loud ? 4 : 0) + (link.rich ? 2 : 0) + (link.glow ? 1 : 0);
        var there = link.plainAge == plainShelf.age && link.softAge == softShelf.age && link.look == look;

        if (there) {
            double x = eye.x - link.eyeX, y = eye.y - link.eyeY, z = eye.z - link.eyeZ;

            if (x * x + y * y + z * z < link.slack * link.slack && Math.abs(link.share - link.sharing) <= 0.06F * link.sharing && link.alpha <= link.trimmed || fresh-- <= 0)
                return true;
        }

        if (link.plainAge != plainShelf.age)
            link.plainAt = -1;

        if (link.softAge != softShelf.age)
            link.softAt = -1;

        build(link);
        link.look = look;
        link.eyeX = eye.x;
        link.eyeY = eye.y;
        link.eyeZ = eye.z;
        link.slack = Mth.clamp(beside * 0.2F, 0.04F, 0.5F);
        link.sharing = link.share;
        link.trimmed = link.alpha;
        link.base = lineBase.count;
        link.flick = lineFlick.count;
        link.through = lineThrough.count;
        link.halo = lineHalo.count;
        link.shine = lineShine.count;
        // One piece of the shelf for all of them.
        lineBase.append(lineFlick);
        lineBase.append(lineThrough);
        lineHalo.append(lineShine);

        if (lineBase.count > 0) {
            var at = plainShelf.put(lineBase, link.plainAt, link.plainRoom);

            if (at < 0)
                return false;

            if (at != link.plainAt)
                link.plainRoom = lineBase.count;

            link.plainAt = at;
        }

        if (lineHalo.count > 0) {
            var at = softShelf.put(lineHalo, link.softAt, link.softRoom);

            if (at < 0)
                return false;

            if (at != link.softAt)
                link.softRoom = lineHalo.count;

            link.softAt = at;
        }

        link.plainAge = plainShelf.age;
        link.softAge = softShelf.age;
        return true;
    }

    /** The line at full strength: the rest is done by the tint. */
    private void build(Link link) {
        lineBase.clear();
        lineFlick.clear();
        lineThrough.clear();
        lineHalo.clear();
        lineShine.clear();
        share = link.share;
        beside = Float.MAX_VALUE;

        if (link.glow && link.mood == Mood.OFF) {
            dashes(link, link.loud ? 1.25F : 1, 1, lineBase, lineThrough);
        } else {
            whole(link.curve, link.rich ? 1 : 2);

            if (link.glow)
                beam(link, 1, 1, 1, lineBase, link.mood.stuck() ? lineFlick : lineBase, lineThrough, lineHalo, lineShine);
            else
                line(link, 1, lineBase, lineThrough);
        }

        share = 1;
    }

    /** Takes the line from the shelves. */
    private void take(Link link) {
        int level = level(link), phase = level * PHASES + (link.seed & PHASES - 1);
        bases[level].add(link.plainAt, link.base);
        flicks[phase].add(link.plainAt + link.base, link.flick);
        throughs[level].add(link.plainAt + link.base + link.flick, link.through);

        if (link.mood.stuck()) {
            flashes[phase].add(link.softAt, link.halo + link.shine);
        } else {
            (link.mood.live() ? beats[phase] : steady[level]).add(link.softAt, link.halo);
            steady[level].add(link.softAt + link.halo, link.shine);
        }
    }

    private float flicker(int seed) {
        return (float) (0.55 + 0.45 * Math.abs(Math.sin(time * 11 + seed) * Math.sin(time * 4.3 + seed)));
    }

    private float beat(int seed) {
        return (float) (1 + 0.12 * Math.sin(time * 5.5 + seed));
    }

    /** Puts all of it on the screen. */
    void finish() {
        plain.send();
        soft.send();
        RenderSystem.enableBlend();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        // Seen through blocks, then the edges and lines.
        RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var shader = WireBuffers.use(view);
        level(shader, plainShelf, throughs, false);
        WireBuffers.tint(shader, 1, 1);
        plain.draw(0);
        RenderSystem.enableDepthTest();
        level(shader, plainShelf, bases, false);

        for (var i = 0; i < flicks.length; i++)
            if (!flicks[i].isEmpty()) {
                WireBuffers.tint(shader, 1, levels[i / PHASES] * flicker(i % PHASES));
                plainShelf.draw(flicks[i]);
            }

        WireBuffers.tint(shader, 1, 1);
        plain.draw(1);
        WireBuffers.done(shader);

        if (glow || light.count > 0) {
            RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE, SourceFactor.ZERO, DestFactor.ONE);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, light());
            shader = WireBuffers.use(view);
            level(shader, softShelf, steady, true);

            for (var i = 0; i < beats.length; i++) {
                if (!beats[i].isEmpty()) {
                    WireBuffers.tint(shader, levels[i / PHASES] * beat(i % PHASES), 1);
                    softShelf.draw(beats[i]);
                }

                if (!flashes[i].isEmpty()) {
                    WireBuffers.tint(shader, levels[i / PHASES] * flicker(i % PHASES), 1);
                    softShelf.draw(flashes[i]);
                }
            }

            WireBuffers.tint(shader, 1, 1);
            soft.draw(0);
            WireBuffers.done(shader);
        }

        RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);

        if (over.count > 0) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            shader = WireBuffers.use(view);
            plain.draw(2);
            WireBuffers.done(shader);
        }

        if (pictures.count > 0) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
            shader = WireBuffers.use(view);
            soft.draw(1);
            WireBuffers.done(shader);
        }

        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(0);
        GlStateManager._glBindBuffer(org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER, 0);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private void level(ShaderInstance shader, WireBuffers.Shelf shelf, WireBuffers.Pick[] picks, boolean light) {
        for (var i = 0; i < LEVELS; i++)
            if (!picks[i].isEmpty()) {
                WireBuffers.tint(shader, light ? levels[i] : 1, light ? 1 : levels[i]);
                shelf.draw(picks[i]);
            }
    }

    /** Gives back what it has on the graphics card. It can be used again. */
    void free() {
        for (var store : new WireBuffers.Shelf[] { plainShelf, softShelf })
            store.free();

        plain.free();
        soft.free();
        origin = null;
    }

    private static @Nullable DynamicTexture lamp;

    /** A round light, white in its middle and black at its rim. */
    private static int light() {
        if (lamp == null) {
            var size = 64;
            var image = new NativeImage(size, size, false);

            for (var x = 0; x < size; x++)
                for (var y = 0; y < size; y++) {
                    var away = Math.min(1, Math.hypot(x - (size - 1) / 2.0, y - (size - 1) / 2.0) / (size / 2.0 - 1));
                    var grey = (int) Math.round(255 * Math.pow(1 - away, 1.4));
                    image.setPixelRGBA(x, y, 0xFF000000 | grey << 16 | grey << 8 | grey);
                }

            lamp = new DynamicTexture(image);
            lamp.setFilter(true, false);
        }

        return lamp.getId();
    }

    // ---- a link, today's look

    void classic(Link link) {
        var curve = link.curve;
        var length = curve.length();
        var shown = grown(link, length);
        var thick = link.loud ? 1.4F : 1;
        var live = flows(link);
        var alpha = link.alpha * (live ? 1 : 0.45F);

        if (restless(link)) {
            body(link, 0, shown);
            line(link, link.alpha, under, through);
        } else {
            take(link);
        }

        if (shown < length)
            return;

        var bright = FastColor.ARGB32.lerp(0.55F, link.color, 0xFFFFFFFF);
        var count = Math.max(1, (int) Math.round(length / 1.6));
        var gap = length / count;
        // Stopped links keep their dots, but they stand.
        var start = live ? stepped(link, time * SPEED) % gap : gap / 2;

        for (var i = 0; i < count; i++) {
            var at = start + i * gap;

            if (!seen(curve, at))
                continue;

            var far = far(curve, at);
            var size = (0.05 + far * 0.0022) * (0.75 + 0.25 * thick);

            // The tail points back, so the direction shows in a still picture too.
            path(curve, Math.max(0, at - 0.55), at, far < 12 ? 0.14 : 0.28);
            ribbon(under, (float) (size / half[n - 1]), bright, alpha * 0.8F, true);

            if (link.cargo != null && link.rich) {
                picture(link, at, alpha, false);
                continue;
            }

            // One more dot for each level, smaller towards the end.
            for (var k = Math.min(link.train - 1, (int) (at / NEXT)); k >= 0; k--) {
                var strong = place(curve, at - k * NEXT) * alpha;
                disc(over, size * (1 - 0.07 * k) * 1.35, INK, strong * 0.6F);
                disc(over, size * (1 - 0.07 * k), bright, strong);
                disc(through, size * (1 - 0.07 * k), bright, strong * HIDDEN);
            }
        }
    }

    private static boolean flows(Link link) {
        return link.mood != Mood.OFF && (link.kind.moves() || link.mood == Mood.MOVING);
    }

    private void line(Link link, float alpha, WireInk under, WireInk through) {
        var thick = link.loud ? 1.4F : 1;
        alpha *= flows(link) ? 1 : 0.45F;
        ribbon(under, thick * 2, INK, alpha * 0.45F, false);
        ribbon(under, thick, link.color, alpha * 0.75F, false);
        ribbon(through, thick, link.color, alpha * 0.75F * HIDDEN, false);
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
        var flick = mood.stuck() ? flicker(link.seed) : 1;

        if (restless(link)) {
            if (mood == Mood.OFF) {
                dashes(link, wide, alpha, under, through);
            } else {
                body(link, 0, shown);
                beam(link, alpha, flick, mood.live() ? beat(link.seed) : 1, under, under, through, light, light);
            }
        } else {
            take(link);
        }

        if (mood.live() && link.rich && shown == length)
            twist(curve, color, alpha * 0.8F);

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

    /** The line itself: dark edges, its colour, the light around it. */
    private void beam(Link link, float alpha, float flick, float beat, WireInk edge, WireInk core, WireInk through, WireInk halo, WireInk shine) {
        var waits = link.mood == Mood.WAITING;
        var wide = (link.mood.live() ? 1.15F : waits ? 0.6F : 0.8F) * (link.loud ? 1.25F : 1);
        ribbon(edge, wide * 2.1F, DARK, alpha * 0.5F, false);
        ribbon(core, wide, link.color, alpha * (waits ? 0.55F : 0.9F) * flick, false);
        ribbon(through, wide, link.color, alpha * HIDDEN, false);
        // Where many cross, their light adds up.
        var strong = (link.rich ? 1 : 0.3F) * (waits ? 0.22F : 0.55F * flick * beat);
        soft(halo, wide * (waits ? 5 : 8), full(link.color), alpha * strong, false, 1.12F * link.alpha * strong);

        if (!waits)
            ribbon(shine, wide * 0.3F, WHITE, alpha * 0.4F * flick, false);
    }

    /** The whole line up to there, or as far as a new one has come. */
    private void body(Link link, double from, double to) {
        var motion = link.motion && link.mood.live() && link.rich;

        if (motion && link.kind == Kind.ENERGY) {
            path(link.curve, from, to, 0.13);
            // Jumps ten times a second.
            var turn = (long) (time * 11);

            for (var i = 1; i < n - 1; i++)
                displace(i, (hash(i + link.seed * 31L + turn * 7919) - 0.5F) * 0.16F);

            across();
        } else if (motion && link.kind == Kind.FLUID) {
            path(link.curve, from, to, 0.1);

            for (var i = 1; i < n - 1; i++)
                displace(i, (float) Math.sin(run[i] * 6 - time * 6) * 0.05F);

            across();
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

    /**
     * A soul wire runs as the surges of Industrial Foregoing Souls look: short teal bars that travel and flicker, one in a train for each surge it
     * works as. The wisps of their pipes are real particles, see {@link WireLines}.
     */
    private void bars(Link link, float wide, float alpha) {
        var length = link.curve.length();
        var count = Math.max(1, (int) Math.round(length / 1.6));
        var gap = length / count;
        var start = time * SPEED % gap;
        var turn = (long) (time * 5);

        for (var i = 0; i < count; i++)
            for (var k = 0; k < link.train; k++) {
                var at = start + i * gap - k * 0.17;

                if (at < 0.12 || !seen(link.curve, at))
                    continue;

                var lit = hash(link.seed * 31L + i * 97 + k * 13 + turn * 7919);
                var color = lit > 0.6F ? 0xFF8CF6FF : lit > 0.3F ? 0xFF29DFEB : 0xFF0FA3A8;
                var strong = place(link.curve, at) * alpha;
                path(link.curve, at - 0.11, at, 0.11);
                ribbon(over, wide * 2.3F, color, alpha * 0.95F, false);
                ribbon(through, wide * 2.3F, color, alpha * HIDDEN, false);

                if (link.rich)
                    glare(token(link.curve, at) * 2.6, full(color), strong * 0.3F);
            }
    }

    private void comets(Link link, float wide, float alpha) {
        if (link.kind == Kind.SOUL) {
            bars(link, wide, alpha);
            return;
        }

        var length = link.curve.length();
        var count = Math.max(1, (int) Math.round(length / (link.rich ? 2.2 : 3.5)));
        var gap = length / count;
        var start = stepped(link, time * SPEED) % gap;

        for (var i = 0; i < count; i++) {
            var at = start + i * gap;

            if (!seen(link.curve, at))
                continue;

            path(link.curve, Math.max(0, at - (link.rich ? 0.9 : 0.6)), at, !link.rich ? 0.3 : far(link.curve, at) < 10 ? 0.12 : 0.225);
            var size = token(link.curve, at);
            soft(light, (float) (size * 2.4 / half[n - 1]), full(link.color), alpha * (link.rich ? 0.75F : 0.25F), true);
            var strong = place(link.curve, at) * alpha;
            glare(size * 4.5, full(link.color), strong * (link.rich ? 0.65F : 0.2F));

            if (link.cargo != null && link.rich) {
                picture(link, at, alpha, false);
            } else {
                shape(link.kind, size, link.color, strong, false);
                disc(through, size * 0.8, link.color, strong * HIDDEN);
            }

            if (link.rich)
                for (var k = 1; k < link.train && at - size - k * NEXT > 0; k++) {
                    var faint = place(link.curve, at - size - k * NEXT) * alpha;
                    disc(over, size * 0.42, INK, faint * 0.6F);
                    disc(over, size * 0.3, WHITE, faint);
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

            if (!seen(link.curve, at))
                continue;

            if (link.cargo != null)
                picture(link, at, alpha, true);
            else
                shape(link.kind, token(link.curve, at) * 0.8, link.color, place(link.curve, at) * alpha, true);
        }
    }

    private void dashes(Link link, float wide, float alpha, WireInk under, WireInk through) {
        var length = link.curve.length();
        var count = Math.max(2, (int) Math.round(length / (link.rich ? 0.36 : 0.8)));

        for (var i = 0; i < count; i++) {
            path(link.curve, i * length / count, (i + 0.5) * length / count, 0.2);
            ribbon(under, wide * 1.7F, DARK, alpha * 0.45F, false);
            ribbon(under, wide * 0.8F, link.color, alpha * 0.65F, false);
            ribbon(through, wide * 0.8F, link.color, alpha * 0.65F * HIDDEN, false);
        }
    }

    /** Two thin strands around the beam. */
    private void twist(WireCurve curve, int color, float alpha) {
        path(curve, 0, curve.length(), far(curve, curve.length() / 2) < 10 ? 0.11 : 0.2);
        light.room((n - 1) * 8);
        var length = (float) curve.length();
        float before = 0, wideBefore = half[0] * 0.3F;
        var toneBefore = tone(color, alpha * fade[0]);

        for (var i = 1; i < n; i++) {
            var turn = Mth.sin((float) ((run[i] * 5.2 - time * 7) % Mth.TWO_PI)) * Mth.sin(Mth.PI * Math.min(1, run[i] / length)) * (0.055F + half[i] * 0.9F);
            var wide = half[i] * 0.3F;
            var tone = tone(color, alpha * fade[i]);
            piece(light, i - 1, i, before - wideBefore, before + wideBefore, turn - wide, turn + wide, toneBefore, tone, 0);
            piece(light, i - 1, i, -before - wideBefore, -before + wideBefore, -turn - wide, -turn + wide, toneBefore, tone, 0);
            before = turn;
            wideBefore = wide;
            toneBefore = tone;
        }
    }

    /** A ring where it leaves and one where it arrives; while it works they go out from the first and into the last. */
    private void ports(Link link, float alpha) {
        var live = link.mood.live();
        var steady = alpha * (link.mood == Mood.WAITING ? 0.4F : 0.9F);

        for (var end = 0; end < 2; end++) {
            var last = end == 1;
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
        head((float) (size * 1.3 / half[n - 1]), INK, alpha * 0.8F);
        head((float) (size * 0.8 / half[n - 1]), color, alpha);
    }

    /** How far from its end the sign of a stuck link is. */
    private static double end(Link link) {
        return Math.min(0.5, link.curve.length() * 0.25);
    }

    /** A dark aperture and two travelling arcs, batched with the ordinary tokens. */
    void portal(Link link, boolean sends) {
        var alpha = place(link.curve, sends ? link.curve.length() : 0) * link.alpha;
        if (alpha <= 0)
            return;

        disc(over, 0.235, INK, alpha);
        disc(over, 0.202, link.color, alpha);
        disc(over, 0.166, DARK, alpha);
        if (link.rich) {
            double turn = link.mood == Mood.MOVING ? time * (sends ? 2 : -2) : 0;
            for (int i = 0; i < 8; i++) {
                double a = turn + (i / 4) * Math.PI + (i % 4) * 0.36;
                arc(0.138, 0.112, a, a + 0.37, link.color, alpha);
            }
        }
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

        for (var i = 0; i < 2; i++) {
            var layer = i == 0 ? through : over;
            var a = i == 0 ? strong * (problem ? 0.6F : HIDDEN) : strong;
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
        disc(over, size * 0.86, link.color, strong * (still ? 0.5F : 0.95F));
        disc(over, size * 0.76, INK, strong * 0.95F);
        disc(through, size * 0.7, link.color, strong * HIDDEN);
        var corners = link.cargo.corners();
        var wide = size * 1.15;
        var strength = (int) (Mth.clamp(strong * (still ? 0.6F : 1), 0, 1) * 255) << 24;
        pictures.room(corners.length / 4);

        for (var i = 0; i < corners.length; i += 4) {
            float x = (float) (-corners[i] * wide), y = (float) (corners[i + 1] * wide);
            var color = link.cargo.colors()[i / 16];
            pictures.add(cx + lx * x + ux * y, cy + ly * x + uy * y, cz + lz * x + uz * y, corners[i + 2], corners[i + 3], WireInk.color(strength | color & 0xFFFFFF));
        }
    }

    // ---- blocks

    /** The twelve edges of a box, thick enough to be seen beside a node's own frame, and its sides tinted. */
    void frame(AABB box, int color, float alpha) {
        box(over, false, box, color, alpha, 0.16F, 1.8F);
        box(through, false, box, color, alpha * HIDDEN, 0.16F, 1.8F);
    }

    /** Something has arrived in it. */
    void pulse(AABB box, int color, float alpha) {
        box(light, true, box.inflate(0.02), color, alpha, 0.5F, 2.2F);
        box(over, false, box.inflate(0.02), WHITE, alpha * 0.7F, 0, 1.2F);
    }

    private void box(WireInk layer, boolean lights, AABB box, int color, float alpha, float sides, float wide) {
        float[] x = bx, y = by, z = bz;

        for (var i = 0; i < 8; i++) {
            x[i] = (float) (((i & 1) == 0 ? box.minX : box.maxX) - eye.x);
            y[i] = (float) (((i & 2) == 0 ? box.minY : box.maxY) - eye.y);
            z[i] = (float) (((i & 4) == 0 ? box.minZ : box.maxZ) - eye.z);
        }

        if (sides > 0) {
            var tint = lights ? tone(color, alpha * sides) : argb(color, alpha * sides);
            layer.room(24);

            for (var side : SIDES)
                for (var corner : side)
                    layer.add(ox + x[corner], oy + y[corner], oz + z[corner], 0.5F, 0.5F, tint);
        }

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

    private static final float[] bx = new float[8], by = new float[8], bz = new float[8];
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

    /** Whether something small there can be seen at all. */
    private boolean seen(WireCurve curve, double at) {
        var i = curve.piece(at);
        float x = (float) (curve.x[i] - eye.x), y = (float) (curve.y[i] - eye.y), z = (float) (curve.z[i] - eye.z);
        // As big as the longest piece of a line with the longest tail.
        return x * x + y * y + z * z < (GONE + 1) * (GONE + 1) && sight.testSphere(x, y, z, 1.8F);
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

    /** Moves a point sideways, less close to the two ends. */
    private void displace(int i, float way) {
        way *= Math.min(1, Math.min(i, n - 1 - i) / 4F);
        px[i] += sx[i] * way;
        py[i] += sy[i] * way;
        pz[i] += sz[i] * way;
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
                beside = 0;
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

            beside = Math.min(beside, length / (float) Math.sqrt(tx * tx + ty * ty + tz * tz));
            sx[i] = x / length * grow;
            sy[i] = y / length * grow;
            sz[i] = z / length * grow;
        }
    }

    private static int argb(int color, float alpha) {
        return WireInk.color((int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | color & 0xFFFFFF);
    }

    /** Light of that strength. */
    private int tone(int color, float alpha) {
        alpha = Mth.clamp(alpha, 0, 1) * share;
        return WireInk.color(FastColor.ARGB32.color(255, (int) (FastColor.ARGB32.red(color) * alpha), (int) (FastColor.ARGB32.green(color) * alpha), (int) (FastColor.ARGB32.blue(color) * alpha)));
    }

    /** @param v across the light, 0.5 for its middle. What has no texture leaves it out */
    private void vertex(WireInk into, int i, float aside, int color, float v) {
        into.add(ox + px[i] + sx[i] * aside, oy + py[i] + sy[i] * aside, oz + pz[i] + sz[i] * aside, 0.5F, v, color);
    }

    private void piece(WireInk into, int a, int b, float a0, float a1, float b0, float b1, int ca, int cb, float reach) {
        vertex(into, a, a0, ca, 0.5F - reach / 2);
        vertex(into, a, a1, ca, 0.5F + reach / 2);
        vertex(into, b, b1, cb, 0.5F + reach / 2);
        vertex(into, b, b0, cb, 0.5F - reach / 2);
    }

    /** @param tail narrow and faint at its beginning */
    private void ribbon(WireInk into, float wide, int color, float alpha, boolean tail) {
        strip(into, wide, color, alpha, tail, 0);
    }

    /** Light around the line: bright in its middle, nothing at its edges. */
    private void soft(WireInk into, float wide, int color, float alpha, boolean tail) {
        soft(into, wide, color, alpha, tail, alpha);
    }

    /** @param most how strong it can get */
    private void soft(WireInk into, float wide, int color, float alpha, boolean tail, float most) {
        var reach = reach(most * share);

        if (reach > 0)
            strip(into, wide * reach, color, alpha, tail, reach);
    }

    private void strip(WireInk into, float wide, int color, float alpha, boolean tail, float reach) {
        if (alpha <= 0.004F)
            return;

        into.room((n - 1) * 4);
        var lights = into.stride == WireInk.TEXTURED;
        var before = tail ? 0 : half[0] * wide;
        var toneBefore = shade(lights, color, tail ? 0 : alpha * fade[0]);

        for (var i = 1; i < n; i++) {
            var part = tail ? (float) i / (n - 1) : 1;
            var now = half[i] * wide * part;
            var tone = shade(lights, color, alpha * fade[i] * part);
            piece(into, i - 1, i, -before, before, -now, now, toneBefore, tone, reach);
            before = now;
            toneBefore = tone;
        }
    }

    private int shade(boolean lights, int color, float alpha) {
        return lights ? tone(color, alpha) : argb(color, alpha);
    }

    /** Wide at its beginning, a tip at its end. */
    private void head(float wide, int color, float alpha) {
        int last = n - 1, c = argb(color, alpha * fade[last]);
        over.room(4);
        vertex(over, 0, -half[0] * wide, c, 0.5F);
        vertex(over, 0, half[0] * wide, c, 0.5F);
        vertex(over, last, 0, c, 0.5F);
        vertex(over, last, 0, c, 0.5F);
    }

    // ---- shapes around one point

    /** The point as seen from the origin, and how far it is from the camera. */
    private float cx, cy, cz, away;

    /** Goes there. Returns how much is left of a colour at that distance. */
    private float place(WireCurve curve, double at) {
        n = 0;
        point(curve, at);
        away = (float) c(px[0], py[0], pz[0]);
        cx = ox + px[0];
        cy = oy + py[0];
        cz = oz + pz[0];
        return fade[0];
    }

    private void shift(double x, double y, double z) {
        cx += (float) x;
        cy += (float) y;
        cz += (float) z;
    }

    /** That far to the right and up from the point, on the screen. */
    private void corner(WireInk into, double right, double up, int color) {
        float r = (float) -right, u = (float) up;
        into.add(cx + lx * r + ux * u, cy + ly * r + uy * u, cz + lz * r + uz * u, 0, 0, color);
    }

    private void rect(WireInk buffer, double x0, double y0, double x1, double y1, int color, float alpha) {
        var c = argb(color, alpha);
        buffer.room(4);
        corner(buffer, x0, y0, c);
        corner(buffer, x1, y0, c);
        corner(buffer, x1, y1, c);
        corner(buffer, x0, y1, c);
    }

    private static final float[] COS = new float[13], SIN = new float[13];
    /** A circle of twelve corners, one of eight, one of six, and the same turned to the camera of this frame. */
    private static final float[][] ROUND = new float[26][2];
    private static final float[] RX = new float[26], RY = new float[26], RZ = new float[26];

    static {
        for (var i = 0; i < 13; i++) {
            COS[i] = (float) Math.cos(i * Math.PI / 6);
            SIN[i] = (float) Math.sin(i * Math.PI / 6);
        }

        for (var i = 0; i < 26; i++) {
            var angle = i < 12 ? i * Math.PI / 6 : i < 20 ? (i - 12) * Math.PI / 4 : (i - 20) * Math.PI / 3;
            ROUND[i] = new float[] { (float) Math.cos(angle), (float) Math.sin(angle) };
        }
    }

    /** With as many corners as can be seen at its size on the screen. */
    private void disc(WireInk into, double size, int color, float alpha) {
        var c = argb(color, alpha);
        var s = (float) size;
        var seen = s * pixels / Math.max(away, 0.1F);
        int first = seen > 7 ? 0 : seen > 2.5F ? 12 : 20, corners = first == 0 ? 12 : first == 12 ? 8 : 6;
        into.room(corners * 2 - 4);

        for (var i = 1; i < corners - 1; i += 2)
            for (var k = 0; k < 4; k++) {
                var at = first + (k == 0 ? 0 : i + k - 1) % corners;
                into.add(cx + RX[at] * s, cy + RY[at] * s, cz + RZ[at] * s, 0, 0, c);
            }
    }

    /** A soft light. */
    private void glare(double size, int color, float alpha) {
        var reach = reach(alpha * share);

        if (reach <= 0)
            return;

        var c = tone(color, alpha);
        light.room(4);

        for (var i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 0.5F + reach / 2 : 0.5F - reach / 2, v = i / 2 == 1 ? 0.5F + reach / 2 : 0.5F - reach / 2;
            float x = (float) ((1 - u * 2) * size), y = (float) ((v * 2 - 1) * size);
            light.add(cx + lx * x + ux * y, cy + ly * x + uy * y, cz + lz * x + uz * y, u, v, c);
        }
    }

    private void arc(double outer, double inner, double from, double to, int color, float alpha) {
        var buffer = over;
        var c = argb(color, alpha);
        buffer.room(4);
        corner(buffer, Math.cos(from) * inner, Math.sin(from) * inner, c);
        corner(buffer, Math.cos(from) * outer, Math.sin(from) * outer, c);
        corner(buffer, Math.cos(to) * outer, Math.sin(to) * outer, c);
        corner(buffer, Math.cos(to) * inner, Math.sin(to) * inner, c);
    }

    /** Lies on the side of a block. */
    private void ring(Vec3 out, double radius, double thick, int color, float alpha) {
        var c = tone(color, alpha);
        // Six corners do where it is only a few pixels wide.
        var step = radius * pixels / Math.max(away, 0.1F) > 9 ? 1 : 2;
        // A block's side always lies along two axes.
        float ax = out.x != 0 ? 0 : 1, ay = out.x != 0 ? 1 : 0, by = out.z != 0 ? 1 : 0, bz = out.z != 0 ? 0 : 1;

        light.room(48);

        for (var i = 0; i < 12; i += step)
            for (var corner = 0; corner < 4; corner++) {
                var k = corner == 0 || corner == 1 ? i : i + step;
                var r = (float) (corner == 0 || corner == 3 ? radius - thick : radius + thick);
                light.add(cx + ax * COS[k] * r, cy + (ay * COS[k] + by * SIN[k]) * r, cz + bz * SIN[k] * r, 0.5F, 0.5F, c);
            }
    }

    /** One for each kind, so that colour is not all that tells them apart. Pieces of four corners each: right, up. */
    private static final float[][][] SHAPES = {
            { { -0.8F, -0.8F, 0.8F, -0.8F, 0.8F, 0.8F, -0.8F, 0.8F } },
            { { 0, 1.35F, 0.72F, -0.1F, 0, -0.35F, -0.72F, -0.1F }, { -0.72F, -0.1F, 0.72F, -0.1F, 0.6F, -0.75F, -0.6F, -0.75F }, { -0.6F, -0.75F, 0.6F, -0.75F, 0.25F, -1.05F, -0.25F, -1.05F } },
            { { 0.3F, 1.4F, -0.85F, -0.2F, -0.05F, -0.2F, 0.05F, 0.3F }, { -0.05F, -0.2F, -0.3F, -1.4F, 0.85F, 0.3F, 0.05F, 0.3F } },
            { { 0, 1.1F, -1, -0.8F, 1, -0.8F, 1, -0.8F } },
            { { 0, 1.35F, -0.78F, 0, 0, -1.35F, 0.78F, 0 } },
            { { -0.35F, -1.1F, 0.35F, -1.1F, 0.35F, 1.1F, -0.35F, 1.1F }, { -1.1F, -0.35F, -0.35F, -0.35F, -0.35F, 0.35F, -1.1F, 0.35F }, { 0.35F, -0.35F, 1.1F, -0.35F, 1.1F, 0.35F, 0.35F, 0.35F } },
            { { 0, 1.35F, 0.7F, 0.45F, 0, -0.35F, -0.7F, 0.45F }, { -0.3F, -0.1F, 0.25F, -0.2F, -0.1F, -1.35F, -0.5F, -0.95F } } };

    private void shape(Kind kind, double size, int color, float alpha, boolean hollow) {
        shape(kind, size, 1.55, INK, alpha * 0.85F);
        shape(kind, size, 1.2, color, alpha);
        shape(kind, size, hollow ? 0.72 : 0.78, hollow ? INK : WHITE, alpha);
    }

    /** Grown outwards by the same everywhere rather than scaled, or the thin arms of a cross would keep a thin edge. */
    private void shape(Kind kind, double size, double grow, int color, float alpha) {
        var buffer = over;
        var c = argb(color, alpha);
        var more = (float) Math.max(0, grow - 1);
        size *= Math.min(1, grow);

        for (var part : SHAPES[kind.ordinal()]) {
            float mx = (part[0] + part[2] + part[4] + part[6]) / 4, my = (part[1] + part[3] + part[5] + part[7]) / 4;

            buffer.room(4);

            for (var i = 0; i < 8; i += 2)
                corner(buffer, (part[i] + Math.signum(part[i] - mx) * more * 0.8F) * size, (part[i + 1] + Math.signum(part[i + 1] - my) * more * 0.8F) * size, c);
        }
    }
}
