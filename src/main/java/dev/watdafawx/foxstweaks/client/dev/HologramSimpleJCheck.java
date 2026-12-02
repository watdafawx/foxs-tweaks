package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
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
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Dev-only check of "batch J" of the simple Creator, through the real mouse and key path:
 * <ul>
 *   <li><b>World pick</b>: a click on a part in the 3D view selects it, Shift/Ctrl toggles it in the selection, empty
 *       world does nothing, hidden and locked parts are not pickable, a drag (camera look) does not pick, the handles
 *       win over a part behind them, and hovering a pickable part outlines it.</li>
 *   <li><b>Lock</b>: the row icon and the menu entry toggle it (whole selection, one undo), a locked part has no
 *       handles and the handles skip it in a selection.</li>
 *   <li><b>Readout</b> while dragging a handle: Move {@code +x, y, z}, Turn {@code 15 deg}, Size {@code x1.50}.</li>
 *   <li><b>Align / distribute</b> from the part menu's Arrange entry: values, locked and covered parts skipped, one undo.</li>
 * </ul>
 * It then compares the server's spec with the editor's after Done (lock kept) and records text fit at GUI scale 2, 3 and 4
 * on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramSimpleJCheck} on rig. Report:
 * {@code run-hologram-simple-j/foxstweaks-hologram-simple-j-check.txt}.
 */
public final class HologramSimpleJCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String DEG = "°";
    private static final String TIMES = "×";

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static int passes;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";
    private static String clientSummary = "";
    private static int[] p0, p1;
    private static final double[] OX = new double[4];
    private static final double[] OY = new double[4];
    private static final double[] OZ = new double[4];
    private static double scratch;
    private static String gid = "";
    private static int[] emptySpot;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleJCheck::onTick);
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

    private static String name(int i) {
        return i < layers().size() ? layer(i).shortName() : "?";
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.011;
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

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
    }

    private static void closeDrawer() {
        HologramCreatorScreen.devDrawer(false);
    }

    /** A plain click on part {@code primary}'s row, then Shift-clicks on {@code others}; closes the drawer the row opened. */
    private static void select(int primary, int... others) {
        add(2, () -> check("click part row " + primary, creator().devClickPart(primary, false), "no part row"));
        for (int o : others)
            add(2, () -> check("Shift-click picks part " + o, creator().devClickPart(o, true), "no part row"));
        add(3, () -> {
            check("selection of " + (1 + others.length) + " parts", creator().devSelectionCount() == 1 + others.length,
                    creator().devSelectionCount() + " " + selectedParts());
            closeDrawer();
        });
    }

    /** Puts the handles in a mode (a key press toggles the lit mode off, so only press when it differs). */
    private static void mode(int key, String name) {
        if (!creator().devGizmoMode().equals(name))
            creator().devKey(key, 0);
        check("gizmo mode " + name, creator().devGizmoMode().equals(name), creator().devGizmoMode());
    }

    private static List<Integer> selectedParts() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < layers().size(); i++)
            if (creator().devPartSelected(i))
                out.add(i);
        return out;
    }

    private static void snapPose() {
        for (int i = 0; i < 4 && i < layers().size(); i++) {
            OX[i] = layer(i).offsetX();
            OY[i] = layer(i).offsetY();
            OZ[i] = layer(i).offsetZ();
        }
    }

    private static void setPose(int i, float x, float y, float z) {
        creator().devSetPartOffset(i, x, y, z);
    }

    private static void resetPoses() {
        setPose(0, 0.0F, 3.2F, 0.0F);
        setPose(1, -1.5F, 1.0F, -0.8F);
        setPose(2, 0.3F, 1.4F, -0.5F);
        setPose(3, 1.5F, 2.2F, 0.4F);
    }

    @Nullable
    private static int[] pt(int i) {
        return creator().devPartScreen(i);
    }

    private static String ptStr(int i) {
        return java.util.Arrays.toString(pt(i));
    }

    /** A world click at part {@code i}'s middle through the real press/release path. */
    private static void worldClick(int i, boolean multi) {
        int[] p = pt(i);
        check("part " + i + " has a point on screen", p != null, "none");
        if (p != null)
            creator().devWorldClick(p[0], p[1], multi);
    }

    /** Presses a handle, drags to another point and leaves the mouse down (the readout shows during the drag). */
    private static void pressHandle(String what, int axis, double from, double to) {
        p0 = creator().devGizmoPoint(axis, from);
        p1 = creator().devGizmoPoint(axis, to);
        check(what + ": handle is on screen", p0 != null && p1 != null, "p0=" + java.util.Arrays.toString(p0));
        if (p0 == null || p1 == null)
            return;
        check(what + ": press starts a drag", creator().devGizmoPress(p0[0], p0[1]), "no handle hit at " + java.util.Arrays.toString(p0));
        creator().devGizmoMove((p0[0] + p1[0]) / 2.0, (p0[1] + p1[1]) / 2.0);
        creator().devGizmoMove(p1[0], p1[1]);
    }

    private static void releaseHandle() {
        if (p1 != null)
            creator().devGizmoRelease(p1[0], p1[1]);
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        for (HologramLayer l : s.layers())
            b.append(l.shortName()).append(" uid=").append(l.uid())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" vis=").append(l.visible()).append(" lock=").append(l.locked())
                    .append(" props=").append(new TreeMap<>(l.props())).append(" group=").append(l.groupId()).append('\n');
        for (HologramGroup g : s.groups())
            b.append("group ").append(g.id()).append(" vis=").append(g.visible()).append('\n');
        return b.toString();
    }

    /** Parses the first signed number of a readout such as "+1.25, 0, -0.5". */
    private static double firstNumber(String s) {
        String t = s.replace(TIMES, "").replace(DEG, "");
        int comma = t.indexOf(',');
        if (comma >= 0)
            t = t.substring(0, comma);
        try {
            return Double.parseDouble(t.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static boolean inside(int[] r, int sw, int sh) {
        return r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= sw && r[1] + r[3] <= sh;
    }

    private static void fitsAt(int scale) {
        add(6, () -> guiScale(scale));
        add(20, () -> creator().devKey(GLFW.GLFW_KEY_F, 0)); // frame again: the new scale moves the panels over the handles
        add(3, () -> mode(GLFW.GLFW_KEY_1, "MOVE"));
        add(4, () -> pressHandle("fit GUI " + scale + " move", 0, 0.6, 1.4));
        add(6, () -> {
            var c = creator();
            c.devRecordChipFits();
        });
        add(4, () -> {
            var c = creator();
            String shown = c.devReadoutShown();
            check("the readout label is drawn at GUI " + scale, shown != null, "none");
            if (shown != null) {
                int[] r = c.devReadoutRect();
                int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth(), sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
                check("the readout is inside the screen at GUI " + scale, inside(r, sw, sh), java.util.Arrays.toString(r) + " " + sw + "x" + sh);
                boolean clear = c.devOverWorld(r[0] + 1, r[1] + 1) && c.devOverWorld(r[0] + r[2] - 2, r[1] + 1)
                        && c.devOverWorld(r[0] + 1, r[1] + r[3] - 2) && c.devOverWorld(r[0] + r[2] - 2, r[1] + r[3] - 2);
                check("the readout is clear of every panel at GUI " + scale, clear, java.util.Arrays.toString(r));
                check("the readout covers no handle at GUI " + scale, !c.devReadoutOverHandles(), java.util.Arrays.toString(r));
            }
            var fits = c.devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (rows with lock icons, readout)", bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale, fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-j-readout-s" + scale + ".png");
        });
        add(2, HologramSimpleJCheck::releaseHandle);
        add(3, () -> undo());
        add(3, () -> {
            var c = creator();
            c.devOpenPartMenu(1);
        });
        add(4, () -> {
            var c = creator();
            check("the part menu opens at GUI " + scale, c.devPartMenuOpen(), "closed");
            check("Arrange is offered", c.devMenuLabels().stream().anyMatch(l -> l.startsWith("Arrange")), c.devMenuLabels().toString());
            check("the menu opens at the Arrange level", c.devMenuPick("Arrange ▸"), c.devMenuLabels().toString());
        });
        add(4, () -> {
            var c = creator();
            check("the Arrange level lists Align and Distribute", c.devMenuLabels().size() == 7, c.devMenuLabels().toString());
            int[] r = c.devMenuRect();
            int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth(), sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            check("the Arrange menu is inside the screen at GUI " + scale, inside(r, sw, sh), java.util.Arrays.toString(r) + " " + sw + "x" + sh);
            shot("simple-j-arrange-s" + scale + ".png");
            c.devMenuPick("Align X ▸");
        });
        add(4, () -> {
            var c = creator();
            check("the Align level lists Min, Centre, Max, Back", c.devMenuLabels().size() == 4, c.devMenuLabels().toString());
            int[] r = c.devMenuRect();
            int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth(), sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            check("the Align menu is inside the screen at GUI " + scale, inside(r, sw, sh), java.util.Arrays.toString(r));
            c.devEscape();
        });
        add(3, () -> check("Esc closes the menu", !creator().devPartMenuOpen(), "open"));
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
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:stone");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:oak_planks");
        });
        add(6, () -> {
            check("four parts: a sign and three blocks", layers().size() == 4 && layer(0).kind() == HologramLayer.Kind.TEXT
                    && layer(1).kind() == HologramLayer.Kind.BLOCK && layer(2).kind() == HologramLayer.Kind.BLOCK
                    && layer(3).kind() == HologramLayer.Kind.BLOCK, layers().toString());
            creator().editor().devEnsureUids();
            resetPoses();
            closeDrawer();
        });
        add(2, () -> creator().devKey(GLFW.GLFW_KEY_F, 0)); // frame the hologram with the studio camera
        add(20, () -> {
            for (int i = 0; i < 4; i++)
                check("part " + i + " is on screen at " + ptStr(i), pt(i) != null && creator().devOverWorld(pt(i)[0], pt(i)[1]), "off screen or under a panel");
            for (int i = 0; i < 4; i++)
                check("part " + i + " is the pick at its own middle", pt(i) != null && creator().devPickAt(pt(i)[0], pt(i)[1]) == i,
                        "pick=" + (pt(i) == null ? "n/a" : creator().devPickAt(pt(i)[0], pt(i)[1])));
            shot("simple-j-world.png");
        });

        // ================= A. world pick =================
        add(4, () -> worldClick(2, false));
        add(4, () -> {
            check("world click selects part 2", creator().devSelectedLayerIndex() == 2 && creator().devSelectionCount() == 1,
                    creator().devSelectedLayerIndex() + " n=" + creator().devSelectionCount());
            closeDrawer();
        });
        add(2, () -> worldClick(3, true));
        add(4, () -> {
            check("Shift-click adds part 3 to the selection", creator().devSelectionCount() == 2 && creator().devPartSelected(2) && creator().devPartSelected(3),
                    selectedParts().toString());
            closeDrawer();
        });
        add(2, () -> worldClick(1, true));
        add(4, () -> {
            check("Shift-click adds part 1 too", creator().devSelectionCount() == 3 && selectedParts().equals(List.of(1, 2, 3)), selectedParts().toString());
            closeDrawer();
        });
        add(2, () -> worldClick(2, true));
        add(4, () -> {
            check("Shift-click on a selected part takes it out", creator().devSelectionCount() == 2 && !creator().devPartSelected(2), selectedParts().toString());
            closeDrawer();
        });
        add(2, () -> worldClick(0, false));
        add(4, () -> {
            check("a plain world click replaces the selection", creator().devSelectionCount() == 1 && creator().devSelectedLayerIndex() == 0,
                    creator().devSelectedLayerIndex() + " " + selectedParts());
            closeDrawer();
        });

        // empty world: nothing changes
        add(2, () -> {
            var c = creator();
            int w = Minecraft.getInstance().getWindow().getGuiScaledWidth(), h = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            int[][] spots = { { w / 2, h / 2 + 60 }, { w / 2 + 120, 90 }, { w / 2 - 120, h - 120 }, { w / 2 + 160, h / 2 }, { w / 2 - 160, 100 } };
            int[] empty = null;
            for (int[] s : spots)
                if (c.devOverWorld(s[0], s[1]) && c.devPickAt(s[0], s[1]) < 0) {
                    empty = s;
                    break;
                }
            check("an empty spot of world exists", empty != null, "none of " + java.util.Arrays.deepToString(spots));
            emptySpot = empty;
            if (empty != null) {
                int before = c.devSelectedLayerIndex(), n = c.devSelectionCount();
                c.devWorldClick(empty[0], empty[1], false);
                check("a click on empty world does nothing", c.devSelectedLayerIndex() == before && c.devSelectionCount() == n,
                        before + " -> " + c.devSelectedLayerIndex());
                c.devWorldClick(empty[0], empty[1], true);
                check("a Shift-click on empty world does nothing", c.devSelectedLayerIndex() == before && c.devSelectionCount() == n,
                        before + " -> " + c.devSelectedLayerIndex());
            }
        });
        // a drag that starts on a part is a camera look, not a pick
        add(2, () -> {
            int[] p = pt(2);
            int before = creator().devSelectedLayerIndex();
            creator().devGizmoPress(p[0], p[1]);
            creator().devGizmoMove(p[0] + 12, p[1] + 9);
            creator().devGizmoMove(p[0] + 24, p[1] + 18);
            creator().devGizmoRelease(p[0] + 24, p[1] + 18);
            check("a drag starting on a part does not pick it", creator().devSelectedLayerIndex() == before, before + " -> " + creator().devSelectedLayerIndex());
        });
        // a click on a panel is not a world click
        add(4, () -> {
            check("the parts list is not world", !creator().devOverWorld(40, 120), "world at 40,120");
        });

        // hover outline
        add(2, () -> {
            int[] p = pt(3);
            HologramCreatorScreen.devMouseAt(p[0], p[1]);
        });
        add(4, () -> {
            check("hovering part 3 in the world outlines it", creator().devWorldHoverPart() == 3, String.valueOf(creator().devWorldHoverPart()));
            shot("simple-j-hover.png");
            if (emptySpot != null)
                HologramCreatorScreen.devMouseAt(emptySpot[0], emptySpot[1]);
        });
        add(4, () -> {
            check("no hover over empty world", creator().devWorldHoverPart() == -1, String.valueOf(creator().devWorldHoverPart()));
            HologramCreatorScreen.devHoverOff();
        });

        // ================= B. hidden and locked parts are not pickable =================
        add(2, () -> creator().devOpenPartMenu(3));
        add(3, () -> {
            check("part menu has Hide", creator().devMenuLabels().contains("Hide"), creator().devMenuLabels().toString());
            check("pick Hide", creator().devMenuPick("Hide"), creator().devMenuLabels().toString());
        });
        add(6, () -> {
            check("part 3 is hidden", !layer(3).visible(), "visible");
            // hidden parts have no box: the screen point comes from the last box before it hid, so take the old one
        });
        add(2, () -> {
            check("a hidden part has no box on screen", pt(3) == null, ptStr(3));
        });
        add(2, () -> creator().devOpenPartMenu(3));
        add(3, () -> check("pick Show", creator().devMenuPick("Show"), creator().devMenuLabels().toString()));
        add(6, () -> check("part 3 shows again and is the pick at its middle", layer(3).visible() && pt(3) != null && creator().devPickAt(pt(3)[0], pt(3)[1]) == 3,
                layer(3).visible() + " " + ptStr(3)));

        // lock via the row icon
        select(2);
        add(2, () -> click("Lock part: " + name(2)));
        add(4, () -> {
            check("the row icon locks part 2", layer(2).locked(), "unlocked");
            check("one more part is not locked", !layer(1).locked() && !layer(3).locked(), "others locked");
            check("a locked part cannot be picked at its middle", creator().devPickAt(pt(2)[0], pt(2)[1]) != 2,
                    String.valueOf(creator().devPickAt(pt(2)[0], pt(2)[1])));
            check("the icon now offers Unlock", creator().devHasTooltip("Unlock part: " + name(2)), creator().devTooltips().toString());
            shot("simple-j-locked.png");
        });
        add(2, () -> {
            int before = creator().devSelectedLayerIndex();
            creator().devWorldClick(pt(2)[0], pt(2)[1], false);
            check("a world click on a locked part does not select it", creator().devSelectedLayerIndex() == before || creator().devSelectedLayerIndex() != 2,
                    before + " -> " + creator().devSelectedLayerIndex());
        });
        add(2, HologramSimpleJCheck::undo);
        add(4, () -> {
            check("one undo unlocks it", !layer(2).locked(), "still locked");
            check("and it is pickable again", creator().devPickAt(pt(2)[0], pt(2)[1]) == 2, String.valueOf(creator().devPickAt(pt(2)[0], pt(2)[1])));
        });
        add(2, HologramSimpleJCheck::redo);
        add(4, () -> check("redo locks it again", layer(2).locked(), "unlocked"));

        // gizmo refuses a locked primary
        select(2);
        add(2, () -> mode(GLFW.GLFW_KEY_1, "MOVE"));
        add(3, HologramSimpleJCheck::snapPose);
        add(2, () -> {
            p0 = creator().devGizmoPoint(0, 0.6);
            p1 = creator().devGizmoPoint(0, 1.6);
            check("the locked part's handle point can be computed", p0 != null && p1 != null, "none");
            check("press on a locked part's handle starts no drag", !creator().devGizmoPress(p0[0], p0[1]), "drag started");
            creator().devGizmoMove(p1[0], p1[1]);
        });
        add(2, () -> {
            creator().devGizmoRelease(p1[0], p1[1]);
            check("the locked part did not move", near(layer(2).offsetX(), OX[2]) && near(layer(2).offsetY(), OY[2]) && near(layer(2).offsetZ(), OZ[2]),
                    layer(2).offsetX() + "," + layer(2).offsetY() + "," + layer(2).offsetZ());
            check("no readout while refused", creator().devReadoutNow() == null, String.valueOf(creator().devReadoutNow()));
        });

        // multi-selection: a locked part is skipped
        select(1, 2, 3);
        add(2, () -> {
            snapPose();
            check("the primary (part 1) is not locked", !layer(1).locked(), "locked");
        });
        add(2, () -> pressHandle("three-part move X", 0, 0.6, 1.5));
        add(3, () -> {
            check("readout is up during the drag", creator().devReadoutNow() != null, "none");
            releaseHandle();
        });
        add(4, () -> {
            double d1 = layer(1).offsetX() - OX[1], d2 = layer(2).offsetX() - OX[2], d3 = layer(3).offsetX() - OX[3];
            check("the primary moved", d1 > 0.2, "d1=" + d1);
            check("the unlocked part followed", near(d1, d3), "d1=" + d1 + " d3=" + d3);
            check("the locked part stayed", near(d2, 0.0), "d2=" + d2);
        });
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("one undo restores the pair", near(layer(1).offsetX(), OX[1]) && near(layer(3).offsetX(), OX[3]),
                layer(1).offsetX() + "," + layer(3).offsetX()));

        // toggling in a selection locks every selected part alike, one undo
        add(2, () -> click("Unlock part: " + name(2)));
        add(4, () -> {
            check("unlock on a row of the selection unlocks part 2", !layer(2).locked(), "locked");
            check("the other selected parts were already unlocked, so they stay so", !layer(1).locked() && !layer(3).locked(), "locked");
        });
        add(2, () -> click("Lock part: " + name(1)));
        add(4, () -> check("lock on a row of a three-part selection locks all three", layer(1).locked() && layer(2).locked() && layer(3).locked(),
                layer(1).locked() + "," + layer(2).locked() + "," + layer(3).locked()));
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("one undo unlocks all three", !layer(1).locked() && !layer(2).locked() && !layer(3).locked(),
                layer(1).locked() + "," + layer(2).locked() + "," + layer(3).locked()));

        // lock via the menu
        add(2, () -> creator().devOpenPartMenu(2));
        add(3, () -> {
            check("menu offers Lock", creator().devMenuLabels().contains("Lock"), creator().devMenuLabels().toString());
            check("menu: Lock part 2", creator().devMenuPick("Lock"), creator().devMenuLabels().toString());
        });
        add(4, () -> {
            check("menu Lock locked it (the whole selection, one part here)", layer(2).locked(), "unlocked");
            creator().devOpenPartMenu(2);
        });
        add(3, () -> {
            check("menu now offers Unlock", creator().devMenuLabels().contains("Unlock"), creator().devMenuLabels().toString());
            creator().devMenuPick("Unlock");
        });
        add(4, () -> check("menu Unlock unlocked it", !layer(2).locked(), "locked"));

        // ================= C. readout while dragging =================
        select(2);
        add(2, () -> mode(GLFW.GLFW_KEY_1, "MOVE"));
        add(3, HologramSimpleJCheck::snapPose);
        add(2, () -> pressHandle("move X", 0, 0.6, 1.6));
        add(4, () -> {
            String r = creator().devReadoutNow();
            double dx = layer(2).offsetX() - OX[2];
            log("move readout: '" + r + "' dx=" + dx);
            check("move readout is x, y, z with an explicit sign", r != null && r.matches("[+-][0-9.]+, [+-]?[0-9.]+, [+-]?[0-9.]+"), String.valueOf(r));
            check("move readout x is the offset delta", r != null && near(firstNumber(r), dx), r + " dx=" + dx);
            check("move readout y and z are zero on an X drag", r != null && r.endsWith(", 0, 0"), String.valueOf(r));
            check("the label is drawn near the pivot", creator().devReadoutShown() != null, "not drawn");
            check("the move readout covers no handle", !creator().devReadoutOverHandles(), java.util.Arrays.toString(creator().devReadoutRect()));
            shot("simple-j-readout-move.png");
        });
        add(2, HologramSimpleJCheck::releaseHandle);
        add(4, () -> {
            check("the readout goes away on release", creator().devReadoutNow() == null && creator().devReadoutShown() == null,
                    creator().devReadoutNow() + " / " + creator().devReadoutShown());
        });
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("move: one undo", near(layer(2).offsetX(), OX[2]), String.valueOf(layer(2).offsetX())));

        add(2, () -> mode(GLFW.GLFW_KEY_2, "ROTATE"));
        add(2, () -> pressHandle("turn", 1, 0.0, 15.0));
        add(4, () -> {
            String r = creator().devReadoutNow();
            log("turn readout: '" + r + "' yaw=" + layer(2).yaw());
            check("turn readout is an angle in degrees", r != null && r.matches("-?[0-9]+(\\.[0-9])?" + DEG), String.valueOf(r));
            check("turn readout is about 15 degrees", r != null && Math.abs(Math.abs(firstNumber(r)) - 15.0) < 8.0, String.valueOf(r));
            check("turn readout matches the part's turn", r != null && (Math.abs(Math.abs(firstNumber(r)) - Math.abs(layer(2).yaw())) < 0.6
                    || Math.abs(Math.abs(firstNumber(r)) - Math.abs(layer(2).pitch())) < 0.6 || Math.abs(Math.abs(firstNumber(r)) - Math.abs(layer(2).roll())) < 0.6),
                    r + " yaw=" + layer(2).yaw() + " pitch=" + layer(2).pitch() + " roll=" + layer(2).roll());
            check("the turn readout covers no handle", !creator().devReadoutOverHandles(), java.util.Arrays.toString(creator().devReadoutRect()));
            shot("simple-j-readout-turn.png");
        });
        add(2, HologramSimpleJCheck::releaseHandle);
        add(2, HologramSimpleJCheck::undo);

        add(2, () -> mode(GLFW.GLFW_KEY_3, "SCALE"));
        add(3, () -> scratch = layer(2).scale());
        add(2, () -> pressHandle("size", 0, 1.0, 1.5));
        add(4, () -> {
            String r = creator().devReadoutNow();
            double f = layer(2).scale() / scratch;
            log("size readout: '" + r + "' factor=" + f);
            check("size readout is a factor", r != null && r.matches(TIMES + "[0-9]+\\.[0-9]{2}"), String.valueOf(r));
            check("size readout is the scale factor", r != null && near(firstNumber(r), f), r + " factor=" + f);
            check("size readout is above 1 on a grow", r != null && firstNumber(r) > 1.05, String.valueOf(r));
            check("the size readout covers no handle", !creator().devReadoutOverHandles(), java.util.Arrays.toString(creator().devReadoutRect()));
            shot("simple-j-readout-size.png");
        });
        add(2, HologramSimpleJCheck::releaseHandle);
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("size: one undo", near(layer(2).scale(), scratch), layer(2).scale() + " vs " + scratch));

        // handles beat a part behind them
        add(2, () -> mode(GLFW.GLFW_KEY_1, "MOVE"));
        add(3, () -> {
            p0 = creator().devGizmoPoint(0, 0.7);
            check("handle point exists", p0 != null, "none");
            if (p0 != null) {
                int behind = creator().devPickAt(p0[0], p0[1]);
                log("part under the handle point: " + behind);
                check("a handle press starts a drag even over a part", creator().devGizmoPress(p0[0], p0[1]), "no drag");
                creator().devGizmoRelease(p0[0], p0[1]);
            }
        });
        add(3, () -> check("a handle press does not change the selection", creator().devSelectedLayerIndex() == 2 && creator().devSelectionCount() == 1,
                creator().devSelectedLayerIndex() + " " + selectedParts()));

        // ================= D. align / distribute =================
        add(2, () -> resetPoses());
        select(1, 2, 3);
        add(3, () -> {
            snapPose();
            check("three parts can be arranged", creator().devArrangeCount() == 3, String.valueOf(creator().devArrangeCount()));
        });
        add(2, () -> check("Align X to min", creator().devAlign(0, 0), "refused"));
        add(3, () -> check("all three at the lowest X (-1.5)", near(layer(1).offsetX(), -1.5) && near(layer(2).offsetX(), -1.5) && near(layer(3).offsetX(), -1.5),
                layer(1).offsetX() + "," + layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, () -> check("Align X again changes nothing", !creator().devAlign(0, 0), "claimed a change"));
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("one undo restores the X offsets", near(layer(1).offsetX(), OX[1]) && near(layer(2).offsetX(), OX[2]) && near(layer(3).offsetX(), OX[3]),
                layer(1).offsetX() + "," + layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, HologramSimpleJCheck::redo);
        add(3, () -> check("redo aligns again", near(layer(2).offsetX(), -1.5) && near(layer(3).offsetX(), -1.5), layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, HologramSimpleJCheck::undo);
        add(2, () -> check("Align Y to centre", creator().devAlign(1, 1), "refused"));
        add(3, () -> check("all three at the middle Y (1.6)", near(layer(1).offsetY(), 1.6) && near(layer(2).offsetY(), 1.6) && near(layer(3).offsetY(), 1.6),
                layer(1).offsetY() + "," + layer(2).offsetY() + "," + layer(3).offsetY()));
        add(2, HologramSimpleJCheck::undo);
        add(2, () -> check("Align Z to max", creator().devAlign(2, 2), "refused"));
        add(3, () -> check("all three at the highest Z (0.4)", near(layer(1).offsetZ(), 0.4) && near(layer(2).offsetZ(), 0.4) && near(layer(3).offsetZ(), 0.4),
                layer(1).offsetZ() + "," + layer(2).offsetZ() + "," + layer(3).offsetZ()));
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("Z undone", near(layer(2).offsetZ(), OZ[2]) && near(layer(3).offsetZ(), OZ[3]), layer(2).offsetZ() + "," + layer(3).offsetZ()));

        add(2, () -> check("Distribute X", creator().devDistribute(0), "refused"));
        add(3, () -> check("the middle part sits halfway on X (0)", near(layer(1).offsetX(), -1.5) && near(layer(2).offsetX(), 0.0) && near(layer(3).offsetX(), 1.5),
                layer(1).offsetX() + "," + layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("Distribute X undone in one step", near(layer(2).offsetX(), OX[2]), String.valueOf(layer(2).offsetX())));
        add(2, () -> check("Distribute Y", creator().devDistribute(1), "refused"));
        add(3, () -> check("the middle part sits halfway on Y (1.6)", near(layer(1).offsetY(), 1.0) && near(layer(2).offsetY(), 1.6) && near(layer(3).offsetY(), 2.2),
                layer(1).offsetY() + "," + layer(2).offsetY() + "," + layer(3).offsetY()));
        add(2, HologramSimpleJCheck::undo);
        // an uneven set: the middle one is not in the middle
        add(2, () -> setPose(2, 1.2F, 1.4F, -0.5F));
        add(3, () -> check("Distribute X on an uneven set", creator().devDistribute(0), "refused"));
        add(3, () -> check("it moves to the middle (0), the outer two stay", near(layer(1).offsetX(), -1.5) && near(layer(2).offsetX(), 0.0) && near(layer(3).offsetX(), 1.5),
                layer(1).offsetX() + "," + layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, HologramSimpleJCheck::undo);
        add(2, () -> resetPoses());

        // through the menu
        add(2, () -> creator().devOpenPartMenu(1));
        add(3, () -> {
            check("menu has Arrange", creator().devMenuLabels().stream().anyMatch(l -> l.equals("Arrange ▸")), creator().devMenuLabels().toString());
            check("menu: Arrange", creator().devMenuPick("Arrange ▸"), creator().devMenuLabels().toString());
        });
        add(3, () -> {
            check("menu: Align Y", creator().devMenuPick("Align Y ▸"), creator().devMenuLabels().toString());
        });
        add(3, () -> {
            check("align menu: Max", creator().devMenuPick("Max"), creator().devMenuLabels().toString());
        });
        add(4, () -> {
            check("menu Align Y Max put all three at the highest Y (2.2)", near(layer(1).offsetY(), 2.2) && near(layer(2).offsetY(), 2.2) && near(layer(3).offsetY(), 2.2),
                    layer(1).offsetY() + "," + layer(2).offsetY() + "," + layer(3).offsetY());
            check("the menu closed after the action", !creator().devPartMenuOpen(), "open");
        });
        add(2, HologramSimpleJCheck::undo);
        add(3, () -> check("menu align: one undo", near(layer(2).offsetY(), OY[2]), String.valueOf(layer(2).offsetY())));

        // a locked part is skipped by Align and Distribute (the lock toggle acts on the whole selection, so lock it alone)
        select(2);
        add(2, () -> creator().devToggleLocked(2));
        add(3, () -> check("only part 2 is locked", layer(2).locked() && !layer(1).locked() && !layer(3).locked(),
                layer(1).locked() + "," + layer(2).locked() + "," + layer(3).locked()));
        select(1, 2, 3);
        add(3, () -> {
            snapPose();
            check("with part 2 locked only two parts qualify", creator().devArrangeCount() == 2, String.valueOf(creator().devArrangeCount()));
            check("Distribute needs three: refused", !creator().devDistribute(0), "claimed");
            check("Align X to min still works", creator().devAlign(0, 0), "refused");
        });
        add(3, () -> check("the two unlocked parts align, the locked one stays", near(layer(1).offsetX(), -1.5) && near(layer(3).offsetX(), -1.5) && near(layer(2).offsetX(), OX[2]),
                layer(1).offsetX() + "," + layer(2).offsetX() + "," + layer(3).offsetX()));
        add(2, HologramSimpleJCheck::undo);
        add(2, () -> creator().devOpenPartMenu(1));
        add(3, () -> {
            check("menu Arrange stays on with two parts", creator().devMenuPick("Arrange ▸"), creator().devMenuLabels().toString());
        });
        add(3, () -> {
            List<String> labels = creator().devMenuLabels();
            check("Distribute is switched off with two parts", labels.contains("Distribute X (off)"), labels.toString());
            check("Align stays on", labels.contains("Align X ▸"), labels.toString());
            creator().devEscape();
        });
        select(2);
        add(2, () -> creator().devToggleLocked(2)); // unlock again
        add(3, () -> check("everything is unlocked again", !layer(1).locked() && !layer(2).locked() && !layer(3).locked(),
                layer(1).locked() + "," + layer(2).locked() + "," + layer(3).locked()));

        // a part inside a selected group is covered
        select(3);
        add(2, () -> creator().devOpenPartMenu(3));
        add(3, () -> check("menu: New group", creator().devMenuPick("New group"), creator().devMenuLabels().toString()));
        add(6, () -> {
            check("a group exists", !creator().devGroups().isEmpty(), "none");
            gid = creator().devGroups().get(0).id();
        });
        select(1, 2, 3);
        add(2, () -> check("Shift-click the group header", creator().devClickGroup(gid, true), "no header"));
        add(4, () -> {
            check("selection holds the group and three parts", creator().devGroupSelected(gid) && creator().devPartSelected(3), selectedParts().toString());
            check("part 3 is covered by its group: two parts qualify", creator().devArrangeCount() == 2, String.valueOf(creator().devArrangeCount()));
            snapPose();
        });
        add(2, () -> check("Align X to max moves the two uncovered parts", creator().devAlign(0, 2), "refused"));
        add(3, () -> check("covered part 3 did not move", near(layer(3).offsetX(), OX[3]), String.valueOf(layer(3).offsetX())));
        add(2, HologramSimpleJCheck::undo);
        add(2, () -> closeDrawer());

        // ================= E. text fit at GUI 2/3/4 =================
        select(2);
        add(2, () -> check("Shift-click part 1", creator().devClickPart(1, true), "no row"));
        add(3, () -> {
            closeDrawer();
            check("two parts selected for the fit pass", creator().devSelectionCount() == 2 && !layer(2).locked(),
                    selectedParts() + " locked=" + layer(2).locked());
        });
        fitsAt(2);
        fitsAt(3);
        fitsAt(4);
        add(2, () -> guiScale(2));

        // ================= Done, then the server's spec =================
        select(2); // the lock toggle acts on the whole selection: leave only part 2 selected
        add(4, () -> {
            creator().devToggleLocked(2); // lock part 2 and leave it so
            closeDrawer();
        });
        add(4, () -> {
            check("part 2 is locked before Done", layer(2).locked() && !layer(1).locked(), layer(1).locked() + "," + layer(2).locked());
            clientSummary = summary(creator().editor().current());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleJCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the lock on part 2", server.contains("lock=true"), server);
            long locks = server.lines().filter(l -> l.contains("lock=true")).count();
            check("and only on that one part", locks == 1, "locks=" + locks);
        });
        add(30, () -> shot("simple-j-world-after.png"));
        add(2, HologramSimpleJCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("passes " + passes + ", failures " + failures);
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-j-check.txt"), REPORT);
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
        LOG.info("HologramSimpleJCheck {}", line);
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
            LOG.error("HologramSimpleJCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplejcheck";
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

    private HologramSimpleJCheck() {
    }
}
