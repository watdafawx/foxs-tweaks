package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.HologramTimelinePlayer;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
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
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;

/**
 * Dev-only check of hologram groups in the simple Creator: make a group from two parts through the real "+ Group" and
 * "Into" buttons, rename it by double-clicking its header, hide/show and solo it, ungroup a part and drag it back onto
 * the header, reorder inside the group by dragging, move/size the group and give it effects through its drawer and dock,
 * key it on the timeline (pose and visibility, checked through {@link HologramTimelineEval#group}), delete it keeping
 * its parts and undo that, hit the group cap, then save and compare the server's groups, layer group ids and timeline.
 * Screenshots at GUI scale 2, 3 and 4 and with many parts.
 *
 * <p>Run with {@code build.bat runHologramGroupsCheck} on rig. Report:
 * {@code run-hologram-groups/foxstweaks-hologram-groups-check.txt}.
 */
public final class HologramGroupsCheck {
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
    private static String gid = "";
    private static String name1 = "", name2 = "";
    private static String clientGroups = "", clientGroupIds = "", clientTimeline = "";

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramGroupsCheck::onTick);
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

    private static String gname() {
        HologramGroup g = group(gid);
        return g == null ? "?" : g.name();
    }

    private static String groupIds() {
        return layers().stream().map(l -> l.shortName() + "=" + l.groupId()).toList().toString();
    }

    private static int indexOf(String name) {
        var l = layers();
        for (int i = 0; i < l.size(); i++)
            if (l.get(i).shortName().equals(name))
                return i;
        return -1;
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

    private static HologramTimeline tl() {
        var c = creator();
        return c == null ? null : c.devTimeline();
    }

    @Nullable
    private static HologramTimeline.Track track(HologramTimeline tl, HologramTimeline.TargetKind kind, String id,
                                                HologramTimeline.Prop prop) {
        if (tl == null)
            return null;
        for (HologramTimeline.Track t : tl.tracks())
            if (t.target() == kind && t.id().equals(id) && t.prop() == prop)
                return t;
        return null;
    }

    private static int groupTracks(String id) {
        HologramTimeline t = tl();
        int n = 0;
        if (t != null)
            for (HologramTimeline.Track tr : t.tracks())
                if (tr.target() == HologramTimeline.TargetKind.GROUP && tr.id().equals(id))
                    n++;
        return n;
    }

    /** The group's evaluated value of {@code prop} at clip time {@code t}, as the renderer reads it. */
    private static float evalGroup(HologramTimeline.Prop prop, double t) {
        var c = creator();
        if (c == null)
            return Float.NaN;
        var spec = c.editor().current();
        HologramTimeline tl = spec.timeline();
        if (tl == null)
            return Float.NaN;
        int gi = -1;
        for (int i = 0; i < spec.groups().size(); i++)
            if (spec.groups().get(i).id().equals(gid))
                gi = i;
        if (gi < 0)
            return Float.NaN;
        HologramTimelineEval.evaluate(tl, spec.groups(), spec.layers(), t);
        return HologramTimelineEval.group(tl, gi, prop);
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && c.devDrag("Scrub", seconds / len), "no ruler");
    }

    private static void fitsAt(int scale, String tag) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + tag + ")", bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("groups-" + tag + "-s" + scale + ".png");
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
            check("three parts", layers().size() == 3, groupIds());
            name1 = layers().get(1).shortName();
            name2 = layers().get(2).shortName();
            log("parts " + layers().get(0).shortName() + ", " + name1 + ", " + name2);
            check("part names differ", !name1.equals(name2) && !name1.equals(layers().get(0).shortName()), name1 + "/" + name2);
            check("no groups at the start", groups().isEmpty(), groups().toString());
        });

        // ---- a group from two parts ----
        add(2, () -> creator().devSelectLayer(1));
        add(4, () -> click("New group from part"));
        add(4, () -> {
            check("+ Group makes one group", groups().size() == 1, groups().toString());
            gid = groups().isEmpty() ? "" : groups().get(0).id();
            check("the part joined it", layers().get(1).groupId().equals(gid), groupIds());
            check("the new group is selected", gid.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
            check("toast names the group", String.valueOf(creator().devToast()).startsWith("New group"), String.valueOf(creator().devToast()));
        });
        add(2, () -> creator().devSelectLayer(2));
        add(4, () -> click("Move into group: cycle"));
        add(4, () -> {
            check("Into moves the second part in", layers().get(2).groupId().equals(gid), groupIds());
            check("the first part stays ungrouped", layers().get(0).groupId().isEmpty(), groupIds());
            shot("groups-s2-made.png");
        });
        add(2, () -> creator().devClick("Move into group: cycle", 1));
        add(4, () -> check("right-click Into goes back to ungrouped", layers().get(2).groupId().isEmpty(), groupIds()));
        add(2, () -> click("Move into group: cycle"));
        add(4, () -> check("Into again", layers().get(2).groupId().equals(gid), groupIds()));

        // ---- rename by double-clicking the header ----
        add(10, () -> {
            click("Group: " + gname());
            click("Group: " + gname());
        });
        add(4, () -> check("double-click starts the rename box", creator().devRenaming(), "not renaming"));
        add(2, () -> creator().devTypeRename("Towers"));
        add(4, () -> {
            check("rename through the box", "Towers".equals(gname()), gname());
            check("rename box closed", !creator().devRenaming(), "still open");
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the rename", !"Towers".equals(gname()), gname()));
        add(2, () -> creator().editor().redo());
        add(4, () -> check("redo the rename", "Towers".equals(gname()), gname()));
        add(10, () -> click("Rename group: Towers"));
        add(4, () -> check("the pencil starts the rename too", creator().devRenaming(), "not renaming"));
        add(2, () -> creator().keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0));
        add(4, () -> check("Esc cancels the rename", !creator().devRenaming() && "Towers".equals(gname()), gname()));

        // ---- hide/show and solo ----
        add(2, () -> click("Hide group: Towers"));
        add(4, () -> {
            HologramGroup g = group(gid);
            check("hide the group", g != null && !g.visible(), String.valueOf(g));
            shot("groups-s2-hidden.png");
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo hide", group(gid) != null && group(gid).visible(), String.valueOf(group(gid))));
        add(2, () -> click("Hide group: Towers"));
        add(4, () -> click("Show group: Towers"));
        add(4, () -> check("show the group again", group(gid) != null && group(gid).visible(), String.valueOf(group(gid))));
        add(2, () -> click("Solo group: Towers"));
        add(4, () -> {
            check("solo the group", creator().devGroupSoloed(gid), "not soloed");
            shot("groups-s2-solo.png");
        });
        add(2, () -> click("Solo group off: Towers"));
        add(4, () -> check("solo off", !creator().devGroupSoloed(gid), "still soloed"));

        // ---- ungroup and drag back in ----
        add(2, () -> creator().devSelectLayer(indexOf(name2)));
        add(4, () -> click("Ungroup part"));
        add(4, () -> {
            check("Ungroup takes the part out", layers().get(indexOf(name2)).groupId().isEmpty(), groupIds());
            check("Ungroup toast", String.valueOf(creator().devToast()).startsWith("Ungrouped"), String.valueOf(creator().devToast()));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo ungroup", layers().get(indexOf(name2)).groupId().equals(gid), groupIds()));
        add(2, () -> click("Ungroup part"));
        add(4, () -> check("ungrouped again", layers().get(indexOf(name2)).groupId().isEmpty(), groupIds()));
        add(2, () -> check("drag the part onto the header", creator().devDragTo("Part: " + name2, "Group: Towers"), "no rows"));
        add(4, () -> {
            check("drag puts it into the group", layers().get(indexOf(name2)).groupId().equals(gid), groupIds());
            check("drag toast", String.valueOf(creator().devToast()).startsWith("Moved"), String.valueOf(creator().devToast()));
        });
        add(2, () -> check("drag onto a part of the same group", creator().devDragTo("Part: " + name2, "Part: " + name1), "no rows"));
        add(4, () -> check("drag inside the group reorders", indexOf(name2) < indexOf(name1),
                name1 + "@" + indexOf(name1) + " " + name2 + "@" + indexOf(name2)));
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the reorder", indexOf(name1) < indexOf(name2),
                name1 + "@" + indexOf(name1) + " " + name2 + "@" + indexOf(name2)));
        add(2, () -> check("drag onto an ungrouped part", creator().devDragTo("Part: " + name2, "Part: " + layers().get(0).shortName()), "no rows"));
        add(4, () -> check("drop on an ungrouped part ungroups", layers().get(indexOf(name2)).groupId().isEmpty(), groupIds()));
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the drop", layers().get(indexOf(name2)).groupId().equals(gid), groupIds()));
        add(2, () -> click("Collapse group: Towers"));
        add(4, () -> check("collapse hides the group's parts", !creator().devTooltips().contains("Part: " + name1)
                && creator().devTooltips().stream().noneMatch(t -> t.startsWith("Part: " + name1)), "still listed"));
        add(2, () -> click("Expand group: Towers"));
        add(4, () -> check("expand lists them again", creator().devTooltips().stream().anyMatch(t -> t.startsWith("Part: " + name1)), "missing"));

        // ---- the group's drawer: place, size, glow, effects ----
        add(10, () -> click("Group: Towers"));
        add(6, () -> {
            check("header click selects the group", gid.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
            check("selecting a group opens the drawer", HologramCreatorScreen.devDrawerOpen(), "closed");
            check("drawer shows the group's place", creator().devTooltips().stream().anyMatch(t -> t.startsWith("Group size")), "no Group size");
            creator().devSetPlace(1, 1.5F);
            creator().devSetPlace(3, 45.0F);
        });
        add(4, () -> {
            HologramGroup g = group(gid);
            check("place moves the group", g != null && Math.abs(g.offsetY() - 1.5F) < 1.0E-3F && Math.abs(g.yaw() - 45.0F) < 1.0E-3F,
                    String.valueOf(g));
            check("parts keep their own offsets", Math.abs(layers().get(indexOf(name1)).offsetY() - 1.5F) > 1.0E-3F, groupIds());
        });
        add(2, () -> check("drag the group size slider", creator().devDrag("Group size", 0.5), "no slider"));
        add(4, () -> {
            HologramGroup g = group(gid);
            check("size slider scales the group", g != null && Math.abs(g.scale() - 4.05F) < 0.06F, String.valueOf(g));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the size", group(gid) != null && Math.abs(group(gid).scale() - 1.0F) < 1.0E-3F, String.valueOf(group(gid))));
        add(2, () -> click("Group glow"));
        add(4, () -> check("glow chip lights the group", group(gid) != null && group(gid).fullbright(), String.valueOf(group(gid))));
        add(2, () -> HologramCreatorScreen.devDrawer(false)); // Spin and Float sit on the bottom bar
        add(2, () -> click("Spin (on/off)"));
        add(4, () -> {
            HologramGroup g = group(gid);
            check("Spin goes on the group", g != null && g.effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.SPIN),
                    String.valueOf(g));
            check("the group stays selected", gid.equals(creator().devSelectedGroup()), String.valueOf(creator().devSelectedGroup()));
            check("no part got the spin", layers().stream().noneMatch(l -> l.effects().stream().anyMatch(e -> e.type() == HologramEffect.Type.SPIN)),
                    groupIds());
            shot("groups-s2-drawer.png");
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> check("undo the spin", group(gid) != null && group(gid).effects().isEmpty(), String.valueOf(group(gid))));
        add(2, () -> click("Spin (on/off)"));
        add(2, () -> click("Float (on/off)"));
        add(4, () -> check("two motions on the group", group(gid) != null && group(gid).effects().size() == 2, String.valueOf(group(gid))));
        add(2, () -> HologramCreatorScreen.devDrawer(true));

        // ---- timeline lane for the group ----
        add(2, () -> click("Timeline (off)"));
        add(6, () -> check("strip lists the group as a track",
                creator().devTooltips().stream().anyMatch(t -> t.startsWith("Track: Towers")), creator().devTooltips().toString()));
        add(2, () -> click("Track: Towers"));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(4, () -> check("Key records the group's 7 pose props", groupTracks(gid) == 7, tl() == null ? "null" : tl().summary()));
        add(2, () -> scrubTo(2.0));
        add(2, () -> creator().devSetPlace(1, 3.0F));
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.GROUP, gid, HologramTimeline.Prop.OFFSET_Y);
            check("auto-key on the group at 2 s", ty != null && ty.keys().size() == 2 && Math.abs(ty.keys().get(1).time() - 2.0F) < 1.0E-3F,
                    ty == null ? "none" : ty.keys().toString());
            float y0 = evalGroup(HologramTimeline.Prop.OFFSET_Y, 0.0);
            float y1 = evalGroup(HologramTimeline.Prop.OFFSET_Y, 2.0);
            float mid = evalGroup(HologramTimeline.Prop.OFFSET_Y, 1.0);
            check("evaluated group pose changes", Math.abs(y0 - 1.5F) < 1.0E-3F && Math.abs(y1 - 3.0F) < 1.0E-3F, y0 + " -> " + y1);
            check("evaluated group midpoint", Math.abs(mid - 2.25F) < 1.0E-3F, String.valueOf(mid));
        });
        add(2, () -> scrubTo(3.0));
        add(2, () -> click("Hide/show group from the playhead on"));
        add(4, () -> {
            var tv = track(tl(), HologramTimeline.TargetKind.GROUP, gid, HologramTimeline.Prop.VISIBLE);
            check("group eye keys visibility", tv != null && tv.keys().size() == 2 && tv.keys().get(1).value() == 0.0F, tv == null ? "none" : tv.keys().toString());
            check("evaluated group visible at 1 s", evalGroup(HologramTimeline.Prop.VISIBLE, 1.0) >= 0.5F, "hidden");
            check("evaluated group hidden at 3.5 s", evalGroup(HologramTimeline.Prop.VISIBLE, 3.5) < 0.5F, "shown");
            shot("groups-s2-timeline.png");
        });
        add(2, () -> check("group key on its lane", creator().devTooltips().stream().anyMatch(t -> t.startsWith("Key at 2.00 s on Towers")),
                "no key"));
        fitsAt(3, "timeline");
        add(2, () -> guiScale(2));
        add(4, () -> click("Close timeline"));

        // ---- delete the group, keep its parts, undo ----
        add(10, () -> click("Group: Towers"));
        add(4, () -> click("Delete group: Towers"));
        add(4, () -> {
            check("delete removes the group", groups().isEmpty(), groups().toString());
            check("its parts stay", layers().size() == 3, groupIds());
            check("its parts are ungrouped", layers().stream().allMatch(l -> l.groupId().isEmpty()), groupIds());
            check("its timeline tracks go too", groupTracks(gid) == 0, tl() == null ? "null" : tl().summary());
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> {
            check("undo brings the group back", group(gid) != null && "Towers".equals(gname()), groups().toString());
            check("undo regroups its parts", layers().get(indexOf(name1)).groupId().equals(gid)
                    && layers().get(indexOf(name2)).groupId().equals(gid), groupIds());
            check("undo brings its tracks back", groupTracks(gid) == 8, tl() == null ? "null" : tl().summary());
        });

        // ---- layout ----
        add(10, () -> click("Group: Towers"));
        fitsAt(2, "group");
        fitsAt(3, "group");
        fitsAt(4, "group");
        add(2, () -> guiScale(2));

        // ---- many parts and the group cap ----
        add(2, () -> {
            for (int i = 0; i < 9; i++)
                creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, i % 2 == 0 ? "minecraft:stone" : "minecraft:oak_planks");
        });
        add(4, () -> click("Group: Towers"));
        for (int i = 0; i < 8; i++)
            add(3, () -> {
                if (creator().devSelectedGroup() != null)
                    creator().devClick("New empty group", 0);
            });
        add(4, () -> {
            check("group cap holds at " + HologramGroup.MAX_GROUPS, groups().size() == HologramGroup.MAX_GROUPS, groups().size() + "");
            check("cap refusal shows a toast", String.valueOf(creator().devToast()).startsWith("Groups full"), String.valueOf(creator().devToast()));
        });
        add(2, () -> {
            creator().devSelectLayer(0);
        });
        add(4, () -> click("New group: this hologram has"));
        add(4, () -> {
            check("+ Group at the cap refuses", groups().size() == HologramGroup.MAX_GROUPS && layers().get(0).groupId().isEmpty(), groupIds());
            check("+ Group cap toast", String.valueOf(creator().devToast()).startsWith("Groups full"), String.valueOf(creator().devToast()));
        });
        // Put some of the new parts into the new groups, so the list has headers with parts and empty ones.
        // One click per step: a control's action is built when it is drawn.
        for (int i = 3; i < 9; i++) {
            int li = i;
            // Eight ticks: with many parts the frame rate can drop under the tick rate, and a click needs a drawn frame.
            add(8, () -> creator().devSelectLayer(li));
            for (int k = 0; k <= li % 3; k++)
                add(8, () -> creator().devClick("Move into group: cycle", 0));
        }
        add(4, () -> {
            long grouped = layers().stream().filter(l -> !l.groupId().isEmpty()).count();
            check("many parts sit in groups", grouped >= 8, groupIds());
            creator().devRecordFits();
        });
        // At GUI 2 the list now has the full height; at GUI 4 twenty rows cannot fit, so it must scroll.
        add(2, () -> guiScale(4));
        add(6, () -> creator().devRecordFits());
        add(4, () -> check("list scrolls with a counter at GUI 4",
                creator().devFits().stream().anyMatch(f -> f.what().equals("parts counter")), creator().devFits().toString()));
        fitsAt(2, "many");
        fitsAt(3, "many");
        fitsAt(4, "many");
        add(2, () -> guiScale(2));
        add(2, () -> creator().devPartsScroll(99));
        add(6, () -> shot("groups-many-s2-scrolled.png"));
        add(2, () -> creator().devPartsScroll(0));

        // ---- save and compare with the server ----
        add(4, () -> {
            var spec = creator().editor().current();
            clientGroups = HologramGroup.listToTag(spec.groups()).toString();
            clientGroupIds = spec.layers().stream().map(HologramLayer::groupId).toList().toString();
            clientTimeline = spec.timeline() == null ? "null" : spec.timeline().toTag().toString();
            log("client groups " + spec.groups().size() + ", layers " + spec.layers().size());
            click("Save and close");
        });
        add(10, () -> {
            String[] server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst()
                    .map(s -> new String[] { HologramGroup.listToTag(s.groups()).toString(),
                            s.layers().stream().map(HologramLayer::groupId).toList().toString(),
                            s.timeline() == null ? "null" : s.timeline().toTag().toString() })
                    .orElse(new String[] { "missing", "missing", "missing" }));
            check("server groups match the editor's", server[0].equals(clientGroups), clientGroups + "\n  vs " + server[0]);
            check("server layer group ids match", server[1].equals(clientGroupIds), clientGroupIds + "\n  vs " + server[1]);
            check("server timeline matches", server[2].equals(clientTimeline), clientTimeline + "\n  vs " + server[2]);
            check("server has the renamed group", server[0].contains("Towers"), server[0]);
        });
        add(30, () -> shot("groups-s2-world.png"));
        add(2, HologramGroupsCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            // Opened as a new hologram, the way the wand does: the "edit" command skips the start cards (1.86.3).
            dev.watdafawx.foxstweaks.hologram.HologramNetwork.openEditor(player, Holograms.get(player.serverLevel(), hologramId), true);
            return null;
        });
    }

    private static void finish() {
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-groups-check.txt"), REPORT);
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
        LOG.info("HologramGroupsCheck {}", line);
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
            LOG.error("HologramGroupsCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-groupscheck";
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

    private HologramGroupsCheck() {
    }
}
