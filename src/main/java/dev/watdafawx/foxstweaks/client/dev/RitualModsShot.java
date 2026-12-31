package dev.watdafawx.foxstweaks.client.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.dev.CheckReport;
import dev.watdafawx.foxstweaks.dev.RitualCheck;
import dev.watdafawx.foxstweaks.dev.ritual.RitualLane;
import dev.watdafawx.foxstweaks.dev.ritual.RitualRig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * One AE2 craft on every machine of {@code dev/RitualCheck}, seen by a player: built on the ground with a real network, pictures while it runs, and
 * whether the result is back in the network. {@code runRitualModsShot}, on rig. {@code -PritualOnly=mod+mod}: only these.
 */
public final class RitualModsShot {
    /** A machine and the mod it is listed under. */
    private record One(String mod, RitualRig rig) {
    }

    private static final int APART = 64;
    /** Ticks after AE2 has begun the job. The first ones are for machines that are done at once. */
    private static final Set<Integer> PICTURES = Set.of(6, 14, 30, 60, 100);
    private static final int LAST = 104;
    /** Machines with parts below them stand that much higher. */
    private static final Map<String, Integer> LIFT = Map.of("Ars Nouveau enchanting apparatus", 1, "Ars Nouveau enchanting apparatus with source", 1, "Draconic Evolution fusion crafting", 4,
            "Reliquary apothecary cauldron", 1);
    private static final CheckReport REPORT = new CheckReport("Ritual mods");
    private static final List<One> ALL = new ArrayList<>();

    private static boolean requested, started;
    private static volatile boolean finished;
    private static volatile Vec3 gaze;
    private static int at = -1, phase, ticks, sinceOrder;
    private static RitualLane lane;
    private static BlockPos base;

    private RitualModsShot() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(RitualModsShot::client);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            if (finished || event.getServer().getPlayerList().getPlayers().isEmpty())
                return;

            try {
                server(event.getServer(), event.getServer().getPlayerList().getPlayers().getFirst());
            } catch (Exception | LinkageError e) {
                LogUtils.getLogger().error("ritual mods", e);
                REPORT.check("no exception on the server", false, e.toString());
                end();
            }
        });
    }

    private static void server(MinecraftServer server, ServerPlayer player) {
        var level = player.serverLevel();
        ticks++;

        if (!started) {
            started = true;
            var only = System.getProperty("foxstweaks.ritualModsShot.only", "");
            RitualCheck.rigs().forEach((mod, rigs) -> {
                if (ModList.get().isLoaded(mod) && (only.isEmpty() || List.of(only.split("\\+")).contains(mod)))
                    rigs.get().forEach(rig -> ALL.add(new One(mod, rig)));
            });
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            next(level, player);
            return;
        }

        var one = ALL.get(at);
        level.setDayTime(one.mod().equals("astralsorcery") ? 18000 : 6000);

        if (lane != null)
            lane.tick();

        switch (phase) {
            case 0 -> {
                if (ticks < 30 || !level.isPositionEntityTicking(base))
                    return;

                // The provider is three blocks east of the base, the machine over or under it.
                lane = new RitualLane(REPORT, level, base, one.mod());
                lane.show(one.rig());
                phase = 1;
            }
            case 1 -> {
                if (lane.built().isEmpty())
                    return;

                look(level, player);
                phase = 2;
                ticks = 0;
            }
            // Chunks, shadows and the smoothing of the shaders need a moment.
            case 2 -> {
                lane.go = ticks > 70;

                if (lane.ordered) {
                    phase = 3;
                    sinceOrder = 0;
                } else if (lane.done())
                    next(level, player);
            }
            case 3 -> {
                if (PICTURES.contains(++sinceOrder))
                    picture(String.format(Locale.ROOT, "%02d-%s-%03d", at, one.rig().name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-"), sinceOrder));

                if (sinceOrder < LAST)
                    return;

                // Nothing more to see: the rest as fast as it goes.
                if (!lane.done() && !server.tickRateManager().isSprinting())
                    server.tickRateManager().requestGameToSprint(100000);

                if (lane.done()) {
                    server.tickRateManager().stopSprinting();
                    next(level, player);
                }
            }
            default -> throw new IllegalStateException();
        }
    }

    private static void next(ServerLevel level, ServerPlayer player) {
        if (lane != null)
            REPORT.check("ON SCREEN " + ALL.get(at).mod() + ", " + ALL.get(at).rig().name, lane.failures == 0, lane.failures + " lines above");

        lane = null;
        level.setWeatherParameters(100000, 0, false, false);

        if (++at >= ALL.size()) {
            end();
            return;
        }

        var x = at * APART;
        var rig = ALL.get(at).rig();
        level.getChunk(new BlockPos(x, 0, 0));
        var ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, 0) + LIFT.getOrDefault(rig.name, 0);
        base = new BlockPos(x, rig.side() == Direction.DOWN ? ground + 1 : ground, 0);
        gaze = null;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.connection.teleport(x + 8, ground + 8, 8, 0, 0);
        phase = 0;
        ticks = 0;
    }

    /** From where most of it is seen: the machine, its pedestals and the ground around them. */
    private static void look(ServerLevel level, ServerPlayer player) {
        var built = lane.built();
        var machine = lane.pos().getCenter();
        double x0 = machine.x, x1 = machine.x, z0 = machine.z, z1 = machine.z, y0 = machine.y;

        for (var pos : built) {
            x0 = Math.min(x0, pos.getX() + 0.5);
            x1 = Math.max(x1, pos.getX() + 0.5);
            z0 = Math.min(z0, pos.getZ() + 0.5);
            z1 = Math.max(z1, pos.getZ() + 0.5);
            y0 = Math.min(y0, pos.getY() + 0.5);
        }

        var middle = new Vec3((x0 + x1) / 2, (y0 + machine.y) / 2, (z0 + z1) / 2);
        var reach = Math.clamp(Math.max(x1 - x0, z1 - z0) / 2, 1.8, 5.5);
        List<Vec3> seen = new ArrayList<>(built.stream().map(BlockPos::getCenter).toList());

        for (var i = 0; i < 16; i++)
            seen.add(new Vec3(middle.x + Math.cos(i * Math.PI / 8) * reach, y0 - 0.4, middle.z + Math.sin(i * Math.PI / 8) * reach));

        Vec3 best = null;
        var most = -1.0;

        for (var turn = 0; turn < 24; turn++)
            for (var up : new double[] { 0.6, 0.8, 1 }) {
                double a = turn * Math.PI / 12, far = reach * 1.25 + 3.5;
                var eye = middle.add(Math.cos(a) * Math.cos(up) * far, Math.sin(up) * far, Math.sin(a) * Math.cos(up) * far);

                if (!level.getBlockState(BlockPos.containing(eye)).isAir())
                    continue;

                var score = 6.0 * (sees(level, eye, machine) ? 1 : 0) + seen.stream().filter(what -> sees(level, eye, what)).count() * 20.0 / seen.size() - up;

                if (score > most) {
                    most = score;
                    best = eye;
                }
            }

        player.connection.teleport(best.x, best.y - player.getEyeHeight(), best.z, 0, 0);
        gaze = middle;
    }

    private static boolean sees(ServerLevel level, Vec3 eye, Vec3 what) {
        var hit = level.clip(new ClipContext(eye, what, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(what) < 0.9;
    }

    private static void picture(String name) {
        var mc = Minecraft.getInstance();
        mc.execute(() -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), said -> {
        }));
    }

    private static void client(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1280, 720);
            DevWorld.create(mc, "ritual-mods");
        }

        if (mc.player == null)
            return;

        mc.options.hideGui = true;

        if (mc.screen != null)
            mc.setScreen(null);

        if (gaze != null)
            mc.player.lookAt(Anchor.EYES, gaze);
    }

    private static void end() {
        finished = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            REPORT.write(mc.gameDirectory.toPath().resolve("foxstweaks-ritual-mods-shot.txt"));
            mc.stop();
        });
    }
}
