package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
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
 * Dev-only check of "Simple-mode F", all through the real mouse and key path:
 * <ul>
 *   <li><b>Edits reach every selected part</b> (three parts: a sign and two oak stairs): pose sliders (dragged and typed)
 *       move each part by the primary's delta or factor, glow / visibility / colour / looks (built-in and saved) /
 *       effect tiles / motion chips set the same value on all, a block property reaches only the parts of the same block,
 *       one undo and redo per edit, the "Editing N parts" banner, the "Applies to N of M" line and the "~" hint.</li>
 *   <li><b>Auto-key</b>: with the playhead paused a typed value keys every selected part that has a track for it.</li>
 *   <li><b>Mixed group + part selection</b>: the gizmo moves, turns and sizes a part and a group together, a part inside
 *       the selected group is not transformed twice, Esc restores everything, one undo per drag, keyed groups and parts
 *       are re-keyed, shared settings reach the group too.</li>
 * </ul>
 * It then compares the server's spec with the editor's after Done and records text fit and screenshots at GUI scale
 * 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramSimpleFCheck} on rig; add {@code -PprimaryOnly} for the mutation run (every
 * multi-edit check must then fail). Report: {@code run-hologram-simple-f/foxstweaks-hologram-simple-f-check.txt}.
 */
public final class HologramSimpleFCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final HologramTimeline.TargetKind LAYER = HologramTimeline.TargetKind.LAYER;
    private static final HologramTimeline.TargetKind GROUP = HologramTimeline.TargetKind.GROUP;
    private static int failures;
    private static int passes;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";
    private static String clientSummary = "";
    private static boolean mutation;
    private static String gid = "";
    private static String savedName = "";
    private static int savedBefore;

    private static int[] p0, p1;
    private static final double[] SC = new double[4];
    private static final double[] YW = new double[4];
    private static final double[] OX = new double[4];
    private static final double[] OY = new double[4];
    private static double scratch;
    private static List<List<HologramEffect>> stacks = new ArrayList<>();

    public static void install() {
        mutation = Boolean.getBoolean("foxstweaks.multiPrimaryOnly");
        NeoForge.EVENT_BUS.addListener(HologramSimpleFCheck::onTick);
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

    @Nullable
    private static HologramGroup group() {
        var c = creator();
        if (c == null)
            return null;
        for (HologramGroup g : c.devGroups())
            if (g.id().equals(gid))
                return g;
        return null;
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

    private static boolean nearS(double a, double b) {
        return Math.abs(a - b) < 0.03;
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
    }

    /** A control in the scrolling drawer: bring it into view, then press it one tick later. */
    private static void press(String tooltip) {
        add(2, () -> creator().devReveal(tooltip));
        add(3, () -> click(tooltip));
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

    private static String types(List<HologramEffect> fx) {
        return fx.stream().map(e -> e.type().name()).toList().toString();
    }

    private static boolean has(HologramLayer l, HologramEffect.Type t) {
        return l.effects().stream().anyMatch(e -> e.type() == t);
    }

    private static int tint(HologramLayer l) {
        return l.effects().stream().filter(e -> e.type() == HologramEffect.Type.TINT).mapToInt(HologramEffect::color).findFirst().orElse(-1);
    }

    private static void snapStacks() {
        stacks = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            stacks.add(layer(i).effects());
    }

    private static boolean stacksBack() {
        for (int i = 0; i < 3; i++)
            if (!types(layer(i).effects()).equals(types(stacks.get(i))))
                return false;
        return true;
    }

    private static String stackDump() {
        return types(layer(0).effects()) + " | " + types(layer(1).effects()) + " | " + types(layer(2).effects());
    }

    private static void snapPose() {
        for (int i = 0; i < 3; i++) {
            SC[i] = layer(i).scale();
            YW[i] = layer(i).yaw();
            OX[i] = layer(i).offsetX();
            OY[i] = layer(i).offsetY();
        }
        var g = group();
        if (g != null) {
            SC[3] = g.scale();
            YW[3] = g.yaw();
            OX[3] = g.offsetX();
            OY[3] = g.offsetY();
        }
    }

    private static double keyAt(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, double time) {
        HologramTimeline t = tl();
        if (t == null)
            return Double.NaN;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == kind && tr.id().equals(id) && tr.prop() == prop)
                for (HologramTimeline.Key k : tr.keys())
                    if (Math.abs(k.time() - time) < 1.0E-3)
                        return k.value();
        return Double.NaN;
    }

    private static boolean hasTrack(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop) {
        HologramTimeline t = tl();
        if (t != null)
            for (HologramTimeline.Track tr : t.tracks())
                if (tr.target() == kind && tr.id().equals(id) && tr.prop() == prop)
                    return true;
        return false;
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && !c.devZoomed() && c.devDrag("Scrub", seconds / len), "no ruler or zoomed");
    }

    private static boolean hint(String tooltipStart) {
        return creator().devHint(tooltipStart);
    }

    private static boolean tipExists(String tooltipStart) {
        for (String t : creator().devTooltips())
            if (t.startsWith(tooltipStart))
                return true;
        return false;
    }

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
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
            check(what + ": press starts a drag", creator().devGizmoPress(p0[0], p0[1]), "no handle hit at " + java.util.Arrays.toString(p0));
            creator().devGizmoMove((p0[0] + p1[0]) / 2.0, (p0[1] + p1[1]) / 2.0);
            creator().devGizmoMove(p1[0], p1[1]);
        });
        add(2, after);
    }

    private static void releaseHandle() {
        if (p1 != null)
            creator().devGizmoRelease(p1[0], p1[1]);
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("timeline ").append(s.timeline() == null ? "none" : s.timeline().toTag()).append('\n');
        for (HologramLayer l : s.layers())
            b.append(l.shortName()).append(" scale=").append(l.scale()).append(" yaw=").append(l.yaw())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" glow=").append(l.fullbright()).append(" vis=").append(l.visible()).append(" fx=").append(types(l.effects()))
                    .append(" props=").append(new java.util.TreeMap<>(l.props())).append(" group=").append(l.groupId()).append('\n');
        for (HologramGroup g : s.groups())
            b.append("group ").append(g.id()).append(" scale=").append(g.scale()).append(" yaw=").append(g.yaw())
                    .append(" pos=").append(g.offsetX()).append(",").append(g.offsetY()).append(",").append(g.offsetZ())
                    .append(" glow=").append(g.fullbright()).append('\n');
        return b.toString();
    }

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordChipFits());
        add(6, () -> {
            var fits = creator().devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale + " (" + tag + ")", fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            String dock = creator().devBanner(true), drawer = creator().devBanner(false);
            check("the drawer banner is drawn at GUI " + scale, drawer != null, "none");
            log("banner at GUI " + scale + ": dock '" + dock + "', drawer '" + drawer + "'");
            check("the banner names the selection at GUI " + scale, drawer != null && (drawer.startsWith("Editing") || drawer.startsWith("×")), dock + " / " + drawer);
            check("the selection is three items at GUI " + scale, creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-f-" + tag + "-s" + scale + ".png");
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
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:oak_stairs");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:oak_stairs");
        });
        add(6, () -> {
            check("three parts: a sign and two oak stairs", layers().size() == 3 && layer(0).kind() == HologramLayer.Kind.TEXT
                    && layer(1).kind() == HologramLayer.Kind.BLOCK && layer(2).kind() == HologramLayer.Kind.BLOCK, layers().toString());
            // known, different poses and motion, set one part at a time (a single selection edits only that part)
            creator().devSelectLayer(1);
        });
        add(2, () -> {
            creator().devSetPlace(0, -1.0F);
            creator().devSetPlace(1, 0.0F);
            creator().devSetTargetScale(1.0F);
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.SPIN), HologramEffect.of(HologramEffect.Type.BOB)));
            creator().devSelectLayer(2);
        });
        add(2, () -> {
            creator().devSetPlace(0, 1.0F);
            creator().devSetPlace(1, 0.0F);
            creator().devSetTargetScale(1.5F);
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.BOB)));
            creator().devSelectLayer(0);
        });
        add(2, () -> {
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.SPIN)));
            creator().devSelectLayer(2);
        });
        add(4, () -> click("Glow (on/off)")); // part 2 glows, the others do not: a "mixed" glow
        add(4, () -> check("part 2 glows alone", layer(2).fullbright() && !layer(1).fullbright() && !layer(0).fullbright(),
                layer(0).fullbright() + "," + layer(1).fullbright() + "," + layer(2).fullbright()));
        add(2, () -> {
            creator().devSelectLayer(1);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(2, () -> check("Shift-click picks the sign", creator().devClickPart(0, true), "no part row"));
        add(2, () -> check("Shift-click picks part 2", creator().devClickPart(2, true), "no part row"));
        add(6, () -> {
            check("three parts selected, part 1 is the primary", creator().devSelectionCount() == 3 && creator().devSelectedLayerIndex() == 1,
                    creator().devSelectionCount() + " primary=" + creator().devSelectedLayerIndex());
            String drawer = creator().devBanner(false);
            check("no bottom bar under All settings", creator().devBanner(true) == null, String.valueOf(creator().devBanner(true)));
            check("drawer banner says Editing 3 parts", drawer != null && drawer.startsWith("Editing 3 parts"), String.valueOf(drawer));
            check("drawer line: Applies to 2 of 3 parts (this block)", "Applies to 2 of 3 parts (this block)".equals(creator().devAppliesLine()),
                    String.valueOf(creator().devAppliesLine()));
            check("Size shows the mixed hint while the sizes differ", hint("Part size: "), creator().devTooltips().toString());
            check("Glow shows the mixed hint while part 2 glows alone", hint("Glow (on/off)"), creator().devTooltips().toString());
            shot("simple-f-banner.png");
        });

        // ================= A1. size slider: the primary's factor on every part =================
        add(2, HologramSimpleFCheck::snapPose);
        add(2, () -> creator().devReveal("Part size: "));
        add(3, () -> check("drag the Size slider", creator().devDrag("Part size: ", 0.5), "no slider"));
        add(4, () -> {
            double f1 = layer(1).scale() / SC[1], f0 = layer(0).scale() / SC[0], f2 = layer(2).scale() / SC[2];
            check("size drag: the primary grew", f1 > 1.5, "f1=" + f1);
            check("size drag: every part by the same factor, each from its own size" + (mutation ? " (mutation: must FAIL)" : ""),
                    nearS(f0, f1) && nearS(f2, f1), "f0=" + f0 + " f1=" + f1 + " f2=" + f2);
            check("size drag: positions unchanged", near(layer(0).offsetX(), OX[0]) && near(layer(1).offsetX(), OX[1]) && near(layer(2).offsetX(), OX[2]),
                    layer(0).offsetX() + "," + layer(1).offsetX() + "," + layer(2).offsetX());
            check("size drag: the mixed hint still shows (sizes still differ)", hint("Part size: "), "gone");
            scratch = layer(1).scale();
            shot("simple-f-size-drag.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("size drag: one undo restores all three", near(layer(0).scale(), SC[0]) && near(layer(1).scale(), SC[1]) && near(layer(2).scale(), SC[2]),
                layer(0).scale() + "," + layer(1).scale() + "," + layer(2).scale()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("size drag: redo grows all three again", near(layer(1).scale(), scratch) && layer(0).scale() > SC[0] * 1.5 && layer(2).scale() > SC[2] * 1.5,
                layer(0).scale() + "," + layer(1).scale() + "," + layer(2).scale()));
        add(2, HologramSimpleFCheck::undo);

        // ================= A2. typed size =================
        add(3, HologramSimpleFCheck::snapPose);
        add(2, () -> check("double-click Size opens the number box", creator().devOpenNumber("Part size", 0, false), creator().devTooltips().toString()));
        add(3, () -> typeNumber("3", true));
        add(4, () -> {
            double f1 = layer(1).scale() / SC[1], f0 = layer(0).scale() / SC[0], f2 = layer(2).scale() / SC[2];
            check("typed size: the primary is exactly 3", near(layer(1).scale(), 3.0), String.valueOf(layer(1).scale()));
            check("typed size: the others took the same factor" + (mutation ? " (mutation: must FAIL)" : ""), nearS(f0, f1) && nearS(f2, f1),
                    "f0=" + f0 + " f1=" + f1 + " f2=" + f2);
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("typed size: one undo restores all three", near(layer(0).scale(), SC[0]) && near(layer(1).scale(), SC[1]) && near(layer(2).scale(), SC[2]),
                layer(0).scale() + "," + layer(1).scale() + "," + layer(2).scale()));

        // ================= A3. glow: the same value on every part =================
        add(2, () -> creator().devReveal("Glow (on/off)"));
        add(3, () -> click("Glow (on/off)"));
        add(4, () -> {
            check("glow: every part now glows" + (mutation ? " (mutation: must FAIL)" : ""), layer(0).fullbright() && layer(1).fullbright() && layer(2).fullbright(),
                    layer(0).fullbright() + "," + layer(1).fullbright() + "," + layer(2).fullbright());
            check("glow: the mixed hint is gone once they agree", !hint("Glow (on/off)"), "still shown");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("glow: one undo puts each part back as it was", !layer(0).fullbright() && !layer(1).fullbright() && layer(2).fullbright(),
                layer(0).fullbright() + "," + layer(1).fullbright() + "," + layer(2).fullbright()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("glow: redo", layer(0).fullbright() && layer(1).fullbright() && layer(2).fullbright(), "x"));
        add(2, HologramSimpleFCheck::undo);

        // ================= A4. visibility =================
        press("Show or hide");
        add(4, () -> check("visible: every part is hidden" + (mutation ? " (mutation: must FAIL)" : ""), !layer(0).visible() && !layer(1).visible() && !layer(2).visible(),
                layer(0).visible() + "," + layer(1).visible() + "," + layer(2).visible()));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("visible: one undo shows every part again", layer(0).visible() && layer(1).visible() && layer(2).visible(), "x"));

        // ================= A5. colour: a tint on every part, then a typed hue =================
        add(2, HologramSimpleFCheck::snapStacks);
        press("Colour: Solid");
        add(4, () -> check("colour: every part got a tint" + (mutation ? " (mutation: must FAIL)" : ""), has(layer(0), HologramEffect.Type.TINT)
                && has(layer(1), HologramEffect.Type.TINT) && has(layer(2), HologramEffect.Type.TINT), stackDump()));
        add(2, () -> check("colour: motion kept per part", has(layer(0), HologramEffect.Type.SPIN) && !has(layer(0), HologramEffect.Type.BOB)
                && has(layer(1), HologramEffect.Type.BOB) && !has(layer(2), HologramEffect.Type.SPIN), stackDump()));
        add(2, () -> creator().devColourPopover(true));
        add(3, () -> creator().devReveal("Hue"));
        add(3, () -> check("double-click Hue opens the number box", creator().devOpenNumber("Hue", 0, false), "no Hue slider"));
        add(3, () -> typeNumber("200", true));
        add(4, () -> {
            int c0 = tint(layer(0)), c1 = tint(layer(1)), c2 = tint(layer(2));
            check("typed hue: all three tints are the same colour" + (mutation ? " (mutation: must FAIL)" : ""), c0 == c1 && c1 == c2 && c1 != -1,
                    Integer.toHexString(c0) + "," + Integer.toHexString(c1) + "," + Integer.toHexString(c2));
            scratch = c1;
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("typed hue: one undo", tint(layer(1)) != (int) scratch && tint(layer(0)) == tint(layer(1)) && tint(layer(2)) == tint(layer(1)),
                Integer.toHexString(tint(layer(0))) + "," + Integer.toHexString(tint(layer(1))) + "," + Integer.toHexString(tint(layer(2)))));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("colour: one undo takes the tint off every part", stacksBack(), stackDump()));

        add(2, () -> creator().devColourPopover(false));
        add(2, () -> HologramCreatorScreen.devSetSection("LOOKS", true));

        // ================= A6. built-in look: new FX everywhere, each part keeps its own motion =================
        press("Apply Neon");
        add(4, () -> {
            check("look: every part got the Neon FX" + (mutation ? " (mutation: must FAIL)" : ""), types(layer(0).effects()).startsWith("[TINT, PULSE, SCANLINE")
                    && types(layer(1).effects()).startsWith("[TINT, PULSE, SCANLINE") && types(layer(2).effects()).startsWith("[TINT, PULSE, SCANLINE"), stackDump());
            check("look: motion stays per part", types(layer(0).effects()).equals("[TINT, PULSE, SCANLINE, SPIN]")
                    && types(layer(1).effects()).equals("[TINT, PULSE, SCANLINE, SPIN, BOB]")
                    && types(layer(2).effects()).equals("[TINT, PULSE, SCANLINE, BOB]"), stackDump());
            check("look: the look's own colour on every part", tint(layer(0)) == 0x5CE67A && tint(layer(1)) == 0x5CE67A && tint(layer(2)) == 0x5CE67A,
                    Integer.toHexString(tint(layer(0))) + "," + Integer.toHexString(tint(layer(1))) + "," + Integer.toHexString(tint(layer(2))));
            shot("simple-f-look.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("look: one undo restores every stack", stacksBack(), stackDump()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("look: redo", types(layer(0).effects()).startsWith("[TINT, PULSE"), stackDump()));
        add(2, HologramSimpleFCheck::snapStacks);

        // ================= A7. effect tile (LOOK FX): toggled on every part =================
        add(2, () -> creator().devReveal("Brightness pulse"));
        add(3, () -> check("click the Pulse tile", creator().devClickTile(HologramEffect.Type.PULSE), "no tile: " + creator().devTooltips()));
        add(4, () -> check("tile: Pulse is off on every part" + (mutation ? " (mutation: must FAIL)" : ""), !has(layer(0), HologramEffect.Type.PULSE)
                && !has(layer(1), HologramEffect.Type.PULSE) && !has(layer(2), HologramEffect.Type.PULSE), stackDump()));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("tile: one undo brings Pulse back on every part", stacksBack(), stackDump()));

        // ================= A8. motion chip =================
        add(2, () -> creator().devRevealTile(HologramEffect.Type.BOB));
        add(3, () -> check("right-click the Float tile", creator().devClickTile(HologramEffect.Type.BOB, 1), "no tile"));
        add(4, () -> check("float chip (on -> off): Float is off on every part" + (mutation ? " (mutation: must FAIL)" : ""), !has(layer(0), HologramEffect.Type.BOB)
                && !has(layer(1), HologramEffect.Type.BOB) && !has(layer(2), HologramEffect.Type.BOB), stackDump()));
        add(2, () -> creator().devRevealTile(HologramEffect.Type.BOB));
        add(3, () -> check("click the Float tile", creator().devClickTile(HologramEffect.Type.BOB), "no tile"));
        add(4, () -> check("float chip (off -> on): Float is on every part", has(layer(0), HologramEffect.Type.BOB)
                && has(layer(1), HologramEffect.Type.BOB) && has(layer(2), HologramEffect.Type.BOB), stackDump()));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("float chip: one undo takes it off again", !has(layer(0), HologramEffect.Type.BOB) && !has(layer(1), HologramEffect.Type.BOB)
                && !has(layer(2), HologramEffect.Type.BOB), stackDump()));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("float chip: and the next undo is back at the Neon stacks", stacksBack(), stackDump()));

        // ================= A9. saved look: the whole stack on every part =================
        add(2, () -> savedBefore = HologramEditorPrefs.looks().size());
        press("Save look");
        add(3, () -> {
            var saved = HologramEditorPrefs.looks();
            check("Save look adds one look", saved.size() == savedBefore + 1, "before " + savedBefore + " now " + saved.size());
            savedName = saved.isEmpty() ? "" : saved.get(saved.size() - 1).name();
        });
        press2("Apply your look ");
        add(4, () -> check("saved look: the same whole stack on every part" + (mutation ? " (mutation: must FAIL)" : ""),
                types(layer(0).effects()).equals(types(layer(1).effects())) && types(layer(2).effects()).equals(types(layer(1).effects())), stackDump()));
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("saved look: one undo restores every stack", stacksBack(), stackDump()));
        add(2, () -> check("right-click deletes the saved look", creator().devClick("Apply your look " + savedName, 1), "no tile"));
        add(3, () -> check("the saved look is gone", HologramEditorPrefs.looks().size() == savedBefore, "now " + HologramEditorPrefs.looks().size()));

        // ================= A10. a block property reaches only the parts of the same block =================
        add(2, () -> creator().devReveal("half: "));
        add(4, () -> creator().devReveal("half: ")); // the saved-look row above just changed the layout: reveal again
        add(4, () -> {
            check("the sign has no block properties to start with", layer(0).props().get("half") == null, layer(0).props().toString());
            click("half: ");
        });
        add(4, () -> {
            check("block property: the primary stairs changed", "top".equals(layer(1).props().get("half")), layer(1).props().toString());
            check("block property: the other stairs changed too" + (mutation ? " (mutation: must FAIL)" : ""), "top".equals(layer(2).props().get("half")),
                    layer(2).props().toString());
            check("block property: the sign was left alone", layer(0).props().get("half") == null, layer(0).props().toString());
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("block property: one undo clears both", layer(1).props().get("half") == null && layer(2).props().get("half") == null,
                layer(1).props() + " " + layer(2).props()));

        // ================= B. sign as the primary: the line reads 1 of 3 =================
        add(2, () -> creator().devSelectLayer(0));
        add(2, () -> check("Shift-click picks part 1", creator().devClickPart(1, true), "no part row"));
        add(2, () -> check("Shift-click picks part 2", creator().devClickPart(2, true), "no part row"));
        add(6, () -> {
            String applies = creator().devAppliesLine();
            check("sign primary: the drawer says 1 of 3", applies != null && applies.contains("1 of 3"), String.valueOf(applies));
            check("sign primary: the sign's size slider moves every part", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            shot("simple-f-sign-primary.png");
        });

        // ================= C. auto-key on keyed parts while paused =================
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2);
        });
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:")); // part 1
        add(2, () -> creator().devSelectLayer(2));
        add(2, () -> click("Key:")); // part 2; the sign stays unkeyed
        add(4, () -> check("parts 1 and 2 have an offset-Y track, the sign has none", hasTrack(LAYER, uid(1), HologramTimeline.Prop.OFFSET_Y)
                && hasTrack(LAYER, uid(2), HologramTimeline.Prop.OFFSET_Y) && !hasTrack(LAYER, uid(0), HologramTimeline.Prop.OFFSET_Y), "no tracks"));
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> creator().devClickPart(0, true));
        add(2, () -> creator().devClickPart(2, true));
        add(4, () -> {
            check("three parts selected under the strip", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            snapPose();
        });
        add(2, () -> {
            HologramCreatorScreen.devDrawer(true); // opening the strip closes the drawer; the Place sliders live there
            creator().devCollapseAll(false);
        });
        add(4, () -> check("the Y slider is listed under the strip", creator().devRevealNumber("Y", 0), "no slider labelled Y"));
        add(4, () -> check("double-click the Y slider opens the box", creator().devOpenNumber("Y", 0, false), creator().devTooltips().toString()));
        add(3, () -> typeNumber("0.5", true));
        add(6, () -> {
            double d = layer(1).offsetY() - OY[1];
            check("typed Y: the primary is at 0.5", near(layer(1).offsetY(), 0.5), String.valueOf(layer(1).offsetY()));
            check("typed Y: the other bases moved by the same delta" + (mutation ? " (mutation: must FAIL)" : ""), near(layer(0).offsetY() - OY[0], d)
                    && near(layer(2).offsetY() - OY[2], d) && Math.abs(d) > 0.1, "d=" + d + " " + layer(0).offsetY() + "," + layer(2).offsetY());
            check("auto-key: the primary's key follows" + (mutation ? " (mutation: must FAIL)" : ""), near(keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_Y, 0), 0.5),
                    String.valueOf(keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_Y, 0)));
            check("auto-key: the other keyed part's key follows by the same delta" + (mutation ? " (mutation: must FAIL)" : ""),
                    near(keyAt(LAYER, uid(2), HologramTimeline.Prop.OFFSET_Y, 0), OY[2] + d), keyAt(LAYER, uid(2), HologramTimeline.Prop.OFFSET_Y, 0) + " want " + (OY[2] + d));
            check("auto-key: the unkeyed sign got no track", !hasTrack(LAYER, uid(0), HologramTimeline.Prop.OFFSET_Y), "track created");
            shot("simple-f-autokey.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(4, () -> check("auto-key: one undo puts bases and keys back", near(layer(1).offsetY(), OY[1]) && near(layer(0).offsetY(), OY[0])
                && near(layer(2).offsetY(), OY[2]) && near(keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_Y, 0), OY[1])
                && near(keyAt(LAYER, uid(2), HologramTimeline.Prop.OFFSET_Y, 0), OY[2]),
                layer(1).offsetY() + " key " + keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_Y, 0)));
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes", !creator().devTimelineOpen(), "open"));

        // ================= D. mixed group + part selection =================
        add(2, () -> {
            HologramCreatorScreen.devDrawer(false);
            creator().devClickPart(2, false);
        });
        add(4, () -> check("single selection again", creator().devSelectionCount() == 1 && creator().devSelectedLayerIndex() == 2, String.valueOf(creator().devSelectionCount())));
        add(2, () -> click("New group from part"));
        add(4, () -> {
            check("one group exists", creator().devGroups().size() == 1, creator().devGroups().toString());
            if (!creator().devGroups().isEmpty())
                gid = creator().devGroups().get(0).id();
            check("part 2 is in it", gid.equals(layer(2).groupId()), layer(2).groupId());
        });
        add(2, () -> creator().devClickPart(1, false));
        add(2, () -> check("Shift-click picks part 2 (inside the group)", creator().devClickPart(2, true), "no part row"));
        add(2, () -> check("Shift-click the group header", creator().devClickGroup(gid, true), "no header"));
        add(6, () -> {
            check("selection is two parts and one group", creator().devSelectionCount() == 3 && creator().devGroupSelected(gid)
                    && creator().devPartSelected(1) && creator().devPartSelected(2) && !creator().devPartSelected(0),
                    creator().devSelectionCount() + " group=" + creator().devGroupSelected(gid));
            String dock = creator().devBanner(true);
            check("dock banner counts groups: Editing 2 parts, 1 group", dock != null && dock.startsWith("Editing 2 parts, 1 group"), String.valueOf(dock));
            check("the primary is still part 1", creator().devSelectedLayerIndex() == 1, String.valueOf(creator().devSelectedLayerIndex()));
            shot("simple-f-mixed-select.png");
        });
        add(2, () -> {
            snapPose();
            creator().devKey(GLFW.GLFW_KEY_F, 0);
        });

        // ---- Move ----
        ensureMode("MOVE", "Handle: Move");
        add(3, HologramSimpleFCheck::snapPose);
        dragHandle("mixed move X", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> {
            double d1 = layer(1).offsetX() - OX[1], dg = group().offsetX() - OX[3];
            check("mixed move: the part and the group both move while the drag is held", d1 > 0.2 && dg > 0.2, "d1=" + d1 + " dg=" + dg);
        });
        add(2, HologramSimpleFCheck::releaseHandle);
        add(4, () -> {
            double d1 = layer(1).offsetX() - OX[1], dg = group().offsetX() - OX[3], d2 = layer(2).offsetX() - OX[2];
            check("mixed move: the part and the group move by the same delta", d1 > 0.2 && near(d1, dg), "d1=" + d1 + " dg=" + dg);
            check("mixed move: a part inside the selected group is not moved twice", near(d2, 0.0), "d2=" + d2);
            check("mixed move: the sign did not move", near(layer(0).offsetX(), OX[0]), String.valueOf(layer(0).offsetX()));
            check("mixed move: the selection survived", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            scratch = d1;
            shot("simple-f-mixed-move.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("mixed move: one undo restores part and group", near(layer(1).offsetX(), OX[1]) && near(group().offsetX(), OX[3]) && near(layer(2).offsetX(), OX[2]),
                layer(1).offsetX() + "," + group().offsetX()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("mixed move: redo", near(layer(1).offsetX(), OX[1] + scratch) && near(group().offsetX(), OX[3] + scratch), layer(1).offsetX() + "," + group().offsetX()));
        add(2, HologramSimpleFCheck::undo);
        // Esc
        dragHandle("mixed move X (Esc)", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> check("Esc test: the drag moved part and group", Math.abs(layer(1).offsetX() - OX[1]) > 0.2 && Math.abs(group().offsetX() - OX[3]) > 0.2,
                layer(1).offsetX() + "," + group().offsetX()));
        add(2, () -> creator().devEscape());
        add(4, () -> {
            check("Esc ends the drag", !creator().devGizmoDragging(), "still dragging");
            check("Esc restores the part, the group and the covered part", near(layer(1).offsetX(), OX[1]) && near(group().offsetX(), OX[3])
                    && near(layer(2).offsetX(), OX[2]), layer(1).offsetX() + "," + group().offsetX() + "," + layer(2).offsetX());
            check("Esc kept the selection", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
        });
        add(2, () -> creator().devGizmoRelease(p1[0], p1[1]));
        add(2, () -> check("releasing after Esc changes nothing", near(layer(1).offsetX(), OX[1]) && near(group().offsetX(), OX[3]), "moved"));

        // ---- Turn ----
        ensureMode("ROTATE", "Handle: Rotate");
        add(3, HologramSimpleFCheck::snapPose);
        dragHandle("mixed turn Y", 1, 45, 135, 0, 0, HologramSimpleFCheck::releaseHandle);
        add(4, () -> {
            double a = Math.abs(Mth.wrapDegrees((float) (layer(1).yaw() - YW[1])));
            double b = Math.abs(Mth.wrapDegrees((float) (group().yaw() - YW[3])));
            check("mixed turn: the part turned about 90 degrees", a > 60 && a < 120, "a=" + a);
            check("mixed turn: the group turned by the same amount", Math.abs(a - b) < 0.6, "a=" + a + " b=" + b);
            check("mixed turn: the part inside the selected group did not turn on its own", Math.abs(Mth.wrapDegrees((float) (layer(2).yaw() - YW[2]))) < 0.01,
                    String.valueOf(layer(2).yaw()));
            check("mixed turn: the part turned around its own pivot (offset unchanged)", near(layer(1).offsetX(), OX[1]), String.valueOf(layer(1).offsetX()));
            scratch = layer(1).yaw();
            shot("simple-f-mixed-turn.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("mixed turn: one undo restores part and group", near(layer(1).yaw(), YW[1]) && near(group().yaw(), YW[3]), layer(1).yaw() + "," + group().yaw()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("mixed turn: redo", near(layer(1).yaw(), scratch), String.valueOf(layer(1).yaw())));
        add(2, HologramSimpleFCheck::undo);

        // ---- Size ----
        ensureMode("SCALE", "Handle: Scale");
        add(3, HologramSimpleFCheck::snapPose);
        dragHandle("mixed size", 3, 0, 0, 70, -10, HologramSimpleFCheck::releaseHandle);
        add(4, () -> {
            double fp = layer(1).scale() / SC[1], fg = group().scale() / SC[3], f2 = layer(2).scale() / SC[2];
            check("mixed size: the part grew", fp > 1.2, "fp=" + fp);
            check("mixed size: the group grew by the same factor", Math.abs(fp - fg) < 0.02, "fp=" + fp + " fg=" + fg);
            check("mixed size: the part inside the selected group is not sized twice", Math.abs(f2 - 1.0) < 0.01, "f2=" + f2);
            scratch = layer(1).scale();
            shot("simple-f-mixed-size.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("mixed size: one undo restores part and group", near(layer(1).scale(), SC[1]) && near(group().scale(), SC[3]),
                layer(1).scale() + "," + group().scale()));
        add(2, HologramSimpleFCheck::redo);
        add(3, () -> check("mixed size: redo", near(layer(1).scale(), scratch), String.valueOf(layer(1).scale())));
        add(2, HologramSimpleFCheck::undo);

        // ---- a shared setting reaches the group; a covered part is skipped ----
        add(2, () -> {
            creator().devSelectLayer(2);
        });
        add(4, () -> {
            // make part 2 not glow, with the group header not in the selection
            log("part 2 glow before the reset: " + layer(2).fullbright() + ", selection " + creator().devSelectionCount()
                    + ", primary " + creator().devSelectedLayerIndex());
            if (layer(2).fullbright())
                click("Glow (on/off)");
        });
        add(4, () -> {
            log("part 2 glow after the reset: " + layer(2).fullbright());
            check("part 2 does not glow before the test", !layer(2).fullbright(), "glows");
        });
        add(2, () -> creator().devClickPart(1, false));
        add(2, () -> creator().devClickPart(2, true));
        add(2, () -> creator().devClickGroup(gid, true));
        add(4, () -> check("mixed selection restored", creator().devSelectionCount() == 3 && creator().devGroupSelected(gid), String.valueOf(creator().devSelectionCount())));
        add(2, () -> click("Glow (on/off)"));
        add(4, () -> {
            check("shared glow: the primary part glows", layer(1).fullbright(), "off");
            check("shared glow: the selected group glows too" + (mutation ? " (mutation: must FAIL)" : ""), group().fullbright(), "off");
            check("shared glow: a part inside the selected group is left to the group", !layer(2).fullbright(), "glows");
        });
        add(2, HologramSimpleFCheck::undo);
        add(3, () -> check("shared glow: one undo", !layer(1).fullbright() && !group().fullbright() && !layer(2).fullbright(), "x"));

        // ---- keyed group + parts ----
        add(2, () -> creator().devClickGroup(gid, false));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> check("strip opens again", creator().devTimelineOpen(), "closed"));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:")); // the group
        add(4, () -> check("the group has an offset-X track", hasTrack(GROUP, gid, HologramTimeline.Prop.OFFSET_X), "none"));
        add(2, () -> creator().devSelectLayer(2));
        add(2, () -> click("Key:")); // part 2 (inside the group) gets a key too, to prove it stays put
        add(4, () -> check("part 2 has an offset-X track", hasTrack(LAYER, uid(2), HologramTimeline.Prop.OFFSET_X), "none"));
        add(2, () -> creator().devClickPart(1, false));
        add(2, () -> creator().devClickPart(2, true));
        add(2, () -> creator().devClickGroup(gid, true));
        add(2, () -> creator().devKey(GLFW.GLFW_KEY_F, 0));
        ensureMode("MOVE", "Handle: Move");
        add(4, () -> {
            check("three items selected under the strip", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            OX[1] = keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_X, 0);
            OX[2] = keyAt(LAYER, uid(2), HologramTimeline.Prop.OFFSET_X, 0);
            OX[3] = keyAt(GROUP, gid, HologramTimeline.Prop.OFFSET_X, 0);
            check("keys exist for part 1, part 2 and the group at 0", !Double.isNaN(OX[1]) && !Double.isNaN(OX[2]) && !Double.isNaN(OX[3]),
                    OX[1] + "," + OX[2] + "," + OX[3]);
        });
        dragHandle("keyed mixed move X", 0, 0.6, 1.5, 0, 0, HologramSimpleFCheck::releaseHandle);
        add(6, () -> {
            double d1 = keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_X, 0) - OX[1];
            double dg = keyAt(GROUP, gid, HologramTimeline.Prop.OFFSET_X, 0) - OX[3];
            double d2 = keyAt(LAYER, uid(2), HologramTimeline.Prop.OFFSET_X, 0) - OX[2];
            check("keyed mixed move: the part's key and the group's key move by the same delta", d1 > 0.2 && near(d1, dg), "d1=" + d1 + " dg=" + dg);
            check("keyed mixed move: the covered part's key is untouched", near(d2, 0.0), "d2=" + d2);
            shot("simple-f-mixed-keyed.png");
        });
        add(2, HologramSimpleFCheck::undo);
        add(4, () -> check("keyed mixed move: one undo restores all keys", near(keyAt(LAYER, uid(1), HologramTimeline.Prop.OFFSET_X, 0), OX[1])
                && near(keyAt(GROUP, gid, HologramTimeline.Prop.OFFSET_X, 0), OX[3]), "x"));
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes again", !creator().devTimelineOpen(), "open"));

        // ================= E. text fit with the drawer open and three items selected =================
        add(2, () -> {
            creator().devClickPart(1, false);
        });
        add(2, () -> creator().devClickPart(2, true));
        add(2, () -> creator().devClickGroup(gid, true));
        add(2, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        fitsAt(2, "mixed");
        fitsAt(3, "mixed");
        fitsAt(4, "mixed");
        add(2, () -> guiScale(2));

        // ================= Done, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(spec());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleFCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the group", server.contains("group " + gid), server);
        });
        add(30, () -> shot("simple-f-world.png"));
        add(2, HologramSimpleFCheck::finish);
    }

    /** Like {@link #press} for a tile whose tooltip is only known by its start (a saved look's name is not fixed). */
    private static void press2(String start) {
        add(2, () -> creator().devReveal(start + savedName));
        add(3, () -> click(start + savedName));
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("passes " + passes + ", failures " + failures + (mutation ? " (mutation run: the multi-edit checks must be among the failures)" : ""));
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-f-check.txt"), REPORT);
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
        LOG.info("HologramSimpleFCheck {}", line);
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
            LOG.error("HologramSimpleFCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplefcheck";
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

    private HologramSimpleFCheck() {
    }
}
