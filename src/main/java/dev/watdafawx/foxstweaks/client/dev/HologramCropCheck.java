package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramCropMesh;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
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
import net.minecraft.nbt.CompoundTag;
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
 * Dev-only end-to-end check of hologram part cropping ({@link HologramCrop}, {@link HologramCropMesh},
 * {@code ClippingBuffer}, gizmo Alt-drag crop and the Creator Crop section).
 *
 * <p>Run on rig with {@code build.bat runHologramCropCheck}. Report:
 * {@code run-hologram-crop/foxstweaks-hologram-crop-check.txt}, screenshots in
 * {@code run-hologram-crop/screenshots/}.
 */
public final class HologramCropCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private record Bounds(int count, int minX, int maxX, int minY, int maxY) {
        int width() {
            return this.count == 0 ? 0 : this.maxX - this.minX + 1;
        }

        int height() {
            return this.count == 0 ? 0 : this.maxY - this.minY + 1;
        }

        double centerX() {
            return (this.minX + this.maxX) * 0.5;
        }

        double centerY() {
            return (this.minY + this.maxY) * 0.5;
        }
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
    private static NativeImage baseline;
    @Nullable
    private static NativeImage fullBlockImg;
    @Nullable
    private static Bounds fullBlockBounds;
    @Nullable
    private static Bounds topHalfBounds;
    @Nullable
    private static NativeImage hollowImg;
    @Nullable
    private static Bounds textFullBounds;
    @Nullable
    private static Bounds entityFullBounds;
    private static int cachedBuildsBefore;
    private static HologramCrop savedCropExpect = HologramCrop.NONE;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramCropCheck::onTick);
        scenario();
    }

    private static void scenario() {
        // ---- world + black backdrop so foreground pixels are unambiguous ----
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
                for (int x = -12; x <= 12; x++)
                    for (int y = -60; y <= -46; y++)
                        level.setBlock(new BlockPos(x, y, -6), Blocks.BLACK_CONCRETE.defaultBlockState(), 2);
                for (int x = -12; x <= 12; x++)
                    for (int z = -6; z <= 8; z++)
                        level.setBlock(new BlockPos(x, -61, z), Blocks.BLACK_CONCRETE.defaultBlockState(), 2);
                lookFront(player, 6.0, POS.getY() + 1.0);
                return null;
            });
        });

        // ---- 1. Data & NBT round-trip ----
        add(10, HologramCropCheck::dataChecks);

        // ---- 2-10. The render cases: plain (Iris off / no Iris), then once per shader pack ----
        if (IrisSetups.irisLoaded())
            add(2, () -> {
                String err = IrisSetups.disable();
                if (err != null)
                    check("switch shaders off", false, err);
            });
        add(2, () -> log("info mods: iris=" + IrisSetups.irisLoaded() + " sodium=" + IrisSetups.sodiumLoaded()));
        renderCases("plain");
        for (String pack : IrisSetups.packs()) {
            add(2, () -> {
                ctx = "";
                shotTag = "";
                String err = IrisSetups.use(pack);
                if (err != null)
                    check("switch to " + pack, false, err);
            });
            add(260, () -> {
                log("info pack " + pack + ": shadersActive=" + IrisSetups.shadersActive() + " Iris pack=" + IrisSetups.packName());
                check(pack + ": Iris reports shaders active", IrisSetups.shadersActive(), "not active");
            });
            renderCases(IrisSetups.tag(pack));
        }
        // The Creator UI runs last, under the last pack when there is one (Iris loaded: the screen renders, no crash).
        add(2, () -> {
            ctx = IrisSetups.irisLoaded() && IrisSetups.shadersActive() ? "ui under " + IrisSetups.packName() + ": " : "ui: ";
            shotTag = "ui-";
        });

        // ---- 11. Creator UI: Crop section, tooltips, sliders, Reset, Alt-drag + Undo/Redo, Save-reload ----
        add(2, () -> {
            saveLayer(HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F).withFullbright(true), 2.0F);
            Minecraft.getInstance().options.hideGui = false;
            command("foxstweaks hologram edit " + hologramId);
        });
        add(30, () -> {
            HologramCreatorScreen c = creator();
            check("Creator opened", c != null, String.valueOf(Minecraft.getInstance().screen));
            if (c == null)
                return;
            c.devSelectLayer(0);
            HologramCreatorScreen.devDrawer(true);
            HologramCreatorScreen.devSetSection("CROP", true);
        });
        for (int gui : new int[] { 2, 3, 4 })
            uiFitAt(gui);

        // Return to GUI 2 for interactive tests
        add(2, () -> {
            HologramEditorPrefs.setGuiScale(2);
            HologramEditorScale.apply();
        });
        add(12, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            c.devReveal("Crop (on/off)");
        });
        add(6, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            check("Crop toggle tooltip present", c.devHasTooltip("Crop (on/off)"), "missing toggle");
            check("Reset crop tooltip present", c.devHasTooltip("Reset crop"), "missing reset");
            check("Cap cut tooltip present", c.devHasTooltip("Cap cut"), "missing cap");
            for (String prefix : new String[] { "Crop X min", "Crop X max", "Crop Y min", "Crop Y max", "Crop Z min", "Crop Z max" }) {
                c.devReveal(prefix);
                check("slider tooltip " + prefix, c.devHasTooltip(prefix), "missing " + prefix);
            }
            check("Shortcut sheet lists Alt+drag crop",
                    HologramCreatorScreen.devShortcutRows().stream().anyMatch(r -> r.contains("Alt+drag")), "missing shortcut");
        });

        // Slider drag -> crop updates, Reset -> back to NONE
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c != null) c.devReveal("Crop Y min");
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            check("drag Crop Y min slider to 50%", c.devDrag("Crop Y min", 0.5), "drag returned false");
            HologramCrop crop = c.editor().current().layers().get(0).crop();
            check("slider enabled crop and set minY ~ 0.5", crop.enabled() && Math.abs(crop.minY() - 0.5F) < 0.08F, String.valueOf(crop));
            c.devReveal("Reset crop");
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            check("click Reset crop", c.devClick("Reset crop", 0), "click returned false");
            HologramCrop crop = c.editor().current().layers().get(0).crop();
            check("Reset restores HologramCrop.NONE", crop.equals(HologramCrop.NONE), String.valueOf(crop));
        });

        // Close drawer so handles are completely unobstructed, re-frame, then Alt+drag +Y handle
        add(2, () -> {
            HologramCreatorScreen.devDrawer(false);
            HologramCreatorScreen c = creator();
            if (c != null) c.devKey(org.lwjgl.glfw.GLFW.GLFW_KEY_F, 0);
        });
        add(20, () -> HologramCreatorScreen.devAlt(true));
        add(8, () -> shot("crop-gizmo-alt.png"));
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            int[] start = c.devCropHandlePoint(1, true, 0.7);
            int[] target = c.devCropHandlePoint(1, true, 0.15);
            check("Alt+drag +Y handle point resolved", start != null && target != null, start + " / " + target);
            if (start == null || target == null) return;
            boolean started = c.devGizmoPress(start[0], start[1]);
            check("Alt+drag begins crop drag", started, "not dragging at " + start[0] + "," + start[1]);
            c.devGizmoMove(target[0], target[1]);
        });
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            shot("crop-gizmo-dragging.png");
            String ro = c.devReadoutNow();
            log("info Alt+drag readout: " + ro);
            check("Alt+drag readout shows Crop Y max", ro != null && ro.startsWith("Crop Y max"), String.valueOf(ro));
            HologramCrop dragged = c.editor().current().layers().get(0).crop();
            log("info Alt+drag crop: " + dragged);
            check("Alt+drag moved maxY down and enabled crop", dragged.enabled() && dragged.maxY() < 0.90F && dragged.maxY() > 0.05F,
                    String.valueOf(dragged));
            savedCropExpect = dragged;
            c.devGizmoRelease(0, 0);
            check("release ends crop drag", !c.devGizmoDragging(), "still dragging");
        });
        // One undo restores NONE, one redo restores dragged crop
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            c.editor().undo();
            HologramCrop afterUndo = c.editor().current().layers().get(0).crop();
            check("one undo restores pre-Alt-drag crop", afterUndo.equals(HologramCrop.NONE), String.valueOf(afterUndo));
            c.editor().redo();
            HologramCrop afterRedo = c.editor().current().layers().get(0).crop();
            check("one redo restores Alt-drag crop", afterRedo.equals(savedCropExpect), String.valueOf(afterRedo));
        });
        // Also test Alt+drag on -X handle (min side)
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            int[] start = c.devCropHandlePoint(0, false, 0.7);
            int[] target = c.devCropHandlePoint(0, false, 0.15);
            if (start != null && target != null) {
                boolean started = c.devGizmoPress(start[0], start[1]);
                check("Alt+drag -X handle starts crop drag", started, "failed at " + start[0] + "," + start[1]);
                c.devGizmoMove(target[0], target[1]);
                c.devGizmoRelease(target[0], target[1]);
                HologramCrop after = c.editor().current().layers().get(0).crop();
                log("info after -X drag crop: " + after);
                check("Alt+drag -X handle moves minX inward", after.minX() > 0.05F && after.minX() < 0.95F, String.valueOf(after));
                savedCropExpect = after;
            }
            HologramCreatorScreen.devAlt(false);
        });

        // ---- 12. Save and verify server persistence + NBT reload ----
        add(4, () -> {
            HologramCreatorScreen c = creator();
            if (c != null) check("click Save and close", c.devClick("Save and close", 0), "no Done button");
        });
        add(15, () -> {
            HologramSpec server = serverSpec();
            check("server saved cropped layer", server != null && server.layers().get(0).crop().equals(savedCropExpect),
                    server == null ? "null" : String.valueOf(server.layers().get(0).crop()) + " vs " + savedCropExpect);
            if (server != null) {
                CompoundTag tag = server.toTag();
                HologramSpec reloaded = HologramSpec.fromTag(tag);
                check("save-reload NBT preserves crop identically",
                        reloaded != null && reloaded.layers().get(0).crop().equals(savedCropExpect),
                        reloaded == null ? "null" : String.valueOf(reloaded.layers().get(0).crop()));
            }
            if (baseline != null) baseline.close();
            if (fullBlockImg != null) fullBlockImg.close();
            finish();
        });
    }

    /** Context prefix for check names, and for screenshot names. */
    private static String ctx = "";
    private static String shotTag = "";

    /** Steps 2-10 for one setup: baseline, full block, crop, corner, cap, rotate/scale, text, entity. */
    private static void renderCases(String setup) {
        add(2, () -> {
            ctx = setup + ": ";
            shotTag = setup + "-";
            thr = setup.equals("plain") ? 18 : 60;
            pxAllow = setup.equals("plain") ? 100 : 8000;
            baseline = null;
            onServer(player -> {
                if (!hologramId.isEmpty())
                    Holograms.remove(player.serverLevel(), hologramId);
                hologramId = "";
                lookFront(player, 6.0, POS.getY() + 1.0);
                return null;
            });
        });
        add(25, () -> baseline = grab("crop-baseline.png"));
        add(6, () -> {
            NativeImage b2 = grab("crop-baseline2.png");
            log(String.format(Locale.ROOT, "info %s empty-backdrop frame-to-frame noise: mean abs %.3f, differing px %d", setup,
                    meanDiff(baseline, b2), countDiffInRect(baseline, b2, 0, b2.getWidth() - 1, 0, b2.getHeight() - 1)));
            noiseMean = meanDiff(baseline, b2);
            b2.close();
        });
        // ---- 3. Full uncropped grass block (2x) ----
        add(2, () -> onServer(player -> {
            HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.GRASS_BLOCK.defaultBlockState(), player);
            hologramId = spec == null ? "" : spec.id();
            if (spec != null) {
                HologramLayer grass = HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F).withFullbright(true);
                Holograms.save(player.serverLevel(), spec.withScale(2.0F).withLayers(List.of(grass)));
            }
            return null;
        }));
        add(30, () -> {
            check("hologram created", !hologramId.isEmpty(), "empty id");
            fullBlockImg = grab("crop-full.png");
            fullBlockBounds = diffBounds(baseline, fullBlockImg);
            log("info full grass block bounds: " + fullBlockBounds);
            check("full grass block is visible on screen", fullBlockBounds.count() > 20_000, String.valueOf(fullBlockBounds));
        });

        // ---- 4. Disabled crop renders identically to uncropped ----
        add(2, () -> saveLayer(HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F)
                .withFullbright(true)
                .withCrop(new HologramCrop(false, 0.25F, 0.75F, 0.25F, 0.75F, 0.25F, 0.75F, false)), 2.0F));
        add(16, () -> {
            NativeImage disabled = grab("crop-disabled.png");
            double d = meanDiff(fullBlockImg, disabled);
            log(String.format(Locale.ROOT, "info disabled-crop mean diff vs full: %.3f", d));
            check("disabled crop renders identically to uncropped", d < 1.0 + 2 * noiseMean, String.format(Locale.ROOT, "meanDiff=%.3f", d));
            disabled.close();
        });

        // ---- 5. Top-half crop (minY = 0.5, maxY = 1.0) + cache warmth ----
        add(2, () -> {
            HologramCropMesh.clear();
            saveLayer(HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F)
                    .withFullbright(true)
                    .withCrop(new HologramCrop(true, 0.0F, 1.0F, 0.5F, 1.0F, 0.0F, 1.0F, false)), 2.0F);
        });
        add(16, () -> {
            cachedBuildsBefore = HologramCropMesh.buildCount();
            check("cropped block built cached mesh", cachedBuildsBefore >= 1 && HologramCropMesh.cacheSize() >= 1,
                    "builds=" + cachedBuildsBefore + " cache=" + HologramCropMesh.cacheSize());
        });
        add(16, () -> {
            check("cached cropped block does not rebuild per frame", HologramCropMesh.buildCount() == cachedBuildsBefore,
                    "before=" + cachedBuildsBefore + " after=" + HologramCropMesh.buildCount());
            NativeImage top = grab("crop-top-half.png");
            topHalfBounds = diffBounds(baseline, top);
            log("info top-half bounds: " + topHalfBounds);
            int fullMidY = (fullBlockBounds.minY() + fullBlockBounds.maxY()) / 2;
            int bottomHalfPx = countDiffInRect(baseline, top,
                    fullBlockBounds.minX(), fullBlockBounds.maxX(), fullMidY + 12, fullBlockBounds.maxY());
            double ratio = (double) topHalfBounds.count() / Math.max(1, fullBlockBounds.count());
            // Check surviving top strip pixels match the uncropped block (no double-shading / tint drift).
            double topColorDiff = meanDiffInRect(fullBlockImg, top,
                    fullBlockBounds.minX() + 10, fullBlockBounds.maxX() - 10,
                    fullBlockBounds.minY() + 10, fullMidY - 12);
            log(String.format(Locale.ROOT, "info top-half ratio=%.2f bottomPx=%d topColorDiff=%.2f", ratio, bottomHalfPx, topColorDiff));
            check("top-half crop cuts away the bottom half", bottomHalfPx < pxAllow && topHalfBounds.maxY() < fullMidY + (pxAllow > 100 ? 60 : 15),
                    "bottomPx=" + bottomHalfPx + " maxY=" + topHalfBounds.maxY() + " fullMidY=" + fullMidY);
            check("top-half crop keeps the top edge", Math.abs(topHalfBounds.minY() - fullBlockBounds.minY()) <= 6,
                    "topMinY=" + topHalfBounds.minY() + " fullMinY=" + fullBlockBounds.minY());
            check("top-half pixel area is roughly half of full", ratio > 0.35 && ratio < 0.65,
                    String.format(Locale.ROOT, "ratio=%.2f", ratio));
            check("top-half colors match uncropped block (no double-shading)", topColorDiff < 3.0 + 4 * noiseMean,
                    String.format(Locale.ROOT, "topColorDiff=%.2f", topColorDiff));
            top.close();
        });

        // ---- 6. Corner crop (X 0.5..1, Y 0.5..1, Z 0.5..1) ----
        add(2, () -> saveLayer(HologramLayer.block("minecraft:stone", Map.of(), 0.0F)
                .withFullbright(true)
                .withCrop(new HologramCrop(true, 0.5F, 1.0F, 0.5F, 1.0F, 0.5F, 1.0F, false)), 2.0F));
        add(16, () -> {
            NativeImage corner = grab("crop-corner.png");
            Bounds cb = diffBounds(baseline, corner);
            log("info corner crop bounds: " + cb);
            int fullMidX = (fullBlockBounds.minX() + fullBlockBounds.maxX()) / 2;
            int fullMidY = (fullBlockBounds.minY() + fullBlockBounds.maxY()) / 2;
            int leftHalfPx = countDiffInRect(baseline, corner,
                    fullBlockBounds.minX(), fullMidX - 12, fullBlockBounds.minY(), fullBlockBounds.maxY());
            int bottomHalfPx = countDiffInRect(baseline, corner,
                    fullBlockBounds.minX(), fullBlockBounds.maxX(), fullMidY + 12, fullBlockBounds.maxY());
            check("corner crop renders smaller than top half", cb.count() > 2_000 && cb.count() < topHalfBounds.count() * 0.75,
                    "corner=" + cb.count() + " topHalf=" + topHalfBounds.count());
            check("corner crop cuts away left and bottom regions", leftHalfPx < 100 && bottomHalfPx < pxAllow,
                    "leftPx=" + leftHalfPx + " bottomPx=" + bottomHalfPx);
            corner.close();
        });

        // ---- 7. Cap toggle: hollow vs capped bottom-half viewed from slightly above ----
        add(2, () -> onServer(player -> {
            player.teleportTo(player.serverLevel(), 0.5, -57.8, 5.2, 180.0F, 22.0F);
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null) {
                HologramLayer l = HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F)
                        .withFullbright(true)
                        .withCrop(new HologramCrop(true, 0.0F, 1.0F, 0.0F, 0.5F, 0.0F, 1.0F, false));
                Holograms.save(player.serverLevel(), s.withScale(2.0F).withLayers(List.of(l)));
            }
            return null;
        }));
        add(20, () -> hollowImg = grab("crop-hollow.png"));
        add(2, () -> saveLayer(HologramLayer.block("minecraft:grass_block", Map.of(), 0.0F)
                .withFullbright(true)
                .withCrop(new HologramCrop(true, 0.0F, 1.0F, 0.0F, 0.5F, 0.0F, 1.0F, true)), 2.0F));
        add(16, () -> {
            NativeImage capped = grab("crop-capped.png");
            int changed = countDiffInRect(hollowImg, capped, 0, capped.getWidth() - 1, 0, capped.getHeight() - 1);
            log("info hollow vs capped changed pixels: " + changed);
            check("Cap cut toggle fills the sliced top face", changed > 3_000, "changed=" + changed);
            capped.close();
            hollowImg.close();
            hollowImg = null;
        });

        // ---- 8. Crop follows rotation (roll 90 deg) and scale (3x) ----
        add(2, () -> onServer(player -> {
            lookFront(player, 6.0, POS.getY() + 1.0);
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null) {
                HologramLayer l = HologramLayer.block("minecraft:grass_block", Map.of(), 0.55F)
                        .withFullbright(true)
                        .withRotation(0.0F, 0.0F, 90.0F)
                        .withCrop(new HologramCrop(true, 0.0F, 1.0F, 0.5F, 1.0F, 0.0F, 1.0F, false));
                Holograms.save(player.serverLevel(), s.withScale(3.0F).withLayers(List.of(l)));
            }
            return null;
        }));
        add(20, () -> {
            NativeImage rotImg = grab("crop-rotated-scaled.png");
            Bounds rb = diffBounds(baseline, rotImg);
            log("info rotated+scaled bounds: " + rb + " (topHalf was " + topHalfBounds + ")");
            check("crop follows scale (3x rotated height > 2x top-half width)", rb.height() > topHalfBounds.width() * 1.25,
                    "rotH=" + rb.height() + " topHalfW=" + topHalfBounds.width());
            check("crop follows 90 deg roll (taller than wide)", rb.height() > rb.width() * 1.35,
                    "w=" + rb.width() + " h=" + rb.height());
            rotImg.close();
        });

        // ---- 9. 2D crop on TEXT layer ----
        add(2, () -> {
            Map<String, String> props = HologramText.preset("sign");
            HologramLayer t = HologramLayer.text("CROP TEST", props, 0.3F).withFullbright(true);
            saveLayer(t, 1.5F);
        });
        add(20, () -> {
            NativeImage fullT = grab("crop-text-full.png");
            textFullBounds = diffBounds(baseline, fullT);
            log("info text full bounds: " + textFullBounds);
            check("text layer renders on backdrop", textFullBounds.count() > 5_000, String.valueOf(textFullBounds));
            fullT.close();
        });
        add(2, () -> {
            Map<String, String> props = HologramText.preset("sign");
            HologramLayer t = HologramLayer.text("CROP TEST", props, 0.3F).withFullbright(true)
                    .withCrop(new HologramCrop(true, 0.0F, 0.5F, 0.0F, 1.0F, 0.0F, 1.0F, false));
            saveLayer(t, 1.5F);
        });
        add(16, () -> {
            NativeImage halfT = grab("crop-text-half.png");
            Bounds hb = diffBounds(baseline, halfT);
            log("info text half bounds: " + hb);
            double ratio = (double) hb.count() / Math.max(1, textFullBounds.count());
            check("2D text crop cuts right half", ratio > 0.3 && ratio < 0.65 && hb.width() < textFullBounds.width() * 0.65,
                    String.format(Locale.ROOT, "ratio=%.2f w=%d/%d", ratio, hb.width(), textFullBounds.width()));
            halfT.close();
        });

        // ---- 10. 3D crop on ENTITY layer ----
        add(2, () -> saveLayer(HologramLayer.entity("minecraft:iron_golem", 0.0F).withFullbright(true), 1.0F));
        add(20, () -> {
            NativeImage fullE = grab("crop-entity-full.png");
            entityFullBounds = diffBounds(baseline, fullE);
            log("info entity full bounds: " + entityFullBounds);
            check("entity layer renders on backdrop", entityFullBounds.count() > 5_000, String.valueOf(entityFullBounds));
            fullE.close();
        });
        add(2, () -> saveLayer(HologramLayer.entity("minecraft:iron_golem", 0.0F).withFullbright(true)
                .withCrop(new HologramCrop(true, 0.0F, 1.0F, 0.0F, 0.5F, 0.0F, 1.0F, false)), 1.0F));
        add(16, () -> {
            NativeImage halfE = grab("crop-entity-half.png");
            Bounds hb = diffBounds(baseline, halfE);
            log("info entity half bounds: " + hb);
            check("3D entity crop cuts off top half of mob",
                    hb.count() > 1_000 && hb.count() < entityFullBounds.count() * 0.7 && hb.minY() > entityFullBounds.minY() + 40,
                    "half=" + hb + " full=" + entityFullBounds);
            halfE.close();
        });

        add(2, () -> {
            if (baseline != null) baseline.close();
            if (fullBlockImg != null) fullBlockImg.close();
            baseline = null;
            fullBlockImg = null;
        });
    }

    private static void uiFitAt(int gui) {
        add(2, () -> {
            HologramEditorPrefs.setGuiScale(gui);
            HologramEditorScale.apply();
            HologramCreatorScreen c = creator();
            if (c != null) {
                c.devRecordFits();
                c.devRecordChipFits();
            }
        });
        add(8, () -> {
            HologramCreatorScreen c = creator();
            if (c == null) return;
            shot("crop-ui-gui" + gui + ".png");
            StringBuilder bad = new StringBuilder();
            for (HologramCreatorScreen.TextFit f : c.devFits()) {
                if (!f.fits())
                    bad.append(f.what()).append("; ");
            }
            check("Crop UI text fits at GUI " + gui, bad.isEmpty(), bad.toString());
        });
    }

    private static void dataChecks() {
        // Default uncropped omits "crop" key from NBT
        HologramLayer plain = HologramLayer.block("minecraft:stone", Map.of(), 0.0F);
        CompoundTag plainTag = plain.toTag();
        check("default layer omits crop tag", !plainTag.contains("crop"), plainTag.toString());

        // Old save without crop tag loads as NONE
        HologramSpec oldSpec = HologramSpec.create("crop_old", POS, "minecraft:stone", null, "");
        HologramSpec loadedOld = HologramSpec.fromTag(oldSpec.toTag());
        check("old save loads with HologramCrop.NONE",
                loadedOld != null && loadedOld.layers().get(0).crop().equals(HologramCrop.NONE),
                String.valueOf(loadedOld));

        // Round trip with all fields set
        HologramCrop custom = new HologramCrop(true, 0.125F, 0.875F, 0.25F, 0.75F, 0.0625F, 0.9375F, true);
        HologramSpec customSpec = oldSpec.withLayer(0, plain.withCrop(custom));
        HologramSpec rt = HologramSpec.fromTag(customSpec.toTag());
        check("crop NBT round-trip exact", rt != null && rt.layers().get(0).crop().equals(custom),
                rt == null ? "null" : String.valueOf(rt.layers().get(0).crop()));

        // Hostile / inverted / NaN clamping
        HologramCrop hostile = new HologramCrop(true, Float.NaN, 5.0F, 0.8F, 0.2F, -3.0F, Float.POSITIVE_INFINITY, false);
        check("hostile crop clamps cleanly with min <= max",
                hostile.minX() == 0.0F && hostile.maxX() == 1.0F
                        && hostile.minY() == 0.8F && hostile.maxY() == 0.8F
                        && hostile.minZ() == 0.0F && hostile.maxZ() == 1.0F,
                String.valueOf(hostile));

        // Kind support matrix
        check("supportsCrop true for geometry + flat image/text",
                HologramCrop.supports(HologramLayer.Kind.BLOCK)
                        && HologramCrop.supports(HologramLayer.Kind.STRUCTURE)
                        && HologramCrop.supports(HologramLayer.Kind.MODEL)
                        && HologramCrop.supports(HologramLayer.Kind.ENTITY)
                        && HologramCrop.supports(HologramLayer.Kind.ITEM)
                        && HologramCrop.supports(HologramLayer.Kind.IMAGE)
                        && HologramCrop.supports(HologramLayer.Kind.TEXT)
                        && !HologramCrop.supports(HologramLayer.Kind.PARTICLE)
                        && !HologramCrop.supports(HologramLayer.Kind.LENS),
                "kind matrix mismatch");
        check("is2D true only for IMAGE and TEXT",
                HologramCrop.is2D(HologramLayer.Kind.IMAGE) && HologramCrop.is2D(HologramLayer.Kind.TEXT)
                        && !HologramCrop.is2D(HologramLayer.Kind.BLOCK),
                "2D mismatch");
    }

    // ---------------------------------------------------------------- pixel helpers

    /** Pixel-difference threshold for "this pixel changed": 18 plain; packs' bloom halos and sky/TAA noise need more. */
    private static int thr = 18;
    /** Changed pixels tolerated in a region the crop removed: packs reflect the block in the floor below it (a cropped block casts a cropped reflection), halo included. A real leak is ~58000. */
    private static int pxAllow = 100;
    /** Mean abs frame-to-frame noise of the empty backdrop in the current setup. */
    private static double noiseMean;

    /**
     * Where the frames differ. The bounds ignore stray rows/columns (fewer than 6 changed pixels: packs' drifting sky at
     * the screen edge, TAA speckle), so a lone pixel far from the hologram does not stretch them.
     */
    private static Bounds diffBounds(NativeImage a, NativeImage b) {
        int count = 0;
        int w = a.getWidth(), h = a.getHeight();
        int[] cols = new int[w], rows = new int[h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (pixelDiff(a.getPixelRGBA(x, y), b.getPixelRGBA(x, y)) > thr) {
                    count++;
                    cols[x]++;
                    rows[y]++;
                }
            }
        }
        int minX = -1, maxX = -1, minY = -1, maxY = -1;
        for (int x = 0; x < w; x++)
            if (cols[x] >= 6) {
                if (minX < 0) minX = x;
                maxX = x;
            }
        for (int y = 0; y < h; y++)
            if (rows[y] >= 6) {
                if (minY < 0) minY = y;
                maxY = y;
            }
        return count == 0 || minX < 0 || minY < 0 ? new Bounds(count, 0, 0, 0, 0) : new Bounds(count, minX, maxX, minY, maxY);
    }

    private static int countDiffInRect(NativeImage a, NativeImage b, int x0, int x1, int y0, int y1) {
        int count = 0;
        int rx0 = Math.max(0, x0), rx1 = Math.min(a.getWidth() - 1, x1);
        int ry0 = Math.max(0, y0), ry1 = Math.min(a.getHeight() - 1, y1);
        for (int y = ry0; y <= ry1; y++)
            for (int x = rx0; x <= rx1; x++)
                if (pixelDiff(a.getPixelRGBA(x, y), b.getPixelRGBA(x, y)) > thr)
                    count++;
        return count;
    }

    private static double meanDiff(NativeImage a, NativeImage b) {
        return meanDiffInRect(a, b, 0, a.getWidth() - 1, 0, a.getHeight() - 1);
    }

    private static double meanDiffInRect(NativeImage a, NativeImage b, int x0, int x1, int y0, int y1) {
        long sum = 0;
        long n = 0;
        int rx0 = Math.max(0, x0), rx1 = Math.min(a.getWidth() - 1, x1);
        int ry0 = Math.max(0, y0), ry1 = Math.min(a.getHeight() - 1, y1);
        for (int y = ry0; y <= ry1; y++) {
            for (int x = rx0; x <= rx1; x++) {
                sum += pixelDiff(a.getPixelRGBA(x, y), b.getPixelRGBA(x, y));
                n++;
            }
        }
        return n == 0 ? 0.0 : (double) sum / n;
    }

    private static int pixelDiff(int p, int q) {
        int dr = Math.abs((p & 0xFF) - (q & 0xFF));
        int dg = Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF));
        int db = Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF));
        return Math.max(dr, Math.max(dg, db));
    }

    // ---------------------------------------------------------------- harness helpers

    private static void saveLayer(HologramLayer layer, float scale) {
        onServer(player -> {
            HologramSpec s = Holograms.get(player.serverLevel(), hologramId);
            if (s != null)
                Holograms.save(player.serverLevel(), s.withScale(scale).withLayers(List.of(layer)));
            return null;
        });
    }

    private static void lookFront(ServerPlayer player, double z, double targetY) {
        double dz = z - (POS.getZ() + 0.5);
        float pitch = (float) Math.toDegrees(Math.atan2(-60.0 + 1.62 - targetY, dz));
        player.teleportTo(player.serverLevel(), 0.5, -60.0, z, 180.0F, pitch);
    }

    @Nullable
    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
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

    private static Path screenshots() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    private static NativeImage grab(String name) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        try {
            Files.createDirectories(screenshots());
            img.writeToFile(screenshots().resolve(shotTag + name));
        } catch (IOException e) {
            log("info screenshot write failed: " + e);
        }
        return img;
    }

    private static void shot(String name) {
        grab(name).close();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void log(String line) {
        LOG.info("HologramCropCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        name = ctx + name;
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void finish() {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-crop-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("report", e);
        }
        Minecraft.getInstance().stop();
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
            LOG.error("HologramCropCheck crashed", t);
            check("no exception", false, t.toString());
            finish();
            index = STEPS.size();
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-cropcheck";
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

    private HologramCropCheck() {
    }
}
