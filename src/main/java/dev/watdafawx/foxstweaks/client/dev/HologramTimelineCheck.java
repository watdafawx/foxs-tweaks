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

/**
 * Dev-only check of the simple Creator's timeline strip: open it, set the length, key a part at two times through the
 * real Key button and auto-key, move a key, change its easing, delete one, key visibility with the eye button, scrub and
 * play, hit the track cap, then save and compare the server's timeline. Screenshots at GUI scale 2, 3 and 4.
 *
 * <p>Run with {@code build.bat runHologramTimelineCheck} on rig. Report:
 * {@code run-hologram-timeline/foxstweaks-hologram-timeline-check.txt}.
 */
public final class HologramTimelineCheck {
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

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramTimelineCheck::onTick);
        scenarios();
    }

    private static String orderBefore = "";

    private static String kinds() {
        return layers().stream().map(l -> l.kind() + ":" + l.id()).toList().toString();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.editor().current().layers();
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

    private static String uid0() {
        var l = layers();
        return l.isEmpty() ? "" : l.get(0).uid();
    }

    private static String times(@Nullable HologramTimeline.Track t) {
        if (t == null)
            return "no track";
        StringBuilder sb = new StringBuilder();
        for (HologramTimeline.Key k : t.keys())
            sb.append(String.format(java.util.Locale.ROOT, "%.2f=%.3f(%s) ", k.time(), k.value(), k.ease()));
        return sb.toString().trim();
    }

    /** Layer 0's evaluated value of {@code prop} at clip time {@code t}, as the renderer reads it. */
    private static float eval(HologramTimeline.Prop prop, double t) {
        var c = creator();
        if (c == null || c.devTimeline() == null)
            return Float.NaN;
        var spec = c.editor().current();
        HologramTimeline tl = spec.timeline();
        if (tl == null)
            return Float.NaN;
        HologramTimelineEval.evaluate(tl, spec.groups(), spec.layers(), t);
        return HologramTimelineEval.layer(tl, 0, prop);
    }

    private static void scrubTo(double seconds) {
        var c = creator();
        HologramTimeline t = c == null ? null : c.devTimeline();
        float len = t == null ? 4.0F : t.length();
        check("scrub to " + seconds, c != null && c.devDrag("Scrub", seconds / len), "no ruler");
    }

    private static float baseY;
    private static float midLinear;
    private static double playFrom;
    private static String clientTag = "";
    private static int capRefusals;

    private static void fitsAt(int scale) {
        add(2, () -> guiScale(scale));
        add(2, () -> creator().devRecordFits());
        add(6, () -> {
            var bad = creator().devFits().stream().filter(f -> !f.fits()).toList();
            check("timeline strip text fits at GUI " + scale, bad.isEmpty(), bad.toString());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("timeline-s" + scale + ".png");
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
            HologramEditorPrefs.setStartInCreator(true);
            HologramCreatorScreen.devSimple(true);
            guiScale(2);
            edit();
        });
        add(10, () -> check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen)));
        add(4, () -> click("Start: Sign"));
        add(6, () -> check("one text part", layers().size() == 1 && layers().get(0).kind() == HologramLayer.Kind.TEXT, kinds()));

        // ---- open the strip, set the length ----
        add(2, () -> click("Timeline (off)"));
        add(6, () -> {
            check("timeline strip opens", creator().devTimelineOpen(), "closed");
            check("playhead override paused at 0", HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.PAUSE,
                    String.valueOf(HologramTimelinePlayer.playheadMode(hologramId)));
            shot("timeline-s2-open.png");
        });
        add(2, () -> click("Length:"));
        add(4, () -> {
            HologramTimeline t = tl();
            check("length chip sets 5 s", t != null && Math.abs(t.length() - 5.0F) < 1.0E-3F, String.valueOf(t));
        });
        add(2, () -> click("Play mode:"));
        add(4, () -> check("mode chip cycles to ping-pong", tl() != null && tl().mode() == HologramTimeline.Mode.PINGPONG,
                String.valueOf(tl() == null ? null : tl().mode())));
        add(2, () -> click("Play mode:"));
        add(2, () -> click("Play mode:"));
        add(4, () -> check("mode chip back to loop", tl() != null && tl().mode() == HologramTimeline.Mode.LOOP,
                String.valueOf(tl() == null ? null : tl().mode())));
        add(2, () -> click("Start:"));
        add(4, () -> check("start chip leaves Always", tl() != null && tl().start() != dev.watdafawx.foxstweaks.hologram.HologramEffect.Trigger.ALWAYS,
                String.valueOf(tl() == null ? null : tl().start())));
        add(2, () -> creator().devClick("Start:", 1));
        add(4, () -> check("start chip right-click goes back to Always",
                tl() != null && tl().start() == dev.watdafawx.foxstweaks.hologram.HologramEffect.Trigger.ALWAYS,
                String.valueOf(tl() == null ? null : tl().start())));

        // ---- key at 0 with the Key button ----
        add(2, () -> click("Track: "));
        add(2, () -> scrubTo(0.0));
        add(2, () -> click("Key:"));
        add(4, () -> {
            HologramTimeline t = tl();
            String id = uid0();
            check("layer has a uid", !id.isEmpty(), "empty");
            int pose = 0;
            for (HologramTimeline.Prop p : HologramTimeline.Prop.values())
                if (p.ordinal() <= HologramTimeline.Prop.SCALE.ordinal() && track(t, HologramTimeline.TargetKind.LAYER, id, p) != null
                        && track(t, HologramTimeline.TargetKind.LAYER, id, p).keys().size() == 1)
                    pose++;
            check("Key records all 7 pose props at 0", pose == 7, t == null ? "null" : t.summary());
            baseY = creator().devPlace(1);
        });

        // ---- auto-key: move and turn at 2.5 s ----
        add(2, () -> scrubTo(2.5));
        add(4, () -> check("playhead at 2.5 s", Math.abs(creator().devTimelineTime() - 2.5) < 1.0E-3, String.valueOf(creator().devTimelineTime())));
        add(2, () -> {
            creator().devSetPlace(1, baseY + 1.5F);
            creator().devSetPlace(3, 90.0F);
        });
        add(4, () -> {
            HologramTimeline t = tl();
            var ty = track(t, HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("auto-key adds OFFSET_Y at 2.5 s", ty != null && ty.keys().size() == 2
                    && Math.abs(ty.keys().get(1).time() - 2.5F) < 1.0E-3F
                    && Math.abs(ty.keys().get(1).value() - (baseY + 1.5F)) < 1.0E-3F, times(ty));
            var tr = track(t, HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.ROT_Y);
            check("auto-key adds yaw 90 at 2.5 s", tr != null && tr.keys().size() == 2
                    && Math.abs(tr.keys().get(1).value() - 90.0F) < 1.0E-3F, times(tr));
            var tz = track(t, HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Z);
            check("untouched prop is not auto-keyed", tz != null && tz.keys().size() == 1, times(tz));
        });
        add(2, () -> click("Key:"));
        add(4, () -> {
            var tz = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Z);
            check("Key at 2.5 s keys the rest", tz != null && tz.keys().size() == 2, times(tz));
            shot("timeline-s2-two-keys.png");
        });

        // ---- the pose the renderer evaluates ----
        add(2, () -> {
            float y0 = eval(HologramTimeline.Prop.OFFSET_Y, 0.0);
            float y1 = eval(HologramTimeline.Prop.OFFSET_Y, 2.5);
            midLinear = eval(HologramTimeline.Prop.OFFSET_Y, 1.25);
            check("evaluated pose changes between keys", Math.abs(y1 - y0 - 1.5F) < 1.0E-3F, y0 + " -> " + y1);
            check("linear midpoint", Math.abs(midLinear - (y0 + 0.75F)) < 1.0E-3F, String.valueOf(midLinear));
        });
        add(2, () -> scrubTo(1.25));
        add(4, () -> check("scrub moves the handles to the keyed pose",
                Math.abs(creator().devPlace(1) - midLinear) < 1.0E-3F, creator().devPlace(1) + " vs " + midLinear));
        add(4, () -> shot("timeline-s2-scrub-mid.png"));

        // ---- move a key ----
        add(2, () -> check("drag key 2.5 s to 4 s", creator().devDragKey("Key at 2.50 s", 4.0), "no key hit"));
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            var tz = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Z);
            check("key moved to 4 s (whole column)", ty != null && tz != null && ty.keys().size() == 2
                    && Math.abs(ty.keys().get(1).time() - 4.0F) < 1.0E-3F && Math.abs(tz.keys().get(1).time() - 4.0F) < 1.0E-3F,
                    times(ty) + " / " + times(tz));
            check("moved key is selected", Math.abs(creator().devSelectedKeyTime() - 4.0F) < 1.0E-3F,
                    String.valueOf(creator().devSelectedKeyTime()));
        });

        // ---- easing on the key at 0 ----
        add(2, () -> click("Key at 0.00 s"));
        add(4, () -> check("click selects key at 0", Math.abs(creator().devSelectedKeyTime()) < 1.0E-3F,
                String.valueOf(creator().devSelectedKeyTime())));
        add(2, () -> click("Ease:"));
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("easing chip sets Ease in", ty != null && ty.keys().get(0).ease() == HologramTimeline.Ease.EASE_IN, times(ty));
            float y0 = eval(HologramTimeline.Prop.OFFSET_Y, 0.0);
            float mid = eval(HologramTimeline.Prop.OFFSET_Y, 2.0);
            check("ease in is behind linear at the midpoint", mid < y0 + 0.75F - 0.05F, y0 + " mid " + mid);
            shot("timeline-s2-ease.png");
        });

        // ---- delete a key ----
        add(2, () -> scrubTo(1.0));
        add(2, () -> click("Key:"));
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("third key at 1 s", ty != null && ty.keys().size() == 3, times(ty));
        });
        add(2, () -> check("right-click key deletes", creator().devClick("Key at 1.00 s", 1), "no key"));
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("key at 1 s deleted", ty != null && ty.keys().size() == 2
                    && Math.abs(ty.keys().get(1).time() - 4.0F) < 1.0E-3F, times(ty));
        });
        add(2, () -> click("Key at 4.00 s"));
        add(4, () -> {
            check("click selects key at 4 s", Math.abs(creator().devSelectedKeyTime() - 4.0F) < 1.0E-3F,
                    String.valueOf(creator().devSelectedKeyTime()));
            click("Delete key");
        });
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("Delete key chip deletes", ty != null && ty.keys().size() == 1, times(ty));
        });
        add(2, () -> creator().editor().undo());
        add(4, () -> {
            var ty = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.OFFSET_Y);
            check("undo brings the key back", ty != null && ty.keys().size() == 2, times(ty));
        });

        // ---- visibility with the eye button ----
        add(2, () -> click("Track: "));
        add(2, () -> scrubTo(3.0));
        add(2, () -> click("Hide/show part"));
        add(4, () -> {
            var tv = track(tl(), HologramTimeline.TargetKind.LAYER, uid0(), HologramTimeline.Prop.VISIBLE);
            check("eye keys visibility: shown at 0, hidden at 3 s", tv != null && tv.keys().size() == 2
                    && tv.keys().get(0).value() == 1.0F && tv.keys().get(1).value() == 0.0F
                    && Math.abs(tv.keys().get(1).time() - 3.0F) < 1.0E-3F, times(tv));
            check("static visibility stays on", layers().get(0).visible(), "hidden");
            check("evaluated visible at 1 s", eval(HologramTimeline.Prop.VISIBLE, 1.0) >= 0.5F, "hidden");
            check("evaluated hidden at 3.5 s", eval(HologramTimeline.Prop.VISIBLE, 3.5) < 0.5F, "shown");
        });

        // ---- play and pause ----
        add(2, () -> {
            playFrom = creator().devTimelineTime();
            click("Play timeline");
        });
        add(20, () -> {
            double now = HologramTimelinePlayer.lastTime(hologramId);
            check("playing advances the drawn clip time", !Double.isNaN(now) && Math.abs(now - playFrom) > 0.2, playFrom + " -> " + now);
            check("playhead override plays", HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.PLAY,
                    String.valueOf(HologramTimelinePlayer.playheadMode(hologramId)));
            click("Pause timeline");
        });
        add(4, () -> check("pause holds the playhead", HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.PAUSE,
                String.valueOf(HologramTimelinePlayer.playheadMode(hologramId))));

        // ---- layout at GUI 2/3/4 ----
        fitsAt(2);
        fitsAt(3);
        fitsAt(4);
        add(2, () -> guiScale(2));

        // ---- the track cap: add parts and key each until the server's cap refuses ----
        add(2, () -> {
            int cap = ServerConfig.hologramTimelineMaxTracks();
            log("track cap " + cap);
            for (int i = 0; i < 12; i++)
                creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:stone");
        });
        for (int i = 1; i <= 12; i++) {
            int li = i;
            add(2, () -> {
                if (li < layers().size()) {
                    creator().devSelectLayer(li);
                }
            });
            add(2, () -> {
                if (li < layers().size())
                    click("Key:");
                String toast = creator().devToast();
                if (toast != null && toast.startsWith("Timeline full"))
                    capRefusals++;
            });
        }
        add(4, () -> {
            HologramTimeline t = tl();
            int cap = ServerConfig.hologramTimelineMaxTracks();
            check("track cap refuses keys past it", capRefusals > 0, "no refusal toast");
            check("timeline stays within the cap", t != null && t.tracks().size() <= cap, t == null ? "null" : t.tracks().size() + "/" + cap);
            shot("timeline-s2-many-parts.png");
        });
        add(2, () -> guiScale(4));
        add(6, () -> shot("timeline-s4-many-parts.png"));
        add(2, () -> guiScale(2));

        // ---- save and compare with the server ----
        add(2, () -> {
            HologramTimeline t = creator().editor().current().timeline();
            clientTag = t == null ? "null" : t.toTag().toString();
            click("Save and close");
        });
        add(10, () -> {
            String serverTag = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst()
                    .map(s -> s.timeline() == null ? "null" : s.timeline().toTag().toString()).orElse("missing"));
            check("server timeline matches the editor's", serverTag.equals(clientTag), clientTag + "\n  vs " + serverTag);
            check("server timeline is not empty", !"null".equals(serverTag) && !"missing".equals(serverTag), serverTag);
            check("closing the editor drops the playhead override",
                    HologramTimelinePlayer.playheadMode(hologramId) == HologramTimelinePlayer.PlayheadMode.LIVE,
                    String.valueOf(HologramTimelinePlayer.playheadMode(hologramId)));
        });
        add(30, () -> shot("timeline-s2-world.png"));
        add(2, HologramTimelineCheck::finish);
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-timeline-check.txt"), REPORT);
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
        LOG.info("HologramTimelineCheck {}", line);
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
            LOG.error("HologramTimelineCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-timelinecheck";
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

    private HologramTimelineCheck() {
    }
}
