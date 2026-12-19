package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.chassis.RadialChassisBlock;
import dev.watdafawx.foxstweaks.client.HologramClient;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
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
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Dev-only end-to-end check of Create contraption holograms ({@code build.bat runCreateHologramCheck}).
 *
 * <p>Builds a real Create mechanical bearing powered by a creative motor, places three holograms
 * (on top of the arm, floating on the side of the arm, and on the stationary floor beside it),
 * assembles, rotates, and disassembles, asserting hand attach (no auto-capture since 1.106.4), live client transform parity,
 * non-capture of floor holograms, and exact rotated disassembly.
 */
public final class CreateHologramCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private record Step(int waitTicks, Runnable run) {}

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures, tick, nextAt, index;
    private static boolean worldRequested;

    private static final BlockPos MOTOR_POS = new BlockPos(0, -59, 0);
    private static final BlockPos BEARING_POS = new BlockPos(0, -58, 0);
    private static final BlockPos CHASSIS_POS = new BlockPos(0, -57, 0);
    private static final BlockPos ARM_MID_POS = new BlockPos(1, -57, 0);
    private static final BlockPos ARM_TIP_POS = new BlockPos(2, -57, 0);

    private static final BlockPos TOP_HOLO_POS = new BlockPos(2, -56, 0);
    private static final BlockPos SIDE_HOLO_POS = new BlockPos(3, -57, 0);
    private static final BlockPos FLOOR_HOLO_POS = new BlockPos(-2, -59, 0);
    /** Three blocks over the diamond, air all round: never auto-captured, only by hand. */
    private static final BlockPos HIGH_HOLO_POS = new BlockPos(2, -54, 0);

    /** The motor goes in right before assembly: a bearing already turning with its motor starts the arm part-way round. */
    private static BlockState motorStateForLater;

    private static String topId;
    private static String sideId;
    private static String floorId;
    private static String highId;
    private static org.joml.Matrix4f beforeDisassembleMatrix;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(CreateHologramCheck::onTick);

        // Step 0: position player & build the contraption + 3 holograms on the integrated server.
        add(30, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(level, 0.5, -54.0, 9.5, 180.0F, 18.0F);

                Block motorBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor"));
                Block bearingBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_bearing"));
                Block radialChassis = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:radial_chassis"));

                BlockState motorState = motorBlock.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
                BlockState bearingState = bearingBlock.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
                // Sticky east face on radial chassis grabs arm blocks (1,-57,0) and (2,-57,0) cleanly.
                BlockState chassisState = radialChassis.defaultBlockState()
                        .setValue(BlockStateProperties.AXIS, Direction.Axis.Y)
                        .setValue(RadialChassisBlock.STICKY_EAST, true);

                motorStateForLater = motorState;
                level.setBlockAndUpdate(BEARING_POS, bearingState);
                level.setBlockAndUpdate(CHASSIS_POS, chassisState);
                level.setBlockAndUpdate(ARM_MID_POS, Blocks.GOLD_BLOCK.defaultBlockState());
                level.setBlockAndUpdate(ARM_TIP_POS, Blocks.DIAMOND_BLOCK.defaultBlockState());

                // 1) Hologram on top of the diamond block at the arm tip -> attached by hand right after assembly.
                HologramSpec top = Holograms.create(level, TOP_HOLO_POS, Blocks.BEACON.defaultBlockState(), player);
                topId = top.id();

                // 2) Hologram floating beside the arm tip (air underneath) -> attached by hand right after assembly.
                HologramSpec side = Holograms.create(level, SIDE_HOLO_POS, Blocks.EMERALD_BLOCK.defaultBlockState(), player);
                sideId = side.id();

                // 3) Hologram standing on the stationary grass floor beside the rig -> must NOT capture.
                HologramSpec floor = Holograms.create(level, FLOOR_HOLO_POS, Blocks.REDSTONE_BLOCK.defaultBlockState(), player);
                floorId = floor.id();

                // 4) Hologram high over the arm -> not captured; attached by hand later, must come back on reassembly.
                HologramSpec high = Holograms.create(level, HIGH_HOLO_POS, Blocks.GLOWSTONE.defaultBlockState(), player);
                highId = high.id();
            });
        });

        // Step 1: trigger bearing assembly.
        add(15, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.execute(() -> {
                ServerLevel level = server.overworld();
                var be = level.getBlockEntity(BEARING_POS);
                if (be != null) {
                    level.setBlockAndUpdate(MOTOR_POS, motorStateForLater);
                    invoke(be, "assemble");
                    // Since 1.106.4 assembling captures nothing, so attach the two by hand in the same tick: the arm has not
                    // turned yet, so their positions relative to it are the ones they were placed at.
                    var src = server.getPlayerList().getPlayers().getFirst().createCommandSourceStack();
                    for (String id : new String[] { topId, sideId }) {
                        server.getCommands().performPrefixedCommand(src, "foxstweaks hologram attach " + id + " contraption");
                        HologramSpec at = Holograms.get(level, id);
                        REPORT.add("info attached " + id + ": yaw=" + (at == null ? "?" : at.yaw()) + " off=(" + (at == null ? "?" : at.offsetX() + "," + at.offsetZ())
                                + ") local=" + (at == null || at.contraption() == null ? "none" : at.contraption().localPos().toString())
                                + " entityYRot=" + ((AbstractContraptionEntity) invoke(be, "getMovedContraption")).getRotationState().yRotation);
                    }
                } else {
                    check("bearing block entity exists", false, "missing at " + BEARING_POS);
                }
            });
        });

        // Step 2: verify the hand attach (auto-capture ended in 1.106.4) on server + client.
        add(10, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                var bearing = level.getBlockEntity(BEARING_POS);
                boolean running = bearing != null && Boolean.TRUE.equals(invoke(bearing, "isRunning"));
                check("bearing is running", running,
                        bearing == null ? "no bearing" : "running=" + running + " exc=" + invoke(bearing, "getLastAssemblyException"));

                HologramSpec sTop = Holograms.get(level, topId);
                HologramSpec sSide = Holograms.get(level, sideId);
                HologramSpec sFloor = Holograms.get(level, floorId);

                check("server: top hologram attached by hand", sTop != null && sTop.isContraptionAttached(), String.valueOf(sTop));
                check("server: side hologram attached by hand", sSide != null && sSide.isContraptionAttached(), String.valueOf(sSide));
                check("server: floor hologram NOT stolen", sFloor != null && !sFloor.isContraptionAttached(), String.valueOf(sFloor));
            }).join();

            HologramSpec cTop = clientSpec(topId);
            HologramSpec cSide = clientSpec(sideId);
            HologramSpec cFloor = clientSpec(floorId);
            check("client: top hologram synced as contraption-attached", cTop != null && cTop.isContraptionAttached(), String.valueOf(cTop));
            check("client: side hologram synced as contraption-attached", cSide != null && cSide.isContraptionAttached(), String.valueOf(cSide));
            check("client: floor hologram synced as world-anchored", cFloor != null && !cFloor.isContraptionAttached(), String.valueOf(cFloor));

            Screenshot.grab(mc.gameDirectory, "create-hologram-1-assembled.png", mc.getMainRenderTarget(), m -> {});
        });

        // Step 3: wait for creative motor rotation, then verify live transform tracks contraption.
        add(25, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            AbstractContraptionEntity ce = server.submit(() -> {
                ServerLevel level = server.overworld();
                var bearing = level.getBlockEntity(BEARING_POS);
                return bearing != null ? (AbstractContraptionEntity) invoke(bearing, "getMovedContraption") : null;
            }).join();
            check("contraption entity alive", ce != null && ce.isAlive(), "ce=" + ce);

            HologramSpec cTop = clientSpec(topId);
            AABB liveBox = cTop != null ? cTop.box(mc.level, 1.0F) : null;
            check("client: live box resolved while rotating", liveBox != null, "null box");
            if (liveBox != null && ce != null) {
                Vec3 liveCenter = liveBox.getCenter();
                Vec3 initialCenter = Vec3.atCenterOf(TOP_HOLO_POS);
                double movedDist = liveCenter.distanceTo(initialCenter);
                check("client: top hologram moved with contraption", movedDist > 0.3,
                        "movedDist=" + String.format("%.3f", movedDist) + " live=" + liveCenter);

                // Compare against Create's own toGlobalVector for the same local block center.
                var localPos = cTop.contraption().localPos();
                // The client's own copy of the entity: the server's one is a few ticks ahead of it and a motor turns fast.
                AbstractContraptionEntity cce = mc.level.getEntity(ce.getId()) instanceof AbstractContraptionEntity a ? a : ce;
                Vec3 expected = cce.toGlobalVector(new Vec3(localPos.getX() + 0.5, localPos.getY() + 0.5, localPos.getZ() + 0.5), 1.0F);
                // The motor turns the arm too fast to compare angles between two reads: compare the distance from the axis
                // and the height here, and the exact position once it has stopped (step 4).
                double rLive = Math.hypot(liveCenter.x - 0.5, liveCenter.z - 0.5);
                double rExpected = Math.hypot(expected.x - 0.5, expected.z - 0.5);
                check("client: live radius and height match Create toGlobalVector",
                        Math.abs(rLive - rExpected) < 0.1 && Math.abs(liveCenter.y - expected.y) < 0.1,
                        "live=" + liveCenter + " expected=" + expected);
            }

            check("renderer drew all 3 holograms", HologramRenderer.lastDrawnCount() >= 3,
                    "drawn=" + HologramRenderer.lastDrawnCount());

            Screenshot.grab(mc.gameDirectory, "create-hologram-2-rotating.png", mc.getMainRenderTarget(), m -> {});
        });

        // Step 3b: exercise manual /foxstweaks hologram attach <id> contraption and detach <id> commands.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var src = player.createCommandSourceStack();
                server.getCommands().performPrefixedCommand(src, "foxstweaks hologram attach " + floorId + " contraption");
                HologramSpec attached = Holograms.get(level, floorId);
                check("command: manual attach contraption works", attached != null && attached.isContraptionAttached(),
                        String.valueOf(attached));

                server.getCommands().performPrefixedCommand(src, "foxstweaks hologram detach " + floorId);
                HologramSpec detached = Holograms.get(level, floorId);
                check("command: manual detach from contraption works", detached != null && !detached.isContraptionAttached(),
                        String.valueOf(detached));
                // Restore exact floor pos for the later floor-untouched check.
                if (detached != null) {
                    Holograms.save(level, detached.withPose(FLOOR_HOLO_POS, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, null));
                }

                HologramSpec highBefore = Holograms.get(level, highId);
                check("high hologram NOT auto-captured", highBefore != null && !highBefore.isContraptionAttached(),
                        String.valueOf(highBefore));
                server.getCommands().performPrefixedCommand(src, "foxstweaks hologram attach " + highId + " contraption");
                HologramSpec high = Holograms.get(level, highId);
                check("command: high hologram attached by hand", high != null && high.isContraptionAttached(), String.valueOf(high));
            }).join();
        });

        // Step 4: snap angle to 90 degrees, record live transform, and disassemble on server.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                var bearing = level.getBlockEntity(BEARING_POS);
                if (bearing != null) {
                    invokeFloat(bearing, "setAngle", 90.0F);
                    HologramSpec liveTop = Holograms.get(level, topId);
                    beforeDisassembleMatrix = liveTop != null ? liveTop.rootMatrix(level, 1.0F) : null;
                    invoke(bearing, "disassemble");
                }
            }).join();
        });

        // Step 5: verify disassembly baked rotated world positions & orientation cleanly.
        add(15, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                HologramSpec sTop = Holograms.get(level, topId);
                HologramSpec sSide = Holograms.get(level, sideId);
                HologramSpec sFloor = Holograms.get(level, floorId);

                check("disassemble: top detached", sTop != null && !sTop.isContraptionAttached(), String.valueOf(sTop));
                check("disassemble: side detached", sSide != null && !sSide.isContraptionAttached(), String.valueOf(sSide));
                check("disassemble: floor untouched", sFloor != null && sFloor.pos().equals(FLOOR_HOLO_POS),
                        sFloor == null ? "null" : "pos=" + sFloor.pos());

                // The arm turned by a whole number of quarter turns; where the diamond block (local 2, 0, 0, from the bearing axis
                // at x 0, z 0) landed says which. The holograms must have turned with it: top over the diamond, side one block
                // past it, both exactly as the blocks.
                BlockPos landed = null;
                for (int dx = -3; dx <= 3 && landed == null; dx++)
                    for (int dz = -3; dz <= 3; dz++)
                        if (level.getBlockState(new BlockPos(dx, -57, dz)).is(Blocks.DIAMOND_BLOCK)) {
                            landed = new BlockPos(dx, -57, dz);
                            break;
                        }
                check("disassemble: diamond block landed two blocks from the axis", landed != null && Math.abs(landed.getX()) + Math.abs(landed.getZ()) == 2,
                        "landed=" + landed);
                if (landed != null) {
                    BlockPos step = new BlockPos(Integer.signum(landed.getX()), 0, Integer.signum(landed.getZ()));
                    BlockPos expectedTop = landed.above();
                    BlockPos expectedSide = landed.offset(step);
                    check("disassemble: top hologram baked to rotated pos",
                            sTop != null && sTop.pos().equals(expectedTop),
                            sTop == null ? "null" : "pos=" + sTop.pos() + " expected=" + expectedTop);
                    check("disassemble: side hologram baked to rotated pos",
                            sSide != null && sSide.pos().equals(expectedSide),
                            sSide == null ? "null" : "pos=" + sSide.pos() + " expected=" + expectedSide);
                }
                check("disassemble: top hologram yaw is a whole quarter turn",
                        sTop != null && Math.abs(sTop.yaw() / 90.0F - Math.round(sTop.yaw() / 90.0F)) < 0.01F,
                        sTop == null ? "null" : "yaw=" + sTop.yaw());

                // Verify rotation sign matches live contraption (beforeDisassembleMatrix is from the last tick before snap).
                if (sTop != null && beforeDisassembleMatrix != null) {
                    var afterMat = sTop.rootMatrix();
                    var beforeFwd = beforeDisassembleMatrix.transformDirection(new org.joml.Vector3f(1, 0, 0));
                    var afterFwd = afterMat.transformDirection(new org.joml.Vector3f(1, 0, 0));
                    float dot = beforeFwd.dot(afterFwd);
                    check("disassemble: rotation sign matches live contraption", dot > 0.85F,
                            "beforeFwd=" + beforeFwd + " afterFwd=" + afterFwd + " dot=" + dot + " yaw=" + sTop.yaw());
                }
            }).join();

            Screenshot.grab(mc.gameDirectory, "create-hologram-3-disassembled.png", mc.getMainRenderTarget(), m -> {});
        });

        // Step 6: assemble again. Everything that came off must go back on, including the hand-attached one floating
        // three blocks over the arm (trains: disassemble at a station, assemble again).
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                HologramSpec high = Holograms.get(level, highId);
                check("disassemble: high detached", high != null && !high.isContraptionAttached(), String.valueOf(high));
                var be = level.getBlockEntity(BEARING_POS);
                if (be != null)
                    invoke(be, "assemble");
            }).join();
        });
        add(15, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                var bearing = level.getBlockEntity(BEARING_POS);
                check("reassemble: bearing running again", bearing != null && Boolean.TRUE.equals(invoke(bearing, "isRunning")),
                        bearing == null ? "no bearing" : "exc=" + invoke(bearing, "getLastAssemblyException"));
                for (String[] h : new String[][] { { "top", topId }, { "side", sideId }, { "high (hand-attached)", highId } }) {
                    HologramSpec s = Holograms.get(level, h[1]);
                    check("reassemble: " + h[0] + " back on the contraption", s != null && s.isContraptionAttached(), String.valueOf(s));
                }
                HologramSpec floor = Holograms.get(level, floorId);
                check("reassemble: floor still not stolen", floor != null && !floor.isContraptionAttached(), String.valueOf(floor));
            }).join();
            Screenshot.grab(mc.gameDirectory, "create-hologram-4-reassembled.png", mc.getMainRenderTarget(), m -> {});
        });

        // Step 7: write report and quit.
        add(10, CreateHologramCheck::finish);
    }

    @Nullable
    private static Object invoke(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static void invokeFloat(Object target, String method, float arg) {
        try {
            target.getClass().getMethod(method, float.class).invoke(target, arg);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    @Nullable
    private static HologramSpec clientSpec(String id) {
        for (HologramSpec spec : HologramClient.specs()) {
            if (spec.id().equals(id))
                return spec;
        }
        return null;
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            REPORT.add("PASS  " + name);
            LOG.info("CreateHologramCheck PASS: {}", name);
        } else {
            failures++;
            REPORT.add("FAIL  " + name + " — " + detail);
            LOG.error("CreateHologramCheck FAIL: {} — {}", name, detail);
        }
    }

    private static void finish() {
        var mc = Minecraft.getInstance();
        REPORT.add(0, failures == 0 ? "RESULT: PASS" : "RESULT: FAIL (" + failures + " failed)");
        Path out = mc.gameDirectory.toPath().resolve("foxstweaks-create-hologram-check.txt");
        try {
            Files.write(out, REPORT);
        } catch (IOException e) {
            LOG.error("Failed writing report", e);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;

        tick++;
        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).waitTicks;
        if (tick < nextAt)
            return;

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("CreateHologramCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-createhologramcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(),
                new TitleScreen());
    }

    private CreateHologramCheck() {
    }
}
