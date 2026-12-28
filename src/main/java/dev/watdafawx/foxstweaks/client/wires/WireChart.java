package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * The overview: every box in columns by flow, one line per pair of boxes, and what is under the mouse. Positions of
 * boxes are chart units; at zoom 1 a unit is a GUI pixel. The view is kept while the game runs, so the chart reopens
 * where the player left it.
 */
final class WireChart {
    static final int BOX_W = 128, BOX_H = 30;
    private static final int PORT = 7;
    /** What the chart lies on. The wire colours only tell apart on a dark ground, so the light theme gets one too. */
    private static final int GROUND = 0xFF242833, PORT_COLOR = 0xFF6EFF92;
    /** A wire that is being pulled, and what it would reach. */
    static final int PULL = 0xFFFFCA69;
    /** The colours of {@link Kind}, also in the world. */
    static final int[] KIND = { 0xFF6BD4FF, 0xFFD79BFF, 0xFFFFC071, 0xFFC4E858, 0xFFFF86B6, 0xFFFF5A4A };

    private static double panX, panY, zoom, lastScale;
    private static int lastW, lastH;

    /** All wires from one box to another, drawn as one line of x,y pairs in chart units. {@code back}: against the flow. */
    record Line(int from, int to, List<Wire> wires, float[] points, boolean back) {
    }

    /** Bent arrow of a box that also sends something back. */
    private static final String[] BACK = { "...#.....", "..##.....", ".#######.", "..##...##", "...#....#", ".......##", ".....###." };

    /** Boxes being dragged, and by how much; they are not saved until the mouse is let go. */
    Set<Integer> moving = Set.of();
    double moveX, moveY;

    private final Font font = Minecraft.getInstance().font;
    private final int[] kindColors = new int[KIND.length];
    private final List<Line> lines = new ArrayList<>();
    /** The worst that is wrong with what a box gets, and with what it sends back. */
    private final Map<Integer, Status> stuck = new HashMap<>(), stuckBack = new HashMap<>();
    private final Set<Integer> returning = new HashSet<>();
    /** Also draws the wires that run backwards. */
    boolean all;
    private WireLayout layout;
    private Object layoutKey;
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
        arrange();
    }

    /** After every change of the graph, before anything asks where a box is. */
    private void arrange() {
        var key = WireLayout.key(graph());

        if (key.equals(layoutKey))
            return;

        layoutKey = key;
        layout = new WireLayout(graph());
    }

    /** Runs against the flow, so the overview only hints at it. */
    boolean isReturn(Wire wire) {
        return layout.isReturn(wire.from(), wire.to());
    }

    boolean hasReturns() {
        return graph().wires().values().stream().anyMatch(this::isReturn);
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
            case UNLOADED, PAUSED, NO_PATTERN, MISSING, NO_CPU, CANCELLED -> bad;
            default -> quiet;
        };
    }

    /** The same on a list row, which is light in the light theme. */
    int rowColor(Status status) {
        return WireLook.problem(status) ? GuiKitTheme.ensureContrast(color(status), theme.rowBg, 4.5) : theme.rowMuted;
    }

    int quiet() {
        return quiet;
    }

    // ---- the view

    /** Zoom steps at which one font pixel is a whole number of screen pixels, so text stays sharp; two smaller ones for big charts. */
    static List<Double> levels() {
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
            minX = Math.min(minX, layout.x(box) - 14);
            minY = Math.min(minY, layout.y(box) - 14);
            maxX = Math.max(maxX, layout.x(box) + BOX_W + 14);
            maxY = Math.max(maxY, layout.y(box) + BOX_H + 14);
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
        return (float) (layout.x(box) + (moving.contains(box.id()) ? moveX : 0));
    }

    float boxY(Box box) {
        return (float) (layout.y(box) + (moving.contains(box.id()) ? moveY : 0));
    }

    private boolean visible(Box box) {
        double left = boxX(box), top = boxY(box);
        return screenX(left + BOX_W) > x && screenX(left) < x + w && screenY(top + BOX_H) > y && screenY(top) < y + h;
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

    /** The line under the mouse, as of the last frame. */
    @Nullable
    Line lineAt(double mouseX, double mouseY) {
        double cx = chartX(mouseX), cy = chartY(mouseY), best = 5 / zoom;
        Line found = null;

        for (var line : lines) {
            if (line.back && !all)
                continue;

            for (var i = 0; i + 3 < line.points.length; i += 2) {
                var distance = distance(cx, cy, line.points[i], line.points[i + 1], line.points[i + 2], line.points[i + 3]);

                if (distance < best) {
                    best = distance;
                    found = line;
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
                .filter(b -> boxX(b) < right && boxX(b) + BOX_W > left && boxY(b) < bottom && boxY(b) + BOX_H > top).map(Box::id).toList();
    }

    /** Screen position of the middle of the line between two boxes, or null when none is drawn. */
    double @Nullable [] lineMiddle(int from, int to) {
        return lines.stream().filter(l -> l.from == from && l.to == to && (all || !l.back)).findFirst().map(l -> {
            var at = along(l.points, 0.5);
            return new double[] { screenX(at[0]), screenY(at[1]) };
        }).orElse(null);
    }

    /** Drawn lines that run under a box they do not belong to. For the check. */
    List<String> crossings() {
        List<String> found = new ArrayList<>();

        for (var line : lines)
            for (var box : graph().boxes().values()) {
                if (line.back || box.id() == line.from || box.id() == line.to)
                    continue;

                for (var i = 0; i < line.points.length; i += 2)
                    if (line.points[i] > boxX(box) && line.points[i] < boxX(box) + BOX_W && line.points[i + 1] > boxY(box) && line.points[i + 1] < boxY(box) + BOX_H) {
                        found.add(line.from + " to " + line.to + " under " + box.id());
                        break;
                    }
            }

        return found;
    }

    // ---- lines

    private static void curve(List<Float> into, double x1, double y1, double c1x, double c1y, double c2x, double c2y, double x2, double y2, int steps) {
        for (var i = 0; i <= steps; i++) {
            double t = (double) i / steps, u = 1 - t;
            into.add((float) (u * u * u * x1 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x2));
            into.add((float) (u * u * u * y1 + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y2));
        }
    }

    private static void sweep(List<Float> into, double x1, double y1, double x2, double y2) {
        var middle = (x1 + x2) / 2;
        curve(into, x1, y1, middle, y1, middle, y2, x2, y2, 24);
    }

    private float[] route(Box from, Box to, boolean back) {
        double x1 = boxX(from) + BOX_W, y1 = boxY(from) + BOX_H / 2.0, x2 = boxX(to), y2 = boxY(to) + BOX_H / 2.0;
        List<Float> points = new ArrayList<>();

        if (back && x2 + BOX_W + 16 < x1 - BOX_W) {
            // Below the way there, or the two would lie on each other.
            sweep(points, x1 - BOX_W, y1 + 9, x2 + BOX_W, y2 + 9);
        } else if (x2 > x1 + 16) {
            double atX = x1, atY = y1;

            for (var pass : layout.passes(from, to)) {
                sweep(points, atX, atY, pass[0], pass[1]);
                atX = pass[0] + BOX_W;
                atY = pass[1];
            }

            sweep(points, atX, atY, x2, y2);
        } else {
            // The player put the target left of the source: around both boxes.
            var low = Math.max(y1, y2) + BOX_H / 2.0 + 12;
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
        stuck.clear();
        stuckBack.clear();
        returning.clear();
        Map<Long, List<Wire>> pairs = new LinkedHashMap<>();

        for (var wire : graph().wires().values())
            if (graph().boxes().containsKey(wire.from()) && graph().boxes().containsKey(wire.to()))
                pairs.computeIfAbsent(WireLayout.pair(wire.from(), wire.to()), k -> new ArrayList<>()).add(wire);

        for (var wires : pairs.values()) {
            int from = wires.getFirst().from(), to = wires.getFirst().to();
            var back = layout.isReturn(from, to);
            var points = route(graph().boxes().get(from), graph().boxes().get(to), back);
            var line = new Line(from, to, wires, points, back);
            var wrong = problem(line);

            if (back)
                returning.add(from);

            if (wrong != null)
                (back ? stuckBack : stuck).merge(back ? from : to, wrong, WireChart::worse);

            if (onScreen(points))
                lines.add(line);
        }
    }

    private static Status worse(Status a, Status b) {
        return a == Status.FULL ? b : a;
    }

    /** What is wrong on a line, or null. */
    private @Nullable Status problem(Line line) {
        return line.wires.stream().map(w -> WireLook.status(data.status(), w)).filter(WireLook::problem).reduce(WireChart::worse).orElse(null);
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
    static void stroke(GuiGraphics g, float[] points, float width, int color) {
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

    /** Every other few units of a line. */
    static void dashes(GuiGraphics g, float[] points, float width, int color) {
        final float on = 6, step = 11;
        var done = 0F;

        for (var i = 0; i + 3 < points.length; i += 2) {
            float ax = points[i], ay = points[i + 1], dx = points[i + 2] - ax, dy = points[i + 3] - ay;
            var length = (float) Math.hypot(dx, dy);

            for (var at = 0F; at < length;) {
                var phase = (done + at) % step;
                var next = Math.min(length, at + (phase < on ? on - phase : step - phase) + 0.01F);

                if (phase < on)
                    stroke(g, new float[] { ax + dx * at / length, ay + dy * at / length, ax + dx * next / length, ay + dy * next / length }, width, color);

                at = next;
            }

            done += length;
        }
    }

    /** An arrow head whose tip is there; {@code way} is 1 to the right and -1 to the left. */
    static void arrow(GuiGraphics g, float tipX, float tipY, int way, int color) {
        for (var i = 0; i < 5; i++)
            stroke(g, new float[] { tipX - way * i, tipY - 0.8F * i - 0.6F, tipX - way * i, tipY + 0.8F * i + 0.6F }, 1.2F, color);
    }

    // ---- drawing

    /** Mixed into the ground instead of see-through: the pieces of a line overlap, which would show as beads. */
    int faded(int color, float strength) {
        return FastColor.ARGB32.lerp(strength, ground, color) | 0xFF000000;
    }

    int ground() {
        return ground;
    }

    /**
     * @param hotBox  the box pointed at: its lines stand out, those that run backwards included; -1 for none
     * @param lit     the wire pointed at in the panel, or the one being edited; -1 for none
     * @param wiring  the box a new wire is being pulled from, or null
     * @param towards the wire runs from the mouse to that box
     */
    void render(GuiGraphics g, int mouseX, int mouseY, Set<Integer> selected, int hotBox, int lit, @Nullable Box wiring, boolean towards) {
        theme.drawInsetFrame(g, x, y, w, h, ground);
        g.enableScissor(x, y, x + w, y + h);
        layoutLines();
        g.pose().pushPose();
        g.pose().translate(originX(), originY(), 0);
        g.pose().scale((float) zoom, (float) zoom, 1);

        for (var front : new boolean[] { false, true })
            for (var line : lines) {
                var hot = line.from == hotBox || line.to == hotBox || line.wires.stream().anyMatch(w -> w.id() == lit);

                if (hot == front && (hot || all || !line.back))
                    line(g, line, hot, !hot && (hotBox >= 0 || lit >= 0));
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

        if (wiring != null) {
            float x1 = boxX(wiring) + (towards ? 0 : BOX_W), y1 = boxY(wiring) + BOX_H / 2F;
            stroke(g, new float[] { x1, y1, (float) chartX(mouseX), (float) chartY(mouseY) }, (float) (2 / zoom), PULL);
        }

        g.pose().popPose();
        g.flush();
        g.disableScissor();
    }

    static void clearDepth(GuiGraphics g) {
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** Below one screen pixel per font pixel, text is only noise. */
    private boolean readable() {
        return zoom * Minecraft.getInstance().getWindow().getGuiScale() >= 0.99;
    }

    private void line(GuiGraphics g, Line line, boolean hot, boolean dim) {
        var wrong = problem(line);
        var off = line.wires.stream().noneMatch(Wire::enabled);
        var strength = dim ? 0.2F : hot ? 1 : wrong != null ? 0.9F : line.back || off ? 0.4F : 0.6F;
        var color = faded(wrong != null ? color(wrong) : quiet, strength);
        var width = (float) ((hot ? 2.4 : 1.6) / Math.sqrt(Math.min(1, zoom)));

        if (line.back || off)
            dashes(g, line.points, width, color);
        else
            stroke(g, line.points, width, color);

        var n = line.points.length;
        arrow(g, line.points[n - 2], line.points[n - 1], line.points[n - 2] >= line.points[n - 4] ? 1 : -1, color);
    }

    private void box(GuiGraphics g, Box box, boolean selected, boolean target, boolean portHot) {
        var graph = graph();
        g.pose().pushPose();
        g.pose().translate(boxX(box), boxY(box), 0);
        var linked = WireLook.linked(graph, box);
        var edge = target ? PULL : selected ? theme.rowSelBorder : linked != null ? WireLook.color(linked.color(), ground) : faded(quiet, 0.75F);
        var size = WireLook.size(graph, box);

        // A group looks like a small pile.
        if (size > 1) {
            g.fill(3, -3, BOX_W + 3, BOX_H - 3, edge);
            g.fill(4, -2, BOX_W + 2, BOX_H - 4, ground);
        }

        g.fill(0, 0, BOX_W, BOX_H, edge);
        var inset = selected || target ? 2 : 1;
        g.fill(inset, inset, BOX_W - inset, BOX_H - inset, selected ? theme.rowSelBg : theme.rowBg);

        // Of another network: in that one's colour.
        if (linked != null)
            g.fill(1, 1, 5, BOX_H - 1, WireLook.color(linked.color(), ground));

        port(g, BOX_W, portHot ? PORT + 2 : PORT, portHot ? PULL : PORT_COLOR, ground);
        var text = selected ? theme.rowSelText : theme.rowText;
        icon(g, WireLook.icon(graph, box), 7, 7, text);

        if (readable()) {
            var gone = linked != null ? 0 : data.unloaded().stream().filter(box.nodes()::contains).count();
            var small = gone == 0 ? WireLook.subtitle(graph, box) : size == 1 ? WireLook.text("unloaded")
                    : WireLook.text("unloaded.some", gone, size);
            var title = WireLook.title(graph, box).getString();
            var level = Minecraft.getInstance().level;
            for (var node : WireLook.members(graph, box))
                if (level != null && !node.dimension().equals(level.dimension().location())) {
                    if (gone > 0) {
                        title = WireLook.dimension(node.dimension()).getString() + " · " + title;
                        break;
                    }
                    var detail = size == 1 && linked == null ? Component.literal(node.pos().toShortString()) : small;
                    small = WireLook.dimension(node.dimension()).copy().append(" · ").append(detail);
                    break;
                }
            var smallColor = selected ? theme.rowSelText : gone > 0 ? GuiKitTheme.ensureContrast(bad, theme.rowBg, 4.5) : theme.rowMuted;
            var back = returning.contains(box.id());
            g.drawString(font, cut(title, BOX_W - 36), 27, 6, text, false);
            g.drawString(font, cut(small.getString(), BOX_W - (back ? 50 : 36)), 27, 17, smallColor, false);

            if (back) {
                var wrong = stuckBack.get(box.id());
                back(g, BOX_W - 18, 17, wrong != null ? GuiKitTheme.ensureContrast(color(wrong), theme.rowBg, 4.5) : selected ? theme.rowSelText : backColor());
            }
        }

        // What does not arrive shows at the box that waits for it; what does not come back, at the one that sends it.
        var wrong = stuck.get(box.id());
        wrong = wrong == null ? stuckBack.get(box.id()) : wrong;

        if (wrong != null) {
            g.fill(BOX_W - 6, -5, BOX_W + 4, 5, ground);
            g.fill(BOX_W - 5, -4, BOX_W + 3, 4, color(wrong));
        }

        g.pose().popPose();
    }

    /** Items are drawn 150 in front; kept near their box, so lines and labels can go over them. */
    void icon(GuiGraphics g, ItemStack icon, int left, int top, int text) {
        if (icon.isEmpty()) {
            g.drawString(font, "?", left + 5, top + 4, text, false);
            return;
        }

        g.pose().pushPose();
        g.pose().translate(0, 0, -130);
        g.renderItem(icon, left, top);
        g.pose().popPose();
    }

    int backColor() {
        return GuiKitTheme.ensureContrast(KIND[0], theme.rowBg, 4.5);
    }

    static void back(GuiGraphics g, int left, int top, int color) {
        KitSprites.drawMask(g, BACK, left, top, color);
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
