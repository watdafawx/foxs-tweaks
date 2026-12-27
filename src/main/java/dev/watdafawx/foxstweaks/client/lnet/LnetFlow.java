package dev.watdafawx.foxstweaks.client.lnet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.watdafawx.foxstweaks.lnet.LnetView;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * A network as a flow picture: nodes that are the same block wired the same way become one box, boxes are set in
 * columns from where things start to where they end up, and an arrow says one box feeds another. Channel numbers and
 * names never appear.
 */
record LnetFlow(List<Group> groups, List<Edge> edges, int columns, int idle) {
    static final class Group {
        final String block;
        /** The player's name for these nodes, empty if none. */
        final String name;
        final List<LnetView.Node> members = new ArrayList<>();
        int column;
        boolean noTarget, noSource;

        private Group(String block, String name) {
            this.block = block;
            this.name = name;
        }

        ItemStack icon() {
            return LnetFlow.icon(block);
        }

        /** The player's name, else the block's: "Furnace", or "8x Furnace". */
        String title() {
            String shown = name.isEmpty() ? blockName(block) : name;
            return members.size() > 1 ? members.size() + "x " + shown : shown;
        }
    }

    /** {@code channels}: the names the player gave the channels behind this arrow, empty if none; {@code mask}: their numbers. */
    record Edge(Group from, Group to, List<ItemStack> items, String channels, int mask) {
    }

    static String blockName(String block) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).getName().getString();
    }

    static ItemStack icon(String block) {
        return new ItemStack(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)));
    }

    static String named(LnetView.Node node) {
        return !node.nick().isEmpty() ? node.nick() : node.label();
    }

    static List<ItemStack> merge(List<ItemStack> into, List<ItemStack> more) {
        Map<Item, ItemStack> seen = new LinkedHashMap<>();
        into.forEach(s -> seen.put(s.getItem(), s));
        more.forEach(s -> seen.putIfAbsent(s.getItem(), s));
        return new ArrayList<>(seen.values()).subList(0, Math.min(3, seen.size()));
    }

    /** Boxes for a set of nodes, without arrows or columns: one per kind of block. */
    static List<Group> byBlock(List<LnetView.Node> nodes) {
        Map<String, Group> groups = new LinkedHashMap<>();
        nodes.forEach(n -> groups.computeIfAbsent(n.block() + " " + named(n), k -> new Group(n.block(), named(n))).members.add(n));
        return List.copyOf(groups.values());
    }

    static LnetFlow of(LnetView view) {
        Map<String, Group> byWiring = new LinkedHashMap<>();
        int idle = 0;

        for (LnetView.Node node : view.nodes()) {
            StringBuilder wiring = new StringBuilder();

            for (int c = 0; c < LnetView.CHANNELS; c++) {
                LnetView.Chan chan = node.channels().get(c);

                if (chan.enabled())
                    wiring.append(c).append(chan.send() ? 's' : 'r').append(chan.types()).append(' ');
            }

            if (wiring.isEmpty()) {
                idle++;
                continue;
            }

            byWiring.computeIfAbsent(node.block() + " " + named(node) + " " + wiring, k -> new Group(node.block(), named(node))).members.add(node);
        }

        List<Group> groups = new ArrayList<>(byWiring.values());
        List<Edge> edges = new ArrayList<>();

        for (Group from : groups) {
            LnetView.Node sample = from.members.getFirst();

            for (Group to : groups) {
                List<ItemStack> items = List.of();
                int mask = 0;
                List<String> names = new ArrayList<>();

                for (int c = 0; c < LnetView.CHANNELS; c++) {
                    if (from == to || !sample.channels().get(c).send() || !sample.linked(to.members.getFirst(), c))
                        continue;

                    mask |= 1 << c;

                    if (!view.channelNames().get(c).isEmpty())
                        names.add(view.channelNames().get(c));

                    for (LnetView.Node member : from.members)
                        items = merge(items, member.channels().get(c).items());
                }

                if (mask != 0)
                    edges.add(new Edge(from, to, items, String.join(", ", names), mask));
            }

            for (int c = 0; c < LnetView.CHANNELS; c++) {
                int channel = c;
                LnetView.Chan chan = sample.channels().get(c);

                if (!chan.enabled() || view.nodes().stream().anyMatch(o -> sample.linked(o, channel)))
                    continue;

                if (chan.send())
                    from.noTarget = true;
                else
                    from.noSource = true;
            }
        }

        // Longest path from a start; bounded, so a loop in the wiring just stops growing.
        for (int pass = 0; pass < groups.size(); pass++)
            for (Edge edge : edges)
                if (edge.to.column <= edge.from.column && edge.from.column + 1 < Math.min(groups.size(), 6)
                        && !reaches(edges, edge.to, edge.from, groups.size()))
                    edge.to.column = edge.from.column + 1;

        int columns = groups.stream().mapToInt(g -> g.column).max().orElse(0) + 1;
        untangle(groups, edges, columns);
        return new LnetFlow(groups, edges, columns, idle);
    }

    /** Orders each column by where its neighbours sit, so fewer arrows cross: rightwards, back, and rightwards again. */
    private static void untangle(List<Group> groups, List<Edge> edges, int columns) {
        for (int sweep = 0; sweep < 3; sweep++)
            for (int i = 0; i < columns; i++) {
                int column = sweep == 1 ? columns - 1 - i : i;
                Map<Group, Double> weight = new HashMap<>();
                List<Group> here = new ArrayList<>(groups.stream().filter(g -> g.column == column).toList());

                for (Group group : here)
                    weight.put(group, edges.stream().filter(e -> e.from == group || e.to == group)
                            .map(e -> e.from == group ? e.to : e.from).filter(o -> o.column != column)
                            .mapToDouble(o -> row(groups, o)).average().orElse(row(groups, group)));

                here.sort(Comparator.comparingDouble(weight::get));

                // Put them back into the places this column already holds in the list.
                int next = 0;

                for (int at = 0; at < groups.size(); at++)
                    if (groups.get(at).column == column)
                        groups.set(at, here.get(next++));
            }
    }

    /** How far down its column a box is, from 0 to 1. */
    private static double row(List<Group> groups, Group group) {
        var column = groups.stream().filter(g -> g.column == group.column).toList();
        return (column.indexOf(group) + 0.5) / column.size();
    }

    private static boolean reaches(List<Edge> edges, Group from, Group to, int depth) {
        if (from == to)
            return true;

        return depth > 0 && edges.stream().anyMatch(e -> e.from == from && reaches(edges, e.to, to, depth - 1));
    }
}
