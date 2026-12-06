package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.HologramLightFx;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLight;
import dev.watdafawx.foxstweaks.hologram.HologramLightManager;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramData;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Dev-only check of light-emitting hologram parts, {@code build.bat runHologramLightCheck} (on rig).
 *
 * <p>NORMAL light: an invisible Light part and a plain block part place a {@code minecraft:light} block with the right
 * level at the right cell, the block light around it is above 0, moving/retuning/turning off/removing the part (also
 * behind the manager's back, as after a crash) takes the block away again, a real block in the way is never replaced,
 * the per-hologram cap and the server kill switch hold, and nothing is left behind. FAKE light: no block, no block
 * light, but the glow is drawn and it changes the frame (red on a checker wall). Data: NBT round trip, old saves.
 * Report {@code run-hologram-light/foxstweaks-hologram-light-check.txt}, screenshots in {@code run-hologram-light/screenshots}.
 */
public final class HologramLightCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;

    private static final BlockPos POS = new BlockPos(0, -60, 0);
    private static String id = "";
    @Nullable
    private static BlockPos first;
    @Nullable
    private static NativeImage plain;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramLightCheck::onTick);
        scenario();
    }

    private static Map<String, String> normal(int level) {
        return Map.of(HologramLight.MODE, "n", HologramLight.LEVEL, Integer.toString(level));
    }

    private static HologramLayer lightPart(int level, float x) {
        return HologramLayer.light(normal(level), 0.5F).withOffset(x, 0.0F, 0.0F);
    }

    private static void scenario() {
        add(40, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1280, 720);
            } catch (Throwable ignored) {
            }
            mc.options.cloudStatus().set(CloudStatus.OFF);
            mc.options.hideGui = true;
            mc.resizeDisplay();
            onServer(player -> {
                ServerLevel level = player.serverLevel();
                level.setDayTime(18000); // night: the glow is easy to see and block light is the only light
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, player.server);
                for (int x = -16; x <= 16; x++)
                    for (int y = -60; y <= -44; y++)
                        level.setBlockAndUpdate(new BlockPos(x, y, -8), ((Math.floorDiv(x, 2) + Math.floorDiv(y, 2)) & 1) == 0
                                ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState());
                player.teleportTo(level, 0.5, -60.0, 8.5, 180.0F, 5.0F);
                return null;
            });
        });

        // ---- data ----
        add(2, () -> {
            HologramLayer l = lightPart(9, 0.0F);
            check("light part: kind and mode", l.kind() == HologramLayer.Kind.LIGHT && HologramLight.mode(l) == HologramLight.Mode.NORMAL
                    && HologramLight.level(l) == 9, l.props().toString());
            check("light part: default mode is fake", HologramLight.mode(HologramLayer.light(Map.of(), 0.5F)) == HologramLight.Mode.FAKE, "");
            HologramLayer b = HologramLayer.block("minecraft:stone", Map.of(HologramLight.MODE, "f", HologramLight.LEVEL, "99", HologramLight.COLOR, "zzzzzz"), 0.0F);
            check("block part keeps the light keys, clamps level, drops a bad colour", HologramLight.mode(b) == HologramLight.Mode.FAKE
                    && HologramLight.level(b) == 15 && !b.props().containsKey(HologramLight.COLOR), b.props().toString());
            HologramLayer plainBlock = HologramLayer.block("minecraft:stone", Map.of(), 0.0F);
            check("old part: no light", HologramLight.mode(plainBlock) == HologramLight.Mode.OFF, "");
        });

        // ---- NORMAL: invisible light part ----
        add(2, () -> saveLayers(List.of(lightPart(12, 0.0F))));
        add(6, () -> {
            Map<BlockPos, Integer> t = tracked();
            check("normal light part: one block tracked", t.size() == 1, t.toString());
            if (!t.isEmpty()) {
                first = t.keySet().iterator().next();
                check("tracked level is 12", t.get(first) == 12, String.valueOf(t.get(first)));
                check("block at the cell is minecraft:light level 12", onServer(p -> {
                    var s = p.serverLevel().getBlockState(first);
                    return s.is(Blocks.LIGHT) && s.getValue(LightBlock.LEVEL) == 12;
                }), String.valueOf(first));
                check("the light block is next to the hologram (within 2 blocks)", first.distSqr(POS) <= 4, String.valueOf(first));
                check("block light at the cell is 12", blockLight(first) == 12, String.valueOf(blockLight(first)));
                check("block light 3 blocks away is above 0", blockLight(first.east(3)) > 0, String.valueOf(blockLight(first.east(3))));
            }
            check("exactly one light block in the area", countLights() == 1, String.valueOf(countLights()));
            HologramSpec rtSpec = serverSpec();
            HologramSpec back = rtSpec == null ? null : HologramSpec.fromTag(rtSpec.toTag());
            check("NBT round trip keeps the light keys", back != null && HologramLight.mode(back.layers().get(0)) == HologramLight.Mode.NORMAL
                    && HologramLight.level(back.layers().get(0)) == 12 && back.layers().get(0).kind() == HologramLayer.Kind.LIGHT, String.valueOf(back));
        });

        // ---- move: the old block goes, a new one appears ----
        add(2, () -> saveLayers(List.of(lightPart(12, 5.0F))));
        add(6, () -> {
            Map<BlockPos, Integer> t = tracked();
            check("moved: still exactly one tracked", t.size() == 1, t.toString());
            BlockPos now = t.isEmpty() ? null : t.keySet().iterator().next();
            check("moved: the cell changed by 5 blocks", now != null && first != null && now.getX() - first.getX() == 5, now + " vs " + first);
            check("moved: the old cell is air again", first != null && onServer(p -> p.serverLevel().getBlockState(first).isAir()), String.valueOf(first));
            check("moved: one light block in the area", countLights() == 1, String.valueOf(countLights()));
        });

        // ---- retune ----
        add(2, () -> saveLayers(List.of(lightPart(5, 5.0F))));
        add(6, () -> {
            Map<BlockPos, Integer> t = tracked();
            check("retuned: level 5", t.size() == 1 && t.values().iterator().next() == 5, t.toString());
            check("retuned: block light is 5", t.size() == 1 && blockLight(t.keySet().iterator().next()) == 5, "");
        });

        // ---- toggle off ----
        add(2, () -> saveLayers(List.of(HologramLayer.light(Map.of(HologramLight.MODE, "n", HologramLight.LEVEL, "0"), 0.5F))));
        add(6, () -> check("level 0: nothing tracked and no block", tracked().isEmpty() && countLights() == 0, tracked() + " / " + countLights()));
        add(2, () -> saveLayers(List.of(lightPart(10, 0.0F))));
        add(6, () -> check("back on: one light", countLights() == 1 && tracked().size() == 1, countLights() + " / " + tracked()));
        add(2, () -> saveLayers(List.of(HologramLayer.light(Map.of(), 0.5F))));
        add(6, () -> check("turned to fake: the block is removed, no block light", countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked()));

        // ---- any part: a block part with Emits light ----
        add(2, () -> saveLayers(List.of(HologramLayer.block("minecraft:stone", normal(9), 0.5F))));
        add(6, () -> {
            HologramSpec s = serverSpec();
            check("block part keeps its light keys on the server", s != null && HologramLight.mode(s.layers().get(0)) == HologramLight.Mode.NORMAL
                    && s.layers().get(0).kind() == HologramLayer.Kind.BLOCK, String.valueOf(s == null ? null : s.layers().get(0).props()));
            check("block part emits one light block", countLights() == 1 && tracked().size() == 1, countLights() + " / " + tracked());
        });

        // ---- a real block is never replaced ----
        add(2, () -> {
            Map<BlockPos, Integer> t = tracked();
            first = t.isEmpty() ? null : t.keySet().iterator().next();
            onServer(p -> {
                // Take the cell with a real block while the light still stands there, then move the part so a new pass runs.
                p.serverLevel().setBlockAndUpdate(first, Blocks.GOLD_BLOCK.defaultBlockState());
                return null;
            });
            saveLayers(List.of(HologramLayer.block("minecraft:stone", normal(9), 0.5F).withOffset(0.0F, 0.0F, 0.01F)));
        });
        add(6, () -> {
            check("gold block in the way is untouched", first != null && onServer(p -> p.serverLevel().getBlockState(first).is(Blocks.GOLD_BLOCK)), "");
            check("the light moved to a free neighbour (one tracked, not on the gold cell)", tracked().size() == 1
                    && !tracked().containsKey(first), tracked() + " / " + first);
            onServer(p -> {
                p.serverLevel().setBlockAndUpdate(first, Blocks.AIR.defaultBlockState());
                return null;
            });
        });

        // ---- the per-hologram cap and the kill switch ----
        add(2, () -> {
            ServerConfig.HOLOGRAM_LIGHT_MAX_PER_HOLOGRAM.set(3);
            List<HologramLayer> six = new ArrayList<>();
            for (int i = 0; i < 6; i++)
                six.add(lightPart(8, i * 2.0F));
            saveLayers(six);
        });
        add(6, () -> {
            check("cap 3: only 3 light blocks for 6 parts", countLights() == 3 && tracked().size() == 3, countLights() + " / " + tracked().size());
            ServerConfig.HOLOGRAM_LIGHT_MAX_PER_HOLOGRAM.set(16);
        });
        add(30, () -> check("cap back to 16: all 6 parts have a block", countLights() == 6, String.valueOf(countLights())));
        add(2, () -> ServerConfig.HOLOGRAM_LIGHTS_ENABLED.set(false));
        add(30, () -> {
            check("kill switch off: every light block is removed", countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked());
            ServerConfig.HOLOGRAM_LIGHTS_ENABLED.set(true);
        });
        add(30, () -> check("kill switch on again: lights return", countLights() == 6, String.valueOf(countLights())));

        // ---- the hologram goes away behind the manager's back (a crash, a hand-edited save): the periodic pass cleans up ----
        add(2, () -> onServer(p -> {
            HologramData.get(p.serverLevel()).remove(id);
            return null;
        }));
        add(40, () -> check("hologram vanished without Holograms.remove: orphans cleaned within a second or two",
                countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked()));

        // ---- Holograms.remove ----
        add(2, () -> {
            id = "";
            saveLayers(List.of(lightPart(12, 0.0F), lightPart(12, 3.0F)));
        });
        add(6, () -> check("two lights again", countLights() == 2, String.valueOf(countLights())));
        add(2, () -> onServer(p -> {
            Holograms.remove(p.serverLevel(), id);
            return null;
        }));
        add(6, () -> check("removed hologram: no light blocks left", countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked()));

        // ---- the saved tracking survives a save: its NBT carries the cells ----
        add(2, () -> {
            id = "";
            saveLayers(List.of(lightPart(12, 0.0F)));
        });
        add(6, () -> {
            CompoundTag tag = onServer(p -> {
                return HologramLightManager.saveTagForCheck(p.serverLevel());
            });
            check("tracking data is written (one cell)", tag != null && tag.getList("cells", 10).size() == 1, String.valueOf(tag));
        });

        // ---- FAKE: no block, no block light, but a glow ----
        add(2, () -> {
            onServer(p -> {
                HologramLightManager.purge(p.serverLevel());
                return null;
            });
            saveLayers(List.of());
        });
        add(20, () -> {
            plain = grab("light-off.png");
            check("no lights: no fake light drawn", HologramLightFx.devLastDrawn() == 0, String.valueOf(HologramLightFx.devLastDrawn()));
        });
        add(2, () -> saveLayers(List.of(HologramLayer.light(Map.of(HologramLight.MODE, "f", HologramLight.LEVEL, "15",
                HologramLight.COLOR, "ff2020", HologramLight.RADIUS, "14"), 0.5F))));
        add(20, () -> {
            check("fake light: no light block, nothing tracked", countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked());
            check("fake light: block light unchanged (0 at the hologram)", blockLight(POS.above()) == 0, String.valueOf(blockLight(POS.above())));
            check("fake light is drawn", HologramLightFx.devLastDrawn() == 1, "drawn=" + HologramLightFx.devLastDrawn()
                    + " reason=" + HologramLightFx.disabledReason());
            check("fake light: no GL errors from the pass", HologramLightFx.devLastDrawErrors() == 0, String.valueOf(HologramLightFx.devLastDrawErrors()));
            NativeImage on = grab("light-fake.png");
            double[] d = diff(plain, on);
            check("fake light changes the frame and adds red", d[0] > 1.0 && d[1] > d[3] + 0.5,
                    String.format(Locale.ROOT, "mean abs %.2f, red +%.2f, blue +%.2f", d[0], d[1], d[3]));
            log(String.format(Locale.ROOT, "info fake light: mean abs diff %.2f, red +%.2f green +%.2f blue +%.2f", d[0], d[1], d[2], d[3]));
            on.close();
            plain.close();
        });
        add(2, () -> HologramLightFx.devForceIris = true);
        add(6, () -> {
            check("forced Iris, switch on: still drawn", HologramLightFx.devLastDrawn() == 1, String.valueOf(HologramLightFx.devLastDrawn()));
            HologramLightFx.devSwitchOff = true;
        });
        add(6, () -> {
            check("forced Iris, switch off: not drawn, with a reason", HologramLightFx.devLastDrawn() == 0
                    && HologramLightFx.disabledReason() != null, String.valueOf(HologramLightFx.disabledReason()));
            HologramLightFx.devForceIris = false;
            HologramLightFx.devSwitchOff = false;
        });

        // ---- final: nothing left behind ----
        add(2, () -> onServer(p -> {
            Holograms.remove(p.serverLevel(), id);
            return null;
        }));
        add(10, () -> check("end: no light block anywhere in the test area, none tracked", countLights() == 0 && tracked().isEmpty(),
                countLights() + " / " + tracked()));
        finish();
    }

    private static void saveLayers(List<HologramLayer> layers) {
        onServer(p -> {
            ServerLevel level = p.serverLevel();
            HologramSpec spec = id.isEmpty() ? null : Holograms.get(level, id);
            if (spec == null) {
                spec = Holograms.create(level, POS, Blocks.STONE.defaultBlockState(), p);
                id = spec == null ? "" : spec.id();
            }
            if (spec != null)
                Holograms.save(level, spec.withLayers(layers));
            return null;
        });
    }

    private static Map<BlockPos, Integer> tracked() {
        return onServer(p -> HologramLightManager.tracked(p.serverLevel()));
    }

    private static int blockLight(BlockPos pos) {
        return onServer(p -> p.serverLevel().getBrightness(LightLayer.BLOCK, pos));
    }

    private static int countLights() {
        return onServer(p -> {
            int n = 0;
            for (int x = -24; x <= 24; x++)
                for (int y = -62; y <= -40; y++)
                    for (int z = -12; z <= 12; z++)
                        if (p.serverLevel().getBlockState(new BlockPos(x, y, z)).is(Blocks.LIGHT))
                            n++;
            return n;
        });
    }

    /** Mean absolute difference, then the mean signed increase per channel (R, G, B) of {@code b} over {@code a}. */
    private static double[] diff(NativeImage a, NativeImage b) {
        double abs = 0, r = 0, g = 0, bl = 0;
        int n = Math.min(a.getWidth(), b.getWidth()) * Math.min(a.getHeight(), b.getHeight());
        for (int y = 0; y < Math.min(a.getHeight(), b.getHeight()); y++)
            for (int x = 0; x < Math.min(a.getWidth(), b.getWidth()); x++) {
                int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                int dr = (q & 0xFF) - (p & 0xFF), dg = (q >> 8 & 0xFF) - (p >> 8 & 0xFF), db = (q >> 16 & 0xFF) - (p >> 16 & 0xFF);
                abs += (Math.abs(dr) + Math.abs(dg) + Math.abs(db)) / 3.0;
                r += dr;
                g += dg;
                bl += db;
            }
        return new double[] { abs / n, r / n, g / n, bl / n };
    }

    private static void finish() {
        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-light-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    // ---------------------------------------------------------------- helpers

    @Nullable
    private static HologramSpec serverSpec() {
        return onServer(player -> Holograms.get(player.serverLevel(), id));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String line) {
        LOG.info("HologramLightCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static NativeImage grab(String name) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        try {
            Path dir = mc.gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(dir);
            img.writeToFile(dir.resolve(name));
        } catch (IOException e) {
            log("info screenshot write failed: " + e);
        }
        return img;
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
        Step step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramLightCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-lightcheck";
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

    private HologramLightCheck() {
    }
}
