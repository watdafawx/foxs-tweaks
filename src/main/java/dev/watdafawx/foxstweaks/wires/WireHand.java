package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Stream;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.MeStore;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.util.Mth;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Wiring in the world with the Wire Tool. Two moves: a pull from block to block makes links, a click opens the round menu. A pull comes
 * from the client, which alone sees where a held button goes, so every block in it is asked about as if it were clicked. Every change of
 * a graph goes through {@link WireManage#edit}, like one made on the chart. A node has no direction of its own: the direction is that of
 * the wire.
 *
 * <p>Nothing stays switched on, with one exception: "Collect" and "Send to", for blocks too far apart to pull across. The server keeps who
 * does that, the client shows it for as long as it lasts, and it ends when the tool leaves the hand.
 */
public final class WireHand {
    /** @param can what it could carry when it was taken: asked again unless its chunk is not loaded */
    private record Held(UUID net, NodeRef node, boolean sends, WireLinks.Can can) {
    }

    private static final Map<UUID, Held> held = new HashMap<>();
    /** What the links made that way carry, when it is not left to them. */
    private static final Map<UUID, Kind> chosen = new HashMap<>();

    static void init() {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> stop(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> stop(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            held.clear();
            chosen.clear();
        });
    }

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires.hand." + key, args);
    }

    private static void say(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    static Component bad(Component text) {
        return text.copy().withStyle(ChatFormatting.RED);
    }

    static String lower(Kind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }

    static ItemStack tool(ServerPlayer player) {
        var tool = MeLink.tool(player);
        return tool.isEmpty() ? new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()) : tool;
    }

    // ---- collecting and sending

    public static void handle(ServerPlayer player, WireView.Choose payload) {
        if (payload.kind().isPresent() && held.containsKey(player.getUUID()))
            chosen.put(player.getUUID(), payload.kind().get());
        else
            chosen.remove(player.getUUID());
    }

    /** The node that player collects into or sends from, or null. It ends by itself when that is gone or out of reach by now. */
    static @Nullable WireView.Held held(ServerPlayer player) {
        var mine = held.get(player.getUUID());

        if (mine == null)
            return null;

        var net = WireStore.get(player.server).net(mine.net);
        var node = net == null ? null : net.graph.nodes().get(mine.node.id());

        if (node == null || !WireAccess.canEdit(net, player)) {
            stop(player.getUUID());
            say(player, bad(text("lost")));
            return null;
        }

        return new WireView.Held(net.id, node.dimension(), node.pos(), node.face(), WireLinks.title(net, node.id()), mine.sends);
    }

    static boolean hasHeld(UUID player) {
        return held.containsKey(player);
    }

    static void stop(UUID player) {
        held.remove(player);
        chosen.remove(player);
    }

    private static void start(ServerPlayer player, WireWheel.Spot spot, boolean sends) {
        var tool = tool(player);
        var end = clicked(player, tool, spot);

        if (end == null)
            return;

        var level = player.serverLevel();
        var step = new WireUndo.Step();

        if (end.node() == null) {
            var put = WireLinks.put(player, level, end.at(), spot.face(), tool, null, false, WireOrders.Then.NOTHING, step);
            WireUndo.remember(player, step, text("undo.node", end.name()));

            if (put.node() == null) {
                say(player, put.waits() ? Component.empty().append(put.why()).append(" ").append(text("choose_again")) : bad(put.why()));
                return;
            }

            end = WireLinks.end(player, level, spot, new Component[1]);
        }

        stop(player.getUUID());
        held.put(player.getUUID(), new Held(end.net().id, end.node(), sends, end.can()));
        // What is placed next belongs beside it.
        WireStore.get(player.server).use(player, end.net());
        level.playSound(null, spot.pos(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.4F, sends ? 1.5F : 1.2F);
    }

    private static void stopped(ServerPlayer player, WireView.Held mine) {
        stop(player.getUUID());
        say(player, text(mine.sends() ? "stopped.sends" : "stopped.takes", mine.name()));
    }

    // ---- clicks

    /** A right click on nothing. */
    public static void air(ServerPlayer player) {
        var mine = held(player);

        if (mine != null)
            stopped(player, mine);
        else
            menu(player, new WireWheel.Target.Floor());
    }

    /** A right click on a block. The claim mods had their say before this. */
    public static InteractionResult block(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool) {
        var level = player.serverLevel();
        var access = MeLink.click(player, pos, face, tool);

        if (access != null)
            return access;

        // A block that passed on a Shift-click must not start a link or cancel one.
        if (player.isShiftKeyDown())
            return InteractionResult.PASS;

        if (WireNodePlacement.findAt(level, pos) == null && !WireNodePlacement.suits(level, pos)) {
            air(player);
            return InteractionResult.CONSUME;
        }

        var spot = new WireWheel.Spot(pos.immutable(), face);
        var mine = held(player);

        if (mine == null)
            return menu(player, new WireWheel.Target.Block(spot)) ? InteractionResult.CONSUME : InteractionResult.FAIL;

        var refused = new Component[1];
        var there = WireLinks.end(player, level, spot, refused);

        if (there == null) {
            say(player, bad(refused[0]));
            return InteractionResult.FAIL;
        }

        var held = WireHand.held.get(player.getUUID());
        var net = WireStore.get(player.server).net(held.net);
        var here = WireLinks.end(player.server, net, net.graph.nodes().get(held.node.id()), held.can);
        return link(player, tool, List.of(there), here, held.sends, chosen.get(player.getUUID())) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    /** A left click on a block, or "Remove" in its menu. */
    public static void remove(ServerPlayer player, BlockPos pos, Direction face) {
        var level = player.serverLevel();

        // The event comes before the game's own look at the distance and at spawn protection.
        if (!player.canInteractWithBlock(pos, 1) || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, face, player.getMainHandItem())) {
            say(player, bad(text("not_allowed")));
            return;
        }

        var node = WireNodePlacement.findAt(level, pos);

        if (node == null) {
            var ordered = WireOrders.cancel(player, null, WireOrders.Goal.node(GlobalPos.of(level.dimension(), pos), face));
            say(player, ordered == null ? text("no_node") : MeLink.text("cancelled", ordered));
            return;
        }

        if (!node.canEdit(player)) {
            say(player, bad(Component.translatable("foxstweaks.wires.not_yours")));
            return;
        }

        var net = WireStore.get(player.server).net(node.network());
        var known = net != null && net.graph.nodes().containsKey(node.getUUID());
        var name = known ? WireLinks.title(net, node.getUUID()) : null;
        var message = known ? text("removed", name, net.name()) : text("removed.lone");
        var step = new WireUndo.Step();

        if (known) {
            var ref = net.graph.nodes().get(node.getUUID());
            var box = net.graph.boxOf(node.getUUID());

            if (box.nodes().size() == 1)
                net.graph.wires().values().stream().filter(w -> w.kind().available() && (w.from() == box.id() || w.to() == box.id()))
                        .forEach(w -> step.add(new WireUndo.Unlinked(net.id, w, WireUndo.End.of(net, w.from()), WireUndo.End.of(net, w.to()))));

            var rest = box.nodes().stream().filter(id -> !id.equals(ref.id())).map(net.graph.nodes()::get).map(WireLinks::place).toList();
            step.add(new WireUndo.TakenOff(net.id, ref, box, new WireUndo.End(box.id(), rest)));
        }

        var mine = held.get(player.getUUID());

        if (mine != null && mine.node.id().equals(node.getUUID()))
            stop(player.getUUID());

        node.removeAndDrop(player);
        WireUndo.remember(player, step, text("undo.removed", name == null ? "" : name));
        level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.9F, 1.15F);
        say(player, message);
    }

    // ---- a pull

    public static void handle(ServerPlayer player, WireWheel.Pull pull) {
        if (!acts(player) || pull.from().isEmpty())
            return;

        var tool = tool(player);
        var level = player.serverLevel();
        // A group reaches past the arm: from each block of it that can be touched, more of its sort follow.
        var near = Stream.concat(Stream.of(pull.to()), pull.from().stream()).map(WireWheel.Spot::pos)
                .filter(pos -> player.canInteractWithBlock(pos, 1) && level.isLoaded(pos)).toList();
        var to = clicked(player, tool, pull.to(), near);

        if (to == null)
            return;

        var from = new ArrayList<WireLinks.End>();
        var seen = new HashSet<>(List.of(pull.to().pos()));

        for (var spot : pull.from()) {
            var end = seen.add(spot.pos()) ? clicked(player, tool, spot, near) : null;

            if (end != null)
                from.add(end);
        }

        link(player, tool, from, to, pull.flipped(), pull.kind().orElse(null));
    }

    /** The tool is in their hand and they could click with it. */
    private static boolean acts(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && WireView.holdsTool(player);
    }

    /** The block there, if that player could click it now. Else they are told why not. */
    private static @Nullable WireLinks.End clicked(ServerPlayer player, ItemStack tool, WireWheel.Spot spot) {
        return clicked(player, tool, spot, List.of());
    }

    /** @param near blocks within reach: one of the same sort as one of them, not far from it, counts as within reach */
    private static @Nullable WireLinks.End clicked(ServerPlayer player, ItemStack tool, WireWheel.Spot spot, List<BlockPos> near) {
        var level = player.serverLevel();
        var refused = new Component[1];
        WireLinks.End end = null;

        if (!level.isLoaded(spot.pos()) || !player.canInteractWithBlock(spot.pos(), 1) && near.stream().noneMatch(pos -> pos.distSqr(spot.pos()) <= WireWheel.GROUP_REACH * WireWheel.GROUP_REACH
                && level.getBlockState(pos).is(level.getBlockState(spot.pos()).getBlock())))
            refused[0] = text("too_far");
        else if (level.isEmptyBlock(spot.pos()))
            refused[0] = Component.translatable("foxstweaks.wires.no_capability");
        else if (!mayTouch(player, level, spot.pos(), spot.face()) || !clickAllowed(player, spot.pos(), spot.face(), tool))
            refused[0] = text("not_allowed");
        else
            end = WireLinks.end(player, level, spot, refused);

        if (end == null)
            say(player, bad(refused[0]));

        return end;
    }

    /** What the game and claims through its own events say about using the block. */
    static boolean mayTouch(ServerPlayer player, ServerLevel level, BlockPos pos, Direction face) {
        return level == player.level() && level.mayInteract(player, pos) && player.mayUseItemAt(pos, face, tool(player));
    }

    /** What claim mods say to a click with the tool there, also while the player holds something else. */
    static boolean clickAllowed(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool) {
        var click = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false)) {
            @Override
            public ItemStack getItemStack() {
                return tool;
            }
        };
        NeoForge.EVENT_BUS.post(click);
        return !click.isCanceled() && !click.getUseItem().isFalse();
    }

    /**
     * Links several blocks with one and says how it went.
     *
     * @param back the one feeds the many
     */
    private static boolean link(ServerPlayer player, ItemStack tool, List<WireLinks.End> many, WireLinks.End one, boolean back, @Nullable Kind kind) {
        var step = new WireUndo.Step();
        var made = new ArrayList<WireLinks.End>();
        WireLinks.Result last = null;
        Component refused = null, waits = null;
        var failed = 0;

        for (var each : many) {
            // The first link gave it a node.
            if (one.node() == null && !made.isEmpty())
                one = WireLinks.end(player, player.serverLevel(), new WireWheel.Spot(one.at().pos(), one.face()), new Component[1]);

            var result = back ? WireLinks.link(player, tool, one, each, kind, step) : WireLinks.link(player, tool, each, one, kind, step);

            if (result.waits()) {
                waits = result.refused();
            } else if (result.refused() != null) {
                refused = refused == null ? result.refused() : refused;
                failed++;
            } else {
                last = result;
                made.add(each);
            }
        }

        var single = made.size() == 1;
        Component many1 = made.isEmpty() ? null : single ? made.getFirst().name() : text("many", made.size());
        WireUndo.remember(player, step, made.isEmpty() ? text("undo.node", one.name()) : text("undo.links", back ? one.name() : many1, back ? many1 : one.name()));
        var message = Component.empty();

        if (last != null) {
            var sentence = WireLinks.sentence(last.wire(), back ? one.name() : single ? many1 : text("many.each", made.size()), back ? many1 : one.name());
            message.append(last.made() || made.size() > 1 ? sentence : text(last.wire().enabled() ? "already" : "already_off", sentence)).append(last.extra());
            // The lines the player looks at are those of this network.
            WireStore.get(player.server).use(player, last.host());
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.8F);
        }

        if (waits != null)
            message.append(message.getSiblings().isEmpty() ? "" : " ").append(waits);

        if (refused != null)
            message.append(message.getSiblings().isEmpty() ? "" : " ").append(bad(many.size() == 1 ? refused : text("some_failed", failed, refused)));

        if (!message.getSiblings().isEmpty())
            say(player, message);

        return last != null || waits != null;
    }

    /**
     * A Wire Node ordered for that block is crafted. Everything is asked again, as if the player clicked now: the block, the claim and their
     * rights may have changed.
     */
    public static WireOrders.Result deliver(ServerPlayer player, MeStore store, GlobalPos at, Direction face, WireNet net, WireOrders.Then then) {
        var level = player.serverLevel();
        var pos = at.pos();

        if (level.dimension() != at.dimension())
            return WireOrders.Result.no(MeLink.text("other_dimension"));

        if (!level.isLoaded(pos))
            return WireOrders.Result.no(MeLink.text("not_loaded"));

        var tool = tool(player);

        if (!clickAllowed(player, pos, face, tool))
            return WireOrders.Result.no(text("not_allowed"));

        var signal = then.links().stream().anyMatch(l -> l.kind().filter(k -> !k.moves()).isPresent());
        var refused = WireNodePlacement.refusal(player, pos, face, tool, new ItemStack(WireNodes.WIRE_NODE_ITEM.get()), signal);

        if (refused != null)
            return WireOrders.Result.no(refused);

        if (!WireAccess.canEdit(net, player))
            return WireOrders.Result.no(Component.translatable("foxstweaks.wires.no_access", net.name()));

        var result = WireLinks.pay(player, store, at, face, tool, net, signal);

        if (result != WireOrders.Result.DONE)
            return result;

        var node = net.graph.nodes().get(WireNodePlacement.findAt(level, pos).getUUID());
        var name = WireLinks.title(net, node.id());
        var step = new WireUndo.Step();
        step.add(new WireUndo.Placed(at, face, node.id()));
        WireNetwork.tell(player, MeLink.text("placed", name, net.name()));

        for (var link : then.links()) {
            var there = link.other().dimension() == level.dimension() && level.isLoaded(link.other().pos())
                    ? WireLinks.end(player, level, new WireWheel.Spot(link.other().pos(), link.face()), new Component[1]) : null;

            // Its node may be crafted later than this one, and then makes the link.
            if (there == null || there.node() == null)
                continue;

            var here = WireLinks.end(player.server, net, node, null);
            var made = WireLinks.link(player, tool, link.sends() ? here : there, link.sends() ? there : here, link.kind().orElse(null), step);
            WireNetwork.tell(player, made.refused() != null ? bad(made.refused())
                    : WireLinks.sentence(made.wire(), link.sends() ? name : there.name(), link.sends() ? there.name() : name).append(made.extra()));
        }

        WireUndo.remember(player, step, text("undo.node", name));
        return WireOrders.Result.DONE;
    }

    // ---- the round menu

    /** Shows the menu for that, or refreshes it. False after telling the player why not. */
    private static boolean menu(ServerPlayer player, WireWheel.Target target) {
        var store = WireStore.get(player.server);
        Component[] refused = new Component[1];
        WireWheel.About about = null;
        List<WireWheel.Stock> stock = List.of();
        var net = store.currentOf(player);

        switch (target) {
            case WireWheel.Target.Floor floor -> {
            }
            case WireWheel.Target.Block block -> {
                var end = WireLinks.end(player, player.serverLevel(), block.at(), refused);

                if (end == null) {
                    say(player, bad(refused[0]));
                    return false;
                }

                net = end.net() != null ? end.net() : net;
                about = about(end);
            }
            case WireWheel.Target.Link link -> {
                net = store.net(link.network());
                var wire = wire(player, link);

                if (wire == null)
                    return false;

                var me = MeLink.find(player);
                stock = Tier.UPGRADES.stream().map(tier -> WireManage.stock(player, me, tier)).toList();
                about = about(player, net, wire);
            }
        }

        WireNetwork.send(player, new WireWheel.Menu(target, Optional.ofNullable(about), stock, net == null ? Tier.BASIC : net.tier(), Optional.ofNullable(WireUndo.next(player)),
                Optional.ofNullable(MeLink.state(player))));
        return true;
    }

    /** The wire, if that player may change it. Else they are told. */
    private static @Nullable Wire wire(ServerPlayer player, WireWheel.Target.Link link) {
        var net = WireStore.get(player.server).net(link.network());
        var wire = net == null ? null : net.graph.wires().get(link.wire());

        // Before anything about it is told: not even that it exists.
        if (net == null || !WireAccess.canEdit(net, player) || wire == null || !wire.kind().available()) {
            say(player, bad(MeLink.text("wire_gone")));
            return null;
        }

        return wire;
    }

    private static WireWheel.About about(WireLinks.End end) {
        if (end.node() == null)
            return new WireWheel.About(end.name(), text("menu.no_node"), false, 0, 0, Optional.empty(), List.of(), List.of(), false, Tier.BASIC, 1);

        var wires = wires(end.net(), end.box());
        var out = wires.stream().filter(w -> w.from() == end.box().id()).count();
        var filtered = wires.stream().filter(w -> w.kind().filterable()).toList();
        var kind = filtered.isEmpty() ? null : filtered.getFirst().kind();
        var same = filtered.stream().filter(w -> w.kind() == kind).toList();
        var filter = same.isEmpty() ? List.<String>of() : same.getFirst().filter().stream().filter(f -> same.stream().allMatch(w -> w.filter().contains(f))).toList();
        var detail = wires.isEmpty() ? text("aimed.none") : out == 0 ? text("aimed.in", wires.size()) : out == wires.size() ? text("aimed.out", out) : text("aimed.both", out, wires.size() - out);
        return new WireWheel.About(end.name(), text("menu.in", end.net().name(), detail), true, wires.size(), same.size(), Optional.ofNullable(kind), List.of(), filter,
                !same.isEmpty() && same.stream().allMatch(Wire::deny), Tier.BASIC, 1);
    }

    private static WireWheel.About about(ServerPlayer player, WireNet net, Wire wire) {
        var from = WireLinks.title(player.server, net, wire.from());
        var to = WireLinks.title(player.server, net, wire.to());
        var detail = Component.empty().append(WireLinks.word(wire.kind()));

        if (!wire.filter().isEmpty() && wire.kind().filterable())
            detail.append(" \u00b7 ").append(text(wire.deny() ? "menu.but" : "menu.only", WireLinks.names(wire.kind(), wire.filter())));

        if (wire.kind() == Kind.SOUL)
            detail.append(" \u00b7 ").append(text(wire.boost() == 1 ? "menu.boost.one" : "menu.boost", wire.boost()));

        if (wire.kind().moves() && wire.tier().max(net.tier()) != Tier.BASIC)
            detail.append(" \u00b7 ").append(text("menu.speed", wire.tier().max(net.tier()).title()));

        if (!wire.enabled())
            detail.append(" \u00b7 ").append(Component.translatable("foxstweaks.wires.gui.status.off"));

        return new WireWheel.About(text("menu.link", from, to), detail, true, net.graph.between(wire.from(), wire.to()).size(), wire.kind().filterable() ? 1 : 0, Optional.of(wire.kind()), kinds(player, net, wire), wire.filter(),
                wire.deny(), wire.tier(), wire.boost());
    }

    /** What a link could carry. Everything while neither block can be asked. */
    private static List<Kind> kinds(ServerPlayer player, WireNet net, Wire wire) {
        var from = WireLinks.can(player.server, net, net.graph.boxes().get(wire.from()));
        var to = WireLinks.can(player.server, net, net.graph.boxes().get(wire.to()));
        return Kind.usable().stream().filter(k -> k == wire.kind() || (from.all().isEmpty() || from.carries(k)) && (to.all().isEmpty() || to.carries(k))
                && (k != Kind.SOUL || from.all().contains(k))).toList();
    }

    private static List<Wire> wires(WireNet net, Box box) {
        return net.graph.wires().values().stream().filter(w -> w.kind().available() && (w.from() == box.id() || w.to() == box.id())).toList();
    }

    public static void handle(ServerPlayer player, WireWheel.Act act) {
        if (!acts(player))
            return;

        switch (act.target()) {
            case WireWheel.Target.Floor floor -> floor(player, act);
            case WireWheel.Target.Block block -> block(player, block, act);
            case WireWheel.Target.Link link -> {
                var wire = wire(player, link);

                if (wire != null)
                    line(player, link, WireStore.get(player.server).net(link.network()), wire, act);
            }
        }
    }

    private static void floor(ServerPlayer player, WireWheel.Act act) {
        switch (act.action()) {
            case OPEN -> menu(player, act.target());
            case UNDO -> {
                say(player, WireUndo.undo(player));
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.BLOCKS, 0.5F, 1.2F);
            }
            case CHART -> WireNetwork.open(player, null);
            case NETWORK -> {
                var store = WireStore.get(player.server);
                var net = store.nets().stream().filter(n -> n.id.toString().equals(act.text())).findFirst().orElse(null);

                if (net == null || !WireAccess.canEdit(net, player)) {
                    say(player, bad(Component.translatable("foxstweaks.wires.gone")));
                    return;
                }

                store.use(player, net);
                say(player, Component.translatable("foxstweaks.wires.carries", net.name()));
            }
            default -> {
            }
        }
    }

    private static void block(ServerPlayer player, WireWheel.Target.Block block, WireWheel.Act act) {
        var spot = block.at();

        switch (act.action()) {
            case COLLECT, SEND -> start(player, spot, act.action() == WireWheel.Action.SEND);
            case REMOVE, FILTER -> {
                var end = clicked(player, tool(player), spot);

                if (end == null)
                    return;

                if (act.action() == WireWheel.Action.REMOVE)
                    remove(player, spot.pos(), spot.face());
                else if (end.node() != null)
                    filter(player, end.net(), wires(end.net(), end.box()), act);
            }
            default -> {
            }
        }
    }

    private static void line(ServerPlayer player, WireWheel.Target.Link link, WireNet net, Wire wire, WireWheel.Act act) {
        var from = WireLinks.title(player.server, net, wire.from());
        var to = WireLinks.title(player.server, net, wire.to());
        var name = text("menu.link", from, to);
        var step = new WireUndo.Step();

        switch (act.action()) {
            case OPEN -> menu(player, link);
            case FILTER -> filter(player, net, List.of(wire), act);
            case REMOVE -> {
                step.add(new WireUndo.Unlinked(net.id, wire, WireUndo.End.of(net, wire.from()), WireUndo.End.of(net, wire.to())));
                var refused = WireManage.edit(player, net, WireEdit.disconnect(wire.id()));

                if (refused != null) {
                    say(player, bad(refused));
                    return;
                }

                WireUndo.remember(player, step, text("undo.unlinked", name));
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_OFF, SoundSource.BLOCKS, 0.5F, 1.2F);
                say(player, text("unlinked", name));
            }
            case REVERSE, REVERSE_ALL -> {
                var ids = act.action() == WireWheel.Action.REVERSE ? List.of(wire.id()) : net.graph.between(wire.from(), wire.to());
                var before = ids.stream().map(net.graph.wires()::get).filter(w -> w.kind().available()).toList();
                var refused = WireManage.edit(player, net, WireEdit.reverse(ids));

                if (refused != null) {
                    say(player, bad(refused));
                    return;
                }

                step.add(new WireUndo.Reversed(net.id, before));
                WireUndo.remember(player, step, text("undo.reversed", name));
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.4F);
                var message = before.size() == 1 ? WireLinks.sentence(net.graph.wires().get(wire.id()), to, from) : text("reversed", before.size(), to, from);

                if (before.stream().anyMatch(w -> w.craft() > 0))
                    message.append(" ").append(text("reversed.craft").withStyle(ChatFormatting.YELLOW));

                say(player, message);
            }
            case CARRIES -> {
                var kind = Kind.usable().stream().filter(k -> k.name().equals(act.text())).findFirst().orElse(null);

                if (kind == null || kind == wire.kind())
                    return;

                if (!kinds(player, net, wire).contains(kind)) {
                    say(player, bad(text("nothing_shared", from, to)));
                    return;
                }

                if (WireLinks.find(net.graph, wire.from(), wire.to(), kind) != null) {
                    say(player, bad(Component.translatable("foxstweaks.wires.gui.note.kind_taken")));
                    return;
                }

                var now = new Wire(wire.id(), wire.from(), wire.to(), kind, List.of(), false, 0, wire.priority(), wire.split(), wire.enabled(), wire.fromSide(), wire.toSide());

                if (!change(player, net, wire, now, step))
                    return;

                // A signal has no speed: what was paid for it comes back.
                if (!kind.moves() && wire.tier() != Tier.BASIC && WireManage.edit(player, net, WireEdit.upgrade(wire.id(), Tier.BASIC)) == null)
                    step.add(new WireUndo.Upgraded(net.id, wire.id(), wire.tier(), Tier.BASIC));

                WireUndo.remember(player, step, text("undo.kind", name));
                say(player, WireLinks.sentence(net.graph.wires().get(wire.id()), from, to));
            }
            case FASTER -> {
                // A soul wire has no levels: the same page sets as how many surges it works.
                if (wire.kind() == Kind.SOUL) {
                    var level = Mth.clamp(act.text().length() == 1 ? act.text().charAt(0) - '0' : 0, 0, Wire.MAX_BOOST);

                    if (level == 0 || level == wire.boost() || !change(player, net, wire, wire.withBoost(level), step))
                        return;

                    WireUndo.remember(player, step, text("undo.speed", name));
                    say(player, text(level == 1 ? "boost.now.one" : "boost.now", level).withStyle(ChatFormatting.GREEN));
                    return;
                }

                var tier = Tier.byName(act.text());

                if (tier == null || tier == wire.tier() || !wire.kind().moves())
                    return;

                // Only wasted: the network does that much for all of its wires.
                if (tier != Tier.BASIC && net.tier().compareTo(tier) >= 0) {
                    say(player, text("tier.network", net.tier().title()).withStyle(ChatFormatting.YELLOW));
                    return;
                }

                var refused = WireManage.edit(player, net, WireEdit.upgrade(wire.id(), tier));

                if (refused != null) {
                    var waits = WireLinks.waits(refused);

                    if (waits)
                        step.add(new WireUndo.Ordered(net.id, WireOrders.Goal.upgrade(wire.id(), tier)));

                    WireUndo.remember(player, step, text("undo.speed", name));
                    say(player, waits ? refused : bad(refused));
                    return;
                }

                step.add(new WireUndo.Upgraded(net.id, wire.id(), wire.tier(), tier));
                WireUndo.remember(player, step, text("undo.speed", name));
                player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.8F);
                say(player, text("tier.now", tier.title()).withStyle(ChatFormatting.GREEN));
            }
            default -> {
            }
        }
    }

    /** Puts an entry into the lists of those wires, or takes it out when all of them have it. The menu stays open and shows it. */
    private static void filter(ServerPlayer player, WireNet net, List<Wire> wires, WireWheel.Act act) {
        var first = wires.stream().filter(w -> w.kind().filterable()).findFirst().orElse(null);

        if (first == null)
            return;

        var same = wires.stream().filter(w -> w.kind() == first.kind()).toList();
        var entry = act.text();
        var there = same.stream().allMatch(w -> w.filter().contains(entry));
        var id = ResourceLocation.tryParse(entry);

        if (!entry.isEmpty() && !there && (id == null || Carrier.of(first.kind()).byId(id) == null))
            return;

        var step = new WireUndo.Step();

        for (var wire : same) {
            var list = new ArrayList<>(entry.isEmpty() ? List.<String>of() : wire.filter());

            if (there)
                list.remove(entry);
            else if (!entry.isEmpty() && !list.contains(entry))
                list.add(entry);

            // An empty list lets everything through whichever way it is read.
            var now = new Wire(wire.id(), wire.from(), wire.to(), wire.kind(), list, wire.deny() && !list.isEmpty(), wire.keep(), wire.priority(), wire.split(), wire.enabled(),
                    wire.fromSide(), wire.toSide(), wire.upgrade(), wire.craft(), wire.boost());

            if (list.size() > Wire.MAX_FILTER || !now.equals(wire) && !change(player, net, wire, now, step))
                break;
        }

        WireUndo.remember(player, step, text("undo.filter"));
        menu(player, act.target());
    }

    private static boolean change(ServerPlayer player, WireNet net, Wire before, Wire now, WireUndo.Step step) {
        var refused = WireManage.edit(player, net, WireEdit.update(now));

        if (refused != null) {
            say(player, bad(refused));
            return false;
        }

        step.add(new WireUndo.Changed(net.id, before, net.graph.wires().get(before.id())));
        return true;
    }

    private WireHand() {
    }
}
