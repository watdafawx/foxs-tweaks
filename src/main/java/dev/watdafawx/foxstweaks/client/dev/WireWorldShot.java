package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.client.wires.WireHandClient;
import dev.watdafawx.foxstweaks.client.wires.WireLines;
import dev.watdafawx.foxstweaks.client.wires.WireWheelScreen;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.dev.WireLevelsCheck;
import dev.watdafawx.foxstweaks.dev.WiresCheck;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.energy.EnergyStorage;

/**
 * Dev-only check of wiring in the world; {@code build.bat runWireWorldShot} (game dir {@code run-wires-world/}, Iris and Sodium). A
 * survival player links five furnaces with a chest in one real pull of the Wire Tool, uses each round menu, collects from far away and lights a
 * lamp with a redstone wire. Pictures of every step, of the items, of a big network and at night. {@code clip1-*} and {@code clip2-*} are frames, one per tick, for a clip:
 * {@code uv run --with pillow python tools/wires/clip.py <folder> <out.gif>}. Writes {@code foxstweaks-wire-world-check.txt}.
 */
public final class WireWorldShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final EnergyStorage BATTERY = new EnergyStorage(1000000, 1000000, 1000000, 500000);
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static BlockPos base, sourceA, sourceB, store, targetA, targetB, spare, far, lever, lamp;
    /** Where the view turns to and the feet go, a little each tick. */
    private static Vec3 gaze, feet;
    private static double speed = 1;
    private static String film;
    private static int frame;
    private static long frames;

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        ModList.get().getModContainerById("foxstweaks").orElseThrow().getEventBus().addListener((RegisterCapabilitiesEvent event) -> event
                .registerBlock(Capabilities.EnergyStorage.BLOCK, (l, p, s, be, side) -> BATTERY, Blocks.REDSTONE_BLOCK, Blocks.IRON_BLOCK));
        NeoForge.EVENT_BUS.addListener(WireWorldShot::onTick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) -> frames++);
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
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            WiresShot.scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("wires_" + System.currentTimeMillis(),
                    new LevelSettings("wires", GameType.SURVIVAL, false, Difficulty.PEACEFUL, false, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc))
            return;

        move(mc);

        if (film != null)
            film(mc);

        if (--wait > 0)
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
            LOG.error("wire world check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    private static void move(Minecraft mc) {
        var player = mc.player;

        if (feet != null)
            player.setPos(player.position().lerp(feet, speed));

        if (gaze == null)
            return;

        var way = gaze.subtract(player.getEyePosition());
        var yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        var pitch = (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()));
        player.setYRot(Mth.rotLerp((float) speed, player.getYRot(), yaw));
        player.setXRot(Mth.lerp((float) speed, player.getXRot(), pitch));
    }

    /** One picture per tick, half as large, written beside the game. */
    private static void film(Minecraft mc) {
        var full = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        var file = mc.gameDirectory.toPath().resolve("screenshots").resolve("%s-%04d.png".formatted(film, frame++));
        Util.ioPool().execute(() -> {
            try (full; var small = new NativeImage(960, 540, false)) {
                full.resizeSubRectTo(0, 0, full.getWidth(), full.getHeight(), small);
                Files.createDirectories(file.getParent());
                small.writeToFile(file);
            } catch (Exception e) {
                LOG.error("no frame", e);
            }
        });
    }

    // ---- the script

    /** From where a block can be reached. */
    private static Vec3 beside(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.9);
    }

    /** In front of a block, looking at it. The server moves the player: it refuses a client's jump past the other blocks. */
    private static void walk(java.util.function.Supplier<BlockPos> to) {
        step(10, mc -> {
            var at = beside(to.get());
            speed = 1;
            feet = null;
            gaze = Vec3.atCenterOf(to.get()).add(0, 0.2, 0);
            server(mc, (level, player, net) -> player.connection.teleport(at.x, at.y, at.z, player.getYRot(), player.getXRot()));
        });
    }

    /** Presses or lets go of a mouse button; the game acts on it with its next tick. */
    private static void press(int button, boolean down, int ticks) {
        step(1, mc -> WiresShot.press(mc, button, down));
        settle();
        step(ticks, mc -> {
        });
    }

    /** A right click, and time for its answer: a slow client draws one frame in ten ticks. */
    private static void click(int ticks) {
        step(1, WiresShot::use);
        settle();
        step(ticks, mc -> {
        });
    }

    /** Until some frames were drawn: a held button is watched by the frame, not by the tick. */
    private static void settle() {
        var until = new long[1];
        step(2, mc -> until[0] = 0);
        step(1, mc -> {
            if (until[0] == 0)
                until[0] = frames + 4;

            if (frames < until[0])
                next--;
        });
    }

    private static void shift(boolean down) {
        step(3, mc -> mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.glfwGetKeyScancode(GLFW.GLFW_KEY_LEFT_SHIFT), down ? 1 : 0, 0));
    }

    private static void look(int ticks, double fast, java.util.function.Supplier<Vec3> at) {
        step(ticks, mc -> {
            speed = fast;
            gaze = at.get();
        });
        settle();
    }

    private static java.util.function.Supplier<Vec3> mid(java.util.function.Supplier<BlockPos> pos) {
        return () -> Vec3.atCenterOf(pos.get());
    }

    private static Vec3 floor() {
        return new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 1.7);
    }

    /** The middle of the link between two blocks. */
    private static Vec3 line(BlockPos from, BlockPos to) {
        var wire = wire(from, to);
        var middle = wire == null ? null : WireLines.devMiddle(wire);

        if (middle == null)
            throw new IllegalStateException("no line from " + from + " to " + to);

        return middle;
    }

    private static Integer wire(BlockPos from, BlockPos to) {
        var links = WireLines.devLinks();
        var boxes = new java.util.HashMap<BlockPos, Integer>();
        links.points().forEach(p -> boxes.put(p.pos(), p.box()));
        return links.lines().stream().filter(l -> Integer.valueOf(l.from()).equals(boxes.get(from)) && Integer.valueOf(l.to()).equals(boxes.get(to))).map(l -> l.id()).findFirst().orElse(null);
    }

    /** Points at a button of the round menu, then clicks it. */
    private static void pick(String name) {
        hover(name);
        step(5, mc -> {
            WiresShot.press(mc, 0, true);
            WiresShot.press(mc, 0, false);
        });
    }

    private static void hover(String name) {
        step(6, mc -> {
            var at = mc.screen instanceof WireWheelScreen wheel ? wheel.devAt(name) : null;

            if (at == null)
                throw new IllegalStateException("no button " + name + " in " + (mc.screen instanceof WireWheelScreen wheel ? wheel.devNames() : mc.screen));

            WiresShot.at(mc, new double[] { at[0], at[1] });
        });
    }

    private static void wheel(String name, String... buttons) {
        step(1, mc -> check(name, mc.screen instanceof WireWheelScreen wheel && wheel.devNames().equals(List.of(buttons)),
                mc.screen instanceof WireWheelScreen wheel ? wheel.devNames().toString() : String.valueOf(mc.screen)));
        fits(name);
    }

    private static void fits(String name) {
        step(1, mc -> check(name + ": every name fits its wedge", mc.screen instanceof WireWheelScreen wheel && wheel.devWrong().isEmpty(),
                mc.screen instanceof WireWheelScreen wheel ? wheel.devWrong().toString() : ""));
    }

    private static void noWheel(String name) {
        step(1, mc -> check(name, mc.screen == null, String.valueOf(mc.screen)));
    }

    private static void ask(String name, java.util.function.Predicate<WireNet> right) {
        step(3, mc -> server(mc, (level, player, net) -> check(name, right.test(net), net.graph.wires().values().toString())));
    }

    private static boolean linked(WireNet net, BlockPos from, BlockPos to, Kind kind) {
        return net.graph.wires().values().stream().anyMatch(w -> w.kind() == kind && at(net, w.from()).equals(from) && at(net, w.to()).equals(to));
    }

    private static BlockPos at(WireNet net, int box) {
        return net.graph.nodes().get(net.graph.boxes().get(box).nodes().getFirst()).pos();
    }

    private static BlockPos furnace(int i) {
        return base.offset(i - 2, 0, 3);
    }

    private static void stand() {
        step(10, mc -> {
            speed = 1;
            feet = null;
            var at = new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 0.4);
            server(mc, (level, player, net) -> player.connection.teleport(at.x, at.y, at.z, 0, 20));
        });
    }

    private static void script() {
        step(60, mc -> server(mc, WireWorldShot::build));
        stand();
        look(8, 1, mid(() -> furnace(0)));
        step(1, mc -> check("shaders are on, if Iris is there", WiresShot.shaders(), "off"));
        says("the line says what the two moves are", "No network yet", "hold right: link", "click right: menu");
        shot("w01-tool-in-hand");

        // ---- one pull over five furnaces into a chest
        step(1, mc -> film(true, "clip1"));
        look(14, 0.3, mid(() -> furnace(0)));
        press(1, true, 8);
        look(26, 0.16, mid(() -> furnace(4)));
        look(24, 0.2, mid(() -> store));
        says("while pulling it says what goes where", "5 \u00d7 Furnace \u2192 Chest", "carries auto", "tap left");
        shot("w02-pulling-five");
        press(1, false, 5);
        message("letting go links them all", "Each of 5 blocks sends items to Chest.");
        shot("w03-five-linked");
        look(20, 0.2, WireWorldShot::floor);
        step(1, mc -> film(false, null));
        noWheel("no menu after a pull");
        step(3, mc -> server(mc, (level, player, net) -> {
            check("five links, six nodes, six Wire Nodes paid", net.graph.wires().size() == 5 && net.graph.nodes().size() == 6
                    && player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 26, net.graph.wires().size() + " " + player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()));

            for (var i = 0; i < 5; i++)
                check("furnace " + i + " into the chest", linked(net, furnace(i), store, Kind.ITEM), "");
        }));
        step(20, mc -> {
        });
        step(3, mc -> server(mc, (level, player, net) -> check("what they made arrives", count(level, store, Items.IRON_INGOT) == 5 * 16, "" + count(level, store, Items.IRON_INGOT))));
        says("nothing stays switched on", "hold right: link");
        step(1, mc -> check("no banner", WireHandClient.banner() == null, "" + WireHandClient.banner()));

        // ---- Undo, then the same in one jerk of the mouse
        click(8);
        wheel("a click on the floor opens the menu of the network", WITH_AE2 ? new String[] { "Undo", "Network", "Chart", "Lines", "ME link" } : new String[] { "Undo", "Network", "Chart", "Lines" });
        hover("Undo");
        shot("w04-menu-floor");
        pick("Undo");
        message("Undo says what it took back", "Undone: 5 blocks");
        noWheel("and the menu is closed");
        step(3, mc -> server(mc, (level, player, net) -> check("all links and nodes are gone, all Wire Nodes back", net.graph.wires().isEmpty() && net.graph.nodes().isEmpty()
                && player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 32, net.graph.nodes().size() + " " + player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()))));
        // ---- one furnace with the group key: the row comes along
        look(6, 1, mid(() -> furnace(0)));
        step(1, mc -> FoxsTweaksKeys.devWireGroupHeld = true);
        press(1, true, 4);
        look(20, 0.2, mid(() -> store));
        says("with the key held the touching furnaces come along", "5 \u00d7 Furnace \u2192 Chest");
        shot("w04b-group");
        press(1, false, 5);
        step(1, mc -> FoxsTweaksKeys.devWireGroupHeld = false);
        message("and are all linked", "Each of 5 blocks sends items to Chest.");
        step(3, mc -> server(mc, (level, player, net) -> check("five links from one furnace", net.graph.wires().size() == 5, "" + net.graph.wires().size())));
        look(20, 0.2, WireWorldShot::floor);
        click(8);
        pick("Undo");
        step(3, mc -> server(mc, (level, player, net) -> check("undone", net.graph.wires().isEmpty(), "" + net.graph.wires().size())));

        look(6, 1, mid(() -> furnace(0)));
        press(1, true, 4);
        look(2, 1, mid(() -> furnace(4)));
        look(2, 1, mid(() -> store));
        press(1, false, 6);
        ask("a turn across all of them within a tick skips none", net -> net.graph.wires().size() == 5);

        // ---- turned round, and what it carries
        look(6, 1, mid(() -> store));
        press(1, true, 4);
        look(16, 0.4, mid(() -> spare));
        says("to a barrel", "Chest \u2192 Barrel", "carries auto");
        step(3, mc -> {
            WiresShot.press(mc, 0, true);
            WiresShot.press(mc, 0, false);
        });
        says("a tap on the left button turns it round", "Barrel \u2192 Chest");
        shot("w05-turned-round");
        step(3, mc -> {
            WiresShot.press(mc, 0, true);
            WiresShot.press(mc, 0, false);
        });
        says("again: back", "Chest \u2192 Barrel");

        for (var kind : MORE ? List.of("items", "fluids", "power", "chemicals", "Source", "redstone") : List.of("items", "fluids", "power", "redstone")) {
            step(3, mc -> WiresShot.scroll(mc, -1));
            says("scroll: " + kind, "carries " + kind);
        }

        shot("w06-carries-redstone");

        for (var i = 0; i < (MORE ? 5 : 3); i++)
            step(3, mc -> WiresShot.scroll(mc, 1));

        says("and back to items", "carries items");
        step(1, mc -> check("the hotbar stays", mc.player.getInventory().selected == 0, "" + mc.player.getInventory().selected));
        press(1, false, 6);
        ask("chest into barrel, items", net -> linked(net, store, spare, Kind.ITEM) && net.graph.wires().size() == 6);

        // ---- let go on nothing
        look(6, 1, mid(() -> store));
        press(1, true, 4);
        look(10, 0.5, WireWorldShot::floor);
        press(1, false, 6);
        noWheel("letting go over the floor does nothing");
        look(6, 1, mid(() -> store));
        press(1, true, 4);
        look(10, 0.5, () -> new Vec3(base.getX() + 0.5, base.getY() + 6, base.getZ() + 4));
        press(1, false, 6);
        noWheel("nor over the sky");
        ask("no link of it", net -> net.graph.wires().size() == 6);

        // ---- other blocks only with Shift
        look(6, 1, mid(() -> furnace(4)));
        press(1, true, 4);
        shift(true);
        look(10, 0.5, mid(() -> store));
        look(16, 0.4, mid(() -> spare));
        says("Shift adds a block of another sort", "\u00d7 Furnace \u2192 Barrel");
        shot("w07-shift-adds");
        press(1, false, 6);
        shift(false);
        ask("furnace and chest into the barrel", net -> linked(net, furnace(4), spare, Kind.ITEM) && linked(net, store, spare, Kind.ITEM));
        // Where no link hangs over it.
        look(6, 1, () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() - 1));
        click(8);
        pick("Undo");

        // ---- a hold on one block is a click, however long
        look(6, 1, mid(() -> store));
        press(1, true, 14);
        noWheel("the menu waits for the button");
        press(1, false, 8);
        wheel("a click on a block opens its menu", "Collect", "Send to", "Filter", "Remove");
        hover("Collect");
        shot("w08-menu-block");
        for (var scale : new int[] { 2, 4 }) {
            step(8, mc -> WiresShot.scale(mc, scale));
            hover("Send to");
            fits("scale " + scale);
            shot("w09-menu-block-scale-" + scale);
        }

        step(8, mc -> WiresShot.scale(mc, 3));
        step(6, mc -> WiresShot.at(mc, new double[] { 5, 5 }));
        step(5, mc -> WiresShot.press(mc, 0, true));
        step(5, mc -> WiresShot.press(mc, 0, false));
        noWheel("a click beside it closes it");
        ask("and does nothing", net -> net.graph.wires().size() == 6 && net.graph.nodes().size() == 7);

        // ---- a link: its menu, and the filter by hand
        look(8, 1, () -> line(store, spare));
        step(1, mc -> check("the crosshair finds the line", java.util.Objects.equals(WireLines.devAimed(), wire(store, spare)), WireLines.devAimed() + " " + wire(store, spare)));
        says("and the text says so", "link for items", "click left: remove");
        shot("w10-pointing-at-a-link");
        step(1, mc -> film(true, "clip2"));
        step(12, mc -> {
        });
        click(12);
        wheel("a click on a link opens its menu", "Filter", "Faster", "Carries", "Reverse", "Remove");
        hover("Faster");
        hover("Carries");
        hover("Filter");
        shot("w11-menu-link");
        pick("Filter");
        step(8, mc -> WiresShot.at(mc, slot(mc, 10)));
        step(12, mc -> {
            WiresShot.press(mc, 0, true);
            WiresShot.press(mc, 0, false);
        });
        shot("w12-filter");
        step(16, mc -> {
        });
        step(1, mc -> film(false, null));
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        ask("the item that was clicked is the filter", net -> net.graph.wires().values().stream().anyMatch(w -> w.filter().equals(List.of("minecraft:iron_ingot"))));
        click(8);
        pick("Faster");
        wheel("the upgrades", "Iron", "Gold", "Diamond", "Netherite");
        hover("Diamond");
        shot("w13-faster");
        step(8, mc -> WiresShot.scale(mc, 4));
        hover("Diamond");
        fits("faster, scale 4");
        shot("w13-faster-scale-4");
        step(8, mc -> WiresShot.scale(mc, 3));
        pick("Diamond");
        message("the link is faster", "Now Diamond.");
        step(3, mc -> server(mc, (level, player, net) -> check("for one upgrade", net.graph.wires().values().stream().anyMatch(w -> w.tier() == Tier.DIAMOND)
                && player.getInventory().countItem(Tier.DIAMOND.icon().getItem()) == 1, "" + player.getInventory().countItem(Tier.DIAMOND.icon().getItem()))));
        click(8);
        pick("Carries");
        for (var scale : new int[] { 2, 4, 3 }) {
            step(8, mc -> WiresShot.scale(mc, scale));
            hover("Redstone");
            fits("carries, scale " + scale);
            shot("w14-carries-scale-" + scale);
        }

        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        noWheel("Escape closes it");
        press(0, true, 16);
        press(0, false, 3);
        message("a left click on the link removes it", "Link removed: ");
        step(3, mc -> server(mc, (level, player, net) -> check("only that one, held down or not, and its upgrade is back", !linked(net, store, spare, Kind.ITEM) && net.graph.wires().size() == 5
                && net.graph.nodes().size() == 7 && player.getInventory().countItem(Tier.DIAMOND.icon().getItem()) == 2, net.graph.wires().size() + "")));

        // ---- a left click on a block
        look(6, 1, mid(() -> spare));
        press(0, true, 30);
        press(0, false, 3);
        message("a left click on a block says what it removed", "Took Barrel out of");
        step(3, mc -> server(mc, (level, player, net) -> check("held down it takes the node off, the block stays", WireNodePlacement.findAt(level, spare) == null
                && level.getBlockState(spare).is(Blocks.BARREL), "" + level.getBlockState(spare))));
        step(6, mc -> server(mc, (level, player, net) -> player.setGameMode(GameType.CREATIVE)));
        press(0, true, 30);
        press(0, false, 3);
        step(3, mc -> check("in creative too, on both sides", mc.level.getBlockState(spare).is(Blocks.BARREL), "" + mc.level.getBlockState(spare)));
        step(6, mc -> server(mc, (level, player, net) -> player.setGameMode(GameType.SURVIVAL)));

        // ---- far apart
        look(6, 1, mid(() -> store));
        click(8);
        pick("Collect");
        step(4, mc -> check("a banner says what goes on", WireHandClient.banner() != null && WireHandClient.banner().getString().startsWith("COLLECTING into Chest"), "" + WireHandClient.banner()));
        walk(() -> far);
        shot("w15-collecting-far-away");
        click(8);
        message("each click links one block", "Barrel sends items to Chest.");
        noWheel("without a menu");
        look(6, 1, () -> Vec3.atCenterOf(far).add(2.5, -0.5, -0.5));
        click(6);
        message("a click on the floor ends it", "No longer collecting into Chest.");
        step(1, mc -> check("and the banner is gone", WireHandClient.banner() == null && mc.screen == null, WireHandClient.banner() + " " + mc.screen));
        look(6, 1, mid(() -> far));
        click(8);
        pick("Send to");
        step(4, mc -> check("(sending)", WireHandClient.banner() != null && WireHandClient.banner().getString().startsWith("SENDING from Barrel"), "" + WireHandClient.banner()));
        shot("w16-sending");
        step(6, mc -> mc.player.getInventory().selected = 5);
        step(1, mc -> check("another slot hides the banner", WireHandClient.banner() == null, "" + WireHandClient.banner()));
        step(6, mc -> mc.player.getInventory().selected = 0);
        step(1, mc -> check("selecting the tool resumes sending", WireHandClient.banner() != null
                && WireHandClient.banner().getString().startsWith("SENDING from Barrel"), "" + WireHandClient.banner()));
        look(6, 1, () -> Vec3.atCenterOf(far).add(2.5, -0.5, -0.5));
        click(6);
        message("a click on the floor ends sending", "No longer sending from Barrel.");
        ask("one link of it", net -> linked(net, far, store, Kind.ITEM) && net.graph.wires().size() == 6);

        // ---- redstone
        stand();
        look(6, 1, mid(() -> lever));
        press(1, true, 4);
        look(14, 0.4, mid(() -> lamp));
        press(1, false, 5);
        message("a lever and a lamp: it says how", "Lever and Redstone Lamp: nothing a wire could move. For redstone, scroll while pulling.");
        look(6, 1, mid(() -> lever));
        press(1, true, 4);
        look(14, 0.4, mid(() -> lamp));
        step(3, mc -> WiresShot.scroll(mc, 1));
        says("scroll up starts with redstone", "carries redstone");
        press(1, false, 6);
        message("linked", "Lever sends redstone to Redstone Lamp.");
        step(3, mc -> check("dark", !mc.level.getBlockState(lamp).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT), "lit"));
        shot("w17-lamp-off");
        step(8, mc -> server(mc, (level, player, net) -> ((net.minecraft.world.level.block.LeverBlock) Blocks.LEVER).pull(level.getBlockState(lever), level, lever, null)));
        step(1, mc -> check("the lever lights the lamp, on the client too", mc.level.getBlockState(lamp).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT), "dark"));
        shot("w18-lamp-on");

        // ---- the chart shows the same
        look(6, 1, WireWorldShot::floor);
        click(8);
        pick("Network");
        step(1, mc -> check("Network lists them", mc.screen instanceof WireWheelScreen wheel && wheel.devNames().size() == 1, String.valueOf(mc.screen)));
        shot("w19-networks");
        // More than one ring holds, with the names people give.
        step(1, mc -> server(mc, (level, player, net) -> {
            var all = WireStore.get(player.server);

            for (var name : List.of("Main storage", "Smeltery", "Mob farm", "Bees", "Reactor cooling", "Kitchen", "Quarry", "Greenhouse"))
                all.create(player.getUUID(), player.getGameProfile().getName(), name);
        }));
        step(20, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        click(8);
        pick("Network");

        for (var scale : new int[] { 2, 4, 3 }) {
            step(8, mc -> WiresShot.scale(mc, scale));
            step(3, mc -> check("eight wedges, scale " + scale, mc.screen instanceof WireWheelScreen wheel && wheel.devNames().size() == 8 && wheel.devWrong().stream().allMatch(n -> n.length() > 10),
                    mc.screen instanceof WireWheelScreen wheel ? wheel.devNames() + " " + wheel.devWrong() : ""));
            shot("w19-eight-networks-scale-" + scale);
        }

        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_BACKSPACE));
        pick("Chart");
        step(10, mc -> check("Chart opens it", mc.screen instanceof WiresScreen, String.valueOf(mc.screen)));
        shot("w20-same-in-the-chart");
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- the items
        items();

        // ---- a big network
        step(30, mc -> {
            mc.player.getInventory().selected = 0;
            server(mc, WireWorldShot::big);
        });
        view("w21-many-links", () -> new Vec3(base.getX() + 0.5, base.getY() + 7, base.getZ() + 9), () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 22));
        view("w22-many-one-aimed", () -> new Vec3(base.getX() + 1.5, base.getY() + 3, base.getZ() + 14.5), () -> Vec3.atCenterOf(base.offset(1, 0, 17)));
        step(1, mc -> check("no more lines than can be read", WireLines.devDrawn() > 20 && WireLines.devDrawn() <= 160, "" + WireLines.devDrawn()));
        step(20, mc -> server(mc, (level, player, net) -> level.setDayTime(18000)));
        view("w23-night", () -> new Vec3(base.getX() + 0.5, base.getY() + 7, base.getZ() + 9), () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 22));
        step(20, mc -> server(mc, (level, player, net) -> level.setDayTime(5000)));
        step(6, mc -> mc.player.getInventory().selected = 5);
        step(1, mc -> check("without the tool no lines", WireLines.devDrawn() == 0 && WireHandClient.state() == null, "" + WireLines.devDrawn()));

        if (MORE)
            levels();
    }

    private static final boolean WITH_AE2 = ModList.get().isLoaded("ae2");
    private static final boolean MORE = net.neoforged.fml.ModList.get().isLoaded("mekanism") && net.neoforged.fml.ModList.get().isLoaded("ars_nouveau");

    private static double[] slot(Minecraft mc, int index) {
        var at = ((WireWheelScreen) mc.screen).devSlot(index);
        return new double[] { at[0], at[1] };
    }

    private static void film(boolean on, String name) {
        film = on ? name : null;
        frame = 0;
    }

    /** The six items as a player sees them: they are animated, so two pictures some time apart. */
    private static void items() {
        step(10, mc -> server(mc, (level, player, net) -> {
            for (var i = 0; i < 6; i++)
                player.getInventory().setItem(i, new ItemStack(item(i), i == 0 ? 1 : 8));
        }));
        look(4, 1, () -> new Vec3(base.getX() - 6, base.getY() + 1.2, base.getZ() + 3));

        for (var i = 0; i < 6; i++) {
            var slot = i;
            step(14, mc -> mc.player.getInventory().selected = slot);
            shot("i%d-in-hand".formatted(i + 1));
        }

        step(10, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_E));
        shot("i7-inventory");
        step(11, mc -> {
        });
        shot("i8-inventory-later");
        step(1, mc -> {
            var missing = mc.getModelManager().getMissingModel();

            for (var i = 0; i < 6; i++) {
                var model = mc.getItemRenderer().getModel(new ItemStack(item(i)), mc.level, mc.player, 0);
                var sprite = model.getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
                check("texture of " + item(i), model != missing && !sprite.contents().name().getPath().equals("missingno") && sprite.contents().width() == sprite.contents().height(),
                        sprite.contents().name() + " " + sprite.contents().width() + "x" + sprite.contents().height());
            }
        });
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
    }

    private static Item item(int i) {
        return i == 0 ? WireNodes.WIRE_TOOL_ITEM.get() : i == 1 ? WireNodes.WIRE_NODE_ITEM.get() : Tier.UPGRADES.get(i - 2).icon().getItem();
    }

    // ---- chemicals and Source

    private static void levels() {
        step(30, mc -> {
            mc.player.getInventory().selected = 0;
            server(mc, WireWorldShot::six);
        });
        between(() -> sourceA);
        look(6, 1, mid(() -> sourceA));
        press(1, true, 4);
        look(18, 0.4, mid(() -> targetA));
        shot("x1-chemical-preview");
        press(1, false, 6);
        message("Auto links two tanks for chemicals", "Elite Chemical Tank sends chemicals to Elite Chemical Tank.");
        between(() -> sourceB);
        look(6, 1, mid(() -> sourceB));
        press(1, true, 4);
        look(18, 0.4, mid(() -> targetB));
        press(1, false, 6);
        message("and two jars for Source", "Source Jar sends Source to Source Jar.");
        shot("x2-source-link");
        step(30, mc -> {
        });
        step(3, mc -> server(mc, (level, player, net) -> check("tanks and jars pass it on, none lost",
                WireLevelsCheck.tankHolds(level, targetA) > 0 && WireLevelsCheck.tankHolds(level, sourceA) + WireLevelsCheck.tankHolds(level, targetA) == 900_000
                        && WireLevelsCheck.jarHolds(level, targetB) > 0 && WireLevelsCheck.jarHolds(level, sourceB) + WireLevelsCheck.jarHolds(level, targetB) == 10_000,
                WireLevelsCheck.tankHolds(level, targetA) + ", " + WireLevelsCheck.jarHolds(level, targetB))));
        view("x3-kinds", () -> new Vec3(base.getX() + 0.5, base.getY() + 3.2, base.getZ() - 1.5), () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 5));
    }

    /** In the middle in front of a pair, both within reach. */
    private static void between(java.util.function.Supplier<BlockPos> row) {
        step(10, mc -> {
            speed = 1;
            feet = null;
            var z = row.get().getZ() - 1.6;
            server(mc, (level, player, net) -> player.connection.teleport(base.getX() + 0.5, base.getY(), z, 0, 20));
        });
    }

    private static void six(ServerLevel level, ServerPlayer player, WireNet net) {
        clear(level, net);
        WiresCheck.rates(false);
        player.setGameMode(GameType.SURVIVAL);
        sourceA = base.offset(-2, 0, 3);
        targetA = base.offset(2, 0, 3);
        sourceB = base.offset(-2, 0, 7);
        targetB = base.offset(2, 0, 7);
        WireLevelsCheck.tank(level, sourceA, 900_000);
        WireLevelsCheck.tank(level, targetA, 0);
        WireLevelsCheck.jar(level, sourceB, 10_000);
        WireLevelsCheck.jar(level, targetB, 0);
    }

    private static void fly(Minecraft mc) {
        mc.player.getAbilities().flying = true;
        mc.player.onUpdateAbilities();
    }

    private static void view(String name, java.util.function.Supplier<Vec3> from, java.util.function.Supplier<Vec3> at) {
        step(3, mc -> server(mc, (level, player, net) -> player.setGameMode(GameType.CREATIVE)));
        step(25, mc -> {
            fly(mc);
            speed = 1;
            feet = from.get();
            gaze = at.get();
        });
        shot(name);
    }

    // ---- the world

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        if (level.getBlockEntity(pos) instanceof Container container)
            container.clearContent();

        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    private static void fill(ServerLevel level, BlockPos pos, Item item, int from, int slots) {
        for (var i = from; i < from + slots; i++)
            ((Container) level.getBlockEntity(pos)).setItem(i, new ItemStack(item, 64));
    }

    private static void build(ServerLevel level, ServerPlayer player, WireNet none) {
        WiresCheck.rates(true);
        level.setDayTime(5000);
        base = player.blockPosition();
        store = base.offset(3, 0, 1);
        spare = base.offset(-3, 0, 1);
        far = base.offset(20, 0, 3);
        // Behind the player, or they stand in the way of the pull.
        lever = base.offset(-1, 0, -2);
        lamp = base.offset(2, 0, -2);
        set(level, store, Blocks.CHEST);
        set(level, spare, Blocks.BARREL);
        set(level, far, Blocks.BARREL);
        level.setBlockAndUpdate(lever, Blocks.LEVER.defaultBlockState().setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
        set(level, lamp, Blocks.REDSTONE_LAMP);

        for (var i = 0; i < 5; i++) {
            set(level, furnace(i), Blocks.FURNACE);
            ((Container) level.getBlockEntity(furnace(i))).setItem(2, new ItemStack(Items.IRON_INGOT, 16));
        }

        player.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT, 5));
        player.getInventory().setItem(11, new ItemStack(Items.COAL, 5));
        player.getInventory().setItem(12, new ItemStack(Tier.DIAMOND.icon().getItem(), 2));
        player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        player.getInventory().setItem(9, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 32));
        player.getInventory().selected = 0;
    }

    private static void clear(ServerLevel level, WireNet net) {
        for (var node : List.copyOf(net.graph.nodes().values()))
            if (level.getEntity(node.id()) != null)
                level.getEntity(node.id()).discard();

        for (var x = -10; x <= 10; x++)
            for (var y = 0; y < 4; y++)
                for (var z = 1; z < 45; z++)
                    if (!level.isEmptyBlock(base.offset(x, y, z)))
                        set(level, base.offset(x, y, z), Blocks.AIR);
    }

    private static int put(ServerLevel level, WireNet net, BlockPos pos, Block block) {
        set(level, pos, block);
        WireNodePlacement.place(level, pos, Direction.UP, net);
        return box(level, net, pos);
    }

    private static int box(ServerLevel level, WireNet net, BlockPos pos) {
        return net.graph.boxOf(WireNodePlacement.findAt(level, pos).getUUID()).id();
    }

    /** Rows of blocks with 60 links of every kind. */
    private static void big(ServerLevel level, ServerPlayer player, WireNet net) {
        clear(level, net);
        var hub = put(level, net, base.offset(1, 0, 17), Blocks.CHEST);
        var tank = put(level, net, base.offset(-2, 0, 17), Blocks.WATER_CAULDRON);
        var battery = put(level, net, base.offset(4, 0, 17), Blocks.REDSTONE_BLOCK);

        for (var row = 0; row < 4; row++)
            for (var x = -8; x <= 8; x += 2) {
                var chest = put(level, net, base.offset(x, 0, 21 + row * 4), Blocks.BARREL);
                net.graph.addWire(row % 2 == 0 ? hub : chest, row % 2 == 0 ? chest : hub, Kind.ITEM);

                if (x % 4 == 0 && row < 3)
                    net.graph.addWire(tank, put(level, net, base.offset(x + 1, 0, 23 + row * 4), Blocks.CAULDRON), Kind.FLUID);
                else if (row < 3)
                    net.graph.addWire(battery, put(level, net, base.offset(x + 1, 0, 23 + row * 4), Blocks.IRON_BLOCK), Kind.ENERGY);
            }

        WireStore.get(player.server).setDirty();
    }

    private static int count(ServerLevel level, BlockPos pos, Item item) {
        var container = (Container) level.getBlockEntity(pos);
        var sum = 0;

        for (var i = 0; i < container.getContainerSize(); i++)
            if (item == null || container.getItem(i).is(item))
                sum += container.getItem(i).getCount();

        return sum;
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player, WireNet net) throws Exception;
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayers().getFirst();
                task.run(player.serverLevel(), player, WireStore.get(server).currentOf(player));
            } catch (Throwable t) {
                LOG.error("wire world check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    // ---- what is on screen

    private static void says(String name, String... parts) {
        step(1, mc -> {
            var line = WireHandClient.state();
            var text = line == null ? "nothing" : line.getString();
            check(name, List.of(parts).stream().allMatch(text::contains), text);
        });
    }

    private static void message(String name, String start) {
        step(1, mc -> {
            var field = Gui.class.getDeclaredField("overlayMessageString");
            field.setAccessible(true);
            var text = field.get(mc.gui) instanceof Component c ? c.getString() : "nothing";
            check(name, text.startsWith(start), text);
        });
    }

    private static void shot(String name) {
        step(4, mc -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        }));
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Wire world check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wire-world-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the report", e);
        }

        mc.stop();
    }

    private WireWorldShot() {
    }
}
