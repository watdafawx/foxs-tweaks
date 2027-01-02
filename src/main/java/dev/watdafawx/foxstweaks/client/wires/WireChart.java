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
import net.minecraft.Util;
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
    static final int BOX_W = 96, BOX_H = 26;
    /** How far from a port a click still counts, in chart units. */
    private static final int PORT = 7;
    /** Between the boxes and the edge after {@link #fit}, and the strip below them that is left to the buttons and the legend. */
    private static final int MARGIN = 8, STRIP = 24;
    /** What the chart lies on. The wire colours only tell apart on a dark ground, so it and its cards are dark in every theme. */
    static final int GROUND = 0xFF1C1D27;
    private static final int GRID = 0xFF32344A;
    static final int IDLE = 0xFF7A7F98, CARD = 0xFF2C2E3E, CARD_EDGE = 0xFF4A4E66, CARD_TEXT = 0xFFF0F0F8, CARD_MUTED = 0xFFA0A4BC;
    static final int CARD_PICKED = 0xFF34516E, CARD_PICKED_EDGE = 0xFF9CD3FF;
    /** A light dash and the gap behind it, in GUI pixels, and how long it takes to run that far. */
    private static final float DASH = 4.5F, DASH_STEP = 12;
    private static final int DASH_MILLIS = 720;
    /** Something moved this long ago still counts as moving, or slow wires would blink with every snapshot. */
    private static final int MOVED_MILLIS = 2500;
    /** A wire that is being pulled, and what it would reach. */
    static final int PULL = 0xFFFFCA69;
    /** The colours of {@link Kind}, also in the world. */
    static final int[] KIND = { 0xFF6BD4FF, 0xFFD79BFF, 0xFFFFC071, 0xFFC4E858, 0xFFFF86B6, 0xFFFF5A4A, 0xFF19C9C4 };

    private static double panX, panY, zoom, lastScale;
    private static int lastW, lastH;
    /** Nobody has moved the view since it was fitted, so it is fitted again when the window's size changes. */
    private static boolean fitted;

    /** What one strand of a line says: the kind it stands for, and whether something runs, is stuck, or neither. */
    record Strand(int color, boolean moving, @Nullable Status wrong) {
    }

    /**
     * All wires from one box to another, drawn along one way in chart units: a strand for each kind that is moving or stuck, or a single
     * grey one. {@code back}: against the flow; {@code off}: all of them are switched off.
     */
    record Line(int from, int to, List<Wire> wires, WirePath path, boolean back, List<Strand> strands, boolean off) {
        float[] points() {
            return path.points;
        }

        @Nullable
        Status wrong() {
            return strands.stream().map(Strand::wrong).filter(java.util.Objects::nonNull).reduce(WireChart::worse).orElse(null);
        }
    }

    /** Bent arrow of a box that also sends something back. */
    private static final String[] BACK = { "...#.....", "..##.....", ".#######.", "..##...##", "...#....#", ".......##", ".....###." };

    /** Boxes being dragged, and by how much; they are not saved until the mouse is let go. */
    Set<Integer> moving = Set.of();
    double moveX, moveY;

    private final Font font = Minecraft.getInstance().font;
    private static final int[] KIND_COLORS = new int[KIND.length];
    private static final int QUIET = GuiKitTheme.ensureContrast(0xFF9CA0B8, GROUND, 4.5), WARN = GuiKitTheme.ensureContrast(0xFFFFC04A, GROUND, 4.5),
            BAD = GuiKitTheme.ensureContrast(0xFFFF7D7D, GROUND, 4.5);

    static {
        for (var i = 0; i < KIND.length; i++)
            KIND_COLORS[i] = GuiKitTheme.ensureContrast(KIND[i], GROUND, 4.5);
    }

    private final List<Line> lines = new ArrayList<>();
    /** What {@link #lines} were worked out for; they are kept until one of these changes. */
    private Object linesFor;
    private int version;
    /** When each wire was last seen moving. */
    private final Map<Integer, Long> moved = new HashMap<>();
    private java.util.UUID network;
    /** The kind that runs into and out of a box, as a colour; boxes without anything running are not in here. */
    private final Map<Integer, Integer> running = new HashMap<>();
    private final Set<Integer> fed = new HashSet<>(), feeding = new HashSet<>();
    /** The worst that is wrong with what a box gets, and with what it sends back. */
    private final Map<Integer, Status> stuck = new HashMap<>(), stuckBack = new HashMap<>();
    private final Set<Integer> returning = new HashSet<>();
    /** Also draws the wires that run backwards. */
    boolean all;
    private WireLayout layout;
    private Object layoutKey;
    private GuiKitTheme theme;
    private WireSnapshot data;
    private int x, y, w, h;

    void theme(GuiKitTheme value) {
        theme = value;
    }

    void area(int left, int top, int width, int height) {
        x = left;
        y = top;
        w = width;
        h = height;
        var scale = Minecraft.getInstance().getWindow().getGuiScale();
        var resized = width != lastW || height != lastH;

        // The middle of what the player looks at stays in the middle.
        if (resized && lastW > 0) {
            panX += (lastW - width) / 2.0 / zoom;
            panY += (lastH - height) / 2.0 / zoom;
        }

        var again = lastW == 0 || resized && fitted || scale != lastScale;
        lastW = width;
        lastH = height;
        lastScale = scale;

        if (again || data != null && graph().boxes().values().stream().noneMatch(this::visible))
            fit();
    }

    void data(WireSnapshot value) {
        data = value;
        version++;

        if (!value.info().id().equals(network)) {
            network = value.info().id();
            moved.clear();
        }

        var now = Util.getMillis();
        value.status().forEach((wire, status) -> {
            if (status == Status.MOVING)
                moved.put(wire, now);
        });
        arrange();
    }

    /** Something runs through it, or did a moment ago. */
    boolean moving(Wire wire) {
        var status = WireLook.status(data.status(), wire);
        return status == Status.MOVING || status != Status.OFF && !WireLook.problem(status) && Util.getMillis() - moved.getOrDefault(wire.id(), -10000L) < MOVED_MILLIS;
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

    static int color(Kind kind) {
        return KIND_COLORS[kind.ordinal()];
    }

    static int color(Status status) {
        return switch (status) {
            case FULL -> WARN;
            case UNLOADED, PAUSED, SLOT_GONE, NO_PATTERN, MISSING, NO_CPU, CANCELLED -> BAD;
            default -> QUIET;
        };
    }

    /** The same on a list row, which is light in the light theme. */
    int rowColor(Status status) {
        return WireLook.problem(status) ? GuiKitTheme.ensureContrast(color(status), theme.rowBg, 4.5) : theme.rowMuted;
    }

    static int quiet() {
        return QUIET;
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
        fitted = false;
        panX = atX - (mouseX - x) / zoom;
        panY = atY - (mouseY - y) / zoom;
    }

    void pan(double dx, double dy) {
        fitted = false;
        panX -= dx / zoom;
        panY -= dy / zoom;
    }

    /** Shows every box, at most at full size. */
    void fit() {
        zoom = 1;
        panX = panY = 0;
        fitted = true;

        if (data == null || graph().boxes().isEmpty() || w <= 0 || h <= 0)
            return;

        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;

        for (var box : graph().boxes().values()) {
            minX = Math.min(minX, layout.x(box) - MARGIN);
            minY = Math.min(minY, layout.y(box) - MARGIN);
            maxX = Math.max(maxX, layout.x(box) + BOX_W + MARGIN);
            maxY = Math.max(maxY, layout.y(box) + BOX_H + MARGIN);
        }

        // The buttons and the legend lie on the bottom of the chart.
        var room = Math.max(1, h - STRIP);
        var levels = levels();
        zoom = levels.getFirst();

        for (var level : levels)
            if (level <= 1 && (maxX - minX) * level <= w && (maxY - minY) * level <= room)
                zoom = level;

        panX = (minX + maxX) / 2 - w / 2.0 / zoom;
        panY = (minY + maxY) / 2 - room / 2.0 / zoom;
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
            if (line.back && !all || !line.path.near(cx, cy, best))
                continue;

            var points = line.points();

            for (var i = 0; i + 3 < points.length; i += 2) {
                var distance = distance(cx, cy, points[i], points[i + 1], points[i + 2], points[i + 3]);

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
            var at = l.path.middle();
            return new double[] { screenX(at[0]), screenY(at[1]) };
        }).orElse(null);
    }

    /** Drawn lines that run under a box they do not belong to. For the check. */
    List<String> crossings() {
        List<String> found = new ArrayList<>();

        layoutLines();

        for (var line : lines)
            for (var box : graph().boxes().values()) {
                if (line.back || box.id() == line.from || box.id() == line.to)
                    continue;

                var points = line.points();

                for (var i = 0; i < points.length; i += 2)
                    if (points[i] > boxX(box) && points[i] < boxX(box) + BOX_W && points[i + 1] > boxY(box) && points[i + 1] < boxY(box) + BOX_H) {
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
        curve(into, x1, y1, middle, y1, middle, y2, x2, y2, Mth.clamp((int) (Math.abs(x2 - x1) + Math.abs(y2 - y1)) / 6, 12, 48));
    }

    private WirePath route(Box from, Box to, boolean back) {
        double x1 = boxX(from) + BOX_W, y1 = boxY(from) + BOX_H / 2.0, x2 = boxX(to), y2 = boxY(to) + BOX_H / 2.0;
        List<Float> points = new ArrayList<>();

        if (back && x2 + BOX_W + 16 < x1 - BOX_W) {
            // Below the way there, or the two would lie on each other.
            sweep(points, x1 - BOX_W, y1 + 8, x2 + BOX_W, y2 + 8);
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

        return new WirePath(out);
    }

    /** Only when something changed: with hundreds of wires this is most of the work of a frame. */
    private void layoutLines() {
        // Moving wires fall back to idle on their own, a while after the last snapshot that saw them move.
        var key = List.of(version, moving, moveX, moveY, Util.getMillis() / 500);

        if (key.equals(linesFor))
            return;

        linesFor = key;
        lines.clear();
        stuck.clear();
        stuckBack.clear();
        returning.clear();
        running.clear();
        fed.clear();
        feeding.clear();
        Map<Long, List<Wire>> pairs = new LinkedHashMap<>();

        for (var wire : graph().wires().values())
            if (graph().boxes().containsKey(wire.from()) && graph().boxes().containsKey(wire.to()))
                pairs.computeIfAbsent(WireLayout.pair(wire.from(), wire.to()), k -> new ArrayList<>()).add(wire);

        for (var wires : pairs.values()) {
            int from = wires.getFirst().from(), to = wires.getFirst().to();
            var back = layout.isReturn(from, to);
            var line = new Line(from, to, wires, route(graph().boxes().get(from), graph().boxes().get(to), back), back, strands(wires),
                    wires.stream().noneMatch(Wire::enabled));
            var wrong = line.wrong();

            if (back)
                returning.add(from);
            else {
                feeding.add(from);
                fed.add(to);
            }

            line.strands.stream().filter(Strand::moving).findFirst().ifPresent(s -> {
                running.putIfAbsent(from, s.color);
                running.putIfAbsent(to, s.color);
            });

            if (wrong != null)
                (back ? stuckBack : stuck).merge(back ? from : to, wrong, WireChart::worse);

            lines.add(line);
        }
    }

    /** One per kind that moves or is stuck; what only waits says nothing and gets a grey one, and that only when it is alone. */
    private List<Strand> strands(List<Wire> wires) {
        Map<Kind, Strand> found = new java.util.EnumMap<>(Kind.class);

        for (var wire : wires) {
            var status = WireLook.status(data.status(), wire);
            var strand = WireLook.problem(status) ? new Strand(color(status), false, status)
                    : moving(wire) ? new Strand(color(wire.kind()), true, null) : status == Status.CRAFTING ? new Strand(color(wire.kind()), false, null) : null;

            // What is wrong counts before what works.
            if (strand != null)
                found.merge(wire.kind(), strand, (a, b) -> a.wrong != null && (b.wrong == null || worse(a.wrong, b.wrong) == a.wrong) ? a : b.wrong != null || b.moving ? b : a);
        }

        return found.isEmpty() ? List.of(new Strand(IDLE, false, null)) : List.copyOf(found.values());
    }

    private static Status worse(Status a, Status b) {
        return a == Status.FULL ? b : a;
    }

    private boolean onScreen(WirePath path) {
        return screenX(path.maxX) >= x && screenX(path.minX) <= x + w && screenY(path.maxY) >= y && screenY(path.minY) <= y + h;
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
    static int faded(int color, float strength) {
        return FastColor.ARGB32.lerp(strength, GROUND, color) | 0xFF000000;
    }

    /** The colour of the dashes that run along a wire of that colour. */
    static int bright(int color) {
        return FastColor.ARGB32.lerp(0.72F, color, 0xFFFFFFFF) | 0xFF000000;
    }

    /** How far the dashes have run, 0 to 1. */
    static float beat() {
        return Util.getMillis() % DASH_MILLIS / (float) DASH_MILLIS;
    }

    /** The dark ground with its grid, sunk into the window. The grid moves with the chart: it is there to drag things against. */
    static void canvas(GuiGraphics g, int x, int y, int w, int h, double originX, double originY, double step) {
        g.drawManaged(() -> {
            g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF0E0F14);
            g.fill(x, y + h + 1, x + w + 1, y + h + 2, 0x40FFFFFF);
            g.fill(x + w + 1, y, x + w + 2, y + h + 2, 0x40FFFFFF);
            g.fill(x, y, x + w, y + h, GROUND);
            var apart = step;

            // Never denser than this, however far out the view is: it would only be grey, and cost thousands of quads.
            while (apart < 11)
                apart *= 2;

            for (var gx = x + Mth.positiveModulo(originX - x, apart); gx < x + w - 1; gx += apart)
                for (var gy = y + Mth.positiveModulo(originY - y, apart); gy < y + h - 1; gy += apart)
                    g.fill((int) gx, (int) gy, (int) gx + 1, (int) gy + 1, GRID);
        });
    }

    /**
     * @param hotBox  the box pointed at: its lines stand out, those that run backwards included; -1 for none
     * @param lit     the wire pointed at in the panel, or the one being edited; -1 for none
     * @param wiring  the box a new wire is being pulled from, or null
     * @param towards the wire runs from the mouse to that box
     */
    void render(GuiGraphics g, int mouseX, int mouseY, Set<Integer> selected, int hotBox, int lit, @Nullable Box wiring, boolean towards) {
        canvas(g, x, y, w, h, originX(), originY(), 12 * zoom);
        g.enableScissor(x, y, x + w, y + h);
        layoutLines();
        g.pose().pushPose();
        g.pose().translate(originX(), originY(), 0);
        g.pose().scale((float) zoom, (float) zoom, 1);

        for (var front : new boolean[] { false, true })
            for (var line : lines) {
                var hot = line.from == hotBox || line.to == hotBox || lit >= 0 && line.wires.stream().anyMatch(w -> w.id() == lit);

                if (hot == front && (hot || all || !line.back) && onScreen(line.path))
                    line(g, line, hot, !hot && (hotBox >= 0 || lit >= 0));
            }

        g.flush();
        var target = wiring == null ? null : boxAt(mouseX, mouseY);
        var port = wiring == null ? portAt(mouseX, mouseY) : null;
        List<Box> drawn = new ArrayList<>();

        for (var box : graph().boxes().values()) {
            if (!moving.contains(box.id()) && !visible(box))
                continue;

            // The item of a covered box would shine through the one on top.
            if (drawn.stream().anyMatch(b -> Math.abs(boxX(b) - boxX(box)) < BOX_W + 6 && Math.abs(boxY(b) - boxY(box)) < BOX_H + 6))
                clearDepth(g);

            box(g, box, selected.contains(box.id()), target != null && target != wiring && target == box, port == box);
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
        // Seen from afar a line gets thinner than the boxes do, but not by as much.
        var size = (float) (1 / Math.sqrt(Math.min(1, zoom)));
        var strands = line.strands;
        var path = line.path;

        for (var i = 0; i < strands.size(); i++) {
            var strand = strands.get(i);
            var idle = strand.color == IDLE;
            var color = faded(idle && hot ? QUIET : strand.color, dim ? 0.25F : line.off ? 0.6F : 1);
            var width = size * ((idle ? 1 : 2) + (hot ? 0.8F : 0));
            var aside = (i - (strands.size() - 1) / 2F) * 3 * size;

            if (line.back || line.off)
                path.dashes(g, width, aside, 6, 11, 0, color);
            else
                path.ribbon(g, width, aside, color);

            if (strand.moving && !dim)
                path.dashes(g, width, aside, DASH * size, DASH_STEP * size, beat() * DASH_STEP * size, bright(color));

            if (strand.wrong != null && !dim && readable())
                alarm(g, path.middle(), aside, color);
        }

        var points = path.points;
        var n = points.length;
        var way = points[n - 2] >= points[n - 4] ? 1 : -1;
        var first = strands.stream().filter(s -> s.wrong != null).findFirst().orElse(strands.getFirst());
        arrow(g, points[n - 2] - way * 3, points[n - 1], way, faded(first.color == IDLE && hot ? QUIET : first.color, dim ? 0.25F : line.off ? 0.6F : 1));
    }

    /** An exclamation mark on a stuck wire: its colour alone could be taken for that of a kind. */
    private static void alarm(GuiGraphics g, float[] at, float aside, int color) {
        g.pose().pushPose();
        g.pose().translate(at[0], at[1] + aside, 0);
        mark(g, 0, 0, color);
        g.pose().popPose();
    }

    static void mark(GuiGraphics g, int middleX, int middleY, int color) {
        g.drawManaged(() -> {
            round(g, middleX - 4, middleY - 4, 9, 9, GROUND);
            round(g, middleX - 3, middleY - 3, 7, 7, color);
            g.fill(middleX, middleY - 2, middleX + 1, middleY + 1, GROUND);
            g.fill(middleX, middleY + 2, middleX + 1, middleY + 3, GROUND);
        });
    }

    /** A rectangle without its four corner pixels. */
    static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /**
     * The body of a box, here and up close: shadow, rounded card, and a stripe in the colour of what goes through it or, wider, of the network
     * it is from.
     */
    static void card(GuiGraphics g, int x, int y, int w, int h, int edge, boolean picked, boolean pile, int stripe, boolean wide) {
        g.drawManaged(() -> {
            round(g, x + 2, y + 2, w, h, 0x66000000);

            // A group looks like a small pile.
            if (pile) {
                round(g, x + 3, y - 3, w, h, edge);
                round(g, x + 4, y - 2, w - 2, h - 2, GROUND);
            }

            round(g, x, y, w, h, edge);
            round(g, x + 1, y + 1, w - 2, h - 2, picked ? CARD_PICKED : CARD);
            g.fill(x + 2, y + 1, x + w - 2, y + 2, 0x1FFFFFFF);
            g.fill(x + 1, y + 3, x + (wide ? 4 : 3), y + h - 3, stripe);
        });
    }

    private void box(GuiGraphics g, Box box, boolean selected, boolean target, boolean portHot) {
        var graph = graph();
        g.pose().pushPose();
        g.pose().translate(boxX(box), boxY(box), 0);
        var linked = WireLook.linked(graph, box);
        var edge = target ? PULL : selected ? CARD_PICKED_EDGE : linked != null ? WireLook.color(linked.color(), GROUND) : CARD_EDGE;
        var size = WireLook.size(graph, box);
        int accent = running.getOrDefault(box.id(), IDLE);
        card(g, 0, 0, BOX_W, BOX_H, edge, selected, size > 1, linked != null ? WireLook.color(linked.color(), GROUND) : accent, linked != null);

        if (target)
            g.renderOutline(1, 1, BOX_W - 2, BOX_H - 2, PULL);

        g.fill(5, 4, 23, 22, 0xFF15161F);
        icon(g, WireLook.icon(graph, box), 6, 5, CARD_TEXT);

        if (fed.contains(box.id()))
            port(g, 0, BOX_H / 2, 0, accent, true);

        // Always there, as wires are pulled from it; hollow while nothing leaves the box.
        port(g, BOX_W, BOX_H / 2, portHot ? 1 : 0, portHot ? PULL : feeding.contains(box.id()) ? accent : IDLE, portHot || feeding.contains(box.id()));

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
            var back = returning.contains(box.id());
            g.drawString(font, cut(title, BOX_W - 31), 26, 5, CARD_TEXT, false);
            small(g, small.getString(), 26, 16, BOX_W - (back ? 41 : 31), gone > 0 ? BAD : selected ? CARD_TEXT : CARD_MUTED, zoom);

            if (back) {
                var wrong = stuckBack.get(box.id());
                back(g, BOX_W - 14, 15, wrong != null ? color(wrong) : selected ? CARD_TEXT : backColor());
            }
        }

        // What does not arrive shows at the box that waits for it; what does not come back, at the one that sends it.
        var wrong = stuck.get(box.id());
        wrong = wrong == null ? stuckBack.get(box.id()) : wrong;

        if (wrong != null)
            mark(g, BOX_W - 3, 0, color(wrong));

        g.pose().popPose();
    }

    /** A line of small text. Its pixels are whole ones of the screen too, so it is smaller only where the screen has enough of them. */
    void small(GuiGraphics g, String text, int left, int top, int room, int color, double zoom) {
        var scale = smallScale(zoom);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, cut(text, (int) (room / scale)), 0, 0, color, false);
        g.pose().popPose();
    }

    private static float smallScale(double zoom) {
        var pixels = zoom * Minecraft.getInstance().getWindow().getGuiScale();
        return (float) (Math.max(1, Math.round(pixels * 0.7)) / pixels);
    }

    int smallWidth(String text, double zoom) {
        return Mth.ceil(font.width(text) * smallScale(zoom));
    }

    // ---- the legend

    private record Entry(Component text, int color, @Nullable Status wrong, boolean back) {
        int width(Font font) {
            return 10 + font.width(text);
        }
    }

    /** Only what is on the chart now: the kinds of its wires, and what else their look means. */
    private List<Entry> legend() {
        List<Entry> entries = new ArrayList<>();
        var strands = lines.stream().filter(l -> all || !l.back).flatMap(l -> l.strands.stream()).toList();

        if (hasReturns())
            entries.add(new Entry(WireLook.text("legend.back"), backColor(), null, true));

        for (var wrong : new Status[] { Status.FULL, Status.PAUSED })
            if (strands.stream().anyMatch(s -> s.wrong != null && color(s.wrong) == color(wrong)))
                entries.add(new Entry(WireLook.text(wrong == Status.FULL ? "legend.full" : "legend.stuck"), color(wrong), wrong, false));

        if (strands.stream().anyMatch(s -> s.color == IDLE))
            entries.add(new Entry(WireLook.text("legend.idle"), IDLE, null, false));

        for (var kind : Kind.usable())
            if (graph().wires().values().stream().anyMatch(w -> w.kind() == kind))
                entries.add(new Entry(WireLook.text("kind." + WireLook.lower(kind)), color(kind), null, false));

        return entries;
    }

    /** x, y, width and height of the last legend drawn. */
    private int[] legendAt = new int[4];

    /** In the bottom right corner, over as many lines as it needs beside the buttons. */
    void legend(GuiGraphics g, int buttonsRight) {
        List<List<Entry>> rows = new ArrayList<>(List.of(new ArrayList<>()));
        int room = x + w - 6 - buttonsRight, wide = 0, widest = 0;

        for (var entry : legend().reversed()) {
            var more = entry.width(font) + 8;

            if (wide > 0 && wide + more > room) {
                rows.add(new ArrayList<>());
                wide = 0;
            }

            rows.getLast().addFirst(entry);
            wide += more;
            widest = Math.max(widest, wide);
        }

        var high = rows.size() * 11;
        legendAt = rows.getFirst().isEmpty() ? new int[4] : new int[] { x + w - 4 - widest, y + h - 5 - high, widest + 2, high + 3 };

        if (rows.getFirst().isEmpty())
            return;

        // Boxes may lie under it.
        g.fill(legendAt[0], legendAt[1], legendAt[0] + legendAt[2], legendAt[1] + legendAt[3], 0xF0000000 | GROUND & 0xFFFFFF);

        for (var i = 0; i < rows.size(); i++) {
            var top = y + h - 14 - i * 11;
            var left = x + w - 6 - rows.get(i).stream().mapToInt(e -> e.width(font) + 8).sum() + 8;

            for (var entry : rows.get(i)) {
                if (entry.back)
                    back(g, left - 2, top, entry.color);
                else if (entry.wrong != null)
                    mark(g, left + 3, top + 3, entry.color);
                else
                    g.fill(left, top + 3, left + 7, top + 5, entry.color);

                g.drawString(font, entry.text, left + 10, top, QUIET, false);
                left += entry.width(font) + 8;
            }
        }
    }

    /** For the check. */
    int[] legendAt() {
        return legendAt;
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

    private static int backColor() {
        return GuiKitTheme.ensureContrast(KIND[0], CARD, 4.5);
    }

    static void back(GuiGraphics g, int left, int top, int color) {
        KitSprites.drawMask(g, BACK, left, top, color);
    }

    /** A round dot on the edge of a box where wires end. */
    static void port(GuiGraphics g, int middleX, int middleY, int more, int color, boolean full) {
        g.drawManaged(() -> {
            round(g, middleX - 3 - more, middleY - 3 - more, 6 + 2 * more, 6 + 2 * more, 0xFF0E0F14);
            round(g, middleX - 2 - more, middleY - 2 - more, 4 + 2 * more, 4 + 2 * more, color);

            if (!full)
                g.fill(middleX - 1, middleY - 1, middleX + 1, middleY + 1, 0xFF15161F);
        });
    }

    String cut(String text, int room) {
        return font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("\u2026")) + "\u2026";
    }
}
