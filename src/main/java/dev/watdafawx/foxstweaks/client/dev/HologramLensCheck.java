package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.client.HologramScreenFx;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
import dev.watdafawx.foxstweaks.hologram.HologramRange;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Dev-only check of the 32x size limit and the screen-effect layers (gravity lens, shockwave, heat haze).
 *
 * <p>In a flat world a black/white checker wall stands behind a lens hologram and a red pillar stands in front of it.
 * The frame is grabbed without and with the lens and compared in screen space around the lens' projected centre: the
 * photon ring must change, the core must be dark, pixels far outside the field and the pillar in front must not
 * change. Then the root size goes 1x / 8x / 32x (the bent area must grow with it), the forced "Iris shader pack on"
 * flag must keep the effect on unless the {@code hologramScreenFxWithShaders} switch is off (then: off plus the editor
 * notice), a first-person hand over a big lens must stay untouched, and the Creator's Add cards and lens inspector are
 * checked at GUI scale 2, 3 and 4 for clipped text and overlapping controls. Data asserts: save/load, old saves, unknown
 * kinds, hostile settings, 32x clamps on parts, groups, root and timeline keys, and the size slider's mapping.
 *
 * <p>Run with {@code build.bat runHologramLensCheck} on rig. Report:
 * {@code run-hologram-lens/foxstweaks-hologram-lens-check.txt}, screenshots in {@code run-hologram-lens/screenshots}.
 */
public final class HologramLensCheck {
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
    private static String hologramId = "";
    @Nullable
    private static NativeImage off;
    @Nullable
    private static NativeImage on;
    private static float[] lens = new float[5];
    private static final Map<Integer, float[]> SCALED = new HashMap<>();
    private static final Map<Integer, Integer> CHANGED = new HashMap<>();

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramLensCheck::onTick);
        if (Boolean.getBoolean("foxstweaks.skyboxCheck")) {
            reportName = "foxstweaks-skybox-check.txt";
            skyboxScenario();
        } else if (Boolean.getBoolean("foxstweaks.volumetricGodraysCheck")) {
            reportName = "foxstweaks-volumetric-godrays-check.txt";
            volumetricScenario();
        } else if (Boolean.getBoolean("foxstweaks.hologramWallCheck")) {
            reportName = "foxstweaks-hologram-wall-check.txt";
            wallScenario();
        } else if (Boolean.getBoolean("foxstweaks.hologramLensIrisCheck")) {
            reportName = "foxstweaks-hologram-lens-iris-check.txt";
            irisScenario();
        } else {
            scenario();
        }
    }

    private static String reportName = "foxstweaks-hologram-lens-check.txt";

    // ---------------------------------------------------------------- the scenario

    private static void scenario() {
        setup();

        // ---- data: 32x everywhere, codecs ----
        add(10, HologramLensCheck::dataChecks);
        mainScenario();
    }

    private static void setup() {
        add(40, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.cloudStatus().set(CloudStatus.OFF);
            mc.options.hideGui = true;
            mc.options.bobView().set(false);
            mc.resizeDisplay();
            onServer(player -> {
                ServerLevel level = player.serverLevel();
                level.setDayTime(6000);
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, player.server);
                // A fresh world can start in rain, which moves the whole picture between frames and fails the "unchanged" checks.
                level.setWeatherParameters(1000000, 0, false, false);
                // Checker wall behind the hologram: 2x2 cells, so bending is easy to see and measure.
                for (int x = -16; x <= 16; x++)
                    for (int y = -60; y <= -44; y++)
                        level.setBlockAndUpdate(new BlockPos(x, y, -8), ((Math.floorDiv(x, 2) + Math.floorDiv(y, 2)) & 1) == 0
                                ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState());
                // A big far wall for the 1x/8x/32x shots: a 32x lens is 25 blocks across and sits ~32 blocks up.
                for (int x = -40; x <= 40; x++)
                    for (int y = -60; y <= 4; y++)
                        level.setBlock(new BlockPos(x, y, -30), ((Math.floorDiv(x, 3) + Math.floorDiv(y, 3)) & 1) == 0
                                ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState(), 2);
                // Red pillar between the player and the lens.
                for (int y = -60; y <= -58; y++)
                    level.setBlockAndUpdate(new BlockPos(-1, y, 4), Blocks.RED_CONCRETE.defaultBlockState());
                look(player, 8.5);
                return null;
            });
        });
    }

    private static void mainScenario() {
        if (Boolean.getBoolean("foxstweaks.hologramLensUiOnly")) {
            add(2, () -> onServer(player -> {
                HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.STONE.defaultBlockState(), player);
                hologramId = spec == null ? "" : spec.id();
                if (spec != null)
                    Holograms.save(player.serverLevel(), spec.withScale(2.0F).withRenderDistance(16)
                            .withLayers(List.of(HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole", Map.of(), 0.5F))));
                look(player, 8.5);
                return null;
            }));
            add(20, () -> {
                Minecraft.getInstance().options.hideGui = false;
                command("foxstweaks hologram edit " + hologramId);
            });
            add(30, () -> {
                HologramCreatorScreen c = creator();
                check("edit opens the Creator", c != null, String.valueOf(Minecraft.getInstance().screen));
                if (c == null)
                    return;
                c.devSelectLayer(0);
                HologramCreatorScreen.devDrawer(true);
            });
            for (int gui : new int[] { 2, 3, 4 })
                uiAt(gui);
            finish();
            return;
        }
        // ---- baseline frame, then the lens ----
        add(30, () -> off = grab("lens-off.png"));
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.STONE.defaultBlockState(), player);
            hologramId = spec == null ? "" : spec.id();
            if (spec != null)
                Holograms.save(player.serverLevel(), spec.withScale(2.0F)
                        .withLayers(List.of(HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole", Map.of(), 0.5F))));
            return null;
        }));
        add(60, () -> {
            check("hologram created", !hologramId.isEmpty(), "none");
            HologramSpec s = serverSpec();
            check("server keeps the lens layer", s != null && s.layers().size() == 1
                    && s.layers().get(0).kind() == HologramLayer.Kind.LENS && s.layers().get(0).id().equals("hole"), String.valueOf(s));
            check("the lens is drawn (one screen effect)", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn()
                    + " reason=" + HologramScreenFx.disabledReason());
            check("main depth copied into the scratch target", HologramScreenFx.devDepthOk(), "depth blit failed");
            lens = HologramScreenFx.devLastNearest();
            log(String.format(Locale.ROOT, "info lens at %.0f,%.0f core %.1f px field %.1f px, %.2f blocks away", lens[0], lens[1], lens[2], lens[3], lens[4]));
            on = grab("lens-on.png");
            compareLens();
        });

        // ---- Iris flag: drawn by default, off only with the switch off ----
        add(2, () -> HologramScreenFx.devForceIris = true);
        add(6, () -> {
            check("forced Iris flag, switch on: still drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
            check("forced Iris flag, switch on: no reason", HologramScreenFx.disabledReason() == null, String.valueOf(HologramScreenFx.disabledReason()));
            HologramScreenFx.devSwitchOff = true;
        });
        add(6, () -> {
            check("forced Iris flag, switch off: nothing drawn", HologramScreenFx.devLastDrawn() == 0, "drawn=" + HologramScreenFx.devLastDrawn());
            check("forced Iris flag, switch off: a reason is given", HologramScreenFx.disabledReason() != null
                    && HologramScreenFx.disabledReason().contains("Iris"), String.valueOf(HologramScreenFx.disabledReason()));
            NativeImage img = grab("lens-iris-off.png");
            double[] d = diff(off, img, (x, y) -> true);
            check("forced Iris flag, switch off: the frame equals the no-lens frame", d[0] < 1.0, String.format(Locale.ROOT, "mean diff %.2f", d[0]));
            img.close();
            HologramScreenFx.devForceIris = false;
        });
        add(6, () -> {
            check("switch off without a pack: still drawn", HologramScreenFx.devLastDrawn() == 1,
                    "drawn=" + HologramScreenFx.devLastDrawn());
            HologramScreenFx.devSwitchOff = false;
        });
        handCase("vanilla");

        // ---- ripple and haze: the other two kinds bend the wall too ----
        kindShot(HologramLayer.Kind.RIPPLE, "pulse", "lens-ripple.png");
        kindShot(HologramLayer.Kind.HAZE, "heat", "lens-haze.png");
        fxCases("vanilla");

        // ---- 1x / 8x / 32x from further away ----
        add(2, () -> onServer(player -> {
            look(player, 40.5);
            return null;
        }));
        for (int scale : new int[] { 1, 8, 32 })
            scaleShot(scale);
        add(2, () -> {
            float[] a = SCALED.get(1), b = SCALED.get(8), c = SCALED.get(32);
            if (a == null || b == null || c == null) {
                check("all three sizes drawn", false, SCALED.keySet().toString());
                return;
            }
            // The camera tilts up to each lens, so distances differ: compare field px x distance (= field in blocks x focal).
            float ra = a[3] * a[4], rb = b[3] * b[4], rc = c[3] * c[4];
            log(String.format(Locale.ROOT, "info field px 1x %.1f @ %.1f, 8x %.1f @ %.1f, 32x %.1f @ %.1f", a[3], a[4], b[3], b[4], c[3], c[4]));
            check("8x field is 8 times the 1x field", Math.abs(rb / ra - 8.0F) < 0.4F, rb / ra + "");
            check("32x field is 4 times the 8x field", Math.abs(rc / rb - 4.0F) < 0.2F, rc / rb + "");
            int n1 = CHANGED.getOrDefault(1, 0), n8 = CHANGED.getOrDefault(8, 0), n32 = CHANGED.getOrDefault(32, 0);
            log("info changed pixels 1x " + n1 + ", 8x " + n8 + ", 32x " + n32);
            // Not 16x: only checker edges change visibly, and the 32x field runs past the wall onto flat grass.
            check("the bent area grows with the size (1x < 8x < 32x, 32x > 4 x 8x)", n1 < n8 && n8 < n32 && n32 > n8 * 4,
                    n1 + " / " + n8 + " / " + n32);
            HologramSpec s = serverSpec();
            AABB box = s == null ? null : s.cullBox(Minecraft.getInstance().level, 0.0F);
            check("32x cull box covers the 32x field", box != null && box.getXsize() >= 2 * 0.4 * 32 - 0.01,
                    box == null ? "null" : String.valueOf(box.getXsize()));
        });

        // ---- range: a 32x hologram with range 16 stays drawn 3 blocks outside its box, ~25 from its centre ----
        double[] standAt = new double[3];
        add(2, () -> onServer(player -> {
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s == null)
                return null;
            HologramSpec big = s.withScale(32.0F).withRenderDistance(16)
                    .withLayers(List.of(HologramLayer.block("minecraft:diamond_block", Map.of(), 0.0F)));
            Holograms.save(player.serverLevel(), big);
            AABB box = big.cullBox(Minecraft.getInstance().level, 0.0F);
            if (box != null) {
                standAt[0] = box.getCenter().x;
                standAt[1] = -60.0;
                standAt[2] = box.maxZ + 3.0;
                player.teleportTo(player.serverLevel(), standAt[0], standAt[1], standAt[2], 180.0F, -20.0F);
            }
            return null;
        }));
        add(30, () -> {
            HologramSpec s = serverSpec();
            AABB box = s == null ? null : s.cullBox(Minecraft.getInstance().level, 0.0F);
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double centre = box == null ? -1 : Math.sqrt(cam.distanceToSqr(box.getCenter()));
            double edge = box == null ? -1 : Math.sqrt(HologramRange.distSq(cam, box, HologramRange.sizeFactor(s)));
            log(String.format(Locale.ROOT, "info 32x range 16: %.1f blocks from the centre (old rule: hidden), %.1f from the box edge",
                    centre, edge));
            check("the old centre rule would hide it (centre > 16)", centre > 16.0, String.valueOf(centre));
            check("a 32x hologram stays drawn next to its box", HologramRenderer.lastDrawnCount() >= 1,
                    "drawn=" + HologramRenderer.lastDrawnCount());
            NativeImage img = grab("range-32x-near-edge.png");
            // Diamond block fills the middle of the view: cyan-ish, not sky blue or grass green.
            int p = img.getPixelRGBA(img.getWidth() / 2, img.getHeight() / 3);
            int r = p & 0xFF, gC = p >> 8 & 0xFF, b = p >> 16 & 0xFF;
            log("info centre-top pixel r" + r + " g" + gC + " b" + b);
            img.close();
        });
        // ---- range, inside the box: stand in a corner of the 32x box, farther from its centre than the range ----
        add(2, () -> onServer(player -> {
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            AABB box = s == null ? null : s.cullBox(Minecraft.getInstance().level, 0.0F);
            if (box != null)
                player.teleportTo(player.serverLevel(), box.maxX - 1.0, -60.0, box.maxZ - 1.0, 180.0F, -10.0F);
            return null;
        }));
        add(30, () -> {
            HologramSpec s = serverSpec();
            AABB box = s == null ? null : s.cullBox(Minecraft.getInstance().level, 0.0F);
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double centre = box == null ? -1 : Math.sqrt(cam.distanceToSqr(box.getCenter()));
            double edge = box == null ? -1 : Math.sqrt(HologramRange.distSq(cam, box, HologramRange.sizeFactor(s)));
            log(String.format(Locale.ROOT, "info inside the 32x box (range 16): eye %.1f,%.1f,%.1f, %.1f blocks from the centre, %.1f from the box edge, box %s",
                    cam.x, cam.y, cam.z, centre, edge, box));
            check("inside check: the camera is inside the cull box", box != null && box.contains(cam), String.valueOf(cam));
            check("inside check: farther from the centre than the range (16)", centre > 16.0, String.valueOf(centre));
            check("inside a 32x box but far from its centre it is still drawn", HologramRenderer.lastDrawnCount() >= 1,
                    "drawn=" + HologramRenderer.lastDrawnCount());
            NativeImage img = grab("range-32x-inside-far-from-centre.png");
            // Inside the diamond block: the view is not plain sky/grass. Count pixels that are not the sky or the
            // grass of the other shots, i.e. have a strong blue+green share and little red (diamond tones).
            int diamond = 0;
            for (int y = 0; y < img.getHeight(); y += 4)
                for (int x = 0; x < img.getWidth(); x += 4) {
                    int p = img.getPixelRGBA(x, y);
                    int r = p & 0xFF, gC = p >> 8 & 0xFF, b = p >> 16 & 0xFF;
                    if (gC > 110 && b > 100 && r < 110 && Math.abs(gC - b) < 60)
                        diamond++;
                }
            log("info inside view: sampled diamond-like pixels " + diamond + " of " + (img.getWidth() / 4) * (img.getHeight() / 4));
            check("inside view shows the hologram's diamond", diamond > 200, String.valueOf(diamond));
            img.close();
            shot("range-32x-inside.png");
        });
        add(2, () -> onServer(player -> {
            player.teleportTo(player.serverLevel(), standAt[0], -60.0, standAt[2] + 60.0, 180.0F, -20.0F);
            return null;
        }));
        add(30, () -> {
            HologramSpec s = serverSpec();
            AABB box = s == null ? null : s.cullBox(Minecraft.getInstance().level, 0.0F);
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double edge = box == null ? -1 : Math.sqrt(HologramRange.distSq(cam, box, HologramRange.sizeFactor(s)));
            check("far outside: more than the range (16) from the box edge", edge > 16.0, String.valueOf(edge));
            check("60 blocks further away it is hidden (range still applies)", HologramRenderer.lastDrawnCount() == 0,
                    "drawn=" + HologramRenderer.lastDrawnCount());
            shot("range-32x-far.png");
        });

        // ---- the Creator: add cards, inspector, notice at GUI 2/3/4 ----
        add(2, () -> onServer(player -> {
            look(player, 8.5);
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(2.0F)
                        .withLayers(List.of(HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole", Map.of(), 0.5F))));
            return null;
        }));
        add(10, () -> {
            Minecraft.getInstance().options.hideGui = false;
            command("foxstweaks hologram edit " + hologramId);
        });
        add(30, () -> {
            HologramCreatorScreen c = creator();
            check("edit opens the Creator", c != null, String.valueOf(Minecraft.getInstance().screen));
            if (c == null)
                return;
            String tip = c.rangeTooltip(256);
            log("info range tooltip: " + tip);
            check("Range tooltip shows the effective distance", tip.contains("Effective here: 16 m"), tip);
            c.devSelectLayer(0);
            HologramCreatorScreen.devDrawer(true);
        });
        for (int gui : new int[] { 2, 3, 4 })
            uiAt(gui);
        add(2, () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            HologramScreenFx.devForceIris = true;
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            String note = c == null ? null : c.devScreenFxNote();
            check("Iris flag, switch on: no notice in the inspector", c != null && note == null, String.valueOf(note));
            HologramScreenFx.devSwitchOff = true;
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            String note = c == null ? null : c.devScreenFxNote();
            check("Iris flag, switch off: inspector shows the Iris notice line", note != null && note.contains("Iris"), String.valueOf(note));
            shot("lens-ui-iris-notice.png");
            effectsOff(false);
            if (c != null) {
                c.devOpenAdd(true);
                c.devOpenFxPicker(true);
            }
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            int before = c == null ? -1 : c.editor().current().layers().size();
            boolean clicked = c != null && c.devClick("Add: Shockwave", 0);
            check("Add card 'Shockwave' clickable", clicked, c == null ? "no Creator" : String.valueOf(c.devTooltips()));
            STATE.put("before", before);
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            List<HologramLayer> ls = c == null ? List.of() : c.editor().current().layers();
            check("the card adds a RIPPLE part", ls.size() == STATE.getOrDefault("before", -1) + 1
                    && ls.get(ls.size() - 1).kind() == HologramLayer.Kind.RIPPLE, String.valueOf(ls));
            shot("lens-ui-ripple-added.png");
        });

        finish();
    }

    private static void finish() {
        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve(reportName), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    // ---------------------------------------------------------------- walls between the camera and an effect

    /** Wall test area, away from the checker walls: camera at (WX + 0.5, -60, WZ + 0.5) facing north. */
    private static final int WX = 100, WZ = 10;
    /** The solid wall stands this many blocks in front of the camera. */
    private static final int WALL_AT = 3;
    private static String wallHologram = "";

    private static void skyboxScenario() {
        setup();
        add(60, () -> check("Iris shaders active",
                dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive(), IrisCtl.packName()));
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            for (int x = 42; x <= 58; x++) {
                for (int y = -60; y <= -51; y++)
                    level.setBlock(new BlockPos(x, y, 0), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
            }
            HologramSpec spec = Holograms.create(level, new BlockPos(50, -59, 1), Blocks.STONE.defaultBlockState(), player);
            if (spec != null)
                hologramId = spec.id();
            player.teleportTo(level, 50.5, -60, 8.5, 180, 0);
            return null;
        }));
        int[] pixels = new int[4];
        skyboxCase("opening-noon", "opening", Map.of("skyclock", "fixed", "skytime", "6000"), pixels, 0);
        skyboxCase("opening-midnight", "opening", Map.of("skyclock", "fixed", "skytime", "18000"), pixels, 1);
        add(2, () -> {
            int day = pixels[0] & 255, night = pixels[1] & 255;
            check("Local time changes the opening with the world clock frozen", day > night + 30, "day=" + day + " night=" + night);
        });
        var mask = new java.util.BitSet();
        int size = dev.watdafawx.foxstweaks.hologram.HologramSkyMask.SIZE;
        for (int row = 15; row < 50; row++) {
            mask.set(row * size + 7, row * size + 25);
            mask.set(row * size + 39, row * size + 57);
        }
        String encodedMask = dev.watdafawx.foxstweaks.hologram.HologramSkyMask.encode(mask);
        skyboxCase("painted-mask", "opening", Map.of("skymask", encodedMask, "skyfeather", "0.1"), pixels, 3);
        add(2, () -> {
            try (NativeImage image = grab("skybox-painted-mask-preview.png")) {
                int cx = image.getWidth() / 2, cy = image.getHeight() / 2, dx = image.getWidth() / 12;
                int gap = image.getPixelRGBA(cx, cy) >> 16 & 255;
                int left = image.getPixelRGBA(cx - dx, cy) >> 16 & 255;
                int right = image.getPixelRGBA(cx + dx, cy) >> 16 & 255;
                check("Drawn mask keeps the wall between two sky openings",
                        left > gap + 60 && right > gap + 60, "left=" + left + " gap=" + gap + " right=" + right);
            }
        });
        add(2, () -> onServer(player -> {
            player.teleportTo(player.serverLevel(), 50.5, -60, 3.5, 180, 0);
            return null;
        }));
        skyboxCase("dome", "dome", Map.of("skyclock", "fixed", "skytime", "6000", "skywidth", "2"), pixels, 2);
        add(2, () -> check("Dome replaces the distant wall from inside", (pixels[2] & 255) > 85, "red=" + (pixels[2] & 255)));
        String[] panorama = new String[1];
        add(2, () -> panorama[0] = onServer(player -> {
            try (NativeImage image = new NativeImage(128, 64, false)) {
                image.fillRect(0, 0, 128, 64, 0xFF28C822);
                var limits = new dev.watdafawx.foxstweaks.hologram.asset.AssetLimits(2097152, 209715200, 256, 15, 10, 100);
                return dev.watdafawx.foxstweaks.hologram.asset.AssetNetwork.store(player.server)
                        .put(player.getUUID(), "skybox-test-panorama.png", image.asByteArray(), limits).id();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }));
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            if (spec != null) {
                HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.SKYBOX, "dome",
                        Map.of("skyasset", panorama[0], "skywidth", "2"), 0.5F).withOffset(0, 0.5F, 2);
                Holograms.save(player.serverLevel(), spec.withLayers(List.of(layer)));
            }
            return null;
        }));
        add(150, () -> {
            try (NativeImage image = grab("skybox-panorama.png")) {
                int pixel = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 2);
                check("Imported panorama supplies sky pixels", (pixel >> 8 & 255) > 170 && (pixel & 255) < 70,
                        Integer.toHexString(pixel));
            }
        });
        add(2, () -> onServer(player -> {
            Holograms.remove(player.serverLevel(), hologramId);
            player.teleportTo(player.serverLevel(), 75.5, -60, 14.5, 180, 0);
            return null;
        }));
        java.util.Set<Path> previous = new java.util.HashSet<>();
        add(45, () -> {
            previous.addAll(skyCaptures());
            check("Starts actual shader sky capture", dev.watdafawx.foxstweaks.client.HologramSkyCapture.start() == 1, "");
        });
        add(180, () -> {
            Path newFile = skyCaptures().stream().filter(path -> !previous.contains(path)).findFirst().orElse(null);
            check("Shader capture exports a new panorama", newFile != null, String.valueOf(newFile));
            if (newFile != null) {
                try (NativeImage image = NativeImage.read(Files.newInputStream(newFile))) {
                    int sky = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 8);
                    check("Capture has 2:1 projection and blue sky pixels", image.getWidth() == image.getHeight() * 2
                            && (sky >> 16 & 255) > (sky & 255) + 8, Integer.toHexString(sky));
                    image.writeToFile(screenshots().resolve("skybox-iris-capture.png"));
                } catch (IOException e) {
                    check("Read exported panorama", false, e.toString());
                }
            }
        });
        String[] longId = { "" };
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            BlockPos first = new BlockPos(198, -54, 0);
            BlockPos last = new BlockPos(204, -54, 159);
            for (int z = 0; z <= 159; z++)
                for (int x = 198; x <= 204; x++)
                    level.setBlock(new BlockPos(x, -54, z), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
            HologramSpec spec = Holograms.create(level, new BlockPos(201, -54, 0), Blocks.STONE.defaultBlockState(), player);
            if (spec != null) {
                longId[0] = spec.id();
                HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.SKYBOX, "opening",
                        Map.of("skyclock", "fixed", "skytime", "6000", "skyfeather", "0.05"), 0.5F);
                var face = net.minecraft.core.Direction.DOWN;
                var a = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(first), face, first, false);
                var b = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(last), face, last, false);
                var fitted = dev.watdafawx.foxstweaks.hologram.HologramSkybox.fitOpening(spec, layer, a, b);
                if (fitted != null)
                    Holograms.save(level, spec.withRenderDistance(8).withLayers(List.of(fitted)));
            }
            player.teleportTo(level, 201.5, -60, 150.5, 180, -25);
            return null;
        }));
        add(100, () -> {
            try (NativeImage image = grab("skybox-long-ceiling.png")) {
                int sky = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 2);
                check("Two corners fit a 160-block ceiling visible from its far end at minimum range",
                        HologramScreenFx.devLastDrawn() == 1 && (sky >> 16 & 255) > (sky & 255) + 25,
                        "drawn=" + HologramScreenFx.devLastDrawn() + " rgb=" + Integer.toHexString(sky));
            }
            // Off-plane corner 2 projection & auto-expanding world brush math.
            HologramLayer baseLayer = HologramLayer.screenFx(HologramLayer.Kind.SKYBOX, "opening",
                    Map.of(dev.watdafawx.foxstweaks.hologram.HologramSkyMask.KEY,
                            dev.watdafawx.foxstweaks.hologram.HologramSkyMask.encode(new java.util.BitSet())), 0.5F);
            HologramSpec baseSpec = HologramSpec.create("sky-wand-test", new BlockPos(0, 64, 0),
                    "minecraft:stone", null, "").withLayers(List.of(baseLayer));
            var c1 = new net.minecraft.world.phys.BlockHitResult(
                    net.minecraft.world.phys.Vec3.atCenterOf(new BlockPos(0, 70, 0)),
                    net.minecraft.core.Direction.DOWN, new BlockPos(0, 70, 0), false);
            var c2OffPlane = new net.minecraft.world.phys.BlockHitResult(
                    net.minecraft.world.phys.Vec3.atCenterOf(new BlockPos(10, 67, 20)),
                    net.minecraft.core.Direction.NORTH, new BlockPos(10, 67, 20), false);
            var projected = dev.watdafawx.foxstweaks.hologram.HologramSkybox.fitOpening(baseSpec, baseLayer, c1, c2OffPlane);
            check("Off-plane corner 2 projects onto corner 1 plane and clears old mask",
                    projected != null
                            && Math.abs(dev.watdafawx.foxstweaks.hologram.HologramSkybox.WIDTH.read(projected.props()) - 11.0F) < 0.01F
                            && Math.abs(dev.watdafawx.foxstweaks.hologram.HologramSkybox.HEIGHT.read(projected.props()) - 21.0F) < 0.01F
                            && !projected.props().containsKey(dev.watdafawx.foxstweaks.hologram.HologramSkyMask.KEY),
                    projected == null ? "null" : "w=" + dev.watdafawx.foxstweaks.hologram.HologramSkybox.WIDTH.read(projected.props())
                            + " h=" + dev.watdafawx.foxstweaks.hologram.HologramSkybox.HEIGHT.read(projected.props()));
            if (projected != null) {
                var filled = dev.watdafawx.foxstweaks.hologram.HologramSkyMask.fromShape(1);
                var expanded = dev.watdafawx.foxstweaks.hologram.HologramSkybox.expandOpening(baseSpec, projected, filled, 14.0F, 0.0F, 1.5F);
                check("World brush outside opening border auto-expands opening and preserves mask",
                        expanded != null
                                && dev.watdafawx.foxstweaks.hologram.HologramSkybox.WIDTH.read(expanded.layer().props()) > 20.0F
                                && expanded.mask().cardinality() > 0,
                        expanded == null ? "null" : "w=" + dev.watdafawx.foxstweaks.hologram.HologramSkybox.WIDTH.read(expanded.layer().props())
                                + " bits=" + expanded.mask().cardinality());
            }
        });
        // 626x7 tunnel with default 0.20 edge fade + 0.55 edge clouds: verify near-end visibility & zero flicker while moving past the end.
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            if (!longId[0].isEmpty())
                Holograms.remove(level, longId[0]);
            BlockPos first = new BlockPos(198, -54, 0);
            BlockPos last = new BlockPos(204, -54, 625);
            for (int z = 0; z <= 32; z++)
                for (int x = 198; x <= 204; x++)
                    level.setBlock(new BlockPos(x, -54, z), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
            for (int z = 595; z <= 625; z++)
                for (int x = 198; x <= 204; x++)
                    level.setBlock(new BlockPos(x, -54, z), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
            HologramSpec spec = Holograms.create(level, new BlockPos(201, -54, 0), Blocks.STONE.defaultBlockState(), player);
            if (spec != null) {
                HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.SKYBOX, "opening",
                        Map.of("skyclock", "fixed", "skytime", "6000", "skyfeather", "0.2", "skyclouds", "0.55"), 0.5F);
                var face = net.minecraft.core.Direction.DOWN;
                var a = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(first), face, first, false);
                var b = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(last), face, last, false);
                var fitted = dev.watdafawx.foxstweaks.hologram.HologramSkybox.fitOpening(spec, layer, a, b);
                if (fitted != null)
                    Holograms.save(level, spec.withRenderDistance(48).withLayers(List.of(fitted)));
            }
            player.teleportTo(level, 201.5, -60, 6.5, 0, -25);
            return null;
        }));
        add(60, () -> {
            try (NativeImage image = grab("skybox-626-start.png")) {
                int sky = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 2);
                check("626x7 tunnel shows sky 6 blocks from start with 0.20 edge fade (no 62-block dead zone)",
                        HologramScreenFx.devLastDrawn() == 1 && (sky >> 16 & 255) > (sky & 255) + 20,
                        "drawn=" + HologramScreenFx.devLastDrawn() + " rgb=" + Integer.toHexString(sky));
            }
        });
        double[] farSteps = { 618.0, 621.0, 624.0, 625.5, 627.0, 629.0 };
        int[] farDrawn = { 0 };
        int[] farBlue = { 0 };
        for (int s = 0; s < farSteps.length; s++) {
            final double zPos = farSteps[s];
            final boolean shot = s == 2;
            add(2, () -> onServer(player -> {
                player.teleportTo(player.serverLevel(), 201.5, -60, zPos, 180, -20);
                return null;
            }));
            add(s == 0 ? 60 : 12, () -> {
                if (HologramScreenFx.devLastDrawn() == 1)
                    farDrawn[0]++;
                try (NativeImage image = grab(shot ? "skybox-626-far.png" : "skybox-626-step.png")) {
                    int sky = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 2);
                    if ((sky >> 16 & 255) > (sky & 255) + 20)
                        farBlue[0]++;
                }
            });
        }
        add(2, () -> check("626x7 tunnel does not flicker across 6 steps at far end",
                farDrawn[0] == farSteps.length && farBlue[0] == farSteps.length,
                "drawn=" + farDrawn[0] + "/" + farSteps.length + " blue=" + farBlue[0] + "/" + farSteps.length));
        // Walk/sprint on the ground 8 blocks below the ceiling with view bobbing ON at a grazing angle (-12 deg).
        int[] sprintDrawn = { 0 };
        int[] sprintSky = { 0 };
        int[] lastRgb = { 0 };
        int sprintFrames = 6;
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.bobView().set(true);
            onServer(player -> {
                ServerLevel level = player.serverLevel();
                for (int z = 540; z <= 625; z++)
                    for (int x = 198; x <= 204; x++)
                        level.setBlock(new BlockPos(x, -54, z), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
                player.teleportTo(level, 201.5, -60, 622.0, 180, -12);
                return null;
            });
            mc.options.keyUp.setDown(true);
            mc.options.keySprint.setDown(true);
        });
        for (int s = 0; s < sprintFrames; s++) {
            add(s == 0 ? 15 : 4, () -> {
                if (HologramScreenFx.devLastDrawn() == 1)
                    sprintDrawn[0]++;
                try (NativeImage image = grab("skybox-626-sprint.png")) {
                    // Sample the ceiling band (upper-middle of screen, avoiding the dark deepslate ceiling behind it).
                    int sky = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 4);
                    lastRgb[0] = sky;
                    int r = sky & 255, g = sky >> 8 & 255, b = sky >> 16 & 255;
                    // Sky or bright cloud (deepslate ceiling is dark grey < 80).
                    if (b > 110 && (b > r + 15 || (r > 140 && g > 140)))
                        sprintSky[0]++;
                }
            });
        }
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.keyUp.setDown(false);
            mc.options.keySprint.setDown(false);
            check("626x7 tunnel stays stable while sprinting on ground with view bobbing",
                    sprintDrawn[0] == sprintFrames && sprintSky[0] == sprintFrames,
                    "drawn=" + sprintDrawn[0] + "/" + sprintFrames + " sky=" + sprintSky[0] + "/" + sprintFrames
                            + " lastRgb=" + Integer.toHexString(lastRgb[0]));
        });
        finish();
    }

    private static List<Path> skyCaptures() {
        Path directory = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks/upload");
        try (var files = Files.list(directory)) {
            return files.filter(p -> p.getFileName().toString().startsWith("sky-")).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static void skyboxCase(String name, String shape, Map<String, String> props, int[] pixels, int slot) {
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            if (spec != null) {
                HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.SKYBOX, shape, props, 0.5F);
                if ("dome".equals(shape))
                    layer = layer.withOffset(0, 0.5F, 2);
                Holograms.save(player.serverLevel(), spec.withRenderDistance(64).withLayers(List.of(layer)));
            }
            return null;
        }));
        add(50, () -> {
            check(name + " draws with usable depth", HologramScreenFx.devLastDrawn() == 1
                    && HologramScreenFx.devDepthOk() && HologramScreenFx.devLastDrawErrors() == 0,
                    "drawn=" + HologramScreenFx.devLastDrawn() + " GL errors=" + HologramScreenFx.devLastDrawErrors());
            try (NativeImage image = grab("skybox-" + name + ".png")) {
                pixels[slot] = image.getPixelRGBA(image.getWidth() / 2, image.getHeight() / 2);
            }
        });
    }

    private static void volumetricScenario() {
        setup();
        add(60, () -> {
            boolean active = dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
            check("Iris shaders active", active, active ? IrisCtl.packName() : "No active pack");
        });
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            for (int x = 91; x <= 109; x++) {
                for (int y = -60; y <= -51; y++) {
                    level.setBlock(new BlockPos(x, y, 0), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
                }
            }
            HologramSpec spec = Holograms.create(level, new BlockPos(100, -55, -4), Blocks.STONE.defaultBlockState(), player);
            if (spec != null) {
                hologramId = spec.id();
                HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.GODRAYS, "volumetric",
                        Map.of("field", "12", "core", "2.8", "strength", "1.6", "halo", "0.45"), 0.5F)
                        .withRotation(0, -60, 0);
                Holograms.save(level, spec.withRenderDistance(64).withLayers(List.of(layer)));
            }
            player.teleportTo(level, 106.5, -60, 8.5, 137, -9);
            return null;
        }));
        double[] lit = new double[5];
        godrayFixture("window", Blocks.GLASS.defaultBlockState(), lit, 0);
        godrayFixture("leaves", Blocks.OAK_LEAVES.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true), lit, 1);
        godrayFixture("blocked", Blocks.DEEPSLATE_TILES.defaultBlockState(), lit, 2);
        add(2, () -> {
            check("Window transmits more light than a solid wall", lit[0] > lit[2] + 0.15, "window=" + lit[0] + " wall=" + lit[2]);
            check("Leaves transmit some light and cast shadows", lit[1] > lit[2] + 0.03 && lit[1] < lit[0] - 0.03,
                    "leaves=" + lit[1] + " window=" + lit[0] + " wall=" + lit[2]);
        });
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            if (spec != null) {
                HologramLayer layer = spec.layers().getFirst();
                Holograms.save(player.serverLevel(), spec.withLayers(List.of(
                        layer.withContent(layer.kind(), "volumetric_cone", layer.props(), layer.data()))));
            }
            player.teleportTo(player.serverLevel(), 96.5, -60, 5.5, -139, 13);
            return null;
        }));
        godrayFixture("cone-window-side", Blocks.GLASS_PANE.defaultBlockState(), lit, 3);
        add(2, () -> check("Cone passes through glass panes from the opposite side", lit[3] > 0.15, "cone=" + lit[3]));
        add(2, () -> {
            effectsOff(true);
            onServer(player -> {
                ServerLevel level = player.serverLevel();
                Holograms.remove(level, hologramId);
                var leaves = Blocks.OAK_LEAVES.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
                for (int z = -8; z <= 10; z++) {
                    for (int y = -60; y <= -51; y++)
                        level.setBlock(new BlockPos(124, y, z), Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
                    for (int x = 125; x <= 135; x++) {
                        if ((x * 3 + z * 7) % 11 < 7)
                            level.setBlock(new BlockPos(x, -54, z), leaves, 3);
                    }
                }
                for (BlockPos trunk : List.of(new BlockPos(129, -60, 1), new BlockPos(133, -60, -2))) {
                    for (int y = 0; y < 7; y++)
                        level.setBlock(trunk.above(y), Blocks.OAK_LOG.defaultBlockState(), 3);
                }
                HologramSpec spec = Holograms.create(level, new BlockPos(130, -51, -3), Blocks.STONE.defaultBlockState(), player);
                if (spec != null) {
                    HologramLayer layer = HologramLayer.screenFx(HologramLayer.Kind.GODRAYS, "volumetric",
                            Map.of("field", "12", "core", "3.6", "strength", "2.2", "color", "ffc18a"), 0.5F)
                            .withRotation(0, -29, 0);
                    Holograms.save(level, spec.withRenderDistance(64).withLayers(List.of(layer)));
                }
                player.teleportTo(level, 137.5, -60, 4.5, 114, 8);
                return null;
            });
        });
        captureGodrays("canopy", lit, 4);
        add(2, () -> check("Shafts visible under a leafy canopy", lit[4] > 0.15, "canopy=" + lit[4]));
        finish();
    }

    private static void godrayFixture(String name, net.minecraft.world.level.block.state.BlockState material,
                                      double[] lit, int slot) {
        add(2, () -> {
            effectsOff(true);
            onServer(player -> {
                for (int x = 98; x <= 102; x++) {
                    if (x == 100)
                        continue;
                    for (int y = -59; y <= -54; y++)
                        player.serverLevel().setBlock(new BlockPos(x, y, 0), material, 3);
                }
                return null;
            });
        });
        captureGodrays(name, lit, slot);
    }

    private static void captureGodrays(String name, double[] lit, int slot) {
        NativeImage[] baseline = new NativeImage[2];
        add(90, () -> baseline[0] = grab("volumetric-" + name + "-off.png"));
        add(10, () -> {
            baseline[1] = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            effectsOff(false);
        });
        add(15, () -> {
            check(name + " draws with usable depth", HologramScreenFx.devLastDrawn() == 1
                    && HologramScreenFx.devDepthOk() && HologramScreenFx.devLastDrawErrors() == 0,
                    "drawn=" + HologramScreenFx.devLastDrawn() + " GL errors=" + HologramScreenFx.devLastDrawErrors());
            try (NativeImage image = grab("volumetric-" + name + "-on.png")) {
                Mask lower = (x, y) -> y > image.getHeight() / 2;
                lit[slot] = diff(baseline[1], image, lower)[0] - diff(baseline[0], baseline[1], lower)[0];
                log("info " + name + " lower-frame RGB change above shader noise = " + lit[slot]);
            }
            baseline[0].close();
            baseline[1].close();
        });
    }

    /**
     * {@code build.bat runHologramWallCheck}: a lens behind a solid stone wall must not show on the wall (user report on
     * 1.98.0: the core and ring were drawn over the wall). Runs plain, and again under every shader pack found in
     * {@code shaderpacks/} when Iris is loaded (Sodium/Distant Horizons are simply whatever is in {@code mods/}).
     */
    private static void wallScenario() {
        setup();
        add(2, () -> onServer(player -> {
            buildWallArea(player.serverLevel(), Blocks.STONE);
            player.teleportTo(player.serverLevel(), WX + 0.5, -60.0, WZ + 0.5, 180.0F, 0.0F);
            return null;
        }));
        boolean iris = net.neoforged.fml.ModList.get().isLoaded("iris");
        add(2, () -> log("info mods: iris=" + iris + " sodium=" + net.neoforged.fml.ModList.get().isLoaded("sodium")
                + " distanthorizons=" + net.neoforged.fml.ModList.get().isLoaded("distanthorizons")));
        List<String> found = new ArrayList<>();
        if (iris) {
            Path packs = Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
            try (var s = Files.list(packs)) {
                s.map(p -> p.getFileName().toString()).filter(n -> !n.endsWith(".txt")).sorted().forEach(found::add);
            } catch (IOException e) {
                add(1, () -> log("info no shaderpacks/ folder"));
            }
        }
        boolean runPlain = !iris || found.isEmpty() || Boolean.getBoolean("foxstweaks.hologramWallIncludePlain");
        if (runPlain) {
            if (iris)
                add(2, IrisCtl::disable);
            add(200, () -> glErrors());
            wallCases("plain");
            fxCases("plain");
        }
        if (iris && !found.isEmpty()) {
            for (String pack : found) {
                String tag = pack.replaceAll("[^A-Za-z0-9]+", "-").toLowerCase(Locale.ROOT);
                tag = tag.length() > 28 ? tag.substring(0, 28) : tag;
                String t = tag;
                add(2, () -> {
                    glErrors();
                    IrisCtl.usePack(pack);
                });
                add(260, () -> log("info pack " + pack + ": shadersActive=" + dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive()
                        + " Iris pack=" + IrisCtl.packName()));
                wallCases(t);
                fxCases(t);
            }
            add(2, IrisCtl::disable);
            add(60, () -> {
            });
        }
        finish();
    }

    /** Stone (or glass) wall {@link #WALL_AT} blocks in front of the camera, and a checker backdrop far behind. */
    private static void buildWallArea(ServerLevel level, net.minecraft.world.level.block.Block wall) {
        for (int x = WX - 60; x <= WX + 60; x++)
            for (int y = -60; y <= 10; y++)
                level.setBlock(new BlockPos(x, y, WZ - 80), ((Math.floorDiv(x, 3) + Math.floorDiv(y, 3)) & 1) == 0
                        ? Blocks.WHITE_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState(), 2);
        setWall(level, wall);
    }

    private static void setWall(ServerLevel level, net.minecraft.world.level.block.Block wall) {
        for (int x = WX - 12; x <= WX + 12; x++)
            for (int y = -60; y <= -40; y++)
                level.setBlock(new BlockPos(x, y, WZ - WALL_AT), wall.defaultBlockState(), 2);
    }

    /** Lenses 5, 28 and 60 blocks away behind the wall (field up to 25 blocks); then without the wall; then glass. */
    private static void wallCases(String tag) {
        int[][] cases = { { 5, 2 }, { 28, 8 }, { 60, 16 }, { 28, 1 } };
        // Warm-up: the wall's chunk meshes rebuild after setBlock. Without this the first two plain cases grabbed both
        // no-effect frames before the wall showed and the effect frame after it (312k px "changed"): test timing.
        add(2, () -> onServer(player -> {
            setWall(player.serverLevel(), Blocks.STONE);
            return null;
        }));
        add(120, () -> { });
        String filter = System.getProperty("foxstweaks.hologramWallFilter", "").trim().toUpperCase(Locale.ROOT);
        if (filter.isEmpty()) {
            for (int[] c : cases)
                wallCase(tag, c[0], c[1], Blocks.STONE, true);
            // Control: the same lens with the wall gone must bend the backdrop (proves it was there to hide).
            wallCase(tag, 28, 8, Blocks.AIR, false);
            wallCase(tag, 5, 2, Blocks.AIR, false);
            // Glass writes depth like any block: the lens counts as behind it. Reported, judged by eye.
            wallCase(tag, 28, 8, Blocks.GLASS, null);
            wallCase(tag, 28, 8, Blocks.LIGHT_BLUE_STAINED_GLASS, null);
        }
        // The 1.100.0 kinds behind the wall: nothing shows; with the wall gone the effect draws.
        for (HologramLayer.Kind k : WALL_KINDS) {
            if (!filter.isEmpty() && !filter.contains(k.name()))
                continue;
            String st = HologramLens.styles(k).getFirst();
            // The dome/bubble/orb are real spheres: at 5 blocks and 2x their front sits 1 block from the camera, in front of the wall (correct), so they
            // are tested with a sphere that lies wholly behind the wall (centre 9 blocks, radius 2).
            if (k == HologramLayer.Kind.SHIELD || k == HologramLayer.Kind.BUBBLE || k == HologramLayer.Kind.ORB)
                wallCase(tag, k, st, 9, 1, Blocks.STONE, true);
            else
                wallCase(tag, k, st, 5, 2, Blocks.STONE, true);
            wallCase(tag, k, st, 28, 8, Blocks.STONE, true);
            wallCase(tag, k, st, 5, 2, Blocks.AIR, false);
        }
        add(1, () -> HologramScreenFx.devSeconds = Double.NaN);
        add(2, () -> onServer(player -> {
            setWall(player.serverLevel(), Blocks.STONE);
            return null;
        }));
    }

    /**
     * One lens {@code dist} blocks in front of the camera at size {@code scale}, wall of {@code wall}. {@code hidden}
     * true: the frame must equal the no-effect frame (within the pack's own frame noise); false: it must change; null:
     * only logged.
     */
    private static void wallCase(String tag, int dist, int scale, net.minecraft.world.level.block.Block wall, @Nullable Boolean hidden) {
        wallCase(tag, HologramLayer.Kind.LENS, "hole", dist, scale, wall, hidden);
    }

    private static void wallCase(String tag, HologramLayer.Kind kind, String style, int dist, int scale, net.minecraft.world.level.block.Block wall, @Nullable Boolean hidden) {
        if (kind != HologramLayer.Kind.LENS)
            tag = tag + "-" + kind.name().toLowerCase(Locale.ROOT) + "-" + style;
        String name = tag + " " + (wall == Blocks.AIR ? "no wall" : wall == Blocks.STONE ? "stone wall"
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(wall).getPath()) + ", lens " + dist + " blocks away " + scale + "x";
        String file = "wall-" + tag + "-" + (wall == Blocks.AIR ? "open" : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(wall).getPath())
                + "-" + dist + "-" + scale + "x";
        NativeImage[] f = new NativeImage[2];
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            if (!wallHologram.isEmpty())
                Holograms.remove(level, wallHologram);
            setWall(level, wall);
            BlockPos at = new BlockPos(WX, -60, WZ - dist);
            HologramSpec spec = Holograms.create(level, at, Blocks.STONE.defaultBlockState(), player);
            wallHologram = spec == null ? "" : spec.id();
            if (spec != null)
                Holograms.save(level, spec.withScale(scale).withRenderDistance(256).withLayers(List.of(
                        HologramLayer.screenFx(kind, style, Map.of(), 0.5F))));
            HologramScreenFx.devSeconds = clockPin(kind, style);
            // Aim at the effect's centre: the part sits at 0.5 and the effect at its local 0.5, both times the size.
            double cy = -60.0 + scale, eye = -60.0 + 1.62;
            float pitch = (float) Math.toDegrees(Math.atan2(eye - cy, dist));
            player.teleportTo(level, WX + 0.5, -60.0, WZ + 0.5, 180.0F, pitch);
            effectsOff(true);
            return null;
        }));
        add(40, () -> f[0] = grab(file + "-off1.png"));
        add(6, () -> {
            f[1] = grab(file + "-off2.png");
            effectsOff(false);
        });
        add(6, () -> {
            int drawn = HologramScreenFx.devLastDrawn();
            boolean depth = HologramScreenFx.devDepthOk();
            float[] l = HologramScreenFx.devLastNearest();
            NativeImage img = grab(file + "-on.png");
            Mask all = (x, y) -> true;
            double noise = diff(f[0], f[1], all)[0];
            int bigNoise = bigChanges(f[0], f[1], all);
            double d = diff(f[1], img, all)[0];
            int big = bigChanges(f[1], img, all);
            log(String.format(Locale.ROOT, "info %s: drawn %d, depthOk %s, centre %.0f,%.0f field %.0f px at %.1f blocks; mean diff %.3f (noise %.3f), changed px %d (noise %d)",
                    name, drawn, depth, l[0], l[1], l[3], l[4], d, noise, big, bigNoise));
            check(name + ": no GL error from the pass", HologramScreenFx.devLastDrawErrors() == 0, HologramScreenFx.devLastDrawErrors() + " errors");
            if (Boolean.TRUE.equals(hidden)) {
                check(name + ": nothing of the effect shows on the wall", d < noise + 0.3 && big < bigNoise * 2 + 200,
                        String.format(Locale.ROOT, "mean diff %.3f (noise %.3f), changed px %d (noise %d)", d, noise, big, bigNoise));
            } else if (Boolean.FALSE.equals(hidden)) {
                check(name + ": the effect is drawn", drawn == 1, "drawn=" + drawn);
                check(name + ": the effect bends the backdrop", big > bigNoise * 2 + 200,
                        String.format(Locale.ROOT, "changed px %d (noise %d), mean diff %.3f", big, bigNoise, d));
            }
            img.close();
            f[0].close();
            f[1].close();
        });
    }

    // ---------------------------------------------------------------- the eight 1.99 kinds, per style

    private static final HologramLayer.Kind[] WALL_KINDS = { HologramLayer.Kind.SHIMMER, HologramLayer.Kind.CAUSTICS,
            HologramLayer.Kind.SCANNER, HologramLayer.Kind.RAIN, HologramLayer.Kind.SHIELD, HologramLayer.Kind.LIGHTNING,
            HologramLayer.Kind.VHS, HologramLayer.Kind.GODRAYS, HologramLayer.Kind.SONAR, HologramLayer.Kind.FLARE,
            HologramLayer.Kind.MIST, HologramLayer.Kind.AURORA, HologramLayer.Kind.STARFIELD, HologramLayer.Kind.BUBBLE,
            HologramLayer.Kind.RIFT, HologramLayer.Kind.AETHER, HologramLayer.Kind.ARC,
            HologramLayer.Kind.ENCHANT, HologramLayer.Kind.ORRERY, HologramLayer.Kind.ORB, HologramLayer.Kind.HELIX,
            HologramLayer.Kind.HYPERCUBE, HologramLayer.Kind.SLINGRING, HologramLayer.Kind.SPARKS };

    private static String fxHologram = "";

    /**
     * Every style of every 1.99 kind, at 2x in front of the checker wall with the red pillar between: drawn, depth copy
     * ok, no GL error; the middle changes (best of three frames: glitch, tear and impact are animated); far away and
     * the pillar stay as they were (within the pack's own noise: two no-effect frames). Screenshots
     * {@code fx8-<tag>-<kind>-<style>-{off,on}.png}.
     */
    private static void fxCases(String tag) {
        add(2, () -> onServer(player -> {
            ServerLevel level = player.serverLevel();
            if (!wallHologram.isEmpty()) {
                Holograms.remove(level, wallHologram);
                wallHologram = "";
            }
            if (fxHologram.isEmpty()) {
                HologramSpec spec = hologramId.isEmpty() ? Holograms.create(level, POS, Blocks.STONE.defaultBlockState(), player)
                        : Holograms.get(level, hologramId);
                fxHologram = spec == null ? "" : spec.id();
            }
            look(player, 8.5);
            return null;
        }));
        // Settle: after the wall cases the removed walls' chunks (and DH's LODs) are still rebuilding, which the first
        // case would otherwise count as a change far from the effect (seen: 30k px at the screen edge).
        add(100, () -> {
        });
        String filter = System.getProperty("foxstweaks.hologramWallFilter", "").trim().toUpperCase(Locale.ROOT);
        for (HologramLayer.Kind kind : NEW_KINDS) {
            if (!filter.isEmpty() && !filter.contains(kind.name()))
                continue;
            for (String style : HologramLens.styles(kind))
                fxCase(tag, kind, style);
        }
        add(1, () -> HologramScreenFx.devSeconds = Double.NaN);
    }

    private static void fxCase(String tag, HologramLayer.Kind kind, String style) {
        fxCase(tag, kind, style, false);
    }

    private static void fxCase(String tag, HologramLayer.Kind kind, String style, boolean retried) {
        String name = tag + " " + kind.name().toLowerCase(Locale.ROOT) + " " + style;
        String file = "fx8-" + tag + "-" + kind.name().toLowerCase(Locale.ROOT) + "-" + style;
        // Mono on a black/white wall would look unchanged: give it its tint so the check can see it work.
        Map<String, String> props = kind == HologramLayer.Kind.TINT && style.equals("mono") ? Map.of(HologramLens.HALO, "1") : Map.of();
        NativeImage[] f = new NativeImage[5];
        float[][] at = new float[1][];
        int[] state = new int[3];
        add(2, () -> onServer(player -> {
            HologramSpec s = Holograms.get(player.serverLevel(), fxHologram);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(2.0F).withRenderDistance(64)
                        .withLayers(List.of(HologramLayer.screenFx(kind, style, props, 0.5F))));
            look(player, 8.5);
            effectsOff(true);
            // Lightning is timed from the clock: pin it just after a strike so every frame shows the flash.
            HologramScreenFx.devSeconds = clockPin(kind, style);
            return null;
        }));
        float[] rot = new float[4];
        add(30, () -> {
            f[0] = grab(file + "-off.png");
            rot[0] = Minecraft.getInstance().player.getXRot();
            rot[1] = Minecraft.getInstance().player.getYRot();
        });
        // 20 ticks apart = the longest gap between off2 and an "on" frame, so the noise (shader packs animate grass,
        // water and sky; DH swaps LODs) is measured over the same span as the comparison.
        add(20, () -> {
            f[1] = grab(file + "-off2.png");
            effectsOff(false);
            glErrors();
        });
        add(6, () -> {
        });
        waitFor(() -> HologramScreenFx.devLastDrawn() == 1, 40, () -> {
            state[0] = HologramScreenFx.devLastDrawn();
            state[1] = HologramScreenFx.devDepthOk() ? 1 : 0;
            state[2] = HologramScreenFx.devLastDrawErrors();
            at[0] = HologramScreenFx.devLastNearest();
            f[2] = grab(file + "-on.png");
            rot[2] = Minecraft.getInstance().player.getXRot();
            rot[3] = Minecraft.getInstance().player.getYRot();
        });
        add(7, () -> f[3] = grab(file + "-on2.png"));
        add(7, () -> {
            f[4] = grab(file + "-on3.png");
            // A test glitch, not a result: the effect frame was not drawn, or the camera had been turned away (seen once
            // looking at the sky after a teleport under Complementary Unbound). Redo this case once, right here.
            boolean glitch = state[0] != 1 || Math.abs(rot[2] - rot[0]) > 0.5F || Math.abs(rot[3] - rot[1]) > 0.5F;
            if (glitch && !retried) {
                log("info " + name + ": glitch (drawn=" + state[0] + ", camera " + rot[0] + "/" + rot[1] + " -> " + rot[2] + "/" + rot[3] + "), redoing the case");
                for (NativeImage img : f)
                    if (img != null)
                        img.close();
                insertAt = index;
                fxCase(tag, kind, style, true);
                insertAt = -1;
                return;
            }
            float[] l = at[0];
            check(name + ": drawn", state[0] == 1, "drawn=" + state[0] + " reason=" + HologramScreenFx.disabledReason());
            check(name + ": depth copy ok", state[1] == 1, "depth blit failed");
            check(name + ": no GL error from the pass", state[2] == 0 && HologramScreenFx.devLastDrawErrors() == 0,
                    state[2] + " / " + HologramScreenFx.devLastDrawErrors() + " errors");
            NativeImage a = f[0], b = f[1];
            float field = l[3];
            Mask inside = (x, y) -> dist(l, x, y) < field * 0.6 && !red(a, x, y);
            // A ring just outside the field: the pass only draws inside its covered rect, so a leak shows here. The screen
            // edges are left out: packs' clouds drift there (seen: 360 px in the top corner on BSL).
            Mask farMask = (x, y) -> dist(l, x, y) > field * 1.25 && dist(l, x, y) < field * 2.5;
            Mask front = (x, y) -> red(a, x, y) && dist(l, x, y) < field * 0.9;
            double inNoise = diff(a, b, inside)[0], farNoise = diff(a, b, farMask)[0], frontNoise = diff(a, b, front)[0];
            int bigFarNoise = bigChanges(a, b, farMask);
            double best = 0, worstFar = 0, worstFront = 0;
            int worstBigFar = 0;
            double frontPx = diff(b, f[2], front)[1];
            // "Unchanged" compares each effect frame with whichever no-effect frame is closer: under shader packs one
            // reference frame can catch a one-off sky/cloud/LOD change the other lacks (seen: off2 alone 2.7k px off on
            // BSL while off and the effect frames agreed). A leak from the effect differs from both. The changed-pixel
            // count takes the quietest of the three effect frames: a leak is drawn every frame, BSL's temporal noise
            // spikes in one (seen: 815 px in one frame, ~100 in the others).
            worstBigFar = Integer.MAX_VALUE;
            for (int i = 2; i < 5; i++) {
                best = Math.max(best, diff(b, f[i], inside)[0]);
                worstFar = Math.max(worstFar, Math.min(diff(a, f[i], farMask)[0], diff(b, f[i], farMask)[0]));
                worstBigFar = Math.min(worstBigFar, Math.min(bigChanges(a, f[i], farMask), bigChanges(b, f[i], farMask)));
                worstFront = Math.max(worstFront, Math.min(diff(a, f[i], front)[0], diff(b, f[i], front)[0]));
            }
            log(String.format(Locale.ROOT, "info %s: field %.0f px at %.1f blocks; centre %.2f (noise %.2f), far %.3f (noise %.3f) big %d (noise %d), pillar %.2f over %.0f px (noise %.2f)",
                    name, field, l[4], best, inNoise, worstFar, farNoise, worstBigFar, bigFarNoise, worstFront, frontPx, frontNoise));
            // A cone is a point at the emitter that widens with distance, so the disc round the emitter is almost all clear
            // air: its mean moves by hundredths where a shaft or a field moves it by whole levels. It must still move.
            double needed = "volumetric_cone".equals(style) ? Math.max(0.02, inNoise * 2 + 0.02) : Math.max(2.0, inNoise * 2 + 1.0);
            check(name + ": the middle changes", best > needed,
                    String.format(Locale.ROOT, "mean diff %.2f (noise %.2f)", best, inNoise));
            boolean pack = !tag.equals("plain") && !tag.equals("vanilla") || farNoise > 0.5 || bigFarNoise > 50; // a noisy plain frame (rain, clouds) is treated like a pack
            // Packs' moving clouds flip a hundred-odd far pixels between any two frames; an effect leaking past its
            // field changes thousands, so the pack allowance stays far below that.
            check(name + ": nothing changes far away", worstFar < (pack ? farNoise + 1.0 : 0.5) && worstBigFar < (pack ? 300 : 50) + bigFarNoise * 2,
                    String.format(Locale.ROOT, "mean diff %.3f (noise %.3f), big px %d (noise %d)", worstFar, farNoise, worstBigFar, bigFarNoise));
            check(name + ": the pillar in front is inside the field on screen", frontPx > 200, String.format(Locale.ROOT, "%.0f px", frontPx));
            check(name + ": the pillar in front is untouched", worstFront < (pack ? frontNoise + 3.0 : 2.0),
                    String.format(Locale.ROOT, "mean diff %.2f (noise %.2f)", worstFront, frontNoise));
            for (NativeImage img : f)
                if (img != null)
                    img.close();
            try {
                Files.deleteIfExists(screenshots().resolve(file + "-off2.png"));
                Files.deleteIfExists(screenshots().resolve(file + "-on2.png"));
            } catch (IOException ignored) {
            }
        });
    }

    // ---------------------------------------------------------------- Iris / Sodium run

    /** Packs the Iris run tries, by file name in the run dir's shaderpacks/; missing ones are reported and skipped. */
    private static final String[][] PACKS = {
            { "BSL_v10.1.8.zip", "bsl" },
            { "ComplementaryReimagined_r5.10.zip", "reimagined" },
            { "ComplementaryUnbound_r5.10.zip", "unbound" },
            { "photon_v1.4.zip", "photon" },
            { "Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip", "bliss" },
    };

    /** Screen effects off the way a player turns them off: an Iris pack with the switch off (flags, so no file write). */
    private static void effectsOff(boolean off) {
        HologramScreenFx.devForceIris = off;
        HologramScreenFx.devSwitchOff = off;
    }

    /** Puts the standard 2x black hole back and stands the player 8 blocks in front of it. */
    private static void standardLens() {
        onServer(player -> {
            look(player, 8.5);
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(2.0F).withRenderDistance(64)
                        .withLayers(List.of(HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole", Map.of(), 0.5F))));
            return null;
        });
    }

    /** GL errors raised since the last call (drains the queue). */
    private static int glErrors() {
        int n = 0;
        while (org.lwjgl.opengl.GL11.glGetError() != org.lwjgl.opengl.GL11.GL_NO_ERROR && n < 100)
            n++;
        return n;
    }

    /** Mean channel spread of a frame: a black or one-colour frame (broken pipeline) is near 0. */
    private static double spread(NativeImage img) {
        double sum = 0, sumSq = 0;
        long n = 0;
        for (int y = 0; y < img.getHeight(); y += 7)
            for (int x = 0; x < img.getWidth(); x += 7) {
                int p = img.getPixelRGBA(x, y);
                double v = ((p & 0xFF) + (p >> 8 & 0xFF) + (p >> 16 & 0xFF)) / 3.0;
                sum += v;
                sumSq += v * v;
                n++;
            }
        double mean = sum / n;
        return Math.sqrt(Math.max(0, sumSq / n - mean * mean));
    }

    /**
     * Run with Iris + Sodium (or Sodium alone) in {@code run-hologram-lens-iris/mods}. Without a pack the lens and the
     * hand case pass as in the plain check. Then for every pack in {@link #PACKS} found in {@code shaderpacks/}: Iris
     * detects it, the lens is drawn on the pack's finished picture (depth copy ok, no GL error from the pass, ring/bend
     * inside, nothing far away or in front changed beyond the pack's own frame-to-frame noise), the first-person hand
     * over the lens is left alone, and the switch turns it off. Under the last pack the editor notice shows only with
     * the switch off. Finally shaders go off and the lens draws as before.
     */
    private static void irisScenario() {
        setup();
        boolean iris = net.neoforged.fml.ModList.get().isLoaded("iris");
        boolean sodium = net.neoforged.fml.ModList.get().isLoaded("sodium");
        add(2, () -> log("info mods: iris=" + iris + " sodium=" + sodium));
        if (iris)
            add(2, () -> IrisCtl.disable());
        // Long wait: the walls' chunk sections must all be built, or the baseline misses a column and later diffs
        // count it as a change far from the lens (seen on the first Iris run).
        add(200, () -> {
            glErrors();
            check("shaders off at start", !dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive(), "active");
            off = grab("iris-0-baseline.png");
        });
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.STONE.defaultBlockState(), player);
            hologramId = spec == null ? "" : spec.id();
            if (spec != null)
                Holograms.save(player.serverLevel(), spec.withScale(2.0F).withLayers(List.of(
                        HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole", Map.of(), 0.5F))));
            return null;
        }));
        add(60, () -> {
            check("no shader pack: the lens is drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn()
                    + " reason=" + HologramScreenFx.disabledReason());
            check("no shader pack: depth copy works", HologramScreenFx.devDepthOk(), "");
            check("no shader pack: no GL error from the pass", HologramScreenFx.devLastDrawErrors() == 0,
                    HologramScreenFx.devLastDrawErrors() + " errors");
            copyRectCheck("no shader pack");
            lens = HologramScreenFx.devLastNearest();
            on = grab("iris-1-no-pack-lens.png");
            compareLens("no shader pack: ", null);
        });
        handCase("no-pack");
        if (iris) {
            Path packs = Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
            int n = 2;
            String lastTag = null;
            for (String[] entry : PACKS) {
                String pack = entry[0], tag = entry[1];
                if (!Files.exists(packs.resolve(pack))) {
                    add(1, () -> log("info MISSING pack " + pack + " (not in shaderpacks/), skipped"));
                    continue;
                }
                lastTag = tag;
                packRun(pack, tag, n);
                n += 2;
            }
            if (lastTag != null) {
                // Editor notice under a real pack: hidden with the switch on, shown (wrapped) with it off.
                add(10, () -> {
                    standardLens();
                    Minecraft.getInstance().options.hideGui = false;
                    command("foxstweaks hologram edit " + hologramId);
                });
                add(40, () -> {
                    HologramCreatorScreen c = creator();
                    check("editor opens under a shader pack", c != null, String.valueOf(Minecraft.getInstance().screen));
                    if (c == null)
                        return;
                    c.devSelectLayer(0);
                    HologramCreatorScreen.devDrawer(true);
                });
                add(10, () -> {
                    HologramCreatorScreen c = creator();
                    String note = c == null ? null : c.devScreenFxNote();
                    check("editor under a real pack, switch on: no notice", c != null && note == null, String.valueOf(note));
                    shot("iris-80-editor-switch-on.png");
                    HologramScreenFx.devSwitchOff = true;
                });
                add(10, () -> {
                    HologramCreatorScreen c = creator();
                    String note = c == null ? null : c.devScreenFxNote();
                    check("editor under a real pack, switch off: the Iris notice", note != null && note.contains("Iris"), String.valueOf(note));
                    List<HologramCreatorScreen.TextFit> cut = c == null ? List.of() : c.devFits().stream()
                            .filter(f -> !f.fits() && f.what().contains("screen effect notice")).toList();
                    check("the notice is wrapped, not cut", cut.isEmpty() && note != null && note.endsWith("Packs)."), cut + " / " + note);
                    shot("iris-81-editor-notice.png");
                    if (c != null)
                        c.devOpenAdd(true);
                });
                // The Creator under the real pack: Add cards, the grouped screen-effect picker (scroll, search) and every new
                // kind's inspector at GUI 2/3/4 (renders, fits, no overlap, no exception, no GL error).
                add(2, () -> {
                    HologramScreenFx.devSwitchOff = false;
                    glErrors();
                });
                uiSlow = true; // evaluated while the steps are scheduled
                for (int gui : new int[] { 2, 3, 4 })
                    uiAt(gui);
                uiSlow = false;
                add(2, () -> {
                    HologramEditorPrefs.setGuiScale(2);
                    HologramEditorScale.apply();
                    HologramScreenFx.devSwitchOff = true;
                    HologramCreatorScreen c = creator();
                    if (c != null)
                        c.devOpenAdd(true);
                    check("Creator UI under the pack: no GL error", glErrors() == 0, "GL error queued");
                });
                add(6, () -> {
                    shot("iris-82-add-cards-notice.png");
                    HologramScreenFx.devSwitchOff = false;
                    Minecraft.getInstance().setScreen(null);
                    Minecraft.getInstance().options.hideGui = true;
                    glErrors();
                    IrisCtl.disable();
                });
                // Fresh baseline: the first one can miss a chunk column that was built later (seen on rig).
                add(80, () -> effectsOff(true));
                add(6, () -> {
                    if (off != null)
                        off.close();
                    off = grab("iris-89-off-again-baseline.png");
                    effectsOff(false);
                });
                add(6, () -> {
                    check("shaders off again: detection false", !dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive(), "true");
                    check("shaders off again: the lens draws", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
                    check("shaders off again: no GL error from the pass", HologramScreenFx.devLastDrawErrors() == 0,
                            HologramScreenFx.devLastDrawErrors() + " errors");
                    NativeImage img = grab("iris-90-off-again-lens.png");
                    lens = HologramScreenFx.devLastNearest();
                    if (on != null)
                        on.close();
                    on = img;
                    compareLens("shaders off again: ", null);
                });
            }
        }
        finish();
    }

    /** One shader pack: switch, wait for it to compile, then the lens with/without (plus pack noise) and the hand. */
    private static void packRun(String pack, String tag, int n) {
        NativeImage[] frames = new NativeImage[2];
        add(2, () -> {
            glErrors();
            standardLens();
            IrisCtl.usePack(pack);
        });
        add(260, () -> {
            boolean active = dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
            log("info " + pack + ": IrisState.shadersActive() = " + active + ", Iris pack = " + IrisCtl.packName());
            check(tag + ": Iris detection returns true", active, "false");
            check(tag + ": switch on (default) -> no disabled reason", HologramScreenFx.disabledReason() == null,
                    String.valueOf(HologramScreenFx.disabledReason()));
            HologramScreenFx.devSwitchOff = true;
        });
        add(10, () -> {
            check(tag + ": switch off -> nothing drawn", HologramScreenFx.devLastDrawn() == 0, "drawn=" + HologramScreenFx.devLastDrawn());
            String reason = HologramScreenFx.disabledReason();
            check(tag + ": switch off -> reason names Iris", reason != null && reason.contains("Iris"), String.valueOf(reason));
            frames[0] = grab("iris-" + n + "-" + tag + "-off.png");
        });
        add(6, () -> {
            frames[1] = grab("iris-" + n + "-" + tag + "-off2.png");
            HologramScreenFx.devSwitchOff = false;
        });
        add(6, () -> {
            check(tag + ": the lens is drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
            check(tag + ": depth copy works", HologramScreenFx.devDepthOk(), "depth blit failed (effects ignore occlusion)");
            check(tag + ": no GL error from the pass", HologramScreenFx.devLastDrawErrors() == 0,
                    HologramScreenFx.devLastDrawErrors() + " errors");
            int gl = glErrors();
            log("info " + tag + ": GL errors queued since the pack loaded (any source): " + gl);
            copyRectCheck(tag);
            lens = HologramScreenFx.devLastNearest();
            NativeImage img = grab("iris-" + n + "-" + tag + "-lens.png");
            double s = spread(img);
            log(String.format(Locale.ROOT, "info %s frame spread %.1f", tag, s));
            check(tag + ": the frame is a normal picture (not black/flat)", s > 20.0, String.valueOf(s));
            // The no-pack baseline stays in `off` for the "shaders off again" step at the end.
            NativeImage keepOff = off, keepOn = on;
            off = frames[1];
            on = img;
            compareLens(tag + ": ", frames[0]);
            off = keepOff;
            on = keepOn;
            img.close();
            frames[0].close();
            frames[1].close();
        });
        handCase(tag);
    }

    /** The copy covers the effect (field x 2 around it) and is smaller than the screen for a small lens. */
    private static void copyRectCheck(String tag) {
        int[] r = HologramScreenFx.devLastCopy();
        float[] l = HologramScreenFx.devLastNearest();
        var t = Minecraft.getInstance().getMainRenderTarget();
        int px = HologramScreenFx.devLastCopyPixels();
        log(String.format(Locale.ROOT, "info %s copy rect %d,%d - %d,%d (%d px of %d)", tag, r[0], r[1], r[2], r[3], px, t.width * t.height));
        boolean covers = r[0] <= Math.max(0, l[0] - l[3]) && r[1] <= Math.max(0, l[1] - l[3])
                && r[2] >= Math.min(t.width, l[0] + l[3]) && r[3] >= Math.min(t.height, l[1] + l[3]);
        check(tag + ": copied rectangle covers the effect", covers, java.util.Arrays.toString(r) + " lens " + java.util.Arrays.toString(l));
        check(tag + ": only part of the screen is copied", px > 0 && px < t.width * t.height, px + " px");
    }

    /**
     * First-person hand over a big lens. Frames: no hand (GUI hidden), hand without the effect (twice, for the pack's
     * own noise), hand with the effect. Hand pixels = where the GUI-hidden frame differs from the hand frame, minus
     * the HUD rows and the crosshair. They must not change with the effect on; the wall around them must.
     */
    private static void handCase(String tag) {
        NativeImage[] f = new NativeImage[3];
        add(2, () -> onServer(player -> {
            // Turned left and up, so the lens sits low and right on screen, over the held block.
            look(player, 6.5);
            player.teleportTo(player.serverLevel(), 0.5, -60.0, 6.5, 168.0F, player.getXRot() - 10.0F);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_BLOCK));
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(1.0F).withLayers(List.of(HologramLayer.screenFx(
                        HologramLayer.Kind.LENS, "hole", Map.of(HologramLens.FIELD, "4", HologramLens.CORE, "0.4"), 0.5F))));
            effectsOff(true);
            return null;
        }));
        // 80 ticks: the held item's name above the hotbar must have faded out, or its fade counts as a change.
        add(80, () -> {
            f[0] = grab("hand-" + tag + "-nohand.png");
            Minecraft.getInstance().options.hideGui = false;
        });
        add(6, () -> f[1] = grab("hand-" + tag + "-off.png"));
        add(6, () -> {
            f[2] = grab("hand-" + tag + "-off2.png");
            effectsOff(false);
        });
        add(6, () -> {
        });
        waitFor(() -> HologramScreenFx.devLastDrawn() == 1, 40, () -> {
            check(tag + " hand: lens drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
            float[] l = HologramScreenFx.devLastNearest();
            NativeImage img = grab("hand-" + tag + "-lens.png");
            int w = img.getWidth(), h = img.getHeight();
            NativeImage noHand = f[0], handOff = f[2], handOff1 = f[1];
            Mask hud = (x, y) -> y < h * 0.85 && Math.hypot(x - w / 2.0, y - h / 2.0) > 40;
            // Gold-coloured in both hand frames too: frame-to-frame pack noise on the wall is not the hand.
            Mask hand = (x, y) -> hud.in(x, y) && dist(l, x, y) < l[3] * 0.9 && maxDiff(noHand, handOff, x, y) > 40
                    && maxDiff(noHand, handOff1, x, y) > 40 && gold(handOff, x, y) && gold(handOff1, x, y);
            Mask wall = (x, y) -> hud.in(x, y) && dist(l, x, y) > l[2] * 1.7 && dist(l, x, y) < l[3] * 0.6
                    && maxDiff(noHand, handOff, x, y) <= 40;
            double[] noise = diff(handOff1, handOff, hand);
            double[] handD = diff(handOff, img, hand);
            double[] wallD = diff(handOff, img, wall);
            log(String.format(Locale.ROOT, "info %s hand: lens at %.0f,%.0f field %.0f px; hand px in field %.0f, hand diff %.2f (noise %.2f), wall diff %.2f over %.0f px",
                    tag, l[0], l[1], l[3], handD[1], handD[0], noise[0], wallD[0], wallD[1]));
            check(tag + " hand: the hand overlaps the lens field on screen", handD[1] > 300, String.format(Locale.ROOT, "%.0f px", handD[1]));
            check(tag + " hand: the wall around it is bent", wallD[0] > 5.0, String.format(Locale.ROOT, "mean diff %.2f", wallD[0]));
            check(tag + " hand: the hand is not bent or darkened", handD[0] < noise[0] + 3.0,
                    String.format(Locale.ROOT, "mean diff %.2f, noise %.2f", handD[0], noise[0]));
            img.close();
            for (NativeImage i : f)
                if (i != null)
                    i.close();
            Minecraft.getInstance().options.hideGui = true;
            onServer(player -> {
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                return null;
            });
            standardLens();
        });
        add(20, () -> {
        });
    }

    private static boolean gold(NativeImage img, int x, int y) {
        int p = img.getPixelRGBA(x, y);
        int r = p & 0xFF, g = p >> 8 & 0xFF, b = p >> 16 & 0xFF;
        return r > 110 && g > 70 && b < r * 0.75;
    }

    private static int maxDiff(NativeImage a, NativeImage b, int x, int y) {
        int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
        return Math.max(Math.abs((p & 0xFF) - (q & 0xFF)), Math.max(Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF)),
                Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF))));
    }

    /** Nested so Iris classes load only when Iris is there. */
    private static final class IrisCtl {
        static void usePack(String name) {
            try {
                var cfg = net.irisshaders.iris.Iris.getIrisConfig();
                cfg.setShaderPackName(name);
                cfg.setShadersEnabled(true);
                cfg.save();
                net.irisshaders.iris.Iris.reload();
            } catch (Throwable t) {
                check("switch to " + name, false, t.toString());
            }
        }

        static void disable() {
            try {
                net.irisshaders.iris.api.v0.IrisApi.getInstance().getConfig().setShadersEnabledAndApply(false);
            } catch (Throwable t) {
                check("switch shaders off", false, t.toString());
            }
        }

        static String packName() {
            try {
                return net.irisshaders.iris.Iris.getCurrentPackName();
            } catch (Throwable t) {
                return "? " + t;
            }
        }
    }

    private static final Map<String, Integer> STATE = new HashMap<>();

    private static void kindShot(HologramLayer.Kind kind, String style, String file) {
        add(2, () -> onServer(player -> {
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withLayers(List.of(HologramLayer.screenFx(kind, style, Map.of(), 0.5F))));
            return null;
        }));
        add(30, () -> {
            check(kind + " drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
            float[] l = HologramScreenFx.devLastNearest();
            NativeImage img = grab(file);
            double[] inside = diff(off, img, (x, y) -> dist(l, x, y) < l[3] * 0.8);
            double[] far = diff(off, img, (x, y) -> dist(l, x, y) > l[3] * 1.25);
            check(kind + " bends the wall inside its field", inside[0] > 4.0, String.format(Locale.ROOT, "mean diff %.2f", inside[0]));
            check(kind + " leaves the frame alone outside its field", far[0] < 1.0, String.format(Locale.ROOT, "mean diff %.2f", far[0]));
            img.close();
        });
    }

    private static void scaleShot(int scale) {
        add(2, () -> onServer(player -> {
            // Aim at the lens: the part sits at 0.5 and the effect at its local 0.5, both scaled by the root.
            look(player, 40.5, POS.getY() + scale);
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(scale).withRenderDistance(128).withLayers(List.of(
                        HologramLayer.screenFx(HologramLayer.Kind.LENS, "hole",
                                Map.of(HologramLens.FIELD, "0.4", HologramLens.CORE, "0.1"), 0.5F))));
            return null;
        }));
        add(20, () -> effectsOff(true));
        NativeImage[] base = new NativeImage[1];
        add(4, () -> {
            base[0] = grab("lens-scale-" + scale + "x-off.png");
            effectsOff(false);
        });
        add(6, () -> {
            check(scale + "x lens drawn", HologramScreenFx.devLastDrawn() == 1, "drawn=" + HologramScreenFx.devLastDrawn());
            SCALED.put(scale, HologramScreenFx.devLastNearest());
            NativeImage img = grab("lens-scale-" + scale + "x.png");
            CHANGED.put(scale, changedPixels(base[0], img, 12));
            img.close();
            base[0].close();
        });
    }

    /** Wait multiplier: under a shader pack the frame rate drops, and GUI state only updates when a frame renders. */
    private static boolean uiSlow;

    private static int uw(int ticks) {
        return uiSlow ? ticks * 6 : ticks;
    }

    private static void uiAt(int gui) {
        add(uw(2), () -> {
            HologramEditorPrefs.setGuiScale(gui);
            HologramEditorScale.apply();
            HologramCreatorScreen c = creator();
            if (c != null) {
                c.devOpenAdd(false);
                c.devSelectLayer(0);
                c.devRecordChipFits();
            }
        });
        add(uw(6), () -> {
            HologramCreatorScreen c = creator();
            if (c == null) {
                check("GUI " + gui + ": Creator open", false, String.valueOf(Minecraft.getInstance().screen));
                return;
            }
            shot("lens-ui-gui" + gui + ".png");
            List<HologramCreatorScreen.TextFit> bad = c.devFits().stream().filter(f -> !f.fits()).toList();
            List<HologramCreatorScreen.TextFit> ours = bad.stream().filter(f -> f.what().contains("screen effect")
                    || f.what().contains("Black hole") || f.what().contains("White hole") || f.what().contains("Glass")).toList();
            if (!bad.isEmpty())
                log("info GUI " + gui + " other cut labels: " + bad.stream().map(HologramCreatorScreen.TextFit::what).distinct().toList());
            check("GUI " + gui + ": lens inspector text fits", ours.isEmpty(), ours.toString());
            List<Object[]> rects = c.devHitRects("Style: ", "Core radius", "Radius of the bending", "How hard",
                    "Brightness of the bright ring", "Colour: #", "Twists", "Animation speed", "Throbs");
            check("GUI " + gui + ": inspector controls drawn", rects.size() >= 8, rects.size() + " controls");
            check("GUI " + gui + ": inspector controls do not overlap", overlaps(rects, c.width, c.height).isEmpty(),
                    overlaps(rects, c.width, c.height));
            c.devOpenAdd(true);
            c.devRecordChipFits();
        });
        add(uw(4), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            shot("lens-ui-add-gui" + gui + ".png");
            List<Object[]> rects = c.devHitRects("Add: ", "Start: ", "Screen effects: ");
            check("GUI " + gui + ": the Screen effects and Light tiles next to the 9 cards", rects.size() == 11, rects.size() + " cards");
            check("GUI " + gui + ": add cards do not overlap and stay on screen", overlaps(rects, c.width, c.height).isEmpty(),
                    overlaps(rects, c.width, c.height));
            List<HologramCreatorScreen.TextFit> bad = c.devFits().stream().filter(f -> !f.fits() && f.what().contains("screen effect")).toList();
            check("GUI " + gui + ": screen-effect tile text fits", bad.isEmpty(), bad.toString());
            c.devOpenFxPicker(true);
        });
        // The grouped picker: every screen effect, search, scrolling, picking.
        add(uw(4), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            c.devFxHover(HologramLayer.Kind.SLINGRING, 1);
        });
        add(uw(4), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            shot("fx-picker-gui" + gui + ".png");
            c.devFxHover(null, 0);
            check("GUI " + gui + ": picker is open", c.devFxPickerOpen(), "");
            List<HologramLayer.Kind> first = c.devFxDrawn();
            int[] sc = c.devFxScroll();
            log("info GUI " + gui + " picker: drawn " + first.size() + ", content " + sc[0] + " px, view " + sc[1] + " px");
            c.devFxScrollTo(sc[0]);
        });
        add(uw(3), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            shot("fx-picker-end-gui" + gui + ".png");
            List<HologramLayer.Kind> last = c.devFxDrawn();
            java.util.Set<HologramLayer.Kind> seen = new java.util.HashSet<>(last);
            c.devFxScrollTo(0);
            check("GUI " + gui + ": scrolled to the end draws the last entries", !last.isEmpty()
                    && last.contains(HologramLayer.Kind.SPARKS), last.toString());
            List<Object[]> rects = c.devHitRects("Add: ");
            // Scrolled to the end: the entries above the viewport are clipped (off-screen by design), the rest must not overlap.
            String ov = overlaps(rects, c.width, c.height).replaceAll("off-screen [^;]*; ", "");
            check("GUI " + gui + ": picker entries do not overlap", ov.isEmpty(), ov);
            List<HologramCreatorScreen.TextFit> bad = c.devFits().stream().filter(f -> !f.fits() && f.what().contains("screen effect")).toList();
            check("GUI " + gui + ": picker text fits", bad.isEmpty(), bad.toString());
            c.devFxSearch("rain");
        });
        add(uw(3), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            shot("fx-picker-search-gui" + gui + ".png");
            check("GUI " + gui + ": search 'rain' finds only Rain on glass", c.devFxDrawn().equals(List.of(HologramLayer.Kind.RAIN)),
                    c.devFxDrawn().toString());
            c.devFxSearch("");
        });
        add(uw(3), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            // All 18 screen effects drawn across the scroll range, in 4 groups.
            java.util.Set<HologramLayer.Kind> all = new java.util.HashSet<>(c.devFxDrawn());
            check("GUI " + gui + ": unfiltered picker draws entries", all.size() >= 4, all.toString());
            c.devFxScrollTo(1 << 20);
        });
        add(uw(3), () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            c.devOpenFxPicker(false);
            c.devOpenAdd(false);
        });
        // Inspector of each new kind: added through the editor, checked, removed again (the part limit is 16).
        for (HologramLayer.Kind kind : NEW_KINDS) {
            add(uw(2), () -> {
                HologramCreatorScreen c = creator();
                if (c == null)
                    return;
                c.editor().devAddLayer(kind, HologramLens.styles(kind).getFirst());
                c.devSelectLayer(c.editor().current().layers().size() - 1);
                c.devRecordChipFits();
            });
            add(uw(4), () -> {
                HologramCreatorScreen c = creator();
                if (c == null)
                    return;
                String k = kind.name().toLowerCase(Locale.ROOT);
                shot("fx8-ui-" + k + "-gui" + gui + ".png");
                List<HologramCreatorScreen.TextFit> bad = c.devFits().stream().filter(f -> !f.fits()
                        && (f.what().contains("screen effect") || f.what().contains("Style") || f.what().contains("chip"))).toList();
                List<Object[]> rects = c.devHitRects("Style: ", "Radius of the effect", "How ", "Number of", "Burst: ", "Samples",
                        "Size of", "Colour steps", "Pixels across", "Pixel size", "Colour: #", "Mono only", "Turns the",
                        "Animation speed", "Throbs", "How hard the air", "Strength of the water", "Wavelengths", "Caustic", "Film grain",
                        "Drops across", "Hexagons", "Seconds between", "Brightness of the moving", "How much bright", "Highlights",
                        "Brightness of the hex", "Brightness of the ", "Thickness of the ", "Swirl ", "Star density",
                        "Brightness and pull", "Tilts the ", "Rotates the ", "Volumetric ", "4D perspective",
                        "Shape: ", "Portal: spark",
                        "Storm only", "VHS only", "Forge only", "Colour of the water", "Tint of the night",
                        "Colour of the flash");
                check("GUI " + gui + " " + k + ": inspector text fits", bad.isEmpty(), bad.toString());
                check("GUI " + gui + " " + k + ": inspector controls drawn", rects.size() >= HologramLens.styles(kind).size() + (kind == HologramLayer.Kind.VHS ? 4 : 5),
                        rects.size() + " controls");
                check("GUI " + gui + " " + k + ": inspector controls do not overlap", overlaps(rects, c.width, c.height).isEmpty(),
                        overlaps(rects, c.width, c.height));
                c.editor().devRemoveLayer(c.editor().current().layers().size() - 1);
                c.devSelectLayer(0);
            });
        }
    }

    /** Mirror of the shader's hash12. */
    private static double hash12(double px, double py) {
        double a = fract(px * 0.1031), b = fract(py * 0.1031), c = fract(px * 0.1031);
        double d = a * (b + 33.33) + b * (c + 33.33) + c * (a + 33.33);
        a += d;
        b += d;
        c += d;
        return fract((a + b) * c);
    }

    private static double fract(double v) {
        return v - Math.floor(v);
    }

    /** Clock value 0.07 after the first strike of the default Gap (6): see the lightning branch of the shader. */
    /** Fixed clock for the kinds whose look depends on the phase: lightning just after a strike, zoom "impact" just after its punch (it decays within 2 s, k = exp(-5 fract(t/2))). NaN = real time. */
    private static double clockPin(HologramLayer.Kind kind, String style) {
        if (kind == HologramLayer.Kind.LIGHTNING)
            return lightningPin();
        if (kind == HologramLayer.Kind.ZOOM && style.equals("impact"))
            return 40.05;
        return Double.NaN;
    }

    private static double lightningPin() {
        double period = 6.0;
        return period * (0.15 + 0.55 * hash12(0.0, 3.1)) + 0.07;
    }

    private static final HologramLayer.Kind[] NEW_KINDS = { HologramLayer.Kind.VORTEX, HologramLayer.Kind.CHROMA,
            HologramLayer.Kind.GLITCH, HologramLayer.Kind.ZOOM, HologramLayer.Kind.FROST, HologramLayer.Kind.TINT,
            HologramLayer.Kind.KALEIDO, HologramLayer.Kind.PIXELATE, HologramLayer.Kind.SHIMMER,
            HologramLayer.Kind.CAUSTICS, HologramLayer.Kind.SCANNER, HologramLayer.Kind.RAIN, HologramLayer.Kind.SHIELD,
            HologramLayer.Kind.LIGHTNING, HologramLayer.Kind.VHS, HologramLayer.Kind.GODRAYS, HologramLayer.Kind.SONAR,
            HologramLayer.Kind.FLARE, HologramLayer.Kind.MIST, HologramLayer.Kind.AURORA, HologramLayer.Kind.STARFIELD,
            HologramLayer.Kind.BUBBLE, HologramLayer.Kind.RIFT, HologramLayer.Kind.AETHER,
            HologramLayer.Kind.ARC, HologramLayer.Kind.ENCHANT, HologramLayer.Kind.ORRERY, HologramLayer.Kind.ORB,
            HologramLayer.Kind.HELIX, HologramLayer.Kind.HYPERCUBE, HologramLayer.Kind.SLINGRING, HologramLayer.Kind.SPARKS };

    // ---------------------------------------------------------------- data asserts

    private static void dataChecks() {
        // The picker lists every screen effect exactly once, in 4 groups.
        List<HologramLayer.Kind> listed = HologramCreatorScreen.devFxKinds();
        long every = java.util.Arrays.stream(HologramLayer.Kind.values()).filter(HologramLayer.Kind::screenEffect).count();
        check("picker lists every screen effect once (" + every + ")", listed.size() == every
                && new java.util.HashSet<>(listed).size() == every && listed.stream().allMatch(HologramLayer.Kind::screenEffect), listed.toString());
        check("picker has 4 groups", HologramCreatorScreen.devFxGroups() == 4, String.valueOf(HologramCreatorScreen.devFxGroups()));
        // 32x limit everywhere, one constant.
        check("MAX_SCALE is 32", HologramSpec.MAX_SCALE == 32.0F, String.valueOf(HologramSpec.MAX_SCALE));
        HologramLayer big = HologramLayer.block("minecraft:stone", Map.of(), 0.0F).withScale(40.0F);
        check("part size clamps to 32", big.scale() == 32.0F, String.valueOf(big.scale()));
        check("part size 0.01 clamps to 0.05", big.withScale(0.01F).scale() == 0.05F, String.valueOf(big.withScale(0.01F).scale()));
        HologramGroup grp = HologramGroup.create("g1", "G").withScale(40.0F);
        check("group size clamps to 32", grp.scale() == 32.0F, String.valueOf(grp.scale()));
        HologramSpec base = HologramSpec.create("lens-data", POS, "minecraft:stone", null, "dev");
        check("root size clamps to 32", base.withScale(99.0F).scale() == 32.0F, String.valueOf(base.withScale(99.0F).scale()));
        check("root size 12 is kept (was capped at 8)", base.withScale(12.0F).scale() == 12.0F, String.valueOf(base.withScale(12.0F).scale()));
        HologramSpec s32 = base.withScale(32.0F).withGroups(List.of(HologramGroup.create("g1", "G").withScale(32.0F)))
                .withLayers(List.of(big.withGroupId("g1")));
        HologramSpec back = HologramSpec.fromTag(s32.toTag());
        check("32x root, group and part survive NBT", back.scale() == 32.0F && back.groups().get(0).scale() == 32.0F
                && back.layers().get(0).scale() == 32.0F, String.valueOf(back));
        HologramTimeline tl = new HologramTimeline(2.0F, HologramTimeline.Mode.LOOP, HologramEffect.Trigger.ALWAYS,
                List.of(new HologramTimeline.Track(HologramTimeline.TargetKind.ROOT, "", HologramTimeline.Prop.SCALE, 0,
                        List.of(HologramTimeline.Key.linear(0, 1), HologramTimeline.Key.linear(1, 40)))));
        float lastKey = tl.tracks().get(0).keys().get(1).value();
        check("timeline size key clamps to 32", lastKey == 32.0F, String.valueOf(lastKey));
        check("timeline cull grows with the largest key", HologramTimelineEval.maxKeyedScale(tl) == 32.0F,
                String.valueOf(HologramTimelineEval.maxKeyedScale(tl)));

        // The size slider: fine below 1x, coarse above 8x, both ends reachable.
        float min = HologramSpec.MIN_LAYER_SCALE;
        check("slider start is the minimum", HologramCreatorScreen.sizeFromT(0.0, min) == min, String.valueOf(HologramCreatorScreen.sizeFromT(0.0, min)));
        check("slider end is 32", HologramCreatorScreen.sizeFromT(1.0, min) == 32.0F, String.valueOf(HologramCreatorScreen.sizeFromT(1.0, min)));
        check("slider 35 % is 1x, 70 % is 8x", HologramCreatorScreen.sizeFromT(HologramCreatorScreen.SIZE_T1, min) == 1.0F
                && HologramCreatorScreen.sizeFromT(HologramCreatorScreen.SIZE_T8, min) == 8.0F,
                HologramCreatorScreen.sizeFromT(HologramCreatorScreen.SIZE_T1, min) + " / " + HologramCreatorScreen.sizeFromT(HologramCreatorScreen.SIZE_T8, min));
        boolean mono = true;
        float prev = -1.0F;
        for (int i = 0; i <= 200; i++) {
            float v = HologramCreatorScreen.sizeFromT(i / 200.0, min);
            if (v < prev)
                mono = false;
            prev = v;
        }
        check("slider is monotonic", mono, "");
        float t2 = HologramCreatorScreen.sizeToT(2.0F, min), t16 = HologramCreatorScreen.sizeToT(16.0F, min);
        check("slider position round-trips (2x, 16x)", HologramCreatorScreen.sizeFromT(t2, min) == 2.0F
                && Math.abs(HologramCreatorScreen.sizeFromT(t16, min) - 16.0F) <= 0.5F, t2 + " " + t16);
        check("wheel reaches 32 and stops", HologramCreatorScreen.sizeWheel(31.5F, 1.0, min) == 32.0F
                && HologramCreatorScreen.sizeWheel(32.0F, 1.0, min) == 32.0F, String.valueOf(HologramCreatorScreen.sizeWheel(31.5F, 1.0, min)));
        check("wheel steps 0.05 below 1x and 1 above 8x", Math.abs(HologramCreatorScreen.sizeWheel(0.5F, 1.0, min) - 0.55F) < 1e-4
                && HologramCreatorScreen.sizeWheel(10.0F, 1.0, min) == 11.0F,
                HologramCreatorScreen.sizeWheel(0.5F, 1.0, min) + " " + HologramCreatorScreen.sizeWheel(10.0F, 1.0, min));

        // Range: nearest point of the size-grown box, growth with size, caps.
        check("range: 1x, growth off = own range", HologramRange.allowed(48, 1.0F, 256, 0.0F) == 48.0, "");
        check("range: 1x, growth 1 = own range", HologramRange.allowed(48, 1.0F, 256, 1.0F) == 48.0, "");
        check("range: 32x, growth off = own range", HologramRange.allowed(48, 32.0F, 256, 0.0F) == 48.0, "");
        check("range: 4x, growth 1 = 4 x range", HologramRange.allowed(48, 4.0F, 256, 1.0F) == 192.0,
                String.valueOf(HologramRange.allowed(48, 4.0F, 256, 1.0F)));
        check("range: 4x, growth 0.5 = 2.5 x range", HologramRange.allowed(48, 4.0F, 256, 0.5F) == 120.0,
                String.valueOf(HologramRange.allowed(48, 4.0F, 256, 0.5F)));
        check("range: growth stops at the client cap", HologramRange.allowed(48, 32.0F, 256, 1.0F) == 256.0, "");
        check("range: own range above the client cap is capped", HologramRange.allowed(600, 1.0F, 256, 0.0F) == 256.0, "");
        AABB unit = new AABB(0, 0, 0, 1, 1, 1);
        net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(5.0, 0.5, 0.5);
        check("range: at 1x distance is to the centre, as before", Math.abs(HologramRange.distSq(eye, unit, 1.0F)
                - eye.distanceToSqr(unit.getCenter())) < 1e-9, String.valueOf(HologramRange.distSq(eye, unit, 1.0F)));
        AABB giant = new AABB(-16, 0, -16, 16, 32, 16);
        net.minecraft.world.phys.Vec3 inside = new net.minecraft.world.phys.Vec3(14.0, 1.6, 14.0);
        check("range: inside a 32x box far from its centre = 0", HologramRange.distSq(inside, giant, 32.0F) == 0.0,
                "centre " + Math.sqrt(inside.distanceToSqr(giant.getCenter())));
        double out = Math.sqrt(HologramRange.distSq(new net.minecraft.world.phys.Vec3(0.0, 16.0, 19.0), giant, 32.0F));
        check("range: 3 blocks outside a 32x box = 3.5 (box kept to 31/32)", Math.abs(out - 3.5) < 1e-6, String.valueOf(out));
        check("range: per-hologram range now reaches 1024", base.withRenderDistance(5000).renderDistance() == 1024
                && base.withRenderDistance(700).renderDistance() == 700, String.valueOf(base.withRenderDistance(5000).renderDistance()));
        HologramSpec sized = base.withScale(2.0F).withGroups(List.of(HologramGroup.create("g1", "G").withScale(2.0F)))
                .withLayers(List.of(HologramLayer.block("minecraft:stone", Map.of(), 0.0F).withScale(3.0F).withGroupId("g1"),
                        HologramLayer.block("minecraft:stone", Map.of(), 0.0F)));
        check("range: size = root x largest part (group included)", Math.abs(HologramRange.sizeFactor(sized) - 12.0F) < 1e-4,
                String.valueOf(HologramRange.sizeFactor(sized)));

        // Lens layers: round trip, hostile settings, unknown kinds.
        HologramLayer lensLayer = HologramLayer.screenFx(HologramLayer.Kind.LENS, "white",
                Map.of(HologramLens.FIELD, "3", HologramLens.CORE, "0.5", HologramLens.COLOR, "FF00AA", HologramLens.ROT, "-1"), 0.5F);
        HologramSpec withLens = base.withLayers(List.of(lensLayer));
        check("lens spec survives NBT", withLens.equals(HologramSpec.fromTag(withLens.toTag())), String.valueOf(HologramSpec.fromTag(withLens.toTag())));
        HologramLayer hostile = HologramLayer.screenFx(HologramLayer.Kind.LENS, "nope",
                Map.of(HologramLens.FIELD, "999", HologramLens.CORE, "NaN", HologramLens.COLOR, "zzzzzz", HologramLens.STRENGTH, "-5"), 0.0F);
        check("hostile lens settings are clamped", "hole".equals(hostile.id()) && "12".equals(hostile.props().get(HologramLens.FIELD))
                        && !hostile.props().containsKey(HologramLens.CORE) && !hostile.props().containsKey(HologramLens.COLOR)
                        && "0".equals(hostile.props().get(HologramLens.STRENGTH)), hostile.id() + " " + hostile.props());
        ListTag list = new ListTag();
        CompoundTag future = HologramLayer.listToTag(List.of(lensLayer)).getCompound(0).copy();
        future.putString("kind", "WARP");
        list.add(future);
        list.add(HologramLayer.listToTag(List.of(lensLayer)).getCompound(0));
        List<HologramLayer> read = HologramLayer.listFromTag(list);
        check("an unknown layer kind is skipped, the rest loads (how older builds read a lens)", read.size() == 1
                && read.get(0).kind() == HologramLayer.Kind.LENS, String.valueOf(read));
        // The eight kinds added in 1.99: every style survives NBT with its option, a bad style falls back to the first,
        // the option is clamped to the kind's range, and an older build skips them (unknown kind, as above).
        for (HologramLayer.Kind kind : NEW_KINDS) {
            check(kind + " is a screen effect", kind.screenEffect(), "");
            for (String style : HologramLens.styles(kind)) {
                HologramLayer l = HologramLayer.screenFx(kind, style, Map.of(HologramLens.FIELD, "2.5", HologramLens.STRENGTH, "1.5",
                        HologramLens.COUNT, "7", HologramLens.SPEED, "0.5", HologramLens.COLOR, "12AB34"), 0.5F);
                HologramSpec sp = base.withLayers(List.of(l));
                HologramSpec rt = HologramSpec.fromTag(sp.toTag());
                HologramLayer got = rt.layers().isEmpty() ? null : rt.layers().get(0);
                check(kind + " " + style + " survives NBT", sp.equals(rt) && got != null && got.kind() == kind
                        && got.id().equals(style) && HologramLens.get(got, HologramLens.COUNT) == Math.max(7.0F,
                        HologramLens.range(kind, HologramLens.COUNT)[0]), String.valueOf(got));
            }
            HologramLayer bad = HologramLayer.screenFx(kind, "bogus", Map.of(HologramLens.COUNT, "999", HologramLens.FIELD, "-3"), 0.5F);
            float[] cr = HologramLens.range(kind, HologramLens.COUNT);
            check(kind + ": bad style falls back, option clamped to " + cr[0] + ".." + cr[1],
                    bad.id().equals(HologramLens.styles(kind).getFirst()) && HologramLens.get(bad, HologramLens.COUNT) == cr[1]
                            && HologramLens.get(bad, HologramLens.FIELD) == HologramLens.range(HologramLens.FIELD)[0],
                    bad.id() + " " + bad.props());
            CompoundTag t = HologramLayer.listToTag(List.of(HologramLayer.screenFx(kind, HologramLens.styles(kind).getFirst(), Map.of(), 0.5F)))
                    .getCompound(0);
            check(kind + " is saved by name", kind.name().equals(t.getString("kind")), t.getString("kind"));
        }
        HologramSpec old = base.withLayers(List.of(HologramLayer.block("minecraft:stone", Map.of(), 0.0F).withScale(8.0F)));
        check("an old 8x save loads unchanged", old.equals(HologramSpec.fromTag(old.toTag())), "");
        AABB lensBox = withLens.withScale(1.0F).box(null, 0.0F);
        check("the lens reach box is the field ball", lensBox != null && lensBox.getXsize() >= 6.0 && lensBox.getXsize() < 7.0,
                lensBox == null ? "null" : String.valueOf(lensBox.getXsize()));
        // The server path: the saved props are the clamped ones.
        onServer(player -> {
            HologramSpec spec = Holograms.create(player.serverLevel(), POS.offset(12, 0, 12), Blocks.STONE.defaultBlockState(), player);
            if (spec != null) {
                Holograms.save(player.serverLevel(), spec.withLayers(List.of(hostile, lensLayer)));
                HologramSpec stored = Holograms.get(player.serverLevel(), spec.id());
                // The server assigns uids, so compare what the player chose, not the whole record.
                HologramLayer got = stored == null || stored.layers().size() != 2 ? null : stored.layers().get(1);
                check("server save keeps both screen-effect layers as sent", got != null && got.kind() == lensLayer.kind()
                        && got.id().equals(lensLayer.id()) && got.props().equals(lensLayer.props())
                        && stored.layers().get(0).props().equals(hostile.props()), String.valueOf(stored));
                Holograms.remove(player.serverLevel(), spec.id());
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- pixel comparison

    private interface Mask {
        boolean in(int x, int y);
    }

    /** Distance of image pixel (x, row y) from the lens centre; the lens' y counts from the bottom. */
    private static double dist(float[] l, int x, int y, int h) {
        double dx = x + 0.5 - l[0], dy = (h - 1 - y) + 0.5 - l[1];
        return Math.sqrt(dx * dx + dy * dy);
    }

    private static double dist(float[] l, int x, int y) {
        return dist(l, x, y, Minecraft.getInstance().getMainRenderTarget().height);
    }

    /** {mean absolute channel difference, pixels compared} over the pixels in {@code mask}. */
    private static double[] diff(@Nullable NativeImage a, @Nullable NativeImage b, Mask mask) {
        if (a == null || b == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight())
            return new double[] { 999, 0 };
        double sum = 0;
        long n = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (!mask.in(x, y))
                    continue;
                int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                sum += (Math.abs((p & 0xFF) - (q & 0xFF)) + Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF))
                        + Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF))) / 3.0;
                n++;
            }
        }
        return new double[] { n == 0 ? 0 : sum / n, n };
    }

    private static int changedPixels(@Nullable NativeImage a, @Nullable NativeImage b, int threshold) {
        if (a == null || b == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight())
            return -1;
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                int d = Math.max(Math.abs((p & 0xFF) - (q & 0xFF)), Math.max(Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF)),
                        Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF))));
                if (d > threshold)
                    n++;
            }
        return n;
    }

    /** Red concrete, also under a pack's lighting and tonemap (relative, not absolute, channel levels). */
    private static boolean red(NativeImage img, int x, int y) {
        int p = img.getPixelRGBA(x, y);
        int r = p & 0xFF, g = p >> 8 & 0xFF, b = p >> 16 & 0xFF;
        return r > 60 && r > g * 2 && r > b * 2;
    }

    private static void compareLens() {
        compareLens("", null);
    }

    /**
     * Lens frame {@link #on} against the no-effect frame {@link #off}. With {@code noiseRef} (a second no-effect frame,
     * as far before {@code off} as {@code on} is after it) the "unchanged" limits allow for the pack's own
     * frame-to-frame change (TAA jitter, animated sky); without it they are the strict vanilla ones.
     */
    private static void compareLens(String tag, @Nullable NativeImage noiseRef) {
        if (off == null || on == null) {
            check(tag + "both frames grabbed", false, "missing");
            return;
        }
        float core = lens[2], field = lens[3];
        check(tag + "lens projected with a sensible size", field > 40 && core > 5 && core < field, core + " / " + field);
        NativeImage a = off, b = on;
        boolean pack = noiseRef != null;
        Mask farMask = (x, y) -> dist(lens, x, y) > field * 1.25;
        Mask frontMask = (x, y) -> red(a, x, y) && dist(lens, x, y) < field * 0.95;
        double farNoise = pack ? diff(noiseRef, a, farMask)[0] : 0.0;
        double frontNoise = pack ? diff(noiseRef, a, frontMask)[0] : 0.0;
        int bigFarNoise = pack ? bigChanges(noiseRef, a, farMask) : 0;
        double[] ring = diff(a, b, (x, y) -> {
            double r = dist(lens, x, y);
            return r > core * 1.02 && r < core * 1.7 && !red(a, x, y);
        });
        double ringMin = pack ? 15.0 : 25.0;
        check(tag + "photon ring: the wall changes right outside the core", ring[0] > ringMin, String.format(Locale.ROOT, "mean diff %.2f over %.0f px", ring[0], ring[1]));
        double[] bent = diff(a, b, (x, y) -> {
            double r = dist(lens, x, y);
            return r > core * 1.7 && r < field * 0.6 && !red(a, x, y);
        });
        double bentMin = pack ? 5.0 : 8.0;
        check(tag + "the wall is bent inside the field", bent[0] > bentMin, String.format(Locale.ROOT, "mean diff %.2f over %.0f px", bent[0], bent[1]));
        double darkSum = 0;
        int darkN = 0;
        for (int y = 0; y < b.getHeight(); y++)
            for (int x = 0; x < b.getWidth(); x++)
                if (dist(lens, x, y) < core * 0.8 && !red(a, x, y)) {
                    int p = b.getPixelRGBA(x, y);
                    darkSum += ((p & 0xFF) + (p >> 8 & 0xFF) + (p >> 16 & 0xFF)) / 3.0;
                    darkN++;
                }
        double dark = darkN == 0 ? 999 : darkSum / darkN;
        check(tag + "the core is black", darkN > 20 && dark < 12.0, String.format(Locale.ROOT, "mean %.1f over %d px", dark, darkN));
        double[] far = diff(a, b, farMask);
        check(tag + "no change far from the lens", far[0] < (pack ? farNoise + 1.0 : 0.5),
                String.format(Locale.ROOT, "mean diff %.3f over %.0f px (pack noise %.3f)", far[0], far[1], farNoise));
        int bigFar = bigChanges(a, b, farMask);
        check(tag + "no pixel far from the lens changes visibly", bigFar < 100 + bigFarNoise * 3, bigFar + " px (pack noise " + bigFarNoise + ")");
        double[] front = diff(a, b, frontMask);
        check(tag + "the red pillar in front of the lens is inside its field on screen", front[1] > 200, String.format(Locale.ROOT, "%.0f px", front[1]));
        check(tag + "the pillar in front of the lens is untouched", front[0] < (pack ? frontNoise + 3.0 : 2.0),
                String.format(Locale.ROOT, "mean diff %.2f (pack noise %.2f)", front[0], frontNoise));
        if (pack)
            log(String.format(Locale.ROOT, "info %sring %.1f, bent %.1f, core %.1f, far %.3f (noise %.3f), big far px %d (noise %d), pillar %.2f (noise %.2f)",
                    tag, ring[0], bent[0], dark, far[0], farNoise, bigFar, bigFarNoise, front[0], frontNoise));
    }

    /** Pixels in {@code mask} whose red channel moved by more than 16. */
    private static int bigChanges(NativeImage a, NativeImage b, Mask mask) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++)
                if (mask.in(x, y)) {
                    int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                    if (Math.abs((p & 0xFF) - (q & 0xFF)) > 16)
                        n++;
                }
        return n;
    }

    // ---------------------------------------------------------------- screenshots

    private static Path screenshots() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    /** The current frame as an image (kept for pixel checks) and as a file. */
    private static NativeImage grab(String name) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        try {
            Files.createDirectories(screenshots());
            img.writeToFile(screenshots().resolve(name));
        } catch (IOException e) {
            log("info screenshot write failed: " + e);
        }
        return img;
    }

    private static void shot(String name) {
        grab(name).close();
    }

    private static String overlaps(List<Object[]> rects, int sw, int sh) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rects.size(); i++) {
            Object[] a = rects.get(i);
            int ax = (int) a[1], ay = (int) a[2], aw = (int) a[3], ah = (int) a[4];
            if (ax < 0 || ay < 0 || ax + aw > sw || ay + ah > sh)
                sb.append("off-screen ").append(a[0]).append("; ");
            for (int j = i + 1; j < rects.size(); j++) {
                Object[] b = rects.get(j);
                int bx = (int) b[1], by = (int) b[2], bw = (int) b[3], bh = (int) b[4];
                if (ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah)
                    sb.append(short24(a[0])).append(" x ").append(short24(b[0])).append("; ");
            }
        }
        return sb.toString();
    }

    private static String short24(Object o) {
        String s = String.valueOf(o);
        return s.length() > 24 ? s.substring(0, 24) : s;
    }

    // ---------------------------------------------------------------- helpers

    @Nullable
    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    /** Stands the player at (0.5, -60, z) facing north, looking at the lens' middle. */
    private static void look(ServerPlayer player, double z) {
        look(player, z, POS.getY() + 1.5);
    }

    /** Same, looking at height {@code y} above the hologram. */
    private static void look(ServerPlayer player, double z, double y) {
        double dz = z - (POS.getZ() + 0.5);
        float pitch = (float) Math.toDegrees(Math.atan2(-60.0 + 1.62 - y, dz));
        player.teleportTo(player.serverLevel(), 0.5, -60.0, z, 180.0F, pitch);
    }

    @Nullable
    private static HologramSpec serverSpec() {
        return onServer(player -> Holograms.get(player.serverLevel(), hologramId));
    }

    private static void command(String cmd) {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(4), cmd);
            return null;
        });
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    /**
     * Runs {@code then} once {@code cond} holds, polling every 2 ticks for at most {@code maxPolls} polls (then it runs
     * anyway, so a real failure is reported by its own checks). A fixed tick count is not enough under heavy shader packs:
     * the frame rate can drop below the tick rate, so "6 ticks after enabling" may be before the first frame with it.
     */
    private static void waitFor(java.util.function.BooleanSupplier cond, int maxPolls, Runnable then) {
        add(2, new Runnable() {
            int polls;

            @Override
            public void run() {
                if (!cond.getAsBoolean() && polls++ < maxPolls) {
                    int saved = insertAt;
                    insertAt = index;
                    add(2, this);
                    insertAt = saved;
                    return;
                }
                if (polls > 0)
                    log("info waited " + polls * 2 + " ticks for the first frame with the effect");
                then.run();
            }
        });
    }

    /** While >= 0, add() inserts at this index (a retry runs right after the step that asked for it). */
    private static int insertAt = -1;

    private static void add(int waitTicks, Runnable run) {
        if (insertAt >= 0) {
            STEPS.add(insertAt++, new Step(waitTicks, run));
            return;
        }
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String line) {
        LOG.info("HologramLensCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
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
            LOG.error("HologramLensCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-lenscheck";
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

    private HologramLensCheck() {
    }
}
