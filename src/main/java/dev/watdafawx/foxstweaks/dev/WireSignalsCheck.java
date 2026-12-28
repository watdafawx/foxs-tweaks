package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.engine.WireSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

/** The part of {@link WiresCheck} about redstone wires: what they read and give, that nothing stays lit without a source, and what happens to it when wires, nodes, networks and chunks go. */
final class WireSignalsCheck {
    private record Step(int ticks, Runnable action, BooleanSupplier until, String name) {
    }

    private static final int FAR = 40;

    private final List<Step> steps = new ArrayList<>();
    private final Map<BlockPos, Integer> boxes = new HashMap<>();
    private final List<String> report;
    private final ServerLevel level;
    private final WireStore store;
    private int next, wait;
    private WireNet net;
    private Wire first, second;

    WireSignalsCheck(ServerLevel level, List<String> report) {
        this.level = level;
        this.report = report;
        store = WireStore.get(level.getServer());
        script();
    }

    /** One tick. False when all is done. */
    boolean tick() {
        if (wait-- > 0)
            return true;

        while (next < steps.size()) {
            var step = steps.get(next);

            try {
                if (step.until != null && !step.until.getAsBoolean()) {
                    if (wait > -step.ticks)
                        return true;

                    check(step.name, false, "not within " + step.ticks + " ticks");
                } else if (step.until != null) {
                    check(step.name, true, "");
                }

                if (step.action != null)
                    step.action.run();
            } catch (Throwable t) {
                t.printStackTrace();
                report.add("FAIL redstone step " + next + ": " + t);
            }

            next++;
            wait = step.until == null ? step.ticks : 0;
            return true;
        }

        return false;
    }

    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action, null, null));
    }

    private void await(String name, int most, BooleanSupplier until) {
        steps.add(new Step(most, null, until, name));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + "redstone: " + name + (ok ? "" : " (" + detail + ")"));
    }

    // ---- the world

    /** Far enough apart that no signal gets from one to the next by itself. */
    private static BlockPos at(int x, int z) {
        return new BlockPos(1 + x * 3, 232, 1 + z * 3);
    }

    private void set(BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, state);
    }

    private BlockPos dust(int x, int z) {
        set(at(x, z), Blocks.REDSTONE_WIRE.defaultBlockState());
        return at(x, z);
    }

    private BlockPos lamp(int x, int z) {
        set(at(x, z), Blocks.REDSTONE_LAMP.defaultBlockState());
        return at(x, z);
    }

    private BlockPos lever(int x, int z, boolean on) {
        set(at(x, z), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.POWERED, on));
        return at(x, z);
    }

    private void leverOn(BlockPos pos) {
        set(pos, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.POWERED, true));
    }

    private void lever(BlockPos pos, boolean on) {
        level.setBlockAndUpdate(pos, level.getBlockState(pos).setValue(LeverBlock.POWERED, on));
    }

    private int power(BlockPos pos) {
        return level.getBlockState(pos).getValue(RedStoneWireBlock.POWER);
    }

    private boolean lit(BlockPos pos) {
        return level.getBlockState(pos).getValue(RedstoneLampBlock.LIT);
    }

    private int box(BlockPos pos) {
        return boxes.computeIfAbsent(pos, p -> {
            var id = UUID.randomUUID();
            net.graph.addNode(new NodeRef(id, level.dimension().location(), p, Direction.UP, BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()), false));
            return net.graph.boxOf(id).id();
        });
    }

    private Wire wire(BlockPos from, BlockPos to) {
        return net.graph.addWire(box(from), box(to), Kind.REDSTONE);
    }

    private void enable(Wire w, boolean on) {
        net.graph.updateWire(new Wire(w.id(), w.from(), w.to(), w.kind(), w.filter(), w.deny(), w.keep(), w.priority(), w.split(), on, w.fromSide(), w.toSide()));
    }

    private Status status(Wire wire) {
        return store.status(net.id).get(wire.id());
    }

    private void fresh() {
        if (net != null)
            store.delete(net);

        boxes.clear();

        for (var pos : BlockPos.betweenClosed(-1, 231, -1, 17, 234, 17))
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);

        net = store.create(UUID.randomUUID(), "Anna", "Redstone");
    }

    // ---- the script

    private void script() {
        strength();
        sources();
        loops();
        going();
        unloaded();
        dimensions();
        reload();
        step(1, () -> {
            fresh();
            store.delete(net);
        });
    }

    private void strength() {
        step(6, () -> {
            fresh();
            lever(0, 0, false);
            lamp(1, 0);
            dust(2, 0);
            set(at(3, 0), Blocks.HOPPER.defaultBlockState());
            first = wire(at(0, 0), at(1, 0));
            wire(at(0, 0), at(2, 0));
            wire(at(0, 0), at(3, 0));
        });
        step(3, () -> {
            check("a source that is off powers nothing", !lit(at(1, 0)) && power(at(2, 0)) == 0, power(at(2, 0)));
            check("and the wire says there is nothing", status(first) == Status.NOTHING_TO_MOVE, status(first));
            lever(at(0, 0), true);
        });
        step(8, () -> {
            check("a lever lights a lamp elsewhere", lit(at(1, 0)), level.getBlockState(at(1, 0)));
            check("one source feeds many, with its strength", power(at(2, 0)) == 15 && !level.getBlockState(at(3, 0)).getValue(HopperBlock.ENABLED), power(at(2, 0)));
            check("the wire runs", status(first) == Status.MOVING, status(first));
            check("a stone beside the target gets nothing through it", !level.hasNeighborSignal(at(1, 0).east(2)), "");
            lever(at(0, 0), false);
        });
        step(3, () -> {
            check("and off again", !lit(at(1, 0)) && power(at(2, 0)) == 0 && level.getBlockState(at(3, 0)).getValue(HopperBlock.ENABLED), power(at(2, 0)));

            // Along the ground it loses one a block: 15, 14, 13 where it is read.
            fresh();

            for (var i = 0; i < 3; i++)
                set(at(0, 0).east(i + 1), Blocks.REDSTONE_WIRE.defaultBlockState());

            set(at(0, 0), Blocks.REDSTONE_BLOCK.defaultBlockState());
            dust(3, 0);
            set(at(3, 0).east(), Blocks.REDSTONE_WIRE.defaultBlockState());
            first = wire(at(0, 0).east(3), at(3, 0));
        });
        step(3, () -> {
            check("the strength is that of the source", power(at(0, 0).east(3)) == 13 && power(at(3, 0)) == 13, power(at(0, 0).east(3)) + " " + power(at(3, 0)));
            check("from where it goes on along the ground", power(at(3, 0).east()) == 12, power(at(3, 0).east()));
            lever(0, 2, true);
            second = wire(at(0, 2), at(3, 0));
        });
        step(3, () -> {
            check("the strongest of several wins", power(at(3, 0)) == 15, power(at(3, 0)));
            net.graph.removeWire(second.id());
        });
        step(3, () -> {
            check("then the next one", power(at(3, 0)) == 13, power(at(3, 0)));
            // Every way the game may find it out by itself, without us telling it.
            level.updateNeighborsAt(at(3, 0), Blocks.STONE);
            level.neighborChanged(at(3, 0), Blocks.STONE, at(3, 0).above());
        });
        step(3, () -> check("which holds when something else next to it changes", power(at(3, 0)) == 13, power(at(3, 0))));
        step(3, () -> lamp(3, 0));
        step(1, () -> check("another block in its place is told too", lit(at(3, 0)), "dark"));
    }

    private void sources() {
        step(6, () -> {
            fresh();
            // A torch, a repeater that is on, one that is off, and a block that is powered itself.
            set(at(0, 0), Blocks.REDSTONE_TORCH.defaultBlockState());
            set(at(0, 1).west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            set(at(0, 1), Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, Direction.WEST));
            set(at(0, 2), Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, Direction.WEST));
            set(at(0, 3), Blocks.STONE.defaultBlockState());
            set(at(0, 3).west(), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.POWERED, true));

            for (var z = 0; z < 4; z++)
                wire(at(0, z), dust(3, z));

            level.neighborChanged(at(0, 1), Blocks.REDSTONE_BLOCK, at(0, 1).west());
        });
        step(3, () -> {
            check("a torch", power(at(3, 0)) == 15, power(at(3, 0)));
            check("a repeater", power(at(3, 1)) == 15, power(at(3, 1)) + " " + level.getBlockState(at(0, 1)));
            check("a repeater that is off", power(at(3, 2)) == 0, power(at(3, 2)));
            check("a block with a lever beside it", power(at(3, 3)) == 15, power(at(3, 3)));
        });
    }

    /** Wires that feed each other must not keep each other lit. */
    private void loops() {
        step(6, () -> {
            fresh();
            lever(0, 0, true);
            dust(1, 0);
            dust(2, 0);
            wire(at(0, 0), at(1, 0));
            wire(at(1, 0), at(2, 0));
            wire(at(2, 0), at(1, 0));
            lever(0, 1, true);
            lamp(1, 1);
            lamp(2, 1);
            lamp(3, 1);
            wire(at(0, 1), at(1, 1));
            wire(at(1, 1), at(2, 1));
            wire(at(2, 1), at(3, 1));
            wire(at(3, 1), at(1, 1));
        });
        step(3, () -> {
            check("a chain of wires hands it on", power(at(1, 0)) == 15 && power(at(2, 0)) == 15 && lit(at(1, 1)) && lit(at(2, 1)) && lit(at(3, 1)), power(at(2, 0)));
            lever(at(0, 0), false);
            lever(at(0, 1), false);
        });
        step(8, () -> {
        });
        step(1, () -> {
            check("two that feed each other go off with their source", power(at(1, 0)) == 0 && power(at(2, 0)) == 0, power(at(1, 0)) + " " + power(at(2, 0)));
            check("so does a ring of three", !lit(at(1, 1)) && !lit(at(2, 1)) && !lit(at(3, 1)), "lit");
        });
    }

    private void going() {
        step(6, () -> {
            fresh();
            lever(0, 0, true);
            lamp(1, 0);
            dust(2, 0);
            first = wire(at(0, 0), at(1, 0));
            second = wire(at(0, 0), at(2, 0));
        });
        step(8, () -> {
            check("(on)", lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            enable(first, false);
        });
        step(3, () -> {
            check("switched off: only that one", !lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            enable(first, true);
        });
        step(8, () -> {
            check("and on", lit(at(1, 0)), "");
            store.apply(net, WireEdit.disconnect(first.id()));
        });
        step(3, () -> {
            check("wire removed", !lit(at(1, 0)), "");
            first = wire(at(0, 0), at(1, 0));
        });
        step(8, () -> {
            check("(on)", lit(at(1, 0)), "");
            net.graph.removeNode(net.graph.boxes().get(box(at(0, 0))).nodes().getFirst());
        });
        step(8, () -> {
            check("node of the source removed", !lit(at(1, 0)) && power(at(2, 0)) == 0, "");
            boxes.remove(at(0, 0));
            wire(at(0, 0), at(1, 0));
            wire(at(0, 0), at(2, 0));
        });
        step(8, () -> {
            check("(on)", lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            net.graph.removeNode(net.graph.boxes().get(box(at(1, 0))).nodes().getFirst());
        });
        step(3, () -> {
            check("node of the target removed", !lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            store.delete(net);
        });
        step(3, () -> {
            check("network deleted", power(at(2, 0)) == 0, power(at(2, 0)));
            net = null;
        });
    }

    private void unloaded() {
        var there = new BlockPos(FAR * 16 + 8, 232, FAR * 16 + 8);
        step(6, () -> {
            fresh();
            level.setChunkForced(FAR, FAR, true);
            level.getChunk(FAR, FAR);
            set(there, Blocks.REDSTONE_LAMP.defaultBlockState());
            lever(0, 0, true);
            dust(2, 0);
            first = wire(at(0, 0), there);
        });
        await("a lamp far away", 200, () -> lit(there));
        // On both sides: reading and telling a block both ask the game for its chunk.
        step(3, () -> {
            leverOn(there.west(4));
            second = wire(there.west(4), at(2, 0));
        });
        step(3, () -> check("a source far away", power(at(2, 0)) == 15, power(at(2, 0))));
        step(1, () -> level.setChunkForced(FAR, FAR, false));
        await("(its chunk unloads)", 1200, () -> !level.hasChunk(FAR, FAR));
        step(3, () -> {
        });
        step(3, () -> {
            check("the wire says so, and loads nothing", status(first) == Status.UNLOADED && !level.hasChunk(FAR, FAR), status(first));
            lever(at(0, 0), false);
            net.graph.removeWire(first.id());
        });
        step(3, () -> {
            check("removed meanwhile: still loads nothing", !level.hasChunk(FAR, FAR), "");
            level.setChunkForced(FAR, FAR, true);
            level.getChunk(FAR, FAR);
        });
        // Until then the game lets no lamp there go off, whoever tells it to. It takes a while when a player has just left and hundreds of chunks go.
        await("(the entities of its chunk load)", 6000, () -> level.hasChunk(FAR, FAR) && level.areEntitiesLoaded(ChunkPos.asLong(FAR, FAR)));
        await("the lamp goes off once it is loaded again", 200, () -> !lit(there));
        step(1, () -> level.setChunkForced(FAR, FAR, false));
    }

    private void dimensions() {
        var there = new BlockPos(8, 200, 8);
        step(6, () -> {
            fresh();
            var nether = level.getServer().getLevel(Level.NETHER);
            nether.setChunkForced(0, 0, true);
            nether.getChunk(0, 0);
            nether.setBlockAndUpdate(there, Blocks.REDSTONE_LAMP.defaultBlockState());
            lever(0, 0, true);
            var id = UUID.randomUUID();
            net.graph.addNode(new NodeRef(id, Level.NETHER.location(), there, Direction.UP, BuiltInRegistries.BLOCK.getKey(Blocks.REDSTONE_LAMP), false));
            net.graph.addWire(box(at(0, 0)), net.graph.boxOf(id).id(), Kind.REDSTONE);
        });
        await("a lamp in another dimension", 200, () -> level.getServer().getLevel(Level.NETHER).getBlockState(there).getValue(RedstoneLampBlock.LIT));
        step(1, () -> {
            check("not one at the same place here", !level.hasNeighborSignal(there), "");
            lever(at(0, 0), false);
        });
        step(2, () -> {
        });
        step(1, () -> check("its power goes at once", !level.getServer().getLevel(Level.NETHER).hasNeighborSignal(there), ""));
        // The game runs the lamp's own delay only once the chunk's entities are read from disk.
        await("and off", 1000, () -> !level.getServer().getLevel(Level.NETHER).getBlockState(there).getValue(RedstoneLampBlock.LIT));
        step(1, () -> level.getServer().getLevel(Level.NETHER).setChunkForced(0, 0, false));
    }

    /** What was saved is read as after a restart, while the network is gone by then. */
    private void reload() {
        step(8, () -> {
            fresh();
            lever(0, 0, true);
            lamp(1, 0);
            dust(2, 0);
            wire(at(0, 0), at(1, 0));
            wire(at(0, 0), at(2, 0));
        });
        step(3, () -> {
            check("(on)", lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            restart(() -> {
            });
        });
        step(3, () -> {
            check("after a restart it is as it was", lit(at(1, 0)) && power(at(2, 0)) == 15, "");
            restart(() -> lever(at(0, 0), false));
        });
        step(8, () -> {
        });
        step(3, () -> {
            check("a source that went off meanwhile", !lit(at(1, 0)) && power(at(2, 0)) == 0, "");
            lever(at(0, 0), true);
        });
        step(8, () -> {
        });
        step(3, () -> {
            check("(on)", lit(at(1, 0)), "");
            restart(() -> store.delete(net));
            net = null;
        });
        step(8, () -> {
        });
        step(3, () -> check("no stale power after a restart without the wires", !lit(at(1, 0)) && power(at(2, 0)) == 0, lit(at(1, 0)) + " " + power(at(2, 0))));
    }

    private void restart(Runnable meanwhile) {
        try {
            var now = WireSignals.class.getDeclaredField("now");
            var plans = WireSignals.class.getDeclaredField("plans");
            var load = WireSignals.class.getDeclaredMethod("load", CompoundTag.class, HolderLookup.Provider.class);
            now.setAccessible(true);
            plans.setAccessible(true);
            load.setAccessible(true);
            var saved = ((WireSignals) now.get(null)).save(new CompoundTag(), level.registryAccess());
            check("its strengths are saved", saved.getAllKeys().size() == 1, saved);
            meanwhile.run();
            ((Map<?, ?>) plans.get(null)).clear();

            for (var name : List.of("spots", "links")) {
                var field = WireSignals.class.getDeclaredField(name);
                field.setAccessible(true);
                field.set(null, List.of());
            }

            now.set(null, load.invoke(null, saved, level.registryAccess()));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
