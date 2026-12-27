package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only check of the wiring chart; {@code build.bat runWiresShot} (game dir {@code run-wires-gui/}). Seeds the server's
 * store with a base, then works the chart with real mouse and key events and compares with what the server saved. Writes
 * {@code foxstweaks-wires-shot-check.txt} and quits. Needs no other mod; with AE2 it also shows that mod's skin.
 */
public final class WiresShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    /** What happens, one after the other, and how many ticks to wait after each. */
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 60, failures;
    private static double[] seen;
    private static int mob, crop, store, furnaces, crusherA, crusherB, east;

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WiresShot::onTick);
        script();
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        // Recipe and advancement toasts would hide the side panel in the pictures.
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("wires_" + System.currentTimeMillis(),
                    new LevelSettings("wires", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.level == null || --wait > 0)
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
            LOG.error("wires check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    // ---- the script

    private static void script() {
        step(20, mc -> server(mc, WiresShot::seed));
        step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(5, mc -> {
            check("the snapshot opens the chart", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            GuiKitTheme.Mode mode = GuiKitTheme.Mode.DARK;
            FoxKit.PREFS.saveThemeMode(mode);
            FoxKit.PREFS.saveGlass(false);
            mc.resizeDisplay();
            away(mc);
        });
        shot("a1-overview", true);

        // ---- a wire by dragging from port to box
        step(3, mc -> {
            at(mc, screen(mc).devBox(mob, true));
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, middle(screen(mc).devBox(mob, true), screen(mc).devBox(crusherA, false))));
        shot("b1-pulling-a-wire", false);
        step(2, mc -> at(mc, screen(mc).devBox(crusherA, false)));
        step(12, mc -> {
            at(mc, screen(mc).devBox(crusherA, false));
            press(mc, 0, false);
            away(mc);
        });
        saved("dragging port to box makes a wire on the server", g -> wire(g, mob, crusherA, Kind.ITEM) != null);
        step(2, mc -> check("the new wire is selected", wireOf(mc, mob, crusherA) != null && screen(mc).devWire() == wireOf(mc, mob, crusherA).id(), "" + screen(mc).devWire()));
        shot("b2-new-wire", true);

        // ---- its filter: from the inventory and typed
        step(4, mc -> click(mc, corner(screen(mc).devSlots())));
        step(4, mc -> {
            var picker = screen(mc).devPicker();
            check("a free filter cell opens the inventory picker", picker != null && picker.isOpen(), String.valueOf(picker));
            var grid = picker.childWidgets().getFirst();
            click(mc, new double[] { grid.getX() + 9, grid.getY() + 3 * 18 + 9 });
        });
        shot("b3-inventory-picker", false);
        step(12, mc -> {
            screen(mc).devPicker().close();
            away(mc);
        });
        saved("a stack of the inventory goes into the filter", g -> wire(g, mob, crusherA, Kind.ITEM).filter().equals(List.of("minecraft:cobblestone")));
        step(2, mc -> click(mc, centre(screen(mc).devField("filter"))));
        step(2, mc -> type(mc, "#c:ingots"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        step(2, mc -> type(mc, "no_such_thing"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("a typed tag goes into the filter, a typo does not",
                g -> wire(g, mob, crusherA, Kind.ITEM).filter().equals(List.of("minecraft:cobblestone", "#c:ingots")));
        step(2, mc -> check("a typo is marked", screen(mc).devField("filter").isInvalid(), "not marked"));
        shot("b4-filter-typo", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> {
            check("Escape in a field only leaves the field", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            click(mc, centre(screen(mc).devField("keep")));
        });
        step(2, mc -> type(mc, "2x56"));
        step(12, mc -> click(mc, screen(mc).devLabel(wireOf(mc, store, furnaces).id())));
        saved("leaving the keep field saves it, digits only", g -> wire(g, mob, crusherA, Kind.ITEM).keep() == 256);

        // ---- a wire that is stuck, its sides
        step(2, mc -> {
            check("clicking a wire selects it", screen(mc).devWire() == wireOf(mc, store, furnaces).id(), "" + screen(mc).devWire());
            away(mc);
        });
        shot("c1-full-wire", true);
        step(4, mc -> click(mc, centre(screen(mc).devFromSide())));
        shot("c2-side-list", false);
        step(4, mc -> {
            var list = FoxKit.POPOVERS.open(mc.screen);
            check("the side button opens a list", list != null, "none");
            click(mc, centre(list.childWidgets().get(1)));
        });
        step(10, mc -> away(mc));
        saved("a side is saved", g -> wire(g, store, furnaces, Kind.ITEM).fromSide().equals(java.util.Optional.of(Direction.DOWN)));

        step(12, mc -> click(mc, plus(centre(widget(mc, "foxstweaks.wires.gui.enabled")), -6, 0)));
        saved("a wire is switched off", g -> !wire(g, store, furnaces, Kind.ITEM).enabled());
        step(4, mc -> away(mc));
        shot("c4-switched-off", true);
        step(12, mc -> click(mc, plus(centre(widget(mc, "foxstweaks.wires.gui.enabled")), -6, 0)));
        saved("and on again", g -> wire(g, store, furnaces, Kind.ITEM).enabled());

        // ---- routes
        step(4, mc -> at(mc, screen(mc).devRoute(0)));
        step(1, mc -> check("pointing at a route lights its wire", screen(mc).devHot() == first(mc).id(), "" + screen(mc).devHot()));
        shot("c3-route-hover", false);
        step(4, mc -> click(mc, screen(mc).devRoute(0)));
        step(1, mc -> check("clicking a route selects it", screen(mc).devWire() == first(mc).id(), "" + screen(mc).devWire()));

        // ---- moving a box
        step(3, mc -> {
            at(mc, screen(mc).devBox(crop, false));
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, near(mc, crop, 5, 20)));
        step(12, mc -> {
            at(mc, near(mc, crop, 0, 45));
            press(mc, 0, false);
        });
        saved("a dragged box is moved once let go", g -> g.boxes().get(crop).y() > 100 && g.boxes().get(crop).x() == 0);
        shot("d1-lone-box", true);

        // ---- shift click, then the rectangle, then group
        step(3, mc -> click(mc, screen(mc).devBox(crusherA, false)));
        step(3, mc -> {
            WiresScreen.devShift = true;
            click(mc, screen(mc).devBox(crusherB, false));
            WiresScreen.devShift = false;
        });
        step(2, mc -> check("Shift+click adds a box", screen(mc).devSelected().equals(java.util.Set.of(crusherA, crusherB)), "" + screen(mc).devSelected()));
        // From above East storage, clear of every wire: pressed on a wire it would select that instead.
        step(3, mc -> {
            at(mc, near(mc, crusherB, -120, 40));
            press(mc, 0, true);
        });
        step(2, mc -> check("pressing on empty space selects nothing", screen(mc).devSelected().isEmpty() && screen(mc).devWire() < 0, "" + screen(mc).devSelected()));
        step(4, mc -> at(mc, near(mc, crusherA, 10, 0)));
        shot("d2-rectangle", false);
        step(3, mc -> {
            at(mc, near(mc, crusherA, 10, 0));
            press(mc, 0, false);
            away(mc);
        });
        step(2, mc -> check("a rectangle selects what it touches", screen(mc).devSelected().equals(java.util.Set.of(crusherA, crusherB)), "" + screen(mc).devSelected()));
        shot("d3-two-picked", true);
        step(12, mc -> key(mc, GLFW.GLFW_KEY_G));
        saved("G groups them and keeps one wire each way", g -> g.boxes().values().stream().filter(b -> b.nodes().size() == 2 && b.id() > east)
                .anyMatch(b -> wire(g, store, b.id(), Kind.ITEM) != null && wire(g, b.id(), store, Kind.ITEM) != null));
        shot("d4-grouped", true);

        // ---- rename
        step(2, mc -> click(mc, centre(screen(mc).devField("name"))));
        step(2, mc -> {
            key(mc, GLFW.GLFW_KEY_END);
            for (var i = 0; i < 32; i++)
                key(mc, GLFW.GLFW_KEY_BACKSPACE);
            type(mc, "Grinders g");
        });
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("a group is renamed, letters that are keys included", g -> g.boxes().values().stream().anyMatch(b -> b.name().equals("Grinders g")));
        step(3, mc -> away(mc));
        shot("d5-renamed", true);

        // ---- groups of different blocks, AE2 interface
        step(5, mc -> click(mc, screen(mc).devBox(store, false)));
        step(2, mc -> away(mc));
        shot("e1-mixed-group", true);
        step(12, mc -> click(mc, centre(widget(mc, "block.minecraft.ender_chest"))));
        saved("a mixed group takes the chosen icon", g -> g.boxes().get(store).icon().equals("minecraft:ender_chest"));
        step(5, mc -> click(mc, screen(mc).devBox(east, false)));
        step(2, mc -> away(mc));
        shot("e2-interface", true);
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.storage"))));
        saved("the storage network switch is saved", g -> g.nodes().get(g.boxes().get(east).nodes().getFirst()).storageNetwork());

        // ---- delete a wire, undo a group
        step(3, mc -> click(mc, screen(mc).devRoute(0)));
        step(3, mc -> click(mc, screen(mc).devLabel(wireOf(mc, store, furnaces).id())));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_DELETE));
        saved("Delete removes the wire", g -> wire(g, store, furnaces, Kind.ITEM) == null);
        step(3, mc -> click(mc, screen(mc).devBox(furnaces, false)));
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.ungroup"))));
        saved("Ungroup gives every node its own box", g -> !g.boxes().containsKey(furnaces) && g.boxes().values().stream().filter(b -> b.nodes().size() == 1).count() >= 5);

        // ---- the view, the other themes and sizes
        step(3, mc -> {
            seen = screen(mc).devBox(mob, false);
            at(mc, seen);
            press(mc, 1, true);
        });
        step(3, mc -> {
            at(mc, plus(seen, 40, 30));
            press(mc, 1, false);
        });
        step(2, mc -> {
            var now = screen(mc).devBox(mob, false);
            check("the right button moves the view", Math.abs(now[0] - seen[0] - 40) < 1 && Math.abs(now[1] - seen[1] - 30) < 1, now[0] - seen[0] + ", " + (now[1] - seen[1]));
        });
        step(4, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit"))));
        step(2, mc -> away(mc));
        shot("f1-fit-after-ungroup", true);
        step(3, mc -> {
            at(mc, new double[] { 200, 150 });
            scroll(mc, 1);
            scroll(mc, 1);
        });
        shot("f2-zoomed-in", true);
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit"))));
        step(3, mc -> click(mc, screen(mc).devRoute(0)));
        step(4, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.LIGHT);
            mc.resizeDisplay();
            away(mc);
        });
        shot("g1-light", true);
        step(4, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(true);
            mc.resizeDisplay();
        });
        shot("g2-glass", true);
        step(5, mc -> {
            FoxKit.PREFS.saveGlass(false);
            scale(mc, 4);
            away(mc);
        });
        shot("h1-scale-4", true);
        step(5, mc -> {
            scale(mc, 2);
            away(mc);
        });
        shot("h2-scale-2", true);
        step(3, mc -> {
            scale(mc, 3);
            click(mc, screen(mc).devBox(crop, false));
        });
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.show"))));
        step(2, mc -> {
            check("Show closes the chart", mc.screen == null, String.valueOf(mc.screen));
            server(mc, (graph, player) -> List.copyOf(graph.nodes().keySet()).forEach(graph::removeNode));
        });
        step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(3, mc -> away(mc));
        shot("i1-empty", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(1, mc -> check("Escape closes the chart", mc.screen == null, String.valueOf(mc.screen)));
    }

    /** A picture, and with it that nothing overlaps or leaves the screen. */
    private static void shot(String name, boolean fits) {
        step(4, mc -> {
            if (fits)
                fits(mc, name);

            Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
            });
        });
    }

    /** Asks the server's own graph, not the copy on the client. */
    private static void saved(String name, Predicate<WireGraph> test) {
        step(5, mc -> server(mc, (graph, player) -> check(name, test.test(graph), graph.boxes().values() + " " + graph.wires().values())));
    }

    // ---- the base

    private static void seed(WireGraph graph, ServerPlayer player) {
        var at = player.blockPosition();
        mob = box(graph, "Mob farms", 0, 0, at, "minecraft:hopper", "minecraft:hopper", "minecraft:hopper");
        crop = box(graph, "", 0, 70, at.offset(4, 0, 9), "minecraft:composter");
        store = box(graph, "Storage", 210, 60, at.offset(1, 0, 3), "minecraft:barrel", "minecraft:barrel", "minecraft:chest", "minecraft:ender_chest");
        furnaces = box(graph, "Iron machines", 440, 0, at.offset(9, 0, 3), "minecraft:furnace", "minecraft:furnace", "minecraft:furnace");
        crusherA = box(graph, "Crusher A", 440, 90, at.offset(12, 0, 3), "minecraft:stonecutter");
        crusherB = box(graph, "", 440, 134, at.offset(14, 0, 3), "minecraft:grindstone");
        east = box(graph, "East storage", 440, 200, at.offset(9000, 0, 0), "ae2:interface");
        graph.addWire(mob, store, Kind.ITEM);
        graph.addWire(crop, store, Kind.ITEM);
        change(graph, graph.addWire(store, furnaces, Kind.ITEM), List.of("minecraft:raw_iron", "minecraft:coal", "#c:ores"), 64, 3);
        graph.addWire(store, furnaces, Kind.ENERGY);
        change(graph, graph.addWire(store, crusherA, Kind.ITEM), List.of("minecraft:cobblestone"), 0, 0);
        change(graph, graph.addWire(store, crusherB, Kind.ITEM), List.of("minecraft:cobblestone"), 0, 0);
        graph.addWire(furnaces, store, Kind.ITEM);
        graph.addWire(crusherA, store, Kind.ITEM);
        graph.addWire(crusherB, store, Kind.ITEM);
        change(graph, graph.addWire(store, east, Kind.FLUID), List.of("minecraft:lava"), 0, 0);
        var status = WireStore.get(player.server).status(player.getUUID());
        status.put(wire(graph, mob, store, Kind.ITEM).id(), Status.MOVING);
        status.put(wire(graph, crop, store, Kind.ITEM).id(), Status.NOTHING_TO_MOVE);
        status.put(wire(graph, store, furnaces, Kind.ITEM).id(), Status.FULL);
        status.put(wire(graph, store, east, Kind.FLUID).id(), Status.UNLOADED);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.LAVA_BUCKET));
        player.getInventory().setItem(9, new ItemStack(Items.RAW_IRON, 12));
    }

    private static int box(WireGraph graph, String name, int x, int y, BlockPos at, String... blocks) {
        List<UUID> nodes = new ArrayList<>();

        for (var i = 0; i < blocks.length; i++) {
            var node = new NodeRef(UUID.randomUUID(), ResourceLocation.withDefaultNamespace("overworld"), at.offset(i, 0, 0), Direction.UP,
                    ResourceLocation.parse(blocks[i]), false);
            graph.addNode(node);
            nodes.add(node.id());
        }

        Box made = blocks.length > 1 ? graph.group(nodes.stream().map(n -> graph.boxOf(n).id()).toList(), name) : graph.boxOf(nodes.getFirst()).withName(name);
        graph.putBox(made.at(x, y));
        return made.id();
    }

    private static void change(WireGraph graph, Wire w, List<String> filter, long keep, int priority) {
        graph.updateWire(new Wire(w.id(), w.from(), w.to(), w.kind(), filter, false, keep, priority, Split.EVEN, true, w.fromSide(), w.toSide()));
    }

    private static Wire wire(WireGraph graph, int from, int to, Kind kind) {
        return graph.wires().values().stream().filter(w -> w.from() == from && w.to() == to && w.kind() == kind).findFirst().orElse(null);
    }

    private static Wire wireOf(Minecraft mc, int from, int to) {
        return wire(screen(mc).devData().graph(), from, to, Kind.ITEM);
    }

    private static Wire first(Minecraft mc) {
        return screen(mc).devData().graph().wires().values().iterator().next();
    }

    private interface OnServer {
        void run(WireGraph graph, ServerPlayer player) throws Exception;
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayers().getFirst();
                task.run(WireStore.get(server).graph(player.getUUID()), player);
            } catch (Throwable t) {
                LOG.error("wires check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    // ---- what is on screen

    private static WiresScreen screen(Minecraft mc) {
        return (WiresScreen) mc.screen;
    }

    private static List<AbstractWidget> widgets(Minecraft mc) {
        return mc.screen.children().stream().filter(c -> c instanceof AbstractWidget w && w.visible).map(c -> (AbstractWidget) c).toList();
    }

    private static AbstractWidget widget(Minecraft mc, String key) {
        var name = net.minecraft.client.resources.language.I18n.get(key);
        return widgets(mc).stream().filter(w -> w.getMessage().getString().equals(name)).findFirst().orElseThrow(() -> new IllegalStateException("no " + key));
    }

    private static void fits(Minecraft mc, String where) {
        record Area(String name, int x, int y, int w, int h) {
        }

        List<Area> areas = new ArrayList<>();
        List<String> wrong = new ArrayList<>(screen(mc).devLabelsCut());
        widgets(mc).forEach(w -> areas.add(new Area(w.getMessage().getString(), w.getX(), w.getY(), w.getWidth(), w.getHeight())));
        screen(mc).devAreas().forEach(a -> areas.add(new Area("area", a[0], a[1], a[2], a[3])));

        if (widgets(mc).size() < 5)
            wrong.add("only " + widgets(mc).size() + " widgets");

        for (var i = 0; i < areas.size(); i++) {
            var a = areas.get(i);

            if (a.name.startsWith("foxstweaks."))
                wrong.add("no text for " + a.name);

            if (a.w <= 0 || a.h <= 0 || a.x < 0 || a.y < 0 || a.x + a.w > mc.screen.width || a.y + a.h > mc.screen.height)
                wrong.add("off screen: " + a);

            for (var b : areas.subList(i + 1, areas.size()))
                if (a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h)
                    wrong.add("overlap: " + a + " and " + b);
        }

        check(where + ": all on screen, nothing overlaps", wrong.isEmpty(), String.join("; ", wrong));
    }

    private static double[] centre(AbstractWidget w) {
        return new double[] { w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0 };
    }

    private static double[] corner(AbstractWidget w) {
        return plus(new double[] { w.getX(), w.getY() }, 9, 9);
    }

    private static double[] middle(double[] a, double[] b) {
        return new double[] { (a[0] + b[0]) / 2, (a[1] + b[1]) / 2 };
    }

    /** That many chart units from the middle of a box, whatever the zoom. */
    private static double[] near(Minecraft mc, int box, double x, double y) {
        double[] middle = screen(mc).devBox(box, false), port = screen(mc).devBox(box, true);
        var zoom = (port[0] - middle[0]) / 64;
        return plus(middle, x * zoom, y * zoom);
    }

    private static double[] plus(double[] a, double x, double y) {
        return new double[] { a[0] + x, a[1] + y };
    }

    // ---- real input, through the handlers GLFW itself calls

    private static void scale(Minecraft mc, int scale) {
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void at(Minecraft mc, double[] point) throws Exception {
        var window = mc.getWindow();
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, window.getWindow(), point[0] * window.getScreenWidth() / window.getGuiScaledWidth(),
                point[1] * window.getScreenHeight() / window.getGuiScaledHeight());
    }

    /** Where it points at nothing. */
    private static void away(Minecraft mc) throws Exception {
        at(mc, new double[] { 3, 3 });
    }

    private static void press(Minecraft mc, int button, boolean down) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, down ? 1 : 0, 0);
    }

    private static void click(Minecraft mc, double[] point) throws Exception {
        at(mc, point);
        press(mc, 0, true);
        press(mc, 0, false);
    }

    private static void scroll(Minecraft mc, double by) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), 0.0, by);
    }

    private static void key(Minecraft mc, int key) {
        var window = mc.getWindow().getWindow();
        var scan = GLFW.glfwGetKeyScancode(key);
        mc.keyboardHandler.keyPress(window, key, scan, 1, 0);
        mc.keyboardHandler.keyPress(window, key, scan, 0, 0);
    }

    /** Both events of each letter, as a keyboard sends them: a key bound to the letter must not act. */
    private static void type(Minecraft mc, String text) throws Exception {
        var method = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("charTyped", long.class, int.class, int.class);
        method.setAccessible(true);

        for (var c : text.toCharArray()) {
            if (Character.isLetter(c))
                key(mc, Character.toUpperCase(c));

            method.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), (int) c, 0);
        }
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Wires check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wires-shot-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the wires report", e);
        }

        mc.stop();
    }

    private WiresShot() {
    }
}
