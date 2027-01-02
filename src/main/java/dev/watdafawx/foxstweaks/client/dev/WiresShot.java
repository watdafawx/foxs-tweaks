package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.wires.WiresClient;
import dev.watdafawx.foxstweaks.client.wires.WireSettingsScreen;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.dev.WireLevelsCheck;
import dev.watdafawx.foxstweaks.dev.WiresCheck;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNet;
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
 * statuses are the engine's own. Then it places two nodes by hand, wires them in the chart and watches items arrive, and goes
 * on to speed levels and to shared networks with a second client. Writes {@code foxstweaks-wires-shot-check.txt} and quits.
 * These four are parts that also run alone ({@link #PARTS}; the report's name then says which). Needs no other mod; with AE2
 * it also shows that mod's skin.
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
        // Recipe and advancement toasts would hide what is at the right in the pictures.
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            // No cheats: they make the host an operator, who may edit every network.
            mc.createWorldOpenFlows().createFreshLevel("wires_" + System.currentTimeMillis(),
                    new LevelSettings("wires", GameType.CREATIVE, false, Difficulty.PEACEFUL, false, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !sized(mc) || --wait > 0)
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

    private static final List<String> PARTS = List.of("chart", "hands", "levels", "networks");

    /** Which parts to run ({@code -PwireShotChart} and so on, see scripts/checks.toml); with none asked for, all of them. */
    private static boolean part(String name) {
        return asked(name) || PARTS.stream().noneMatch(WiresShot::asked);
    }

    private static boolean asked(String part) {
        return Boolean.getBoolean("foxstweaks.wireShot." + part);
    }

    private static void script() {
        // Takes a minute to start, so early; it joins when it is told to.
        if (part("networks"))
            step(1, mc -> WiresGuest.launch(mc));

        if (part("chart"))
            chart();
        else
            setUp();

        if (part("hands"))
            hands();

        if (part("levels"))
            levels();

        if (part("networks"))
            networks();
    }

    /** What the chart part does first, for a run without it: every part builds its own blocks from {@link #base}. */
    private static void setUp() {
        step(40, mc -> server(mc, (graph, player) -> {
            player.serverLevel().setDayTime(5000);
            base = player.blockPosition().offset(0, 0, 6);
        }));
        step(5, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            mc.resizeDisplay();
            away(mc);
        });
    }

    /** The chart itself, worked over a made base: the overview, a wire's window, one box, moving and grouping, every size and theme. */
    private static void chart() {
        step(40, mc -> server(mc, WiresShot::seed));
        step(20, mc -> openChart());
        step(5, mc -> {
            check("the snapshot opens the chart", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            mc.resizeDisplay();
            away(mc);
        });

        // ---- the overview
        shot("a1-overview", true);
        window();
        step(1, mc -> {
            check("the client has its own copy of the graph", screen(mc).devData().graph() != WireStore.get(mc.getSingleplayerServer()).net(screen(mc).devData().info().id()).graph, "same object");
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

        // ---- its window: filters from the inventory and typed
        step(4, mc -> {
            check("the new wire opens its window over the chart", window(mc).devWire() == wireOf(mc, mob, crusherA).id(), String.valueOf(mc.screen));
            check("no filter is open to begin with", window(mc).devOpen() < 0, "" + window(mc).devOpen());
            click(mc, window(mc).devInventory(0));
        });
        step(2, mc -> {
            check("a click in the inventory makes a filter and opens it", window(mc).devOpen() == 0, "" + window(mc).devOpen());
            away(mc);
        });
        shot("b3-filter-from-inventory", true);
        saved("a stack of the inventory goes into the filter", g -> wire(g, mob, crusherA, Kind.ITEM).filter().equals(List.of("minecraft:cobblestone")));
        step(2, mc -> click(mc, part(mc, "typed")));
        step(2, mc -> type(mc, "#c:ingots"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        step(2, mc -> type(mc, "no_such_thing"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("a typed tag goes into the filter, a typo does not",
                g -> wire(g, mob, crusherA, Kind.ITEM).filter().equals(List.of("minecraft:cobblestone", "#c:ingots")));
        step(2, mc -> check("a typo is marked", ((io.github.watdafawx.foxui.KitEditBox) window(mc).dev("typed")).isInvalid(), "not marked"));
        shot("b4-filter-typo", true);

        // ---- amounts of one entry
        step(3, mc -> click(mc, window(mc).devEntry(1)));
        step(2, mc -> click(mc, part(mc, "own_keep")));
        step(2, mc -> type(mc, "1.5k"));
        step(12, mc -> click(mc, part(mc, "own_stock")));
        step(2, mc -> type(mc, "256"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("each entry has amounts of its own", g -> wire(g, mob, crusherA, Kind.ITEM).filters().slots().getFirst().get(1)
                .equals(new dev.watdafawx.foxstweaks.wires.WireFilter.Entry("#c:ingots", 1500, 256)));
        step(3, mc -> away(mc));
        shot("b5-own-amounts", true);
        step(3, mc -> at(mc, window(mc).devFilter(0)));
        shot("b6-filter-tooltip", false);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> {
            check("Escape closes the open filter first", mc.screen instanceof WireSettingsScreen && window(mc).devOpen() < 0, String.valueOf(mc.screen));
            click(mc, window(mc).devInventory(9));
        });
        step(2, mc -> {
            check("the next stack makes the next filter", window(mc).devOpen() == 1, "" + window(mc).devOpen());
            click(mc, window(mc).devInventory(9));
        });
        saved("and a second click takes it out again", g -> wire(g, mob, crusherA, Kind.ITEM).filters().slots().size() == 1);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- keep and stock
        step(2, mc -> click(mc, part(mc, "keep")));
        step(2, mc -> type(mc, "2x5"));
        step(5, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> {
            check("Escape in an amount drops what was typed", mc.screen instanceof WireSettingsScreen && wireOf(mc, mob, crusherA).keep() == 0, "" + wireOf(mc, mob, crusherA));
            click(mc, part(mc, "keep"));
        });
        step(2, mc -> type(mc, "2x56"));
        step(12, mc -> click(mc, part(mc, "stock")));
        saved("leaving the keep field saves it, digits only", g -> wire(g, mob, crusherA, Kind.ITEM).keep() == 256);
        step(2, mc -> type(mc, "10k"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("the stock is written short", g -> wire(g, mob, crusherA, Kind.ITEM).craft() == 10_000);

        // ---- batch and delay
        step(1, mc -> at(mc, part(mc, "delay")));
        step(12, mc -> scroll(mc, 1));
        saved("the wheel over the delay makes it longer", g -> wire(g, mob, crusherA, Kind.ITEM).pace().delay() == Tier.BASIC.ticks(Kind.ITEM) + 1);
        step(12, mc -> scroll(mc, -1));
        saved("back at the shortest it is not set at all", g -> wire(g, mob, crusherA, Kind.ITEM).pace().delay() == 0);
        step(20, mc -> at(mc, part(mc, "batch")));
        shot("b7-batch-tooltip", false);
        step(20, mc -> at(mc, part(mc, "keep")));
        shot("b8-keep-tooltip", false);

        // ---- the other way round
        step(12, mc -> click(mc, part(mc, "reverse")));
        saved("Reverse swaps keep and stock, for each entry too", g -> {
            var back = wire(g, crusherA, mob, Kind.ITEM);
            return back != null && back.keep() == 10_000 && back.craft() == 256 && back.filters().slots().getFirst().get(1).keep() == 256
                    && back.filters().slots().getFirst().get(1).stock() == 1500 && back.filters().slots().getFirst().getFirst().keep() < 0;
        });
        step(3, mc -> away(mc));
        shot("b9-reversed", true);
        step(12, mc -> click(mc, part(mc, "reverse")));
        saved("twice is as before", g -> wire(g, mob, crusherA, Kind.ITEM) != null && wire(g, mob, crusherA, Kind.ITEM).keep() == 256 && wire(g, mob, crusherA, Kind.ITEM).craft() == 10_000);
        step(3, mc -> click(mc, new double[] { 3, 3 }));
        step(2, mc -> {
            check("a click beside the window goes back to the chart", mc.screen instanceof WiresScreen && screen(mc).devFocus() < 0 && screen(mc).devWire() < 0, String.valueOf(mc.screen));
            click(mc, screen(mc).devBox(mob, false));
        });
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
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
        step(3, mc -> click(mc, part(mc, "tab1")));
        step(2, mc -> {
            check("a tab shows the other wire between the two", window(mc).devWire() == wire(screen(mc).devData().graph(), store, furnaces, Kind.ENERGY).id(), "" + window(mc).devWire());
            away(mc);
        });
        shot("c2b-power-wire", true);
        step(3, mc -> click(mc, part(mc, "tab0")));
        step(4, mc -> click(mc, part(mc, "from_side")));
        step(12, mc -> {
            check("the side button shows the block beside the window", window(mc).devPicking() == 0 && window(mc).dev("view") != null, "" + window(mc).devPicking());
            away(mc);
        });
        shot("c3-side-auto", true);
        step(4, mc -> click(mc, part(mc, "face_up")));
        step(12, mc -> away(mc));
        shot("c3b-side-picked", false);
        var around = new boolean[1];
        step(3, mc -> {
            around[0] = ClientConfig.WIRES_SIDE_NEIGHBOURS.get();
            click(mc, part(mc, "around"));
        });
        step(12, mc -> {
            check("the eye on the block's view turns the neighbours on and off, the side staying open",
                    ClientConfig.WIRES_SIDE_NEIGHBOURS.get() != around[0] && window(mc).devPicking() == 0, "" + window(mc).devPicking());
            away(mc);
        });
        shot("c3c-neighbours", false);
        step(3, mc -> click(mc, part(mc, "around")));
        step(3, mc -> check("and back", ClientConfig.WIRES_SIDE_NEIGHBOURS.get() == around[0], ""));
        step(10, mc -> away(mc));
        saved("a side is saved", g -> wire(g, store, furnaces, Kind.ITEM).fromSide().equals(java.util.Optional.of(Direction.UP)));
        step(3, mc -> click(mc, part(mc, "from_side")));
        step(3, mc -> check("the side button closes it again", window(mc).devPicking() < 0, "" + window(mc).devPicking()));
        step(12, mc -> click(mc, part(mc, "enabled")));
        saved("a wire is switched off", g -> !wire(g, store, furnaces, Kind.ITEM).enabled());
        step(4, mc -> away(mc));
        shot("c4-switched-off", true);
        step(25, mc -> click(mc, part(mc, "enabled")));
        saved("and on again", g -> wire(g, store, furnaces, Kind.ITEM).enabled());
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> {
            check("Escape goes from the window to the box", mc.screen instanceof WiresScreen && screen(mc).devFocus() == store && screen(mc).devWire() < 0, String.valueOf(mc.screen));
            click(mc, screen(mc).devNeighbour(wireOf(mc, store, furnaces).id()));
        });
        step(2, mc -> {
            check("clicking a neighbour goes to that box", screen(mc).devFocus() == furnaces && screen(mc).devWire() < 0, "" + screen(mc).devFocus());
            click(mc, screen(mc).devEmpty());
        });
        step(2, mc -> {
            check("clicking empty space goes back to the overview", screen(mc).devFocus() < 0, "" + screen(mc).devFocus());
            click(mc, screen(mc).devLine(store, furnaces));
        });
        step(2, mc -> {
            check("clicking a line opens its wire up close", screen(mc).devFocus() == store && screen(mc).devWire() == wireOf(mc, store, furnaces).id(), screen(mc).devFocus() + ", " + screen(mc).devWire());
            key(mc, GLFW.GLFW_KEY_ESCAPE);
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

        step(2, mc -> {
            seen = new double[] { screen(mc).devWire() };
            key(mc, GLFW.GLFW_KEY_ESCAPE);
            click(mc, centre(screen(mc).devAlarm()));
        });
        step(2, mc -> check("the warning above goes on to the next problem", screen(mc).devWire() >= 0 && screen(mc).devWire() != (int) seen[0], "" + screen(mc).devWire()));

        // ---- wiring from up close
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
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
        step(2, mc -> {
            check("Delete asks first", wireOf(mc, mob, crop) != null && window(mc).dev("delete").getMessage().getString().equals(text("wire.sure")), "did not");
            key(mc, GLFW.GLFW_KEY_DELETE);
        });
        step(3, mc -> {
            check("without another wire there the window closes", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            at(mc, screen(mc).devHub());
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, screen(mc).devNeighbour(wireOf(mc, crop, store).id())));
        shot("c7-pulling-up-close", false);
        step(12, mc -> press(mc, 0, false));
        saved("Delete removed the wire; a box dragged onto its neighbour adds the next kind",
                g -> wire(g, mob, crop, Kind.ITEM) == null && wire(g, crop, store, Kind.FLUID) != null);
        step(2, mc -> key(mc, GLFW.GLFW_KEY_DELETE));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_DELETE));
        saved("Delete takes it away again", g -> wire(g, crop, store, Kind.FLUID) == null && wire(g, crop, store, Kind.ITEM) != null);
        step(3, mc -> {
            check("and shows the other wire there", window(mc).devWire() == wireOf(mc, crop, store).id(), "" + window(mc).devWire());
            key(mc, GLFW.GLFW_KEY_ESCAPE);
        });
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
        step(15, mc -> openChart());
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
            at(mc, near(mc, crusherA, 53, -24));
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
        saved("G groups them and keeps one wire each way", g -> g.boxes().values().stream().filter(b -> b.nodes().size() == 2)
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
        step(10, mc -> openChart());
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
                step(2, mc -> click(mc, window(mc).devFilter(0)));
                step(2, mc -> away(mc));
                shot("g-scale" + scale + "-" + look + "-4-filter", true);
                step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
                step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
                step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
            }

        step(5, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(false);
            scale(mc, 3);
        });
    }

    /** The whole way: nodes put on blocks by hand, a wire from the chart, items that move. */
    private static void hands() {
        step(10, mc -> mc.setScreen(null));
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
        step(3, mc -> {
            mc.player.getInventory().selected = 1;
            mc.player.setXRot(-60);
        });
        step(10, mc -> use(mc));
        step(10, mc -> pick(mc, "Chart"));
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
            away(mc);
        });
        shot("h2a-window-moving", true);
        step(2, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> click(mc, screen(mc).devBox(mob, false)));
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
        step(10, mc -> openChart());
        step(3, mc -> away(mc));
        shot("i1-empty", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(1, mc -> check("Escape closes the empty chart", mc.screen == null, String.valueOf(mc.screen)));
    }

    // ---- chemicals, Source and speed levels

    private static int chemicalWire, itemWire;

    private static void levels() {
        if (!net.neoforged.fml.ModList.get().isLoaded("mekanism") || !net.neoforged.fml.ModList.get().isLoaded("ars_nouveau"))
            return;

        step(30, mc -> server(mc, WiresShot::six));
        step(10, mc -> openChart());
        step(3, mc -> {
            chemicalWire = kindWire(mc, Kind.CHEMICAL);
            itemWire = kindWire(mc, Kind.ITEM);
            tidyLook(mc, "chemicals and Source");
            away(mc);
        });
        shot("t1-kinds", true);
        step(3, mc -> click(mc, screen(mc).devLine(wireBy(mc, chemicalWire).from(), wireBy(mc, chemicalWire).to())));
        step(2, mc -> {
            check("a click opens the chemical wire", screen(mc).devWire() == chemicalWire, "" + screen(mc).devWire());
            click(mc, window(mc).devFilter(0));
        });
        step(2, mc -> click(mc, part(mc, "typed")));
        step(2, mc -> type(mc, "mekanism:hydrogen"));
        step(12, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        saved("a chemical goes into the filter", g -> g.wires().get(chemicalWire).filter().equals(List.of("mekanism:hydrogen")));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> click(mc, part(mc, "carries")));
        step(3, mc -> away(mc));
        shot("t2-kind-list", false);
        step(3, mc -> click(mc, centre(child(FoxKit.POPOVERS.open(mc.screen), text("kind.fluid")))));
        step(3, mc -> {
            check("another kind asks first", child(FoxKit.POPOVERS.open(mc.screen), text("change")) != null, "no question");
            away(mc);
        });
        shot("t1b-ask-kind", false);
        step(3, mc -> click(mc, centre(child(FoxKit.POPOVERS.open(mc.screen), text("cancel")))));
        step(3, mc -> check("asking changes nothing", screen(mc).devWire() == chemicalWire && !screen(mc).devData().graph().wires().get(chemicalWire).filter().isEmpty(), "wiped"));
        // One of redstone, which has no speed and no filters.
        step(3, mc -> click(mc, part(mc, "add")));
        step(3, mc -> click(mc, centre(child(FoxKit.POPOVERS.open(mc.screen), text("kind.redstone")))));
        step(60, mc -> away(mc));
        shot("t1d-redstone-wire", true);
        step(2, mc -> click(mc, part(mc, "delete")));
        step(3, mc -> click(mc, part(mc, "delete")));
        // A second wire of the kind for another side, and away with it again.
        step(3, mc -> click(mc, part(mc, "add")));
        shot("t1c-add-list", false);
        step(3, mc -> click(mc, centre(child(FoxKit.POPOVERS.open(mc.screen), text("kind.chemical")))));
        step(12, mc -> {
            var wire = screen(mc).devData().graph().wires().get(screen(mc).devWire());
            check("+ Add makes a second wire for another side", wire != null && wire.id() != chemicalWire && wire.kind() == Kind.CHEMICAL && wire.toSide().isPresent(), "" + wire);
            away(mc);
        });
        shot("t2b-second-wire", true);
        step(2, mc -> click(mc, part(mc, "delete")));
        step(3, mc -> click(mc, part(mc, "delete")));
        step(6, mc -> check("deleting it shows the first again", window(mc).devWire() == chemicalWire, "" + window(mc).devWire()));

        // ---- an upgrade for one wire
        step(3, mc -> click(mc, part(mc, "upgrade")));
        until("the list of upgrades opens", 40, mc -> window(mc).devUpgrades() != null && window(mc).devUpgrades().isOpen());
        step(2, mc -> {
            check("the five levels, two of them within reach", window(mc).devUpgrades().childWidgets().size() == 5 && upgrade(mc, Tier.GOLD).active && !upgrade(mc, Tier.IRON).active, "");
            at(mc, centre(upgrade(mc, Tier.GOLD)));
        });
        step(15, mc -> {
        });
        shot("t3-upgrade-list", false);
        step(12, mc -> click(mc, centre(upgrade(mc, Tier.GOLD))));
        step(3, mc -> away(mc));
        upgrades("a gold upgrade goes onto the wire", Tier.GOLD, 0, net -> net.graph.wires().get(chemicalWire).tier() == Tier.GOLD);
        shot("t4-gold-wire", true);
        step(3, mc -> click(mc, part(mc, "upgrade")));
        step(12, mc -> click(mc, centre(upgrade(mc, Tier.IRON))));
        upgrades("one the player lacks cannot be chosen", Tier.GOLD, 0, net -> net.graph.wires().get(chemicalWire).tier() == Tier.GOLD);
        step(12, mc -> click(mc, centre(upgrade(mc, Tier.BASIC))));
        upgrades("taken off, it comes back", Tier.GOLD, 1, net -> net.graph.wires().get(chemicalWire).tier() == Tier.BASIC);
        step(3, mc -> click(mc, part(mc, "upgrade")));
        step(12, mc -> click(mc, centre(upgrade(mc, Tier.GOLD))));

        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> screen(mc).devShow(Kind.SOURCE));
        step(3, mc -> away(mc));
        shot("t5-source-wire", true);

        // ---- one for the network
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> away(mc));
        shot("t6-network-basic", true);
        step(2, mc -> at(mc, centre(level(mc, Tier.IRON))));
        step(15, mc -> {
        });
        shot("t7-network-list", false);
        step(12, mc -> click(mc, centre(level(mc, Tier.DIAMOND))));
        step(3, mc -> away(mc));
        upgrades("one diamond upgrade speeds up the network", Tier.DIAMOND, 0, net -> net.tier() == Tier.DIAMOND);
        shot("t8-network-diamond", true);
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit"))));
        step(3, mc -> away(mc));
        shot("t9-upgraded-overview", true);
        step(3, mc -> click(mc, screen(mc).devLine(wireBy(mc, itemWire).from(), wireBy(mc, itemWire).to())));
        step(3, mc -> away(mc));
        shot("t10-wire-by-network", true);
        step(1, mc -> server(mc, (graph, player) -> {
            var level = player.serverLevel();
            check("chemicals and Source arrive, none lost", WireLevelsCheck.tankHolds(level, base.offset(3, 0, 0)) > 0
                    && WireLevelsCheck.tankHolds(level, base) + WireLevelsCheck.tankHolds(level, base.offset(3, 0, 0)) == 900_000
                    && WireLevelsCheck.jarHolds(level, base.offset(3, 0, 2)) > 0
                    && WireLevelsCheck.jarHolds(level, base.offset(0, 0, 2)) + WireLevelsCheck.jarHolds(level, base.offset(3, 0, 2)) == 10_000,
                    WireLevelsCheck.tankHolds(level, base.offset(3, 0, 0)) + ", " + WireLevelsCheck.jarHolds(level, base.offset(3, 0, 2)));
        }));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(12, mc -> click(mc, centre(level(mc, Tier.BASIC))));
        upgrades("the network's comes back too", Tier.DIAMOND, 1, net -> net.tier() == Tier.BASIC);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- the items
        step(10, mc -> {
            if (mc.screen != null)
                mc.screen.onClose();

            server(mc, (graph, player) -> {
                clear(player);
                player.getInventory().clearContent();
                player.getInventory().add(new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
                player.getInventory().add(new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 16));
                WireNodes.UPGRADES.values().forEach(item -> player.getInventory().add(new ItemStack(item.get(), 4)));
            });
        });
        step(10, mc -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
        step(3, mc -> away(mc));
        shot("u1-inventory", false);
        step(3, mc -> mc.setScreen(null));

        for (var slot = 0; slot < 6; slot++) {
            var at = slot;
            step(15, mc -> {
                mc.options.hideGui = false;
                look(mc, base.offset(2, 0, 1));
                mc.player.getInventory().selected = at;
            });
            shot("u2-hand-" + slot, false);
        }

        step(15, mc -> {
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            mc.player.getInventory().selected = 0;
        });
        shot("u3-third-person", false);
        step(10, mc -> {
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            server(mc, (graph, player) -> player.setGameMode(GameType.CREATIVE));
        });
    }

    /** An entry of the open list of upgrades. */
    static AbstractWidget upgrade(Minecraft mc, Tier tier) {
        return window(mc).devUpgrades().childWidgets().get(tier.ordinal());
    }

    /** The network's. */
    static AbstractWidget level(Minecraft mc, Tier tier) {
        return screen(mc).devLevels().get(tier.ordinal());
    }

    private static Wire wireBy(Minecraft mc, int id) {
        return screen(mc).devData().graph().wires().get(id);
    }

    private static int kindWire(Minecraft mc, Kind kind) {
        return screen(mc).devData().graph().wires().values().stream().filter(w -> w.kind() == kind).findFirst().orElseThrow().id();
    }

    /** How many of an upgrade the player has left, and what the server says about the network. */
    private static void upgrades(String name, Tier tier, int left, Predicate<WireNet> test) {
        step(5, mc -> server(mc, (graph, player) -> {
            var net = WireStore.get(player.server).current(player);
            var has = player.getInventory().countItem(tier.icon().getItem());
            check(name, has == left && test.test(net), has + " left, " + net.tier() + " " + net.graph.wires().values());
        }));
    }

    /** Two of each: tanks, jars, barrels. In survival, or upgrades would cost nothing. */
    private static void six(WireGraph graph, ServerPlayer player) {
        clear(player);
        WiresCheck.rates(false);
        var level = player.serverLevel();
        WireLevelsCheck.tank(level, base, 900_000);
        WireLevelsCheck.tank(level, base.offset(3, 0, 0), 0);
        WireLevelsCheck.jar(level, base.offset(0, 0, 2), 10_000);
        WireLevelsCheck.jar(level, base.offset(3, 0, 2), 0);
        level.setBlockAndUpdate(base.offset(0, 0, 4), Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(base.offset(3, 0, 4), Blocks.BARREL.defaultBlockState());

        for (var i = 0; i < 27; i++)
            ((Container) level.getBlockEntity(base.offset(0, 0, 4))).setItem(i, new ItemStack(Items.COBBLESTONE, 64));

        for (var row = 0; row < 3; row++) {
            var ends = new int[2];

            for (var i = 0; i < 2; i++) {
                var pos = base.offset(i * 3, 0, row * 2);
                var result = WireNodePlacement.place(level, pos, Direction.UP, WireStore.get(player.server).current(player));

                if (result != WireNodePlacement.Result.OK)
                    throw new IllegalStateException(level.getBlockState(pos) + ": " + result);

                ends[i] = graph.boxOf(WireNodePlacement.findAt(level, pos).getUUID()).id();
            }

            graph.addWire(ends[0], ends[1], List.of(Kind.CHEMICAL, Kind.SOURCE, Kind.ITEM).get(row));
        }

        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.getInventory().add(new ItemStack(Tier.GOLD.icon().getItem()));
        player.getInventory().add(new ItemStack(Tier.DIAMOND.icon().getItem()));
    }

    // ---- networks: several, linked, with a friend

    private static BlockPos mid;
    private static int linked, own;

    private static void networks() {
        step(30, mc -> server(mc, WiresShot::friends));
        step(10, mc -> openChart());
        step(5, mc -> check("both networks have a tab", screen(mc).devTabs() == 2 && screen(mc).devTab("Mia's base") != null, "" + screen(mc).devTabs()));
        shot("n1-network-tabs", true);
        step(1, mc -> click(mc, centre(screen(mc).devTab("Mia's base"))));
        until("a click there switches to it", 40, mc -> screen(mc).devData().info().name().equals("Mia's base"));
        step(3, mc -> {
            check("its own boxes show", screen(mc).devData().graph().boxes().size() == 1 && !screen(mc).devData().info().manage(), statuses(mc));
            away(mc);
        });
        shot("n2-friends-network", true);

        // ---- a new one, named and coloured
        step(1, mc -> click(mc, centre(starting(mc, "+"))));
        until("the plus makes a network and shows its panel", 40, mc -> screen(mc).devSettings() && screen(mc).devData().info().manage()
                && screen(mc).devData().graph().nodes().isEmpty());
        step(2, mc -> click(mc, centre(screen(mc).devField("network_name"))));
        step(2, mc -> {
            key(mc, GLFW.GLFW_KEY_END);

            for (var i = 0; i < 32; i++)
                key(mc, GLFW.GLFW_KEY_BACKSPACE);

            type(mc, "Factory");
        });
        step(10, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        step(10, mc -> click(mc, centre(widget(mc, "color.minecraft.lime"))));
        network("name and colour are saved, new nodes will join it", (net, player) -> net.name().equals("Factory") && net.color().getName().equals("lime")
                && net.owner.equals(player.getUUID()));
        step(2, mc -> away(mc));
        shot("n3-settings-network", true);

        // ---- who may edit
        step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), 1)));
        step(2, mc -> away(mc));
        shot("n4-settings-players", true);
        step(10, mc -> click(mc, plus(corner(widget(mc, "foxstweaks.wires.gui.everyone")), 0, -3)));
        network("the switch for everyone is saved", (net, player) -> net.everyone());
        step(10, mc -> click(mc, plus(corner(widget(mc, "foxstweaks.wires.gui.everyone")), 0, -3)));
        network("and off again", (net, player) -> !net.everyone());

        if (net.neoforged.fml.ModList.get().isLoaded("ftbteams")) {
            step(10, mc -> click(mc, plus(corner(widget(mc, "foxstweaks.wires.gui.team")), 0, -3)));
            network("so is the one for the FTB team", (net, player) -> net.team());
            step(10, mc -> click(mc, plus(corner(widget(mc, "foxstweaks.wires.gui.team")), 0, -3)));
        }

        step(2, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.invite"))));
        step(1, mc -> check("alone there is nobody to invite", screen(mc).devNote().getString().equals(text("note.nobody")), screen(mc).devNote().getString()));

        // ---- a link and a box from over there
        step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), 2)));
        step(2, mc -> away(mc));
        shot("n5-settings-links", true);
        step(2, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.link"))));
        shot("n6-choose-a-network", false);
        step(1, mc -> click(mc, centre(child(screen(mc).devNetPopover(), "Mia's base"))));
        until("linking goes on to its boxes", 40, mc -> screen(mc).devNetPopover().isOpen() && child(screen(mc).devNetPopover(), "Ores") != null);
        shot("n7-choose-boxes", false);
        step(10, mc -> click(mc, centre(child(screen(mc).devNetPopover(), "Ores"))));
        network("the box is on the chart", (net, player) -> net.links.size() == 1 && net.graph.boxes().values().stream().filter(x -> x.remote().isPresent()).count() == 1);
        step(5, mc -> {
            screen(mc).devNetPopover().close();
            away(mc);
        });
        shot("n8-linked", true);

        // ---- nodes put down now join it; a wire across
        step(20, mc -> server(mc, (graph, player) -> {
            for (var pos : List.of(from, mid))
                WireNodePlacement.place(player.serverLevel(), pos, Direction.UP, WireStore.get(player.server).current(player));

            graph.putBox(graph.boxOf(WireNodePlacement.findAt(player.serverLevel(), from).getUUID()).withName("Miner"));
        }));
        step(3, mc -> {
            var graph = screen(mc).devData().graph();
            check("the open chart shows nodes that were just put down", graph.nodes().size() == 2, graph.nodes().toString());
            own = boxAt(mc, from);
            store = boxAt(mc, mid);
            linked = graph.linked().keySet().iterator().next();
        });
        step(2, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit"))));
        step(2, mc -> {
            at(mc, screen(mc).devBox(own, true));
            press(mc, 0, true);
        });
        step(2, mc -> at(mc, screen(mc).devBox(linked, false)));
        step(25, mc -> press(mc, 0, false));
        step(3, mc -> server(mc, (graph, player) -> {
            int left = count(player, from), arrived = count(player, to);
            check("a wire to a linked box moves items, none lost", arrived > 0 && left + arrived == 27 * 64, left + " + " + arrived);
        }));
        step(3, mc -> away(mc));
        shot("n9-wire-across", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> {
            tidyLook(mc, "with a linked box");
            at(mc, screen(mc).devBox(linked, false));
        });
        shot("n10-linked-overview", true);
        step(3, mc -> click(mc, screen(mc).devBox(linked, false)));
        step(2, mc -> away(mc));
        shot("n11-linked-box", true);
        step(1, mc -> server(mc, (graph, player) -> {
            // Mia takes the player off.
            var mia = WireStore.get(player.server).nets().stream().filter(n -> n.name().equals("Mia's base")).findFirst().orElseThrow();
            mia.members.clear();
            mia.touch();
        }));
        until("losing access there pauses the wire", 100, mc -> screen(mc).devData().status().values().contains(Status.PAUSED));
        step(2, mc -> away(mc));
        shot("n12-paused-box", true);
        step(2, mc -> click(mc, screen(mc).devLane(wireOf(mc, own, linked).id())));
        step(2, mc -> away(mc));
        shot("n13-paused-wire", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(2, mc -> check("and it needs attention", screen(mc).devTroubles() == 1, statuses(mc)));
        shot("n14-paused-overview", true);

        for (var scale : new int[] { 4, 2, 3 })
            for (var tab = 0; tab < 3; tab++) {
                var at = tab;
                step(3, mc -> {
                    if (at == 0) {
                        FoxKit.PREFS.saveThemeMode(scale == 2 ? GuiKitTheme.Mode.LIGHT : GuiKitTheme.Mode.DARK);
                        scale(mc, scale);
                    }
                });

                step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), at)));
                step(2, mc -> away(mc));
                shot("p-scale" + scale + "-" + (tab + 1), true);
            }

        step(3, mc -> FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK));
        friend();
        frames();
        delete();
    }

    /** A second client, with a player of its own. See {@link WiresGuest} for its half. */
    private static void friend() {
        step(1, mc -> WiresGuest.letIn(mc));
        until("a friend joins from a second client", 2400, mc -> mc.getSingleplayerServer().getPlayerCount() == 2);
        until("their client was asked what it sees", 1200, mc -> WiresGuest.reached(mc, 1));
        step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), 1)));
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.invite"))));
        shot("q1-invite", false);
        step(10, mc -> click(mc, centre(child(screen(mc).devNetPopover(), "Friend"))));
        network("a click invites them", (net, player) -> net.members.containsValue("Friend"));
        step(2, mc -> away(mc));
        shot("q2-invited", true);
        until("their wire shows on this chart by itself", 1200, mc -> wireOf(mc, own, store) != null);
        step(3, mc -> away(mc));
        shot("q3-friends-wire", true);
        step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), 0)));
        step(3, mc -> click(mc, centre(screen(mc).devField("network_name"))));
        step(2, mc -> {
            key(mc, GLFW.GLFW_KEY_END);
            type(mc, " two");
        });
        step(5, mc -> key(mc, GLFW.GLFW_KEY_ENTER));
        until("they saw the new name", 600, mc -> WiresGuest.reached(mc, 2));
        step(3, mc -> click(mc, third(widget(mc, "foxstweaks.wires.gui.tab.network", 0), 1)));
        step(10, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.remove_member"))));
        network("Remove takes them off", (net, player) -> net.members.isEmpty());
        until("the friend's client is done", 1200, mc -> WiresGuest.reached(mc, 3));
        step(5, mc -> {
            for (var line : WiresGuest.report(mc))
                check("friend: " + line.substring(5), line.startsWith("PASS"), "see above");
        });
    }

    /** The three settings for frames on blocks, and the switch of one node. */
    private static void frames() {
        step(3, mc -> click(mc, screen(mc).devBox(own, false)));
        step(3, mc -> away(mc));
        shot("r0-node-switch", true);
        step(15, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> {
            check("frames show while holding, to begin with", WiresClient.frames() == ClientConfig.WireFrames.HOLDING, "" + WiresClient.frames());
            click(mc, centre(screen(mc).devFrames()));
        });
        step(3, mc -> check("the button in the chart steps on", WiresClient.frames() == ClientConfig.WireFrames.NEVER, "" + WiresClient.frames()));
        step(3, mc -> away(mc));
        shot("r1-never-in-chart", true);
        step(10, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(20, mc -> {
            mc.options.hideGui = false;
            mc.player.getInventory().selected = 1;
            look(mc, mid);
        });
        shot("r2-never-with-tool", false);
        step(2, mc -> {
            dev.watdafawx.foxstweaks.client.FoxsTweaksKeys.WIRE_FRAMES.setKey(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F13));
            net.minecraft.client.KeyMapping.resetMapping();
            key(mc, GLFW.GLFW_KEY_F13);
        });
        step(20, mc -> {
            check("the key steps on too", WiresClient.frames() == ClientConfig.WireFrames.ALWAYS, "" + WiresClient.frames());
            mc.player.getInventory().selected = 5;
        });
        shot("r3-always-empty-hand", false);
        step(20, mc -> server(mc, (graph, player) -> WireStore.get(player.server).apply(WireStore.get(player.server).current(player),
                dev.watdafawx.foxstweaks.wires.WireEdit.hide(WireNodePlacement.findAt(player.serverLevel(), from).getUUID(), true))));
        step(1, mc -> check("the hidden node knows it", nodes(mc).stream().filter(WireNodeEntity::frameHidden).map(WireNodeEntity::attachedPos).toList().equals(List.of(from)), "" + nodes(mc)));
        shot("r4-always-left-one-hidden", false);
        step(20, mc -> mc.player.getInventory().selected = 1);
        shot("r5-hidden-one-with-tool", false);
        step(2, mc -> key(mc, GLFW.GLFW_KEY_F13));
        step(20, mc -> {
            check("and round again", WiresClient.frames() == ClientConfig.WireFrames.HOLDING, "" + WiresClient.frames());
            mc.player.getInventory().selected = 5;
        });
        shot("r6-holding-empty-hand", false);
        step(20, mc -> mc.player.getInventory().selected = 1);
        shot("r7-holding-with-tool", false);
        step(20, mc -> {
            look(mc, from);
            use(mc);
        });
        step(3, mc -> check("the tool on a node opens its menu", mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen wheel
                && wheel.devMenu().about().filter(a -> a.node()).isPresent(), "" + mc.screen));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(6, mc -> mc.player.setXRot(-60));
        step(10, mc -> use(mc));
        step(10, mc -> pick(mc, "Chart"));
        step(3, mc -> check("and the one on the air the chart of the network in use", mc.screen instanceof WiresScreen && screen(mc).devData().info().name().startsWith("Factory"), "" + mc.screen));
    }

    private static void delete() {
        step(3, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.delete_network"))));
        step(3, mc -> {
            check("Delete asks first", screen(mc).devData().info().name().startsWith("Factory"), "gone");
            away(mc);
        });
        shot("s1-delete-asks", true);
        step(2, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.sure"))));
        until("then the chart goes to another network", 60, mc -> !screen(mc).devData().info().name().startsWith("Factory"));
        step(3, mc -> server(mc, (graph, player) -> check("and its nodes came off", WireNodePlacement.findAt(player.serverLevel(), from) == null
                && WireNodePlacement.findAt(player.serverLevel(), mid) == null && count(player, from) + count(player, to) + count(player, mid) == 27 * 64,
                count(player, from) + " + " + count(player, to) + " + " + count(player, mid))));
        shot("s2-after-delete", true);
        crowd();
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
    }

    // ---- the window

    private static int[] size;

    private static void dragGrip(double x, double y) {
        step(3, mc -> {
            seen = screen(mc).devGrip();
            at(mc, seen);
            press(mc, 0, true);
        });
        step(3, mc -> at(mc, plus(seen, x / 2, y / 2)));
        step(3, mc -> at(mc, plus(seen, x, y)));
        step(3, mc -> {
            press(mc, 0, false);
            away(mc);
        });
    }

    /** Its corner is dragged: larger, as far as the screen goes, as small as it gets, and what it was is remembered. */
    private static void window() {
        step(1, mc -> {
            size = screen(mc).devWindow();
            check("a window in the middle of the screen, not all of it", size[2] == ClientConfig.WIRES_CHART_WIDTH.getDefault() && size[3] == ClientConfig.WIRES_CHART_HEIGHT.getDefault()
                    && Math.abs(size[0] * 2 + size[2] - mc.screen.width) < 2 && Math.abs(size[1] * 2 + size[3] - mc.screen.height) < 2, java.util.Arrays.toString(size));
        });
        dragGrip(20, 25);
        step(2, mc -> {
            var now = screen(mc).devWindow();
            check("dragging the corner makes it larger", Math.abs(now[2] - size[2] - 40) <= 2 && Math.abs(now[3] - size[3] - 50) <= 2, java.util.Arrays.toString(now));
            size = now;
            tidyLook(mc, "larger");
        });
        shot("w1-larger", true);
        step(5, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(10, mc -> openChart());
        step(2, mc -> check("it opens as it was left", java.util.Arrays.equals(size, screen(mc).devWindow()), java.util.Arrays.toString(screen(mc).devWindow())));
        dragGrip(300, 300);
        step(2, mc -> {
            var now = screen(mc).devWindow();
            check("it never leaves the screen", now[2] == mc.screen.width - 4 && now[3] == mc.screen.height - 4, java.util.Arrays.toString(now));
        });
        shot("w2-largest", true);
        dragGrip(-300, -300);
        step(2, mc -> {
            var now = screen(mc).devWindow();
            check("nor gets too small to use", now[2] == 440 && now[3] == 240, java.util.Arrays.toString(now));
        });
        shot("w3-smallest", true);
        step(2, mc -> click(mc, screen(mc).devBox(store, false)));
        step(2, mc -> away(mc));
        shot("w4-smallest-box", true);
        step(2, mc -> click(mc, screen(mc).devLane(wireOf(mc, store, furnaces).id())));
        step(2, mc -> away(mc));
        shot("w5-smallest-wire", true);
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> {
            ClientConfig.WIRES_CHART_WIDTH.set(ClientConfig.WIRES_CHART_WIDTH.getDefault());
            ClientConfig.WIRES_CHART_HEIGHT.set(ClientConfig.WIRES_CHART_HEIGHT.getDefault());
            mc.resizeDisplay();
            away(mc);
        });
    }

    /** More networks than there is room for, and more wires than anyone wants to look at. */
    private static void crowd() {
        step(20, mc -> server(mc, (graph, player) -> {
            for (var i = 1; i <= 12; i++)
                WireStore.get(player.server).create(player.getUUID(), player.getGameProfile().getName(), "Network number " + i);
        }));
        until("new networks show up in the open chart", 60, mc -> screen(mc).devTabs() > 3);
        step(2, mc -> check("not all of them fit", screen(mc).devTabs() < 12 && screen(mc).devTab("Network number 12") == null, "" + screen(mc).devTabs()));
        shot("v1-many-tabs", true);
        step(3, mc -> click(mc, centre(starting(mc, ">"))));
        step(2, mc -> check("the arrow moves them on", screen(mc).devTab("Network number 12") == null && starting(mc, "<").active, "did not"));
        step(3, mc -> {
            at(mc, centre(starting(mc, ">")));

            for (var i = 0; i < 12; i++)
                scroll(mc, -1);
        });
        step(3, mc -> {
            check("and the wheel as far as the last", screen(mc).devTab("Network number 12") != null && !starting(mc, ">").active, "did not");
            click(mc, centre(screen(mc).devTab("Network number 12")));
        });
        until("a click on that opens it", 60, mc -> screen(mc).devData().info().name().equals("Network number 12"));
        step(2, mc -> {
            check("its tab stays where it is", screen(mc).devTab("Network number 12") != null, "scrolled away");
            away(mc);
        });
        shot("v2-last-tab", true);
        step(20, mc -> server(mc, (graph, player) -> {
            base = player.blockPosition().offset(0, 0, 6);
            var boxes = new ArrayList<Integer>();

            for (var i = 0; i < 120; i++)
                boxes.add(ghost(graph, "Machine " + i, i % 3 == 0 ? "barrel" : "furnace"));

            for (var i = 0; i < 400; i++)
                graph.addWire(boxes.get(i % 40), boxes.get(40 + (i % 40 * 2 + i / 40) % 80), Kind.usable().get(i / 40 % 3));
        }));
        until("120 boxes arrive", 60, mc -> screen(mc).devData().graph().boxes().size() == 120);
        step(5, mc -> click(mc, centre(widget(mc, "foxstweaks.wires.gui.fit"))));
        step(3, mc -> away(mc));
        shot("v3-400-wires", true);
        cost("400 wires, all in view");
        step(3, mc -> {
            var chart = screen(mc).devChart();
            at(mc, new double[] { chart[0] + chart[2] / 2.0, chart[1] + 60 });

            for (var i = 0; i < 4; i++)
                scroll(mc, 1);
        });
        step(3, mc -> away(mc));
        shot("v4-400-wires-closer", true);
        cost("400 wires, closer");
    }

    private static void cost(String what) {
        step(60, mc -> WiresScreen.devCost());
        step(1, mc -> {
            var took = WiresScreen.devCost();
            REPORT.add("INFO " + what + ": " + String.format(java.util.Locale.ROOT, "%.2f ms a frame", took));
            check(what + " do not eat the frame", took < 8, took + " ms");
        });
    }

    private static void friends(WireGraph graph, ServerPlayer player) {
        twoBarrels(graph, player);
        mid = base.offset(0, 0, -3);
        player.serverLevel().setBlockAndUpdate(mid, Blocks.BARREL.defaultBlockState());
        ((Container) player.serverLevel().getBlockEntity(to)).clearContent();
        var all = WireStore.get(player.server);
        var mia = all.create(UUID.nameUUIDFromBytes("Mia".getBytes()), "Mia", "Mia's base");
        mia.members.put(player.getUUID(), player.getGameProfile().getName());
        mia.touch();
        WireNodePlacement.place(player.serverLevel(), to, Direction.UP, mia);
        mia.graph.putBox(mia.graph.boxes().values().iterator().next().withName("Ores"));
    }

    static List<WireNodeEntity> nodes(Minecraft mc) {
        List<WireNodeEntity> found = new ArrayList<>();
        mc.level.entitiesForRendering().forEach(e -> {
            if (e instanceof WireNodeEntity node)
                found.add(node);
        });
        return found;
    }

    private static String text(String key) {
        return net.minecraft.client.resources.language.I18n.get("foxstweaks.wires.gui." + key);
    }

    private static AbstractWidget child(io.github.watdafawx.foxui.KitPopover popover, String start) {
        return popover.childWidgets().stream().filter(w -> w.getMessage().getString().startsWith(start)).findFirst().orElse(null);
    }

    /** One of the three tabs of the settings. */
    private static double[] third(AbstractWidget tabs, int i) {
        return new double[] { tabs.getX() + tabs.getWidth() * (i * 2 + 1) / 6.0, tabs.getY() + 8 };
    }

    /** The tabs have no text of their own; they are the widest control on top of the panel. */
    private static AbstractWidget widget(Minecraft mc, String key, int nth) {
        return widgets(mc).stream().filter(w -> w instanceof io.github.watdafawx.foxui.KitSegmentedControl).skip(nth).findFirst().orElseThrow(() -> new IllegalStateException("no " + key));
    }

    private interface OnNetwork {
        boolean test(WireNet net, ServerPlayer player);
    }

    /** Asks the server about the network the player used last. */
    private static void network(String name, OnNetwork test) {
        step(5, mc -> server(mc, (graph, player) -> {
            var net = WireStore.get(player.server).current(player);
            check(name, test.test(net, player), net.name() + " " + net.members + " " + net.graph.boxes());
        }));
    }

    /** Waits for something, then goes on in any case. */
    private static void until(String name, int ticks, Predicate<Minecraft> done) {
        var left = new int[] { ticks };
        step(1, mc -> {
            var ok = done.test(mc);

            if (ok || left[0]-- <= 0)
                check(name, ok, "not after " + ticks + " ticks");
            else
                next--;
        });
    }

    /** What the wire tool in the air asks for. */
    private static void openChart() {
        PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.OPEN, java.util.Optional.empty(), 0));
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

    static boolean shaders() throws Exception {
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

    /** How fast wires without an upgrade are: at a crawl, or as fast as the clicks need it. */
    private static void slow(boolean slow) {
        WiresCheck.rates(true);

        if (slow)
            dev.watdafawx.foxstweaks.ServerConfig.WIRE_TIERS.get(Tier.BASIC).amounts().get(Kind.ITEM).set(1L);
    }

    private static void seed(WireGraph graph, ServerPlayer player) {
        // Slow enough that the storage lasts for the whole check.
        slow(true);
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
        change(graph, graph.addWire(store, furnaces, Kind.ITEM), List.of("minecraft:raw_iron", "minecraft:coal", "#c:ores", "minecraft:raw_gold", "minecraft:raw_copper", "minecraft:charcoal", "@ae2"), 64, 3);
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
        var graph = WireStore.get(player.server).current(player).graph;
        List<Integer> parts = new ArrayList<>();

        for (var block : blocks) {
            var pos = base.offset(at++, 0, 0);
            player.serverLevel().setBlockAndUpdate(pos, block.defaultBlockState());
            var result = WireNodePlacement.place(player.serverLevel(), pos, Direction.UP, WireStore.get(player.server).current(player));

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
        var graph = WireStore.get(player.server).current(player).graph;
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

        slow(false);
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
                task.run(WireStore.get(server).current(player).graph, player);
            } catch (Throwable t) {
                LOG.error("wires check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    // ---- what is on screen

    /** The chart, also with a wire's window over it. */
    static WiresScreen screen(Minecraft mc) {
        return mc.screen instanceof WireSettingsScreen window ? window.devChart() : (WiresScreen) mc.screen;
    }

    static WireSettingsScreen window(Minecraft mc) {
        return (WireSettingsScreen) mc.screen;
    }

    /** The middle of what sets that in the window. */
    static double[] part(Minecraft mc, String name) {
        var widget = window(mc).dev(name);

        if (widget == null)
            throw new IllegalStateException("no " + name + " in the window");

        return centre(widget);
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
        var wrong = wrong(mc);
        check(where + ": all on screen, nothing overlaps", wrong.isEmpty(), String.join("; ", wrong));
    }

    /** What of the chart overlaps, is cut off or lies out of its window. */
    static List<String> wrong(Minecraft mc) {
        if (mc.screen instanceof WireSettingsScreen window) {
            List<String> wrong = new ArrayList<>(window.devMess());
            window.devAll().values().stream().map(w -> w.getMessage().getString()).filter(s -> s.startsWith("foxstweaks.")).forEach(s -> wrong.add("no text for " + s));
            return wrong;
        }

        record Area(String name, int x, int y, int w, int h) {
        }

        List<Area> areas = new ArrayList<>();
        List<String> wrong = new ArrayList<>(screen(mc).devLabelsCut());
        widgets(mc).forEach(w -> areas.add(new Area(w.getMessage().getString(), w.getX(), w.getY(), w.getWidth(), w.getHeight())));
        var widgets = areas.size();
        screen(mc).devAreas().forEach(a -> areas.add(new Area("area", a[0], a[1], a[2], a[3])));
        int[] window = screen(mc).devWindow(), chart = screen(mc).devChart();

        if (window[0] < 0 || window[1] < 0 || window[0] + window[2] > mc.screen.width || window[1] + window[3] > mc.screen.height)
            wrong.add("the window leaves the screen: " + java.util.Arrays.toString(window));

        if (widgets < 5)
            wrong.add("only " + widgets + " widgets");

        // Buttons lie on the chart or beside it, never across its edge.
        for (var a : areas)
            if (a.x < chart[0] + chart[2] && chart[0] < a.x + a.w && a.y < chart[1] + chart[3] && chart[1] < a.y + a.h
                    && (a.x < chart[0] || a.y < chart[1] || a.x + a.w > chart[0] + chart[2] || a.y + a.h > chart[1] + chart[3]))
                wrong.add("across the chart's edge: " + a);

        for (var i = 0; i < areas.size(); i++) {
            var a = areas.get(i);

            if (a.name.startsWith("foxstweaks."))
                wrong.add("no text for " + a.name);

            if (a.w <= 0 || a.h <= 0 || a.x < window[0] + 3 || a.y < window[1] + 3 || a.x + a.w > window[0] + window[2] - 3 || a.y + a.h > window[1] + window[3] - 3)
                wrong.add("out of the window: " + a);

            for (var b : areas.subList(i + 1, areas.size()))
                if (a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h)
                    wrong.add("overlap: " + a + " and " + b);
        }

        return wrong;
    }

    static double[] centre(AbstractWidget w) {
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
        var zoom = (port[0] - middle[0]) / 48;
        return plus(middle, x * zoom, y * zoom);
    }

    private static double[] plus(double[] a, double x, double y) {
        return new double[] { a[0] + x, a[1] + y };
    }

    // ---- real input, through the handlers GLFW itself calls

    /** Drawn so far, for the checks that wait for some. */
    static long frames;

    /** Whether the window has the size the pictures are made for. On rig it does not always follow the first time it is told. */
    static boolean sized(Minecraft mc) {
        var window = mc.getWindow();
        var target = mc.getMainRenderTarget();

        if (window.getWidth() == 1920 && window.getHeight() == 1080 && target.width == 1920 && target.height == 1080)
            return true;

        if (mc.level != null && mc.level.getGameTime() % 10 == 0) {
            window.setWindowed(1920, 1080);
            mc.resizeDisplay();
        }

        // After a minute the checks say what is wrong with it.
        return mc.level != null && mc.level.getGameTime() > 1200;
    }

    static void scale(Minecraft mc, int scale) {
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    static void at(Minecraft mc, double[] point) throws Exception {
        // A second client beside this one takes the focus when it starts, and without that nothing is dragged.
        mc.setWindowActive(true);
        var window = mc.getWindow();
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, window.getWindow(), point[0] * window.getScreenWidth() / window.getGuiScaledWidth(),
                point[1] * window.getScreenHeight() / window.getGuiScaledHeight());
    }

    /** Where it points at nothing. */
    static void away(Minecraft mc) throws Exception {
        at(mc, new double[] { 3, 3 });
    }

    /** Turns to a block from where the player stands. */
    static void look(Minecraft mc, BlockPos pos) {
        mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, net.minecraft.world.phys.Vec3.atCenterOf(pos));
    }

    /** Clicks a button of the Wire Tool's round menu. */
    static void pick(Minecraft mc, String name) throws Exception {
        var at = mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen wheel ? wheel.devAt(name) : null;

        if (at == null)
            throw new IllegalStateException("no button " + name + " in " + mc.screen);

        click(mc, new double[] { at[0], at[1] });
    }

    /** A right click in the world. */
    static void use(Minecraft mc) throws Exception {
        press(mc, 1, true);
        press(mc, 1, false);
    }

    static void press(Minecraft mc, int button, boolean down) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, down ? 1 : 0, 0);
    }

    static void click(Minecraft mc, double[] point) throws Exception {
        at(mc, point);
        press(mc, 0, true);
        press(mc, 0, false);
    }

    static void scroll(Minecraft mc, double by) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), 0.0, by);
    }

    static void key(Minecraft mc, int key) {
        var window = mc.getWindow().getWindow();
        var scan = GLFW.glfwGetKeyScancode(key);
        mc.keyboardHandler.keyPress(window, key, scan, 1, 0);
        mc.keyboardHandler.keyPress(window, key, scan, 0, 0);
    }

    /** Both events of each letter, as a keyboard sends them: a key bound to the letter must not act. */
    static void type(Minecraft mc, String text) throws Exception {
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
            // One report a set of parts: checks running side by side are pulled into the same folder.
            var parts = PARTS.stream().filter(WiresShot::asked).map(p -> "-" + p).collect(java.util.stream.Collectors.joining());
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wires-shot" + parts + "-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the wires report", e);
        }

        mc.stop();
    }

    private WiresShot() {
    }
}
