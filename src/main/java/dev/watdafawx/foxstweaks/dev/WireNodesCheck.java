package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Upgrade;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only headless check of wire nodes ({@code -Dfoxstweaks.wireNodesCheck=true}, {@code runWireNodesCheck},
 * game dir {@code run-wire-nodes/}, no other mods). Verifies capability validation, one-node-per-block,
 * graph recording, NBT persistence, block swap refresh, block break/missing drop, left-click wire tool removal
 * (member check), claims, locked chests, {@code /kill} cleanup, and unload preservation. Report: {@code foxstweaks-wire-nodes-check.txt}.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class WireNodesCheck {
    private WireNodesCheck() {
    }

    private static int waited;
    private static boolean done;

    // Entities added to a chunk before it can hold them are invisible to lookups, so wait for it.
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (done || FMLEnvironment.production || !Boolean.getBoolean("foxstweaks.wireNodesCheck"))
            return;

        var level = event.getServer().getLevel(Level.OVERWORLD);
        level.setChunkForced(0, 0, true);

        if (++waited < 1200 && !level.isPositionEntityTicking(BlockPos.ZERO))
            return;

        done = true;

        var out = new ArrayList<String>();

        try {
            run(event.getServer().getLevel(Level.OVERWORLD), out);
        } catch (Throwable t) {
            out.add("FAIL exception " + t);
            t.printStackTrace();
        }

        out.add(out.stream().anyMatch(l -> l.startsWith("FAIL")) ? "done: FAILURES" : "done: ALL PASS");

        try {
            Files.write(Path.of("foxstweaks-wire-nodes-check.txt"), out);
        } catch (Exception ignored) {
        }

        event.getServer().halt(false);
    }

    private static void run(ServerLevel level, List<String> out) {
        level.setChunkForced(0, 0, true);
        level.getChunk(0, 0);

        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WireOwner"));
        var other = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "WireOther"));
        var store = WireStore.get(level.getServer());
        // Networks too.
        List.copyOf(store.nets()).forEach(store::delete);
        var net = store.current(owner);
        var graph = net.graph;

        // The world is kept between runs: nodes left by the last one would block placement.
        level.getEntitiesOfClass(WireNodeEntity.class, new net.minecraft.world.phys.AABB(0, 60, 0, 16, 80, 16)).forEach(n -> n.discard());

        BlockPos stonePos = new BlockPos(4, 70, 4);
        BlockPos chestPos = new BlockPos(6, 70, 4);
        BlockPos barrelPos = new BlockPos(8, 70, 4);
        BlockPos killPos = new BlockPos(10, 70, 4);
        BlockPos unloadPos = new BlockPos(12, 70, 4);

        BlockPos lockPos = new BlockPos(4, 70, 8);
        BlockPos claimPos = new BlockPos(6, 70, 8);
        level.setBlockAndUpdate(claimPos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(stonePos, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(barrelPos, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(killPos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(unloadPos, Blocks.CHEST.defaultBlockState());

        // 1. AE2 interface detection (string comparison, no AE2 dependency)
        check(out, "ae2:interface detected as storageNetwork",
                WireNodePlacement.isAe2Interface(ResourceLocation.fromNamespaceAndPath("ae2", "interface"))
                        && !WireNodePlacement.isAe2Interface(ResourceLocation.withDefaultNamespace("chest")));

        // 2. Stone rejected (no capability)
        var stoneStack = new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 4);
        owner.setItemInHand(InteractionHand.MAIN_HAND, stoneStack);
        var stoneRes = stoneStack.useOn(hit(level, owner, stonePos, Direction.UP));
        check(out, "stone placement rejected",
                stoneRes == InteractionResult.FAIL && stoneStack.getCount() == 4
                        && WireNodePlacement.findAt(level, stonePos) == null && graph.nodes().isEmpty());

        // 3. Chest placement succeeds, consumes 1 item, records NodeRef
        var chestRes = stoneStack.useOn(hit(level, owner, chestPos, Direction.NORTH));
        var chestNode = WireNodePlacement.findAt(level, chestPos);
        var chestRef = chestNode != null ? graph.nodes().get(chestNode.getUUID()) : null;
        check(out, "chest placement creates entity and NodeRef",
                chestRes == InteractionResult.CONSUME && stoneStack.getCount() == 3
                        && chestNode != null && chestRef != null
                        && chestRef.pos().equals(chestPos)
                        && chestRef.face() == Direction.NORTH
                        && chestRef.block().equals(ResourceLocation.withDefaultNamespace("chest"))
                        && !chestRef.storageNetwork()
                        && net.id.equals(chestNode.network()));

        // 4. Second placement on same block rejected
        var dupRes = stoneStack.useOn(hit(level, owner, chestPos, Direction.UP));
        check(out, "duplicate placement on same block rejected",
                dupRes == InteractionResult.FAIL && stoneStack.getCount() == 3 && graph.nodes().size() == 1);

        // 5. NBT persistence round-trip
        var nbt = new CompoundTag();
        chestNode.saveWithoutId(nbt);
        var reloaded = WireNodes.WIRE_NODE_ENTITY.get().create(level);
        reloaded.load(nbt);
        check(out, "entity NBT preserves pos, network, face",
                reloaded.attachedPos().equals(chestPos)
                        && net.id.equals(reloaded.network())
                        && reloaded.face() == Direction.NORTH);

        // 6. Block changed to another capability block refreshes NodeRef.block after 20 ticks
        level.setBlockAndUpdate(chestPos, Blocks.BARREL.defaultBlockState());
        tickEntity(chestNode, 20);
        var refreshed = graph.nodes().get(chestNode.getUUID());
        check(out, "block swap refreshes NodeRef.block without removing node",
                chestNode.isAlive() && refreshed != null
                        && refreshed.block().equals(ResourceLocation.withDefaultNamespace("barrel")));

        // 7. Block removed -> 20-tick check removes node from graph and drops item
        clearDrops(level, chestPos);
        level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
        tickEntity(chestNode, 20);
        check(out, "missing block removes node from graph and drops item",
                chestNode.isRemoved() && !graph.nodes().containsKey(chestNode.getUUID())
                        && hasDroppedWireNode(level, chestPos));

        // 8. Left click with the wire tool: non-owner denied, owner removes node and receives item
        var placeBarrel = WireNodePlacement.place(level, barrelPos, Direction.UP, net);
        var barrelNode = WireNodePlacement.findAt(level, barrelPos);
        check(out, "barrel node placed for tool test",
                placeBarrel == WireNodePlacement.Result.OK && barrelNode != null);

        var toolOther = new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());
        other.setItemInHand(InteractionHand.MAIN_HAND, toolOther);
        leftClick(other, barrelPos);
        check(out, "non-owner left click with wire tool denied",
                barrelNode.isAlive()
                        && graph.nodes().containsKey(barrelNode.getUUID()));

        owner.getInventory().clearContent();
        var toolOwner = new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());
        owner.setItemInHand(InteractionHand.MAIN_HAND, toolOwner);
        leftClick(owner, barrelPos);
        boolean ownerGotNode = owner.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 1;
        check(out, "owner left click with wire tool removes node, returns item, keeps block",
                level.getBlockState(barrelPos).is(Blocks.BARREL) && barrelNode.isRemoved()
                        && !graph.nodes().containsKey(barrelNode.getUUID()) && ownerGotNode);

        // 8b. Someone invited may take it off, gets the item, and new nodes join the network used last
        WireNodePlacement.place(level, barrelPos, Direction.UP, net);
        var shared = WireNodePlacement.findAt(level, barrelPos);
        check(out, "a stranger's client is not told of the node", !shared.broadcastToPlayer(other) && shared.broadcastToPlayer(owner));
        net.members.put(other.getUUID(), "WireOther");
        net.touch();
        check(out, "a member's is", shared.broadcastToPlayer(other));
        other.getInventory().clearContent();
        other.setItemInHand(InteractionHand.MAIN_HAND, toolOther);
        leftClick(other, barrelPos);
        check(out, "a member takes it off", shared.isRemoved()
                && other.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 1);
        store.use(other, net);
        var otherStack = new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 2);
        other.setItemInHand(InteractionHand.MAIN_HAND, otherStack);
        check(out, "a member's new node joins the shared network", otherStack.useOn(hit(level, other, barrelPos, Direction.UP)) == InteractionResult.CONSUME
                && net.id.equals(WireNodePlacement.findAt(level, barrelPos).network()));

        // 8c. Hidden frame, set in the chart, reaches the entity
        var hiddenNode = WireNodePlacement.findAt(level, barrelPos);
        store.apply(net, dev.watdafawx.foxstweaks.wires.WireEdit.hide(hiddenNode.getUUID(), true));
        tickEntity(hiddenNode, 5);
        check(out, "the hide switch reaches the node", hiddenNode.frameHidden());

        // 8d. A locked chest and a click a claim mod cancelled
        var lock = new CompoundTag();
        lock.putString("Lock", "secret");
        level.setBlockAndUpdate(lockPos, Blocks.CHEST.defaultBlockState());
        level.getBlockEntity(lockPos).loadWithComponents(lock, level.registryAccess());
        check(out, "no node on a locked chest", otherStack.useOn(hit(level, other, lockPos, Direction.UP)) == InteractionResult.FAIL && otherStack.getCount() == 1
                && WireNodePlacement.findAt(level, lockPos) == null);

        for (var claim : ClaimKind.values()) {
            denies = claim;
            other.gameMode.useItemOn(other, level, otherStack, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(claimPos), Direction.UP, claimPos, false));
            check(out, "no node where a claim forbids it: " + claim, WireNodePlacement.findAt(level, claimPos) == null && otherStack.getCount() == 1);
        }

        denies = null;
        other.gameMode.useItemOn(other, level, otherStack, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(claimPos), Direction.UP, claimPos, false));
        check(out, "and one where nothing does", WireNodePlacement.findAt(level, claimPos) != null);

        // 9. /kill removes from graph (no stale entry)
        WireNodePlacement.place(level, killPos, Direction.UP, net);
        var killNode = WireNodePlacement.findAt(level, killPos);
        killNode.kill();
        check(out, "/kill removes node from graph",
                killNode.isRemoved() && !graph.nodes().containsKey(killNode.getUUID()));

        // 9b. Its network is deleted: the node comes off and drops, once
        var gone = store.create(owner.getUUID(), "WireOwner", "Gone");
        clearDrops(level, killPos);
        WireNodePlacement.place(level, killPos, Direction.UP, gone);
        var orphan = WireNodePlacement.findAt(level, killPos);
        store.delete(gone);
        tickEntity(orphan, 20);
        check(out, "a node whose network was deleted drops", orphan.isRemoved() && hasDroppedWireNode(level, killPos));

        absent(level, owner, out);

        // 10. Unload removal reason does NOT remove from graph
        WireNodePlacement.place(level, unloadPos, Direction.UP, net);
        var unloadNode = WireNodePlacement.findAt(level, unloadPos);
        unloadNode.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        check(out, "chunk unload keeps node in graph",
                graph.nodes().containsKey(unloadNode.getUUID()));
    }

    /** Mekanism and Ars Nouveau are not here: their kinds are never offered, and saved wires of them wait for their return. */
    private static void absent(ServerLevel level, net.minecraft.server.level.ServerPlayer owner, List<String> out) {
        check(out, "without Mekanism and Ars Nouveau there are three kinds and redstone", Kind.usable().equals(List.of(Kind.ITEM, Kind.FLUID, Kind.ENERGY, Kind.REDSTONE)));
        var store = WireStore.get(level.getServer());
        var net = store.create(owner.getUUID(), "WireOwner", "Absent");
        var ids = new java.util.ArrayList<Integer>();

        for (var x = 4; x <= 6; x += 2) {
            var id = UUID.randomUUID();
            net.graph.addNode(new dev.watdafawx.foxstweaks.wires.NodeRef(id, level.dimension().location(), new BlockPos(x, 74, 4), Direction.UP, ResourceLocation.withDefaultNamespace("chest"), false));
            ids.add(net.graph.boxOf(id).id());
        }

        net.graph.addWire(ids.get(0), ids.get(1), Kind.ITEM);

        for (var kind : List.of(Kind.CHEMICAL, Kind.SOURCE)) {
            var made = net.graph.addWire(ids.get(0), ids.get(1), kind);
            net.graph.upgrade(made.id(), Optional.of(new Upgrade(Tier.GOLD, Map.of("logisticsnetworks:gold_upgrade", 1))));
        }

        var ops = NbtOps.INSTANCE;
        var tag = WireNet.CODEC.encodeStart(ops, net).getOrThrow();
        var loaded = WireNet.CODEC.parse(ops, tag).getOrThrow();
        check(out, "saved wires of absent mods load and save as they were", loaded.graph.wires().equals(net.graph.wires()) && WireNet.CODEC.encodeStart(ops, loaded).getOrThrow().equals(tag));
        var chemical = net.graph.wires().values().stream().filter(w -> w.kind() == Kind.CHEMICAL).findFirst().orElseThrow();

        for (var edit : List.of(WireEdit.disconnect(chemical.id()), WireEdit.upgrade(chemical.id(), Tier.BASIC), WireEdit.update(chemical.switchedOff()),
                WireEdit.connect(ids.get(1), ids.get(0), Kind.CHEMICAL)))
            WireManage.edit(owner, net, edit);

        check(out, "nothing a player sends touches them", net.graph.wires().size() == 3 && net.graph.wires().get(chemical.id()).equals(chemical));
        check(out, "and no chart shows them", net.graph.copy().wires().size() == 1);
        store.delete(net);
        check(out, "an upgrade whose mod is gone comes back as ours", new Upgrade(Tier.GOLD, Map.of("logisticsnetworks:gold_upgrade", 1)).refund().getFirst().is(Tier.GOLD.icon().getItem()));
    }

    /** How a claim mod may say no. */
    private enum ClaimKind {
        CANCELS, DENIES_BLOCK
    }

    private static ClaimKind denies;

    @SubscribeEvent
    public static void onUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (denies == ClaimKind.CANCELS)
            event.setCanceled(true);
        else if (denies == ClaimKind.DENIES_BLOCK)
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
    }

    /** Through the game's own handler, from beside the block. */
    private static void leftClick(net.minecraft.server.level.ServerPlayer player, BlockPos pos) {
        player.setPos(Vec3.atCenterOf(pos).add(0, 1, 0));
        player.gameMode.handleBlockBreakAction(pos, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, 320, 0);
    }

    private static UseOnContext hit(ServerLevel level, net.minecraft.world.entity.player.Player player,
            BlockPos pos, Direction face) {
        var bhr = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        return new UseOnContext(level, player, InteractionHand.MAIN_HAND, player.getMainHandItem(), bhr);
    }

    private static void tickEntity(WireNodeEntity entity, int ticks) {
        for (int i = 0; i < ticks && entity.isAlive(); i++) {
            entity.tickCount++;
            entity.tick();
        }
    }

    private static void clearDrops(ServerLevel level, BlockPos pos) {
        for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0)))
            item.discard();
    }

    private static boolean hasDroppedWireNode(ServerLevel level, BlockPos pos) {
        for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0))) {
            if (item.getItem().is(WireNodes.WIRE_NODE_ITEM.get()))
                return true;
        }
        return false;
    }

    private static void check(List<String> out, String name, boolean ok) {
        out.add((ok ? "PASS " : "FAIL ") + name);
    }
}
