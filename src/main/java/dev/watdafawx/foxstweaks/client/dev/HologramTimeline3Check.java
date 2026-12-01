package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramTriggers;
import dev.watdafawx.foxstweaks.client.web.HologramWebJson;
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
 * <p>Run with {@code build.bat runHologramTimeline3Check} on rig. Report:
 * {@code run-hologram-timeline2/foxstweaks-hologram-timeline2-check.txt}.
 */
public final class HologramTimeline3Check {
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
        NeoForge.EVENT_BUS.addListener(HologramTimeline3Check::onTick);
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

    /** Keyed effect strengths, then speeds, of layer {@code li} at {@code t}. */
    private static float[] evalEffects(int li, double t) {
        var spec = creator().editor().current();
        HologramTimeline tl = spec.timeline();
        float[] out = new float[2 * HologramSpec.MAX_EFFECTS];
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
    private static float lenBefore;
    private static final int SPD = HologramSpec.MAX_EFFECTS;

    /** Every pose key (OFFSET_X..SCALE) of layer 0 at {@code time}. */
    private static List<HologramTimeline.Key> poseKeys(float time) {
        List<HologramTimeline.Key> out = new ArrayList<>();
        HologramTimeline t = tl();
        if (t == null)
            return out;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == LAYER && tr.id().equals(uid(0)) && tr.prop().ordinal() <= HologramTimeline.Prop.SCALE.ordinal())
                for (HologramTimeline.Key k : tr.keys())
                    if (near(k.time(), time))
                        out.add(k);
        return out;
    }

    private static long count(float time, HologramTimeline.Ease ease) {
        return poseKeys(time).stream().filter(k -> k.ease() == ease).count();
    }

    private static String eases(float time) {
        StringBuilder sb = new StringBuilder();
        for (HologramTimeline.Key k : poseKeys(time))
            sb.append(k.ease()).append(k.ease() == HologramTimeline.Ease.CUBIC
                    ? String.format(Locale.ROOT, "(%.2f,%.2f,%.2f,%.2f)", k.x1(), k.y1(), k.x2(), k.y2()) : "").append(' ');
        return sb.toString().trim();
    }

    private static void typeNumber(String text, boolean enter) {
        creator().devNumberType(text);
        if (enter)
            creator().devNumberKey(GLFW.GLFW_KEY_ENTER);
    }

    /** OFFSET_Y of layer 0 at {@code t} against the two keys at 0 and 2 s with easing {@code fn}. */
    private static void checkShape(String name, double t, java.util.function.DoubleUnaryOperator fn) {
        var tr = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
        if (tr == null || tr.keys().size() < 2) {
            check(name, false, keys(tr));
            return;
        }
        float y0 = tr.keys().get(0).value(), y1 = tr.keys().get(1).value();
        float got = eval(0, HologramTimeline.Prop.OFFSET_Y, t);
        float want = (float) (y0 + (y1 - y0) * fn.applyAsDouble(t / 2.0));
        check(name, Math.abs(got - want) < 1.0E-4F, got + " vs " + want + " (" + keys(tr) + ")");
    }

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("strip text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("timeline3-s" + scale + "-" + tag + ".png");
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
            HologramEditorPrefs.setStartInCreator(true);
            HologramCreatorScreen.devSimple(true);
            guiScale(2);
            edit();
        });
        add(10, () -> check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(4, () -> click("Start: Sign"));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2); // 0.1 s
        });

        // ---- effect speed track ----
        add(2, () -> creator().devSelectLayer(0));
        add(2, () -> creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.PULSE).withStrength(0.5F),
                HologramEffect.of(HologramEffect.Type.SWAY).withStrength(20.0F).withSpeed(1.0F))));
        add(4, () -> check("two effects", creator().devEffects().size() == 2, String.valueOf(creator().devEffects())));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("+ Track: add a tint"));
        add(4, () -> check("+ Track lists FX2 speed", creator().devTooltips().stream().anyMatch(s -> s.startsWith("Add track: FX2 speed")),
                creator().devTooltips().toString()));
        add(2, () -> click("Add track: FX2 speed"));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1);
            check("speed track for FX2 keyed at 0 with 1 Hz", t != null && t.keys().size() == 1 && near(t.keys().get(0).value(), 1.0F), keys(t));
            check("speed sub-lane shown", creator().devHasTooltip("FX2 speed") && creator().devTooltips().stream().anyMatch(s -> s.startsWith("Sub-track: ")),
                    creator().devTooltips().toString());
            check("strength track not added with it", track(uid(0), HologramTimeline.Prop.EFFECT, 1) == null, "added");
            shot("timeline3-s2-speed-lane.png");
        });
        add(2, () -> scrubTo(2.0));
        add(2, () -> {
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(0), fx.get(1).withSpeed(3.0F))); // drawer speed slider, paused at 2 s
        });
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1);
            check("a speed edit on a paused playhead keys it", t != null && t.keys().size() == 2 && near(t.keys().get(1).time(), 2.0F)
                    && near(t.keys().get(1).value(), 3.0F), keys(t));
            float[] fx = evalEffects(0, 1.0);
            check("evaluated FX2 speed halfway is 2 Hz", near(fx[SPD + 1], 2.0F), java.util.Arrays.toString(fx));
            check("strengths and FX1 speed are not keyed", Float.isNaN(fx[0]) && Float.isNaN(fx[1]) && Float.isNaN(fx[SPD]),
                    java.util.Arrays.toString(fx));
            var spec = creator().editor().current();
            var drawn = HologramTriggers.resolve(spec.layers().get(0).effects(), spec, 1.0, fx);
            check("the renderer's resolve applies the keyed speed", near(drawn.get(1).speed(), 2.0F)
                    && near(drawn.get(1).strength(), 20.0F) && near(drawn.get(0).speed(), spec.layers().get(0).effects().get(0).speed()),
                    String.valueOf(drawn));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1);
            check("undo drops the speed key and the edit in one step", t != null && t.keys().size() == 1
                    && near(creator().devEffects().get(1).speed(), 1.0F), keys(t) + " / " + creator().devEffects());
            creator().editor().redo();
        });
        add(4, () -> check("redo brings it back", track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1) != null
                && track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1).keys().size() == 2, keys(track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1))));
        add(2, () -> {
            HologramTimeline t = tl();
            check("speed track survives NBT", t != null && t.equals(HologramTimeline.fromTag(t.toTag())), String.valueOf(t));
            // The web channel refuses a TEXT layer's id (its text is not a resource id), a limit older
            // than speed tracks, so the round trip runs on the same spec with the text drawn as stone.
            var spec = creator().editor().current();
            spec = spec.withLayers(spec.layers().stream().map(l -> l.kind() == HologramLayer.Kind.TEXT
                    ? l.withContent(HologramLayer.Kind.BLOCK, "minecraft:stone", java.util.Map.of(), new net.minecraft.nbt.CompoundTag())
                    : l).toList());
            Object back = HologramWebJson.devRoundTrip(spec, 256);
            check("speed track survives the web JSON round trip", back instanceof HologramSpec s && t.equals(s.timeline()),
                    back instanceof HologramSpec s ? String.valueOf(s.timeline()) : String.valueOf(back));
        });
        add(2, () -> {
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(1), fx.get(0))); // drawer reorder
        });
        add(4, () -> {
            var moved = track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 0);
            var old = track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 1);
            check("reorder moves the speed track with its effect", moved != null && old == null && moved.keys().size() == 2,
                    keys(moved) + " / old " + keys(old));
            float[] fx = evalEffects(0, 1.0);
            check("evaluated speed follows the moved effect", near(fx[SPD], 2.0F) && Float.isNaN(fx[SPD + 1]), java.util.Arrays.toString(fx));
        });
        add(2, () -> {
            var fx = creator().devEffects();
            creator().devSetEffects(List.of(fx.get(1))); // drawer delete of sway
        });
        add(4, () -> {
            var t = tl();
            long n = t == null ? -1 : t.tracks().stream().filter(tr -> tr.prop() == HologramTimeline.Prop.EFFECT_SPEED).count();
            check("deleting the effect drops its speed track", n == 0, t == null ? "null" : t.summary());
            creator().editor().undo();
        });
        add(4, () -> check("undo brings effect and speed track back", track(uid(0), HologramTimeline.Prop.EFFECT_SPEED, 0) != null
                && creator().devEffects().size() == 2, String.valueOf(creator().devEffects())));

        // ---- pose keys at 0 and 2 s ----
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(2, () -> scrubTo(2.0));
        add(2, () -> click("Key:"));
        add(2, () -> creator().devSetPlace(1, creator().devPlace(1) + 2.0F));
        add(4, () -> {
            var t = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            check("pose keys at 0 and 2 s", t != null && t.keys().size() == 2 && poseKeys(0).size() == 7 && poseKeys(2).size() == 7,
                    keys(t) + " / " + poseKeys(0).size() + "+" + poseKeys(2).size());
        });

        // ---- Bounce and Elastic ----
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve:"));
        add(4, () -> check("curve popover opens", creator().devCurveOpen(), "closed"));
        add(2, () -> click("Curve preset: Bounce"));
        add(4, () -> {
            check("preset Bounce on the whole column", count(0, HologramTimeline.Ease.BOUNCE) == 7, eases(0));
            checkShape("bounce at 0.5 s equals bounceOut", 0.5, u -> HologramTimelineEval.bounceOut((float) u));
            checkShape("bounce at 1.5 s equals bounceOut", 1.5, u -> HologramTimelineEval.bounceOut((float) u));
            shot("timeline3-s2-bounce.png");
        });
        add(2, () -> click("Curve preset: Elastic"));
        add(4, () -> {
            check("preset Elastic on the whole column", count(0, HologramTimeline.Ease.ELASTIC) == 7, eases(0));
            checkShape("elastic at 0.6 s equals elasticOut", 0.6, u -> HologramTimelineEval.elasticOut((float) u));
            var tr = track(uid(0), HologramTimeline.Prop.OFFSET_Y, 0);
            float y0 = tr.keys().get(0).value(), y1 = tr.keys().get(1).value();
            float peak = Float.NEGATIVE_INFINITY;
            for (int i = 1; i < 40; i++)
                peak = Math.max(peak, eval(0, HologramTimeline.Prop.OFFSET_Y, i * 0.05));
            check("elastic overshoots the end key", peak > Math.max(y0, y1) + 0.01F, peak + " vs " + y1);
        });
        add(2, () -> click("Curve preset: Hold"));
        add(2, () -> click("Ease:"));
        add(4, () -> check("Ease chip cycles Hold -> Bounce", count(0, HologramTimeline.Ease.BOUNCE) == 7, eases(0)));
        add(2, () -> click("Ease:"));
        add(4, () -> check("Ease chip cycles Bounce -> Elastic", count(0, HologramTimeline.Ease.ELASTIC) == 7, eases(0)));
        add(2, () -> rightClick("Ease:"));
        add(4, () -> check("right-click cycles back to Bounce", count(0, HologramTimeline.Ease.BOUNCE) == 7, eases(0)));

        // ---- mixed curves ----
        add(2, () -> click("Curve preset: Out"));
        add(4, () -> check("column at 0 is Ease out, column at 2 linear", count(0, HologramTimeline.Ease.EASE_OUT) == 7
                && count(2, HologramTimeline.Ease.LINEAR) == 7, eases(0) + " | " + eases(2)));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Key at 2.00 s");
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> {
            check("Shift-click adds the second column", creator().devSelectedKeyCount() == 14, String.valueOf(creator().devSelectedKeyCount()));
            check("curve popover still open", creator().devCurveOpen(), "closed");
            check("curves differ: Mixed", creator().devCurveMixed(), "same");
            check("Ease chip says Mixed", creator().devTooltips().stream().anyMatch(s -> s.startsWith("Ease: Mixed")), creator().devTooltips().toString());
            shot("timeline3-s2-mixed.png");
        });
        add(2, () -> check("drag handle 2 while mixed", creator().devDragHandle(1, 0.6F, 1.4F), "no handle"));
        add(4, () -> {
            check("mixed drag reshapes only the primary key", count(0, HologramTimeline.Ease.CUBIC) == 1
                    && count(0, HologramTimeline.Ease.EASE_OUT) == 6 && count(2, HologramTimeline.Ease.LINEAR) == 7,
                    eases(0) + " | " + eases(2));
            var k = poseKeys(0).stream().filter(x -> x.ease() == HologramTimeline.Ease.CUBIC).findFirst().orElse(null);
            check("primary key starts from Ease out's handles", k != null && near(k.x1(), 0.0F) && near(k.y1(), 0.0F)
                    && Math.abs(k.x2() - 0.6F) < 0.02F && Math.abs(k.y2() - 1.4F) < 0.05F, eases(0));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("one undo step undoes the whole drag", count(0, HologramTimeline.Ease.EASE_OUT) == 7
                && count(2, HologramTimeline.Ease.LINEAR) == 7, eases(0) + " | " + eases(2)));
        add(2, () -> click("Curve preset: Smooth"));
        add(4, () -> {
            check("preset while mixed sets every selected key", count(0, HologramTimeline.Ease.EASE_IN_OUT) == 7
                    && count(2, HologramTimeline.Ease.EASE_IN_OUT) == 7, eases(0) + " | " + eases(2));
            check("no longer Mixed", !creator().devCurveMixed(), "mixed");
        });
        add(2, () -> check("drag handle 1 on a shared curve", creator().devDragHandle(0, 0.3F, 0.8F), "no handle"));
        add(4, () -> {
            boolean all = count(0, HologramTimeline.Ease.CUBIC) == 7 && count(2, HologramTimeline.Ease.CUBIC) == 7;
            boolean same = poseKeys(0).stream().allMatch(k -> Math.abs(k.x1() - 0.3F) < 0.02F && Math.abs(k.y1() - 0.8F) < 0.05F
                    && near(k.x2(), 0.58F) && near(k.y2(), 1.0F));
            check("shared-curve drag edits every selected key", all && same, eases(0) + " | " + eases(2));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("one undo step for the shared drag", count(0, HologramTimeline.Ease.EASE_IN_OUT) == 7
                && count(2, HologramTimeline.Ease.EASE_IN_OUT) == 7, eases(0) + " | " + eases(2)));
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve preset: Out"));
        add(2, () -> click("Key at 2.00 s"));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Key at 0.00 s");
            HologramCreatorScreen.devShift(false);
        });
        add(2, () -> {
            if (!creator().devCurveOpen())
                click("Curve:");
        });
        add(4, () -> check("mixed popover open for the layout pass", creator().devCurveOpen() && creator().devCurveMixed(),
                creator().devCurveOpen() + "/" + creator().devCurveMixed()));
        fitsAt(2, "mixed");
        fitsAt(3, "mixed");
        fitsAt(4, "mixed");
        add(2, () -> guiScale(2));
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc closed the popover, strip still open", !creator().devCurveOpen() && creator().devTimelineOpen(),
                creator().devCurveOpen() + "/" + creator().devTimelineOpen()));

        // ---- typed strip values ----
        add(2, () -> {
            lenBefore = tl().length();
            check("right-click Length opens the number box", creator().devOpenNumber("Length", 0, true), creator().devTooltips().toString());
        });
        add(2, () -> check("box open on Length", creator().devNumberOpen() && "Length".equals(creator().devNumberLabel()),
                creator().devNumberLabel()));
        add(2, () -> typeNumber("7.5", true));
        add(4, () -> {
            check("typed length applies", near(tl().length(), 7.5F), String.valueOf(tl().length()));
            check("box closes on Enter", !creator().devNumberOpen(), "open");
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo restores the length", near(tl().length(), lenBefore), String.valueOf(tl().length())));
        add(2, () -> creator().devOpenNumber("Length", 0, true));
        add(2, () -> typeNumber("500", true));
        add(4, () -> {
            check("typed length clamps to 120 s", near(tl().length(), 120.0F), String.valueOf(tl().length()));
            check("clamp toast", String.valueOf(creator().devToast()).startsWith("Length limited to 120"), String.valueOf(creator().devToast()));
        });
        add(2, () -> creator().editor().undo());
        add(2, () -> creator().devOpenNumber("Length", 0, true));
        add(2, () -> typeNumber("abc", true));
        add(4, () -> check("bad text stays open, red", creator().devNumberOpen() && creator().devNumberInvalid(), creator().devNumberText()));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(4, () -> {
            check("Esc closes only the box", !creator().devNumberOpen() && creator().devTimelineOpen(), "state");
            check("length unchanged", near(tl().length(), lenBefore), String.valueOf(tl().length()));
        });
        add(2, () -> creator().devSnapMode(4)); // beat
        add(2, () -> check("right-click BPM opens the box", creator().devOpenNumber("BPM", 0, true), creator().devTooltips().toString()));
        add(2, () -> typeNumber("140", true));
        add(4, () -> check("typed BPM sets the beat step", Math.abs(creator().devSnapStep() - 60.0F / 140.0F) < 1.0E-4F,
                String.valueOf(creator().devSnapStep())));
        add(2, () -> creator().devSnapMode(2));
        add(2, () -> check("double-click the playhead opens the box", creator().devOpenNumber("Playhead", 0, false),
                creator().devTooltips().toString()));
        add(4, () -> shot("timeline3-s2-typed-playhead.png"));
        add(2, () -> typeNumber("1.25", true));
        add(4, () -> check("typed playhead seeks", Math.abs(creator().devTimelineTime() - 1.25) < 1.0E-3, String.valueOf(creator().devTimelineTime())));
        add(2, () -> creator().devOpenNumber("Length", 0, true));
        fitsAt(3, "typed");
        fitsAt(4, "typed");
        add(2, () -> guiScale(2));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));

        // ---- keep an Elastic key for the server copy ----
        add(2, () -> {
            if (!creator().devTimelineOpen())
                click("Timeline (off)");
        });
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Ease:"));
        add(2, () -> {
            for (int i = 0; i < 8 && count(0, HologramTimeline.Ease.ELASTIC) != 7; i++)
                creator().devClick("Ease:", 0);
        });
        add(4, () -> check("column at 0 Elastic", count(0, HologramTimeline.Ease.ELASTIC) == 7, eases(0)));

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
            check("server keeps the speed track and Elastic keys", serverTag.contains("EFFECT_SPEED") && serverTag.contains("ELASTIC"), serverTag);
        });
        add(30, () -> shot("timeline3-s2-world.png"));
        add(2, HologramTimeline3Check::finish);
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
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-timeline3-check.txt"), REPORT);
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
        LOG.info("HologramTimeline3Check {}", line);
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
            LOG.error("HologramTimeline3Check crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-timeline3check";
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

    private HologramTimeline3Check() {
    }
}
