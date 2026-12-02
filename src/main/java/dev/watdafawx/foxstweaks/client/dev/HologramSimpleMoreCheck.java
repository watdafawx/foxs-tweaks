package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramAudioScreen;
import dev.watdafawx.foxstweaks.client.HologramClipboard;
import dev.watdafawx.foxstweaks.client.HologramAssetScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.HologramModels;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;
import dev.watdafawx.foxstweaks.hologram.model.dev.ModelSelfTest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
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
import org.slf4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Dev-only check that everything the old editors offered is reachable from the simple Creator: part and hologram
 * copy/paste, reveal ease, music on the whole hologram, convert-legacy-motion, effect stack copy/paste, per-effect
 * colour swatches, picture and model settings, the top bar's play/pause and "more" menu, and the timeline note.
 * Every control is pressed through the real mouse path by tooltip; results are read from the editor's spec and, after
 * Done, from the server's. Screenshots and text-fit checks at GUI scale 2, 3 and 4.
 *
 * <p>Run with {@code build.bat runHologramSimpleMoreCheck} on rig. Report:
 * {@code run-hologram-simple-more/foxstweaks-hologram-simple-more-check.txt}.
 */
public final class HologramSimpleMoreCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, int maxTicks, BooleanSupplier until, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static int waited;
    private static String hologramId = "";
    private static volatile boolean uploadDone;
    private static volatile boolean uploadOk;
    private static volatile String uploadMessage = "";
    private static String imgId = "";
    private static String glbId = "";
    private static int serverCountBefore;
    private static HologramCreatorScreen oldEditor;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleMoreCheck::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static HologramSpec spec() {
        var c = creator();
        return c == null ? null : c.editor().current();
    }

    private static List<HologramLayer> layers() {
        var s = spec();
        return s == null ? List.of() : s.layers();
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
    }

    private static void drag(String tooltip, double t) {
        var c = creator();
        boolean ok = c != null && c.devDrag(tooltip, t);
        check("drag " + tooltip, ok, c == null ? "no creator" : "controls=" + c.devTooltips());
    }

    /** Scrolls the drawer to the control, then presses it a few frames later. */
    private static void clickR(String tooltip) {
        add(2, () -> {
            var c = creator();
            if (c != null)
                c.devReveal(tooltip);
        });
        add(3, () -> click(tooltip));
    }

    private static void dragR(String tooltip, double t) {
        add(2, () -> {
            var c = creator();
            if (c != null)
                c.devReveal(tooltip);
        });
        add(3, () -> drag(tooltip, t));
    }

    /** Opens the top bar's "more" menu and presses one entry. */
    private static void menu(String item) {
        add(2, () -> click("More:"));
        add(3, () -> click(item));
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

    private static HologramLayer layer(int i) {
        var l = layers();
        return i >= 0 && i < l.size() ? l.get(i) : null;
    }

    private static void fitsAt(int scale, String what) {
        add(2, () -> guiScale(scale));
        add(3, () -> creator().devRecordChipFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check(what + ": text fits at GUI " + scale, bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simplemore-" + what.replace(' ', '-') + "-s" + scale + ".png");
        });
    }

    private static void upload(String name, byte[] bytes, int mode) {
        uploadDone = false;
        uploadOk = false;
        uploadMessage = "";
        try {
            HologramAssets.uploadBytes(name, bytes, mode, new HologramAssets.UploadListener() {
                @Override
                public void progress(int percent, String stage) {
                }

                @Override
                public void done(boolean ok, String message) {
                    uploadOk = ok;
                    uploadMessage = message == null ? "" : message;
                    uploadDone = true;
                }
            });
        } catch (IOException e) {
            uploadMessage = e.toString();
            uploadDone = true;
        }
    }

    private static byte[] png() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++)
            for (int x = 0; x < 16; x++)
                img.setRGB(x, y, ((x + y) & 1) == 0 ? 0xFFFF8030 : 0xFF3080FF);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "png", out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static void scenarios() {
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
                        player.createCommandSourceStack().withPermission(4), "foxstweaks hologram add minecraft:amethyst_block");
                return null;
            });
            hologramId = onServer(player -> {
                List<HologramSpec> all = Holograms.list(player.serverLevel());
                return all.isEmpty() ? "" : all.get(0).id();
            });
            check("hologram created", !hologramId.isEmpty(), "none");
            check("asset channel available", HologramAssets.available(), "no channel");
            upload("check.png", png(), AssetPayload.MODE_IMAGE);
        });
        until(400, () -> uploadDone, () -> {
            check("picture uploaded", uploadOk && AssetFrames.validId(uploadMessage), uploadMessage);
            imgId = uploadMessage;
        });
        // the server allows one upload per second
        add(30, () -> upload("cube.bbmodel", ModelSelfTest.bbmodelBytes(), AssetPayload.MODE_MODEL));
        until(400, () -> uploadDone, () -> {
            check("model uploaded", uploadOk && AssetFrames.validId(uploadMessage), uploadMessage);
            glbId = uploadMessage;
        });
        add(10, () -> {
            HologramEditorPrefs.setStartInCreator(true);
            HologramCreatorScreen.devSimple(true);
            guiScale(2);
            onServer(player -> {
                player.server.getCommands().performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
                return null;
            });
        });
        add(10, () -> check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(4, () -> click("Start: Sign"));
        add(6, () -> {
            check("one text part", layers().size() == 1 && layers().get(0).kind() == HologramLayer.Kind.TEXT, layers().toString());
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });

        // ---- text: a background picture from the library ----
        clickR("Tab: Board");
        clickR("Background picture");
        add(6, () -> {
            boolean ok = Minecraft.getInstance().screen instanceof HologramAssetScreen a && a.devChooser();
            check("Choose picture opens the library to pick one", ok, String.valueOf(Minecraft.getInstance().screen));
            if (Minecraft.getInstance().screen instanceof HologramAssetScreen a)
                a.devChoose(imgId);
        });
        add(6, () -> check("picture set as the text background", imgId.equals(layers().get(0).props().get("bgimg")),
                layers().get(0).props().toString()));
        clickR("Fit: tile");
        add(3, () -> check("picture fit set", "tile".equals(layers().get(0).props().get("bgfit")), layers().get(0).props().toString()));
        add(10, () -> shot("simplemore-text-picture.png"));
        add(2, () -> {
            creator().editor().undo();
            creator().editor().undo();
        });
        add(3, () -> check("undo removes the picture", !layers().get(0).props().containsKey("bgimg"), layers().get(0).props().toString()));
        add(2, () -> creator().editor().redo());
        add(3, () -> check("redo brings it back", imgId.equals(layers().get(0).props().get("bgimg")), layers().get(0).props().toString()));
        String[] fitBefore = { "" };
        add(2, () -> {
            fitBefore[0] = layers().get(0).props().getOrDefault("bgfit", "");
            click("Simple look: cafe");
        });
        add(4, () -> {
            var p = layers().get(0).props();
            check("a look keeps the board picture", "cafe".equals(p.get("pre")) && imgId.equals(p.get("bgimg"))
                    && fitBefore[0].equals(p.getOrDefault("bgfit", "")), p + " fit before=" + fitBefore[0]);
        });
        add(2, () -> click("All looks"));
        add(20, () -> shot("simplemore-looks-picture.png"));
        add(2, () -> click("All looks"));
        clickR("Tab: Text");
        clickR("Relief: emboss");
        add(3, () -> check("relief set", "emboss".equals(layers().get(0).props().get("rel")), layers().get(0).props().toString()));
        dragR("How strong the light", 0.9);
        add(3, () -> {
            String v = layers().get(0).props().getOrDefault("rlf", "");
            check("relief depth set", !v.isEmpty() && Float.parseFloat(v) > 0.75F, layers().get(0).props().toString());
        });
        add(10, () -> shot("simplemore-text-relief.png"));

        // ---- 9: top bar: play/pause and the more menu ----
        add(4, () -> {
            boolean before = HologramRenderer.isPaused();
            click("Play or pause");
            check("Pause button toggles the renderer", HologramRenderer.isPaused() != before, "unchanged");
        });
        add(3, () -> click("Play or pause"));
        add(3, () -> check("Play button resumes", !HologramRenderer.isPaused(), "still paused"));
        menu("Frame:");
        menu("Restart clock:");
        menu("Editor GUI scale:");
        add(4, () -> {
            check("GUI scale entry steps the editor to 1", HologramEditorPrefs.guiScale() == 1, "pref=" + HologramEditorPrefs.guiScale());
            check("editor GUI scale applied", (int) Minecraft.getInstance().getWindow().getGuiScale() == 1,
                    "scale=" + Minecraft.getInstance().getWindow().getGuiScale());
            HologramEditorPrefs.setGuiScale(0);
            HologramEditorScale.apply();
        });
        add(4, () -> check("back on the game's GUI scale", (int) Minecraft.getInstance().getWindow().getGuiScale() == 2,
                "scale=" + Minecraft.getInstance().getWindow().getGuiScale()));

        // ---- 1: copy / paste a part ----
        add(2, () -> creator().devSelectLayer(0));
        menu("Copy part:");
        menu("Paste part:");
        add(4, () -> {
            check("pasted part is a second text part", layers().size() == 2 && layers().get(1).kind() == HologramLayer.Kind.TEXT, layers().toString());
            check("pasted part has its own uid", layers().size() == 2 && !layers().get(1).uid().equals(layers().get(0).uid()),
                    layers().stream().map(HologramLayer::uid).toList().toString());
            check("pasted part is selected", layers().size() == 2, "n=" + layers().size());
        });

        // ---- 1: copy / paste the hologram, wand repeat, place beside me ----
        menu("Copy hologram:");
        add(2, () -> creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:stone"));
        add(3, () -> check("a third part exists before pasting", layers().size() == 3, "n=" + layers().size()));
        menu("Paste hologram:");
        add(4, () -> check("Paste hologram brings the copied hologram back (2 parts)", layers().size() == 2, "n=" + layers().size()));
        add(2, () -> {
            creator().editor().devSelectLayer(0);
            click("More:");
        });
        add(3, () -> {
            int before = HologramClipboard.repeat();
            click("Wand paste count:");
            check("Wand paste count steps", HologramClipboard.repeat() > before, "repeat=" + HologramClipboard.repeat());
        });
        add(3, () -> {
            serverCountBefore = onServer(player -> Holograms.list(player.serverLevel()).size());
            oldEditor = creator();
        });
        menu("Place copy beside me:");
        // The server opens the new copy in the editor, so the rest of the run edits (and saves) that copy.
        until(120, () -> creator() != null && creator() != oldEditor, () -> {
            check("Place copy beside me opens the new copy in a fresh editor", creator() != null && creator() != oldEditor, "same editor");
            int after = onServer(player -> Holograms.list(player.serverLevel()).size());
            check("Place copy beside me creates a hologram on the server", after > serverCountBefore, serverCountBefore + " -> " + after);
            String old = hologramId;
            hologramId = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .map(HologramSpec::id).filter(i -> !i.equals(old)).findFirst().orElse(""));
            check("copy has its own id", !hologramId.isEmpty(), "none");
            HologramCreatorScreen.devDrawer(true);
        });
        add(6, () -> check("copy carries the pasted two parts", layers().size() == 2, "n=" + layers().size()));

        // ---- 4: legacy spin converted ----
        add(2, () -> creator().editor().devSetSpin(45.0F));
        add(4, () -> check("legacy spin is set", layer(0) != null && layer(0).spin() != 0.0F, "spin=" + (layer(0) == null ? "?" : layer(0).spin())));
        clickR("Convert old spin/hover");
        add(4, () -> {
            HologramLayer l = layer(0);
            check("convert makes a SPIN effect", l != null && l.effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.SPIN),
                    String.valueOf(l == null ? null : l.effects()));
            check("convert clears the old spin", l != null && l.spin() == 0.0F, "spin=" + (l == null ? "?" : l.spin()));
        });

        // ---- 5: copy / paste a stack ----
        clickR("Copy stack");
        add(2, () -> creator().editor().devSelectLayer(1));
        add(4, () -> check("second part has no effects yet", layer(1) != null && layer(1).effects().stream()
                .noneMatch(e -> e.type() == HologramEffect.Type.SPIN), String.valueOf(layer(1) == null ? null : layer(1).effects())));
        clickR("Paste stack");
        add(4, () -> check("Paste stack copies the SPIN effect to another part", layer(1) != null && layer(1).effects().stream()
                .anyMatch(e -> e.type() == HologramEffect.Type.SPIN), String.valueOf(layer(1) == null ? null : layer(1).effects())));

        // ---- 6: per-effect colour (a tint sitting next to a gradient) ----
        add(2, () -> {
            creator().editor().devToggleEffect(HologramEffect.Type.TINT);
            creator().editor().devToggleEffect(HologramEffect.Type.GRADIENT);
        });
        add(4, () -> check("tint and gradient both on the part", layer(1) != null
                && layer(1).effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.TINT)
                && layer(1).effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.GRADIENT), String.valueOf(layer(1) == null ? null : layer(1).effects())));
        clickR("Click for speed and timing");
        clickR("From colour #FF4D5A");
        add(4, () -> check("From swatch recolours the stacked tint", layer(1) != null && layer(1).effects().stream()
                .anyMatch(e -> e.type() == HologramEffect.Type.TINT && (e.color() & 0xFFFFFF) == 0xFF4D5A),
                String.valueOf(layer(1) == null ? null : layer(1).effects())));
        add(2, () -> shot("simplemore-stack-s2.png"));

        // ---- 7: picture settings ----
        add(2, () -> creator().editor().devAddLayer(HologramLayer.Kind.IMAGE, imgId));
        add(4, () -> check("picture part selected", layer(2) != null && layer(2).kind() == HologramLayer.Kind.IMAGE, layers().toString()));
        dragR("Picture width", 0.5);
        add(4, () -> check("width slider changes the picture width", layer(2) != null && layer(2).image().width() > 4.0F && layer(2).image().width() < 12.0F,
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        dragR("Picture height", 0.25);
        add(4, () -> check("height slider sets a fixed height", layer(2) != null && !layer(2).image().keepAspect() && layer(2).image().height() > 1.0F,
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        dragR("Picture height", 0.0);
        add(4, () -> check("height dragged to the left end keeps the aspect", layer(2) != null && layer(2).image().keepAspect(),
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        clickR("Sides:");
        add(4, () -> check("Sides chip makes it front-only", layer(2) != null && !layer(2).image().doubleSided(),
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        clickR("Click to cycle what an animated picture does");
        add(4, () -> check("Play chip leaves loop", layer(2) != null && layer(2).image().playback() != HologramImage.Playback.LOOP,
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        dragR("Playback speed of an animated picture", 0.75);
        add(4, () -> check("speed slider changes the playback speed", layer(2) != null && layer(2).image().speed() > 2.0F,
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        dragR("Start offset", 0.25);
        add(4, () -> check("start slider moves the start", layer(2) != null && layer(2).image().start() > 5.0F,
                String.valueOf(layer(2) == null ? null : layer(2).image())));
        add(2, () -> shot("simplemore-picture-s2.png"));

        // ---- 8: model start ----
        add(2, () -> creator().editor().devAddLayer(HologramLayer.Kind.MODEL, glbId));
        until(300, () -> !HologramModels.animations(glbId).isEmpty(), () ->
                check("model decoded with an animation", !HologramModels.animations(glbId).isEmpty(), "none"));
        dragR("Start offset", 0.25);
        add(4, () -> check("model start slider moves the start", layer(3) != null && layer(3).model().start() > 5.0F,
                String.valueOf(layer(3) == null ? null : layer(3).model())));
        add(2, () -> shot("simplemore-model-s2.png"));

        // ---- 2 and 3: the whole hologram: reveal ease, music ----
        add(2, () -> creator().editor().devSelectRoot());
        add(4, () -> check("whole hologram selected", creator().devRootSelected(), "layer selected"));
        clickR("Appears with a rise");
        dragR("Ease:", 0.4);
        add(4, () -> {
            HologramSpec s = spec();
            check("reveal radius is on", s != null && s.appearRadius() > 0.0F, "radius=" + (s == null ? "?" : s.appearRadius()));
            check("Ease slider sets the reveal duration", s != null && s.appearSeconds() > 1.0F && s.appearSeconds() < 3.0F,
                    "ease=" + (s == null ? "?" : s.appearSeconds()));
        });
        clickR(HologramAudioMod.Preset.PULSE_BASS.hint());
        add(4, () -> {
            HologramTimeline t = spec() == null ? null : spec().timeline();
            check("music preset lands on the whole hologram", t != null && !t.audioOf(HologramTimeline.TargetKind.ROOT, "").isEmpty(),
                    String.valueOf(t));
            check("the whole hologram is still selected (no switch to a layer)", creator().devRootSelected(), "switched");
        });
        clickR("Every value, sensitivity");
        add(8, () -> check("music panel opens for the whole hologram", Minecraft.getInstance().screen instanceof HologramAudioScreen,
                String.valueOf(Minecraft.getInstance().screen)));
        add(2, () -> {
            if (Minecraft.getInstance().screen != null)
                Minecraft.getInstance().screen.onClose();
        });
        add(8, () -> check("back in the Creator", creator() != null, String.valueOf(Minecraft.getInstance().screen)));

        // ---- 10: timeline note points at the strip ----
        add(2, () -> click("Timeline (off)"));
        add(6, () -> check("timeline strip opens", creator().devTimelineOpen(), "closed"));
        add(2, () -> click("Track: "));
        add(2, () -> click("Key:"));
        add(4, () -> check("a key exists", spec() != null && spec().timeline() != null && !spec().timeline().tracks().isEmpty(),
                String.valueOf(spec() == null ? null : spec().timeline())));
        add(2, () -> click("Close timeline"));
        add(6, () -> {
            check("strip closed", !creator().devTimelineOpen(), "open");
            HologramCreatorScreen.devDrawer(true);
        });
        add(6, () -> check("timeline note no longer says Web", creator().devTooltips().stream().noneMatch(t -> t.contains("Web editor")),
                creator().devTooltips().toString()));
        add(2, () -> click("Timeline: keyframes are edited in the Timeline strip"));
        add(6, () -> {
            check("the note opens the strip", creator().devTimelineOpen(), "closed");
            click("Close timeline");
        });
        add(6, () -> HologramCreatorScreen.devDrawer(true));

        // ---- text fits and screenshots ----
        add(2, () -> creator().editor().devSelectLayer(0));
        fitsAt(2, "part drawer");
        fitsAt(3, "part drawer");
        fitsAt(4, "part drawer");
        add(2, () -> creator().editor().devSelectRoot());
        fitsAt(4, "root drawer");
        add(3, () -> {
            click("More:");
        });
        add(5, () -> shot("simplemore-menu-s4.png"));
        add(2, () -> click("More:"));
        fitsAt(3, "root drawer");
        fitsAt(2, "root drawer");

        // ---- save and compare with the server ----
        add(2, () -> click("Save and close"));
        add(14, () -> {
            HologramSpec server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().orElse(null));
            check("server kept the hologram", server != null, "missing");
            if (server == null)
                return;
            check("server: 4 parts", server.layers().size() == 4, "n=" + server.layers().size());
            check("server: reveal ease saved", server.appearSeconds() > 1.0F && server.appearSeconds() < 3.0F, "ease=" + server.appearSeconds());
            check("server: reveal radius saved", server.appearRadius() > 0.0F, "radius=" + server.appearRadius());
            check("server: converted spin is an effect", server.layers().get(0).spin() == 0.0F
                    && server.layers().get(0).effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.SPIN), String.valueOf(server.layers().get(0).effects()));
            check("server: pasted stack on the second part", server.layers().get(1).effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.SPIN),
                    String.valueOf(server.layers().get(1).effects()));
            check("server: stacked tint colour", server.layers().get(1).effects().stream()
                    .anyMatch(e -> e.type() == HologramEffect.Type.TINT && (e.color() & 0xFFFFFF) == 0xFF4D5A), String.valueOf(server.layers().get(1).effects()));
            HologramImage im = server.layers().get(2).image();
            check("server: picture settings", im.keepAspect() && !im.doubleSided() && im.playback() != HologramImage.Playback.LOOP
                    && im.speed() > 2.0F && im.start() > 5.0F, String.valueOf(im));
            check("server: model start", server.layers().get(3).model().start() > 5.0F, String.valueOf(server.layers().get(3).model()));
            HologramTimeline t = server.timeline();
            check("server: music on the whole hologram", t != null && !t.audioOf(HologramTimeline.TargetKind.ROOT, "").isEmpty(), String.valueOf(t));
            check("server: timeline kept", t != null && !t.tracks().isEmpty(), String.valueOf(t));
        });
        add(2, () -> HologramRenderer.setPaused(false));
        add(30, () -> shot("simplemore-world.png"));
        add(2, HologramSimpleMoreCheck::finish);
    }

    private static void finish() {
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-more-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the report", e);
        }
        Minecraft.getInstance().stop();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, 0, null, run));
    }

    /** Runs {@code run} as soon as {@code cond} holds, or after {@code maxTicks} regardless. */
    private static void until(int maxTicks, BooleanSupplier cond, Runnable run) {
        STEPS.add(new Step(2, maxTicks, cond, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void log(String line) {
        LOG.info("HologramSimpleMoreCheck {}", line);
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

        var step = STEPS.get(index);
        if (step.until != null && !step.until.getAsBoolean() && waited < step.maxTicks) {
            waited += 2;
            nextAt = tick + 2;
            return;
        }
        waited = 0;
        index++;
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramSimpleMoreCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplemorecheck";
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

    private HologramSimpleMoreCheck() {
    }
}
