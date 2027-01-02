package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.WiresShot.at;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.away;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.click;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.key;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.part;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.press;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.scale;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.screen;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.type;
import static dev.watdafawx.foxstweaks.client.dev.WiresShot.window;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.wires.WirePick;
import dev.watdafawx.foxstweaks.client.wires.WireSettingsScreen;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.dev.WiresCheck;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.SlotRules.Rule;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only check of choosing slots for a wire; {@code build.bat runWireSlotsShot} (game dir {@code run-wires-gui/}, needs Mekanism and AE2).
 * Sets up five furnaces with real clicks and counts them, picks slots in the screens of a furnace, a Mekanism machine and AE2's inscriber,
 * looks at the panel in both themes at every size the window supports, and compares with what the server has. Writes
 * {@code foxstweaks-wire-slots-shot-check.txt} and quits.
 */
public final class WireSlotsShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<Item> ORES = List.of(Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER, Items.ANCIENT_DEBRIS, Items.NETHER_QUARTZ_ORE);
    /** With what lies in each, by slot; the last is the slot that gets picked. */
    private static final List<Machine> MACHINES = List.of(
            new Machine("mekanism:metallurgic_infuser", 0, Map.of(0, "minecraft:coal", 1, "minecraft:iron_ingot")),
            new Machine("mekanism:combiner", 1, Map.of(0, "minecraft:flint", 1, "minecraft:cobblestone")),
            new Machine("mekanism:basic_infusing_factory", 6, Map.of(2, "minecraft:iron_ingot")),
            new Machine("ae2:inscriber", 1, Map.of(0, "ae2:calculation_processor_press", 2, "minecraft:gold_ingot")));

    private record Machine(String block, int pick, Map<Integer, String> holds) {
        String name() {
            return block.substring(block.indexOf(':') + 1);
        }
    }

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private interface Task {
        void run(WireGraph graph, ServerPlayer player) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    private static boolean requested, finished;
    private static int next, wait = 60, failures, clicks;
    private static int store, second, furnaces;
    private static final Map<String, Integer> BOXES = new HashMap<>();
    private static BlockPos base;
    private static String before = "";

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WireSlotsShot::tick);
        script();
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("wire_slots_" + System.currentTimeMillis(),
                    new LevelSettings("wire slots", GameType.SURVIVAL, false, Difficulty.PEACEFUL, false, rules, WorldDataConfiguration.DEFAULT), new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc) || --wait > 0)
            return;

        try {
            if (next == STEPS.size()) {
                finish(mc);
                return;
            }

            var step = STEPS.get(next++);
            wait = step.ticks;
            step.action.run(mc);
        } catch (Throwable t) {
            LOG.error("wire slots check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    // ---- the script

    private static void script() {
        step(40, mc -> server(mc, WireSlotsShot::seed));
        step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), 0)));
        step(5, mc -> {
            check("the chart opens", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            mc.resizeDisplay();
        });
        wire(() -> furnaces);
        shot("01-slots-row");

        // ---- picking in a furnace, before anything is set
        step(10, mc -> tap(mc, part(mc, "slots_to")));
        until("the furnace's slots arrive", mc -> window(mc).devCell(1) != null);
        shot("02-panel-nothing-chosen");
        picking("minecraft:furnace", "03-pick-furnace", 1);
        step(3, mc -> {
            // Everything that moves items in a real screen, on a slot with items in it.
            at(mc, slot(0));
            press(mc, 1, true);
            press(mc, 1, false);
            key(mc, GLFW.GLFW_KEY_Q);
            key(mc, GLFW.GLFW_KEY_1);
            
            click(mc, new double[] { 3, 60 });
            click(mc, mine());
        });
        step(3, mc -> {
            check("a wrong click or key in the furnace does nothing", WirePick.devScreen() != null, String.valueOf(mc.screen));
            key(mc, GLFW.GLFW_KEY_ESCAPE);
        });
        until("Escape goes back to the wire", mc -> mc.screen instanceof WireSettingsScreen w && w.devSlots() == 1);
        same("nothing moved in the furnace or in the inventory");
        step(3, mc -> check("and nothing is chosen", window(mc).devLines().isEmpty(), window(mc).devLines().toString()));
        picking("minecraft:furnace", null, 1);
        step(5, mc -> click(mc, slot(1)));
        until("a click on the fuel slot goes back with it", mc -> mc.screen instanceof WireSettingsScreen w && w.devFocus() != null && w.devFocus().slot() == 1);
        step(3, mc -> check("it is called fuel", window(mc).devFocus().role().equals("fuel"), "" + window(mc).devFocus()));
        same("and still nothing moved");
        step(3, mc -> away(mc));
        shot("04-back-from-picking");
        step(3, mc -> tap(mc, part(mc, "slots_close")));

        // ---- five furnaces, as the player would
        step(1, mc -> clicks = 0);
        step(10, mc -> tap(mc, part(mc, "slots_to")));
        step(3, mc -> tap(mc, window(mc).devCell(1)));
        step(6, mc -> tap(mc, window(mc).devInventory(0)));
        step(3, mc -> away(mc));
        shot("05-panel-all-fuel");

        for (var i = 0; i < 5; i++) {
            var n = i;
            step(6, mc -> tap(mc, part(mc, "scope_" + (n + 1))));
            if (i == 0)
                step(3, mc -> tap(mc, window(mc).devCell(0)));

            step(6, mc -> tap(mc, window(mc).devInventory(n + 1)));

            if (i == 1) {
                step(3, mc -> away(mc));
                shot("06-panel-furnace-2");
            }
        }

        step(3, mc -> {
            check("five furnaces take " + clicks + " clicks", clicks <= 14, "" + clicks);
            away(mc);
        });
        saved("the server has lava for all and an ore for each", mc -> {
            var rules = mc.slots().to();
            return rules.size() == 6 && rules.stream().filter(r -> r.node().isEmpty()).allMatch(r -> r.slot() == 1 && r.filter().equals(List.of("minecraft:lava_bucket")))
                    && rules.stream().filter(r -> r.node().isPresent()).map(r -> r.slot() + r.filter().getFirst()).distinct().count() == 5;
        }, () -> furnaces);
        step(3, mc -> tap(mc, part(mc, "scope_all")));
        step(3, mc -> away(mc));
        shot("07-panel-all-set");
        step(3, mc -> server(mc, (graph, player) -> {
            for (var i = 0; i < 5; i++) {
                container(player, 0).setItem(i, new ItemStack(ORES.get(i), 32));
                container(player, 0).setItem(10 + i, new ItemStack(Items.LAVA_BUCKET));
            }

            container(player, 0).setItem(20, new ItemStack(Items.COAL, 64));
            container(player, 0).setItem(21, new ItemStack(Items.COBBLESTONE, 64));
        }));
        step(160, mc -> {
        });
        step(5, mc -> server(mc, (graph, player) -> {
            for (var i = 0; i < 5; i++) {
                var furnace = container(player, 2 + i);
                var in = furnace.getItem(0);
                var fuel = furnace.getItem(1);
                check("furnace " + (i + 1) + " has only its own ore and lava", in.is(ORES.get(i)) && (fuel.is(Items.LAVA_BUCKET) || fuel.is(Items.BUCKET)), in + ", " + fuel);
            }

            check("coal and cobblestone stay", container(player, 0).countItem(Items.COAL) == 64 && container(player, 0).countItem(Items.COBBLESTONE) == 64, "moved");
        }));
        shot("08-furnaces-filled");

        // ---- a line of the list, the typed line, Deny, Reset
        step(6, mc -> tap(mc, window(mc).devLine(2)));
        step(3, mc -> check("a click on a line goes to that slot", window(mc).devFocus().slot() == 0 && part(mc, "slot_remove") != null, "" + window(mc).devFocus()));
        step(3, mc -> tap(mc, part(mc, "slot_typed")));
        step(3, mc -> type(mc, "#c:ores"));
        step(6, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        step(3, mc -> away(mc));
        shot("09-typed-tag");
        saved("the tag is in that slot's filter", w -> w.slots().to().stream().anyMatch(r -> r.filter().contains("#c:ores")), () -> furnaces);
        step(6, mc -> tap(mc, part(mc, "slot_reset")));
        saved("Reset forgets one furnace only", w -> w.slots().to().size() == 5, () -> furnaces);

        // ---- a slot that is not there
        step(10, mc -> server(mc, (graph, player) -> {
            var wire = of(graph, furnaces);
            var rules = new ArrayList<>(wire.slots().to());
            var last = rules.getLast();
            rules.set(rules.size() - 1, new Rule(last.node(), 7, last.size(), last.face(), last.block(), "", true, false, last.filter()));
            graph.updateWire(wire.withSlots(wire.slots().with(false, rules)));
        }));
        step(5, mc -> leave(mc));
        step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), 0)));
        wire(() -> furnaces);
        step(30, mc -> tap(mc, part(mc, "slots_to")));
        step(5, mc -> {
            check("a slot that is gone is said in the list", window(mc).devLines().stream().anyMatch(l -> l.endsWith("gone")), window(mc).devLines().toString());
            away(mc);
        });
        shot("10-slot-gone");

        // ---- every size, both themes
        for (var look : List.of(GuiKitTheme.Mode.LIGHT, GuiKitTheme.Mode.DARK))
            for (var size : new int[][] { { 1920, 1080, 3 }, { 1920, 1080, 4 }, { 1920, 1080, 2 }, { 1440, 810, 3 }, { 1280, 720, 2 } }) {
                step(15, mc -> {
                    FoxKit.PREFS.saveThemeMode(look);
                    mc.getWindow().setWindowed(size[0], size[1]);
                    scale(mc, size[2]);
                });
                step(5, mc -> {
                    mc.resizeDisplay();
                    away(mc);
                });
                shot("20-" + (look == GuiKitTheme.Mode.LIGHT ? "light" : "dark") + "-" + size[0] + "x" + size[1] + "-scale" + size[2]);
            }

        step(15, mc -> {
            mc.getWindow().setWindowed(1920, 1080);
            scale(mc, 3);
        });
        step(10, mc -> mc.resizeDisplay());

        // ---- machines of other mods
        for (var i = 0; i < MACHINES.size(); i++) {
            var machine = MACHINES.get(i);
            var name = (30 + i) + "-" + machine.name();
            step(5, mc -> leave(mc));
            step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), 0)));
            wire(() -> BOXES.get(machine.block));
            step(10, mc -> tap(mc, part(mc, "slots_to")));
            until(machine.block + ": its slots arrive", mc -> window(mc).devCell(machine.pick) != null);
            shot(name + "-panel");
            picking(machine.block, name + "-pick", machine.pick);
            step(5, mc -> click(mc, slot(machine.pick)));
            until(machine.block + ": a click on slot " + machine.pick + " goes back with it",
                    mc -> mc.screen instanceof WireSettingsScreen w && w.devFocus() != null && w.devFocus().slot() == machine.pick);
            same(machine.block + ": nothing moved");
            step(6, mc -> tap(mc, window(mc).devInventory(6)));
            step(3, mc -> away(mc));
            saved(machine.block + ": a click in the inventory filters that slot",
                    w -> w.slots().to().size() == 1 && w.slots().to().getFirst().slot() == machine.pick && w.slots().to().getFirst().filter().equals(List.of("minecraft:coal")),
                    () -> BOXES.get(machine.block));
            shot(name + "-chosen");
        }
    }

    /** Opens the window of the wire to a box. */
    private static void wire(java.util.function.IntSupplier box) {
        step(5, mc -> click(mc, screen(mc).devBox(box.getAsInt(), false)));
        step(5, mc -> click(mc, screen(mc).devLane(of(screen(mc).devData().graph(), box.getAsInt()).id())));
        step(5, mc -> away(mc));
    }

    private static void picking(String block, String picture, int over) {
        step(5, mc -> server(mc, (graph, player) -> before = all(player)));
        step(1, mc -> tap(mc, part(mc, "slots_pick")));
        until(block + ": its own screen opens", mc -> WirePick.devScreen() != null);
        step(5, mc -> server(mc, (graph, player) -> check(block + ": the server has no screen open", player.containerMenu == player.inventoryMenu, "" + player.containerMenu)));
        step(3, mc -> at(mc, slot(over)));

        if (picture != null)
            picture(picture);
    }

    private static void same(String name) {
        step(5, mc -> server(mc, (graph, player) -> {
            var now = all(player);
            check(name, now.equals(before) && player.containerMenu.getCarried().isEmpty(), before + " -> " + now);
        }));
    }

    private static void leave(Minecraft mc) {
        mc.setScreen(null);
    }

    private static void tap(Minecraft mc, double[] point) throws Exception {
        clicks++;
        click(mc, point);
    }

    /** The middle of a slot of the machine's screen, by the number a wire knows it by. */
    private static double[] slot(int number) {
        return middle(i -> WirePick.devSpot(i) instanceof Integer at && at == number);
    }

    /** One of the player's own. */
    private static double[] mine() {
        return middle(i -> WirePick.devSpot(i) == null);
    }

    private static double[] middle(Predicate<Integer> which) {
        var screen = WirePick.devScreen();

        for (var slot : screen.getMenu().slots)
            if (slot.isActive() && which.test(slot.index))
                return new double[] { screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8 };

        throw new IllegalStateException("no such slot in " + screen);
    }

    // ---- the world

    private static void seed(WireGraph graph, ServerPlayer player) {
        WiresCheck.rates(true);
        player.serverLevel().setDayTime(5000);
        base = player.blockPosition().offset(-4, 0, 3);
        store = box(graph, player, 0, 0, "minecraft:chest");
        second = box(graph, player, 0, 3, "minecraft:barrel");
        List<Integer> five = new ArrayList<>();

        for (var i = 0; i < 5; i++)
            five.add(box(graph, player, 2 + i, 0, "minecraft:furnace"));

        furnaces = graph.group(five, "Furnaces").id();
        graph.addWire(store, furnaces, Kind.ITEM);
        // Something that could be moved by a wrong click, and is left behind by none.
        container(player, 2).setItem(0, new ItemStack(ORES.getFirst(), 3));

        for (var i = 0; i < MACHINES.size(); i++) {
            var machine = MACHINES.get(i);
            var id = box(graph, player, 2 + i * 2, 3, machine.block);
            BOXES.put(machine.block, id);
            graph.addWire(second, id, Kind.ITEM);
            machine.holds.forEach((slot, item) -> put(player, base.offset(2 + machineAt(machine) * 2, 0, 3), slot, item));
        }

        var inventory = player.getInventory();
        inventory.setItem(0, new ItemStack(Items.LAVA_BUCKET));

        for (var i = 0; i < 5; i++)
            inventory.setItem(i + 1, new ItemStack(ORES.get(i), 8));

        inventory.setItem(6, new ItemStack(Items.COAL, 16));
    }

    private static int machineAt(Machine machine) {
        return MACHINES.indexOf(machine);
    }

    private static int box(WireGraph graph, ServerPlayer player, int x, int z, String id) {
        var pos = base.offset(x, 0, z);
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));

        if (block == Blocks.AIR)
            throw new IllegalStateException("not installed: " + id);

        var level = player.serverLevel();
        level.setBlockAndUpdate(pos, block.defaultBlockState());

        // What Mekanism gives a machine's sides to begin with comes with the item.
        if (level.getBlockEntity(pos) != null)
            level.getBlockEntity(pos).applyComponentsFromItemStack(new ItemStack(block));

        level.invalidateCapabilities(pos);
        var net = WireStore.get(player.server).current(player);
        var result = WireNodePlacement.place(level, pos, Direction.UP, net);

        if (result != WireNodePlacement.Result.OK)
            throw new IllegalStateException(id + ": " + result);

        return graph.boxOf(WireNodePlacement.findAt(level, pos).getUUID()).id();
    }

    /** Through whichever side takes it there. */
    private static void put(ServerPlayer player, BlockPos pos, int slot, String item) {
        var left = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)), 1);

        for (var face : Direction.values()) {
            var view = player.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, pos, face);

            for (var i = 0; view != null && i < view.getSlots() && !left.isEmpty(); i++)
                left = view.insertItem(i, left, false);
        }
    }

    private static Container container(ServerPlayer player, int x) {
        return (Container) player.serverLevel().getBlockEntity(base.offset(x, 0, 0));
    }

    /** What everyone has, to see whether anything moved. */
    private static String all(ServerPlayer player) {
        var all = new StringBuilder(player.getInventory().items.toString());

        // Not the furnaces once they burn: they change by themselves.
        for (var x : List.of(0, 2, 3))
            if (x == 0 || container(player, x).getItem(1).isEmpty())
                for (var s = 0; s < container(player, x).getContainerSize(); s++)
                    all.append(container(player, x).getItem(s));

        for (var i = 0; i < MACHINES.size(); i++)
            for (var face : Direction.values())
                if (player.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, base.offset(2 + i * 2, 0, 3), face) instanceof net.neoforged.neoforge.items.IItemHandler view)
                    for (var s = 0; s < view.getSlots(); s++)
                        all.append(view.getStackInSlot(s));

        return all.toString();
    }

    private static Wire of(WireGraph graph, int box) {
        return graph.wires().values().stream().filter(w -> w.to() == box).findFirst().orElseThrow();
    }

    private static void saved(String name, Predicate<Wire> test, java.util.function.IntSupplier box) {
        step(8, mc -> {
        });
        step(5, mc -> server(mc, (graph, player) -> check(name, test.test(of(graph, box.getAsInt())), of(graph, box.getAsInt()).slots().toString())));
    }

    private static void server(Minecraft mc, Task task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayers().getFirst();
                task.run(WireStore.get(server).current(player).graph, player);
            } catch (Throwable t) {
                LOG.error("wire slots check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    // ---- the report

    private static void until(String name, Function<Minecraft, Boolean> done) {
        var left = new int[] { 100 };
        step(1, mc -> {
            var ok = done.apply(mc);

            if (ok || left[0]-- <= 0)
                check(name, ok, "not in time, " + mc.screen);
            else
                next--;
        });
    }

    /** A picture of the wire's window, and that nothing in it overlaps or leaves the screen. */
    private static void shot(String name) {
        step(2, mc -> {
            var wrong = WiresShot.wrong(mc);
            check(name + ": all on screen, nothing overlaps", wrong.isEmpty(), String.join("; ", wrong));
        });
        picture(name);
    }

    private static void picture(String name) {
        step(4, mc -> Screenshot.grab(mc.gameDirectory, "slots-" + name + ".png", mc.getMainRenderTarget(), m -> {
        }));
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Wire slots check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wire-slots-shot-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the wire slots report", e);
        }

        mc.stop();
    }

    private WireSlotsShot() {
    }
}
