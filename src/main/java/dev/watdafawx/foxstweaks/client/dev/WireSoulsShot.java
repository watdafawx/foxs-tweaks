package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.wires.WireLines;
import dev.watdafawx.foxstweaks.client.wires.WireWheelScreen;
import dev.watdafawx.foxstweaks.client.wires.WireSettingsScreen;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only pictures of soul wires beside what their look follows, the pipes and surges of Industrial Foregoing Souls; {@code build.bat
 * runWireSoulsShot} (game dir {@code run-wires-world/}, on rig, with Iris). Three wires from a Soul Laser Base to three furnaces at 1, 3 and 6
 * surges and one item wire. Then their round menu and the window over the chart, with real clicks. Writes {@code foxstweaks-wire-souls-shot.txt}.
 */
public final class WireSoulsShot {
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static boolean requested;
    private static int next, wait = 40;
    private static BlockPos base;
    private static Vec3 feet, gaze;
    /** The three soul wires, by surges, and the item wire. */
    private static final int[] WIRES = new int[4];
    private static final int[] BOXES = new int[8];

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WireSoulsShot::onTick);
        script();
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void check(String name, boolean ok, Object detail) {
        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LogUtils.getLogger().info("Wire souls shot: {}", REPORT.getLast());
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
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
            mc.createWorldOpenFlows().createFreshLevel("soul_" + System.currentTimeMillis(),
                    new LevelSettings("soul", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT), new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc))
            return;

        if (feet != null) {
            mc.player.getAbilities().flying = true;
            mc.player.onUpdateAbilities();
            mc.player.setDeltaMovement(Vec3.ZERO);
            mc.player.setPos(feet);
            var way = gaze.subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
        }

        if (--wait > 0)
            return;

        if (next >= STEPS.size()) {
            finish(mc);
            return;
        }

        var step = STEPS.get(next++);
        wait = step.ticks;

        try {
            step.action.run(mc);
        } catch (Throwable t) {
            LogUtils.getLogger().error("Wire souls shot, step {}", next - 1, t);
            check("step " + (next - 1), false, t);
        }
    }

    private static void finish(Minecraft mc) {
        REPORT.add(REPORT.stream().anyMatch(l -> l.startsWith("FAIL")) ? "FAILED" : "ALL PASS");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wire-souls-shot.txt"), REPORT);
        } catch (Exception e) {
            LogUtils.getLogger().error("Wire souls shot: no report", e);
        }

        next = Integer.MIN_VALUE;
        mc.stop();
    }

    // ---- the script

    private static void script() {
        step(30, mc -> {
            base = mc.player.blockPosition();
            server(mc, WireSoulsShot::build);
        });
        // The surges' networks come a moment after their blocks.
        step(60, mc -> {
            mc.options.hideGui = false;
            mc.player.getInventory().selected = 0;
        });
        look(0, 3.2, -3.5, 0, 0.8, 5);
        shot("w1-three-speeds-day", 3);
        look(-2.5, 2.0, 2.0, 0, 0.8, 5.5);
        shot("w2-near-day", 2);
        step(10, mc -> server(mc, player -> player.serverLevel().setDayTime(18000)));
        shot("w3-near-night", 2);
        look(0, 3.2, -3.5, 0, 0.8, 5);
        shot("w4-three-speeds-night", 2);
        step(10, mc -> server(mc, player -> player.serverLevel().setDayTime(5000)));

        // ---- the round menu of a soul wire
        step(20, mc -> {
            var middle = WireLines.devMiddle(WIRES[1]);
            check("the wire is drawn", middle != null, WireLines.devDrawn());
            feet = new Vec3(middle.x, middle.y - 1.6, middle.z - 2.5);
            gaze = middle;
        });
        step(10, mc -> check("and can be aimed at", Integer.valueOf(WIRES[1]).equals(WireLines.devAimed()), WireLines.devAimed()));
        step(20, WiresShot::use);
        step(5, mc -> check("its menu opens", mc.screen instanceof WireWheelScreen wheel && wheel.devNames().contains("Surges"),
                mc.screen instanceof WireWheelScreen wheel ? wheel.devNames() : mc.screen));
        shot("w5-menu", 1);
        step(10, mc -> WiresShot.pick(mc, "Surges"));
        shot("w6-menu-surges", 1);
        step(20, mc -> WiresShot.pick(mc, "5 surges"));
        step(20, mc -> server(mc, player -> {
            // The three arcs cross on screen, so the menu may be that of a neighbour.
            var boosts = WireStore.get(player.server).current(player).graph.wires().values().stream().map(Wire::boost).toList();
            check("a click sets the surges", boosts.contains(5), boosts);
        }));
        step(10, mc -> mc.setScreen(null));

        // ---- the chart
        step(30, mc -> server(mc, player -> WireNetwork.open(player, null)));
        step(30, mc -> {
            var line = WiresShot.screen(mc).devLine(BOXES[0], BOXES[2]);
            check("the chart shows the wire", line != null, BOXES[0] + " to " + BOXES[2]);
            WiresShot.click(mc, line);
        });
        step(20, mc -> check("its window", WiresShot.screen(mc).devWire() == WIRES[1] && mc.screen instanceof WireSettingsScreen window && window.devMess().isEmpty(), WiresShot.screen(mc).devWire()));
        shot("w7-chart", 1);
        step(10, mc -> check("nothing on top of anything else", WiresShot.screen(mc).devMess().isEmpty(), WiresShot.screen(mc).devMess()));
    }

    private static void look(double x, double y, double z, double atX, double atY, double atZ) {
        step(30, mc -> {
            feet = new Vec3(base.getX() + 0.5 + x, base.getY() + y - 1.6, base.getZ() + 0.5 + z);
            gaze = new Vec3(base.getX() + 0.5 + atX, base.getY() + atY, base.getZ() + 0.5 + atZ);
        });
    }

    private static void shot(String name, int count) {
        for (var i = 1; i <= count; i++) {
            var file = count == 1 ? name + ".png" : name + "-" + i + ".png";
            step(9, mc -> Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), m -> {
            }));
        }
    }

    // ---- the world

    private interface OnServer {
        void run(ServerPlayer player);
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> task.run(server.getPlayerList().getPlayers().getFirst()));
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private static void build(ServerPlayer player) {
        var level = player.serverLevel();
        level.setDayTime(5000);
        player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        player.getInventory().selected = 0;
        var net = WireStore.get(player.server).current(player);

        var source = base.offset(-4, 0, 6);
        level.setBlockAndUpdate(source, block("industrialforegoingsouls:soul_laser_base").defaultBlockState());

        try {
            var entity = level.getBlockEntity(source);
            var field = entity.getClass().getDeclaredField("soulAmount");
            field.setAccessible(true);
            field.setInt(entity, 100000);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }

        BOXES[0] = node(level, net, source);
        var boosts = new int[] { 1, 3, 6 };

        for (var i = 0; i < 3; i++) {
            var pos = base.offset(-1 + i * 2, 0, 4 + i * 2);
            level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
            var furnace = (FurnaceBlockEntity) level.getBlockEntity(pos);
            furnace.setItem(0, new ItemStack(Items.RAW_IRON, 64));
            furnace.setItem(1, new ItemStack(Items.COAL, 64));
            BOXES[1 + i] = node(level, net, pos);
            var wire = net.graph.addWire(BOXES[0], BOXES[1 + i], Kind.SOUL);
            net.graph.updateWire(wire.withBoost(boosts[i]));
            WIRES[i] = wire.id();
        }

        var chest = base.offset(-3, 0, 9);
        var barrel = base.offset(1, 0, 10);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
        ((net.minecraft.world.Container) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        WIRES[3] = net.graph.addWire(node(level, net, chest), node(level, net, barrel), Kind.ITEM).id();

        // The mod's own, beside it: a surge on a furnace, a pipe run over them.
        for (var x = 4; x <= 6; x++) {
            var pos = base.offset(x, 0, 5);

            if (x != 5) {
                level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
                var state = block("industrialforegoingsouls:soul_surge").defaultBlockState();

                for (var property : state.getProperties())
                    if (property instanceof DirectionProperty facing)
                        state = state.setValue(facing, Direction.UP);

                level.setBlockAndUpdate(pos.above(), state);
            }

            level.setBlockAndUpdate(pos.above(2), block("industrialforegoingsouls:soul_network_pipe").defaultBlockState());
        }

        for (var x = 4; x <= 6; x++) {
            var pos = base.offset(x, 2, 5);
            level.setBlockAndUpdate(pos, Block.updateFromNeighbourShapes(level.getBlockState(pos), level, pos));
            level.getBlockState(pos).handleNeighborChanged(level, pos, block("industrialforegoingsouls:soul_network_pipe"), pos.below(), false);
        }
    }

    private static int node(ServerLevel level, dev.watdafawx.foxstweaks.wires.WireNet net, BlockPos pos) {
        var result = WireNodePlacement.place(level, pos, Direction.UP, net);

        if (result != WireNodePlacement.Result.OK)
            throw new IllegalStateException(pos + ": " + result);

        var node = net.graph.nodes().values().stream().filter(n -> n.pos().equals(pos)).findFirst().orElseThrow();
        return net.graph.boxOf(node.id()).id();
    }

    private WireSoulsShot() {
    }
}
