package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.IpnBridge;
import dev.watdafawx.foxstweaks.client.compat.IpnOwnButtons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only check (run {@code build.bat runIpnCheck} on rig, game dir run-ipn/ with IPN, libIPN, Kotlin for Forge, FTB Library and
 * Architectury): in the creative inventory IPN's own two buttons give way to ours in FTB's sidebar, and come back when ours are
 * switched off. Report: run-ipn/foxstweaks-ipn-check.txt.
 */
public final class IpnSidebarCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    /** Brightness where only the corner of IPN's editor button reaches, between FTB's icons. */
    private static int corner;
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(IpnSidebarCheck::onTick);
        scenarios();
    }

    private static void scenarios() {
        add(40, () -> {
            var mc = Minecraft.getInstance();
            mc.getWindow().setWindowed(1920, 1080);
            mc.options.guiScale().set(3);
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();
        });
        add(20, () -> open());
        add(40, () -> {
            var ours = IpnOwnButtons.devDrawn();
            var theirs = IpnBridge.devOwnButtons();
            check("our two buttons are in FTB's sidebar", ours[0] && ours[1], ours[0] + " " + ours[1]);
            check("IPN's own two are hidden meanwhile", Boolean.FALSE.equals(theirs[0]) && Boolean.FALSE.equals(theirs[1]),
                    theirs[0] + " " + theirs[1]);
            shot("ipn-1-ours.png");
            corner = brightness();
            // FTB asks which buttons to show when a screen opens.
            Config.IPN_SIDEBAR_BUTTONS.set(false);
            open();
        });
        add(20, () -> {
            var ours = IpnOwnButtons.devDrawn();
            var theirs = IpnBridge.devOwnButtons();
            check("switched off, ours are gone", !ours[0] && !ours[1], ours[0] + " " + ours[1]);
            check("switched off, IPN's own two are back", Boolean.TRUE.equals(theirs[0]) && Boolean.TRUE.equals(theirs[1]),
                    theirs[0] + " " + theirs[1]);
            shot("ipn-2-theirs.png");
            check("IPN's buttons are really drawn only now", brightness() - corner > 30, corner + " then " + brightness());
            Config.IPN_SIDEBAR_BUTTONS.set(true);
        });
        add(20, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-ipn-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static int brightness() {
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            return image.getPixelRGBA(56, 56) & 0xFF;
        }
    }

    private static void open() {
        var mc = Minecraft.getInstance();
        mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), false));
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String line) {
        LOG.info("IpnSidebarCheck {}", line);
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
            LOG.error("IpnSidebarCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-ipn";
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

    private IpnSidebarCheck() {
    }
}
