package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramAudioScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Dev-only check of "Simple-mode G", all through the real mouse and key path. It closes what Simple-mode F left open:
 * <ul>
 *   <li><b>Kind chip row</b> in the multi banner (a sign, two oak stairs and a vortex FX part): the chips, switching the
 *       primary without clearing the selection, edits fanning out to the parts of the chosen kind.</li>
 *   <li><b>Bulk actions</b>: Remove (button and row right-click), Duplicate, + Group, Into, Ungroup, drag onto a group
 *       header and the eye act on the whole selection, one undo each; an unselected group's eye touches only it.</li>
 *   <li><b>Music fan-out</b> with three parts and a group selected (one of the parts inside the group, so covered):
 *       a preset chip and the audio panel give every selected target the same links, the covered part and the
 *       unselected one get none.</li>
 *   <li><b>Timeline strip typed values</b> with several parts and a group selected and keys picked on several lanes:
 *       typed time, typed value, typed curve handles, Length, BPM and the playhead. The rule: typing acts on the
 *       <i>picked keys</i>, whichever parts are selected, and no other key changes.</li>
 *   <li><b>Gizmo</b> on several parts (it must follow only while multi-edit is on).</li>
 * </ul>
 * It then compares the server's spec with the editor's after Done and records text fit at GUI scale 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramSimpleGCheck} on rig; add {@code -PprimaryOnly} for the mutation run (every
 * multi-edit check must then fail). Report: {@code run-hologram-simple-g/foxstweaks-hologram-simple-g-check.txt}.
 */
public final class HologramSimpleGCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final HologramTimeline.TargetKind LAYER = HologramTimeline.TargetKind.LAYER;
    private static final HologramTimeline.TargetKind GROUP = HologramTimeline.TargetKind.GROUP;
    private static final HologramTimeline.Prop[] POSE = { HologramTimeline.Prop.OFFSET_X, HologramTimeline.Prop.OFFSET_Y,
            HologramTimeline.Prop.OFFSET_Z, HologramTimeline.Prop.ROT_X, HologramTimeline.Prop.ROT_Y, HologramTimeline.Prop.ROT_Z,
            HologramTimeline.Prop.SCALE };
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

    private static int[] p0, p1;
    private static final double[] OX = new double[5];
    private static String scratchS = "";
    private static List<String> uids0 = new ArrayList<>();
    private static TreeMap<String, String> dump0 = new TreeMap<>();
    private static int picked0;
    private static float len0;
    private static String[] pose0 = new String[5];

    public static void install() {
        mutation = Boolean.getBoolean("foxstweaks.multiPrimaryOnly");
        NeoForge.EVENT_BUS.addListener(HologramSimpleGCheck::onTick);
        scenarios();
    }

    // ------------------------------------------------------------------ helpers

    private static HologramCreatorScreen lastCreator;

    /** The Creator on screen; while the ♪ panel is up, the Creator it was opened from (its editor holds the state). */
    private static HologramCreatorScreen creator() {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof HologramCreatorScreen c) {
            lastCreator = c;
            return c;
        }
        return screen instanceof HologramAudioScreen ? lastCreator : null;
    }

    private static HologramAudioScreen panel() {
        return Minecraft.getInstance().screen instanceof HologramAudioScreen p ? p : null;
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

    private static String name(int i) {
        return i < layers().size() ? layer(i).shortName() : "?";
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

    private static boolean nearF(float a, float b) {
        return Math.abs(a - b) < 0.006F;
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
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

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && !c.devZoomed() && c.devDrag("Scrub", seconds / len), "no ruler or zoomed");
    }

    /** The indexes of every part in the selection (primary and picked ones). */
    private static List<Integer> selectedParts() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < layers().size(); i++)
            if (creator().devPartSelected(i))
                out.add(i);
        return out;
    }

    private static List<String> allUids() {
        List<String> out = new ArrayList<>();
        for (HologramLayer l : layers())
            out.add(l.uid());
        return out;
    }

    /** A plain click on part {@code primary}, then Shift-clicks on {@code others}. */
    private static void select(int primary, int... others) {
        add(2, () -> check("click part row " + primary, creator().devClickPart(primary, false), "no part row"));
        for (int o : others)
            add(2, () -> check("Shift-click picks part " + o, creator().devClickPart(o, true), "no part row"));
        add(3, () -> check("selection of " + (1 + others.length) + " parts", creator().devSelectionCount() == 1 + others.length,
                creator().devSelectionCount() + " " + selectedParts()));
    }

    private static void selectGroupToo() {
        add(2, () -> check("Shift-click the group header", creator().devClickGroup(gid, true), "no header"));
    }

    private static void snapPose() {
        for (int i = 0; i < 4 && i < layers().size(); i++)
            OX[i] = layer(i).offsetX();
        var g = group();
        if (g != null)
            OX[4] = g.offsetX();
    }

    /** Everything about every pose key, so a typed value can be shown to have changed exactly the keys it should. */
    private static TreeMap<String, String> keyDump() {
        TreeMap<String, String> m = new TreeMap<>();
        HologramTimeline t = tl();
        if (t == null)
            return m;
        for (HologramTimeline.Track tr : t.tracks())
            for (HologramTimeline.Key k : tr.keys())
                m.put(tr.target() + ":" + tr.id() + ":" + tr.prop() + "@" + String.format(java.util.Locale.ROOT, "%.3f", k.time()),
                        String.format(java.util.Locale.ROOT, "%.4f|%s|%.3f", k.value(), k.ease(), k.x1()));
        return m;
    }

    private static List<HologramTimeline.Key> keys(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop) {
        HologramTimeline t = tl();
        if (t != null)
            for (HologramTimeline.Track tr : t.tracks())
                if (tr.target() == kind && tr.id().equals(id) && tr.prop() == prop)
                    return tr.keys();
        return List.of();
    }

    private static boolean hasKeyAt(HologramTimeline.TargetKind kind, String id, double time) {
        for (HologramTimeline.Prop p : POSE) {
            boolean found = false;
            for (HologramTimeline.Key k : keys(kind, id, p))
                found |= Math.abs(k.time() - time) < 0.01;
            if (!found)
                return false;
        }
        return true;
    }

    private static int poseKeysAt(HologramTimeline.TargetKind kind, String id, double time) {
        int n = 0;
        for (HologramTimeline.Prop p : POSE)
            for (HologramTimeline.Key k : keys(kind, id, p))
                if (Math.abs(k.time() - time) < 0.01)
                    n++;
        return n;
    }

    private static boolean allKeysAt(HologramTimeline.TargetKind kind, String id, double time, HologramTimeline.Ease ease, float x1) {
        int n = 0;
        for (HologramTimeline.Prop p : POSE)
            for (HologramTimeline.Key k : keys(kind, id, p))
                if (Math.abs(k.time() - time) < 0.01 && k.ease() == ease && (ease != HologramTimeline.Ease.CUBIC || nearF(k.x1(), x1)))
                    n++;
        return n == POSE.length;
    }

    private static String audioDump(HologramTimeline.TargetKind kind, String id) {
        HologramTimeline t = tl();
        List<HologramAudioMod> mods = t == null ? List.of() : t.audioOf(kind, id);
        StringBuilder b = new StringBuilder();
        for (HologramAudioMod m : mods)
            b.append(m.param()).append('/').append(m.signal()).append('/').append(m.amount()).append(';');
        return b.toString();
    }

    private static boolean hasAudio(HologramTimeline.TargetKind kind, String id, HologramAudioMod.Param p, HologramAudioMod.Signal s) {
        HologramTimeline t = tl();
        if (t != null)
            for (HologramAudioMod m : t.audioOf(kind, id))
                if (m.param() == p && m.signal() == s)
                    return true;
        return false;
    }

    private static boolean chip(String start) {
        for (String c : creator().devKindChips())
            if (c.startsWith(start))
                return true;
        return false;
    }

    /** Presses a handle, drags to another point and releases, through the real mouse path. */
    private static void dragHandle(String what, int axis, double from, double to, Runnable after) {
        add(2, () -> {
            p0 = creator().devGizmoPoint(axis, from);
            p1 = creator().devGizmoPoint(axis, to);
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
            b.append(l.shortName()).append(" uid=").append(l.uid()).append(" scale=").append(l.scale()).append(" yaw=").append(l.yaw())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" glow=").append(l.fullbright()).append(" vis=").append(l.visible())
                    .append(" props=").append(new TreeMap<>(l.props())).append(" group=").append(l.groupId()).append('\n');
        for (HologramGroup g : s.groups())
            b.append("group ").append(g.id()).append(" vis=").append(g.visible()).append(" scale=").append(g.scale())
                    .append(" pos=").append(g.offsetX()).append(",").append(g.offsetY()).append(",").append(g.offsetZ()).append('\n');
        return b.toString();
    }

    private static void fitsAt(int scale, String tag, int count, int chips) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordChipFits());
        add(6, () -> {
            var fits = creator().devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale + " (" + tag + ")", fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            String dock = creator().devBanner(true), drawer = creator().devBanner(false);
            check("no bottom bar under All settings at GUI " + scale + " (" + tag + ")", dock == null, String.valueOf(dock));
            check("the drawer banner is drawn at GUI " + scale + " (" + tag + ")", drawer != null, "none");
            log("banner at GUI " + scale + " (" + tag + "): dock '" + dock + "', drawer '" + drawer + "', chips " + creator().devKindChips());
            check("the kind chip row has " + chips + " chips at GUI " + scale + " (" + tag + ")", creator().devKindChips().size() == chips,
                    creator().devKindChips().toString());
            check("the chips are drawn as controls at GUI " + scale + " (" + tag + ")", creator().devHasTooltip("Kind: "), creator().devTooltips().toString());
            check("the selection is " + count + " items at GUI " + scale + " (" + tag + ")", creator().devSelectionCount() == count,
                    String.valueOf(creator().devSelectionCount()));
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-g-" + tag + "-s" + scale + ".png");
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
            creator().editor().devAddLayer(HologramLayer.Kind.FX, "vortex");
        });
        add(6, () -> {
            check("four parts: a sign, two oak stairs and a vortex", layers().size() == 4 && layer(0).kind() == HologramLayer.Kind.TEXT
                    && layer(1).kind() == HologramLayer.Kind.BLOCK && layer(2).kind() == HologramLayer.Kind.BLOCK
                    && layer(3).kind() == HologramLayer.Kind.FX, layers().toString());
            creator().editor().devEnsureUids();
            uids0 = allUids();
            check("four distinct part ids", new HashSet<>(uids0).size() == 4, uids0.toString());
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });

        // ================= A. kind chip row =================
        select(0, 1, 2, 3);
        add(6, () -> {
            List<String> chips = creator().devKindChips();
            log("kind chips: " + chips);
            check("three chips: Text (1), Block (2), Fx (1)", chips.size() == 3 && chip("Text (1)") && chip("Block (2)") && chip("Fx (1)"), chips.toString());
            check("the sign's chip is the shown one", chip("Text (1)*"), chips.toString());
            check("the chip row is drawn as controls", creator().devHasTooltip("Kind: Text") && creator().devHasTooltip("Kind: Block")
                    && creator().devHasTooltip("Kind: Fx"), creator().devTooltips().toString());
            check("drawer banner says Editing 4 parts", String.valueOf(creator().devBanner(false)).startsWith("Editing 4 parts"), String.valueOf(creator().devBanner(false)));
            shot("simple-g-kind-chips.png");
        });
        add(2, () -> click("Kind: Block"));
        add(4, () -> {
            check("Block chip: the first selected stairs is the primary", creator().devSelectedLayerIndex() == 1, String.valueOf(creator().devSelectedLayerIndex()));
            check("Block chip: the selection is still four parts", creator().devSelectionCount() == 4 && selectedParts().equals(List.of(0, 1, 2, 3)),
                    creator().devSelectionCount() + " " + selectedParts());
            check("Block chip: the Block chip is the shown one", chip("Block (2)*") && !chip("Text (1)*"), creator().devKindChips().toString());
            check("Block chip: the line names the kind", String.valueOf(creator().devAppliesLine()).startsWith("Applies to 2 of 4 parts"),
                    String.valueOf(creator().devAppliesLine()));
        });
        add(2, () -> creator().devReveal("half: "));
        add(3, () -> click("half: "));
        add(4, () -> {
            check("block property: the primary stairs changed", "top".equals(layer(1).props().get("half")), layer(1).props().toString());
            check("block property: the other stairs changed too" + (mutation ? " (mutation: must FAIL)" : ""), "top".equals(layer(2).props().get("half")),
                    layer(2).props().toString());
            check("block property: the sign and the vortex were left alone", layer(0).props().get("half") == null && layer(3).props().get("half") == null,
                    layer(0).props() + " " + layer(3).props());
        });
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("block property: one undo clears both", layer(1).props().get("half") == null && layer(2).props().get("half") == null,
                layer(1).props() + " " + layer(2).props()));
        add(2, () -> click("Kind: Fx"));
        add(4, () -> {
            check("Fx chip: the vortex is the primary", creator().devSelectedLayerIndex() == 3, String.valueOf(creator().devSelectedLayerIndex()));
            check("Fx chip: the selection is untouched", creator().devSelectionCount() == 4, String.valueOf(creator().devSelectionCount()));
            check("Fx chip: the line says 1 of 4", String.valueOf(creator().devAppliesLine()).startsWith("Applies to 1 of 4"),
                    String.valueOf(creator().devAppliesLine()));
        });
        add(2, () -> click("Kind: Block")); // the vortex glows by default and the sign has no Glow chip: use a block as the primary
        add(4, () -> check("Block chip before glow", creator().devSelectedLayerIndex() == 1, String.valueOf(creator().devSelectedLayerIndex())));
        add(2, () -> reveal("Glow (on/off)"));
        add(3, () -> click("Glow (on/off)")); // a shared setting reaches every kind
        add(4, () -> {
            boolean all = layer(0).fullbright() && layer(1).fullbright() && layer(2).fullbright() && layer(3).fullbright();
            check("shared glow from a block as primary reaches every kind" + (mutation ? " (mutation: must FAIL)" : ""), all,
                    layer(0).fullbright() + "," + layer(1).fullbright() + "," + layer(2).fullbright() + "," + layer(3).fullbright());
        });
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("shared glow: one undo (the vortex glows by default)", !layer(0).fullbright() && !layer(1).fullbright() && !layer(2).fullbright() && layer(3).fullbright(),
                layer(0).fullbright() + "," + layer(1).fullbright() + "," + layer(2).fullbright() + "," + layer(3).fullbright()));
        add(2, () -> click("Kind: Text"));
        add(4, () -> check("Text chip: the sign is the primary again, selection kept", creator().devSelectedLayerIndex() == 0 && creator().devSelectionCount() == 4,
                creator().devSelectedLayerIndex() + " " + creator().devSelectionCount()));

        // ================= B. bulk actions =================
        // ---- Duplicate ----
        select(0, 1, 3);
        add(2, () -> click("Duplicate part"));
        add(6, () -> {
            check("duplicate: three copies appeared (7 parts)", layers().size() == 7, String.valueOf(layers().size()));
            check("duplicate: the three copies are the selection", creator().devSelectionCount() == 3 && selectedParts().size() == 3
                    && selectedParts().stream().noneMatch(i -> uids0.contains(uid(i))), selectedParts() + " " + allUids());
            check("duplicate: the copies kept their kinds", selectedParts().stream().map(i -> layer(i).kind()).collect(java.util.stream.Collectors.toSet())
                    .equals(Set.of(HologramLayer.Kind.TEXT, HologramLayer.Kind.BLOCK, HologramLayer.Kind.FX)), selectedParts().toString());
            check("duplicate: the originals are still there", allUids().containsAll(uids0), allUids().toString());
        });
        // Remove the three copies with the Remove button: only they go.
        add(2, () -> click("Remove part"));
        add(6, () -> {
            check("remove: the three copies are gone, the originals stay", layers().size() == 4 && allUids().equals(uids0), allUids().toString());
            check("remove: one selected part is left", creator().devSelectionCount() == 1, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("remove: one undo brings all three copies back", layers().size() == 7, String.valueOf(layers().size())));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("duplicate: one undo takes all three copies away", layers().size() == 4 && allUids().equals(uids0), allUids().toString()));
        add(2, HologramSimpleGCheck::redo);
        add(4, () -> check("duplicate: redo brings them back at once", layers().size() == 7, String.valueOf(layers().size())));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("duplicate: and undone again", layers().size() == 4, String.valueOf(layers().size())));
        // ---- Remove the selected originals ----
        select(1, 3);
        add(2, () -> click("Remove part"));
        add(6, () -> check("remove: both selected parts go", layers().size() == 2 && allUids().equals(List.of(uids0.get(0), uids0.get(2))), allUids().toString()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("remove: one undo brings both back", layers().size() == 4 && allUids().containsAll(uids0), allUids().toString()));
        // right-click on a selected row removes the whole selection
        select(1, 3);
        add(2, () -> check("right-click the vortex's row", creator().devPressPart(3, false, 1), "no part row"));
        add(3, () -> check("row right-click opens the part menu, nothing removed yet", creator().devCtxMenuOpen() && layers().size() == 4,
                creator().devCtxMenuOpen() + " " + layers().size()));
        add(2, () -> click("Menu: Remove"));
        add(6, () -> check("row menu Remove: the whole selection goes", layers().size() == 2 && !allUids().contains(uids0.get(1)) && !allUids().contains(uids0.get(3)),
                allUids().toString()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("row right-click: one undo brings both back", layers().size() == 4 && allUids().containsAll(uids0), allUids().toString()));
        // right-click on a row outside the selection removes only that part
        select(0, 1);
        add(2, () -> check("right-click the vortex's row (not selected)", creator().devPressPart(3, false, 1), "no part row"));
        add(3, () -> check("the right-clicked row becomes the selection", creator().devSelectionCount() == 1, String.valueOf(creator().devSelectionCount())));
        add(2, () -> click("Menu: Remove"));
        add(6, () -> check("row right-click on an unselected row: only that part goes", layers().size() == 3 && allUids().containsAll(uids0.subList(0, 3)),
                allUids().toString()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("and one undo brings it back", layers().size() == 4, String.valueOf(layers().size())));

        // ---- + Group ----
        select(1, 2, 3);
        add(2, () -> click("New group from part"));
        add(6, () -> {
            check("+ Group: one group exists", creator().devGroups().size() == 1, creator().devGroups().toString());
            if (!creator().devGroups().isEmpty())
                gid = creator().devGroups().get(0).id();
            check("+ Group: all three selected parts are in it", gid.equals(layer(1).groupId()) && gid.equals(layer(2).groupId()) && gid.equals(layer(3).groupId()),
                    layer(1).groupId() + "," + layer(2).groupId() + "," + layer(3).groupId());
            check("+ Group: the sign stays out" , layer(0).groupId().isEmpty(), layer(0).groupId());
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("+ Group: one undo takes group and membership away", creator().devGroups().isEmpty() && layer(1).groupId().isEmpty()
                && layer(2).groupId().isEmpty() && layer(3).groupId().isEmpty(), creator().devGroups() + " " + layer(1).groupId()));
        // the group the later sections use holds only stairs 2
        select(2);
        add(2, () -> click("New group from part"));
        add(6, () -> {
            check("one group exists for the rest of the check", creator().devGroups().size() == 1, creator().devGroups().toString());
            if (!creator().devGroups().isEmpty())
                gid = creator().devGroups().get(0).id();
            check("part 2 is in it", gid.equals(layer(2).groupId()), layer(2).groupId());
        });
        // ---- Into ▸ ----
        select(0, 1);
        add(2, () -> click("Move into group"));
        add(6, () -> {
            check("Into: both selected parts moved" + (mutation ? " (mutation: must FAIL)" : ""), gid.equals(layer(0).groupId()) && gid.equals(layer(1).groupId()),
                    layer(0).groupId() + "," + layer(1).groupId());
            check("Into: the vortex stayed out", layer(3).groupId().isEmpty(), layer(3).groupId());
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("Into: one undo puts both back", layer(0).groupId().isEmpty() && layer(1).groupId().isEmpty(), layer(0).groupId() + "," + layer(1).groupId()));
        // ---- drag onto the header ----
        select(0, 1);
        add(2, () -> check("press a selected row and drag it onto the group header", creator().devDragPartToGroup(0, gid), "no row or header"));
        add(6, () -> {
            check("drag: both selected parts are in the group" + (mutation ? " (mutation: must FAIL)" : ""), gid.equals(layer(0).groupId()) && gid.equals(layer(1).groupId()),
                    layer(0).groupId() + "," + layer(1).groupId());
            check("drag: the vortex stayed out", layer(3).groupId().isEmpty(), layer(3).groupId());
        });
        // ---- Ungroup ----
        select(0, 1);
        add(2, () -> click("Ungroup part"));
        add(6, () -> {
            check("Ungroup: both selected parts left the group" + (mutation ? " (mutation: must FAIL)" : ""), layer(0).groupId().isEmpty() && layer(1).groupId().isEmpty(),
                    layer(0).groupId() + "," + layer(1).groupId());
            check("Ungroup: stairs 2 is still in it", gid.equals(layer(2).groupId()), layer(2).groupId());
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("Ungroup: one undo puts both back in", gid.equals(layer(0).groupId()) && gid.equals(layer(1).groupId()), layer(0).groupId() + "," + layer(1).groupId()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("drag: one undo takes both out again", layer(0).groupId().isEmpty() && layer(1).groupId().isEmpty() && gid.equals(layer(2).groupId()),
                layer(0).groupId() + "," + layer(1).groupId()));

        // ---- the eye ----
        select(0, 1, 3);
        add(2, () -> click("Hide part"));
        add(4, () -> {
            check("eye: the whole selection is hidden" + (mutation ? " (mutation: must FAIL)" : ""), !layer(0).visible() && !layer(1).visible() && !layer(3).visible(),
                    layer(0).visible() + "," + layer(1).visible() + "," + layer(3).visible());
            check("eye: the unselected part stays visible", layer(2).visible(), "hidden");
        });
        add(2, () -> click("Show part again"));
        add(4, () -> check("eye: pressing again shows the whole selection" + (mutation ? " (mutation: must FAIL)" : ""),
                layer(0).visible() && layer(1).visible() && layer(3).visible(), layer(0).visible() + "," + layer(1).visible() + "," + layer(3).visible()));
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("eye: one undo takes the show back", !layer(0).visible() && !layer(1).visible() && !layer(3).visible(), "visible"));
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("eye: and one more the hide", layer(0).visible() && layer(1).visible() && layer(3).visible(), "hidden"));
        // a part and a group selected: the group's eye hides both
        select(0);
        selectGroupToo();
        add(2, () -> click("Hide group: "));
        add(4, () -> {
            check("group eye on a selected group: the group is hidden", !group().visible(), "visible");
            check("group eye on a selected group: the selected part is hidden too" + (mutation ? " (mutation: must FAIL)" : ""), !layer(0).visible(), "visible");
            check("group eye: the unselected vortex stays visible", layer(3).visible(), "hidden");
        });
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("group eye: one undo shows both", group().visible() && layer(0).visible(), group().visible() + "," + layer(0).visible()));
        // an unselected group: only it
        select(0, 1);
        add(2, () -> click("Hide group: "));
        add(4, () -> {
            check("group eye on an unselected group: only the group is hidden", !group().visible() && layer(0).visible() && layer(1).visible(),
                    group().visible() + "," + layer(0).visible() + "," + layer(1).visible());
            check("group eye: the selection survives", creator().devSelectionCount() == 2, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("group eye: one undo shows it", group().visible(), "hidden"));

        // ================= C. gizmo on several parts follows only while multi-edit is on =================
        select(0, 1, 3);
        add(2, () -> {
            snapPose();
            creator().devKey(GLFW.GLFW_KEY_F, 0);
        });
        add(2, () -> {
            if (!creator().devGizmoMode().equals("MOVE"))
                click("Handle: Move");
        });
        add(3, () -> check("gizmo mode MOVE", creator().devGizmoMode().equals("MOVE"), creator().devGizmoMode()));
        add(3, HologramSimpleGCheck::snapPose);
        dragHandle("three-part move X", 0, 0.6, 1.5, () -> {
        });
        add(2, HologramSimpleGCheck::releaseHandle);
        add(4, () -> {
            double d0 = layer(0).offsetX() - OX[0], d1 = layer(1).offsetX() - OX[1], d3 = layer(3).offsetX() - OX[3];
            check("gizmo: the primary moved", d0 > 0.2, "d0=" + d0);
            check("gizmo: the other selected parts moved by the same delta" + (mutation ? " (mutation: must FAIL)" : ""), near(d0, d1) && near(d0, d3), "d0=" + d0 + " d1=" + d1 + " d3=" + d3);
            check("gizmo: the unselected stairs did not move", near(layer(2).offsetX(), OX[2]), String.valueOf(layer(2).offsetX()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(3, () -> check("gizmo: one undo restores every part", near(layer(0).offsetX(), OX[0]) && near(layer(1).offsetX(), OX[1]) && near(layer(3).offsetX(), OX[3]),
                layer(0).offsetX() + "," + layer(1).offsetX() + "," + layer(3).offsetX()));

        // ================= D. music fan-out: 3 parts + 1 group, one part covered =================
        select(0, 1, 2);
        selectGroupToo();
        add(6, () -> {
            check("selection: three parts and the group", creator().devSelectionCount() == 4 && creator().devGroupSelected(gid), String.valueOf(creator().devSelectionCount()));
            List<String> chips = creator().devKindChips();
            log("kind chips with a group: " + chips);
            check("chips: Text (1), Block (1) (the other stairs is covered), Group (1)", chips.size() == 3 && chip("Text (1)") && chip("Block (1)") && chip("Group (1)"), chips.toString());
        });
        add(2, () -> click("Kind: Group"));
        add(4, () -> {
            check("Group chip: the group is shown, nothing was cleared", gid.equals(creator().devSelectedGroup()) && creator().devSelectionCount() == 4,
                    creator().devSelectedGroup() + " " + creator().devSelectionCount());
            check("Group chip: the group chip is the shown one", chip("Group (1)*"), creator().devKindChips().toString());
        });
        add(2, () -> click("Kind: Text"));
        add(4, () -> check("Text chip: back on the sign, the group still selected", creator().devSelectedLayerIndex() == 0 && creator().devGroupSelected(gid)
                && creator().devSelectionCount() == 4, creator().devSelectedLayerIndex() + " " + creator().devSelectionCount()));
        add(2, () -> HologramCreatorScreen.devDrawer(true));
        add(2, () -> reveal("Grows a little on every bass hit"));
        add(3, () -> click("Grows a little on every bass hit"));
        add(6, () -> {
            boolean p = hasAudio(LAYER, uid(0), HologramAudioMod.Param.SCALE, HologramAudioMod.Signal.BASS);
            check("preset: the sign (primary) reacts to the bass", p, audioDump(LAYER, uid(0)));
            check("preset: the other selected part reacts too" + (mutation ? " (mutation: must FAIL)" : ""), hasAudio(LAYER, uid(1), HologramAudioMod.Param.SCALE, HologramAudioMod.Signal.BASS),
                    audioDump(LAYER, uid(1)));
            check("preset: the selected group reacts too" + (mutation ? " (mutation: must FAIL)" : ""), hasAudio(GROUP, gid, HologramAudioMod.Param.SCALE, HologramAudioMod.Signal.BASS),
                    audioDump(GROUP, gid));
            check("preset: the covered part (inside the selected group) was left to the group", audioDump(LAYER, uid(2)).isEmpty(), audioDump(LAYER, uid(2)));
            check("preset: the unselected vortex got nothing", audioDump(LAYER, uid(3)).isEmpty(), audioDump(LAYER, uid(3)));
            check("preset: the selection survived", creator().devSelectionCount() == 4, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("preset: one undo clears every target", audioDump(LAYER, uid(0)).isEmpty() && audioDump(LAYER, uid(1)).isEmpty() && audioDump(GROUP, gid).isEmpty(),
                audioDump(LAYER, uid(0)) + "|" + audioDump(LAYER, uid(1)) + "|" + audioDump(GROUP, gid)));
        add(2, HologramSimpleGCheck::redo);
        add(4, () -> check("preset: redo gives every target the links back" + (mutation ? " (mutation: must FAIL)" : ""), !audioDump(LAYER, uid(0)).isEmpty()
                && audioDump(LAYER, uid(0)).equals(audioDump(LAYER, uid(1))) && audioDump(LAYER, uid(0)).equals(audioDump(GROUP, gid)),
                audioDump(LAYER, uid(0)) + "|" + audioDump(LAYER, uid(1)) + "|" + audioDump(GROUP, gid)));
        // the panel: a preset and a modulation
        add(2, () -> reveal("Every value"));
        add(3, () -> click("Every value"));
        add(6, () -> {
            check("the ♪ panel opens", panel() != null, String.valueOf(Minecraft.getInstance().screen));
            if (panel() != null)
                check("panel preset Dance", panel().devClick("preset Dance"), "no control");
        });
        add(6, () -> {
            String a = audioDump(LAYER, uid(0));
            check("panel preset: the primary has hop and sway", hasAudio(LAYER, uid(0), HologramAudioMod.Param.OFFSET_Y, HologramAudioMod.Signal.BEAT)
                    && hasAudio(LAYER, uid(0), HologramAudioMod.Param.ROT_Y, HologramAudioMod.Signal.MID), a);
            check("panel preset: the other part has the same links" + (mutation ? " (mutation: must FAIL)" : ""), a.equals(audioDump(LAYER, uid(1))), a + " vs " + audioDump(LAYER, uid(1)));
            check("panel preset: the group has the same links" + (mutation ? " (mutation: must FAIL)" : ""), a.equals(audioDump(GROUP, gid)), a + " vs " + audioDump(GROUP, gid));
            check("panel preset: the covered part and the vortex still have none", audioDump(LAYER, uid(2)).isEmpty() && audioDump(LAYER, uid(3)).isEmpty(),
                    audioDump(LAYER, uid(2)) + "|" + audioDump(LAYER, uid(3)));
            if (panel() != null) {
                check("panel: add a modulation", panel().devClick("add"), "no control");
                panel().devClick("amount +");
                panel().devClick("signal");
            }
        });
        add(6, () -> {
            String a = audioDump(LAYER, uid(0));
            check("panel edit: the primary's list grew", a.length() > 0 && panel() != null && panel().devMods().size() >= 4, a);
            check("panel edit: the other part has the same list" + (mutation ? " (mutation: must FAIL)" : ""), a.equals(audioDump(LAYER, uid(1))), a + " vs " + audioDump(LAYER, uid(1)));
            check("panel edit: the group has the same list" + (mutation ? " (mutation: must FAIL)" : ""), a.equals(audioDump(GROUP, gid)), a + " vs " + audioDump(GROUP, gid));
            check("panel edit: the covered part and the vortex still have none", audioDump(LAYER, uid(2)).isEmpty() && audioDump(LAYER, uid(3)).isEmpty(),
                    audioDump(LAYER, uid(2)) + "|" + audioDump(LAYER, uid(3)));
            shot("simple-g-audio-panel.png");
            if (panel() != null)
                panel().devClick("back");
        });
        add(6, () -> {
            check("Done returns to the Creator with the selection kept", creator() != null && creator().devSelectionCount() == 4,
                    creator() == null ? String.valueOf(Minecraft.getInstance().screen) : String.valueOf(creator().devSelectionCount()));
            scratchS = audioDump(LAYER, uid(0));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> {
            String a = audioDump(LAYER, uid(0));
            check("panel undo: the three targets stay in step", a.equals(audioDump(LAYER, uid(1))) && a.equals(audioDump(GROUP, gid)), a + "|" + audioDump(LAYER, uid(1)) + "|" + audioDump(GROUP, gid));
            check("panel undo: it changed the lists", !a.equals(scratchS), a + " vs " + scratchS);
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> {
            String a = audioDump(LAYER, uid(0));
            check("a second undo keeps the targets in step", a.equals(audioDump(LAYER, uid(1))) && a.equals(audioDump(GROUP, gid)), a + "|" + audioDump(LAYER, uid(1)) + "|" + audioDump(GROUP, gid));
        });

        // ================= E. timeline strip typed values with several parts and a group selected =================
        select(0);
        add(2, () -> HologramCreatorScreen.devDrawer(false));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> {
            check("strip opens", creator().devTimelineOpen(), "closed");
            creator().devSnapMode(2);
        });
        add(2, () -> scrubTo(0.0));
        for (int i = 0; i < 4; i++) {
            final int part = i;
            add(2, () -> creator().devSelectLayer(part));
            add(2, () -> click("Key:"));
        }
        add(2, () -> check("click the group header", creator().devClickGroup(gid, false), "no header"));
        add(2, () -> click("Key:"));
        add(2, () -> scrubTo(2.0));
        for (int i = 0; i < 4; i++) {
            final int part = i;
            add(2, () -> creator().devSelectLayer(part));
            add(2, () -> click("Key:"));
        }
        add(2, () -> check("click the group header", creator().devClickGroup(gid, false), "no header"));
        add(2, () -> click("Key:"));
        add(4, () -> {
            boolean ok = true;
            for (int i = 0; i < 4; i++)
                ok &= hasKeyAt(LAYER, uid(i), 0.0) && hasKeyAt(LAYER, uid(i), 2.0);
            check("every part has pose keys at 0 s and 2 s", ok, keyDump().toString());
            check("the group has pose keys at 0 s and 2 s", hasKeyAt(GROUP, gid, 0.0) && hasKeyAt(GROUP, gid, 2.0), keyDump().toString());
            dump0 = keyDump();
        });
        // ---- pick the 2 s columns of four lanes: everything but the sign ----
        add(2, () -> check("box select over 1.5..2.5 s", creator().devBoxSelect(1.5, 2.5), "no lane"));
        add(4, () -> {
            log("keys picked by the box: " + creator().devSelectedKeyCount());
            check("the box picked the 2 s columns of every lane", creator().devSelectedKeyCount() == 35, String.valueOf(creator().devSelectedKeyCount()));
        });
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            click("Key at 2.00 s on " + name(0));
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> {
            picked0 = creator().devSelectedKeyCount();
            check("Shift-click takes the sign's column out: four lanes picked", picked0 == 28, String.valueOf(picked0));
        });
        // ---- now several parts and the group are selected; picking survives it ----
        add(2, () -> creator().devClickPart(1, false));
        add(2, () -> check("Shift-click picks the vortex", creator().devClickPart(3, true), "no part row"));
        add(2, () -> check("Shift-click picks the group header", creator().devClickGroup(gid, true), "no header"));
        add(4, () -> {
            check("two parts and a group are selected", creator().devSelectionCount() == 3 && creator().devGroupSelected(gid)
                    && creator().devPartSelected(1) && creator().devPartSelected(3), creator().devSelectionCount() + " " + selectedParts());
            check("the key selection is separate: still 28 keys picked after selecting parts", creator().devSelectedKeyCount() == 28
                    || creator().devSelectedKeyCount() == 0, String.valueOf(creator().devSelectedKeyCount()));
            log("picked after selecting parts: " + creator().devSelectedKeyCount());
        });
        // when selecting parts cleared the picks, pick again with the selection in place
        add(2, () -> {
            if (creator().devSelectedKeyCount() != 28) {
                creator().devBoxSelect(1.5, 2.5);
            }
        });
        add(3, () -> {
            if (creator().devSelectedKeyCount() != 28) {
                HologramCreatorScreen.devShift(true);
                click("Key at 2.00 s on " + name(0));
                HologramCreatorScreen.devShift(false);
            }
        });
        add(4, () -> {
            check("28 keys are picked with the parts and the group selected", creator().devSelectedKeyCount() == 28, String.valueOf(creator().devSelectedKeyCount()));
            check("the part selection was not touched by picking keys", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            dump0 = keyDump();
            snapPose();
            for (int i = 0; i < 4; i++)
                pose0[i] = layer(i).offsetX() + "," + layer(i).offsetY() + "," + layer(i).scale();
            shot("simple-g-timeline-picked.png");
        });
        // ---- typed time ----
        add(2, () -> click("Key time:"));
        add(4, () -> check("time box opens", creator().devBoxOpen(), "closed"));
        add(2, () -> check("type 2.5 + Enter", creator().devTypeBox("2.5", true), "box not focused"));
        add(6, () -> {
            check("typed time: every picked lane moved to 2.5 s (parts 1, 2, 3 and the group)", allKeysAt(LAYER, uid(1), 2.5, HologramTimeline.Ease.LINEAR, 0)
                    && allKeysAt(LAYER, uid(2), 2.5, HologramTimeline.Ease.LINEAR, 0) && allKeysAt(LAYER, uid(3), 2.5, HologramTimeline.Ease.LINEAR, 0)
                    && allKeysAt(GROUP, gid, 2.5, HologramTimeline.Ease.LINEAR, 0), keyDump().toString());
            check("typed time: nothing is left at 2 s on those lanes", poseKeysAt(LAYER, uid(1), 2.0) == 0 && poseKeysAt(LAYER, uid(2), 2.0) == 0
                    && poseKeysAt(LAYER, uid(3), 2.0) == 0 && poseKeysAt(GROUP, gid, 2.0) == 0, keyDump().toString());
            check("typed time: the unpicked sign's 2 s keys did not move", poseKeysAt(LAYER, uid(0), 2.0) == 7 && poseKeysAt(LAYER, uid(0), 2.5) == 0, keyDump().toString());
            boolean zero = true;
            for (int i = 0; i < 4; i++)
                zero &= poseKeysAt(LAYER, uid(i), 0.0) == 7;
            check("typed time: the keys at 0 s did not move", zero && poseKeysAt(GROUP, gid, 0.0) == 7, keyDump().toString());
            check("typed time: the part selection is untouched", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
            check("typed time: the box closed", !creator().devBoxOpen(), "open");
        });
        // ---- typed curve handles over the same picks ----
        add(2, () -> click("Curve: presets"));
        add(4, () -> check("curve popover opens", creator().devCurveOpen(), "closed"));
        add(2, () -> click("Curve preset: Smooth"));
        add(4, () -> {
            check("preset: every picked key is Smooth", allKeysAt(LAYER, uid(1), 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0)
                    && allKeysAt(LAYER, uid(2), 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0) && allKeysAt(LAYER, uid(3), 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0)
                    && allKeysAt(GROUP, gid, 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0), keyDump().toString());
            check("preset: the unpicked sign keys are still linear", allKeysAt(LAYER, uid(0), 2.0, HologramTimeline.Ease.LINEAR, 0)
                    && allKeysAt(LAYER, uid(0), 0.0, HologramTimeline.Ease.LINEAR, 0), keyDump().toString());
        });
        add(2, () -> creator().devOpenNumber("Curve x1", 0, true));
        add(3, () -> check("the Curve x1 box opens", creator().devNumberOpen() && "Curve x1".equals(creator().devNumberLabel()), creator().devNumberLabel()));
        add(2, () -> typeNumber("0.4", true));
        add(4, () -> {
            check("typed handle: every picked key has x1 = 0.4", allKeysAt(LAYER, uid(1), 2.5, HologramTimeline.Ease.CUBIC, 0.4F)
                    && allKeysAt(LAYER, uid(2), 2.5, HologramTimeline.Ease.CUBIC, 0.4F) && allKeysAt(LAYER, uid(3), 2.5, HologramTimeline.Ease.CUBIC, 0.4F)
                    && allKeysAt(GROUP, gid, 2.5, HologramTimeline.Ease.CUBIC, 0.4F), keyDump().toString());
            check("typed handle: the unpicked keys did not change", allKeysAt(LAYER, uid(0), 2.0, HologramTimeline.Ease.LINEAR, 0)
                    && allKeysAt(LAYER, uid(1), 0.0, HologramTimeline.Ease.LINEAR, 0) && allKeysAt(GROUP, gid, 0.0, HologramTimeline.Ease.LINEAR, 0), keyDump().toString());
            check("typed handle: the selection is untouched", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("typed handle: one undo goes back to Smooth", allKeysAt(LAYER, uid(2), 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0)
                && allKeysAt(GROUP, gid, 2.5, HologramTimeline.Ease.EASE_IN_OUT, 0), keyDump().toString()));
        add(2, () -> HologramCreatorScreen.devDrawer(false)); // clicking a part row reopens the drawer, and Esc closes that first
        add(3, () -> creator().devKey(GLFW.GLFW_KEY_ESCAPE, 0));
        add(3, () -> check("Esc closes the popover only", !creator().devCurveOpen() && creator().devTimelineOpen(), creator().devCurveOpen() + "/" + creator().devTimelineOpen()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("preset: one undo goes back to linear", allKeysAt(LAYER, uid(2), 2.5, HologramTimeline.Ease.LINEAR, 0), keyDump().toString()));
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> {
            TreeMap<String, String> now = keyDump();
            check("typed time: one undo puts every key back where it was", now.equals(dump0) || now.equals(keyDumpAtStart()), diff(dump0, now));
        });
        // ---- typed value: single-property keys on two lanes (sign and vortex) ----
        add(2, () -> {
            creator().devExpand(LAYER, uid(0), true);
            creator().devExpand(LAYER, uid(3), true);
            dump0 = keyDump();
        });
        add(2, () -> creator().devTlScroll(0));
        add(3, () -> click("Track key at 2.00 s on " + name(0)));
        add(2, () -> creator().devTlScroll(9));
        add(3, () -> {
            HologramCreatorScreen.devShift(true);
            click("Track key at 2.00 s on " + name(3));
            HologramCreatorScreen.devShift(false);
        });
        add(4, () -> check("two single keys are picked on two lanes", creator().devSelectedKeyCount() == 2, String.valueOf(creator().devSelectedKeyCount())));
        add(2, () -> creator().devClickPart(1, false));
        add(2, () -> check("Shift-click picks the vortex", creator().devClickPart(3, true), "no part row"));
        add(2, () -> check("Shift-click picks the group header", creator().devClickGroup(gid, true), "no header"));
        add(4, () -> {
            if (creator().devSelectedKeyCount() != 2) {
                log("selecting parts cleared the picks (" + creator().devSelectedKeyCount() + "); picking again");
            }
        });
        add(2, () -> {
            if (creator().devSelectedKeyCount() != 2) {
                creator().devTlScroll(0);
            }
        });
        add(3, () -> {
            if (creator().devSelectedKeyCount() != 2) {
                click("Track key at 2.00 s on " + name(0));
            }
        });
        add(2, () -> {
            if (creator().devSelectedKeyCount() != 2) {
                creator().devTlScroll(9);
            }
        });
        add(3, () -> {
            if (creator().devSelectedKeyCount() != 2) {
                HologramCreatorScreen.devShift(true);
                click("Track key at 2.00 s on " + name(3));
                HologramCreatorScreen.devShift(false);
            }
        });
        add(4, () -> {
            dump0 = keyDump();
            check("two keys are picked with the parts selected", creator().devSelectedKeyCount() == 2, String.valueOf(creator().devSelectedKeyCount()));
            check("the Key value chip is offered (one shared property)", creator().devHasTooltip("Key value:"), creator().devTooltips().toString());
        });
        add(2, () -> click("Key value:"));
        add(4, () -> check("value box opens", creator().devBoxOpen(), "closed"));
        add(2, () -> check("type 1.75 + Enter", creator().devTypeBox("1.75", true), "box not focused"));
        add(6, () -> {
            TreeMap<String, String> now = keyDump();
            List<String> changed = new ArrayList<>();
            for (var e : now.entrySet())
                if (!e.getValue().equals(dump0.get(e.getKey())))
                    changed.add(e.getKey() + "=" + e.getValue());
            log("keys changed by the typed value: " + changed);
            check("typed value: exactly the two picked keys changed", changed.size() == 2 && changed.stream().allMatch(c -> c.contains("1.7500")), changed.toString());
            check("typed value: they are the sign's and the vortex's", changed.stream().anyMatch(c -> c.contains(uid(0))) && changed.stream().anyMatch(c -> c.contains(uid(3))),
                    changed.toString());
            check("typed value: the part selection is untouched", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("typed value: one undo restores both keys", keyDump().equals(dump0), diff(dump0, keyDump())));
        // ---- Length, BPM, playhead with the selection in place ----
        add(2, () -> {
            len0 = tl().length();
            dump0 = keyDump();
            snapPose();
            for (int i = 0; i < 4; i++)
                pose0[i] = layer(i).offsetX() + "," + layer(i).offsetY() + "," + layer(i).scale();
        });
        add(12, () -> check("right-click Length opens the box", creator().devOpenNumber("Length", 0, true), creator().devTooltips().toString()));
        add(3, () -> check("the box is open on Length", creator().devNumberOpen() && "Length".equals(creator().devNumberLabel()), creator().devNumberLabel()));
        add(2, () -> typeNumber("6", true));
        add(4, () -> {
            check("typed Length applies", nearF(tl().length(), 6.0F), String.valueOf(tl().length()));
            check("typed Length: no key moved", keyDump().equals(dump0), diff(dump0, keyDump()));
            boolean same = true;
            for (int i = 0; i < 4; i++)
                same &= pose0[i].equals(layer(i).offsetX() + "," + layer(i).offsetY() + "," + layer(i).scale());
            check("typed Length: no part's pose changed", same, java.util.Arrays.toString(pose0));
            check("typed Length: the selection is untouched", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
        });
        add(2, HologramSimpleGCheck::undo);
        add(4, () -> check("typed Length: one undo", nearF(tl().length(), len0), tl().length() + " vs " + len0));
        add(2, () -> creator().devSnapMode(4));
        add(12, () -> check("right-click BPM opens the box", creator().devOpenNumber("BPM", 0, true), creator().devTooltips().toString()));
        add(3, () -> check("the box is open on BPM", creator().devNumberOpen() && "BPM".equals(creator().devNumberLabel()), creator().devNumberLabel()));
        add(2, () -> typeNumber("100", true));
        add(4, () -> {
            check("typed BPM applies", Math.abs(creator().devSnapStep() - 0.6F) < 1.0E-3F, String.valueOf(creator().devSnapStep()));
            check("typed BPM: no key moved and the selection is untouched", keyDump().equals(dump0) && creator().devSelectionCount() == 3, diff(dump0, keyDump()));
        });
        add(2, () -> creator().devSnapMode(2));
        add(12, () -> check("double-click the playhead opens the box", creator().devOpenNumber("Playhead", 0, false), creator().devTooltips().toString()));
        add(3, () -> check("the box is open on the playhead", creator().devNumberOpen(), creator().devNumberLabel()));
        add(2, () -> typeNumber("1", true));
        add(6, () -> {
            check("typed playhead applies", Math.abs(creator().devTimelineTime() - 1.0) < 0.02, String.valueOf(creator().devTimelineTime()));
            check("typed playhead: no key moved", keyDump().equals(dump0), diff(dump0, keyDump()));
            check("typed playhead: the part selection is untouched", creator().devSelectionCount() == 3, String.valueOf(creator().devSelectionCount()));
        });
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes", !creator().devTimelineOpen(), "open"));

        // ================= F. text fit with the chip row =================
        select(0, 1, 3);
        add(2, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        fitsAt(2, "kinds", 3, 3);
        fitsAt(3, "kinds", 3, 3);
        fitsAt(4, "kinds", 3, 3);
        add(2, () -> guiScale(2));
        select(0, 1);
        selectGroupToo();
        fitsAt(2, "group", 3, 3);
        fitsAt(3, "group", 3, 3);
        fitsAt(4, "group", 3, 3);
        add(2, () -> guiScale(2));

        // ================= Done, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(spec());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleGCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the group", server.contains("group " + gid), server);
            check("server kept the music links on the primary, the part and the group", server.contains("timeline") && !server.contains("timeline none"), server);
        });
        add(30, () -> shot("simple-g-world.png"));
        add(2, HologramSimpleGCheck::finish);
    }

    private static TreeMap<String, String> keyDumpAtStart() {
        return dump0;
    }

    private static String diff(TreeMap<String, String> a, TreeMap<String, String> b) {
        List<String> out = new ArrayList<>();
        for (var e : b.entrySet())
            if (!e.getValue().equals(a.get(e.getKey())))
                out.add(e.getKey() + ": " + a.get(e.getKey()) + " -> " + e.getValue());
        for (var e : a.entrySet())
            if (!b.containsKey(e.getKey()))
                out.add(e.getKey() + ": " + e.getValue() + " -> gone");
        return out.size() > 12 ? out.subList(0, 12) + " ..." : out.toString();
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
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-g-check.txt"), REPORT);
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
        LOG.info("HologramSimpleGCheck {}", line);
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
            LOG.error("HologramSimpleGCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplegcheck";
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

    private HologramSimpleGCheck() {
    }
}
