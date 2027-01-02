package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.SlotView.State;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import dev.watdafawx.foxstweaks.wires.WireNet;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/** Which slots the blocks at the ends of a wire have, and which chosen ones are gone. Only looks, and only at what is loaded. */
public final class SlotProbe {
    /** Of a box with more blocks or sorts of them only so many are looked at. */
    private static final int SORTS = 4, BLOCKS = 128;

    /** Whoever asks may see both ends: that is up to the caller. */
    public static SlotView.Slots answer(ServerPlayer player, WireNet net, Wire wire, SlotView.Ask ask) {
        var server = player.server;
        var nodes = nodes(server, net, wire, ask.source());
        var side = ask.source() ? wire.fromSide() : wire.toSide();
        var machines = new ArrayList<SlotView.Machine>();

        if (ask.node().isPresent()) {
            nodes.stream().filter(n -> n.id().equals(ask.node().get())).findFirst().ifPresent(n -> machines.add(machine(player, n, side, ask.source())));
        } else {
            // One that is loaded stands for its sort.
            Map<Object, SlotView.Machine> sorts = new LinkedHashMap<>();

            for (var node : nodes) {
                var before = sorts.get(node.block());

                if (before == null ? sorts.size() < SORTS : before.state() == State.UNLOADED && world(server, node) != null)
                    sorts.put(node.block(), machine(player, node, side, ask.source()));
            }

            machines.addAll(sorts.values());
        }

        var broken = new ArrayList<SlotView.Broken>();

        for (var source : new boolean[] { true, false })
            if (!wire.slots().at(source).isEmpty())
                broken(server, nodes(server, net, wire, source), wire, source, broken);

        return new SlotView.Slots(ask, machines, broken);
    }

    private static List<NodeRef> nodes(MinecraftServer server, WireNet net, Wire wire, boolean source) {
        var nodes = WireEngine.nodes(server, net, source ? wire.from() : wire.to());
        return nodes == null ? List.of() : nodes;
    }

    private static @Nullable ServerLevel world(MinecraftServer server, NodeRef node) {
        var world = server.getLevel(ResourceKey.create(Registries.DIMENSION, node.dimension()));
        return world != null && world.isLoaded(node.pos()) ? world : null;
    }

    private static void broken(MinecraftServer server, List<NodeRef> nodes, Wire wire, boolean source, List<SlotView.Broken> broken) {
        var rules = wire.slots().at(source);

        for (var node : nodes.subList(0, Math.min(BLOCKS, nodes.size()))) {
            var world = world(server, node);

            if (world == null || !SlotRules.limits(rules, node.id()))
                continue;

            var used = SlotRules.used(rules, node.id());
            var block = SlotPick.id(world.getBlockState(node.pos()).getBlock());
            var be = world.getBlockEntity(node.pos());

            if (!used.isEmpty() && used.stream().noneMatch(r -> SlotPick.counts(r, block)))
                broken.add(new SlotView.Broken(source, -1, node.id()));

            for (var rule : used)
                if (SlotPick.counts(rule, block) && (node.storageNetwork() || !rule.block().equals(block)
                        || BlockSlots.find(rule, source ? wire.fromSide() : wire.toSide(), be, face -> view(world, node, face), -1) < 0))
                    broken.add(new SlotView.Broken(source, rules.indexOf(rule), node.id()));
        }
    }

    private static @Nullable IItemHandler view(ServerLevel world, NodeRef node, Direction face) {
        return world.getCapability(Capabilities.ItemHandler.BLOCK, node.pos(), face);
    }

    private static SlotView.Machine machine(ServerPlayer player, NodeRef node, Optional<Direction> side, boolean source) {
        var world = world(player.server, node);

        if (world == null)
            return new SlotView.Machine(node.id(), node.block().toString(), State.UNLOADED, 0, List.of());

        var block = SlotPick.id(world.getBlockState(node.pos()).getBlock());

        if (node.storageNetwork())
            return new SlotView.Machine(node.id(), block, State.NETWORK, 0, List.of());

        var tiles = tiles(player, world, node, side, source);
        return new SlotView.Machine(node.id(), block, State.OK, tiles.size(), List.copyOf(tiles.subList(0, Math.min(SlotView.SHOWN, tiles.size()))));
    }

    // ---- the block's own screen

    /**
     * Opens the screen of a block of that end for choosing a slot in it, wherever the player is. They only get to see it: to the server it is
     * closed again at once, so no click, button or key of it, nor a packet a changed client makes up, reaches the block.
     */
    public static void pick(ServerPlayer player, WireNet net, Wire wire, SlotView.Ask ask) {
        var refused = open(player, net, wire, ask);

        if (refused == null)
            return;

        WireNetwork.tell(player, Component.translatable("foxstweaks.wires.gui.slots." + refused));
        WireNetwork.send(player, new SlotView.Picking(ask, -1, List.of(), List.of()));
    }

    private static @Nullable String open(ServerPlayer player, WireNet net, Wire wire, SlotView.Ask ask) {
        var node = nodes(player.server, net, wire, ask.source()).stream().filter(n -> ask.node().isEmpty() || n.id().equals(ask.node().get())).filter(n -> world(player.server, n) != null).findFirst()
                .orElse(null);

        if (node == null)
            return "pick.unloaded";

        if (node.storageNetwork())
            return "state.network";

        var level = world(player.server, node);
        var pos = node.pos();
        var be = level.getBlockEntity(pos);
        var vanilla = node.block().getNamespace().equals("minecraft");

        if (be == null)
            return "pick.no_screen";

        // Claims are only asked about the world the player is in, and the screens of mods look for the block there.
        if (level != player.level())
            return "pick.dimension";

        if (!vanilla && !level.getChunkSource().chunkMap.getPlayers(new ChunkPos(pos), false).contains(player))
            return "pick.far";

        if (!WireHand.mayOpen(player, level, pos))
            return "pick.protected";

        if (player.containerMenu != player.inventoryMenu)
            return "pick.busy";

        var side = ask.source() ? wire.fromSide() : wire.toSide();
        var machine = machine(player, node, side, ask.source());
        var state = level.getBlockState(pos);

        try {
            if (vanilla)
                player.openMenu(state.getMenuProvider(level, pos));
            else
                use(player, level, pos, state, new BlockHitResult(Vec3.atCenterOf(pos), node.face(), pos, false));

            var menu = player.containerMenu;

            if (menu == player.inventoryMenu)
                return "pick.no_screen";

            WireNetwork.send(player, new SlotView.Picking(ask, menu.containerId, List.of(machine), SlotMatch.spots(level, pos, be, side, machine.tiles(), menu, player)));
            return null;
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("No screen of {} at {} to choose a slot in", state, pos, e);

            if (player.containerMenu != player.inventoryMenu)
                player.connection.send(new ClientboundContainerClosePacket(player.containerMenu.containerId));

            return "pick.no_screen";
        } finally {
            if (player.containerMenu != player.inventoryMenu)
                player.doCloseContainer();
        }
    }

    /** As with an empty hand: nothing the player holds may end up in the block. */
    private static void use(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, BlockHitResult hit) {
        var inventory = player.getInventory();
        var selected = inventory.selected;

        try {
            for (var i = 0; i < 9 && !player.getMainHandItem().isEmpty(); i++)
                if (inventory.getItem(i).isEmpty())
                    inventory.selected = i;

            state.useWithoutItem(level, player, hit);

            // Some only listen to this one, which comes first in the game.
            if (player.containerMenu == player.inventoryMenu && player.getMainHandItem().isEmpty())
                state.useItemOn(ItemStack.EMPTY, level, player, InteractionHand.MAIN_HAND, hit);
        } finally {
            inventory.selected = selected;
        }
    }

    /** What a side shows, and where its slots are in the list. */
    private record View(Direction face, IItemHandler handler, List<Integer> tiles) {
    }

    /** Each slot once, with the best side for it, though several sides may show it. */
    private static List<SlotView.Tile> tiles(ServerPlayer player, ServerLevel world, NodeRef node, Optional<Direction> side, boolean source) {
        var be = world.getBlockEntity(node.pos());
        Map<Integer, SlotView.Tile> numbered = new LinkedHashMap<>();
        List<SlotView.Tile> plain = new ArrayList<>();
        List<View> views = new ArrayList<>();
        SlotTwin twin = null;

        for (var face : side.map(List::of).orElseGet(() -> BlockSlots.order(source))) {
            var handler = view(world, node, face);

            if (handler == null)
                continue;

            var slots = handler.getSlots();

            if (slots > 0 && BlockSlots.number(be, handler, face, 0) >= 0) {
                for (var i = 0; i < slots; i++) {
                    var number = BlockSlots.number(be, handler, face, i);
                    numbered.put(number, numbered.containsKey(number) ? also(numbered.get(number), face, true) : tile(be, handler, face, i, number, source));
                }

                continue;
            }

            View known = null;
            var sure = false;

            for (var view : views) {
                if (BlockSlots.same(view.handler, handler)) {
                    known = view;
                    sure = true;
                    break;
                }

                if (!BlockSlots.alike(view.handler, handler))
                    continue;

                // They look the same, but a top and a bottom with one empty slot each do too.
                twin = twin == null && be != null ? SlotTwin.of(world, node.pos(), be, player) : twin;
                var same = twin == null ? null : twin.same(view.face, face);

                if (same == null || same) {
                    known = view;
                    sure = same != null;
                    break;
                }
            }

            if (known != null) {
                for (var i : known.tiles)
                    plain.set(i, also(plain.get(i), face, sure));

                continue;
            }

            var mine = new ArrayList<Integer>();

            for (var i = 0; i < slots; i++) {
                mine.add(plain.size());
                plain.add(tile(be, handler, face, i, -1, source));
            }

            views.add(new View(face, handler, mine));
        }

        var all = new ArrayList<>(numbered.values());
        all.sort(Comparator.comparingInt(SlotView.Tile::slot));
        all.addAll(plain);
        return all;
    }

    private static SlotView.Tile also(SlotView.Tile tile, Direction face, boolean sure) {
        var bit = 1 << face.get3DDataValue();
        return new SlotView.Tile(tile.slot(), tile.size(), tile.face(), tile.sides() | bit, sure ? tile.sure() | bit : tile.sure(), tile.role(), tile.usable(), tile.stack());
    }

    private static SlotView.Tile tile(@Nullable BlockEntity be, IItemHandler handler, Direction face, int index, int number, boolean source) {
        var role = BlockSlots.role(be, number);
        var stack = handler.getStackInSlot(index);
        // Drawers say a million. The packet takes what a stack may be at most; here it is only to be seen.
        var shown = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(Math.min(stack.getCount(), 99));
        return new SlotView.Tile(number >= 0 ? number : index, number >= 0 ? 0 : handler.getSlots(), face, 1 << face.get3DDataValue(), 1 << face.get3DDataValue(), role, source || !role.equals("out"), shown);
    }

    private SlotProbe() {
    }
}
