package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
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
 * Dev-only check of the timeline strip's value curves view and its resizable height: the Curves toggle, every curve
 * sampled through the evaluator (including a Bounce and a custom-bezier segment, with independent oracles), dot drags
 * (value, time, snap, clamps, one undo step, redo), solo from the legend and from a sub-lane, zoom, the Esc order,
 * dragging the strip's top edge (clamps, kept in the prefs and after reopening, nothing overlapping), text fit at GUI
 * scale 2, 3 and 4 on 1920x1080, and the server's copy after Done.
 *
 * <p>Run with {@code build.bat runHologramTimeline4Check} on rig. Report:
 * {@code run-hologram-timeline4/foxstweaks-hologram-timeline4-check.txt}.
 */
public final class HologramTimeline4Check {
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

    private static final HologramTimeline.TargetKind LAYER = HologramTimeline.TargetKind.LAYER;
    private static final HologramTimeline.Prop MOVE_X = HologramTimeline.Prop.OFFSET_X;
    private static final HologramTimeline.Prop MOVE_Y = HologramTimeline.Prop.OFFSET_Y;
    private static final HologramTimeline.Prop SIZE = HologramTimeline.Prop.SCALE;
    private static final HologramTimeline.Prop FX_SPEED = HologramTimeline.Prop.EFFECT_SPEED;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTimeline4Check::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.editor().current().layers();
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
    private static HologramTimeline.Track track(HologramTimeline.Prop prop, int effect) {
        HologramTimeline t = tl();
        if (t == null)
            return null;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == LAYER && tr.id().equals(uid(0)) && tr.prop() == prop && tr.effect() == effect)
                return tr;
        return null;
    }

    private static String keys(@Nullable HologramTimeline.Track t) {
        if (t == null)
            return "no track";
        StringBuilder sb = new StringBuilder();
        for (HologramTimeline.Key k : t.keys())
            sb.append(String.format(Locale.ROOT, "%.3f=%.3f(%s %.2f,%.2f,%.2f,%.2f) ", k.time(), k.value(), k.ease(),
                    k.x1(), k.y1(), k.x2(), k.y2()));
        return sb.toString().trim();
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 1.0E-3F;
    }

    @Nullable
    private static HologramTimeline.Key keyAt(@Nullable HologramTimeline.Track t, float time) {
        if (t == null)
            return null;
        for (HologramTimeline.Key k : t.keys())
            if (Math.abs(k.time() - time) < 5.0E-4F)
                return k;
        return null;
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && !c.devZoomed() && c.devDrag("Scrub", seconds / len), "no ruler or zoomed");
    }

    @Nullable
    private static HologramCreatorScreen.DevPlot plot(HologramTimeline.Prop prop, int effect) {
        for (var p : creator().devPlots())
            if (p.prop() == prop && p.effect() == effect)
                return p;
        return null;
    }

    private static String plots() {
        StringBuilder sb = new StringBuilder();
        for (var p : creator().devPlots())
            sb.append(p.prop()).append(':').append(p.effect()).append(' ');
        return sb.toString().trim();
    }

    /** CSS cubic-bezier progress for time fraction {@code u}, by bisection (an oracle independent of the evaluator). */
    private static double bezier(double x1, double y1, double x2, double y2, double u) {
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 60; i++) {
            double s = (lo + hi) / 2.0;
            double x = 3 * (1 - s) * (1 - s) * s * x1 + 3 * (1 - s) * s * s * x2 + s * s * s;
            if (x < u)
                lo = s;
            else
                hi = s;
        }
        double s = (lo + hi) / 2.0;
        return 3 * (1 - s) * (1 - s) * s * y1 + 3 * (1 - s) * s * s * y2 + s * s * s;
    }

    private static int[] overlap(int[] a, int[] b) {
        boolean hit = a[2] > 0 && a[3] > 0 && a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
        return hit ? a : null;
    }

    private static String clientTag = "";
    private static String before = "";
    private static List<HologramTimeline.Key> beforeKeys = List.of();
    private static float rememberedValue;
    private static double zoomSign = 1.0;

    /** Remembers Move Y's keys (text and list) so a later step can compare against them. */
    private static void snap() {
        before = keys(track(MOVE_Y, 0));
        var t = track(MOVE_Y, 0);
        beforeKeys = t == null ? List.of() : List.copyOf(t.keys());
    }

    @Nullable
    private static HologramTimeline.Key keyIn(List<HologramTimeline.Key> list, float time) {
        for (var k : list)
            if (Math.abs(k.time() - time) < 5.0E-4F)
                return k;
        return null;
    }
    private static int rememberedHeight;

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("strip text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("timeline4-s" + scale + "-" + tag + ".png");
        });
    }

    /** Dot geometry: every dot sits at its time's x and is inside the graph; none for keys outside the view. */
    private static void checkDots(String tag) {
        var c = creator();
        int[] g = c.devGraph();
        float[] view = c.devView();
        int bad = 0;
        String first = "";
        for (var d : c.devDots()) {
            double want = g[0] + (d.time() - view[0]) / (view[1] - view[0]) * g[2];
            boolean ok = Math.abs(d.x() - want) <= 1.5 && d.x() >= g[0] - 1 && d.x() <= g[0] + g[2] + 1
                    && d.y() >= g[1] && d.y() <= g[1] + g[3];
            if (!ok) {
                bad++;
                if (first.isEmpty())
                    first = d + " want x " + want + " graph " + java.util.Arrays.toString(g) + " view " + java.util.Arrays.toString(view);
            }
        }
        check("dots at their times inside the graph (" + tag + ")", bad == 0 && !c.devDots().isEmpty(), bad + " bad, first " + first);
        int expected = 0;
        for (var p : c.devPlots()) {
            var tr = track(p.prop(), p.effect());
            if (tr != null)
                for (var k : tr.keys())
                    if (k.time() >= view[0] - 1.0E-4F && k.time() <= view[1] + 1.0E-4F)
                        expected++;
        }
        check("one dot per visible key (" + tag + ")", expected == c.devDots().size(), expected + " vs " + c.devDots().size());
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
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2); // 0.1 s
            check("curves start off", !creator().devCurves(), "on");
        });

        // ---- tracks: an effect speed track, then pose keys at 0, 2 and 4 s ----
        add(2, () -> creator().devSelectLayer(0));
        add(2, () -> creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.PULSE).withStrength(0.5F).withSpeed(1.0F))));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("+ Track: add a tint"));
        add(4, () -> click("Add track: FX1 speed"));
        add(2, () -> scrubTo(2.0));
        add(2, () -> creator().devSetEffects(List.of(creator().devEffects().get(0).withSpeed(3.0F))));
        add(4, () -> {
            var t = track(FX_SPEED, 0);
            check("speed track keyed at 0 and 2 s", t != null && t.keys().size() == 2, keys(t));
        });
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(2, () -> scrubTo(2.0));
        add(2, () -> click("Key:"));
        add(2, () -> {
            creator().devSetPlace(1, creator().devPlace(1) + 2.0F);
            creator().devSetPlace(0, creator().devPlace(0) + 1.0F);
        });
        add(2, () -> scrubTo(4.0));
        add(2, () -> click("Key:"));
        add(2, () -> creator().devSetPlace(1, creator().devPlace(1) - 3.0F));
        add(4, () -> {
            var y = track(MOVE_Y, 0);
            check("Move Y keyed at 0, 2 and 4 s", y != null && y.keys().size() == 3 && keyAt(y, 4.0F) != null, keys(y));
        });

        // ---- easing: Bounce on the first segment, a custom bezier (Back) on the second ----
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve:"));
        add(4, () -> check("curve popover opens", creator().devCurveOpen(), "closed"));
        add(2, () -> click("Curve preset: Bounce"));
        add(2, () -> click("Key at 2.00 s"));
        add(2, () -> click("Curve preset: Back"));
        add(4, () -> {
            var y = track(MOVE_Y, 0);
            var k0 = keyAt(y, 0.0F);
            var k2 = keyAt(y, 2.0F);
            check("Move Y: key 0 Bounce, key 2 custom bezier", k0 != null && k2 != null && k0.ease() == HologramTimeline.Ease.BOUNCE
                    && k2.ease() == HologramTimeline.Ease.CUBIC, keys(y));
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc closed the popover first", !creator().devCurveOpen() && creator().devTimelineOpen(),
                creator().devCurveOpen() + "/" + creator().devTimelineOpen()));

        // ---- a sub-lane label picks one track for Curves ----
        // Tall strip so every sub-lane row is on screen (the strip is back at its minimum before the resize checks).
        add(2, () -> creator().devGripDrag(creator().devStripLimits()[1]));
        add(4, () -> creator().devExpand(LAYER, uid(0), true));
        add(4, () -> check("click the Move X sub-lane label", creator().devClickMatching("Sub-track:", "Move X"),
                creator().devTooltips().toString()));
        add(4, () -> check("solo is Move X", "OFFSET_X:0".equals(creator().devSolo()), String.valueOf(creator().devSolo())));
        add(2, () -> {
            check("Curves chip is there", creator().devHasTooltip("Curves:"), "missing");
            click("Curves:");
        });
        add(6, () -> {
            check("Curves on", creator().devCurves(), "off");
            check("sub-lane pick draws only that track", creator().devPlots().size() == 1 && plot(MOVE_X, 0) != null, plots());
            shot("timeline4-s2-solo-sublane.png");
        });
        add(2, () -> check("legend click clears the solo", creator().devClickMatching("Curve legend:", "Move X"),
                creator().devTooltips().toString()));
        add(6, () -> {
            check("solo cleared", creator().devSolo() == null, String.valueOf(creator().devSolo()));
            check("every numeric track drawn: 7 pose + FX1 speed", creator().devPlots().size() == 8 && plot(FX_SPEED, 0) != null
                    && plot(MOVE_Y, 0) != null && plot(SIZE, 0) != null, plots());
            check("tint and visible are not plotted", creator().devPlots().stream()
                    .noneMatch(p -> p.prop() == HologramTimeline.Prop.TINT || p.prop() == HologramTimeline.Prop.VISIBLE), plots());
            shot("timeline4-s2-curves.png");
        });

        // ---- curves sample the real easing ----
        add(2, () -> {
            var c = creator();
            int[] g = c.devGraph();
            int plotTop = g[1] + 4, plotH = Math.max(1, g[3] - 8);
            int bad = 0, count = 0;
            String first = "";
            for (var p : c.devPlots()) {
                var tr = track(p.prop(), p.effect());
                if (tr == null || p.ts().length != g[2] / 2 + 1) {
                    bad++;
                    first = p.prop() + " samples " + p.ts().length + " graph " + java.util.Arrays.toString(g);
                    continue;
                }
                for (int i = 0; i < p.ts().length; i++) {
                    count++;
                    float want = HologramTimelineEval.sample(tr, p.ts()[i]);
                    float nrm = (p.vals()[i] - p.lo()) / Math.max(1.0E-4F, p.hi() - p.lo());
                    int py = Math.max(g[1], Math.min(g[1] + g[3] - 1, plotTop + Math.round((1.0F - nrm) * plotH)));
                    boolean ok = Math.abs(want - p.vals()[i]) < 1.0E-5F && Math.abs(py - p.ys()[i]) <= 1
                            && p.vals()[i] >= p.lo() - 1.0E-3F && p.vals()[i] <= p.hi() + 1.0E-3F;
                    if (!ok && bad++ < 3)
                        first = p.prop() + " i=" + i + " t=" + p.ts()[i] + " val " + p.vals()[i] + " want " + want + " y " + p.ys()[i] + " py " + py;
                }
            }
            check("every polyline sample equals the evaluator and maps into the graph (" + count + " samples)", bad == 0 && count > 100, bad + " bad: " + first);
        });
        add(2, () -> {
            var p = plot(MOVE_Y, 0);
            var y = track(MOVE_Y, 0);
            var k0 = keyAt(y, 0.0F);
            var k2 = keyAt(y, 2.0F);
            var k4 = keyAt(y, 4.0F);
            int n = 0, bad = 0;
            String first = "";
            double minAfter = Double.MAX_VALUE;
            for (int i = 0; p != null && i < p.ts().length; i++) {
                float t = p.ts()[i];
                if (t > 0.05F && t < 1.95F) {
                    n++;
                    double want = k0.value() + (k2.value() - k0.value()) * HologramTimelineEval.bounceOut(t / 2.0F);
                    if (Math.abs(p.vals()[i] - want) > 2.0E-4 && bad++ < 1)
                        first = "bounce t=" + t + " got " + p.vals()[i] + " want " + want;
                }
                if (t > 2.05F && t < 3.95F) {
                    n++;
                    double u = (t - 2.0) / 2.0;
                    double want = k2.value() + (k4.value() - k2.value()) * bezier(k2.x1(), k2.y1(), k2.x2(), k2.y2(), u);
                    minAfter = Math.min(minAfter, p.vals()[i]);
                    if (Math.abs(p.vals()[i] - want) > 3.0E-3 && bad++ < 2)
                        first += " cubic t=" + t + " got " + p.vals()[i] + " want " + want;
                }
            }
            check("Move Y: Bounce and custom-bezier segments match independent formulas (" + n + " samples)", p != null && n > 100 && bad == 0,
                    bad + " bad: " + first + " " + keys(y));
            check("the Back segment overshoots its end key on the graph", k4 != null && minAfter < k4.value() - 0.01,
                    minAfter + " vs " + (k4 == null ? "none" : String.valueOf(k4.value())));
        });
        add(2, () -> {
            var c = creator();
            check("axis colours: X red, Y green, Z blue", plot(MOVE_X, 0).colour() == 0xFFFF4D5A && plot(MOVE_Y, 0).colour() == 0xFF4DFF88
                    && plot(HologramTimeline.Prop.OFFSET_Z, 0).colour() == 0xFF4CC9F0, String.format("%X %X %X", plot(MOVE_X, 0).colour(),
                    plot(MOVE_Y, 0).colour(), plot(HologramTimeline.Prop.OFFSET_Z, 0).colour()));
            check("each curve has its own range (flat Size is padded, Move Y spans its keys)", plot(SIZE, 0).hi() - plot(SIZE, 0).lo() > 0.5F
                    && plot(MOVE_Y, 0).lo() < track(MOVE_Y, 0).keys().stream().mapToDouble(k -> k.value()).min().orElse(0), plots());
            checkDots("full clip");
            check("keys are dots: 3 on Move Y", c.devDots().stream().filter(d -> d.prop() == MOVE_Y).count() == 3, c.devDots().toString());
        });

        // ---- selecting a dot ----
        add(2, () -> {
            snap();
            check("click the Move Y dot at 4 s", creator().devClickDot(MOVE_Y, 0, 4.0F), creator().devDots().toString());
        });
        add(4, () -> {
            check("click selects exactly that key", creator().devSelectedKeyCount() == 1 && near(creator().devSelectedKeyTime(), 4.0F),
                    creator().devSelectedKeyCount() + " at " + creator().devSelectedKeyTime());
            check("click moves the playhead to it", Math.abs(creator().devTimelineTime() - 4.0) < 1.0E-3, String.valueOf(creator().devTimelineTime()));
            check("a click edits nothing", keys(track(MOVE_Y, 0)).equals(before), before + " vs " + keys(track(MOVE_Y, 0)));
        });
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            creator().devClickDot(MOVE_X, 0, 0.0F);
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> check("Shift-click adds a second key", creator().devSelectedKeyCount() == 2, String.valueOf(creator().devSelectedKeyCount())));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            creator().devClickDot(MOVE_X, 0, 0.0F);
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> check("Shift-click again removes it", creator().devSelectedKeyCount() == 1, String.valueOf(creator().devSelectedKeyCount())));

        // ---- vertical drag: the value, one undo step ----
        add(2, () -> {
            snap();
            float v = keyAt(track(MOVE_Y, 0), 4.0F).value();
            check("drag the Move Y dot up by 1", creator().devDragDot(MOVE_Y, 0, 4.0F, Double.NaN, v + 1.0), creator().devDots().toString());
        });
        add(4, () -> {
            var k = keyAt(track(MOVE_Y, 0), 4.0F);
            var old = keyIn(beforeKeys, 4.0F);
            check("vertical drag changes the value, not the time", k != null && old != null && Math.abs(k.value() - (old.value() + 1.0F)) < 0.02F,
                    keys(track(MOVE_Y, 0)) + " was " + before);
            check("key keeps its easing and handles", k != null && old != null && k.ease() == old.ease() && near(k.x1(), old.x1())
                    && near(k.y2(), old.y2()), keys(track(MOVE_Y, 0)));
            clientTag = keys(track(MOVE_Y, 0));
            creator().editor().undo();
        });
        add(4, () -> {
            check("one undo step restores the value", keys(track(MOVE_Y, 0)).equals(before), before + " vs " + keys(track(MOVE_Y, 0)));
            creator().editor().redo();
        });
        add(4, () -> check("redo brings it back", keys(track(MOVE_Y, 0)).equals(clientTag), clientTag + " vs " + keys(track(MOVE_Y, 0))));
        add(2, () -> creator().editor().undo());

        // ---- horizontal drag: the time, snapped to 0.1 s ----
        add(4, () -> {
            snap();
            check("drag the Move Y dot sideways to 3.43 s", creator().devDragDot(MOVE_Y, 0, 4.0F, 3.43, Double.NaN), creator().devDots().toString());
        });
        add(4, () -> {
            var y = track(MOVE_Y, 0);
            var k = keyAt(y, 3.4F);
            var old = keyIn(beforeKeys, 4.0F);
            check("horizontal drag snaps to 3.4 s", k != null && keyAt(y, 4.0F) == null && y.keys().size() == 3, keys(y));
            check("value and easing unchanged by the time move", k != null && old != null && near(k.value(), old.value()) && k.ease() == old.ease(), keys(y));
            check("other tracks keep their keys at 2 s", keyAt(track(MOVE_X, 0), 2.0F) != null && keyAt(track(SIZE, 0), 2.0F) != null, "moved");
            check("playhead follows the dragged key", Math.abs(creator().devTimelineTime() - 3.4) < 0.02, String.valueOf(creator().devTimelineTime()));
            creator().editor().undo();
        });
        add(4, () -> check("one undo step restores the time", keys(track(MOVE_Y, 0)).equals(before), before + " vs " + keys(track(MOVE_Y, 0))));

        // ---- clamps ----
        add(2, () -> check("drag Move Y far above the graph", creator().devDragDot(MOVE_Y, 0, 4.0F, Double.NaN, 500.0), "no dot"));
        add(4, () -> {
            var k = keyAt(track(MOVE_Y, 0), 4.0F);
            check("value clamps at the property's max (16)", k != null && near(k.value(), 16.0F), keys(track(MOVE_Y, 0)));
            creator().editor().undo();
        });
        add(4, () -> check("undo restores", keys(track(MOVE_Y, 0)).equals(before), keys(track(MOVE_Y, 0))));
        add(2, () -> check("drag Size far below the graph", creator().devDragDot(SIZE, 0, 2.0F, Double.NaN, -500.0), "no dot"));
        add(4, () -> {
            var k = keyAt(track(SIZE, 0), 2.0F);
            check("Size clamps at its minimum (0.05)", k != null && near(k.value(), 0.05F), keys(track(SIZE, 0)));
            creator().editor().undo();
        });
        add(2, () -> check("drag Size key at 2 s past the clip end", creator().devDragDot(SIZE, 0, 2.0F, 99.0, Double.NaN), "no dot"));
        add(4, () -> {
            var x = track(SIZE, 0);
            boolean inside = x != null && x.keys().stream().allMatch(k -> k.time() >= 0.0F && k.time() <= tl().length() + 1.0E-4F);
            check("time clamps to the clip length", inside && keyAt(x, tl().length()) != null && keyAt(x, 2.0F) == null, keys(x));
            creator().editor().undo();
        });
        add(2, () -> check("drag Size key at 2 s before the start", creator().devDragDot(SIZE, 0, 2.0F, -99.0, Double.NaN), "no dot"));
        add(4, () -> {
            var x = track(SIZE, 0);
            check("time clamps to 0", x != null && keyAt(x, 0.0F) != null && keyAt(x, 2.0F) == null && x.keys().stream().allMatch(k -> k.time() >= 0.0F), keys(x));
            creator().editor().undo();
        });
        add(4, () -> {
            check("undo restores every key", keys(track(MOVE_Y, 0)).equals(before) && keyAt(track(MOVE_X, 0), 2.0F) != null
                    && keyAt(track(SIZE, 0), 2.0F) != null, keys(track(MOVE_X, 0)));
            creator().devSelectLayer(0);
        });

        // ---- solo from the legend ----
        add(2, () -> check("legend click on Move Y", creator().devClickMatching("Curve legend:", "Move Y"), creator().devTooltips().toString()));
        add(6, () -> {
            check("solo is Move Y", "OFFSET_Y:0".equals(creator().devSolo()), String.valueOf(creator().devSolo()));
            check("only that curve is drawn", creator().devPlots().size() == 1 && plot(MOVE_Y, 0) != null, plots());
            check("only its three dots", creator().devDots().size() == 3, creator().devDots().toString());
            shot("timeline4-s2-solo-legend.png");
        });
        add(2, () -> creator().devClickMatching("Curve legend:", "Move Y"));
        add(6, () -> check("second click shows all again", creator().devSolo() == null && creator().devPlots().size() == 8, creator().devSolo() + " / " + plots()));

        // ---- zoom keeps dots under their times ----
        add(2, () -> {
            HologramCreatorScreen.devCtrl(true);
            for (double sign : new double[] { 1.0, -1.0 }) {
                for (int i = 0; i < 4; i++)
                    creator().devWheel("Graph:", sign, 0.5);
                if (creator().devZoomed()) {
                    zoomSign = sign;
                    break;
                }
            }
            HologramCreatorScreen.devCtrl(false);
        });
        add(6, () -> {
            float[] v = creator().devView();
            check("Ctrl+wheel on the graph zooms", creator().devZoomed() && v[1] - v[0] < tl().length() - 0.2F, java.util.Arrays.toString(v));
            checkDots("zoomed");
            check("keys outside the view have no dot", creator().devDots().size() < 23, String.valueOf(creator().devDots().size()));
            shot("timeline4-s2-zoomed.png");
        });
        add(2, () -> {
            HologramCreatorScreen.devCtrl(true);
            for (int i = 0; i < 12 && creator().devZoomed(); i++)
                creator().devWheel("Graph:", -zoomSign, 0.5);
            HologramCreatorScreen.devCtrl(false);
        });
        add(6, () -> {
            check("zoom out returns to the whole clip", !creator().devZoomed(), java.util.Arrays.toString(creator().devView()));
            checkDots("whole clip again");
        });

        // ---- Esc order: popover, then curves, then the strip ----
        add(2, () -> creator().devClickDot(MOVE_Y, 0, 4.0F));
        add(4, () -> click("Curve:"));
        add(4, () -> check("popover open over the graph", creator().devCurveOpen() && creator().devCurves(), creator().devCurveOpen() + "/" + creator().devCurves()));
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc 1: popover closes, curves and strip stay", !creator().devCurveOpen() && creator().devCurves() && creator().devTimelineOpen(),
                creator().devCurveOpen() + "/" + creator().devCurves() + "/" + creator().devTimelineOpen()));
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc 2: curves turn off, strip stays", !creator().devCurves() && creator().devTimelineOpen(),
                creator().devCurves() + "/" + creator().devTimelineOpen()));
        add(2, () -> click("Curves:"));
        add(4, () -> check("toggle back on", creator().devCurves(), "off"));
        add(2, () -> click("Curves:"));
        add(4, () -> check("toggle off again", !creator().devCurves(), "on"));
        // The strip's smallest height with curves on is what the fit pass must cover (the taller one hid overflow).
        add(2, () -> creator().devGripDrag(0));
        add(4, () -> click("Curves:"));

        // ---- text fit with the curves view up ----
        add(4, () -> check("curves on for the layout pass", creator().devCurves(), "off"));
        fitsAt(3, "curves");
        fitsAt(4, "curves");
        add(2, () -> guiScale(2));
        add(2, () -> {
            click("Curves:");
        });
        add(4, () -> check("curves off", !creator().devCurves(), "on"));

        // ---- resizing the strip ----
        add(2, () -> creator().devGripDrag(0));
        add(4, () -> {
            var c = creator();
            int[] lim = c.devStripLimits();
            int[] s = c.devStrip();
            int guiH = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            check("default height is the minimum", s[3] == lim[0], java.util.Arrays.toString(s) + " limits " + java.util.Arrays.toString(lim));
            check("max is about 60% of the screen, taller than min", lim[1] > lim[0] && lim[1] <= guiH * 0.62 && lim[1] >= guiH * 0.3,
                    java.util.Arrays.toString(lim) + " screen " + guiH);
            int[] grip = c.devGripRect();
            check("grip is a thin band on the strip's top edge", grip != null && grip[3] >= 3 && grip[3] <= 8 && Math.abs(grip[1] + grip[3] / 2 - s[1]) <= 3,
                    grip == null ? "none" : java.util.Arrays.toString(grip) + " strip " + java.util.Arrays.toString(s));
            check("drag the grip up", c.devGripDrag(lim[0] + 50), "no grip");
        });
        add(4, () -> {
            var c = creator();
            int[] lim = c.devStripLimits();
            int[] s = c.devStrip();
            check("strip is 50 px taller", s[3] == lim[0] + 50, java.util.Arrays.toString(s));
            check("height kept in the prefs", HologramEditorPrefs.tlHeight() == s[3], HologramEditorPrefs.tlHeight() + " vs " + s[3]);
            rememberedHeight = s[3];
            int[] parts = c.devPartsRect(), drawer = c.devDrawerRect();
            check("parts list and drawer clear the strip", overlap(parts, s) == null && overlap(drawer, s) == null,
                    "parts " + java.util.Arrays.toString(parts) + " drawer " + java.util.Arrays.toString(drawer) + " strip " + java.util.Arrays.toString(s));
            check("strip stays on screen", s[1] >= 20 && s[1] + s[3] <= Minecraft.getInstance().getWindow().getGuiScaledHeight(), java.util.Arrays.toString(s));
            check("gizmo is covered across the taller strip", c.devGizmoCovered(s[0] + s[2] / 2, s[1] + 4) && c.devGizmoCovered(s[0] + s[2] / 2, s[1] + s[3] - 4),
                    java.util.Arrays.toString(s));
            check("gizmo is not covered just above it", !c.devGizmoCovered(s[0] + s[2] / 2, s[1] - 14), java.util.Arrays.toString(s));
            shot("timeline4-s2-tall.png");
            check("drag the grip far past the top", c.devGripDrag(5000), "no grip");
        });
        add(4, () -> {
            var c = creator();
            int[] lim = c.devStripLimits();
            int[] s = c.devStrip();
            check("height clamps at the maximum", s[3] == lim[1], java.util.Arrays.toString(s) + " limits " + java.util.Arrays.toString(lim));
            check("parts list and drawer still clear the strip at max", overlap(c.devPartsRect(), s) == null && overlap(c.devDrawerRect(), s) == null,
                    java.util.Arrays.toString(c.devPartsRect()) + " " + java.util.Arrays.toString(c.devDrawerRect()) + " " + java.util.Arrays.toString(s));
            check("lanes still list the part's rows", c.devHasTooltip("Key at 0.00 s") || c.devHasTooltip("Key:"), c.devTooltips().toString());
            shot("timeline4-s2-max.png");
            check("drag the grip below the minimum", c.devGripDrag(0), "no grip");
        });
        add(4, () -> {
            var c = creator();
            int[] lim = c.devStripLimits();
            check("height clamps at the minimum", c.devStrip()[3] == lim[0], java.util.Arrays.toString(c.devStrip()) + " limits " + java.util.Arrays.toString(lim));
            check("drag the grip back to the remembered height", c.devGripDrag(rememberedHeight), "no grip");
        });
        add(4, () -> check("height restored", creator().devStrip()[3] == rememberedHeight, creator().devStrip()[3] + " vs " + rememberedHeight));
        add(2, () -> click("Curves:"));
        add(6, () -> {
            int[] s = creator().devStrip();
            int[] g = creator().devGraph();
            check("curves view fills the taller strip", creator().devCurves() && g[3] > 72 && g[1] + g[3] <= s[1] + s[3], java.util.Arrays.toString(g) + " strip " + java.util.Arrays.toString(s));
            check("curves still sample the evaluator at the new size", plot(MOVE_Y, 0) != null && plot(MOVE_Y, 0).ts().length == g[2] / 2 + 1, plots());
            rememberedValue = keyAt(track(MOVE_Y, 0), 4.0F).value();
            check("a dot drag works at the new size", creator().devDragDot(MOVE_Y, 0, 4.0F, Double.NaN, rememberedValue + 0.5), "no dot");
        });
        add(4, () -> {
            check("the dot moved", Math.abs(keyAt(track(MOVE_Y, 0), 4.0F).value() - (rememberedValue + 0.5F)) < 0.05F, keys(track(MOVE_Y, 0)));
            creator().editor().undo();
        });
        add(2, () -> click("Curves:"));
        fitsAt(3, "tall");
        fitsAt(4, "tall");
        add(2, () -> guiScale(2));

        // ---- save and compare with the server ----
        add(4, () -> {
            HologramTimeline t = creator().editor().current().timeline();
            clientTag = t == null ? "null" : t.toTag().toString();
            click("Save and close");
        });
        add(10, () -> {
            String serverTag = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst()
                    .map(s -> s.timeline() == null ? "null" : s.timeline().toTag().toString()).orElse("missing"));
            check("server timeline matches the editor's", serverTag.equals(clientTag), clientTag + "\n  vs " + serverTag);
            check("server keeps the bounce, bezier and speed keys", serverTag.contains("BOUNCE") && serverTag.contains("CUBIC") && serverTag.contains("EFFECT_SPEED"), serverTag);
        });

        // ---- reopen: the height comes back from the prefs ----
        add(2, () -> {
            HologramCreatorScreen.devForgetHeight();
            edit();
        });
        add(10, () -> check("editor reopened", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(2, () -> {
            if (!creator().devTimelineOpen())
                click("Timeline");
        });
        add(6, () -> {
            check("strip open after reopening", creator().devTimelineOpen(), "closed");
            check("height read back from the prefs file", creator().devStrip()[3] == rememberedHeight, creator().devStrip()[3] + " vs " + rememberedHeight);
            shot("timeline4-s2-reopened.png");
        });
        add(2, () -> creator().devGripDrag(0));
        add(4, () -> check("reset to the minimum for the next run", creator().devStrip()[3] == creator().devStripLimits()[0], java.util.Arrays.toString(creator().devStrip())));
        add(30, () -> shot("timeline4-s2-world.png"));
        add(2, HologramTimeline4Check::finish);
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
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-timeline4-check.txt"), REPORT);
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
        LOG.info("HologramTimeline4Check {}", line);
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
            LOG.error("HologramTimeline4Check crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-timeline4check";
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

    private HologramTimeline4Check() {
    }
}
