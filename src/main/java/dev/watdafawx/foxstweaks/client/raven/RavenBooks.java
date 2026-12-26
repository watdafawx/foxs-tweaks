package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.raven.RavenShelfFx.Book;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The books: standing in rows, trading places, leaning with the shelf's mood, making room for the eye, circling outside. */
final class RavenBooks {
    private static final RenderType WOOD = RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/block/raven_shelf_frame.png"));
    private static final float PX = 1F / 16F;
    private static final float[] NONE = {};

    private RavenBooks() {
    }

    static void draw(RavenFrame f, boolean shadow) {
        var fx = f.fx();
        float room = RavenEye.room(f);
        board(f, room);

        float orbit = fx.orbit.at(f.pt());
        for (var b : fx.books) {
            float out = b.orbit < 0 ? 0 : RavenDraw.smooth(orbit * 1.9F - b.orbit * 0.15F);
            f.pose().pushPose();
            place(f, b, room, out);
            float open = 0;
            float[] flips = NONE;
            if (out > 0.05F) {
                float speed = 0.16F + 0.03F * b.orbit;
                open = Mth.clamp(out * 2 - 0.9F, 0, 1) * (0.62F + 0.26F * Mth.sin(f.time() * speed + b.orbit * 1.7F));
                flips = new float[] {(f.time() * 0.035F + b.orbit * 0.31F) % 1.6F, (f.time() * 0.035F + b.orbit * 0.31F + 0.5F) % 1.6F};
            }
            var size = RavenTome.Size.of(b);
            int light = out > 0.3F ? LightTexture.pack(Math.max(LightTexture.block(f.light()), 12), LightTexture.sky(f.light())) : f.light();
            RavenTome.draw(f.pose().last(), f.buffers().getBuffer(RavenDraw.SOLID), size, open, flips, b.design, b.color, light);
            if (!shadow) {
                float pulse = 0.65F + 0.35F * Mth.sin(f.time() * 0.07F + b.index * 1.9F) + fx.awake.at(f.pt()) * 0.6F;
                RavenTome.spineGlow(f.pose().last(), f.buffers().getBuffer(RavenDraw.glow()), size, b.design, RavenDraw.mix(b.color, 0xFFFFFF, 0.35F),
                        b.glow * pulse * (1 - 0.6F * room * (1 - out)));
            }
            f.pose().popPose();
        }
        if (!shadow && orbit > 0.02F)
            trails(f, orbit);
    }

    /** The middle board, in two halves that draw back when the eye needs the space. */
    private static void board(RavenFrame f, float room) {
        var vc = f.buffers().getBuffer(WOOD);
        var pose = f.pose().last();
        float y0 = 7.5F * PX, y1 = 8.5F * PX, z0 = 0.7F * PX, z1 = 14F * PX;
        for (int s = 0; s < 2; s++) {
            float outer = s == 0 ? PX : 15 * PX, inner = Mth.lerp(room, 0.5F, s == 0 ? 2.1F * PX : 13.9F * PX);
            float u0 = outer * 32, u1 = inner * 32;
            RavenDraw.quad(vc, pose, RavenDraw.v(outer, y1, z0), RavenDraw.v(inner, y1, z0), RavenDraw.v(inner, y0, z0), RavenDraw.v(outer, y0, z0), u0, 2, u1, 4, 32, -1, f.light());
            RavenDraw.quad(vc, pose, RavenDraw.v(outer, y1, z1), RavenDraw.v(inner, y1, z1), RavenDraw.v(inner, y1, z0), RavenDraw.v(outer, y1, z0), u0, 4, u1, 28, 32, 0xFFD0D0D0, f.light());
            RavenDraw.quad(vc, pose, RavenDraw.v(outer, y0, z0), RavenDraw.v(inner, y0, z0), RavenDraw.v(inner, y0, z1), RavenDraw.v(outer, y0, z1), u0, 4, u1, 28, 32, 0xFFA0A0A0, f.light());
            RavenDraw.quad(vc, pose, RavenDraw.v(inner, y1, z0), RavenDraw.v(inner, y1, z1), RavenDraw.v(inner, y0, z1), RavenDraw.v(inner, y0, z0), 2, 2, 28, 4, 32, 0xFFE0E0E0, f.light());
        }
    }

    /** Puts the pose at the book's spine foot, wherever the book is right now. */
    private static void place(RavenFrame f, Book b, float room, float out) {
        var fx = f.fx();
        float t = f.time();
        float moved = b.moved(t);
        float e = RavenDraw.smooth(moved);
        float half = b.thick * RavenTome.TX / 2;
        float x = PX + Mth.lerp(e, b.moveStart > -1000 ? b.fromX : b.x, b.x) * RavenTome.TX + half;
        float y = Mth.lerp(e, b.moveStart > -1000 ? b.fromRow : b.row, b.row) * 7.5F * PX + PX;
        float z = (2.2F + b.depth * 1.5F) * RavenTome.TX;
        var turn = new Quaternionf();

        if (moved > 0 && moved < 1 && b.moveStart > -1000) {
            float air = Mth.sin(moved * Mth.PI);
            z -= air * b.reach + Math.min(1, air * 2.5F) * 0.14F;
            y += air * 0.10F * (b.index % 2 == 0 ? 1 : -1) + 0.02F * Mth.sin(t * 0.8F + b.index);
            turn.rotateY(air * 1.1F * (b.index % 3 - 1)).rotateZ(air * 0.8F * (b.index % 2 == 0 ? 1 : -1));
        }

        // Make room for the eye: whoever stands in the middle sinks into the dark, the rest lean away.
        float off = (x - 0.5F) / 0.34F;
        float middle = RavenDraw.smooth(1.55F - Math.abs(off) * 1.15F) * room;
        z += middle * (0.40F + 0.05F * b.depth);
        if (room > 0 && Math.abs(off) > 0.8F)
            turn.rotateZ(-Math.signum(off) * 0.05F * room);

        z += mood(f, b, turn, x);

        if (out > 0) {
            var home = new Vec3(x, y, z);
            var at = orbitAt(f, b, t);
            var facing = orbitTurn(f, b, t);
            var gate = new Vec3(x, y + 0.05, -0.75);
            var p = bezier(home, gate, at, out);
            x = (float) p.x;
            y = (float) p.y;
            z = (float) p.z;
            turn.slerp(facing, RavenDraw.smooth(out * 1.6F - 0.5F));
        }

        float part = fx.part.at(f.pt());
        if (out < 0.01F && part > 0 && Math.abs(off) < 0.85F) {
            // Drawn aside: they hang beside the frame like opened curtains while someone looks in.
            float go = RavenDraw.smooth(part * 1.7F - (0.85F - Math.abs(off)) * 0.5F - (b.index % 3) * 0.08F);
            float s = off < 0 ? -1 : 1;
            var aside = new Vec3(0.5 + s * (0.72 + 0.10 * (b.index % 3)), y + 0.05 + 0.025 * Mth.sin(t * 0.07F + b.index * 1.3F), -0.10 - 0.07 * (b.index % 4));
            var p = bezier(new Vec3(x, y, z), new Vec3(x, y + 0.04, -0.42), aside, go);
            x = (float) p.x;
            y = (float) p.y;
            z = (float) p.z;
            turn.rotateY(s * 0.75F * go).rotateZ(-s * (0.10F + 0.05F * Mth.sin(t * 0.05F + b.index)) * go);
        }

        f.pose().translate(x, y, z);
        f.pose().mulPose(turn);
    }

    /** What the day's temper does to a standing book. Returns how far it moves back (or, negative, out). */
    private static float mood(RavenFrame f, Book b, Quaternionf turn, float x) {
        var fx = f.fx();
        float t = f.time(), aimed = fx.lean.at(f.pt());
        switch (fx.mood) {
            case SLEEPY -> {
                // Slumped, breathing slowly together.
                turn.rotateZ(0.10F + 0.025F * Mth.sin(t * 0.055F));
                return 0.035F * (1 + Mth.sin(t * 0.055F + x * 1.4F));
            }
            case CURIOUS -> {
                // One after another they lean out of the row to see you.
                int turnOf = (int) (t / 34);
                float p = t / 34 % 1;
                boolean me = (turnOf * 5 + 3) % 16 == b.index || (turnOf * 11 + 6) % 16 == b.index;
                float peek = me ? RavenDraw.smooth(Mth.sin(p * Mth.PI) * 1.6F) : 0;
                turn.rotateX(-0.34F * peek);
                turn.rotateY(fx.gazeX.at(f.pt()) * -0.25F * peek);
                return -0.16F * peek - 0.02F * aimed;
            }
            case RESTLESS -> {
                // Rattling in bursts.
                float burst = Mth.clamp(Mth.sin(t * 0.09F + b.index * 0.8F) * 3 - 1.2F, 0, 1);
                turn.rotateZ(0.09F * burst * Mth.sin(t * 2.3F + b.index * 2));
                return -0.05F * burst * (1 + Mth.sin(t * 1.7F + b.index));
            }
            case PROUD -> {
                // Chests out, in a wave from left to right.
                float wave = (float) Math.exp(-Mth.square((t * 0.018F % 2.2F) - 0.5F - x) * 34);
                return -0.045F - 0.085F * wave;
            }
            case MISCHIEVOUS -> {
                // A quick dart at you, and back as if nothing happened.
                int beat = (int) (t / 26);
                float p = t / 26 % 1;
                boolean me = (beat * 7 + 2) % 16 == b.index;
                float pop = me ? RavenDraw.smooth(p < 0.25F ? p * 4 : p < 0.55F ? 1 : 1 - (p - 0.55F) * 5) : 0;
                turn.rotateZ(pop * 0.22F * Mth.sin(t * 1.3F));
                return -0.30F * pop;
            }
            default -> {
                return 0;
            }
        }
    }

    static Vec3 bezier(Vec3 a, Vec3 b, Vec3 c, float t) {
        return a.scale((1 - t) * (1 - t)).add(b.scale(2 * t * (1 - t))).add(c.scale(t * t));
    }

    // ---- the ring ----

    /** The ring's angle for a book at a moment; {@code back} looks a little into the past, for trails. */
    private static float angle(RavenFrame f, Book b, float back) {
        float phase = f.fx().orbitPhase.at(f.pt());
        float speed = f.fx().orbitPhase.now - f.fx().orbitPhase.old;
        return (phase - back * speed) + b.orbit * Mth.TWO_PI / 6F;
    }

    private static Vec3 ring(RavenFrame f, Book b, float back) {
        float a = angle(f, b, back);
        float r = 1.02F + 0.10F * Mth.sin(b.orbit * 2.4F);
        float tilt = 0.30F * Mth.sin(a + (b.orbit % 2 == 0 ? 0 : 2.1F));
        float bob = 0.04F * Mth.sin((f.time() - back) * 0.08F + b.orbit * 1.1F);
        // Tipped like a halo: high in front, so that nothing passes before the opening, low behind.
        return new Vec3(0.5 + Mth.sin(a) * r, 0.60 + 0.46 * Mth.cos(a) + tilt * 0.22 + bob, 0.5 - Mth.cos(a) * r);
    }

    /** How hard Quanta shakes the ring: nothing up to about a third, violent at the top. */
    private static float shake(RavenFrame f) {
        return Mth.clamp((f.fx().stats[1].at(f.pt()) - 0.35F) / 0.65F, 0, 1);
    }

    /** A number that wanders smoothly between -1 and 1. */
    private static float wander(float t, int seed) {
        int step = Mth.floor(t);
        return Mth.lerp(RavenDraw.smooth(t - step), RavenDraw.hash(step, seed), RavenDraw.hash(step + 1, seed)) * 2 - 1;
    }

    /** Quanta's unrest: a tremble that swells and dies away again, never a jump. */
    private static float unrest(RavenFrame f, Book b, float t) {
        return shake(f) * (0.25F + 0.75F * RavenDraw.smooth(wander(t * 0.05F, b.orbit * 17 + 5) * 1.6F - 0.1F));
    }

    private static Vec3 tremble(RavenFrame f, Book b, float t) {
        float k = 0.085F * unrest(f, b, t);
        return k <= 0 ? Vec3.ZERO : new Vec3(wander(t * 0.24F, b.orbit * 3 + 1) * k, wander(t * 0.29F, b.orbit * 3 + 2) * k, wander(t * 0.24F, b.orbit * 3 + 3) * k);
    }

    private static Vec3 orbitAt(RavenFrame f, Book b, float t) {
        return ring(f, b, 0).add(tremble(f, b, t));
    }

    private static Quaternionf orbitTurn(RavenFrame f, Book b, float t) {
        float a = angle(f, b, 0);
        // The open pages face out, the spine the shelf.
        var out = new Vector3f(Mth.sin(a), 0.12F, -Mth.cos(a)).normalize();
        var q = basis(new Vector3f(0, 1, 0), out);
        float s = unrest(f, b, t);
        return q.rotateZ(0.16F * Mth.sin(f.time() * 0.06F + b.orbit) + s * 0.22F * wander(t * 0.3F, b.orbit * 5))
                .rotateX(0.12F * Mth.sin(f.time() * 0.05F + b.orbit * 2) + s * 0.18F * wander(t * 0.27F, b.orbit * 5 + 9));
    }

    /** The turn that sends +y near {@code up} and +z exactly to {@code forward}. */
    static Quaternionf basis(Vector3f up, Vector3f forward) {
        var x = new Vector3f(up).cross(forward).normalize();
        var y = new Vector3f(forward).cross(x).normalize();
        return new Quaternionf().setFromNormalized(new Matrix3f(x, y, new Vector3f(forward).normalize()));
    }

    private static void trails(RavenFrame f, float orbit) {
        var glow = f.buffers().getBuffer(RavenDraw.glow());
        var pose = f.pose().last();
        float shake = shake(f);
        for (var b : f.fx().books) {
            if (b.orbit < 0)
                continue;
            float out = RavenDraw.smooth(orbit * 1.9F - b.orbit * 0.15F - 0.7F);
            if (out <= 0)
                continue;
            int color = RavenDraw.mix(b.color, f.fx().blend(), 0.6F);
            int parts = 16;
            Vec3 last = null;
            for (int i = 0; i <= parts; i++) {
                float back = i * 1.35F;
                var p = ring(f, b, back).add(0, b.high * RavenTome.TX * 0.5, 0);
                if (shake > 0)
                    p = p.add(tremble(f, b, f.time() - back));
                if (last != null) {
                    float a0 = 1 - (i - 1F) / parts, a1 = 1 - (float) i / parts;
                    RavenDraw.ribbon(glow, pose, last, p, f.eye(), 0.075F * a0 + 0.01F, 0.075F * a1 + 0.01F, RavenDraw.argb(0.65F * a0 * a0 * out, color), RavenDraw.argb(0.65F * a1 * a1 * out, color));
                }
                last = p;
            }
            // Sparks off the ones Quanta has hold of, each with a life of its own.
            float heat = unrest(f, b, f.time());
            if (heat > 0.1F) {
                var p = orbitAt(f, b, f.time()).add(0, 0.18, 0);
                for (int i = 0; i < 4; i++) {
                    float life = f.time() / 11 + i * 0.25F + b.orbit * 0.37F, u = Mth.frac(life);
                    int born = Mth.floor(life);
                    RavenDraw.star(glow, pose, (float) p.x + (RavenDraw.hash(born, i * 7 + b.orbit) - 0.5F) * 0.55F * (0.4F + u), (float) p.y + (RavenDraw.hash(born, i * 7 + 2) - 0.5F) * 0.4F - 0.12F * u,
                            (float) p.z + (RavenDraw.hash(born, i * 7 + 4) - 0.5F) * 0.55F * (0.4F + u), f.right(), f.up(), 0.045F * Mth.sin(u * Mth.PI), i, RavenDraw.argb(heat, 0xFF7A70));
                }
            }
        }
    }

}
