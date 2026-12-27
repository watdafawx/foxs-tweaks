package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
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
 * graph recording, NBT persistence, block swap refresh, block break/missing drop, sneak-use wire tool removal
 * (owner/op check), {@code /kill} cleanup, and unload preservation. Report: {@code foxstweaks-wire-nodes-check.txt}.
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
        var graph = store.graph(owner.getUUID());

        // The world is kept between runs: nodes left by the last one would block placement.
        level.getEntitiesOfClass(WireNodeEntity.class, new net.minecraft.world.phys.AABB(0, 60, 0, 16, 80, 16)).forEach(n -> n.discard());

        BlockPos stonePos = new BlockPos(4, 70, 4);
        BlockPos chestPos = new BlockPos(6, 70, 4);
        BlockPos barrelPos = new BlockPos(8, 70, 4);
        BlockPos killPos = new BlockPos(10, 70, 4);
        BlockPos unloadPos = new BlockPos(12, 70, 4);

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
                        && owner.getUUID().equals(chestNode.ownerUuid()));

        // 4. Second placement on same block rejected
        var dupRes = stoneStack.useOn(hit(level, owner, chestPos, Direction.UP));
        check(out, "duplicate placement on same block rejected",
                dupRes == InteractionResult.FAIL && stoneStack.getCount() == 3 && graph.nodes().size() == 1);

        // 5. NBT persistence round-trip
        var nbt = new CompoundTag();
        chestNode.saveWithoutId(nbt);
        var reloaded = WireNodes.WIRE_NODE_ENTITY.get().create(level);
        reloaded.load(nbt);
        check(out, "entity NBT preserves pos, owner, face",
                reloaded.attachedPos().equals(chestPos)
                        && owner.getUUID().equals(reloaded.ownerUuid())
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

        // 8. Sneak-use of wire tool: non-owner denied, owner removes node and receives item
        var placeBarrel = WireNodePlacement.place(level, barrelPos, Direction.UP, owner.getUUID());
        var barrelNode = WireNodePlacement.findAt(level, barrelPos);
        check(out, "barrel node placed for tool test",
                placeBarrel == WireNodePlacement.Result.OK && barrelNode != null);

        var toolOther = new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());
        other.setItemInHand(InteractionHand.MAIN_HAND, toolOther);
        other.setShiftKeyDown(true);
        var denyRes = toolOther.useOn(hit(level, other, barrelPos, Direction.UP));
        check(out, "non-owner sneak-use with wire tool denied",
                denyRes == InteractionResult.FAIL && barrelNode.isAlive()
                        && graph.nodes().containsKey(barrelNode.getUUID()));

        owner.getInventory().clearContent();
        var toolOwner = new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());
        owner.setItemInHand(InteractionHand.MAIN_HAND, toolOwner);
        owner.setShiftKeyDown(true);
        var remRes = toolOwner.useOn(hit(level, owner, barrelPos, Direction.UP));
        boolean ownerGotNode = owner.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 1;
        check(out, "owner sneak-use with wire tool removes node and returns item",
                remRes == InteractionResult.CONSUME && barrelNode.isRemoved()
                        && !graph.nodes().containsKey(barrelNode.getUUID()) && ownerGotNode);

        // 9. /kill removes from graph (no stale entry)
        WireNodePlacement.place(level, killPos, Direction.UP, owner.getUUID());
        var killNode = WireNodePlacement.findAt(level, killPos);
        killNode.kill();
        check(out, "/kill removes node from graph",
                killNode.isRemoved() && !graph.nodes().containsKey(killNode.getUUID()));

        // 10. Unload removal reason does NOT remove from graph
        WireNodePlacement.place(level, unloadPos, Direction.UP, owner.getUUID());
        var unloadNode = WireNodePlacement.findAt(level, unloadPos);
        unloadNode.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        check(out, "chunk unload keeps node in graph",
                graph.nodes().containsKey(unloadNode.getUUID()));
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
