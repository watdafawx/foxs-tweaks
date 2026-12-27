package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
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
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of the All settings tabs: each tab holds its own rows, switching resets the scroll, dots mark what is
 * on, and the text box only shows on PART. Screenshots of every tab for a part, a text part, a screen effect, a group
 * and the whole hologram.
 *
 * <p>Run with {@code build.bat runHologramTabsCheck} on rig. Report:
 * {@code run-hologram-tabs/foxstweaks-hologram-tabs-check.txt}.
 */
public final class HologramTabsCheck {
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
    private static float rootScale;
    private static String hologramId = "";

    public static void install() {
        // Every other hologram check runs the flat one-column drawer; this one is about the tabs.
        HologramCreatorScreen.devFlatDrawer(false);
        NeoForge.EVENT_BUS.addListener(HologramTabsCheck::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static boolean has(String tooltip) {
        var c = creator();
        return c != null && c.devHasTooltip(tooltip);
    }

    private static void click(String tooltip) {
        var c = creator();
        check("click " + tooltip, c != null && c.devClick(tooltip, 0), "no such control");
    }

    /** Clicks a tab and keeps the drawer open: clicking the open tab folds it, which is checked on its own. */
    private static void openTab(String tooltip) {
        click(tooltip);
        HologramCreatorScreen.devDrawer(true);
    }

    private static Object field(String name) {
        try {
            var f = HologramCreatorScreen.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(creator());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        log("SHOT " + name + " drawerRows=" + field("rightContentH"));
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void guiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    /** Opens {@code tab} and screenshots it, scrolled to the end as well when it does not fit. */
    private static void tab(String subject, String tab, Runnable checks) {
        add(2, () -> openTab("Settings tab: " + tab));
        add(6, () -> {
            check(subject + " " + tab + ": switching starts at the top", (int) field("rightScroll") == 0,
                    "scroll=" + field("rightScroll"));
            checks.run();
            shot("tabs-" + subject + "-" + tab.toLowerCase() + ".png");
        });
        add(4, () -> creator().devScrollRight(100000));
        add(4, () -> {
            if ((int) field("rightScroll") > 0)
                shot("tabs-" + subject + "-" + tab.toLowerCase() + "-end.png");
        });
    }

    private static void only(String where, String wanted, String unwanted) {
        check(where + " shows " + wanted, has(wanted), "missing");
        check(where + " hides " + unwanted, !has(unwanted), "present");
    }

    private static void tiles(String where, HologramEffect.Type wanted, HologramEffect.Type unwanted) {
        check(where + " has the " + wanted + " tile", creator().devRevealTile(wanted), "missing");
        check(where + " has no " + unwanted + " tile", !creator().devRevealTile(unwanted), "present");
        creator().devScrollRight(0);
    }

    private static void scenarios() {
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.getWindow().setWindowed(1920, 1080);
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
            onServer(player -> {
                player.server.getCommands().performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
                return null;
            });
        });

        // ---- a block part ----
        add(10, () -> creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:oak_stairs"));
        add(4, () -> HologramCreatorScreen.devDrawer(true));
        add(10, () -> {
            check("a part has four tabs", has("Settings tab: Part") && has("Settings tab: Pose")
                    && has("Settings tab: Look") && has("Settings tab: Motion"), "rail incomplete");
            check("a part has no Follow tab", !has("Settings tab: Follow"), "present");
        });
        tab("block", "Part", () -> only("block Part", "Glow (on/off)", "Part size: "));
        tab("block", "Pose", () -> only("block Pose", "Part size: ", "Glow (on/off)"));
        tab("block", "Look", () -> {
            tiles("block Look", HologramEffect.Type.SCANLINE, HologramEffect.Type.SPIN);
            check("block Look has the stack the effect tiles add to", has("Copy stack"), "missing");
        });
        tab("block", "Motion", () -> tiles("block Move", HologramEffect.Type.SPIN, HologramEffect.Type.SCANLINE));

        // ---- the open tab follows to the next part ----
        add(2, () -> creator().devSelectLayer(0));
        add(6, () -> check("the open tab stays for another part", "MOVE".equals(creator().devTab()), creator().devTab()));

        // ---- dots ----
        add(2, () -> openTab("Settings tab: Pose"));
        add(4, () -> check("no dot on an untouched Pose tab", !has("Settings tab: Pose (size, stretch, place). Something"), "dot"));
        add(2, () -> check("drag Height", creator().devDrag("Stretch up and down only", 0.85), "no slider"));
        add(6, () -> check("stretching puts a dot on Pose", has("Settings tab: Pose (size, stretch, place). Something"), "no dot"));
        add(8, () -> shot("tabs-dot-pose.png"));

        // ---- a text part: the pinned text box belongs to PART ----
        add(4, () -> creator().editor().devAddLayer(HologramLayer.Kind.TEXT, "Cafe"));
        add(4, () -> openTab("Settings tab: Part"));
        add(8, () -> check("text box shows on PART", (boolean) field("textVisible"), "hidden"));
        tab("text", "Part", () -> {
        });
        add(2, () -> openTab("Settings tab: Pose"));
        add(6, () -> check("text box hidden on POSE", !(boolean) field("textVisible"), "visible"));
        tab("text", "Pose", () -> {
        });
        tab("text", "Look", () -> {
        });
        tab("text", "Motion", () -> {
        });

        // ---- a screen effect has nothing under LOOK ----
        add(2, () -> openTab("Settings tab: Look"));
        add(4, () -> creator().editor().devAddLayer(HologramLayer.Kind.GODRAYS, "rays"));
        add(8, () -> {
            check("screen effect has no Look tab", !has("Settings tab: Look"), "present");
            check("falls back to PART from a missing tab", has("Show or hide"), "no Visible chip");
        });
        tab("godrays", "Part", () -> {
        });
        tab("godrays", "Pose", () -> {
        });
        tab("godrays", "Motion", () -> {
        });

        // ---- a group ----
        add(2, () -> creator().devSelectLayer(1));
        add(4, () -> click("New group from part"));
        add(4, () -> HologramCreatorScreen.devDrawer(true));
        add(8, () -> check("a group's first tab is called Group", has("Settings tab: Group"), "missing"));
        tab("group", "Group", () -> only("group Group", "Group glow", "Group size: "));
        tab("group", "Pose", () -> only("group Pose", "Group size: ", "Group glow"));
        tab("group", "Look", () -> {
        });
        tab("group", "Motion", () -> {
        });

        // ---- the whole hologram ----
        add(2, () -> creator().devSelectRoot());
        add(4, () -> HologramCreatorScreen.devDrawer(true));
        add(8, () -> {
            check("the whole hologram has one tab, Whole", has("Settings tab: Whole") && !has("Settings tab: Pose"), "rail wrong");
            check("the whole hologram page has its placement, attach and size rows", has("Draw the edited hologram a few blocks in front")
                    && has("Follow you across dimensions") && has("Drag or scroll. Shift = fine"), "a row is missing");
            check("the whole hologram page needs no scrolling", (int) field("rightContentH") <= 520, "rows=" + field("rightContentH"));
            check("no Whole bar on the whole hologram itself", !creator().devWholeBar(), "drawn");
            shot("tabs-root-page.png");
        });

        // ---- the Whole bar under the drawer ----
        add(2, () -> creator().devSelectLayer(1));
        add(2, () -> openTab("Settings tab: Pose"));
        add(8, () -> {
            check("the Whole bar shows on a part", creator().devWholeBar(), "hidden");
            check("the Whole bar has Size and Range", has("Whole hologram size") && has("Whole hologram range"), "missing");
            rootScale = creator().devRootScale();
            check("drag the bar's Size", creator().devDrag("Whole hologram size", 0.6), "no slider");
        });
        add(6, () -> {
            check("the bar's Size changes the whole hologram", creator().devRootScale() != rootScale,
                    rootScale + " -> " + creator().devRootScale());
            check("the part stays selected", !creator().devRootSelected(), "root got selected");
            shot("tabs-bar.png");
        });
        add(2, () -> click("Whole hologram: its size"));
        add(6, () -> check("clicking Whole opens the whole hologram", creator().devRootSelected(), "still a part"));
        add(2, () -> creator().devSelectLayer(1));

        // ---- the rail stays when the drawer is folded; a tab opens it, the open tab folds it ----
        add(2, () -> openTab("Settings tab: Pose"));
        add(4, () -> check("the open tab is Pose", "POSE".equals(creator().devTab()) && HologramCreatorScreen.devDrawerOpen(), creator().devTab()));
        add(2, () -> click("Settings tab: Pose"));
        add(6, () -> {
            check("clicking the open tab folds the drawer", !HologramCreatorScreen.devDrawerOpen(), "still open");
            check("the rail stays when folded", has("Settings tab: Part") && has("Settings tab: Motion") && has("Click to open all settings"), "no rail");
            check("no Whole bar while folded", !creator().devWholeBar(), "drawn");
            shot("tabs-folded.png");
        });
        add(2, () -> click("Settings tab: Look"));
        add(6, () -> check("clicking a tab while folded opens the drawer on it", HologramCreatorScreen.devDrawerOpen()
                && "LOOK".equals(creator().devTab()), creator().devTab()));
        add(2, () -> openTab("Settings tab: Pose"));

        // ---- small windows and the timeline ----
        add(2, () -> guiScale(3));
        add(10, () -> {
            check("no Whole bar when the room is narrow (GUI 3)", !creator().devWholeBar(), "drawn");
            shot("tabs-scale3.png");
        });
        add(2, () -> guiScale(4));
        add(10, () -> shot("tabs-scale4.png"));
        add(2, () -> click("Timeline (off)"));
        add(4, () -> HologramCreatorScreen.devDrawer(true));
        add(10, () -> {
            check("the rail fits a small window with the timeline open", creator().devRailFits(), "overflows");
            shot("tabs-scale4-timeline.png");
        });
        add(2, () -> guiScale(2));
        add(10, () -> check("no Whole bar while the timeline is open", !creator().devWholeBar(), "drawn"));
        add(2, HologramTabsCheck::finish);
    }

    private static void finish() {
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-tabs-check.txt"), REPORT);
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
        LOG.info("HologramTabsCheck {}", line);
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
            LOG.error("HologramTabsCheck step failed", t);
            check("no exception", false, t.toString());
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-tabscheck";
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

    private HologramTabsCheck() {
    }
}
