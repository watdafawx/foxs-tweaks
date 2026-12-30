package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Upgrade;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Dev-only: how long the wires take per tick in big setups, headless; {@code build.bat runWireBench}, see docs/agents/wires.md.
 * run-wires-bench/mods: AE2, GuideME, Mekanism. Writes {@code wire-bench.txt} and stops. It passes or fails nothing, but a setup in which
 * not enough moves (or anything does where nothing should) is marked DEAD, as its time says nothing.
 *
 * <p>"engine" is {@code WireEngine} alone, by listeners right before and after it; "alloc" is what it leaves for the garbage collector,
 * which hardly depends on what else the computer does.
 */
public final class WireBench {
    private static final int MEASURE = Integer.getInteger("foxstweaks.wireBench.ticks", 400);
    private static final String ONLY = System.getProperty("foxstweaks.wireBench.only", "");
    /** In chunks. */
    private static final int WIDE = 7, DEEP = 5;
    private static final Direction[] SIDES = Direction.values();
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();

    /** @param warm ticks until it runs evenly: slow machines first have to fill up */
    private record Scenario(String name, int warm, double atLeast, double atMost, Runnable setup) {
    }

    private static WireBench bench;

    private final List<String> lines = new ArrayList<>();
    private final List<Scenario> scenarios = new ArrayList<>();
    private final long[] engine = new long[MEASURE], whole = new long[MEASURE];
    private final List<BlockPos> placed = new ArrayList<>();
    private final List<WireNet> nets = new ArrayList<>();
    private ServerLevel level;
    private WireStore store;
    private WireNet net;
    private long tickStart, engineStart, engineEnd, allocStart, alloc, moved, started;
    private int scenario = -1, ticks, dead;
    private boolean over;
    /** Outside the clock, every tick: keeps sources full and empties what arrived. */
    private Runnable every;
    private Supplier<String> note = () -> "";
    private BooleanSupplier fair = () -> true;

    /** Right before and right after {@code WireEngine#init}, so that only the engine is between the two. */
    public static void before(IEventBus modBus) {
        modBus.addListener(WireBench::capabilities);
        bench = new WireBench();
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            bench.allocStart = THREADS.getCurrentThreadAllocatedBytes();
            bench.engineStart = System.nanoTime();
        });
    }

    public static void after() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            bench.engineEnd = System.nanoTime();

            if (bench.measures())
                bench.alloc += THREADS.getCurrentThreadAllocatedBytes() - bench.allocStart;
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (ServerTickEvent.Pre e) -> bench.tickStart = System.nanoTime());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, bench::tick);
    }

    /** Whether every chunk has its entities. */
    private boolean ready(long now) {
        if (now - started > 60_000_000_000L)
            throw new IllegalStateException("the chunks did not load in a minute");

        for (var x = 0; x < WIDE; x++)
            for (var z = 0; z < DEEP; z++)
                if (!level.isPositionEntityTicking(new BlockPos(x * 16, -60, z * 16)))
                    return false;

        return true;
    }

    private boolean measures() {
        return scenario >= 0 && ticks >= scenarios.get(scenario).warm && ticks < scenarios.get(scenario).warm + MEASURE;
    }

    private void tick(ServerTickEvent.Post event) {
        var now = System.nanoTime();

        if (level == null) {
            level = event.getServer().overworld();
            store = WireStore.get(event.getServer());
            script();

            // All at the start: a node can only be found where the chunk's entities are there.
            for (var x = 0; x < WIDE; x++)
                for (var z = 0; z < DEEP; z++)
                    level.setChunkForced(x, z, true);

            // As fast as it goes: what a tick costs is the same, and the bench is over sooner.
            event.getServer().tickRateManager().requestGameToSprint(Integer.MAX_VALUE);
            started = now;
        }

        if (over || scenario < 0 && !ready(now))
            return;

        if (measures()) {
            engine[ticks - scenarios.get(scenario).warm] = engineEnd - engineStart;
            whole[ticks - scenarios.get(scenario).warm] = now - tickStart;
        }

        try {
            if (scenario >= 0 && ticks == scenarios.get(scenario).warm)
                moved = 0;

            if (every != null)
                every.run();

            if (scenario < 0 || ++ticks == scenarios.get(scenario).warm + MEASURE) {
                if (scenario >= 0)
                    report();

                clear();

                if (++scenario == scenarios.size()) {
                    write(event);
                    return;
                }

                ticks = 0;
                alloc = 0;
                scenarios.get(scenario).setup.run();
            }
        } catch (Throwable t) {
            var name = scenarios.get(Math.max(0, scenario)).name;
            com.mojang.logging.LogUtils.getLogger().error("Wire bench: {}", name, t);
            lines.add("FAILED " + name + ": " + t);
            dead++;
            // The next one may still work.
            ticks = scenarios.get(Math.max(0, scenario)).warm + MEASURE - 1;
            every = null;
        }
    }

    private void write(ServerTickEvent.Post event) {
        lines.add(dead == 0 ? "every setup worked" : dead + " DEAD setups: their times say nothing");

        try {
            java.nio.file.Files.write(java.nio.file.Path.of("wire-bench.txt"), lines);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }

        event.getServer().halt(false);
        over = true;
    }

    private void report() {
        var s = scenarios.get(scenario);
        var rate = (double) moved / MEASURE;
        var works = rate >= s.atLeast && rate <= s.atMost && fair.getAsBoolean();
        var status = new java.util.EnumMap<Status, Integer>(Status.class);
        nets.forEach(n -> store.status(n.id).values().forEach(v -> status.merge(v, 1, Integer::sum)));
        works &= nets.isEmpty() == s.name.equals("nothing") && status.isEmpty() == nets.isEmpty();

        if (!works)
            dead++;

        lines.add(String.format(Locale.ROOT, "%-5s%-56s engine %s | alloc %8.1f KB | whole tick %s | moved/tick %10.2f | %s", works ? "" : "DEAD", s.name, stats(engine),
                alloc / 1024.0 / MEASURE, stats(whole), rate, status) + note.get());
    }

    /** The median is what to compare: the average has the ticks in which something else had the processor. */
    private static String stats(long[] values) {
        var sorted = values.clone();
        Arrays.sort(sorted);
        return String.format(Locale.ROOT, "med %7.3f avg %7.3f p99 %7.3f ms", sorted[sorted.length / 2] / 1e6, Arrays.stream(values).average().orElse(0) / 1e6,
                sorted[sorted.length * 99 / 100] / 1e6);
    }

    /** @param atLeast how much has to arrive per tick, or the setup is not what its name says; 0: nothing may */
    private void add(String name, int warm, double atLeast, Runnable setup) {
        if (name.matches(".*(" + ONLY + ").*"))
            scenarios.add(new Scenario(name, warm, atLeast, atLeast == 0 ? 0 : Double.MAX_VALUE, setup));
    }

    private void script() {
        var fast = Tier.NETHERITE;
        add("nothing", 200, 0, () -> { });

        for (var n : new int[] { 100, 500 })
            add("barrels: " + n + " busy wires, one item", 200, n * 1700, () -> barrels(n, 1, Load.BUSY));

        // More than a tick has room for: what the budget (wiresTickBudget) is for. Nobody may go short for good.
        add("barrels: 1500 busy wires, over the budget", 200, 400 * 1700, () -> barrels(1500, 1, Load.BUSY));
        add("barrels: 500 busy wires, 27 items", 200, 500 * 1700, () -> barrels(500, 1, Load.MIXED));
        add("barrels: 1500 wires, an item every 20 ticks", 200, 500 / 20.0 * 0.9, () -> barrels(500, 3, Load.TRICKLE));
        add("barrels: 3000 idle wires, sources empty", 200, 0, () -> barrels(1000, 3, Load.EMPTY));
        add("barrels: 3000 blocked wires, targets full", 200, 0, () -> barrels(1000, 3, Load.FULL));

        // What a chart costs while someone works on it: each edit makes a new plan of the whole network.
        add("barrels: 900 idle wires, an edit every 10 ticks", 200, 0, () -> barrels(300, 3, Load.EDITED));
        add("barrels: 300 busy wires that keep half", 200, 300 * 800, () -> barrels(300, 1, Load.KEEP));
        // What drawer walls and big storages look like: many slots, many items.
        add("big: 4 inventories of 2000 slots into others", 100, 4 * 5000, () -> big(4, 2000, true));
        add("big: 20 of 2000 slots, blocked", 200, 0, () -> big(20, 2000, false));

        // A line does 9 at a time in 20 ticks: at most 0.45 ingots a tick. A basic wire brings 16 every 20 ticks and fills one slot after the
        // other, so it takes long until all of them work.
        for (var n : new int[] { 10, 50, 150, 300 })
            for (var tier : new Tier[] { Tier.BASIC, fast })
                add("mekanism: " + n + " ore lines, " + tier.lower(), tier == Tier.BASIC ? 2500 : 400, n * 0.4, () -> mekanism(n, tier, false));

        add("mekanism: 300 ore lines, netherite, one side each", 400, 300 * 0.4, () -> mekanism(300, fast, true));

        for (var split : Split.values())
            add("mekanism: hall of 2 x 100 factories in boxes, " + split.name().toLowerCase(Locale.ROOT), 1000, 40, () -> hall(100, split));

        add("mekanism: 200 furnaces from ME and back, 600 types", 600, 200 * 0.3, () -> smelters(200, fast, 600));

        // With 4 cards an inscriber takes 21 ticks for one.
        for (var n : new int[] { 10, 50, 200 })
            for (var tier : new Tier[] { Tier.BASIC, fast })
                add("ae2: " + n + " inscribers from ME and back, " + tier.lower(), 400, n * 0.042, () -> inscribers(n, tier, 1));

        for (var types : new int[] { 600, 2000 }) {
            add("ae2: 400 inscribers, netherite, " + types + " types", 400, 400 * 0.042, () -> inscribers(400, fast, types));
            add("ae2: 100 busy wires by a tag, " + types + " types", 300, 100 * 1000, () -> byTag(100, types, true));
            add("ae2: 400 blocked wires by a tag, " + types + " types", 300, 0, () -> byTag(400, types, false));
        }

        add("power: 300 wires into factories", 200, 300 * 100, () -> power(300));
        add("fluid: 300 busy wires", 200, 300 * 1000, () -> fluids(300));
    }

    // ---- the world

    /** Every scenario stands in the same place: {@link #clear} takes the last one away, or its machines would go on working. */
    private static BlockPos spot(int x, int z) {
        return new BlockPos(x + 4, -60, z + 4);
    }

    private void clear() {
        every = null;
        note = () -> "";
        fair = () -> true;
        nets.forEach(store::delete);
        nets.clear();
        net = null;
        level.getEntitiesOfClass(WireNodeEntity.class, new AABB(-64, -64, -64, 512, 0, 512)).forEach(n -> n.discard());

        // Without its block entity a block drops nothing.
        for (var pos : placed.reversed()) {
            level.removeBlockEntity(pos);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }

        placed.clear();
        BIG.clear();
        level.getEntitiesOfClass(ItemEntity.class, new AABB(-64, -64, -64, 512, 0, 512)).forEach(n -> n.discard());
    }

    /** A network with room for so many more wires. A chart takes no more than 1000 of them, or nodes. */
    private void room(int wires, int nodes) {
        if (net == null || net.graph.wires().size() + wires > WireGraph.MAX_WIRES || net.graph.nodes().size() + nodes > WireGraph.MAX_NODES)
            nets.add(net = store.create(UUID.randomUUID(), "Bench", "Bench"));
    }

    private int node(BlockPos pos) {
        var result = WireNodePlacement.place(level, pos, Direction.UP, net);
        var found = WireNodePlacement.findAt(level, pos);

        if (found == null)
            throw new IllegalStateException("no node on " + level.getBlockState(pos) + " at " + pos + ": " + result + ", entities ticking "
                    + level.isPositionEntityTicking(pos));

        return net.graph.boxOf(found.getUUID()).id();
    }

    private void block(BlockPos pos, Block block) {
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        placed.add(pos);

        // As when a player places it. Mekanism keeps which side does what in the item: without this every side of a machine is off.
        if (level.getBlockEntity(pos) instanceof BlockEntity be)
            be.applyComponentsFromItemStack(new ItemStack(block));
    }

    private static Block block(String id) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));

        if (block == Blocks.AIR)
            throw new IllegalStateException("no block " + id);

        return block;
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow();
    }

    private void wire(int from, int to, Kind kind, Tier tier, Split split, int priority, List<String> filter, Optional<Direction> source, Optional<Direction> target) {
        var wire = net.graph.addWire(from, to, kind, source, target);
        net.graph.updateWire(new Wire(wire.id(), from, to, kind, filter, false, 0, priority, split, true, source, target));

        if (tier != Tier.BASIC)
            net.graph.upgrade(wire.id(), Optional.of(new Upgrade(tier, Map.of())));
    }

    private void wire(int from, int to, Tier tier, List<String> filter) {
        wire(from, to, Kind.ITEM, tier, Split.PRIORITY, 0, filter, Optional.empty(), Optional.empty());
    }

    // ---- what is in the blocks

    /** Empties a barrel and counts what was in it. */
    private void drain(BlockPos pos) {
        var chest = (Container) level.getBlockEntity(pos);

        for (var i = 0; i < chest.getContainerSize(); i++) {
            var count = chest.getItem(i).getCount();

            if (count > 0) {
                moved += count;
                chest.setItem(i, ItemStack.EMPTY);
            }
        }
    }

    private void full(BlockPos pos, Item... items) {
        var chest = (Container) level.getBlockEntity(pos);

        for (var i = 0; i < chest.getContainerSize(); i++)
            if (chest.getItem(i).getCount() < 64)
                chest.setItem(i, new ItemStack(items[i % items.length], 64));
    }

    private void charge(List<BlockPos> machines) {
        for (var pos : machines)
            for (var side : SIDES) {
                var energy = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);

                if (energy != null && energy.receiveEnergy(Integer.MAX_VALUE, false) > 0)
                    break;
            }
    }

    /** A factory with 8 speed and 8 energy upgrades. */
    private void factory(BlockPos pos, String id) {
        block(pos, block(id));
        var upgrades = ((mekanism.common.tile.base.TileEntityMekanism) level.getBlockEntity(pos)).getComponent();
        upgrades.addUpgrades(mekanism.api.Upgrade.SPEED, 8);
        upgrades.addUpgrades(mekanism.api.Upgrade.ENERGY, 8);
    }

    // ---- barrels

    private enum Load {
        BUSY, MIXED, TRICKLE, EMPTY, EDITED, KEEP, FULL
    }

    /** One of each of 27 blocks. */
    private static Item[] mixed() {
        return BuiltInRegistries.ITEM.stream().filter(i -> i instanceof BlockItem && i.getDefaultMaxStackSize() == 64).limit(27).toArray(Item[]::new);
    }

    /** Pairs of barrels, each source wired to its own target and those of the next ones, up to so many. */
    private void barrels(int pairs, int wires, Load load) {
        List<BlockPos> from = new ArrayList<>(), to = new ArrayList<>();
        var mixed = mixed();

        for (var i = 0; i < pairs; i++) {
            var a = spot(i % 80, i / 80 * 2);
            var b = a.south();
            block(a, Blocks.BARREL);
            block(b, Blocks.BARREL);
            from.add(a);
            to.add(b);

            if (load == Load.FULL) {
                full(a, mixed);
                // Other items: no slot has room, and every one has to be asked.
                full(b, Items.DIAMOND, Items.EMERALD);
            }

        }

        for (var i = 0; i < pairs; i += 300) {
            net = null;
            var last = Math.min(pairs, i + 300);
            room(0, 0);
            var x = from.subList(i, last).stream().map(this::node).toList();
            var y = to.subList(i, last).stream().map(this::node).toList();

            for (var n = 0; n < x.size(); n++)
                for (var w = 0; w < wires; w++)
                    wire(x.get(n), y.get((n + w) % y.size()), Kind.ITEM, Tier.NETHERITE, Split.PRIORITY, -w, List.of(), Optional.empty(), Optional.empty());

            if (load == Load.KEEP)
                for (var wire : List.copyOf(net.graph.wires().values()))
                    net.graph.updateWire(new Wire(wire.id(), wire.from(), wire.to(), wire.kind(), wire.filter(), false, 32, 0, Split.PRIORITY, true,
                            Optional.empty(), Optional.empty(), wire.upgrade(), 0, 0));
        }

        var got = new long[pairs];

        if (load == Load.BUSY) {
            fair = () -> Arrays.stream(got).min().orElse(0) > 0;
            note = () -> String.format(Locale.ROOT, " | a target got %.0f to %.0f a tick", (double) Arrays.stream(got).min().orElse(0) / MEASURE,
                    (double) Arrays.stream(got).max().orElse(0) / MEASURE);
        }

        every = () -> {
            if (load == Load.BUSY)
                from.forEach(p -> full(p, Items.COBBLESTONE));
            else if (load == Load.MIXED || load == Load.KEEP)
                from.forEach(p -> full(p, mixed));
            else if (load == Load.TRICKLE)
                for (var i = ticks % 20; i < from.size(); i += 20)
                    ((Container) level.getBlockEntity(from.get(i))).setItem(0, new ItemStack(Items.COBBLESTONE));

            else if (load == Load.EDITED && ticks % 10 == 0) {
                var wire = net.graph.wires().values().iterator().next();
                net.graph.removeWire(wire.id());
                wire(wire.from(), wire.to(), Tier.NETHERITE, List.of());
            }

            if (load != Load.FULL)
                for (var i = 0; i < pairs; i++) {
                    var had = moved;
                    drain(to.get(i));
                    got[i] = ticks == 200 ? 0 : got[i] + moved - had;
                }
            else if (to.stream().anyMatch(p -> !((Container) level.getBlockEntity(p)).getItem(0).is(Items.DIAMOND)))
                moved++;
        };
    }

    /** Blocks that show an inventory of ours: so many slots, each with another item where there are enough. */
    private void big(int pairs, int slots, boolean busy) {
        var items = BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR && i.getDefaultMaxStackSize() == 64 && i != Items.DIAMOND).toList();
        List<ItemStackHandler> from = new ArrayList<>(), to = new ArrayList<>();
        room(pairs, pairs * 2);

        for (var i = 0; i < pairs; i++) {
            var a = spot(i * 2, 0);
            block(a, Blocks.TARGET);
            block(a.south(), Blocks.TARGET);
            from.add(new ItemStackHandler(slots));
            to.add(new ItemStackHandler(slots));
            BIG.put(a, from.getLast());
            BIG.put(a.south(), to.getLast());

            if (!busy)
                for (var s = 0; s < slots; s++) {
                    from.getLast().setStackInSlot(s, new ItemStack(items.get(s % items.size()), 64));
                    to.getLast().setStackInSlot(s, new ItemStack(Items.DIAMOND, 64));
                }

            wire(node(a), node(a.south()), Tier.NETHERITE, List.of());
        }

        every = () -> {
            for (var handler : from)
                for (var s = 0; busy && s < slots; s++)
                    if (handler.getStackInSlot(s).getCount() < 64)
                        handler.setStackInSlot(s, new ItemStack(items.get(s % items.size()), 64));

            for (var handler : to)
                for (var s = 0; s < slots; s++) {
                    if (busy) {
                        moved += handler.getStackInSlot(s).getCount();

                        // Nearly full all the time, as storages are.
                        handler.setStackInSlot(s, s < slots / 2 ? new ItemStack(items.get(s % items.size()), 64) : ItemStack.EMPTY);

                        if (s < slots / 2)
                            moved -= 64;
                    } else if (!handler.getStackInSlot(s).is(Items.DIAMOND)) {
                        moved++;
                    }
                }
        };
    }

    private static final Map<BlockPos, ItemStackHandler> BIG = new HashMap<>();

    /** Target blocks are the big inventories. Nothing else in the bench has them. */
    public static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlock(Capabilities.ItemHandler.BLOCK, (level, pos, state, be, side) -> BIG.get(pos), Blocks.TARGET);
    }

    // ---- Mekanism

    /** Raw iron from a barrel through an Enrichment and a Smelting Factory into a barrel: three wires a line. */
    private void mekanism(int count, Tier tier, boolean sided) {
        List<BlockPos> from = new ArrayList<>(), machines = new ArrayList<>(), to = new ArrayList<>();
        var lines = new ArrayList<BlockPos[]>();

        for (var i = 0; i < count; i++) {
            var a = spot(i % 16 * 5, i / 16 * 2);
            var line = new BlockPos[] { a, a.east(), a.east(2), a.east(3) };
            block(line[0], Blocks.BARREL);
            factory(line[1], "mekanism:ultimate_enriching_factory");
            factory(line[2], "mekanism:ultimate_smelting_factory");
            block(line[3], Blocks.BARREL);
            from.add(line[0]);
            machines.add(line[1]);
            machines.add(line[2]);
            to.add(line[3]);
            lines.add(line);
        }

        Optional<Direction> in = Optional.empty(), out = Optional.empty();

        if (sided) {
            var config = (mekanism.common.tile.interfaces.ISideConfiguration) level.getBlockEntity(machines.getFirst());

            for (var side : SIDES) {
                var does = config.getConfig().getDataType(mekanism.common.lib.transmitter.TransmissionType.ITEM,
                        mekanism.api.RelativeSide.fromDirections(config.getDirection(), side));

                if (does == mekanism.common.tile.component.config.DataType.INPUT)
                    in = Optional.of(side);
                else if (does == mekanism.common.tile.component.config.DataType.OUTPUT)
                    out = Optional.of(side);
            }

            if (in.isEmpty() || out.isEmpty())
                throw new IllegalStateException("sides: in " + in + ", out " + out);
        }

        for (var line : lines) {
            room(3, 4);
            int a = node(line[0]), b = node(line[1]), c = node(line[2]), d = node(line[3]);
            wire(a, b, Kind.ITEM, tier, Split.PRIORITY, 0, List.of(), Optional.empty(), in);
            wire(b, c, Kind.ITEM, tier, Split.PRIORITY, 0, List.of(), out, in);
            wire(c, d, Kind.ITEM, tier, Split.PRIORITY, 0, List.of(), out, Optional.empty());
        }

        every = () -> {
            from.forEach(p -> full(p, Items.RAW_IRON));
            to.forEach(this::drain);
            charge(machines);
        };
    }

    /** An ore hall as people build it: eight barrels of three ores, a box of factories, another box of them, eight barrels. Only three wires, but one of them serves a hundred machines. */
    private void hall(int count, Split split) {
        List<BlockPos> from = new ArrayList<>(), machines = new ArrayList<>(), to = new ArrayList<>();
        room(3, count * 2 + 16);
        var boxes = new ArrayList<List<Integer>>();

        for (var row = 0; row < 4; row++)
            boxes.add(new ArrayList<>());

        for (var i = 0; i < 8; i++) {
            from.add(spot(i, 0));
            to.add(spot(i, 2));
            block(from.getLast(), Blocks.BARREL);
            block(to.getLast(), Blocks.BARREL);
            boxes.get(0).add(node(from.getLast()));
            boxes.get(3).add(node(to.getLast()));
        }

        for (var i = 0; i < count * 2; i++) {
            var pos = spot(i % 40, 6 + i / 40 * 2);
            factory(pos, i < count ? "mekanism:ultimate_enriching_factory" : "mekanism:ultimate_smelting_factory");
            machines.add(pos);
            boxes.get(i < count ? 1 : 2).add(node(pos));
        }

        var ids = boxes.stream().map(all -> net.graph.group(all, "Hall").id()).toList();

        for (var step = 0; step < 3; step++)
            wire(ids.get(step), ids.get(step + 1), Kind.ITEM, Tier.NETHERITE, split, 0, List.of(), Optional.empty(), Optional.empty());

        every = () -> {
            from.forEach(p -> full(p, Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER));
            to.forEach(this::drain);
            charge(machines);
        };
    }

    private void smelters(int count, Tier tier, int types) {
        List<BlockPos> machines = new ArrayList<>();

        for (var i = 0; i < count; i++) {
            machines.add(spot(i % 40 * 2, 8 + i / 40 * 2));
            factory(machines.getLast(), "mekanism:ultimate_smelting_factory");
        }

        fromMe(machines, tier, types, "minecraft:raw_iron", "minecraft:iron_ingot");
    }

    /** Power from cubes into factories, which are emptied again. */
    private void power(int count) {
        List<BlockPos> machines = new ArrayList<>(), cubes = new ArrayList<>();

        for (var i = 0; i < count; i++) {
            if (i % 10 == 0) {
                cubes.add(spot(i / 10 * 2, 0));
                block(cubes.getLast(), block("mekanism:ultimate_energy_cube"));
                room(10, 11);
                node(cubes.getLast());
            }

            machines.add(spot(i % 40 * 2, 4 + i / 40 * 2));
            block(machines.getLast(), block("mekanism:ultimate_smelting_factory"));
            wire(node(cubes.getLast()), node(machines.getLast()), Kind.ENERGY, Tier.NETHERITE, Split.PRIORITY, 0, List.of(), Optional.empty(), Optional.empty());
        }

        every = () -> {
            charge(cubes);

            for (var pos : machines) {
                var box = ((mekanism.common.tile.base.TileEntityMekanism) level.getBlockEntity(pos)).getEnergyContainers(null).getFirst();
                moved += box.getEnergy();
                box.setEnergy(0);
            }
        };
    }

    private void fluids(int count) {
        List<BlockPos> from = new ArrayList<>(), to = new ArrayList<>();

        for (var i = 0; i < count; i++) {
            from.add(spot(i % 40 * 2, i / 40 * 2));
            to.add(from.getLast().south());
            block(from.getLast(), block("mekanism:ultimate_fluid_tank"));
            block(to.getLast(), block("mekanism:ultimate_fluid_tank"));
            room(1, 2);
            wire(node(from.getLast()), node(to.getLast()), Kind.FLUID, Tier.NETHERITE, Split.PRIORITY, 0, List.of(), Optional.empty(), Optional.empty());
        }

        every = () -> {
            var water = new FluidStack(Fluids.WATER, 100_000);
            from.forEach(p -> tank(p).fill(water.copy(), IFluidHandler.FluidAction.EXECUTE));
            to.forEach(p -> moved += tank(p).drain(Integer.MAX_VALUE, IFluidHandler.FluidAction.EXECUTE).getAmount());
        };
    }

    private IFluidHandler tank(BlockPos pos) {
        return level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP);
    }

    // ---- AE2

    /** An ME network with room for so many types. */
    private MeWorkshop workshop(int types) {
        // More drives than eight channels are enough for, and a controller is not what is measured.
        appeng.core.AEConfig.instance().setChannelModel(appeng.api.networking.pathing.ChannelMode.INFINITE);
        var made = new MeWorkshop(level, spot(0, 0));
        made.build();
        placed.addAll(List.of(made.face, made.face.east(), made.face.east(2), made.face.east(3), made.point, made.point.east(), made.cpuA, made.cpuB, made.machine));

        // Drives on top of the first one, ten cells of 63 types each.
        for (var i = 0; i <= types / 600; i++) {
            var pos = made.face.east().above(i + 1);
            block(pos, block("ae2:drive"));
            var cells = ((appeng.blockentity.storage.DriveBlockEntity) level.getBlockEntity(pos)).getInternalInventory();

            for (var c = 0; c < 10; c++)
                cells.addItems(appeng.core.definitions.AEItems.ITEM_CELL_256K.stack());
        }

        return made;
    }

    /** So many types: items, and what a base has too, one item with ever different components. */
    private void stock(MeWorkshop shop, int types) {
        var added = 0;
        var storage = ((appeng.blockentity.misc.InterfaceBlockEntity) level.getBlockEntity(shop.face)).getMainNode().getGrid().getStorageService().getInventory();

        for (var item : BuiltInRegistries.ITEM) {
            if (added >= types)
                break;

            if (item == Items.AIR || !(item instanceof BlockItem) || new ItemStack(item).is(ItemTags.PLANKS))
                continue;

            var in = storage.insert(appeng.api.stacks.AEItemKey.of(item), 640, appeng.api.config.Actionable.MODULATE, appeng.api.networking.security.IActionSource.empty());
            added += in == 640 ? 1 : 0;
        }

        for (var i = 0; added < types; i++, added++) {
            var stack = new ItemStack(Items.DIAMOND_PICKAXE);
            stack.setDamageValue(i % 1500);
            stack.set(DataComponents.REPAIR_COST, i / 1500 + 1);

            if (storage.insert(appeng.api.stacks.AEItemKey.of(stack), 1, appeng.api.config.Actionable.MODULATE, appeng.api.networking.security.IActionSource.empty()) != 1)
                throw new IllegalStateException("the storage is full at " + added);
        }
    }

    private int storage(MeWorkshop shop) {
        var box = node(shop.face);
        var id = net.graph.boxes().get(box).nodes().getFirst();
        net.graph.putNode(net.graph.nodes().get(id).withStorageNetwork(true));
        return box;
    }

    /** Silicon from ME storage into Inscribers and what they print back: two filtered wires each. */
    private void inscribers(int count, Tier tier, int types) {
        List<BlockPos> machines = new ArrayList<>();

        for (var i = 0; i < count; i++) {
            var pos = spot(i % 40 * 2, 8 + i / 40 * 2);
            block(pos, block("ae2:inscriber"));
            var be = (appeng.blockentity.misc.InscriberBlockEntity) level.getBlockEntity(pos);
            be.getUpgrades().addItems(appeng.core.definitions.AEItems.SPEED_CARD.stack(4));
            be.getInternalInventory().setItemDirect(0, new ItemStack(item("ae2:silicon_press")));
            machines.add(pos);
        }

        fromMe(machines, tier, types, "ae2:silicon", "ae2:printed_silicon");
    }

    /** One storage feeds machines, which give back what they make. Counts what came back. */
    private void fromMe(List<BlockPos> machines, Tier tier, int types, String in, String out) {
        var shop = workshop(types);
        Item from = item(in), to = item(out);
        var built = new boolean[1];

        every = () -> {
            charge(machines);

            // The network needs a moment before it takes anything.
            if (!shop.ready())
                return;

            if (!built[0]) {
                built[0] = true;

                if (types > 1)
                    stock(shop, types);

                room(machines.size() * 2, machines.size() + 1);
                var box = storage(shop);

                for (var pos : machines) {
                    var node = node(pos);
                    wire(box, node, tier, List.of(in));
                    wire(node, box, tier, List.of(out));
                }
            }

            moved += Math.max(0, shop.count(to) - 1);
            shop.hold(from, 100_000);
            shop.hold(to, 1);
        };
    }

    /** Wires that each take whatever a tag names out of ME storage. */
    private void byTag(int count, int types, boolean busy) {
        var shop = workshop(types);
        List<BlockPos> targets = new ArrayList<>();

        for (var i = 0; i < count; i++) {
            targets.add(spot(i % 40 * 2, 8 + i / 40 * 2));
            block(targets.getLast(), Blocks.BARREL);

            if (!busy)
                full(targets.getLast(), Items.DIAMOND, Items.EMERALD);
        }

        var built = new boolean[1];

        every = () -> {
            if (!shop.ready())
                return;

            if (!built[0]) {
                built[0] = true;
                stock(shop, types);
                room(count, count + 1);
                var box = storage(shop);
                targets.forEach(pos -> wire(box, node(pos), Tier.NETHERITE, List.of("#minecraft:planks")));
            }

            if (busy)
                targets.forEach(this::drain);

            for (var plank : List.of(Items.OAK_PLANKS, Items.BIRCH_PLANKS, Items.SPRUCE_PLANKS)) {
                if (!busy && shop.count(plank) != 0 && shop.count(plank) != 100_000)
                    moved++;

                shop.hold(plank, 100_000);
            }
        };
    }
}
