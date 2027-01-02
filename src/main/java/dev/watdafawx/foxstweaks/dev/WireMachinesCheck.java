package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.SlotRules.Rule;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only headless check of chosen slots on machines that need one thing in one slot for another to work; {@code build.bat
 * runWireMachinesCheck}. Each gets its items through one wire with a rule for each slot, has power if it takes any, and a second wire takes
 * the result out of the chosen slot. run-wires-machines/mods: see docs/agents/wires.md. Machines of a mod that is not there are only listed.
 * Writes {@code foxstweaks-wire-machines-check.txt} and stops.
 */
public final class WireMachinesCheck {
    /** @param slot which of the slots the window shows, counted from 0 */
    private record Want(int slot, String item) {
    }

    /**
     * @param made what comes out, or "" where only the filling is looked at
     * @param out  the slot it comes out of
     */
    private record Machine(String block, String made, int out, Want... wants) {
    }

    private static final List<Machine> MACHINES = List.of(
            new Machine("minecraft:brewing_stand", "", 0, new Want(0, "minecraft:potion"), new Want(3, "minecraft:nether_wart"), new Want(4, "minecraft:blaze_powder")),
            new Machine("mekanism:osmium_compressor", "mekanism:ingot_refined_obsidian", 2, new Want(0, "mekanism:dust_refined_obsidian"), new Want(1, "mekanism:ingot_osmium")),
            new Machine("mekanism:purification_chamber", "mekanism:clump_iron", 2, new Want(0, "minecraft:raw_iron"), new Want(1, "minecraft:flint")),
            new Machine("mekanism:combiner", "minecraft:gravel", 2, new Want(0, "minecraft:flint"), new Want(1, "minecraft:cobblestone")),
            new Machine("mekanism:metallurgic_infuser", "mekanism:enriched_iron", 2, new Want(1, "minecraft:iron_ingot"), new Want(0, "minecraft:coal")),
            new Machine("mekanism:basic_infusing_factory", "mekanism:enriched_iron", 3, new Want(2, "minecraft:iron_ingot"), new Want(6, "minecraft:coal")),
            new Machine("ae2:inscriber", "ae2:logic_processor", 3, new Want(0, "ae2:printed_logic_processor"), new Want(2, "minecraft:redstone"), new Want(1, "ae2:printed_silicon")),
            new Machine("enderio:sag_mill", "enderio:powdered_iron", 1, new Want(0, "minecraft:raw_iron"), new Want(5, "minecraft:flint"), new Want(6, "enderio:basic_capacitor")),
            new Machine("enderio:alloy_smelter", "enderio:conductive_alloy_ingot", 3, new Want(0, "minecraft:iron_ingot"), new Want(2, "minecraft:copper_ingot"), new Want(4, "enderio:basic_capacitor")),
            new Machine("enderio:slice_and_splice", "", 0, new Want(6, "minecraft:iron_axe"), new Want(7, "minecraft:shears"), new Want(9, "enderio:basic_capacitor")),
            new Machine("ironfurnaces:iron_furnace", "minecraft:iron_ingot", 2, new Want(0, "minecraft:raw_iron"), new Want(1, "minecraft:coal")),
            new Machine("mysticalagriculture:seed_reprocessor", "mysticalagriculture:inferium_essence", 2, new Want(0, "mysticalagriculture:inferium_seeds"), new Want(1, "minecraft:coal")),
            new Machine("mysticalagriculture:soul_extractor", "", 0, new Want(0, "minecraft:rotten_flesh"), new Want(1, "minecraft:coal"), new Want(2, "mysticalagriculture:soul_jar")),
            new Machine("industrialforegoing:dissolution_chamber", "", 0, new Want(0, "minecraft:glass_pane"), new Want(3, "minecraft:blue_dye")),
            new Machine("industrialforegoing:enchantment_applicator", "", 0, new Want(2, "minecraft:iron_sword"), new Want(3, "minecraft:enchanted_book")),
            new Machine("modern_industrialization:bronze_boiler", "", 0, new Want(0, "minecraft:coal")),
            new Machine("modern_industrialization:bronze_mixer", "", 0, new Want(3, "minecraft:coal"), new Want(1, "minecraft:gravel")),
            new Machine("botanypots:terracotta_hopper_botany_pot", "", 0));

    private static final class Trial {
        Machine machine;
        int z;
        Wire in, out;
        List<SlotView.Tile> tiles;
        SlotView.Picking picking;
    }

    private final CheckReport report = new CheckReport("Wire machines check");
    private final List<Trial> trials = new ArrayList<>();
    private int ticks;
    private ServerLevel level;
    private WireStore store;
    private WireNet net;
    private ScriptedPlayer anna;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(new WireMachinesCheck()::tick);
    }

    private void tick(ServerTickEvent.Post event) {
        try {
            switch (++ticks) {
                case 40 -> start(event);
                case 60 -> lay();
                case 160 -> arrived();
                case 1400 -> made();
                case 1401 -> end(event);
                default -> {
                    if (ticks > 60)
                        trials.forEach(this::power);
                }
            }
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Wire machines check, tick {}", ticks, t);
            report.check("tick " + ticks, false, t.toString());

            if (ticks != 1401)
                end(event);

            ticks = 2000;
        }
    }

    private void start(ServerTickEvent.Post event) {
        level = event.getServer().overworld();
        store = WireStore.get(event.getServer());
        event.getServer().tickRateManager().setTickRate(100);

        for (var z = 0; z < 8; z++) {
            level.setChunkForced(0, z, true);
            level.getChunk(0, z);
        }

        anna = new ScriptedPlayer(level.getServer(), "Anna");
        anna.player.setGameMode(GameType.SURVIVAL);
        anna.player.teleportTo(level, 12, 222, 20, 0, 0);
        WiresCheck.rates(true);
        // A run that was stopped leaves its wires in the saved world, and they would go on filling the machines.
        List.copyOf(store.nets()).forEach(store::delete);
        net = store.create(anna.id(), "Anna", "Machines");
    }

    private void end(ServerTickEvent.Post event) {
        store.delete(net);
        anna.leave();
        WiresCheck.rates(false);
        report.write(java.nio.file.Path.of("foxstweaks-wire-machines-check.txt"));
        event.getServer().halt(false);
    }

    // ---- the world

    private static BlockPos at(int x, int z) {
        return new BlockPos(1 + x * 2, 220, 1 + z * 2);
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private static ItemStack stack(String id, int count) {
        return id.equals("minecraft:potion") ? PotionContents.createItemStack(Items.POTION, Potions.WATER) : new ItemStack(item(id), count);
    }

    /** As a player places it: what Mekanism gives a machine's sides to begin with comes with the item. */
    private UUID put(int x, int z, String id) {
        var pos = at(x, z);

        if (level.getBlockEntity(pos) instanceof Container old)
            old.clearContent();

        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var stack = new ItemStack(block);

        if (level.getBlockEntity(pos) != null)
            level.getBlockEntity(pos).applyComponentsFromItemStack(stack);

        block.setPlacedBy(level, pos, level.getBlockState(pos), anna.player, stack);
        level.invalidateCapabilities(pos);
        var node = UUID.randomUUID();
        net.graph.addNode(new NodeRef(node, level.dimension().location(), pos, Direction.UP, ResourceLocation.parse(id), false));
        return node;
    }

    private Container chest(int x, int z) {
        return (Container) level.getBlockEntity(at(x, z));
    }

    private List<SlotView.Tile> ask(Wire wire, boolean source) {
        anna.take(SlotView.Slots.class);
        WireNetwork.handle(anna.player, new SlotView.Ask(net.id, wire.id(), source, Optional.empty()));
        return anna.take(SlotView.Slots.class).getFirst().machines().getFirst().tiles();
    }

    private void power(Trial trial) {
        for (var face : Direction.values()) {
            var energy = level.getCapability(Capabilities.EnergyStorage.BLOCK, at(1, trial.z), face);

            if (energy != null)
                energy.receiveEnergy(Integer.MAX_VALUE, false);
        }
    }

    // ---- each machine

    private static String shown(SlotView.Tile tile) {
        return "#" + tile.slot() + (tile.size() > 0 ? " of " + tile.size() : "") + " " + tile.role() + " " + Direction.stream().filter(tile::shows).map(Direction::getName).collect(Collectors.joining("+"))
                + (tile.usable() ? "" : " (not usable)");
    }

    private void lay() {
        var z = 0;

        for (var machine : MACHINES) {
            if (!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(machine.block))) {
                report.info(machine.block + ": its mod is not installed");
                continue;
            }

            var trial = new Trial();
            trial.machine = machine;
            trial.z = z++;
            trials.add(trial);
            UUID from = put(0, trial.z, "minecraft:chest"), block = put(1, trial.z, machine.block), to = put(2, trial.z, "minecraft:chest");
            trial.in = net.graph.addWire(net.graph.boxOf(from).id(), net.graph.boxOf(block).id(), Kind.ITEM);
            trial.out = net.graph.addWire(net.graph.boxOf(block).id(), net.graph.boxOf(to).id(), Kind.ITEM);
            trial.tiles = ask(trial.in, false);
            report.info(machine.block + " in: " + trial.tiles.stream().map(WireMachinesCheck::shown).collect(Collectors.joining(", ")));

            if (machine.wants.length == 0) {
                report.check(machine.block + ": nothing can be put in from a side, and no slot pretends it", trial.tiles.stream().noneMatch(t -> t.slot() < 3), trial.tiles.toString());
                continue;
            }

            picks(trial);

            var rules = new ArrayList<Rule>();

            for (var want : machine.wants) {
                if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(want.item)))
                    throw new IllegalStateException("no item " + want.item);

                rules.add(trial.tiles.get(want.slot).rule(Optional.empty(), machine.block).filtered(false, List.of(want.item)));
            }

            if (!machine.made.isEmpty())
                net.graph.updateWire(trial.out.withSlots(new SlotRules(List.of(ask(trial.out, true).get(machine.out).rule(Optional.empty(), machine.block)), List.of())));
            else
                net.graph.removeWire(trial.out.id());

            net.graph.updateWire(trial.in.withSlots(new SlotRules(List.of(), rules)));
            var chest = chest(0, trial.z);

            for (var i = 0; i < machine.wants.length; i++)
                chest.setItem(i, stack(machine.wants[i].item, machine.wants[i].item.equals("minecraft:flint") ? 64 : 8));
        }
    }

    /** What is in a slot of the window, as the block's own side shows it. */
    private ItemStack held(Trial trial, int slot) {
        return ask(trial.in, false).get(slot).stack();
    }

    /** Asks for the machine's screen while it is empty: what it says about each slot is compared with what is in them later. */
    private void picks(Trial trial) {
        anna.take(SlotView.Picking.class);
        WireNetwork.handle(anna.player, new SlotView.Pick(new SlotView.Ask(net.id, trial.in.id(), false, Optional.empty())));
        var got = anna.take(SlotView.Picking.class);
        trial.picking = got.isEmpty() ? null : got.getLast();
        report.check(trial.machine.block + ": its screen opens, and is closed on the server", trial.picking != null && trial.picking.menu() >= 0 && anna.player.containerMenu == anna.player.inventoryMenu,
                got.toString());

        if (trial.picking == null)
            return;

        var found = trial.picking.spots().stream().collect(Collectors.groupingBy(s -> s.tile() >= 0 ? "slots" : s.tile() == SlotView.Spot.HIDDEN ? "hidden" : "unsure", java.util.TreeMap::new, Collectors.counting()));
        report.info(trial.machine.block + " screen: " + found + " " + trial.picking.spots().stream().map(s -> s.slot() + "=" + (s.tile() >= 0 ? "#" + trial.tiles.get(s.tile()).slot() : s.tile())
                + (s.role().isEmpty() ? "" : " " + s.role())).collect(Collectors.joining(", ")));
        report.check(trial.machine.block + ": each wanted slot can be picked, exactly once", java.util.Arrays.stream(trial.machine.wants).allMatch(w -> trial.picking.spots().stream()
                .filter(s -> s.tile() == w.slot).count() == 1), found.toString());
    }

    /** The real menu, now that there is something in the machine. */
    private void compare(Trial trial) {
        var pos = at(1, trial.z);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        level.getBlockState(pos).useWithoutItem(level, anna.player, hit);

        if (anna.player.containerMenu == anna.player.inventoryMenu)
            level.getBlockState(pos).useItemOn(ItemStack.EMPTY, level, anna.player, InteractionHand.MAIN_HAND, hit);

        var menu = anna.player.containerMenu;
        var wrong = new ArrayList<String>();
        var full = 0;

        for (var spot : trial.picking.spots()) {
            if (spot.tile() < 0 || menu == anna.player.inventoryMenu)
                continue;

            ItemStack screen = menu.slots.get(spot.slot()).getItem(), side = held(trial, spot.tile());
            full += side.isEmpty() ? 0 : 1;

            if (!ItemStack.isSameItemSameComponents(screen, side))
                wrong.add(spot + " shows " + screen + ", the side " + side);
        }

        anna.player.doCloseContainer();
        report.check(trial.machine.block + ": what the screen was said to show is what the sides have, in " + full + " full slots", wrong.isEmpty() && full > 0, wrong.toString());
    }

    private void arrived() {
        for (var trial : trials) {
            if (trial.machine.wants.length == 0)
                continue;

            var wrong = new ArrayList<String>();
            var tiles = ask(trial.in, false);

            for (var i = 0; i < tiles.size(); i++) {
                var in = tiles.get(i).stack();
                var slot = i;

                // The result may be there already, in the slots for it.
                if (!in.isEmpty() && java.util.Arrays.stream(trial.machine.wants).noneMatch(w -> w.slot == slot && in.is(item(w.item))) && !in.is(item(trial.machine.made.isEmpty() ? "minecraft:air" : trial.machine.made)))
                    wrong.add(in + " in " + shown(tiles.get(i)));
            }

            for (var i = 0; i < trial.machine.wants.length; i++)
                if (chest(0, trial.z).countItem(item(trial.machine.wants[i].item)) >= stack(trial.machine.wants[i].item, 8).getCount())
                    wrong.add("no " + trial.machine.wants[i].item + " went in");

            report.check(trial.machine.block + ": each item is in the slot chosen for it and in no other", wrong.isEmpty(), wrong + " " + tiles.stream().map(t -> t.stack().toString()).toList() + " "
                    + store.status(net.id).get(trial.in.id()));

            if (trial.picking != null)
                compare(trial);
        }
    }

    private void made() {
        for (var trial : trials)
            if (!trial.machine.made.isEmpty())
                report.check(trial.machine.block + ": works with them, and its " + trial.machine.made + " comes out of the chosen slot", chest(2, trial.z).countItem(item(trial.machine.made)) > 0
                        && IntStream.range(0, 27).mapToObj(chest(2, trial.z)::getItem).noneMatch(s -> java.util.Arrays.stream(trial.machine.wants).anyMatch(w -> s.is(item(w.item)))), IntStream.range(0, 5).mapToObj(chest(2, trial.z)::getItem).toList() + " " + ask(trial.in, false).stream().map(t -> t.stack()
                                .toString()).toList() + " " + store.status(net.id).get(trial.out.id()));
            else if (trial.machine.block.equals("minecraft:brewing_stand"))
                report.check("minecraft:brewing_stand: brews", Optional.ofNullable(held(trial, 0).get(DataComponents.POTION_CONTENTS)).filter(c -> c.is(Potions.AWKWARD)).isPresent(),
                        held(trial, 0).get(DataComponents.POTION_CONTENTS) + " " + ask(trial.in, false));
    }
}
