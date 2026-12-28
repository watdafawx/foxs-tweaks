package dev.watdafawx.foxstweaks.client.wires;

import java.util.Arrays;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The way of a link through the world: it leaves one block and enters the other straight through their sides. Worked out once per change,
 * cut finely in the bends and coarsely where it is straight, so that no corner is seen.
 */
final class WireCurve {
    private static final double SMOOTH = Math.cos(Math.toRadians(6)), LONGEST = 0.75;
    private static final int DEEPEST = 7;

    /** The points, and how far along each one is. */
    final double[] x, y, z, at;
    final AABB box;
    /** Which way it leaves its first block, and which way the last one's side faces. Zero for an end that hangs loose. */
    final Vec3 fromOut, toOut;

    private WireCurve(double[] x, double[] y, double[] z, Vec3 fromOut, Vec3 toOut) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.fromOut = fromOut;
        this.toOut = toOut;
        at = new double[x.length];
        var bounds = new AABB(x[0], y[0], z[0], x[0], y[0], z[0]);

        for (var i = 1; i < x.length; i++) {
            at[i] = at[i - 1] + Math.sqrt(Mth.square(x[i] - x[i - 1]) + Mth.square(y[i] - y[i - 1]) + Mth.square(z[i] - z[i - 1]));
            bounds = bounds.minmax(new AABB(x[i], y[i], z[i], x[i], y[i], z[i]));
        }

        box = bounds.inflate(0.3);
    }

    double length() {
        return at[at.length - 1];
    }

    /** Where the last answer was: the next question is nearly always about a place close by. */
    private int near;

    /** The point after which that distance lies, never the last one. */
    int piece(double distance) {
        var i = near;

        while (i < at.length - 2 && at[i + 1] <= distance)
            i++;

        while (i > 0 && at[i] > distance)
            i--;

        return near = i;
    }

    Vec3 along(double distance) {
        var i = piece(distance);
        var t = Mth.clamp((distance - at[i]) / Math.max(1e-6, at[i + 1] - at[i]), 0, 1);
        return new Vec3(Mth.lerp(t, x[i], x[i + 1]), Mth.lerp(t, y[i], y[i + 1]), Mth.lerp(t, z[i], z[i + 1]));
    }

    /** @param lane how far it steps aside in its middle, so that there and back are two lines */
    static WireCurve of(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, double lane) {
        var way = b.subtract(a);
        var reach = Mth.clamp(way.length() * 0.36 + 0.2, 0.45, 2.6);
        var side = way.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        // Nothing but the way out of the block in the handles, or it would leave at a slant and hook round.
        var c = a.add(fromOut.scale(fromOut.y == 0 ? reach * 0.8 : reach));
        var d = toOut.equals(Vec3.ZERO) ? b.lerp(c, 0.35) : b.add(toOut.scale(toOut.y == 0 ? reach * 0.8 : reach));
        var maker = new Maker(new Vec3[] { a, c, d, b }, side.scale(lane));
        maker.add(0);

        for (var i = 0; i < 4; i++)
            maker.split(i / 4.0, (i + 1) / 4.0, 0);

        return new WireCurve(Arrays.copyOf(maker.x, maker.n), Arrays.copyOf(maker.y, maker.n), Arrays.copyOf(maker.z, maker.n), fromOut, toOut);
    }

    private static final class Maker {
        private final Vec3[] p;
        private final Vec3 aside;
        private final double[] x = new double[4 * (1 << DEEPEST) + 1], y = new double[x.length], z = new double[x.length];
        private int n;

        Maker(Vec3[] p, Vec3 aside) {
            this.p = p;
            this.aside = aside;
        }

        private Vec3 at(double t) {
            var u = 1 - t;
            // Zero and flat at both ends.
            return p[0].scale(u * u * u).add(p[1].scale(3 * u * u * t)).add(p[2].scale(3 * u * t * t)).add(p[3].scale(t * t * t)).add(aside.scale(Mth.square(Math.sin(Math.PI * t))));
        }

        private Vec3 heading(double t) {
            var u = 1 - t;
            return p[1].subtract(p[0]).scale(3 * u * u).add(p[2].subtract(p[1]).scale(6 * u * t)).add(p[3].subtract(p[2]).scale(3 * t * t))
                    .add(aside.scale(Math.PI * Math.sin(2 * Math.PI * t))).normalize();
        }

        void add(double t) {
            var point = at(t);
            x[n] = point.x;
            y[n] = point.y;
            z[n++] = point.z;
        }

        void split(double from, double to, int depth) {
            if (depth < DEEPEST && (heading(from).dot(heading(to)) < SMOOTH || at(from).distanceTo(at(to)) > LONGEST)) {
                var middle = (from + to) / 2;
                split(from, middle, depth + 1);
                split(middle, to, depth + 1);
            } else {
                add(to);
            }
        }
    }
}
