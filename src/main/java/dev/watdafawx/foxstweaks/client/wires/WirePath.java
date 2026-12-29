package dev.watdafawx.foxstweaks.client.wires;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * The way of a wire on the chart. Worked out once and drawn many times: as a ribbon whose pieces share their corners, so a thick line has
 * neither gaps nor beads at its joints, or as dashes that run along it.
 */
final class WirePath {
    /** x, y of each point. */
    final float[] points;
    final float minX, minY, maxX, maxY;
    /** The direction across the line at each point, and how far along it that point is. */
    private final float[] across, along;

    WirePath(float... raw) {
        // Two curves in a row share a point, which has no direction.
        var kept = new float[raw.length];
        var n = 0;

        for (var i = 0; i < raw.length; i += 2)
            if (n == 0 || Math.hypot(raw[i] - kept[n - 2], raw[i + 1] - kept[n - 1]) > 0.01) {
                kept[n++] = raw[i];
                kept[n++] = raw[i + 1];
            }

        // A line needs two.
        points = n >= 4 ? java.util.Arrays.copyOf(kept, n) : new float[] { raw[0], raw[1], raw[0] + 0.02F, raw[1] };
        across = new float[points.length];
        along = new float[points.length / 2];
        float x1 = Float.MAX_VALUE, y1 = Float.MAX_VALUE, x2 = -Float.MAX_VALUE, y2 = -Float.MAX_VALUE;

        for (var i = 0; i < along.length; i++) {
            float x = points[2 * i], y = points[2 * i + 1];
            x1 = Math.min(x1, x);
            y1 = Math.min(y1, y);
            x2 = Math.max(x2, x);
            y2 = Math.max(y2, y);
            int before = Math.max(0, i - 1), after = Math.min(along.length - 1, i + 1);
            float dx = points[2 * after] - points[2 * before], dy = points[2 * after + 1] - points[2 * before + 1];
            var length = Math.max(0.0001F, (float) Math.hypot(dx, dy));
            across[2 * i] = dy / length;
            across[2 * i + 1] = -dx / length;
            along[i] = i == 0 ? 0 : along[i - 1] + (float) Math.hypot(x - points[2 * i - 2], y - points[2 * i - 1]);
        }

        minX = x1;
        minY = y1;
        maxX = x2;
        maxY = y2;
    }

    float length() {
        return along[along.length - 1];
    }

    boolean near(double x, double y, double reach) {
        return x > minX - reach && x < maxX + reach && y > minY - reach && y < maxY + reach;
    }

    float[] middle() {
        var i = piece(0, length() / 2);
        var part = (length() / 2 - along[i]) / (along[i + 1] - along[i]);
        return new float[] { Mth.lerp(part, points[2 * i], points[2 * i + 2]), Mth.lerp(part, points[2 * i + 1], points[2 * i + 3]) };
    }

    /** The piece in which that place lies, searched from piece {@code from} on. */
    private int piece(int from, float at) {
        while (from < along.length - 2 && along[from + 1] <= at)
            from++;

        return from;
    }

    /** @param aside how far beside the way itself, for several strands next to each other */
    void ribbon(GuiGraphics g, float width, float aside, int color) {
        var matrix = g.pose().last().pose();
        var buffer = g.bufferSource().getBuffer(RenderType.gui());

        for (var i = 0; i < along.length - 1; i++)
            quad(matrix, buffer, i, 0, 1, width / 2, aside, color);
    }

    /** Pieces {@code on} long, one every {@code step}, moved along by {@code shift}. */
    void dashes(GuiGraphics g, float width, float aside, float on, float step, float shift, int color) {
        var matrix = g.pose().last().pose();
        var buffer = g.bufferSource().getBuffer(RenderType.gui());
        var piece = 0;

        for (var start = shift - step; start < length(); start += step) {
            float at = Math.max(0, start), end = Math.min(length(), start + on);

            while (at < end) {
                piece = piece(piece, at);
                var span = along[piece + 1] - along[piece];
                var next = piece == along.length - 2 ? end : Math.min(end, along[piece + 1]);
                quad(matrix, buffer, piece, (at - along[piece]) / span, (next - along[piece]) / span, width / 2, aside, color);

                if (next <= at)
                    break;

                at = next;
            }
        }
    }

    private void quad(Matrix4f matrix, VertexConsumer buffer, int i, float from, float to, float half, float aside, int color) {
        int a = 2 * i, b = a + 2;
        float ax = Mth.lerp(from, points[a], points[b]), ay = Mth.lerp(from, points[a + 1], points[b + 1]);
        float bx = Mth.lerp(to, points[a], points[b]), by = Mth.lerp(to, points[a + 1], points[b + 1]);
        float anx = Mth.lerp(from, across[a], across[b]), any = Mth.lerp(from, across[a + 1], across[b + 1]);
        float bnx = Mth.lerp(to, across[a], across[b]), bny = Mth.lerp(to, across[a + 1], across[b + 1]);
        float left = aside + half, right = aside - half;
        buffer.addVertex(matrix, ax + anx * left, ay + any * left, 0).setColor(color);
        buffer.addVertex(matrix, ax + anx * right, ay + any * right, 0).setColor(color);
        buffer.addVertex(matrix, bx + bnx * right, by + bny * right, 0).setColor(color);
        buffer.addVertex(matrix, bx + bnx * left, by + bny * left, 0).setColor(color);
    }
}
