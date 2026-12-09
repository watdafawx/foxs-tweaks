package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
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
import java.util.function.DoubleSupplier;
import java.util.function.Function;

/**
 * Dev-only check of the simple Creator's typed numbers, group drag-reorder and the Ungroup label: types exact values
 * into sliders (dock, place, group, effect, root, reveal) through the real mouse and key path (double click, right
 * click, Enter, Esc, click away), checks clamping, bad text, one undo step per edit, drags group headers to reorder
 * the groups (with undo), saves and compares the server's spec, and records text fit and screenshots at GUI scale
 * 2, 3 and 4 on 1920x1080.
 *
 * <p>Run with {@code build.bat runHologramTypedCheck} on rig. Report:
 * {@code run-hologram-typed/foxstweaks-hologram-typed-check.txt}.
 */
public final class HologramTypedCheck {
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
    private static String clientSummary = "";
    private static int typedCount;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTypedCheck::onTick);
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

    private static String order() {
        return groups().stream().map(HologramGroup::name).toList().toString();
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

    // ---- one typed edit: reveal, open, type, Enter, verify, optionally undo + redo ----

    /**
     * Types {@code text} into the {@code nth} slider labelled {@code label}. Even edits open the box with a double click,
     * odd ones with a right click. {@code expect} is the value after Enter; {@code clamped} says the text was out of range.
     */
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
            add(3, () -> check(name + ": redo restores " + expect, near(read.getAsDouble(), expect), "now " + read.getAsDouble()));
        }
    }

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(3, () -> creator().devRecordChipFits());
        add(2, () -> {
            creator().devRevealNumber("X", 0);
        });
        add(4, () -> check("GUI " + scale + ": open the box", creator().devOpenNumber("X", 0, true), "no X slider"));
        // The box only takes keys once a frame has drawn it, as for a real user.
        add(4, () -> creator().devNumberType("abc"));
        add(6, () -> {
            check("GUI " + scale + ": box shows the typed text", "abc".equals(creator().devNumberText()), creator().devNumberText());
            check("GUI " + scale + ": red box while the text is not a number", creator().devNumberOpen() && creator().devNumberInvalid(),
                    "open=" + creator().devNumberOpen());
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            var ungroup = creator().devFits().stream().filter(f -> f.what().equals("button Ungroup")).toList();
            check("Ungroup label is on screen at GUI " + scale, !ungroup.isEmpty(), creator().devFits().toString());
            check("Ungroup label fits at GUI " + scale, !ungroup.isEmpty() && ungroup.stream().allMatch(HologramCreatorScreen.TextFit::fits),
                    ungroup.toString());
            check("no cut labels at GUI " + scale, creator().devFits().stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    creator().devFits().stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("typed-" + tag + "-s" + scale + ".png");
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(3, () -> check("Esc closes the box at GUI " + scale, !creator().devNumberOpen(), "still open"));
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("root scale=").append(s.scale()).append(" x=").append(s.offsetX()).append(" range=").append(s.renderDistance())
                .append(" reveal=").append(s.appearRadius()).append("/").append(s.appearSeconds()).append('\n');
        b.append("groups ").append(HologramGroup.listToTag(s.groups())).append('\n');
        for (HologramLayer l : s.layers()) {
            b.append(l.shortName()).append(" g=").append(l.groupId()).append(" scale=").append(l.scale())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" rot=").append(l.yaw()).append(",").append(l.pitch()).append(",").append(l.roll())
                    .append(" sy=").append(l.stretchY()).append(" fx=");
            for (HologramEffect e : l.effects())
                b.append(e.type()).append(':').append(e.strength()).append(':').append(e.speed()).append(':').append(e.phase()).append(';');
            b.append('\n');
        }
        return b.toString();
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
        // Not a start card click: the start cards ("What do you want to make?") only open for a hologram that was just
        // placed with the wand (creatorFresh). This one already exists (made by the command with a block), so the
        // editor opens on its parts and the cards must stay away. This line used to click "Start: Sign" and failed
        // the same way on v1.93.0 and v1.95.0: a stale test step, not a regression.
        add(4, () -> check("an existing hologram opens without the start cards", !creator().devHasTooltip("Start: "),
                "start cards are showing"));
        add(4, () -> {
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:diamond_block");
        });
        add(6, () -> {
            check("three parts", layers().size() == 3, layers().toString());
            creator().devSelectLayer(1);
        });

        // ---- the bottom bar's sliders (drawer closed) ----
        add(4, () -> check("the bar's Size and Height sliders can be typed",
                creator().devNumberSliders("Size") >= 1 && creator().devNumberSliders("Height") >= 1,
                "Size=" + creator().devNumberSliders("Size") + " Height=" + creator().devNumberSliders("Height")));
        typed("bar Size", "Size", 0, "2.5", () -> layer(1).scale(), 2.5, false, true);
        typed("bar Size clamp", "Size", 0, "99", () -> layer(1).scale(), HologramSpec.MAX_SCALE, true, true);
        typed("bar Size 2x", "Size", 0, "2x", () -> layer(1).scale(), 2.0, false, false);
        typed("bar Height", "Height", 0, "3", () -> layer(1).stretchY(), 3.0, false, true);
        add(2, () -> shot("typed-bar-s2.png"));

        // ---- the drawer: place, then the box's own rules ----
        add(2, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(6, () -> check("the drawer shows the six place sliders",
                creator().devNumberSliders("X") >= 1 && creator().devNumberSliders("Yaw") >= 1 && creator().devNumberSliders("Roll") >= 1,
                "X=" + creator().devNumberSliders("X") + " Yaw=" + creator().devNumberSliders("Yaw")));
        typed("place X", "X", 0, "1.5", () -> layer(1).offsetX(), 1.5, false, true);
        typed("place Y", "Y", 0, "-3", () -> layer(1).offsetY(), -3.0, false, false);
        typed("place Z", "Z", 0, "0.75", () -> layer(1).offsetZ(), 0.75, false, false);
        typed("place Yaw", "Yaw", 0, "45°", () -> layer(1).yaw(), 45.0, false, true);
        typed("place Pitch", "Pitch", 0, "30", () -> layer(1).pitch(), 30.0, false, false);
        typed("place Roll clamp", "Roll", 0, "-200", () -> layer(1).roll(), -180.0, true, false);
        typed("place X comma", "X", 0, "2,5", () -> layer(1).offsetX(), 2.5, false, false);
        typed("place X clamp", "X", 0, "40", () -> layer(1).offsetX(), 16.0, true, false);
        typed("place X back", "X", 0, "1.5", () -> layer(1).offsetX(), 1.5, false, false);

        // bad text: red box, Enter keeps it open and changes nothing, Esc closes only the box
        add(2, () -> check("reveal X", creator().devRevealNumber("X", 0), "no slider"));
        add(3, () -> {
            before = layer(1).offsetX();
            check("open X for bad text", creator().devOpenNumber("X", 0, true) && creator().devNumberOpen(), "not open");
        });
        add(2, () -> {
            creator().devNumberType("abc");
            check("bad text: red border", creator().devNumberInvalid(), "not flagged invalid");
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
        add(3, () -> {
            check("bad text: Enter keeps the box open", creator().devNumberOpen(), "closed");
            check("bad text: value unchanged", near(layer(1).offsetX(), before), "now " + layer(1).offsetX());
        });
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE));
        add(3, () -> {
            check("Esc closes the box first", !creator().devNumberOpen(), "still open");
            check("Esc did not close the drawer", HologramCreatorScreen.devDrawerOpen(), "drawer closed");
            check("Esc left the editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            check("bad text: value still unchanged", near(layer(1).offsetX(), before), "now " + layer(1).offsetX());
        });
        // Esc cancels a valid edit too
        add(2, () -> check("reveal X again", creator().devRevealNumber("X", 0), "no slider"));
        add(3, () -> check("open X to cancel", creator().devOpenNumber("X", 0, false) && creator().devNumberOpen(), "not open"));
        add(2, () -> {
            creator().devNumberType("9");
            creator().devNumberKey(GLFW.GLFW_KEY_ESCAPE);
        });
        add(3, () -> {
            check("Esc cancels a valid number", !creator().devNumberOpen() && near(layer(1).offsetX(), before),
                    "open=" + creator().devNumberOpen() + " x=" + layer(1).offsetX());
        });
        // a click elsewhere applies it, as one undo step
        add(2, () -> check("reveal X for click-away", creator().devRevealNumber("X", 0), "no slider"));
        add(3, () -> check("open X for click-away", creator().devOpenNumber("X", 0, true) && creator().devNumberOpen(), "not open"));
        add(2, () -> creator().devNumberType("2.25"));
        add(2, () -> check("click away", creator().devClickAway(), "no empty spot"));
        add(3, () -> {
            check("click away closes the box", !creator().devNumberOpen(), "still open");
            check("click away applies the number", near(layer(1).offsetX(), 2.25), "x=" + layer(1).offsetX());
        });
        add(2, () -> creator().editor().undo());
        add(3, () -> check("click-away edit is one undo step", near(layer(1).offsetX(), before), "x=" + layer(1).offsetX()));
        add(2, () -> creator().editor().redo());

        // ---- effect sliders: Speed and Offset (BOB), Mix (TINT) ----
        add(2, () -> {
            int bob = creator().devAddEffect(HologramEffect.Type.BOB);
            creator().devAddEffect(HologramEffect.Type.TINT);
            creator().devExpandEffect(bob);
        });
        // The sliders may be scrolled out of view here; each typed() below reveals its own slider first.
        add(8, () -> check("effect row expanded", creator().devRevealNumber("Speed", 0) && creator().devRevealNumber("Offset", 0),
                "no Speed/Offset slider"));
        typed("effect Speed", "Speed", 0, "2.5", () -> layer(1).effects().get(0).speed(), 2.5, false, true);
        typed("effect Speed clamp", "Speed", 0, "100", () -> layer(1).effects().get(0).speed(), 20.0, true, false);
        typed("effect Offset", "Offset", 0, "50", () -> layer(1).effects().get(0).phase() * 100.0, 50.0, false, false);
        add(2, () -> creator().devColourPopover(true));
        typed("effect Mix", "Mix", 0, "40", () -> layer(1).effects().get(1).strength() * 100.0, 40.0, false, true);
        add(2, () -> creator().devColourPopover(false));

        // ---- groups: two groups from two parts ----
        add(2, () -> creator().devSelectLayer(1));
        add(4, () -> click("New group from part"));
        add(2, () -> creator().devSelectLayer(2));
        add(4, () -> click("New group from part"));
        add(4, () -> {
            check("two groups", groups().size() == 2, order());
            if (groups().size() == 2) {
                gidA = groups().get(0).id();
                gidB = groups().get(1).id();
                nameA = groups().get(0).name();
                nameB = groups().get(1).name();
            }
            check("group names differ", !nameA.equals(nameB), nameA + "/" + nameB);
        });
        add(2, () -> click("Group: " + nameA));
        add(6, () -> {
            check("header click selects group A", gidA.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
            creator().devCollapseAll(false);
        });
        typed("group Size", "Size", 0, "2", () -> group(gidA).scale(), 2.0, false, true);
        typed("group Size clamp", "Size", 0, "0.01", () -> group(gidA).scale(), 0.1, true, false);
        typed("group X", "X", 0, "1", () -> group(gidA).offsetX(), 1.0, false, true);
        typed("group Yaw", "Yaw", 0, "90", () -> group(gidA).yaw(), 90.0, false, false);

        // ---- reorder the groups by dragging their headers ----
        add(2, () -> check("order before", groups().get(0).id().equals(gidA) && groups().get(1).id().equals(gidB), order()));
        add(2, () -> check("drag B above A", creator().devDragToAt("Group: " + nameB, "Group: " + nameA, 0.1), "no header rows"));
        add(4, () -> {
            check("B is now first", groups().get(0).id().equals(gidB) && groups().get(1).id().equals(gidA), order());
            check("reorder toast", String.valueOf(creator().devToast()).startsWith("Moved group"), String.valueOf(creator().devToast()));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo puts A first again", groups().get(0).id().equals(gidA) && groups().get(1).id().equals(gidB), order()));
        add(2, () -> check("drag A below B", creator().devDragToAt("Group: " + nameA, "Group: " + nameB, 0.9), "no header rows"));
        add(4, () -> check("A moved after B", groups().get(0).id().equals(gidB) && groups().get(1).id().equals(gidA), order()));
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo again", groups().get(0).id().equals(gidA) && groups().get(1).id().equals(gidB), order()));
        add(2, () -> check("drag A onto itself", creator().devDragToAt("Group: " + nameA, "Group: " + nameA, 0.5), "no header rows"));
        add(4, () -> check("dropping on itself changes nothing", groups().get(0).id().equals(gidA) && groups().get(1).id().equals(gidB), order()));
        add(2, () -> check("drag A onto an ungrouped part", creator().devDragToAt("Group: " + nameA, "Part: " + layer(0).shortName(), 0.5),
                "no rows"));
        add(4, () -> check("an ungrouped part row sends the group to the end", groups().get(0).id().equals(gidB) && groups().get(1).id().equals(gidA), order()));
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the last move", groups().get(0).id().equals(gidA) && groups().get(1).id().equals(gidB), order()));
        add(2, () -> check("drag B above A for the save", creator().devDragToAt("Group: " + nameB, "Group: " + nameA, 0.1), "no header rows"));
        add(4, () -> check("B first for the save", groups().get(0).id().equals(gidB), order()));

        // ---- root sliders and reveal ----
        add(2, () -> creator().devSelectRoot());
        add(6, () -> check("root drawer shows Size and Range", creator().devNumberSliders("Range") >= 1, "Range=" + creator().devNumberSliders("Range")));
        typed("root X", "X", 0, "-2", () -> spec().offsetX(), -2.0, false, true);
        typed("root Size", "Size", 0, "3", () -> spec().scale(), 3.0, false, false);
        typed("root Range", "Range", 0, "24", () -> spec().renderDistance(), 24.0, false, true);
        add(2, () -> check("reveal chip", creator().devClick("Appears with a rise", 0), "no chip"));
        add(6, () -> check("reveal sliders show", creator().devNumberSliders("Radius") >= 1 && creator().devNumberSliders("Ease") >= 1,
                "Radius=" + creator().devNumberSliders("Radius") + " Ease=" + creator().devNumberSliders("Ease")));
        typed("reveal Radius", "Radius", 0, "12", () -> spec().appearRadius(), 12.0, false, false);
        typed("reveal Ease", "Ease", 0, "2.5", () -> spec().appearSeconds(), 2.5, false, true);

        // ---- layout: Ungroup fits and the box looks right at every GUI scale ----
        add(2, () -> creator().devSelectLayer(2));
        add(4, () -> HologramCreatorScreen.devDrawer(true));
        fitsAt(2, "layout");
        fitsAt(3, "layout");
        fitsAt(4, "layout");
        add(2, () -> guiScale(2));

        // ---- Done, then the server's spec ----
        add(6, () -> {
            clientSummary = summary(spec());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramTypedCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server has the typed root range", server.contains("range=24"), server);
            check("server has the typed reveal", server.contains("reveal=12.0/2.5"), server);
            check("server has the reordered groups", server.indexOf(nameB) >= 0 && server.indexOf(nameB) < server.indexOf(nameA), server);
        });
        add(30, () -> shot("typed-world.png"));
        add(2, HologramTypedCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("typed edits: " + typedCount + ", passes " + passes + ", failures " + failures);
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-typed-check.txt"), REPORT);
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
        LOG.info("HologramTypedCheck {}", line);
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
            LOG.error("HologramTypedCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-typedcheck";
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

    private HologramTypedCheck() {
    }
}
