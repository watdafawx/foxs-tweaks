package dev.watdafawx.foxstweaks.client.dev;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.HologramAssetScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.client.HologramTimelinePlayer;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetNetwork;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;
import dev.watdafawx.foxstweaks.hologram.asset.AssetStore;
import dev.watdafawx.foxstweaks.media.FfmpegLocator;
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
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.metadata.IIOMetadataNode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Dev-only check of IMAGE hologram layers, end to end over the in-game asset channel: a PNG with alpha, an animated
 * GIF and an FTAS frame bundle go up through {@link HologramAssets#uploadBytes} (chunks, the asset payload, the
 * server's sanitiser), the library listing, thumbnails and deletes go through the same requests the picture library
 * screen uses, and image layers are saved with the editor's own save packet. The clock is moved with the timeline
 * playhead, so the GIF must change between two times while the PNG stays put; a billboard must still face the camera
 * after the camera moves; a timeline SCALE track must grow an image layer. Unknown hashes and the per-hologram cap
 * must be refused by the server; deleting a used asset must be refused unless forced. The Creator's "Change picture"
 * swaps a part's picture in place. An mp4 is converted end to end when ffmpeg is on PATH (skipped, and said so, when
 * it is not). Last: 48 image holograms are benchmarked.
 *
 * <p>Run with {@code build.bat runHologramImageCheck} on rig. Report:
 * {@code run-hologram-image/foxstweaks-hologram-image-check.txt}, screenshots in {@code run-hologram-image/screenshots}.
 */
public final class HologramImageCheck {
    private static final Logger LOG = LogUtils.getLogger();

    /** {@code ready} is polled every tick until true (or {@code timeout} ticks pass), then {@code run} runs. */
    private record Step(int waitTicks, int timeoutTicks, @Nullable BooleanSupplier ready, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int deadline;
    private static int index;

    private static final BlockPos POS = new BlockPos(0, -60, 0);
    private static final String UNKNOWN = "ab".repeat(32);
    private static final int BENCH_COUNT = 48;
    private static final int BENCH_TICKS = 100;
    /** The server takes one upload per player per second. */
    private static final int UPLOAD_GAP_TICKS = 25;

    private static String hologramId = "";
    private static String png = "";
    private static String gif = "";
    private static String bundle = "";
    @Nullable
    private static FfmpegLocator.Ffmpeg ffmpeg;

    /** The last upload's answer: null while it runs, then the hash or "failed: reason". */
    @Nullable
    private static volatile String uploadResult;
    @Nullable
    private static volatile JsonObject listing;
    @Nullable
    private static volatile byte[] thumb;
    /** Delete answers: "" while waiting, "ok" for success, else the reason. */
    private static volatile String deleteResult = "";

    private static int imageTimeEarly;
    private static int magentaFront;
    private static int gifFront;
    private static final List<Long> PASSES = new ArrayList<>();
    private static boolean recording;
    @Nullable
    private static HologramLayer beforeReplace;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramImageCheck::onTick);
        NeoForge.EVENT_BUS.addListener(HologramImageCheck::onFrame);
        scenario();
    }

    // ---------------------------------------------------------------- the scenario

    private static void scenario() {
        add(40, () -> onServer(player -> {
            player.serverLevel().setDayTime(6000);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            look(player, 0.5, 5.5, 180.0F);
            HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
            hologramId = spec == null ? "" : spec.id();
            return null;
        }));
        add(4, () -> {
            check("hologram created", !hologramId.isEmpty(), "none");
            HologramSpec plain = serverSpec();
            check("a save without image layers round-trips unchanged (old saves)",
                    plain != null && plain.equals(HologramSpec.fromTag(plain.toTag())), String.valueOf(plain));
            check("client has the asset channel", HologramAssets.available(), "no channel");
            upload("dot.png", pngWithAlpha(), AssetPayload.MODE_IMAGE);
        });

        // ---- uploads over the asset channel ----
        waitUpload(() -> {
            png = takeUpload();
            check("PNG with alpha uploaded over the asset channel", AssetFrames.validId(png), png);
        });
        add(UPLOAD_GAP_TICKS, () -> upload("flip.gif", gifTwoFrames(), AssetPayload.MODE_IMAGE));
        waitUpload(() -> {
            gif = takeUpload();
            check("animated GIF uploaded over the asset channel", AssetFrames.validId(gif), gif);
            AssetStore.Metadata meta = metadata(gif);
            check("GIF kept both frames", meta != null && meta.frameCount() == 2, String.valueOf(meta));
        });
        add(UPLOAD_GAP_TICKS, () -> upload("frames.ftas", ftasBundle(), AssetPayload.MODE_IMAGE));
        waitUpload(() -> {
            bundle = takeUpload();
            check("FTAS frame bundle accepted (what the import fitter sends)", AssetFrames.validId(bundle), bundle);
            AssetStore.Metadata meta = metadata(bundle);
            check("bundle frames keep their count", meta != null && meta.frameCount() == 3, String.valueOf(meta));
        });
        add(UPLOAD_GAP_TICKS, () -> {
            ffmpeg = FfmpegLocator.server().find().orElse(null);
            Boolean serverVideo = AssetNetwork.ffmpegAvailable();
            log("info ffmpeg: " + (ffmpeg == null ? "not found" : ffmpeg) + ", server says video=" + serverVideo);
            if (ffmpeg != null && Boolean.TRUE.equals(serverVideo)) {
                upload("clip.mp4", makeMp4(), AssetPayload.MODE_VIDEO);
            } else {
                log("SKIP mp4 converted end to end: ffmpeg is not on PATH here");
                // Without ffmpeg the server must refuse a raw video instead of storing it.
                upload("clip.mp4", new byte[4096], AssetPayload.MODE_VIDEO);
            }
        });
        waitUpload(() -> {
            String result = takeUpload();
            if (ffmpeg != null && Boolean.TRUE.equals(AssetNetwork.ffmpegAvailable())) {
                check("mp4 converted by ffmpeg end to end", AssetFrames.validId(result), result);
                AssetStore.Metadata meta = metadata(result);
                check("converted video has frames", meta != null && meta.frameCount() > 1, String.valueOf(meta));
            } else {
                check("raw video refused when the server cannot convert it", !AssetFrames.validId(result), result);
            }
            listing = null;
            HologramAssets.requestListing(0, page -> listing = page);
        });

        // ---- the library listing and thumbnails ----
        add(2, 100, () -> listing != null, () -> {
            JsonObject page = listing;
            boolean both = false;
            boolean deletable = false;
            int used = -1;
            String owner = "";
            if (page != null && page.has("entries")) {
                int found = 0;
                for (JsonElement e : page.getAsJsonArray("entries")) {
                    JsonObject o = e.getAsJsonObject();
                    String id = o.get("id").getAsString();
                    if (id.equals(png) || id.equals(gif))
                        found++;
                    if (id.equals(png)) {
                        used = o.get("used").getAsInt();
                        owner = o.has("owner") ? o.get("owner").getAsString() : "";
                    }
                    if (id.equals(bundle))
                        deletable = o.has("canDelete") && o.get("canDelete").getAsBoolean();
                }
                both = found == 2;
            }
            check("library lists both uploads", both, String.valueOf(page));
            check("library entry says who uploaded it and that nothing uses it yet", used == 0 && !owner.isEmpty(),
                    "used " + used + " owner " + owner);
            check("library says this player may upload", page != null && page.has("canUpload")
                    && page.get("canUpload").getAsBoolean(), String.valueOf(page));
            check("library marks the uploader's own picture deletable", deletable, String.valueOf(page));
            thumb = null;
            HologramAssets.thumbnail(png, bytes -> thumb = bytes);
        });
        add(2, 200, () -> thumb != null, () -> {
            check("thumbnail arrives as PNG bytes", isPng(thumb), thumb == null ? "null" : thumb.length + " bytes");
            thumb = null;
            HologramAssets.thumbnail(bundle, bytes -> thumb = bytes);
        });

        // ---- JPEG frames (every converted video) decode in game: thumbnail and texture ----
        add(2, 200, () -> thumb != null && HologramAssets.texture(bundle, 0) != null, () -> {
            check("JPEG-frame bundle gets a thumbnail", isPng(thumb), thumb == null ? "null" : thumb.length + " bytes");
            check("JPEG-frame bundle decodes to a texture", HologramAssets.texture(bundle, 0) != null, bundle);
            deleteResult = "";
            HologramAssets.requestDelete(bundle, false, reason -> deleteResult = reason == null ? "ok" : reason);
        });

        // ---- deletes from the library ----
        add(2, 100, () -> !deleteResult.isEmpty(), () -> {
            check("unused picture deleted through the library request", "ok".equals(deleteResult), deleteResult);
            check("deleted picture is gone from the server's store", metadata(bundle) == null, bundle);
            deleteResult = "";
            HologramAssets.requestDelete("0".repeat(64), false, reason -> deleteResult = reason == null ? "ok" : reason);
        });
        add(2, 100, () -> !deleteResult.isEmpty(), () ->
                check("deleting a missing picture answers with a reason", !"ok".equals(deleteResult), deleteResult));

        // ---- refused input ----
        add(4, () -> {
            HologramSpec stored = serverSpec();
            HologramSpec bad = stored == null ? null : stored.withLayers(List.of(HologramLayer.image(UNKNOWN, 0.3F)));
            String problem = bad == null ? null : onServer(p -> HologramNetwork.imageProblem(p.server, bad));
            check("server names the unknown asset", problem != null && problem.contains("library"), String.valueOf(problem));
            if (bad != null)
                HologramNetwork.sendSave(bad);
        });
        add(20, () -> {
            HologramSpec stored = serverSpec();
            check("save with an unknown hash refused by the server", stored != null
                    && stored.layers().stream().noneMatch(l -> l.kind() == HologramLayer.Kind.IMAGE), String.valueOf(stored));
        });

        // ---- real image layers with a timeline, saved through the editor's save packet ----
        add(4, () -> {
            HologramSpec stored = serverSpec();
            if (stored != null)
                HologramNetwork.sendSave(imageSpec(stored));
        });
        add(20, () -> {
            HologramSpec stored = serverSpec();
            boolean images = stored != null && stored.layers().size() == 2
                    && stored.layers().get(0).id().equals(png) && stored.layers().get(1).id().equals(gif);
            check("server stored both image layers", images, String.valueOf(stored));
            check("server kept the image settings", stored != null && stored.layers().size() == 2
                    && stored.layers().get(1).image().billboard() == HologramImage.Billboard.FACE
                    && Math.abs(stored.layers().get(0).image().width() - 1.5F) < 1e-4
                    && !stored.layers().get(0).image().doubleSided(), String.valueOf(stored));
            check("timeline on an image layer stored", stored != null && stored.timeline() != null
                    && stored.timeline().tracks().size() == 1, String.valueOf(stored == null ? null : stored.timeline()));
            check("image layers survive the NBT round trip", stored != null && stored.equals(HologramSpec.fromTag(stored.toTag())),
                    "differs");
            AssetStore.Metadata pngMeta = metadata(png);
            check("saving retains both assets", pngMeta != null && pngMeta.references() == 1
                    && metadata(gif) != null && metadata(gif).references() == 1, String.valueOf(pngMeta));
            openEditor();
        });

        // ---- the Creator: images load, the playhead drives the animation ----
        add(20, () -> {
            HologramScreen editor = HologramScreen.devEditorOn(Minecraft.getInstance().screen);
            check("edit opens the Creator", editor != null, String.valueOf(Minecraft.getInstance().screen));
            List<HologramLayer> ls = editor == null ? List.of() : editor.current().layers();
            check("two image layers reach the editor", ls.size() == 2 && ls.stream().allMatch(l -> l.kind() == HologramLayer.Kind.IMAGE),
                    String.valueOf(ls));
            HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 0.1);
        });
        add(10, () -> {
            imageTimeEarly = HologramRenderer.lastImageTimeMillis();
            HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 0.6);
        });
        add(10, () -> {
            int late = HologramRenderer.lastImageTimeMillis();
            check("the playhead drives the animation (paused at 0.1 s, then 0.6 s)",
                    Math.abs(imageTimeEarly - 100) <= 20 && Math.abs(late - 600) <= 20, imageTimeEarly + " ms, then " + late + " ms");
            check("image texture loaded in the editor view", HologramRenderer.lastImageLoaded(), "placeholder only");
            guiScale(2);
        });
        add(10, () -> shot("image-creator.png"));

        // ---- Change picture: swaps a part's picture in place ----
        add(2, () -> {
            HologramCreatorScreen c = Minecraft.getInstance().screen instanceof HologramCreatorScreen s ? s : null;
            check("Creator on screen", c != null, String.valueOf(Minecraft.getInstance().screen));
            if (c == null)
                return;
            c.devSelectLayer(0);
            beforeReplace = c.editor().current().layers().get(0);
        });
        add(4, () -> {
            HologramCreatorScreen c = Minecraft.getInstance().screen instanceof HologramCreatorScreen s ? s : null;
            boolean clicked = c != null && c.devClick("Simple change: Change picture", 0);
            check("dock offers Change picture on an image part", clicked, c == null ? "no Creator" : String.valueOf(c.devTooltips()));
        });
        add(6, () -> {
            HologramAssetScreen lib = Minecraft.getInstance().screen instanceof HologramAssetScreen a ? a : null;
            check("Change picture opens the library in replace mode", lib != null && lib.devReplacer(),
                    String.valueOf(Minecraft.getInstance().screen));
            if (lib != null)
                lib.devReplace(gif, false);
        });
        add(4, () -> {
            HologramScreen editor = HologramScreen.devEditorOn(Minecraft.getInstance().screen);
            check("library returns to the Creator", editor != null, String.valueOf(Minecraft.getInstance().screen));
            HologramLayer after = editor == null ? null : editor.current().layers().get(0);
            HologramLayer was = beforeReplace;
            check("part now shows the new picture", after != null && after.id().equals(gif), String.valueOf(after));
            check("part keeps its place, size and id", after != null && was != null && after.uid().equals(was.uid())
                    && after.offsetX() == was.offsetX() && after.offsetY() == was.offsetY()
                    && Math.abs(after.image().width() - was.image().width()) < 1e-4, was + " -> " + after);
            check("still two parts", editor != null && editor.current().layers().size() == 2, "count changed");
            // Leave without saving: the rest of the check wants the PNG back.
            if (editor != null)
                editor.cancelAndClose();
        });
        add(10, () -> {
            HologramSpec stored = serverSpec();
            check("Cancel keeps the saved picture", stored != null && stored.layers().size() == 2
                    && stored.layers().get(0).id().equals(png), String.valueOf(stored));
            check("editor closed", Minecraft.getInstance().screen == null, String.valueOf(Minecraft.getInstance().screen));
        });

        // ---- server rules ----
        add(4, () -> {
            command("foxstweaks asset delete " + png);
            AssetStore.Metadata meta = metadata(png);
            check("deleting an asset in use is refused", meta != null, "deleted");
            HologramSpec stored = serverSpec();
            List<HologramLayer> many = new ArrayList<>();
            for (int i = 0; i < 9; i++)
                many.add(HologramLayer.image(png, i));
            String problem = stored == null ? null : onServer(p -> HologramNetwork.imageProblem(p.server, stored.withLayers(many)));
            check("nine image layers refused (cap 8)", problem != null && problem.contains("too many"), String.valueOf(problem));
            ServerConfig.HOLOGRAM_IMAGE_MAX_LAYERS.set(12);
            String allowed = stored == null ? "?" : onServer(p -> HologramNetwork.imageProblem(p.server, stored.withLayers(many)));
            check("raising hologramImageMaxLayers lets nine through", allowed == null, String.valueOf(allowed));
            ServerConfig.HOLOGRAM_IMAGE_MAX_LAYERS.set(8);
        });

        // ---- screenshots: the clock, the billboard, the timeline scale ----
        add(4, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.hideGui = true;
            HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 0.1);
        });
        add(20, () -> shot("image-front-t0.1.png"));
        add(6, () -> HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 0.6));
        add(10, () -> shot("image-front-t0.6.png"));
        add(6, () -> {
            int[] a = colours("image-front-t0.1.png");
            int[] b = colours("image-front-t0.6.png");
            log(String.format(Locale.ROOT, "info front t=0.1 magenta %d red %d blue %d; t=0.6 magenta %d red %d blue %d",
                    a[0], a[1], a[2], b[0], b[1], b[2]));
            check("GIF shows its first frame at 0.1 s and its second at 0.6 s",
                    a[1] > 300 && a[2] < a[1] / 10 && b[2] > 300 && b[1] < b[2] / 10, "see info line");
            check("PNG is the same picture at both times", a[0] > 300 && Math.abs(a[0] - b[0]) <= a[0] / 20, a[0] + " vs " + b[0]);
            magentaFront = a[0];
            gifFront = a[1];
            check("PNG alpha is honoured (round dot, transparent corners)", alphaRespected("image-front-t0.1.png"), "square");
            onServer(player -> {
                look(player, 5.5, 0.5, 90.0F);
                return null;
            });
            HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 0.1);
        });
        add(30, () -> shot("image-side-t0.1.png"));
        add(6, () -> {
            int[] side = colours("image-side-t0.1.png");
            log(String.format(Locale.ROOT, "info side magenta %d red %d blue %d", side[0], side[1], side[2]));
            check("fixed PNG is edge-on from the side", side[0] < magentaFront / 5, side[0] + " vs front " + magentaFront);
            check("billboard GIF still faces the camera after it moved", side[1] > gifFront / 2, side[1] + " vs front " + gifFront);
            onServer(player -> {
                look(player, 0.5, 5.5, 180.0F);
                return null;
            });
        });
        add(30, () -> HologramTimelinePlayer.setPlayhead(hologramId, HologramTimelinePlayer.PlayheadMode.PAUSE, 2.0));
        add(10, () -> shot("image-front-t2.png"));
        add(6, () -> {
            int[] grown = colours("image-front-t2.png");
            int gifPixels = grown[1] + grown[2];
            log(String.format(Locale.ROOT, "info t=2 (scale 2) magenta %d red %d blue %d", grown[0], grown[1], grown[2]));
            check("timeline SCALE track grows the image layer (2x at 2 s)", gifPixels > gifFront * 2.5, gifPixels + " vs " + gifFront);
            check("PNG without a track keeps its size", Math.abs(grown[0] - magentaFront) <= magentaFront / 10,
                    grown[0] + " vs " + magentaFront);
            HologramTimelinePlayer.clearPlayhead();
        });


        // ---- force delete: a used picture goes only when forced ----
        add(UPLOAD_GAP_TICKS, () -> upload("spare.png", pngWithAlpha(), AssetPayload.MODE_IMAGE));
        waitUpload(() -> {
            String spare = takeUpload();
            check("same bytes dedupe to the same asset", spare.equals(png), spare + " vs " + png);
            deleteResult = "";
            HologramAssets.requestDelete(png, false, reason -> deleteResult = reason == null ? "ok" : reason);
        });
        add(2, 100, () -> !deleteResult.isEmpty(), () -> {
            check("library delete of a used picture is refused with 'Used by'", deleteResult.startsWith("Used by"), deleteResult);
            deleteResult = "";
            HologramAssets.requestDelete(png, true, reason -> deleteResult = reason == null ? "ok" : reason);
        });
        add(2, 100, () -> !deleteResult.isEmpty(), () -> {
            check("forced delete of a used picture goes through", "ok".equals(deleteResult), deleteResult);
            check("forced delete removed it from the store", metadata(png) == null, png);
            HologramSpec stored = serverSpec();
            check("the hologram keeps its (now empty) layer", stored != null && stored.layers().size() == 2, String.valueOf(stored));
        });

        // ---- benchmark: 48 image holograms ----
        add(4, () -> onServer(player -> {
            look(player, 0.5, 13.5, 180.0F);
            for (int i = 0; i < BENCH_COUNT; i++) {
                BlockPos pos = new BlockPos(-14 + (i % 8) * 4, -59, 6 - (i / 8) * 3);
                HologramSpec spec = Holograms.create(player.serverLevel(), pos, Blocks.STONE.defaultBlockState(), player);
                if (spec != null)
                    Holograms.save(player.serverLevel(), spec.withLayers(List.of(HologramLayer.image(gif, 0.0F)
                            .withImage(HologramImage.DEFAULT.withBillboard(HologramImage.Billboard.FACE)))));
            }
            return null;
        }));
        add(60, () -> {
            shot("image-bench.png");
            PASSES.clear();
            recording = true;
        });
        add(BENCH_TICKS, () -> {
            recording = false;
            List<Long> sorted = new ArrayList<>(PASSES);
            sorted.sort(null);
            double avg = sorted.stream().mapToLong(Long::longValue).average().orElse(0) / 1000.0;
            double median = sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2) / 1000.0;
            log(String.format(Locale.ROOT, "perf %d image holograms: pass %.0f us/frame avg, %.0f us median, %d frames (%.1f us each)",
                    BENCH_COUNT, avg, median, sorted.size(), avg / BENCH_COUNT));
            check("48 image holograms draw in under 2 ms per frame", !sorted.isEmpty() && avg < 2000.0,
                    String.format(Locale.ROOT, "%.0f us", avg));
            AssetStore.Metadata meta = metadata(gif);
            check("48 more layers retain the GIF", meta != null && meta.references() == 1 + BENCH_COUNT, String.valueOf(meta));
            Minecraft.getInstance().options.hideGui = false;
        });

        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-image-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static void openEditor() {
        Minecraft.getInstance().options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
        Minecraft.getInstance().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command("foxstweaks hologram edit " + hologramId);
    }

    // ---------------------------------------------------------------- uploads over the asset channel

    private static void upload(String name, byte[] bytes, int mode) {
        uploadResult = null;
        try {
            HologramAssets.uploadBytes(name, bytes, mode, new HologramAssets.UploadListener() {
                @Override
                public void progress(int percent, String stage) {
                }

                @Override
                public void done(boolean ok, String message) {
                    uploadResult = ok ? message : "failed: " + message;
                }
            });
        } catch (IOException e) {
            uploadResult = "refused: " + e.getMessage();
        }
    }

    /** Waits for the running upload, then runs {@code then}. */
    private static void waitUpload(Runnable then) {
        add(2, 1800, () -> uploadResult != null, then);
    }

    private static String takeUpload() {
        String r = uploadResult;
        uploadResult = null;
        return r == null ? "timed out" : r;
    }

    private static boolean isPng(@Nullable byte[] b) {
        return b != null && b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    // ---------------------------------------------------------------- fixtures

    /** 64x64, a magenta dot on a transparent background. */
    private static byte[] pngWithAlpha() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                double dx = x - 31.5, dy = y - 31.5;
                if (dx * dx + dy * dy <= 30 * 30)
                    img.setRGB(x, y, 0xFFFF00FF);
            }
        }
        return encode(img, "PNG");
    }

    /** Two 64x64 frames, red then blue, half a second each. */
    private static byte[] gifTwoFrames() {
        var writer = ImageIO.getImageWritersByFormatName("gif").next();
        var out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            for (int color : new int[] { 0xFFFF0000, 0xFF0000FF }) {
                BufferedImage pic = solid(64, 64, color);
                var meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(pic), null);
                var root = (IIOMetadataNode) meta.getAsTree("javax_imageio_gif_image_1.0");
                var control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
                control.setAttribute("delayTime", "50");
                meta.setFromTree("javax_imageio_gif_image_1.0", root);
                writer.writeToSequence(new IIOImage(pic, null, meta), null);
            }
            writer.endWriteSequence();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** What the browser's WebCodecs fallback builds: FTAS with three JPEG frames. */
    private static byte[] ftasBundle() {
        List<byte[]> frames = new ArrayList<>();
        for (int color : new int[] { 0xFF20C040, 0xFFE0C020, 0xFF2040E0 }) {
            BufferedImage rgb = new BufferedImage(64, 36, BufferedImage.TYPE_INT_RGB);
            var g = rgb.createGraphics();
            g.setColor(new java.awt.Color(color, true));
            g.fillRect(0, 0, 64, 36);
            g.dispose();
            frames.add(encode(rgb, "JPEG"));
        }
        try {
            return new AssetFrames(frames, List.of(100, 100, 100), 64, 36).encode();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static byte[] makeMp4() {
        try {
            Path dir = Files.createTempDirectory("foxstweaks-image-check");
            Path out = dir.resolve("clip.mp4");
            Process p = new ProcessBuilder(ffmpeg.path().toString(), "-hide_banner", "-loglevel", "error", "-f", "lavfi",
                    "-i", "testsrc=size=160x90:rate=10", "-t", "2", "-pix_fmt", "yuv420p", "-y", out.toString())
                    .redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0)
                throw new IOException("ffmpeg could not make the test clip");
            byte[] bytes = Files.readAllBytes(out);
            Files.deleteIfExists(out);
            Files.deleteIfExists(dir);
            return bytes;
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BufferedImage solid(int w, int h, int color) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setColor(new java.awt.Color(color, true));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return img;
    }

    private static byte[] encode(BufferedImage img, String format) {
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, format, out);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- specs

    /**
     * {@code base} with two image layers: the PNG fixed, single-sided, 1.5 wide at the left; the GIF a 1.25-wide
     * billboard to the right and nearer the south side, with a SCALE track (1 until 1 s, then up to 2 at 2 s).
     */
    private static HologramSpec imageSpec(HologramSpec base) {
        HologramLayer first = HologramLayer.image(png, 0.3F)
                .withImage(HologramImage.DEFAULT.withSize(1.5F, 0.0F).withDoubleSided(false))
                .withOffset(-1.2F, 0.3F, 0.0F).withFullbright(true).withUid("png");
        HologramLayer second = HologramLayer.image(gif, 0.3F)
                .withImage(HologramImage.DEFAULT.withSize(1.25F, 0.0F).withBillboard(HologramImage.Billboard.FACE))
                .withOffset(1.4F, 0.3F, 2.0F).withFullbright(true).withUid("gif");
        HologramTimeline timeline = new HologramTimeline(2.0F, HologramTimeline.Mode.ONCE, HologramEffect.Trigger.ALWAYS,
                List.of(new HologramTimeline.Track(HologramTimeline.TargetKind.LAYER, "gif", HologramTimeline.Prop.SCALE, 0,
                        List.of(HologramTimeline.Key.linear(0, 1), HologramTimeline.Key.linear(1, 1),
                                HologramTimeline.Key.linear(2, 2)))));
        return base.withLayers(List.of(first, second)).withTimeline(timeline);
    }

    // ---------------------------------------------------------------- screenshots

    /** Pixel counts of {magenta, red, blue}; emissive quads still get the entity shader's face shading. */
    private static int[] colours(String name) {
        int[] counts = new int[3];
        try (InputStream in = Files.newInputStream(screenshots().resolve(name)); NativeImage img = NativeImage.read(in)) {
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int p = img.getPixelRGBA(x, y);
                    int r = p & 0xFF, g = (p >> 8) & 0xFF, b = (p >> 16) & 0xFF;
                    if (r > 120 && b > 120 && g < 50)
                        counts[0]++;
                    else if (r > 120 && g < 50 && b < 50)
                        counts[1]++;
                    else if (b > 120 && r < 50 && g < 50)
                        counts[2]++;
                }
            }
        } catch (IOException e) {
            log("info screenshot read failed: " + e);
        }
        return counts;
    }

    /** The dot's bounding box must be about pi/4 full: a square would mean alpha was dropped. */
    private static boolean alphaRespected(String name) {
        try (InputStream in = Files.newInputStream(screenshots().resolve(name)); NativeImage img = NativeImage.read(in)) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1, count = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int p = img.getPixelRGBA(x, y);
                    int r = p & 0xFF, g = (p >> 8) & 0xFF, b = (p >> 16) & 0xFF;
                    if (r > 120 && b > 120 && g < 50) {
                        count++;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            if (count < 100)
                return false;
            double fill = count / (double) ((maxX - minX + 1) * (maxY - minY + 1));
            log(String.format(Locale.ROOT, "info PNG dot fills %.2f of its box (circle 0.79, square 1.00)", fill));
            return fill > 0.6 && fill < 0.9;
        } catch (IOException e) {
            return false;
        }
    }

    private static Path screenshots() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void guiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void onFrame(RenderLevelStageEvent event) {
        if (recording && event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL)
            PASSES.add(HologramRenderer.lastPassNanos());
    }

    // ---------------------------------------------------------------- server helpers

    /** Stands the player at (x, -60, z) facing {@code yaw}, looking down at the hologram's middle. */
    private static void look(ServerPlayer player, double x, double z, float yaw) {
        double dx = POS.getX() + 0.5 - x, dz = POS.getZ() + 0.5 - z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float pitch = (float) Math.toDegrees(Math.atan2(-60.0 + 1.62 - (POS.getY() + 0.8), dist));
        player.teleportTo(player.serverLevel(), x, -60.0, z, yaw, pitch);
    }

    @Nullable
    private static HologramSpec serverSpec() {
        return onServer(player -> Holograms.get(player.serverLevel(), hologramId));
    }

    @Nullable
    private static AssetStore.Metadata metadata(String id) {
        return onServer(player -> {
            try {
                return AssetNetwork.store(player.server).info(id);
            } catch (IOException e) {
                return null;
            }
        });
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

    // ---------------------------------------------------------------- harness

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, 0, null, run));
    }

    private static void add(int waitTicks, int timeoutTicks, BooleanSupplier ready, Runnable run) {
        STEPS.add(new Step(waitTicks, timeoutTicks, ready, run));
    }

    private static void log(String line) {
        LOG.info("HologramImageCheck {}", line);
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
            arm();
        if (tick < nextAt)
            return;

        Step step = STEPS.get(index);
        if (step.ready != null && !step.ready.getAsBoolean()) {
            if (tick < deadline)
                return;
            check("step " + index + " became ready in time", false, "timed out");
        }
        index++;
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramImageCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            arm();
    }

    private static void arm() {
        Step next = STEPS.get(index);
        nextAt = tick + next.waitTicks;
        deadline = nextAt + next.timeoutTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-imagecheck";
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

    private HologramImageCheck() {
    }
}