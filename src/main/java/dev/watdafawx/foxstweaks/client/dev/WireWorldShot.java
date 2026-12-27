package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.wires.WireHandClient;
import dev.watdafawx.foxstweaks.client.wires.WireLines;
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
 * survival player builds two sources, a storage and two targets with real clicks of the Wire Tool, then the items must arrive. Pictures of
 * every step, of a big network, behind a wall and at night. {@code clip1-*} and {@code clip2-*} are frames, one per tick, for a clip:
 * {@code uv run --with pillow python tools/wires/clip.py <folder> <out.gif>}. Writes {@code foxstweaks-wire-world-check.txt}.
 */
public final class WireWorldShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final EnergyStorage BATTERY = new EnergyStorage(1000000, 1000000, 1000000, 500000);
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static BlockPos base, sourceA, sourceB, store, targetA, targetB, spare;
    /** Where the view turns to and the feet go, a little each tick. */
    private static Vec3 gaze, feet;
    private static double speed = 1;
    private static String film;
    private static int frame;

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        ModList.get().getModContainerById("foxstweaks").orElseThrow().getEventBus().addListener((RegisterCapabilitiesEvent event) -> event
                .registerBlock(Capabilities.EnergyStorage.BLOCK, (l, p, s, be, side) -> BATTERY, Blocks.REDSTONE_BLOCK, Blocks.IRON_BLOCK));
        NeoForge.EVENT_BUS.addListener(WireWorldShot::onTick);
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

        if (mc.player == null || mc.level == null)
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

    private static void right(int ticks) {
        step(ticks, WiresShot::use);
    }

    private static void shift(boolean down) {
        step(3, mc -> mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.glfwGetKeyScancode(GLFW.GLFW_KEY_LEFT_SHIFT), down ? 1 : 0, 0));
    }

    private static void shiftRight() {
        shift(true);
        right(3);
        shift(false);
    }

    private static void script() {
        step(60, mc -> server(mc, WireWorldShot::build));
        walk(() -> store);
        step(1, mc -> check("shaders are on, if Iris is there", WiresShot.shaders(), "off"));
        says("the line says there is no network yet", "No network yet", "no node held", "auto");
        shot("w01-tool-in-hand");

        // ---- two sources into the storage
        shiftRight();
        says("Shift+right-click places and holds: sends", "Chest sends to", "network");
        shot("w02-held-sends");
        shiftRight();
        says("again: takes", "Chest takes from");
        shot("w03-held-takes");
        walk(() -> sourceA);
        shot("w04-preview-to-a-source");
        right(8);
        message("a click links and says what goes where", "Barrel sends items to Chest.");
        shot("w05-first-link");
        walk(() -> sourceB);
        right(8);
        right(8);
        message("clicking it again doubles nothing", "Already linked: Barrel sends items to Chest.");
        shot("w06-already-linked");

        // ---- the storage into two targets, one filtered
        walk(() -> store);
        shiftRight();
        message("a third time lets go", "Let go of Chest.");
        says("and the line agrees", "takes from 2");
        shiftRight();
        walk(() -> targetA);
        right(6);
        step(6, mc -> server(mc, (level, player, net) -> player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 3))));
        walk(() -> targetB);
        says("the line shows the filter to be", "only Iron Ingot");
        shot("w07-preview-with-filter");
        right(8);
        message("the off hand becomes the filter", "Chest sends items to Barrel, only Iron Ingot.");
        shot("w08-filtered-link");
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);
        message("a click into the air lets go", "Let go of Chest.");
        step(1, mc -> {
            check("and does not open the chart", mc.screen == null, String.valueOf(mc.screen));
            server(mc, (level, player, net) -> {
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                check("four links, five nodes, five Wire Nodes paid", net.graph.wires().size() == 4 && net.graph.nodes().size() == 5
                        && player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 11, net.graph.wires().values() + " " + player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()));
            });
        });
        step(40, mc -> {
        });
        step(6, mc -> server(mc, (level, player, net) -> {
            int iron = count(level, targetB, Items.IRON_INGOT), stone = count(level, targetB, Items.COBBLESTONE);
            check("items arrive, only iron at the filtered one", count(level, targetA, null) > 0 && iron > 0 && stone == 0,
                    count(level, targetA, null) + ", " + iron + ", " + stone);
            var all = 0;

            for (var pos : List.of(sourceA, sourceB, store, targetA, targetB))
                all += count(level, pos, null);

            check("none is lost", all == 2 * 27 * 64, "" + all);
        }));

        // ---- seen from above, and pointed at
        view("w09-overview", () -> new Vec3(base.getX() + 0.5, base.getY() + 3.6, base.getZ() - 2.5), () -> Vec3.atCenterOf(store));
        step(1, mc -> check("four lines are drawn", WireLines.devDrawn() == 4, "" + WireLines.devDrawn()));
        walk(() -> store);
        says("pointing at a node says what it does", "sends to 2, takes from 2");
        shot("w10-pointing-at-the-storage");
        step(3, mc -> gaze = Vec3.atCenterOf(targetB).add(1.4, 1.6, 0));

        // ---- Shift+scroll
        shift(true);
        for (var kind : MORE ? List.of("items", "fluids", "power", "chemicals", "Source", "auto") : List.of("items", "fluids", "power", "auto")) {
            step(3, mc -> WiresShot.scroll(mc, -1));
            says("Shift+scroll: " + kind, "carries " + kind);

            if (kind.equals("power"))
                shot("w11-carries-power");
        }
        step(1, mc -> check("and the hotbar stays", mc.player.getInventory().selected == 0, "" + mc.player.getInventory().selected));
        shift(false);

        // ---- a held button acts once
        walk(() -> spare);
        step(16, mc -> WiresShot.press(mc, 1, true));
        step(3, mc -> WiresShot.press(mc, 1, false));
        step(3, mc -> {
            check("a right button held down places one node and opens no chart", mc.screen == null, String.valueOf(mc.screen));
            server(mc, (level, player, net) -> check("which is there", WireNodePlacement.findAt(level, spare) != null, "no"));
        });
        step(30, mc -> WiresShot.press(mc, 0, true));
        step(3, mc -> WiresShot.press(mc, 0, false));
        message("a left click says what it removed", "Took Barrel out of");
        shot("w12-removed");
        step(3, mc -> server(mc, (level, player, net) -> check("a left button held down takes the node off, the block stays",
                WireNodePlacement.findAt(level, spare) == null && level.getBlockState(spare).is(Blocks.BARREL)
                        && player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 11, "" + level.getBlockState(spare))));
        step(6, mc -> server(mc, (level, player, net) -> player.setGameMode(GameType.CREATIVE)));
        step(30, mc -> WiresShot.press(mc, 0, true));
        step(3, mc -> WiresShot.press(mc, 0, false));
        step(3, mc -> check("in creative too, on both sides", mc.level.getBlockState(spare).is(Blocks.BARREL), "" + mc.level.getBlockState(spare)));

        // ---- the chart shows the same
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(8);
        step(1, mc -> check("a click into the air opens the chart", mc.screen instanceof WiresScreen, String.valueOf(mc.screen)));
        shot("w13-same-in-the-chart");
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- a group
        step(6, mc -> server(mc, (level, player, net) -> WireStore.get(player.server).apply(net, WireEdit.group(List.of(box(level, net, targetA), box(level, net, targetB)), "Smelters"))));
        walk(() -> targetA);
        shiftRight();
        walk(() -> spare);
        right(8);
        message("linking one of a group says it is the group", "Smelters (all 2 blocks of the group) sends items to Barrel.");
        shot("w14-group");
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);

        // ---- a big network
        step(30, mc -> server(mc, WireWorldShot::big));
        view("w15-many-links", () -> new Vec3(base.getX() + 0.5, base.getY() + 7, base.getZ() + 9), () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 22));
        view("w16-many-one-aimed", () -> new Vec3(base.getX() + 1.5, base.getY() + 3, base.getZ() + 14.5), () -> Vec3.atCenterOf(base.offset(1, 0, 17)));
        step(1, mc -> check("no more lines than can be read", WireLines.devDrawn() > 20 && WireLines.devDrawn() <= 160, "" + WireLines.devDrawn()));
        step(20, mc -> server(mc, (level, player, net) -> level.setDayTime(18000)));
        view("w17-night", () -> new Vec3(base.getX() + 0.5, base.getY() + 7, base.getZ() + 9), () -> new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 22));
        step(20, mc -> server(mc, (level, player, net) -> {
            level.setDayTime(5000);

            for (var x = -5; x <= 5; x++)
                for (var y = 0; y < 3; y++)
                    level.setBlockAndUpdate(base.offset(x, y, 14), Blocks.STONE_BRICKS.defaultBlockState());
        }));
        view("w18-behind-a-wall", () -> new Vec3(base.getX() + 0.5, base.getY() + 0.2, base.getZ() + 9), () -> new Vec3(base.getX() + 0.5, base.getY() + 1.2, base.getZ() + 22));
        step(6, mc -> mc.player.getInventory().selected = 5);
        step(1, mc -> check("without the tool no lines", WireLines.devDrawn() == 0 && WireHandClient.state() == null, "" + WireLines.devDrawn()));
        shot("w19-empty-hand");

        if (MORE)
            levels();

        clips();
    }

    private static final boolean MORE = net.neoforged.fml.ModList.get().isLoaded("mekanism") && net.neoforged.fml.ModList.get().isLoaded("ars_nouveau");

    // ---- chemicals, Source and upgrades

    private static void levels() {
        step(30, mc -> {
            mc.player.getInventory().selected = 0;
            server(mc, WireWorldShot::six);
        });
        walk(() -> sourceA);
        shiftRight();
        walk(() -> targetA);
        shot("x1-chemical-preview");
        right(8);
        message("Auto links two tanks for chemicals", "Elite Chemical Tank sends chemicals to Elite Chemical Tank.");
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);
        walk(() -> sourceB);
        shiftRight();
        walk(() -> targetB);
        right(8);
        message("and two jars for Source", "Source Jar sends Source to Source Jar.");
        shot("x2-source-link");
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);

        // ---- an upgrade in the off hand
        step(6, mc -> server(mc, (level, player, net) -> player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Tier.DIAMOND.icon().getItem(), 2))));
        walk(() -> store);
        shiftRight();
        walk(() -> spare);
        says("the line shows the upgrade to be, no filter", "upgrade to Diamond");
        shot("x3-preview-with-upgrade");
        right(8);
        message("linking puts it on", "Chest sends items to Barrel. Now Diamond");
        shot("x4-upgraded-link");
        step(3, mc -> server(mc, (level, player, net) -> check("one upgrade paid, the wire has it and no filter", player.getOffhandItem().getCount() == 1
                && net.graph.wires().values().stream().anyMatch(w -> w.kind() == Kind.ITEM && w.tier() == Tier.DIAMOND && w.filter().isEmpty()), player.getOffhandItem() + " " + net.graph.wires().values())));
        right(8);
        message("a second one is not wasted", "Chest sends items to Barrel. It already has Diamond.");
        step(6, mc -> server(mc, (level, player, net) -> player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Tier.GOLD.icon().getItem()))));
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);
        walk(() -> sourceA);
        shiftRight();
        walk(() -> targetA);
        right(8);
        message("a link that is there gets it too", "Elite Chemical Tank sends chemicals to Elite Chemical Tank. Now Gold.");
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, 3));
        right(6);
        step(3, mc -> server(mc, (level, player, net) -> check("tanks and jars pass it on, none lost",
                WireLevelsCheck.tankHolds(level, targetA) > 0 && WireLevelsCheck.tankHolds(level, sourceA) + WireLevelsCheck.tankHolds(level, targetA) == 900_000
                        && WireLevelsCheck.jarHolds(level, targetB) > 0 && WireLevelsCheck.jarHolds(level, sourceB) + WireLevelsCheck.jarHolds(level, targetB) == 10_000,
                WireLevelsCheck.tankHolds(level, targetA) + ", " + WireLevelsCheck.jarHolds(level, targetB))));
        view("x5-three-kinds", () -> new Vec3(base.getX() + 0.5, base.getY() + 3.2, base.getZ() - 1.5), () -> Vec3.atCenterOf(store));
        view("x6-diamond-close", () -> new Vec3(base.getX() + 0.5, base.getY() + 1.4, base.getZ() + 5.2), () -> new Vec3(base.getX() + 0.5, base.getY() + 0.6, base.getZ() + 8.5));
        step(10, mc -> server(mc, (level, player, net) -> {
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            player.setGameMode(GameType.SURVIVAL);
        }));
    }

    private static void six(ServerLevel level, ServerPlayer player, WireNet net) {
        clear(level, net);
        WiresCheck.rates(false);
        player.setGameMode(GameType.SURVIVAL);
        sourceA = base.offset(-3, 0, 3);
        targetA = base.offset(3, 0, 3);
        sourceB = base.offset(-3, 0, 6);
        targetB = base.offset(3, 0, 6);
        store = base.offset(-3, 0, 9);
        spare = base.offset(3, 0, 9);
        WireLevelsCheck.tank(level, sourceA, 900_000);
        WireLevelsCheck.tank(level, targetA, 0);
        WireLevelsCheck.jar(level, sourceB, 10_000);
        WireLevelsCheck.jar(level, targetB, 0);
        set(level, store, Blocks.CHEST);
        set(level, spare, Blocks.BARREL);
        fill(level, store, Items.COBBLESTONE, 0, 27);
    }

    // ---- frames for a clip

    private static void clips() {
        step(30, mc -> {
            mc.player.getInventory().selected = 0;
            server(mc, WireWorldShot::small);
        });
        step(10, mc -> {
            speed = 1;
            feet = new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 0.4);
            gaze = Vec3.atCenterOf(sourceA);
        });
        step(12, mc -> {
            speed = 0.22;
            film = "clip1";
            frame = 0;
        });
        shift(true);
        right(3);
        shift(false);
        step(12, mc -> {
        });
        step(26, mc -> gaze = Vec3.atCenterOf(store).add(0, 0.2, 0));
        right(26);
        shift(true);
        right(3);
        shift(false);
        step(12, mc -> {
        });
        step(26, mc -> gaze = Vec3.atCenterOf(targetA));
        right(24);
        step(24, mc -> gaze = Vec3.atCenterOf(targetB));
        right(24);
        step(16, mc -> gaze = mc.player.getEyePosition().add(0, 2.2, 5));
        right(8);
        step(40, mc -> {
            speed = 0.06;
            gaze = Vec3.atCenterOf(store);
        });
        step(3, mc -> film = null);
        step(1, mc -> server(mc, (level, player, net) -> check("the clip links three pairs", net.graph.wires().size() == 3, net.graph.wires().values().toString())));

        step(12, mc -> {
            speed = 1;
            fly(mc);
            feet = new Vec3(base.getX() - 3.5, base.getY() + 3.2, base.getZ() - 1.5);
            gaze = Vec3.atCenterOf(store);
        });
        step(100, mc -> {
            speed = 0.02;
            feet = new Vec3(base.getX() + 4.5, base.getY() + 3.2, base.getZ() - 1.5);
            film = "clip2";
            frame = 0;
        });
        step(30, mc -> film = null);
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
        sourceA = base.offset(-4, 0, 3);
        sourceB = base.offset(-4, 0, 6);
        store = base.offset(0, 0, 5);
        targetA = base.offset(4, 0, 3);
        targetB = base.offset(4, 0, 6);
        spare = base.offset(8, 0, 5);

        for (var pos : List.of(sourceA, sourceB, targetA, targetB, spare))
            set(level, pos, Blocks.BARREL);

        set(level, store, Blocks.CHEST);

        for (var pos : List.of(sourceA, sourceB)) {
            fill(level, pos, Items.COBBLESTONE, 0, 14);
            fill(level, pos, Items.IRON_INGOT, 14, 13);
        }

        player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        player.getInventory().setItem(9, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 16));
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

    /** All within reach of one spot. */
    private static void small(ServerLevel level, ServerPlayer player, WireNet net) {
        WiresCheck.rates(true);
        clear(level, net);
        sourceA = base.offset(-3, 0, 2);
        store = base.offset(0, 0, 4);
        targetA = base.offset(3, 0, 3);
        targetB = base.offset(3, 0, 1);
        set(level, sourceA, Blocks.BARREL);
        set(level, store, Blocks.CHEST);
        set(level, targetA, Blocks.FURNACE);
        set(level, targetB, Blocks.BARREL);
        fill(level, sourceA, Items.RAW_IRON, 0, 27);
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
