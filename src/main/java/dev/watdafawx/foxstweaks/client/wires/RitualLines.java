package dev.watdafawx.foxstweaks.client.wires;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.ritual.RitualShow;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A ritual our pattern provider support is running, marked in the world so it can be told apart from a craft done by hand: a ritual circle on
 * the ground, data cubes from the provider, a scan over the blocks, motes in orbit, or all four ({@link ClientConfig.RitualStyle}). Flat
 * colours only: some shader packs give a whole face the colour of one of its corners.
 */
public final class RitualLines {
    /** In milliseconds: without word for that long it is gone; the way out lasts that long. */
    private static final long QUIET = 1_500, HOME = 1_200;
    private static final int GOLD = 0xFFAE12, BRIGHT = 0xFFD75A, DARK = 0x10131C, CYAN = 0x1FC4F0;
    private static final int[] DATA = { 0xA45CFF, 0x7E3BE0, 0x55259E };

    private static final class Show {
        final long born = Util.getMillis();
        long heard = born;
        boolean done;
        RitualShow ritual;
    }

    private static final Map<BlockPos, Show> shows = new HashMap<>();

    private static BufferBuilder buffer;
    private static Matrix4f pose;
    private static Vec3 eye;

    static {
        NeoForge.EVENT_BUS.addListener(RitualLines::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> shows.clear());
    }

    private RitualLines() {
    }

    public static void receive(RitualShow ritual) {
        var show = shows.get(ritual.machine());

        // Another one on the same machine starts anew.
        if (show == null || show.done && !ritual.done() || !show.ritual.places().equals(ritual.places()) && !ritual.done()) {
            show = new Show();
            shows.put(ritual.machine(), show);
        }

        show.ritual = ritual;

        // When it is done the clock of the way out runs from the first word of it.
        if (!show.done) {
            show.heard = Util.getMillis();
            show.done = ritual.done();
        }
    }

    private static AABB box(BlockPos pos) {
        var level = Minecraft.getInstance().level;
        var shape = level.getBlockState(pos).getShape(level, pos);
        return shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos);
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
            return;

        var now = Util.getMillis();
        shows.values().removeIf(show -> now - show.heard > (show.done ? HOME : QUIET));

        if (shows.isEmpty() || Minecraft.getInstance().level == null || !ClientConfig.RITUAL_EFFECTS.get())
            return;

        var style = ClientConfig.RITUAL_STYLE.get();
        var all = style == ClientConfig.RitualStyle.ALL;
        eye = event.getCamera().getPosition();
        pose = event.getPoseStack().last().pose();
        buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        var time = now / 1000.0;

        for (var show : shows.values()) {
            // 0 while it runs, 1 when the way out is over.
            var out = show.done ? Mth.clamp((now - show.heard) / (float) HOME, 0, 1) : 0;
            var in = Mth.clamp((now - show.born) / 400F, 0, 1);
            var fade = in * (show.done ? 1 - out * out : 1);

            if (all || style == ClientConfig.RitualStyle.CIRCLE)
                circle(show, time, fade);

            if (all || style == ClientConfig.RitualStyle.CUBES)
                cubes(show, time, fade);

            if (all || style == ClientConfig.RitualStyle.SCAN)
                scan(show, time, fade);

            if (all || style == ClientConfig.RitualStyle.ORBIT)
                orbit(show, time, fade, out);
        }

        var mesh = buffer.build();
        buffer = null;

        if (mesh == null)
            return;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(mesh);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    // ---- where things are

    /** The pedestals: everything the ritual uses but the altar itself. */
    private static List<BlockPos> ring(Show show) {
        return show.ritual.places().stream().filter(pos -> !pos.equals(show.ritual.machine())).toList();
    }

    private static Vec3 middle(Show show) {
        return Vec3.atBottomCenterOf(show.ritual.machine());
    }

    private static double radius(Show show, List<BlockPos> ring) {
        var middle = middle(show);
        return ring.isEmpty() ? 1.6 : ring.stream().mapToDouble(pos -> Math.hypot(pos.getX() + 0.5 - middle.x, pos.getZ() + 0.5 - middle.z)).average().orElse(1.6);
    }

    private static Vec3 top(BlockPos pos) {
        var box = box(pos);
        return new Vec3((box.minX + box.maxX) / 2, box.maxY, (box.minZ + box.maxZ) / 2);
    }

    // ---- the four looks

    /** On the ground, nothing in the air: two thin rings, turning glyphs, a bright arc going round; it closes when the craft is done. */
    private static void circle(Show show, double time, float fade) {
        var ring = ring(show);
        var radius = radius(show, ring);
        var floor = ring.stream().mapToDouble(pos -> pos.getY()).min().orElse(show.ritual.machine().getY()) + 0.015;
        var at = new Vec3(middle(show).x, floor, middle(show).z);

        edged(at, radius, 0.08, 0.75F * fade);
        edged(at, radius + 0.45, 0.055, 0.6F * fade);
        edged(at, 1.35, 0.065, 0.75F * fade);

        var head = time * 1.6;
        arc(at, radius, head, show.done ? Mth.TWO_PI : Mth.HALF_PI, 0.24, DARK, 0.45F * fade);
        arc(at, radius, head, show.done ? Mth.TWO_PI : Mth.HALF_PI, 0.17, BRIGHT, fade);

        for (var i = 0; i < 24; i++) {
            var a = i * Mth.TWO_PI / 24 + time * 0.25;
            var c = ground(at, radius + 0.22, a);
            var right = c.add(0.08, 0, 0);
            var back = c.add(0, 0, -0.08);
            var left = c.add(-0.08, 0, 0);
            var front = c.add(0, 0, 0.08);
            flat(left, back, 0.045, BRIGHT, 0.9F * fade);
            flat(back, right, 0.045, BRIGHT, 0.9F * fade);

            if (i % 3 != 0) {
                flat(right, front, 0.045, BRIGHT, 0.9F * fade);
                flat(front, left, 0.045, BRIGHT, 0.9F * fade);
            }
        }

        for (var q = 0; q < 2; q++)
            for (var i = 0; i < 4; i++) {
                var a = i * Mth.HALF_PI + q * Mth.PI / 4 - time * 0.3;
                flat(ground(at, 1.35, a), ground(at, 1.35, a + Mth.HALF_PI), 0.045, GOLD, 0.75F * fade);
            }
    }

    /** Little cubes stepping from the provider to each pedestal, back again when the craft is done. */
    private static void cubes(Show show, double time, float fade) {
        var from = top(show.ritual.provider());
        var ring = ring(show);

        for (var i = 0; i < ring.size(); i++) {
            var to = top(ring.get(i)).add(0, 0.3, 0);

            for (var n = 0; n < 3; n++) {
                var u = (time * 0.6 + i * 0.137 + n * 0.07) % 1;

                if (show.done)
                    u = 1 - u;

                // In steps, like data, not a glide.
                u = Math.floor(u * 12) / 12;
                var at = from.lerp(to, u).add(0, Math.sin(u * Math.PI) * 0.9, 0);
                cube(at, 0.2 - n * 0.04, DATA[n], fade);
            }
        }
    }

    /** Corner brackets on every block in use and a slice going up through each. */
    private static void scan(Show show, double time, float fade) {
        var i = 0;

        for (var pos : show.ritual.places()) {
            var box = box(pos).inflate(0.07);
            brackets(box, CYAN, 0.85F * fade);
            var phase = (time * 0.55 + i++ * 0.11) % 1;
            var y = box.minY + (box.maxY - box.minY) * phase;
            var strong = (float) Math.sin(phase * Math.PI) * fade;
            Vec3 a = new Vec3(box.minX, y, box.minZ), b = new Vec3(box.maxX, y, box.minZ), c = new Vec3(box.maxX, y, box.maxZ), d = new Vec3(box.minX, y, box.maxZ);
            quad(a, b, c, d, CYAN, 0.35F * strong);
            line(a, b, 0.035, CYAN, strong);
            line(b, c, 0.035, CYAN, strong);
            line(c, d, 0.035, CYAN, strong);
            line(d, a, 0.035, CYAN, strong);
        }

        brackets(box(show.ritual.provider()).inflate(0.07), CYAN, 0.85F * fade);
    }

    /** Motes with tails circling the pedestals; they spiral into the altar when the craft is done. */
    private static void orbit(Show show, double time, float fade, float out) {
        var radius = radius(show, ring(show));
        var height = box(show.ritual.machine()).maxY - show.ritual.machine().getY() + 0.25;
        var middle = middle(show);
        var far = 0.2 + (radius - 0.2) * (1 - out);

        for (var i = 0; i < 14; i++)
            for (var n = 6; n >= 0; n--) {
                var then = time - n * 0.04;
                var a = i * Mth.TWO_PI / 14 + then * 1.3 + out * 3;
                var c = ground(middle, far + Math.sin(i * 5) * 0.15, a).add(0, height + Math.sin(then * 2 + i) * 0.22 + out * 0.4, 0);
                cube(c, n == 0 ? 0.15 : 0.11 - n * 0.01, n == 0 ? BRIGHT : GOLD, fade * (1 - n * 0.12F));
            }
    }

    // ---- shapes

    private static Vec3 ground(Vec3 at, double radius, double angle) {
        return at.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    private static void arc(Vec3 at, double radius, double from, double sweep, double wide, int color, float alpha) {
        var pieces = Math.max(8, (int) (sweep * radius * 4));

        for (var i = 0; i < pieces; i++) {
            double a = from + sweep * i / pieces, b = from + sweep * (i + 1) / pieces;
            quad(ground(at, radius - wide / 2, a), ground(at, radius + wide / 2, a), ground(at, radius + wide / 2, b), ground(at, radius - wide / 2, b), color, alpha);
        }
    }

    private static void edged(Vec3 at, double radius, double wide, float alpha) {
        arc(at, radius, 0, Mth.TWO_PI, wide * 1.9, DARK, alpha * 0.45F);
        arc(at, radius, 0, Mth.TWO_PI, wide, GOLD, alpha);
    }

    /** A line lying on the ground. */
    private static void flat(Vec3 a, Vec3 b, double wide, int color, float alpha) {
        var side = b.subtract(a).cross(new Vec3(0, 1, 0)).normalize().scale(wide / 2);
        quad(a.add(side), a.subtract(side), b.subtract(side), b.add(side), color, alpha);
    }

    /** A line turned to the camera. */
    private static void line(Vec3 a, Vec3 b, double wide, int color, float alpha) {
        var side = b.subtract(a).cross(a.subtract(eye)).normalize().scale(wide / 2);
        quad(a.add(side), a.subtract(side), b.subtract(side), b.add(side), color, alpha);
    }

    private static void brackets(AABB box, int color, float alpha) {
        var reach = 0.2;

        for (var i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? box.minX : box.maxX, y = (i & 2) == 0 ? box.minY : box.maxY, z = (i & 4) == 0 ? box.minZ : box.maxZ;
            var at = new Vec3(x, y, z);

            for (var end : new Vec3[] { at.add((i & 1) == 0 ? reach : -reach, 0, 0), at.add(0, (i & 2) == 0 ? reach : -reach, 0), at.add(0, 0, (i & 4) == 0 ? reach : -reach) }) {
                line(at, end, 0.085, DARK, alpha * 0.6F);
                line(at, end, 0.045, color, alpha);
            }
        }
    }

    private static final int[][] FACES = { { 0, 1, 3, 2 }, { 4, 5, 7, 6 }, { 0, 1, 5, 4 }, { 2, 3, 7, 6 }, { 0, 2, 6, 4 }, { 1, 3, 7, 5 } };
    /** Sides shaded like a block's, so that a cube reads as one. */
    private static final float[] SHADE = { 0.8F, 0.8F, 0.55F, 1, 0.68F, 0.68F };

    private static void cube(Vec3 at, double size, int color, float alpha) {
        var corners = new Vec3[8];

        for (var i = 0; i < 8; i++)
            corners[i] = at.add((i & 1) == 0 ? -size / 2 : size / 2, (i & 2) == 0 ? -size / 2 : size / 2, (i & 4) == 0 ? -size / 2 : size / 2);

        // Only the sides that face the camera, or the far ones show through.
        var toEye = eye.subtract(at);
        var seen = new boolean[] { toEye.z < 0, toEye.z > 0, toEye.y < 0, toEye.y > 0, toEye.x < 0, toEye.x > 0 };

        for (var face = 0; face < 6; face++)
            if (seen[face]) {
                var f = FACES[face];
                var s = SHADE[face];
                var shaded = (int) ((color >> 16 & 255) * s) << 16 | (int) ((color >> 8 & 255) * s) << 8 | (int) ((color & 255) * s);
                quad(corners[f[0]], corners[f[1]], corners[f[2]], corners[f[3]], shaded, alpha);
            }
    }

    private static void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, float alpha) {
        if (alpha <= 0.02F)
            return;

        var argb = (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | color;

        for (var p : new Vec3[] { a, b, c, d })
            buffer.addVertex(pose, (float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z)).setColor(argb);
    }
}
