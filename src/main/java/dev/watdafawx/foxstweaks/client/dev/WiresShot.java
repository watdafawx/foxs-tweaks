package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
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
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only check of the wiring chart; {@code build.bat runWiresShot} (game dir {@code run-wires-gui/}). Builds a base
 * of real blocks and nodes, then works the chart with real mouse and key events and compares with what the server saved; the
 * statuses are the engine's own. Last it places two nodes by hand, wires them in the chart and watches items arrive. Writes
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
    private static int mob, crop, store, furnaces, crusherA, crusherB, east, face, sorter;
    private static UUID faceNode;
    private static BlockPos base, from, to;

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
            mc.getWindow().setWindowed(1920, 1080);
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
        step(40, mc -> server(mc, WiresShot::seed));
        step(20, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(5, mc -> {
            check("the snapshot opens the chart", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            mc.resizeDisplay();
            away(mc);
        });

        // ---- the overview
        shot("a1-overview", true);
        step(1, mc -> {
            check("the client has its own copy of the graph", screen(mc).devData().graph() != WireStore.get(mc.getSingleplayerServer()).graph(mc.player.getUUID()), "same object");
            double a = screen(mc).devPlace(mob)[0], b = screen(mc).devPlace(store)[0], c = screen(mc).devPlace(furnaces)[0];
            check("boxes lie in columns by flow", a < b && b < c && screen(mc).devPlace(crop)[0] == a && screen(mc).devPlace(crusherB)[0] == c && screen(mc).devPlace(east)[0] == c, a + " " + b + " " + c);
            check("wires that run back are not drawn", screen(mc).devLine(store, furnaces) != null && screen(mc).devLine(furnaces, store) == null, "drawn");
            check("a full target and an unloaded one need attention", screen(mc).devTroubles() == 2, statuses(mc));
            tidyLook(mc, "overview");
        });
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.show_all"))));
        step(2, mc -> {
            check("Show every wire draws them", screen(mc).devLine(furnaces, store) != null, "not drawn");
            away(mc);
        });
        shot("a2-every-wire", true);
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.show_all"))));
        step(2, mc -> {
            check("and hides them again", screen(mc).devLine(furnaces, store) == null, "drawn");
            at(mc, screen(mc).devBox(store, false));
        });
        shot("a3-pointing-at-a-box", false);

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
        step(2, mc -> {
            check("the new wire is selected", wireOf(mc, mob, crusherA) != null && screen(mc).devWire() == wireOf(mc, mob, crusherA).id(), "" + screen(mc).devWire());
            check("the overview stays, for the next wire", screen(mc).devFocus() < 0, "" + screen(mc).devFocus());
            tidyLook(mc, "a wire past a column");
        });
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
            check("Escape in a field only leaves the field", mc.screen instanceof WiresScreen && screen(mc).devWire() >= 0, String.valueOf(mc.screen));
            click(mc, centre(screen(mc).devField("keep")));
        });
        step(2, mc -> type(mc, "2x56"));
        step(12, mc -> click(mc, centre(starting(mc, "\u2190"))));
        saved("leaving the keep field saves it, digits only", g -> wire(g, mob, crusherA, Kind.ITEM).keep() == 256);
        step(2, mc -> {
            check("the wire panel leads back to its box", screen(mc).devFocus() == mob && screen(mc).devWire() < 0, screen(mc).devFocus() + ", " + screen(mc).devWire());
            key(mc, GLFW.GLFW_KEY_ESCAPE);
        });
        step(2, mc -> check("Escape goes from a box to the overview", mc.screen instanceof WiresScreen && screen(mc).devFocus() < 0, String.valueOf(mc.screen)));

        // ---- one box up close
        step(3, mc -> click(mc, screen(mc).devBox(store, false)));
        step(3, mc -> {
            check("clicking a box shows it up close", screen(mc).devFocus() == store && screen(mc).devSelected().equals(Set.of(store)), "" + screen(mc).devFocus());
            var graph = screen(mc).devData().graph();
            var wrong = graph.wires().values().stream().filter(w -> w.from() == store || w.to() == store).filter(w -> {
                var lane = screen(mc).devLane(w.id());
                return lane == null || lane[0] < screen(mc).devHub()[0] != (w.to() == store) || Math.abs(lane[1] - screen(mc).devNeighbour(w.id())[1]) > 0.5;
            }).toList();
            check("every wire has a straight lane, left what comes in, right what goes out", wrong.isEmpty(), wrong.toString());
            away(mc);
        });
        shot("c1-box-up-close", true);
        step(4, mc -> click(mc, screen(mc).devLane(wireOf(mc, store, furnaces).id())));
        step(2, mc -> {
            check("clicking a lane edits that wire", screen(mc).devWire() == wireOf(mc, store, furnaces).id() && screen(mc).devFocus() == store, "" + screen(mc).devWire());
            away(mc);
        });
        shot("c2-full-wire", true);
        step(4, mc -> click(mc, centre(screen(mc).devFromSide())));
        shot("c3-side-list", false);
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
        step(25, mc -> click(mc, plus(centre(widget(mc, "foxstweaks.wires.gui.enabled")), -6, 0)));
        saved("and on again", g -> wire(g, store, furnaces, Kind.ITEM).enabled());
        step(3, mc -> click(mc, screen(mc).devNeighbour(wireOf(mc, store, furnaces).id())));
        step(2, mc -> {
            check("clicking a neighbour goes to that box", screen(mc).devFocus() == furnaces && screen(mc).devWire() < 0, "" + screen(mc).devFocus());
            click(mc, plus(screen(mc).devHub(), 0, 31 - screen(mc).devHub()[1]));
        });
        step(2, mc -> {
            check("clicking empty space goes back to the overview", screen(mc).devFocus() < 0, "" + screen(mc).devFocus());
            click(mc, screen(mc).devLine(store, furnaces));
        });
        step(2, mc -> {
            check("clicking a line opens its wire up close", screen(mc).devFocus() == store && screen(mc).devWire() == wireOf(mc, store, furnaces).id(), screen(mc).devFocus() + ", " + screen(mc).devWire());
            click(mc, centre(widget(mc, "foxstweaks.wires.gui.back")));
        });
        step(2, mc -> {
            check("so does the Overview button", screen(mc).devFocus() < 0 && screen(mc).devSelected().isEmpty(), "" + screen(mc).devFocus());
            at(mc, screen(mc).devTrouble(0));
        });
        step(2, mc -> check("pointing at a problem lights its wire", screen(mc).devHot() >= 0, "" + screen(mc).devHot()));
        shot("c5-problem-hover", false);
        step(2, mc -> {
            var hot = screen(mc).devHot();
            click(mc, screen(mc).devTrouble(0));
            check("clicking a problem opens its wire", hot >= 0 && screen(mc).devWire() == hot && screen(mc).devFocus() >= 0, hot + ", " + screen(mc).devWire());
        });

        // ---- wiring from up close
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> click(mc, screen(mc).devBox(crop, false)));
        step(2, mc -> click(mc, screen(mc).devAdd(false)));
        step(2, mc -> {
            check("Wire to asks for the other box", screen(mc).devPicking(), "no");
            at(mc, screen(mc).devBox(furnaces, false));
        });
        shot("c6-choosing-a-target", true);
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> {
            check("Escape there goes back to the box", !screen(mc).devPicking() && screen(mc).devFocus() == crop, "" + screen(mc).devFocus());
            click(mc, screen(mc).devAdd(true));
        });
        step(12, mc -> click(mc, screen(mc).devBox(mob, false)));
        saved("Wire from makes a wire into the box", g -> wire(g, mob, crop, Kind.ITEM) != null);
        step(2, mc -> {
            check("and shows it up close", screen(mc).devFocus() == crop && screen(mc).devWire() == wireOf(mc, mob, crop).id(), "" + screen(mc).devFocus());
            key(mc, GLFW.GLFW_KEY_DELETE);
        });
        step(3, mc -> {
            at(mc, screen(mc).devHub());
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, screen(mc).devNeighbour(wireOf(mc, crop, store).id())));
        shot("c7-pulling-up-close", false);
        step(12, mc -> press(mc, 0, false));
        saved("Delete removed the wire; a box dragged onto its neighbour adds the next kind",
                g -> wire(g, mob, crop, Kind.ITEM) == null && wire(g, crop, store, Kind.FLUID) != null);
        step(12, mc -> key(mc, GLFW.GLFW_KEY_DELETE));
        saved("Delete takes it away again", g -> wire(g, crop, store, Kind.FLUID) == null && wire(g, crop, store, Kind.ITEM) != null);
        step(3, mc -> {
            WiresScreen.devShift = true;
            click(mc, screen(mc).devNeighbour(wireOf(mc, crop, store).id()));
            WiresScreen.devShift = false;
        });
        step(2, mc -> {
            check("Shift+click up close picks a neighbour too", screen(mc).devSelected().equals(Set.of(crop, store)), "" + screen(mc).devSelected());
            key(mc, GLFW.GLFW_KEY_ESCAPE);
        });

        // ---- boxes the player moves stay there
        step(3, mc -> {
            seen = screen(mc).devPlace(mob);
            at(mc, screen(mc).devBox(crop, false));
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, near(mc, crop, 5, 20)));
        step(1, mc -> press(mc, 0, false));
        step(12, mc -> {
            check("moving a box does not open it", screen(mc).devFocus() < 0, "" + screen(mc).devFocus());
            check("problems do not blink after a change", screen(mc).devTroubles() == 2, statuses(mc));
        });
        saved("a dragged box is saved, the others are not", g -> g.boxes().values().stream().filter(WireGraph::placedByHand).map(Box::id).toList().equals(List.of(crop)));
        step(1, mc -> {
            placed = screen(mc).devPlace(crop);
            check("the others stay", screen(mc).devPlace(mob)[0] == seen[0] && screen(mc).devPlace(mob)[1] == seen[1], "moved");
            key(mc, GLFW.GLFW_KEY_ESCAPE);
        });
        step(20, mc -> {
            check("Escape on the overview closes the chart", mc.screen == null, String.valueOf(mc.screen));
            server(mc, WiresShot::newcomer);
        });
        step(15, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(1, mc -> {
            check("a new box and a new visit leave it there", same(screen(mc).devPlace(crop), placed), screen(mc).devPlace(crop)[0] + ", " + screen(mc).devPlace(crop)[1]);
            tidyLook(mc, "a moved box and a new one");
            away(mc);
        });
        shot("d1-moved-box", true);
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.tidy"))));
        saved("Tidy arranges every box", g -> g.boxes().values().stream().noneMatch(WireGraph::placedByHand));
        step(2, mc -> {
            check("also the one that was moved", !same(screen(mc).devPlace(crop), placed), "still there");
            tidyLook(mc, "after Tidy");
            away(mc);
        });
        shot("d2-tidied", true);
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.untidy"))));
        saved("Undo tidy puts it back", g -> g.boxes().get(crop).x() == (int) placed[0] && g.boxes().get(crop).y() == (int) placed[1]);
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.tidy"))));

        // ---- the rectangle, Shift+click, then group
        step(3, mc -> {
            at(mc, near(mc, crusherA, 82, -24));
            press(mc, 0, true);
        });
        step(4, mc -> at(mc, near(mc, crusherA, 20, 5)));
        shot("d3-rectangle", false);
        step(3, mc -> {
            at(mc, near(mc, crusherA, 20, 5));
            press(mc, 0, false);
        });
        step(2, mc -> check("a rectangle selects what it touches", screen(mc).devSelected().equals(Set.of(crusherA)) && screen(mc).devFocus() < 0, "" + screen(mc).devSelected()));
        step(3, mc -> {
            WiresScreen.devShift = true;
            click(mc, screen(mc).devBox(crusherB, false));
            WiresScreen.devShift = false;
            away(mc);
        });
        step(2, mc -> check("Shift+click adds a box", screen(mc).devSelected().equals(Set.of(crusherA, crusherB)), "" + screen(mc).devSelected()));
        shot("d4-two-picked", true);
        step(12, mc -> key(mc, GLFW.GLFW_KEY_G));
        saved("G groups them and keeps one wire each way", g -> g.boxes().values().stream().filter(b -> b.nodes().size() == 2 && b.id() > east)
                .anyMatch(b -> wire(g, store, b.id(), Kind.ITEM) != null && wire(g, b.id(), store, Kind.ITEM) != null));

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
        shot("d5-grouped-and-renamed", true);

        // ---- groups of different blocks, AE2 interface
        step(5, mc -> click(mc, screen(mc).devBox(store, false)));
        step(12, mc -> click(mc, centre(widget(mc, "block.minecraft.shulker_box"))));
        saved("a mixed group takes the chosen icon", g -> g.boxes().get(store).icon().equals("minecraft:shulker_box"));
        step(3, mc -> away(mc));
        shot("e1-mixed-group", true);
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));

        if (net.neoforged.fml.ModList.get().isLoaded("ae2")) {
            step(5, mc -> click(mc, screen(mc).devBox(face, false)));
            step(2, mc -> away(mc));
            shot("e2-interface", true);
            step(45, mc -> click(mc, plus(corner(widget(mc, "foxstweaks.wires.gui.storage")), 0, -3)));
            saved("the storage network switch stays off, the node does not undo it", g -> !g.nodes().get(faceNode).storageNetwork());
            step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        }

        // ---- undo a group
        step(3, mc -> click(mc, screen(mc).devBox(furnaces, false)));
        step(12, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.ungroup"))));
        saved("Ungroup gives every node its own box", g -> !g.boxes().containsKey(furnaces) && g.boxes().values().stream().filter(b -> b.nodes().size() == 1).count() >= 5);
        step(3, mc -> {
            check("and shows the overview", screen(mc).devFocus() < 0, "" + screen(mc).devFocus());
            tidyLook(mc, "after ungrouping");
            click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit")));
        });

        // ---- the view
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
        step(3, mc -> {
            at(mc, new double[] { 200, 150 });
            scroll(mc, 1);
            scroll(mc, 1);
        });
        shot("f1-zoomed-in", true);

        // ---- a long chain with a loop, and a box with many wires
        step(5, mc -> server(mc, WiresShot::more));
        step(25, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(10, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(3, mc -> {
            click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit")));
            away(mc);
        });
        step(2, mc -> tidyLook(mc, "a chain of six with a loop, and a box that feeds fourteen"));
        shot("f2-big-base", true);
        step(3, mc -> click(mc, screen(mc).devBox(sorter, false)));
        step(3, mc -> {
            var last = screen(mc).devData().graph().wires().values().stream().filter(w -> w.from() == sorter).toList().getLast().id();
            check("many wires do not all fit", screen(mc).devLane(last) == null, "all shown");
            at(mc, plus(screen(mc).devHub(), 90, 0));
            for (var i = 0; i < 20; i++)
                scroll(mc, -1);
            seen = new double[] { last };
        });
        step(2, mc -> check("the wheel reaches the last one", screen(mc).devLane((int) seen[0]) != null, "not shown"));
        shot("f3-many-wires", true);

        // ---- every size and theme
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(5, mc -> server(mc, WiresShot::fewer));
        step(25, mc -> {
        });

        for (var scale : new int[] { 4, 3, 2 })
            for (var look : List.of("dark", "light", "glass")) {
                step(3, mc -> {
                    FoxKit.PREFS.saveThemeMode(look.equals("light") ? GuiKitTheme.Mode.LIGHT : GuiKitTheme.Mode.DARK);
                    FoxKit.PREFS.saveGlass(look.equals("glass"));
                    scale(mc, scale);
                    away(mc);
                });
                step(2, mc -> tidyLook(mc, "scale " + scale));
                shot("g-scale" + scale + "-" + look + "-1-overview", true);
                step(2, mc -> click(mc, screen(mc).devBox(store, false)));
                step(2, mc -> away(mc));
                shot("g-scale" + scale + "-" + look + "-2-box", true);
                step(2, mc -> {
                    var lane = screen(mc).devData().graph().wires().values().stream().filter(w -> w.from() == store && !w.filter().isEmpty() && screen(mc).devLane(w.id()) != null).findFirst().orElseThrow();
                    click(mc, screen(mc).devLane(lane.id()));
                });
                step(2, mc -> away(mc));
                shot("g-scale" + scale + "-" + look + "-3-wire", true);
                step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
            }

        step(5, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            scale(mc, 3);
        });

        // ---- the whole way: nodes put on blocks by hand, a wire from the chart, items that move
        step(10, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(30, mc -> server(mc, WiresShot::twoBarrels));
        step(5, mc -> look(mc, from));
        step(10, mc -> use(mc));
        step(5, mc -> look(mc, to));
        step(10, mc -> use(mc));
        step(1, mc -> server(mc, (graph, player) -> check("the node item puts nodes on both barrels",
                graph.nodes().values().stream().map(NodeRef::pos).collect(java.util.stream.Collectors.toSet()).equals(Set.of(from, to)), graph.nodes().values().toString())));
        step(10, mc -> look(mc, from.offset(2, 0, 0)));
        step(1, mc -> check("shaders are on, if Iris is there", shaders(), "off"));
        shot("h1-node-frames", false);
        step(3, mc -> mc.player.getInventory().selected = 1);
        step(10, mc -> use(mc));
        step(5, mc -> {
            check("the wire tool opens the chart", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            mob = boxAt(mc, from);
            store = boxAt(mc, to);
            at(mc, screen(mc).devBox(mob, true));
            press(mc, 0, true);
        });
        step(2, mc -> at(mc, screen(mc).devBox(store, false)));
        step(45, mc -> press(mc, 0, false));
        step(3, mc -> server(mc, (graph, player) -> {
            int left = count(player, from), arrived = count(player, to);
            check("a wire made in the chart moves items, none lost", arrived > 0 && left > 0 && left + arrived == 27 * 64, left + " + " + arrived);
        }));
        step(3, mc -> {
            check("the chart says so", screen(mc).devData().status().get(wireOf(mc, mob, store).id()) == Status.MOVING, statuses(mc));
            click(mc, screen(mc).devBox(mob, false));
        });
        step(3, mc -> away(mc));
        shot("h2-moving", true);
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.show"))));
        step(8, mc -> {
            check("Show closes the chart and marks the block", mc.screen == null && dev.watdafawx.foxstweaks.client.wires.WireHighlight.isHighlighted(mc.level.dimension().location(), from), String.valueOf(mc.screen));
            look(mc, from.offset(2, 0, 0));
        });
        shot("h3-show-in-world", false);

        // ---- nothing left
        step(25, mc -> server(mc, (graph, player) -> clear(player)));
        step(10, mc -> PacketDistributor.sendToServer(new WireNetwork.Request(true)));
        step(3, mc -> away(mc));
        shot("i1-empty", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(1, mc -> check("Escape closes the empty chart", mc.screen == null, String.valueOf(mc.screen)));
    }

    private static double[] placed;

    private static boolean same(double[] a, double[] b) {
        return Math.abs(a[0] - b[0]) < 1.01 && Math.abs(a[1] - b[1]) < 1.01;
    }

    /** No box on another, no line under a box. */
    private static void tidyLook(Minecraft mc, String where) {
        var mess = screen(mc).devMess();
        check(where + ": no box covers a box or a wire", mess.isEmpty(), mess.toString());
    }

    private static String statuses(Minecraft mc) {
        return screen(mc).devData().status() + " of " + screen(mc).devData().graph().wires().values();
    }

    private static int boxAt(Minecraft mc, BlockPos pos) {
        var graph = screen(mc).devData().graph();
        return graph.boxOf(graph.nodes().values().stream().filter(n -> n.pos().equals(pos)).findFirst().orElseThrow().id()).id();
    }

    private static boolean shaders() throws Exception {
        if (!net.neoforged.fml.ModList.get().isLoaded("iris"))
            return true;

        var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
        return (boolean) api.getMethod("isShaderPackInUse").invoke(api.getMethod("getInstance").invoke(null));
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
        // Slow enough that the storage lasts for the whole check.
        dev.watdafawx.foxstweaks.ServerConfig.WIRES_ITEMS_PER_OP.set(1);
        player.serverLevel().setDayTime(5000);
        base = player.blockPosition().offset(0, 0, 6);
        mob = box(player, "Mob farms", 0, Blocks.HOPPER, Blocks.HOPPER, Blocks.HOPPER);
        crop = box(player, "", 4, Blocks.COMPOSTER);
        store = box(player, "Storage", 6, Blocks.BARREL, Blocks.BARREL, Blocks.CHEST, Blocks.SHULKER_BOX);
        furnaces = box(player, "Iron machines", 11, Blocks.FURNACE, Blocks.FURNACE, Blocks.FURNACE);
        crusherA = box(player, "Crusher A", 15, Blocks.DROPPER);
        crusherB = box(player, "", 17, Blocks.DISPENSER);
        var far = new NodeRef(UUID.randomUUID(), ResourceLocation.withDefaultNamespace("overworld"), base.offset(9000, 0, 0), Direction.UP,
                ResourceLocation.withDefaultNamespace("barrel"), false);
        graph.addNode(far);
        east = graph.boxOf(far.id()).id();
        graph.putBox(graph.boxes().get(east).withName("East storage"));

        for (var i = 0; i < 3; i++) {
            fill(player, i, 0, new ItemStack(Items.ROTTEN_FLESH, 64), 5);
            // Full, and never lit: cobblestone is no fuel.
            fill(player, 11 + i, 0, new ItemStack(Items.RAW_IRON, 64), 1);
            fill(player, 11 + i, 1, new ItemStack(Items.COBBLESTONE, 64), 1);
        }

        fill(player, 6, 0, new ItemStack(Items.COBBLESTONE, 64), 6);
        fill(player, 7, 0, new ItemStack(Items.RAW_IRON, 64), 6);

        if (net.neoforged.fml.ModList.get().isLoaded("ae2")) {
            face = box(player, "", 20, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:interface")));
            faceNode = graph.boxes().get(face).nodes().getFirst();
        }

        graph.addWire(mob, store, Kind.ITEM);
        graph.addWire(crop, store, Kind.ITEM);
        change(graph, graph.addWire(store, furnaces, Kind.ITEM), List.of("minecraft:raw_iron", "minecraft:coal", "#c:ores"), 64, 3);
        graph.addWire(store, furnaces, Kind.ENERGY);
        change(graph, graph.addWire(store, crusherA, Kind.ITEM), List.of("minecraft:cobblestone"), 0, 0);
        change(graph, graph.addWire(store, crusherB, Kind.ITEM), List.of("minecraft:cobblestone"), 0, 0);
        graph.addWire(furnaces, store, Kind.ITEM);
        graph.addWire(crusherA, store, Kind.ITEM);
        graph.addWire(crusherB, store, Kind.ITEM);
        change(graph, graph.addWire(store, east, Kind.ITEM), List.of("minecraft:raw_iron"), 0, 0);
        change(graph, graph.addWire(store, east, Kind.FLUID), List.of("minecraft:lava"), 0, 0);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.LAVA_BUCKET));
        player.getInventory().setItem(9, new ItemStack(Items.RAW_IRON, 12));
    }

    /** Places the blocks in a row, each with a real node, and makes one box of them. */
    private static int box(ServerPlayer player, String name, int at, Block... blocks) {
        var graph = WireStore.get(player.server).graph(player.getUUID());
        List<Integer> parts = new ArrayList<>();

        for (var block : blocks) {
            var pos = base.offset(at++, 0, 0);
            player.serverLevel().setBlockAndUpdate(pos, block.defaultBlockState());
            var result = WireNodePlacement.place(player.serverLevel(), pos, Direction.UP, player.getUUID());

            if (result != WireNodePlacement.Result.OK)
                throw new IllegalStateException(block + ": " + result);

            parts.add(graph.boxOf(WireNodePlacement.findAt(player.serverLevel(), pos).getUUID()).id());
        }

        if (parts.size() > 1)
            return graph.group(parts, name).id();

        graph.putBox(graph.boxes().get(parts.getFirst()).withName(name));
        return parts.getFirst();
    }

    private static void fill(ServerPlayer player, int at, int slot, ItemStack stack, int stacks) {
        var container = (Container) player.serverLevel().getBlockEntity(base.offset(at, 0, 0));

        for (var i = 0; i < stacks; i++)
            container.setItem(slot + i, stack.copy());
    }

    private static int count(ServerPlayer player, BlockPos pos) {
        return ((Container) player.serverLevel().getBlockEntity(pos)).countItem(Items.COBBLESTONE);
    }

    private static void newcomer(WireGraph graph, ServerPlayer player) {
        box(player, "", 22, Blocks.CHEST);
    }

    private static final List<UUID> EXTRA = new ArrayList<>();

    private static int ghost(WireGraph graph, String name, String block) {
        var node = new NodeRef(UUID.randomUUID(), ResourceLocation.withDefaultNamespace("overworld"), base.offset(EXTRA.size(), 0, 5), Direction.UP,
                ResourceLocation.withDefaultNamespace(block), false);
        graph.addNode(node);
        EXTRA.add(node.id());
        var box = graph.boxOf(node.id());
        graph.putBox(box.withName(name));
        return box.id();
    }

    private static void more(WireGraph graph, ServerPlayer player) {
        var chain = new ArrayList<Integer>();

        for (var i = 1; i <= 6; i++)
            chain.add(ghost(graph, "Step " + i, "blast_furnace"));

        for (var i = 1; i < 6; i++)
            graph.addWire(chain.get(i - 1), chain.get(i), Kind.ITEM);

        // Back into the chain, and past most of it.
        graph.addWire(chain.get(5), chain.get(1), Kind.ITEM);
        graph.addWire(chain.get(0), chain.get(4), Kind.ENERGY);
        sorter = ghost(graph, "Sorter", "barrel");
        graph.addWire(store, sorter, Kind.ITEM);

        for (var i = 1; i <= 14; i++)
            graph.addWire(sorter, ghost(graph, "Bin " + i, "chest"), Kind.ITEM);
    }

    private static void fewer(WireGraph graph, ServerPlayer player) {
        EXTRA.forEach(graph::removeNode);
    }

    private static void clear(ServerPlayer player) {
        var graph = WireStore.get(player.server).graph(player.getUUID());
        player.serverLevel().getEntitiesOfClass(WireNodeEntity.class, new net.minecraft.world.phys.AABB(base).inflate(40)).forEach(n -> n.discard());
        List.copyOf(graph.nodes().keySet()).forEach(graph::removeNode);
    }

    private static void twoBarrels(WireGraph graph, ServerPlayer player) {
        clear(player);

        for (var i = 0; i < 24; i++) {
            // Emptied first, or everything would lie on the ground in the picture.
            if (player.serverLevel().getBlockEntity(base.offset(i, 0, 0)) instanceof Container container)
                container.clearContent();

            player.serverLevel().setBlockAndUpdate(base.offset(i, 0, 0), Blocks.AIR.defaultBlockState());
        }

        dev.watdafawx.foxstweaks.ServerConfig.WIRES_ITEMS_PER_OP.set(64);
        from = base.offset(-2, 0, -3);
        to = base.offset(2, 0, -3);
        player.serverLevel().setBlockAndUpdate(from, Blocks.BARREL.defaultBlockState());
        player.serverLevel().setBlockAndUpdate(to, Blocks.BARREL.defaultBlockState());

        for (var i = 0; i < 27; i++)
            ((Container) player.serverLevel().getBlockEntity(from)).setItem(i, new ItemStack(Items.COBBLESTONE, 64));

        player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 2));
        player.getInventory().setItem(1, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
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

    private static AbstractWidget starting(Minecraft mc, String text) {
        return widgets(mc).stream().filter(w -> w.getMessage().getString().startsWith(text)).findFirst().orElseThrow(() -> new IllegalStateException("no " + text));
    }

    private static void fits(Minecraft mc, String where) {
        record Area(String name, int x, int y, int w, int h) {
        }

        List<Area> areas = new ArrayList<>();
        List<String> wrong = new ArrayList<>(screen(mc).devLabelsCut());
        widgets(mc).forEach(w -> areas.add(new Area(w.getMessage().getString(), w.getX(), w.getY(), w.getWidth(), w.getHeight())));
        screen(mc).devAreas().forEach(a -> areas.add(new Area("area", a[0], a[1], a[2], a[3])));

        if (widgets(mc).size() < 2)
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

    /** Turns to a block from where the player stands. */
    private static void look(Minecraft mc, BlockPos pos) {
        mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, net.minecraft.world.phys.Vec3.atCenterOf(pos));
    }

    /** A right click in the world. */
    private static void use(Minecraft mc) throws Exception {
        press(mc, 1, true);
        press(mc, 1, false);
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
