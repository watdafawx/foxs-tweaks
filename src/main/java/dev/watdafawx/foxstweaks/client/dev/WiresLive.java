package dev.watdafawx.foxstweaks.client.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.wires.WireSettingsScreen;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Sample data of the wiring chart for {@link LiveScreens}: real blocks and nodes, of which some work, some wait and some are stuck. */
final class WiresLive {
    private static BlockPos home;

    private WiresLive() {
    }

    static void base(ServerPlayer p) {
        var level = p.serverLevel();

        if (home == null)
            home = p.blockPosition().offset(-6, 0, 6);

        level.getEntitiesOfClass(WireNodeEntity.class, new AABB(home).inflate(40)).forEach(n -> n.discard());
        var store = WireStore.get(p.server);

        for (var net : List.copyOf(store.nets()))
            if (net.owner.equals(p.getUUID()) && List.of("Ore processing", "Infusion").contains(net.name()))
                store.delete(net);

        var net = store.current(p);
        net.color(DyeColor.LIME);
        List.copyOf(net.graph.nodes().keySet()).forEach(net.graph::removeNode);
        store.create(p.getUUID(), p.getGameProfile().getName(), "Ore processing").color(DyeColor.ORANGE);
        store.create(p.getUUID(), p.getGameProfile().getName(), "Infusion").color(DyeColor.LIGHT_BLUE);
        // Slowly, so that it goes on for as long as someone looks.
        ServerConfig.WIRE_TIERS.get(Tier.BASIC).amounts().get(Kind.ITEM).set(1L);

        var graph = net.graph;
        int ores = box(p, net, "", 0, Blocks.BARREL), coal = box(p, net, "Coal", 2, Blocks.CHEST), lamp = box(p, net, "", 4, Blocks.LEVER);
        var crop = box(p, net, "", 6, Blocks.COMPOSTER);
        int store1 = box(p, net, "Main storage", 8, Blocks.BARREL, Blocks.BARREL, Blocks.CHEST);
        int furnaces = box(p, net, "Iron furnaces", 12, Blocks.FURNACE, Blocks.FURNACE), bin = box(p, net, "Overflow", 15, Blocks.DROPPER);
        int light = box(p, net, "", 17, Blocks.REDSTONE_LAMP), chest = box(p, net, "A chest with a rather long name", 19, Blocks.CHEST);

        for (var slot = 0; slot < 27; slot++) {
            item(p, 0, slot, Items.RAW_IRON);
            item(p, 2, slot, Items.COAL);
        }

        // Full, so what goes there is stuck.
        for (var slot = 0; slot < 9; slot++)
            item(p, 15, slot, Items.COBBLESTONE);

        graph.addWire(ores, store1, Kind.ITEM);
        graph.addWire(coal, store1, Kind.ITEM);
        graph.addWire(crop, store1, Kind.ITEM);
        graph.addWire(store1, furnaces, Kind.ITEM);
        graph.addWire(store1, furnaces, Kind.FLUID);
        graph.addWire(store1, bin, Kind.ITEM);
        graph.addWire(store1, chest, Kind.ITEM);
        graph.addWire(furnaces, store1, Kind.ITEM);
        graph.addWire(lamp, light, Kind.REDSTONE);

        // One of every other kind the installed mods allow, so that each has a panel to look at.
        for (var kind : List.of(Kind.ENERGY, Kind.CHEMICAL, Kind.SOURCE))
            if (kind.available())
                graph.addWire(ores, furnaces, kind);

        if (Kind.SOUL.available()) {
            var souls = box(p, net, "", 21, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("industrialforegoingsouls", "soul_laser_base")));
            graph.updateWire(graph.addWire(souls, furnaces, Kind.SOUL).withBoost(3));
        }
    }

    /** Until when the slot panel's answer from the server is waited for, so that the picture is not of it still looking. 0: not at all. */
    private static volatile long looking;

    static boolean waiting() {
        return System.currentTimeMillis() < looking;
    }

    /** The panel of one wire: the client picks it once the chart has arrived. */
    private static Kind wanted;
    private static boolean listening;
    /** How long to keep picking it: a late copy of the old sample can still arrive and drop the choice. */
    private static int ticks;

    static void panel(ServerPlayer p, Kind kind) {
        wanted = kind;
        ticks = 40;

        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
                if (ticks > 0 && Minecraft.getInstance().screen instanceof WiresScreen screen && screen.devWire() < 0) {
                    screen.devShow(wanted);
                }

                ticks--;
            });
        }

        open(p);
    }

    /**
     * The window of the item wire into the furnaces with the slot panel of that end open: fuel chosen for both, an ore slot for the
     * first alone. That wire is the only item wire left, so that it is the one picked.
     */
    static void slots(ServerPlayer p) {
        var level = p.serverLevel();
        var graph = WireStore.get(p.server).current(p).graph;
        var store = graph.boxOf(WireNodePlacement.findAt(level, home.offset(8, 0, 0)).getUUID()).id();
        var furnaces = graph.boxOf(WireNodePlacement.findAt(level, home.offset(12, 0, 0)).getUUID()).id();
        var first = WireNodePlacement.findAt(level, home.offset(12, 0, 0)).getUUID();

        for (var wire : List.copyOf(graph.wires().values()))
            if (wire.kind() == Kind.ITEM && !(wire.from() == store && wire.to() == furnaces))
                graph.removeWire(wire.id());

        var wire = graph.wires().values().stream().filter(w -> w.kind() == Kind.ITEM).findFirst().orElseThrow();
        graph.updateWire(wire.withSlots(wire.slots().with(false, List.of(
                new SlotRules.Rule(Optional.empty(), 1, 0, Direction.NORTH, "minecraft:furnace", "fuel", true, false, List.of("minecraft:coal", "minecraft:charcoal")),
                new SlotRules.Rule(Optional.of(first), 0, 0, Direction.UP, "minecraft:furnace", "", true, false, List.of("#c:raw_materials"))))));

        var done = new boolean[1];
        var until = System.currentTimeMillis() + 8000;
        looking = until;
        Consumer<ClientTickEvent.Post> open = event -> {
            if (Minecraft.getInstance().screen instanceof WireSettingsScreen window && window.devCell(1) != null)
                looking = 0;

            if (!done[0] && System.currentTimeMillis() < until && Minecraft.getInstance().screen instanceof WireSettingsScreen window
                    && window.devAll().get("slots_to") instanceof AbstractWidget key) {
                done[0] = true;
                key.onClick(key.getX() + 1, key.getY() + 1);
            }
        };
        NeoForge.EVENT_BUS.addListener(open);
        panel(p, Kind.ITEM);
    }

    /** The panel of the item wire with the block of one of its ends open. */
    static void sides(ServerPlayer p, int end, @Nullable Direction face, boolean alone, boolean me) {
        var done = new boolean[1];
        var until = System.currentTimeMillis() + 8000;
        Consumer<ClientTickEvent.Post> open = event -> {
            if (!done[0] && System.currentTimeMillis() < until && Minecraft.getInstance().screen instanceof WireSettingsScreen window) {
                done[0] = true;
                window.devPick(end, face);
            }
        };
        NeoForge.EVENT_BUS.addListener(open);
        surroundings(p, alone);

        // The source barrel becomes an ME Interface that stands for its network.
        if (me) {
            p.serverLevel().setBlockAndUpdate(home, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("ae2", "interface")).defaultBlockState());
            var graph = WireStore.get(p.server).current(p).graph;
            var node = graph.nodes().get(WireNodePlacement.findAt(p.serverLevel(), home).getUUID());
            graph.putNode(new NodeRef(node.id(), node.dimension(), node.pos(), node.face(), ResourceLocation.fromNamespaceAndPath("ae2", "interface"), true));
        }

        panel(p, Kind.ITEM);
    }

    /** Neighbours round the first barrel, and wires that use its faces each way, so that the side view has something to show. */
    private static void surroundings(ServerPlayer p, boolean alone) {
        var level = p.serverLevel();
        level.setBlockAndUpdate(home.north(), Blocks.FURNACE.defaultBlockState());
        level.setBlockAndUpdate(home.west(), Blocks.CRAFTING_TABLE.defaultBlockState());
        level.setBlockAndUpdate(home.south(), Blocks.BOOKSHELF.defaultBlockState());
        level.setBlockAndUpdate(home.below(), Blocks.STONE_BRICKS.defaultBlockState());

        if (alone)
            for (var at : List.of(home.north(), home.west(), home.south(), home.below()))
                level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        var graph = WireStore.get(p.server).current(p).graph;
        var ores = graph.boxOf(WireNodePlacement.findAt(level, home).getUUID()).id();
        var coal = graph.boxOf(WireNodePlacement.findAt(level, home.offset(2, 0, 0)).getUUID()).id();
        // In on the north, both ways on the east.
        graph.updateWire(graph.addWire(coal, ores, Kind.ITEM).withSides(Optional.empty(), Optional.of(Direction.NORTH)));
        graph.updateWire(graph.addWire(coal, ores, Kind.ENERGY).withSides(Optional.empty(), Optional.of(Direction.EAST)));
        var store = graph.boxOf(WireNodePlacement.findAt(level, home.offset(8, 0, 0)).getUUID()).id();
        graph.updateWire(graph.addWire(ores, store, Kind.FLUID).withSides(Optional.of(Direction.EAST), Optional.empty()));
    }

    static void open(ServerPlayer p) {
        WireNetwork.handle(p, new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), 0));
    }

    private static int box(ServerPlayer p, WireNet net, String name, int at, Block... blocks) {
        List<Integer> parts = new ArrayList<>();

        for (var block : blocks) {
            var pos = home.offset(at++, 0, 0);
            var state = block.defaultBlockState();
            p.serverLevel().setBlockAndUpdate(pos, state);
            WireNodePlacement.place(p.serverLevel(), pos, Direction.UP, net);
            parts.add(net.graph.boxOf(WireNodePlacement.findAt(p.serverLevel(), pos).getUUID()).id());
        }

        if (parts.size() > 1)
            return net.graph.group(parts, name).id();

        net.graph.putBox(net.graph.boxes().get(parts.getFirst()).withName(name));
        return parts.getFirst();
    }

    private static void item(ServerPlayer p, int at, int slot, Item item) {
        ((Container) p.serverLevel().getBlockEntity(home.offset(at, 0, 0))).setItem(slot, new ItemStack(item, 64));
    }
}
