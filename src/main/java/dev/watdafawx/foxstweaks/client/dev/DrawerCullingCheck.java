package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.DrawerDisplayCulling;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.world.level.material.Fluids;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only end-to-end check for Functional Storage drawer display culling ({@link DrawerDisplayCulling},
 * {@code FunctionalStorageDrawerCullingMixin}, {@code FunctionalStorageFluidDrawerCullingMixin}).
 *
 * <p>Run on rig with {@code build.bat runDrawerCullingCheck} (game dir {@code run-drawer-cull/}; place
 * {@code functionalstorage}, {@code titanium} and {@code sodium} jars in {@code run-drawer-cull/mods/}).
 * Verifies: front-facing drawers render, drawers behind the camera in the same 16x16x16 chunk section are
 * frustum-culled (and render again when the toggle is turned off), away-facing drawers in front are
 * backface-culled, custom UP/DOWN facings render from front and cull from behind, third-person front camera
 * follows the active camera view, and drawer block interactions still work. Writes
 * {@code run-drawer-cull/foxstweaks-drawer-cull-check.txt} + screenshots and quits. Never installed in production.
 */
public final class DrawerCullingCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String REPORT_FILE = "foxstweaks-drawer-cull-check.txt";

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static boolean built;
    private static int tick;
    private static int nextAt;
    private static int index;

    // All placed inside one 16x16x16 chunk section [0..15, 64..79, 0..15] so Sodium keeps the section visible
    // even when the player turns away from the drawers.
    private static final BlockPos FRONT_DRAWER = new BlockPos(4, 65, 10);
    private static final BlockPos FLUID_DRAWER = new BlockPos(5, 65, 10);
    private static final BlockPos COMPACT_DRAWER = new BlockPos(6, 65, 10);
    private static final BlockPos AWAY_DRAWER = new BlockPos(8, 65, 10);
    private static final BlockPos UP_DRAWER = new BlockPos(5, 64, 8);
    private static final BlockPos DOWN_DRAWER = new BlockPos(5, 70, 8);

    public static void install() {
        NeoForge.EVENT_BUS.addListener(DrawerCullingCheck::onTick);
        buildSteps();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String line) {
        REPORT.add(line);
        LOG.info("[DrawerCullingCheck] {}", line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            log("PASS " + name + (detail.isEmpty() ? "" : " (" + detail + ")"));
        } else {
            failures++;
            log("FAIL " + name + " -> " + detail);
        }
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
            return;
        }
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null)
            return;

        tick++;
        if (index >= STEPS.size())
            return;
        if (tick < nextAt)
            return;

        Step step = STEPS.get(index++);
        try {
            step.run().run();
        } catch (Throwable t) {
            check("step " + index + " exception", false, t.toString());
            LOG.error("[DrawerCullingCheck] step failed", t);
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks();
    }

    private static void buildSteps() {
        // 1. Provision flat room + real Functional Storage drawers on server thread.
        add(40, () -> {
            Minecraft mc = Minecraft.getInstance();
            MinecraftServer srv = mc.getSingleplayerServer();
            srv.execute(() -> {
                ServerLevel level = srv.overworld();
                // Clear area around [0..12, 63..74, 0..14] and lay a stone floor at y=63.
                for (int x = 0; x <= 12; x++) {
                    for (int z = 0; z <= 14; z++) {
                        level.setBlock(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState(), 3);
                        for (int y = 64; y <= 74; y++)
                            level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                level.setDayTime(6000);

                Block oak1 = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("functionalstorage:oak_1"));
                Block fluid1 = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("functionalstorage:fluid_1"));
                Block compact = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("functionalstorage:compacting_drawer"));

                // Row of 8 oak_1 drawers facing NORTH (toward player at z=6)
                for (int dx = 0; dx < 4; dx++) {
                    for (int dy = 0; dy < 2; dy++) {
                        BlockPos p = new BlockPos(2 + dx, 65 + dy, 10);
                        if (p.equals(FLUID_DRAWER) || p.equals(COMPACT_DRAWER))
                            continue;
                        placeDrawer(level, p, oak1, Direction.NORTH);
                        fillItemDrawer(level, p, new ItemStack(Items.DIAMOND_BLOCK, 32));
                    }
                }
                placeDrawer(level, FLUID_DRAWER, fluid1, Direction.NORTH);
                fillFluidDrawer(level, FLUID_DRAWER, new FluidStack(Fluids.WATER, 4000));

                placeDrawer(level, COMPACT_DRAWER, compact, Direction.NORTH);
                fillItemDrawer(level, COMPACT_DRAWER, new ItemStack(Items.IRON_BLOCK, 16));

                // Facing AWAY from player at z=6 (points SOUTH)
                placeDrawer(level, AWAY_DRAWER, oak1, Direction.SOUTH);
                fillItemDrawer(level, AWAY_DRAWER, new ItemStack(Items.GOLD_BLOCK, 32));

                // Custom UP (floor) and DOWN (ceiling) drawers
                placeDrawer(level, UP_DRAWER, oak1, Direction.UP);
                fillItemDrawer(level, UP_DRAWER, new ItemStack(Items.EMERALD_BLOCK, 16));

                placeDrawer(level, DOWN_DRAWER, oak1, Direction.DOWN);
                fillItemDrawer(level, DOWN_DRAWER, new ItemStack(Items.REDSTONE_BLOCK, 16));

                ServerPlayer sp = srv.getPlayerList().getPlayers().getFirst();
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                sp.teleportTo(level, 5.5, 65.0, 5.5, 0.0F, 0.0F); // yaw 0 = looking SOUTH (+Z) at z=10 drawers
                built = true;
            });
        });

        // 2. Verify facing resolution and front-facing rendering + away-facing backface culling.
        add(30, () -> {
            Minecraft mc = Minecraft.getInstance();
            check("world built", built, "");
            BlockEntity frontBe = mc.level.getBlockEntity(FRONT_DRAWER);
            BlockEntity fluidBe = mc.level.getBlockEntity(FLUID_DRAWER);
            BlockEntity awayBe = mc.level.getBlockEntity(AWAY_DRAWER);
            BlockEntity upBe = mc.level.getBlockEntity(UP_DRAWER);
            BlockEntity downBe = mc.level.getBlockEntity(DOWN_DRAWER);

            check("front drawer facing resolves NORTH", DrawerDisplayCulling.devFacingOf(frontBe) == Direction.NORTH,
                    String.valueOf(DrawerDisplayCulling.devFacingOf(frontBe)));
            check("fluid drawer facing resolves NORTH", DrawerDisplayCulling.devFacingOf(fluidBe) == Direction.NORTH,
                    String.valueOf(DrawerDisplayCulling.devFacingOf(fluidBe)));
            check("away drawer facing resolves SOUTH", DrawerDisplayCulling.devFacingOf(awayBe) == Direction.SOUTH,
                    String.valueOf(DrawerDisplayCulling.devFacingOf(awayBe)));
            check("custom UP drawer facing resolves UP", DrawerDisplayCulling.devFacingOf(upBe) == Direction.UP,
                    String.valueOf(DrawerDisplayCulling.devFacingOf(upBe)));
            check("custom DOWN drawer facing resolves DOWN", DrawerDisplayCulling.devFacingOf(downBe) == Direction.DOWN,
                    String.valueOf(DrawerDisplayCulling.devFacingOf(downBe)));

            Config.DRAWER_DISPLAY_CULLING.set(true);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            DrawerDisplayCulling.devCounting = true;
            DrawerDisplayCulling.devResetCounters();
        });

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            int rendered = DrawerDisplayCulling.devRendered;
            int frustumSkipped = DrawerDisplayCulling.devSkippedFrustum;
            int backfaceSkipped = DrawerDisplayCulling.devSkippedBackface;
            log("front-view counts: rendered=" + rendered + " frustumSkipped=" + frustumSkipped + " backfaceSkipped=" + backfaceSkipped);
            check("front drawers render when looking at them", rendered > 0, "rendered=" + rendered);
            check("away-facing drawer in view is backface-culled", backfaceSkipped > 0, "backfaceSkipped=" + backfaceSkipped);

            BlockEntity frontBe = mc.level.getBlockEntity(FRONT_DRAWER);
            BlockEntity fluidBe = mc.level.getBlockEntity(FLUID_DRAWER);
            BlockEntity awayBe = mc.level.getBlockEntity(AWAY_DRAWER);
            check("front oak drawer not skipped", !DrawerDisplayCulling.shouldSkip(frontBe), "");
            check("front fluid drawer not skipped", !DrawerDisplayCulling.shouldSkip(fluidBe), "");
            check("away oak drawer skipped", DrawerDisplayCulling.shouldSkip(awayBe), "");
            Screenshot.grab(mc.gameDirectory, "drawer-cull-front.png", mc.getMainRenderTarget(), msg -> {
            });

            // Turn 180 deg: yaw 180 = looking NORTH (-Z), drawers at z=10 are now BEHIND the camera in the same section!
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                sp.teleportTo(mc.getSingleplayerServer().overworld(), 5.5, 65.0, 5.5, 180.0F, 0.0F);
            });
        });

        // 3. Measure behind-camera culling (same 16x16x16 chunk section).
        add(15, () -> DrawerDisplayCulling.devResetCounters());

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            int rendered = DrawerDisplayCulling.devRendered;
            int frustumSkipped = DrawerDisplayCulling.devSkippedFrustum;
            int backfaceSkipped = DrawerDisplayCulling.devSkippedBackface;
            log("behind-view counts (culling ON): rendered=" + rendered + " frustumSkipped=" + frustumSkipped + " backfaceSkipped=" + backfaceSkipped);
            check("drawers behind camera are frustum-culled", frustumSkipped > 0, "frustumSkipped=" + frustumSkipped);
            check("zero drawers render while all are behind camera", rendered == 0, "rendered=" + rendered);
            Screenshot.grab(mc.gameDirectory, "drawer-cull-behind.png", mc.getMainRenderTarget(), msg -> {
            });

            // 4. Mutation check: disable toggle while still looking away -> drawers must render again under Sodium!
            Config.DRAWER_DISPLAY_CULLING.set(false);
            DrawerDisplayCulling.devResetCounters();
        });

        add(15, () -> {
            int rendered = DrawerDisplayCulling.devRendered;
            int skipped = DrawerDisplayCulling.devSkippedFrustum + DrawerDisplayCulling.devSkippedBackface;
            log("behind-view counts (culling OFF): rendered=" + rendered + " skipped=" + skipped);
            check("mutation: toggle OFF lets behind-camera drawers render again", rendered > 0 && skipped == 0,
                    "rendered=" + rendered + " skipped=" + skipped);
            Config.DRAWER_DISPLAY_CULLING.set(true);

            // 5. Third-person FRONT camera while player faces NORTH (away from drawers):
            //    the camera is placed in front of the player looking SOUTH at the player AND the drawers behind them!
            Minecraft mc = Minecraft.getInstance();
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            DrawerDisplayCulling.devResetCounters();
        });

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            int rendered = DrawerDisplayCulling.devRendered;
            log("third-person-front counts: rendered=" + rendered + " frustumSkipped=" + DrawerDisplayCulling.devSkippedFrustum);
            check("third-person front camera renders drawers visible to active camera", rendered > 0, "rendered=" + rendered);
            Screenshot.grab(mc.gameDirectory, "drawer-cull-thirdperson.png", mc.getMainRenderTarget(), msg -> {
            });

            // 6. Custom UP & DOWN facings: stand between floor UP drawer (y=64) and ceiling DOWN drawer (y=70)
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                // Look down at UP_DRAWER (5, 64, 8) from (5.5, 66.5, 8.5)
                sp.teleportTo(mc.getSingleplayerServer().overworld(), 5.5, 66.5, 8.5, 0.0F, 85.0F);
            });
        });

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            BlockEntity upBe = mc.level.getBlockEntity(UP_DRAWER);
            check("custom UP drawer visible from above", !DrawerDisplayCulling.shouldSkip(upBe), "");
            Screenshot.grab(mc.gameDirectory, "drawer-cull-up.png", mc.getMainRenderTarget(), msg -> {
            });

            // Look up at DOWN_DRAWER (5, 70, 8) from (5.5, 66.5, 8.5)
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                sp.teleportTo(mc.getSingleplayerServer().overworld(), 5.5, 66.5, 8.5, 0.0F, -85.0F);
            });
        });

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            BlockEntity downBe = mc.level.getBlockEntity(DOWN_DRAWER);
            check("custom DOWN drawer visible from below", !DrawerDisplayCulling.shouldSkip(downBe), "");
            Screenshot.grab(mc.gameDirectory, "drawer-cull-down.png", mc.getMainRenderTarget(), msg -> {
            });

            // Move above DOWN_DRAWER (y=72) looking down at its back -> must be backface-culled!
            mc.getSingleplayerServer().execute(() -> {
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                sp.teleportTo(mc.getSingleplayerServer().overworld(), 5.5, 72.0, 8.5, 0.0F, 85.0F);
            });
        });

        add(15, () -> {
            Minecraft mc = Minecraft.getInstance();
            BlockEntity downBe = mc.level.getBlockEntity(DOWN_DRAWER);
            check("custom DOWN drawer culled from above (backface)", DrawerDisplayCulling.shouldSkip(downBe), "");

            // 7. Drawer block collision & right-click interaction still intact.
            mc.getSingleplayerServer().execute(() -> {
                ServerLevel level = mc.getSingleplayerServer().overworld();
                ServerPlayer sp = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                sp.teleportTo(level, 4.5, 65.0, 8.0, 0.0F, 0.0F);
                sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_BLOCK, 4));
                BlockState st = level.getBlockState(FRONT_DRAWER);
                var shape = st.getCollisionShape(level, FRONT_DRAWER);
                int before = countItems(level, FRONT_DRAWER);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(FRONT_DRAWER).add(0, 0, -0.5),
                        Direction.NORTH, FRONT_DRAWER, false);
                st.useItemOn(sp.getMainHandItem(), level, sp, InteractionHand.MAIN_HAND, hit);
                int after = countItems(level, FRONT_DRAWER);
                check("drawer collision intact", !shape.isEmpty(), "");
                check("drawer right-click insert works", after > before, "before=" + before + " after=" + after);
            });
        });

        add(10, () -> {
            DrawerDisplayCulling.devCounting = false;
            Config.DRAWER_DISPLAY_CULLING.set(true);
            Minecraft mc = Minecraft.getInstance();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(mc.gameDirectory.toPath().resolve(REPORT_FILE), REPORT);
            } catch (IOException e) {
                LOG.error("[DrawerCullingCheck] report write failed", e);
            }
            mc.stop();
        });
    }

    private static void placeDrawer(ServerLevel level, BlockPos pos, Block block, Direction facing) {
        BlockState state = block.defaultBlockState();
        for (Property<?> p : state.getProperties()) {
            if (p instanceof DirectionProperty dp && dp.getName().equals("subfacing") && dp.getPossibleValues().contains(facing)) {
                state = state.setValue(dp, facing);
            }
        }
        level.setBlock(pos, state, 3);
    }

    private static void fillItemDrawer(ServerLevel level, BlockPos pos, ItemStack stack) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.NORTH);
        if (handler != null && handler.getSlots() > 0)
            handler.insertItem(0, stack, false);
    }

    private static int countItems(ServerLevel level, BlockPos pos) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.NORTH);
        return handler != null && handler.getSlots() > 0 ? handler.getStackInSlot(0).getCount() : -1;
    }

    private static void fillFluidDrawer(ServerLevel level, BlockPos pos, FluidStack stack) {
        IFluidHandler handler = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.NORTH);
        if (handler != null)
            handler.fill(stack, IFluidHandler.FluidAction.EXECUTE);
    }

    private static void createWorld(Minecraft mc) {
        String name = "ft-drawer-cull-" + System.currentTimeMillis();
        LevelSettings settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                true, new GameRules(), WorldDataConfiguration.DEFAULT);
        WorldOptions options = new WorldOptions(1L, false, false);
        mc.createWorldOpenFlows().createFreshLevel(name, settings, options,
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                mc.screen);
    }

    private DrawerCullingCheck() {
    }
}
