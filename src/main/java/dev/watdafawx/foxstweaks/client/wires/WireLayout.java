package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.WireGraph;

/**
 * Where every box of the overview lies. Boxes the player put somewhere stay there; the others are arranged in columns by
 * flow, so that wires run left to right. In a loop one connection has to run backwards: that is a <em>return</em>, which the
 * overview leaves out. Works in chart units, see {@link WireChart}.
 */
final class WireLayout {
    private static final int GAP_X = 36, GAP_Y = 18, STEP_X = WireChart.BOX_W + GAP_X;
    /** The height kept free where a wire passes a column on its way to a later one. */
    private static final int PASS_H = 4;

    /** A box in its column, or a place where a longer wire passes that column ({@code box} is null then). */
    private static final class Cell {
        final @Nullable Integer box;
        final int column;
        final List<Cell> before = new ArrayList<>(), after = new ArrayList<>();
        double y;

        Cell(@Nullable Integer box, int column) {
            this.box = box;
            this.column = column;
        }

        int height() {
            return box == null ? PASS_H : WireChart.BOX_H;
        }
    }

    private final Map<Integer, float[]> spots = new HashMap<>();
    private final Map<Long, List<float[]>> passes = new HashMap<>();
    private final Set<Long> returns = new LinkedHashSet<>();
    private final Map<Integer, Set<Integer>> out = new LinkedHashMap<>(), in = new LinkedHashMap<>();
    private final WireGraph graph;

    static long pair(int from, int to) {
        return (long) from << 32 | to & 0xFFFFFFFFL;
    }

    /** What the arrangement depends on; while it is equal, the old one is still right. */
    static Object key(WireGraph graph) {
        return List.of(graph.boxes().values().stream().map(b -> List.of(b.id(), b.x(), b.y())).toList(),
                graph.wires().values().stream().map(w -> pair(w.from(), w.to())).distinct().toList());
    }

    WireLayout(WireGraph graph) {
        this.graph = graph;

        for (var id : graph.boxes().keySet()) {
            out.put(id, new LinkedHashSet<>());
            in.put(id, new LinkedHashSet<>());
        }

        for (var wire : graph.wires().values()) {
            if (!out.containsKey(wire.from()) || !out.containsKey(wire.to()))
                continue;

            out.get(wire.from()).add(wire.to());
            in.get(wire.to()).add(wire.from());
        }

        double top = 0;
        List<Integer> loose = new ArrayList<>();
        var columns = 3;

        for (var part : parts()) {
            if (part.size() == 1) {
                loose.add(part.getFirst());
                continue;
            }

            var cells = arrange(part);
            columns = Math.max(columns, cells.size());
            top = put(cells, top) + 2 * GAP_Y;
        }

        // Boxes without any wire: in rows below the rest.
        for (var i = 0; i < loose.size(); i++)
            spots.put(loose.get(i), new float[] { i % columns * STEP_X, (float) top + i / columns * (WireChart.BOX_H + GAP_Y) });

        avoidPlaced();
    }

    float x(Box box) {
        return WireGraph.placedByHand(box) ? box.x() : spots.get(box.id())[0];
    }

    float y(Box box) {
        return WireGraph.placedByHand(box) ? box.y() : spots.get(box.id())[1];
    }

    /** Runs against the flow. */
    boolean isReturn(int from, int to) {
        return returns.contains(pair(from, to));
    }

    /** Points to pass between two boxes so that the line runs under no other box. */
    List<float[]> passes(Box from, Box to) {
        return WireGraph.placedByHand(from) || WireGraph.placedByHand(to) ? List.of() : passes.getOrDefault(pair(from.id(), to.id()), List.of());
    }

    // ---- the flow

    /** Boxes that are wired together, the largest set first. */
    private List<List<Integer>> parts() {
        List<List<Integer>> parts = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();

        for (var start : out.keySet()) {
            if (!seen.add(start))
                continue;

            List<Integer> part = new ArrayList<>(List.of(start));

            for (var i = 0; i < part.size(); i++) {
                for (var sides : List.of(out, in))
                    for (var next : sides.get(part.get(i)))
                        if (seen.add(next))
                            part.add(next);
            }

            parts.add(part);
        }

        parts.sort(Comparator.comparingInt((List<Integer> p) -> p.size()).reversed());
        return parts;
    }

    /**
     * The boxes in flow order. What only sends comes first and what only receives last. When just loops are left, the box
     * that is already fed and has the most connections goes next: that is the storage in "storage, machine, storage".
     */
    private List<Integer> order(List<Integer> part) {
        Set<Integer> left = new LinkedHashSet<>(part);
        List<Integer> first = new ArrayList<>(), last = new ArrayList<>();

        while (!left.isEmpty()) {
            // The last such box, as they are put in from the end: boxes that are alike keep the order they were made in.
            var end = left.stream().filter(b -> out.get(b).stream().noneMatch(left::contains)).reduce((a, b) -> b);

            if (end.isPresent()) {
                left.remove(end.get());
                last.addFirst(end.get());
                continue;
            }

            var next = left.stream().filter(b -> in.get(b).stream().noneMatch(left::contains)).findFirst()
                    .orElseGet(() -> left.stream().max(Comparator.comparing((Integer b) -> in.get(b).stream().anyMatch(first::contains))
                            .thenComparing(b -> out.get(b).size() + in.get(b).size()).thenComparing(b -> out.get(b).size() - in.get(b).size())
                            .thenComparing(Comparator.reverseOrder())).orElseThrow());
            left.remove(next);
            first.add(next);
        }

        first.addAll(last);
        return first;
    }

    private List<List<Cell>> arrange(List<Integer> part) {
        var order = order(part);
        Map<Integer, Integer> rank = new HashMap<>(), column = new HashMap<>();
        IntStream.range(0, order.size()).forEach(i -> rank.put(order.get(i), i));
        var last = 0;

        // Each box right of everything that feeds it.
        for (var box : order) {
            var at = 0;

            for (var from : in.get(box)) {
                if (rank.get(from) < rank.get(box))
                    at = Math.max(at, column.get(from) + 1);
                else
                    returns.add(pair(from, box));
            }

            column.put(box, at);
            last = Math.max(last, at);
        }

        List<List<Cell>> columns = new ArrayList<>();
        IntStream.rangeClosed(0, last).forEach(i -> columns.add(new ArrayList<>()));
        Map<Integer, Cell> cells = new HashMap<>();

        for (var box : order) {
            var cell = new Cell(box, column.get(box));
            cells.put(box, cell);
            columns.get(cell.column).add(cell);
        }

        for (var from : order)
            for (var to : out.get(from)) {
                if (isReturn(from, to))
                    continue;

                var at = cells.get(from);

                for (var c = column.get(from) + 1; c <= column.get(to); c++) {
                    var next = c == column.get(to) ? cells.get(to) : new Cell(null, c);

                    if (next.box == null) {
                        columns.get(c).add(next);
                        // The y is filled in once it is known.
                        wayThrough.computeIfAbsent(pair(from, to), k -> new ArrayList<>()).add(next);
                    }

                    at.after.add(next);
                    next.before.add(at);
                    at = next;
                }
            }

        untangle(columns);
        return columns;
    }

    private final Map<Long, List<Cell>> wayThrough = new HashMap<>();

    /** Orders each column by where its neighbours are, back and forth, which takes out most crossings; then levels the rows. */
    private static void untangle(List<List<Cell>> columns) {
        for (var column : columns)
            stack(column);

        for (var round = 0; round < 8; round++) {
            var forward = round % 2 == 0;

            for (var i = 0; i < columns.size(); i++) {
                var column = columns.get(forward ? i : columns.size() - 1 - i);
                column.sort(Comparator.comparingDouble(c -> wanted(c, forward)));
                level(column, forward);
            }
        }

        // Last word to both sides together, order kept.
        for (var round = 0; round < 4; round++)
            for (var column : columns)
                level(column, null);
    }

    private static void stack(List<Cell> column) {
        double y = 0;

        for (var cell : column) {
            cell.y = y;
            y += cell.height() + GAP_Y;
        }
    }

    /** The middle of the cells it is wired to on that side; both sides for null. */
    private static double wanted(Cell cell, @Nullable Boolean before) {
        List<Cell> near = new ArrayList<>();

        if (before == null || before)
            near.addAll(cell.before);

        if (before == null || !before)
            near.addAll(cell.after);

        return near.stream().mapToDouble(c -> c.y).average().orElse(cell.y);
    }

    /** Puts every cell as near to its wanted height as the order and the gaps allow: neighbours that push each other share a block. */
    private static void level(List<Cell> column, @Nullable Boolean before) {
        List<double[]> blocks = new ArrayList<>();
        var offsets = new double[column.size()];

        for (var i = 0; i < column.size(); i++) {
            if (i > 0)
                offsets[i] = offsets[i - 1] + (column.get(i - 1).height() + column.get(i).height()) / 2.0 + GAP_Y;

            // Sum of what is wanted, and of how many.
            blocks.add(new double[] { wanted(column.get(i), before) - offsets[i], 1 });

            while (blocks.size() > 1 && blocks.getLast()[0] / blocks.getLast()[1] < blocks.get(blocks.size() - 2)[0] / blocks.get(blocks.size() - 2)[1]) {
                var lower = blocks.removeLast();
                blocks.getLast()[0] += lower[0];
                blocks.getLast()[1] += lower[1];
            }
        }

        var i = 0;

        for (var block : blocks)
            for (var n = 0; n < block[1]; n++, i++)
                column.get(i).y = block[0] / block[1] + offsets[i];
    }

    /** Takes a finished part over, its top at that height. Returns where it ends. */
    private double put(List<List<Cell>> columns, double top) {
        var highest = columns.stream().flatMap(List::stream).mapToDouble(c -> c.y - c.height() / 2.0).min().orElse(0);
        var lowest = columns.stream().flatMap(List::stream).mapToDouble(c -> c.y + c.height() / 2.0).max().orElse(0);

        for (var column : columns)
            for (var cell : column) {
                cell.y += top - highest;

                if (cell.box != null)
                    spots.put(cell.box, new float[] { cell.column * STEP_X, Math.round(cell.y - WireChart.BOX_H / 2.0) });
            }

        wayThrough.forEach((pair, cells) -> passes.put(pair, cells.stream().map(c -> new float[] { c.column * STEP_X, (float) c.y }).toList()));
        wayThrough.clear();
        return top + lowest - highest;
    }

    /** A box the player put on an arranged one's place pushes that one down. */
    private void avoidPlaced() {
        List<float[]> taken = new ArrayList<>();
        graph.boxes().values().stream().filter(WireGraph::placedByHand).forEach(b -> taken.add(new float[] { b.x(), b.y() }));

        if (taken.isEmpty())
            return;

        for (var box : graph.boxes().values().stream().filter(b -> !WireGraph.placedByHand(b)).sorted(Comparator.comparingDouble(this::y)).toList()) {
            var spot = spots.get(box.id());

            for (var i = 0; i < taken.size(); i++) {
                var other = taken.get(i);

                if (Math.abs(other[0] - spot[0]) < WireChart.BOX_W + 12 && Math.abs(other[1] - spot[1]) < WireChart.BOX_H + 12) {
                    spot[1] = other[1] + WireChart.BOX_H + GAP_Y;
                    i = -1;
                }
            }

            taken.add(spot);
        }
    }
}
