package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.MeStore;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodeItem;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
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
 * Wiring in the world with the Wire Tool. The server keeps which node each player holds and in which direction, so a client can only
 * click; every change of a graph goes through {@link WireManage#edit}, like one made on the chart. A node has no direction of its own:
 * the direction is that of the wire.
 */
public final class WireHand {
    /** Names of filter entries in a message. */
    private static final int NAMES = 3;

    /** What a click that placed a node goes on to do. */
    public enum Next {
        NOTHING, HOLD, LINK
    }

    /** @param can what it could carry when it was taken: asked again unless its chunk is not loaded */
    private record Held(UUID net, NodeRef node, boolean sends, Can can) {
    }

    /**
     * @param all  what a block can carry
     * @param main what it is for, see {@link WireNodePlacement#purpose}: Auto looks at this first
     */
    private record Can(Set<Kind> all, Set<Kind> main) {
        static @Nullable Kind auto(Can a, Can b) {
            var both = first(a.main, b.main);
            return both != null ? both : first(a.all, b.all);
        }

        private static @Nullable Kind first(Set<Kind> a, Set<Kind> b) {
            return Kind.usable().stream().filter(k -> a.contains(k) && b.contains(k)).findFirst().orElse(null);
        }
    }

    private static final Map<UUID, Held> held = new HashMap<>();
    private static final Map<UUID, Kind> chosen = new HashMap<>();

    static void init() {
        // The client starts with Auto as well, so both must forget.
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> forget(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> forget(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            held.clear();
            chosen.clear();
        });
    }

    private static void forget(UUID player) {
        held.remove(player);
        chosen.remove(player);
    }

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires.hand." + key, args);
    }

    private static void say(ServerPlayer player, Component text) {
        player.displayClientMessage(text, true);
    }

    private static Component bad(Component text) {
        return text.copy().withStyle(ChatFormatting.RED);
    }

    // ---- what is held

    public static void handle(ServerPlayer player, WireView.Choose payload) {
        if (payload.kind().isPresent())
            chosen.put(player.getUUID(), payload.kind().get());
        else
            chosen.remove(player.getUUID());
    }

    /** The node that player holds, or null. One that is gone or out of reach by now is let go. */
    static @Nullable WireView.Held held(ServerPlayer player) {
        var mine = held.get(player.getUUID());

        if (mine == null)
            return null;

        var net = WireStore.get(player.server).net(mine.net);
        var node = net == null ? null : net.graph.nodes().get(mine.node.id());

        if (node == null || !WireAccess.canEdit(net, player)) {
            held.remove(player.getUUID());
            say(player, bad(text("lost")));
            return null;
        }

        return new WireView.Held(net.id, node.dimension(), node.pos(), node.face(), title(net, node.id()), mine.sends);
    }

    private static void hold(ServerPlayer player, WireNet net, NodeRef node, boolean sends) {
        held.put(player.getUUID(), new Held(net.id, node, sends, can(player.server, net, net.graph.boxOf(node.id()))));
        // What is placed next belongs beside it.
        WireStore.get(player.server).use(player, net);
    }

    // ---- clicks

    /** A right click on nothing. */
    public static void air(ServerPlayer player) {
        var mine = held(player);

        if (mine == null) {
            WireNetwork.open(player, null);
            return;
        }

        held.remove(player.getUUID());
        say(player, text("let_go", mine.name()));
    }

    /** A right click on a block. The claim mods had their say before this. */
    public static InteractionResult block(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool, InteractionHand hand) {
        var level = player.serverLevel();
        var access = MeLink.click(player, pos, face, tool);

        if (access != null)
            return access;

        var node = WireNodePlacement.findAt(level, pos);

        if (node != null && !node.canEdit(player)) {
            say(player, bad(Component.translatable("foxstweaks.wires.not_yours")));
            return InteractionResult.FAIL;
        }

        var store = WireStore.get(player.server);
        var there = node == null ? null : store.net(node.network());

        // Its network was deleted, or did not know it yet; the node sorts that out itself within a second.
        if (node != null && (there == null || !there.graph.nodes().containsKey(node.getUUID()))) {
            say(player, bad(Component.translatable("foxstweaks.wires.gone")));
            return InteractionResult.FAIL;
        }

        var mine = held(player);

        if (player.isShiftKeyDown())
            return take(player, pos, face, tool, node, there, mine);

        if (mine != null)
            return link(player, pos, face, tool, hand == InteractionHand.MAIN_HAND ? player.getOffhandItem() : ItemStack.EMPTY, node, there);

        if (node != null) {
            WireNetwork.open(player, there);
            return InteractionResult.CONSUME;
        }

        var placed = place(player, pos, face, tool, null, WireOrders.Then.NOTHING);

        if (placed == null)
            return InteractionResult.FAIL;

        say(player, Component.translatable("foxstweaks.wires.placed", store.net(placed.network()).name()));
        return InteractionResult.CONSUME;
    }

    /** Shift: holds the node to send from, then to take into, then lets go. */
    private static InteractionResult take(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool, @Nullable WireNodeEntity node, @Nullable WireNet there,
            @Nullable WireView.Held mine) {
        if (node == null) {
            node = place(player, pos, face, tool, mine == null ? null : WireStore.get(player.server).net(mine.network()),
                    new WireOrders.Then(Next.HOLD, ItemStack.EMPTY));

            if (node == null)
                return InteractionResult.FAIL;

            there = WireStore.get(player.server).net(node.network());
        }

        var before = held.get(player.getUUID());
        var same = mine != null && before.node.id().equals(node.getUUID());
        var name = title(there, node.getUUID());

        if (same && !mine.sends()) {
            held.remove(player.getUUID());
            say(player, text("let_go", name));
        } else {
            hold(player, there, there.graph.nodes().get(node.getUUID()), !same);
            say(player, text(same ? "taken.takes" : "taken.sends", name));
        }

        player.serverLevel().playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.4F, same ? 1.2F : 1.5F);
        return InteractionResult.CONSUME;
    }

    /** A left click on a block. */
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
        var message = known ? text("removed", title(net, node.getUUID()), net.name()) : text("removed.lone");
        var mine = held.get(player.getUUID());

        if (mine != null && mine.node.id().equals(node.getUUID()))
            held.remove(player.getUUID());

        node.removeAndDrop(player);
        level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.9F, 1.15F);
        say(player, message);
    }

    /**
     * Puts a node there, paid with a Wire Node from anywhere in the inventory, else from the ME storage the tool is linked to. Null when that
     * was refused, or when the node must be crafted first: the player was told, and {@link #deliver} goes on with {@code then}.
     */
    private static @Nullable WireNodeEntity place(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool, @Nullable WireNet into, WireOrders.Then then) {
        var mine = nodeItems(player);
        var refused = !mine.isEmpty() || player.hasInfiniteMaterials() || !MeLink.linked(player) ? WireNodePlacement.put(player, pos, face, tool, mine, into)
                : fromStorage(player, pos, face, tool, into, then);

        if (refused == null)
            return WireNodePlacement.findAt(player.serverLevel(), pos);

        // A wait is no refusal.
        say(player, refused.getContents() instanceof TranslatableContents t && WAITS.contains(t.getKey()) ? refused : bad(refused));
        return null;
    }

    private static final Set<String> WAITS = Set.of("foxstweaks.wires.me.crafting", "foxstweaks.wires.me.queued", "foxstweaks.wires.me.already");

    /** Returns why there is no node there now, or null. */
    private static @Nullable Component fromStorage(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool, @Nullable WireNet into, WireOrders.Then then) {
        var refused = WireNodePlacement.refusal(player, pos, face, tool, means(player));

        if (refused != null)
            return refused;

        var net = into != null ? into : WireStore.get(player.server).current(player);

        if (!WireAccess.canEdit(net, player))
            return Component.translatable("foxstweaks.wires.no_access", net.name());

        var found = MeLink.find(player);

        if (found != null && found.store() != null) {
            var result = pay(player, found.store(), pos, face, tool, net);

            if (!result.retry())
                return result.refused();
        }

        return WireOrders.ask(player, List.of(WireNodes.WIRE_NODE_ITEM.get()), 1, net, WireOrders.Goal.node(GlobalPos.of(player.level().dimension(), pos), face), then,
                Component.translatable("foxstweaks.wires.no_node_item"));
    }

    /** Takes a Wire Node out of the storage and puts it on the block. One that cannot be placed after all goes back. */
    private static WireOrders.Result pay(ServerPlayer player, MeStore store, BlockPos pos, Direction face, ItemStack tool, WireNet net) {
        var paid = new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), store.take(WireNodes.WIRE_NODE_ITEM.get(), 1));

        if (paid.isEmpty())
            return WireOrders.Result.notThere();

        try {
            var refused = WireNodePlacement.put(player, pos, face, tool, paid, net);
            return refused == null ? WireOrders.Result.DONE : WireOrders.Result.no(refused);
        } finally {
            // Used up when it was placed, except in creative.
            paid.shrink(store.put(paid));

            if (!paid.isEmpty())
                MeLink.give(player, paid);
        }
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

        var tool = MeLink.tool(player);
        tool = tool.isEmpty() ? new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()) : tool;

        if (!clickAllowed(player, pos, face, tool))
            return WireOrders.Result.no(text("not_allowed"));

        var refused = WireNodePlacement.refusal(player, pos, face, tool, new ItemStack(WireNodes.WIRE_NODE_ITEM.get()));

        if (refused != null)
            return WireOrders.Result.no(refused);

        if (!WireAccess.canEdit(net, player))
            return WireOrders.Result.no(Component.translatable("foxstweaks.wires.no_access", net.name()));

        var result = pay(player, store, pos, face, tool, net);

        if (result != WireOrders.Result.DONE)
            return result;

        var node = WireNodePlacement.findAt(level, pos);
        var mine = held(player);
        WireNetwork.tell(player, MeLink.text("placed", title(net, node.getUUID()), net.name()));

        // Only while the player still holds what they held then: else the link would be a surprise.
        if (then.next() == Next.LINK && mine != null && mine.network().equals(net.id)) {
            link(player, pos, face, tool, then.only(), node, net);
        } else if (then.next() == Next.HOLD && mine == null) {
            hold(player, net, net.graph.nodes().get(node.getUUID()), true);
            say(player, text("taken.sends", title(net, node.getUUID())));
        }

        return WireOrders.Result.DONE;
    }

    /** What claim mods say to a click with the tool there, also while the player holds something else. */
    private static boolean clickAllowed(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool) {
        var click = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false)) {
            @Override
            public ItemStack getItemStack() {
                return tool;
            }
        };
        NeoForge.EVENT_BUS.post(click);
        return !click.isCanceled() && !click.getUseItem().isFalse();
    }

    /** What a node could be paid with: an own one, or with a linked tool one that stands for what the storage may have. */
    private static ItemStack means(ServerPlayer player) {
        var mine = nodeItems(player);
        return mine.isEmpty() && MeLink.linked(player) ? new ItemStack(WireNodes.WIRE_NODE_ITEM.get()) : mine;
    }

    private static ItemStack nodeItems(ServerPlayer player) {
        var inventory = player.getInventory();

        for (var i = 0; i < inventory.getContainerSize(); i++)
            if (inventory.getItem(i).getItem() instanceof WireNodeItem)
                return inventory.getItem(i);

        return ItemStack.EMPTY;
    }

    // ---- links

    /** Where a wire between two boxes is kept: in one of their networks, which may know the other box only as a linked one. */
    private record Place(WireNet host, int from, int to) {
    }

    private static InteractionResult link(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool, ItemStack only, @Nullable WireNodeEntity node,
            @Nullable WireNet there) {
        var server = player.server;
        var level = player.serverLevel();
        var mine = held.get(player.getUUID());
        var net = WireStore.get(server).net(mine.net);
        var myBox = net.graph.boxOf(mine.node.id());

        if (node != null && there == net) {
            var box = net.graph.boxOf(node.getUUID());

            if (box.id() == myBox.id())
                return no(player, box.nodes().size() > 1 && !node.getUUID().equals(mine.node.id()) ? text("same_group") : text("itself"));
        }

        // Everything that can go wrong is asked before a node is placed: a refused link must not leave one behind.
        if (node == null) {
            var refused = WireNodePlacement.refusal(player, pos, face, tool, means(player));

            if (refused != null)
                return no(player, refused);
        }

        if (node != null && there != net && hosts(server, net, there).isEmpty())
            return no(player, text("not_linked", net.name(), there.name()));

        var mineCan = can(server, net, myBox);
        mineCan = mineCan.all.isEmpty() ? mine.can : mineCan;
        var otherCan = node != null ? can(server, there, there.graph.boxOf(node.getUUID()))
                : new Can(WireNodePlacement.kinds(level, pos), WireNodePlacement.purpose(level, pos));
        var myName = title(net, mine.node.id());
        var otherName = node != null ? title(there, node.getUUID()) : blockName(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
        var kind = chosen.get(player.getUUID());

        if (kind != null && !(mineCan.all.contains(kind) && otherCan.all.contains(kind)))
            return no(player, text("no_kind", mineCan.all.contains(kind) ? otherName : myName, text("word." + lower(kind))));

        var auto = kind == null;

        if (auto) {
            kind = Can.auto(mineCan, otherCan);

            if (kind == null)
                return no(player, text("nothing_shared", myName, otherName));
        }

        if (node == null) {
            node = place(player, pos, face, tool, net, new WireOrders.Then(Next.LINK, only.copy()));

            if (node == null)
                return InteractionResult.FAIL;

            there = net;
        }

        var target = there.graph.boxOf(node.getUUID());
        var old = existing(server, net, myBox, there, target, mine.sends, kind, auto);
        var from = mine.sends ? myName : otherName;
        var to = mine.sends ? otherName : myName;

        if (old != null)
            return again(player, old.getKey(), old.getValue(), only, from, to);

        // A box added for this wire goes again when the wire cannot be made.
        var added = new ArrayList<Integer>();
        var refused = new Component[1];
        var place = there == net ? new Place(net, mine.sends ? myBox.id() : target.id(), mine.sends ? target.id() : myBox.id())
                : across(player, net, myBox, there, target, mine.sends, added, refused);

        if (place == null)
            return no(player, refused[0] != null ? refused[0] : text("full"));

        var loop = reaches(place.host.graph, place.to, place.from, kind);
        refused[0] = WireManage.edit(player, place.host, WireEdit.connect(place.from, place.to, kind));
        var wire = find(place.host.graph, place.from, place.to, kind);

        if (wire == null) {
            added.forEach(place.host.graph::removeLinked);
            return no(player, refused[0] != null ? refused[0] : text("full"));
        }

        var message = Component.empty();
        var entry = entry(kind, only);

        if (entry != null) {
            wire = filtered(wire, List.of(entry));
            WireManage.edit(player, place.host, WireEdit.update(wire));
        }

        message.append(sentence(wire, from, to));
        var tier = Tier.of(only);

        if (tier != null)
            message.append(" ").append(upgrade(player, place.host, wire, tier));

        if ((kind == Kind.FLUID || kind == Kind.CHEMICAL) && entry == null && filters(only))
            message.append(" ").append(text("no_" + lower(kind) + "_inside", only.getHoverName()).withStyle(ChatFormatting.YELLOW));

        if (loop)
            message.append(" ").append(text("loop").withStyle(ChatFormatting.YELLOW));

        // The engine takes from a storage network only what a list names.
        if (wire.filter().isEmpty() && kind.filterable() && storage(mine.sends ? net : there, mine.sends ? myBox : target))
            message.append(" ").append(text("needs_filter").withStyle(ChatFormatting.YELLOW));

        level.playSound(null, pos, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.5F, 1.8F);
        say(player, message);
        return InteractionResult.CONSUME;
    }

    private static InteractionResult no(ServerPlayer player, Component why) {
        say(player, bad(why));
        return InteractionResult.FAIL;
    }

    /** Puts the level from the off hand on a wire, unless that would only waste it. Returns what to tell the player. */
    private static Component upgrade(ServerPlayer player, WireNet host, Wire wire, Tier tier) {
        if (host.tier().compareTo(tier) >= 0)
            return text("tier.network", host.tier().title()).withStyle(ChatFormatting.YELLOW);

        if (wire.tier().compareTo(tier) >= 0)
            return text("tier.has", wire.tier().title()).withStyle(ChatFormatting.YELLOW);

        var refused = WireManage.edit(player, host, WireEdit.upgrade(wire.id(), tier));
        return refused != null ? bad(refused) : text("tier.now", tier.title()).withStyle(ChatFormatting.GREEN);
    }

    /** That pair is wired already: nothing is doubled, but an item in the off hand joins the filter, or an upgrade makes it faster. */
    private static InteractionResult again(ServerPlayer player, WireNet host, Wire wire, ItemStack only, Component from, Component to) {
        var tier = Tier.of(only);

        if (tier != null) {
            say(player, Component.empty().append(sentence(wire, from, to)).append(" ").append(upgrade(player, host, wire, tier)));
            return InteractionResult.CONSUME;
        }

        var entry = entry(wire.kind(), only);
        var add = entry != null && !wire.deny() && !wire.filter().contains(entry) && wire.filter().size() < Wire.MAX_FILTER;

        if (add) {
            var list = new ArrayList<>(wire.filter());
            list.add(entry);
            var refused = WireManage.edit(player, host, WireEdit.update(filtered(wire, list)));

            if (refused != null)
                return no(player, refused);

            wire = host.graph.wires().get(wire.id());
        }

        say(player, text(add ? "filter_changed" : wire.enabled() ? "already" : "already_off", sentence(wire, from, to)));
        return InteractionResult.CONSUME;
    }

    private static Wire filtered(Wire w, List<String> filter) {
        return new Wire(w.id(), w.from(), w.to(), w.kind(), filter, false, w.keep(), w.priority(), w.split(), w.enabled(), w.fromSide(), w.toSide(), w.upgrade(), w.craft());
    }

    /** "Barrel sends items to Chest, only Iron Ingot". */
    private static MutableComponent sentence(Wire wire, Component from, Component to) {
        var what = text("word." + lower(wire.kind()));

        if (wire.filter().isEmpty() || !wire.kind().filterable())
            return text("links", from, what, to);

        var names = Component.empty();

        for (var entry : wire.filter().subList(0, Math.min(NAMES, wire.filter().size())))
            names.append(names.getSiblings().isEmpty() ? "" : ", ").append(entryName(wire.kind(), entry));

        if (wire.filter().size() > NAMES)
            names.append(" ").append(text("more", wire.filter().size() - NAMES));

        return text(wire.deny() ? "links.but" : "links.only", from, what, to, names);
    }

    /** Whether the off hand holds something meant as a filter; spare Wire Nodes and upgrades are not. */
    private static boolean filters(ItemStack stack) {
        return !stack.isEmpty() && !(stack.getItem() instanceof WireNodeItem) && !(stack.getItem() instanceof WireToolItem)
                && Tier.of(stack) == null;
    }

    private static @Nullable String entry(Kind kind, ItemStack stack) {
        if (!filters(stack) || !kind.filterable())
            return null;

        var type = Carrier.of(kind).named(stack);
        return type == null ? null : Carrier.of(kind).id(type);
    }

    private static Component entryName(Kind kind, String entry) {
        var type = entry.startsWith("#") ? null : Carrier.of(kind).byId(ResourceLocation.tryParse(entry));
        return type == null ? Component.literal(entry) : Carrier.of(kind).name(type);
    }

    // ---- between two networks

    /** Which of the two may use boxes of the other: there a wire between them can be. */
    private static List<WireNet> hosts(MinecraftServer server, WireNet net, WireNet there) {
        var hosts = new ArrayList<WireNet>();

        if (WireAccess.link(server, net, there.id) == LinkState.OK)
            hosts.add(net);

        if (WireAccess.link(server, there, net.id) == LinkState.OK)
            hosts.add(there);

        return hosts;
    }

    /** The box that stands for one of another network, or null. */
    private static @Nullable Box stands(WireNet host, WireNet other, Box box) {
        return host.graph.boxes().values().stream()
                .filter(b -> b.remote().filter(r -> r.network().equals(other.id) && r.boxes().contains(box.id())).isPresent()).findFirst().orElse(null);
    }

    private static @Nullable Place across(ServerPlayer player, WireNet net, Box myBox, WireNet there, Box target, boolean sends, List<Integer> added,
            Component[] refused) {
        var host = hosts(player.server, net, there).getFirst();
        var other = host == net ? there : net;
        var foreign = host == net ? target : myBox;
        var shown = stands(host, other, foreign);

        if (shown == null) {
            refused[0] = WireManage.edit(player, host, WireEdit.addLinked(other.id, foreign.id()));
            shown = stands(host, other, foreign);

            if (shown == null)
                return null;

            added.add(shown.id());
        }

        int me = host == net ? myBox.id() : shown.id(), they = host == net ? shown.id() : target.id();
        return new Place(host, sends ? me : they, sends ? they : me);
    }

    /** The wire that is there already in that direction. With Auto, one of another kind counts too: Auto never adds a second. */
    private static @Nullable Map.Entry<WireNet, Wire> existing(MinecraftServer server, WireNet net, Box myBox, WireNet there, Box target, boolean sends, Kind kind,
            boolean auto) {
        Map.Entry<WireNet, Wire> found = null;

        for (var host : there == net ? List.of(net) : hosts(server, net, there)) {
            var me = host == net ? myBox : stands(host, net, myBox);
            var they = host == there ? target : stands(host, there, target);

            if (me == null || they == null)
                continue;

            for (var wire : host.graph.wires().values())
                if (wire.from() == (sends ? me : they).id() && wire.to() == (sends ? they : me).id()) {
                    if (wire.kind() == kind)
                        return Map.entry(host, wire);

                    if (auto && found == null)
                        found = Map.entry(host, wire);
                }
        }

        return found;
    }

    private static @Nullable Wire find(WireGraph graph, int from, int to, Kind kind) {
        return graph.wires().values().stream().filter(w -> w.from() == from && w.to() == to && w.kind() == kind).findFirst().orElse(null);
    }

    /** Whether something can already travel from one box to the other over wires of that kind. */
    private static boolean reaches(WireGraph graph, int from, int to, Kind kind) {
        var seen = new HashSet<Integer>(Set.of(from));
        var open = new ArrayDeque<Integer>(seen);

        while (!open.isEmpty()) {
            int box = open.poll();

            if (box == to)
                return true;

            for (var wire : graph.wires().values())
                if (wire.from() == box && wire.kind() == kind && wire.enabled() && seen.add(wire.to()))
                    open.add(wire.to());
        }

        return false;
    }

    // ---- boxes

    /** The nodes of a box, for one of another network those of the boxes it stands for: ask that network's graph for them. */
    static List<UUID> nodes(WireNet of, Box box) {
        if (box.remote().isEmpty())
            return box.nodes();

        return box.remote().get().boxes().stream().map(of.graph.boxes()::get).filter(java.util.Objects::nonNull).flatMap(b -> b.nodes().stream()).toList();
    }

    /** What the loaded blocks of a box can hold. */
    private static Can can(MinecraftServer server, WireNet net, Box box) {
        var can = new Can(EnumSet.noneOf(Kind.class), EnumSet.noneOf(Kind.class));

        for (var id : box.nodes()) {
            var node = net.graph.nodes().get(id);
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));

            if (can.main.size() < Kind.usable().size() && level != null && level.isLoaded(node.pos())) {
                can.all.addAll(WireNodePlacement.kinds(level, node.pos()));
                can.main.addAll(WireNodePlacement.purpose(level, node.pos()));
            }
        }

        return can;
    }

    private static boolean storage(WireNet net, Box box) {
        return box.nodes().stream().map(net.graph.nodes()::get).anyMatch(NodeRef::storageNetwork);
    }

    private static Component blockName(ResourceLocation block) {
        return BuiltInRegistries.BLOCK.getOptional(block).map(b -> (Component) b.getName()).orElseGet(() -> Component.literal(block.toString()));
    }

    /** What a node is called: the name of its box, or its block. A group says so, as what happens to one happens to all. */
    private static Component title(WireNet net, UUID node) {
        var box = net.graph.boxOf(node);
        var name = box.name().isEmpty() ? blockName(net.graph.nodes().get(node).block()) : Component.literal(box.name());
        return box.nodes().size() > 1 ? text("group", name, box.nodes().size()) : name;
    }

    static String lower(Kind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }

    private WireHand() {
    }
}
