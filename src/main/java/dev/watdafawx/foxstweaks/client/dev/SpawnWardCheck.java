package dev.watdafawx.foxstweaks.client.dev;

import io.github.watdafawx.foxui.KitScale;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.client.SpawnWardPicker;
import dev.watdafawx.foxstweaks.client.SpawnWardScreen;
import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWard;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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
 * Dev-only check of the Spawn Ward screen (run {@code build.bat runSpawnWardCheck} on rig; needs TorchMaster in
 * run-ward/mods): opens it through the block's real right-click, edits its widgets, tests the in-world corner picker
 * and light/dark toggle persistence, verifies the read-only state and GUI scales 3 & 2, and asserts the server's ward
 * changed. Screenshots land in run-ward/screenshots. Report: run-ward/foxstweaks-spawnward-check.txt.
 */
public final class SpawnWardCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos WARD = new BlockPos(0, -60, 8);

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static boolean initialDark;
    private static SpawnWardThemeMode savedSecondMode;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SpawnWardCheck::onTick);
        scenarios();
    }

    private static void scenarios() {
        add(40, () -> {
            // Start each run from AUTO theme and Game GUI scale so every setup exercises its default look first.
            if (ClientConfig.SPEC.isLoaded()) {
                ClientConfig.SPAWN_WARD_THEME.set(SpawnWardThemeMode.AUTO);
                ClientConfig.SPAWN_WARD_THEME.save();
                ClientConfig.SPAWN_WARD_GUI_SCALE.set(0);
                ClientConfig.SPAWN_WARD_GUI_SCALE.save();
            }
            onServer(p -> {
                var level = p.serverLevel();
                level.setDayTime(6000);
                level.setBlockAndUpdate(WARD, SpawnWard.BLOCK.get().defaultBlockState());
                p.teleportTo(level, 0.5, -60.0, 4.5, 0f, 20f);
                return null;
            });
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.guiScale().set(3);
            mc.options.hideGui = true;
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();
        });

        add(30, () -> {
            var mc = Minecraft.getInstance();
            shot("spawnward-block.png");
            mc.options.hideGui = false;
            // The block's own right-click, so the payload takes the same road a player's click does.
            onServer(p -> {
                var state = p.serverLevel().getBlockState(WARD);
                state.useWithoutItem(p.serverLevel(), p, new BlockHitResult(Vec3.atCenterOf(WARD), net.minecraft.core.Direction.UP, WARD, false));
                return null;
            });
        });

        add(20, () -> {
            var mc = Minecraft.getInstance();
            check("right-click opened the Spawn Ward screen", mc.screen instanceof SpawnWardScreen, String.valueOf(mc.screen));
            if (mc.screen instanceof SpawnWardScreen sw) {
                initialDark = sw.debugThemeIsDark();
                log("theme(auto): " + sw.debugThemeSummary());
            }
            check("default box shows -64..64 in X", boxes().get(0).getValue().equals("-64") && boxes().get(2).getValue().equals("64"),
                    boxes().get(0).getValue() + ".." + boxes().get(2).getValue());
            shot("spawnward-gui-default.png");

            // Boxes: 0 AX, 1 AZ, 2 BX, 3 BZ, 4 Y1, 5 Y2, 6 radius.
            // Buttons: 0 mega, 1 dread, 2 pickA, 3 pickB, 4 full, 5 centre, 6 access, 7 show, 8 apply, 9 done, 10 theme.
            check("mega switch clicks", click(0) == 1 && click(0) == 1, "");
            boxes().get(0).setValue("-50");
            boxes().get(1).setValue("-40");
            boxes().get(2).setValue("70");
            boxes().get(3).setValue("90");
            boxes().get(4).setValue("60");
            boxes().get(5).setValue("-10");
            click(1);
            click(6);
            if (dev.watdafawx.foxstweaks.spawnward.SpawnWardNetwork.teamsInstalled()) click(6);
            click(8);
        });

        add(10, () -> {
            var w = ward();
            check("Apply reached the server: corners, swapped Y put in order, mega on, dread off",
                    w != null && w.mega && !w.dread && w.minX == -50 && w.maxX == 70 && w.minZ == -40 && w.maxZ == 90
                            && w.minY == -10 && w.maxY == 60,
                    w == null ? "no ward" : w.mega + "/" + w.dread + " x" + w.minX + ".." + w.maxX + " z" + w.minZ + ".." + w.maxZ
                            + " y" + w.minY + ".." + w.maxY);
            check("the access button reached the server (Only me -> Anyone)",
                    w != null && w.access == dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess.PUBLIC, w == null ? "no ward" : String.valueOf(w.access));
            check("heights typed the wrong way round stand in order", boxes().get(4).getValue().equals("-10")
                    && boxes().get(5).getValue().equals("60"), boxes().get(4).getValue() + " to " + boxes().get(5).getValue());
            shot("spawnward-gui-edited.png");

            // ---- Theme (display popover) cycle & persistence ----
            cycleTheme(false);
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof SpawnWardScreen sw) {
                log("theme(toggle1): " + sw.debugThemeSummary());
                check("theme toggle 1 flipped dark/light polarity", sw.debugThemeIsDark() != initialDark,
                        "initialDark=" + initialDark + " now=" + sw.debugThemeIsDark());
                check("theme toggle 1 saved to ClientConfig", ClientConfig.SPAWN_WARD_THEME.get() == sw.debugThemeMode(),
                        String.valueOf(ClientConfig.SPAWN_WARD_THEME.get()));
            }
        });

        add(8, () -> {
            shot("spawnward-gui-toggle-1.png"); // popover still open here
            cycleTheme(true);
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof SpawnWardScreen sw) {
                savedSecondMode = sw.debugThemeMode();
                log("theme(toggle2): " + sw.debugThemeSummary());
                check("theme toggle 2 switched to explicit opposite mode", sw.debugThemeMode() != SpawnWardThemeMode.AUTO,
                        String.valueOf(sw.debugThemeMode()));
            }
        });

        add(8, () -> {
            shot("spawnward-gui-toggle-2.png");
            // ---- In-world corner picker: edit radius, pick Corner A, verify other edits survive ----
            boxes().get(6).setValue("42");
            click(2);
            var mc = Minecraft.getInstance();
            check("Pick (corner A) closed screen and entered picking mode",
                    mc.screen == null && SpawnWardPicker.isActive(),
                    "screen=" + mc.screen + " picking=" + SpawnWardPicker.isActive());
            SpawnWardPicker.setTestTarget(new BlockPos(3, -61, 10));
        });

        add(15, () -> {
            shot("spawnward-picker-hud.png");
            boolean confirmed = SpawnWardPicker.confirmTarget();
            var mc = Minecraft.getInstance();
            check("right-click in picker committed Corner A and reopened screen",
                    confirmed && !SpawnWardPicker.isActive() && mc.screen instanceof SpawnWardScreen,
                    "confirmed=" + confirmed + " screen=" + mc.screen);
            check("picked Corner A updated X/Z to 3,10",
                    boxes().get(0).getValue().equals("3") && boxes().get(1).getValue().equals("10"),
                    boxes().get(0).getValue() + "," + boxes().get(1).getValue());
            check("picker preserved other typed values (Corner B, Y, radius)",
                    boxes().get(2).getValue().equals("70") && boxes().get(3).getValue().equals("90")
                            && boxes().get(4).getValue().equals("-10") && boxes().get(5).getValue().equals("60")
                            && boxes().get(6).getValue().equals("42"),
                    boxes().get(2).getValue() + "," + boxes().get(3).getValue() + " r=" + boxes().get(6).getValue());
            if (mc.screen instanceof SpawnWardScreen sw) {
                check("theme mode survived closing and reopening the screen",
                        sw.debugThemeMode() == savedSecondMode,
                        "expected=" + savedSecondMode + " got=" + sw.debugThemeMode());
            }

            // Test Esc cancel on Corner B leaves Corner B untouched.
            click(3);
            SpawnWardPicker.setTestTarget(new BlockPos(99, -60, 99));
            SpawnWardPicker.cancelAndReopen();
            check("Esc in picker reopened screen with Corner B unchanged",
                    !SpawnWardPicker.isActive() && mc.screen instanceof SpawnWardScreen
                            && boxes().get(2).getValue().equals("70") && boxes().get(3).getValue().equals("90"),
                    boxes().get(2).getValue() + "," + boxes().get(3).getValue());

            click(3);
            SpawnWardPicker.setTestTarget(new BlockPos(20,-60,28));
            SpawnWardPicker.confirmTarget();
            check("both corner picks persist without changing radius",
                    boxes().get(0).getValue().equals("3") && boxes().get(1).getValue().equals("10")
                    && boxes().get(2).getValue().equals("20") && boxes().get(3).getValue().equals("28")
                    && boxes().get(6).getValue().equals("42"), "");
        });
        add(6, () -> {
            shot("spawnward-corners.png");
            var mc = Minecraft.getInstance();
            // The popover offers only Light and Dark; put the saved mode back to Auto for the rest of the run.
            ClientConfig.SPAWN_WARD_THEME.set(SpawnWardThemeMode.AUTO);
            ClientConfig.SPAWN_WARD_THEME.save();
            check("popover has exactly two theme choices", mc.screen instanceof SpawnWardScreen sw3 && sw3.devDisplay().devThemeButtons().size() == 2, "");

            boxes().get(6).setValue("10");
            click(5);
            check("Centre on block with radius 10", boxes().get(0).getValue().equals("-10") && boxes().get(2).getValue().equals("10")
                    && boxes().get(1).getValue().equals("-2") && boxes().get(3).getValue().equals("18"),
                    boxes().get(0).getValue() + " " + boxes().get(1).getValue() + " " + boxes().get(2).getValue() + " " + boxes().get(3).getValue());
            click(4);
            check("Full height spans the world", !boxes().get(4).getValue().equals(boxes().get(5).getValue()),
                    boxes().get(4).getValue() + ".." + boxes().get(5).getValue());

            // Per-screen GUI scale slider in the display popover: Game (step 0) -> Auto (1) -> 2x (step 3), independent of game scale.
            click(10);
            var display = ((SpawnWardScreen) mc.screen).devDisplay();
            check("display popover opens from the cog", display.popover.isOpen(), "closed");
            display.devSetScaleStep(1);
            check("scale slider Auto saves -1", ClientConfig.SPAWN_WARD_GUI_SCALE.get() == -1,
                    String.valueOf(ClientConfig.SPAWN_WARD_GUI_SCALE.get()));
            ((SpawnWardScreen) mc.screen).devDisplay().devSetScaleStep(3);
            check("scale slider pinned Spawn Ward screen to 2x while game stays 3x",
                    ClientConfig.SPAWN_WARD_GUI_SCALE.get() == 2
                            && mc.options.guiScale().get() == 3
                            && (int) mc.getWindow().getGuiScale() == 2,
                    "cfg=" + ClientConfig.SPAWN_WARD_GUI_SCALE.get() + " game=" + mc.options.guiScale().get()
                            + " win=" + mc.getWindow().getGuiScale());
        });

        add(10, () -> {
            shot("spawnward-gui-scale2.png");
            var mc = Minecraft.getInstance();
            check("display popover reopened on the rebuilt screen after the scale change",
                    mc.screen instanceof SpawnWardScreen sws && sws.devDisplay().popover.isOpen(), "closed");
            check("scale change preserved edited values", boxes().get(0).getValue().equals("-10") && boxes().get(2).getValue().equals("10"),
                    boxes().get(0).getValue() + ".." + boxes().get(2).getValue());
            // Reset per-screen scale back to Game (0) so scale 3 screenshots follow.
            ClientConfig.SPAWN_WARD_GUI_SCALE.set(0);
            ClientConfig.SPAWN_WARD_GUI_SCALE.save();
            KitScale.apply();
        });

        add(8, SpawnWardCheck::openMap);
        add(8, () -> {
            var map = WardMapCheck.map();
            WardMapCheck.exercise(map);
            check("chunk selection with centre excluded", map.selectedCount() == 24, "count=" + map.selectedCount());
        });
        add(18, () -> shot("spawnward-map.png"));
        add(2, () -> {
            var map = WardMapCheck.map();
            map.mouseScrolled(map.mapX(0),map.mapZ(8),0,-4);
            map.mouseClicked(120,120,1);
            map.mouseDragged(166,146,1,46,26);
            map.mouseReleased(166,146,1);
        });
        add(8, () -> shot("spawnward-zoom.png"));
        add(2, () -> { WardMapCheck.click("Use area"); click(8); });
        add(12, () -> {
            var w = ward();
            check("saved 24 chunks with negative coordinates and a hole", w.chunks != null && w.chunks.count() == 24
                    && w.contains(-1,-60,-1) && !w.contains(0,-60,8) && !w.contains(48,-60,0), "");
            check("chunk mask survives NBT", onServer(p -> {
                var data = SpawnWardData.get(p.serverLevel());
                var reg = p.serverLevel().registryAccess();
                var saved = data.save(new net.minecraft.nbt.CompoundTag(), reg);
                var restored = SpawnWardData.FACTORY.deserializer().apply(saved,reg).get(WARD);
                return restored.chunks != null && restored.contains(-1,-60,-1) && !restored.contains(0,-60,8);
            }), "");
            shot("spawnward-mask.png");
            Minecraft.getInstance().setScreen(null);
            onServer(p -> {
                var state = p.serverLevel().getBlockState(WARD);
                state.useWithoutItem(p.serverLevel(), p, new BlockHitResult(Vec3.atCenterOf(WARD), net.minecraft.core.Direction.UP, WARD, false));
                return null;
            });
        });
        add(10, () -> {
            openMap();
            var map = WardMapCheck.map();
            check("reopening from server restores the hole", map.selectedCount() == 24, "count=" + map.selectedCount());
            WardMapCheck.click("Clear selection");
            WardMapCheck.click("Cancel");
            click(7);
        });
        add(5, () -> {
            shot("spawnward-mask-outline.png");
            click(7);
            check("outline off is immediate", !dev.watdafawx.foxstweaks.client.SpawnWardOutline.visible(WARD), "");
            // The screen was reopened from the server, and the radius is a typed shortcut that is never stored, so it is back at 64.
            boxes().get(6).setValue("10");
            click(5);
            click(4);
            click(9);
        });

        add(10, () -> {
            var mc = Minecraft.getInstance();
            var w = ward();
            check("Done closes the screen", !(mc.screen instanceof SpawnWardScreen), String.valueOf(mc.screen));
            check("Done applied the centred box", w != null && w.minX == -10 && w.maxX == 10 && w.minZ == -2 && w.maxZ == 18,
                    w == null ? "no ward" : w.minX + ".." + w.maxX + " z" + w.minZ + ".." + w.maxZ);

            // Someone who may only look: every edit control is off, nothing is sent.
            SpawnWardScreen.open(new OpenSpawnWardPayload(WARD, true, false, -10, 10, -60, -40, -2, 18, 512, -64, 319, false, "Steve", 0, false, true, false));
        });

        add(10, () -> {
            var mc = Minecraft.getInstance();
            boolean allOff = mc.screen instanceof SpawnWardScreen s && s.children().stream()
                    .filter(c -> c instanceof Button || c instanceof EditBox)
                    .allMatch(c -> {
                        if (c instanceof Button b) {
                            String m = b.getMessage().getString();
                            return !b.active || m.equals("Done") || m.startsWith("Keep area shown")
                                    || m.equals("Display: theme and screen size");
                        }
                        return !((EditBox) c).active;
                    });
            check("read-only screen has every edit control off except Done, Keep area shown, theme and scale", allOff, "");
            shot("spawnward-gui-readonly.png");
            mc.setScreen(null);
        });

        // ---- the box drawn in the world ---------------------------------------------------------------------------------
        add(10, () -> {
            dev.watdafawx.foxstweaks.client.SpawnWardOutline.setPinned(WARD,true);
            onServer(p -> {
                var w = SpawnWardData.get(p.serverLevel()).get(WARD);
                w.minX = -12; w.maxX = 12; w.minZ = -2; w.maxZ = 22; w.minY = -61; w.maxY = -40;
                w.mega = true;
                w.dread = false;
                SpawnWardData.get(p.serverLevel()).setDirty();
                p.getInventory().setItem(p.getInventory().selected, new net.minecraft.world.item.ItemStack(SpawnWard.ITEM.get()));
                p.teleportTo(p.serverLevel(), 0.5, -60.0, 4.5, 0f, 10f);
                return null;
            });
            Minecraft.getInstance().options.hideGui = false;
        });
        add(60, () -> shot("spawnward-outline-inside.png"));

        add(5, () -> onServer(p -> {
            p.teleportTo(p.serverLevel(), 0.5, -55.0, -40.0, 0f, 5f);
            return null;
        }));
        add(30, () -> shot("spawnward-outline-outside.png"));

        // The screen open: the box follows the typed numbers and the world is not blurred.
        add(5, () -> onServer(p -> {
            var state = p.serverLevel().getBlockState(WARD);
            state.useWithoutItem(p.serverLevel(), p, new BlockHitResult(Vec3.atCenterOf(WARD), net.minecraft.core.Direction.UP, WARD, false));
            return null;
        }));
        add(25, () -> {
            boxes().get(0).setValue("-30");
            boxes().get(2).setValue("30");
        });
        add(15, () -> {
            shot("spawnward-outline-gui-live.png");
            click(9);
            check("too far to save keeps the draft open", Minecraft.getInstance().screen instanceof SpawnWardScreen
                    && boxes().get(0).getValue().equals("-30"), "");
        });
        add(5, () -> Minecraft.getInstance().setScreen(null));

        add(6, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-spawnward-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static SpawnWardData.Ward ward() {
        return onServer(p -> SpawnWardData.get(p.serverLevel()).get(WARD));
    }

    private static List<EditBox> boxes() {
        var out = new ArrayList<EditBox>();
        if (Minecraft.getInstance().screen instanceof Screen s)
            for (var c : s.children())
                if (c instanceof EditBox b)
                    out.add(b);
        return out;
    }

    /** A run-ward/tag.txt (e.g. "dark") prefixes every screenshot, so one build can be run under several resource packs. */
    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        String tag = "";
        try {
            Path f = mc.gameDirectory.toPath().resolve("tag.txt");
            if (Files.exists(f))
                tag = Files.readString(f).trim() + "-";
        } catch (IOException ignored) {
        }
        Screenshot.grab(mc.gameDirectory, tag + name, mc.getMainRenderTarget(), msg -> {
        });
    }

    /** Presses the next theme in the display popover (opening it first if needed); {@code close} puts it away again. */
    private static void cycleTheme(boolean close) {
        if (!(Minecraft.getInstance().screen instanceof SpawnWardScreen sw))
            return;
        var display = sw.devDisplay();
        if (!display.popover.isOpen())
            click(10);
        // Buttons: 0 Light, 1 Dark. Each press flips to the other look, like the old cycle did (minus Auto).
        var b = display.devThemeButtons().get(FoxKit.PREFS.loadTheme().dark ? 0 : 1);
        FoxKit.POPOVERS.click(sw, b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0);
        if (close)
            display.popover.close();
    }

    /** By its label: an open popover puts its own buttons in the screen's list and shifts every index after them. */
    private static void openMap() {
        ((SpawnWardScreen) Minecraft.getInstance().screen).devDisplay().popover.close();
        WardMapCheck.click("Edit chunks");
    }

    private static int click(int buttonIndex) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof Screen screen))
            return 0;
        var buttons = new ArrayList<Button>();
        for (var child : screen.children())
            if (child instanceof Button b)
                buttons.add(b);
        if (buttonIndex >= buttons.size())
            return 0;
        var b = buttons.get(buttonIndex);
        double cx = b.getX() + b.getWidth() / 2.0;
        double cy = b.getY() + b.getHeight() / 2.0;
        return FoxKit.POPOVERS.mouseClicked(screen, cx, cy, 0) || screen.mouseClicked(cx, cy, 0) ? 1 : 0;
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
        LOG.info("SpawnWardCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void onTick(ClientTickEvent.Post e) {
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
            LOG.error("SpawnWardCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-wardcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private SpawnWardCheck() {
    }
}
