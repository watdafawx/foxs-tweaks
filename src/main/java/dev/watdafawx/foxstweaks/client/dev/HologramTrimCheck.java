package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramAssetScreen;
import dev.watdafawx.foxstweaks.client.HologramCamera;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramTrimScreen;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetNetwork;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;
import dev.watdafawx.foxstweaks.hologram.asset.AssetStore;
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

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadataNode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only end-to-end check of in-game animation trimming and the restyled picture library:
 * imports a 16 s GIF (red 0-5s, green 5-10s, blue 10-16s) longer than the 10 s server cap,
 * trims it to the green middle range [6.0s, 9.0s) via {@link HologramTrimScreen}, uploads,
 * and asserts on the integrated server that the stored asset's frame count, duration and first
 * frame match the trimmed window rather than the untrimmed red start. Also tests explicit Trim +
 * Cancel on a short 3 s GIF and screenshots both screens at GUI scales 2-4 (1920x1080).
 *
 * <p>Run on rig with {@code build.bat runHologramTrimCheck}. Report:
 * {@code run-hologram-trim/foxstweaks-hologram-trim-check.txt}, screenshots in {@code run-hologram-trim/screenshots/}.
 */
public final class HologramTrimCheck {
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
    private static Path longGif;
    private static Path shortGif;
    private static int countBeforeTrim;
    private static int countBeforeCancel;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTrimCheck::onTick);
        scenario();
    }

    private static void scenario() {
        add(30, () -> {
            // Resize window to 1920x1080 so GUI scales 2, 3 and 4 are all real.
            var mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                LOG.warn("could not resize the window", t);
            }
            mc.resizeDisplay();
            onServer(player -> {
                player.serverLevel().setDayTime(6000);
                player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
                hologramId = spec == null ? "" : spec.id();
                return null;
            });
            check("hologram created", !hologramId.isEmpty(), "none");

            // Protocol trim encoding round-trip + malformed guard
            byte[] enc = AssetPayload.encodeTrim(2500, 3500);
            int[] dec = AssetPayload.decodeTrim(enc);
            check("AssetPayload trim round-trips", dec != null && dec[0] == 2500 && dec[1] == 3500,
                    dec == null ? "null" : dec[0] + "," + dec[1]);
            check("AssetPayload empty trim encodes to 0 bytes", AssetPayload.encodeTrim(0, 0).length == 0, "");
            check("AssetPayload rejects malformed trim bytes", AssetPayload.decodeTrim(new byte[] { 1, 2, 3 }) == null, "");
        });

        add(6, () -> {
            guiScale(2);
            HologramEditorPrefs.setGuiScale(0);
            onServer(player -> {
                // Opened as a new hologram, the way the wand does: the "edit" command skips the start cards.
                Holograms.list(player.serverLevel()).stream().filter(s -> s.id().equals(hologramId)).findFirst()
                        .ifPresent(s -> dev.watdafawx.foxstweaks.hologram.HologramNetwork.openEditor(player, s, true));
                return null;
            });
        });

        add(15, () -> {
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof HologramCreatorScreen c) {
                c.devClick("Start: Picture or 3D", 0);
            }
            check("HologramAssetScreen opened", mc.screen instanceof HologramAssetScreen, String.valueOf(mc.screen));
        });

        // Wait for library listing + write the 16s colour-coded GIF (red 0-5s, green 5-10s, blue 10-16s)
        add(30, () -> {
            var s = assetScreen();
            check("library listing arrived", s != null && !s.devLoading(), s == null ? "no screen" : "loading");
            try {
                Path dir = Minecraft.getInstance().gameDirectory.toPath();
                longGif = dir.resolve("foxstweaks-trim-long.gif");
                writeColorBandGif(longGif, 32, 500); // 16.0 s total
                shortGif = dir.resolve("foxstweaks-trim-short.gif");
                writeColorBandGif(shortGif, 6, 500); // 3.0 s total
            } catch (IOException e) {
                check("test GIFs written", false, e.toString());
                return;
            }
            if (s != null) {
                countBeforeTrim = s.devAssetCount();
                s.devImport(longGif.toString());
            }
        });

        // Auto-open HologramTrimScreen because 16s > 10s server maxSeconds
        add(50, () -> {
            var trim = trimScreen();
            check("16s GIF opens HologramTrimScreen automatically", trim != null, String.valueOf(Minecraft.getInstance().screen));
            if (trim == null)
                return;
            check("trim screen reads 16s duration", trim.devTotalMs() == 16000, "totalMs=" + trim.devTotalMs());
            check("trim screen caps initial length to 10s", trim.devStartMs() == 0 && trim.devLengthMs() == 10000,
                    "start=" + trim.devStartMs() + " len=" + trim.devLengthMs());
            check("studio camera stays active under trim screen", HologramCamera.isActive(), "inactive");
            check("initial start preview shows frame 0", trim.devStartFrameIndex() == 0, "idx=" + trim.devStartFrameIndex());
        });

        // Screenshots of HologramTrimScreen at GUI scales 2, 3, 4
        add(6, () -> shot("trim-s2-initial.png"));
        add(2, () -> guiScale(3));
        add(8, () -> {
            check("trim GUI scale 3 active", Minecraft.getInstance().getWindow().getGuiScale() == 3.0,
                    "scale=" + Minecraft.getInstance().getWindow().getGuiScale());
            shot("trim-s3-initial.png");
        });
        add(2, () -> guiScale(4));
        add(8, () -> {
            check("trim GUI scale 4 active", Minecraft.getInstance().getWindow().getGuiScale() == 4.0,
                    "scale=" + Minecraft.getInstance().getWindow().getGuiScale());
            shot("trim-s4-initial.png");
        });
        add(2, () -> guiScale(2));

        // Drag sliders via real mouse path, then set exact middle range [6.0s, 9.0s) (all GREEN frames)
        add(6, () -> {
            var trim = trimScreen();
            if (trim == null)
                return;
            boolean draggedStart = trim.devDrag("Start time", 0.5);
            check("Start slider drags via mouse", draggedStart && trim.devStartMs() > 0,
                    "dragged=" + draggedStart + " start=" + trim.devStartMs());
            boolean draggedLen = trim.devDrag("Clip length", 0.3);
            check("Length slider drags via mouse", draggedLen && trim.devLengthMs() < 10000,
                    "dragged=" + draggedLen + " len=" + trim.devLengthMs());

            // Exact middle window: 6.0s .. 9.0s (frames 12..17, all pure green)
            trim.devSetRange(6000, 3000);
            check("middle range applied (6.0s, 3.0s)", trim.devStartMs() == 6000 && trim.devLengthMs() == 3000,
                    "start=" + trim.devStartMs() + " len=" + trim.devLengthMs());
            check("preview frames moved into middle range",
                    trim.devStartFrameIndex() == 12 && trim.devEndFrameIndex() == 17,
                    "startIdx=" + trim.devStartFrameIndex() + " endIdx=" + trim.devEndFrameIndex());
        });
        add(6, () -> shot("trim-s2-middle.png"));

        // Click Upload on HologramTrimScreen
        add(4, () -> {
            var trim = trimScreen();
            boolean clicked = trim != null && trim.devClick("Upload");
            check("Upload button clicked on trim screen", clicked, String.valueOf(Minecraft.getInstance().screen));
            check("returned to HologramAssetScreen after Upload", assetScreen() != null,
                    String.valueOf(Minecraft.getInstance().screen));
        });

        // Wait for upload + listing reload, then inspect the stored asset on the integrated server
        add(100, () -> {
            var s = assetScreen();
            check("trimmed GIF uploaded and listed", s != null && s.devAssetCount() > countBeforeTrim,
                    s == null ? "no screen" : "before=" + countBeforeTrim + " count=" + s.devAssetCount() + " status=" + s.devStatus());
            if (s == null || s.devFirstAssetId() == null)
                return;
            String id = s.devFirstAssetId();
            AssetStore.Metadata meta = onServer(p -> {
                try {
                    return AssetNetwork.store(p.server).info(id);
                } catch (IOException e) {
                    return null;
                }
            });
            check("stored trimmed asset exists as ANIMATION", meta != null && "ANIMATION".equals(meta.type()),
                    String.valueOf(meta));
            if (meta != null) {
                int durMs = 0;
                for (int d : meta.delays())
                    durMs += d;
                check("stored frame count matches 3.0s trim (6 frames)", meta.frameCount() == 6,
                        "frames=" + meta.frameCount() + " delays=" + meta.delays());
                check("stored duration matches 3.0s trim", durMs >= 2500 && durMs <= 3500,
                        "durMs=" + durMs);
            }
            // Independent pixel oracle: decode stored frame 0 and compare against untrimmed frame 0 (red)
            int storedRgb = onServer(p -> {
                try {
                    byte[] blob = AssetNetwork.store(p.server).read(id);
                    AssetFrames af = AssetFrames.bundle(blob);
                    BufferedImage frame0 = ImageIO.read(new ByteArrayInputStream(af.frames().getFirst()));
                    return frame0.getRGB(frame0.getWidth() / 2, frame0.getHeight() / 2);
                } catch (IOException e) {
                    return 0;
                }
            });
            int r = (storedRgb >> 16) & 0xFF;
            int g = (storedRgb >> 8) & 0xFF;
            int b = storedRgb & 0xFF;
            check("stored first frame differs from untrimmed red and matches trimmed green band",
                    g > 160 && r < 90 && b < 90,
                    String.format("rgb=#%06X", storedRgb & 0xFFFFFF));
        });

        // Screenshots of restyled HologramAssetScreen with animated tile at GUI scales 2, 3, 4
        add(14, () -> shot("assets-s2.png"));
        add(2, () -> guiScale(3));
        add(10, () -> shot("assets-s3.png"));
        add(2, () -> guiScale(4));
        add(10, () -> shot("assets-s4.png"));
        add(2, () -> guiScale(2));

        // Explicit Trim button on a SHORT 3s GIF (under cap) + Cancel
        add(8, () -> {
            var s = assetScreen();
            if (s != null) {
                countBeforeCancel = s.devAssetCount();
                s.devImportTrim(shortGif.toString());
            }
        });
        add(40, () -> {
            var trim = trimScreen();
            check("explicit Trim opens trimmer even for short 3s GIF", trim != null && trim.devTotalMs() == 3000,
                    trim == null ? String.valueOf(Minecraft.getInstance().screen) : "totalMs=" + trim.devTotalMs());
            if (trim != null) {
                boolean cancelled = trim.devClick("Cancel");
                check("Cancel returns to HologramAssetScreen", cancelled && assetScreen() != null,
                        "clicked=" + cancelled + " screen=" + Minecraft.getInstance().screen);
            }
        });
        add(20, () -> {
            var s = assetScreen();
            check("Cancel did not upload anything", s != null && s.devAssetCount() == countBeforeCancel
                    && "Trim cancelled.".equals(s.devStatus()),
                    s == null ? "no screen" : "count=" + s.devAssetCount() + " status=" + s.devStatus());
            cleanupFiles();
            finish();
        });
    }

    private static void writeColorBandGif(Path out, int frames, int delayMs) throws IOException {
        ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
        try (var os = ImageIO.createImageOutputStream(out.toFile())) {
            w.setOutput(os);
            w.prepareWriteSequence(null);
            int delayCs = Math.max(1, delayMs / 10);
            for (int f = 0; f < frames; f++) {
                BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
                var g = img.createGraphics();
                Color c;
                if (f < 10)
                    c = new Color(235, 30, 30);      // 0..5s: red
                else if (f < 20)
                    c = new Color(30, 220, 30);      // 5..10s: green
                else
                    c = new Color(30, 70, 235);      // 10..16s: blue
                g.setColor(c);
                g.fillRect(0, 0, 64, 64);
                // Small white frame marker bar so adjacent frames visibly shift in previews
                g.setColor(Color.WHITE);
                g.fillRect((f * 2) % 56, 2, 8, 6);
                g.dispose();

                var param = w.getDefaultWriteParam();
                var meta = w.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param);
                String fmt = "javax_imageio_gif_image_1.0";
                var root = (IIOMetadataNode) meta.getAsTree(fmt);
                IIOMetadataNode gce = null;
                for (var n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n.getNodeName().equals("GraphicControlExtension"))
                        gce = (IIOMetadataNode) n;
                }
                if (gce == null) {
                    gce = new IIOMetadataNode("GraphicControlExtension");
                    root.appendChild(gce);
                }
                gce.setAttribute("delayTime", Integer.toString(delayCs));
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("transparentColorIndex", "0");
                meta.setFromTree(fmt, root);
                w.writeToSequence(new IIOImage(img, null, meta), param);
            }
            w.endWriteSequence();
        } finally {
            w.dispose();
        }
    }

    private static void cleanupFiles() {
        try {
            if (longGif != null)
                Files.deleteIfExists(longGif);
            if (shortGif != null)
                Files.deleteIfExists(shortGif);
        } catch (IOException ignored) {
        }
    }

    private static HologramAssetScreen assetScreen() {
        return Minecraft.getInstance().screen instanceof HologramAssetScreen s ? s : null;
    }

    private static HologramTrimScreen trimScreen() {
        return Minecraft.getInstance().screen instanceof HologramTrimScreen s ? s : null;
    }

    private static void guiScale(int scale) {
        var mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void finish() {
        REPORT.add("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-trim-check.txt");
        try {
            Files.write(out, REPORT);
        } catch (IOException e) {
            LOG.error("Could not write trim check report", e);
        }
        Minecraft.getInstance().stop();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        String line = (ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail);
        LOG.info("HologramTrimCheck {}", line);
        REPORT.add(line);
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

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramTrimCheck crashed", t);
            check("no exception", false, t.toString());
            cleanupFiles();
            finish();
            index = STEPS.size();
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-trimcheck";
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

    private HologramTrimCheck() {
    }
}
