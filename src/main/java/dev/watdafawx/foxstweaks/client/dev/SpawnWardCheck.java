package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.SpawnWardScreen;
import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWard;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of the Spawn Ward screen (run {@code build.bat runSpawnWardCheck} on rig; needs TorchMaster in
 * run-ward/mods): opens it through the block's real right-click, edits its widgets, and asserts the server's ward
 * changed. Screenshots land in run-ward/screenshots. Report: run-ward/foxstweaks-spawnward-check.txt.
 */
public final class SpawnWardCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos WARD = new BlockPos(0, -60, 8);

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SpawnWardCheck::onTick);
        scenarios();
    }

    private static void scenarios() {
        add(40, () -> {
            onServer(p -> {
                var level = p.serverLevel();
                level.setDayTime(6000);
                level.setBlockAndUpdate(WARD, SpawnWard.BLOCK.get().defaultBlockState());
                p.teleportTo(level, 0.5, -60.0, 4.5, 0f, 20f);
                return null;
            });
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.guiScale().set(3);
            mc.options.hideGui = true;
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();
        });

        add(30, () -> {
            var mc = Minecraft.getInstance();
            shot("spawnward-block.png");
            mc.options.hideGui = false;
            // The block's own right-click, so the payload takes the same road a player's click does.
            onServer(p -> {
                var state = p.serverLevel().getBlockState(WARD);
                state.useWithoutItem(p.serverLevel(), p, new BlockHitResult(Vec3.atCenterOf(WARD), net.minecraft.core.Direction.UP, WARD, false));
                return null;
            });
        });

        add(20, () -> {
            var mc = Minecraft.getInstance();
            check("right-click opened the Spawn Ward screen", mc.screen instanceof SpawnWardScreen, String.valueOf(mc.screen));
            check("default box shows -64..64 in X", boxes().get(0).getValue().equals("-64") && boxes().get(2).getValue().equals("64"),
                    boxes().get(0).getValue() + ".." + boxes().get(2).getValue());
            shot("spawnward-gui-default.png");

            // Boxes: 0 AX, 1 AZ, 2 BX, 3 BZ, 4 Y1, 5 Y2, 6 radius. Buttons: 0 mega, 1 dread, 2 hereA, 3 hereB, 4 full, 5 centre,
            // 6 access, 7 show, 8 apply, 9 done.
            // Off and on again, so only the dread switch ends up changed.
            check("mega switch clicks", click(0) == 1 && click(0) == 1, "");
            boxes().get(0).setValue("-50");
            boxes().get(1).setValue("-40");
            boxes().get(2).setValue("70");
            boxes().get(3).setValue("90");
            boxes().get(4).setValue("60");
            boxes().get(5).setValue("-10");
            click(1);
            // Only me -> Anyone (no FTB Teams here, so the team step is skipped).
            click(6);
            click(8);
        });

        add(10, () -> {
            var w = ward();
            check("Apply reached the server: corners, swapped Y put in order, mega on, dread off",
                    w != null && w.mega && !w.dread && w.minX == -50 && w.maxX == 70 && w.minZ == -40 && w.maxZ == 90
                            && w.minY == -10 && w.maxY == 60,
                    w == null ? "no ward" : w.mega + "/" + w.dread + " x" + w.minX + ".." + w.maxX + " z" + w.minZ + ".." + w.maxZ
                            + " y" + w.minY + ".." + w.maxY);
            check("the access button reached the server (Only me -> Anyone)",
                    w != null && w.access == dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess.PUBLIC, w == null ? "no ward" : String.valueOf(w.access));
            shot("spawnward-gui-edited.png");

            click(2);
            check("Here (corner A) takes the player's block", boxes().get(0).getValue().equals("0") && boxes().get(1).getValue().equals("4"),
                    boxes().get(0).getValue() + "," + boxes().get(1).getValue());
            boxes().get(6).setValue("10");
            click(5);
            check("Centre on block with radius 10", boxes().get(0).getValue().equals("-10") && boxes().get(2).getValue().equals("10")
                    && boxes().get(1).getValue().equals("-2") && boxes().get(3).getValue().equals("18"),
                    boxes().get(0).getValue() + " " + boxes().get(1).getValue() + " " + boxes().get(2).getValue() + " " + boxes().get(3).getValue());
            click(4);
            check("Full height spans the world", !boxes().get(4).getValue().equals(boxes().get(5).getValue()),
                    boxes().get(4).getValue() + ".." + boxes().get(5).getValue());
            click(9);
        });

        add(10, () -> {
            var mc = Minecraft.getInstance();
            var w = ward();
            check("Done closes the screen", !(mc.screen instanceof SpawnWardScreen), String.valueOf(mc.screen));
            check("Done applied the centred box", w != null && w.minX == -10 && w.maxX == 10 && w.minZ == -2 && w.maxZ == 18,
                    w == null ? "no ward" : w.minX + ".." + w.maxX + " z" + w.minZ + ".." + w.maxZ);

            // Someone who may only look: every control is off, nothing is sent.
            SpawnWardScreen.open(new OpenSpawnWardPayload(WARD, true, false, -10, 10, -60, -40, -2, 18, 512, -64, 319, false, "Steve", 0, false, true));
        });

        add(10, () -> {
            var mc = Minecraft.getInstance();
            boolean allOff = mc.screen instanceof SpawnWardScreen s && s.children().stream()
                    .filter(c -> c instanceof Button || c instanceof EditBox)
                    .allMatch(c -> {
                        if (c instanceof Button b)
                            return !b.active || b.getMessage().getString().equals("Done") || b.getMessage().getString().startsWith("Keep area shown");
                        return !((EditBox) c).active;
                    });
            check("read-only screen has every control off except Done and Keep area shown", allOff, "");
            shot("spawnward-gui-readonly.png");
            mc.setScreen(null);
        });

        // ---- the box drawn in the world ---------------------------------------------------------------------------------
        // A small box (so its walls are near enough for the grid), the ward item in hand, standing inside and looking at a wall.
        add(10, () -> {
            onServer(p -> {
                var w = SpawnWardData.get(p.serverLevel()).get(WARD);
                w.minX = -12; w.maxX = 12; w.minZ = -2; w.maxZ = 22; w.minY = -61; w.maxY = -40;
                w.mega = true;
                w.dread = false;
                SpawnWardData.get(p.serverLevel()).setDirty();
                p.getInventory().setItem(p.getInventory().selected, new net.minecraft.world.item.ItemStack(SpawnWard.ITEM.get()));
                p.teleportTo(p.serverLevel(), 0.5, -60.0, 4.5, 0f, 10f);
                return null;
            });
            Minecraft.getInstance().options.hideGui = false;
        });
        add(90, () -> shot("spawnward-outline-inside.png"));

        // From outside, to see the whole box.
        add(5, () -> onServer(p -> {
            p.teleportTo(p.serverLevel(), 0.5, -55.0, -40.0, 0f, 5f);
            return null;
        }));
        add(40, () -> shot("spawnward-outline-outside.png"));

        // The box entirely under the ground (dirt from y -63 to -62, grass at -61), seen from the surface.
        add(5, () -> onServer(p -> {
            var w = SpawnWardData.get(p.serverLevel()).get(WARD);
            w.minX = -10; w.maxX = 10; w.minZ = -2; w.maxZ = 18; w.minY = -64; w.maxY = -62;
            SpawnWardData.get(p.serverLevel()).setDirty();
            p.teleportTo(p.serverLevel(), 0.5, -60.0, -8.0, 0f, 35f);
            return null;
        }));
        add(90, () -> {
            log("info boxes held by the client: " + dev.watdafawx.foxstweaks.client.SpawnWardOutline.debugState());
            shot("spawnward-outline-underground.png");
            onServer(p -> {
                p.teleportTo(p.serverLevel(), 0.5, -60.0, -8.0, 0f, 8f);
                return null;
            });
        });
        add(20, () -> shot("spawnward-outline-underground-flat.png"));

        // The screen open: the box follows the typed numbers and the world is not blurred.
        add(5, () -> {
            onServer(p -> {
                var w = SpawnWardData.get(p.serverLevel()).get(WARD);
                w.minX = -12; w.maxX = 12; w.minZ = -2; w.maxZ = 22; w.minY = -61; w.maxY = -40;
                SpawnWardData.get(p.serverLevel()).setDirty();
                p.teleportTo(p.serverLevel(), 0.5, -55.0, -40.0, 0f, 5f);
                return null;
            });
            onServer(p -> {
                var state = p.serverLevel().getBlockState(WARD);
                state.useWithoutItem(p.serverLevel(), p, new BlockHitResult(Vec3.atCenterOf(WARD), net.minecraft.core.Direction.UP, WARD, false));
                return null;
            });
        });
        add(40, () -> {
            boxes().get(0).setValue("-30");
            boxes().get(2).setValue("30");
        });
        add(15, () -> shot("spawnward-outline-gui-live.png"));
        add(5, () -> Minecraft.getInstance().setScreen(null));

        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-spawnward-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static SpawnWardData.Ward ward() {
        return onServer(p -> SpawnWardData.get(p.serverLevel()).get(WARD));
    }

    private static List<EditBox> boxes() {
        var out = new ArrayList<EditBox>();
        if (Minecraft.getInstance().screen instanceof Screen s)
            for (var c : s.children())
                if (c instanceof EditBox b)
                    out.add(b);
        return out;
    }

    /** A run-ward/tag.txt (e.g. "dark") prefixes every screenshot, so one build can be run under several resource packs. */
    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        String tag = "";
        try {
            Path f = mc.gameDirectory.toPath().resolve("tag.txt");
            if (Files.exists(f))
                tag = Files.readString(f).trim() + "-";
        } catch (IOException ignored) {
        }
        Screenshot.grab(mc.gameDirectory, tag + name, mc.getMainRenderTarget(), msg -> {
        });
    }

    private static int click(int buttonIndex) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof Screen screen))
            return 0;
        var buttons = new ArrayList<Button>();
        for (var child : screen.children())
            if (child instanceof Button b)
                buttons.add(b);
        if (buttonIndex >= buttons.size())
            return 0;
        var b = buttons.get(buttonIndex);
        return screen.mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0) ? 1 : 0;
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void log(String line) {
        LOG.info("SpawnWardCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void onTick(ClientTickEvent.Post e) {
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
            LOG.error("SpawnWardCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-wardcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private SpawnWardCheck() {
    }
}
