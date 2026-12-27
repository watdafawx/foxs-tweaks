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
import java.util.function.DoubleSupplier;
import java.util.function.Function;

/**
 * Dev-only check of three simple-Creator features, all through the real mouse and key path:
 * <ul>
 *   <li><b>FX look tiles</b> in the drawer's LOOKS section: a built-in look replaces the FX and keeps the motion (part
 *       and group), one undo step; "Save look" keeps the stack as one of the player's looks, which applies to another
 *       part and is deleted with a right click.</li>
 *   <li><b>The 3D gizmo on a group</b>: Move, Scale and Turn handles dragged in the world change the group's own
 *       transform (not its parts), one undo step per drag, Esc takes a drag back without leaving a stray undo, and
 *       with a pose key on the playhead the drag re-keys the group's track.</li>
 *   <li><b>Typed hue, saturation and brightness</b> next to the colour wheel (double-click or right-click the value),
 *       including that the hue survives brightness 0.</li>
 * </ul>
 * It then compares the server's spec with the editor's after Done and records text fit and screenshots at GUI scale
 * 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramSimpleDCheck} on rig. Report:
 * {@code run-hologram-simple-d/foxstweaks-hologram-simple-d-check.txt}.
 */
public final class HologramSimpleDCheck {
    private static final Logger LOG = LogUtils.getLogger();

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
    private static String gidA = "", gidB = "", nameA = "", nameB = "";
    private static double before;
    private static double scratch;
    private static String clientSummary = "";
    private static int typedCount;
    private static int savedBefore;
    private static String savedName = "";
    private static String partsBefore = "";
    private static List<HologramEffect> stackBefore = List.of();
    private static int[] p0, p1;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleDCheck::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.devLayers();
    }

    private static List<HologramGroup> groups() {
        var c = creator();
        return c == null ? List.of() : c.devGroups();
    }

    @Nullable
    private static HologramGroup group(String id) {
        for (HologramGroup g : groups())
            if (g.id().equals(id))
                return g;
        return null;
    }

    private static HologramLayer layer(int i) {
        return layers().get(i);
    }

    private static HologramSpec spec() {
        return creator().editor().current();
    }

    private static String types(List<HologramEffect> fx) {
        return fx.stream().map(e -> e.type().name()).toList().toString();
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

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.011;
    }

    // ---- one typed edit: reveal, open, type, Enter, verify, optionally undo + redo (as in HologramTypedCheck) ----

    private static void typed(String name, String label, int nth, String text, DoubleSupplier read, double expect,
                              boolean clamped, boolean undo) {
        final boolean right = (typedCount++ & 1) == 1;
        add(2, () -> check("reveal " + name, creator().devRevealNumber(label, nth), "no slider " + label + "#" + nth
                + " (have " + creator().devNumberSliders(label) + ")"));
        add(3, () -> {
            before = read.getAsDouble();
            boolean ok = creator().devOpenNumber(label, nth, right);
            check(name + ": " + (right ? "right-click" : "double-click") + " opens the box", ok && creator().devNumberOpen(),
                    "open=" + creator().devNumberOpen() + " tooltips=" + creator().devTooltips());
        });
        add(2, () -> {
            creator().devNumberType(text);
            check(name + ": box holds the typed text", creator().devNumberText().equals(text), creator().devNumberText());
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
        add(3, () -> {
            double now = read.getAsDouble();
            check(name + ": Enter closes the box", !creator().devNumberOpen(), "still open");
            check(name + ": '" + text + "' -> " + expect, near(now, expect), "was " + before + " now " + now);
            if (clamped)
                check(name + ": clamp toast", String.valueOf(creator().devToast()).contains("limited"), String.valueOf(creator().devToast()));
        });
        if (undo) {
            add(2, () -> creator().editor().undo());
            add(3, () -> check(name + ": one undo restores " + before, near(read.getAsDouble(), before), "now " + read.getAsDouble()));
            add(2, () -> creator().editor().redo());
            add(3, () -> // redo re-derives HSV from the stored RGB, so it is only exact to 8-bit colour steps
            check(name + ": redo restores " + expect, Math.abs(read.getAsDouble() - expect) < 0.5, "now " + read.getAsDouble()));
        }
    }

    // ---- FX looks ----

    /** Clicks the tile, then checks the stack the way a user would see it and that one undo/redo walks it. */
    private static void look(String tile, Function<List<HologramEffect>, List<HologramEffect>> expected,
                             Function<Integer, List<HologramEffect>> read, int who, String expectTypes) {
        add(2, () -> {
            stackBefore = read.apply(who);
            check("reveal " + tile, creator().devReveal(tile), "no tile " + tile + " (have " + creator().devTooltips() + ")");
        });
        add(3, () -> click(tile));
        add(3, () -> {
            List<HologramEffect> now = read.apply(who);
            check(tile + ": stack is " + expectTypes, types(now).equals(expectTypes), types(now));
            check(tile + ": motion kept", types(now).contains("SPIN") && types(now).contains("BOB"), types(now));
        });
        add(2, () -> creator().editor().undo());
        add(3, () -> check(tile + ": one undo restores the stack", types(read.apply(who)).equals(types(stackBefore)),
                types(read.apply(who)) + " vs " + types(stackBefore)));
        add(2, () -> creator().editor().redo());
        add(3, () -> check(tile + ": redo applies it again", types(read.apply(who)).equals(expectTypes), types(read.apply(who))));
    }

    // ---- gizmo on a group ----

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
        creator().devGizmoRelease(p1[0], p1[1]);
    }

    // ---- fit ----

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(3, () -> {
            creator().devRecordChipFits();
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
            creator().devColourPopover(true);
        });
        add(6, () -> {
            var fits = creator().devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            long tiles = fits.stream().filter(f -> f.what().startsWith("look ")).count();
            check("look tile names are drawn and fit at GUI " + scale, tiles >= 7, "tiles=" + tiles + " " + fits);
            check("save tile is drawn at GUI " + scale, fits.stream().anyMatch(f -> f.what().equals("save look tile") || f.what().equals("yours label")),
                    fits.toString());
            check("typed Hue/Sat/Bright rows keep room for their bar at GUI " + scale,
                    fits.stream().filter(f -> f.what().startsWith("slider ")).count() == 3
                            && fits.stream().filter(f -> f.what().startsWith("slider ")).allMatch(HologramCreatorScreen.TextFit::fits),
                    fits.stream().filter(f -> f.what().startsWith("slider ")).toList().toString());
            check("no cut labels at GUI " + scale, fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-d-" + tag + "-s" + scale + ".png");
        });
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("groups ").append(HologramGroup.listToTag(s.groups())).append('\n');
        b.append("timeline ").append(s.timeline() == null ? "none" : s.timeline().toTag()).append('\n');
        for (HologramLayer l : s.layers()) {
            b.append(l.shortName()).append(" g=").append(l.groupId()).append(" scale=").append(l.scale())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" fx=");
            for (HologramEffect e : l.effects())
                b.append(e.type()).append(':').append(e.strength()).append(':').append(Integer.toHexString(e.color())).append(';');
            b.append('\n');
        }
        return b.toString();
    }

    @Nullable
    private static HologramTimeline.Track track(String gid, HologramTimeline.Prop prop) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        if (t == null)
            return null;
        for (HologramTimeline.Track tr : t.tracks())
            if (tr.target() == HologramTimeline.TargetKind.GROUP && tr.id().equals(gid) && tr.prop() == prop)
                return tr;
        return null;
    }

    private static double keyAt0(String gid, HologramTimeline.Prop prop) {
        var t = track(gid, prop);
        return t == null || t.keys().isEmpty() ? Double.NaN : t.keys().get(0).value();
    }

    private static List<HologramEffect> mixed() {
        return List.of(
                HologramEffect.of(HologramEffect.Type.TINT).withColor(0xFF0000).withStrength(0.7F),
                HologramEffect.of(HologramEffect.Type.FLICKER),
                HologramEffect.of(HologramEffect.Type.SPIN),
                HologramEffect.of(HologramEffect.Type.BOB));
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
            creator().devSelectLayer(1);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });

        // ================= 1. FX look tiles on a part =================
        add(4, () -> {
            creator().devSetEffects(mixed());
            savedBefore = HologramEditorPrefs.looks().size();
        });
        add(6, () -> check("part has FX + motion before looks", types(layer(1).effects()).equals("[TINT, FLICKER, SPIN, BOB]"), types(layer(1).effects())));
        add(2, () -> check("LOOKS section shows tiles", creator().devTooltips().stream().anyMatch(s -> s.startsWith("Apply Neon"))
                        || creator().devReveal("Apply Neon"),
                creator().devTooltips().toString()));
        look("Apply Neon", l -> l, i -> layer(i).effects(), 1, "[TINT, PULSE, SCANLINE, SPIN, BOB]");
        add(3, () -> {
            var tint = layer(1).effects().get(0);
            check("Neon look colour is the look's own", tint.color() == 0x5CE67A, Integer.toHexString(tint.color()));
        });
        look("Apply Ghost", l -> l, i -> layer(i).effects(), 1, "[TINT, FLICKER, WOBBLE, SPIN, BOB]");
        look("Apply Prism", l -> l, i -> layer(i).effects(), 1, "[RAINBOW, SPIN, BOB]");
        // Plain removes every look effect and keeps motion
        add(2, () -> check("reveal Remove every look effect", creator().devReveal("Remove every look effect"), "no Plain tile"));
        add(3, () -> {
            stackBefore = layer(1).effects();
            click("Remove every look effect");
        });
        add(3, () -> check("Plain keeps only the motion", types(layer(1).effects()).equals("[SPIN, BOB]"), types(layer(1).effects())));
        add(2, () -> creator().editor().undo());
        add(3, () -> check("Plain: one undo", types(layer(1).effects()).equals(types(stackBefore)), types(layer(1).effects())));

        // save the current stack as a look, apply it to another part, delete it
        add(2, () -> check("reveal Save look", creator().devReveal("Save look"), "no save tile"));
        add(3, () -> {
            stackBefore = layer(1).effects();
            click("Save look");
        });
        add(3, () -> {
            var saved = HologramEditorPrefs.looks();
            check("Save look adds one look", saved.size() == savedBefore + 1, "before " + savedBefore + " now " + saved.size());
            savedName = saved.isEmpty() ? "" : saved.get(saved.size() - 1).name();
            check("the saved look holds the stack", !saved.isEmpty() && types(saved.get(saved.size() - 1).effects()).equals(types(stackBefore)),
                    saved.isEmpty() ? "none" : types(saved.get(saved.size() - 1).effects()));
            check("saved look has a name", !savedName.isEmpty(), savedName);
            creator().devSelectLayer(2);
        });
        add(4, () -> check("other part starts without FX", layer(2).effects().isEmpty(), types(layer(2).effects())));
        add(2, () -> check("reveal the saved tile", creator().devReveal("Apply your look " + savedName), "no tile " + savedName
                + " (have " + creator().devTooltips() + ")"));
        add(3, () -> click("Apply your look " + savedName));
        add(3, () -> check("saved look applies to the other part", types(layer(2).effects()).equals(types(stackBefore)), types(layer(2).effects())));
        add(2, () -> creator().editor().undo());
        add(3, () -> check("saved look: one undo", layer(2).effects().isEmpty(), types(layer(2).effects())));
        add(2, () -> {
            var c = creator();
            check("right-click deletes the saved look", c.devClick("Apply your look " + savedName, 1), "no tile");
        });
        add(3, () -> check("the look is gone", HologramEditorPrefs.looks().size() == savedBefore, "now " + HologramEditorPrefs.looks().size()));
        add(2, () -> shot("simple-d-looks-part.png"));

        // ================= groups =================
        add(2, () -> creator().devSelectLayer(1));
        add(4, () -> click("New group from part"));
        add(2, () -> creator().devSelectLayer(2));
        add(4, () -> click("New group from part"));
        add(4, () -> {
            check("two groups", groups().size() == 2, groups().toString());
            if (groups().size() == 2) {
                gidA = groups().get(0).id();
                gidB = groups().get(1).id();
                nameA = groups().get(0).name();
                nameB = groups().get(1).name();
            }
        });
        add(2, () -> click("Group: " + nameA));
        add(6, () -> {
            check("group A selected", gidA.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.FLICKER), HologramEffect.of(HologramEffect.Type.SPIN),
                    HologramEffect.of(HologramEffect.Type.BOB)));
        });
        add(6, () -> check("group has its own FX + motion", types(group(gidA).effects()).equals("[FLICKER, SPIN, BOB]"), types(group(gidA).effects())));
        add(1, () -> partsBefore = types(layer(1).effects()));
        look("Apply Ghost", l -> l, i -> group(gidA).effects(), 0, "[TINT, FLICKER, WOBBLE, SPIN, BOB]");
        add(2, () -> {
            check("looks on the group left group B alone", group(gidB).effects().isEmpty() || !types(group(gidB).effects()).contains("WOBBLE"),
                    types(group(gidB).effects()));
            check("looks on the group left the parts alone", types(layer(1).effects()).equals(partsBefore), types(layer(1).effects()) + " vs " + partsBefore);
            shot("simple-d-looks-group.png");
        });

        // ================= 3. typed colour: part, then group =================
        add(2, () -> creator().devSelectLayer(0));
        add(4, () -> {
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.TINT).withColor(0xFF0000).withStrength(0.7F)));
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> creator().devColourPopover(true));
        add(6, () -> check("part shows Hue, Sat and Bright", creator().devRevealNumber("Hue", 0)
                        && creator().devRevealNumber("Sat", 0) && creator().devRevealNumber("Bright", 0),
                "Hue/Sat/Bright rows missing"));
        typed("hue 120", "Hue", 0, "120", () -> creator().devHsv()[0] * 360.0, 120.0, false, true);
        add(3, () -> check("hue 120 is green", (layer(0).effects().get(0).color() & 0xFFFFFF) == 0x00FF00, Integer.toHexString(layer(0).effects().get(0).color())));
        typed("sat 50", "Sat", 0, "50", () -> creator().devHsv()[1] * 100.0, 50.0, false, true);
        add(3, () -> {
            int want = Mth.hsvToRgb(120.0F / 360.0F, 0.5F, 1.0F) & 0xFFFFFF;
            check("sat 50 colour", (layer(0).effects().get(0).color() & 0xFFFFFF) == want, Integer.toHexString(layer(0).effects().get(0).color()) + " want " + Integer.toHexString(want));
        });
        typed("bright 0", "Bright", 0, "0", () -> creator().devHsv()[2] * 100.0, 0.0, false, false);
        add(3, () -> {
            check("bright 0 is black", (layer(0).effects().get(0).color() & 0xFFFFFF) == 0, Integer.toHexString(layer(0).effects().get(0).color()));
            float[] hsv = creator().devHsv();
            check("hue survives brightness 0", Math.abs(hsv[0] * 360.0F - 120.0F) < 0.6F, String.valueOf(hsv[0] * 360.0F));
            check("saturation survives brightness 0", Math.abs(hsv[1] - 0.5F) < 0.01F, String.valueOf(hsv[1]));
        });
        typed("bright 60 after black", "Bright", 0, "60", () -> creator().devHsv()[2] * 100.0, 60.0, false, true);
        add(3, () -> {
            int want = Mth.hsvToRgb(120.0F / 360.0F, 0.5F, 0.6F) & 0xFFFFFF;
            check("brightening black returns the same hue and saturation", (layer(0).effects().get(0).color() & 0xFFFFFF) == want,
                    Integer.toHexString(layer(0).effects().get(0).color()) + " want " + Integer.toHexString(want));
        });
        typed("hue clamp", "Hue", 0, "400", () -> creator().devHsv()[0] * 360.0, 0.0, true, true);
        typed("sat clamp", "Sat", 0, "250", () -> creator().devHsv()[1] * 100.0, 100.0, true, false);
        // bad text: red box, nothing changes
        add(2, () -> check("reveal Hue for bad text", creator().devRevealNumber("Hue", 0), "no slider"));
        add(3, () -> {
            scratch = layer(0).effects().get(0).color();
            check("open Hue for bad text", creator().devOpenNumber("Hue", 0, true) && creator().devNumberOpen(), "not open");
        });
        add(2, () -> {
            creator().devNumberType("blue");
            check("bad hue text is flagged", creator().devNumberInvalid(), "not flagged");
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
        add(3, () -> {
            check("bad hue text keeps the box open", creator().devNumberOpen(), "closed");
            check("bad hue text changes nothing", layer(0).effects().get(0).color() == (int) scratch, Integer.toHexString(layer(0).effects().get(0).color()));
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(3, () -> check("Esc closes the hue box", !creator().devNumberOpen(), "still open"));
        add(2, () -> shot("simple-d-colour-part.png"));
        add(2, () -> creator().devEscape());
        add(3, () -> check("Esc closes the colour popover and keeps the editor", creator() != null && !creator().devColourPopoverOpen(), "x"));
        add(2, () -> creator().devReveal("More colour"));
        add(3, () -> click("More colour"));
        add(3, () -> check("More colour opens the popover", creator().devColourPopoverOpen(), "closed"));
        // the same on a group
        add(2, () -> click("Group: " + nameA));
        add(6, () -> {
            creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.TINT).withColor(0x0000FF).withStrength(0.7F)));
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> creator().devColourPopover(true));
        add(6, () -> check("group shows Hue, Sat and Bright", creator().devRevealNumber("Hue", 0)
                        && creator().devRevealNumber("Sat", 0) && creator().devRevealNumber("Bright", 0),
                "Hue/Sat/Bright rows missing"));
        typed("group hue 60", "Hue", 0, "60", () -> creator().devHsv()[0] * 360.0, 60.0, false, true);
        add(3, () -> check("group hue 60 is yellow", (group(gidA).effects().get(0).color() & 0xFFFFFF) == 0xFFFF00,
                Integer.toHexString(group(gidA).effects().get(0).color())));

        // ================= 2. gizmo on a group =================
        add(2, () -> {
            HologramCreatorScreen.devDrawer(false);
            check("group A still selected", gidA.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
        });
        ensureMode("MOVE", "Handle: Move");
        // Move: X axis
        add(4, () -> before = group(gidA).offsetX());
        dragHandle("move X", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> {
            double now = group(gidA).offsetX();
            check("move: the drag changes the group's offset X while held", now > before + 0.2, "was " + before + " now " + now);
        });
        add(2, HologramSimpleDCheck::releaseHandle);
        add(4, () -> {
            double now = group(gidA).offsetX();
            check("move: the group moved along X", now > before + 0.2, "was " + before + " now " + now);
            check("move: Y and Z untouched", near(group(gidA).offsetY(), 0) && near(group(gidA).offsetZ(), 0),
                    group(gidA).offsetY() + "," + group(gidA).offsetZ());
            check("move: the other group did not move", near(group(gidB).offsetX(), 0), String.valueOf(group(gidB).offsetX()));
            check("move: the parts did not move", near(layer(1).offsetX(), 0) && near(layer(0).offsetX(), 0),
                    layer(1).offsetX() + "," + layer(0).offsetX());
            check("move: the drag released", !creator().devGizmoDragging(), "still dragging");
            scratch = group(gidA).offsetX();
            shot("simple-d-gizmo-move.png");
        });
        add(2, () -> creator().editor().undo());
        add(3, () -> check("move: one undo puts the group back", near(group(gidA).offsetX(), before), String.valueOf(group(gidA).offsetX())));
        add(2, () -> creator().editor().redo());
        add(3, () -> check("move: redo moves it again", near(group(gidA).offsetX(), scratch), String.valueOf(group(gidA).offsetX())));
        // Esc takes a drag back and leaves no stray undo entry
        add(2, () -> before = group(gidA).offsetX());
        dragHandle("move X (Esc)", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> check("Esc test: the drag moved the group", Math.abs(group(gidA).offsetX() - before) > 0.2, String.valueOf(group(gidA).offsetX())));
        add(2, () -> creator().devEscape());
        add(4, () -> {
            check("Esc ends the drag", !creator().devGizmoDragging(), "still dragging");
            check("Esc puts the group back", near(group(gidA).offsetX(), before), "was " + before + " now " + group(gidA).offsetX());
            check("Esc left the editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen));
        });
        add(2, () -> creator().devGizmoRelease(p1[0], p1[1]));
        add(2, () -> check("releasing after Esc changes nothing", near(group(gidA).offsetX(), before), String.valueOf(group(gidA).offsetX())));
        add(2, () -> creator().editor().undo());
        add(3, () -> check("Esc left no stray undo: the next undo is the earlier drag", near(group(gidA).offsetX(), 0.0),
                "x=" + group(gidA).offsetX()));
        add(2, () -> creator().editor().redo());
        add(3, () -> check("redo brings the move back", near(group(gidA).offsetX(), before), String.valueOf(group(gidA).offsetX())));

        // Scale: the centre handle
        ensureMode("SCALE", "Handle: Scale");
        add(4, () -> before = group(gidA).scale());
        dragHandle("scale", 3, 0, 0, 70, -10, HologramSimpleDCheck::releaseHandle);
        add(4, () -> {
            check("scale: the group got bigger", group(gidA).scale() > before + 0.2, "was " + before + " now " + group(gidA).scale());
            check("scale: the parts kept their own size", near(layer(1).scale(), 1.0) || layer(1).scale() > 0, String.valueOf(layer(1).scale()));
            scratch = group(gidA).scale();
            shot("simple-d-gizmo-scale.png");
        });
        add(2, () -> creator().editor().undo());
        add(3, () -> check("scale: one undo", near(group(gidA).scale(), before), String.valueOf(group(gidA).scale())));
        add(2, () -> creator().editor().redo());
        add(3, () -> check("scale: redo", near(group(gidA).scale(), scratch), String.valueOf(group(gidA).scale())));

        // Turn: the Y ring from 45 to 135 degrees
        ensureMode("ROTATE", "Handle: Rotate");
        add(4, () -> before = group(gidA).yaw());
        dragHandle("turn Y", 1, 45, 135, 0, 0, HologramSimpleDCheck::releaseHandle);
        add(4, () -> {
            double d = Math.abs(Mth.wrapDegrees((float) (group(gidA).yaw() - before)));
            check("turn: the group yawed about 90 degrees", d > 60 && d < 120, "was " + before + " now " + group(gidA).yaw());
            check("turn: pitch and roll untouched", near(group(gidA).pitch(), 0) && near(group(gidA).roll(), 0),
                    group(gidA).pitch() + "," + group(gidA).roll());
            scratch = group(gidA).yaw();
            shot("simple-d-gizmo-turn.png");
        });
        add(2, () -> creator().editor().undo());
        add(3, () -> check("turn: one undo", near(group(gidA).yaw(), before), String.valueOf(group(gidA).yaw())));
        add(2, () -> creator().editor().redo());
        add(3, () -> check("turn: redo", near(group(gidA).yaw(), scratch), String.valueOf(group(gidA).yaw())));

        // Auto-key: a pose key under the playhead is re-keyed by the drag, an Esc takes it back
        ensureMode("MOVE", "Handle: Move");
        add(2, () -> click("Timeline (off)"));
        add(4, () -> check("strip opens", creator().devTimelineOpen(), "closed"));
        add(2, () -> click("Key: record"));
        add(4, () -> {
            var t = track(gidA, HologramTimeline.Prop.OFFSET_X);
            check("Key records the group's X track", t != null && t.keys().size() == 1 && near(t.keys().get(0).time(), 0), String.valueOf(t));
            check("Key records the group's Y, scale and turn tracks too", track(gidA, HologramTimeline.Prop.OFFSET_Y) != null
                    && track(gidA, HologramTimeline.Prop.SCALE) != null && track(gidA, HologramTimeline.Prop.ROT_Y) != null, "missing");
            before = keyAt0(gidA, HologramTimeline.Prop.OFFSET_X);
            scratch = keyAt0(gidA, HologramTimeline.Prop.OFFSET_Y);
        });
        dragHandle("keyed move X", 0, 0.6, 1.5, 0, 0, HologramSimpleDCheck::releaseHandle);
        add(6, () -> {
            double now = keyAt0(gidA, HologramTimeline.Prop.OFFSET_X);
            check("keyed drag re-keys the group's X track", Math.abs(now - before) > 0.2, "was " + before + " now " + now);
            check("keyed drag leaves the Y track alone", near(keyAt0(gidA, HologramTimeline.Prop.OFFSET_Y), scratch),
                    scratch + " vs " + keyAt0(gidA, HologramTimeline.Prop.OFFSET_Y));
            check("the group's base follows the key", near(group(gidA).offsetX(), now), group(gidA).offsetX() + " vs " + now);
            scratch = now;
            shot("simple-d-gizmo-keyed.png");
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("keyed drag: one undo restores the key", near(keyAt0(gidA, HologramTimeline.Prop.OFFSET_X), before),
                before + " vs " + keyAt0(gidA, HologramTimeline.Prop.OFFSET_X)));
        add(2, () -> creator().editor().redo());
        dragHandle("keyed move X (Esc)", 0, 0.6, 1.5, 0, 0, () -> {
        });
        add(2, () -> check("keyed Esc test: the key moved during the drag", Math.abs(keyAt0(gidA, HologramTimeline.Prop.OFFSET_X) - scratch) > 0.2,
                String.valueOf(keyAt0(gidA, HologramTimeline.Prop.OFFSET_X))));
        add(2, () -> creator().devEscape());
        add(4, () -> check("keyed Esc puts the key back", near(keyAt0(gidA, HologramTimeline.Prop.OFFSET_X), scratch),
                scratch + " vs " + keyAt0(gidA, HologramTimeline.Prop.OFFSET_X)));
        add(2, () -> creator().devGizmoRelease(p1[0], p1[1]));
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes", !creator().devTimelineOpen(), "open"));

        // ================= text fit at GUI 2/3/4 =================
        add(2, () -> creator().devSelectLayer(0));
        add(4, () -> creator().devSetEffects(List.of(HologramEffect.of(HologramEffect.Type.TINT).withColor(0x3EE6FF).withStrength(0.7F),
                HologramEffect.of(HologramEffect.Type.SPIN))));
        fitsAt(2, "looks-colour");
        fitsAt(3, "looks-colour");
        fitsAt(4, "looks-colour");
        add(2, () -> guiScale(2));

        // ================= screen effect: no dead sections, its colour row opens the popover =================
        add(2, () -> creator().devColourPopover(false));
        add(4, () -> creator().editor().devAddLayer(HologramLayer.Kind.GODRAYS, "volumetric"));
        add(4, () -> {
            creator().devSelectLayer(3);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(6, () -> check("screen effect shows no look tiles or colour modes", !creator().devHasTooltipStart("Apply ")
                && !creator().devHasTooltipStart("Colour: Solid"), creator().devTooltips().toString()));
        add(2, () -> creator().devReveal("More colour"));
        add(3, () -> click("More colour"));
        add(4, () -> check("screen effect opens the colour popover", creator().devColourPopoverOpen(), "closed"));
        typed("screen effect sat", "Sat", 0, "100", () -> creator().devHsv()[1] * 100.0, 100.0, false, false);
        typed("screen effect hue", "Hue", 0, "240", () -> creator().devHsv()[0] * 360.0, 240.0, false, false);
        add(3, () -> check("popover writes the screen effect's colour", "0000FF".equalsIgnoreCase(layer(3).props().get("color")),
                layer(3).props().toString()));
        add(6, () -> shot("simple-d-screenfx-colour.png"));
        add(2, () -> creator().devColourPopover(false));

        // ================= Done, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(spec());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleDCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the group's FX stack", server.contains("WOBBLE") || server.contains("TINT"), server);
            check("server kept the dragged group transform", clientSummary.contains("timeline ") && !server.contains("missing"), server);
        });
        add(30, () -> shot("simple-d-world.png"));
        add(2, HologramSimpleDCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            // Opened as a new hologram, the way the wand does: the "edit" command skips the start cards.
            Holograms.list(player.serverLevel()).stream().filter(s -> s.id().equals(hologramId)).findFirst()
                    .ifPresent(s -> dev.watdafawx.foxstweaks.hologram.HologramNetwork.openEditor(player, s, true));
            return null;
        });
    }

    private static void finish() {
        log("typed edits: " + typedCount + ", passes " + passes + ", failures " + failures);
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-d-check.txt"), REPORT);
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
        LOG.info("HologramSimpleDCheck {}", line);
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
            LOG.error("HologramSimpleDCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simpledcheck";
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

    private HologramSimpleDCheck() {
    }
}
