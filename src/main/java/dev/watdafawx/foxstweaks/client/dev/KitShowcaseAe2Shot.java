package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only: the GUI kit showcase on AE2's real textures, once with AE2's default light look and once with the AE2 Darkmode
 * pack, to check the sprite coordinates in {@code KitSprites} against the real sheets (the procedural skin is covered by
 * {@link GuiKitPreviewCheck}). Needs AE2 and {@code AE2-darkmode-1.4.zip} in the game dir ({@code run-ward/} has both).
 *
 * <p>Run with {@code build.bat runKitAe2Shot}. Report {@code run-ward/foxstweaks-kit-ae2-check.txt}, shots
 * {@code kit-ae2-light.png} and {@code kit-ae2-dark.png} under {@code run-ward/screenshots/}.
 */
public final class KitShowcaseAe2Shot {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String DARK_PACK = "file/AE2-darkmode-1.4.zip";

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static List<String> originalPacks = List.of();
    private static int failures;
    private static boolean started;
    private static int tick;
    private static int nextAt;
    private static int index;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(KitShowcaseAe2Shot::onTick);
        scenarios();
    }

    private static void scenarios() {
        add(20, () -> {
            var mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            originalPacks = new ArrayList<>(mc.getResourcePackRepository().getSelectedIds());
            started = true;
            setTheme(SpawnWardThemeMode.AUTO);
            selectPacks(false);
        });
        add(200, () -> Minecraft.getInstance().setScreen(new KitShowcaseScreen()));
        add(30, () -> {
            var t = FoxKit.PREFS.loadTheme();
            check("light pack: AE2 skin, light", t.skin == GuiKitTheme.Skin.AE2_TEXTURES && !t.dark, t.skin + " dark=" + t.dark);
            shot("kit-ae2-light.png");
            selectPacks(true);
        });
        add(200, () -> Minecraft.getInstance().setScreen(new KitShowcaseScreen()));
        add(30, () -> {
            var t = FoxKit.PREFS.loadTheme();
            check("dark pack: AE2 skin, dark", t.skin == GuiKitTheme.Skin.AE2_TEXTURES && t.dark, t.skin + " dark=" + t.dark);
            shot("kit-ae2-dark.png");
            // Opposite polarity on the dark pack falls back to the procedural light skin.
            setTheme(SpawnWardThemeMode.LIGHT);
            Minecraft.getInstance().setScreen(new KitShowcaseScreen());
        });
        add(30, () -> {
            var t = FoxKit.PREFS.loadTheme();
            check("dark pack, LIGHT forced: procedural light", t.skin == GuiKitTheme.Skin.PROCEDURAL_LIGHT, t.skin.toString());
            shot("kit-ae2-forced-light.png");
            setTheme(SpawnWardThemeMode.AUTO);
            restorePacks();
        });
        add(40, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-kit-ae2-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static void selectPacks(boolean dark) {
        var mc = Minecraft.getInstance();
        var repo = mc.getResourcePackRepository();
        repo.reload();
        Set<String> ids = new LinkedHashSet<>(originalPacks);
        ids.remove(DARK_PACK);
        if (dark)
            ids.add(DARK_PACK);
        repo.setSelected(ids);
        mc.reloadResourcePacks();
    }

    private static void restorePacks() {
        var mc = Minecraft.getInstance();
        mc.getResourcePackRepository().setSelected(originalPacks);
        mc.options.save();
    }

    private static void setTheme(SpawnWardThemeMode mode) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_THEME.set(mode);
            ClientConfig.SPAWN_WARD_THEME.save();
        }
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
        LOG.info("KitShowcaseAe2Shot {}", line);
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

        if (!started && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            tick++;
            if (tick < nextAt)
                return;
        }
        tick++;
        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).waitTicks;
        if (tick < nextAt || index >= STEPS.size())
            return;

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("KitShowcaseAe2Shot crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private KitShowcaseAe2Shot() {
    }
}
