package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.SpawnWardScreen;
import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.RainShield;
import dev.watdafawx.foxstweaks.spawnward.RainShields;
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
 * Dev-only visual check of the Rain Shield (run {@code build.bat runRainShieldShot} on rig, game dir run-rain-shot/, no other
 * mods): forces rain in a flat world, then screenshots the same spot without a shield, inside one, and from outside looking at
 * its edge, plus the screen, and asserts what the client holds (synced boxes, zero rain level inside, rain outside, boxes gone
 * after the block is broken). Report: run-rain-shot/foxstweaks-rainshield-shot.txt.
 */
public final class RainShieldShot {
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
        NeoForge.EVENT_BUS.addListener(RainShieldShot::onTick);
        scenarios();
    }

    private static void setBox(int x0, int x1, int y0, int y1, int z0, int z1, boolean lightning) {
        onServer(p -> {
            var level = p.serverLevel();
            var w = SpawnWardData.getRain(level).getOrCreate(level, WARD);
            w.minX = x0; w.maxX = x1; w.minY = y0; w.maxY = y1; w.minZ = z0; w.maxZ = z1;
            w.mega = true;
            w.dread = lightning;
            SpawnWardData.getRain(level).setDirty();
            dev.watdafawx.foxstweaks.spawnward.RainShieldSync.broadcast(level);
            return null;
        });
    }

    private static void at(double x, double y, double z, float yaw, float pitch) {
        onServer(p -> {
            p.teleportTo(p.serverLevel(), x, y, z, yaw, pitch);
            return null;
        });
    }

    private static void scenarios() {
        add(40, () -> {
            onServer(p -> {
                var level = p.serverLevel();
                level.setDayTime(6000);
                level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
                level.setWeatherParameters(24000, 0, false, false);
                p.getInventory().setItem(p.getInventory().selected, new net.minecraft.world.item.ItemStack(RainShield.ITEM.get()));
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
            at(0.5, -60.0, 10.5, 0f, 10f);
        });
        // The block itself, in clear weather, from two sides (the animated core pulses between frames).
        add(2, () -> {
            onServer(p -> {
                p.serverLevel().setBlockAndUpdate(WARD, RainShield.BLOCK.get().defaultBlockState());
                return null;
            });
            at(0.5, -60.0, 3.5, 0f, 12f);
        });
        add(60, () -> shot("rain-shield-block-front.png"));
        add(2, () -> at(4.5, -58.5, 4.5, 30f, 20f));
        add(40, () -> shot("rain-shield-block-angle.png"));
        // Empty hand: the area marker the item draws would otherwise cover the art.
        add(2, () -> {
            onServer(p -> {
                p.getInventory().setItem(p.getInventory().selected, net.minecraft.world.item.ItemStack.EMPTY);
                return null;
            });
            at(1.5, -59.6, 5.2, -15f, 8f);
        });
        add(80, () -> shot("rain-shield-block-clean.png"));
        add(2, () -> at(2.0, -59.0, 4.5, 40f, 25f));
        add(30, () -> shot("rain-shield-block-clean-angle.png"));
        add(2, () -> at(0.5, -60.0, 10.5, 0f, 10f));
        add(2, () -> onServer(p -> {
            var level = p.serverLevel();
            level.setBlockAndUpdate(WARD, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            level.setWeatherParameters(0, 24000, true, false);
            return null;
        }));
        // Control: rain ramps up (0.01 a tick), no shield anywhere.
        add(160, () -> {
            check("control: the client sees rain", Minecraft.getInstance().level.getRainLevel(1.0F) > 0.8F,
                    "rain level " + Minecraft.getInstance().level.getRainLevel(1.0F));
            shot("rain-control-no-shield.png");
        });

        // A narrow shield (x -3..3, z 0..24) so rain falls on both sides of the clear lane.
        add(2, () -> {
            onServer(p -> {
                p.serverLevel().setBlockAndUpdate(WARD, RainShield.BLOCK.get().defaultBlockState());
                return null;
            });
            setBox(-3, 3, -64, -20, 0, 24, false);
        });
        add(40, () -> {
            check("client holds the synced shield", RainShields.client.size() == 1 && RainShields.client.get(0).mega()
                    && RainShields.client.get(0).rain(), "client list " + RainShields.client);
            var mc = Minecraft.getInstance();
            check("inside the shield: client rain level is zero", mc.level.getRainLevel(1.0F) == 0.0F,
                    "rain level " + mc.level.getRainLevel(1.0F));
            check("inside the shield: not raining at the player", !mc.level.isRainingAt(mc.player.blockPosition()),
                    "raining at " + mc.player.blockPosition());
            shot("rain-inside-shield.png");
        });

        // Outside, a few blocks from the clear lane, looking along it.
        add(2, () -> at(8.5, -60.0, -4.5, 20f, 8f));
        add(60, () -> {
            var mc = Minecraft.getInstance();
            check("outside the shield: the client sees rain", mc.level.getRainLevel(1.0F) > 0.8F,
                    "rain level " + mc.level.getRainLevel(1.0F));
            shot("rain-outside-looking-in.png");
        });

        // Lightning allowed vs blocked changes the box colour only; take the HUD / outline look from inside.
        add(2, () -> {
            setBox(-3, 3, -64, -20, 0, 24, true);
            onServer(p -> {
                p.getInventory().setItem(p.getInventory().selected, new net.minecraft.world.item.ItemStack(RainShield.ITEM.get()));
                return null;
            });
            at(0.5, -60.0, 10.5, 0f, 10f);
        });
        add(40, () -> shot("rain-inside-shield-lightning-blocked.png"));

        // The screen.
        add(2, () -> {
            var w = onServer(p -> SpawnWardData.getRain(p.serverLevel()).get(WARD));
            SpawnWardScreen.open(new OpenSpawnWardPayload(WARD, w.mega, w.dread, w.minX, w.maxX, w.minY, w.maxY, w.minZ, w.maxZ,
                    512, -64, 319, true, "Steve", 0, true, true, true));
        });
        add(20, () -> {
            check("the Rain Shield screen opened", Minecraft.getInstance().screen instanceof SpawnWardScreen,
                    String.valueOf(Minecraft.getInstance().screen));
            check("the small map shows the ground", dev.watdafawx.foxstweaks.client.WardMapScreen.devGround() > 0.9F,
                    "covered " + dev.watdafawx.foxstweaks.client.WardMapScreen.devGround());
            shot("rain-shield-gui.png");
            check("held shield shows its preview before Off",
                    dev.watdafawx.foxstweaks.client.SpawnWardOutline.visible(WARD), "");
            WardMapCheck.click("Keep area shown");
            check("explicit Off hides preview while holding shield",
                    !dev.watdafawx.foxstweaks.client.SpawnWardOutline.visible(WARD), "");
            WardMapCheck.click("Edit chunks");
        });
        add(10, () -> WardMapCheck.exercise(WardMapCheck.map()));
        add(12, () -> {
            shot("rain-shield-chunks.png");
            WardMapCheck.click("Use area");
            WardMapCheck.click("Save & close");
        });
        add(18, () -> {
            var level = Minecraft.getInstance().level;
            var wet = new BlockPos(0,-60,8);
            var dry = new BlockPos(-1,-60,-1);
            check("client rain and lightning respect hole", !RainShields.blocksRain(level,wet) && RainShields.blocksRain(level,dry)
                    && !RainShields.blocksLightning(level,wet) && RainShields.blocksLightning(level,dry), "");
            check("server rain and lightning respect hole", onServer(p -> {
                var world = p.serverLevel();
                return !RainShields.blocksRain(world,wet) && RainShields.blocksRain(world,dry)
                        && !RainShields.blocksLightning(world,wet) && RainShields.blocksLightning(world,dry);
            }), "");
            check("hidden after close", !dev.watdafawx.foxstweaks.client.SpawnWardOutline.visible(WARD), "");
            shot("rain-shield-off.png");
        });

        // Breaking it brings the rain back and empties the client's list.
        add(2, () -> onServer(p -> {
            p.serverLevel().setBlockAndUpdate(WARD, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            return null;
        }));
        add(40, () -> {
            var mc = Minecraft.getInstance();
            check("after breaking: the client list is empty", RainShields.client.isEmpty(), "client list " + RainShields.client);
            check("after breaking: the client sees rain again", mc.level.getRainLevel(1.0F) > 0.8F,
                    "rain level " + mc.level.getRainLevel(1.0F));
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-rainshield-shot.txt"), REPORT);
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
        LOG.info("RainShieldShot {}", line);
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
            LOG.error("RainShieldShot crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-rainshot";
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

    private RainShieldShot() {
    }
}
