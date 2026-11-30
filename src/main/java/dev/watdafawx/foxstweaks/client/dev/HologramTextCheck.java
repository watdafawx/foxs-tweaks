package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of TEXT hologram layers: every preset is drawn and screenshotted, each must change the picture
 * against an empty-hologram baseline, and the ticker must differ between two times. Run with
 * {@code build.bat runHologramTextCheck} on rig. Report {@code run-hologram-text/foxstweaks-hologram-text-check.txt},
 * screenshots in {@code run-hologram-text/screenshots}.
 */
public final class HologramTextCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos POS = new BlockPos(0, -60, 0);
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int stage;
    private static int waitUntil;
    private static int presetIndex;
    private static String hologramId = "";
    private static int[] baseline;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTextCheck::onTick);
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
        if (mc.player == null || mc.getSingleplayerServer() == null)
            return;
        tick++;
        if (tick < waitUntil)
            return;
        try {
            step(mc);
        } catch (Throwable t) {
            LOG.error("HologramTextCheck crashed", t);
            check("no exception", false, t.toString());
            finish();
            stage = 99;
        }
    }

    private static void step(Minecraft mc) {
        List<String> presets = HologramText.PRESETS;
        switch (stage) {
            case 0 -> {
                onServer(player -> {
                    player.serverLevel().setDayTime(6000);
                    player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                    player.teleportTo(player.serverLevel(), 0.5, -60.0, 7.5, 180.0F, 0.0F);
                    HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
                    hologramId = spec == null ? "" : spec.id();
                    return null;
                });
                check("hologram created", !hologramId.isEmpty(), "none");
                wait(40, 1);
            }
            case 1 -> {
                shot("base.png");
                wait(15, 2);
            }
            case 2 -> {
                baseline = pixels("base.png");
                setLayer(presets.get(presetIndex));
                wait(60, 3); // bake + sync
            }
            case 3 -> {
                shot("text-" + presets.get(presetIndex) + ".png");
                wait(15, 4);
            }
            case 4 -> {
                String name = presets.get(presetIndex);
                int diff = diff(baseline, pixels("text-" + name + ".png"));
                check("preset " + name + " changes the picture", diff > 300, "diff pixels " + diff);
                if (name.equals("ticker")) {
                    wait(1, 5);
                    return;
                }
                next(presets);
            }
            case 5 -> { // ticker second time
                shot("text-ticker-later.png");
                wait(15, 6);
            }
            case 6 -> {
                int diff = diff(pixels("text-ticker.png"), pixels("text-ticker-later.png"));
                check("ticker scrolls between shots", diff > 100, "diff pixels " + diff);
                next(presets);
            }
            case 7 -> {
                finish();
                stage = 99;
            }
            default -> {
            }
        }
    }

    private static void next(List<String> presets) {
        presetIndex++;
        if (presetIndex >= presets.size()) {
            stage = 7;
            waitUntil = tick + 2;
            return;
        }
        setLayer(presets.get(presetIndex));
        wait(60, 3);
    }

    private static void setLayer(String preset) {
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            HologramLayer layer = HologramLayer.text(HologramText.sampleFor(preset), HologramText.preset(preset), 1.2F);
            Holograms.save(player.serverLevel(), spec.withLayers(List.of(layer)));
            Holograms.sync(player.serverLevel());
            return null;
        });
    }

    private static void wait(int ticks, int nextStage) {
        waitUntil = tick + ticks;
        stage = nextStage;
    }

    private static int[] pixels(String name) {
        try (InputStream in = Files.newInputStream(Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve(name));
             NativeImage img = NativeImage.read(in)) {
            int[] out = new int[img.getWidth() * img.getHeight()];
            for (int y = 0; y < img.getHeight(); y++)
                for (int x = 0; x < img.getWidth(); x++)
                    out[y * img.getWidth() + x] = img.getPixelRGBA(x, y);
            return out;
        } catch (IOException e) {
            log("info screenshot read failed: " + e);
            return new int[0];
        }
    }

    private static int diff(int[] a, int[] b) {
        if (a.length == 0 || a.length != b.length)
            return 0;
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            int p = a[i], q = b[i];
            int d = Math.abs((p & 0xFF) - (q & 0xFF)) + Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF))
                    + Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF));
            if (d > 60)
                n++;
        }
        return n;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void finish() {
        log(failures == 0 ? "ALL PASS" : failures + " FAILED");
        try {
            Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-text-check.txt");
            Files.write(out, REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("report write failed", e);
        }
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
    }

    private static void log(String line) {
        LOG.info("HologramTextCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-textcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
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

    private HologramTextCheck() {
    }
}
