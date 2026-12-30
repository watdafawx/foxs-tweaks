package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.buuz135.soulplied_energistics.applied.SoulKey;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only headless check of soul wires; {@code build.bat runWireSoulsCheck}. run-wires-souls/mods: Industrial Foregoing, Titanium, Industrial
 * Foregoing Souls, AE2, GuideME, Soulplied Energistics, AppliedSoul. Writes {@code foxstweaks-wire-souls-check.txt} and stops.
 */
public final class WireSoulsCheck {
    private record Step(int ticks, Runnable action) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final CheckReport report = new CheckReport("Wire souls check");
    private int next, wait = 60;
    private ServerLevel level;
    private WireStore store;
    private WireNet net;
    private MeWorkshop me;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(new WireSoulsCheck()::tick);
    }

    private void tick(ServerTickEvent.Post event) {
        if (level == null) {
            level = event.getServer().overworld();
            store = WireStore.get(event.getServer());
            script();
        }

        if (next > steps.size() || wait-- > 0)
            return;

        if (next == steps.size()) {
            next++;
            report.write(java.nio.file.Path.of("foxstweaks-wire-souls-check.txt"));
            event.getServer().halt(false);
            return;
        }

        var step = steps.get(next++);
        wait = step.ticks - 1;

        try {
            step.action.run();
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Wire souls check, step {}", next - 1, t);
            report.check("step " + (next - 1), false, t.toString());
        }
    }

    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action));
    }

    private void check(String name, boolean ok, Object detail) {
        report.check(name, ok, String.valueOf(detail));
    }

    // ---- the world

    private static BlockPos at(int x, int z) {
        return new BlockPos(1 + x * 3, 232, 1 + z * 3);
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private void set(BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, state);
    }

    private int box(BlockPos pos, boolean storage) {
        var id = UUID.randomUUID();
        net.graph.addNode(new NodeRef(id, level.dimension().location(), pos, Direction.UP, BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()), storage));
        return net.graph.boxOf(id).id();
    }

    private Wire wire(int from, int to, int boost) {
        var wire = net.graph.addWire(from, to, Kind.SOUL);
        net.graph.updateWire(wire.withBoost(boost));
        return wire;
    }

    private Status status(Wire wire) {
        return store.status(net.id).get(wire.id());
    }

    private BlockPos base(int x, int z, int souls) {
        var pos = at(x, z);
        set(pos, block("industrialforegoingsouls:soul_laser_base").defaultBlockState());
        souls(pos, souls);
        return pos;
    }

    private void souls(BlockPos base, int amount) {
        try {
            var entity = level.getBlockEntity(base);
            var field = entity.getClass().getDeclaredField("soulAmount");
            field.setAccessible(true);
            field.setInt(entity, amount);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private int souls(BlockPos base) {
        try {
            var entity = level.getBlockEntity(base);
            return (int) entity.getClass().getMethod("getSoulAmount").invoke(entity);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A furnace with enough to smelt for the whole check. */
    private BlockPos furnace(int x, int z) {
        var pos = at(x, z);
        set(pos, Blocks.FURNACE.defaultBlockState());
        var furnace = (FurnaceBlockEntity) level.getBlockEntity(pos);
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 64));
        furnace.setItem(1, new ItemStack(Items.COAL, 64));
        return pos;
    }

    private int smelted(BlockPos pos) {
        return ((FurnaceBlockEntity) level.getBlockEntity(pos)).getItem(2).getCount();
    }

    private void surge(BlockPos target, Direction side) {
        var state = block("industrialforegoingsouls:soul_surge").defaultBlockState();

        for (var property : state.getProperties())
            if (property instanceof DirectionProperty facing)
                state = state.setValue(facing, side);

        set(target.relative(side), state);
    }

    private void fresh() {
        if (net != null)
            store.delete(net);

        for (var pos : BlockPos.betweenClosed(-1, 231, -1, 17, 235, 17))
            level.setBlock(pos, pos.getY() == 231 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2 | 16);

        net = store.create(UUID.randomUUID(), "Anna", "Souls");
    }

    // ---- the script

    private void script() {
        speeds();
        limits();
        nothing();
        crops();
        ae2();
        step(1, () -> {
            fresh();
            store.delete(net);
        });
    }

    private void speeds() {
        var base = new BlockPos[1];
        var fast = new BlockPos[1];
        var slow = new BlockPos[1];
        var wire = new Wire[1];
        step(2, () -> {
            fresh();
            base[0] = base(0, 0, 100);
            fast[0] = furnace(1, 0);
            slow[0] = furnace(2, 0);
            wire[0] = wire(box(base[0], false), box(fast[0], false), 3);
        });
        step(58, () -> check("3 surges cost 3 souls at once", souls(base[0]) == 97, souls(base[0])));
        step(1, () -> {
            check("it says it is working", status(wire[0]) == Status.MOVING, status(wire[0]));
            // 60 ticks at 13 times the speed are some 780: three or four items, and none without.
            check("the furnace is much faster", smelted(fast[0]) >= 3 && smelted(slow[0]) == 0, smelted(fast[0]) + " and " + smelted(slow[0]));
            net.graph.updateWire(net.graph.wires().get(wire[0].id()).withBoost(6));
        });
        step(2, () -> check("raising it charges the difference only", souls(base[0]) == 94, souls(base[0])));
        step(100, () -> net.graph.updateWire(net.graph.wires().get(wire[0].id()).withBoost(2)));
        step(2, () -> {
            check("lowering it costs nothing", souls(base[0]) == 94, souls(base[0]));
            net.graph.updateWire(net.graph.wires().get(wire[0].id()).switchedOff());
        });
        step(100, () -> {
            var off = net.graph.wires().get(wire[0].id());
            check("switched off it says so", status(wire[0]) == Status.OFF, status(wire[0]));
            net.graph.updateWire(new Wire(off.id(), off.from(), off.to(), off.kind(), off.filter(), false, 0, 0, off.split(), true, off.fromSide(), off.toSide()).withBoost(6));
        });
        step(170, () -> check("switching on again within the 15 seconds costs nothing", souls(base[0]) == 94, souls(base[0])));
        // It had run some 165 of the 300 ticks when it was switched off, so 135 were left then.
        step(1, () -> check("after 15 seconds it pays again", souls(base[0]) == 88, souls(base[0])));
    }

    private void limits() {
        var base = new BlockPos[2];
        var furnace = new BlockPos[1];
        step(2, () -> {
            fresh();
            base[0] = base(0, 0, 100);
            base[1] = base(0, 2, 100);
            furnace[0] = furnace(1, 1);
            var to = box(furnace[0], false);
            wire(box(base[0], false), to, 4);
            wire(box(base[1], false), to, 4);
        });
        step(5, () -> check("two wires to one block are 6 surges together", 200 - souls(base[0]) - souls(base[1]) == 6, souls(base[0]) + " " + souls(base[1])));
        step(2, () -> {
            fresh();
            base[0] = base(0, 0, 100);
            furnace[0] = furnace(2, 2);
            surge(furnace[0], Direction.WEST);
            surge(furnace[0], Direction.UP);
        });
        step(5, () -> wire(box(base[0], false), box(furnace[0], false), 6));
        step(5, () -> check("surges beside the block count too", souls(base[0]) == 96, souls(base[0])));
    }

    private void nothing() {
        var base = new BlockPos[1];
        var furnace = new BlockPos[1];
        var wires = new Wire[2];
        step(2, () -> {
            fresh();
            base[0] = base(0, 0, 0);
            furnace[0] = furnace(1, 0);
            wires[0] = wire(box(base[0], false), box(furnace[0], false), 6);
        });
        step(60, () -> {
            check("without souls it says so", status(wires[0]) == Status.NOTHING_TO_MOVE, status(wires[0]));
            check("and nothing is faster", smelted(furnace[0]) == 0, smelted(furnace[0]));
            souls(base[0], 4);
        });
        step(5, () -> {
            check("four souls of six work as four surges", souls(base[0]) == 0 && status(wires[0]) == Status.MOVING, souls(base[0]) + " " + status(wires[0]));
            souls(base[0], 50);
            var stone = at(3, 0);
            set(stone, Blocks.STONE.defaultBlockState());
            wires[1] = wire(box(base[0], false), box(stone, false), 2);
        });
        step(5, () -> {
            check("a block that does nothing is not paid for", status(wires[1]) == Status.FULL, status(wires[1]));
            // The furnace wire tops itself up from 4 to 6.
            check("only the furnace took souls", souls(base[0]) == 48, souls(base[0]));
        });
    }

    private void crops() {
        var base = new BlockPos[1];
        var crop = at(2, 0).above();
        step(2, () -> {
            fresh();
            base[0] = base(0, 0, 100);
            set(crop.below(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
            set(crop.above(2), Blocks.GLOWSTONE.defaultBlockState());
            set(crop, Blocks.WHEAT.defaultBlockState());
            wire(box(base[0], false), box(crop, false), 6);
        });
        step(400, () -> {
        });
        step(1, () -> {
            var state = level.getBlockState(crop);
            check("a crop gets random ticks", state.getBlock() instanceof CropBlock c && c.getAge(state) >= 4, state);
        });
    }

    private void ae2() {
        var furnace = new BlockPos[2];
        var wires = new Wire[2];
        var source = IActionSource.empty();
        step(100, () -> {
            fresh();
            me = new MeWorkshop(level, at(1, 3));
            me.build();
            ((DriveBlockEntity) level.getBlockEntity(me.face.east())).getInternalInventory()
                    .addItems(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("appliedsoul:soul_storage_cell_64k"))));
        });
        step(2, () -> {
            var grid = ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getGrid();
            var in = grid.getStorageService().getInventory().insert(SoulKey.INSTANCE, 100, Actionable.MODULATE, source);
            check("ME holds souls", in == 100, in);
            furnace[0] = furnace(3, 0);
            wires[0] = wire(box(me.face, true), box(furnace[0], false), 5);
        });
        step(5, () -> {
            var left = stored();
            check("from ME storage", left == 95 && status(wires[0]) == Status.MOVING, left + " " + status(wires[0]));
            net.graph.removeWire(wires[0].id());
            ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getConfig().setStack(0, new GenericStack(SoulKey.INSTANCE, 20));
        });
        step(60, () -> {
        });
        step(2, () -> {
            furnace[1] = furnace(3, 2);
            wires[1] = wire(box(me.face, false), box(furnace[1], false), 2);
        });
        step(5, () -> {
            var held = ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getInterfaceLogic().getStorage().getAmount(0);
            check("from what an interface stocks", status(wires[1]) == Status.MOVING && held + stored() == 93, held + " in it, " + stored() + " stored, " + status(wires[1]));
        });
    }

    private long stored() {
        var grid = ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getGrid();
        return grid.getStorageService().getInventory().extract(SoulKey.INSTANCE, Long.MAX_VALUE, Actionable.SIMULATE, IActionSource.empty());
    }

    private WireSoulsCheck() {
    }
}
