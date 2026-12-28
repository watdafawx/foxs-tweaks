package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.FoxConfigSection;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Seen;
import dev.watdafawx.foxstweaks.client.effects.EffectsClient;
import dev.watdafawx.foxstweaks.client.effects.EffectsHud;
import dev.watdafawx.foxstweaks.client.effects.EffectsHudScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsLookScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsPanel;
import dev.watdafawx.foxstweaks.client.effects.EffectsScreen;
import dev.watdafawx.foxstweaks.client.effects.MinimapArea;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Dev-only check of the Effects feature. First made-up timelines through {@link EffectTracker}, then a flat world where the
 * server applies real effects the way gear, potions and spells do, driven with real mouse input. Run on rig as
 * {@code build.bat runEffectsCheck}, {@code runEffectsJeiCheck}, {@code runEffectsEmiCheck} and {@code runEffectsXaeroCheck}; the
 * same script adapts to the mods present. Report: {@code <game dir>/foxstweaks-effects-check.txt}.
 */
public final class EffectsCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int after, Runnable run) {
    }

    /** What the server keeps giving the player: like a ring that applies its effect again and again. */
    private record Gear(int amplifier, int duration, int every) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final Map<String, Gear> GEAR = new java.util.concurrent.ConcurrentHashMap<>();
    private static final List<String> KEPT = new ArrayList<>(List.of("minecraft:night_vision", "minecraft:fire_resistance",
            "minecraft:regeneration", "minecraft:strength", "minecraft:resistance", "minecraft:haste", "minecraft:jump_boost",
            "minecraft:luck"));
    private static final String SPEED = "minecraft:speed", BREATH = "minecraft:water_breathing";

    private static int failures, tick, nextAt, index;
    private static boolean requested, vanillaCancelled, filming, watching;
    private static long lastFrame;
    private static int frame;
    private static String filmTo = "film";
    /** While {@link #watching}: every state the display went through, to prove nothing flickered. */
    private static final HashSet<String> SEEN = new HashSet<>();
    private static Rect2i before;
    private static EffectsHud.Spot spotBefore;

    private EffectsCheck() {
    }

    public static void install() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EffectsCheck::onTick);
        bus.addListener((ServerTickEvent.Post e) -> {
            for (ServerPlayer p : e.getServer().getPlayerList().getPlayers())
                GEAR.forEach((id, gear) -> {
                    if (e.getServer().getTickCount() % gear.every == 0)
                        p.addEffect(effect(id, gear.duration, gear.amplifier));
                });
        });
        bus.addListener(EventPriority.LOWEST, true, ScreenEvent.RenderInventoryMobEffects.class, e -> vanillaCancelled = e.isCanceled());
        bus.addListener((RenderFrameEvent.Post e) -> film());
        timelines();
        world();
    }

    // ---- made-up timelines

    /** Runs the tracker over {@code ticks}; {@code left} says per tick what remains of an effect: null = absent. */
    private static EffectTracker run(int ticks, Map<String, BiFunction<Integer, Seen, Seen>> effects, Consumer<EffectTracker> eachTick) {
        var tracker = new EffectTracker();
        Map<String, Seen> now = new LinkedHashMap<>();

        for (int t = 0; t < ticks; t++) {
            for (var e : effects.entrySet()) {
                Seen old = now.get(e.getKey());

                // What the client does by itself: count down, and drop it at the end.
                if (old != null)
                    old = old.left() <= 1 ? null : new Seen(old.id(), old.token(), old.left() - 1, old.amplifier(), old.harmful());

                Seen next = e.getValue().apply(t, old);

                if (next == null)
                    now.remove(e.getKey());
                else
                    now.put(e.getKey(), next);
            }

            tracker.observe(new ArrayList<>(now.values()), false);
            eachTick.accept(tracker);
        }

        return tracker;
    }

    private static BiFunction<Integer, Seen, Seen> refreshed(String id, int duration, int every, int until, boolean harmful) {
        return (t, old) -> t < until && t % every == 0 ? new Seen(id, new Object(), duration, 0, harmful) : old;
    }

    private static String looks(int ticks, String id, BiFunction<Integer, Seen, Seen> effect) {
        StringBuilder out = new StringBuilder();
        int[] since = {0};
        Look[] last = {null};
        run(ticks, Map.of(id, effect), t -> {
            var e = t.get(id);
            Look look = e == null ? Look.NONE : e.look;

            if (look != last[0]) {
                out.append(out.isEmpty() ? "" : " ").append(look).append('@').append(since[0]);
                last[0] = look;
            }

            since[0]++;
        });
        return out.toString();
    }

    private static void timelines() {
        String s = looks(1000, "a", refreshed("a", 300, 80, 9999, false));
        check("timeline: gear refreshing every 4 s joins the ring after two top-ups and stays", s.equals("COUNTDOWN@0 KEPT@160"), s);

        s = looks(1000, "a", refreshed("a", 300, 80, 401, false));
        check("timeline: gear taken off turns back into a countdown, then goes", s.matches("COUNTDOWN@0 KEPT@160 COUNTDOWN@5\\d\\d NONE@(69\\d|70\\d)"), s);

        s = looks(300, "a", refreshed("a", 30, 9999, 1, false));
        check("timeline: a 1.5 s one-off is only ever a dot", s.matches("DOT@0 NONE@3\\d"), s);

        s = looks(300, "a", refreshed("a", 8, 9999, 1, false));
        check("timeline: a dot stays at least 1.5 s", s.matches("DOT@0 NONE@3\\d"), s);

        s = looks(900, "a", refreshed("a", 25, 40, 700, false));
        check("timeline: a short effect with gaps gets one place in the ring and keeps it until well after the last refresh",
                s.matches("DOT@0 NONE@31 DOT@40 KEPT@80 NONE@(7[5-9]\\d|8\\d\\d)"), s);

        s = looks(900, "a", (t, old) -> t < 700 && t % 40 == 0 && t != 320 && t != 360 ? new Seen("a", new Object(), 25, 0, false) : old);
        check("timeline: two missed refreshes do not drop it", s.matches("DOT@0 NONE@31 DOT@40 KEPT@80 NONE@(7[5-9]\\d|8\\d\\d)"), s);

        s = looks(2900, "a", (t, old) -> t == 0 ? new Seen("a", new Object(), 3600, 0, false)
                : old != null && old.left() % 600 == 0 ? new Seen("a", new Object(), old.left(), 0, false) : old);
        check("timeline: the server repeating a potion's time every 30 s is no refresh", s.equals("COUNTDOWN@0"), s);

        s = looks(1500, "a", (t, old) -> t == 0 || t == 500 ? new Seen("a", new Object(), 3600, 0, false) : old);
        check("timeline: drinking a second potion stays a countdown", s.equals("COUNTDOWN@0"), s);

        s = looks(600, "a", refreshed("a", 200, 20, 9999, true));
        check("timeline: a harmful effect never hides in the ring", s.equals("COUNTDOWN@0"), s);

        Map<String, BiFunction<Integer, Seen, Seen>> three = new LinkedHashMap<>();
        three.put("a", refreshed("a", 300, 80, 9999, false));
        three.put("b", (t, old) -> t >= 300 && t < 800 ? null : t % 40 == 0 ? new Seen("b", new Object(), 200, 0, false) : old);
        three.put("c", refreshed("c", 300, 60, 9999, false));
        HashSet<String> orders = new HashSet<>();
        run(1200, three, t -> {
            StringBuilder o = new StringBuilder();
            t.kept().forEach(e -> o.append(e.id));
            orders.add(o.toString());
        });
        check("timeline: an effect that leaves and returns takes its old place", orders.contains("abc") && orders.contains("ac")
                && orders.stream().allMatch(o -> "abc".startsWith(o) || o.equals("ac") || o.equals("bc") || o.equals("b") || o.equals("c")), orders.toString());
    }

    // ---- in the world

    private static void world() {
        var mods = ModList.get();
        add(60, () -> {
            var mc = Minecraft.getInstance();
            resetConfig();
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            scale(3);

            for (int i = 0; i < 3; i++) {
                String id = "irons_spellbooks:" + List.of("charged", "fortify", "oakskin").get(i);

                if (BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.parse(id)))
                    KEPT.set(5 + i, id);
            }

            for (String id : KEPT)
                GEAR.put(id, new Gear(id.endsWith("strength") || id.endsWith("regeneration") ? 1 : 0, 300, 40));

            onServer(p -> {
                p.serverLevel().setDayTime(5000);
                p.teleportTo(p.serverLevel(), 0.5, -60, 0.5, 20, 4);
            });
            give(SPEED, 1800, 1);
            give(BREATH, 3600, 0);
        });
        add(140, () -> {
            check("the eight effects from gear are the ring", EffectsClient.kept(true).size() == 8, ids(EffectsClient.kept(true)));
            check("the two potions are countdowns", ids(EffectsClient.countdowns(true)).equals(SPEED + " " + BREATH), ids(EffectsClient.countdowns(true)));
            hud("HUD at GUI scale 3");
            check("the HUD's own place is top right", EffectsHud.spot(w(), h()).x() > w() / 2, EffectsHud.spot(w(), h()).toString());
            shot("hud-scale3");
            SEEN.clear();
            watching = true;
            before = EffectsHud.drawn;
            spotBefore = EffectsHud.spot(w(), h());
            give("minecraft:glowing", 25, 0);
        });
        add(12, () -> {
            check("a one-off of 1.25 s shows as a dot", EffectsClient.dots(true).size() == 1, ids(EffectsClient.dots(true)));
            shot("hud-dot");
        });
        add(60, () -> {
            watching = false;
            check("the one-off changed neither ring nor cards at any tick", SEEN.size() == 1, SEEN.toString());
            check("the dot is gone again", EffectsClient.dots(true).isEmpty(), "");
            check("the HUD is where it was", spotBefore.equals(EffectsHud.spot(w(), h())) && same(before, EffectsHud.drawn), rect(before) + " / " + rect(EffectsHud.drawn));
            // A short effect applied again and again, with a gap each time.
            GEAR.put("minecraft:dolphins_grace", new Gear(0, 20, 40));
        });
        add(170, () -> {
            check("a gappy short effect is in the ring", ids(EffectsClient.kept(true)).contains("dolphins_grace"), ids(EffectsClient.kept(true)));
            SEEN.clear();
            watching = true;
        });
        add(100, () -> {
            watching = false;
            check("it never leaves the ring through its gaps", SEEN.size() == 1, SEEN.toString());
            GEAR.remove("minecraft:dolphins_grace");
            // From here the panel, in the survival inventory.
            onServer(p -> p.setGameMode(GameType.SURVIVAL));
        });
        add(160, () -> Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player)));
        add(20, () -> RealInput.move(4, 4));
        add(10, () -> {
            check("the short effect left the ring after its refreshes stopped", !ids(EffectsClient.kept(true)).contains("dolphins_grace"), "");
            check("the vanilla list is cancelled", vanillaCancelled, "");
            check("the HUD is away while the panel is up", EffectsHud.drawn == null, rect(EffectsHud.drawn));
            panel("panel at GUI scale 3", true);
            shot("inventory-scale3");
            var c = cell(2);
            RealInput.move(c.x() + 11, c.y() + 11);
        });
        add(6, () -> {
            check("hovering an icon finds its effect", EffectsPanel.hovered() != null, "");
            shot("inventory-tooltip");
            var pin = cell(0);
            RealInput.click(pin.x() + 11, pin.y() + 11);
            var hide = cell(1);
            RealInput.rightClick(hide.x() + 11, hide.y() + 11);
            RealInput.move(4, 4);
        });
        add(6, () -> {
            check("a click pins", ClientConfig.EFFECTS_PINNED.get().equals(List.of(KEPT_AT(0))), ClientConfig.EFFECTS_PINNED.get().toString());
            check("a right click hides", ClientConfig.EFFECTS_HIDDEN.get().equals(List.of(KEPT_AT(1))), ClientConfig.EFFECTS_HIDDEN.get().toString());
            check("a hidden effect is off the HUD but still in the panel", EffectsClient.kept(true).size() == 7 && EffectsClient.kept(false).size() == 8, "");
            check("pins and hides are in the config file", file().contains(KEPT_AT(0)) && file().contains(KEPT_AT(1)), "");
            shot("inventory-marks");
        });
        add(2, () -> {
            var hud = dev.watdafawx.foxstweaks.client.effects.EffectFilter.HUD;
            var side = dev.watdafawx.foxstweaks.client.effects.EffectFilter.PANEL;
            var never = dev.watdafawx.foxstweaks.client.effects.EffectFilter.Mode.NEVER;
            side.set(KEPT_AT(2), never);
            check("an inventory filter leaves the HUD alone", EffectsClient.kept(false).size() == 7 && EffectsClient.kept(true).size() == 7
                    && ids(EffectsClient.kept(true)).contains(KEPT_AT(2)), ids(EffectsClient.kept(false)));
            hud.set(SPEED, never);
            check("a HUD filter leaves the inventory alone", !ids(EffectsClient.countdowns(true)).contains(SPEED)
                    && ids(EffectsClient.countdowns(false)).contains(SPEED), ids(EffectsClient.countdowns(true)));
            dev.watdafawx.foxstweaks.client.effects.EffectFilter.showAll = true;
            check("show everything lifts both", EffectsClient.kept(true).size() == 8 && EffectsClient.kept(false).size() == 8
                    && ids(EffectsClient.countdowns(true)).contains(SPEED), "");
            dev.watdafawx.foxstweaks.client.effects.EffectFilter.showAll = false;
            var mc = Minecraft.getInstance();
            mc.setScreen(new dev.watdafawx.foxstweaks.client.effects.EffectsFilterScreen(mc.screen));
        });
        add(6, () -> {
            shot("filters");
            dev.watdafawx.foxstweaks.client.effects.EffectFilter.PANEL.set(KEPT_AT(2), dev.watdafawx.foxstweaks.client.effects.EffectFilter.Mode.SHOW);
            dev.watdafawx.foxstweaks.client.effects.EffectFilter.HUD.set(SPEED, dev.watdafawx.foxstweaks.client.effects.EffectFilter.Mode.SHOW);
            Minecraft.getInstance().screen.onClose();
        });

        if (mods.isLoaded("jeed"))
            add(1, () -> {
                var c = cell(2);
                RealInput.move(c.x() + 11, c.y() + 11);
            });

        if (mods.isLoaded("jeed"))
            add(4, () -> {
                // Jeed's own entry point, as shift-click reaches it; a held Shift cannot be faked through GLFW.
                dev.watdafawx.foxstweaks.client.compat.EffectsJeed.open(EffectsPanel.hovered(), 10, 10, 0);
            });

        if (mods.isLoaded("jeed"))
            add(15, () -> {
                var name = String.valueOf(Minecraft.getInstance().screen);
                check("Jeed opens the effect's page", !(Minecraft.getInstance().screen instanceof InventoryScreen), name);
                shot("jeed-page");
                Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
            });

        // Drag by the title bar to the left of the window.
        add(10, () -> {
            var at = layout();
            before = new Rect2i(at.x(), at.y(), at.w(), at.h());
            RealInput.press(at.x() + 8, at.y() + 8);
        });
        for (int i = 1; i <= 4; i++) {
            int part = i;
            add(1, () -> RealInput.drag(before.getX() + 8 + (30 - before.getX()) * part / 4.0, before.getY() + 8 + 20 * part / 4.0));
        }
        add(2, () -> {
            var at = layout();
            RealInput.release(at.x() + 8, at.y() + 8);
            check("the panel follows its title bar", Math.abs(at.x() - 30) <= 8 && at.y() != before.getY(), rect(before) + " -> " + at.x() + "," + at.y());
        });
        // Narrower, by its corner.
        add(3, () -> {
            var at = layout();
            before = new Rect2i(at.x(), at.y(), at.w(), at.h());
            RealInput.press(at.x() + at.w() - 2, at.y() + at.h() - 2);
        });
        add(1, () -> RealInput.drag(before.getX() + 40, before.getY() + before.getHeight()));
        add(1, () -> RealInput.drag(before.getX() + 79, before.getY() + 130));
        add(2, () -> RealInput.release(before.getX() + 79, before.getY() + 130));
        add(8, () -> {
            var at = layout();
            check("the corner resizes and the icons wrap", ClientConfig.EFFECTS_PANEL_COLUMNS.get() == 3 && at.w() == 81
                    && at.cells().get(0).y() != at.cells().get(3).y(), "columns " + ClientConfig.EFFECTS_PANEL_COLUMNS.get() + " w " + at.w());
            check("the top left corner stays while resizing", at.x() == before.getX() && at.y() == before.getY(), at.x() + "," + at.y() + " / " + rect(before));
            RealInput.move(4, 4);
            before = new Rect2i(at.x(), at.y(), at.w(), at.h());
            panel("panel moved and narrow", false);
            shot("inventory-moved");
            Minecraft.getInstance().screen.onClose();
        });
        add(5, () -> {
            check("place and size are in the config file", file().contains("effectsPanelColumns = 3") && file().contains("effectsPanelExtra = 5")
                    && !file().contains("effectsPanelAnchorX = \"AUTO\""), "");
            Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
        });
        add(10, () -> {
            var at = layout();
            check("the panel is where it was after reopening", same(before, new Rect2i(at.x(), at.y(), at.w(), at.h())), rect(before));
            scale(2);
        });
        add(10, () -> {
            panel("moved panel at GUI scale 2", false);
            shot("inventory-moved-scale2");
            var at = layout();
            RealInput.press(at.x() + at.w() - 2, at.y() + at.h() - 2);
        });
        // MouseHandler discards the first move after a GUI scale change.
        add(1, () -> RealInput.drag(layout().x() + 120, layout().y() + 80));
        add(2, () -> RealInput.drag(layout().x() + 171, layout().y() + 64));
        add(2, () -> {
            var at = layout();
            RealInput.release(at.x() + at.w() - 2, at.y() + at.h() - 2);
            check("pixel width and height", at.w() == 173 && at.h() == 66, at.w() + "x" + at.h());
            RealInput.press(at.x() + 8, at.y() + 8);
        });
        add(2, () -> {
            var screen = (InventoryScreen) Minecraft.getInstance().screen;
            RealInput.drag(screen.getGuiLeft() + 10, screen.getGuiTop() - layout().h() + 6);
        });
        add(2, () -> RealInput.release(layout().x() + 8, layout().y() + 8));
        add(10, () -> {
            var screen = (InventoryScreen) Minecraft.getInstance().screen;
            var at = layout();
            check("panel fits above the inventory", at.x() == screen.getGuiLeft() && at.w() == screen.getXSize()
                    && at.y() + at.h() <= screen.getGuiTop(), at.x() + "," + at.y() + " width " + at.w());
            shot("inventory-above");
        });
        add(2, () -> RealInput.press(layout().x() + 8, layout().y() + 8));
        add(2, () -> {
            var screen = (InventoryScreen) Minecraft.getInstance().screen;
            RealInput.drag(screen.getGuiLeft() + 8, screen.getGuiTop() + screen.getYSize() + 10);
        });
        add(2, () -> RealInput.release(layout().x() + 8, layout().y() + 8));
        add(2, () -> {
            var at = layout();
            RealInput.press(at.x() + at.w() - 2, at.y() + at.h() - 2);
        });
        add(1, () -> RealInput.drag(layout().x() + 155, layout().y() + 64));
        add(2, () -> RealInput.drag(layout().x() + 177, layout().y() + 64));
        add(2, () -> RealInput.release(layout().x() + 177, layout().y() + 64));
        add(8, () -> {
            var screen = (InventoryScreen) Minecraft.getInstance().screen;
            var at = layout();
            check("corner snaps below the inventory", at.x() == screen.getGuiLeft() && at.w() == screen.getXSize()
                    && at.y() >= screen.getGuiTop() + screen.getYSize(), at.x() + "," + at.y() + " width " + at.w());
            shot("inventory-below");
        });
        add(3, () -> {
            var at = layout();
            RealInput.rightClick(at.x() + 8, at.y() + 6);
            RealInput.move(4, 4);
        });
        add(10, () -> {
            check("a right click on the title puts the panel back", ClientConfig.EFFECTS_PANEL_COLUMNS.get() == 0
                    && ClientConfig.EFFECTS_PANEL_ANCHOR_X.get() == ClientConfig.EffectsPanelX.AUTO, "");
            panel("panel at GUI scale 2", true);
            shot("inventory-scale2");
            scale(3);
        });

        // Gear -> settings -> Edit HUD -> Done -> Done.
        add(10, () -> {
            var at = layout();
            RealInput.click(at.x() + at.w() - 10, at.y() + 9);
        });
        add(8, () -> {
            check("the cog opens Effects settings", Minecraft.getInstance().screen instanceof EffectsScreen, screenName());
            fits("Effects settings");
            shot("settings");
            press("foxstweaks.effects.settings.edithud");
        });
        add(8, () -> {
            check("Edit HUD opens the editor", Minecraft.getInstance().screen instanceof EffectsHudScreen, screenName());
            fits("HUD editor");
            shot("hud-editor");
            spotBefore = EffectsHud.spot(w(), h());
            RealInput.press(spotBefore.x() + 12, spotBefore.y() + 12);
        });
        for (int i = 1; i <= 4; i++) {
            int part = i;
            add(1, () -> RealInput.drag(spotBefore.x() + 12 + (18 - spotBefore.x() - 12) * part / 4.0, spotBefore.y() + 12 + (h() / 2.0 - spotBefore.y() - 12) * part / 4.0));
        }
        add(3, () -> {
            shot("hud-editor-drag");
            RealInput.release(18, h() / 2.0);
            var at = EffectsHud.spot(w(), h());
            check("the HUD is dragged and snaps to the edge", at.x() == EffectsHud.MARGIN && Math.abs(at.y() + at.size() / 2 - h() / 2) < 8
                    && ClientConfig.EFFECTS_HUD_SPOT.get() == ClientConfig.EffectsHudSpot.LEFT, at + " " + ClientConfig.EFFECTS_HUD_SPOT.get());

            for (int i = 0; i < 6; i++)
                RealInput.scroll(at.x() + 10, at.y() + 10, 1);
        });
        add(5, () -> {
            var at = EffectsHud.spot(w(), h());
            check("scrolling resizes the HUD and it stays on its edge", ClientConfig.EFFECTS_HUD_SCALE.get() == 130 && at.x() == EffectsHud.MARGIN, at.toString());
            press("foxstweaks.effects.hud.done");
        });
        add(5, () -> {
            check("Done returns to the settings", Minecraft.getInstance().screen instanceof EffectsScreen, screenName());
            check("the HUD's place is in the config file", file().contains("effectsHudSpot = \"LEFT\"") && file().contains("effectsHudScale = 130"), "");
            press("foxstweaks.effects.settings.looks");
        });
        add(8, () -> {
            long picked = widgets(Minecraft.getInstance().screen).stream()
                    .filter(w -> w instanceof io.github.watdafawx.foxui.KitButton b && b.isSelected()).count();
            check("the current look and the HUD tab are lit", picked == 2, picked + " selected");
            check("Choose a look opens the picker", Minecraft.getInstance().screen instanceof EffectsLookScreen, screenName());
            fits("look picker");
            press("foxstweaks.effects.look.bars");
        });
        add(8, () -> {
            check("a click sets the HUD's look only", ClientConfig.EFFECTS_HUD_LOOK.get() == ClientConfig.EffectsStyle.BARS
                    && ClientConfig.EFFECTS_PANEL_LOOK.get() == ClientConfig.EffectsStyle.MEDALLION, "");
            shot("picker-hud");
            press("foxstweaks.effects.look.panel");
        });
        add(5, () -> press("foxstweaks.effects.look.vials"));
        add(8, () -> {
            check("the inventory's look is its own", ClientConfig.EFFECTS_HUD_LOOK.get() == ClientConfig.EffectsStyle.BARS
                    && ClientConfig.EFFECTS_PANEL_LOOK.get() == ClientConfig.EffectsStyle.VIALS, "");
            check("both looks are in the config file", file().contains("effectsHudLook = \"BARS\"") && file().contains("effectsPanelLook = \"VIALS\""), "");
            shot("picker-inventory");
            press("foxstweaks.effects.look.hud");
        });
        add(5, () -> {
            for (var widget : widgets(Minecraft.getInstance().screen))
                if (widget.getMessage().getString().equals(I18n.get("foxstweaks.effects.look.honeycomb")))
                    RealInput.move(widget.getX() + 20, widget.getY() + 6);
        });
        add(25, () -> {
            check("hovering only previews", ClientConfig.EFFECTS_HUD_LOOK.get() == ClientConfig.EffectsStyle.BARS, "");
            shot("picker-hover");
            press("foxstweaks.effects.look.done");
        });
        add(5, () -> {
            check("Done returns from the picker to the settings", Minecraft.getInstance().screen instanceof EffectsScreen, screenName());
            ClientConfig.EFFECTS_HUD_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
            ClientConfig.EFFECTS_PANEL_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
            press("foxstweaks.effects.settings.done");
        });
        add(5, () -> {
            check("and Done there returns to the inventory", Minecraft.getInstance().screen instanceof InventoryScreen, screenName());
            Minecraft.getInstance().screen.onClose();
        });
        add(10, () -> {
            hud("moved HUD at GUI scale 3");
            shot("hud-moved");
            scale(2);
        });
        add(10, () -> {
            var at = EffectsHud.spot(w(), h());
            check("the moved HUD keeps to its edge at another GUI scale", at.x() == EffectsHud.MARGIN && Math.abs(at.y() + at.size() / 2 - h() / 2) < 12, at.toString());
            hud("moved HUD at GUI scale 2");
            ClientConfig.EFFECTS_HUD_SPOT.set(ClientConfig.EffectsHudSpot.AUTO);
            ClientConfig.EFFECTS_HUD_SCALE.set(100);
        });
        add(10, () -> {
            hud("HUD at GUI scale 2");
            shot("hud-scale2");
            scale(3);
        });

        // The mod's config screen.
        add(5, () -> {
            var mc = Minecraft.getInstance();
            var container = ModList.get().getModContainerById(FoxsTweaks.MODID).orElseThrow();
            var config = ModConfigs.getModConfigs(FoxsTweaks.MODID).stream().filter(c -> c.getType() == ModConfig.Type.CLIENT).findFirst().orElseThrow();
            var root = new ConfigurationScreen(container, null, FoxConfigSection::new);
            root.init(mc, w(), h());
            mc.setScreen(new FoxConfigSection(root, ModConfig.Type.CLIENT, config, Component.literal("Client")));
        });
        add(5, () -> {
            boolean found = false;

            // The row is a label, then its button.
            for (var widget : widgets(Minecraft.getInstance().screen))
                if (found && widget instanceof net.minecraft.client.gui.components.Button button) {
                    button.onPress();
                    break;
                }
                else if (widget.getMessage().getString().contains(I18n.get("foxstweaks.configuration.effects")))
                    found = true;

            check("the config screen has the Effects section", found, "");
        });
        add(5, () -> {
            long links = widgets(Minecraft.getInstance().screen).stream()
                    .filter(b -> b.getMessage().getString().equals(I18n.get("foxstweaks.effects.config.button"))).count();
            check("the Effects section links the looks, the HUD editor and the settings", Minecraft.getInstance().screen instanceof FoxConfigSection && links == 3,
                    screenName() + " " + links);
            shot("config-section");
            Minecraft.getInstance().setScreen(null);
        });

        // More than fits, with a harmful one.
        add(5, () -> {
            give("minecraft:poison", 260, 0);
            give("minecraft:slow_falling", 900, 0);
            give("minecraft:invisibility", 1200, 0);
            give("minecraft:absorption", 1500, 1);
        });
        add(15, () -> {
            check("the harmful one is the first card", EffectsClient.countdowns(true).get(0).id.equals("minecraft:poison"), ids(EffectsClient.countdowns(true)));
            hud("crowded HUD");
            shot("hud-crowded");
            Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
        });
        add(15, () -> {
            panel("crowded panel", true);
            shot("inventory-crowded");
            Minecraft.getInstance().setScreen(null);
        });

        // Every look with the crowd, in the corner it finds itself and in the opposite one, and beside the inventory.
        for (var style : ClientConfig.EffectsStyle.values()) {
            String name = style.name().toLowerCase(java.util.Locale.ROOT);
            add(2, () -> {
                ClientConfig.EFFECTS_HUD_LOOK.set(style);
                ClientConfig.EFFECTS_PANEL_LOOK.set(style);
                give("minecraft:poison", 260, 0);
                filmTo = "film-looks";
                filming = !Boolean.getBoolean("foxstweaks.noFilm");
            });
            add(40, () -> {
                hud(name + " HUD");
                shot("look-" + name + "-hud");
            });
            add(12, () -> {
                filming = false;
                ClientConfig.EFFECTS_HUD_SPOT.set(ClientConfig.EffectsHudSpot.BOTTOM_LEFT);
                ClientConfig.EFFECTS_HUD_X.set(4);
                ClientConfig.EFFECTS_HUD_Y.set(-4);
            });
            add(12, () -> {
                hud(name + " HUD at the bottom left", false);
                shot("look-" + name + "-corner");
                ClientConfig.EFFECTS_HUD_SPOT.set(ClientConfig.EffectsHudSpot.AUTO);
                ClientConfig.EFFECTS_HUD_X.set(0);
                ClientConfig.EFFECTS_HUD_Y.set(0);
                Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
            });
            add(10, () -> {
                panel(name + " panel", true);
                shot("look-" + name + "-panel");
                ClientConfig.EFFECTS_PANEL_COLUMNS.set(3);
            });
            add(8, () -> {
                panel(name + " panel, narrow", true);
                shot("look-" + name + "-narrow");
                ClientConfig.EFFECTS_PANEL_COLUMNS.set(0);
                Minecraft.getInstance().setScreen(null);
            });
        }
        add(2, () -> {
            ClientConfig.EFFECTS_HUD_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
            ClientConfig.EFFECTS_PANEL_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
            filmTo = "film";
        });

        // Switched off: vanilla again.
        add(5, () -> {
            ClientConfig.EFFECTS_ENABLED.set(false);
            Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
        });
        add(15, () -> {
            check("off: the vanilla list draws", !vanillaCancelled, "");
            check("off: neither panel nor HUD", EffectsPanel.drawn == null && EffectsHud.drawn == null, "");
            exclusions(false);
            shot("off-inventory");
            Minecraft.getInstance().setScreen(null);
        });
        add(10, () -> {
            check("off: no HUD of ours", EffectsHud.drawn == null, "");
            shot("off-hud");
            ClientConfig.EFFECTS_ENABLED.set(true);
        });

        // Creative, which has its own screen class.
        add(5, () -> {
            onServer(p -> p.setGameMode(GameType.CREATIVE));
        });
        add(10, () -> {
            var p = Minecraft.getInstance().player;
            Minecraft.getInstance().setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(p, p.connection.enabledFeatures(), false));
        });
        add(15, () -> {
            panel("panel on the creative inventory", true);
            shot("creative");
            Minecraft.getInstance().setScreen(null);
        });

        // The film: steady ring, a one-off dot, poison, a countdown burning out, the gear coming off.
        add(5, () -> {
            onServer(ServerPlayer::removeAllEffects);
            give(SPEED, 210, 1);
            give(BREATH, 3600, 0);
        });
        add(110, () -> filming = !Boolean.getBoolean("foxstweaks.noFilm"));
        add(30, () -> give("minecraft:glowing", 25, 0));
        add(60, () -> give("minecraft:poison", 110, 0));
        add(50, () -> {
            // The hidden one is among these: it has to come back once it is really ending.
            check("still hidden while its gear is on", !ids(EffectsClient.kept(true)).contains(KEPT_AT(1)), "");
            GEAR.remove(KEPT_AT(1));
            GEAR.remove(KEPT_AT(3));
        });
        add(110, () -> {
            check("gear off: both effects turned back into countdowns", ids(EffectsClient.countdowns(false)).contains(KEPT_AT(1))
                    && ids(EffectsClient.countdowns(false)).contains(KEPT_AT(3)), ids(EffectsClient.countdowns(false)));
            check("the hidden one is back on the HUD now that it runs out", ids(EffectsClient.countdowns(true)).contains(KEPT_AT(1)), ids(EffectsClient.countdowns(true)));
            check("the others stay in the ring", EffectsClient.kept(true).size() == 6, ids(EffectsClient.kept(true)));
            shot("hud-gear-off");
        });
        add(40, () -> filming = false);
        add(20, EffectsCheck::finish);
    }

    // ---- assertions

    private static String KEPT_AT(int i) {
        return KEPT_ORDER.size() > i ? KEPT_ORDER.get(i) : "?";
    }

    /** The ring's order as first seen, which is the order effects arrived in. */
    private static final List<String> KEPT_ORDER = new ArrayList<>();

    private static void hud(String what) {
        hud(what, true);
    }

    private static void hud(String what, boolean clearOfMap) {
        var at = EffectsHud.drawn;
        check(what + ": on screen", at != null && at.getX() >= 0 && at.getY() >= 0 && at.getX() + at.getWidth() <= w()
                && at.getY() + at.getHeight() <= h(), rect(at) + " in " + w() + "x" + h());
        var map = MinimapArea.find();
        boolean has = ModList.get().isLoaded("journeymap") || ModList.get().isLoaded("ftbchunks") || ModList.get().isLoaded("xaerominimap");

        if (has && clearOfMap) {
            check(what + ": the minimap's place is known", map.known() && map.area() != null, String.valueOf(map));
            check(what + ": clear of the minimap", at != null && map.area() != null && !overlap(at, map.area()), rect(at) + " / " + rect(map.area()));
            log("minimap at " + rect(map.area()) + ", HUD at " + rect(at));
        }
    }

    private static void panel(String what, boolean clearOfWindow) {
        var at = layout();
        var rect = new Rect2i(at.x(), at.y(), at.w(), at.h());
        var screen = (EffectRenderingInventoryScreen<?>) Minecraft.getInstance().screen;
        check(what + ": drawn and on screen", same(rect, EffectsPanel.drawn) && at.x() >= 0 && at.y() >= 0 && at.x() + at.w() <= w() && at.y() + at.h() <= h(),
                rect(rect) + " drawn " + rect(EffectsPanel.drawn) + " in " + w() + "x" + h());

        if (clearOfWindow)
            check(what + ": clear of the inventory window", !overlap(rect, new Rect2i(screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize(), screen.getYSize())), rect(rect));

        for (var c : at.cells())
            if (c.x() < at.x() || c.x() + c.w() > at.x() + at.w())
                check(what + ": cells inside", false, c.toString());

        exclusions(true);
    }

    private static void exclusions(boolean on) {
        if (ModList.get().isLoaded("jei"))
            EffectsCheckJei.exclusions(on, EffectsCheck::check);

        if (ModList.get().isLoaded("emi"))
            EffectsCheckEmi.exclusions(on, EffectsCheck::check);
    }

    private static void fits(String what) {
        var list = widgets(Minecraft.getInstance().screen);

        for (int i = 0; i < list.size(); i++) {
            var a = new Rect2i(list.get(i).getX(), list.get(i).getY(), list.get(i).getWidth(), list.get(i).getHeight());
            check(what + ": \"" + list.get(i).getMessage().getString() + "\" on screen", a.getX() >= 0 && a.getY() >= 0
                    && a.getX() + a.getWidth() <= w() && a.getY() + a.getHeight() <= h(), rect(a));

            for (int j = i + 1; j < list.size(); j++) {
                var b = new Rect2i(list.get(j).getX(), list.get(j).getY(), list.get(j).getWidth(), list.get(j).getHeight());

                if (overlap(a, b))
                    check(what + ": no overlap", false, list.get(i).getMessage().getString() + " / " + list.get(j).getMessage().getString());
            }
        }
    }

    static boolean overlap(Rect2i a, Rect2i b) {
        return a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth() && a.getY() < b.getY() + b.getHeight()
                && b.getY() < a.getY() + a.getHeight();
    }

    static boolean same(Rect2i a, Rect2i b) {
        return a != null && b != null && a.getX() == b.getX() && a.getY() == b.getY() && a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight();
    }

    static String rect(Rect2i r) {
        return r == null ? "none" : r.getX() + "," + r.getY() + " " + r.getWidth() + "x" + r.getHeight();
    }

    // ---- helpers

    private static EffectsPanel.Layout layout() {
        return EffectsPanel.layout((EffectRenderingInventoryScreen<?>) Minecraft.getInstance().screen);
    }

    private static EffectsPanel.Cell cell(int i) {
        return layout().cells().get(i);
    }

    private static String ids(List<Entry> entries) {
        return String.join(" ", entries.stream().map(e -> e.id).toList());
    }

    private static int w() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int h() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private static String screenName() {
        return String.valueOf(Minecraft.getInstance().screen);
    }

    private static String file() {
        try {
            return Files.readString(FMLPaths.CONFIGDIR.get().resolve("foxstweaks-client.toml"));
        } catch (IOException e) {
            return "";
        }
    }

    private static List<AbstractWidget> widgets(ContainerEventHandler of) {
        List<AbstractWidget> out = new ArrayList<>();

        for (GuiEventListener child : of.children()) {
            if (child instanceof AbstractWidget w && !(child instanceof ContainerEventHandler))
                out.add(w);
            else if (child instanceof ContainerEventHandler c)
                out.addAll(widgets(c));
        }

        return out;
    }

    private static void press(String key) {
        for (var widget : widgets(Minecraft.getInstance().screen))
            if (widget.getMessage().getString().equals(I18n.get(key))) {
                RealInput.click(widget);
                return;
            }

        check("button " + key, false, screenName());
    }

    private static MobEffectInstance effect(String id, int duration, int amplifier) {
        return new MobEffectInstance(BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(id)).orElseThrow(), duration, amplifier);
    }

    private static void give(String id, int duration, int amplifier) {
        onServer(p -> p.addEffect(effect(id, duration, amplifier)));
    }

    private static void onServer(Consumer<ServerPlayer> run) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        server.submit(() -> run.accept(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void scale(int scale) {
        var mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void resetConfig() {
        ClientConfig.EFFECTS_ENABLED.set(true);
        ClientConfig.EFFECTS_ANIMATE.set(true);
        ClientConfig.EFFECTS_HUD_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
        ClientConfig.EFFECTS_PANEL_LOOK.set(ClientConfig.EffectsStyle.MEDALLION);
        ClientConfig.EFFECTS_HUD_SPOT.set(ClientConfig.EffectsHudSpot.AUTO);
        ClientConfig.EFFECTS_HUD_X.set(0);
        ClientConfig.EFFECTS_HUD_Y.set(0);
        ClientConfig.EFFECTS_HUD_SCALE.set(100);
        ClientConfig.EFFECTS_PANEL_ANCHOR_X.set(ClientConfig.EffectsPanelX.AUTO);
        ClientConfig.EFFECTS_PANEL_ANCHOR_Y.set(ClientConfig.EffectsPanelY.WINDOW_TOP);
        ClientConfig.EFFECTS_PANEL_X.set(0);
        ClientConfig.EFFECTS_PANEL_Y.set(0);
        ClientConfig.EFFECTS_PANEL_COLUMNS.set(0);
        ClientConfig.EFFECTS_PANEL_EXTRA.set(0);
        ClientConfig.EFFECTS_PANEL_HEIGHT.set(0);
        ClientConfig.EFFECTS_PINNED.set(List.of());
        ClientConfig.EFFECTS_HIDDEN.set(List.of());
        ClientConfig.EFFECTS_HUD_NEVER.set(List.of());
        ClientConfig.EFFECTS_PANEL_HIDDEN.set(List.of());
        ClientConfig.EFFECTS_PANEL_NEVER.set(List.of());
    }

    private static void add(int wait, Runnable run) {
        STEPS.add(new Step(wait, run));
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    /** Frames of the top right of the screen at 30 a second, for ffmpeg. */
    private static void film() {
        long now = Util.getMillis();

        if (!filming || now - lastFrame < 33)
            return;

        lastFrame = Math.max(lastFrame + 33, now - 33);
        var mc = Minecraft.getInstance();
        int n = frame++;
        Path to = mc.gameDirectory.toPath().resolve("screenshots/" + filmTo).resolve(String.format("%04d.png", n));
        var full = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        Util.ioPool().execute(() -> {
            int width = Math.min(960, full.getWidth()), height = Math.min(540, full.getHeight());

            try (full; var part = new com.mojang.blaze3d.platform.NativeImage(width, height, false)) {
                for (int y = 0; y < height; y++)
                    for (int x = 0; x < width; x++)
                        part.setPixelRGBA(x, y, full.getPixelRGBA(full.getWidth() - width + x, y));

                Files.createDirectories(to.getParent());
                part.writeToFile(to);
            } catch (IOException e) {
                LOG.error("film", e);
            }
        });
    }

    private static void log(String line) {
        LOG.info("EffectsCheck {}", line);
        REPORT.add(line);
    }

    static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        log((ok ? "PASS " : "FAIL ") + name + (ok || detail.isEmpty() ? "" : "  -> " + detail));
    }

    private static void finish() {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));

        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-effects-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("report", e);
        }

        index = STEPS.size();
        Minecraft.getInstance().stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("effects_" + System.currentTimeMillis(),
                    new LevelSettings("effects", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;

        if (KEPT_ORDER.isEmpty() && EffectsClient.kept(false).size() >= 8)
            EffectsClient.kept(false).forEach(k -> KEPT_ORDER.add(k.id));

        if (watching)
            SEEN.add(ids(EffectsClient.kept(true)) + " | " + ids(EffectsClient.countdowns(true)) + " | " + EffectsHud.spot(w(), h()));

        tick++;

        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).after;

        if (tick < nextAt)
            return;

        try {
            STEPS.get(index++).run.run();
        } catch (Throwable t) {
            LOG.error("EffectsCheck failed at step {}", index, t);
            check("no exception at step " + index, false, t.toString());
            finish();
            return;
        }

        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).after;
    }
}
