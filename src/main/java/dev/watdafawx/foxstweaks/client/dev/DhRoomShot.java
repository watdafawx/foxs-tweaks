package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiVerticalQuality;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.DistantHorizonsColumns;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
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

/**
 * Dev-only repro of the Distant Horizons pillars in a big roofed room. A flat world gets a real region file from the
 * player's world ({@code run-dh-room/region-src/*.mca}, copied in before any chunk of it loads), the player stands
 * where the pillars were seen with DH on Medium vertical quality, and the LODs are screenshotted with the streak fix
 * on, off and on again. The report counts how often the fix ran, which tells "not reached" from "reached, did not
 * help". {@code build.bat runDhRoomShot} on rig with DH in {@code run-dh-room/mods}; spot and view from
 * {@code -Dfoxstweaks.dhRoom.pos=x,y,z,yaw,pitch}. Report {@code run-dh-room/foxstweaks-dh-room.txt}.
 */
public final class DhRoomShot {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String WORLD = "foxstweaks-dh-room";
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean worldRequested;
    private static int index;
    private static int wait;

    private record Step(int waitTicks, Consumer<Minecraft> run) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(DhRoomShot::onTick);
        String pos = System.getProperty("foxstweaks.dhRoom.pos", "4829,21,182,7.6,-1.6").replace(',', ' ');

        add(40, mc -> {
            copyRegions(mc);
            mc.options.renderDistance().set(4);
            var graphics = DhApi.Delayed.configs.graphics();
            graphics.verticalQuality().setValue(EDhApiVerticalQuality.MEDIUM);
            graphics.caveCullingEnabled().setValue(true);
            graphics.caveCullingHeight().setValue(60);
            command(mc, "gamemode spectator @a");
            command(mc, "tp @a " + pos);
            log("at " + pos + ", fix " + Config.DH_NO_STREAKS.get());
        });
        // DH imports the saved chunks around the player; give it time.
        add(20 * 150, mc -> shot(mc, "room-1-fix-on"));
        add(1, mc -> {
            Config.DH_NO_STREAKS.set(false);
            DhApi.Delayed.renderProxy.clearRenderDataCache();
        });
        add(20 * 40, mc -> shot(mc, "room-2-fix-off"));
        add(1, mc -> {
            Config.DH_NO_STREAKS.set(true);
            DhApi.Delayed.renderProxy.clearRenderDataCache();
        });
        add(20 * 40, mc -> shot(mc, "room-3-fix-on"));
        add(1, mc -> command(mc, "tp @a " + pos.replaceFirst("^(\\S+) (\\S+)", "$1 60")));
        add(20 * 20, mc -> shot(mc, "room-4-fix-on-high"));
        add(1, DhRoomShot::finish);
    }

    private static void copyRegions(Minecraft mc) {
        Path src = mc.gameDirectory.toPath().resolve("region-src");
        Path dst = mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("region");
        try (var files = Files.list(src)) {
            Files.createDirectories(dst);
            for (Path f : files.toList()) {
                Files.copy(f, dst.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                log("copied " + f.getFileName());
            }
        } catch (IOException e) {
            log("FAIL region copy: " + e);
        }
    }

    private static void shot(Minecraft mc, String name) {
        log(name + ": fix ran " + DistantHorizonsColumns.applied + " times, reached " + DistantHorizonsColumns.reached
                + " times (vertical quality " + DhApi.Delayed.configs.graphics().verticalQuality().getValue() + ")");
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void command(Minecraft mc, String command) {
        var server = mc.getSingleplayerServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static void add(int waitTicks, Consumer<Minecraft> run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String s) {
        REPORT.add(s);
        LOG.info("DH room shot: {}", s);
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;
        if (wait == 0)
            wait = STEPS.get(index).waitTicks();
        if (--wait > 0)
            return;
        try {
            STEPS.get(index++).run().accept(mc);
        } catch (Throwable t) {
            log("FAIL step " + index + ": " + t);
            LOG.error("DH room shot crashed", t);
            finish(mc);
        }
    }

    private static void finish(Minecraft mc) {
        index = STEPS.size();
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-dh-room.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("DH room report", ex);
        }
        mc.stop();
    }

    private static void createWorld(Minecraft mc) {
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(WORLD);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private DhRoomShot() {
    }
}
