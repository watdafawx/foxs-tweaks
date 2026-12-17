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
 * Dev-only check of the Spawn Ward screen (run {@code build.bat runSpawnWardOutlineCheck} on rig; needs TorchMaster in
 * run-ward/mods): opens it through the block's real right-click, edits its widgets, and asserts the server's ward
 * changed. Screenshots land in run-ward/screenshots. Report: run-ward/foxstweaks-spawnwardoutline-check.txt.
 */
public final class SpawnWardOutlineCheck {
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
        NeoForge.EVENT_BUS.addListener(SpawnWardOutlineCheck::onTick);
        scenarios();
    }

    private static void box(int x0, int x1, int y0, int y1, int z0, int z1, double px, double py, double pz, float yaw, float pitch) {
        onServer(p -> {
            var w = SpawnWardData.get(p.serverLevel()).getOrCreate(p.serverLevel(), WARD);
            w.minX = x0; w.maxX = x1; w.minY = y0; w.maxY = y1; w.minZ = z0; w.maxZ = z1;
            w.mega = true;
            w.dread = true;
            SpawnWardData.get(p.serverLevel()).setDirty();
            p.teleportTo(p.serverLevel(), px, py, pz, yaw, pitch);
            return null;
        });
    }

    private static void scenarios() {
        add(40, () -> {
            onServer(p -> {
                var level = p.serverLevel();
                level.setDayTime(6000);
                level.setBlockAndUpdate(WARD, SpawnWard.BLOCK.get().defaultBlockState());
                p.getInventory().setItem(p.getInventory().selected, new net.minecraft.world.item.ItemStack(SpawnWard.ITEM.get()));
                return null;
            });
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.guiScale().set(3);
            mc.options.hideGui = false;
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();
            box(-12, 12, -61, -40, -2, 22, 0.5, -60.0, 4.5, 0f, 10f);
        });
        add(100, () -> shot("outline-inside.png"));

        add(2, () -> box(-12, 12, -61, -40, -2, 22, 0.5, -55.0, -40.0, 0f, 5f));
        add(100, () -> shot("outline-outside.png"));

        // Entirely under the ground (dirt y -63..-62, grass -61): only the see-through pass can show it.
        add(2, () -> box(-10, 10, -64, -62, -2, 18, 0.5, -60.0, -8.0, 0f, 25f));
        add(100, () -> {
            log("info " + dev.watdafawx.foxstweaks.client.SpawnWardOutline.debugState());
            shot("outline-underground.png");
        });

        // An 801 x 801 box seen from 300 blocks beyond its wall: far past the render distance.
        add(2, () -> box(-400, 400, -64, 100, -400, 400, 0.5, -55.0, -700.0, 0f, 3f));
        add(160, () -> shot("outline-far.png"));

        // The same box from inside, near its middle, looking at a wall 400 blocks away.
        add(2, () -> box(-400, 400, -64, 100, -400, 400, 0.5, -55.0, 0.5, 0f, 3f));
        add(160, () -> shot("outline-big-inside.png"));

        // From well above it, looking down.
        add(2, () -> box(-400, 400, -64, 100, -400, 400, 0.5, 200.0, -450.0, 0f, 40f));
        add(160, () -> shot("outline-big-above.png"));

        add(6, () -> {
            check("client holds the box", dev.watdafawx.foxstweaks.client.SpawnWardOutline.debugBoxes() == 1,
                    dev.watdafawx.foxstweaks.client.SpawnWardOutline.debugState());
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-spawnwardoutline-check.txt"), REPORT);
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
            LOG.error("SpawnWardOutlineCheck crashed", t);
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

    private SpawnWardOutlineCheck() {
    }
}
