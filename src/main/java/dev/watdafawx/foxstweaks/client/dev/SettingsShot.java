package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.ConfigScreenKeys;
import dev.watdafawx.foxstweaks.client.MagnetHudScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.settings.SettingsScreen;
import dev.watdafawx.foxstweaks.dev.CheckReport;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitIconButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.HttpUtil;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only pictures of the settings screen ({@link SettingsScreen}) at GUI scales 2 and 3, and a look at whether what is clicked there
 * reaches the right file. {@code build.bat runSettingsShot}, game dir {@code run-settings/} with a pack's worth of mods; writes
 * {@code foxstweaks-settings-shot.txt}.
 */
public final class SettingsShot {
    private static final String WORLD = "settings-shot";
    private static final CheckReport REPORT = new CheckReport("settings shot");
    private static final Deque<Step> STEPS = new ArrayDeque<>();
    private static int wait = 40;
    private static boolean started;

    /** Runs {@code ticks} after the one before. */
    private record Step(int ticks, Consumer<Minecraft> action) {
    }

    private SettingsShot() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance()));
        script();
    }

    private static void then(int ticks, Consumer<Minecraft> action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void tick(Minecraft mc) {
        if (!started) {
            if (mc.getOverlay() != null || !(mc.screen instanceof TitleScreen))
                return;
            started = true;
        }
        if (mc.getOverlay() != null || --wait > 0 || STEPS.isEmpty())
            return;

        var step = STEPS.poll();
        try {
            step.action.accept(mc);
        } catch (Throwable t) {
            REPORT.check("no exception", false, t.toString());
            t.printStackTrace();
        }
        wait = STEPS.isEmpty() ? 0 : STEPS.peek().ticks;
    }

    private static SettingsScreen screen(Minecraft mc) {
        return (SettingsScreen) mc.screen;
    }

    private static void scale(Minecraft mc, int scale) {
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void shot(String name) {
        then(2, mc -> mc.getToasts().clear());
        then(4, mc -> {
            var target = mc.getMainRenderTarget();
            try (var image = Screenshot.takeScreenshot(target)) {
                Path dir = mc.gameDirectory.toPath().resolve("screenshots");
                Files.createDirectories(dir);
                image.writeToFile(dir.resolve("settings-" + name + ".png"));
            } catch (IOException ex) {
                REPORT.check("picture " + name, false, ex.toString());
            }
        });
    }

    /** One picture: where to look, then the picture. */
    private static void show(String name, String category, String feature, String query, boolean missing, int scroll, String... open) {
        then(2, mc -> {
            screen(mc).devExpand(open);
            screen(mc).devShow(category, feature, query, missing);
        });
        then(2, mc -> screen(mc).devScroll(scroll));
        shot(name);
    }

    private static void click(Minecraft mc, String widget, double across) {
        var w = screen(mc).devWidget(widget);
        if (w == null) {
            REPORT.check("control " + widget + " is there", false, "not found");
            return;
        }
        double x = w.getX() + w.getWidth() * across, y = w.getY() + w.getHeight() / 2.0;
        mc.screen.mouseClicked(x, y, 0);
        mc.screen.mouseReleased(x, y, 0);
    }

    private static void file(String file, String line) {
        Path path = file.contains("server") ? Minecraft.getInstance().gameDirectory.toPath().resolve("saves/" + WORLD + "/serverconfig/" + file)
                : FMLPaths.CONFIGDIR.get().resolve(file);
        try {
            // A world's server config is only its own when a copy lies there, otherwise it is the one in config/
            if (!Files.exists(path))
                path = FMLPaths.CONFIGDIR.get().resolve(file);
            var lines = Files.readAllLines(path);
            REPORT.check(line + " is in " + file, lines.stream().anyMatch(l -> l.strip().equals(line)),
                    lines.stream().filter(l -> l.strip().startsWith(line.split(" ")[0] + " ")).toList().toString());
        } catch (IOException ex) {
            REPORT.check(file + " can be read", false, ex.toString());
        }
    }

    private static void script() {
        then(1, mc -> {
            mc.getWindow().setWindowed(1920, 1080);
            mc.options.tutorialStep = TutorialSteps.NONE;
            mc.getTutorial().setStep(TutorialSteps.NONE);
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            ClientConfig.GUI_GLASS.set(false);
            ClientConfig.SPEC.save();
        });

        for (int s : List.of(2, 3)) {
            then(2, mc -> {
                scale(mc, s);
                mc.setScreen(new SettingsScreen(new TitleScreen()));
            });
            show("menu-locked-s" + s, "items", "loader", "", false, 0);
        }

        then(5, mc -> {
            mc.setScreen(null);
            DevWorld.create(mc, WORLD);
        });
        then(200, mc -> {
            mc.player.setXRot(8);
            mc.gui.getChat().clearMessages(false);
        });

        for (int s : List.of(2, 3)) {
            String at = "-s" + s;
            then(20, mc -> {
                scale(mc, s);
                mc.setScreen(new SettingsScreen(null));
            });
            show("main" + at, "all", "magnet", "", false, 0);
            show("feature" + at, "ae", "ritual", "", false, 0, "ritualStyle");
            show("wires" + at, "ae", "wires", "", false, 235);
            show("lists" + at, "ae", "accel", "", false, 0);
            show("search" + at, "all", "magnet", "hologram distance", false, 0);
            show("missing" + at, "missing", "guns", "", true, 0);
            show("missing-all" + at, "gear", "source", "", true, 0);
            show("hud-magnet" + at, "items", "magnet", "", false, 42);
            show("hud-effects" + at, "screen", "effects", "", false, 60);
            show("hud-cards" + at, "screen", "cards", "", false, 190);
        }

        // The display menu, a feature's own screen and NeoForge's list, each back to this screen
        then(5, mc -> screen(mc).devShow("items", "magnet", "", false));
        then(3, mc -> screen(mc).devView().children().stream().filter(w -> w instanceof KitIconButton).map(w -> (KitIconButton) w).findFirst()
                .ifPresent(KitIconButton::onPress));
        shot("menu-s3");
        then(3, mc -> FoxKit.POPOVERS.open(mc.screen).close());
        then(3, mc -> click(mc, "link.magnet_hud", 0.5));
        then(5, mc -> {
            REPORT.check("a link opens the feature's own screen", mc.screen instanceof MagnetHudScreen, String.valueOf(mc.screen));
            mc.screen.onClose();
        });
        then(5, mc -> {
            REPORT.check("and that one comes back here", mc.screen instanceof SettingsScreen, String.valueOf(mc.screen));
            mc.setScreen(ConfigScreenKeys.generated(mc.screen));
        });
        then(5, mc -> {
            REPORT.check("NeoForge's screen still opens", mc.screen instanceof ConfigurationScreen, String.valueOf(mc.screen));
            mc.screen.onClose();
        });
        then(5, mc -> REPORT.check("and comes back here too", mc.screen instanceof SettingsScreen, String.valueOf(mc.screen)));

        // Real clicks on real controls, one for each file
        then(5, mc -> screen(mc).devShow("items", "magnet", "", false));
        then(3, mc -> click(mc, "GROUP.magnetHudShown", 0.5));
        then(3, mc -> screen(mc).devScroll(60));
        then(3, mc -> screen(mc).devShow("items", "ward", "", true));
        then(3, mc -> screen(mc).devShow("speed", "memory", "", false));
        then(3, mc -> click(mc, "MIXED.voxelShapeDedup", 0.5));
        then(3, mc -> screen(mc).devShow("items", "rain", "", false));
        then(3, mc -> {
            click(mc, "GROUP.rainShieldMaxRange", 0.5);
            var typed = screen(mc).devWidget("GROUP.rainShieldMaxRange");
            if (typed instanceof EditBox box) {
                box.setValue("99999999");
                box.setValue("77");
            } else
                screen(mc).devChange("rainShieldMaxRange", 77);
        });
        then(3, mc -> screen(mc).devChange("universalAccelerationCardsSkip", List.of("ae2:matter_cannon", "ae2:charger")));
        then(3, mc -> screen(mc).devChange("effectsHudLook", ClientConfig.EFFECTS_HUD_LOOK.get().getDeclaringClass().getEnumConstants()[2]));
        then(3, mc -> REPORT.check("a number out of range is refused", !screen(mc).devChange("rainShieldMaxRange", -5), "taken"));
        show("changed-s3", "changed", "accel", "", false, 0);
        then(3, mc -> screen(mc).devReview());
        shot("review-s3");
        then(3, mc -> mc.setScreen(null));
        then(5, mc -> {
            file("foxstweaks-client.toml", "magnetHudShown = false");
            file("foxstweaks-common.toml", "voxelShapeDedup = false");
            file("foxstweaks-common.toml", "universalAccelerationCardsSkip = [\"ae2:matter_cannon\", \"ae2:charger\"]");
            file("foxstweaks-server.toml", "rainShieldMaxRange = 77");
        });

        // The same look in light, and as glass
        then(60, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.LIGHT);
            mc.setScreen(new SettingsScreen(null));
        });
        show("light-s2", "all", "effects", "", false, 0);
        then(3, mc -> scale(mc, 2));
        shot("light-s2");
        then(30, mc -> {
            mc.setScreen(null);
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            FoxKit.PREFS.saveGlass(true);
            mc.setScreen(new SettingsScreen(null));
        });
        show("glass-s2", "all", "magnet", "", false, 0);
        then(30, mc -> {
            mc.setScreen(null);
            FoxKit.PREFS.saveGlass(false);
            // Open to others: NeoForge then forbids changing the world's settings
            mc.getSingleplayerServer().publishServer(null, false, HttpUtil.getAvailablePort());
        });
        then(20, mc -> {
            mc.setScreen(new SettingsScreen(null));
            REPORT.check("the world's settings are locked while others can join", !screen(mc).devChange("rainShieldMaxRange", 60), "taken");
        });
        show("world-locked-s2", "items", "magnet", "", false, 262);
        then(3, mc -> scale(mc, 3));
        show("world-locked-s3", "items", "loader", "", false, 0);

        // The least room there can be: a small window
        then(5, mc -> mc.getWindow().setWindowed(854, 480));
        then(10, mc -> scale(mc, 2));
        show("small-window", "ae", "ritual", "", false, 0);
        then(5, mc -> {
            REPORT.write(mc.gameDirectory.toPath().resolve("foxstweaks-settings-shot.txt"));
            mc.stop();
        });
    }
}
