package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.wires.WireHandClient;
import dev.watdafawx.foxstweaks.client.wires.WireLines;
import dev.watdafawx.foxstweaks.client.wires.WireWheelScreen;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only pictures of how links look in the world; {@code build.bat runWireLinesShot} (game dir {@code run-wires-world/}, on rig, with Iris). The links
 * are made up on this side, so that every kind and every state is there at once: what the server tells about real ones is in
 * {@code dev/WireHandCheck}. Both styles, each extra on its own, the Lines menu with real clicks, 160 links with their frame times.
 * {@code clip3} is Glow at work, {@code clip4} a new link. Writes {@code foxstweaks-wire-lines-check.txt}.
 */
public final class WireLinesShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final UUID NET = new UUID(1, 2);
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static BlockPos base;
    private static Vec3 feet, gaze;
    private static String film;
    private static int frame;
    private static long frames, since;
    /** Walks and looks about a little. */
    private static boolean sway;

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WireLinesShot::onTick);
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post event) -> frames++);
        if (Boolean.getBoolean("foxstweaks.wirePortals"))
            portals();
        else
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
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            mc.getWindow().setWindowed(1920, 1080);
            WiresShot.scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("wires_" + System.currentTimeMillis(),
                    new LevelSettings("wires", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT), new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc))
            return;

        if (feet != null) {
            mc.player.getAbilities().flying = true;
            mc.player.onUpdateAbilities();
            mc.player.setDeltaMovement(Vec3.ZERO);
            var turn = sway ? mc.level.getGameTime() * 0.05 : 0;
            mc.player.setPos(feet.add(Math.sin(turn) * 3, 0, Math.sin(turn * 0.7) * 1.5));
            var way = gaze.add(Math.sin(turn * 1.3) * 4, 0, 0).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
        }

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
            LOG.error("wire lines check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    /** One picture per tick, half as large. */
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

    // ---- made up links

    private static final class Scene {
        final List<WireView.Point> points = new ArrayList<>();
        final List<WireView.Line> lines = new ArrayList<>();

        int node(int x, int z, Direction face) {
            points.add(new WireView.Point(base.offset(x, 0, z), face, points.size() + 1));
            return points.size();
        }

        void link(int from, int to, Kind kind, Status status, String cargo, Tier tier) {
            var why = status == Status.MISSING ? Optional.<Component>of(Component.literal("Oak Log")) : Optional.<Component>empty();
            lines.add(new WireView.Line(lines.size() + 1, from, to, kind, tier, new WireView.Doing(status, cargo, why)));
        }

        void show() {
            WireLines.devShow(new WireView.Links(Optional.of(NET), List.copyOf(points), List.copyOf(lines)));
        }
    }

    private static String cargo(Kind kind) {
        return switch (kind) {
            case ITEM -> "minecraft:iron_ingot";
            case FLUID -> "minecraft:lava";
            case CHEMICAL -> "mekanism:oxygen";
            default -> "";
        };
    }

    /** Two columns of three pairs. */
    private static final int[][] SIX = { { -6, 3 }, { 2, 3 }, { -6, 6 }, { 2, 6 }, { -6, 9 }, { 2, 9 } };
    private static final Block[] FROM = { Blocks.BARREL, Blocks.WATER_CAULDRON, Blocks.REDSTONE_BLOCK, Blocks.IRON_BLOCK, Blocks.AMETHYST_BLOCK, Blocks.OBSERVER },
            TO = { Blocks.CHEST, Blocks.CAULDRON, Blocks.FURNACE, Blocks.COPPER_BLOCK, Blocks.ENCHANTING_TABLE, Blocks.REDSTONE_LAMP };

    private static void kinds() {
        var scene = new Scene();

        // Six places: soul wires have their own pictures, see WireSoulsShot.
        for (var kind : List.of(Kind.ITEM, Kind.FLUID, Kind.ENERGY, Kind.CHEMICAL, Kind.SOURCE, Kind.REDSTONE)) {
            var at = SIX[kind.ordinal()];
            var from = scene.node(at[0], at[1], Direction.UP);
            var to = scene.node(at[0] + 4, at[1], kind == Kind.ENERGY ? Direction.WEST : Direction.UP);
            scene.link(from, to, kind, Status.MOVING, cargo(kind), kind == Kind.FLUID ? Tier.DIAMOND : Tier.BASIC);
        }

        scene.show();
    }

    private static final Status[] STATES = { Status.MOVING, Status.NOTHING_TO_MOVE, Status.FULL, Status.MISSING, Status.CRAFTING, Status.OFF };

    private static void states() {
        var scene = new Scene();

        for (var i = 0; i < 6; i++)
            scene.link(scene.node(SIX[i][0], SIX[i][1], Direction.UP), scene.node(SIX[i][0] + 4, SIX[i][1], Direction.UP), Kind.ITEM, STATES[i], "", Tier.BASIC);

        scene.show();
    }

    /** A row of machines that pass things on, and others that have nothing to do with it. */
    private static void chain() {
        var scene = new Scene();
        var row = new int[4];

        for (var i = 0; i < 4; i++)
            row[i] = scene.node(-6 + i * 4, 6, Direction.UP);

        for (var i = 0; i < 3; i++)
            scene.link(row[i], row[i + 1], Kind.ITEM, Status.MOVING, "minecraft:gold_ingot", Tier.BASIC);

        for (var z : new int[] { 3, 9 })
            for (var x : new int[] { -6, 2 })
                scene.link(scene.node(x, z, Direction.UP), scene.node(x + 4, z, Direction.UP), z == 3 ? Kind.FLUID : Kind.ENERGY, Status.MOVING, "", Tier.BASIC);

        scene.show();
    }

    /** Half as many blocks as links, in a grid as wide as it gets. Five links in 160 are stuck. */
    private static int wide(int links) {
        return links == 160 ? 10 : links < 160 ? 5 : 25;
    }

    private static BlockPos place(int node, int links) {
        var wide = wide(links);
        return base.offset(node % wide * 3 - wide * 3 / 2 + 1, 0, 4 + node / wide * 3);
    }

    private static void many(int links) {
        var scene = new Scene();
        int nodes = links / 2, wide = wide(links);

        for (var i = 0; i < nodes; i++) {
            var at = place(i, links).subtract(base);
            scene.node(at.getX(), at.getZ(), Direction.UP);
        }

        for (var i = 0; i < links; i++) {
            int from = i % nodes, to = (from + (i < nodes ? 1 : wide + 2) + i % 3 * wide) % nodes, j = i % 160;
            var kind = Kind.values()[i % 6];
            scene.link(from + 1, to + 1, kind, j == 33 || j == 121 ? Status.FULL : j == 60 ? Status.MISSING : i % 4 == 3 ? Status.NOTHING_TO_MOVE : Status.MOVING, cargo(kind), Tier.BASIC);
        }

        scene.show();
    }

    // ---- the script

    private static void look(double x, double y, double z, double atX, double atY, double atZ) {
        step(6, mc -> {
            feet = new Vec3(base.getX() + 0.5 + x, base.getY() + y, base.getZ() + 0.5 + z);
            gaze = new Vec3(base.getX() + 0.5 + atX, base.getY() + atY, base.getZ() + 0.5 + atZ);
        });
    }

    /** Over the six pairs, the crosshair on none of them. */
    private static void front() {
        look(0, 2.4, -2.5, 0, 0.6, 7.5);
    }

    private static void near(int pair) {
        look(SIX[pair][0] + 2, 0.6, SIX[pair][1] - 3.6, SIX[pair][0] + 2, 0.3, SIX[pair][1]);
    }

    private static void looks(ClientConfig.WireLineStyle style, boolean cargo, boolean motion, boolean snap, boolean chain, boolean pulse) {
        ClientConfig.WIRE_LINE_STYLE.set(style);
        ClientConfig.WIRE_LINE_CARGO.set(cargo);
        ClientConfig.WIRE_LINE_MOTION.set(motion);
        ClientConfig.WIRE_LINE_SNAP.set(snap);
        ClientConfig.WIRE_LINE_CHAIN.set(chain);
        ClientConfig.WIRE_LINE_PULSE.set(pulse);
    }

    private static void plain(ClientConfig.WireLineStyle style) {
        looks(style, false, false, false, false, false);
    }

    private static final ClientConfig.WireLineStyle GLOW = ClientConfig.WireLineStyle.GLOW, CLASSIC = ClientConfig.WireLineStyle.CLASSIC;

    /** -PwirePortals: the same two real wires from both ends, before and after filling the targets. */
    private static void portals() {
        var start = new BlockPos(8, -60, 8);
        var nether = new BlockPos(8, 72, 8);
        var near = start.offset(96, 0, 0);
        var far = near.offset(256, 0, 0);
        step(60, mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var net = WireStore.get(server).current(player);
                var home = server.overworld();
                home.setDayTime(5000);
                var other = server.getLevel(Level.NETHER);
                net.graph.addWire(endpoint(home, start, net, true), endpoint(other, nether, net, false), Kind.ITEM);
                net.graph.addWire(endpoint(home, near, net, true), endpoint(home, far, net, false), Kind.ITEM);
                player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
                player.getInventory().selected = 0;
            });
        });
        for (var status : List.of(Status.MOVING, Status.FULL)) {
            if (status == Status.FULL)
                step(48, mc -> {
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> {
                        fill(server.getLevel(Level.NETHER), nether);
                        fill(server.overworld(), far);
                    });
                });
            visit(start, false, "dimension-out", status);
            visit(nether, true, "dimension-in", status);
            visit(near, false, "distance-out", status);
            visit(far, false, "distance-in", status);
        }
    }

    private static int endpoint(ServerLevel level, BlockPos pos, WireNet net, boolean sends) {
        level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
        level.getChunkAt(pos);
        if (level.dimension() == Level.NETHER) {
            for (var p : BlockPos.betweenClosed(pos.offset(-6, -1, -6), pos.offset(6, 6, 6)))
                level.setBlockAndUpdate(p, (p.getY() < pos.getY() ? Blocks.NETHERRACK : Blocks.AIR).defaultBlockState());
            for (var x : new int[] { -3, 3 })
                level.setBlockAndUpdate(pos.offset(x, 0, 2), Blocks.SHROOMLIGHT.defaultBlockState());
        }
        level.setBlockAndUpdate(pos, (sends ? Blocks.BARREL : Blocks.CHEST).defaultBlockState());
        if (sends)
            fill(level, pos);
        var result = WireNodePlacement.place(level, pos, Direction.UP, net);
        if (result != WireNodePlacement.Result.OK)
            throw new IllegalStateException(pos + ": " + result);
        // A newly forced chunk can accept the node before its entity lookup is live.
        var node = net.graph.nodes().values().stream().filter(n -> n.dimension().equals(level.dimension().location()) && n.pos().equals(pos)).findFirst().orElseThrow();
        return net.graph.boxOf(node.id()).id();
    }

    private static void fill(ServerLevel level, BlockPos pos) {
        var inventory = (Container) level.getBlockEntity(pos);
        for (int slot = 0; slot < inventory.getContainerSize(); slot++)
            inventory.setItem(slot, new ItemStack(Items.IRON_INGOT, 64));
    }

    private static void visit(BlockPos pos, boolean nether, String name, Status status) {
        step(55, mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getPlayerList().getPlayers().getFirst().teleportTo(
                    server.getLevel(nether ? Level.NETHER : Level.OVERWORLD), pos.getX() + 1.6, pos.getY(), pos.getZ() - 3.1, 16, 10));
        });
        step(5, mc -> {
            var links = WireLines.devLinks();
            var point = links.points().stream().filter(p -> p.pos().equals(pos)).findFirst().orElseThrow();
            var line = links.lines().stream().filter(l -> l.from() == point.box() || l.to() == point.box()).findFirst().orElseThrow();
            check(name + " " + status, line.doing().status() == status && WireLines.devDrawn() > 0
                    && (mc.level.dimension() == Level.NETHER) == nether && pos.closerToCenterThan(mc.player.position(), 6), line.toString());
        });
        shot(name + "-" + status.name());
    }

    private static void script() {
        step(30, mc -> {
            check("shaders are on, if Iris is there", WiresShot.shaders(), "off");
            check("as delivered: Glow with cargo, snap and chain", ClientConfig.WIRE_LINE_STYLE.getDefault() == GLOW && ClientConfig.WIRE_LINE_CARGO.getDefault() && !ClientConfig.WIRE_LINE_MOTION.getDefault()
                    && ClientConfig.WIRE_LINE_SNAP.getDefault() && ClientConfig.WIRE_LINE_CHAIN.getDefault() && !ClientConfig.WIRE_LINE_PULSE.getDefault(), "");
            base = mc.player.blockPosition();
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                var level = player.serverLevel();
                level.setDayTime(5000);
                player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
                player.getInventory().selected = 0;
                blocks(level, 0);
            });
        });
        step(20, mc -> mc.player.getInventory().selected = 0);

        if (Boolean.getBoolean("foxstweaks.wireLinesCost")) {
            look(0, 7, -3, 0, 0, 12);
            costs();
            return;
        }

        for (var style : ClientConfig.WireLineStyle.values()) {
            var name = style == GLOW ? "glow" : "classic";
            front();
            step(12, mc -> {
                plain(style);
                kinds();
            });
            shot("l1-" + name + "-kinds");
            near(1);
            shot("l2-" + name + "-near");
            front();
            step(12, mc -> states());
            shot("l3-" + name + "-states");
        }

        // ---- the words
        step(2, mc -> plain(GLOW));

        for (var i : new int[] { 2, 3 }) {
            var at = i;
            step(8, mc -> {
                var middle = WireLines.devMiddle(at + 1);
                feet = middle.add(0, -1.3, -2.6);
                gaze = middle;
            });
            step(1, mc -> {
                var says = String.valueOf(WireHandClient.state() == null ? null : WireHandClient.state().getString());
                check("aimed at, it says what is wrong: " + STATES[at], says.contains(at == 2 ? "! Target is full or refuses it" : "! Missing for crafting: Oak Log"), says);
            });
            shot("l4-aimed-" + (at == 2 ? "full" : "missing"));
        }

        // ---- the extras, one by one
        extra("a-cargo", GLOW, true, false, false, false, false);
        extra("a-cargo-classic", CLASSIC, true, false, false, false, false);
        extra("b-motion", GLOW, false, true, false, false, false);
        step(1, mc -> looks(GLOW, false, true, false, false, false));
        near(1);
        shot("l6-b-fluid-near");
        look(SIX[2][0] + 6, 0.8, SIX[2][1] - 1.6, 4, 0.8, SIX[2][1]);
        look(-4, 0.9, SIX[2][1] - 3.4, -4, 0.4, SIX[2][1]);
        front();
        extra("f-pulse", GLOW, false, false, false, false, true);

        for (var i = 0; i < 6; i++)
            shot("l5-f-pulse-later-" + i);

        // Aimed at the second of the row.
        for (var on : new boolean[] { false, true }) {
            look(-2, 1.7, 3, -2, 0.6, 6);
            step(12, mc -> {
                looks(GLOW, false, false, false, on, false);
                chain();
            });
            step(1, mc -> check("the crosshair is on the machine", mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getBlockPos().equals(base.offset(-2, 0, 6)), "" + mc.hitResult));
            shot("l7-e-chain-" + (on ? "on" : "off"));
        }

        // ---- a new one
        front();
        near(0);
        step(10, mc -> {
            looks(GLOW, true, false, true, true, false);
            WireLines.devShow(new WireView.Links(Optional.of(NET), List.of(), List.of()));
        });
        step(4, mc -> film(true, "clip4"));
        step(26, mc -> {
            var scene = new Scene();
            scene.link(scene.node(-6, 3, Direction.UP), scene.node(-2, 3, Direction.UP), Kind.ITEM, Status.MOVING, "minecraft:iron_ingot", Tier.BASIC);
            scene.show();
        });
        step(1, mc -> film(false, null));

        // ---- as it comes, moving
        front();
        step(14, mc -> {
            looks(GLOW, true, false, true, true, false);
            kinds();
        });
        step(1, mc -> film(true, "clip3"));
        step(44, mc -> {
        });
        step(1, mc -> film(false, null));

        // ---- the menu
        look(0, 0, -1, 0, -1, 0.6);
        step(2, WiresShot::use);
        step(1, mc -> since = frames);
        until("the menu opens", mc -> mc.screen instanceof WireWheelScreen);
        pick("Lines");
        step(1, mc -> check("the Lines menu", mc.screen instanceof WireWheelScreen wheel && wheel.devNames().equals(List.of("Glow", "Classic", "Cargo", "Motion", "Snap", "Chain", "Pulse")),
                mc.screen instanceof WireWheelScreen wheel ? wheel.devNames().toString() : String.valueOf(mc.screen)));

        for (var scale : new int[] { 2, 4, 3 }) {
            step(8, mc -> WiresShot.scale(mc, scale));
            hover("Motion");
            step(1, mc -> check("scale " + scale + ": every name fits its wedge", mc.screen instanceof WireWheelScreen wheel && wheel.devWrong().isEmpty(),
                    mc.screen instanceof WireWheelScreen wheel ? wheel.devWrong().toString() : ""));
            shot("l8-menu-lines-scale-" + scale);
        }

        pick("Classic");
        step(1, mc -> check("Classic is chosen, the menu stays", ClientConfig.WIRE_LINE_STYLE.get() == CLASSIC && mc.screen instanceof WireWheelScreen, ClientConfig.WIRE_LINE_STYLE.get() + " " + mc.screen));
        pick("Motion");
        pick("Cargo");
        step(1, mc -> check("the switches switch", ClientConfig.WIRE_LINE_MOTION.get() && !ClientConfig.WIRE_LINE_CARGO.get(), ""));
        step(2, mc -> {
            var file = Files.readString(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("foxstweaks-client.toml"));
            check("and it is kept", file.contains("wireLineStyle = \"CLASSIC\"") && file.contains("wireLineMotion = true") && file.contains("wireLineCargo = false"), "not in the file");
        });
        shot("l8-menu-lines-classic");
        pick("Glow");
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- 160 of them
        step(30, mc -> mc.getSingleplayerServer().execute(() -> blocks(mc.getSingleplayerServer().overworld(), 1)));
        look(0, 7, -3, 0, 0, 12);
        // Past the lines, or the one in the middle is always aimed at.
        step(2, mc -> mc.options.keyShift.setDown(true));
        step(30, mc -> {
            looks(GLOW, true, false, false, true, false);
            many(160);
        });
        step(20, mc -> {
            mc.player.getInventory().selected = 0;
            plain(CLASSIC);
        });
        step(1, mc -> check("all 160 are drawn", WireLines.devDrawn() == 160, "" + WireLines.devDrawn()));
        shot("l9-160-classic");
        step(12, mc -> looks(GLOW, true, false, true, true, false));
        shot("l9-160-glow");
        costs();
        step(20, mc -> {
            blocksLater(1);
            many(160);
        });
        look(0, 7, -3, 0, 0, 12);
        step(2, mc -> {
            mc.player.getInventory().selected = 0;
            looks(GLOW, true, false, true, true, false);
        });

        // ---- at night, and against the sky
        step(30, mc -> mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().overworld().setDayTime(18000)));
        shot("l9-160-glow-night");
        step(4, mc -> mc.options.keyShift.setDown(false));
        shot("l9-160-glow-night-one-aimed");
        step(20, mc -> mc.getSingleplayerServer().execute(() -> blocks(mc.getSingleplayerServer().overworld(), 0)));
        front();
        step(20, mc -> kinds());
        shot("l10-glow-night");
        step(20, mc -> plain(CLASSIC));
        shot("l10-classic-night");
        step(30, mc -> {
            looks(GLOW, true, false, true, true, false);
            mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().overworld().setDayTime(5000));
        });
        look(-4, -1.2, -0.6, -3.2, 1.8, 3);
        shot("l11-glow-sky");
        step(1, mc -> looks(GLOW, true, false, true, true, false));
    }

    private static void extra(String name, ClientConfig.WireLineStyle style, boolean cargo, boolean motion, boolean snap, boolean chain, boolean pulse) {
        front();
        step(12, mc -> {
            looks(style, cargo, motion, snap, chain, pulse);
            kinds();
        });
        shot("l5-" + name);
    }

    private static void blocksLater(int scene) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        server.execute(() -> blocks(server.overworld(), scene));
    }

    private record Setting(String name, Runnable set) {
    }

    private static final List<Setting> SETTINGS = List.of(new Setting("without the tool", () -> Minecraft.getInstance().player.getInventory().selected = 5),
            new Setting("Classic", () -> plain(CLASSIC)), new Setting("Classic, every extra", () -> looks(CLASSIC, true, true, true, true, true)),
            new Setting("Glow, as delivered", () -> looks(GLOW, true, false, true, true, false)), new Setting("Glow, every extra", () -> looks(GLOW, true, true, true, true, true)));
    private static final int ROUNDS = 4;

    /** What they cost, from few to very many, while the camera moves as a player's does. */
    private static void costs() {
        for (var links : Arrays.stream(System.getProperty("foxstweaks.wireLinks", "40,160,500,1000").split(",")).mapToInt(Integer::parseInt).toArray()) {
            step(30, mc -> {
                WireLinesCost.install();
                blocksLater(links);
                many(links);
                sway = true;
                mc.options.keyShift.setDown(true);
            });

            for (var round = 0; round < ROUNDS; round++)
                for (var setting : SETTINGS) {
                    step(5, mc -> {
                        WireLinesCost.stop();
                        mc.player.getInventory().selected = 0;
                        setting.set.run();
                    });
                    step(14, mc -> WireLinesCost.start(setting.name));
                }

            step(1, mc -> {
                WireLinesCost.stop();
                WireLinesCost.report(links + " links").forEach(WireLinesShot::info);
                mc.player.getInventory().selected = 0;
            });

            // The crosshair finds links now.
            step(5, mc -> mc.options.keyShift.setDown(false));
            step(20, mc -> WireLinesCost.start("Glow, pointing"));
            step(1, mc -> {
                WireLinesCost.stop();
                WireLinesCost.report(links + " links").forEach(WireLinesShot::info);
                mc.options.keyShift.setDown(true);
            });

            if (Boolean.getBoolean("foxstweaks.wireLinesProfile"))
                for (var style : new Setting[] { SETTINGS.get(1), SETTINGS.get(3) }) {
                    step(4, mc -> style.set.run());
                    step(80, mc -> WireLinesCost.record());
                    step(1, mc -> WireLinesCost.recorded(links + " links, " + style.name).forEach(WireLinesShot::info));
                }

            shot("l12-" + links + "-moving");
        }

        step(1, mc -> sway = false);
    }

    private static void info(String line) {
        REPORT.add(line);
        LOG.info("Wire lines check: PASS measured: {}", line);
    }

    private static void until(String name, java.util.function.Predicate<Minecraft> done) {
        var left = new int[] { 100 };
        step(1, mc -> {
            if (done.test(mc))
                check(name, true, "");
            else if (left[0]-- > 0)
                next--;
            else
                check(name, false, String.valueOf(mc.screen));
        });
    }

    private static void hover(String name) {
        step(6, mc -> {
            var at = mc.screen instanceof WireWheelScreen wheel ? wheel.devAt(name) : null;

            if (at == null)
                throw new IllegalStateException("no button " + name + " in " + mc.screen);

            WiresShot.at(mc, new double[] { at[0], at[1] });
        });
    }

    private static void pick(String name) {
        hover(name);
        step(5, mc -> {
            WiresShot.press(mc, 0, true);
            WiresShot.press(mc, 0, false);
        });
    }

    private static void blocks(net.minecraft.server.level.ServerLevel level, int scene) {
        for (var x = -40; x <= 40; x++)
            for (var z = 2; z < 66; z++)
                level.setBlockAndUpdate(base.offset(x, 0, z), Blocks.AIR.defaultBlockState());

        for (var i = 0; scene == 0 && i < 6; i++) {
            level.setBlockAndUpdate(base.offset(SIX[i][0], 0, SIX[i][1]), FROM[i].defaultBlockState());
            level.setBlockAndUpdate(base.offset(SIX[i][0] + 4, 0, SIX[i][1]), TO[i].defaultBlockState());
        }

        for (var i = 0; scene == 1 && i < 80; i++)
            level.setBlockAndUpdate(place(i, 160), FROM[i % 6].defaultBlockState());

        for (var i = 0; scene > 1 && i < scene / 2; i++)
            level.setBlockAndUpdate(place(i, scene), FROM[i % 6].defaultBlockState());
    }

    private static void film(boolean on, String name) {
        film = on ? name : null;
        frame = 0;
    }

    private static void shot(String name) {
        step(4, mc -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        }));
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Wire lines check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wire-lines-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the report", e);
        }

        mc.stop();
    }

    private WireLinesShot() {
    }
}
