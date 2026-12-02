package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramTimelinePlayer;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
import dev.watdafawx.foxstweaks.hologram.Holograms;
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
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Dev-only check of the timeline strip's second batch: tint and effect tracks (sub-lanes, "+ Track", effect reorder),
 * key editing (Shift-click, box select, arrow nudge, copy/paste, exact time/value entry), snap and BPM, Fit, the game
 * clock, the curve editor (presets, CUBIC handles, cycling keeps handles), caps, undo, and the server's copy after
 * Done. Screenshots at GUI scale 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramTimeline2Check} on rig. Report:
 * {@code run-hologram-timeline2/foxstweaks-hologram-timeline2-check.txt}.
 */
public final class HologramTimeline2Check {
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

    private static final int RED = 0xFF4D5A, BLUE = 0x4CC9F0;
    private static final HologramTimeline.TargetKind LAYER = HologramTimeline.TargetKind.LAYER;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTimeline2Check::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.editor().current().layers();
    }

    private static String name(int i) {
        var l = layers();
        return i < l.size() ? l.get(i).shortName() : "?";
    }

    private static String uid(int i) {
        var l = layers();
        return i < l.size() ? l.get(i).uid() : "";
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
    }

    private static void rightClick(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 1);
        check("right-click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
    }

    private static void key(int glfw, int mods) {
        creator().devKey(glfw, mods);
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

    private static HologramTimeline tl() {
        var c = creator();
        return c == null ? null : c.devTimeline();
    }

    @Nullable
    private static HologramTimeline.Track track(String id, HologramTimeline.Prop prop, int effect) {
        HologramTimeline t = tl();
        if (t == null)
            return null;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == LAYER && tr.id().equals(id) && tr.prop() == prop && tr.effect() == effect)
                return tr;
        return null;
    }

    private static String keys(@Nullable HologramTimeline.Track t) {
        if (t == null)
            return "no track";
        StringBuilder sb = new StringBuilder();
        for (HologramTimeline.Key k : t.keys())
            sb.append(String.format(Locale.ROOT, "%.3f=%s(%s %.2f,%.2f,%.2f,%.2f) ", k.time(),
                    t.prop() == HologramTimeline.Prop.TINT ? String.format("#%06X", (int) k.value()) : String.format(Locale.ROOT, "%.3f", k.value()),
                    k.ease(), k.x1(), k.y1(), k.x2(), k.y2()));
        return sb.toString().trim();
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 1.0E-3F;
    }

    /** Evaluates the editor's timeline as the renderer does and returns layer {@code li}'s {@code prop}. */
    private static float eval(int li, HologramTimeline.Prop prop, double t) {
        var spec = creator().editor().current();
        HologramTimeline tl = spec.timeline();
        if (tl == null)
            return Float.NaN;
        HologramTimelineEval.evaluate(tl, spec.groups(), spec.layers(), t);
        return HologramTimelineEval.layer(tl, li, prop);
    }

    /** Keyed effect strengths of layer {@code li} at {@code t}. */
    private static float[] evalEffects(int li, double t) {
        var spec = creator().editor().current();
        HologramTimeline tl = spec.timeline();
        float[] out = new float[HologramSpec.MAX_EFFECTS];
        java.util.Arrays.fill(out, Float.NaN);
        if (tl == null)
            return out;
        HologramTimelineEval.evaluate(tl, spec.groups(), spec.layers(), t);
        HologramTimelineEval.effects(tl, LAYER, li, out);
        return out;
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        // The ruler spans the visible window; reset Fit first so the fraction maps to clip time.
        check("scrub to " + seconds, c != null && !c.devZoomed() && c.devDrag("Scrub", seconds / len), "no ruler or zoomed");
    }

    private static String clientTag = "";
    private static int capRefusals;
    private static int capAdds;
    private static float[] savedHandles;

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("strip text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("timeline2-s" + scale + "-" + tag + ".png");
        });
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
        });
        add(10, () -> {
            guiScale(2);
            edit();
        });
        add(10, () -> check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(4, () -> click("Start: Sign"));
        add(4, () -> creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:stone"));
        add(6, () -> check("two parts", layers().size() == 2, String.valueOf(layers().size())));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2); // 0.1 s
        });
        add(2, () -> click("Length:"));
        add(4, () -> check("length 5 s", tl() != null && near(tl().length(), 5.0F), String.valueOf(tl())));

        // ---- tint track through "+ Track" ----
        add(2, () -> creator().devSelectLayer(0));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("+ Track: add a tint"));
        add(4, () -> {
            check("+ Track menu opens", creator().devMenuOpen(), "closed");
            shot("timeline2-s2-track-menu.png");
        });
        add(2, () -> click("Add track: Tint"));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("tint track added with a white key at 0", t != null && t.keys().size() == 1 && near(t.keys().get(0).time(), 0)
                    && ((int) t.keys().get(0).value() & 0xFFFFFF) == 0xFFFFFF, keys(t));
            check("menu closed after adding", !creator().devMenuOpen(), "open");
            check("row folds open with a tint sub-lane", creator().devTooltips().stream().anyMatch(s -> s.startsWith("Sub-track: ")),
                    creator().devTooltips().toString());
        });
        add(2, () -> click(String.format("Tint key: #%06X", RED)));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("swatch sets the selected tint key", t != null && ((int) t.keys().get(0).value() & 0xFFFFFF) == RED, keys(t));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("undo puts the tint back", t != null && ((int) t.keys().get(0).value() & 0xFFFFFF) == 0xFFFFFF, keys(t));
            creator().editor().redo();
        });
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("redo applies it again", t != null && ((int) t.keys().get(0).value() & 0xFFFFFF) == RED, keys(t));
        });
        add(2, () -> scrubTo(2.0));
        add(2, () -> click("Key track: " + name(0) + " Tint"));
        add(4, () -> click(String.format("Tint key: #%06X", BLUE)));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("second tint key at 2 s is blue", t != null && t.keys().size() == 2 && near(t.keys().get(1).time(), 2.0F)
                    && ((int) t.keys().get(1).value() & 0xFFFFFF) == BLUE, keys(t));
            int mid = (int) eval(0, HologramTimeline.Prop.TINT, 1.0) & 0xFFFFFF;
            int want = HologramTimelineEval.lerpColor(RED, BLUE, 0.5F) & 0xFFFFFF;
            check("evaluated tint halfway is the OKLab blend", mid == want, String.format("#%06X vs #%06X", mid, want));
            int end = (int) eval(0, HologramTimeline.Prop.TINT, 3.0) & 0xFFFFFF;
            check("evaluated tint after the last key holds blue", end == BLUE, String.format("#%06X", end));
            shot("timeline2-s2-tint.png");
        });

        // ---- effect tracks ----
        add(2, () -> creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.PULSE).withStrength(0.5F),
                HologramEffect.of(HologramEffect.Type.SWAY).withStrength(20.0F))));
        add(4, () -> check("two effects on part 1", creator().devEffects().size() == 2, String.valueOf(creator().devEffects())));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("+ Track: add a tint"));
        add(4, () -> click("Add track: FX2 " + HologramEffect.Type.SWAY.shortName())); // "FX2 speed" is listed too
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.EFFECT, 1);
            check("effect track for FX2 (sway) keyed at 0 with 20", t != null && t.keys().size() == 1 && near(t.keys().get(0).value(), 20.0F), keys(t));
            check("effect sub-lane shown", creator().devTooltips().stream().anyMatch(s -> s.startsWith("Sub-track: " + name(0).substring(0, Math.min(4, name(0).length())))),
                    creator().devTooltips().toString());
        });
        add(2, () -> scrubTo(1.0));
        add(2, () -> {
            // The drawer's sway slider: same bridge (creatorSetEffects), paused on 1 s with a track -> auto-key.
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(0), fx.get(1).withStrength(45.0F)));
        });
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.EFFECT, 1);
            check("changing the effect on a paused playhead keys it", t != null && t.keys().size() == 2
                    && near(t.keys().get(1).time(), 1.0F) && near(t.keys().get(1).value(), 45.0F), keys(t));
            float[] fx = evalEffects(0, 0.5);
            check("evaluated FX2 strength halfway", near(fx[1], 32.5F), java.util.Arrays.toString(fx));
            check("untracked FX1 is not keyed", Float.isNaN(fx[0]), java.util.Arrays.toString(fx));
        });
        add(2, () -> {
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(1), fx.get(0))); // drawer reorder: sway moves to the top
        });
        add(4, () -> {
            var moved = track(uid(0), HologramTimeline.Prop.EFFECT, 0);
            var old = track(uid(0), HologramTimeline.Prop.EFFECT, 1);
            check("reorder moves the effect track with its effect", moved != null && old == null && moved.keys().size() == 2
                    && near(moved.keys().get(1).value(), 45.0F), keys(moved) + " / old " + keys(old));
            check("sway is now FX1", creator().devEffects().get(0).type() == HologramEffect.Type.SWAY, String.valueOf(creator().devEffects()));
            float[] fx = evalEffects(0, 0.5);
            check("evaluated strength follows the moved effect", near(fx[0], 32.5F) && Float.isNaN(fx[1]), java.util.Arrays.toString(fx));
        });
        add(2, () -> {
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(1))); // drawer delete of sway
        });
        add(4, () -> {
            var t = tl();
            long fxTracks = t == null ? -1 : t.tracks().stream().filter(tr -> tr.prop() == HologramTimeline.Prop.EFFECT).count();
            check("deleting the effect drops its track", fxTracks == 0, t == null ? "null" : t.summary());
            creator().editor().undo();
        });
        add(4, () -> check("undo brings effect and track back", track(uid(0), HologramTimeline.Prop.EFFECT, 0) != null
                && creator().devEffects().size() == 2, String.valueOf(creator().devEffects())));

        // ---- Shift-click, box select, nudge ----
        add(2, () -> click("Track key at 0.00 s on " + name(0) + " Tint"));
        add(4, () -> check("click selects one key", creator().devSelectedKeyCount() == 1, String.valueOf(creator().devSelectedKeyCount())));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Track key at 2.00 s on " + name(0) + " Tint");
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> check("Shift-click adds a key", creator().devSelectedKeyCount() == 2, String.valueOf(creator().devSelectedKeyCount())));
        add(2, () -> check("box drag over 0.5..2.3 s", creator().devBoxSelect(0.5, 2.3), "no lane"));
        add(4, () -> check("box selects the tint key at 2 s and the effect key at 1 s", creator().devSelectedKeyCount() == 2
                && near(creator().devSelectedKeyTime(), 1.0F), creator().devSelectedKeyCount() + " from " + creator().devSelectedKeyTime()));
        add(2, () -> key(GLFW.GLFW_KEY_RIGHT, 0));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            var fx = track(uid(0), HologramTimeline.Prop.EFFECT, 0);
            check("arrow nudges the box by the snap step (0.1 s)", tint != null && fx != null && near(tint.keys().get(1).time(), 2.1F)
                    && near(fx.keys().get(1).time(), 1.1F) && near(tint.keys().get(0).time(), 0.0F), keys(tint) + " / " + keys(fx));
        });
        add(2, () -> key(GLFW.GLFW_KEY_LEFT, GLFW.GLFW_MOD_SHIFT));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("Shift+arrow nudges by 0.01 s", tint != null && near(tint.keys().get(1).time(), 2.09F), keys(tint));
        });

        // ---- exact entry ----
        add(2, () -> click("Track key at 2.09 s on " + name(0) + " Tint"));
        add(2, () -> click("Key time:"));
        add(4, () -> check("time box opens", creator().devBoxOpen(), "closed"));
        add(2, () -> check("type 2.5 + Enter", creator().devTypeBox("2.5", true), "box not focused"));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("exact time applies", tint != null && near(tint.keys().get(1).time(), 2.5F), keys(tint));
            check("box closes on Enter", !creator().devBoxOpen(), "open");
        });
        add(2, () -> click("Key value:"));
        add(4, () -> shot("timeline2-s2-exact-entry.png"));
        add(2, () -> check("type 00FF00 + Enter", creator().devTypeBox("00FF00", true), "box not focused"));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("exact tint value applies", tint != null && ((int) tint.keys().get(1).value() & 0xFFFFFF) == 0x00FF00, keys(tint));
        });
        add(2, () -> click("Key time:"));
        add(2, () -> check("type 4 + Esc", creator().devTypeBox("4", false), "box not focused"));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("Esc cancels the entry", tint != null && near(tint.keys().get(1).time(), 2.5F) && !creator().devBoxOpen(), keys(tint));
            check("strip still open after the box's Esc", creator().devTimelineOpen(), "closed");
        });

        // ---- bad text stays open and red; an out-of-range time is clamped to the clip ----
        add(2, () -> click("Key time:"));
        add(2, () -> check("type abc + Enter", creator().devTypeBox("abc", true), "box not focused"));
        add(3, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("bad time text keeps the box open and red", creator().devBoxOpen() && creator().devBoxInvalid(), "open=" + creator().devBoxOpen());
            check("bad time text changes nothing", tint != null && near(tint.keys().get(1).time(), 2.5F), keys(tint));
        });
        add(2, () -> check("type 999 + Enter", creator().devTypeBox("999", true), "box not focused"));
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("a time past the clip is limited, with a toast", String.valueOf(creator().devToast()).contains("limited") && !creator().devBoxOpen(),
                    creator().devToast());
            check("the key stays inside the clip", tint != null && tint.keys().stream().allMatch(k -> k.time() <= 60F), keys(tint));
            creator().editor().undo();
        });
        add(4, () -> {
            var tint = track(uid(0), HologramTimeline.Prop.TINT, 0);
            check("undo puts the key back at 2.5 s", tint != null && near(tint.keys().get(1).time(), 2.5F), keys(tint));
        });

        // ---- copy / paste onto the other part ----
        add(2, () -> click("Track key at 0.00 s on " + name(0) + " Tint"));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Track key at 2.50 s on " + name(0) + " Tint");
            HologramCreatorScreen.devShift(false);
        });
        add(2, () -> key(GLFW.GLFW_KEY_C, GLFW.GLFW_MOD_CONTROL));
        add(4, () -> check("copy toast", String.valueOf(creator().devToast()).startsWith("Copied 2 keys"), String.valueOf(creator().devToast())));
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> scrubTo(1.0));
        add(2, () -> key(GLFW.GLFW_KEY_V, GLFW.GLFW_MOD_CONTROL));
        add(4, () -> {
            var t = track(uid(1), HologramTimeline.Prop.TINT, 0);
            check("paste lands on the selected part at the playhead", t != null && t.keys().size() == 2 && near(t.keys().get(0).time(), 1.0F)
                    && near(t.keys().get(1).time(), 3.5F) && ((int) t.keys().get(0).value() & 0xFFFFFF) == RED
                    && ((int) t.keys().get(1).value() & 0xFFFFFF) == 0x00FF00, keys(t));
            check("pasted keys are selected", creator().devSelectedKeyCount() == 2, String.valueOf(creator().devSelectedKeyCount()));
        });
        add(2, () -> click("Paste keys"));
        add(4, () -> {
            var t = track(uid(1), HologramTimeline.Prop.TINT, 0);
            check("Paste button pastes again (replaces same times)", t != null && t.keys().size() == 2, keys(t));
        });

        // ---- snap and BPM ----
        add(2, () -> click("Snap:"));
        add(4, () -> check("Snap chip cycles 0.1 -> 0.25 s", near(creator().devSnapStep(), 0.25F), String.valueOf(creator().devSnapStep())));
        add(2, () -> click("Snap:"));
        add(4, () -> check("Snap beat at 120 BPM = 0.5 s", near(creator().devSnapStep(), 0.5F), String.valueOf(creator().devSnapStep())));
        add(2, () -> click("BPM:"));
        add(4, () -> check("BPM chip cycles to 128", near(creator().devSnapStep(), 60.0F / 128.0F), String.valueOf(creator().devSnapStep())));
        add(2, () -> rightClick("BPM:"));
        add(2, () -> click("Snap:"));
        add(4, () -> check("Snap off", near(creator().devSnapStep(), 0.0F), String.valueOf(creator().devSnapStep())));
        add(2, () -> creator().devSnapMode(2));

        // ---- remove a track from its lane label, undo ----
        add(2, () -> rightClick("Sub-track: " + name(1) + " Tint"));
        add(4, () -> check("right-click on the sub-lane label removes the track", track(uid(1), HologramTimeline.Prop.TINT, 0) == null,
                keys(track(uid(1), HologramTimeline.Prop.TINT, 0))));
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo restores the track", track(uid(1), HologramTimeline.Prop.TINT, 0) != null, "gone"));

        // ---- Fit ----
        add(2, () -> click("Fit:"));
        add(4, () -> {
            float[] v = creator().devView();
            check("Fit zooms to the keys", creator().devZoomed() && v[0] <= 0.0F + 1.0E-3F && v[1] >= 3.5F && v[1] < 5.0F,
                    v[0] + ".." + v[1]);
            shot("timeline2-s2-fit.png");
        });
        add(2, () -> click("Fit:"));
        add(4, () -> check("Fit again shows the whole clip", !creator().devZoomed(), "zoomed"));

        // ---- game clock ----
        add(2, () -> click("Clock:"));
        add(10, () -> {
            check("Clock chip switches to the game clock", creator().devGameClock(), "editor");
            check("game clock releases the playhead override", HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.LIVE,
                    String.valueOf(HologramTimelinePlayer.playheadMode(hologramId)));
        });
        add(2, () -> click("Clock:"));
        add(4, () -> check("Clock back to the editor (paused)", !creator().devGameClock()
                && HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.PAUSE,
                String.valueOf(HologramTimelinePlayer.playheadMode(hologramId))));

        // ---- curve editor on a pose column ----
        add(2, () -> creator().devSelectLayer(0));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(2, () -> scrubTo(2.0));
        add(2, () -> creator().devSetPlace(1, creator().devPlace(1) + 2.0F));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            check("pose keys at 0 and 2 s", t != null && t.keys().size() == 2, keys(t));
        });
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve:"));
        add(4, () -> {
            check("curve popover opens", creator().devCurveOpen(), "closed");
            shot("timeline2-s2-curve.png");
        });
        add(2, () -> click("Curve preset: Out"));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            var z = track(uid(0), HologramTimeline.Prop.OFFSET_Z, 0);
            check("preset Out on the whole column", t != null && z != null && t.keys().get(0).ease() == HologramTimeline.Ease.EASE_OUT
                    && z.keys().get(0).ease() == HologramTimeline.Ease.EASE_OUT, keys(t));
        });
        add(2, () -> click("Curve preset: Back"));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            var k = t == null ? null : t.keys().get(0);
            check("preset Back is a CUBIC overshoot", k != null && k.ease() == HologramTimeline.Ease.CUBIC && near(k.y1(), 1.56F), keys(t));
        });
        add(2, () -> check("drag handle 1", creator().devDragHandle(0, 0.2F, 0.9F), "no handle"));
        add(2, () -> check("drag handle 2", creator().devDragHandle(1, 0.7F, 1.3F), "no handle"));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            var k = t.keys().get(0);
            check("handles land where dragged", k.ease() == HologramTimeline.Ease.CUBIC && Math.abs(k.x1() - 0.2F) < 0.02F
                    && Math.abs(k.y1() - 0.9F) < 0.05F && Math.abs(k.x2() - 0.7F) < 0.02F && Math.abs(k.y2() - 1.3F) < 0.05F, keys(t));
            float y0 = t.keys().get(0).value(), y1 = t.keys().get(1).value();
            float mid = eval(0, HologramTimeline.Prop.OFFSET_Y, 1.0);
            float want = y0 + (y1 - y0) * HologramTimelineEval.cubicBezier(k.x1(), k.y1(), k.x2(), k.y2(), 0.5F);
            check("mid-segment value equals the bezier", Math.abs(mid - want) < 1.0E-4F, mid + " vs " + want);
            float lin = y0 + (y1 - y0) * 0.5F;
            check("and differs from linear", Math.abs(mid - lin) > 0.05F, mid + " vs " + lin);
            savedHandles = new float[] { k.x1(), k.y1(), k.x2(), k.y2() };
            shot("timeline2-s2-curve-handles.png");
        });
        add(2, () -> click("Ease:"));
        add(4, () -> {
            var k = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0).keys().get(0);
            check("Ease cycles CUBIC -> Linear", k.ease() == HologramTimeline.Ease.LINEAR, String.valueOf(k));
        });
        add(2, () -> rightClick("Ease:"));
        add(4, () -> {
            var k = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0).keys().get(0);
            check("cycling back to Curve keeps the handles", k.ease() == HologramTimeline.Ease.CUBIC && near(k.x1(), savedHandles[0])
                    && near(k.y1(), savedHandles[1]) && near(k.x2(), savedHandles[2]) && near(k.y2(), savedHandles[3]), String.valueOf(k));
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc closes the curve popover first", !creator().devCurveOpen() && creator().devTimelineOpen(), "strip state"));

        // ---- layout ----
        add(2, () -> click("Track key at 0.00 s on " + name(0) + " Tint"));
        fitsAt(2, "tint");
        fitsAt(3, "tint");
        fitsAt(4, "tint");
        add(2, () -> guiScale(2));
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve:"));
        fitsAt(3, "curve");
        fitsAt(4, "curve");
        add(2, () -> guiScale(2));
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));

        // ---- the track cap through "+ Track" ----
        add(2, () -> {
            for (int i = 0; i < 8; i++)
                creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:stone");
            log("track cap " + ServerConfig.hologramTimelineMaxTracks());
        });
        for (int i = 0; i < 90; i++) {
            int li = 2 + i / 9;
            add(1, () -> {
                if (capRefusals > 0 || li >= layers().size())
                    return;
                creator().devSelectLayer(li);
            });
            add(2, () -> {
                if (capRefusals > 0 || li >= layers().size())
                    return;
                creator().devClick("+ Track: add a tint", 0);
            });
            add(2, () -> {
                if (capRefusals > 0 || li >= layers().size())
                    return;
                if (creator().devClick("Add track: ", 0))
                    capAdds++;
                String toast = creator().devToast();
                if (toast != null && toast.startsWith("Timeline full"))
                    capRefusals++;
            });
        }
        add(4, () -> {
            HologramTimeline t = tl();
            int cap = ServerConfig.hologramTimelineMaxTracks();
            check("track cap refuses + Track past it", capRefusals > 0, "adds " + capAdds + ", tracks " + (t == null ? 0 : t.tracks().size()));
            check("timeline stays within the cap", t != null && t.tracks().size() <= cap, t == null ? "null" : t.tracks().size() + "/" + cap);
            shot("timeline2-s2-cap.png");
        });

        // ---- save and compare with the server ----
        add(2, () -> {
            HologramTimeline t = creator().editor().current().timeline();
            clientTag = t == null ? "null" : t.toTag().toString();
            click("Save and close");
        });
        add(10, () -> {
            String serverTag = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst()
                    .map(s -> s.timeline() == null ? "null" : s.timeline().toTag().toString()).orElse("missing"));
            check("server timeline matches the editor's", serverTag.equals(clientTag), clientTag + "\n  vs " + serverTag);
            check("server keeps tint and effect tracks", serverTag.contains("tint") || serverTag.contains("TINT"), serverTag);
        });
        add(30, () -> shot("timeline2-s2-world.png"));
        add(2, HologramTimeline2Check::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        long passes = REPORT.stream().filter(l -> l.startsWith("PASS")).count();
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")") + " - " + passes + " passed");
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-timeline2-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the report", e);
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

    private static void log(String line) {
        LOG.info("HologramTimeline2Check {}", line);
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

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramTimeline2Check crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-timeline2check";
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

    private HologramTimeline2Check() {
    }
}
