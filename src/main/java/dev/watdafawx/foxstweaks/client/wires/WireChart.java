package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import com.mojang.blaze3d.systems.RenderSystem;

import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * The drawing half of the chart: where boxes and wires are, how they look, and what is under the mouse. Positions of
 * boxes are chart units; at zoom 1 a unit is a GUI pixel. The view is kept while the game runs, so the chart reopens
 * where the player left it.
 */
final class WireChart {
    static final int BOX_W = 128, BOX_H = 30;
    private static final int PORT = 7, GRID = 32;
    /** What the chart lies on. The wire colours only tell apart on a dark ground, so the light theme gets one too. */
    private static final int GROUND = 0xFF242833, PULL = 0xFFFFCA69, PORT_COLOR = 0xFF6EFF92;
    private static final int[] KIND = { 0xFF6BD4FF, 0xFFD79BFF, 0xFFFFC071 };

    private static double panX, panY, zoom, lastScale;
    private static int lastW, lastH;

    /** One wire as drawn: its line as x,y pairs in chart units, and the middle of its label once placed. */
    private static final class Line {
        final Wire wire;
        final float[] points;
        float labelX, labelY, labelW;

        Line(Wire wire, float[] points) {
            this.wire = wire;
            this.points = points;
        }
    }

    /** Boxes being dragged, and by how much; they are not saved until the mouse is let go. */
    Set<Integer> moving = Set.of();
    double moveX, moveY;

    private final Font font = Minecraft.getInstance().font;
    private final int[] kindColors = new int[KIND.length];
    private final List<Line> lines = new ArrayList<>();
    private GuiKitTheme theme;
    private WireSnapshot data;
    private int ground, quiet, warn, bad;
    private int x, y, w, h;

    void theme(GuiKitTheme value) {
        theme = value;

        ground = value.dark ? value.wellBg : GROUND;

        for (var i = 0; i < KIND.length; i++)
            kindColors[i] = GuiKitTheme.ensureContrast(KIND[i], ground, 4.5);

        quiet = GuiKitTheme.ensureContrast(0xFF9AA3B8, ground, 4.5);
        warn = GuiKitTheme.ensureContrast(0xFFFFC04A, ground, 4.5);
        bad = GuiKitTheme.ensureContrast(0xFFFF7D7D, ground, 4.5);
    }

    void area(int left, int top, int width, int height) {
        x = left;
        y = top;
        w = width;
        h = height;
        var scale = Minecraft.getInstance().getWindow().getGuiScale();
        var resized = width != lastW || height != lastH || scale != lastScale;
        lastW = width;
        lastH = height;
        lastScale = scale;

        if (resized || data != null && graph().boxes().values().stream().noneMatch(this::visible))
            fit();
    }

    void data(WireSnapshot value) {
        data = value;
    }

    private WireGraph graph() {
        return data.graph();
    }

    int color(Kind kind) {
        return kindColors[kind.ordinal()];
    }

    int color(Status status) {
        return switch (status) {
            case FULL -> warn;
            case UNLOADED -> bad;
            default -> quiet;
        };
    }

    /** The same on a list row, which is light in the light theme. */
    int rowColor(Status status) {
        return status == Status.FULL || status == Status.UNLOADED ? GuiKitTheme.ensureContrast(color(status), theme.rowBg, 4.5) : theme.rowMuted;
    }

    int quiet() {
        return quiet;
    }

    // ---- the view

    /** Zoom steps at which one font pixel is a whole number of screen pixels, so text stays sharp; two smaller ones for big charts. */
    private static List<Double> levels() {
        var scale = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
        List<Double> levels = new ArrayList<>(List.of(0.25 / scale, 0.5 / scale));

        for (var i = 1; i <= Math.max(2, 2 * scale); i++)
            levels.add((double) i / scale);

        return levels;
    }

    private static double nearest(double value) {
        return levels().stream().min((a, b) -> Double.compare(Math.abs(a - value), Math.abs(b - value))).orElse(1.0);
    }

    /** One step in or out, keeping what is under the mouse in place. */
    void zoom(int steps, double mouseX, double mouseY) {
        var levels = levels();
        var next = levels.get(Mth.clamp(levels.indexOf(nearest(zoom)) + steps, 0, levels.size() - 1));
        var atX = chartX(mouseX);
        var atY = chartY(mouseY);
        zoom = next;
        panX = atX - (mouseX - x) / zoom;
        panY = atY - (mouseY - y) / zoom;
    }

    void pan(double dx, double dy) {
        panX -= dx / zoom;
        panY -= dy / zoom;
    }

    /** Shows every box, at most at full size. */
    void fit() {
        zoom = 1;
        panX = panY = 0;

        if (data == null || graph().boxes().isEmpty() || w <= 0 || h <= 0)
            return;

        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;

        for (var box : graph().boxes().values()) {
            minX = Math.min(minX, box.x() - 10);
            minY = Math.min(minY, box.y() - 14);
            maxX = Math.max(maxX, box.x() + BOX_W + 10);
            maxY = Math.max(maxY, box.y() + BOX_H + 28);
        }

        var levels = levels();
        zoom = levels.getFirst();

        for (var level : levels)
            if (level <= 1 && (maxX - minX) * level <= w && (maxY - minY) * level <= h)
                zoom = level;

        panX = (minX + maxX) / 2 - w / 2.0 / zoom;
        panY = (minY + maxY) / 2 - h / 2.0 / zoom;
    }

    /** Whole screen pixels, or the text would blur while panning. */
    private double snapped(double guiPixels) {
        var scale = Minecraft.getInstance().getWindow().getGuiScale();
        return Math.round(guiPixels * scale) / scale;
    }

    private double originX() {
        return snapped(x - panX * zoom);
    }

    private double originY() {
        return snapped(y - panY * zoom);
    }

    double chartX(double screenX) {
        return (screenX - originX()) / zoom;
    }

    double chartY(double screenY) {
        return (screenY - originY()) / zoom;
    }

    double screenX(double chartX) {
        return originX() + chartX * zoom;
    }

    double screenY(double chartY) {
        return originY() + chartY * zoom;
    }

    boolean inside(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    float boxX(Box box) {
        return (float) (box.x() + (moving.contains(box.id()) ? moveX : 0));
    }

    float boxY(Box box) {
        return (float) (box.y() + (moving.contains(box.id()) ? moveY : 0));
    }

    private boolean visible(Box box) {
        return screenX(box.x() + BOX_W) > x && screenX(box.x()) < x + w && screenY(box.y() + BOX_H) > y && screenY(box.y()) < y + h;
    }

    // ---- what is under the mouse

    @Nullable
    Box boxAt(double mouseX, double mouseY) {
        double cx = chartX(mouseX), cy = chartY(mouseY);
        Box found = null;

        // The last one drawn lies on top.
        for (var box : graph().boxes().values())
            if (cx >= boxX(box) && cx < boxX(box) + BOX_W && cy >= boxY(box) && cy < boxY(box) + BOX_H)
                found = box;

        return found;
    }

    /** The box whose right port is here. Easier to hit than it looks, and never smaller than a few screen pixels. */
    @Nullable
    Box portAt(double mouseX, double mouseY) {
        var reach = Math.max(PORT, 5 / zoom);
        Box found = null;

        for (var box : graph().boxes().values())
            if (Math.abs(chartX(mouseX) - boxX(box) - BOX_W) <= reach && Math.abs(chartY(mouseY) - boxY(box) - BOX_H / 2.0) <= reach)
                found = box;

        return found;
    }

    /** As of the last frame. */
    @Nullable
    Wire wireAt(double mouseX, double mouseY) {
        double cx = chartX(mouseX), cy = chartY(mouseY), best = 5 / zoom;
        Wire found = null;

        for (var line : lines) {
            if (line.labelW > 0 && Math.abs(cx - line.labelX) <= line.labelW / 2 && Math.abs(cy - line.labelY) <= 6)
                return line.wire;

            for (var i = 0; i + 3 < line.points.length; i += 2) {
                var distance = distance(cx, cy, line.points[i], line.points[i + 1], line.points[i + 2], line.points[i + 3]);

                if (distance < best) {
                    best = distance;
                    found = line.wire;
                }
            }
        }

        return found;
    }

    private static double distance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay, length = dx * dx + dy * dy;
        var t = length == 0 ? 0 : Mth.clamp(((px - ax) * dx + (py - ay) * dy) / length, 0, 1);
        return Math.hypot(px - ax - t * dx, py - ay - t * dy);
    }

    List<Integer> boxesIn(double x1, double y1, double x2, double y2) {
        double left = chartX(Math.min(x1, x2)), right = chartX(Math.max(x1, x2));
        double top = chartY(Math.min(y1, y2)), bottom = chartY(Math.max(y1, y2));
        return graph().boxes().values().stream()
                .filter(b -> b.x() < right && b.x() + BOX_W > left && b.y() < bottom && b.y() + BOX_H > top).map(Box::id).toList();
    }

    /** Screen position of a wire's label, or null when it has none this frame. */
    double @Nullable [] labelAt(int wire) {
        return lines.stream().filter(l -> l.wire.id() == wire && l.labelW > 0).findFirst()
                .map(l -> new double[] { screenX(l.labelX), screenY(l.labelY) }).orElse(null);
    }

    // ---- lines

    private static void curve(List<Float> into, double x1, double y1, double c1x, double c1y, double c2x, double c2y, double x2, double y2, int steps) {
        for (var i = 0; i <= steps; i++) {
            double t = (double) i / steps, u = 1 - t;
            into.add((float) (u * u * u * x1 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x2));
            into.add((float) (u * u * u * y1 + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y2));
        }
    }

    /** @param lane which of several wires between the same two boxes this is, so they do not lie on each other */
    private float[] route(Box from, Box to, int lane) {
        double x1 = boxX(from) + BOX_W, y1 = boxY(from) + BOX_H / 2.0, x2 = boxX(to), y2 = boxY(to) + BOX_H / 2.0;
        List<Float> points = new ArrayList<>();

        if (x2 > x1 + 16) {
            var bend = Math.max(28, (x2 - x1) / 2);
            var bulge = lane * 22;
            curve(points, x1, y1, x1 + bend, y1 + bulge, x2 - bend, y2 + bulge, x2, y2, 24);
        } else {
            // A way back runs below both boxes.
            var low = Math.max(y1, y2) + BOX_H / 2.0 + 12 + lane * 13;
            curve(points, x1, y1, x1 + 34, y1, x1 + 28, low, x1 - 16, low, 12);
            curve(points, x2 + 16, low, x2 - 28, low, x2 - 34, y2, x2, y2, 12);
        }

        var out = new float[points.size()];

        for (var i = 0; i < out.length; i++)
            out[i] = points.get(i);

        return out;
    }

    private void layoutLines() {
        lines.clear();
        Map<Long, Integer> lanes = new HashMap<>();

        for (var wire : graph().wires().values()) {
            var from = graph().boxes().get(wire.from());
            var to = graph().boxes().get(wire.to());

            if (from == null || to == null)
                continue;

            var lane = lanes.merge((long) wire.from() << 32 | wire.to(), 1, Integer::sum) - 1;
            var points = route(from, to, lane);
            var line = new Line(wire, points);

            if (onScreen(points))
                lines.add(line);
        }
    }

    private boolean onScreen(float[] points) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

        for (var i = 0; i < points.length; i += 2) {
            minX = Math.min(minX, points[i]);
            maxX = Math.max(maxX, points[i]);
            minY = Math.min(minY, points[i + 1]);
            maxY = Math.max(maxY, points[i + 1]);
        }

        return screenX(maxX) >= x && screenX(minX) <= x + w && screenY(maxY) >= y && screenY(minY) <= y + h;
    }

    /** The point that far along the line, 0 to 1. */
    private static float[] along(float[] points, double t) {
        var at = Mth.clamp(t, 0, 1) * (points.length / 2 - 1);
        var i = Math.min((int) at, points.length / 2 - 2);
        var part = (float) (at - i);
        return new float[] { Mth.lerp(part, points[2 * i], points[2 * i + 2]), Mth.lerp(part, points[2 * i + 1], points[2 * i + 3]) };
    }

    /** A line of any slope; {@code fill} only does upright rectangles. */
    private static void stroke(GuiGraphics g, float[] points, float width, int color) {
        var matrix = g.pose().last().pose();
        var buffer = g.bufferSource().getBuffer(RenderType.gui());
        var half = width / 2;

        for (var i = 0; i + 3 < points.length; i += 2) {
            float ax = points[i], ay = points[i + 1], bx = points[i + 2], by = points[i + 3];
            var length = (float) Math.hypot(bx - ax, by - ay);

            if (length < 0.001F)
                continue;

            // Each piece runs a little into the next, or the joints of a thick line would gape.
            float dx = (bx - ax) / length * half, dy = (by - ay) / length * half;
            ax -= dx * 0.4F;
            ay -= dy * 0.4F;
            bx += dx * 0.4F;
            by += dy * 0.4F;
            buffer.addVertex(matrix, ax + dy, ay - dx, 0).setColor(color);
            buffer.addVertex(matrix, ax - dy, ay + dx, 0).setColor(color);
            buffer.addVertex(matrix, bx - dy, by + dx, 0).setColor(color);
            buffer.addVertex(matrix, bx + dy, by - dx, 0).setColor(color);
        }
    }

    // ---- drawing

    /** Mixed into the ground instead of see-through: the pieces of a line overlap, which would show as beads. */
    private int faded(int color, float strength) {
        return FastColor.ARGB32.lerp(strength, ground, color) | 0xFF000000;
    }

    /**
     * @param hot    the wire pointed at here or in the route list; the others step back
     * @param wiring the box a new wire is being pulled from, or null
     */
    void render(GuiGraphics g, int mouseX, int mouseY, Set<Integer> selected, int selectedWire, int hot, @Nullable Box wiring) {
        theme.drawInsetFrame(g, x, y, w, h, ground);
        g.enableScissor(x, y, x + w, y + h);
        layoutLines();
        g.pose().pushPose();
        g.pose().translate(originX(), originY(), 0);
        g.pose().scale((float) zoom, (float) zoom, 1);
        grid(g);

        for (var front : new boolean[] { false, true })
            for (var line : lines) {
                var lit = line.wire.id() == hot || line.wire.id() == selectedWire;

                if (lit == front)
                    line(g, line, lit, hot >= 0 && line.wire.id() != hot);
            }

        g.flush();
        var target = wiring == null ? null : boxAt(mouseX, mouseY);
        List<Box> drawn = new ArrayList<>();

        for (var box : graph().boxes().values()) {
            if (!moving.contains(box.id()) && !visible(box))
                continue;

            // The item of a covered box would shine through the one on top.
            if (drawn.stream().anyMatch(b -> Math.abs(boxX(b) - boxX(box)) < BOX_W + 6 && Math.abs(boxY(b) - boxY(box)) < BOX_H + 6))
                clearDepth(g);

            box(g, box, selected.contains(box.id()), target != null && target != wiring && target == box, wiring == null && portAt(mouseX, mouseY) == box);
            drawn.add(box);
        }

        clearDepth(g);

        if (readable())
            labels(g, drawn, selectedWire, hot);

        if (wiring != null) {
            float x1 = boxX(wiring) + BOX_W, y1 = boxY(wiring) + BOX_H / 2F;
            stroke(g, new float[] { x1, y1, (float) chartX(mouseX), (float) chartY(mouseY) }, (float) (2 / zoom), PULL);
        }

        g.pose().popPose();
        g.flush();
        g.disableScissor();
    }

    private static void clearDepth(GuiGraphics g) {
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** Below one screen pixel per font pixel, text is only noise. */
    private boolean readable() {
        return zoom * Minecraft.getInstance().getWindow().getGuiScale() >= 0.99;
    }

    private void grid(GuiGraphics g) {
        if (GRID * zoom < 10)
            return;

        var dot = faded(quiet, 0.3F);

        for (var gx = Mth.floor(chartX(x) / GRID) * GRID; gx < chartX(x + w); gx += GRID)
            for (var gy = Mth.floor(chartY(y) / GRID) * GRID; gy < chartY(y + h); gy += GRID)
                g.fill(gx, gy, gx + 1, gy + 1, dot);
    }

    private void line(GuiGraphics g, Line line, boolean lit, boolean dim) {
        var status = WireLook.status(data.status(), line.wire);
        var color = faded(status == Status.OFF ? quiet : color(line.wire.kind()), dim ? 0.18F : lit ? 1 : 0.75F);
        stroke(g, line.points, (float) ((lit ? 3 : 1.6) / zoom), color);

        // The arrow head, at the box it feeds.
        var n = line.points.length;
        float endX = line.points[n - 2], endY = line.points[n - 1];

        for (var i = 0; i < 5; i++)
            stroke(g, new float[] { endX - 2 - i, endY - 0.8F * i - 0.6F, endX - 2 - i, endY + 0.8F * i + 0.6F }, 1.2F, color);

        if (status != Status.MOVING || dim)
            return;

        for (var i = 0; i < 3; i++) {
            var at = along(line.points, (Util.getMillis() % 2400 / 2400.0 + i / 3.0) % 1);
            stroke(g, new float[] { at[0] - 2, at[1], at[0] + 2, at[1] }, 4, 0xFFFFFFFF);
        }
    }

    private void labels(GuiGraphics g, List<Box> boxes, int selectedWire, int hot) {
        List<float[]> taken = new ArrayList<>();
        boxes.forEach(b -> taken.add(new float[] { boxX(b) + BOX_W / 2F, boxY(b) + BOX_H / 2F, BOX_W / 2F, BOX_H / 2F }));

        for (var line : lines) {
            var wire = line.wire;
            var dim = hot >= 0 && wire.id() != hot;
            var lit = wire.id() == hot || wire.id() == selectedWire;
            var status = WireLook.status(data.status(), wire);
            var what = cut(WireLook.what(wire).getString() + (wire.keep() > 0 ? " *" : ""), 92);
            var why = WireLook.speaks(status) ? " " + WireLook.text("status." + WireLook.lower(status)).getString() : "";
            var width = font.width(what) + font.width(why) + 6;
            place(line, width, taken);

            if (dim)
                continue;

            int left = Math.round(line.labelX - width / 2F), top = Math.round(line.labelY) - 6;
            var color = status == Status.OFF ? quiet : color(wire.kind());
            g.fill(left, top, left + width, top + 12, lit ? color : faded(color, 0.6F));
            g.fill(left + 1, top + 1, left + width - 1, top + 11, ground);
            g.drawString(font, what, left + 3, top + 2, color, false);
            g.drawString(font, why, left + 3 + font.width(what), top + 2, color(status), false);
        }
    }

    private static final double[] SPOTS = { 0.5, 0.42, 0.58, 0.34, 0.66, 0.26, 0.74, 0.18, 0.82 };
    private static final int[] SHIFTS = { 0, -14, 14, -28, 28 };

    /** Puts the label on its line, near the middle, where it covers no box and no other label if there is such a place. */
    private void place(Line line, int width, List<float[]> taken) {
        var best = Float.MAX_VALUE;

        // On the line if at all possible, else right above or below it.
        for (var i = 0; i < SPOTS.length * SHIFTS.length; i++) {
            var at = along(line.points, SPOTS[i % SPOTS.length]);
            at[1] += SHIFTS[i / SPOTS.length];
            // Out of the view is as bad as covered.
            var covered = 12 * (Math.max(0, (float) chartX(x) + width / 2F - at[0]) + Math.max(0, at[0] + width / 2F - (float) chartX(x + w)));

            for (var other : taken) {
                var overX = width / 2F + other[2] + 2 - Math.abs(at[0] - other[0]);
                var overY = 6 + other[3] + 1 - Math.abs(at[1] - other[1]);

                if (overX > 0 && overY > 0)
                    covered += Math.min(overX, width) * Math.min(overY, 12);
            }

            if (covered < best) {
                best = covered;
                line.labelX = at[0];
                line.labelY = at[1];
            }

            if (covered == 0)
                break;
        }

        line.labelW = width;
        taken.add(new float[] { line.labelX, line.labelY, width / 2F, 6 });
    }

    private void box(GuiGraphics g, Box box, boolean selected, boolean target, boolean portHot) {
        var graph = graph();
        g.pose().pushPose();
        g.pose().translate(boxX(box), boxY(box), 0);
        var edge = target ? PULL : selected ? theme.rowSelBorder : quiet;

        // A group looks like a small pile.
        if (box.nodes().size() > 1) {
            g.fill(4, -4, BOX_W + 4, BOX_H - 4, edge);
            g.fill(5, -3, BOX_W + 3, BOX_H - 5, ground);
        }

        g.fill(0, 0, BOX_W, BOX_H, edge);
        var inset = selected || target ? 2 : 1;
        g.fill(inset, inset, BOX_W - inset, BOX_H - inset, selected ? theme.rowSelBg : theme.rowBg);
        port(g, 0, 5, ground, edge);
        port(g, BOX_W, portHot ? PORT + 2 : PORT, portHot ? PULL : PORT_COLOR, ground);
        g.pose().pushPose();
        // Items are drawn 150 in front; kept near their box, so lines and labels can go over them.
        g.pose().translate(0, 0, -130);
        ItemStack icon = WireLook.icon(graph, box);

        if (!icon.isEmpty())
            g.renderItem(icon, 7, 7);

        g.pose().popPose();
        var text = selected ? theme.rowSelText : theme.rowText;

        if (icon.isEmpty())
            g.drawString(font, "?", 12, 11, text, false);

        if (readable()) {
            var gone = box.nodes().stream().filter(data.unloaded()::contains).count();
            var small = gone == 0 ? WireLook.subtitle(graph, box) : box.nodes().size() == 1 ? WireLook.text("unloaded")
                    : WireLook.text("unloaded.some", gone, box.nodes().size());
            var smallColor = selected ? theme.rowSelText : gone > 0 ? GuiKitTheme.ensureContrast(bad, theme.rowBg, 4.5) : theme.rowMuted;
            g.drawString(font, cut(WireLook.title(graph, box).getString(), BOX_W - 36), 27, 6, text, false);
            g.drawString(font, cut(small.getString(), BOX_W - 36), 27, 17, smallColor, false);
        }

        g.pose().popPose();
    }

    private static void port(GuiGraphics g, int centre, int size, int fill, int edge) {
        int left = centre - size / 2, top = BOX_H / 2 - size / 2;
        g.fill(left, top + 1, left + size, top + size - 1, edge);
        g.fill(left + 1, top, left + size - 1, top + size, edge);
        g.fill(left + 1, top + 1, left + size - 1, top + size - 1, fill);
    }

    String cut(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("\u2026")) + "\u2026";
    }
}
