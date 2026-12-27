package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * The part of {@link WiresCheck} about wiring in the world: every click of the Wire Tool through the game's own handlers for clicks, who
 * may do it, and what a client is told. Its power blocks are the ones {@link WiresCheck} gives storage.
 */
final class WireHandCheck {
    private record Step(int ticks, Runnable action) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<String> report;
    private final MinecraftServer server;
    private final ServerLevel level;
    private final WireStore store;
    private int next, wait;
    private ScriptedPlayer anna, ben;
    private WireNet net;
    private boolean claimed;

    WireHandCheck(ServerLevel level, List<String> report) {
        this.level = level;
        this.server = level.getServer();
        this.report = report;
        store = WireStore.get(server);
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock event) -> event.setCanceled(claimed || event.isCanceled()));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.LeftClickBlock event) -> event.setCanceled(claimed || event.isCanceled()));
        script();
    }

    /** One tick. False when all is done. */
    boolean tick() {
        if (wait-- > 0)
            return true;

        if (next == steps.size())
            return false;

        var step = steps.get(next++);
        wait = step.ticks;

        try {
            step.action.run();
        } catch (Throwable t) {
            t.printStackTrace();
            report.add("FAIL wrench step " + next + ": " + t);
        }

        return true;
    }

    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + "wrench: " + name + (ok ? "" : " (" + detail + ")"));
    }

    // ---- the world

    private static BlockPos pos(int i) {
        return new BlockPos(2 + i % 6 * 2, 236, 2 + i / 6 * 2);
    }

    private BlockPos block(int i, Block block) {
        level.setBlockAndUpdate(pos(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos(i), block.defaultBlockState());
        return pos(i);
    }

    private BlockPos chest(int i, int logs) {
        var pos = block(i, Blocks.CHEST);
        ((Container) level.getBlockEntity(pos)).setItem(0, new ItemStack(Items.OAK_LOG, logs));
        return pos;
    }

    private int logs(int i) {
        return ((Container) level.getBlockEntity(pos(i))).countItem(Items.OAK_LOG);
    }

    private WireNodeEntity node(int i) {
        return WireNodePlacement.findAt(level, pos(i));
    }

    private int box(int i) {
        return net.graph.boxOf(node(i).getUUID()).id();
    }

    private Wire wire(int from, int to, Kind kind) {
        if (node(from) == null || node(to) == null)
            return null;

        return net.graph.wires().values().stream().filter(w -> w.from() == box(from) && w.to() == box(to) && w.kind() == kind).findFirst().orElse(null);
    }

    private String saved() {
        return store.save(new CompoundTag(), server.registryAccess()).getList("networks", Tag.TAG_COMPOUND).toString();
    }

    private boolean harmless(Runnable action) {
        var before = saved();
        action.run();
        return before.equals(saved());
    }

    // ---- clicks

    private void equip(ScriptedPlayer who, int nodes) {
        who.player.getInventory().clearContent();
        who.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));

        if (nodes > 0)
            who.player.getInventory().setItem(20, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), nodes));
    }

    private int nodes(ScriptedPlayer who) {
        return who.player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get());
    }

    private void stand(ScriptedPlayer who, int i, boolean shift) {
        who.player.setPos(Vec3.atCenterOf(pos(i)).add(0, 1, 0));
        who.player.setShiftKeyDown(shift);
        who.forget();
    }

    private String right(ScriptedPlayer who, int i, boolean shift) {
        stand(who, i, shift);
        who.player.gameMode.useItemOn(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos(i)), Direction.UP, pos(i), false));
        return said(who);
    }

    private String air(ScriptedPlayer who) {
        who.forget();
        who.player.setShiftKeyDown(false);
        who.player.gameMode.useItem(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND);
        return said(who);
    }

    private String left(ScriptedPlayer who, int i) {
        stand(who, i, false);
        who.player.gameMode.handleBlockBreakAction(pos(i), Action.START_DESTROY_BLOCK, Direction.UP, level.getMaxBuildHeight(), 0);
        return said(who);
    }

    private void choose(ScriptedPlayer who, Kind kind) {
        WireHand.handle(who.player, ScriptedPlayer.sent(WireView.Choose.CODEC, new WireView.Choose(Optional.ofNullable(kind))));
    }

    private void only(ScriptedPlayer who, Item item) {
        who.player.setItemInHand(InteractionHand.OFF_HAND, item == null ? ItemStack.EMPTY : new ItemStack(item));
    }

    /** The keys of what the action bar said last, with those of its parts and values. */
    private static String said(ScriptedPlayer who) {
        var all = who.take(ClientboundSystemChatPacket.class).stream().filter(ClientboundSystemChatPacket::overlay).toList();
        var keys = new StringBuilder();

        if (!all.isEmpty())
            keys(all.getLast().content(), keys);

        return keys.toString().replace("foxstweaks.wires.", "");
    }

    private static void keys(Component text, StringBuilder into) {
        if (text.getContents() instanceof TranslatableContents t) {
            into.append(t.getKey()).append(' ');

            for (var arg : t.getArgs())
                if (arg instanceof Component c)
                    keys(c, into);
        }

        text.getSiblings().forEach(s -> keys(s, into));
    }

    // ---- the script

    private void script() {
        step(2, () -> {
            List.copyOf(store.nets()).forEach(store::delete);
            level.getEntitiesOfClass(WireNodeEntity.class, new AABB(0, 230, 0, 16, 242, 16)).forEach(n -> n.discard());
            anna = new ScriptedPlayer(server, "Anna");
            ben = new ScriptedPlayer(server, "Ben");
            anna.player.setGameMode(GameType.SURVIVAL);
            ben.player.setGameMode(GameType.SURVIVAL);
            anna.player.setNoGravity(true);
            ben.player.setNoGravity(true);
        });
        factory();
        placing();
        holding();
        filters();
        kinds();
        groups();
        removing();
        strangers();
        across();
        step(1, () -> {
            claimed = false;
            anna.leave();
            ben.leave();
            List.copyOf(store.nets()).forEach(store::delete);

            for (var i = 0; i < 36; i++)
                block(i, Blocks.AIR);
        });
    }

    /** Two sources, one storage, two targets, with clicks alone. */
    private void factory() {
        step(40, () -> {
            for (var i = 0; i < 5; i++)
                chest(i, i < 2 ? 64 : 0);

            equip(anna, 6);
            var first = right(anna, 2, true);
            net = store.currentOf(anna.player);
            check("Shift on a block without a node puts one there and holds it", first.startsWith("hand.taken.sends") && net != null && nodes(anna) == 5
                    && net.id.equals(node(2).network()), first);
            right(anna, 2, true);
            right(anna, 0, false);
            right(anna, 1, false);
            right(anna, 2, true);
            right(anna, 2, true);
            right(anna, 3, false);
            var last = right(anna, 4, false);
            check("linking says what sends what where", last.startsWith("hand.links ") && last.contains("hand.word.item"), last);
            check("one wire each, in the chosen direction", net.graph.wires().size() == 4 && wire(0, 2, Kind.ITEM) != null && wire(1, 2, Kind.ITEM) != null
                    && wire(2, 3, Kind.ITEM) != null && wire(2, 4, Kind.ITEM) != null && nodes(anna) == 1, net.graph.wires().values());
        });
        step(1, () -> {
            var total = logs(0) + logs(1) + logs(2) + logs(3) + logs(4);
            check("two sources, a storage and two targets work without the chart", logs(0) + logs(1) == 0 && logs(3) + logs(4) > 0 && total == 128,
                    logs(0) + " " + logs(1) + " " + logs(2) + " " + logs(3) + " " + logs(4));
            check("clicking the air lets go", air(anna).startsWith("hand.let_go") && !anna.take(WireNetwork.Snapshot.class).stream().anyMatch(s -> s.data().open()), "");
            anna.forget();
            air(anna);
        });
        step(1, () -> check("and with nothing held opens the chart", anna.take(WireNetwork.Snapshot.class).stream().anyMatch(s -> s.data().open()), "no snapshot"));
    }

    private void placing() {
        step(1, () -> {
            chest(5, 0);
            block(6, Blocks.STONE);
            equip(anna, 2);
            var said = right(anna, 5, false);
            check("a right click puts a node down and pays one", said.startsWith("placed") && node(5) != null && nodes(anna) == 1, said);
            check("none on a block without storage", right(anna, 6, false).startsWith("no_capability") && node(6) == null && nodes(anna) == 1, "" + node(6));
            chest(7, 0);
            equip(anna, 0);
            check("none without the item", right(anna, 7, false).startsWith("no_node_item") && node(7) == null, "" + node(7));
            anna.player.setGameMode(GameType.CREATIVE);
            check("free in creative", right(anna, 7, false).startsWith("placed") && node(7) != null, "" + node(7));
            anna.player.setGameMode(GameType.SURVIVAL);
            equip(anna, 5);
            chest(8, 0);
            var lock = new CompoundTag();
            lock.putString("Lock", "secret");
            level.getBlockEntity(pos(8)).loadWithComponents(lock, level.registryAccess());
            check("none on a locked chest", right(anna, 8, false).startsWith("hand.not_allowed") && right(anna, 8, true).startsWith("hand.not_allowed") && node(8) == null
                    && nodes(anna) == 5, "" + node(8));
            chest(9, 0);
            claimed = true;
            right(anna, 9, false);
            right(anna, 9, true);
            left(anna, 5);
            claimed = false;
            check("nothing where a claim forbids it", node(9) == null && node(5) != null && nodes(anna) == 5, node(9) + " " + node(5));
            anna.player.setGameMode(GameType.ADVENTURE);
            right(anna, 9, false);
            left(anna, 5);
            check("nothing in adventure mode", node(9) == null && node(5) != null, node(9) + " " + node(5));
            anna.player.setGameMode(GameType.SURVIVAL);
        });
    }

    private void holding() {
        step(3, () -> {
            var one = right(anna, 5, true);
            var two = right(anna, 5, true);
            var three = right(anna, 5, true);
            check("Shift: sends, takes, let go", one.startsWith("hand.taken.sends") && two.startsWith("hand.taken.takes") && three.startsWith("hand.let_go"),
                    one + two + three);
            right(anna, 5, true);
            anna.forget();
        });
        step(3, () -> {
            right(anna, 5, true);
        });
        step(1, () -> {
            var hands = anna.take(WireView.Hand.class);
            var hand = hands.isEmpty() ? null : hands.getLast();
            check("the client learns what is held", hand != null && hand.held().filter(h -> h.pos().equals(pos(5)) && !h.sends() && h.network().equals(net.id)).isPresent(), hands);
            check("a node is not linked to itself", harmless(() -> check("and says so", right(anna, 5, false).startsWith("hand.itself"), "")), "changed");
            right(anna, 5, true);
            // Back: 3 already gets from 2.
            right(anna, 3, true);
            var before = net.graph.wires().size();
            var loop = right(anna, 2, false);
            check("a loop is made, with a warning", loop.contains("hand.loop") && wire(3, 2, Kind.ITEM) != null && net.graph.wires().size() == before + 1, loop);
            var again = right(anna, 2, false);
            check("the same link again is not doubled", again.startsWith("hand.already ") && net.graph.wires().size() == before + 1, again);
            var other = right(anna, 7, false);
            check("a link that closes none has no warning", !other.contains("loop") && wire(3, 7, Kind.ITEM) != null, other);
            net.graph.removeNode(node(3).getUUID());
            node(3).discard();
            check("a held node that is gone is let go, nothing is linked", harmless(() -> right(anna, 5, false)), net.graph.wires().values());
            check("the next click acts as with nothing held", store.net(net.id) == net && !air(anna).startsWith("hand.let_go"), "");
        });
    }

    private void filters() {
        step(1, () -> {
            chest(10, 0);
            chest(11, 0);
            equip(anna, 9);
            only(anna, Items.IRON_INGOT);
            right(anna, 10, true);
            var said = right(anna, 11, false);
            check("the off hand becomes the filter and is kept", said.contains("hand.links.only") && wire(10, 11, Kind.ITEM).filter().equals(List.of("minecraft:iron_ingot"))
                    && !wire(10, 11, Kind.ITEM).deny() && anna.player.getOffhandItem().is(Items.IRON_INGOT), said);
            only(anna, Items.GOLD_INGOT);
            said = right(anna, 11, false);
            check("another item joins it", said.startsWith("hand.filter_changed") && wire(10, 11, Kind.ITEM).filter().equals(List.of("minecraft:iron_ingot", "minecraft:gold_ingot")),
                    said);
            only(anna, WireNodes.WIRE_NODE_ITEM.get());
            right(anna, 5, false);
            check("spare Wire Nodes in the off hand are no filter", wire(10, 5, Kind.ITEM).filter().isEmpty(), wire(10, 5, Kind.ITEM));
            only(anna, null);
            air(anna);
        });
    }

    private void kinds() {
        step(1, () -> {
            block(12, Blocks.REDSTONE_BLOCK);
            block(13, Blocks.IRON_BLOCK);
            block(14, Blocks.WATER_CAULDRON);
            block(15, Blocks.CAULDRON);
            chest(16, 0);
            equip(anna, 9);
            right(anna, 12, true);
            var paid = nodes(anna);
            var said = right(anna, 16, false);
            check("nothing in common: refused, and no node is left behind", said.startsWith("hand.nothing_shared") && node(16) == null && nodes(anna) == paid, said);
            right(anna, 13, false);
            check("Auto finds power", wire(12, 13, Kind.ENERGY) != null, net.graph.wires().values());
            right(anna, 14, true);
            only(anna, Items.WATER_BUCKET);
            right(anna, 15, false);
            check("Auto finds fluids, a bucket names one", wire(14, 15, Kind.FLUID) != null && wire(14, 15, Kind.FLUID).filter().equals(List.of("minecraft:water")),
                    net.graph.wires().values());
            only(anna, null);
            choose(anna, Kind.FLUID);
            right(anna, 5, true);
            said = right(anna, 16, false);
            check("a chosen kind the block has no storage for is refused", said.startsWith("hand.no_kind") && node(16) == null, said);
            choose(anna, Kind.ITEM);
            right(anna, 16, false);
            check("the chosen kind is used", wire(5, 16, Kind.ITEM) != null, net.graph.wires().values());
            choose(anna, null);
            air(anna);

            for (var forged : new int[] { -1, Kind.values().length + 1, 99, Integer.MAX_VALUE }) {
                var buffer = Unpooled.buffer();
                VarInt.write(buffer, forged);
                check("a kind that does not exist reads as Auto: " + forged, WireView.Choose.CODEC.decode(buffer).kind().isEmpty(), "");
            }
        });
    }

    private void groups() {
        step(1, () -> {
            for (var i = 20; i < 24; i++) {
                chest(i, 0);
                right(anna, i, false);
            }

            store.apply(net, WireEdit.group(List.of(box(20), box(21)), "Pair"));
            right(anna, 20, true);
            var same = right(anna, 21, false);
            check("two of one group are not linked", same.startsWith("hand.same_group"), same);
            var said = right(anna, 22, false);
            check("a link of one node is that of its group, and says so", said.contains("hand.group") && wire(21, 22, Kind.ITEM) != null, said);
            right(anna, 21, true);
            check("the other node of the group finds the same link", right(anna, 22, false).startsWith("hand.already "), net.graph.wires().values());
            air(anna);
        });
    }

    private void removing() {
        step(1, () -> {
            equip(anna, 0);
            right(anna, 23, true);
            var said = left(anna, 23);
            check("a left click takes the node off, not the block", said.startsWith("hand.removed ") && node(23) == null && nodes(anna) == 1
                    && level.getBlockState(pos(23)).is(Blocks.CHEST), said);
            check("which was held: let go", !air(anna).startsWith("hand.let_go"), "");
            check("the next left click finds none", left(anna, 23).startsWith("hand.no_node"), "");
            anna.player.setGameMode(GameType.CREATIVE);

            for (var i = 0; i < 3; i++)
                left(anna, 23);

            check("in creative the block stays too", level.getBlockState(pos(23)).is(Blocks.CHEST), level.getBlockState(pos(23)));
            anna.player.gameMode.destroyBlock(pos(23));
            check("not even a changed client breaks it with the tool", level.getBlockState(pos(23)).is(Blocks.CHEST), level.getBlockState(pos(23)));
            anna.player.setGameMode(GameType.SURVIVAL);
            anna.player.setPos(Vec3.atCenterOf(pos(22)).add(0, 40, 0));
            anna.player.gameMode.handleBlockBreakAction(pos(22), Action.START_DESTROY_BLOCK, Direction.UP, level.getMaxBuildHeight(), 0);
            check("not from far away", node(22) != null, "gone");
        });
    }

    private void strangers() {
        step(3, () -> {
            equip(ben, 5);
            stand(ben, 22, false);
            ben.forget();
        });
        step(1, () -> {
            var links = ben.take(WireView.Links.class);
            check("a stranger with the tool is sent nothing of it", links.stream().allMatch(l -> l.points().isEmpty() && l.lines().isEmpty()), links);
            check("a stranger can't hold, open or remove", harmless(() -> check("and is told", right(ben, 22, true).startsWith("not_yours") && right(ben, 22, false).startsWith("not_yours")
                    && left(ben, 22).startsWith("not_yours"), "")) && node(22) != null, "changed");
            net.members.put(ben.id(), "Ben");
            net.touch();
            store.use(ben.player, net);
        });
        step(3, () -> ben.forget());
        step(4, () -> {
            check("a member can", right(ben, 22, true).startsWith("hand.taken.sends"), "");
        });
        step(1, () -> {
            var known = ben.take(WireView.Hand.class);
            check("and is told what they hold", !known.isEmpty() && known.getLast().held().isPresent(), known);
            net.members.clear();
            net.touch();
            chest(24, 0);
            var said = right(ben, 24, false);
            check("access lost while holding: let go, no link in that network", !net.graph.nodes().containsKey(node(24) == null ? UUID.randomUUID() : node(24).getUUID())
                    && net.graph.wires().values().stream().noneMatch(w -> w.from() == box(22)), said);
        });
        step(3, () -> ben.forget());
        step(3, () -> {
            right(anna, 22, true);
            equip(anna, 5);
            right(anna, 5, false);
        });
        step(1, () -> {
            check("changes of the network don't reach them any more", ben.take(WireView.Links.class).isEmpty(), "sent");
            var mine = anna.take(WireView.Links.class);
            check("its owner sees them at once", !mine.isEmpty() && mine.getLast().lines().stream().anyMatch(l -> l.from() == box(22) && l.to() == box(5) && l.running())
                    && mine.getLast().points().stream().anyMatch(p -> p.pos().equals(pos(5)) && p.box() == box(5)), mine.size());
            check("the packet arrives as it was", !mine.isEmpty() && ScriptedPlayer.sent(WireView.Links.CODEC, mine.getLast()).equals(mine.getLast()), "");
            air(anna);
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            store.apply(net, WireEdit.disconnect(wire(22, 5, Kind.ITEM).id()));
            anna.forget();
        });
        step(3, () -> {
        });
        step(1, () -> check("without the tool nothing is sent", anna.take(WireView.Links.class).isEmpty(), "sent"));
    }

    private void across() {
        step(1, () -> {
            equip(anna, 5);
            var other = store.create(anna.id(), "Anna", "Other");
            chest(25, 0);
            WireNodePlacement.place(level, pos(25), Direction.UP, other);
            right(anna, 22, true);
            check("networks that are not linked exchange nothing", harmless(() -> check("and it says so", right(anna, 25, false).startsWith("hand.not_linked"), "")), "changed");
            WireManage.run(anna.player, net.id, WireManage.Op.LINK, "", other.id, false);
            var said = right(anna, 25, false);
            var boxes = net.graph.boxes().values().stream().filter(b -> b.remote().isPresent()).toList();
            check("linked ones do, with the box on the chart", said.startsWith("hand.links ") && boxes.size() == 1
                    && net.graph.wires().values().stream().anyMatch(w -> w.from() == box(22) && w.to() == boxes.getFirst().id()), said);
            var again = right(anna, 25, false);
            check("again: still one box and one wire", again.startsWith("hand.already ") && net.graph.boxes().values().stream().filter(b -> b.remote().isPresent()).count() == 1, again);
            right(anna, 25, true);
            var back = right(anna, 22, false);
            check("from the other side it uses the same link", back.contains("hand.loop") && other.graph.wires().isEmpty()
                    && net.graph.wires().values().stream().anyMatch(w -> w.from() == boxes.getFirst().id() && w.to() == box(22)), back);
        });
    }
}
