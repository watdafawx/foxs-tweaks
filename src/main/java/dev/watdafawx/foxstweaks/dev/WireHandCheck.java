package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.WireWheel.Act;
import dev.watdafawx.foxstweaks.wires.WireWheel.Pull;
import dev.watdafawx.foxstweaks.wires.WireWheel.Spot;
import dev.watdafawx.foxstweaks.wires.WireWheel.Target;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * The part of {@link WiresCheck} about wiring in the world: clicks of the Wire Tool through the game's own handlers, what a client sends for
 * a pull and from the round menu, forged ones too, who may do it, what can be undone, and that no Wire Node or upgrade is lost or made up.
 * Its power blocks are the ones {@link WiresCheck} gives storage.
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

    private static int has(ScriptedPlayer who, Item item) {
        return who.player.getInventory().countItem(item);
    }

    private int nodes(ScriptedPlayer who) {
        return has(who, WireNodes.WIRE_NODE_ITEM.get());
    }

    /** All there are of an item, in inventories and on the ground. */
    private int loose(Item item) {
        return has(anna, item) + has(ben, item) + level.getEntitiesOfClass(ItemEntity.class, area()).stream().filter(e -> e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static AABB area() {
        return new AABB(-10, 225, -10, 30, 250, 30);
    }

    private int allNodes() {
        return loose(WireNodes.WIRE_NODE_ITEM.get()) + level.getEntitiesOfClass(WireNodeEntity.class, area()).size();
    }

    private static void reach(ScriptedPlayer who, double blocks) {
        who.player.getAttribute(Attributes.BLOCK_INTERACTION_RANGE).setBaseValue(blocks);
    }

    private void stand(ScriptedPlayer who, int i) {
        who.player.setPos(Vec3.atCenterOf(pos(i)).add(0, 1, 0));
        who.forget();
    }

    private String right(ScriptedPlayer who, int i) {
        stand(who, i);
        who.player.gameMode.useItemOn(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos(i)), Direction.UP, pos(i), false));
        return said(who);
    }

    private String air(ScriptedPlayer who) {
        who.forget();
        who.player.gameMode.useItem(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND);
        return said(who);
    }

    private String left(ScriptedPlayer who, int i) {
        stand(who, i);
        who.player.gameMode.handleBlockBreakAction(pos(i), Action.START_DESTROY_BLOCK, Direction.UP, level.getMaxBuildHeight(), 0);
        return said(who);
    }

    private static Spot spot(int i) {
        return new Spot(pos(i), Direction.UP);
    }

    private static List<Integer> many(int... blocks) {
        return IntStream.of(blocks).boxed().toList();
    }

    private String pull(ScriptedPlayer who, List<Integer> from, int to, boolean flipped, Kind kind) {
        who.forget();
        WireHand.handle(who.player, ScriptedPlayer.sent(Pull.CODEC, new Pull(from.stream().map(WireHandCheck::spot).toList(), spot(to), flipped, Optional.ofNullable(kind))));
        return said(who);
    }

    private String pull(ScriptedPlayer who, int from, int to) {
        return pull(who, List.of(from), to, false, null);
    }

    private String act(ScriptedPlayer who, Target target, WireWheel.Action action, String text) {
        who.forget();
        WireHand.handle(who.player, ScriptedPlayer.sent(Act.CODEC, new Act(target, action, text)));
        return said(who);
    }

    private String act(ScriptedPlayer who, int block, WireWheel.Action action, String text) {
        return act(who, new Target.Block(spot(block)), action, text);
    }

    private String act(ScriptedPlayer who, Wire wire, WireWheel.Action action, String text) {
        return act(who, new Target.Link(net.id, wire.id()), action, text);
    }

    private String undo(ScriptedPlayer who) {
        return act(who, new Target.Floor(), WireWheel.Action.UNDO, "");
    }

    /** The menu that came in last, or null. */
    private static WireWheel.Menu menu(ScriptedPlayer who) {
        var all = who.take(WireWheel.Menu.class);
        return all.isEmpty() ? null : all.getLast();
    }

    private void choose(ScriptedPlayer who, Kind kind) {
        WireHand.handle(who.player, ScriptedPlayer.sent(WireView.Choose.CODEC, new WireView.Choose(Optional.ofNullable(kind))));
    }

    /** The keys of what the action bar said last, with those of its parts and values. */
    private static String said(ScriptedPlayer who) {
        var all = who.take(ClientboundSystemChatPacket.class).stream().filter(ClientboundSystemChatPacket::overlay).toList();
        return all.isEmpty() ? "" : keys(all.getLast().content());
    }

    private static String keys(Component text) {
        var keys = new StringBuilder();
        keys(text, keys);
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
            level.getEntitiesOfClass(WireNodeEntity.class, area()).forEach(n -> n.discard());
            level.getEntitiesOfClass(ItemEntity.class, area()).forEach(n -> n.discard());
            anna = new ScriptedPlayer(server, "Anna");
            ben = new ScriptedPlayer(server, "Ben");

            for (var who : List.of(anna, ben)) {
                who.player.setGameMode(GameType.SURVIVAL);
                who.player.setNoGravity(true);
                // So that a pull across the field does not have to be walked. Reach has its own checks.
                reach(who, 20);
            }
        });
        factory();
        refusals();
        forged();
        menus();
        lines();
        mode();
        kinds();
        groups();
        removing();
        undoing();
        strangers();
        across();
        telling();
        step(1, () -> {
            claimed = false;
            anna.leave();
            ben.leave();
            List.copyOf(store.nets()).forEach(store::delete);

            for (var i = 0; i < 42; i++)
                block(i, Blocks.AIR);
        });
    }

    /** Two sources, one storage, two targets, with two pulls. */
    private void factory() {
        step(40, () -> {
            for (var i = 0; i < 6; i++)
                chest(i, i < 2 ? 64 : 0);

            equip(anna, 6);
            stand(anna, 2);
            var first = pull(anna, many(0, 1), 2, false, null);
            net = store.currentOf(anna.player);
            check("a pull over two blocks into a third links both", first.startsWith("hand.links ") && first.contains("hand.many") && first.contains("hand.word.item")
                    && wire(0, 2, Kind.ITEM) != null && wire(1, 2, Kind.ITEM) != null && net.graph.wires().size() == 2, first);
            check("with a node on each, one item each", nodes(anna) == 3 && allNodes() == 6 && net.id.equals(node(2).network()), nodes(anna) + " " + allNodes());
            var back = pull(anna, many(3, 4), 2, true, null);
            check("flipped: the last one feeds the others", back.startsWith("hand.links ") && wire(2, 3, Kind.ITEM) != null && wire(2, 4, Kind.ITEM) != null
                    && net.graph.wires().size() == 4 && nodes(anna) == 1, back);
            anna.forget();
        });
        step(1, () -> {
            var total = logs(0) + logs(1) + logs(2) + logs(3) + logs(4);
            check("two sources, a storage and two targets work without the chart", logs(0) + logs(1) == 0 && logs(3) + logs(4) > 0 && total == 128,
                    logs(0) + " " + logs(1) + " " + logs(2) + " " + logs(3) + " " + logs(4));
            check("nothing stays switched on after a pull", anna.take(WireView.Hand.class).stream().allMatch(h -> h.held().isEmpty()), "held");
            right(anna, 5);
            check("so the next click links nothing and places nothing", net.graph.wires().size() == 4 && node(5) == null && nodes(anna) == 1, net.graph.wires().values());
            var again = pull(anna, 0, 2);
            check("the same link again is not doubled", again.startsWith("hand.already ") && net.graph.wires().size() == 4, again);
            var loop = pull(anna, 3, 2);
            check("a loop is made, with a warning", loop.contains("hand.loop") && wire(3, 2, Kind.ITEM) != null, loop);
        });
    }

    private void refusals() {
        step(1, () -> {
            block(6, Blocks.STONE);
            chest(7, 0);
            chest(8, 0);
            equip(anna, 1);
            var said = pull(anna, 6, 5);
            check("none from a block without storage, and no node is left behind", said.startsWith("no_capability") && node(5) == null && node(6) == null && nodes(anna) == 1, said);
            said = pull(anna, 7, 5);
            check("two are needed: said before one is placed", said.startsWith("hand.need_nodes") && node(5) == null && node(7) == null && nodes(anna) == 1, said);
            equip(anna, 0);
            said = pull(anna, 7, 2);
            check("none without the item", said.startsWith("no_node_item") && node(7) == null, said);
            anna.player.setGameMode(GameType.CREATIVE);
            said = pull(anna, 7, 5);
            check("free in creative", said.startsWith("hand.links") && wire(7, 5, Kind.ITEM) != null, said);
            anna.player.setGameMode(GameType.SURVIVAL);
            equip(anna, 5);
            var lock = new CompoundTag();
            lock.putString("Lock", "secret");
            level.getBlockEntity(pos(8)).loadWithComponents(lock, level.registryAccess());
            check("none on a locked chest", pull(anna, 8, 5).startsWith("hand.not_allowed") && pull(anna, 5, 8).startsWith("hand.not_allowed") && node(8) == null && nodes(anna) == 5,
                    "" + node(8));
            chest(9, 0);
            said = pull(anna, many(9, 6, 8), 5, false, null);
            check("what can't be linked does not stop the others, and is counted", said.contains("hand.links ") && said.contains("hand.some_failed") && wire(9, 5, Kind.ITEM) != null
                    && nodes(anna) == 4 && node(6) == null && node(8) == null, said);
            chest(10, 0);
            claimed = true;
            check("nothing where a claim forbids it", harmless(() -> {
                pull(anna, 10, 5);
                pull(anna, 5, 10);
                right(anna, 10);
                left(anna, 5);
                act(anna, 5, WireWheel.Action.REMOVE, "");
                act(anna, 10, WireWheel.Action.COLLECT, "");
                act(anna, 5, WireWheel.Action.SEND, "");
                act(anna, 5, WireWheel.Action.FILTER, "minecraft:stick");
            }) && node(10) == null && node(5) != null && nodes(anna) == 4, "changed");
            claimed = false;
            anna.player.setGameMode(GameType.ADVENTURE);
            check("nothing in adventure mode", harmless(() -> {
                pull(anna, 10, 5);
                left(anna, 5);
                act(anna, 5, WireWheel.Action.REMOVE, "");
            }) && node(10) == null && node(5) != null, node(10) + " " + node(5));
            anna.player.setGameMode(GameType.SPECTATOR);
            check("nor as a spectator", harmless(() -> {
                pull(anna, 10, 5);
                act(anna, 5, WireWheel.Action.REMOVE, "");
            }) && node(10) == null && node(5) != null, node(10) + " " + node(5));
            anna.player.setGameMode(GameType.SURVIVAL);
            anna.player.setNoGravity(true);
        });
    }

    /** What no honest client sends. */
    private void forged() {
        step(1, () -> {
            stand(anna, 5);
            reach(anna, 4.5);
            var said = new String[3];
            check("blocks out of reach", harmless(() -> {
                anna.player.setPos(Vec3.atCenterOf(pos(5)).add(0, 12, 0));
                said[0] = pull(anna, 10, 5);
                said[1] = act(anna, 5, WireWheel.Action.REMOVE, "");
                said[2] = act(anna, 10, WireWheel.Action.COLLECT, "");
            }) && node(5) != null && node(10) == null && List.of(said).stream().allMatch(s -> s.startsWith("hand.too_far")), List.of(said));
            check("nor a left click from far", harmless(() -> {
                anna.player.setPos(Vec3.atCenterOf(pos(5)).add(0, 40, 0));
                anna.player.gameMode.handleBlockBreakAction(pos(5), Action.START_DESTROY_BLOCK, Direction.UP, level.getMaxBuildHeight(), 0);
            }) && node(5) != null, "gone");
            reach(anna, 20);
            stand(anna, 5);
            check("a block that is not loaded", harmless(() -> {
                WireHand.handle(anna.player, new Pull(List.of(new Spot(new BlockPos(9000, 236, 9000), Direction.UP)), spot(5), false, Optional.empty()));
                WireHand.handle(anna.player, new Act(new Target.Block(new Spot(new BlockPos(9000, 236, 9000), Direction.UP)), WireWheel.Action.COLLECT, ""));
            }) && !level.isLoaded(new BlockPos(9000, 236, 9000)), "changed");
            check("a pull from nothing", harmless(() -> pull(anna, List.of(), 5, false, null)), "changed");
            check("a pull from a block to itself", harmless(() -> pull(anna, 5, 5)), "changed");
            var before = net.graph.wires().size();
            pull(anna, many(10, 10, 10, 5), 5, false, null);
            check("the same block again and again counts once", net.graph.wires().size() == before + 1 && nodes(anna) == 3 && allNodes() == nodes(anna) + placedNodes(), nodes(anna));
            var tooMany = new ArrayList<Spot>();

            for (var i = 0; i <= WireWheel.MOST; i++)
                tooMany.add(spot(0));

            var refused = false;

            try {
                ScriptedPlayer.sent(Pull.CODEC, new Pull(tooMany, spot(5), false, Optional.empty()));
            } catch (RuntimeException e) {
                refused = true;
            }

            check("more blocks than a pull may have are not even read", refused, "read");
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            check("without the tool in hand nothing works", harmless(() -> {
                pull(anna, 5, 2);
                act(anna, 5, WireWheel.Action.REMOVE, "");
                act(anna, 5, WireWheel.Action.COLLECT, "");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.REMOVE, "");
                undo(anna);
            }) && node(5) != null, "changed");
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
            check("wires that don't exist, other actions than the menu has for it, nonsense as text", harmless(() -> {
                act(anna, new Target.Link(net.id, 99999), WireWheel.Action.REMOVE, "");
                act(anna, new Target.Link(UUID.randomUUID(), 1), WireWheel.Action.REMOVE, "");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.COLLECT, "");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.CARRIES, "NONSENSE");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FASTER, "NONSENSE");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "not an id");
                act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:no_such_item");
                act(anna, new Target.Floor(), WireWheel.Action.NETWORK, "nonsense");
                act(anna, new Target.Floor(), WireWheel.Action.REMOVE, "");
            }), "changed");
            air(anna);

            for (var number : new int[] { -1, Kind.values().length + 1, 99, Integer.MAX_VALUE }) {
                var buffer = Unpooled.buffer();
                VarInt.write(buffer, number);
                check("a kind that does not exist reads as Auto: " + number, WireView.Choose.CODEC.decode(buffer).kind().isEmpty(), "");
            }
        });
    }

    private int placedNodes() {
        return level.getEntitiesOfClass(WireNodeEntity.class, area()).size();
    }

    private void menus() {
        step(1, () -> {
            chest(11, 0);
            right(anna, 11);
            var menu = menu(anna);
            check("a click on a block opens its menu, and puts no node there", menu != null && menu.target().equals(new Target.Block(spot(11))) && menu.about().isPresent()
                    && !menu.about().get().node() && node(11) == null && nodes(anna) == 3, menu);
            right(anna, 5);
            menu = menu(anna);
            check("with a node it says how it is linked", menu != null && menu.about().filter(a -> a.node() && a.links() == 3 && a.filters() == 3 && a.kind().filter(k -> k == Kind.ITEM).isPresent()).isPresent(),
                    menu);
            air(anna);
            menu = menu(anna);
            check("a click on the air opens the one of the network, with what Undo would do", menu != null && menu.target() instanceof Target.Floor && menu.undo().isPresent(), menu);
            right(anna, 6);
            menu = menu(anna);
            check("so does one on a block nothing can be linked to", menu != null && menu.target() instanceof Target.Floor, menu);
            check("no chart opened by itself", anna.take(WireNetwork.Snapshot.class).stream().noneMatch(s -> s.data().open()), "open");
            act(anna, new Target.Floor(), WireWheel.Action.CHART, "");
        });
        step(1, () -> {
            check("Chart opens it", anna.take(WireNetwork.Snapshot.class).stream().anyMatch(s -> s.data().open()), "no snapshot");
            var second = store.create(anna.id(), "Anna", "Second");
            act(anna, new Target.Floor(), WireWheel.Action.NETWORK, second.id.toString());
            check("Network switches", store.currentOf(anna.player) == second, store.currentOf(anna.player).name());
            var theirs = store.create(ben.id(), "Ben", "Bens");
            var said = act(anna, new Target.Floor(), WireWheel.Action.NETWORK, theirs.id.toString());
            check("not to one of someone else, which is not told apart from none", store.currentOf(anna.player) == second && said.startsWith("gone"), said);
            store.delete(second);
            store.delete(theirs);
            store.use(anna.player, net);
        });
    }

    private void lines() {
        step(1, () -> {
            var id = wire(10, 5, Kind.ITEM).id();
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.OPEN, "");
            var menu = menu(anna);
            check("the menu of a link: what it can carry, and its upgrades", menu != null && menu.stock().size() == Tier.UPGRADES.size() && menu.about().filter(a -> a.kinds().contains(Kind.ITEM)
                    && a.kinds().contains(Kind.REDSTONE) && !a.kinds().contains(Kind.FLUID)).isPresent(), menu);
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:iron_ingot");
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:gold_ingot");
            menu = menu(anna);
            check("Filter puts items into the list", wire(10, 5, Kind.ITEM).filter().equals(List.of("minecraft:iron_ingot", "minecraft:gold_ingot")) && !wire(10, 5, Kind.ITEM).deny()
                    && menu != null && menu.about().get().filter().size() == 2, wire(10, 5, Kind.ITEM));
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:iron_ingot");
            check("the same again takes one out", wire(10, 5, Kind.ITEM).filter().equals(List.of("minecraft:gold_ingot")), wire(10, 5, Kind.ITEM));
            var said = act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.CARRIES, "FLUID");
            check("Carries: not what the blocks have no storage for", said.startsWith("hand.nothing_shared") && net.graph.wires().get(id).kind() == Kind.ITEM, said);

            var before = wire(10, 5, Kind.ITEM);
            act(anna, before, WireWheel.Action.REVERSE, "");
            check("Reverse turns the link round and keeps its filter", net.graph.wires().get(id).equals(before.reversed()), net.graph.wires().get(id));
            undo(anna);
            check("Undo turns it back", net.graph.wires().get(id).equals(before), net.graph.wires().get(id));
            store.apply(net, WireEdit.connect(before.to(), before.from(), Kind.ITEM));
            var other = wire(5, 10, Kind.ITEM);
            said = act(anna, before, WireWheel.Action.REVERSE, "");
            check("not onto a wire of its kind the other way", net.graph.wires().get(id).equals(before) && said.contains("reverse_taken"), said);
            act(anna, before, WireWheel.Action.REVERSE_ALL, "");
            check("Reverse all swaps both", net.graph.wires().get(id).equals(before.reversed()) && net.graph.wires().get(other.id()).equals(other.reversed()), net.graph.wires().values());
            undo(anna);
            check("and Undo both", net.graph.wires().get(id).equals(before) && net.graph.wires().get(other.id()).equals(other), net.graph.wires().values());
            store.apply(net, WireEdit.disconnect(other.id()));

            var gold = Tier.GOLD.icon().getItem();
            anna.player.getInventory().setItem(21, new ItemStack(gold, 1));
            said = act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FASTER, "GOLD");
            check("Faster takes the upgrade out of the inventory", wire(10, 5, Kind.ITEM).tier() == Tier.GOLD && has(anna, gold) == 0 && said.startsWith("hand.tier.now"), said);
            said = act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FASTER, "DIAMOND");
            check("one they don't have: said, nothing changes", wire(10, 5, Kind.ITEM).tier() == Tier.GOLD && said.contains("needs_upgrade") && loose(gold) == 0, said);
            said = act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.CARRIES, "REDSTONE");
            check("changed to redstone: no speed, no filter, and the upgrade is back", net.graph.wires().get(id).kind() == Kind.REDSTONE && net.graph.wires().get(id).tier() == Tier.BASIC
                    && net.graph.wires().get(id).filter().isEmpty() && has(anna, gold) == 1, said + net.graph.wires().get(id));
            act(anna, net.graph.wires().get(id), WireWheel.Action.FASTER, "GOLD");
            check("a signal takes no upgrade", net.graph.wires().get(id).tier() == Tier.BASIC && has(anna, gold) == 1, net.graph.wires().get(id));
            undo(anna);
            check("Undo brings back kind, filter and upgrade together", net.graph.wires().get(id).kind() == Kind.ITEM && net.graph.wires().get(id).tier() == Tier.GOLD
                    && net.graph.wires().get(id).filter().equals(List.of("minecraft:gold_ingot")) && loose(gold) == 0, net.graph.wires().get(id));
            undo(anna);
            check("then the upgrade", net.graph.wires().get(id).tier() == Tier.BASIC && has(anna, gold) == 1, net.graph.wires().get(id));
            undo(anna);
            undo(anna);
            undo(anna);
            check("then the filter, step by step", net.graph.wires().get(id).filter().isEmpty(), net.graph.wires().get(id));
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FASTER, "GOLD");
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:stick");
            said = act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.REMOVE, "");
            check("Remove takes only the link and gives its upgrade back", said.startsWith("hand.unlinked") && wire(10, 5, Kind.ITEM) == null && node(10) != null && has(anna, gold) == 1, said);
            undo(anna);
            check("Undo: with filter and upgrade, paid again", wire(10, 5, Kind.ITEM) != null && wire(10, 5, Kind.ITEM).tier() == Tier.GOLD && loose(gold) == 0
                    && wire(10, 5, Kind.ITEM).filter().equals(List.of("minecraft:stick")), wire(10, 5, Kind.ITEM));
            act(anna, wire(10, 5, Kind.ITEM), WireWheel.Action.REMOVE, "");
            anna.player.getInventory().setItem(21, ItemStack.EMPTY);
            anna.player.getInventory().clearOrCountMatchingItems(s -> s.is(gold), -1, anna.player.inventoryMenu.getCraftSlots());
            said = undo(anna);
            check("without the upgrade the link comes back plain, and it is said", wire(10, 5, Kind.ITEM) != null && wire(10, 5, Kind.ITEM).tier() == Tier.BASIC && loose(gold) == 0
                    && said.contains("undo.partly") && said.contains("no_upgrade"), said);
            act(anna, 5, WireWheel.Action.FILTER, "minecraft:coal");
            check("Filter of a block is that of all its links", net.graph.wires().values().stream().filter(w -> w.from() == box(5) || w.to() == box(5))
                    .allMatch(w -> w.filter().contains("minecraft:coal")), net.graph.wires().values());
            undo(anna);
            check("and one step to undo", net.graph.wires().values().stream().noneMatch(w -> w.filter().contains("minecraft:coal")), net.graph.wires().values());
        });
    }

    private void mode() {
        step(3, () -> {
            equip(anna, 9);
            chest(12, 0);
            chest(13, 0);
            chest(14, 0);
            store.use(anna.player, net);
            stand(anna, 12);
            act(anna, 12, WireWheel.Action.COLLECT, "");
            check("Collect puts a node there and links nothing yet", node(12) != null && nodes(anna) == 8 && net.graph.boxOf(node(12).getUUID()) != null, nodes(anna));
        });
        step(3, () -> {
            var hands = anna.take(WireView.Hand.class);
            var hand = hands.isEmpty() ? null : hands.getLast();
            check("the client is told, for its banner", hand != null && hand.held().filter(h -> h.pos().equals(pos(12)) && !h.sends() && h.network().equals(net.id)).isPresent(), hands);
            anna.player.setShiftKeyDown(true);
            right(anna, 13);
            check("Shift-click opens the chest without wiring it", anna.player.containerMenu != anna.player.inventoryMenu && node(13) == null, anna.player.containerMenu);
            anna.player.closeContainer();
            anna.player.setShiftKeyDown(false);
            anna.player.getInventory().selected = (anna.player.getInventory().selected + 1) % 9;
            anna.player.teleportTo(server.getLevel(Level.NETHER), 0, 100, 0, 0, 0);
        });
        step(4, () -> {
            anna.player.teleportTo(level, pos(12).getX(), pos(12).getY() + 1, pos(12).getZ(), 0, 0);
            anna.player.getInventory().selected = (anna.player.getInventory().selected + 8) % 9;
            var said = right(anna, 13);
            check("each click links one block", said.startsWith("hand.links") && wire(13, 12, Kind.ITEM) != null, said);
            right(anna, 14);
            check("and the next", wire(14, 12, Kind.ITEM) != null && nodes(anna) == 6, net.graph.wires().values());
            check("not the block itself", harmless(() -> check("and it says so", right(anna, 12).startsWith("hand.itself"), "")), "changed");
            said = air(anna);
            check("a click on the floor ends it", said.startsWith("hand.stopped.takes") && menu(anna) == null, said);
            right(anna, 5);
            check("then clicks open menus again", menu(anna) != null && wire(5, 12, Kind.ITEM) == null, "");
            act(anna, 12, WireWheel.Action.SEND, "");
            said = right(anna, 5);
            check("Send to: the other way", wire(12, 5, Kind.ITEM) != null, said);
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            anna.forget();
        });
        step(3, () -> {
        });
        step(3, () -> {
            var hands = anna.take(WireView.Hand.class);
            check("putting the tool away ends it", !hands.isEmpty() && hands.getLast().held().isEmpty(), hands);
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        });
        step(3, () -> {
            var before = net.graph.wires().size();
            right(anna, 2);
            check("also after it is taken out again", net.graph.wires().size() == before && menu(anna) != null, "linked");
            act(anna, 13, WireWheel.Action.SEND, "");
            net.graph.removeNode(node(13).getUUID());
            node(13).discard();
            check("a block that is gone ends it, nothing is linked", harmless(() -> right(anna, 5)), net.graph.wires().values());
            check("and it stays off", !air(anna).startsWith("hand.stopped"), "");
            act(anna, 12, WireWheel.Action.SEND, "");
            var said = left(anna, 12);
            check("so does taking its node off", said.startsWith("hand.removed") && !air(anna).startsWith("hand.stopped"), said);
        });
    }

    private void kinds() {
        step(1, () -> {
            block(12, Blocks.REDSTONE_BLOCK);
            block(13, Blocks.IRON_BLOCK);
            block(14, Blocks.WATER_CAULDRON);
            block(15, Blocks.CAULDRON);
            chest(16, 0);
            block(17, Blocks.REDSTONE_LAMP);
            block(18, Blocks.LEVER);
            equip(anna, 9);
            stand(anna, 14);
            var said = pull(anna, 12, 16);
            check("nothing in common: refused, and no node is left behind", said.startsWith("hand.nothing_shared") && node(12) == null && node(16) == null && nodes(anna) == 9, said);
            pull(anna, 12, 13);
            check("Auto finds power", wire(12, 13, Kind.ENERGY) != null, net.graph.wires().values());
            pull(anna, 14, 15);
            check("Auto finds fluids", wire(14, 15, Kind.FLUID) != null, net.graph.wires().values());
            var paid = nodes(anna);
            said = pull(anna, List.of(5), 16, false, Kind.FLUID);
            check("a chosen kind the block has no storage for is refused", said.startsWith("hand.no_kind") && node(16) == null && nodes(anna) == paid, said);
            pull(anna, List.of(5), 16, false, Kind.ITEM);
            check("the chosen kind is used", wire(5, 16, Kind.ITEM) != null, net.graph.wires().values());
            said = pull(anna, 18, 17);
            check("Auto never makes redstone", node(17) == null && node(18) == null && net.graph.wires().values().stream().noneMatch(w -> w.kind() == Kind.REDSTONE), said);
            said = pull(anna, List.of(18), 17, false, Kind.REDSTONE);
            check("chosen, it links a lever with a lamp", wire(18, 17, Kind.REDSTONE) != null && said.contains("hand.word.redstone"), said);
            pull(anna, List.of(12), 13, false, Kind.REDSTONE);
            check("beside another kind between the same two", wire(12, 13, Kind.REDSTONE) != null && wire(12, 13, Kind.ENERGY) != null, net.graph.wires().values());

            stand(anna, 5);
            act(anna, 5, WireWheel.Action.SEND, "");
            choose(anna, Kind.REDSTONE);
            right(anna, 13);
            check("what is chosen while sending is used for each", wire(5, 13, Kind.REDSTONE) != null, net.graph.wires().values());
            air(anna);
            choose(anna, Kind.REDSTONE);
            act(anna, 2, WireWheel.Action.SEND, "");
            right(anna, 16);
            check("and forgotten afterwards", wire(2, 16, Kind.ITEM) != null && wire(2, 16, Kind.REDSTONE) == null, net.graph.wires().values());
            air(anna);
        });
    }

    private void groups() {
        step(1, () -> {
            for (var i = 20; i < 24; i++) {
                chest(i, 0);
                WireNodePlacement.place(level, pos(i), Direction.UP, net);
            }

            store.apply(net, WireEdit.group(List.of(box(20), box(21)), "Pair"));
            stand(anna, 21);
            var same = pull(anna, 20, 21);
            check("two of one group are not linked", same.startsWith("hand.same_group"), same);
            var said = pull(anna, 20, 22);
            check("a link of one node is that of its group, and says so", said.contains("hand.group") && wire(21, 22, Kind.ITEM) != null, said);
            check("the other node of the group finds the same link", pull(anna, 21, 22).startsWith("hand.already "), net.graph.wires().values());
            left(anna, 21);
            check("a node of a group goes alone", node(21) == null && net.graph.boxOf(node(20).getUUID()).nodes().size() == 1 && wire(20, 22, Kind.ITEM) != null, net.graph.boxes().values());
            undo(anna);
            check("and comes back into the group", node(21) != null && net.graph.boxOf(node(20).getUUID()).nodes().size() == 2 && box(20) == box(21)
                    && net.graph.boxOf(node(20).getUUID()).name().equals("Pair"), net.graph.boxes().values());
        });
    }

    private void removing() {
        step(1, () -> {
            equip(anna, 0);
            var said = left(anna, 23);
            check("a left click takes the node off, not the block", said.startsWith("hand.removed ") && node(23) == null && nodes(anna) == 1
                    && level.getBlockState(pos(23)).is(Blocks.CHEST), said);
            check("the next left click finds none", left(anna, 23).startsWith("hand.no_node"), "");
            anna.player.setGameMode(GameType.CREATIVE);

            for (var i = 0; i < 3; i++)
                left(anna, 23);

            check("in creative the block stays too", level.getBlockState(pos(23)).is(Blocks.CHEST), level.getBlockState(pos(23)));
            anna.player.gameMode.destroyBlock(pos(23));
            check("not even a changed client breaks it with the tool", level.getBlockState(pos(23)).is(Blocks.CHEST), level.getBlockState(pos(23)));
            anna.player.setGameMode(GameType.SURVIVAL);
        });
    }

    private void undoing() {
        step(1, () -> {
            for (var i = 25; i < 30; i++)
                chest(i, 0);

            // With enough of everything, so that no step has to wait for an item.
            equip(anna, 64);

            for (var i = 0; i < 50 && !undo(anna).startsWith("hand.undo.nothing"); i++);

            check("everything can be undone to the end", undo(anna).startsWith("hand.undo.nothing"), undo(anna));
            equip(anna, 3);
            stand(anna, 27);
            var all = allNodes();
            var before = net.graph.wires().size();
            pull(anna, many(25, 26), 27, false, null);
            check("(a pull of two)", nodes(anna) == 0 && wire(25, 27, Kind.ITEM) != null && wire(26, 27, Kind.ITEM) != null, "");
            var said = undo(anna);
            check("Undo takes back a whole pull: links, nodes, and the items are back", said.startsWith("hand.undo.done") && nodes(anna) == 3 && node(25) == null && node(26) == null
                    && node(27) == null && allNodes() == all, said + allNodes());
            check("nothing is left of it", net.graph.wires().size() == before, net.graph.wires().size());
            check("once more: nothing to undo, nothing made up", undo(anna).startsWith("hand.undo.nothing") && allNodes() == all, allNodes());

            // ---- a node with all that hangs on it
            pull(anna, many(25, 26), 27, false, null);
            var gold = Tier.GOLD.icon().getItem();
            anna.player.getInventory().setItem(22, new ItemStack(gold, 1));
            act(anna, wire(25, 27, Kind.ITEM), WireWheel.Action.FASTER, "GOLD");
            act(anna, wire(25, 27, Kind.ITEM), WireWheel.Action.FILTER, "minecraft:stick");
            store.apply(net, WireEdit.rename(box(27), "Store"));
            left(anna, 27);
            check("(taken off: links gone, upgrade and node in the inventory)", node(27) == null && has(anna, gold) == 1 && nodes(anna) == 1, has(anna, gold) + " " + nodes(anna));
            said = undo(anna);
            var back = wire(25, 27, Kind.ITEM);
            check("Undo puts the node back with its links, filter, upgrade and name", said.startsWith("hand.undo.done") && back != null && wire(26, 27, Kind.ITEM) != null
                    && back.tier() == Tier.GOLD && back.filter().equals(List.of("minecraft:stick")) && net.graph.boxOf(node(27).getUUID()).name().equals("Store")
                    && nodes(anna) == 0 && loose(gold) == 0 && allNodes() == all, said + back);

            // ---- without what it takes
            left(anna, 27);
            var spare = anna.player.getInventory().items.stream().filter(s -> s.is(WireNodes.WIRE_NODE_ITEM.get())).findFirst().orElseThrow();
            spare.shrink(1);
            said = undo(anna);
            check("no Wire Node: refused", said.startsWith("no_node_item") && node(27) == null, said);
            anna.player.getInventory().setItem(20, new ItemStack(WireNodes.WIRE_NODE_ITEM.get()));
            said = undo(anna);
            check("and possible once there is one", said.startsWith("hand.undo.done") && node(27) != null && wire(25, 27, Kind.ITEM) != null && nodes(anna) == 0, said);
            reach(anna, 4.5);
            left(anna, 27);
            anna.player.setPos(Vec3.atCenterOf(pos(27)).add(0, 30, 0));
            said = undo(anna);
            check("from where they are now", node(27) != null && nodes(anna) == 0 && allNodes() == all, said);
            reach(anna, 20);

            // ---- others built on it
            chest(28, 0);
            chest(29, 0);
            equip(anna, 2);
            stand(anna, 28);
            pull(anna, 28, 29);
            net.graph.addWire(box(29), box(25), Kind.ITEM);
            said = undo(anna);
            check("a node others use by now stays", said.contains("undo.in_use") && node(29) != null && node(28) == null && wire(29, 25, Kind.ITEM) != null && nodes(anna) == 1, said);

            // ---- lost rights
            net.members.put(ben.id(), "Ben");
            net.touch();
            store.use(ben.player, net);
            equip(ben, 1);
            stand(ben, 28);
            pull(ben, 28, 29);
            check("(a member links)", wire(28, 29, Kind.ITEM) != null, "");
            net.members.clear();
            net.touch();
            check("no Undo in a network they lost", harmless(() -> undo(ben)) && node(28) != null && nodes(ben) == 0, nodes(ben));
            net.members.put(ben.id(), "Ben");
            net.touch();
            left(ben, 28);
            claimed = true;
            check("nor where a claim forbids it", harmless(() -> undo(ben)) && node(28) == null && nodes(ben) == 1, nodes(ben));
            claimed = false;
            net.members.clear();
            net.touch();
            chest(28, 0);
            equip(ben, 0);
        });
    }

    private void strangers() {
        step(3, () -> {
            stand(anna, 21);
            pull(anna, 20, 22);
            equip(ben, 5);
            stand(ben, 22);
            ben.forget();
        });
        step(1, () -> {
            var links = ben.take(WireView.Links.class);
            check("a stranger with the tool is sent nothing of it", links.stream().allMatch(l -> l.points().isEmpty() && l.lines().isEmpty()), links);
            var wire = wire(20, 22, Kind.ITEM);
            check("a stranger can do nothing to it", harmless(() -> {
                check("and is told", right(ben, 22).startsWith("not_yours") && left(ben, 22).startsWith("not_yours") && pull(ben, 22, 16).startsWith("not_yours")
                        && act(ben, 22, WireWheel.Action.SEND, "").startsWith("not_yours") && act(ben, 22, WireWheel.Action.REMOVE, "").startsWith("not_yours"), "");
                check("nor learn of a wire", act(ben, wire, WireWheel.Action.OPEN, "").equals(act(ben, new Target.Link(net.id, 99999), WireWheel.Action.OPEN, "")) && menu(ben) == null, "");
                act(ben, wire, WireWheel.Action.REMOVE, "");
                act(ben, wire, WireWheel.Action.FILTER, "minecraft:stick");
                act(ben, wire, WireWheel.Action.CARRIES, "REDSTONE");
            }) && node(22) != null && nodes(ben) == 5, "changed");
            net.members.put(ben.id(), "Ben");
            net.touch();
            store.use(ben.player, net);
        });
        step(3, () -> ben.forget());
        step(4, () -> act(ben, 22, WireWheel.Action.SEND, ""));
        step(1, () -> {
            var known = ben.take(WireView.Hand.class);
            check("a member can, and is told", !known.isEmpty() && known.getLast().held().isPresent(), known);
            net.members.clear();
            net.touch();
            chest(24, 0);
            var said = right(ben, 24);
            check("access lost meanwhile: it ends, no link in that network", net.graph.wires().values().stream().noneMatch(w -> w.from() == box(22)) && node(24) == null, said);
        });
        step(3, () -> ben.forget());
        step(3, () -> {
            equip(anna, 5);
            stand(anna, 22);
            pull(anna, 22, 5);
        });
        step(1, () -> {
            check("changes of the network don't reach them any more", ben.take(WireView.Links.class).stream().allMatch(l -> l.points().isEmpty() && l.lines().isEmpty()), "sent");
            var mine = anna.take(WireView.Links.class);
            check("its owner sees them at once", !mine.isEmpty() && mine.getLast().network().filter(net.id::equals).isPresent()
                    && mine.getLast().lines().stream().anyMatch(l -> l.from() == box(22) && l.to() == box(5) && l.running())
                    && mine.getLast().points().stream().anyMatch(p -> p.pos().equals(pos(5)) && p.box() == box(5)), mine.size());
            check("the packet arrives as it was", !mine.isEmpty() && anna.arrives(WireView.Links.CODEC, mine.getLast()).equals(mine.getLast()), "");
            anna.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            store.apply(net, WireEdit.disconnect(wire(22, 5, Kind.ITEM).id()));
            anna.forget();
        });
        step(3, () -> anna.forget());
        step(1, () -> check("without the tool nothing is sent", anna.take(WireView.Links.class).isEmpty(), "sent"));
    }

    // ---- what the lines in the world are told

    private final java.util.Map<Integer, WireView.Doing> told = new java.util.HashMap<>();

    private List<WireView.States> told(ScriptedPlayer who) {
        for (var links : who.take(WireView.Links.class)) {
            told.clear();
            links.lines().forEach(l -> told.put(l.id(), l.doing()));
        }

        var states = who.take(WireView.States.class);
        states.forEach(s -> told.putAll(who.arrives(WireView.States.CODEC, s).wires()));
        return states;
    }

    private WireView.Doing doing(int from, int to) {
        return told.get(wire(from, to, Kind.ITEM).id());
    }

    private void telling() {
        step(3, () -> {
            equip(anna, 5);
            chest(40, 0);
            chest(41, 0);
            told.clear();
            pull(anna, 40, 41);
        });
        step(60, () -> {
            told(anna);
            check("a new link comes with what it is at", doing(40, 41) != null && doing(40, 41).cargo().isEmpty(), told);
        });
        step(30, () -> {
            told(anna);
            check("an empty source waits", doing(40, 41).status() == Status.NOTHING_TO_MOVE, told);
            ((Container) level.getBlockEntity(pos(40))).setItem(0, new ItemStack(Items.OAK_LOG, 1));
        });
        // One log moves in a single tick; the engine looks at most every 40 ticks.
        var saw = new boolean[1];

        for (var i = 0; i < 40; i++)
            step(1, () -> {
                told(anna);
                saw[0] |= doing(40, 41).status() == Status.MOVING;
            });

        step(1, () -> check("one log on its way is seen as moving, with its picture", saw[0] && logs(41) == 1 && doing(40, 41).cargo().equals("minecraft:oak_log"), told));
        step(60, () -> {
        });
        step(1, () -> {
            told(anna);
            check("and is over soon after", doing(40, 41).status() == Status.NOTHING_TO_MOVE && doing(40, 41).cargo().equals("minecraft:oak_log"), told);
            var from = (Container) level.getBlockEntity(pos(40));

            for (var slot = 0; slot < 27; slot++)
                from.setItem(slot, new ItemStack(slot % 2 == 0 ? Items.OAK_LOG : Items.STONE, 64));
        });
        step(60, () -> told(anna));
        var sent = new int[1];
        var cargos = new java.util.HashSet<String>();

        // Each step is two ticks.
        for (var i = 0; i < 60; i++)
            step(1, () -> {
                sent[0] += (int) told(anna).stream().filter(s -> s.wires().containsKey(wire(40, 41, Kind.ITEM).id())).count();
                cargos.add(doing(40, 41).cargo());
            });

        step(1, () -> {
            check("while it works it stays moving", doing(40, 41).status() == Status.MOVING, told);
            check("few packets, however much moves", sent[0] <= 1 + 120 / 40, sent[0] + " " + cargos);
            var to = (Container) level.getBlockEntity(pos(41));

            for (var slot = 0; slot < 27; slot++)
                to.setItem(slot, new ItemStack(Items.DIRT, 64));
        });
        step(90, () -> {
        });
        step(1, () -> {
            told(anna);
            check("a full target is told", doing(40, 41).status() == Status.FULL, told);
            store.apply(net, WireEdit.update(wire(40, 41, Kind.ITEM).switchedOff()));
        });
        step(6, () -> {
        });
        step(1, () -> {
            told(anna);
            check("and one switched off", doing(40, 41).status() == Status.OFF, told);
            store.apply(net, WireEdit.disconnect(wire(40, 41, Kind.ITEM).id()));
            chest(40, 0);
            chest(41, 0);
        });
    }

    private void across() {
        step(1, () -> {
            equip(anna, 5);
            var other = store.create(anna.id(), "Anna", "Other");
            chest(25, 0);

            if (node(25) != null)
                node(25).discard();

            WireNodePlacement.place(level, pos(25), Direction.UP, other);
            stand(anna, 22);
            check("networks that are not linked exchange nothing", harmless(() -> check("and it says so", pull(anna, 22, 25).startsWith("hand.not_linked"), "")), "changed");
            WireManage.run(anna.player, net.id, WireManage.Op.LINK, "", other.id, false);
            var said = pull(anna, 22, 25);
            var boxes = net.graph.boxes().values().stream().filter(b -> b.remote().isPresent()).toList();
            check("linked ones do, with the box on the chart", said.startsWith("hand.links ") && boxes.size() == 1
                    && net.graph.wires().values().stream().anyMatch(w -> w.from() == box(22) && w.to() == boxes.getFirst().id()), said);
            var again = pull(anna, 22, 25);
            check("again: still one box and one wire", again.startsWith("hand.already ") && net.graph.boxes().values().stream().filter(b -> b.remote().isPresent()).count() == 1, again);
            var back = pull(anna, 25, 22);
            check("from the other side it uses the same link", back.contains("hand.loop") && other.graph.wires().isEmpty()
                    && net.graph.wires().values().stream().anyMatch(w -> w.from() == boxes.getFirst().id() && w.to() == box(22)), back);
            undo(anna);
            undo(anna);
            check("Undo takes the box of the other network off the chart again", net.graph.boxes().values().stream().noneMatch(b -> b.remote().isPresent())
                    && node(25) != null && node(22) != null, net.graph.boxes().values());
        });
    }
}
