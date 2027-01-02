package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.SlotRules.Rule;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import io.netty.buffer.Unpooled;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only headless check of the slots an item wire uses; {@code build.bat runWireSlotsCheck}. run-wires-slots/mods: Mekanism. Writes
 * {@code foxstweaks-wire-slots-check.txt} and stops.
 */
public final class WireSlotsCheck {
    private record Step(int ticks, Runnable action) {
    }

    private static final String FURNACE = "minecraft:furnace";
    private static final List<Item> ORES = List.of(Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER, Items.COBBLESTONE, Items.SAND);
    private static final int IN = 0, FUEL = 1, OUT = 2;

    private final List<Step> steps = new ArrayList<>();
    private final CheckReport report = new CheckReport("Wire slots check");
    private int next, wait = 40, number = 7000;
    private ServerLevel level;
    private WireStore store;
    private WireNet net;
    private ScriptedPlayer anna;
    private Wire wire;
    private List<UUID> ids = List.of();

    public static void install() {
        NeoForge.EVENT_BUS.addListener(new WireSlotsCheck()::tick);
    }

    private void tick(ServerTickEvent.Post event) {
        if (level == null) {
            level = event.getServer().overworld();
            store = WireStore.get(event.getServer());
            event.getServer().tickRateManager().setTickRate(100);
            List.copyOf(store.nets()).forEach(store::delete);
            level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
            script();
        }

        if (next > steps.size() || wait-- > 0)
            return;

        if (next == steps.size()) {
            next++;
            report.write(java.nio.file.Path.of("foxstweaks-wire-slots-check.txt"));
            event.getServer().halt(false);
            return;
        }

        var step = steps.get(next++);
        wait = step.ticks - 1;

        try {
            step.action.run();
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Wire slots check, step {}", next - 1, t);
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

    private static BlockPos at(int i) {
        return new BlockPos(1 + i * 2, 220, 5);
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private BlockPos put(int i, BlockState state) {
        if (level.getBlockEntity(at(i)) instanceof Container old)
            old.clearContent();

        level.setBlockAndUpdate(at(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(at(i), state);
        return at(i);
    }

    private Container box(int i) {
        return (Container) level.getBlockEntity(at(i));
    }

    private UUID node(BlockPos pos) {
        var id = UUID.randomUUID();
        net.graph.addNode(new NodeRef(id, level.dimension().location(), pos, Direction.UP, BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()), false));
        return id;
    }

    private int of(UUID node) {
        return net.graph.boxOf(node).id();
    }

    private void fresh() {
        WiresCheck.rates(true);

        if (net != null)
            store.delete(net);

        net = store.create(anna.id(), "Anna", "Slots");
    }

    /** A chest at 0 and furnaces from 1 on in one group; one wire from the chest to them, or back. */
    private void furnaces(int count, boolean back) {
        fresh();
        put(0, Blocks.CHEST.defaultBlockState());
        var chest = node(at(0));
        ids = IntStream.rangeClosed(1, count).mapToObj(i -> node(put(i, Blocks.FURNACE.defaultBlockState()))).toList();
        var group = count == 1 ? net.graph.boxOf(ids.getFirst()) : net.graph.group(ids.stream().map(this::of).toList(), "Furnaces");
        wire = back ? net.graph.addWire(group.id(), of(chest), Kind.ITEM) : net.graph.addWire(of(chest), group.id(), Kind.ITEM);
    }

    private static Rule rule(Optional<UUID> node, int slot, Direction face, String... filter) {
        return new Rule(node, slot, 0, face, FURNACE, slot == IN ? "in" : slot == FUEL ? "fuel" : "out", true, false, List.of(filter));
    }

    private static Rule shared(int slot, Direction face, String... filter) {
        return rule(Optional.empty(), slot, face, filter);
    }

    private Rule own(int furnace, int slot, Direction face, String... filter) {
        return rule(Optional.of(ids.get(furnace - 1)), slot, face, filter);
    }

    private void rules(boolean source, List<Rule> rules) {
        net.graph.updateWire(now().withSlots(now().slots().with(source, rules)));
        wire = now();
    }

    private Wire now() {
        return net.graph.wires().get(wire.id());
    }

    private Status status() {
        return store.status(net.id).get(wire.id());
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private String all(int count) {
        var says = new StringBuilder(status() + "; ");

        for (var i = 0; i <= count; i++) {
            if (!(level.getBlockEntity(at(i)) instanceof Container container))
                continue;

            says.append(i).append(":");

            for (var slot = 0; slot < container.getContainerSize(); slot++)
                if (!container.getItem(slot).isEmpty())
                    says.append(" #").append(slot).append(" ").append(container.getItem(slot));

            says.append("; ");
        }

        return says.toString();
    }

    private void stock() {
        box(0).setItem(0, new ItemStack(Items.COAL, 64));
        box(0).setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        box(0).setItem(2, new ItemStack(Items.DIAMOND, 10));

        for (var i = 0; i < 5; i++) {
            box(0).setItem(3 + i, new ItemStack(Items.LAVA_BUCKET));
            box(0).setItem(9 + i, new ItemStack(ORES.get(i), 20));
        }
    }

    private List<Rule> example() {
        var rules = new ArrayList<Rule>();
        rules.add(shared(FUEL, Direction.NORTH, "minecraft:lava_bucket"));

        for (var i = 1; i <= 5; i++)
            rules.add(own(i, IN, Direction.UP, id(ORES.get(i - 1))));

        return rules;
    }

    /** Only its ore in the input of each, only lava or the bucket left of it in the fuel slot, all of it arrived. */
    private boolean fed() {
        for (var i = 1; i <= 5; i++) {
            var furnace = box(i);
            var ore = ORES.get(i - 1);

            if (!furnace.getItem(IN).is(ore) || !furnace.getItem(FUEL).is(Items.LAVA_BUCKET) && !furnace.getItem(FUEL).is(Items.BUCKET) || box(0).countItem(ore) > 0
                    || furnace.getItem(IN).getCount() + furnace.getItem(OUT).getCount() != 20)
                return false;
        }

        return box(0).countItem(Items.COAL) == 64 && box(0).countItem(Items.OAK_PLANKS) == 64 && box(0).countItem(Items.DIAMOND) == 10 && box(0).countItem(Items.LAVA_BUCKET) == 0;
    }

    private void script() {
        step(1, () -> {
            anna = new ScriptedPlayer(level.getServer(), "Anna");
            anna.player.setGameMode(GameType.SURVIVAL);
        });
        step(1, this::saves);
        step(1, this::turnedRound);
        example(false);
        outputs();
        overrides();
        gone();
        chests();
        boxes();
        step(1, this::answers);
        step(1, this::picking);
        step(1, this::sent);
        untouched();
        mekanism();
        step(1, () -> {
            anna.leave();
            store.delete(net);
            WiresCheck.rates(false);
        });
    }

    // ---- saving

    private static Wire read(String json) {
        return Wire.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
    }

    private static com.google.gson.JsonElement json(Wire wire) {
        return Wire.CODEC.encodeStart(JsonOps.INSTANCE, wire).getOrThrow();
    }

    private void saves() {
        var text = """
                {"id":7,"from":1,"to":2,"kind":"ITEM","filter":["minecraft:oak_log","#c:ingots"],"keep":64,"priority":3,"split":"EVEN","craft":512}""";
        var old = read(text);
        check("a wire of before has no slots chosen", old.slots().isEmpty(), old);
        check("and is written as it was", json(old).equals(JsonParser.parseString(text)), json(old));
        var node = Optional.of(UUID.randomUUID());
        var full = old.withSlots(new SlotRules(List.of(rule(node, OUT, Direction.DOWN)), List.of(shared(FUEL, Direction.NORTH, "minecraft:lava_bucket", "#c:ores", "@mekanism").filtered(true,
                List.of("#c:ores")), rule(node, FUEL, Direction.NORTH).used(false), new Rule(Optional.empty(), 4, 27, Direction.UP, "minecraft:chest", "", true, false, List.of()))));
        check("chosen slots come back as they were", read(json(full).toString()).equals(full), json(full));
        check("only item wires have them", full.withKind(Kind.FLUID).slots().isEmpty(), full.withKind(Kind.FLUID));
    }

    private void turnedRound() {
        var one = Wire.create(1, 2, 3, Kind.ITEM).withSlots(new SlotRules(List.of(shared(OUT, Direction.DOWN)), List.of(shared(IN, Direction.UP))));
        check("turned round each end keeps its slots", one.reversed().slots().equals(new SlotRules(one.slots().to(), one.slots().from())) && one.reversed().reversed().equals(one), one.reversed());
    }

    // ---- five furnaces

    private void example(boolean unused) {
        step(100, () -> {
            furnaces(5, false);
            rules(false, example());
            stock();
        });
        step(1, () -> {
            check("5 furnaces on one wire: each input only gets its ore, the fuel slot only lava buckets", fed(), all(5));
            check("and nothing is said to be wrong", status() != Status.SLOT_GONE, status());
            // As the world is saved and loaded again.
            var saved = WireGraph.CODEC.encodeStart(JsonOps.INSTANCE, net.graph).getOrThrow().toString();
            var loaded = WireGraph.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(saved)).getOrThrow();
            check("the slots of all of them are saved with the network", loaded.wires().get(wire.id()).equals(now()) && now().slots().to().size() == 6, saved);
            var again = loaded.wires().get(wire.id()).slots().to();
            furnaces(5, false);
            // The blocks are other nodes now, everything else is as it was loaded.
            var nodes = again.stream().flatMap(r -> r.node().stream()).distinct().toList();
            rules(false, again.stream().map(r -> r.of(r.node().map(n -> ids.get(nodes.indexOf(n))))).toList());
            stock();
        });
        step(100, () -> {
        });
        step(1, () -> check("after that they work the same", fed(), all(5)));
    }

    // ---- taking out

    private void outputs() {
        step(40, () -> {
            furnaces(2, true);

            for (var i = 1; i <= 2; i++) {
                box(i).setItem(IN, new ItemStack(Items.DIAMOND, 3));
                box(i).setItem(FUEL, new ItemStack(Items.BUCKET));
                box(i).setItem(OUT, new ItemStack(i == 1 ? Items.IRON_INGOT : Items.GOLD_INGOT, 9));
            }

            rules(true, List.of(shared(OUT, Direction.DOWN)));
        });
        step(40, () -> {
            check("only the chosen output is taken, of both", box(0).countItem(Items.IRON_INGOT) == 9 && box(0).countItem(Items.GOLD_INGOT) == 9 && box(0).countItem(Items.BUCKET) == 0
                    && box(0).countItem(Items.DIAMOND) == 0, all(2));
            box(1).setItem(OUT, new ItemStack(Items.IRON_INGOT, 5));
            box(2).setItem(OUT, new ItemStack(Items.GOLD_INGOT, 5));
            rules(true, List.of(shared(OUT, Direction.DOWN, "minecraft:gold_ingot")));
        });
        step(40, () -> {
            check("a filter on it lets only that out", box(0).countItem(Items.IRON_INGOT) == 9 && box(0).countItem(Items.GOLD_INGOT) == 14, all(2));
            rules(true, List.of(shared(OUT, Direction.DOWN).filtered(true, List.of("minecraft:iron_ingot")), shared(FUEL, Direction.DOWN)));
        });
        step(40, () -> {
            check("Deny lets all but that out, and a second slot gives its bucket", box(0).countItem(Items.IRON_INGOT) == 9 && box(0).countItem(Items.BUCKET) == 2, all(2));
            // The input can be seen from above, but no side gives it.
            rules(true, List.of(shared(IN, Direction.UP)));
            box(1).setItem(IN, new ItemStack(Items.DIAMOND, 3));
        });
        step(1, () -> {
            check("what the furnace does not give away stays", box(1).getItem(FUEL).isEmpty() && box(0).countItem(Items.IRON_INGOT) == 9, all(2));
        });
        step(40, () -> {
            furnaces(1, false);
            box(0).setItem(0, new ItemStack(Items.DIAMOND, 5));
            rules(false, List.of(shared(FUEL, Direction.NORTH), shared(OUT, Direction.DOWN)));
        });
        step(1, () -> check("and nothing is put where the block does not take it", box(0).countItem(Items.DIAMOND) == 5 && box(1).isEmpty(), all(1)));
    }

    // ---- shared and own

    private void overrides() {
        step(60, () -> {
            furnaces(3, false);
            stock();
            rules(false, List.of(shared(FUEL, Direction.NORTH, "minecraft:coal"), own(2, FUEL, Direction.NORTH, "minecraft:oak_planks"), own(3, FUEL, Direction.NORTH).used(false)));
        });
        step(60, () -> {
            check("what one block has goes before what all have, and it can leave a slot out", box(1).getItem(FUEL).is(Items.COAL) && box(2).getItem(FUEL).is(Items.OAK_PLANKS)
                    && box(3).isEmpty() && box(1).getItem(IN).isEmpty() && box(2).getItem(IN).isEmpty(), all(3));
            furnaces(2, false);
            box(0).setItem(0, new ItemStack(Items.RAW_IRON, 20));
            box(0).setItem(1, new ItemStack(Items.COAL, 20));
            rules(false, List.of(own(1, FUEL, Direction.NORTH)));
        });
        step(1, () -> check("a block without any uses all its slots as ever", box(1).getItem(IN).isEmpty() && !box(2).getItem(IN).isEmpty(), all(2)));
        step(60, () -> {
            furnaces(1, false);
            stock();
            net.graph.updateWire(now().withFilter(dev.watdafawx.foxstweaks.wires.WireFilter.of(List.of("minecraft:coal", "minecraft:raw_iron")), false));
            rules(false, List.of(shared(FUEL, Direction.NORTH), shared(IN, Direction.UP, "#c:raw_materials")));
        });
        step(1, () -> check("the filter of the wire counts as well, and a tag works in a slot", box(1).getItem(FUEL).is(Items.COAL) && box(1).getItem(IN).is(Items.RAW_IRON)
                && box(0).countItem(Items.LAVA_BUCKET) == 5 && box(0).countItem(Items.RAW_GOLD) == 20, all(1)));
    }

    // ---- a slot that is gone

    private void gone() {
        step(40, () -> {
            furnaces(3, false);
            rules(false, List.of(shared(IN, Direction.UP, "minecraft:raw_iron"), shared(FUEL, Direction.NORTH, "minecraft:coal")));
            // Another block with as many slots and the same sides.
            put(2, Blocks.BLAST_FURNACE.defaultBlockState());
            put(3, Blocks.CHEST.defaultBlockState());
            stock();
        });
        step(40, () -> {
            check("blocks that were replaced get nothing, the others go on", box(2).isEmpty() && box(3).isEmpty() && box(1).getItem(IN).is(Items.RAW_IRON) && box(1).getItem(FUEL).is(Items.COAL), all(3));
            check("and the wire says so", status() == Status.SLOT_GONE, status());
            put(2, Blocks.FURNACE.defaultBlockState());
            put(3, Blocks.FURNACE.defaultBlockState());
            stock();

            for (var i = 15; i < 20; i++)
                box(0).setItem(i, new ItemStack(i % 2 == 0 ? Items.RAW_IRON : Items.COAL, 64));
        });
        step(40, () -> {
            check("with the right block there again it goes on", box(2).getItem(IN).is(Items.RAW_IRON) && box(3).getItem(FUEL).is(Items.COAL) && status() != Status.SLOT_GONE, all(3));
            put(2, Blocks.AIR.defaultBlockState());
        });
        step(1, () -> check("without any block there it says so too", status() == Status.SLOT_GONE, status()));
        step(40, () -> {
            furnaces(1, false);
            // A side that does not show that slot.
            net.graph.updateWire(now().withSides(Optional.empty(), Optional.of(Direction.UP)));
            rules(false, List.of(shared(FUEL, Direction.NORTH)));
            stock();
        });
        step(1, () -> check("a slot the wire's side does not show is gone: nothing moves", box(1).isEmpty() && status() == Status.SLOT_GONE, all(1)));
    }

    /** Slots that only have a number on a side. */
    private void chests() {
        var fifth = new Rule(Optional.empty(), 5, 27, Direction.UP, "minecraft:chest", "", true, false, List.of());
        step(40, () -> {
            fresh();
            put(0, Blocks.CHEST.defaultBlockState());
            put(1, Blocks.CHEST.defaultBlockState());
            wire = net.graph.addWire(of(node(at(0))), of(node(at(1))), Kind.ITEM);
            rules(false, List.of(fifth));
            rules(true, List.of(new Rule(Optional.empty(), 2, 27, Direction.DOWN, "minecraft:chest", "", true, false, List.of())));
            box(0).setItem(1, new ItemStack(Items.DIRT, 64));
            box(0).setItem(2, new ItemStack(Items.STONE, 64));
            box(0).setItem(3, new ItemStack(Items.STONE, 64));
        });
        step(40, () -> {
            check("from slot 2 of a chest into slot 5 of another, and no others", box(1).getItem(5).getCount() == 64 && box(1).countItem(Items.STONE) == 64 && box(0).getItem(3).getCount() == 64
                    && box(0).getItem(1).getCount() == 64 && box(0).getItem(2).isEmpty(), all(1));
            // It becomes a double one: what was number 5 may be 32 now.
            var facing = level.getBlockState(at(1)).getValue(ChestBlock.FACING);
            level.setBlockAndUpdate(at(1), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
            level.setBlockAndUpdate(at(1).relative(facing.getClockWise()), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
            box(0).setItem(2, new ItemStack(Items.DIRT, 10));
        });
        step(1, () -> {
            var handler = level.getCapability(Capabilities.ItemHandler.BLOCK, at(1), Direction.UP);
            check("a chest that became a double one has other slots: it stops", handler.getSlots() == 54 && status() == Status.SLOT_GONE && box(0).getItem(2).getCount() == 10, handler.getSlots() + " "
                    + all(1));
            level.setBlockAndUpdate(at(1).relative(Direction.EAST), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(at(1).relative(Direction.WEST), Blocks.AIR.defaultBlockState());
        });
    }

    // ---- boxes

    private void boxes() {
        step(1, () -> {
            furnaces(2, false);
            var third = node(put(3, Blocks.FURNACE.defaultBlockState()));
            var group = of(ids.getFirst());
            rules(false, List.of(shared(FUEL, Direction.NORTH, "minecraft:coal")));
            net.graph.addWire(now().from(), of(third), Kind.ITEM);
            var joined = net.graph.group(List.of(group, of(third)), "All");
            var wires = net.graph.wires().values().stream().filter(w -> w.to() == joined.id()).toList();
            var to = wires.getFirst().slots().to();
            check("joining boxes whose wires use other slots, each block keeps its own", wires.size() == 1 && ids.stream().allMatch(id -> SlotRules.used(to, id).size() == 1)
                    && !SlotRules.limits(to, third), to);

            furnaces(2, false);
            rules(false, List.of(shared(FUEL, Direction.NORTH), own(1, IN, Direction.UP), own(2, IN, Direction.UP)));
            net.graph.removeNode(ids.getFirst());
            check("what was set for a block goes with it", now().slots().to().size() == 2, now().slots());
            furnaces(2, false);
            rules(false, List.of(shared(FUEL, Direction.NORTH), own(1, IN, Direction.UP)));
            net.graph.ungroup(now().to());
            check("taking a group apart, each block goes on as it did", net.graph.wires().values().stream().allMatch(w -> SlotRules.used(w.slots().to(),
                    net.graph.boxes().get(w.to()).nodes().getFirst()).size() == (w.to() == of(ids.getFirst()) ? 2 : 1)), net.graph.wires());
        });
    }

    // ---- what the window asks

    private SlotView.Slots ask(boolean source, Optional<UUID> node) {
        anna.take(SlotView.Slots.class);
        WireNetwork.handle(anna.player, ScriptedPlayer.sent(SlotView.Ask.CODEC, new SlotView.Ask(net.id, wire.id(), source, node)));
        var got = anna.take(SlotView.Slots.class);

        if (got.size() != 1)
            throw new IllegalStateException(got.size() + " answers");

        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        SlotView.Slots.CODEC.encode(buffer, got.getFirst());
        var read = SlotView.Slots.CODEC.decode(buffer);

        if (buffer.isReadable())
            throw new IllegalStateException("not all read");

        return read;
    }

    private void answers() {
        furnaces(2, false);
        box(2).setItem(FUEL, new ItemStack(Items.LAVA_BUCKET));
        var all = ask(false, Optional.empty());
        var tiles = all.machines().getFirst().tiles();
        check("asked for all, one of each sort shows its slots", all.machines().size() == 1 && tiles.size() == 3 && tiles.stream().map(SlotView.Tile::role).toList().equals(List.of("in", "fuel", "out"))
                && tiles.get(FUEL).face() == Direction.NORTH && tiles.get(IN).face() == Direction.UP && tiles.get(OUT).face() == Direction.DOWN && !tiles.get(OUT).usable(), tiles);
        var two = ask(false, Optional.of(ids.get(1))).machines().getFirst();
        check("asked for one, its contents", two.node().equals(ids.get(1)) && two.tiles().get(FUEL).stack().is(Items.LAVA_BUCKET), two);
        var chest = ask(true, Optional.empty()).machines().getFirst();
        check("a chest shows each slot once, from all sides", chest.tiles().size() == 27 && chest.tiles().stream().allMatch(t -> t.sides() == 63 && t.size() == 27), chest.tiles().size());
        rules(false, List.of(shared(IN, Direction.UP), own(2, FUEL, Direction.NORTH)));
        check("nothing is broken", ask(false, Optional.empty()).broken().isEmpty(), "");
        put(2, Blocks.CHEST.defaultBlockState());
        var broken = ask(false, Optional.empty()).broken();
        check("which slot of which block is gone", broken.stream().anyMatch(b -> !b.source() && b.rule() == 1 && b.node().equals(ids.get(1))) && broken.stream().noneMatch(b -> b.node().equals(ids.getFirst())),
                broken);
        var ben = new ScriptedPlayer(level.getServer(), "Ben");
        ben.player.setGameMode(GameType.SURVIVAL);
        ben.take(SlotView.Slots.class);
        WireNetwork.handle(ben.player, new SlotView.Ask(net.id, wire.id(), false, Optional.empty()));
        check("nobody else is told", ben.take(SlotView.Slots.class).isEmpty(), "");
        ben.leave();
    }

    /** The block's own screen, for choosing in it. */
    private void picking() {
        furnaces(2, false);
        box(2).setItem(FUEL, new ItemStack(Items.LAVA_BUCKET));
        var ask = new SlotView.Ask(net.id, wire.id(), false, Optional.of(ids.get(1)));
        var picking = pick(anna, ask);
        check("the furnace's own screen says which slot is which", picking.menu() > 0 && picking.spots().equals(List.of(new SlotView.Spot(0, IN, ""), new SlotView.Spot(1, FUEL, "fuel"),
                new SlotView.Spot(2, OUT, "out"))) && picking.machine().getFirst().node().equals(ids.get(1)), picking);
        check("for the server it is closed already", anna.player.containerMenu == anna.player.inventoryMenu, anna.player.containerMenu);

        // A changed client that clicks all the same: taking it, moving it over with Shift, throwing it out.
        for (var type : List.of(ClickType.PICKUP, ClickType.QUICK_MOVE, ClickType.THROW))
            anna.player.connection.handleContainerClick(new ServerboundContainerClickPacket(picking.menu(), 0, 1, 0, type, ItemStack.EMPTY,
                    new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>()));

        check("a click in it moves nothing", box(2).getItem(FUEL).is(Items.LAVA_BUCKET) && anna.player.inventoryMenu.getCarried().isEmpty() && anna.player.getInventory().isEmpty(), all(2));
        var chest = pick(anna, new SlotView.Ask(net.id, wire.id(), true, Optional.empty()));
        check("and a chest's", chest.spots().size() == 27 && chest.spots().stream().allMatch(s -> s.tile() == s.slot()), chest.spots());

        // A side that only shows the fuel slot.
        net.graph.updateWire(now().withSides(Optional.empty(), Optional.of(Direction.NORTH)));
        var side = pick(anna, ask);
        check("slots the wire's side does not show are marked as such", side.spots().stream().map(SlotView.Spot::tile).toList().equals(List.of(SlotView.Spot.HIDDEN, 0, SlotView.Spot.HIDDEN)), side.spots());
        var ben = new ScriptedPlayer(level.getServer(), "Ben");
        ben.player.setGameMode(GameType.SURVIVAL);
        check("nobody without access to the network gets it", pick(ben, ask).menu() < 0 && ben.player.containerMenu == ben.player.inventoryMenu, "");
        ben.leave();

        // As a claim mod does it.
        java.util.function.Consumer<PlayerInteractEvent.RightClickBlock> claim = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(PlayerInteractEvent.RightClickBlock.class, claim);
        check("nor anyone who may not use the block", pick(anna, ask).menu() < 0, "");
        NeoForge.EVENT_BUS.unregister(claim);
        var lock = new CompoundTag();
        lock.putString("Lock", "key");
        box(2).setItem(FUEL, ItemStack.EMPTY);
        level.getBlockEntity(at(2)).loadWithComponents(lock, level.registryAccess());
        check("nor one without the key to it", pick(anna, ask).menu() < 0, "");
    }

    private SlotView.Picking pick(ScriptedPlayer player, SlotView.Ask ask) {
        player.take(SlotView.Picking.class);
        WireNetwork.handle(player.player, ScriptedPlayer.sent(SlotView.Pick.CODEC, new SlotView.Pick(ask)));
        var got = player.take(SlotView.Picking.class);

        if (got.size() != 1)
            throw new IllegalStateException(got.size() + " answers");

        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        SlotView.Picking.CODEC.encode(buffer, got.getFirst());
        return SlotView.Picking.CODEC.decode(buffer);
    }

    private void sent() {
        furnaces(2, false);
        var rules = new ArrayList<Rule>();
        rules.add(new Rule(Optional.empty(), -1, 0, Direction.UP, FURNACE, "", true, false, List.of()));
        rules.add(new Rule(Optional.empty(), 30, 27, Direction.UP, FURNACE, "", true, false, List.of()));
        rules.add(new Rule(Optional.empty(), 0, 0, Direction.UP, "Not An Id", "", true, false, List.of()));
        rules.add(new Rule(Optional.empty(), 1, 0, Direction.UP, FURNACE, "No Such Role!", false, false, IntStream.range(0, 100).mapToObj(i -> i % 2 == 0 ? "minecraft:a" + i : "Bad Id " + i).toList()));
        rules.add(new Rule(Optional.empty(), 1, 0, Direction.NORTH, FURNACE, "fuel", true, false, List.of()));
        WireNetwork.handle(anna.player, ScriptedPlayer.sent(WireNetwork.Edit.CODEC, new WireNetwork.Edit(net.id, ++number, WireEdit.update(now().withSlots(new SlotRules(List.of(), rules))))));
        var to = now().slots().to();
        check("only possible slots are taken from a client, each once, with a filter of 18 at most", to.size() == 1 && to.getFirst().role().isEmpty() && to.getFirst().use()
                && to.getFirst().filter().size() == SlotRules.ENTRIES && to.getFirst().filter().stream().allMatch(f -> f.startsWith("minecraft:a")), to);
        var many = IntStream.range(0, 2000).mapToObj(i -> new Rule(Optional.empty(), i, 5000, Direction.UP, FURNACE, "", true, false, List.of())).toList();
        check("and not more than " + SlotRules.MOST, new SlotRules(many, many).to().size() == SlotRules.MOST, "");
    }

    /** As it was before there were slots to choose. */
    private void untouched() {
        step(60, () -> {
            furnaces(2, false);
            box(0).setItem(0, new ItemStack(Items.RAW_IRON, 40));
            box(0).setItem(1, new ItemStack(Items.COAL, 40));
        });
        step(1, () -> check("without any chosen a wire does as ever", now().slots().isEmpty() && IntStream.rangeClosed(1, 2).anyMatch(i -> !box(i).getItem(IN).isEmpty() && !box(i).getItem(FUEL).isEmpty())
                && box(0).countItem(Items.RAW_IRON) == 0, all(2)));
    }

    // ---- a machine whose sides can be set, and whose view without a side only reads

    private void mekanism() {
        if (!ModList.get().isLoaded("mekanism")) {
            step(1, () -> check("Mekanism is there", false, "no mod in run-wires-slots/mods"));
            return;
        }

        var tiles = new ArrayList<SlotView.Tile>();
        step(40, () -> {
            fresh();
            put(0, Blocks.CHEST.defaultBlockState());
            // As from a player's hand: how its sides are set to begin with comes with the item.
            put(1, block("mekanism:enrichment_chamber").defaultBlockState());
            level.getBlockEntity(at(1)).applyComponentsFromItemStack(new ItemStack(block("mekanism:enrichment_chamber")));
            level.invalidateCapabilities(at(1));
            box(0).setItem(0, new ItemStack(Items.DIAMOND_ORE, 7));
            box(0).setItem(1, new ItemStack(Items.REDSTONE, 7));
            wire = net.graph.addWire(of(node(at(0))), of(node(at(1))), Kind.ITEM);
            tiles.addAll(ask(false, Optional.empty()).machines().getFirst().tiles());
            check("a Mekanism machine names its slots", tiles.stream().anyMatch(t -> t.role().equals("in") && t.size() == 0) && tiles.stream().anyMatch(t -> t.role().equals("power")), tiles);
            var in = tiles.stream().filter(t -> t.role().equals("in")).findFirst().orElseThrow();
            rules(false, List.of(in.rule(Optional.empty(), "mekanism:enrichment_chamber")));
        });
        step(1, () -> {
            var in = tiles.stream().filter(t -> t.role().equals("in")).findFirst().orElseThrow();
            var inside = level.getCapability(Capabilities.ItemHandler.BLOCK, at(1), null);
            var held = IntStream.range(0, inside.getSlots()).mapToObj(inside::getStackInSlot).toList();
            check("only its input is filled, the redstone stays although its power slot takes it", held.get(in.slot()).is(Items.DIAMOND_ORE) && held.stream().filter(s -> !s.isEmpty()).count() == 1
                    && box(0).countItem(Items.REDSTONE) == 7, Arrays.toString(held.toArray()));
        });
        step(40, () -> {
            box(0).setItem(0, new ItemStack(Items.DIAMOND_ORE, 7));
            // Without the input on any side there is no way into that slot.
            shut((mekanism.common.tile.prefab.TileEntityConfigurableMachine) level.getBlockEntity(at(1)));
        });
        step(1, () -> check("an input that no side shows any more stops, and nothing gets in another way", status() == Status.SLOT_GONE && box(0).getItem(0).getCount() == 7, all(0)));
    }

    private static void shut(mekanism.common.tile.prefab.TileEntityConfigurableMachine machine) {
        var config = machine.getConfig().getConfig(mekanism.common.lib.transmitter.TransmissionType.ITEM);

        for (var side : mekanism.api.RelativeSide.values())
            if (config.setDataType(mekanism.common.tile.component.config.DataType.NONE, side))
                machine.getConfig().sideChanged(mekanism.common.lib.transmitter.TransmissionType.ITEM, side);
    }
}
