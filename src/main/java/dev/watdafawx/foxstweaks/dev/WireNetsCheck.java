package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.LinkState;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireAccess;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireManage.Op;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireNetwork.Look;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;

/**
 * The part of {@link WiresCheck} about sharing: who may edit a network, packets a changed client could send, several players at once,
 * networks that stay apart, and links. The players are {@link ScriptedPlayer}s: logged in for the server, but nobody plays them.
 * Their packets go through the real codecs into the real handlers.
 */
final class WireNetsCheck {
    private record Step(int ticks, Runnable action) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<String> report;
    private final MinecraftServer server;
    private final ServerLevel level;
    private final WireStore store;
    private final BlockPos base = new BlockPos(1, 244, 1);
    private int next, wait, number = 1000;
    private ScriptedPlayer anna, ben, cara, olga;
    private WireNet a, b, extra;
    private UUID bensOwn;
    private int linkedBox, nodeOfA, first, second, target, wireId;
    private NodeRef farNode;

    WireNetsCheck(ServerLevel level, List<String> report) {
        this.level = level;
        this.server = level.getServer();
        this.report = report;
        store = WireStore.get(server);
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
            report.add("FAIL step " + next + ": " + t);
        }

        return true;
    }

    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
    }

    // ---- what a client sends

    private void open(ScriptedPlayer who, UUID net) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Request.CODEC, new WireNetwork.Request(Look.OPEN, Optional.ofNullable(net), ++number)));
    }

    private void edit(ScriptedPlayer who, WireNet net, WireEdit edit) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Edit.CODEC, new WireNetwork.Edit(net.id, ++number, edit)));
    }

    private void manage(ScriptedPlayer who, WireNet net, Op op, String text, UUID other, boolean on) {
        WireNetwork.handle(who.player,
                ScriptedPlayer.sent(WireNetwork.Manage.CODEC, new WireNetwork.Manage(net.id, ++number, op, text, Optional.ofNullable(other), on)));
    }

    private void browse(ScriptedPlayer who, WireNet net) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Browse.CODEC, new WireNetwork.Browse(net.id)));
    }

    // ---- what it gets

    private static WireSnapshot snapshot(ScriptedPlayer who) {
        var all = who.take(WireNetwork.Snapshot.class);
        return all.isEmpty() ? null : ScriptedPlayer.sent(WireNetwork.Snapshot.CODEC, all.getLast()).data();
    }

    private static List<String> notices(ScriptedPlayer who) {
        return who.take(WireNetwork.Notice.class).stream()
                .map(n -> n.text().getContents() instanceof TranslatableContents t ? t.getKey().replace("foxstweaks.wires.", "") : n.text().getString()).toList();
    }

    private String saved() {
        return store.save(new CompoundTag(), server.registryAccess()).getList("networks", Tag.TAG_COMPOUND).toString();
    }

    /** True when it changed nothing that is saved about any network. */
    private boolean harmless(Runnable action) {
        var before = saved();
        action.run();
        return before.equals(saved());
    }

    // ---- the world

    private BlockPos pos(int i) {
        return base.east(i * 2);
    }

    private Container chest(int i) {
        return (Container) level.getBlockEntity(pos(i));
    }

    private int logs(int i) {
        return chest(i).countItem(Items.OAK_LOG);
    }

    /** A chest with a node of that network. Returns the box. */
    private int chest(WireNet net, int i, int logs) {
        level.setBlockAndUpdate(pos(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos(i), Blocks.CHEST.defaultBlockState());
        chest(i).setItem(0, new ItemStack(Items.OAK_LOG, logs));
        return node(net, level, pos(i)).box;
    }

    private record Placed(NodeRef ref, int box) {
    }

    private Placed node(WireNet net, ServerLevel in, BlockPos pos) {
        var ref = new NodeRef(UUID.randomUUID(), in.dimension().location(), pos, Direction.UP, ResourceLocation.withDefaultNamespace("chest"), false);
        net.graph.addNode(ref);
        return new Placed(ref, net.graph.boxOf(ref.id()).id());
    }

    private Status status(int wire) {
        return store.status(a.id).get(wire);
    }

    private void script() {
        step(2, () -> {
            // A run that was cut off leaves its networks in the world.
            List.copyOf(store.nets()).forEach(store::delete);
            anna = new ScriptedPlayer(server, "Anna");
            ben = new ScriptedPlayer(server, "Ben");
            cara = new ScriptedPlayer(server, "Cara");
            olga = new ScriptedPlayer(server, "Olga");
            server.getPlayerList().op(olga.player.getGameProfile());
        });
        access();
        together();
        teams();
        step(1, () -> List.of(anna, ben, cara, olga).forEach(ScriptedPlayer::leave));
        // New connections: the old ones answer no pings, so they do not last for the rest.
        step(2, () -> {
            anna = new ScriptedPlayer(server, "Anna");
            ben = new ScriptedPlayer(server, "Ben");
            cara = new ScriptedPlayer(server, "Cara");
        });
        links();
        step(1, this::saveAndLoad);
        step(1, () -> {
            List.of(anna, ben, cara).forEach(ScriptedPlayer::leave);
            server.getPlayerList().deop(olga.player.getGameProfile());
            List.copyOf(store.nets()).forEach(store::delete);
        });
    }

    // ---- who may do what

    private void access() {
        step(1, () -> open(anna, null));
        step(1, () -> {
            var shown = snapshot(anna);
            a = store.currentOf(anna.player);
            check("a first network is made by itself and opens", shown != null && shown.open() && a != null && a.owner.equals(anna.id()) && shown.info().id().equals(a.id)
                    && shown.info().manage() && a.name().equals("Anna's network"), shown);
            nodeOfA = chest(a, 0, 0);
            var list = anna.take(WireNetwork.Networks.class);
            check("the client learns of it", !list.isEmpty() && list.getLast().all().size() == 1 && list.getLast().all().getFirst().mine()
                    && list.getLast().current().equals(Optional.of(a.id)), list);
            check("others do not", ben.take(WireNetwork.Networks.class).stream().allMatch(n -> n.all().isEmpty()), "listed");
            open(ben, a.id);
        });
        step(1, () -> {
            var shown = snapshot(ben);
            bensOwn = store.currentOf(ben.player).id;
            check("a stranger gets their own network instead, and is told", shown != null && shown.info().id().equals(bensOwn) && !bensOwn.equals(a.id)
                    && notices(ben).contains("no_access"), shown);

            for (var edit : List.of(WireEdit.rename(nodeOfA, "Mine"), WireEdit.move(nodeOfA, 5, 5), WireEdit.storage(a.graph.nodes().keySet().iterator().next(), true),
                    WireEdit.hide(a.graph.nodes().keySet().iterator().next(), true)))
                check("forged edit " + edit.op() + " of a stranger does nothing", harmless(() -> edit(ben, a, edit)) && notices(ben).contains("no_access"), a.graph.boxes());

            for (var op : Op.values())
                if (op != Op.CREATE)
                    check("forged " + op + " of a stranger does nothing", harmless(() -> manage(ben, a, op, "red", op == Op.ADD_MEMBER ? ben.id() : bensOwn, true))
                            && notices(ben).contains("no_access"), saved());

            browse(ben, a);
            check("a stranger cannot read its boxes", ben.take(WireNetwork.Boxes.class).isEmpty(), "sent");
            check("nor link it to their own", harmless(() -> manage(ben, store.net(bensOwn), Op.LINK, "", a.id, true)) && notices(ben).contains("no_access"), saved());
            check("nor take a box without a link", harmless(() -> edit(ben, store.net(bensOwn), WireEdit.addLinked(a.id, nodeOfA))) && notices(ben).contains("no_access"), saved());
            check("an unknown network and unknown boxes are ignored", harmless(() -> {
                WireNetwork.handle(ben.player, new WireNetwork.Edit(UUID.randomUUID(), 1, WireEdit.rename(1, "x")));
                WireNetwork.handle(ben.player, new WireNetwork.Manage(UUID.randomUUID(), 1, Op.DELETE, "", Optional.empty(), true));
                WireNetwork.handle(ben.player, new WireNetwork.Request(Look.KEEP, Optional.of(UUID.randomUUID()), 1));
                edit(anna, a, WireEdit.connect(nodeOfA, 99999, Kind.ITEM));
                edit(anna, a, WireEdit.update(Wire.create(4242, nodeOfA, 77, Kind.ITEM)));
                edit(anna, a, WireEdit.group(List.of(1, 2, 3, 99999, -5), "x"));
                manage(anna, a, Op.COLOR, "no colour", null, false);
                manage(anna, a, Op.ADD_MEMBER, "", UUID.randomUUID(), false);
                manage(anna, a, Op.ADD_MEMBER, "", null, false);
                manage(anna, a, Op.LINK, "", null, true);
                manage(anna, a, Op.LINK, "", a.id, true);
                manage(anna, a, Op.RENAME, " \u00a7 ", null, false);
            }), saved());

            // ---- invited
            manage(anna, a, Op.ADD_MEMBER, "", ben.id(), false);
            ben.forget();
        });
        step(1, () -> {
            check("an invited friend may edit", WireAccess.canEdit(a, ben.player), a.members);
            edit(ben, a, WireEdit.rename(nodeOfA, "By Ben"));
            check("and does", a.graph.boxes().get(nodeOfA).name().equals("By Ben"), a.graph.boxes());

            for (var op : List.of(Op.EVERYONE, Op.TEAM, Op.ADD_MEMBER, Op.DELETE))
                check("a member cannot " + op, harmless(() -> manage(ben, a, op, "", cara.id(), true)) && notices(ben).contains("owner_only"), saved());

            manage(anna, a, Op.ADD_MEMBER, "", cara.id(), false);
            check("a member cannot take others off", harmless(() -> manage(ben, a, Op.REMOVE_MEMBER, "", cara.id(), false)) && notices(ben).contains("owner_only"), saved());
            manage(cara, a, Op.REMOVE_MEMBER, "", cara.id(), false);
            check("but anyone can leave", !a.members.containsKey(cara.id()) && !WireAccess.canEdit(a, cara.player), a.members);
            manage(ben, a, Op.RENAME, "Shared \u00a7kbase", null, false);
            manage(ben, a, Op.COLOR, "purple", null, false);
            check("a member renames and recolours, formatting is taken out", a.name().equals("Shared kbase") && a.color().getName().equals("purple"), a.name());

            // ---- the switch for everyone
            check("before the switch a stranger may not", !WireAccess.canEdit(a, cara.player), "may");
            manage(anna, a, Op.EVERYONE, "", null, true);
            check("with it anyone may, but only edit", WireAccess.canEdit(a, cara.player) && !WireAccess.canManage(a, cara.player), "no");
            manage(anna, a, Op.EVERYONE, "", null, false);
            check("and off again", !WireAccess.canEdit(a, cara.player), "still");

            // ---- operators
            check("an operator may edit and manage", WireAccess.canEdit(a, olga.player) && WireAccess.canManage(a, olga.player), "no");
        });
        step(1, () -> {
            var list = olga.take(WireNetwork.Networks.class);
            check("and sees it marked as such", !list.isEmpty() && list.getLast().all().stream().anyMatch(n -> n.id().equals(a.id) && n.operator() && !n.mine()), list);
            ben.leave();
        });
        step(1, () -> {
            check("an offline friend keeps access", WireAccess.canEdit(server, a, ben.id(), "Ben") && a.members.get(ben.id()).equals("Ben"), a.members);
            ben = new ScriptedPlayer(server, "Ben");
        });
        step(1, () -> {
            var list = ben.take(WireNetwork.Networks.class);
            check("and has it in the list when back", !list.isEmpty() && list.getLast().all().stream().anyMatch(n -> n.id().equals(a.id)), list);
        });
    }

    // ---- two at the same chart

    private void together() {
        step(1, () -> {
            first = chest(a, 1, 0);
            second = chest(a, 2, 0);
            open(anna, a.id);
            open(ben, a.id);
        });
        step(3, () -> {
            var annas = snapshot(anna).graph();
            var bens = snapshot(ben).graph();
            anna.forget();
            ben.forget();
            // The same tick, both before either saw the other's.
            WireEdit one = WireEdit.connect(nodeOfA, first, Kind.ITEM), two = WireEdit.connect(nodeOfA, second, Kind.ITEM);
            one.apply(annas);
            two.apply(bens);
            edit(anna, a, one);
            edit(ben, a, two);
            var made = a.graph.wires().keySet();
            check("two wires made at once keep the ids the charts gave them",
                    made.size() == 2 && made.containsAll(annas.wires().keySet()) && made.containsAll(bens.wires().keySet()), made + " " + annas.wires() + " " + bens.wires());
        });
        step(3, () -> {
            var seen = snapshot(anna);
            check("everyone looking gets both, without asking", seen != null && seen.graph().wires().size() == 2 && !seen.open() && snapshot(ben).graph().wires().size() == 2, seen);
            manage(ben, a, Op.RENAME, "Main base", null, false);
        });
        step(3, () -> {
            var seen = snapshot(anna);
            check("also a new name", seen != null && seen.info().name().equals("Main base"), seen);
            check("nothing is sent while nothing happens", snapshot(anna) == null, "sent");
            // One deletes what the other changes.
            var wire = a.graph.wires().values().iterator().next();
            edit(anna, a, WireEdit.disconnect(wire.id()));
            edit(ben, a, WireEdit.update(wire.switchedOff()));
            edit(ben, a, WireEdit.disconnect(wire.id()));
            edit(anna, a, WireEdit.group(List.of(first, second), "Both"));
            edit(ben, a, WireEdit.rename(first, "Gone already"));
            edit(ben, a, WireEdit.connect(first, nodeOfA, Kind.ITEM));
            check("edits of what is gone already change nothing", a.graph.wires().size() == 1 && a.graph.boxes().size() == 2, a.graph.boxes() + " " + a.graph.wires());
        });
        step(1, () -> {
            ben.forget();
            manage(anna, a, Op.REMOVE_MEMBER, "", ben.id(), false);
        });
        step(1, () -> {
            var seen = snapshot(ben);
            check("taken off while looking at it: moved to the own network and told", seen != null && seen.info().id().equals(bensOwn) && notices(ben).contains("lost_access"), seen);
            check("a late edit of theirs does nothing", harmless(() -> edit(ben, a, WireEdit.rename(nodeOfA, "Late"))), saved());
            manage(anna, a, Op.CREATE, "", null, false);
        });
        step(1, () -> {
            extra = store.currentOf(anna.player);
            var seen = snapshot(anna);
            check("a new network is made and shown", extra != a && extra.owner.equals(anna.id()) && seen != null && seen.info().id().equals(extra.id) && !extra.name().isEmpty(), seen);
            manage(anna, extra, Op.EVERYONE, "", null, true);
            open(cara, extra.id);
        });
        step(1, () -> {
            check("anyone can open it", snapshot(cara).info().id().equals(extra.id), "other");
            manage(anna, extra, Op.DELETE, "", null, false);
            edit(cara, extra, WireEdit.move(1, 2, 3));
        });
        step(1, () -> {
            var seen = snapshot(cara);
            check("deleted while open: whoever looked is moved on and told", store.net(extra.id) == null && seen != null && !seen.info().id().equals(extra.id) && notices(cara).contains("deleted"), seen);
        });
    }

    // ---- FTB Teams

    private void teams() {
        if (!ModList.get().isLoaded("ftbteams")) {
            step(0, () -> check("without FTB Teams there is no team switch", !WireAccess.teams(), "there"));
            return;
        }

        step(1, () -> {
            Party.join(anna, cara);
            check("a team mate has nothing without the switch", !WireAccess.canEdit(a, cara.player), "may");
            manage(anna, a, Op.TEAM, "", null, true);
            check("with it they may edit, but not manage", WireAccess.canEdit(a, cara.player) && !WireAccess.canManage(a, cara.player), "no");
            check("someone outside the team may not", !WireAccess.canEdit(a, ben.player), "may");
            open(cara, a.id);
        });
        step(1, () -> {
            var seen = snapshot(cara);
            check("they open it", seen != null && seen.info().id().equals(a.id) && seen.info().teams() && seen.info().team(), seen);
            edit(cara, a, WireEdit.rename(nodeOfA, "Team"));
            check("and edit it", a.graph.boxes().get(nodeOfA).name().equals("Team"), a.graph.boxes());
            cara.forget();
            Party.leave(cara);
            check("who leaves the team loses it at once", !WireAccess.canEdit(a, cara.player) && harmless(() -> edit(cara, a, WireEdit.rename(nodeOfA, "Late"))), "still");
        });
        step(1, () -> {
            var seen = snapshot(cara);
            check("also with the chart open", seen != null && !seen.info().id().equals(a.id) && notices(cara).contains("lost_access"), seen);
            manage(anna, a, Op.TEAM, "", null, false);
            Party.leave(anna);
        });
    }

    /** Apart, so that it only loads with the mod. */
    private static final class Party {
        static void join(ScriptedPlayer owner, ScriptedPlayer friend) {
            try {
                leave(owner);
                leave(friend);
                var party = dev.ftb.mods.ftbteams.data.TeamManagerImpl.INSTANCE.createParty(owner.player, "Check");
                party.invite(owner.player, List.of(friend.player.getGameProfile()));
                party.join(friend.player);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalStateException(e);
            }
        }

        static void leave(ScriptedPlayer who) {
            var team = dev.ftb.mods.ftbteams.data.TeamManagerImpl.INSTANCE.getTeamForPlayerID(who.id()).orElse(null);

            try {
                if (team instanceof dev.ftb.mods.ftbteams.data.PartyTeam party)
                    party.leave(who.id());
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    // ---- links

    /** Items leave chest 0 of A for chest 3 of B, or do not, and none is lost. */
    private void flows(String name, boolean flows) {
        var before = new int[2];
        step(25, () -> {
            chest(0).clearContent();
            chest(3).clearContent();
            chest(4).clearContent();
            chest(0).setItem(0, new ItemStack(Items.OAK_LOG, 30));
        });
        step(0, () -> {
            before[0] = logs(0);
            before[1] = logs(3) + logs(4);
            check(name, before[0] + before[1] == 30 && (flows ? before[1] == 30 && status(wireId) != Status.PAUSED : before[1] == 0 && status(wireId) == Status.PAUSED),
                    before[0] + " + " + before[1] + ", " + status(wireId));
        });
    }

    private void state(String name, LinkState expected) {
        step(0, () -> {
            var remote = a.graph.boxes().get(linkedBox).remote().orElseThrow();
            check(name, WireAccess.link(server, a, remote) == expected, WireAccess.link(server, a, remote));
        });
    }

    private void act(Runnable action) {
        step(2, action);
    }

    private void links() {
        step(30, () -> {
            List.copyOf(a.graph.nodes().keySet()).forEach(a.graph::removeNode);
            b = store.net(bensOwn);
            nodeOfA = chest(a, 0, 30);
            var a2 = chest(a, 1, 0);
            a.graph.addWire(nodeOfA, a2, Kind.ITEM);
            target = chest(b, 3, 0);
            chest(b, 4, 7);
        });
        step(1, () -> {
            check("two networks stay apart", logs(0) == 0 && logs(1) == 30 && logs(3) == 0 && logs(4) == 7, logs(0) + " " + logs(1) + " " + logs(3) + " " + logs(4));
            List.copyOf(a.graph.wires().keySet()).forEach(a.graph::removeWire);
            manage(ben, b, Op.ADD_MEMBER, "", anna.id(), false);
            check("access alone links nothing", harmless(() -> edit(anna, a, WireEdit.addLinked(b.id, target))) && notices(anna).contains("link_paused"), saved());
            manage(anna, a, Op.LINK, "", b.id, true);
            browse(anna, b);
            var boxes = anna.take(WireNetwork.Boxes.class);
            check("whoever may edit both links them and sees the boxes", a.links.containsKey(b.id) && boxes.size() == 1 && boxes.getFirst().boxes().size() == 2, boxes);
            edit(anna, a, WireEdit.addLinked(b.id, target));
            edit(anna, a, WireEdit.addLinked(b.id, target));
            var linked = a.graph.boxes().values().stream().filter(x -> x.remote().isPresent()).toList();
            check("a box is added once", linked.size() == 1, linked);
            linkedBox = linked.getFirst().id();
            edit(anna, a, WireEdit.connect(nodeOfA, linkedBox, Kind.ITEM));
            wireId = a.graph.wires().values().iterator().next().id();
        });
        flows("items cross a link", true);

        // ---- someone who may only edit one of the two
        step(1, () -> {
            manage(anna, a, Op.EVERYONE, "", null, true);
            open(cara, a.id);
        });
        step(1, () -> {
            var seen = snapshot(cara).graph().linked().get(linkedBox);
            check("without access to the other network its box shows no places", seen != null && seen.nodes().isEmpty() && seen.count() == 1 && !seen.access() && seen.networkName().equals(b.name()), seen);
            check("cannot be wired", harmless(() -> edit(cara, a, WireEdit.connect(linkedBox, nodeOfA, Kind.ITEM))) && notices(cara).contains("no_access"), saved());
            var wire = a.graph.wires().get(wireId);
            var changed = new Wire(wire.id(), wire.from(), wire.to(), wire.kind(), List.of("minecraft:stone"), false, 5, 3, wire.split(), true, wire.fromSide(), wire.toSide());
            check("nor its wire changed", harmless(() -> edit(cara, a, WireEdit.update(changed))), saved());
            edit(cara, a, WireEdit.update(changed.switchedOff()));
            var now = a.graph.wires().get(wireId);
            check("only stopped", !now.enabled() && now.filter().isEmpty() && now.keep() == 0, now);
            check("and not started again", harmless(() -> edit(cara, a, WireEdit.update(wire))), saved());
            edit(anna, a, WireEdit.update(wire));
            manage(anna, a, Op.EVERYONE, "", null, false);
        });

        // ---- every way a link can break
        act(() -> manage(ben, b, Op.CUT, "", a.id, false));
        state("the other side cuts the link", LinkState.UNLINKED);
        flows("then nothing crosses, nothing is lost", false);
        act(() -> manage(anna, a, Op.LINK, "", b.id, true));
        flows("linked again it goes on", true);
        act(() -> manage(ben, b, Op.REMOVE_MEMBER, "", anna.id(), false));
        state("whoever linked them lost access", LinkState.NO_ACCESS);
        flows("then nothing crosses either", false);
        act(() -> manage(ben, b, Op.ADD_MEMBER, "", anna.id(), false));
        flows("access back, it goes on", true);

        // ---- the other network is rearranged
        act(() -> {
            edit(ben, b, WireEdit.group(b.graph.boxes().values().stream().filter(x -> x.remote().isEmpty()).map(Box::id).toList(), "Store"));
            check("the box follows into a group", a.graph.boxes().get(linkedBox).remote().get().boxes().equals(List.copyOf(b.graph.boxes().keySet())), a.graph.boxes());
        });
        flows("and still takes items", true);
        act(() -> {
            edit(ben, b, WireEdit.ungroup(b.graph.boxes().keySet().iterator().next()));
            check("and out of it", a.graph.boxes().get(linkedBox).remote().get().boxes().size() == 2, a.graph.boxes());
        });
        flows("and still takes them", true);

        // ---- another dimension, not loaded, then loaded: nothing waits for a certain order
        step(5, () -> {
            var nether = server.getLevel(Level.NETHER);
            var there = new BlockPos(8000, 100, 8000);
            nether.setChunkForced(500, 500, true);
            nether.getChunk(500, 500);
            nether.setBlockAndUpdate(there, Blocks.CHEST.defaultBlockState());
            ((Container) nether.getBlockEntity(there)).clearContent();
            List.copyOf(b.graph.nodes().keySet()).forEach(b.graph::removeNode);
            farNode = node(b, nether, there).ref;
        });
        state("its node was taken off", LinkState.BOX_GONE);
        flows("then nothing crosses", false);
        step(30, () -> {
            edit(anna, a, WireEdit.removeLinked(linkedBox));
            check("a box taken off the chart takes its wires along", a.graph.wires().isEmpty() && !a.graph.boxes().containsKey(linkedBox), a.graph.wires());
            edit(anna, a, WireEdit.addLinked(b.id, b.graph.boxOf(farNode.id()).id()));
            linkedBox = a.graph.boxes().values().stream().filter(x -> x.remote().isPresent()).findFirst().orElseThrow().id();
            edit(anna, a, WireEdit.connect(nodeOfA, linkedBox, Kind.ITEM));
            wireId = a.graph.wires().keySet().iterator().next();
        });
        step(1, () -> {
            var nether = server.getLevel(Level.NETHER);
            var chest = (Container) nether.getBlockEntity(farNode.pos());
            check("items cross into another dimension", logs(0) == 0 && chest.countItem(Items.OAK_LOG) == 30, logs(0) + " + " + chest.countItem(Items.OAK_LOG));
            nether.setChunkForced(500, 500, false);
        });
        until("the far chunk unloads", 400, () -> !server.getLevel(Level.NETHER).isLoaded(farNode.pos()));
        step(45, () -> chest(0).setItem(0, new ItemStack(Items.OAK_LOG, 20)));
        step(60, () -> {
            check("not loaded: the wire waits", logs(0) == 20 && status(wireId) == Status.UNLOADED, logs(0) + ", " + status(wireId));
            var nether = server.getLevel(Level.NETHER);
            nether.setChunkForced(500, 500, true);
            nether.getChunk(500, 500);
        });
        step(2, () -> {
            var chest = (Container) server.getLevel(Level.NETHER).getBlockEntity(farNode.pos());
            check("loaded again: it goes on, all items there", logs(0) == 0 && chest.countItem(Items.OAK_LOG) == 50, logs(0) + " + " + chest.countItem(Items.OAK_LOG));
            server.getLevel(Level.NETHER).setChunkForced(500, 500, false);
            // Links both ways and in a circle must not run away.
            manage(ben, a, Op.LINK, "", b.id, true);
            manage(anna, b, Op.LINK, "", a.id, true);
            edit(anna, b, WireEdit.addLinked(a.id, nodeOfA));
            check("a box borrowed from elsewhere is not lent on", harmless(() -> edit(anna, a, WireEdit.addLinked(b.id,
                    b.graph.boxes().values().stream().filter(x -> x.remote().isPresent()).findFirst().orElseThrow().id()))), saved());
        });
        act(() -> manage(ben, b, Op.DELETE, "", null, false));
        state("the other network is deleted", LinkState.DELETED);
        flows("then nothing crosses and nothing is lost", false);
        step(1, () -> {
            open(anna, a.id);
        });
        step(1, () -> {
            var seen = snapshot(anna);
            var linked = seen.graph().linked().get(linkedBox);
            check("the chart still says where the box was from", linked.state() == LinkState.DELETED && !linked.networkName().equals("?") && seen.status().get(wireId) == Status.PAUSED, linked);
            manage(anna, a, Op.UNLINK, "", b.id, false);
            check("unlinking takes the boxes and wires away", a.links.isEmpty() && a.graph.wires().isEmpty() && a.graph.boxes().values().stream().noneMatch(x -> x.remote().isPresent()),
                    a.graph.boxes());
        });
    }

    private void until(String name, int ticks, BooleanSupplier done) {
        step(0, new Runnable() {
            private int left = ticks;

            @Override
            public void run() {
                if (done.getAsBoolean() || left-- <= 0)
                    check(name, done.getAsBoolean(), "not after " + ticks + " ticks");
                else
                    next--;
            }
        });
    }

    // ---- the save file

    private void saveAndLoad() {
        try {
            a.members.put(cara.id(), "Cara");
            store.use(anna.player, a);
            manage(anna, a, Op.CREATE, "Other", null, false);
            var other = store.currentOf(anna.player);
            var box = node(other, level, pos(5)).box;
            manage(anna, a, Op.LINK, "", other.id, true);
            edit(anna, a, WireEdit.addLinked(other.id, box));
            var tag = store.save(new CompoundTag(), server.registryAccess());
            // One that cannot be read, as after a downgrade.
            var broken = new CompoundTag();
            broken.putString("from", "the future");
            tag.getList("networks", Tag.TAG_COMPOUND).add(broken);
            var load = WireStore.class.getDeclaredMethod("load", CompoundTag.class, HolderLookup.Provider.class);
            load.setAccessible(true);
            var again = (WireStore) load.invoke(null, tag.copy(), server.registryAccess());
            var written = again.save(new CompoundTag(), server.registryAccess());
            check("saved and loaded it is the same, and what cannot be read is kept", written.equals(tag) && !again.complete() && again.nets().size() == store.nets().size(), written);
            check("links and members included", Map.copyOf(again.net(a.id).members).equals(Map.copyOf(a.members)) && again.net(a.id).links.containsKey(other.id)
                    && again.net(a.id).graph.boxes().equals(a.graph.boxes()), again.net(a.id).graph.boxes());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
