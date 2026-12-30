package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Upgrade;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireAmounts;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import dev.watdafawx.foxstweaks.wires.WireFilter.Entry;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WirePace;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * The part of {@link WiresCheck} about what the window of a wire sets: filters in slots with amounts of their own, batch and delay, turning
 * round, wires saved before there was any of it, and settings a changed client could send.
 */
final class WireSettingsCheck {
    private static final long UNSET = Entry.UNSET;

    private record Step(int ticks, Runnable action) {
    }

    private final List<Step> steps = new ArrayList<>();
    private final List<String> report;
    private final ServerLevel level;
    private final WireStore store;
    private int next, wait, number = 9000;
    private WireNet net;
    private Wire wire;
    private ScriptedPlayer anna;

    WireSettingsCheck(ServerLevel level, List<String> report) {
        this.level = level;
        this.report = report;
        store = WireStore.get(level.getServer());
        script();
    }

    /** One tick. False when all is done. */
    boolean tick() {
        if (wait-- > 0)
            return true;

        if (next == steps.size())
            return false;

        var step = steps.get(next++);
        wait = step.ticks;

        try {
            step.action.run();
        } catch (Throwable t) {
            t.printStackTrace();
            report.add("FAIL settings step " + next + ": " + t);
        }

        return true;
    }

    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
    }

    private void script() {
        step(1, this::saves);
        step(1, this::reverse);
        step(1, this::config);
        amounts();
        pace();
        step(1, () -> {
            anna = new ScriptedPlayer(level.getServer(), "Anna");
            anna.player.setGameMode(GameType.SURVIVAL);
        });
        step(1, this::sent);
        step(1, () -> {
            anna.leave();
            store.delete(net);
            store.owedTo(anna.id());
            WiresCheck.rates(true);
        });
    }

    // ---- what is saved

    private static JsonObject json(Wire wire) {
        return Wire.CODEC.encodeStart(JsonOps.INSTANCE, wire).getOrThrow().getAsJsonObject();
    }

    private static Wire read(String json) {
        return Wire.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
    }

    private void saves() {
        // As 1.187.0 wrote them.
        var text = """
                {"id":7,"from":1,"to":2,"kind":"ITEM","filter":["minecraft:oak_log","#c:ingots"],"keep":64,"priority":3,"split":"EVEN","craft":512}""";
        var old = read(text);
        check("a wire of before loads with its filter", old.filter().equals(List.of("minecraft:oak_log", "#c:ingots")) && old.filters().slots().size() == 1
                && old.filters().slots().getFirst().stream().noneMatch(Entry::own) && old.keep() == 64 && old.craft() == 512 && !old.deny(), old);
        check("and as fast as before", old.pace().equals(WirePace.FULL) && old.pace().batch(Tier.GOLD, Kind.ITEM) == Tier.GOLD.amount(Kind.ITEM)
                && old.pace().delay(Tier.GOLD, Kind.ITEM) == Tier.GOLD.ticks(Kind.ITEM), old.pace());
        check("and is written as it was", json(old).equals(JsonParser.parseString(text)), json(old));
        var denies = read("""
                {"id":7,"from":1,"to":2,"kind":"FLUID","filter":["minecraft:lava"],"deny":true}""");
        check("a blacklist of before stays one", denies.deny() && denies.filter().equals(List.of("minecraft:lava")), denies);
        var bare = read("""
                {"id":7,"from":1,"to":2,"kind":"ENERGY"}""");
        check("one without anything too", bare.filters().isEmpty() && bare.equals(Wire.create(7, 1, 2, Kind.ENERGY)), bare);

        var full = old.withPace(new WirePace(12, 40)).withFilter(new WireFilter(List.of(List.of(new Entry("minecraft:stone", 5, UNSET), new Entry("@minecraft")),
                List.of(new Entry("#c:ingots", UNSET, 0)))), true);
        check("slots, amounts of entries, batch and delay come back as they were", read(json(full).toString()).equals(full), json(full));
        var split = old.withFilter(new WireFilter(List.of(List.of(new Entry("minecraft:stone")), List.of(new Entry("minecraft:dirt")))), false);
        check("so do two plain slots", read(json(split).toString()).filters().slots().size() == 2, json(split));
    }

    // ---- turned round

    private void reverse() {
        var filter = new WireFilter(List.of(List.of(new Entry("minecraft:stone", 10, UNSET), new Entry("#c:ingots", UNSET, 300)), List.of(new Entry("minecraft:dirt"), new Entry("@minecraft", 0, 7))));
        var wire = new Wire(1, 2, 3, Kind.ITEM, filter, false, 64, 5, Split.EVEN, true, Optional.of(Direction.UP), Optional.empty(), Optional.empty(), 512, 1, new WirePace(8, 30));
        var back = wire.reversed();
        check("Reverse: each amount stays with its block", back.from() == 3 && back.to() == 2 && back.keep() == 512 && back.craft() == 64, back);
        check("the same for every entry, \"like the wire\" included", back.filters().slots().equals(List.of(
                List.of(new Entry("minecraft:stone", UNSET, 10), new Entry("#c:ingots", 300, UNSET)), List.of(new Entry("minecraft:dirt"), new Entry("@minecraft", 7, 0)))), back.filters());
        check("which the player is told", wire.swaps() && !wire.withKeep(5).withCraft(5).withFilter(WireFilter.of(List.of("minecraft:stone")), false).swaps(), "");
        String wrong = null;

        for (var kind : Kind.values())
            for (var deny : new boolean[] { false, true })
                for (var filters : List.of(WireFilter.NONE, filter))
                    for (var keep : new long[] { 0, 64, WireAmounts.MOST })
                        for (var stock : new long[] { 0, 512, WireAmounts.MOST }) {
                            var one = new Wire(1, 2, 3, kind, filters, deny, keep, 5, Split.EVEN, true, Optional.of(Direction.UP), Optional.empty(), Optional.empty(), stock, 1, new WirePace(8, 30));

                            if (!one.reversed().reversed().equals(one))
                                wrong = one + " became " + one.reversed().reversed();

                            if ((!kind.filterable() || deny || filters.isEmpty()) && (one.reversed().keep() != keep || !one.reversed().filters().equals(filters)))
                                wrong = "without a stock " + one + " became " + one.reversed();
                        }

        check("twice is exactly as before, for all kinds, lists and amounts; without a stock the amounts stay", wrong == null, wrong);
    }

    // ---- a config from before

    private void config() {
        var power = ServerConfig.WIRE_TIERS.get(Tier.NETHERITE).amounts().get(Kind.ENERGY);
        var was = power.get();
        check("a netherite power wire moves what Logistics Networks does", power.getDefault() == 137_438_953_408L && Tier.NETHERITE.amount(Kind.ENERGY) == power.getDefault(), power.getDefault());
        power.set((long) Integer.MAX_VALUE);
        check("also with the number that used to be the default in the file", Tier.NETHERITE.amount(Kind.ENERGY) == power.getDefault(), Tier.NETHERITE.amount(Kind.ENERGY));
        power.set(5_000_000L);
        check("but not with one somebody chose", Tier.NETHERITE.amount(Kind.ENERGY) == 5_000_000, Tier.NETHERITE.amount(Kind.ENERGY));
        power.set(was);
        // The file holds small numbers as int: it must not count as broken and be reset.
        var file = com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        ServerConfig.SPEC.correct(file);
        file.set(power.getPath(), 1234567);
        check("an int in the file is fine", ServerConfig.SPEC.isCorrect(file), file.<Object>get(power.getPath()));
    }

    // ---- amounts of entries

    private BlockPos pos(int i) {
        return new BlockPos(1 + i * 2, 220, 5);
    }

    private Container chest(int i) {
        return (Container) level.getBlockEntity(pos(i));
    }

    private int box(int i) {
        if (level.getBlockEntity(pos(i)) instanceof Container old)
            old.clearContent();

        level.setBlockAndUpdate(pos(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos(i), Blocks.CHEST.defaultBlockState());
        var id = UUID.randomUUID();
        net.graph.addNode(new NodeRef(id, level.dimension().location(), pos(i), Direction.UP, BuiltInRegistries.BLOCK.getKey(Blocks.CHEST), false));
        return net.graph.boxOf(id).id();
    }

    /** Two chests and a wire: 20 oak logs, 20 birch logs, 20 stone. */
    private void lay(List<List<Entry>> filter, boolean deny, long keep, long stock) {
        if (net != null)
            store.delete(net);

        net = store.create(anna == null ? UUID.nameUUIDFromBytes("settings".getBytes()) : anna.id(), "Anna", "Settings");
        int from = box(0), to = box(1);
        chest(0).setItem(0, new ItemStack(Items.OAK_LOG, 20));
        chest(0).setItem(1, new ItemStack(Items.BIRCH_LOG, 20));
        chest(0).setItem(2, new ItemStack(Items.STONE, 20));
        var made = net.graph.addWire(from, to, Kind.ITEM);
        net.graph.updateWire(made.withFilter(new WireFilter(filter), deny).withKeep(keep).withCraft(stock));
        wire = net.graph.wires().get(made.id());
    }

    private boolean holds(int chest, int oak, int birch, int stone) {
        return chest(chest).countItem(Items.OAK_LOG) == oak && chest(chest).countItem(Items.BIRCH_LOG) == birch && chest(chest).countItem(Items.STONE) == stone;
    }

    private String has(int chest) {
        return chest(chest).countItem(Items.OAK_LOG) + " oak, " + chest(chest).countItem(Items.BIRCH_LOG) + " birch, " + chest(chest).countItem(Items.STONE) + " stone, " + store.status(net.id);
    }

    private void moves(String name, List<List<Entry>> filter, boolean deny, long keep, long stock, int oak, int birch, int stone, Status says) {
        step(45, () -> {
            WiresCheck.rates(true);
            lay(filter, deny, keep, stock);
        });
        step(0, () -> check(name, holds(1, oak, birch, stone) && holds(0, 20 - oak, 20 - birch, 20 - stone) && store.status(net.id).get(wire.id()) == says, has(1)));
    }

    private void amounts() {
        moves("Keep of an entry goes before the wire's, of a tag it is for each of them, and an item's own before its tag's",
                List.of(List.of(new Entry("#minecraft:logs", 5, UNSET), new Entry("minecraft:stone")), List.of(new Entry("minecraft:oak_log", 12, UNSET))), false, 3, 0, 8, 15, 17,
                Status.NOTHING_TO_MOVE);
        moves("so does Stock", List.of(List.of(new Entry("#minecraft:logs", UNSET, 7)), List.of(new Entry("minecraft:oak_log", UNSET, 2), new Entry("minecraft:stone"))), false, 0, 0, 2, 7, 20,
                Status.STOCKED);
        moves("without an item's own the first in the order of the slots counts", List.of(List.of(new Entry("@minecraft", UNSET, 4)), List.of(new Entry("#minecraft:logs", UNSET, 9))), false, 0,
                0, 4, 4, 4, Status.STOCKED);
        moves("and the other way round", List.of(List.of(new Entry("#minecraft:logs", UNSET, 9)), List.of(new Entry("@minecraft", UNSET, 4))), false, 0, 0, 9, 9, 4, Status.STOCKED);
        moves("0 is off, also where the wire has an amount", List.of(List.of(new Entry("minecraft:stone", 0, 0), new Entry("#minecraft:logs"))), false, 15, 3, 3, 3, 20, Status.STOCKED);
        moves("Keep and Stock of one entry together", List.of(List.of(new Entry("minecraft:oak_log", 15, 9), new Entry("minecraft:birch_log", 2, 9))), false, 0, 0, 5, 9, 0,
                Status.NOTHING_TO_MOVE);
        moves("on a blacklist an entry only stops things, the rest goes by the wire", List.of(List.of(new Entry("#minecraft:logs", 1, 3))), true, 2, 5, 0, 0, 18, Status.NOTHING_TO_MOVE);
        moves("a mod takes all of its things", List.of(List.of(new Entry("@minecraft"))), false, 0, 0, 20, 20, 20, Status.NOTHING_TO_MOVE);
        moves("a mod that is not there none", List.of(List.of(new Entry("@nothing"))), false, 0, 0, 0, 0, 0, Status.NOTHING_TO_MOVE);
        // What the wire tool and the chart do to it.
        step(45, () -> {
            lay(List.of(List.of(new Entry("minecraft:oak_log", 15, UNSET))), false, 0, 5);
            store.apply(net, WireEdit.reverse(List.of(wire.id())));
            chest(1).setItem(0, new ItemStack(Items.OAK_LOG, 20));
            chest(0).clearContent();
        });
        step(0, () -> check("turned round, what was kept there is what is stocked there now", chest(0).countItem(Items.OAK_LOG) == 15 && chest(1).countItem(Items.OAK_LOG) == 5, has(0)));
    }

    // ---- batch and delay

    private void pace() {
        var seen = new int[1];
        step(5, () -> {
            WiresCheck.rates(true);
            lay(List.of(), false, 0, 0);
            chest(0).clearContent();

            for (var i = 0; i < 27; i++)
                chest(0).setItem(i, new ItemStack(Items.STONE, 64));

            net.graph.updateWire(wire.withPace(new WirePace(3, 20)));
        });
        // Whole operations, wherever they begin: at the level's own pace it would be 64 every 10 ticks.
        step(99, () -> seen[0] = chest(1).countItem(Items.STONE));
        step(1, () -> check("a batch of 3 every 20 ticks", chest(1).countItem(Items.STONE) - seen[0] == 15, chest(1).countItem(Items.STONE) - seen[0]));
        step(99, () -> {
            net.graph.updateWire(wire.withPace(new WirePace(0, 50)));
            chest(1).clearContent();
        });
        step(1, () -> {
            var moved = chest(1).countItem(Items.STONE);
            check("a longer delay is not made up for by more at once", moved == 128, moved);
            net.graph.updateWire(wire.withPace(new WirePace(3, 20)));
            net.graph.upgrade(wire.id(), Optional.of(new Upgrade(Tier.GOLD, Map.of())));
            check("another upgrade goes as fast as it can", net.graph.wires().get(wire.id()).pace().equals(WirePace.FULL), net.graph.wires().get(wire.id()));
            check("shorter or more than the level can is not possible", new WirePace(1_000_000, 1).batch(Tier.BASIC, Kind.ITEM) == Tier.BASIC.amount(Kind.ITEM)
                    && new WirePace(1_000_000, 1).delay(Tier.BASIC, Kind.ITEM) == Tier.BASIC.ticks(Kind.ITEM), "");
        });
    }

    // ---- what a changed client sends

    private Wire send(Wire changed) {
        WireNetwork.handle(anna.player, ScriptedPlayer.sent(WireNetwork.Edit.CODEC, new WireNetwork.Edit(net.id, ++number, WireEdit.update(changed))));
        return net.graph.wires().get(wire.id());
    }

    private void sent() {
        lay(List.of(), false, 0, 0);
        var many = new ArrayList<List<Entry>>();

        for (var slot = 0; slot < 10; slot++) {
            var entries = new ArrayList<Entry>();

            for (var i = 0; i < 100; i++)
                entries.add(new Entry("minecraft:thing_with_quite_a_long_name_so_that_the_packet_gets_big_" + slot + "_" + i, Long.MAX_VALUE, Long.MIN_VALUE));

            many.add(entries);
        }

        var now = send(wire.withFilter(new WireFilter(many), false));
        var first = now.filters().isEmpty() ? new Entry("") : now.filters().slots().getFirst().getFirst();
        check("at most six filters of 64, and no senseless amounts", now.filters().slots().size() == WireFilter.SLOTS && now.filters().ids().size() == WireFilter.SLOTS * WireFilter.ENTRIES
                && first.keep() == WireAmounts.MOST && first.stock() == UNSET, now.filters().ids().size() + " " + first);
        now = send(wire.withFilter(WireFilter.of(List.of("", "Not An Id", "#", "@", "@Not a mod", "minecraft:", "x".repeat(300), "stone", "minecraft:stone", "#c:ingots", "@minecraft", "gone:item")), false));
        check("only what can be an id, a tag or a mod, each once", now.filter().equals(List.of("minecraft:stone", "#c:ingots", "@minecraft", "gone:item")), now.filter());
        now = send(wire.withKeep(Long.MAX_VALUE).withCraft(Long.MIN_VALUE).withPriority(Integer.MAX_VALUE));
        check("amounts of the wire within bounds", now.keep() == WireAmounts.MOST && now.craft() == 0 && now.priority() == 999, now);
        now = send(wire.withPace(new WirePace(Long.MAX_VALUE, Integer.MAX_VALUE)));
        check("batch and delay within those of the level", now.pace().equals(new WirePace(0, WirePace.LONGEST)), now.pace());
        now = send(wire.withPace(new WirePace(-5, -5)));
        check("nothing below none", now.pace().equals(WirePace.FULL), now.pace());
        now = send(wire.withPace(new WirePace(7, 1)));
        check("and a sensible one arrives", now.pace().equals(new WirePace(7, 0)), now.pace());
        now = send(wire.withUpgrade(Optional.of(new Upgrade(Tier.NETHERITE, Map.of()))));
        check("no upgrade comes with it", now.tier() == Tier.BASIC, now);
        anna.take(WireNetwork.Stored.class);
        WireNetwork.handle(anna.player, ScriptedPlayer.sent(WireNetwork.AskStored.CODEC, new WireNetwork.AskStored()));
        var levels = anna.take(WireNetwork.Stored.class);
        check("asked what the storage has, the server answers for every upgrade", levels.size() == 1 && ScriptedPlayer.sent(WireNetwork.Stored.CODEC, levels.getFirst()).levels().size() == Tier.UPGRADES.size(),
                levels);
    }
}
