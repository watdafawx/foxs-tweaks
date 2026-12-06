package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
import java.util.function.Function;

/**
 * Dev-only check of holograms standing behind translucent world blocks (glass, stained glass, water): their opaque and
 * cutout geometry draws before the world's translucent pass, so the glass blends over it. {@code build.bat
 * runHologramGlassCheck} on rig (game dir {@code run-hologram-glass/}); put nothing, {@code sodium}, or {@code iris} +
 * {@code sodium} in its {@code mods/}, and shader packs in {@code shaderpacks/} (every pack found is run when Iris is
 * loaded).
 *
 * <p>Scene: camera at the origin of the test area facing north, a hologram 8 blocks away with five parts side by side
 * (lime block, text sign, fullbright block, FX orb, light-blue glass block), a grey concrete backdrop behind it and a
 * 13x9 obstacle wall 3 blocks in front of the camera. Per obstacle: frame without hologram (R0), with it (R1), and with
 * {@code HologramRenderer.forceLateStage} (the old stage, control). The parts' screen areas come from the open-air case
 * (no obstacle). Report {@code foxstweaks-hologram-glass-check.txt}, screenshots {@code screenshots/glass-*.png}.
 */
public final class HologramGlassCheck {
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

    private static final int WX = 100, WZ = 10;
    private static final int OBSTACLE_AT = 3, HOLO_AT = 8, BACKDROP_AT = 14;
    private static final String[] PART_NAMES = { "block", "text sign", "fullbright block", "FX orb", "glass block" };
    private static final float[] PART_X = { -4.0F, -2.0F, 0.0F, 2.0F, 4.0F };
    /** Parts 0-2 are opaque/cutout (must show through glass); 3-4 are alpha-blended (stay late, only compared old vs new). */
    private static final int OPAQUE_PARTS = 3;

    private static String hologramId = "";
    private static String reportName = "foxstweaks-hologram-glass-check.txt";
    private static boolean sodium;
    private static boolean iris;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramGlassCheck::onTick);
        sodium = net.neoforged.fml.ModList.get().isLoaded("sodium");
        iris = net.neoforged.fml.ModList.get().isLoaded("iris");
        setup();
        add(2, () -> log("info mods: sodium=" + sodium + " iris=" + iris));
        if (iris)
            add(2, IrisCtl::disable);
        add(120, () -> {
        });
        runSetup("plain");
        if (iris) {
            Path packs = Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
            List<String> found = new ArrayList<>();
            try (var s = Files.list(packs)) {
                s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".zip")).sorted().forEach(found::add);
            } catch (IOException e) {
                add(1, () -> log("info no shaderpacks/ folder"));
            }
            for (String pack : found) {
                String tag = pack.replaceAll("[^A-Za-z0-9]+", "-").toLowerCase(Locale.ROOT);
                String t = tag.length() > 24 ? tag.substring(0, 24) : tag;
                add(2, () -> IrisCtl.usePack(pack));
                add(260, () -> log("info pack " + pack + ": shadersActive="
                        + dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive() + " Iris pack=" + IrisCtl.packName()));
                runSetup(t);
            }
            add(2, IrisCtl::disable);
            add(40, () -> {
            });
        }
        add(2, HologramGlassCheck::finish);
    }

    // ---------------------------------------------------------------- scene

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
                // Grey backdrop: the lime/orange/white parts and the white sign letters all stand out from it.
                for (int x = WX - 40; x <= WX + 40; x++)
                    for (int y = -60; y <= -40; y++)
                        level.setBlock(new BlockPos(x, y, WZ - BACKDROP_AT), Blocks.GRAY_CONCRETE.defaultBlockState(), 2);
                place(level, null, OBSTACLE_AT);
                aim(player);
                return null;
            });
        });
    }

    private enum Obstacle {
        NONE("open"), PANE("glass pane"), STAINED("stained glass"), WATER("water");
        final String label;

        Obstacle(String label) {
            this.label = label;
        }
    }

    /** Builds (or clears) the obstacle wall {@code dist} blocks in front of the camera. */
    private static void place(ServerLevel level, @Nullable Obstacle o, int dist) {
        for (int x = WX - 7; x <= WX + 7; x++)
            for (int y = -60; y <= -50; y++)
                for (int z = WZ - dist - 2; z <= WZ - dist + 2; z++)
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        if (o == null || o == Obstacle.NONE)
            return;
        for (int x = WX - 6; x <= WX + 6; x++) {
            for (int y = -60; y <= -52; y++) {
                switch (o) {
                    case PANE -> level.setBlock(new BlockPos(x, y, WZ - dist), Blocks.GLASS_PANE.defaultBlockState(), 2);
                    case STAINED -> level.setBlock(new BlockPos(x, y, WZ - dist), Blocks.BLUE_STAINED_GLASS.defaultBlockState(), 2);
                    case WATER -> {
                        // Two water layers held in by invisible barriers, so nothing flows out and only water is seen.
                        level.setBlock(new BlockPos(x, y, WZ - dist + 1), Blocks.BARRIER.defaultBlockState(), 2);
                        level.setBlock(new BlockPos(x, y, WZ - dist), Blocks.WATER.defaultBlockState(), 2);
                        level.setBlock(new BlockPos(x, y, WZ - dist - 1), Blocks.BARRIER.defaultBlockState(), 2);
                    }
                    default -> {
                    }
                }
            }
        }
        if (o == Obstacle.WATER) {
            for (int z = WZ - dist; z <= WZ - dist; z++) {
                for (int y = -60; y <= -52; y++) {
                    level.setBlock(new BlockPos(WX - 7, y, z), Blocks.BARRIER.defaultBlockState(), 2);
                    level.setBlock(new BlockPos(WX + 7, y, z), Blocks.BARRIER.defaultBlockState(), 2);
                }
                for (int x = WX - 7; x <= WX + 7; x++) {
                    level.setBlock(new BlockPos(x, -61, z), Blocks.BARRIER.defaultBlockState(), 2);
                    level.setBlock(new BlockPos(x, -51, z), Blocks.BARRIER.defaultBlockState(), 2);
                }
            }
        }
    }

    private static void aim(ServerPlayer player) {
        player.teleportTo(player.serverLevel(), WX + 0.5, -60.0, WZ + 0.5, 180.0F, 0.0F);
    }

    private static List<HologramLayer> parts() {
        HologramLayer block = HologramLayer.block("minecraft:lime_concrete", java.util.Map.of(), 1.0F)
                .withOffset(PART_X[0], 1.0F, 0.0F).withScale(1.6F);
        HologramLayer text = HologramLayer.text("GLASS", HologramText.preset("sign"), 1.0F)
                .withOffset(PART_X[1], 1.0F, 0.0F);
        HologramLayer bright = HologramLayer.block("minecraft:orange_concrete", java.util.Map.of(), 1.0F)
                .withOffset(PART_X[2], 1.0F, 0.0F).withScale(1.6F).withFullbright(true);
        HologramLayer orb = HologramLayer.fx("orb", java.util.Map.of(), 1.0F).withOffset(PART_X[3], 1.0F, 0.0F);
        HologramLayer glass = HologramLayer.block("minecraft:red_stained_glass", java.util.Map.of(), 1.0F)
                .withOffset(PART_X[4], 1.0F, 0.0F).withScale(1.6F);
        return List.of(block, text, bright, orb, glass);
    }

    /** Hologram {@code dist} blocks in front of the camera, or none ({@code dist} 0). */
    private static void hologram(int dist) {
        onServer(player -> {
            ServerLevel level = player.serverLevel();
            if (!hologramId.isEmpty())
                Holograms.remove(level, hologramId);
            hologramId = "";
            if (dist > 0) {
                HologramSpec spec = Holograms.create(level, new BlockPos(WX, -60, WZ - dist), Blocks.STONE.defaultBlockState(), player);
                if (spec != null) {
                    hologramId = spec.id();
                    Holograms.save(level, spec.withRenderDistance(256).withLayers(parts()));
                }
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- scenarios

    private static void runSetup(String tag) {
        boolean packs = !tag.equals("plain");
        NativeImage[] open = new NativeImage[5]; // D0 (no hologram), D1 new stage, D1 old stage, D0 again (noise)
        boolean[][] mask = new boolean[PART_NAMES.length][];

        // ---- open air: where each part is, and nothing-in-between must not change vs the old stage
        add(2, () -> onServer(p -> {
            place(p.serverLevel(), Obstacle.NONE, OBSTACLE_AT);
            return null;
        }));
        add(2, () -> hologram(0));
        add(60, () -> {
            glErrors();
            open[0] = grab("glass-" + tag + "-open-nohologram.png");
        });
        add(2, () -> HologramRenderer.forceLateStage = false);
        add(2, () -> hologram(HOLO_AT));
        add(60, () -> {
            open[1] = grab("glass-" + tag + "-open-new.png");
            int gl = glErrors();
            check(tag + " open: no GL error", gl == 0 || packs, gl + " GL errors");
            if (packs)
                log("info " + tag + " open: GL errors queued (any source): " + gl);
            for (int i = 0; i < PART_NAMES.length; i++) {
                mask[i] = mask(open[0], open[1], i);
                int n = count(mask[i]);
                if (i < OPAQUE_PARTS)
                    check(tag + " open: part '" + PART_NAMES[i] + "' is drawn (" + n + " px)", n > 300, "mask " + n + " px");
                else
                    log("info " + tag + " open: part '" + PART_NAMES[i] + "' drawn over " + n + " px");
            }
            HologramRenderer.forceLateStage = true;
        });
        add(6, () -> {
            open[2] = grab("glass-" + tag + "-open-old.png");
            HologramRenderer.forceLateStage = false;
        });
        add(6, () -> {
            open[3] = grab("glass-" + tag + "-open-new2.png");
            double changed = changedFraction(open[1], open[2], 30);
            double noise = changedFraction(open[1], open[3], 30);
            log(String.format(Locale.ROOT, "info %s open: new vs old stage %.3f%% of pixels differ, new vs new (animation noise) %.3f%%",
                    tag, changed * 100.0, noise * 100.0));
            check(tag + " open: nothing in between looks the same as before (old stage)", changed < noise * 1.5 + 0.002,
                    String.format(Locale.ROOT, "%.3f%% differ, noise %.3f%%", changed * 100.0, noise * 100.0));
        });

        // ---- each translucent obstacle in front of the hologram
        for (Obstacle o : new Obstacle[] { Obstacle.PANE, Obstacle.STAINED, Obstacle.WATER })
            obstacleCase(tag, o, packs, open, mask);

        // ---- hologram in front of glass: still in front, unchanged
        NativeImage[] front = new NativeImage[2];
        add(2, () -> onServer(p -> {
            place(p.serverLevel(), Obstacle.NONE, OBSTACLE_AT);
            // Glass right in front of the backdrop, hologram well ahead of it.
            for (int x = WX - 12; x <= WX + 12; x++)
                for (int y = -60; y <= -50; y++)
                    p.serverLevel().setBlock(new BlockPos(x, y, WZ - HOLO_AT - 3), Blocks.BLUE_STAINED_GLASS.defaultBlockState(), 2);
            return null;
        }));
        add(2, () -> hologram(0));
        add(60, () -> front[0] = grab("glass-" + tag + "-front-nohologram.png"));
        add(2, () -> hologram(HOLO_AT));
        add(60, () -> {
            front[1] = grab("glass-" + tag + "-front.png");
            for (int i = 0; i < OPAQUE_PARTS; i++) {
                double[] m = meanOver(open[1], front[1], mask[i]);
                // Opaque parts in front of glass look like the open-air ones (the glass is behind them).
                check(tag + " in front of glass: '" + PART_NAMES[i] + "' draws in front, unchanged",
                        m[0] < (packs ? 60.0 : 24.0), String.format(Locale.ROOT, "mean colour distance to open air %.1f", m[0]));
            }
            // Cleanup of the front-glass wall.
            onServer(p -> {
                for (int x = WX - 12; x <= WX + 12; x++)
                    for (int y = -60; y <= -50; y++)
                        p.serverLevel().setBlock(new BlockPos(x, y, WZ - HOLO_AT - 3), Blocks.AIR.defaultBlockState(), 2);
                return null;
            });
            for (NativeImage img : open)
                if (img != null)
                    img.close();
            front[0].close();
            front[1].close();
        });
        add(2, () -> hologram(0));
    }

    private static void obstacleCase(String tag, Obstacle o, boolean packs, NativeImage[] open, boolean[][] mask) {
        String name = tag + " behind " + o.label;
        NativeImage[] f = new NativeImage[4]; // R0, R0 again (noise), R1 new stage, R1 old stage
        add(2, () -> hologram(0));
        add(2, () -> onServer(p -> {
            place(p.serverLevel(), o, OBSTACLE_AT);
            return null;
        }));
        add(60, () -> f[0] = grab("glass-" + tag + "-" + o.name().toLowerCase(Locale.ROOT) + "-0-nohologram.png"));
        add(4, () -> f[1] = grab("glass-" + tag + "-" + o.name().toLowerCase(Locale.ROOT) + "-0b-nohologram.png"));
        add(2, () -> hologram(HOLO_AT));
        add(60, () -> {
            f[2] = grab("glass-" + tag + "-" + o.name().toLowerCase(Locale.ROOT) + "-1-new.png");
            HologramRenderer.forceLateStage = true;
        });
        add(6, () -> {
            f[3] = grab("glass-" + tag + "-" + o.name().toLowerCase(Locale.ROOT) + "-2-old.png");
            HologramRenderer.forceLateStage = false;
            int gl = glErrors();
            check(name + ": no GL error", gl == 0 || packs, gl + " GL errors");
            for (int i = 0; i < PART_NAMES.length; i++) {
                boolean[] m = mask[i];
                int n = Math.max(1, count(m));
                // Mean colour of the part's area, with and without it: water animates, so per-pixel diffs are all noise.
                // noise = the same area in a second frame without the hologram.
                double noise = shift(f[0], f[1], m);
                double seenNew = shift(f[0], f[2], m);
                double seenOld = shift(f[0], f[3], m);
                double[] vsOpen = { shift(open[1], f[2], m) };
                String line = String.format(Locale.ROOT, "%s: part '%s' (%d px): mean colour shift new %.1f, old stage %.1f (noise %.1f), distance to open-air colour %.1f",
                        name, PART_NAMES[i], n, seenNew, seenOld, noise, vsOpen[0]);
                if (i == 1 && o == Obstacle.WATER) {
                    // The sign board is dark green: under blue water it is within the water's own animation noise.
                    // Only the gold glyphs survive (see the screenshot), too few pixels for a mean-colour test.
                    log("info " + line + " [not asserted: dark board vs water tint, check the screenshot]");
                    continue;
                }
                if (i < OPAQUE_PARTS) {
                    check(line + " [must show through]", seenNew > noise * 3.0 + 6.0, line);
                    // Seen through glass or water, not the plain open-air colour: the obstacle blends over it.
                    check(name + ": part '" + PART_NAMES[i] + "' is tinted by the obstacle, not its open-air colour",
                            vsOpen[0] > 5.0 || o == Obstacle.PANE, String.format(Locale.ROOT, "distance %.1f", vsOpen[0]));
                    if (o != Obstacle.PANE && !packs) { // packs recolour water and glass themselves: only vanilla has a known tint
                        double[] tint = tintDot(f[0], open[0], open[1], f[2], m);
                        check(name + ": part '" + PART_NAMES[i] + "' colour moved toward the obstacle tint",
                                tint[0] > 0.0, String.format(Locale.ROOT, "tint %.1f,%.1f,%.1f moved %.1f,%.1f,%.1f dot %.1f",
                                        tint[1], tint[2], tint[3], tint[4], tint[5], tint[6], tint[0]));
                    }
                } else {
                    // Alpha-blended parts are drawn late exactly like before: the result must not depend on the split.
                    boolean same = Math.abs(seenNew - seenOld) < noise * 3.0 + 12.0;
                    check(line + " [translucent: same as the old stage]", same, line);
                }
                log("info " + line);
            }
            for (NativeImage img : f)
                if (img != null)
                    img.close();
        });
    }

    // ---------------------------------------------------------------- pixels

    private static int[] rgb(NativeImage img, int x, int y) {
        int v = img.getPixelRGBA(x, y);
        return new int[] { v & 0xFF, (v >> 8) & 0xFF, (v >> 16) & 0xFF };
    }

    private static int sad(NativeImage a, NativeImage b, int x, int y) {
        int u = a.getPixelRGBA(x, y), v = b.getPixelRGBA(x, y);
        return Math.abs((u & 0xFF) - (v & 0xFF)) + Math.abs(((u >> 8) & 0xFF) - ((v >> 8) & 0xFF))
                + Math.abs(((u >> 16) & 0xFF) - ((v >> 16) & 0xFF));
    }

    /** Pixels in part {@code part}'s screen band (±96 px around its centre) where the hologram changed the open-air frame. */
    private static boolean[] mask(NativeImage without, NativeImage with, int part) {
        int w = without.getWidth(), h = without.getHeight();
        boolean[] m = new boolean[w * h];
        int cx = (int) (w * 0.5 + PART_X[part] / HOLO_AT / 1.2447 * w * 0.5);
        int half = (int) (96.0 * w / 1920.0);
        // The sign board sits between the lime and orange blocks, which overlap its edges: a fixed box on its open centre.
        int y0 = part == 1 ? (int) (485.0 * h / 1080.0) : 0, y1 = part == 1 ? (int) (595.0 * h / 1080.0) : h;
        int x0 = part == 1 ? (int) (688.0 * w / 1920.0) : Math.max(0, cx - half), x1 = part == 1 ? (int) (860.0 * w / 1920.0) : Math.min(w, cx + half);
        int thr = part == 1 ? 25 : part >= OPAQUE_PARTS ? 20 : 60;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++)
                m[y * w + x] = sad(without, with, x, y) > thr;
        return m;
    }

    private static int count(boolean[] m) {
        int n = 0;
        for (boolean b : m)
            if (b)
                n++;
        return n;
    }

    private static double changedFraction(NativeImage a, NativeImage b, int threshold) {
        int w = a.getWidth(), h = a.getHeight(), n = 0;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (sad(a, b, x, y) > threshold)
                    n++;
        return n / (double) (w * h);
    }

    private static double changedFraction(NativeImage a, NativeImage b, int threshold, boolean[] m) {
        int w = a.getWidth(), n = 0, total = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i])
                continue;
            total++;
            if (sad(a, b, i % w, i / w) > threshold)
                n++;
        }
        return total == 0 ? 0.0 : n / (double) total;
    }

    /** {mean per-pixel colour distance (sum of channels) between the frames over the mask}. */
    private static double[] meanOver(NativeImage a, NativeImage b, boolean[] m) {
        int w = a.getWidth(), total = 0;
        double sum = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i])
                continue;
            total++;
            sum += sad(a, b, i % w, i / w);
        }
        return new double[] { total == 0 ? 0.0 : sum / total };
    }

    /** Distance between the mean colours of two frames over a mask (sum of channels). */
    private static double shift(NativeImage a, NativeImage b, boolean[] m) {
        double[] x = mean(a, m), y = mean(b, m);
        return Math.abs(x[0] - y[0]) + Math.abs(x[1] - y[1]) + Math.abs(x[2] - y[2]);
    }

    private static double[] mean(NativeImage img, boolean[] m) {
        int w = img.getWidth(), total = 0;
        double r = 0, g = 0, b = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i])
                continue;
            int[] c = rgb(img, i % w, i / w);
            r += c[0];
            g += c[1];
            b += c[2];
            total++;
        }
        return total == 0 ? new double[3] : new double[] { r / total, g / total, b / total };
    }

    /**
     * Did the part's colour move the way the obstacle moves the backdrop? tint = obstacle-only minus open backdrop over
     * the mask; moved = part seen through the obstacle minus the part in open air. Returns {dot, tint rgb, moved rgb}.
     */
    private static double[] tintDot(NativeImage obstacleOnly, NativeImage openNoHolo, NativeImage openHolo, NativeImage through,
                                    boolean[] m) {
        double[] a = mean(obstacleOnly, m), b = mean(openNoHolo, m), c = mean(through, m), d = mean(openHolo, m);
        double[] t = { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
        double[] mv = { c[0] - d[0], c[1] - d[1], c[2] - d[2] };
        double dot = t[0] * mv[0] + t[1] * mv[1] + t[2] * mv[2];
        return new double[] { dot, t[0], t[1], t[2], mv[0], mv[1], mv[2] };
    }

    // ---------------------------------------------------------------- plumbing

    private static int glErrors() {
        int n = 0;
        while (org.lwjgl.opengl.GL11.glGetError() != org.lwjgl.opengl.GL11.GL_NO_ERROR && n < 100)
            n++;
        return n;
    }

    private static Path screenshots() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    private static NativeImage grab(String name) {
        NativeImage img = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        try {
            Files.createDirectories(screenshots());
            img.writeToFile(screenshots().resolve(name));
        } catch (IOException e) {
            log("info screenshot write failed: " + e);
        }
        return img;
    }

    private static void finish() {
        onServer(p -> {
            if (!hologramId.isEmpty())
                Holograms.remove(p.serverLevel(), hologramId);
            return null;
        });
        log(failures == 0 ? "ALL PASS" : failures + " FAILED");
        try {
            Files.writeString(Minecraft.getInstance().gameDirectory.toPath().resolve(reportName), String.join("\n", REPORT) + "\n");
        } catch (IOException e) {
            LOG.error("report", e);
        }
        Minecraft.getInstance().stop();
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
        LOG.info("HologramGlassCheck {}", line);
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
            LOG.error("HologramGlassCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-glasscheck";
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

    /** Iris is only touched through here, so the class loads without it. */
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

    private HologramGlassCheck() {
    }
}
