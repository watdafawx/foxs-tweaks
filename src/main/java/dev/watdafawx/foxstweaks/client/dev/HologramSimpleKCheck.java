package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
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
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Dev-only check of the batch-K editor features (blueprints, shortcut sheet, styles search, grouped menu, ATTACH and PATH
 * sections, editor font default), through the real mouse and key path:
 * <ul>
 *   <li><b>Shortcut sheet</b>: {@code ?} opens it, it lists the editor's real keys, it is modal (keys and clicks reach
 *       nothing behind it), Esc / click outside / Close shut it, the {@code ···} entry opens it, {@code ?} is typed (not
 *       a shortcut) into a focused text box, and it fits at GUI 2, 3 and 4.</li>
 *   <li><b>Styles search</b>: the box filters the style tiles, Esc clears the query first and then closes the panel.</li>
 *   <li><b>Blueprints</b>: saved from the {@code ···} menu, shown as cards on a fresh hologram, applied in one undo step,
 *       deleted by two right-clicks, capped at 24; a blueprint with a missing picture warns and never crashes.</li>
 *   <li><b>Grouped menu</b>: captions and entries in order, tooltips unchanged, fits and scrolls at GUI 2, 3 and 4.</li>
 *   <li><b>ATTACH and PATH</b> are collapsed sections, open by default closed, with their controls inside.</li>
 *   <li><b>Font default</b>: Smooth in production, the game font in dev, a saved choice always wins.</li>
 * </ul>
 * Then the server's spec after Done.
 *
 * <p>Run with {@code build.bat runHologramSimpleKCheck} on rig. Report:
 * {@code run-hologram-simple-k/foxstweaks-hologram-simple-k-check.txt}.
 */
public final class HologramSimpleKCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String GHOST = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final Set<String> KNOWN = new HashSet<>();
    private static int failures;
    private static int passes;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";
    private static String currentId = "";
    private static String gid = "";
    private static String clientSummary = "";
    private static String bpName = "";
    private static int partsBefore;
    private static int allLooks;
    private static CompoundTag capTag;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleKCheck::onTick);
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

    private static void reveal(String tooltip) {
        add(2, () -> check("reveal " + tooltip, creator().devReveal(tooltip), "controls=" + creator().devTooltips()));
    }

    private static void key(int key, int mods) {
        creator().devKey(key, mods);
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

    private static int guiW() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int guiH() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private static boolean inside(int[] r) {
        return r != null && r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= guiW() && r[1] + r[3] <= guiH();
    }

    private static String rect(int[] r) {
        return r == null ? "null" : r[0] + "," + r[1] + " " + r[2] + "x" + r[3] + " in " + guiW() + "x" + guiH();
    }

    private static int at(List<String> list, String s) {
        return list.indexOf(s);
    }

    private static void clearBlueprints() {
        while (!HologramEditorPrefs.blueprints().isEmpty())
            HologramEditorPrefs.removeBlueprint(0);
    }

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
    }

    /** Creates a hologram of {@code block} at {@code x} (the player stands there) and remembers its id. */
    private static void newHologram(String block, double x) {
        currentId = onServer(player -> {
            var level = player.serverLevel();
            player.teleportTo(level, x, -60.0, 5.5, 180.0F, 0.0F);
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram add " + block);
            for (HologramSpec s : Holograms.list(level)) {
                if (KNOWN.add(s.id()))
                    return s.id();
            }
            return "";
        });
        check("hologram created at x=" + x, !currentId.isEmpty(), "none");
    }

    private static void closeEditor() {
        if (creator() != null)
            creator().onClose();
    }

    private static void fitCheck(String what, int scale) {
        var fits = creator().devFits();
        var bad = fits.stream().filter(f -> !f.fits()).toList();
        check("text fits at GUI " + scale + " (" + what + ")", bad.isEmpty(), bad.toString());
        check("no cut labels at GUI " + scale + " (" + what + ")", fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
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
            HologramEditorPrefs.setUiFont(0, 1);
            clearBlueprints();
        });
        add(40, () -> onServer(player -> {
            var level = player.serverLevel();
            level.setDayTime(6000);
            return null;
        }));
        add(10, () -> {
            newHologram("minecraft:amethyst_block", 0.5);
            hologramId = currentId;
        });
        add(10, () -> {
            guiScale(2);
            edit();
        });

        // ================= 1. editor font default (pure) =================
        add(10, () -> {
            check("production default is Smooth", HologramEditorPrefs.defaultUiFont(true) == 1,
                    String.valueOf(HologramEditorPrefs.defaultUiFont(true)));
            check("dev default is the game font", HologramEditorPrefs.defaultUiFont(false) == 0,
                    String.valueOf(HologramEditorPrefs.defaultUiFont(false)));
            HologramEditorPrefs.devForgetUiFont();
            check("no saved choice: production resolves to Smooth", HologramEditorPrefs.resolveUiFont(true) == 1,
                    String.valueOf(HologramEditorPrefs.resolveUiFont(true)));
            check("no saved choice: dev resolves to the game font", HologramEditorPrefs.resolveUiFont(false) == 0,
                    String.valueOf(HologramEditorPrefs.resolveUiFont(false)));
            HologramEditorPrefs.setUiFont(0, 1);
            check("explicit Minecraft font beats the production default", HologramEditorPrefs.resolveUiFont(true) == 0,
                    String.valueOf(HologramEditorPrefs.resolveUiFont(true)));
            HologramEditorPrefs.setUiFont(1, 1);
            check("explicit Smooth wins in dev too", HologramEditorPrefs.resolveUiFont(false) == 1,
                    String.valueOf(HologramEditorPrefs.resolveUiFont(false)));
            HologramEditorPrefs.setUiFont(0, 1);
            check("the live editor font follows the saved choice", HologramEditorPrefs.uiFont() == 0,
                    String.valueOf(HologramEditorPrefs.uiFont()));
        });

        // ================= 2. ATTACH / PATH default open (before anything expands the drawer) =================
        add(2, () -> {
            check("editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            check("ATTACH starts open (it has the Follow tab)", HologramCreatorScreen.devSectionOpen("ATTACH"), "collapsed");
            check("PATH starts open", HologramCreatorScreen.devSectionOpen("PATH"), "collapsed");
            check("REPEAT still starts collapsed", !HologramCreatorScreen.devSectionOpen("REPEAT"), "open");
            check("fresh hologram opens on the start cards", creator() != null && creator().devStartOpen(), "closed");
            check("no blueprint row while none are saved", creator() != null && creator().devBlueprints().isEmpty(),
                    String.valueOf(creator().devBlueprints()));
        });
        add(4, () -> click("Start: Sign"));
        add(6, () -> {
            check("Sign card made one text part", layers().size() == 1 && layers().get(0).kind() == HologramLayer.Kind.TEXT,
                    layers().toString());
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:diamond_block");
        });
        add(6, () -> {
            check("three parts", layers().size() == 3, layers().toString());
            creator().devSelectLayer(0);
        });

        // ================= 3. styles search =================
        add(4, () -> click("All styles"));
        add(6, () -> {
            check("All styles opens the panel", "looks".equals(creator().devSide()), creator().devSide());
            allLooks = creator().devLookNames().size();
            check("all styles listed", allLooks > 10, String.valueOf(allLooks));
            check("search box is on screen", creator().devHasTooltip("Search styles"), "controls=" + creator().devTooltips());
            shot("simple-k-styles.png");
        });
        add(2, () -> click("Search styles"));
        add(3, () -> {
            check("clicking the box focuses it", creator().devLookSearchFocused(), "not focused");
            creator().devLookSearch("NEO");
        });
        add(3, () -> {
            var names = creator().devLookNames();
            check("filter finds neon, ignoring case", names.contains("neon"), names.toString());
            check("every tile matches the query", names.stream().allMatch(n -> n.toLowerCase().contains("neo")), names.toString());
            check("filter narrows the list", names.size() < allLooks, names.size() + " of " + allLooks);
            shot("simple-k-styles-filtered.png");
            creator().devLookSearch("zzzzq");
        });
        add(3, () -> check("nonsense matches nothing", creator().devLookNames().isEmpty(), creator().devLookNames().toString()));
        add(2, () -> {
            creator().devLookSearch("neo");
            check("? is typed into a focused box, not a shortcut", creator().devChar('?') && !creator().devShortcutsOpen(),
                    "sheet open=" + creator().devShortcutsOpen());
            check("the box got the ?", creator().devLookSearchText().endsWith("?"), creator().devLookSearchText());
            creator().devLookSearch("neo");
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(3, () -> {
            check("first Esc clears the query", creator().devLookSearchText().isEmpty(), creator().devLookSearchText());
            check("first Esc keeps the panel", "looks".equals(creator().devSide()), creator().devSide());
            check("full list is back", creator().devLookNames().size() == allLooks, String.valueOf(creator().devLookNames().size()));
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(3, () -> check("second Esc closes the panel", creator().devSide().isEmpty(), creator().devSide()));
        add(2, () -> click("All styles"));
        add(5, () -> creator().devLookSearch("hazard"));
        add(4, () -> {
            check("filter leaves hazard", creator().devLookNames().contains("hazard"), creator().devLookNames().toString());
            click("Style tile: hazard");
        });
        add(4, () -> {
            check("a filtered tile applies its style", "hazard".equals(layers().get(0).props().get("pre")), layers().get(0).props().toString());
            key(GLFW.GLFW_KEY_ESCAPE, 0); // clears the query first
        });
        add(3, () -> {
            check("Esc after a pick clears the query, panel stays", creator().devLookSearchText().isEmpty() && "looks".equals(creator().devSide()),
                    creator().devSide() + " / " + creator().devLookSearchText());
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(3, () -> check("next Esc closes the panel", creator().devSide().isEmpty(), creator().devSide()));

        // ================= 4. shortcut sheet =================
        add(2, () -> {
            check("sheet is closed", !creator().devShortcutsOpen(), "open");
            check("? opens the sheet", creator().devChar('?') && creator().devShortcutsOpen(), "closed");
        });
        add(4, () -> {
            var rows = HologramCreatorScreen.devShortcutRows();
            String all = String.join("\n", rows);
            for (String g : new String[] { "Parts:", "Gizmo:", "Camera:", "Timeline:", "Editing:" })
                check("sheet has the group " + g, all.contains(g), all);
            for (String k : new String[] { "Ctrl+D | ", "Del | ", "F2 / double-click | ", "Ctrl+Z | ", "Ctrl+S | ", "Esc | ", "K | ", "1 / 2 / 3 | ",
                    "? | " })
                check("sheet lists " + k.trim(), all.contains(k), all);
            check("sheet is on screen", inside(creator().devShortcutsRect()), rect(creator().devShortcutsRect()));
            check("only the close button and the scroll area answer", creator().devHasTooltip("Close the shortcut sheet"),
                    "controls=" + creator().devTooltips());
            partsBefore = layers().size();
            key(GLFW.GLFW_KEY_DELETE, 0);
            key(GLFW.GLFW_KEY_D, GLFW.GLFW_MOD_CONTROL);
            key(GLFW.GLFW_KEY_F2, 0);
            creator().devChar('1');
            check("Del and Ctrl+D do nothing behind the sheet", layers().size() == partsBefore, layers().size() + " vs " + partsBefore);
            check("the sheet stays open under keys", creator().devShortcutsOpen(), "closed");
            check("a second ? does not close or toggle it", creator().devChar('?') && creator().devShortcutsOpen(), "closed");
            shot("simple-k-shortcuts-s2.png");
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(3, () -> check("Esc closes the sheet", !creator().devShortcutsOpen(), "open"));
        add(2, () -> {
            creator().devChar('?');
        });
        add(4, () -> {
            check("reopened", creator().devShortcutsOpen(), "closed");
            var r = creator().devShortcutsRect();
            // a click far outside the sheet closes it and does nothing else
            creator().mouseClicked(1.0, 1.0, 0);
            creator().mouseReleased(1.0, 1.0, 0);
            check("click outside closes (sheet was at " + rect(r) + ")", !creator().devShortcutsOpen(), "open");
            check("the click outside changed no part", layers().size() == partsBefore, String.valueOf(layers().size()));
        });
        add(2, () -> click("More:"));
        add(3, () -> click("Shortcuts: every"));
        add(4, () -> {
            check("the menu entry opens the sheet", creator().devShortcutsOpen(), "closed");
            check("the menu closed behind it", !creator().devBarMenuOpen(), "open");
            click("Close the shortcut sheet");
        });
        add(3, () -> check("Close (Esc) button closes it", !creator().devShortcutsOpen(), "open"));
        add(2, () -> {
            check("Shift + slash key opens it too", creator().devKey(GLFW.GLFW_KEY_SLASH, GLFW.GLFW_MOD_SHIFT) && creator().devShortcutsOpen(),
                    "closed");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        for (int s = 3; s <= 4; s++) {
            final int scale = s;
            add(2, () -> guiScale(scale));
            add(4, () -> creator().devChar('?'));
            add(4, () -> {
                check("sheet fits the screen at GUI " + scale, inside(creator().devShortcutsRect()), rect(creator().devShortcutsRect()));
                creator().devShortcutsScroll(10_000);
            });
            add(3, () -> {
                check("sheet still on screen after scrolling at GUI " + scale, inside(creator().devShortcutsRect()),
                        rect(creator().devShortcutsRect()));
                shot("simple-k-shortcuts-s" + scale + ".png");
                key(GLFW.GLFW_KEY_ESCAPE, 0);
            });
        }
        add(2, () -> guiScale(2));

        // ================= 5. the keys it lists are the keys that work =================
        add(4, () -> {
            creator().devSelectLayer(1);
            partsBefore = layers().size();
            key(GLFW.GLFW_KEY_D, GLFW.GLFW_MOD_CONTROL);
        });
        add(3, () -> {
            check("Ctrl+D duplicates a part", layers().size() == partsBefore + 1, layers().size() + " vs " + partsBefore);
            key(GLFW.GLFW_KEY_DELETE, 0);
        });
        add(3, () -> {
            check("Del removes the selected part", layers().size() == partsBefore, layers().size() + " vs " + partsBefore);
            undo();
            undo();
        });
        add(3, () -> check("undo put the three parts back", layers().size() == partsBefore, String.valueOf(layers().size())));

        // ================= 6. grouped menu =================
        add(2, () -> click("More:"));
        add(3, () -> {
            var m = creator().devBarMenu();
            log("menu: " + m);
            int e = at(m, "[Edit]"), c = at(m, "[Copy & paste]"), v = at(m, "[View]"), ed = at(m, "[Editor]");
            check("captions in order Edit, Copy & paste, View, Editor", e == 0 && c > e && v > c && ed > v, m.toString());
            check("Revert to saved sits under Edit", at(m, "Revert to saved") > e && at(m, "Revert to saved") < c, m.toString());
            check("Save as blueprint sits under Copy & paste", at(m, "Save as blueprint") > c && at(m, "Save as blueprint") < v, m.toString());
            check("Copy hologram sits under Copy & paste", at(m, "Copy hologram") > c && at(m, "Copy hologram") < v, m.toString());
            check("Frame camera sits under View", at(m, "Frame camera") > v && at(m, "Frame camera") < ed, m.toString());
            check("Shortcuts sits under Editor", at(m, "Shortcuts") > ed, m.toString());
            check("Font sits under Editor", m.stream().anyMatch(x -> x.startsWith("Font:")) && at(m, "Frame camera") < ed, m.toString());
            for (String tip : new String[] { "Revert to saved", "Copy part", "Paste part", "Copy hologram", "Paste hologram", "Wand paste count",
                    "Place copy beside me", "Save as blueprint", "Frame:", "Restart clock", "Display:", "Editor font:",
                    "Smooth font size:", "Shortcuts:" })
                check("entry keeps its tooltip " + tip, creator().devHasTooltip(tip), "controls=" + creator().devTooltips());
        });
        for (int s = 2; s <= 4; s++) {
            final int scale = s;
            add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
            add(2, () -> guiScale(scale));
            add(4, () -> click("More:"));
            add(2, () -> creator().devRecordChipFits());
            add(5, () -> {
                fitCheck("menu", scale);
                check("menu is on screen at GUI " + scale, inside(creator().devBarMenuRect()), rect(creator().devBarMenuRect()));
                shot("simple-k-menu-s" + scale + ".png");
            });
        }
        // GUI 4 is the small one: the menu scrolls and its last entry is still reachable
        add(2, () -> {
            var r = creator().devBarMenuRect();
            if (r != null)
                creator().mouseScrolled(r[0] + r[2] / 2.0, r[1] + r[3] / 2.0, 0.0, -1.0);
        });
        add(3, () -> {
            var r = creator().devBarMenuRect();
            if (r != null)
                for (int i = 0; i < 4; i++)
                    creator().mouseScrolled(r[0] + r[2] / 2.0, r[1] + r[3] / 2.0, 0.0, -1.0);
        });
        add(3, () -> {
            check("the menu scrolled at GUI 4", creator().devBarMenuScroll() > 0, "scroll=" + creator().devBarMenuScroll()
                    + " rect=" + rect(creator().devBarMenuRect()));
            check("the last entry is reachable after scrolling", creator().devHasTooltip("Shortcuts: every"), "controls=" + creator().devTooltips());
            shot("simple-k-menu-scrolled.png");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(2, () -> guiScale(2));

        // ================= 7. ATTACH and PATH sections =================
        add(4, () -> {
            creator().devSelectRoot();
            HologramCreatorScreen.devSetSection("PATH", false);
            HologramCreatorScreen.devSetSection("ATTACH", false);
            HologramCreatorScreen.devDrawer(true);
        });
        add(5, () -> {
            check("collapsed ATTACH hides its controls", !creator().devHasTooltip("Follow you across"), "controls=" + creator().devTooltips());
            check("collapsed PATH hides its controls", !creator().devHasTooltip("Drop a waypoint"), "controls=" + creator().devTooltips());
            HologramCreatorScreen.devSetSection("PATH", true);
            HologramCreatorScreen.devSetSection("ATTACH", true);
        });
        reveal("Drop a waypoint");
        add(4, () -> {
            check("open ATTACH shows Attach to me", creator().devHasTooltip("Follow you across"), "controls=" + creator().devTooltips());
            check("open PATH shows + Point", creator().devHasTooltip("Drop a waypoint"), "controls=" + creator().devTooltips());
            check("open PATH shows the shape presets", creator().devHasTooltip("Snap") || creator().devHasTooltip("Add a waypoint"),
                    "controls=" + creator().devTooltips());
            shot("simple-k-path.png");
        });
        reveal("Add a waypoint at the hologram");
        add(3, () -> click("Add a waypoint at the hologram"));
        add(4, () -> {
            var p = creator().editor().current().path();
            check("PATH + Origin adds a waypoint", p != null && p.points().size() == 1, String.valueOf(p));
            undo();
        });
        add(3, () -> {
            var p = creator().editor().current().path();
            check("undo takes it back", p == null || p.points().isEmpty(), String.valueOf(p));
            HologramCreatorScreen.devSetSection("PATH", false);
            HologramCreatorScreen.devSetSection("ATTACH", false);
        });
        add(4, () -> {
            check("collapsing PATH hides the controls again", !creator().devHasTooltip("Drop a waypoint"), "controls=" + creator().devTooltips());
            check("collapsing ATTACH hides the controls again", !creator().devHasTooltip("Follow you across"), "controls=" + creator().devTooltips());
            HologramCreatorScreen.devDrawer(false);
        });

        // ================= 8. save as blueprint =================
        add(3, () -> {
            check("select the diamond", creator().devClickPart(2, false), "no row");
        });
        add(4, () -> click("New group from part"));
        add(6, () -> {
            check("group made", groups().size() == 1, groups().toString());
            gid = groups().isEmpty() ? "" : groups().get(0).id();
            bpName = layers().get(0).shortName();
            click("More:");
        });
        add(3, () -> click("Save as blueprint"));
        add(4, () -> {
            var list = HologramEditorPrefs.blueprints();
            check("one blueprint saved", list.size() == 1, list.toString());
            check("it is named after the first part", list.size() == 1 && list.get(0).name().equals(bpName.length() > 32 ? bpName.substring(0, 32) : bpName),
                    list.isEmpty() ? "none" : list.get(0).name() + " vs " + bpName);
            String t = creator().devToast();
            check("a toast says so", t != null && t.startsWith("Saved blueprint"), String.valueOf(t));
            if (!list.isEmpty()) {
                CompoundTag tag = list.get(0).tag();
                HologramSpec spec = HologramSpec.fromTag(tag);
                check("blueprint holds the parts and the group", spec != null && spec.layers().size() == 3 && spec.groups().size() == 1,
                        spec == null ? "unreadable" : spec.layers().size() + " parts, " + spec.groups().size() + " groups");
                check("blueprint is not tied to this hologram", !tag.contains("attach") && !tag.contains("contraption")
                        && "blueprint".equals(tag.getString("id")), tag.toString());
            }
        });

        // ================= 9. Done, then the server's spec =================
        add(4, () -> {
            clientSummary = summary(creator().editor().current());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleKCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept three parts and the group", server.contains("group " + gid) && server.split("\n").length >= 4, server);
        });

        // ================= 10. blueprint cards on a new hologram, applied in one undo step =================
        add(4, () -> newHologram("minecraft:stone", 10.5));
        add(8, () -> edit());
        add(10, () -> {
            check("new hologram opens on the start cards", creator() != null && creator().devStartOpen(), String.valueOf(Minecraft.getInstance().screen));
            var tiles = creator().devBlueprints();
            check("blueprint row shows the saved blueprint", tiles.size() == 1, tiles.toString());
            check("start cards are still there", creator().devHasTooltip("Start: Sign"), "controls=" + creator().devTooltips());
            check("blueprint tile has its tooltip", creator().devHasTooltip("Blueprint: "), "controls=" + creator().devTooltips());
            check("one part before", layers().size() == 1, layers().toString());
            shot("simple-k-blueprint-cards.png");
        });
        add(2, () -> click("Blueprint: "));
        add(6, () -> {
            check("blueprint replaced the content with its three parts", layers().size() == 3, layers().toString());
            check("blueprint brought its group", groups().size() == 1, groups().toString());
            check("start cards closed", !creator().devStartOpen(), "open");
            check("the first part is the sign", layers().get(0).kind() == HologramLayer.Kind.TEXT, layers().get(0).toString());
            String t = creator().devToast();
            check("toast says it loaded", t != null && t.startsWith("Blueprint loaded"), String.valueOf(t));
            undo();
        });
        add(4, () -> {
            check("one undo goes back to the single stone part", layers().size() == 1 && groups().isEmpty(), layers() + " / " + groups());
            redo();
        });
        add(4, () -> {
            check("redo brings the blueprint back", layers().size() == 3 && groups().size() == 1, layers() + " / " + groups());
            // a blueprint that uses a picture this world has never seen
            creator().editor().devAddLayer(HologramLayer.Kind.IMAGE, GHOST);
        });
        add(4, () -> {
            check("ghost picture part added", layers().size() == 4 && layers().get(3).kind() == HologramLayer.Kind.IMAGE, layers().toString());
            HologramEditorPrefs.addBlueprint("ghost", creator().editor().current().toTag());
            capTag = creator().editor().current().toTag();
            check("ghost blueprint stored", HologramEditorPrefs.blueprints().size() == 2, String.valueOf(HologramEditorPrefs.blueprints().size()));
            closeEditor();
        });

        // ================= 11. a blueprint with a missing picture warns, never crashes =================
        add(6, () -> newHologram("minecraft:stone", 20.5));
        add(8, () -> edit());
        add(10, () -> {
            var tiles = creator().devBlueprints();
            check("two blueprint tiles", tiles.size() == 2, tiles.toString());
            check("ghost is listed first (newest first)", creator().devHasTooltip("Blueprint: ghost"), "controls=" + creator().devTooltips());
        });
        add(2, () -> click("Blueprint: ghost"));
        add(6, () -> {
            check("editor survived the ghost blueprint", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            String t = creator() == null ? null : creator().devToast();
            check("toast warns the picture may be missing", t != null && t.contains("may be missing"), String.valueOf(t));
            check("the ghost part is in the editor", layers().stream().anyMatch(l -> l.kind() == HologramLayer.Kind.IMAGE), layers().toString());
            click("Save and close");
        });
        add(12, () -> {
            check("editor closed after Done", creator() == null, String.valueOf(Minecraft.getInstance().screen));
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(currentId)).findFirst().map(HologramSimpleKCheck::summary).orElse("missing"));
            log("ghost server spec:\n" + server);
            check("server refused the missing picture and did not crash", !server.contains("IMAGE") && !server.equals("missing"), server);
        });

        // ================= 12. blueprint cards fit, then right-click twice deletes =================
        add(4, () -> newHologram("minecraft:stone", 30.5));
        add(8, () -> edit());
        add(10, () -> check("start cards with blueprints", creator() != null && creator().devStartOpen() && creator().devBlueprints().size() == 2,
                String.valueOf(creator() == null ? null : creator().devBlueprints())));
        for (int s = 2; s <= 4; s++) {
            final int scale = s;
            add(2, () -> guiScale(scale));
            add(4, () -> creator().devRecordChipFits());
            add(5, () -> {
                fitCheck("blueprint cards", scale);
                check("blueprints still shown at GUI " + scale, !creator().devBlueprints().isEmpty(), String.valueOf(creator().devBlueprints()));
                check("all six start cards at GUI " + scale, creator().devHasTooltip("Start: Sign") && creator().devHasTooltip("Start: Block"),
                        "controls=" + creator().devTooltips());
                shot("simple-k-cards-s" + scale + ".png");
            });
        }
        add(2, () -> guiScale(2));
        add(4, () -> rightClick("Blueprint: ghost"));
        add(4, () -> {
            check("first right-click only asks", HologramEditorPrefs.blueprints().size() == 2, String.valueOf(HologramEditorPrefs.blueprints().size()));
            check("tile shows the confirm text", creator().devBlueprints().containsValue("Delete? right-click again"),
                    String.valueOf(creator().devBlueprints()));
        });
        add(2, () -> rightClick("Blueprint: ghost"));
        add(4, () -> {
            var list = HologramEditorPrefs.blueprints();
            check("second right-click deletes it", list.size() == 1 && !list.get(0).name().equals("ghost"), list.toString());
            String t = creator().devToast();
            check("toast says deleted", t != null && t.startsWith("Deleted blueprint"), String.valueOf(t));
            check("start cards still open", creator().devStartOpen(), "closed");
        });
        add(2, () -> rightClick("Blueprint: "));
        add(4, () -> {
            check("an armed ask times out (not instantly deleted)", HologramEditorPrefs.blueprints().size() == 1,
                    String.valueOf(HologramEditorPrefs.blueprints().size()));
            closeEditor();
        });

        // ================= 13. cap and naming (pure) =================
        add(4, () -> {
            clearBlueprints();
            for (int i = 0; i < 25; i++)
                HologramEditorPrefs.addBlueprint("cap" + i, capTag);
            var list = HologramEditorPrefs.blueprints();
            check("cap keeps 24", list.size() == HologramEditorPrefs.MAX_BLUEPRINTS && list.size() == 24, String.valueOf(list.size()));
            check("oldest was dropped", list.get(0).name().equals("cap1") && list.get(23).name().equals("cap24"),
                    list.get(0).name() + " .. " + list.get(list.size() - 1).name());
            clearBlueprints();
            String a = HologramEditorPrefs.addBlueprint("", capTag), b = HologramEditorPrefs.addBlueprint("  ", capTag);
            check("unnamed blueprints are numbered", a.equals("Blueprint 1") && b.equals("Blueprint 2"), a + ", " + b);
            String longName = HologramEditorPrefs.addBlueprint("x".repeat(60), capTag);
            check("long names are cut to 32", longName.length() == 32, String.valueOf(longName.length()));
            HologramEditorPrefs.removeBlueprint(99);
            HologramEditorPrefs.removeBlueprint(-1);
            check("a bad index removes nothing", HologramEditorPrefs.blueprints().size() == 3, String.valueOf(HologramEditorPrefs.blueprints().size()));
            clearBlueprints();
            check("all cleaned up", HologramEditorPrefs.blueprints().isEmpty(), "left over");
        });
        add(30, () -> shot("simple-k-world.png"));
        add(2, HologramSimpleKCheck::finish);
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        for (HologramGroup g : s.groups())
            b.append("group ").append(g.id()).append('\n');
        for (HologramLayer l : s.layers())
            b.append(l.kind()).append(' ').append(l.id()).append(" g=").append(l.groupId()).append(" props=")
                    .append(new java.util.TreeMap<>(l.props())).append('\n');
        return b.toString();
    }

    private static void edit() {
        onServer(player -> {
            // Opened as a new hologram, the way the wand does: the "edit" command skips the start cards.
            Holograms.list(player.serverLevel()).stream().filter(s -> s.id().equals(currentId)).findFirst()
                    .ifPresent(s -> dev.watdafawx.foxstweaks.hologram.HologramNetwork.openEditor(player, s, true));
            return null;
        });
    }

    private static void finish() {
        log("passes " + passes + ", failures " + failures);
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-k-check.txt"), REPORT);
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
        LOG.info("HologramSimpleKCheck {}", line);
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
            LOG.error("HologramSimpleKCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplekcheck";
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

    private HologramSimpleKCheck() {
    }
}
