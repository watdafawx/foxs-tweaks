package dev.watdafawx.foxstweaks.dev;

import java.nio.file.*;
import java.util.*;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Dev-only headless check of the wire engine, {@code runWiresCheck}; {@link WireNetsCheck} then checks sharing and links, {@link WireHandCheck} the Wire Tool, {@link WireLevelsCheck} chemicals, Source and levels, {@link WireSignalsCheck} redstone. */
public final class WiresCheck {
    private final UUID owner = UUID.randomUUID();
    private final List<String> report = new ArrayList<>();
    private final BlockPos base = new BlockPos(1, 240, 1);
    private ServerLevel level;
    private WireStore store;
    private WireNet net;
    private WireGraph graph;
    private WireNetsCheck nets;
    private WireHandCheck hand;
    private WireLevelsCheck levels;
    private WireSignalsCheck signals;
    private WireSettingsCheck settings;
    private int ticks, a, b, c, d, network;
    private Wire last;

    private static final EnergyStorage battery = new EnergyStorage(500000, 0, 100000, 500000);
    private static final EnergyStorage receiver = new EnergyStorage(500000);

    public static void install() {
        ModList.get().getModContainerById("foxstweaks").orElseThrow().getEventBus()
                .addListener((RegisterCapabilitiesEvent event) -> {
                    event.registerBlock(Capabilities.EnergyStorage.BLOCK, (l, p, s, be, side) -> battery, Blocks.REDSTONE_BLOCK);
                    event.registerBlock(Capabilities.EnergyStorage.BLOCK, (l, p, s, be, side) -> receiver, Blocks.IRON_BLOCK);
                    WireLevelsCheck.register(event);
                });
        NeoForge.EVENT_BUS.addListener(new WiresCheck()::tick);
    }

    /** What a wire without an upgrade moves: fast, so that no step has to wait for it, or as it comes. */
    public static void rates(boolean fast) {
        var basic = ServerConfig.WIRE_TIERS.get(dev.watdafawx.foxstweaks.wires.Tier.BASIC);
        basic.ticks().set(fast ? 10 : basic.ticks().getDefault());
        basic.amounts().forEach((kind, amount) -> amount.set(!fast ? amount.getDefault() : kind == Kind.ITEM ? 64L : kind == Kind.ENERGY ? 100000L : 4000L));
    }

    private BlockPos pos(int i) {
        return base.east(i * 2);
    }

    private int node(BlockPos pos, Block block, boolean me) {
        var id = UUID.randomUUID();
        graph.addNode(new NodeRef(id, level.dimension().location(), pos, Direction.UP,
                BuiltInRegistries.BLOCK.getKey(block), me));
        return graph.boxOf(id).id();
    }

    private int place(int i, Block block) {
        level.setBlockAndUpdate(pos(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos(i), block.defaultBlockState());
        return node(pos(i), block, false);
    }

    private Container chest(int i) {
        return (Container) level.getBlockEntity(pos(i));
    }

    private void seed(int i, int count) {
        chest(i).setItem(0, new ItemStack(Items.OAK_LOG, count));
    }

    private int logs(int i) {
        return chest(i).countItem(Items.OAK_LOG);
    }

    private void route(int from, int to, List<String> filter, boolean deny, int keep, int priority,
            Split split, boolean enabled) {
        last = graph.addWire(from, to, Kind.ITEM);
        graph.updateWire(new Wire(last.id(), from, to, Kind.ITEM, filter, deny, keep, priority, split,
                enabled, Optional.empty(), Optional.empty()));
    }

    private void sided(int from, int to, String item, Direction side) {
        var wire = graph.addWire(from, to, Kind.ITEM, Optional.empty(), Optional.of(side));
        graph.updateWire(new Wire(wire.id(), from, to, Kind.ITEM, List.of(item), false, 0, 0, Split.PRIORITY, true, Optional.empty(), Optional.of(side)));
    }

    private void check(String name, boolean ok) {
        report.add((ok ? "PASS " : "FAIL ") + name);
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        try {
            if (nets != null && hand == null && nets.tick()) return;
            if (nets != null && hand == null) hand = new WireHandCheck(level, report);
            if (hand != null && levels == null && hand.tick()) return;
            if (hand != null && levels == null) levels = new WireLevelsCheck(level, report);
            if (levels != null && signals == null && levels.tick()) return;
            if (levels != null && signals == null) {
                // The load test leaves thousands of items: a tick takes seconds with them, and minutes when the next run loads this world.
                level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(-64, -64, -64, 80, 320, 80)).forEach(e -> e.discard());
                signals = new WireSignalsCheck(level, report);
            }
            if (signals != null && settings == null && signals.tick()) return;
            if (signals != null && settings == null) settings = new WireSettingsCheck(level, report);
            if (settings != null && settings.tick()) return;
            if (ticks++ == 0) {
                level = server.overworld();
                // All waits are counted in ticks, and nothing here needs real time.
                server.tickRateManager().setTickRate(100);
                rates(true);
                store = WireStore.get(server);
                level.setChunkForced(0, 0, true);
                level.getChunk(0, 0);
                if (ModList.get().isLoaded("ae2")) Network.setup(level, base.south(4));
            }
            if (nets == null && ticks % 30 != 1) return;
            int step = ticks / 30;
            if (nets == null) {
                if (step > 0) verify(step - 1);
                if (step < 20) setup(step);
                else {
                    store.delete(net);
                    nets = new WireNetsCheck(level, report);
                }
                return;
            }
        } catch (Throwable error) {
            error.printStackTrace();
            report.add("FAIL " + error);
        }
        if (net != null) store.delete(net);
        level.setChunkForced(0, 0, false);
        try {
            Files.write(Path.of("foxstweaks-wires-check.txt"), report);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            server.halt(false);
        }
    }

    private void setup(int step) {
        if (net != null) store.delete(net);
        net = store.create(owner, "Check", "Check");
        graph = net.graph;
        a = place(0, Blocks.CHEST);
        b = place(1, Blocks.CHEST);
        c = place(2, Blocks.CHEST);
        d = place(3, Blocks.CHEST);
        seed(0, 12);
        var log = List.of("minecraft:oak_log");
        if (step >= 13 && step <= 17) {
            if (!ModList.get().isLoaded("ae2")) throw new IllegalStateException("AE2 missing");
            network = node(base.south(4), Network.block(), true);
        }
        switch (step) {
            case 0 -> graph.addWire(a, b, Kind.ITEM);
            case 1, 2, 3 -> {
                chest(0).setItem(1, new ItemStack(Items.STONE, 5));
                route(a, b, step == 3 ? List.of("#minecraft:logs") : log, step == 2, 0, 0, Split.PRIORITY, true);
            }
            case 4 -> {
                seed(2, 6);
                route(graph.group(List.of(a, c), "source").id(), b, log, false, 8, 0, Split.PRIORITY, true);
            }
            case 5 -> {
                graph.addWire(a, b, Kind.ITEM);
                route(a, c, log, false, 0, 10, Split.PRIORITY, true);
            }
            case 6, 7 -> {
                if (step == 7) {
                    seed(0, 64);
                    chest(0).setItem(1, new ItemStack(Items.OAK_LOG, 64));
                }
                route(a, graph.group(List.of(b, c), "targets").id(), log, false, 0, 0,
                        step == 6 ? Split.EVEN : Split.ROUND_ROBIN, true);
            }
            case 8 -> {
                int furnace = place(4, Blocks.FURNACE);
                chest(4).setItem(0, new ItemStack(Items.DIRT, 4));
                chest(4).setItem(1, new ItemStack(Items.COAL, 3));
                chest(4).setItem(2, new ItemStack(Items.IRON_INGOT, 2));
                graph.addWire(furnace, b, Kind.ITEM);
            }
            case 9 -> {
                chest(0).setItem(0, new ItemStack(Items.RAW_IRON, 4));
                chest(0).setItem(1, new ItemStack(Items.COAL, 3));
                graph.addWire(a, place(4, Blocks.FURNACE), Kind.ITEM);
            }
            case 10 -> {
                int src = place(4, Blocks.WATER_CAULDRON);
                level.setBlockAndUpdate(pos(4), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
                graph.addWire(src, place(5, Blocks.CAULDRON), Kind.FLUID);
            }
            case 11 -> route(a, b, log, false, 0, 0, Split.PRIORITY, false);
            case 12 -> last = graph.addWire(a, node(base.east(100000), Blocks.CHEST, false), Kind.ITEM);
            case 13 -> graph.addWire(a, network, Kind.ITEM);
            case 14 -> last = graph.addWire(network, b, Kind.ITEM);
            case 15 -> route(network, b, log, false, 0, 0, Split.PRIORITY, true);
            case 16 -> {
                int src = place(4, Blocks.WATER_CAULDRON);
                level.setBlockAndUpdate(pos(4), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3));
                graph.addWire(src, network, Kind.FLUID);
            }
            case 17 -> {
                var w = graph.addWire(network, place(5, Blocks.CAULDRON), Kind.FLUID);
                graph.updateWire(new Wire(w.id(), w.from(), w.to(), Kind.FLUID, List.of("#minecraft:water"),
                        false, 0, 0, Split.PRIORITY, true, Optional.empty(), Optional.empty()));
            }
            case 18 -> graph.addWire(place(4, Blocks.REDSTONE_BLOCK), place(5, Blocks.IRON_BLOCK), Kind.ENERGY);
            case 19 -> {
                // Two item wires between the same two, each with its own filter and side of the furnace.
                chest(0).setItem(1, new ItemStack(Items.RAW_IRON, 4));
                chest(0).setItem(2, new ItemStack(Items.COAL, 4));
                int furnace = place(4, Blocks.FURNACE);
                sided(a, furnace, "minecraft:raw_iron", Direction.UP);
                sided(a, furnace, "minecraft:coal", Direction.NORTH);
                check("no third on the same sides", graph.addWire(a, furnace, Kind.ITEM, Optional.empty(), Optional.of(Direction.UP)) == null);
            }
        }
    }

    private void verify(int step) {
        int x = logs(0), y = logs(1), z = logs(2);
        var status = store.status(net.id);
        switch (step) {
            case 0 -> check("chest to chest", x == 0 && y == 12);
            case 1, 2, 3 -> check(List.of("allow", "deny", "tag").get(step - 1),
                    x + y == 12 && y == (step == 2 ? 0 : 12)
                    && chest(0).countItem(Items.STONE) == (step == 2 ? 0 : 5)
                    && chest(1).countItem(Items.STONE) == (step == 2 ? 5 : 0));
            case 4 -> check("keep across two chests", x + z == 8 && y == 10);
            case 5 -> check("priority", x + y == 0 && z == 12);
            case 6 -> check("even", x == 0 && y == 6 && z == 6);
            case 7 -> check("round robin", x == 0 && y == 64 && z == 64);
            case 8 -> check("furnace output only", chest(4).getItem(0).getCount() == 4
                    && chest(4).getItem(1).getCount() == 3 && chest(4).getItem(2).isEmpty()
                    && chest(1).countItem(Items.IRON_INGOT) == 2);
            case 9 -> check("furnace input and fuel", chest(0).isEmpty() && chest(4).countItem(Items.RAW_IRON) == 4
                    && chest(4).countItem(Items.COAL) == 2 && level.getBlockState(pos(4)).getValue(AbstractFurnaceBlock.LIT));
            case 10 -> check("cauldrons", level.getBlockState(pos(4)).is(Blocks.CAULDRON)
                    && level.getBlockState(pos(5)).is(Blocks.WATER_CAULDRON)
                    && level.getBlockState(pos(5)).getValue(LayeredCauldronBlock.LEVEL) == 3);
            case 11 -> check("disabled", status.get(last.id()) == Status.OFF && x == 12 && y == 0);
            case 12 -> check("unloaded", status.get(last.id()) == Status.UNLOADED && x == 12 && !level.hasChunkAt(base.east(100000)));
            case 13 -> check("ME insert", x == 0 && Network.count(level, base.south(4)) == 12);
            case 14 -> check("ME empty filter", y == 0 && status.get(last.id()) == Status.NOTHING_TO_MOVE
                    && Network.count(level, base.south(4)) == 12);
            case 16 -> check("ME fluid insert", level.getBlockState(pos(4)).is(Blocks.CAULDRON));
            case 17 -> check("ME fluid extract by tag", level.getBlockState(pos(5)).is(Blocks.WATER_CAULDRON)
                    && level.getBlockState(pos(5)).getValue(LayeredCauldronBlock.LEVEL) == 3);
            case 19 -> check("a filter for each side", chest(4).getItem(0).is(Items.RAW_IRON) && chest(4).getItem(1).is(Items.COAL)
                    && logs(4) == 0 && x == 12);
            case 18 -> check("energy every tick", battery.getEnergyStored() == 0 && receiver.getEnergyStored() == 500000);
            case 15 -> check("ME extract", y == 12 && Network.count(level, base.south(4)) == 0);
        }
    }

    private static final class Network {
        static Block block() {
            return appeng.core.definitions.AEBlocks.INTERFACE.block();
        }

        static void setup(ServerLevel level, BlockPos pos) {
            for (int i = 0; i < 3; i++) level.setBlockAndUpdate(pos.east(i), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(pos, block().defaultBlockState());
            level.setBlockAndUpdate(pos.east(), appeng.core.definitions.AEBlocks.DRIVE.block().defaultBlockState());
            level.setBlockAndUpdate(pos.east(2), appeng.core.definitions.AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
            var drive = (appeng.blockentity.storage.DriveBlockEntity) level.getBlockEntity(pos.east());
            drive.getInternalInventory().addItems(appeng.core.definitions.AEItems.ITEM_CELL_64K.stack());
            drive.getInternalInventory().addItems(appeng.core.definitions.AEItems.FLUID_CELL_64K.stack());
        }

        static long count(ServerLevel level, BlockPos pos) {
            var be = (appeng.blockentity.misc.InterfaceBlockEntity) level.getBlockEntity(pos);
            return be.getMainNode().getGrid().getStorageService().getCachedInventory()
                    .get(appeng.api.stacks.AEItemKey.of(Items.OAK_LOG));
        }
    }
}
