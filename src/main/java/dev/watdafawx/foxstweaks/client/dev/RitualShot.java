package dev.watdafawx.foxstweaks.client.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

import com.mojang.logging.LogUtils;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AEColor;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.core.definitions.AEParts;
import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.items.CraftingTermMenu;
import appeng.parts.AEBasePart;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.dev.CheckReport;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.dev.ritual.MysticalRigs;
import dev.watdafawx.foxstweaks.dev.ritual.RitualRig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Pictures of one ritual craft: a pattern provider over a Mystical Agriculture infusion altar. {@code runRitualShot}. */
public final class RitualShot {
    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private record Step(int ticks, Runnable action, BooleanSupplier until, String name) {
    }

    private static final CheckReport REPORT = new CheckReport("Ritual pictures");
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 40;
    private static MeWorkshop me;
    private static BlockPos altar;
    private static AEBasePart terminal;
    private static RitualRig rig;
    private static RitualRig.Wanted wanted;
    private static volatile Future<ICraftingPlan> plan;
    private static volatile boolean answer;
    private static volatile long had;
    private static volatile Vec3 gaze;

    private RitualShot() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(RitualShot::onTick);
        script();
    }

    private static void step(int ticks, Runnable action) {
        STEPS.add(new Step(ticks, action, null, null));
    }

    private static void server(int ticks, OnServer what) {
        step(ticks, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayers().getFirst();

                try {
                    what.run(player.serverLevel(), player);
                } catch (Exception e) {
                    LogUtils.getLogger().error("ritual pictures", e);
                    REPORT.check("no exception on the server", false, e.toString());
                }
            });
        });
    }

    /** Asked on the server each tick until it holds. */
    private static void until(String name, int most, BooleanSupplier on) {
        STEPS.add(new Step(most, () -> {
        }, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.execute(() -> answer = on.getAsBoolean());
            return answer;
        }, name));
        step(1, () -> answer = false);
    }

    private static void shot(String name) {
        step(4, () -> {
            var mc = Minecraft.getInstance();
            Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
            });
        });
    }

    private static IGrid grid() {
        return me == null || !(Minecraft.getInstance().getSingleplayerServer().overworld().getBlockEntity(me.face) instanceof InterfaceBlockEntity be) ? null : be.getMainNode().getGrid();
    }

    private static long stored() {
        return grid().getStorageService().getInventory().getAvailableStacks().get(AEItemKey.of(wanted.out()));
    }

    private static void view(double x, double y, double z) {
        server(10, (level, player) -> {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.connection.teleport(altar.getX() + x, altar.getY() + y, altar.getZ() + z, 0, 0);
        });
        step(5, () -> {
            gaze = Vec3.atCenterOf(altar);
            Minecraft.getInstance().options.hideGui = true;
        });
        step(40, () -> {
        });
    }

    private static void script() {
        server(20, (level, player) -> {
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
            level.setDayTime(6000);
            altar = player.blockPosition().offset(0, 0, -9);
            me = new MeWorkshop(level, altar.offset(-3, 1, 0));
            me.build();
            level.setBlockAndUpdate(me.machine, Blocks.AIR.defaultBlockState());
            rig = MysticalRigs.all().get(1);
            rig.build(level, altar);
            PartHelper.setPart(level, me.face.south(), null, player, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
            terminal = PartHelper.setPart(level, me.face.south(), Direction.SOUTH, player, AEParts.CRAFTING_TERMINAL.get());
        });
        until("the ME network runs", 400, () -> me != null && me.ready());
        server(5, (level, player) -> {
            wanted = rig.wanted(level);
            LogUtils.getLogger().info("ritual pictures: {} from {}", wanted.out(), wanted.in());
            var storage = grid().getStorageService().getInventory();
            wanted.in().forEach(in -> storage.insert(AEItemKey.of(in), in.getCount(), Actionable.MODULATE, IActionSource.empty()));
            me.patterns(PatternDetailsHelper.encodeProcessingPattern(wanted.in().stream().map(in -> new GenericStack(AEItemKey.of(in), in.getCount())).toList(),
                    List.of(new GenericStack(AEItemKey.of(wanted.out()), wanted.out().getCount()))));
        });
        until("AE2 knows the pattern", 200, () -> grid().getCraftingService().isCraftable(AEItemKey.of(wanted.out())));
        view(4.5, 5, 6.5);
        shot("r1-before");
        // One craft for each look, a frame each tick, to make a film of.
        for (var style : ClientConfig.RitualStyle.values()) {
            step(1, () -> {
                ClientConfig.RITUAL_STYLE.set(style);
                plan = null;
            });
            server(5, (level, player) -> {
                var storage = grid().getStorageService().getInventory();
                wanted.in().forEach(in -> storage.insert(AEItemKey.of(in), in.getCount(), Actionable.MODULATE, IActionSource.empty()));
                had = stored();
                var self = IActionSource.ofMachine((InterfaceBlockEntity) level.getBlockEntity(me.face));
                plan = grid().getCraftingService().beginCraftingCalculation(level, () -> self, AEItemKey.of(wanted.out()), wanted.out().getCount(), CalculationStrategy.REPORT_MISSING_ITEMS);
            });
            until("AE2 plans it for " + style, 1000, () -> plan != null && plan.isDone());
            server(1, (level, player) -> {
                var self = IActionSource.ofMachine((InterfaceBlockEntity) level.getBlockEntity(me.face));
                var sent = grid().getCraftingService().submitJob(plan.get(), null, null, false, self);
                REPORT.check("AE2 starts the job for " + style, sent.successful(), String.valueOf(sent.errorCode()));
            });
            step(12, () -> {
            });

            for (var i = 0; i < 80; i++) {
                var name = "film-" + style.name().toLowerCase(Locale.ROOT) + "-" + String.format("%03d", i) + ".png";
                step(1, () -> {
                    var mc = Minecraft.getInstance();
                    Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), m -> {
                    });
                });
            }

            until("the result of " + style + " is back in the network", 1500, () -> stored() > had);
            step(40, () -> {
            });
        }

        server(5, (level, player) -> {
            player.connection.teleport(me.face.getX() + 0.5, me.face.getY() - 1, me.face.getZ() + 3.5, 180, 0);
            MenuOpener.open(CraftingTermMenu.TYPE, player, MenuLocators.forPart(terminal));
        });
        step(30, () -> {
            gaze = null;
            Minecraft.getInstance().options.hideGui = false;
        });
        shot("r5-terminal");
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1280, 720);
            WiresShot.scale(mc, 2);
            DevWorld.create(mc, "ritual");
        }

        if (mc.player == null || mc.level == null || next == 0 && mc.getMainRenderTarget().width != 1280)
            return;

        if (gaze != null)
            mc.player.lookAt(Anchor.EYES, gaze);

        var step = next < STEPS.size() ? STEPS.get(next) : null;
        var last = --wait <= 0;

        if (step != null && !last && step.until == null)
            return;

        try {
            if (step == null) {
                end(mc);
                return;
            }

            if (step.until != null) {
                var so = step.until.getAsBoolean();

                if (!so && !last)
                    return;

                REPORT.check(step.name, so, "not after " + step.ticks + " ticks");

                if (!so) {
                    end(mc);
                    return;
                }
            }

            step.action.run();
            next++;
            wait = next < STEPS.size() ? STEPS.get(next).ticks : 5;
        } catch (Throwable t) {
            LogUtils.getLogger().error("ritual pictures: step {}", next, t);
            REPORT.check("no exception at step " + next, false, t.toString());
            end(mc);
        }
    }

    private static void end(Minecraft mc) {
        finished = true;
        REPORT.write(mc.gameDirectory.toPath().resolve("foxstweaks-ritual-shot.txt"));
        mc.stop();
    }
}
