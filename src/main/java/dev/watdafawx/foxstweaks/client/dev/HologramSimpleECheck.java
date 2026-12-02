package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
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
 * Dev-only check of the five simple-Creator gaps closed in "Simple-mode E", all through the real mouse and key path:
 * <ul>
 *   <li><b>Gizmo on several selected parts</b>: Shift/Ctrl-click in the parts list, then Move / Turn / Size act on every
 *       selected part, one undo step per drag, Esc takes all of it back, a keyed drag re-keys each keyed part.</li>
 *   <li><b>Handles under a panel</b>: a press on a spot a panel hides never grabs a handle, and "Gizmo hidden - F to
 *       frame" shows while the pivot is off screen or covered and re-frames on a click.</li>
 *   <li><b>Typed curve handles</b> (x1, y1, x2, y2): clamp, bad text, Esc, mixed (primary key) and shared (all keys).</li>
 *   <li><b>Double-click on the Length and BPM chips</b> opens the typed box with the value from before the first click.</li>
 * </ul>
 * It then compares the server's spec with the editor's after Done and records text fit and screenshots at GUI scale
 * 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramSimpleECheck} on rig; add {@code -PclipOff} for the mutation run (the panel
 * checks must then fail). Report: {@code run-hologram-simple-e/foxstweaks-hologram-simple-e-check.txt}.
 */
public final class HologramSimpleECheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final HologramTimeline.TargetKind LAYER = HologramTimeline.TargetKind.LAYER;
    private static int failures;
    private static int passes;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";
    private static String clientSummary = "";
    private static boolean mutation;

    private static int[] p0, p1;
    // scratch values, one set per scenario so a failing check does not poison the next one
    private static double x1, x2, x0, y1, y2, yaw1, yaw2, s1, s2, d1, d2, e1, e2, lenBefore, scratch;
    private static double[] spot = new double[4];
    private static boolean spotFound;

    public static void install() {
        mutation = Boolean.getBoolean("foxstweaks.gizmoClipOff");
        if (mutation)
            HologramCreatorScreen.devGizmoClipOff(true);
        NeoForge.EVENT_BUS.addListener(HologramSimpleECheck::onTick);
        scenarios();
    }

    // ------------------------------------------------------------------ helpers

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.devLayers();
    }

    private static HologramLayer layer(int i) {
        return layers().get(i);
    }

    private static String uid(int i) {
        return i < layers().size() ? layer(i).uid() : "";
    }

    private static HologramSpec spec() {
        return creator().editor().current();
    }

    @Nullable
    private static HologramTimeline tl() {
        var c = creator();
        return c == null ? null : c.devTimeline();
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.011;
    }

    private static boolean nearF(float a, float b) {
        return Math.abs(a - b) < 1.0E-3F;
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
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

    private static void typeNumber(String text, boolean enter) {
        creator().devNumberType(text);
        if (enter)
            creator().devNumberKey(GLFW.GLFW_KEY_ENTER);
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && !c.devZoomed() && c.devDrag("Scrub", seconds / len), "no ruler or zoomed");
    }

    @Nullable
    private static HologramTimeline.Track track(String uid, HologramTimeline.Prop prop) {
        HologramTimeline t = tl();
        if (t == null)
            return null;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == LAYER && tr.id().equals(uid) && tr.prop() == prop)
                return tr;
        return null;
    }

    /** The value of the key at {@code time} on {@code uid}'s {@code prop}, or NaN. */
    private static double keyAt(String uid, HologramTimeline.Prop prop, double time) {
        var t = track(uid, prop);
        if (t == null)
            return Double.NaN;
        for (HologramTimeline.Key k : t.keys())
            if (Math.abs(k.time() - time) < 1.0E-3)
                return k.value();
        return Double.NaN;
    }

    /** Every pose key (OFFSET_X..SCALE) of part {@code li} at {@code time}. */
    private static List<HologramTimeline.Key> poseKeys(int li, float time) {
        List<HologramTimeline.Key> out = new ArrayList<>();
        HologramTimeline t = tl();
        if (t == null)
            return out;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == LAYER && tr.id().equals(uid(li)) && tr.prop().ordinal() <= HologramTimeline.Prop.SCALE.ordinal())
                for (HologramTimeline.Key k : tr.keys())
                    if (Math.abs(k.time() - time) < 1.0E-3F)
                        out.add(k);
        return out;
    }

    private static long count(float time, HologramTimeline.Ease ease) {
        return poseKeys(1, time).stream().filter(k -> k.ease() == ease).count();
    }

    private static String eases(float time) {
        StringBuilder sb = new StringBuilder();
        for (HologramTimeline.Key k : poseKeys(1, time))
            sb.append(k.ease()).append(k.ease() == HologramTimeline.Ease.CUBIC
                    ? String.format(Locale.ROOT, "(%.2f,%.2f,%.2f,%.2f)", k.x1(), k.y1(), k.x2(), k.y2()) : "").append(' ');
        return sb.toString().trim();
    }

    private static String trackDump() {
        HologramTimeline t = tl();
        if (t == null)
            return "no timeline";
        StringBuilder b = new StringBuilder();
        for (HologramTimeline.Track tr : t.tracks())
            b.append(tr.target()).append(':').append(tr.id()).append(':').append(tr.prop()).append('x').append(tr.keys().size()).append(' ');
        return b.toString();
    }

    private static String handles() {
        float[] h = creator().devCurveHandles();
        return h == null ? "none" : String.format(Locale.ROOT, "%.2f,%.2f,%.2f,%.2f", h[0], h[1], h[2], h[3]);
    }

    private static void ensureMode(String mode, String tooltip) {
        add(2, () -> {
            if (!creator().devGizmoMode().equals(mode))
                click(tooltip);
        });
        add(3, () -> check("gizmo mode " + mode, creator().devGizmoMode().equals(mode), creator().devGizmoMode()));
    }

    /** Presses a handle, drags to another point and releases, through the real mouse path. */
    private static void dragHandle(String what, int axis, double from, double to, double dx, double dy, Runnable after) {
        add(2, () -> {
            p0 = creator().devGizmoPoint(axis, from);
            p1 = axis == 3 ? (p0 == null ? null : new int[] { p0[0] + (int) dx, p0[1] + (int) dy }) : creator().devGizmoPoint(axis, to);
            check(what + ": handle is on screen", p0 != null && p1 != null, "p0=" + java.util.Arrays.toString(p0));
            if (p0 == null || p1 == null)
                return;
            check(what + ": handle is over the world, not a panel", creator().devOverWorld(p0[0], p0[1]) && creator().devOverWorld(p1[0], p1[1]),
                    java.util.Arrays.toString(p0) + " -> " + java.util.Arrays.toString(p1));
            check(what + ": press starts a drag", creator().devGizmoPress(p0[0], p0[1]), "no handle hit at " + java.util.Arrays.toString(p0));
            creator().devGizmoMove((p0[0] + p1[0]) / 2.0, (p0[1] + p1[1]) / 2.0);
            creator().devGizmoMove(p1[0], p1[1]);
        });
        add(2, after);
    }

    private static void releaseHandle() {
        if (p1 == null)
            return;
        creator().devGizmoRelease(p1[0], p1[1]);
    }

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("timeline ").append(s.timeline() == null ? "none" : s.timeline().toTag()).append('\n');
        for (HologramLayer l : s.layers())
            b.append(l.shortName()).append(" scale=").append(l.scale()).append(" yaw=").append(l.yaw())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ()).append('\n');
        return b.toString();
    }

    private static void fitsAt(int scale, String tag, boolean wantSelection, boolean wantChip, boolean wantCurve) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordChipFits());
        add(6, () -> {
            var fits = creator().devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale + " (" + tag + ")", fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            if (wantSelection) {
                check("selection count is drawn at GUI " + scale, fits.stream().anyMatch(f -> f.what().equals("selection count")), fits.toString());
                check("two parts are selected at GUI " + scale, creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
            }
            if (wantChip)
                check("hidden-gizmo chip is shown at GUI " + scale, creator().devGizmoChipShown(), "not shown");
            if (wantCurve) {
                check("curve popover is open at GUI " + scale, creator().devCurveOpen(), "closed");
                check("the four curve chips are drawn at GUI " + scale, creator().devHasTooltip("Curve x1") && creator().devHasTooltip("Curve y1")
                        && creator().devHasTooltip("Curve x2") && creator().devHasTooltip("Curve y2"), creator().devTooltips().toString());
            }
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-e-" + tag + "-s" + scale + ".png");
        });
    }

    // ------------------------------------------------------------------ scenarios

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
            HologramCreatorScreen.devDrawer(false);
            guiScale(2);
            edit();
        });
        add(10, () -> check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(4, () -> click("Start: Sign"));
        add(4, () -> {
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:diamond_block");
        });
        add(6, () -> {
            check("three parts", layers().size() == 3, layers().toString());
            // known poses: part 1 left, part 2 right and bigger
            creator().devSelectLayer(1);
        });
        add(2, () -> {
            creator().devSetPlace(0, -1.0F);
            creator().devSetPlace(1, 0.0F);
            creator().devSetPlace(2, 0.0F);
            creator().devSetPlace(3, 0.0F);
            creator().devSetTargetScale(1.0F);
            creator().devSelectLayer(2);
        });
        add(2, () -> {
            creator().devSetPlace(0, 1.0F);
            creator().devSetPlace(1, 0.0F);
            creator().devSetPlace(2, 0.0F);
            creator().devSetPlace(3, 0.0F);
            creator().devSetTargetScale(1.5F);
            creator().devSelectLayer(1);
        });
        add(6, () -> check("parts are posed", near(layer(1).offsetX(), -1.0) && near(layer(2).offsetX(), 1.0) && near(layer(2).scale(), 1.5),
                layer(1).offsetX() + " / " + layer(2).offsetX() + " / " + layer(2).scale()));

        // ================= A. gizmo on several selected parts =================
        add(2, () -> check("one part selected to start", creator().devSelectionCount() == 1, String.valueOf(creator().devSelectionCount())));
        add(2, () -> check("Shift-click picks part 2", creator().devClickPart(2, true), "no part row"));
        add(4, () -> {
            check("two parts selected", creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
            check("parts 1 and 2 are in the selection, 0 is not", creator().devPartSelected(1) && creator().devPartSelected(2)
                    && !creator().devPartSelected(0), "1=" + creator().devPartSelected(1) + " 2=" + creator().devPartSelected(2)
                    + " 0=" + creator().devPartSelected(0));
            check("the first part stays primary", creator().devSelectedLayerIndex() == 1, String.valueOf(creator().devSelectedLayerIndex()));
            check("selection count is in the PARTS header", creator().devHasTooltip("Part: ") && creator().devSelectionCount() == 2, "no header");
            shot("simple-e-multi-select.png");
        });

        // ---- Move: the same offset delta for every selected part ----
        ensureMode("MOVE", "Handle: Move");
        add(3, () -> {
            x0 = layer(0).offsetX();
            x1 = layer(1).offsetX();
            x2 = layer(2).offsetX();
            y1 = layer(1).offsetY();
            y2 = layer(2).offsetY();
        });
        dragHandle("multi move X", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> {
            d1 = layer(1).offsetX() - x1;
            d2 = layer(2).offsetX() - x2;
            check("move: both parts move while the drag is held", d1 > 0.2 && d2 > 0.2, "d1=" + d1 + " d2=" + d2);
        });
        add(2, HologramSimpleECheck::releaseHandle);
        add(4, () -> {
            d1 = layer(1).offsetX() - x1;
            d2 = layer(2).offsetX() - x2;
            check("move: the same delta on both parts", d1 > 0.2 && near(d1, d2), "d1=" + d1 + " d2=" + d2);
            check("move: Y untouched on both", near(layer(1).offsetY(), y1) && near(layer(2).offsetY(), y2), layer(1).offsetY() + "," + layer(2).offsetY());
            check("move: the unselected part did not move", near(layer(0).offsetX(), x0), String.valueOf(layer(0).offsetX()));
            check("move: the drag released", !creator().devGizmoDragging(), "still dragging");
            check("move: the selection survived the drag", creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
            scratch = d1;
            shot("simple-e-multi-move.png");
        });
        add(2, HologramSimpleECheck::undo);
        add(3, () -> check("move: one undo puts both parts back", near(layer(1).offsetX(), x1) && near(layer(2).offsetX(), x2),
                layer(1).offsetX() + "," + layer(2).offsetX() + " want " + x1 + "," + x2));
        add(2, HologramSimpleECheck::redo);
        add(3, () -> check("move: redo moves both again", near(layer(1).offsetX(), x1 + scratch) && near(layer(2).offsetX(), x2 + scratch),
                layer(1).offsetX() + "," + layer(2).offsetX()));
        // Esc restores every part and leaves no stray undo entry
        add(2, () -> {
            e1 = layer(1).offsetX();
            e2 = layer(2).offsetX();
        });
        dragHandle("multi move X (Esc)", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> check("Esc test: the drag moved both parts", Math.abs(layer(1).offsetX() - e1) > 0.2 && Math.abs(layer(2).offsetX() - e2) > 0.2,
                layer(1).offsetX() + "," + layer(2).offsetX()));
        add(2, () -> creator().devEscape());
        add(4, () -> {
            check("Esc ends the drag", !creator().devGizmoDragging(), "still dragging");
            check("Esc puts every part back", near(layer(1).offsetX(), e1) && near(layer(2).offsetX(), e2),
                    layer(1).offsetX() + "," + layer(2).offsetX() + " want " + e1 + "," + e2);
            check("Esc kept the selection", creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
        });
        add(2, () -> creator().devGizmoRelease(p1[0], p1[1]));
        add(2, () -> check("releasing after Esc changes nothing", near(layer(1).offsetX(), e1) && near(layer(2).offsetX(), e2),
                layer(1).offsetX() + "," + layer(2).offsetX()));
        add(2, HologramSimpleECheck::undo);
        add(3, () -> check("Esc left no stray undo: the next undo is the earlier drag", near(layer(1).offsetX(), x1) && near(layer(2).offsetX(), x2),
                layer(1).offsetX() + "," + layer(2).offsetX()));
        add(2, HologramSimpleECheck::redo);
        add(3, () -> check("redo brings the move back", near(layer(1).offsetX(), e1) && near(layer(2).offsetX(), e2), "x=" + layer(1).offsetX()));

        // ---- Turn: the same yaw delta around each part's own pivot ----
        ensureMode("ROTATE", "Handle: Rotate");
        add(3, () -> {
            yaw1 = layer(1).yaw();
            yaw2 = layer(2).yaw();
            x1 = layer(1).offsetX();
            x2 = layer(2).offsetX();
        });
        dragHandle("multi turn Y", 1, 45, 135, 0, 0, HologramSimpleECheck::releaseHandle);
        add(4, () -> {
            double a = Math.abs(Mth.wrapDegrees((float) (layer(1).yaw() - yaw1)));
            double b = Math.abs(Mth.wrapDegrees((float) (layer(2).yaw() - yaw2)));
            check("turn: both parts yawed about 90 degrees", a > 60 && a < 120 && b > 60 && b < 120, "a=" + a + " b=" + b);
            check("turn: both parts turned by the same amount", Math.abs(a - b) < 0.6, "a=" + a + " b=" + b);
            check("turn: each part turned around its own pivot (offsets unchanged)", near(layer(1).offsetX(), x1) && near(layer(2).offsetX(), x2),
                    layer(1).offsetX() + "," + layer(2).offsetX());
            check("turn: the unselected part did not turn", near(layer(0).yaw(), 0.0) || Math.abs(layer(0).yaw()) < 1.0E-3,
                    String.valueOf(layer(0).yaw()));
            scratch = layer(1).yaw();
            shot("simple-e-multi-turn.png");
        });
        add(2, HologramSimpleECheck::undo);
        add(3, () -> check("turn: one undo restores both", near(layer(1).yaw(), yaw1) && near(layer(2).yaw(), yaw2),
                layer(1).yaw() + "," + layer(2).yaw()));
        add(2, HologramSimpleECheck::redo);
        add(3, () -> check("turn: redo", near(layer(1).yaw(), scratch), String.valueOf(layer(1).yaw())));

        // ---- Size: each part's own scale times the same factor ----
        ensureMode("SCALE", "Handle: Scale");
        add(3, () -> {
            s1 = layer(1).scale();
            s2 = layer(2).scale();
        });
        dragHandle("multi size", 3, 0, 0, 70, -10, HologramSimpleECheck::releaseHandle);
        add(4, () -> {
            double f1 = layer(1).scale() / s1;
            double f2 = layer(2).scale() / s2;
            check("size: the parts got bigger", f1 > 1.2 && f2 > 1.2, "f1=" + f1 + " f2=" + f2);
            check("size: both by the same factor, each from its own size", Math.abs(f1 - f2) < 0.02, "f1=" + f1 + " f2=" + f2
                    + " (" + s1 + " -> " + layer(1).scale() + ", " + s2 + " -> " + layer(2).scale() + ")");
            check("size: positions unchanged", near(layer(1).offsetX(), x1) && near(layer(2).offsetX(), x2), layer(1).offsetX() + "," + layer(2).offsetX());
            scratch = layer(1).scale();
            shot("simple-e-multi-size.png");
        });
        add(2, HologramSimpleECheck::undo);
        add(3, () -> check("size: one undo restores both", near(layer(1).scale(), s1) && near(layer(2).scale(), s2),
                layer(1).scale() + "," + layer(2).scale()));
        add(2, HologramSimpleECheck::redo);
        add(3, () -> check("size: redo", near(layer(1).scale(), scratch), String.valueOf(layer(1).scale())));
        add(2, HologramSimpleECheck::undo); // back to the starting size for the rest

        // ---- toggling and single selection ----
        add(2, () -> check("Shift-click on part 2 again takes it out", creator().devClickPart(2, true), "no part row"));
        add(4, () -> check("selection is one part again", creator().devSelectionCount() == 1 && !creator().devPartSelected(2)
                && creator().devPartSelected(1), creator().devSelectionCount() + " 2=" + creator().devPartSelected(2)));
        ensureMode("MOVE", "Handle: Move");
        add(3, () -> {
            x1 = layer(1).offsetX();
            x2 = layer(2).offsetX();
        });
        dragHandle("single move X", 0, 0.6, 1.5, 0, 0, HologramSimpleECheck::releaseHandle);
        add(4, () -> {
            check("single selection: only the one part moved", layer(1).offsetX() > x1 + 0.2 && near(layer(2).offsetX(), x2),
                    layer(1).offsetX() + " (was " + x1 + "), " + layer(2).offsetX() + " (was " + x2 + ")");
        });
        add(2, HologramSimpleECheck::undo);
        add(3, () -> check("single selection: one undo", near(layer(1).offsetX(), x1), String.valueOf(layer(1).offsetX())));
        add(2, () -> creator().devClickPart(2, true));
        add(2, () -> creator().devClickPart(1, true));
        add(4, () -> check("taking the primary out hands the role to the other part", creator().devSelectionCount() == 1
                && creator().devSelectedLayerIndex() == 2 && !creator().devPartSelected(1),
                creator().devSelectionCount() + " primary=" + creator().devSelectedLayerIndex()));
        add(2, () -> creator().devClickPart(0, false));
        add(4, () -> check("a plain click selects just that part", creator().devSelectionCount() == 1 && creator().devPartSelected(0)
                && !creator().devPartSelected(1) && !creator().devPartSelected(2),
                creator().devSelectionCount() + " primary=" + creator().devSelectedLayerIndex()));

        // ================= B. handles under a panel =================
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> {
            // hunt for a placement that puts a handle where a panel hides it, but not on the panel's own rectangle
            spotFound = false;
            double ox0 = layer(1).offsetX(), oy0 = layer(1).offsetY();
            outer:
            for (int oy = -2; oy <= 2; oy++) {
                for (double ox = -10.0; ox <= 10.0; ox += 0.5) {
                    creator().devSetPlace(0, (float) ox);
                    creator().devSetPlace(1, (float) oy);
                    for (int axis = 0; axis < 3; axis++) {
                        for (double v : new double[] { 0.5, 1.0 }) {
                            int[] p = creator().devGizmoPoint(axis, v);
                            if (p == null || p[0] < 1 || p[1] < 1 || p[0] >= Minecraft.getInstance().getWindow().getGuiScaledWidth() - 1
                                    || p[1] >= Minecraft.getInstance().getWindow().getGuiScaledHeight() - 1)
                                continue;
                            if (creator().devGizmoCovered(p[0], p[1]) && !creator().devInsidePanel(p[0], p[1])) {
                                spot = new double[] { ox, oy, axis, v };
                                spotFound = true;
                                break outer;
                            }
                        }
                    }
                }
            }
            creator().devSetPlace(0, (float) (spotFound ? spot[0] : ox0));
            creator().devSetPlace(1, (float) (spotFound ? spot[1] : oy0));
            check("found a handle spot a panel hides, off the panel's own rectangle", spotFound, "none in the scanned range");
        });
        add(5, () -> {
            if (!spotFound)
                return;
            int axis = (int) spot[2];
            int[] p = creator().devGizmoPoint(axis, spot[3]);
            check("the spot is still covered and not on a panel", p != null && creator().devGizmoCovered(p[0], p[1])
                    && !creator().devInsidePanel(p[0], p[1]), java.util.Arrays.toString(p));
            if (p == null)
                return;
            double before = layer(1).offsetX();
            boolean dragging = creator().devGizmoPress(p[0], p[1]);
            check("a press where a panel hides a handle does not grab it" + (mutation ? " (mutation: must FAIL)" : ""), !dragging,
                    "drag started at " + java.util.Arrays.toString(p));
            creator().devGizmoMove(p[0] + 40, p[1] + 10);
            creator().devGizmoRelease(p[0] + 40, p[1] + 10);
            check("nothing moved", near(layer(1).offsetX(), before), layer(1).offsetX() + " vs " + before);
            if (dragging)
                creator().devEscape();
        });
        add(3, () -> {
            // a press on the panel itself: the panel takes it
            int[] c = creator().devGizmoPoint(3, 0);
            boolean onPanel = false;
            for (int x = 4; x < 300 && !onPanel; x += 6) {
                for (int y = 8; y < 400; y += 6) {
                    if (creator().devInsidePanel(x, y)) {
                        // pretend the pivot sits here by checking the rule only: covered means no handle
                        check("a panel point is covered", creator().devGizmoCovered(x, y), x + "," + y);
                        onPanel = true;
                        break;
                    }
                }
            }
            check("found a panel point", onPanel, "none");
            check("the pivot is on screen at the start", c != null || spotFound, "no point");
        });

        // ---- the hidden-gizmo chip: pivot under a panel, then off screen ----
        add(2, () -> {
            creator().devSetPlace(0, 0.0F);
            creator().devSetPlace(1, 0.0F);
        });
        add(5, () -> check("chip is not shown while the pivot is visible", !creator().devGizmoChipShown() && !creator().devClickGizmoChip(),
                "shown"));
        add(2, () -> {
            // pivot under the left panel: push the part left until the centre projects onto a covered spot
            spotFound = false;
            for (double ox = 0.0; ox >= -14.0; ox -= 0.5) {
                creator().devSetPlace(0, (float) ox);
                int[] c = creator().devGizmoPoint(3, 0);
                if (c != null && c[0] >= 0 && c[1] >= 0 && creator().devGizmoCovered(c[0], c[1])) {
                    spot[0] = ox;
                    spotFound = true;
                    break;
                }
            }
            check("found an offset that puts the pivot under a panel", spotFound, "none");
        });
        add(6, () -> {
            check("the chip shows while the pivot is under a panel", creator().devGizmoChipShown(), "not shown");
            shot("simple-e-hidden-covered.png");
        });
        add(2, () -> check("click the hidden-gizmo chip", creator().devClickGizmoChip(), "no chip"));
        add(10, () -> {
            check("framing brings the pivot out from under the panel: chip gone", !creator().devGizmoChipShown(), "still shown");
            int[] c = creator().devGizmoPoint(3, 0);
            check("the pivot is visible and not covered after framing", c != null && !creator().devGizmoCovered(c[0], c[1]),
                    java.util.Arrays.toString(c));
        });
        add(2, () -> creator().devSetPlace(0, 40.0F)); // far off screen
        add(6, () -> check("the chip shows while the pivot is off screen", creator().devGizmoChipShown(), "not shown"));
        add(2, () -> check("click the chip off screen", creator().devClickGizmoChip(), "no chip"));
        add(10, () -> {
            check("the pivot is back in view: chip gone", !creator().devGizmoChipShown(), "still shown");
            int[] c = creator().devGizmoPoint(3, 0);
            check("the framed pivot is on screen", c != null && c[0] > 0 && c[1] > 0, java.util.Arrays.toString(c));
        });
        add(2, () -> {
            creator().devSetPlace(0, -1.0F);
            creator().devSetPlace(1, 0.0F);
        });
        add(2, () -> check("Shift-click picks part 2 again", creator().devClickPart(2, true), "no part row"));
        // the same chip with a multi-selection whose average pivot is off screen, at every GUI scale
        // Since batch F a Move reaches every selected part, so both go to the clamp (-16). The camera was last framed on
        // +16, so the average pivot is off screen on the other side (+40 would put both on the framed spot).
        add(2, () -> creator().devSetPlace(0, -40.0F));
        fitsAt(2, "hidden", true, true, false);
        fitsAt(3, "hidden", true, true, false);
        fitsAt(4, "hidden", true, true, false);
        add(2, () -> guiScale(2));
        add(4, () -> creator().devSetPlace(0, -1.0F));
        add(2, () -> creator().devSelectLayer(1));
        add(4, () -> check("back to a single selection", creator().devSelectionCount() == 1, String.valueOf(creator().devSelectionCount())));

        // ================= C. typed curve handles =================
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2); // 0.1 s
        });
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(2, () -> scrubTo(2.0));
        add(2, () -> click("Key:"));
        add(4, () -> check("pose keys at 0 and 2 s on part 1", poseKeys(1, 0).size() == 7 && poseKeys(1, 2).size() == 7,
                poseKeys(1, 0).size() + "+" + poseKeys(1, 2).size()));
        add(2, () -> click("Key at 0.00 s"));
        add(2, () -> click("Curve:"));
        add(4, () -> check("curve popover opens", creator().devCurveOpen(), "closed"));
        add(2, () -> click("Curve preset: Out"));
        add(4, () -> check("column at 0 is Ease out, column at 2 linear", count(0, HologramTimeline.Ease.EASE_OUT) == 7
                && count(2, HologramTimeline.Ease.LINEAR) == 7, eases(0) + " | " + eases(2)));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Key at 2.00 s");
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> {
            check("both columns selected", creator().devSelectedKeyCount() == 14, String.valueOf(creator().devSelectedKeyCount()));
            check("curves differ: Mixed", creator().devCurveMixed(), "same");
            check("the four chips are on screen", creator().devHasTooltip("Curve x1") && creator().devHasTooltip("Curve y1")
                    && creator().devHasTooltip("Curve x2") && creator().devHasTooltip("Curve y2"), creator().devTooltips().toString());
            shot("simple-e-curve-mixed.png");
        });
        // mixed: the primary key only
        add(2, () -> {
            creator().devOpenNumber("Curve x1", 0, false);
            check("double-click on x1 opens the number box", creator().devNumberOpen() && "Curve x1".equals(creator().devNumberLabel()),
                    creator().devNumberLabel());
        });
        add(2, () -> typeNumber("0.25", true));
        add(4, () -> {
            check("mixed: Enter closes the box", !creator().devNumberOpen(), "open");
            check("mixed: only the primary key got the typed handle", count(0, HologramTimeline.Ease.CUBIC) == 1
                    && count(0, HologramTimeline.Ease.EASE_OUT) == 6 && count(2, HologramTimeline.Ease.LINEAR) == 7, eases(0) + " | " + eases(2));
            float[] h = creator().devCurveHandles();
            check("mixed: x1 is 0.25", h != null && nearF(h[0], 0.25F), handles());
            check("mixed: the popover shows the typed value", creator().devHasTooltip("Curve x1"), "no chip");
        });
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("mixed: one undo step undoes the typed value", count(0, HologramTimeline.Ease.EASE_OUT) == 7
                && count(2, HologramTimeline.Ease.LINEAR) == 7, eases(0) + " | " + eases(2)));
        // clamping
        add(2, () -> creator().devOpenNumber("Curve x2", 0, true));
        add(2, () -> typeNumber("2", true));
        add(4, () -> {
            float[] h = creator().devCurveHandles();
            check("x2 typed 2 clamps to 1", h != null && nearF(h[2], 1.0F), handles());
            check("clamp toast for x2", String.valueOf(creator().devToast()).contains("limited"), String.valueOf(creator().devToast()));
        });
        add(2, HologramSimpleECheck::undo);
        add(2, () -> creator().devOpenNumber("Curve y1", 0, true));
        add(2, () -> typeNumber("9", true));
        add(4, () -> {
            float[] h = creator().devCurveHandles();
            check("y1 typed 9 clamps to 3", h != null && nearF(h[1], 3.0F), handles());
            check("clamp toast for y1", String.valueOf(creator().devToast()).contains("limited"), String.valueOf(creator().devToast()));
            float[] r = creator().devCurveRange();
            check("the curve graph grows to show y1 = 3", r[1] >= 3.0F, r[0] + ".." + r[1]);
        });
        add(2, HologramSimpleECheck::undo);
        add(2, () -> creator().devOpenNumber("Curve y2", 0, true));
        add(2, () -> typeNumber("-7", true));
        add(4, () -> {
            float[] h = creator().devCurveHandles();
            check("y2 typed -7 clamps to -2", h != null && nearF(h[3], -2.0F), handles());
            float[] r = creator().devCurveRange();
            check("the curve graph grows to show y2 = -2", r[0] <= -2.0F, r[0] + ".." + r[1]);
        });
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("clamps left the curves as they were", count(0, HologramTimeline.Ease.EASE_OUT) == 7 && count(2, HologramTimeline.Ease.LINEAR) == 7,
                eases(0) + " | " + eases(2)));
        // bad text and Esc
        add(2, () -> {
            scratch = creator().devCurveHandles()[0];
            creator().devOpenNumber("Curve x1", 0, true);
        });
        add(2, () -> typeNumber("abc", true));
        add(4, () -> {
            check("bad text stays open and red", creator().devNumberOpen() && creator().devNumberInvalid(), creator().devNumberText());
            check("bad text changes nothing", count(0, HologramTimeline.Ease.EASE_OUT) == 7 && count(2, HologramTimeline.Ease.LINEAR) == 7,
                    eases(0) + " | " + eases(2));
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(4, () -> {
            check("Esc closes only the box", !creator().devNumberOpen() && creator().devCurveOpen() && creator().devTimelineOpen(),
                    creator().devNumberOpen() + "/" + creator().devCurveOpen() + "/" + creator().devTimelineOpen());
            check("Esc changes nothing", nearF(creator().devCurveHandles()[0], (float) scratch), handles());
        });
        // typed value while the popover is shared: every selected key
        add(2, () -> click("Curve preset: Smooth"));
        add(4, () -> check("preset sets every selected key", count(0, HologramTimeline.Ease.EASE_IN_OUT) == 7
                && count(2, HologramTimeline.Ease.EASE_IN_OUT) == 7 && !creator().devCurveMixed(), eases(0) + " | " + eases(2)));
        add(2, () -> creator().devOpenNumber("Curve x1", 0, true));
        add(2, () -> typeNumber("0.4", true));
        add(4, () -> {
            boolean all = count(0, HologramTimeline.Ease.CUBIC) == 7 && count(2, HologramTimeline.Ease.CUBIC) == 7;
            boolean same = all && poseKeys(1, 0).stream().allMatch(k -> nearF(k.x1(), 0.4F)) && poseKeys(1, 2).stream().allMatch(k -> nearF(k.x1(), 0.4F));
            check("shared: the typed handle reaches every selected key", all && same, eases(0) + " | " + eases(2));
            float[] h = creator().devCurveHandles();
            check("shared: the other handles come from the primary key's curve", h != null && poseKeys(1, 2).stream()
                    .allMatch(k -> nearF(k.y1(), h[1]) && nearF(k.x2(), h[2]) && nearF(k.y2(), h[3])), eases(0) + " | " + eases(2));
        });
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("shared: one undo step for the typed value", count(0, HologramTimeline.Ease.EASE_IN_OUT) == 7
                && count(2, HologramTimeline.Ease.EASE_IN_OUT) == 7, eases(0) + " | " + eases(2)));
        add(2, () -> click("Curve preset: Out"));
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Key at 0.00 s");
            HologramCreatorScreen.devShift(false);
        });
        add(2, () -> {
            if (!creator().devCurveOpen())
                click("Curve:");
        });
        add(4, () -> check("popover open on a mixed selection for the layout pass", creator().devCurveOpen(),
                creator().devCurveOpen() + "/" + creator().devCurveMixed()));
        fitsAt(2, "curve", false, false, true);
        fitsAt(3, "curve", false, false, true);
        fitsAt(4, "curve", false, false, true);
        add(2, () -> guiScale(2));
        add(2, () -> creator().devKey(GLFW.GLFW_KEY_ESCAPE, 0));
        add(4, () -> check("Esc closed the popover, strip still open", !creator().devCurveOpen() && creator().devTimelineOpen(),
                creator().devCurveOpen() + "/" + creator().devTimelineOpen()));

        // ================= D. double-click on Length and BPM =================
        add(10, () -> {
            lenBefore = tl().length();
            check("a single click on Length still cycles", creator().devClick("Length:", 0), creator().devTooltips().toString());
        });
        add(4, () -> check("single click changed the length", !nearF(tl().length(), (float) lenBefore), String.valueOf(tl().length())));
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("undo restores the length after a single click", nearF(tl().length(), (float) lenBefore), String.valueOf(tl().length())));
        add(12, () -> check("double-click Length opens the box", creator().devOpenNumber("Length", 0, false) || creator().devNumberOpen(),
                creator().devTooltips().toString()));
        add(3, () -> {
            check("the box is open on Length", creator().devNumberOpen() && "Length".equals(creator().devNumberLabel()), creator().devNumberLabel());
            check("the first click's cycle was taken back", nearF(tl().length(), (float) lenBefore), tl().length() + " vs " + lenBefore);
            shot("simple-e-length-box.png");
        });
        add(2, () -> typeNumber("7.5", true));
        add(4, () -> {
            check("typed length equals what was typed", nearF(tl().length(), 7.5F), String.valueOf(tl().length()));
            check("the box closed on Enter", !creator().devNumberOpen(), "open");
        });
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("one undo restores the length from before the first click", nearF(tl().length(), (float) lenBefore), String.valueOf(tl().length())));
        add(12, () -> creator().devOpenNumber("Length", 0, false));
        add(3, () -> check("double-click opens the box again", creator().devNumberOpen(), "closed"));
        add(2, () -> typeNumber("5", false));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(4, () -> {
            check("Esc closes the box", !creator().devNumberOpen(), "open");
            check("Esc leaves the length as it was before the first click", nearF(tl().length(), (float) lenBefore), tl().length() + " vs " + lenBefore);
        });
        add(12, () -> creator().devOpenNumber("Length", 0, false));
        add(3, () -> check("double-click opens the box (bad text round)", creator().devNumberOpen(), "closed"));
        add(2, () -> typeNumber("abc", true));
        add(4, () -> check("bad text stays open and changes nothing", creator().devNumberOpen() && creator().devNumberInvalid()
                && nearF(tl().length(), (float) lenBefore), creator().devNumberText() + " len=" + tl().length()));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        // BPM
        add(2, () -> creator().devSnapMode(4)); // beat
        add(4, () -> {
            scratch = creator().devSnapStep();
            check("a single click on BPM still cycles", creator().devClick("BPM:", 0), creator().devTooltips().toString());
        });
        add(4, () -> {
            check("single click changed the beat", Math.abs(creator().devSnapStep() - scratch) > 1.0E-4, String.valueOf(creator().devSnapStep()));
            scratch = creator().devSnapStep(); // the value the double-click must come back to
        });
        add(12, () -> creator().devOpenNumber("BPM", 0, false));
        add(3, () -> {
            check("double-click BPM opens the box", creator().devNumberOpen() && "BPM".equals(creator().devNumberLabel()), creator().devNumberLabel());
            check("the first click's cycle was taken back", Math.abs(creator().devSnapStep() - scratch) < 1.0E-4, creator().devSnapStep() + " vs " + scratch);
        });
        add(2, () -> typeNumber("140", true));
        add(4, () -> check("typed BPM equals what was typed", Math.abs(creator().devSnapStep() - 60.0F / 140.0F) < 1.0E-4F,
                String.valueOf(creator().devSnapStep())));
        add(12, () -> creator().devOpenNumber("BPM", 0, false));
        add(3, () -> check("double-click BPM opens the box again", creator().devNumberOpen(), "closed"));
        add(2, () -> typeNumber("200", false));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(4, () -> check("Esc leaves BPM at the value before the first click", Math.abs(creator().devSnapStep() - 60.0F / 140.0F) < 1.0E-4F,
                String.valueOf(creator().devSnapStep())));
        add(2, () -> creator().devSnapMode(2));

        // ================= E. keyed drag on several parts =================
        add(2, () -> scrubTo(0.0));
        add(2, () -> creator().devSelectLayer(2));
        add(4, () -> click("Key:"));
        add(4, () -> check("part 2 is keyed at 0", poseKeys(2, 0).size() == 7, "keys=" + poseKeys(2, 0).size() + " tracks=" + trackDump()));
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> check("Shift-click picks part 2", creator().devClickPart(2, true), "no part row"));
        add(2, () -> creator().devKey(GLFW.GLFW_KEY_F, 0));
        ensureMode("MOVE", "Handle: Move");
        add(6, () -> {
            check("two parts selected under the strip", creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
            x1 = keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0);
            x2 = keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0);
            y1 = keyAt(uid(1), HologramTimeline.Prop.OFFSET_Y, 0);
            y2 = keyAt(uid(2), HologramTimeline.Prop.OFFSET_Y, 0);
        });
        dragHandle("keyed multi move X", 0, 0.6, 1.5, 0, 0, HologramSimpleECheck::releaseHandle);
        add(6, () -> {
            d1 = keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0) - x1;
            d2 = keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0) - x2;
            check("keyed drag re-keys the X track of both parts by the same delta", d1 > 0.2 && near(d1, d2), "d1=" + d1 + " d2=" + d2);
            check("keyed drag leaves both Y tracks alone", near(keyAt(uid(1), HologramTimeline.Prop.OFFSET_Y, 0), y1)
                    && near(keyAt(uid(2), HologramTimeline.Prop.OFFSET_Y, 0), y2), "y1=" + keyAt(uid(1), HologramTimeline.Prop.OFFSET_Y, 0));
            check("each part's base follows its key", near(layer(1).offsetX(), x1 + d1) && near(layer(2).offsetX(), x2 + d2),
                    layer(1).offsetX() + "," + layer(2).offsetX());
            check("part 1's later key (at 2 s) is untouched", !Double.isNaN(keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 2)), "gone");
            scratch = d1;
            shot("simple-e-multi-keyed.png");
        });
        add(2, HologramSimpleECheck::undo);
        add(4, () -> check("keyed drag: one undo restores both keys", near(keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0), x1)
                && near(keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0), x2),
                keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0) + "," + keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0)));
        add(2, HologramSimpleECheck::redo);
        add(4, () -> {
            e1 = keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0);
            e2 = keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0);
            check("redo keeps the move", near(e1, x1 + scratch) && near(e2, x2 + scratch), e1 + "," + e2);
        });
        dragHandle("keyed multi move X (Esc)", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> check("keyed Esc test: both keys moved during the drag", Math.abs(keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0) - e1) > 0.2
                && Math.abs(keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0) - e2) > 0.2, "x1=" + keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0)));
        add(2, () -> creator().devEscape());
        add(4, () -> check("keyed Esc puts both keys back", near(keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0), e1)
                && near(keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0), e2),
                keyAt(uid(1), HologramTimeline.Prop.OFFSET_X, 0) + "," + keyAt(uid(2), HologramTimeline.Prop.OFFSET_X, 0)));
        add(2, () -> creator().devGizmoRelease(p1[0], p1[1]));
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes", !creator().devTimelineOpen(), "open"));

        // ================= Done, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(spec());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleECheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the multi-part timeline", server.contains("timeline ") && !server.contains("timeline none"), server);
        });
        add(30, () -> shot("simple-e-world.png"));
        add(2, HologramSimpleECheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("passes " + passes + ", failures " + failures + (mutation ? " (mutation run: the panel-press check must be among the failures)" : ""));
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-e-check.txt"), REPORT);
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
        LOG.info("HologramSimpleECheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok)
            passes++;
        else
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
            LOG.error("HologramSimpleECheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simpleecheck";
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

    private HologramSimpleECheck() {
    }
}
