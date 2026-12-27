package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramLooks;
import dev.watdafawx.foxstweaks.client.HologramTextRenderer;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLookStore;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import dev.watdafawx.foxstweaks.hologram.HologramTextMarkup;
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
        List<String> presets = HologramText.presets();
        switch (stage) {
            case 0 -> {
                onServer(player -> {
                    player.serverLevel().setDayTime(6000);
                    player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                    // wandering animals in view change pixels between shots and made the diff boxes flaky
                    player.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
                    for (var e : new java.util.ArrayList<>(java.util.stream.StreamSupport.stream(player.serverLevel().getAllEntities().spliterator(), false).toList()))
                        if (!(e instanceof net.minecraft.world.entity.player.Player))
                            e.discard();
                    player.teleportTo(player.serverLevel(), 0.5, -60.0, 7.5, 180.0F, 0.0F);
                    HologramSpec spec = Holograms.create(player.serverLevel(), POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
                    hologramId = spec == null ? "" : spec.id();
                    return null;
                });
                check("hologram created", !hologramId.isEmpty(), "none");
                wait(40, Boolean.getBoolean("foxstweaks.textCloseOnly") ? 60
                        : Boolean.getBoolean("foxstweaks.textCreatorOnly") ? 7 : 1);
            }
            case 1 -> {
                shot("base.png");
                wait(40, 2); // as in case 3: read before it was written, every preset counted as "no change"
            }
            case 2 -> {
                baseline = pixels("base.png");
                setLayer(presets.get(presetIndex));
                wait(60, 3); // bake + sync
            }
            case 3 -> {
                // the PNG is written on another thread; under a shader pack a big one needs longer than 15 ticks (tubeneon read as unchanged)
                shot("text-" + presets.get(presetIndex) + ".png");
                wait(40, 4);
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
                var q = HologramTextMarkup.parse("[jelly]a[/jelly][swing]b[/swing][sweep]c[/sweep][zoom]d[/zoom]");
                check("tags: jelly, swing, sweep, zoom parse", q.lines[0].equals("abcd") && q.styles[0][0].fx() == HologramTextMarkup.JELLY
                        && q.styles[0][1].fx() == HologramTextMarkup.SWING && q.styles[0][2].fx() == HologramTextMarkup.SWEEP
                        && q.styles[0][3].fx() == HologramTextMarkup.ZOOM, String.join("|", q.lines));
                setText("[jelly]JELLY[/jelly] [swing]SWING[/swing]\\n[sweep]SWEEP[/sweep] [zoom]ZOOM[/zoom]", "neontext");
                wait(50, 70);
            }
            case 70 -> {
                shot("letters-new-a.png");
                wait(7, 71);
            }
            case 71 -> {
                shot("letters-new-b.png");
                wait(15, 72);
            }
            case 72 -> {
                check("jelly/swing/sweep/zoom draw", diff(baseline, pixels("letters-new-a.png")) > 300, "no change");
                check("jelly/swing/sweep/zoom move", diff(pixels("letters-new-a.png"), pixels("letters-new-b.png")) > 100, "no change");
                setProps(" ", java.util.Map.of("bg", "none")); // empty text: a fresh baseline, the sky has drifted since the first one
                wait(40, 90);
            }
            case 90 -> {
                shot("vertical-base.png");
                setText("HOTEL", "hotel");
                wait(60, 73);
            }
            case 73 -> {
                shot("vertical-hotel.png");
                wait(15, 74);
            }
            case 74 -> {
                int[] box = bbox(pixels("vertical-base.png"), pixels("vertical-hotel.png"));
                check("vertical text stands taller than wide", box != null && box[3] - box[1] > 1.6F * (box[2] - box[0]),
                        box == null ? "nothing drawn" : (box[2] - box[0]) + "x" + (box[3] - box[1]));
                setProps("UP", valignProps("top"));
                wait(60, 75);
            }
            case 75 -> {
                shot("valign-top.png");
                setProps("UP", valignProps("bottom"));
                wait(60, 76);
            }
            case 76 -> {
                shot("valign-bottom.png");
                wait(15, 77);
            }
            case 77 -> {
                int[] a = pixels("valign-top.png"), b = pixels("valign-bottom.png");
                float ya = brightCentroidY(a, b), yb = brightCentroidY(b, a);
                check("valign top sits above valign bottom", ya >= 0 && yb >= 0 && ya + 10 < yb, "top y " + ya + ", bottom y " + yb);
                animIndex = 0;
                wait(2, 78);
            }
            case 78 -> { // board animations: two shots of each must differ
                if (animIndex >= ANIMS.length) {
                    wait(2, 100);
                    return;
                }
                setLayer(ANIMS[animIndex]);
                wait(60, 79);
            }
            case 79 -> {
                shot("anim-" + ANIMS[animIndex] + "-a.png");
                // breathe is a slow sine (period ~4.8 s): two shots can land on the same brightness whatever the gap, so it
                // gets three a quarter period apart (24 ticks) and the largest difference counts
                wait("synthwave".equals(ANIMS[animIndex]) ? 24 : 9, 80);
            }
            case 80 -> {
                shot("anim-" + ANIMS[animIndex] + "-b.png");
                if ("synthwave".equals(ANIMS[animIndex]))
                    wait(24, 91);
                else
                    wait(15, 81);
            }
            case 91 -> {
                shot("anim-" + ANIMS[animIndex] + "-c.png");
                wait(15, 81);
            }
            case 81 -> {
                String nm = ANIMS[animIndex];
                int[] pa = pixels("anim-" + nm + "-a.png"), pb = pixels("anim-" + nm + "-b.png");
                int d = diff(pa, pb);
                if ("synthwave".equals(nm)) {
                    int[] pc = pixels("anim-" + nm + "-c.png");
                    d = Math.max(d, Math.max(diff(pa, pc), diff(pb, pc)));
                }
                check("board animation moves: " + nm, d > 40, "diff pixels " + d);
                animIndex++;
                wait(2, 78);
            }
            case 100 -> { // the five new ideas: tube font, arc, per-line sizes, music board
                mc.options.hideGui = true; // F1: the hand bobs between shots and swamped the letter diffs
                setProps(" ", java.util.Map.of("bg", "none"));
                wait(40, 101);
            }
            case 101 -> {
                shot("ideas-base.png");
                setLayer("tubeneon");
                wait(60, 102);
            }
            case 102 -> {
                shot("idea-tubeneon.png");
                setLayer("circus");
                wait(60, 103);
            }
            case 103 -> {
                shot("idea-circus.png");
                setLayer("poster");
                wait(60, 104);
            }
            case 104 -> {
                shot("idea-poster.png");
                setProps("PIZZA PALACE", hidden(board(bare("circus", "arc", "110"), "6", "3")));
                wait(60, 141);
            }
            case 141 -> {
                shot("idea-arc-blank.png");
                setProps("PIZZA PALACE", board(bare("circus", "arc", "110"), "6", "3"));
                wait(60, 105);
            }
            case 105 -> {
                shot("idea-arc-bare.png");
                setProps("BIG TITLE\\nsmall line", hidden(linesBoard())); // black letters on the black board: the letters are then the only change
                wait(60, 140);
            }
            case 140 -> {
                shot("idea-lines-blank.png");
                setProps("BIG TITLE\\nsmall line", linesBoard());
                wait(60, 106);
            }
            case 106 -> {
                shot("idea-lines-bare.png");
                HologramTextRenderer.devMusic = 0.0F;
                setLayer("club");
                wait(60, 107);
            }
            case 107 -> {
                shot("idea-club-quiet.png");
                HologramTextRenderer.devMusic = 1.0F;
                wait(12, 108);
            }
            case 108 -> {
                shot("idea-club-loud.png");
                wait(15, 109);
            }
            case 109 -> {
                HologramTextRenderer.devMusic = -1.0F;
                mc.options.hideGui = false;
                int[] base = pixels("ideas-base.png");
                for (String n : new String[] { "tubeneon", "circus", "poster" }) {
                    int d = diff(base, pixels("idea-" + n + ".png"));
                    check("idea " + n + " draws", d > 300, "diff pixels " + d);
                }
                float[] t = thirdsY(pixels("idea-arc-bare.png"), pixels("idea-arc-blank.png"));
                check("arc: both ends sit lower than the middle", t != null && t[0] > t[1] + 4 && t[2] > t[1] + 4,
                        t == null ? "nothing drawn" : String.format("left %.1f mid %.1f right %.1f", t[0], t[1], t[2]));
                int[] runs = rowRuns(pixels("idea-lines-bare.png"), pixels("idea-lines-blank.png"));
                check("per-line size: top line taller than bottom", runs != null && runs[0] > runs[1] * 1.5F,
                        runs == null ? "no two lines" : "top " + runs[0] + " bottom " + runs[1]);
                int[] q = pixels("idea-club-quiet.png"), l = pixels("idea-club-loud.png");
                int d = diff(q, l);
                float lq = meanLuma(q, base), ll = meanLuma(l, base);
                check("music board: loud differs from quiet", d > 300, "diff pixels " + d);
                check("music board: loud is brighter", ll > lq + 3, String.format("quiet %.1f loud %.1f", lq, ll));
                wait(2, 150);
            }
            case 150 -> { // Minecraft font + looks as data
                long builtIn = HologramLookStore.all().stream().filter(l -> l.source() == HologramLookStore.Source.BUILT_IN).count();
                check("JSON looks: every built-in look loaded", builtIn == 41, "built-in looks " + builtIn);
                for (String n : new String[] { "sign", "wooden", "hanging", "plain" })
                    check("look " + n + " uses the Minecraft font", "mc".equals(HologramText.preset(n).get("font")), String.valueOf(HologramText.preset(n).get("font")));
                check("look neon keeps its own font", !"mc".equals(HologramText.preset("neon").get("font")), String.valueOf(HologramText.preset("neon").get("font")));
                // a look dropped into the config folder shows up after a reload, and goes again
                Path file = HologramLookStore.folder().resolve("zz-check.json");
                try {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, "{\"name\":\"zz-check\",\"sample\":\"HELLO\",\"props\":{\"font\":\"mc\",\"color\":\"FF8800\"}}", StandardCharsets.UTF_8);
                    Files.writeString(file.resolveSibling("zz-broken.json"), "{ this is not json", StandardCharsets.UTF_8);
                } catch (IOException e) {
                    check("config look written", false, e.toString());
                }
                check("config look absent before reload", HologramLookStore.get("zz-check") == null, "already there");
                HologramLooks.reload();
                var cfg = HologramLookStore.get("zz-check");
                check("config-folder look appears after reload", cfg != null && cfg.source() == HologramLookStore.Source.CONFIG
                        && "FF8800".equals(cfg.props().get("color")) && "HELLO".equals(cfg.sample()), String.valueOf(cfg));
                check("a broken look file is skipped, the rest load", HologramLookStore.get("zz-broken") == null
                        && HologramLookStore.names().size() >= 38, String.valueOf(HologramLookStore.names().size()));
                try {
                    Files.deleteIfExists(file);
                    Files.deleteIfExists(file.resolveSibling("zz-broken.json"));
                } catch (IOException e) {
                    log("info could not remove test look: " + e);
                }
                HologramLooks.reload();
                check("config look gone after delete and reload", HologramLookStore.get("zz-check") == null, "still there");
                // crisp letters: with glow, edge and shadow off an mc strip holds almost only 0 and full alpha; an OS font many levels
                var bare = new java.util.LinkedHashMap<String, String>();
                bare.put("font", "mc");
                bare.put("b", "0");
                bare.put("size", "0.5");
                bare.put("color", "FFFFFF");
                bare.put("glow", "0");
                bare.put("shadow", "0");
                bare.put("edgew", "0");
                var strip = HologramTextRenderer.devBakeStrip(HologramLayer.text("Minecraft Font 123", bare, 1.2F), 128);
                int mcLevels = alphaLevels(strip);
                bare.put("font", "sans");
                int osLevels = alphaLevels(HologramTextRenderer.devBakeStrip(HologramLayer.text("Minecraft Font 123", bare, 1.2F), 128));
                check("mc letters are pixel-crisp (few alpha levels)", mcLevels > 0 && mcLevels <= 3, "mc " + mcLevels + " levels, sans " + osLevels);
                check("an OS font is anti-aliased (control)", osLevels > 8, "sans " + osLevels + " levels");
                // relief: raised letters are lit on their top edges and shaded on the bottom ones, carved the reverse
                bare.put("color", "808080");
                bare.put("size", "1");
                float[] flat = edgeLight(HologramTextRenderer.devBakeStrip(HologramLayer.text("HELLO", bare, 1.2F), 128));
                bare.put("rel", "emboss");
                bare.put("rlf", "1");
                float[] up = edgeLight(HologramTextRenderer.devBakeStrip(HologramLayer.text("HELLO", bare, 1.2F), 128));
                bare.put("rel", "engrave");
                float[] down = edgeLight(HologramTextRenderer.devBakeStrip(HologramLayer.text("HELLO", bare, 1.2F), 128));
                bare.remove("rel");
                bare.remove("rlf");
                String rd = "flat " + java.util.Arrays.toString(flat) + " emboss " + java.util.Arrays.toString(up) + " engrave " + java.util.Arrays.toString(down);
                check("flat letters: top and bottom edges alike (control)", Math.abs(flat[0] - flat[1]) < 8.0F, rd);
                check("emboss: top edges lit, bottom shaded", up[0] > flat[0] + 25.0F && up[1] < flat[1] - 25.0F, rd);
                check("engrave: top edges shaded, bottom lit", down[0] < flat[0] - 25.0F && down[1] > flat[1] + 25.0F, rd);
                setText("Minecraft Font 123", "plain");
                wait(60, 151);
            }
            case 151 -> {
                shot("mc-font-plain.png");
                wait(15, 152);
            }
            case 152 -> {
                int d = diff(baseline, pixels("mc-font-plain.png"));
                check("mc font text draws", d > 300, "diff pixels " + d);
                setText("CORNER SHOP", "sign");
                wait(60, 153);
            }
            case 153 -> {
                shot("mc-font-sign.png");
                wait(15, 154);
            }
            case 154 -> {
                int d = diff(baseline, pixels("mc-font-sign.png"));
                check("mc font sign draws", d > 300, "diff pixels " + d);
                check("mc plain and sign shots differ", diff(pixels("mc-font-plain.png"), pixels("mc-font-sign.png")) > 300, "same picture");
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
                HologramCreatorScreen.devDrawer(true); // the text tabs live in the All settings drawer
                shot("creator-text-1-top.png");
                wait(10, 10);
            }
            case 10 -> { // All looks panel, then the second look in the list
                click("All styles (on/off)", 0);
                wait(4, 11);
            }
            case 11 -> {
                reveal("Style tile: " + (presets.size() > 1 ? presets.get(1) : ""));
                wait(4, 92);
            }
            case 92 -> {
                click("Style tile: " + (presets.size() > 1 ? presets.get(1) : ""), 0);
                creator.devLookGrid(false); // closing the panel brings the drawer back
                wait(6, 12);
            }
            case 12 -> {
                // the second look in the list; its props must be the look's own
                String pre = props().getOrDefault("pre", "");
                String want = presets.size() > 1 ? presets.get(1) : "";
                check("Look tile applies a preset (second look in the list)", !pre.isEmpty() && pre.equals(want)
                        && HologramText.preset(want).get("font").equals(props().get("font")), "pre=" + pre + " want=" + want + " font=" + props().get("font"));
                check("Look tile keeps the sample text swapped", HologramText.isSample(layerId()), layerId());
                shot("creator-text-2-hanging.png");
                click("Tab: Motion", 0);
                wait(4, 13);
            }
            case 13 -> {
                reveal("Scroll: left");
                wait(4, 82);
            }
            case 82 -> {
                click("Scroll: left", 0);
                wait(6, 14);
            }
            case 14 -> {
                check("Scroll segment picks left", "left".equals(props().get("scroll")), String.valueOf(props().get("scroll")));
                check("scroll speed appears with a scroll", creator.devReveal("Blocks per second"), "Speed row missing");
                shot("creator-text-3-motion.png");
                click("Tab: Board", 0);
                wait(4, 15);
            }
            case 15 -> {
                reveal("bg: stripes");
                wait(4, 83);
            }
            case 83 -> {
                click("bg: stripes", 0);
                wait(6, 16);
            }
            case 16 -> {
                check("Background segment picks stripes", "stripes".equals(props().get("bg")), String.valueOf(props().get("bg")));
                check("second colour row shows for a pattern", creator.devReveal("Accent: "), "no Colour 2 swatches");
                wait(4, 84);
            }
            case 84 -> {
                click("Accent: #2AF0FF", 0);
                wait(6, 17);
            }
            case 17 -> {
                check("swatch sets the colour", "2AF0FF".equalsIgnoreCase(props().get("bgc2")), String.valueOf(props().get("bgc2")));
                reveal("frame: tube");
                wait(4, 85);
            }
            case 85 -> {
                shot("creator-text-3-board.png");
                click("frame: tube", 0);
                wait(6, 19);
            }
            case 19 -> {
                check("Frame segment picks tube", "tube".equals(props().get("frame")), String.valueOf(props().get("frame")));
                tab("Tab: Motion", 57);
            }
            case 57 -> {
                reveal("Anim: rise");
                wait(4, 86);
            }
            case 86 -> {
                click("Anim: rise", 0);
                wait(6, 58);
            }
            case 58 -> {
                check("board animation picks rise (stripes can move)", "rise".equals(props().get("banim")), String.valueOf(props().get("banim")));
                tab("Tab: Text", 59);
            }
            case 59 -> {
                reveal("Flow: v");
                wait(4, 87);
            }
            case 87 -> {
                click("Flow: v", 0);
                wait(6, 62);
            }
            case 62 -> {
                check("Direction segment stacks the text", "v".equals(props().get("dir")), String.valueOf(props().get("dir")));
                check("align becomes Column when stacked", creator.devReveal("Column: "), "no Column row");
                shot("creator-text-3b-vertical.png");
                reveal("Flow: h");
                wait(4, 88);
            }
            case 88 -> {
                click("Flow: h", 0);
                tab("Tab: Extras", 20);
            }
            case 20 -> {
                reveal("Badge: LIVE");
                wait(4, 89);
            }
            case 89 -> {
                click("Badge: LIVE", 0);
                wait(6, 21);
            }
            case 21 -> {
                check("Badge segment sets a badge", "LIVE".equals(props().getOrDefault("badge", "")), String.valueOf(props().get("badge")));
                check("badge colour shows with a badge", creator.devReveal("Badge: #"), "no badge swatches");
                shot("creator-text-4-extras.png");
                tab("Tab: Letters", 63);
            }
            case 63 -> {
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
                creator.devSelectText(0, 3); // the field shows the letters, not the [wave] pair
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
                creator.devSelectText(0, 0); // styling keeps the selection, this one is about none
                click("Select letters in the text box, then click: wraps them in an outline tag", 0);
                wait(6, 45);
            }
            case 45 -> {
                String id = layerId();
                check("Outline chip wraps the whole text with nothing selected", id.matches("(?s)\\[wave]\\[e=[0-9A-Fa-f]{6}].*\\[/e]\\[/wave]"), id);
                wait(2, 46);
            }
            case 46 -> {
                click("Clear the styles", 0);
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
                reveal("Clear the styles");
                wait(4, 49);
            }
            case 49 -> {
                check("Letters chips reachable at GUI scale 3", creator.devClick("Clear the styles", 1), "Clear tags not in view");
                shot("creator-text-s3-letters.png");
                guiScale(4);
                wait(10, 50);
            }
            case 50 -> {
                check("window really is at GUI scale 4", mc.getWindow().getGuiScale() == 4, String.valueOf(mc.getWindow().getGuiScale()));
                reveal("Clear the styles");
                wait(4, 51);
            }
            case 51 -> {
                check("Letters chips reachable at GUI scale 4", creator.devClick("Clear the styles", 1), "Clear tags not in view");
                shot("creator-text-s4-letters.png");
                guiScale(2);
                wait(10, 120);
            }
            case 120 -> { // Creator: look grid, curve, lines, tube font, music. The panel is scrolled down here: reveal first.
                reveal("Tab: Text");
                wait(4, 137);
            }
            case 137 -> {
                click("Tab: Text", 0);
                wait(4, 138);
            }
            case 138 -> {
                reveal("All styles (on/off)");
                wait(4, 121);
            }
            case 121 -> {
                click("All styles (on/off)", 0);
                wait(6, 122);
            }
            case 122 -> {
                reveal("Style tile: circus");
                wait(4, 123);
            }
            case 123 -> {
                shot("creator-text-7-lookgrid.png");
                click("Style tile: circus", 0);
                wait(6, 124);
            }
            case 124 -> {
                check("Look tile applies circus", "circus".equals(props().get("pre")) && "110".equals(props().get("arc")),
                        props().get("pre") + " arc=" + props().get("arc"));
                reveal("Style tile: poster");
                wait(4, 125);
            }
            case 125 -> {
                click("Style tile: poster", 0);
                wait(6, 126);
            }
            case 126 -> {
                check("Look tile applies poster (two lines)", "poster".equals(props().get("pre")) && layerId().contains("\\n"), layerId());
                creator.devLookGrid(false);
                wait(4, 127);
            }
            case 127 -> {
                reveal("Line 1 size: XL");
                wait(4, 128);
            }
            case 128 -> {
                click("Line 1 size: XL", 0);
                wait(6, 129);
            }
            case 129 -> {
                String ls = props().getOrDefault("lsize", "");
                check("Line size chip sets line 1", ls.startsWith("1.8|"), ls);
                check("Curve slider shows on flat text", creator.devReveal("Bends the text"), "no Curve row");
                reveal("Shape: Tower");
                wait(4, 210);
            }
            case 210 -> {
                click("Shape: Tower", 0);
                wait(6, 211);
            }
            case 211 -> {
                var p = props();
                check("Shape chip Tower sets wrap, facets, bevel and taper at once", "360".equals(p.get("wrap")) && "4".equals(p.get("facets"))
                        && "0.25".equals(p.get("bevel")) && "0.2".equals(p.get("taper")), String.valueOf(p));
                check("Tower shows its own sliders", creator.devReveal("Cuts every corner"), "no Bevel row");
                shot("creator-text-shape-tower.png");
                click("Shape: Flat", 0);
                wait(6, 212);
            }
            case 212 -> {
                var p = props();
                check("Shape chip Flat clears every wrap prop", !p.containsKey("wrap") && !p.containsKey("facets") && !p.containsKey("taper")
                        && !p.containsKey("bevel"), String.valueOf(p));
                reveal("Parts:");
                wait(4, 217);
            }
            case 217 -> {
                click("Parts:", 0);
                wait(4, 218);
            }
            case 218 -> {
                reveal("Copy Ink");
                wait(4, 213);
            }
            case 230 -> {
                click(pendingTab, 0);
                wait(4, pendingNext);
            }
            case 213 -> { // Parts: copy a part, reset it, paste it back
                var p = props();
                plainText = p.getOrDefault("color", "") + "|" + p.getOrDefault("fill", "") + "|" + p.getOrDefault("neon", "");
                click("Copy Ink", 0);
                wait(4, 214);
            }
            case 214 -> {
                click("Reset Ink", 0);
                wait(6, 215);
            }
            case 215 -> {
                var p = props();
                check("Part Reset clears that part only", !p.containsKey("color") && !p.containsKey("fill") && !p.containsKey("neon")
                        && p.containsKey("font"), String.valueOf(p));
                click("Paste Ink", 0);
                wait(6, 216);
            }
            case 216 -> {
                var p = props();
                String now = p.getOrDefault("color", "") + "|" + p.getOrDefault("fill", "") + "|" + p.getOrDefault("neon", "");
                check("Part Paste restores the copied ink in one step", now.equals(plainText) && !plainText.equals("||"), plainText + " vs " + now);
                shot("creator-text-parts.png");
                click("Parts:", 0); // closed again, the tab strip back where the other checks expect it
                reveal("Line 2 colour");
                wait(4, 130);
            }
            case 130 -> {
                String before = props().getOrDefault("lcolor", "");
                plainText = before;
                click("Line 2 colour", 0);
                wait(6, 131);
            }
            case 131 -> {
                String after = props().getOrDefault("lcolor", "");
                check("Line colour swatch changes line 2 only", !after.equals(plainText) && after.split("\\|", -1)[0].equals(plainText.split("\\|", -1)[0]),
                        plainText + " -> " + after);
                shot("creator-text-8-lines.png");
                reveal("Font: tube");
                wait(4, 132);
            }
            case 132 -> {
                click("Font: tube", 0);
                wait(6, 133);
            }
            case 133 -> {
                check("Font segment picks tube", "tube".equals(props().get("font")), String.valueOf(props().get("font")));
                reveal("Tab: Motion");
                wait(4, 139);
            }
            case 139 -> {
                click("Tab: Motion", 0);
                wait(4, 134);
            }
            case 134 -> {
                reveal("Music: beat");
                wait(4, 135);
            }
            case 135 -> {
                click("Music: beat", 0);
                wait(6, 136);
            }
            case 136 -> {
                check("Music segment picks beat", "beat".equals(props().get("bsync")), String.valueOf(props().get("bsync")));
                shot("creator-text-9-music.png");
                wait(4, 22);
            }
            case 22 -> {
                layersBefore = creator.editor().current().layers().size();
                // "+" in the parts list opens the start cards; the Sign card adds a fresh text layer
                check("Add part clickable", creator.devClick("Add a part", 0), "not found");
                wait(4, 190);
            }
            case 190 -> {
                check("Sign card clickable", creator.devClick("Start: Sign", 0), "controls=" + creator.devTooltips());
                wait(8, 23);
            }
            case 23 -> {
                int now = creator.editor().current().layers().size();
                check("Sign card adds a text layer", now == layersBefore + 1, layersBefore + " -> " + now);
                shot("creator-text-5-added.png");
                wait(4, 24);
            }
            case 24 -> {
                String notice = creator.devSaveLook();
                String saved = notice != null && notice.startsWith("Saved style '") ? notice.substring(13, notice.indexOf('\'', 13)) : "";
                Path file = HologramLookStore.folder().resolve(saved + ".json");
                check("Save look writes a file in config/foxstweaks/looks", !saved.isEmpty() && Files.isRegularFile(file), String.valueOf(notice));
                check("saved look is installed after the reload", !saved.isEmpty() && HologramLookStore.get(saved) != null
                        && HologramLookStore.get(saved).source() == HologramLookStore.Source.CONFIG, saved);
                try {
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    check("saved look holds style only (no text key)", text.contains("\"props\"") && !text.contains("\"text\""), text);
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    check("saved look readable", false, e.toString());
                }
                HologramLooks.reload();
                creator.onClose(); // its live preview would otherwise replace the close-up layers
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
                if (!cs[0].endsWith("-back")) { // the backdrop: bricks by default, -dark black concrete, -white white concrete, -sky nothing
                    var wall = cs[0].endsWith("-dark") ? Blocks.BLACK_CONCRETE : cs[0].endsWith("-white") ? Blocks.WHITE_CONCRETE
                            : cs[0].endsWith("-sky") || cs[0].endsWith("-night") ? Blocks.AIR : Blocks.BRICKS;
                    boolean night = cs[0].endsWith("-night");
                    onServer(player -> {
                        var level = player.serverLevel();
                        level.setDayTime(night ? 18000L : 6000L); // every close-up sets its own time of day
                        for (int x = -9; x <= 9; x++)
                            for (int y = -62; y <= -54; y++)
                                level.setBlock(new BlockPos(x, y, -2), wall.defaultBlockState(), 3);
                        return null;
                    });
                }
                if (!cs[0].endsWith("-back")) { // tall (stacked, valign) signs need a step back and a look up to fit
                    boolean tall = cs[0].startsWith("hotel") || cs[0].startsWith("valign") || cs[0].equals("circus");
                    boolean wide = cs[0].equals("poster");
                    boolean ring = cs[0].startsWith("holoring") || cs[0].startsWith("holotower"); // a ring round the origin: stand well back, slightly above
                    onServer(player -> {
                        player.teleportTo(player.serverLevel(), 0.5, -60.0, ring ? 8.0 : tall || wide ? 5.0 : 3.2, 180.0F, ring ? -2.0F : tall ? -14.0F : wide ? 0.0F : 6.0F);
                        return null;
                    });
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
                // rig has no audio device: fake a beat every six frames so the club board's flash shows in the GIF
                HologramTextRenderer.devMusic = nm.equals("club") ? (closeFrame % 6 == 0 ? 1.0F : 0.15F) : -1.0F;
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

    private static int animIndex;
    /** Presets with a board animation: two shots of each must differ. */
    private static final String[] ANIMS = { "hotel", "terminal", "chrome", "starry", "synthwave" };
    private static int closeIdx;
    private static int closeFrame;
    /** name, text, preset, then prop overrides (an empty value removes the prop). */
    private static final String[] EFFECTS = {"wave", "bounce", "shake", "rainbow", "drop", "pulse", "type", "glitch", "flip", "fire", "flicker",
            "jelly", "swing", "sweep", "zoom"};
    private static final String[][] CLOSE_BASE = {
            {"cyberpunk", "NEON DISTRICT", "cyberpunk"},
            {"cyberpunk-wave", "[wave]NEON DISTRICT[/wave]", "cyberpunk", "fx", ""},
            {"cyberticker", HologramText.sampleFor("cyberticker"), "cyberticker"},
            {"led", HologramText.sampleFor("led"), "led"},
            {"neontext", "[wave]NEON[/wave] [fire]FIRE[/fire]", "neontext"},
            {"diner", HologramText.sampleFor("diner"), "diner"},
            {"hacker", HologramText.sampleFor("hacker"), "hacker"},
            {"hotel", "HOTEL", "hotel"},
            {"hotel-2col", "BAR\\nINN", "hotel"},
            {"terminal", HologramText.sampleFor("terminal"), "terminal"},
            {"synthwave", HologramText.sampleFor("synthwave"), "synthwave"},
            {"chrome", HologramText.sampleFor("chrome"), "chrome"},
            {"starry", HologramText.sampleFor("starry"), "starry"},
            {"frost", HologramText.sampleFor("frost"), "frost"},
            {"plain", HologramText.sampleFor("plain"), "plain"},
            {"horror", HologramText.sampleFor("horror"), "horror"},
            {"cybertext", HologramText.sampleFor("cybertext"), "cybertext"},
            {"hazard", HologramText.sampleFor("hazard"), "hazard"},
            {"valign-top", "TOP", "sign", "h", "2.4", "valign", "top"},
            {"tubeneon", HologramText.sampleFor("tubeneon"), "tubeneon"},
            {"circus", HologramText.sampleFor("circus"), "circus"},
            {"poster", HologramText.sampleFor("poster"), "poster"},
            {"club", HologramText.sampleFor("club"), "club"},
            {"hologram", HologramText.sampleFor("hologram"), "hologram"},
            {"holoring", HologramText.sampleFor("holoring"), "holoring"},
            {"holoring-tall", "YOU'RE HIT!  POLICE", "holoring", "size", "1.0", "w", "20"},
            {"holotower", HologramText.sampleFor("holotower"), "holotower"},
            {"holotower-sky", HologramText.sampleFor("holotower"), "holotower"},
            {"holotower-sharp", HologramText.sampleFor("holotower"), "holotower", "bevel", "", "taper", ""},
            {"holotower-hex-sky", HologramText.sampleFor("holotower"), "holotower", "facets", "6", "bevel", "0.2"},
            {"holotower-dark", HologramText.sampleFor("holotower"), "holotower"},
            {"holotower-white", HologramText.sampleFor("holotower"), "holotower"},
            {"holoring-sky", HologramText.sampleFor("holoring"), "holoring"},
            {"holoring-dark", HologramText.sampleFor("holoring"), "holoring"},
            {"hologram-sky", HologramText.sampleFor("hologram"), "hologram"},
            {"hologram-dark", HologramText.sampleFor("hologram"), "hologram"},
            {"cyberpunk-dark", "NEON DISTRICT", "cyberpunk"},
            {"cyberpunk-sky", "NEON DISTRICT", "cyberpunk"},
            {"holotower-night", HologramText.sampleFor("holotower"), "holotower"},
            {"inferno", HologramText.sampleFor("inferno"), "inferno"},
            {"outrun", HologramText.sampleFor("outrun"), "outrun"},
            {"glitch", HologramText.sampleFor("glitch"), "glitch"},
            {"outrun-night", HologramText.sampleFor("outrun"), "outrun"},
            {"tubeneon-night", HologramText.sampleFor("tubeneon"), "tubeneon"},
            {"holoring-night", HologramText.sampleFor("holoring"), "holoring"},
            {"hologram-night", HologramText.sampleFor("hologram"), "hologram"},
            {"cyberpunk-night", "NEON DISTRICT", "cyberpunk"},
    };
    /** Base looks, then every letter effect from the front, then from behind (a "-back" case moves the camera for the rest). */
    private static final String[][] CLOSE = java.util.stream.Stream.of(
            java.util.Arrays.stream(CLOSE_BASE),
            java.util.Arrays.stream(EFFECTS).map(e -> new String[]{"fx-" + e, "[" + e + "]" + e.toUpperCase() + " TEXT[/" + e + "]", "neontext"}),
            java.util.stream.Stream.of(
                    new String[]{"neontext-back", "[wave]NEON[/wave] [fire]FIRE[/fire]", "neontext"},
                    new String[]{"cyberpunk-back", "[wave]NEON[/wave] DISTRICT", "cyberpunk"}),
            java.util.Arrays.stream(EFFECTS).map(e -> new String[]{"fx-" + e + "-back", "[" + e + "]" + e.toUpperCase() + " TEXT[/" + e + "]", "neontext"}))
            .flatMap(x -> x)
            // build.bat runHologramTextClose -PcloseNames=hologram,holoring runs just those close-ups
            .filter(cs -> System.getProperty("foxstweaks.textCloseNames") == null
                    || java.util.Arrays.asList(System.getProperty("foxstweaks.textCloseNames").split(",")).contains(cs[0]))
            .toArray(String[][]::new);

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

    private static String pendingTab;
    private static int pendingNext;

    /** Clicks a tab even when the panel is scrolled down (a tall gallery above pushes the strip off screen): scroll to it, let it draw, click. */
    private static void tab(String tooltip, int next) {
        reveal(tooltip);
        pendingTab = tooltip;
        pendingNext = next;
        wait(4, 230);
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

    private static java.util.Map<String, String> valignProps(String where) {
        var over = new java.util.LinkedHashMap<>(HologramText.preset("plain"));
        over.put("bg", "solid");
        over.put("bgc", "000000");
        over.put("h", "3");
        over.put("valign", where);
        return over;
    }

    private static void setProps(String text, java.util.Map<String, String> props) {
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            Holograms.save(player.serverLevel(), spec.withLayers(List.of(HologramLayer.text(text, props, 1.2F))));
            Holograms.sync(player.serverLevel());
            return null;
        });
    }

    private static int lastWidth;

    /**
     * Box {x0, y0, x1, y1} of the dense part of the difference, or null. Only rows and columns holding at least 30% of
     * the busiest one count: drifting clouds differ too, but thinly, and a plain bounding box spanned the whole sky.
     */
    private static int[] bbox(int[] a, int[] b) {
        if (a.length == 0 || a.length != b.length || lastWidth <= 0)
            return null;
        int w = lastWidth, h = a.length / w;
        int[] cols = new int[w], rows = new int[h];
        for (int i = 0; i < a.length; i++)
            if (differs(a[i], b[i]))
                cols[i % w]++;
        int[] xs = denseSpan(cols);
        if (xs == null)
            return null;
        for (int i = 0; i < a.length; i++) { // rows only inside the dense columns, so a cloud edge cannot widen them
            int x = i % w;
            if (x >= xs[0] && x <= xs[1] && differs(a[i], b[i]))
                rows[i / w]++;
        }
        int[] ys = denseSpan(rows);
        return xs == null || ys == null ? null : new int[] { xs[0], ys[0], xs[1], ys[1] };
    }

    private static int[] denseSpan(int[] counts) {
        int max = 0;
        for (int n : counts)
            max = Math.max(max, n);
        if (max < 5)
            return null;
        int lo = -1, hi = -1;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] >= max * 0.3F) {
                if (lo < 0)
                    lo = i;
                hi = i;
            }
        }
        return new int[] { lo, hi };
    }

    /** Mean y of the bright pixels of {@code a} where it differs from {@code b} (the text that moved), or -1. */
    private static float brightCentroidY(int[] a, int[] b) {
        if (a.length == 0 || a.length != b.length || lastWidth <= 0)
            return -1;
        long sum = 0;
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            int p = a[i];
            int luma = ((p & 0xFF) + (p >> 8 & 0xFF) + (p >> 16 & 0xFF)) / 3;
            if (luma > 170 && differs(a[i], b[i])) {
                sum += i / lastWidth;
                n++;
            }
        }
        return n < 20 ? -1 : sum / (float) n;
    }

    /** A preset with its board, frame, slab and shadow taken away, so only the letters differ from the empty base. */
    private static java.util.Map<String, String> bare(String preset, String key, String value) {
        var m = new java.util.LinkedHashMap<>(HologramText.preset(preset));
        m.put("bg", "none");
        m.put("frame", "none");
        m.remove("slab");
        m.remove("shadow");
        m.remove("edge");
        m.put(key, value);
        return m;
    }

    /** Poster's per-line sizes on a fixed-size flat black board, so text and no text share one board. */
    private static java.util.Map<String, String> linesBoard() {
        var m = board(bare("poster", "lcolor", "FFFFFF|FFFFFF"), "5", "2.2");
        m.put("size", "0.7");
        return m;
    }

    /**
     * A flat black board of a fixed size: a shot with text minus a shot without is then only the letters. Comparing with
     * the empty sky picked up clouds and the hand's bob instead.
     */
    /** The same layout with the letters black on the black board (blank text would show the sample instead). */
    private static java.util.Map<String, String> hidden(java.util.Map<String, String> m) {
        m.put("color", "000000");
        m.put("lcolor", "000000|000000");
        m.put("glow", "0");
        return m;
    }

    private static java.util.Map<String, String> board(java.util.Map<String, String> m, String w, String h) {
        m.put("bg", "solid");
        m.put("bgc", "000000");
        m.put("w", w);
        m.put("h", h);
        return m;
    }

    /** Mean y of the changed pixels in the left, middle and right third of the dense changed box, or null. */
    private static float[] thirdsY(int[] a, int[] base) {
        int[] box = bbox(base, a);
        if (box == null)
            return null;
        int w = lastWidth, span = box[2] - box[0] + 1;
        long[] sum = new long[3];
        int[] n = new int[3];
        for (int i = 0; i < a.length; i++) {
            int x = i % w;
            if (x < box[0] || x > box[2] || !differs(a[i], base[i]))
                continue;
            int t = Math.min(2, (x - box[0]) * 3 / span);
            sum[t] += i / w;
            n[t]++;
        }
        if (n[0] < 20 || n[1] < 20 || n[2] < 20)
            return null;
        return new float[] { sum[0] / (float) n[0], sum[1] / (float) n[1], sum[2] / (float) n[2] };
    }

    /** Heights of the first and last run of changed rows (inside the dense columns), or null when there are not two. */
    private static int[] rowRuns(int[] a, int[] base) {
        int[] box = bbox(base, a);
        if (box == null)
            return null;
        int w = lastWidth, h = a.length / w;
        int[] rows = new int[h];
        for (int i = 0; i < a.length; i++) {
            int x = i % w;
            if (x >= box[0] && x <= box[2] && differs(a[i], base[i]))
                rows[i / w]++;
        }
        java.util.List<int[]> runs = new java.util.ArrayList<>();
        int start = -1, gap = 0;
        for (int y = 0; y < h; y++) {
            boolean on = rows[y] >= 3;
            if (on) {
                if (start < 0)
                    start = y;
                gap = 0;
            } else if (start >= 0 && ++gap > 3) { // a gap of a few rows ends a line
                runs.add(new int[] { start, y - gap });
                start = -1;
                gap = 0;
            }
        }
        if (start >= 0)
            runs.add(new int[] { start, h - 1 });
        runs.removeIf(r -> r[1] - r[0] < 4);
        if (runs.size() < 2)
            return null;
        int[] f = runs.get(0), l = runs.get(runs.size() - 1);
        return new int[] { f[1] - f[0] + 1, l[1] - l[0] + 1 };
    }

    /** Mean luma of {@code a} over the pixels where it differs from {@code base}. */
    private static float meanLuma(int[] a, int[] base) {
        if (a.length == 0 || a.length != base.length)
            return 0;
        long sum = 0;
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            if (!differs(a[i], base[i]))
                continue;
            int p = a[i];
            sum += ((p & 0xFF) + (p >> 8 & 0xFF) + (p >> 16 & 0xFF)) / 3;
            n++;
        }
        return n == 0 ? 0 : sum / (float) n;
    }

    private static boolean differs(int p, int q) {
        return Math.abs((p & 0xFF) - (q & 0xFF)) + Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF))
                + Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > 60;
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

    /** How many different alpha values the strip holds. */
    /** Mean brightness of letter pixels on a top edge (clear 3 px above) and on a bottom edge (clear 3 px below). */
    private static float[] edgeLight(java.awt.image.BufferedImage img) {
        if (img == null)
            return new float[] { -1, -1 };
        double top = 0, bottom = 0;
        int nt = 0, nb = 0;
        for (int y = 3; y < img.getHeight() - 3; y++)
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y);
                if (p >>> 24 < 220)
                    continue;
                int lum = ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255)) / 3;
                if (img.getRGB(x, y - 3) >>> 24 == 0) {
                    top += lum;
                    nt++;
                } else if (img.getRGB(x, y + 3) >>> 24 == 0) {
                    bottom += lum;
                    nb++;
                }
            }
        return new float[] { nt == 0 ? -1 : (float) (top / nt), nb == 0 ? -1 : (float) (bottom / nb) };
    }

    private static int alphaLevels(java.awt.image.BufferedImage img) {
        if (img == null)
            return 0;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int y = 0; y < img.getHeight(); y++)
            for (int x = 0; x < img.getWidth(); x++)
                seen.add(img.getRGB(x, y) >>> 24);
        return seen.size();
    }

    private static int[] pixels(String name) {
        try (InputStream in = Files.newInputStream(Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve(name));
             NativeImage img = NativeImage.read(in)) {
            int[] out = new int[img.getWidth() * img.getHeight()];
            lastWidth = img.getWidth();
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
