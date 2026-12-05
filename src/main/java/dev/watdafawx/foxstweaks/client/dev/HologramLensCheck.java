package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.client.HologramScreenFx;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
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
 * flag must turn the effect off (and show the editor notice), and the Creator's Add cards and lens inspector are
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
        scenario();
    }

    // ---------------------------------------------------------------- the scenario

    private static void scenario() {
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

        // ---- data: 32x everywhere, codecs ----
        add(10, HologramLensCheck::dataChecks);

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

        // ---- Iris: forced off ----
        add(2, () -> HologramScreenFx.devForceIris = true);
        add(6, () -> {
            check("forced Iris flag: nothing drawn", HologramScreenFx.devLastDrawn() == 0, "drawn=" + HologramScreenFx.devLastDrawn());
            check("forced Iris flag: a reason is given", HologramScreenFx.disabledReason() != null
                    && HologramScreenFx.disabledReason().contains("Iris"), String.valueOf(HologramScreenFx.disabledReason()));
            NativeImage img = grab("lens-iris-off.png");
            double[] d = diff(off, img, (x, y) -> true);
            check("forced Iris flag: the frame equals the no-lens frame", d[0] < 1.0, String.format(Locale.ROOT, "mean diff %.2f", d[0]));
            img.close();
            HologramScreenFx.devForceIris = false;
        });

        // ---- ripple and haze: the other two kinds bend the wall too ----
        kindShot(HologramLayer.Kind.RIPPLE, "pulse", "lens-ripple.png");
        kindShot(HologramLayer.Kind.HAZE, "heat", "lens-haze.png");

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
            check("inspector shows the Iris notice line", note != null && note.contains("Iris"), String.valueOf(note));
            shot("lens-ui-iris-notice.png");
            HologramScreenFx.devForceIris = false;
            if (c != null)
                c.devOpenAdd(true);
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

        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-lens-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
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
        add(20, () -> HologramScreenFx.devForceIris = true);
        NativeImage[] base = new NativeImage[1];
        add(4, () -> {
            base[0] = grab("lens-scale-" + scale + "x-off.png");
            HologramScreenFx.devForceIris = false;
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

    private static void uiAt(int gui) {
        add(2, () -> {
            HologramEditorPrefs.setGuiScale(gui);
            HologramEditorScale.apply();
            HologramCreatorScreen c = creator();
            if (c != null) {
                c.devOpenAdd(false);
                c.devSelectLayer(0);
                c.devRecordChipFits();
            }
        });
        add(6, () -> {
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
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null)
                return;
            shot("lens-ui-add-gui" + gui + ".png");
            List<Object[]> rects = c.devHitRects("Add: ", "Start: ");
            check("GUI " + gui + ": 3 screen-effect cards next to the 9 cards", rects.size() == 12, rects.size() + " cards");
            check("GUI " + gui + ": add cards do not overlap and stay on screen", overlaps(rects, c.width, c.height).isEmpty(),
                    overlaps(rects, c.width, c.height));
            List<HologramCreatorScreen.TextFit> bad = c.devFits().stream().filter(f -> !f.fits() && f.what().contains("screen effect")).toList();
            check("GUI " + gui + ": screen-effect card titles fit", bad.isEmpty(), bad.toString());
            c.devOpenAdd(false);
        });
    }

    // ---------------------------------------------------------------- data asserts

    private static void dataChecks() {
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

    private static boolean red(NativeImage img, int x, int y) {
        int p = img.getPixelRGBA(x, y);
        int r = p & 0xFF, g = p >> 8 & 0xFF, b = p >> 16 & 0xFF;
        return r > 90 && g < 50 && b < 50;
    }

    private static void compareLens() {
        if (off == null || on == null) {
            check("both frames grabbed", false, "missing");
            return;
        }
        float core = lens[2], field = lens[3];
        check("lens projected with a sensible size", field > 40 && core > 5 && core < field, core + " / " + field);
        NativeImage a = off, b = on;
        double[] ring = diff(a, b, (x, y) -> {
            double r = dist(lens, x, y);
            return r > core * 1.02 && r < core * 1.7 && !red(a, x, y);
        });
        check("photon ring: the wall changes right outside the core", ring[0] > 25.0, String.format(Locale.ROOT, "mean diff %.2f over %.0f px", ring[0], ring[1]));
        double[] bent = diff(a, b, (x, y) -> {
            double r = dist(lens, x, y);
            return r > core * 1.7 && r < field * 0.6 && !red(a, x, y);
        });
        check("the wall is bent inside the field", bent[0] > 8.0, String.format(Locale.ROOT, "mean diff %.2f over %.0f px", bent[0], bent[1]));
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
        check("the core is black", darkN > 20 && dark < 12.0, String.format(Locale.ROOT, "mean %.1f over %d px", dark, darkN));
        double[] far = diff(a, b, (x, y) -> dist(lens, x, y) > field * 1.25);
        check("no change far from the lens", far[0] < 0.5, String.format(Locale.ROOT, "mean diff %.3f over %.0f px", far[0], far[1]));
        int bigFar = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++)
                if (dist(lens, x, y) > field * 1.25) {
                    int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                    if (Math.abs((p & 0xFF) - (q & 0xFF)) > 16)
                        bigFar++;
                }
        check("no pixel far from the lens changes visibly", bigFar < 50, bigFar + " px");
        double[] front = diff(a, b, (x, y) -> red(a, x, y) && dist(lens, x, y) < field * 0.95);
        check("the red pillar in front of the lens is inside its field on screen", front[1] > 200, String.format(Locale.ROOT, "%.0f px", front[1]));
        check("the pillar in front of the lens is untouched", front[0] < 2.0, String.format(Locale.ROOT, "mean diff %.2f", front[0]));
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

    private static void add(int waitTicks, Runnable run) {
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
