package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import dev.watdafawx.foxstweaks.hologram.Holograms;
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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of TEXT hologram layers: every preset is drawn and screenshotted, each must change the picture
 * against an empty-hologram baseline, and the ticker must differ between two times. Run with
 * {@code build.bat runHologramTextCheck} on rig. Report {@code run-hologram-text/foxstweaks-hologram-text-check.txt},
 * screenshots in {@code run-hologram-text/screenshots}.
 */
public final class HologramTextCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos POS = new BlockPos(0, -60, 0);
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int stage;
    private static int waitUntil;
    private static int presetIndex;
    private static String hologramId = "";
    private static int[] baseline;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTextCheck::onTick);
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
        if (mc.player == null || mc.getSingleplayerServer() == null)
            return;
        tick++;
        if (tick < waitUntil)
            return;
        try {
            step(mc);
        } catch (Throwable t) {
            LOG.error("HologramTextCheck crashed", t);
            check("no exception", false, t.toString());
            finish();
            stage = 99;
        }
    }

    private static void step(Minecraft mc) {
        List<String> presets = HologramText.PRESETS;
        switch (stage) {
            case 0 -> {
                onServer(player -> {
                    player.serverLevel().setDayTime(6000);
                    player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                    player.teleportTo(player.serverLevel(), 0.5, -60.0, 7.5, 180.0F, 0.0F);
                    HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
                    hologramId = spec == null ? "" : spec.id();
                    return null;
                });
                check("hologram created", !hologramId.isEmpty(), "none");
                wait(40, Boolean.getBoolean("foxstweaks.textCloseOnly") ? 60 : 1);
            }
            case 1 -> {
                shot("base.png");
                wait(15, 2);
            }
            case 2 -> {
                baseline = pixels("base.png");
                setLayer(presets.get(presetIndex));
                wait(60, 3); // bake + sync
            }
            case 3 -> {
                shot("text-" + presets.get(presetIndex) + ".png");
                wait(15, 4);
            }
            case 4 -> {
                String name = presets.get(presetIndex);
                int diff = diff(baseline, pixels("text-" + name + ".png"));
                check("preset " + name + " changes the picture", diff > 300, "diff pixels " + diff);
                if (name.equals("ticker")) {
                    wait(1, 5);
                    return;
                }
                next(presets);
            }
            case 5 -> { // ticker second time
                shot("text-ticker-later.png");
                wait(15, 6);
            }
            case 6 -> {
                int diff = diff(pixels("text-ticker.png"), pixels("text-ticker-later.png"));
                check("ticker scrolls between shots", diff > 100, "diff pixels " + diff);
                next(presets);
            }
            case 30 -> { // per-letter tags: parser, then a waving letter run
                var p = dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.parse("[c=F00]a[/c]b\\n[wave]c[/wave]d[e=#00FF00]e");
                check("tags: text and lines", p.lines.length == 2 && p.lines[0].equals("ab") && p.lines[1].equals("cde"), String.join("|", p.lines));
                check("tags: 3-digit colour", p.styles[0][0].color() == 0xFF0000 && p.styles[0][1].color() == -1, String.valueOf(p.styles[0][0]));
                check("tags: wave on c only", p.styles[1][0].fx() == dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.WAVE && p.styles[1][1].fx() == 0, String.valueOf(p.styles[1][0]));
                check("tags: unclosed outline lasts", p.styles[1][2].edge() == 0x00FF00, String.valueOf(p.styles[1][2]));
                var lit = dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.parse("[x] [c] [c=zz] [/c=F00] [wave=1]");
                check("tags: unknown or malformed stay literal", !lit.tagged && lit.lines[0].equals("[x] [c] [c=zz] [/c=F00] [wave=1]"), String.join("|", lit.lines));
                setText("[wave]WAVY TEXT[/wave]", "neontext");
                wait(60, 31);
            }
            case 31 -> {
                shot("letters-a.png");
                wait(9, 32);
            }
            case 32 -> {
                shot("letters-b.png");
                wait(15, 33);
            }
            case 33 -> {
                int moved = diff(pixels("letters-a.png"), pixels("letters-b.png"));
                int drawn = diff(baseline, pixels("letters-a.png"));
                check("letter wave draws text", drawn > 150, "diff pixels " + drawn);
                check("letter wave moves between shots", moved > 40, "diff pixels " + moved);
                setText("[c=FF3030]R[/c][c=FFD84A]E[/c][c=30FF70]D[/c] [e=000000][c=4A7BFF]blue[/c][/e] [rainbow]rainbow[/rainbow]", "shoptext");
                wait(60, 34);
            }
            case 34 -> {
                shot("letters-colour.png");
                wait(15, 35);
            }
            case 35 -> {
                check("per-letter colours draw", diff(baseline, pixels("letters-colour.png")) > 300, "no change");
                setText("[drop]D R O P[/drop]", "plain");
                wait(25, 36);
            }
            case 36 -> {
                shot("letters-drop.png");
                wait(15, 37);
            }
            case 37 -> {
                check("drop-in draws", diff(baseline, pixels("letters-drop.png")) > 50, "no change");
                var q = dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.parse("[pulse]a[/pulse][type]b[/type][glitch]c[/glitch][flip]d[/flip][fire]e[/fire][flicker]f[/flicker]");
                int[] want = { dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.PULSE, dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.TYPE,
                        dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.GLITCH, dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.FLIP,
                        dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.FIRE, dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.FLICKER };
                boolean tags = q.lines[0].equals("abcdef");
                for (int k = 0; k < 6 && tags; k++)
                    tags = q.styles[0][k].fx() == want[k];
                check("tags: pulse, type, glitch, flip, fire, flicker parse", tags, String.join("|", q.lines));
                setText("[pulse]PULSE[/pulse] [flip]FLIP[/flip]\\n[glitch]GLITCH[/glitch] [fire]FIRE[/fire] [flicker]FLICKER[/flicker]", "neontext");
                wait(50, 38);
            }
            case 38 -> {
                shot("letters-more-a.png");
                wait(11, 39);
            }
            case 39 -> {
                shot("letters-more-b.png");
                wait(15, 53);
            }
            case 53 -> {
                check("new letter effects draw", diff(baseline, pixels("letters-more-a.png")) > 300, "no change");
                check("new letter effects move", diff(pixels("letters-more-a.png"), pixels("letters-more-b.png")) > 100, "no change");
                setText("[type]TYPEWRITER LOOP[/type]", "plain");
                wait(12, 54);
            }
            case 54 -> {
                shot("letters-type-a.png");
                wait(40, 55);
            }
            case 55 -> {
                shot("letters-type-b.png");
                wait(15, 56); // the PNG is written a moment after the shot
            }
            case 56 -> {
                check("typewriter reveals letters over time", diff(pixels("letters-type-a.png"), pixels("letters-type-b.png")) > 60, "no change");
                wait(2, 7);
            }
            case 7 -> {
                // Creator phase: a big window so the panel is readable.
                try {
                    mc.getWindow().setWindowed(1920, 1080);
                } catch (Throwable t) {
                    LOG.warn("could not resize the window", t);
                }
                mc.options.guiScale().set(2);
                mc.resizeDisplay();
                HologramEditorPrefs.setStartInCreator(true);
                setLayer("wooden");
                wait(30, 8);
            }
            case 8 -> {
                onServer(player -> {
                    player.server.getCommands().performPrefixedCommand(
                            player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
                    return null;
                });
                wait(20, 9);
            }
            case 9 -> {
                creator = mc.screen instanceof HologramCreatorScreen c ? c : null;
                check("edit opens the Creator on a text layer", creator != null, String.valueOf(mc.screen));
                if (creator == null) {
                    finish();
                    stage = 99;
                    return;
                }
                shot("creator-text-1-top.png");
                wait(10, 10);
            }
            case 10 -> { // Look chip twice: sign -> hanging
                click("Sign, hanging", 0);
                wait(4, 11);
            }
            case 11 -> {
                click("Sign, hanging", 0);
                wait(6, 12);
            }
            case 12 -> {
                String font = props().getOrDefault("font", "");
                check("Look chip applies a preset (hanging = script font)", font.equals("script"), "font=" + font);
                check("Look chip keeps the sample text swapped", HologramText.isSample(layerId()), layerId());
                shot("creator-text-2-hanging.png");
                reveal("Scroll (");
                wait(4, 13);
            }
            case 13 -> {
                click("Scroll (", 0);
                wait(6, 14);
            }
            case 14 -> {
                check("Scroll chip cycles none -> left", "left".equals(props().get("scroll")), String.valueOf(props().get("scroll")));
                reveal("Background (");
                wait(4, 15);
            }
            case 15 -> {
                click("Background (", 0);
                wait(4, 16);
            }
            case 16 -> {
                click("Background (", 0);
                wait(6, 17);
            }
            case 17 -> {
                check("Background chip cycles twice", !"solid".equals(props().get("bg")), String.valueOf(props().get("bg")));
                reveal("Frame (");
                shot("creator-text-3-board.png");
                wait(6, 18);
            }
            case 18 -> {
                click("Frame (", 0);
                wait(4, 19);
            }
            case 19 -> {
                reveal("Badge (");
                wait(4, 20);
            }
            case 20 -> {
                click("Badge (", 0);
                wait(6, 21);
            }
            case 21 -> {
                check("Badge chip sets a badge", !props().getOrDefault("badge", "").isEmpty(), String.valueOf(props().get("badge")));
                shot("creator-text-4-extras.png");
                reveal("Select letters");
                wait(6, 40);
            }
            case 40 -> {
                click("Select letters in the text box, then click: wraps them in [wave]", 0); // first tag chip: Wave, wraps the whole text when nothing is selected
                wait(6, 41);
            }
            case 41 -> {
                String id = layerId();
                check("Wave chip wraps the text in tags", id.startsWith("[wave]") && id.endsWith("[/wave]"), id);
                shot("creator-text-6-letters.png");
                plainText = dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.strip(id);
                creator.devSelectText(6, 9); // first three letters, inside the [wave] pair
                wait(4, 42);
            }
            case 42 -> {
                click("Select letters in the text box, then click: wraps them in a colour tag", 0);
                wait(6, 43);
            }
            case 43 -> {
                String id = layerId();
                check("Colour chip wraps only the selection", id.matches("(?s)\\[wave]\\[c=[0-9A-Fa-f]{6}].{3}\\[/c].*\\[/wave]"), id);
                check("tag wrap keeps the letters", dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.strip(id).equals(plainText), id);
                wait(2, 44);
            }
            case 44 -> {
                click("Select letters in the text box, then click: wraps them in an outline tag", 0);
                wait(6, 45);
            }
            case 45 -> {
                String id = layerId();
                check("Outline chip wraps the whole text with nothing selected", id.startsWith("[e=") && id.endsWith("[/e]") && id.contains("[wave]"), id);
                wait(2, 46);
            }
            case 46 -> {
                click("Remove every tag", 0);
                wait(6, 47);
            }
            case 47 -> {
                check("Clear tags removes them all", layerId().equals(plainText), layerId() + " vs " + plainText);
                var p = dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.parse("[wave]TOP\\nBOTTOM[/wave]");
                check("hand-typed tag runs across a line break", p.lines.length == 2
                        && p.styles[0][0].fx() == dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.WAVE
                        && p.styles[1][5].fx() == dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.WAVE, String.join("|", p.lines));
                guiScale(3);
                wait(10, 48);
            }
            case 48 -> {
                check("window really is at GUI scale 3", mc.getWindow().getGuiScale() == 3, String.valueOf(mc.getWindow().getGuiScale()));
                reveal("Remove every tag");
                wait(4, 49);
            }
            case 49 -> {
                check("Letters chips reachable at GUI scale 3", creator.devClick("Remove every tag", 1), "Clear tags not in view");
                shot("creator-text-s3-letters.png");
                guiScale(4);
                wait(10, 50);
            }
            case 50 -> {
                check("window really is at GUI scale 4", mc.getWindow().getGuiScale() == 4, String.valueOf(mc.getWindow().getGuiScale()));
                reveal("Remove every tag");
                wait(4, 51);
            }
            case 51 -> {
                check("Letters chips reachable at GUI scale 4", creator.devClick("Remove every tag", 1), "Clear tags not in view");
                shot("creator-text-s4-letters.png");
                guiScale(2);
                wait(10, 22);
            }
            case 22 -> {
                int before = creator.editor().current().layers().size();
                // the T button in the layer icon row adds a fresh text layer
                boolean ok = creator.devClick("Add text", 0);
                check("T button clickable", ok, "not found");
                layersBefore = before;
                wait(8, 23);
            }
            case 23 -> {
                int now = creator.editor().current().layers().size();
                check("T button adds a text layer", now == layersBefore + 1, layersBefore + " -> " + now);
                shot("creator-text-5-added.png");
                wait(4, 24);
            }
            case 24 -> {
                stage = 60;
            }
            case 60 -> { // close-ups against a brick wall, frames for GIFs (run with Iris + a pack to prove shaders)
                if (closeIdx == 0) {
                    onServer(player -> {
                        var level = player.serverLevel();
                        for (int x = -9; x <= 9; x++)
                            for (int y = -62; y <= -54; y++)
                                level.setBlock(new BlockPos(x, y, -2), Blocks.BRICKS.defaultBlockState(), 3);
                        player.teleportTo(level, 0.5, -60.0, 3.2, 180.0F, 6.0F);
                        return null;
                    });
                    var mc2 = Minecraft.getInstance();
                    mc2.getWindow().setWindowed(1920, 1080);
                    mc2.options.hideGui = true;
                    guiScale(2);
                    wait(40, 60);
                    closeIdx = 1;
                    return;
                }
                int ci = closeIdx - 1;
                if (ci >= CLOSE.length) {
                    finish();
                    stage = 99;
                    return;
                }
                String[] cs = CLOSE[ci];
                var over = new java.util.LinkedHashMap<>(HologramText.preset(cs[2]));
                for (int k = 3; k + 1 < cs.length; k += 2) {
                    if (cs[k + 1].isEmpty())
                        over.remove(cs[k]);
                    else
                        over.put(cs[k], cs[k + 1]);
                }
                if (cs[0].endsWith("-back")) { // look at the back face: take the wall away and stand behind the sign
                    onServer(player -> {
                        var level = player.serverLevel();
                        for (int x = -9; x <= 9; x++)
                            for (int y = -62; y <= -54; y++)
                                level.setBlock(new BlockPos(x, y, -2), Blocks.AIR.defaultBlockState(), 3);
                        player.teleportTo(level, 0.5, -60.0, -3.2, 0.0F, 6.0F);
                        return null;
                    });
                }
                onServer(player -> {
                    HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
                    Holograms.save(player.serverLevel(), spec.withLayers(List.of(HologramLayer.text(cs[1], over, 1.2F))));
                    Holograms.sync(player.serverLevel());
                    return null;
                });
                closeFrame = 0;
                wait(80, 61);
            }
            case 61 -> {
                String nm = CLOSE[closeIdx - 1][0];
                shot(String.format("close-%s-%02d.png", nm, closeFrame));
                closeFrame++;
                if (closeFrame >= 18) {
                    closeIdx++;
                    wait(3, 60);
                } else
                    wait(3, 61);
            }
            default -> {
            }
        }
    }

    private static int closeIdx;
    private static int closeFrame;
    /** name, text, preset, then prop overrides (an empty value removes the prop). */
    private static final String[] EFFECTS = {"wave", "bounce", "shake", "rainbow", "drop", "pulse", "type", "glitch", "flip", "fire", "flicker"};
    private static final String[][] CLOSE_BASE = {
            {"cyberpunk", "NEON DISTRICT", "cyberpunk"},
            {"cyberpunk-wave", "[wave]NEON DISTRICT[/wave]", "cyberpunk", "fx", ""},
            {"cyberticker", HologramText.sampleFor("cyberticker"), "cyberticker"},
            {"led", HologramText.sampleFor("led"), "led"},
            {"neontext", "[wave]NEON[/wave] [fire]FIRE[/fire]", "neontext"},
            {"diner", HologramText.sampleFor("diner"), "diner"},
            {"hacker", HologramText.sampleFor("hacker"), "hacker"},
    };
    /** Base looks, then every letter effect from the front, then from behind (a "-back" case moves the camera for the rest). */
    private static final String[][] CLOSE = java.util.stream.Stream.of(
            java.util.Arrays.stream(CLOSE_BASE),
            java.util.Arrays.stream(EFFECTS).map(e -> new String[]{"fx-" + e, "[" + e + "]" + e.toUpperCase() + " TEXT[/" + e + "]", "neontext"}),
            java.util.stream.Stream.of(
                    new String[]{"neontext-back", "[wave]NEON[/wave] [fire]FIRE[/fire]", "neontext"},
                    new String[]{"cyberpunk-back", "[wave]NEON[/wave] DISTRICT", "cyberpunk"}),
            java.util.Arrays.stream(EFFECTS).map(e -> new String[]{"fx-" + e + "-back", "[" + e + "]" + e.toUpperCase() + " TEXT[/" + e + "]", "neontext"}))
            .flatMap(x -> x).toArray(String[][]::new);

    private static HologramCreatorScreen creator;
    private static int layersBefore;
    private static String plainText = "";

    private static void guiScale(int n) {
        Minecraft.getInstance().options.guiScale().set(n);
        Minecraft.getInstance().resizeDisplay();
    }

    private static java.util.Map<String, String> props() {
        return creator.editor().current().layers().get(0).props();
    }

    private static String layerId() {
        return creator.editor().current().layers().get(0).id();
    }

    private static void click(String tooltip, int button) {
        if (!creator.devClick(tooltip, button))
            check("control clickable: " + tooltip, false, "not found or out of view");
    }

    private static void reveal(String tooltip) {
        if (!creator.devReveal(tooltip))
            check("control exists: " + tooltip, false, "not found");
    }

    private static void next(List<String> presets) {
        presetIndex++;
        if (presetIndex >= presets.size()) {
            stage = 30;
            waitUntil = tick + 2;
            return;
        }
        setLayer(presets.get(presetIndex));
        wait(60, 3);
    }

    private static void setLayer(String preset) {
        setText(HologramText.sampleFor(preset), preset);
    }

    private static void setText(String text, String preset) {
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            HologramLayer layer = HologramLayer.text(text, HologramText.preset(preset), 1.2F);
            Holograms.save(player.serverLevel(), spec.withLayers(List.of(layer)));
            Holograms.sync(player.serverLevel());
            return null;
        });
    }

    private static void wait(int ticks, int nextStage) {
        waitUntil = tick + ticks;
        stage = nextStage;
    }

    private static int[] pixels(String name) {
        try (InputStream in = Files.newInputStream(Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve(name));
             NativeImage img = NativeImage.read(in)) {
            int[] out = new int[img.getWidth() * img.getHeight()];
            for (int y = 0; y < img.getHeight(); y++)
                for (int x = 0; x < img.getWidth(); x++)
                    out[y * img.getWidth() + x] = img.getPixelRGBA(x, y);
            return out;
        } catch (IOException e) {
            log("info screenshot read failed: " + e);
            return new int[0];
        }
    }

    private static int diff(int[] a, int[] b) {
        if (a.length == 0 || a.length != b.length)
            return 0;
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            int p = a[i], q = b[i];
            int d = Math.abs((p & 0xFF) - (q & 0xFF)) + Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF))
                    + Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF));
            if (d > 60)
                n++;
        }
        return n;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void finish() {
        log(failures == 0 ? "ALL PASS" : failures + " FAILED");
        try {
            Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-text-check.txt");
            Files.write(out, REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("report write failed", e);
        }
        Minecraft.getInstance().execute(() -> Minecraft.getInstance().stop());
    }

    private static void log(String line) {
        LOG.info("HologramTextCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-textcheck";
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

    private HologramTextCheck() {
    }
}
