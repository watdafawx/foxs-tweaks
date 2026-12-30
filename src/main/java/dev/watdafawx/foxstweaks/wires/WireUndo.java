package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * What each player did last with the Wire Tool, so that they can take it back. Taking back is doing the opposite, in the same ways as by
 * hand: it asks the same rights, pays for what it puts on and gives back what it takes off. So it can neither make items nor lose any,
 * and what someone else changed meanwhile is left alone. Only the last {@link #MOST} are kept, and only until the player leaves.
 */
final class WireUndo {
    static final int MOST = 20;

    /** One thing that was done. */
    interface Act {
        /** Takes it back. Returns why not; null when it is, or when there is nothing left of it. */
        @Nullable Component undo(ServerPlayer player);
    }

    /** Everything one pull, click or choice did. */
    static final class Step {
        private final List<Act> acts = new ArrayList<>();
        private Component name = Component.empty();

        void add(Act act) {
            acts.add(act);
        }

        boolean isEmpty() {
            return acts.isEmpty();
        }

        void moveTo(Step other) {
            other.acts.addAll(acts);
            acts.clear();
        }

        /** Takes everything back at once, before it was even remembered. */
        void rollBack(ServerPlayer player) {
            acts.reversed().forEach(act -> act.undo(player));
            acts.clear();
        }
    }

    private static final Map<UUID, Deque<Step>> steps = new HashMap<>();
    /** Reasons that can go away. A step that failed for another one would only be in the way of those before it. */
    private static final Set<String> LATER = Set.of("foxstweaks.wires.hand.undo.not_loaded", "foxstweaks.wires.no_node_item");

    static void init() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> steps.remove(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> steps.clear());
    }

    /** @param name what it was, as the menu shows it under "Undo" */
    static void remember(ServerPlayer player, Step step, Component name) {
        if (step.isEmpty())
            return;

        step.name = name;
        var mine = steps.computeIfAbsent(player.getUUID(), id -> new ArrayDeque<>());
        mine.push(step);

        while (mine.size() > MOST)
            mine.removeLast();
    }

    /** What would be taken back, or null. */
    static @Nullable Component next(ServerPlayer player) {
        var mine = steps.get(player.getUUID());
        return mine == null || mine.isEmpty() ? null : mine.peek().name;
    }

    /** Takes the last thing back and returns what to tell the player. */
    static Component undo(ServerPlayer player) {
        var mine = steps.get(player.getUUID());

        if (mine == null || mine.isEmpty())
            return WireHand.bad(WireHand.text("undo.nothing"));

        var step = mine.pop();
        var refused = step.acts.reversed().stream().map(act -> act.undo(player)).toList();
        var why = refused.stream().filter(Objects::nonNull).findFirst().orElse(null);

        if (why == null)
            return WireHand.text("undo.done", step.name);

        // Nothing of it was possible, for want of a Wire Node or because it is far away: they can try again.
        if (refused.stream().allMatch(Objects::nonNull) && refused.stream().anyMatch(r -> r.getContents() instanceof TranslatableContents t && LATER.contains(t.getKey()))) {
            mine.push(step);
            return WireHand.bad(why);
        }

        return WireHand.text("undo.partly", step.name).append(" ").append(WireHand.bad(why));
    }

    // ---- what there is

    /** A box by its id, or once that is gone by where its nodes were: one that was taken off and put back has a new id. */
    record End(int box, List<GlobalPos> nodes) {
        static End of(WireNet net, int id) {
            var box = net.graph.boxes().get(id);
            return new End(id, box.nodes().stream().map(net.graph.nodes()::get).map(WireLinks::place).toList());
        }

        @Nullable Box find(WireNet net) {
            var box = net.graph.boxes().get(box());

            if (box != null)
                return box;

            return net.graph.nodes().values().stream().filter(n -> nodes.contains(WireLinks.place(n))).map(n -> net.graph.boxOf(n.id())).findFirst().orElse(null);
        }
    }

    private static @Nullable WireNet network(ServerPlayer player, UUID id) {
        return WireStore.get(player.server).net(id);
    }

    /** @param added boxes of a linked network that were put on the chart for it */
    record Linked(UUID net, int wire, List<Integer> added) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);

            if (net == null)
                return null;

            var refused = net.graph.wires().containsKey(wire) ? WireManage.edit(player, net, WireEdit.disconnect(wire)) : null;

            for (var box : added)
                if (refused == null && net.graph.wires().values().stream().noneMatch(w -> w.from() == box || w.to() == box))
                    refused = WireManage.edit(player, net, WireEdit.removeLinked(box));

            return refused;
        }
    }

    record Placed(GlobalPos at, Direction face, UUID node) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var level = player.server.getLevel(at.dimension());

            // Whether they may touch it can only be asked in the world they are in.
            if (level != player.level() || !level.isLoaded(at.pos()))
                return WireHand.text("undo.not_loaded");

            var entity = WireNodePlacement.findAt(level, at.pos());

            if (entity == null || !entity.getUUID().equals(node))
                return null;

            var net = network(player, entity.network());
            var box = net == null ? null : net.graph.boxOf(node);

            if (!entity.canEdit(player) || !WireHand.mayTouch(player, level, at.pos(), face)
                    || !WireHand.clickAllowed(player, at.pos(), face, WireHand.tool(player)))
                return WireHand.text("not_allowed");

            // Someone built on it since.
            if (box != null && net.graph.wires().values().stream().anyMatch(w -> w.from() == box.id() || w.to() == box.id()))
                return WireHand.text("undo.in_use", WireLinks.title(net, node));

            entity.removeAndDrop(player);
            return null;
        }
    }

    /** A node that is still being crafted. */
    record Ordered(UUID net, WireOrders.Goal goal) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            WireOrders.cancel(player, net, goal);
            return null;
        }
    }

    record Unlinked(UUID net, Wire wire, End from, End to) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);
            Box from = net == null ? null : this.from.find(net), to = net == null ? null : this.to.find(net);

            if (from == null || to == null)
                return WireHand.text("undo.end_gone");

            if (net.graph.find(from.id(), to.id(), wire.kind(), wire.fromSide(), wire.toSide()) != null)
                return null;

            var refused = WireManage.edit(player, net, WireEdit.connect(from.id(), to.id(), wire.kind(), wire.fromSide(), wire.toSide()));
            var again = net.graph.find(from.id(), to.id(), wire.kind(), wire.fromSide(), wire.toSide());

            if (again == null)
                return refused != null ? refused : WireHand.text("full");

            WireManage.edit(player, net, WireEdit.update(wire.withEnds(again.id(), from.id(), to.id())));
            // Its upgrade came back to whoever took it off, so it has to be paid for again.
            return WireManage.putBack(player, net, again.id(), wire.tier());
        }
    }

    /** @param box as it was before, with the node in it */
    record TakenOff(UUID net, NodeRef node, Box box, End rest) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);
            var at = WireLinks.place(node);
            var level = player.server.getLevel(at.dimension());

            if (net == null)
                return Component.translatable("foxstweaks.wires.gone");

            if (level == null || !level.isLoaded(at.pos()))
                return WireHand.text("undo.not_loaded");

            var refused = WireLinks.putBack(player, at, node.face(), net);

            if (refused != null)
                return refused;

            var entity = WireNodePlacement.findAt(level, at.pos());
            var mine = net.graph.boxOf(entity.getUUID());
            var group = box.nodes().size() > 1 ? rest.find(net) : null;

            // Networks that use this box know it by its old number.
            if (group == null)
                net.graph.returned(box.id(), mine.id());

            if (node.storageNetwork() != net.graph.nodes().get(entity.getUUID()).storageNetwork())
                WireManage.edit(player, net, WireEdit.storage(entity.getUUID(), node.storageNetwork()));

            if (node.hidden())
                WireManage.edit(player, net, WireEdit.hide(entity.getUUID(), true));

            if (group != null) {
                WireManage.edit(player, net, WireEdit.group(List.of(group.id(), mine.id()), box.name()));
            } else {
                WireManage.edit(player, net, WireEdit.rename(mine.id(), box.name()));
                WireManage.edit(player, net, WireEdit.icon(mine.id(), box.icon()));

                if (WireGraph.placedByHand(box))
                    WireManage.edit(player, net, WireEdit.move(mine.id(), box.x(), box.y()));
            }

            return null;
        }
    }

    record Changed(UUID net, Wire before, Wire after) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);
            var is = net == null ? null : net.graph.wires().get(after.id());

            if (is == null)
                return null;

            // Its level has a step of its own.
            if (!is.withUpgrade(after.upgrade()).equals(after))
                return WireHand.text("undo.changed");

            return WireManage.edit(player, net, WireEdit.update(before));
        }
    }

    /** @param before the wires as they were, turned round together */
    record Reversed(UUID net, List<Wire> before) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);
            var left = net == null ? List.<Wire>of() : before.stream().filter(w -> net.graph.wires().containsKey(w.id())).toList();

            if (left.isEmpty())
                return null;

            for (var wire : left) {
                var is = net.graph.wires().get(wire.id());

                // Its level has a step of its own.
                if (!is.withUpgrade(wire.upgrade()).equals(wire.reversed()))
                    return WireHand.text("undo.changed");
            }

            return WireManage.edit(player, net, WireEdit.reverse(left.stream().map(Wire::id).toList()));
        }
    }

    /** @param before the wire as it was: another level makes it forget its pace */
    record Upgraded(UUID net, Wire before, Tier after) implements Act {
        @Override
        public @Nullable Component undo(ServerPlayer player) {
            var net = network(player, this.net);
            var is = net == null ? null : net.graph.wires().get(before.id());

            if (is == null)
                return null;

            if (is.tier() != after)
                return WireHand.text("undo.changed");

            // Set since then: that is not to be lost.
            if (!is.pace().equals(WirePace.FULL))
                return WireHand.text("undo.changed");

            var refused = before.tier() == Tier.BASIC ? WireManage.edit(player, net, WireEdit.upgrade(before.id(), Tier.BASIC))
                    : WireManage.putBack(player, net, before.id(), before.tier());

            if (refused == null && !before.pace().equals(WirePace.FULL))
                refused = WireManage.edit(player, net, WireEdit.update(net.graph.wires().get(before.id()).withPace(before.pace())));

            return refused;
        }
    }

    private WireUndo() {
    }
}
