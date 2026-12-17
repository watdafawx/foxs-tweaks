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
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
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
                mc.getWindow().setWindowed(1920, 1080);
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

        // ---- FAKE light + walls: plain (Iris off / no Iris), then once per shader pack ----
        add(2, () -> {
            onServer(p -> {
                HologramLightManager.purge(p.serverLevel());
                return null;
            });
        });
        if (IrisSetups.irisLoaded())
            add(2, () -> {
                String err = IrisSetups.disable();
                if (err != null)
                    check("switch shaders off", false, err);
            });
        add(2, () -> log("info mods: iris=" + IrisSetups.irisLoaded() + " sodium=" + IrisSetups.sodiumLoaded()));
        setupCases("plain");
        for (String pack : IrisSetups.packs()) {
            String t = IrisSetups.tag(pack);
            add(2, () -> {
                HologramLightFx.devSwitchOff = false;
                String err = IrisSetups.use(pack);
                if (err != null)
                    check("switch to " + pack, false, err);
            });
            add(260, () -> {
                ctx = "";
                log("info pack " + pack + ": shadersActive=" + IrisSetups.shadersActive() + " Iris pack=" + IrisSetups.packName());
                check(pack + ": Iris reports shaders active", IrisSetups.shadersActive(), "not active");
            });
            setupCases(t);
        }
        if (IrisSetups.irisLoaded())
            add(2, () -> {
                ctx = "";
                IrisSetups.disable();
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

    /** Context prefix for check names and screenshots: the current setup ("plain", a pack tag), "" outside setups. */
    private static String ctx = "";
    private static double setupNoise;

    /** The fake-light cases of one setup. */
    private static void setupCases(String setup) {
        add(2, () -> {
            ctx = setup + ": ";
            HologramLightFx.devSwitchOff = false;
            HologramLightFx.devForceIris = false;
            HologramLightFx.devOcclusionOff = false;
            HologramLightFx.devSkipDraw = false;
            onServer(p -> {
                p.teleportTo(p.serverLevel(), 0.5, -60.0, 8.5, 180.0F, 5.0F);
                return null;
            });
            divider(Blocks.AIR.defaultBlockState());
            saveLayers(List.of());
        });
        double[] noise = new double[1];
        NativeImage[] base = new NativeImage[2];
        add(40, () -> {
            base[0] = grab("light-" + setup + "-off.png");
            check("no lights: no fake light drawn", HologramLightFx.devLastDrawn() == 0, String.valueOf(HologramLightFx.devLastDrawn()));
        });
        add(10, () -> {
            base[1] = grab("light-" + setup + "-off2.png");
            noise[0] = diff(base[0], base[1])[0];
            setupNoise = noise[0];
            log(String.format(Locale.ROOT, "info %s no-light frame-to-frame noise: mean abs %.3f", setup, noise[0]));
        });
        add(2, () -> saveLayers(List.of(HologramLayer.light(Map.of(HologramLight.MODE, "f", HologramLight.LEVEL, "15",
                HologramLight.COLOR, "ff2020", HologramLight.RADIUS, "14"), 0.5F))));
        add(20, () -> {
            check("fake light: no light block, nothing tracked", countLights() == 0 && tracked().isEmpty(), countLights() + " / " + tracked());
            check("fake light: block light unchanged (0 at the hologram)", blockLight(POS.above()) == 0, String.valueOf(blockLight(POS.above())));
            check("fake light is drawn", HologramLightFx.devLastDrawn() == 1, "drawn=" + HologramLightFx.devLastDrawn()
                    + " reason=" + HologramLightFx.disabledReason());
            check("fake light: no GL errors from the pass", HologramLightFx.devLastDrawErrors() == 0, String.valueOf(HologramLightFx.devLastDrawErrors()));
            NativeImage on = grab("light-" + setup + "-fake.png");
            double[] d = diff(base[0], on);
            check("fake light changes the frame and adds red", d[0] > 1.0 && d[1] > d[3] + 0.5,
                    String.format(Locale.ROOT, "mean abs %.2f, red +%.2f, blue +%.2f", d[0], d[1], d[3]));
            log(String.format(Locale.ROOT, "info %s fake light: mean abs diff %.2f, red +%.2f green +%.2f blue +%.2f", setup, d[0], d[1], d[2], d[3]));
            // Red gain on the back wall: strong in the middle (near the light), weaker toward the edges (far).
            double near = gain(base[0], on, -2.5, 2.5), far = Math.max(gain(base[0], on, -17.0, -13.0), gain(base[0], on, 13.0, 17.0));
            log(String.format(Locale.ROOT, "info %s red gain on the wall: near the light %.2f, far %.2f", setup, near, far));
            check("fake light: red gain near the light is clearly above far from it", near > 2.0 && near > far + 1.5,
                    String.format(Locale.ROOT, "near %.2f far %.2f", near, far));
            on.close();
        });
        // The switch: forced flag in every setup; under a real pack also the real path (no forced flag).
        add(2, () -> HologramLightFx.devForceIris = true);
        add(6, () -> {
            check("forced Iris, switch on: still drawn", HologramLightFx.devLastDrawn() == 1, String.valueOf(HologramLightFx.devLastDrawn()));
            HologramLightFx.devSwitchOff = true;
        });
        add(8, () -> {
            check("forced Iris, switch off: not drawn, with a reason", HologramLightFx.devLastDrawn() == 0
                    && HologramLightFx.disabledReason() != null, String.valueOf(HologramLightFx.disabledReason()));
            NativeImage off = grab("light-" + setup + "-switchoff.png");
            double d = diff(base[0], off)[0];
            check("switch off: the frame equals the no-light frame (within the setup's noise)", d <= noise[0] * 2 + 0.3,
                    String.format(Locale.ROOT, "mean abs %.3f, noise %.3f", d, noise[0]));
            off.close();
            if (!setup.equals("plain")) {
                HologramLightFx.devForceIris = false; // real pack path: only the switch is faked
            }
        });
        if (!setup.equals("plain"))
            add(8, () -> {
                check("real pack, switch off: not drawn, with a reason", HologramLightFx.devLastDrawn() == 0
                        && HologramLightFx.disabledReason() != null, String.valueOf(HologramLightFx.disabledReason()));
                HologramLightFx.devSwitchOff = false;
            });
        add(2, () -> {
            HologramLightFx.devForceIris = false;
            HologramLightFx.devSwitchOff = false;
        });
        add(8, () -> {
            check("switch back on: drawn again, no GL error", HologramLightFx.devLastDrawn() == 1 && HologramLightFx.devLastDrawErrors() == 0,
                    HologramLightFx.devLastDrawn() + " errors=" + HologramLightFx.devLastDrawErrors());
            base[0].close();
            base[1].close();
        });
        occlusionScenes();
        add(1, () -> ctx = "");
    }

    // ---------------------------------------------------------------- occlusion (walls stop the fake glow)

    private static final Map<String, double[]> GAIN = new java.util.HashMap<>();
    @Nullable
    private static NativeImage baseImg;
    @Nullable
    private static NativeImage onImg;
    private static int rebuildsMark;

    private static HologramLayer fakeLight(float x, float y, float z) {
        return HologramLayer.light(Map.of(HologramLight.MODE, "f", HologramLight.LEVEL, "15",
                HologramLight.COLOR, "ff2020", HologramLight.RADIUS, "14"), 0.5F).withOffset(x, y, z);
    }

    /** Divider wall x=0, z -7..3, y -60..-50 in {@code state}; a gap of the given z range and y range is cut as air. */
    private static void divider(net.minecraft.world.level.block.state.BlockState state) {
        onServer(p -> {
            ServerLevel level = p.serverLevel();
            for (int z = -7; z <= 3; z++)
                for (int y = -60; y <= -50; y++)
                    level.setBlockAndUpdate(new BlockPos(0, y, z), state);
            return null;
        });
    }

    private static void opening(int z0, int z1, int y0, int y1, @Nullable net.minecraft.world.level.block.state.BlockState door) {
        onServer(p -> {
            ServerLevel level = p.serverLevel();
            for (int z = z0; z <= z1; z++)
                for (int y = y0; y <= y1; y++)
                    level.setBlockAndUpdate(new BlockPos(0, y, z), Blocks.AIR.defaultBlockState());
            if (door != null)
                for (int z = z0; z <= z1; z++) {
                    level.setBlockAndUpdate(new BlockPos(0, y0, z), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
                    level.setBlockAndUpdate(new BlockPos(0, y0 + 1, z), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                }
            return null;
        });
    }

    /** World rectangle on the back wall's lit face (z = -7), as screen pixels of {@code img}: {x0, y0, x1, y1}. */
    private static int[] wallRect(NativeImage img, double x0, double x1, double y0, double y1) {
        Minecraft mc = Minecraft.getInstance();
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        double tanH = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);
        double aspect = (double) img.getWidth() / img.getHeight();
        double depth = cam.z - (-7.0);
        int w = img.getWidth(), h = img.getHeight();
        int px0 = (int) (((x0 - cam.x) / (depth * tanH * aspect) + 1.0) / 2.0 * w);
        int px1 = (int) (((x1 - cam.x) / (depth * tanH * aspect) + 1.0) / 2.0 * w);
        int py0 = (int) ((1.0 - (y1 - cam.y) / (depth * tanH)) / 2.0 * h);
        int py1 = (int) ((1.0 - (y0 - cam.y) / (depth * tanH)) / 2.0 * h);
        return new int[] { Math.max(0, px0), Math.max(0, py0), Math.min(w, px1), Math.min(h, py1) };
    }

    /** Mean red gain of {@code b} over {@code a} inside the world rectangle. */
    private static double gain(NativeImage a, NativeImage b, double x0, double x1) {
        int[] r = wallRect(a, x0, x1, -59.5, -56.5);
        double sum = 0;
        int n = 0;
        for (int y = r[1]; y < r[3]; y++)
            for (int x = r[0]; x < r[2]; x++) {
                sum += (b.getPixelRGBA(x, y) & 0xFF) - (a.getPixelRGBA(x, y) & 0xFF);
                n++;
            }
        return n == 0 ? Double.NaN : sum / n;
    }

    /**
     * One scene: base frame (pass skipped), frame with occlusion, frame without (the old behaviour). Stores
     * {leftOn, rightOn, leftRef, rightRef, meanAbs(on vs ref)} under {@code tag}, then runs {@code verify}.
     */
    private static void scene(String tag, Runnable verify) {
        add(40, () -> HologramLightFx.devSkipDraw = true);
        add(4, () -> {
            baseImg = grab(shotName(tag) + "-base.png");
            HologramLightFx.devSkipDraw = false;
        });
        add(30, () -> {
            onImg = grab(shotName(tag) + "-occluded.png");
            check(tag + ": light drawn, no GL errors", HologramLightFx.devLastDrawn() == 1 && HologramLightFx.devLastDrawErrors() == 0
                    && !HologramLightFx.devFieldBroken(), "drawn=" + HologramLightFx.devLastDrawn() + " errors="
                    + HologramLightFx.devLastDrawErrors() + " broken=" + HologramLightFx.devFieldBroken());
            HologramLightFx.devOcclusionOff = true;
        });
        add(4, () -> {
            NativeImage ref = grab(shotName(tag) + "-unoccluded.png");
            HologramLightFx.devOcclusionOff = false;
            double lOn = gain(baseImg, onImg, -9.0, -1.5), rOn = gain(baseImg, onImg, 2.5, 10.0);
            double lRef = gain(baseImg, ref, -9.0, -1.5), rRef = gain(baseImg, ref, 2.5, 10.0);
            double[] d = diff(onImg, ref);
            GAIN.put(tag, new double[] { lOn, rOn, lRef, rRef, d[0] });
            log(String.format(Locale.ROOT, "info %s: red gain left on %.2f ref %.2f | right on %.2f ref %.2f | mean abs on-vs-ref %.3f"
                    + " | field: %d rebuilds, last %d cells %.1f ms", ctx + tag, lOn, lRef, rOn, rRef, d[0],
                    HologramLightFx.devFieldRebuilds(), HologramLightFx.devFieldCells(), HologramLightFx.devFieldNanos() / 1.0e6));
            if (tag.equals("occ1-open")) {
                StringBuilder sb = new StringBuilder();
                for (int x = -6; x <= 4; x += 2) {
                    sb.append(" x=").append(x).append(":");
                    for (int y = -62; y <= -58; y++)
                        sb.append(' ').append(HologramLightFx.devFieldQ(x, y, -7));
                }
                log("info occ1 field q at z=-7 (y -62..-58)" + sb);
            }
            ref.close();
            baseImg.close();
            onImg.close();
            verify.run();
        });
    }

    private static void occlusionScenes() {
        // The camera sits on the divider's axis looking north at the checker back wall (z=-7). The light is left of the
        // divider (x ~ -4.5). "Right" is the far side of the divider, the same wall at a similar distance, hidden by it.
        add(2, () -> {
            onServer(p -> {
                p.teleportTo(p.serverLevel(), 0.5, -60.0, 12.5, 180.0F, 0.0F);
                return null;
            });
            saveLayers(List.of(fakeLight(-5.0F, 1.0F, -3.0F)));
        });
        scene("occ1-open", () -> {
            double[] g = GAIN.get("occ1-open");
            check("open air: light reaches both sides in the old (unoccluded) frame", g[2] > 2.0 && g[3] > 1.0, g[2] + " / " + g[3]);
            check("open air, no wall: the frame is the same with and without occlusion (mean abs diff < 0.08 + 3 x the setup noise)", g[4] < 0.08 + 3 * setupNoise, g[4] + " (noise " + setupNoise + ")");
            check("open air: right side keeps its glow (>= 95% of old)", g[1] >= 0.95 * g[3], g[1] + " vs " + g[3]);
            rebuildsMark = HologramLightFx.devFieldRebuilds();
            divider(Blocks.STONE.defaultBlockState());
        });
        scene("occ2-stone", () -> {
            double[] g = GAIN.get("occ2-stone");
            check("stone wall: left side keeps its glow (>= 90% of old)", g[0] >= 0.9 * g[2], g[0] + " vs " + g[2]);
            check("stone wall: the unoccluded frame did light the far side (test is meaningful)", g[3] > 1.0, String.valueOf(g[3]));
            check("stone wall: far side is NOT lit (< 10% of old, and < 0.3 absolute)", g[1] < 0.1 * g[3] && g[1] < 0.3, g[1] + " vs " + g[3]);
            check("a block change was noticed: the field was rebuilt", HologramLightFx.devFieldRebuilds() > rebuildsMark,
                    HologramLightFx.devFieldRebuilds() + " vs " + rebuildsMark);
            divider(Blocks.GLASS.defaultBlockState());
        });
        scene("occ3-glass", () -> {
            double[] g = GAIN.get("occ3-glass");
            check("glass wall lets the light through (far side >= 90% of old)", g[1] >= 0.9 * g[3], g[1] + " vs " + g[3]);
            check("glass wall: near side unchanged", g[0] >= 0.9 * g[2], g[0] + " vs " + g[2]);
            divider(Blocks.STONE.defaultBlockState());
            opening(-4, -2, -60, -59, null);
        });
        scene("occ4-doorway", () -> {
            double[] g = GAIN.get("occ4-doorway");
            double stone = GAIN.get("occ2-stone")[1];
            check("open doorway: far side lit again (>= 35% of old and well above the solid wall)", g[1] >= 0.35 * g[3] && g[1] > 4.0 * Math.max(stone, 0.05),
                    g[1] + " vs " + g[3] + " (stone " + stone + ")");
            opening(-4, -2, -60, -59, Blocks.OAK_DOOR.defaultBlockState());
        });
        scene("occ5-closed-door", () -> {
            double[] g = GAIN.get("occ5-closed-door");
            check("closed doors in the doorway block it again (far side < 10% of old)", g[1] < 0.1 * g[3], g[1] + " vs " + g[3]);
            divider(Blocks.STONE.defaultBlockState());
            rebuildsMark = HologramLightFx.devFieldRebuilds();
        });
        // the light moves to the other side of the wall: the field follows
        add(2, () -> saveLayers(List.of(fakeLight(5.0F, 1.0F, -3.0F))));
        scene("occ6-moved", () -> {
            double[] g = GAIN.get("occ6-moved");
            check("moved light: now the right side is lit (>= 90% of old)", g[1] >= 0.9 * g[3], g[1] + " vs " + g[3]);
            check("moved light: the left side behind the wall is dark (< 10% of old)", g[0] < 0.1 * g[2] && g[0] < 0.3, g[0] + " vs " + g[2]);
            check("moved light: the field was rebuilt", HologramLightFx.devFieldRebuilds() > rebuildsMark,
                    HologramLightFx.devFieldRebuilds() + " vs " + rebuildsMark);
            rebuildsMark = HologramLightFx.devFieldRebuilds();
        });
        // a small step (inside the same side): rebuilds for the new block, the picture stays right
        add(2, () -> saveLayers(List.of(fakeLight(6.5F, 1.0F, -3.0F))));
        scene("occ7-step", () -> {
            double[] g = GAIN.get("occ7-step");
            check("light stepped 1.5 blocks: still right-lit, left still dark", g[1] >= 0.9 * g[3] && g[0] < 0.1 * g[2] + 0.05, g[1] + "/" + g[3] + " " + g[0] + "/" + g[2]);
            check("light stepped: field rebuilt", HologramLightFx.devFieldRebuilds() > rebuildsMark,
                    HologramLightFx.devFieldRebuilds() + " vs " + rebuildsMark);
        });
        // no light at all: the pass must do nothing
        add(2, () -> saveLayers(List.of()));
        add(20, () -> {
            drawsMark = HologramLightFx.devDraws();
            rebuildsMark = HologramLightFx.devFieldRebuilds();
            uploadsMark = HologramLightFx.devFieldUploads();
        });
        add(40, () -> check("no lights: no GL pass, no field rebuild, no upload over 2 s", HologramLightFx.devDraws() == drawsMark
                && HologramLightFx.devFieldRebuilds() == rebuildsMark && HologramLightFx.devFieldUploads() == uploadsMark && HologramLightFx.devLastDrawn() == 0,
                HologramLightFx.devDraws() + "/" + drawsMark + " " + HologramLightFx.devFieldRebuilds() + "/" + rebuildsMark + " "
                        + HologramLightFx.devFieldUploads() + "/" + uploadsMark));
        // a steady light costs nothing extra: no rebuilds while nothing changes
        add(2, () -> saveLayers(List.of(fakeLight(-5.0F, 1.0F, -3.0F))));
        add(20, () -> rebuildsMark = HologramLightFx.devFieldRebuilds());
        add(60, () -> check("steady light, steady blocks: no rebuild in 3 s", HologramLightFx.devFieldRebuilds() == rebuildsMark,
                HologramLightFx.devFieldRebuilds() + " vs " + rebuildsMark));
    }

    private static int drawsMark;
    private static int uploadsMark;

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

    private static String shotName(String tag) {
        return ctx.isEmpty() ? tag : ctx.replace(": ", "-") + tag;
    }

    private static void check(String name, boolean ok, String detail) {
        name = ctx + name;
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
