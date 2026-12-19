package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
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
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of the Creator's way in and out ({@link HologramCreatorScreen}): the edit command opens it on the
 * start cards, the picture card opens the library (dropped file, oversized still, fast GIF, WebP message, search,
 * two-step delete, click to use), the editor's own GUI scale, the block browser, grab and back, Done saves the
 * picture, and Delete needs two clicks. The editing controls themselves are covered by the runHologramSimple*Check
 * runs.
 *
 * <p>Run with {@code build.bat runHologramCreatorCheck} on rig. Report:
 * {@code run-hologram-creator/foxstweaks-hologram-creator-check.txt}.
 */
public final class HologramCreatorCheck {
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
    private static String hologramId = "";
    private static HologramScreen editor;
    private static int looksBefore;
    private static int layersBefore;
    private static Path droppedFile;
    private static Path bigFile;
    private static Path gifFile;
    private static Path webpFile;
    private static int gifBefore;
    private static int deleteBefore;
    private static int bigBefore;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramCreatorCheck::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramEffect> effects() {
        return editor == null ? List.of() : editor.current().layers().get(0).effects();
    }

    private static long count(HologramEffect.Type type) {
        return effects().stream().filter(e -> e.type() == type).count();
    }

    private static void click(String tooltip, int button) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, button);
        if (!ok)
            check("control clickable: " + tooltip, false, "screen=" + Minecraft.getInstance().screen);
    }

    private static void reveal(String tooltip) {
        var c = creator();
        if (c == null || !c.devReveal(tooltip))
            check("control exists: " + tooltip, false, "screen=" + Minecraft.getInstance().screen);
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void scrollRight(int pixels) {
        var c = creator();
        if (c != null)
            c.devScrollRight(pixels);
    }

    private static void guiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void scenarios() {
        // GUI scale 3 and 4 need a big window (the scale is capped by width / 320): at the default 854x480 the
        // options silently stay at 2 and every "scale 4" check would be a scale 2 check.
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                LOG.warn("could not resize the window", t);
            }
            mc.resizeDisplay();
        });
        add(40, () -> onServer(player -> {
            player.serverLevel().setDayTime(6000);
            player.teleportTo(player.serverLevel(), 0.5, -60.0, 5.5, 180.0F, 0.0F);
            return null;
        }));

        add(20, () -> {
            onServer(player -> {
                player.server.getCommands().performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4),
                        "foxstweaks hologram add minecraft:amethyst_block");
                return null;
            });
            hologramId = onServer(player -> {
                List<HologramSpec> all = Holograms.list(player.serverLevel());
                return all.isEmpty() ? "" : all.get(0).id();
            });
            check("hologram created", !hologramId.isEmpty(), "none");
        });

        // ---- the edit command opens the Creator when that is the saved preference ----
        add(10, () -> {
            looksBefore = HologramEditorPrefs.looks().size();
            guiScale(2);
            onServer(player -> {
                // Opened as a new hologram, the way the wand does: the "edit" command skips the start cards (1.86.3).
                HologramNetwork.openEditor(player, Holograms.get(player.serverLevel(), hologramId), true);
                return null;
            });
        });

        add(10, () -> {
            var c = creator();
            check("edit opens the Creator", c != null, String.valueOf(Minecraft.getInstance().screen));
            if (c == null)
                return;
            editor = c.editor();
            check("middle of the screen stays free (scale 2)", c.devFreeWidth() >= 90, "free=" + c.devFreeWidth());
            check("starts with no effects", effects().isEmpty(), effects().toString());
            c.devRecordFits();
        });

        // ---- the simple Creator opens on the start cards; text fits at the tight GUI scales ----
        add(2, () -> check("fresh hologram shows the start cards", creator() != null && creator().devStartOpen(), "closed"));

        // ---- Pictures: a dropped file uploads, shows in the library, and a click adds an image layer ----
        add(2, () -> {
            try {
                Path png = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-creator-check.png");
                try (com.mojang.blaze3d.platform.NativeImage img = new com.mojang.blaze3d.platform.NativeImage(32, 32, false)) {
                    for (int x = 0; x < 32; x++)
                        for (int y = 0; y < 32; y++)
                            img.setPixelRGBA(x, y, (x / 8 + y / 8) % 2 == 0 ? 0xFF2040FF : 0xFFFFFFFF);
                    img.writeToFile(png);
                }
                droppedFile = png;
            } catch (IOException e) {
                check("test picture written", false, e.toString());
            }
            layersBefore = creator().devLayerCount();
            click("Start: Picture or 3D", 0);
            check("Picture card opens the library",
                    Minecraft.getInstance().screen instanceof dev.watdafawx.foxstweaks.client.HologramAssetScreen,
                    String.valueOf(Minecraft.getInstance().screen));
        });
        add(30, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("library listing arrives", s != null && !s.devLoading(), "loading");
            if (s != null)
                s.onFilesDrop(List.of(droppedFile));
        });
        add(80, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("dropped picture uploads", s != null && s.devAssetCount() >= 1,
                    s == null ? "no screen" : "count=" + s.devAssetCount() + " status=" + s.devStatus());
        });
        // Oversized still (5000x3000 = 15 MP, over the server's 4 MP decode guard): client fit must shrink it.
        add(2, () -> {
            try {
                Path big = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-creator-check-big.png");
                var img = new java.awt.image.BufferedImage(5000, 3000, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var g = img.createGraphics();
                g.setPaint(new java.awt.GradientPaint(0, 0, java.awt.Color.RED, 5000, 3000, java.awt.Color.BLUE));
                g.fillRect(0, 0, 5000, 3000);
                g.dispose();
                javax.imageio.ImageIO.write(img, "PNG", big.toFile());
                bigFile = big;
                var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
                bigBefore = s == null ? 0 : s.devAssetCount();
                if (s != null)
                    s.devImport(big.toString());
            } catch (IOException e) {
                check("big test picture written", false, e.toString());
            }
        });
        add(140, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("oversized picture fitted and uploaded", s != null && s.devAssetCount() > bigBefore,
                    s == null ? "no screen" : "before=" + bigBefore + " count=" + s.devAssetCount() + " status=" + s.devStatus());
            try {
                if (bigFile != null)
                    Files.deleteIfExists(bigFile);
            } catch (IOException ignored) {
            }
        });
        // Animated GIF at 100 fps, 5200 px wide: fit must thin the frames and shrink it into a bundle.
        add(2, () -> {
            try {
                Path gif = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-creator-check.gif");
                writeGif(gif);
                gifFile = gif;
                var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
                gifBefore = s == null ? 0 : s.devAssetCount();
                if (s != null)
                    s.devImport(gif.toString());
            } catch (IOException e) {
                check("test gif written", false, e.toString());
            }
        });
        add(140, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("fast oversized GIF fitted and uploaded", s != null && s.devAssetCount() > gifBefore,
                    s == null ? "no screen" : "before=" + gifBefore + " count=" + s.devAssetCount() + " status=" + s.devStatus());
            try {
                if (gifFile != null)
                    Files.deleteIfExists(gifFile);
            } catch (IOException ignored) {
            }
        });
        // A broken WebP is refused with a readable message instead of a server error (WebP is converted like a video since 1.7x;
        // this file is only the header, so ffmpeg rejects it).
        add(2, () -> {
            try {
                Path webp = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-creator-check.webp");
                byte[] b = new byte[64];
                System.arraycopy("RIFF".getBytes(), 0, b, 0, 4);
                System.arraycopy("WEBPVP8 ".getBytes(), 0, b, 8, 8);
                Files.write(webp, b);
                webpFile = webp;
                var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
                if (s != null)
                    s.devImport(webp.toString());
            } catch (IOException e) {
                check("test webp written", false, e.toString());
            }
        });
        add(40, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("a broken WebP gets a readable message", s != null && !s.devStatus().isBlank()
                            && (s.devStatus().contains("WebP") || s.devStatus().contains("ffmpeg")) && !s.devStatus().contains("Exception"),
                    s == null ? "no screen" : s.devStatus());
            try {
                if (webpFile != null)
                    Files.deleteIfExists(webpFile);
            } catch (IOException ignored) {
            }
        });
        // Search narrows the grid; clearing it restores everything.
        add(2, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            if (s != null) {
                int all = s.devAssetCount();
                s.devSearch("zzz-no-such-picture");
                check("search hides non-matches", s.devVisibleCount() == 0, "visible=" + s.devVisibleCount());
                s.devSearch("");
                check("clearing search restores all", s.devVisibleCount() == all, "visible=" + s.devVisibleCount() + " all=" + all);
            }
        });
        // Delete: first right-click arms, second deletes.
        add(2, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            if (s != null) {
                deleteBefore = s.devAssetCount();
                s.devRightClickFirst();
                check("first right-click only asks", s.devAssetCount() == deleteBefore && s.devStatus().startsWith("Delete "),
                        s.devStatus());
                s.devRightClickFirst();
            }
        });
        add(60, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("second right-click deletes the picture", s != null && s.devAssetCount() == deleteBefore - 1,
                    s == null ? "no screen" : "before=" + deleteBefore + " count=" + s.devAssetCount() + " status=" + s.devStatus());
        });
        add(20, () -> shot("creator-s2-pictures.png"));
        add(2, () -> guiScale(3));
        add(14, () -> shot("creator-s3-pictures.png"));
        add(2, () -> guiScale(2));
        add(4, () -> {
            var s = (dev.watdafawx.foxstweaks.client.HologramAssetScreen) Minecraft.getInstance().screen;
            check("click adds the picture", s != null && s.devPickFirst(), "no tile");
        });
        add(6, () -> {
            check("back in the Creator", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            if (creator() != null) {
                check("the picture replaced the placeholder block", creator().devLayerCount() == layersBefore
                        && editor.current().layers().get(0).kind() == HologramLayer.Kind.IMAGE, String.valueOf(editor.current().layers()));
            }
            try {
                Files.deleteIfExists(droppedFile);
            } catch (IOException ignored) {
            }
            guiScale(3);
        });
        add(8, () -> assertFits(3, "picture part", false));
        add(2, () -> guiScale(2));

        // ---- Own editor GUI scale: game at 3, editor at 2, vanilla back at 3 after leaving ----
        add(2, () -> guiScale(3));
        add(6, () -> {
            var mc = Minecraft.getInstance();
            check("game GUI scale is 3 here", mc.getWindow().getGuiScale() == 3.0, "scale=" + mc.getWindow().getGuiScale());
            dev.watdafawx.foxstweaks.client.HologramEditorPrefs.setGuiScale(2);
            dev.watdafawx.foxstweaks.client.HologramEditorScale.apply();
        });
        add(6, () -> {
            var mc = Minecraft.getInstance();
            check("editor runs at its own scale 2", mc.getWindow().getGuiScale() == 2.0 && creator() != null,
                    "scale=" + mc.getWindow().getGuiScale() + " screen=" + mc.screen);
            shot("creator-own-scale-2-game-3.png");
            dev.watdafawx.foxstweaks.client.HologramEditorPrefs.setGuiScale(0);
            dev.watdafawx.foxstweaks.client.HologramEditorScale.apply();
        });
        add(6, () -> {
            var mc = Minecraft.getInstance();
            check("Game setting follows the game scale", mc.getWindow().getGuiScale() == 3.0, "scale=" + mc.getWindow().getGuiScale());
        });
        add(2, () -> guiScale(2));

        // ---- studio camera stays on under the Creator; + opens the browser, Esc comes back ----
        add(4, () -> {
            check("studio camera active under the Creator", dev.watdafawx.foxstweaks.client.HologramCamera.isActive(),
                    "inactive");
            creator().devKey(org.lwjgl.glfw.GLFW.GLFW_KEY_B, 0);
            check("B opens the block browser",
                    Minecraft.getInstance().screen instanceof dev.watdafawx.foxstweaks.client.HologramPickerScreen,
                    String.valueOf(Minecraft.getInstance().screen));
        });
        add(8, () -> {
            var s = Minecraft.getInstance().screen;
            if (s != null)
                s.onClose();
            check("Esc in the browser returns to the Creator", creator() != null,
                    String.valueOf(Minecraft.getInstance().screen));
        });

        // ---- Grab from world starts from the Creator and comes back to it ----
        add(6, () -> {
            creator().devGrab();
            check("Grab hides the Creator", dev.watdafawx.foxstweaks.client.HologramGrab.isActive()
                    && Minecraft.getInstance().screen == null, String.valueOf(Minecraft.getInstance().screen));
        });
        add(6, () -> {
            dev.watdafawx.foxstweaks.client.HologramGrab.cancelAndReturn();
            check("Esc from grab returns to the Creator", creator() != null && creator().editor() == editor,
                    String.valueOf(Minecraft.getInstance().screen));
        });

        // ---- Done: the server stores the picture ----
        add(6, () -> {
            click("Save and close", 0);
            check("Done closes the editor", Minecraft.getInstance().screen == null,
                    String.valueOf(Minecraft.getInstance().screen));
        });
        add(10, () -> {
            HologramSpec saved = onServer(p -> Holograms.get(p.serverLevel(), hologramId));
            check("server keeps the picture layer", saved != null && !saved.layers().isEmpty()
                    && saved.layers().get(0).kind() == HologramLayer.Kind.IMAGE, String.valueOf(saved));
        });
        add(30, () -> shot("creator-world.png"));

        // ---- Del: one click only arms it, the second within 3 s deletes the hologram ----
        add(10, () -> onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        }));
        add(10, () -> {
            check("edit reopens the Creator", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            click("Delete this hologram", 0);
        });
        add(4, () -> {
            check("one Del click keeps the editor open", creator() != null,
                    String.valueOf(Minecraft.getInstance().screen));
            shot("creator-delete-armed.png");
        });
        add(2, () -> click("Click again to delete", 0));
        add(10, () -> {
            check("second Del click closes the editor", Minecraft.getInstance().screen == null,
                    String.valueOf(Minecraft.getInstance().screen));
            HologramSpec gone = onServer(p -> Holograms.get(p.serverLevel(), hologramId));
            check("server deleted the hologram", gone == null, String.valueOf(gone));
        });

        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath()
                        .resolve("foxstweaks-hologram-creator-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    // ---------------------------------------------------------------- harness

    /**
     * Every run of text the Creator reports (layer names, the empty-stack hint, the "+ Save" tile) must end
     * inside the box it was drawn for. The layer name has to be there, or the check would pass on nothing.
     */
    private static void assertFits(int scale, String state, boolean expectHint) {
        String when = "scale " + scale + ", " + state;
        var c = creator();
        if (c == null) {
            check("text fits (" + when + ")", false, "no Creator open");
            return;
        }
        double actual = Minecraft.getInstance().getWindow().getGuiScale();
        check("window really is at GUI scale " + scale, actual == scale, "gui scale=" + actual);

        var fits = c.devFits();
        var bad = fits.stream().filter(f -> !f.fits()).toList();
        boolean hasName = fits.stream().anyMatch(f -> f.what().startsWith("part "));
        boolean hasHint = fits.stream().anyMatch(f -> f.what().equals("empty stack hint"));
        check("text stays inside its box (" + when + ")",
                hasName && bad.isEmpty() && (!expectHint || hasHint),
                "name=" + hasName + " hint=" + hasHint + " overflowing=" + bad);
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
        LOG.info("HologramCreatorCheck {}", line);
        REPORT.add(line);
    }

    private static void writeGif(Path out) throws IOException {
        javax.imageio.ImageWriter w = javax.imageio.ImageIO.getImageWritersByFormatName("gif").next();
        try (var os = javax.imageio.ImageIO.createImageOutputStream(out.toFile())) {
            w.setOutput(os);
            w.prepareWriteSequence(null);
            for (int f = 0; f < 30; f++) {
                var img = new java.awt.image.BufferedImage(5200, 1000, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var g = img.createGraphics();
                g.setPaint(new java.awt.GradientPaint(f * 100, 0, java.awt.Color.ORANGE, 5200, 1000, java.awt.Color.GREEN));
                g.fillRect(0, 0, 5200, 1000);
                g.setColor(java.awt.Color.BLACK);
                g.fillOval(f * 150, 200, 300, 300);
                g.dispose();
                var param = w.getDefaultWriteParam();
                var meta = w.getDefaultImageMetadata(javax.imageio.ImageTypeSpecifier.createFromRenderedImage(img), param);
                String fmt = "javax_imageio_gif_image_1.0";
                var root = (javax.imageio.metadata.IIOMetadataNode) meta.getAsTree(fmt);
                javax.imageio.metadata.IIOMetadataNode gce = null;
                for (var n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n.getNodeName().equals("GraphicControlExtension"))
                        gce = (javax.imageio.metadata.IIOMetadataNode) n;
                }
                if (gce == null) {
                    gce = new javax.imageio.metadata.IIOMetadataNode("GraphicControlExtension");
                    root.appendChild(gce);
                }
                gce.setAttribute("delayTime", "1");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("transparentColorIndex", "0");
                meta.setFromTree(fmt, root);
                w.writeToSequence(new javax.imageio.IIOImage(img, null, meta), param);
            }
            w.endWriteSequence();
        } finally {
            w.dispose();
        }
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

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramCreatorCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-creatorcheck";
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

    private HologramCreatorCheck() {
    }
}
