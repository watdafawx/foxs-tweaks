package dev.watdafawx.foxstweaks.client.dev;

import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.DoubleConsumer;
import java.util.function.Function;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.raven.RavenShelfDev;
import dev.watdafawx.foxstweaks.raven.RavenShelf;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlock;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import dev.watdafawx.foxstweaks.raven.RavenShelfNetwork;
import dev.watdafawx.foxstweaks.raven.RavenShelfSettings;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only check and film set of the Bookshelf of the Raven (run {@code build.bat runRavenShelfCheck} on rig, game dir run-raven/):
 * a Raven table and the shelf in a small library, PASS/FAIL on what tables read, on the screen and on the server's checks, then one
 * clip per effect.
 *
 * <p>Filming does not run in real time. {@link Util#timeSource} is replaced by a clock that moves exactly 1/30 s per drawn frame, so
 * the game, however slow the shaders are, plays at an even pace in the result. Frames are appended as JPEGs to
 * {@code screenshots/<clip>.mjpeg}; {@code tools/raven-shelf/encode.py} makes MP4s of them on FOX.
 *
 * <p>{@code -Pclips=eye,orbit} films only those, {@code -Pdraft} keeps every tenth frame.
 */
public final class RavenShelfCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int FPS = 30;
    private static final BlockPos TABLE = new BlockPos(0, -60, 0);
    private static final BlockPos SHELF = new BlockPos(0, -59, -2);
    private static final boolean DRAFT = Boolean.getBoolean("foxstweaks.ravenDraft");
    private static final Set<String> ONLY = Set.of(System.getProperty("foxstweaks.ravenClips", "").split(","));

    private record Step(int waitTicks, Runnable run) {
    }

    private record View(Vec3 eye, Vec3 at) {
    }

    /** One clip: how long, where the camera is at a second, what happens at a second. */
    private static final class Clip {
        final String name;
        final double seconds;
        Function<Double, View> camera;
        Runnable before = () -> {
        };
        DoubleConsumer during = t -> {
        };
        double fov = 50;
        boolean gui;
        /** Frames that pass unseen before the first one. */
        int settle = 45;

        Clip(String name, double seconds) {
            this.name = name;
            this.seconds = seconds;
        }
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<Clip> CLIPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<String> CAPTIONS = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(RavenShelfCheck::onTick);
        NeoForge.EVENT_BUS.addListener(RavenShelfCheck::beforeFrame);
        NeoForge.EVENT_BUS.addListener(RavenShelfCheck::afterFrame);
        NeoForge.EVENT_BUS.addListener(RavenShelfCheck::pointer);
        // Whoever clicks on that machine meanwhile must not take the set apart.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered e) -> {
            e.setSwingHand(false);
            e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.BlockEvent.BreakEvent e) -> e.setCanceled(true));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderHighlightEvent.Block e) -> e.setCanceled(clip != null));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderHandEvent e) -> e.setCanceled(clip != null));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Pre e) -> e.setCanceled(clip != null));
        scenarios();
        clips();
    }

    // ================================================================ checks

    private static void scenarios() {
        add(60, () -> {
            onServer(p -> {
                var level = p.serverLevel();
                level.setDayTime(15000);
                level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
                level.setWeatherParameters(24000, 0, false, false);
                build(level);
                p.teleportTo(level, 0.5, -60, 3.2, 180, 10);
                return null;
            });
            var mc = Minecraft.getInstance();
            mc.options.guiScale().set(3);
            mc.options.bobView().set(false);
            mc.options.fovEffectScale().set(0.0);
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();
            all(true);
            RavenShelfDev.mood(0);
            RavenShelfDev.eye(false);
        });

        add(40, () -> {
            var before = onServer(p -> RavenShelfCheckApoth.gather(p.level(), TABLE));
            check("a table with no shelf reads 0 / 15 / 0", before.eterna() == 0 && before.quanta() == 15 && before.arcana() == 0, before.toString());
            onServer(p -> {
                p.serverLevel().setBlockAndUpdate(SHELF, shelfState());
                return null;
            });
        });
        add(20, () -> {
            var fresh = shelf();
            check("the shelf placed on both sides", fresh != null && serverShelf() != null, "client " + fresh);
            for (var s : new RavenShelfSettings[] {new RavenShelfSettings(63, 41, 27, true, false, true), new RavenShelfSettings(0, 0, 0, false, true, false),
                    new RavenShelfSettings(100, 100, 100, true, true, true)}) {
                var read = onServer(p -> {
                    serverShelf(p).setSettings(s);
                    return RavenShelfCheckApoth.gather(p.level(), TABLE);
                });
                check("table reads " + s.eterna() + " / " + s.quanta() + " / " + s.arcana(), read.eterna() == s.eterna() && read.quanta() == s.quanta() && read.arcana() == s.arcana()
                        && read.treasure() == s.treasure() && read.stable() == s.stable() && read.clues() > 32 == s.clues(), read.toString());
            }
            infusers();
            weakShelves();
            caps();
            refusals();
            save();
            onServer(p -> {
                serverShelf(p).setSettings(new RavenShelfSettings(20, 15, 10, false, false, false));
                return null;
            });
        });

        // the screen, by real input
        add(10, () -> {
            var mc = Minecraft.getInstance();
            var hit = new BlockHitResult(SHELF.getCenter().add(0, 0, 0.5), Direction.SOUTH, SHELF, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        });
        add(6, () -> {
            var screen = Minecraft.getInstance().screen;
            check("right-click opens the screen", RavenShelfDev.isOpen(screen), String.valueOf(screen));
            for (int scale = 2; scale <= 4; scale++) {
                Minecraft.getInstance().options.guiScale().set(scale);
                Minecraft.getInstance().resizeDisplay();
                var bad = RavenShelfDev.layout(Minecraft.getInstance().screen);
                check("screen layout at GUI scale " + scale, bad == null, bad);
            }
            Minecraft.getInstance().options.guiScale().set(3);
            Minecraft.getInstance().resizeDisplay();
            int[] want = {78, 52, 91};
            for (int row = 0; row < 3; row++) {
                var from = RavenShelfDev.sliderAt(Minecraft.getInstance().screen, row, 5);
                var to = RavenShelfDev.sliderAt(Minecraft.getInstance().screen, row, want[row]);
                RealInput.press(from[0], from[1]);
                Minecraft.getInstance().screen.mouseDragged(to[0], to[1], 0, to[0] - from[0], 0);
                RealInput.release(to[0], to[1]);
            }
            for (int i = 0; i < 3; i++) {
                var at = RavenShelfDev.switchAt(Minecraft.getInstance().screen, i);
                RealInput.click(at[0], at[1]);
            }
        });
        add(12, () -> {
            var s = onServer(p -> serverShelf(p).settings());
            check("dragging the sliders and clicking the switches set the server's shelf", s.equals(new RavenShelfSettings(78, 52, 91, true, true, true)), s.toString());
            var read = onServer(p -> RavenShelfCheckApoth.gather(p.level(), TABLE));
            still("raven-gui");
            check("and the table reads them", read.eterna() == 78 && read.quanta() == 52 && read.arcana() == 91, read.toString());
            Minecraft.getInstance().screen.onClose();
        });

        // someone at the table: the server notices, the client's tome sets off
        add(4, () -> {
            var mc = Minecraft.getInstance();
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(TABLE.getCenter().add(0, 0.25, 0), Direction.UP, TABLE, false));
        });
        add(30, () -> {
            check("an open Raven table marks the shelf busy", TABLE.equals(shelf().busy()), "busy " + shelf().busy() + ", screen " + Minecraft.getInstance().screen);
            check("the tome is on its way", RavenShelfDev.familiar(shelf()) > 0, "" + RavenShelfDev.familiar(shelf()));
            woken = shelf().awakenings;
            check("sliders alone do not awaken it", woken == 0 && RavenShelfDev.awake(shelf()) == 0, woken + ", " + RavenShelfDev.awake(shelf()));
            check("a sword is enchanted at the Raven table", enchant(), "");
        });
        add(12, () -> {
            check("and that awakens the shelf", shelf().awakenings == woken + 1 && RavenShelfDev.awake(shelf()) > 0, shelf().awakenings + ", " + RavenShelfDev.awake(shelf()));
            check("another right after it does not", enchant(), "");
        });
        add(12, () -> {
            check("(still once)", shelf().awakenings == woken + 1, "" + shelf().awakenings);
            if (Minecraft.getInstance().player.containerMenu != Minecraft.getInstance().player.inventoryMenu)
                Minecraft.getInstance().player.closeContainer();
        });
        add(20, () -> check("closing it frees the tome", shelf().busy() == null, "busy " + shelf().busy()));

        machines();

        add(1, () -> {
            int titles = RavenShelfDev.differentTitles(100);
            check("100 looks bring 100 different titles", titles >= 99, "" + titles);
            RavenShelfDev.eye(false);
            RavenShelfDev.aimed(false);
            RavenShelfDev.watched(true);
            arrangement = RavenShelfDev.arrangement(shelf());
        });
        add(130, () -> {
            check("books trade places in plain sight", !arrangement.equals(RavenShelfDev.arrangement(shelf())), "");
            RavenShelfDev.aimed(null);
            RavenShelfDev.watched(null);
            decorate();
            writeReport();
        });
        add(40, RavenShelfCheck::nextClip);
    }

    private static String arrangement = "";
    private static int woken;

    /** Enchants a sword at the table whose menu is open, as the player's click on the third option does. */
    private static boolean enchant() {
        return onServer(p -> {
            var menu = p.containerMenu;
            menu.getSlot(0).set(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD));
            menu.getSlot(1).set(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LAPIS_LAZULI, 64));
            boolean done = menu.clickMenuButton(p, 2) && menu.getSlot(0).getItem().isEnchanted();
            menu.getSlot(0).set(net.minecraft.world.item.ItemStack.EMPTY);
            menu.getSlot(1).set(net.minecraft.world.item.ItemStack.EMPTY);
            return done;
        });
    }

    /** A new shelf in the old one's place, rested and ready to awaken. */
    private static void freshShelf(int e, int q, int a) {
        onServer(p -> {
            p.serverLevel().setBlockAndUpdate(SHELF, Blocks.AIR.defaultBlockState());
            p.serverLevel().setBlockAndUpdate(SHELF, shelfState());
            return null;
        });
        set(e, q, a);
    }

    /** The two infusers: Fuzs' reads the shelf through its menu; Create's calls the tome while it works. */
    private static void machines() {
        if (!ModList.get().isLoaded("enchantinginfuser") || !ModList.get().isLoaded("create_enchantment_industry")) {
            add(1, () -> log("SKIP the infusers: Enchanting Infuser or Create: Enchantment Industry is not installed"));
            return;
        }
        add(1, () -> onServer(p -> {
            serverShelf(p).setSettings(new RavenShelfSettings(72, 48, 24, true, false, false));
            p.serverLevel().setBlockAndUpdate(TABLE, other("enchantinginfuser:advanced_enchanting_infuser"));
            return null;
        }));
        add(65, () -> {
            var mc = Minecraft.getInstance();
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(TABLE.getCenter().add(0, 0.25, 0), Direction.UP, TABLE, false));
        });
        add(15, () -> {
            var read = onServer(p -> RavenShelfCheckApoth.infuser(p.containerMenu));
            check("the Enchanting Infuser reads 72 / 48 / 24 with treasure", read != null && read.eterna() == 72 && read.quanta() == 48 && read.arcana() == 24 && read.treasure(), String.valueOf(read));
            check("an open Enchanting Infuser marks the shelf busy", TABLE.equals(shelf().busy()), "busy " + shelf().busy());
            Minecraft.getInstance().player.closeContainer();
            onServer(p -> {
                serverShelf(p).setSettings(new RavenShelfSettings(30, 20, 10, false, false, false));
                infuserRig(p.serverLevel(), true);
                feed(p.serverLevel(), 3);
                return null;
            });
        });
        // Create's infuser looks at its shelves again every ten seconds.
        add(215, () -> {
            var m = onServer(p -> Rig.read(p.serverLevel()));
            check("a real Create infuser reads 30 / 20 / 10 by itself", m.stats.contains("30") && m.stats.contains("20") && m.stats.contains("10"), m.toString());
            woken = shelf().awakenings;
            check("too weak for the recipe: it stands still, the shelf stays idle", !m.running && m.done == 0 && shelf().busy() == null, m + ", busy " + shelf().busy());
            check("the runes run to the infuser", INFUSER.equals(RavenShelfDev.runeTarget(shelf())), "" + RavenShelfDev.runeTarget(shelf()));
            onServer(p -> RavenShelfNetwork.apply(p, new RavenShelfNetwork.SetShelf(SHELF, new RavenShelfSettings(60, 40, 40, false, false, false))));
        });
        add(230, () -> {
            var m = onServer(p -> Rig.read(p.serverLevel()));
            check("sliders up to 60 / 40 / 40: it starts working", m.stats.contains("60") && (m.running || m.done > 0), m.toString());
        });
        add(60, () -> {
            var m = onServer(p -> Rig.read(p.serverLevel()));
            check("the working infuser calls the tome", INFUSER.equals(shelf().busy()) && RavenShelfDev.familiar(shelf()) > 0, m + ", busy " + shelf().busy() + ", tome " + RavenShelfDev.familiar(shelf()));
        });
        add(260, () -> {
            var m = onServer(p -> Rig.read(p.serverLevel()));
            check("three dormant deepshelves became three deepshelves, for experience", m.done == 3 && m.left == 0 && m.fluid < Rig.filled, m + " of " + Rig.filled + " mB");
            check("out of work, the infuser lets the tome go", !m.running && shelf().busy() == null, m + ", busy " + shelf().busy());
            check("its first finished item awakened the shelf, the next ones did not", shelf().awakenings == woken + 1, woken + " -> " + shelf().awakenings);
            onServer(p -> {
                infuserRig(p.serverLevel(), false);
                return null;
            });
        });
    }

    private static final BlockPos BASIN = TABLE;
    private static final BlockPos INFUSER = TABLE.above(2);

    /** Create's infuser as a player builds it: over a basin with one block between, its tank full of experience. */
    private static void infuserRig(ServerLevel level, boolean on) {
        for (var at : new BlockPos[] {INFUSER, BASIN})
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        if (!on) {
            level.setBlockAndUpdate(TABLE, other("apothic_enchanting:raven_enchanting_table"));
            return;
        }
        level.setBlockAndUpdate(BASIN, other("create:basin"));
        level.setBlockAndUpdate(INFUSER, other("create_enchantment_industry:infuser").setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.SOUTH));
        var tank = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, INFUSER, Direction.UP);
        var experience = BuiltInRegistries.FLUID.get(ResourceLocation.parse("create_enchantment_industry:experience"));
        Rig.filled = tank.fill(new net.neoforged.neoforge.fluids.FluidStack(experience, 100_000), net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
    }

    private static void feed(ServerLevel level, int count) {
        var basin = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, BASIN, Direction.UP);
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse("apothic_enchanting:dormant_deepshelf"));
        var rest = net.neoforged.neoforge.items.ItemHandlerHelper.insertItem(basin, new net.minecraft.world.item.ItemStack(item, count), false);
        if (!rest.isEmpty())
            throw new IllegalStateException("the basin refused " + rest);
    }

    /** What the machine is doing, read from outside. */
    private record Rig(boolean running, String stats, int left, int done, int fluid) {
        static int filled;

        static Rig read(ServerLevel level) {
            var be = level.getBlockEntity(INFUSER);
            int left = 0, done = 0;
            var basin = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, BASIN, null);
            for (int i = 0; i < basin.getSlots(); i++) {
                var stack = basin.getStackInSlot(i);
                var id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                left += id.equals("dormant_deepshelf") ? stack.getCount() : 0;
                done += id.equals("deepshelf") ? stack.getCount() : 0;
            }
            var tank = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, INFUSER, Direction.UP);
            try {
                return new Rig(be.getClass().getField("running").getBoolean(be), String.valueOf(be.getClass().getField("infusionStats").get(be)), left, done, tank.getFluidInTank(0).getAmount());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Create: Enchantment Industry's infuser reads around the block below itself. */
    private static void infusers() {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_enchantment_industry:infuser"));
        if (block == Blocks.AIR) {
            log("SKIP Create: Enchantment Industry is not installed");
            return;
        }
        var text = onServer(p -> {
            var level = p.serverLevel();
            serverShelf(p).setSettings(new RavenShelfSettings(66, 33, 44, false, true, false));
            var old = level.getBlockState(TABLE);
            level.setBlockAndUpdate(TABLE, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(TABLE.above(), block.defaultBlockState());
            try {
                var be = level.getBlockEntity(TABLE.above());
                var update = be.getClass().getDeclaredMethod("updateInfusionStats");
                update.setAccessible(true);
                update.invoke(be);
                return String.valueOf(be.getClass().getField("infusionStats").get(be));
            } catch (ReflectiveOperationException e) {
                return e.toString();
            } finally {
                level.setBlockAndUpdate(TABLE.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(TABLE, old);
            }
        });
        check("Create: Enchantment Industry's infuser reads 66 / 33 / 44", text.contains("66") && text.contains("33") && text.contains("44"), text);
        log("     infuser stats: " + text);
    }

    private static void weakShelves() {
        var read = onServer(p -> {
            var level = p.serverLevel();
            serverShelf(p).setSettings(new RavenShelfSettings(40, 15, 0, false, false, false));
            level.setBlockAndUpdate(TABLE.offset(2, 0, 0), Blocks.BOOKSHELF.defaultBlockState());
            level.setBlockAndUpdate(TABLE.offset(-2, 0, 0), Blocks.BOOKSHELF.defaultBlockState());
            var r = RavenShelfCheckApoth.gather(level, TABLE);
            level.setBlockAndUpdate(TABLE.offset(2, 0, 0), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(TABLE.offset(-2, 0, 0), Blocks.AIR.defaultBlockState());
            return r;
        });
        check("vanilla shelves beside it do not push Eterna past the slider", read.eterna() == 40, read.toString());
    }

    private static void caps() {
        var read = onServer(p -> {
            serverShelf(p).setSettings(new RavenShelfSettings(100, 100, 100, true, true, true));
            ServerConfig.RAVEN_SHELF_MAX_ETERNA.set(50);
            ServerConfig.RAVEN_SHELF_TREASURE.set(false);
            var r = RavenShelfCheckApoth.gather(p.level(), TABLE);
            boolean took = RavenShelfNetwork.apply(p, new RavenShelfNetwork.SetShelf(SHELF, new RavenShelfSettings(999, -5, 60, true, false, false)));
            var s = serverShelf(p).settings();
            ServerConfig.RAVEN_SHELF_MAX_ETERNA.set(100);
            ServerConfig.RAVEN_SHELF_TREASURE.set(true);
            return new Object[] {r, took, s};
        });
        var r = (RavenShelfCheckApoth.Read) read[0];
        check("lowering a cap reaches a placed shelf", r.eterna() == 50 && !r.treasure(), r.toString());
        check("a request past the caps is clamped", (boolean) read[1] && read[2].equals(new RavenShelfSettings(50, 0, 60, false, false, false)), String.valueOf(read[2]));
    }

    private static void refusals() {
        var ok = onServer(p -> {
            var home = p.position();
            var wish = new RavenShelfNetwork.SetShelf(SHELF, new RavenShelfSettings(1, 2, 3, false, false, false));
            serverShelf(p).setSettings(new RavenShelfSettings(10, 10, 10, false, false, false));
            p.setPos(40, -60, 40);
            boolean far = RavenShelfNetwork.apply(p, wish);
            p.setPos(home);
            boolean notShelf = RavenShelfNetwork.apply(p, new RavenShelfNetwork.SetShelf(TABLE, wish.settings()));
            return !far && !notShelf && serverShelf(p).settings().eterna() == 10;
        });
        check("a far-off player and a wrong block are refused", ok, "");
    }

    private static void save() {
        var ok = onServer(p -> {
            var s = new RavenShelfSettings(12, 34, 56, true, false, true);
            var be = serverShelf(p);
            be.setSettings(s);
            var copy = new RavenShelfBlockEntity(SHELF, be.getBlockState());
            copy.loadWithComponents(be.saveWithFullMetadata(p.registryAccess()), p.registryAccess());
            var item = new net.minecraft.world.item.ItemStack(RavenShelf.ITEM.get());
            item.applyComponents(be.collectComponents());
            var drops = Block.getDrops(be.getBlockState(), p.serverLevel(), SHELF, be);
            return copy.settings().equals(s) && s.equals(item.get(RavenShelf.SETTINGS.get()))
                    && drops.size() == 1 && s.equals(drops.get(0).get(RavenShelf.SETTINGS.get()));
        });
        check("settings survive saving and travel on the dropped item", ok, "");
        var recipe = onServer(p -> p.server.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("foxstweaks", "raven_bookshelf")).isPresent());
        check("the recipe loaded", recipe, "");
    }

    // ================================================================ the set

    private static BlockState shelfState() {
        return RavenShelf.BLOCK.get().defaultBlockState().setValue(RavenShelfBlock.FACING, Direction.SOUTH);
    }

    private static void build(ServerLevel level) {
        for (int x = -9; x <= 9; x++)
            for (int z = -8; z <= 9; z++) {
                double r = Math.hypot(x, z);
                var floor = r < 1.5 ? Blocks.CHISELED_DEEPSLATE : r > 3.4 && r < 4.6 ? Blocks.POLISHED_BLACKSTONE_BRICKS
                        : (x + z & 1) == 0 ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES;
                level.setBlockAndUpdate(new BlockPos(x, -61, z), floor.defaultBlockState());
                for (int y = -60; y < -48; y++)
                    level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
        level.setBlockAndUpdate(SHELF.below(), Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState());
        level.setBlockAndUpdate(TABLE, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("apothic_enchanting:raven_enchanting_table")).defaultBlockState());
    }

    /** The library around it, all of it out of the table's reach so the readings above stay clean. */
    private static void decorate() {
        onServer(p -> {
            var level = p.serverLevel();
            // A dark hall: the shelf and its light are the brightest things in it.
            var tiles = Blocks.DEEPSLATE_TILES.defaultBlockState();
            var bricks = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            var column = Blocks.POLISHED_BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
            var crown = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
            for (int x = -8; x <= 8; x++) {
                boolean pillar = Math.abs(x) % 4 == 3;
                for (int y = 0; y < (pillar ? 5 : 4); y++)
                    level.setBlockAndUpdate(new BlockPos(x, -60 + y, -6), pillar ? y == 4 ? crown : column : y == 0 || y == 3 ? bricks
                            : other(Math.floorMod(x * 5 + y * 3, 7) < 5 ? "apothic_enchanting:deepshelf" : "apothic_enchanting:echoing_sculkshelf"));
                for (int y = -60; y < -55 && !pillar; y++)
                    level.setBlockAndUpdate(new BlockPos(x, y, -7), tiles);
            }
            for (int s = -1; s <= 1; s += 2) {
                for (int z = -4; z <= 4; z += 4) {
                    for (int y = 0; y < 5; y++)
                        level.setBlockAndUpdate(new BlockPos(7 * s, -60 + y, z), y == 4 ? crown : column);
                    level.setBlockAndUpdate(new BlockPos(6 * s, -56, z), Blocks.DARK_OAK_FENCE.defaultBlockState());
                    level.setBlockAndUpdate(new BlockPos(6 * s, -57, z), Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
                }
                for (int z = -3; z <= 3; z++)
                    if (z != 0)
                        for (int y = 0; y < 3; y++)
                            level.setBlockAndUpdate(new BlockPos(7 * s, -60 + y, z), y == 2 ? Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState() : other("apothic_enchanting:deepshelf"));
                level.setBlockAndUpdate(new BlockPos(4 * s, -60, -5), candles(Blocks.PURPLE_CANDLE, 3));
                level.setBlockAndUpdate(new BlockPos(5 * s, -60, -5), candles(Blocks.BLACK_CANDLE, 4));
                level.setBlockAndUpdate(new BlockPos(6 * s, -60, -3), candles(Blocks.PURPLE_CANDLE, 2));
            }
            // Unseen fill light in front of the shelf.
            level.setBlockAndUpdate(new BlockPos(0, -57, 1), Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, 13));
            return null;
        });
    }

    private static BlockState other(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
    }

    private static BlockState candles(Block block, int count) {
        return block.defaultBlockState().setValue(CandleBlock.CANDLES, count).setValue(CandleBlock.LIT, true);
    }

    // ================================================================ the clips

    private static final Vec3 SEE = new Vec3(0.5, -58.45, -1.0);

    private static Vec3 v(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    private static double ease(double a, double b, double t) {
        t = Mth.clamp((t - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void set(int e, int q, int a) {
        onServer(p -> {
            serverShelf(p).setSettings(new RavenShelfSettings(e, q, a, false, false, false));
            return null;
        });
    }

    private static final ModConfigSpec.BooleanValue[] EFFECTS = {ClientConfig.RAVEN_SHUFFLE, ClientConfig.RAVEN_TITLES, ClientConfig.RAVEN_EYE, ClientConfig.RAVEN_ORBIT,
            ClientConfig.RAVEN_RUNES, ClientConfig.RAVEN_FAMILIAR, ClientConfig.RAVEN_AWAKENING, ClientConfig.RAVEN_ENDLESS, ClientConfig.RAVEN_MOODS};

    private static void all(boolean on) {
        for (var e : EFFECTS)
            e.set(on);
    }

    private static void only(ModConfigSpec.BooleanValue... on) {
        all(false);
        for (var e : on)
            e.set(true);
    }

    private static void caption(String text) {
        CAPTIONS.add(clip.name + "|" + (frame < 0 ? 0 : frame) + "|" + text);
    }

    private static Clip clip(String name, double seconds) {
        var c = new Clip(name, seconds);
        CLIPS.add(c);
        return c;
    }

    /** Runs once when a clip passes a second. */
    private static boolean at(double now, double when) {
        return now >= when && now - 1.0 / FPS < when;
    }

    private static void clips() {
        var c = clip("1-shuffle-books-trade-places", 16);
        c.before = () -> {
            only(ClientConfig.RAVEN_SHUFFLE);
            RavenShelfDev.aimed(false);
            set(70, 60, 65);
        };
        c.camera = t -> {
            double a = 0.42 - 0.07 * t;
            return new View(v(0.5 + Math.sin(a) * 2.45, -58.2, -1.5 + Math.cos(a) * 2.45), v(0.5, -58.45, -1.1));
        };

        c = clip("2-title-runes-resolve", 15);
        c.before = () -> {
            only(ClientConfig.RAVEN_TITLES);
            set(45, 20, 85);
            RavenShelfDev.aimed(false);
        };
        c.camera = t -> {
            double away = 1 - ease(0.2, 1.0, t) + ease(5.0, 5.6, t) - ease(6.0, 6.7, t) + ease(10.4, 11.0, t) - ease(11.4, 12.1, t);
            return new View(v(0.95, -58.1, 1.15), v(0.5 + away * 3.4, -57.98 - away * 0.4, -1.5));
        };
        c.during = t -> RavenShelfDev.aimed(t > 0.8 && t < 5.1 || t > 6.4 && t < 10.5 || t > 11.8);

        c = clip("3-eye-follows-you", 14);
        c.before = () -> {
            only(ClientConfig.RAVEN_EYE);
            set(25, 10, 95);
            RavenShelfDev.eye(false);
        };
        c.fov = 42;
        c.camera = t -> {
            double a = Math.sin(Math.max(0, t - 3.2) * 0.95) * 0.95, up = Math.sin(Math.max(0, t - 5) * 0.8) * 0.55;
            return new View(v(0.5 + Math.sin(a) * 2.25, -58.35 + up, -1.5 + Math.cos(a) * 2.25), v(0.5, -58.5, -1.2));
        };
        c.during = t -> {
            if (at(t, 1.0))
                RavenShelfDev.eye(true);
            if (at(t, 12.6))
                RavenShelfDev.eye(false);
        };

        c = clip("4a-books-orbit-quanta-jitter", 15);
        c.before = () -> {
            only(ClientConfig.RAVEN_ORBIT);
            set(70, 10, 60);
        };
        c.camera = t -> {
            double a = 1.15 - t * 0.035;
            return new View(v(0.5 + Math.sin(a) * 3.4, -57.6, -1.5 + Math.cos(a) * 4.0), v(0.5, -58.45, -1.5));
        };
        c.during = t -> {
            if (at(t, 0))
                caption("Quanta 10");
            if (at(t, 8.5)) {
                caption("Quanta 100");
                set(70, 100, 60);
            }
        };

        c = clip("4b-runes-stream-to-table", 11);
        c.before = () -> {
            only(ClientConfig.RAVEN_RUNES);
            set(100, 0, 0);
        };
        c.camera = t -> {
            double a = 1.15 - t * 0.035;
            return new View(v(0.5 + Math.sin(a) * 3.5, -57.75, -0.5 + Math.cos(a) * 3.5), v(0.5, -58.6, -0.55));
        };
        c.during = t -> {
            if (at(t, 0))
                caption("Eterna 100");
            if (at(t, 3)) {
                caption("Quanta 100");
                set(0, 100, 0);
            }
            if (at(t, 5.5)) {
                caption("Arcana 100");
                set(0, 0, 100);
            }
            if (at(t, 8)) {
                caption("All three");
                set(80, 80, 80);
            }
        };

        c = clip("5-familiar-raven-tome", 17);
        c.before = () -> {
            only(ClientConfig.RAVEN_FAMILIAR);
            set(60, 25, 80);
        };
        c.camera = t -> {
            double a = 1.02 - t * 0.012, r = 3.9 - 0.7 * ease(4, 7, t) + 0.7 * ease(12, 13.5, t);
            return new View(v(0.5 + Math.sin(a) * r, -57.55, -0.4 + Math.cos(a) * r), v(0.5, -58.1, -0.7));
        };
        c.during = t -> {
            if (at(t, 1.0))
                tableMenu(true);
            if (at(t, 12.3))
                tableMenu(false);
        };

        c = clip("6-awakening-after-enchanting", 18);
        c.before = () -> {
            only(ClientConfig.RAVEN_AWAKENING);
            freshShelf(80, 45, 75);
        };
        c.fov = 62;
        c.camera = t -> {
            double up = ease(3.0, 6.0, t), a = 0.55 + t * 0.03;
            return new View(v(0.5 + Math.sin(a) * (4.2 + up * 0.6), -57.9 - up * 0.5, -1.5 + Math.cos(a) * (4.2 + up * 0.6)), v(0.5, -58.2 + up * 1.25, -1.5));
        };
        c.during = t -> {
            if (at(t, 0.2))
                tableMenu(true);
            if (at(t, 1.6)) {
                caption("A sword is enchanted");
                if (!enchant())
                    LOG.error("clip 6: nothing enchanted");
            }
            if (at(t, 4))
                tableMenu(false);
        };

        c = clip("7-endless-library-inside", 24);
        c.before = () -> {
            only(ClientConfig.RAVEN_ENDLESS);
            RavenShelfDev.aimed(false);
            set(35, 20, 80);
        };
        c.fov = 46;
        c.camera = t -> {
            double near = ease(1.5, 5, t) + 0.35 * ease(8, 11, t) - 0.6 * ease(22, 23.9, t), side = Math.sin(Math.max(0, t - 3) * 0.6);
            return new View(v(0.5 + side * (0.9 - 0.45 * near), -58.45 + 0.16 * Math.sin(t * 0.8), 1.9 - 1.75 * near), v(0.5 + side * 0.06, -58.5, -1.4));
        };

        c.during = t -> RavenShelfDev.aimed(t > 2.6 && t < 23);

        c = clip("8-moods-of-the-day", 27);
        c.before = () -> {
            only(ClientConfig.RAVEN_MOODS, ClientConfig.RAVEN_EYE, ClientConfig.RAVEN_TITLES);
            set(60, 35, 75);
            RavenShelfDev.aimed(false);
            RavenShelfDev.mood(1);
            RavenShelfDev.eye(true);
        };
        c.fov = 54;
        c.camera = t -> {
            double a = Math.sin(t * 0.55) * 0.5;
            return new View(v(0.5 + Math.sin(a) * 2.35, -58.2, -1.5 + Math.cos(a) * 2.35), v(0.5, -58.12, -1.2));
        };
        c.during = t -> {
            for (int m = 1; m <= 5; m++)
                if (at(t, (m - 1) * 5.4)) {
                    RavenShelfDev.mood(m);
                    caption(List.of("Sleepy", "Curious", "Restless", "Proud", "Mischievous").get(m - 1));
                }
            RavenShelfDev.aimed(t > 23 ? Boolean.TRUE : Boolean.FALSE);
            RavenShelfDev.eye(true);
        };

        c = clip("9-everything-together", 22);
        c.before = () -> {
            all(true);
            RavenShelfDev.mood(2);
            freshShelf(55, 30, 70);
        };
        c.fov = 56;
        c.camera = t -> {
            double up = ease(13.2, 16, t), a = 0.95 - t * 0.02, r = 3.4 + up * 0.9;
            return new View(v(0.5 + Math.sin(a) * r, -57.7 - up * 0.5, -1.2 + Math.cos(a) * r), v(0.5, -58.35 + up * 1.15, -1.2));
        };
        c.during = t -> {
            RavenShelfDev.aimed(t > 1.5 && t < 8);
            if (at(t, 5.5))
                tableMenu(true);
            if (at(t, 12))
                enchant();
            if (at(t, 14))
                tableMenu(false);
        };

        c = clip("10-gui-sliders-live", 15);
        c.gui = true;
        c.before = () -> {
            all(true);
            RavenShelfDev.mood(2);
            RavenShelfDev.aimed(false);
            set(10, 5, 5);
        };
        c.camera = t -> new View(v(0.7, -58.0, 1.4), v(0.72, -58.35, -1.5));
        c.during = RavenShelfCheck::driveGui;

        c = clip("11-top-sides-back-bottom", 24);
        c.before = () -> {
            only(ClientConfig.RAVEN_ENDLESS);
            RavenShelfDev.aimed(false);
            set(40, 30, 70);
            showcase(true);
        };
        c.fov = 62;
        c.camera = t -> {
            // Once around it, up over the lid, then down to look at it from below.
            double up = ease(11.3, 13.2, t) - ease(17.2, 19, t), low = ease(17.8, 20, t);
            double a = 0.35 + ease(0.3, 11.3, t) * Math.PI * 2 + ease(11.5, 17.5, t) * 0.5 - low * 0.85;
            double r = 1.9 - low * 1.78 - up * 1.2;
            return new View(v(0.5 + Math.sin(a) * r, -57.95 + up * 0.6 - low * 1.95, -1.5 + Math.cos(a) * r),
                    v(0.5, -58.5 + up * 0.5 - low * 0.45, -1.5));
        };
        c.during = t -> {
            if (at(t, 0.2))
                caption("Folded wings on the sides, a tail fan on the back");
            if (at(t, 11.8))
                caption("On top: a grimoire on a bed of feathers");
            if (at(t, 18.2))
                caption("Underneath: the raven's seal");
            if (at(t, 23.9))
                showcase(false);
        };

        if (!ModList.get().isLoaded("create_enchantment_industry"))
            return;

        c = clip("12-create-infuser-at-work", 20);
        c.before = () -> {
            only(ClientConfig.RAVEN_RUNES, ClientConfig.RAVEN_FAMILIAR, ClientConfig.RAVEN_AWAKENING);
            freshShelf(60, 40, 40);
            onServer(p -> {
                infuserRig(p.serverLevel(), true);
                return null;
            });
        };
        c.settle = 330; // the infuser rereads its shelves every ten seconds
        c.fov = 54;
        c.camera = t -> {
            double a = 1.0 - t * 0.012, r = 4.2;
            return new View(v(0.5 + Math.sin(a) * r, -57.35, -0.3 + Math.cos(a) * r), v(0.5, -58.05, -0.55));
        };
        c.during = t -> {
            if (at(t, 0))
                caption("Create's infuser, 60 / 40 / 40");
            if (at(t, 2)) {
                caption("Three dormant deepshelves into the basin");
                onServer(p -> {
                    feed(p.serverLevel(), 3);
                    return null;
                });
            }
        };

        c = clip("13-create-infuser-everything", 20);
        c.before = () -> {
            all(true);
            RavenShelfDev.mood(2);
            freshShelf(60, 45, 70);
            onServer(p -> {
                var level = p.serverLevel();
                infuserRig(level, true);
                // Fed from above, as in a factory.
                var pipe = other("create:glass_fluid_pipe").setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS, Direction.Axis.Y);
                level.setBlockAndUpdate(INFUSER.above(), pipe);
                level.setBlockAndUpdate(INFUSER.above(2), pipe);
                return null;
            });
        };
        c.settle = 330;
        c.fov = 60;
        c.camera = t -> {
            double up = ease(5.2, 7.5, t) - ease(14, 17, t), a = 1.0 - t * 0.015, r = 4.0 + up * 1.0;
            return new View(v(0.5 + Math.sin(a) * r, -57.3 - up * 0.6, -0.6 + Math.cos(a) * r), v(0.5, -58.0 + up * 0.9, -0.8));
        };
        c.during = t -> {
            RavenShelfDev.aimed(t > 1 && t < 6);
            if (at(t, 1))
                onServer(p -> {
                    feed(p.serverLevel(), 4);
                    return null;
                });
        };
    }

    /** Lights it from every side and takes the block under it away, for the walk around it. */
    private static void showcase(boolean on) {
        onServer(p -> {
            var level = p.serverLevel();
            level.setBlockAndUpdate(SHELF.below(), on ? Blocks.AIR.defaultBlockState() : Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState());
            for (var at : new BlockPos[] {SHELF.offset(0, 2, -2), SHELF.offset(-2, 2, 0), SHELF.offset(2, 2, 0), SHELF.offset(1, -1, 0)})
                level.setBlockAndUpdate(at, on ? Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, 13) : Blocks.AIR.defaultBlockState());
            return null;
        });
    }

    private static double[] cursor;
    private static boolean held;

    /** The screen worked as a player would, with a drawn pointer because screenshots have none. */
    private static void driveGui(double t) {
        var mc = Minecraft.getInstance();
        if (at(t, 0.8)) {
            var hit = new BlockHitResult(SHELF.getCenter().add(0, 0, 0.5), Direction.SOUTH, SHELF, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            cursor = new double[] {mc.getWindow().getGuiScaledWidth() / 2.0, mc.getWindow().getGuiScaledHeight() / 2.0};
        }
        if (!RavenShelfDev.isOpen(mc.screen))
            return;

        var s = mc.screen;
        double[][] keys = {
                {1.0, cursor0(0), cursor0(1), 0}, {1.6, x(s, 0, 10), y(s, 0), 0}, {1.7, x(s, 0, 10), y(s, 0), 1}, {3.3, x(s, 0, 88), y(s, 0), 1}, {3.4, x(s, 0, 88), y(s, 0), 0},
                {3.9, x(s, 1, 5), y(s, 1), 0}, {4.0, x(s, 1, 5), y(s, 1), 1}, {5.6, x(s, 1, 64), y(s, 1), 1}, {5.7, x(s, 1, 64), y(s, 1), 0},
                {6.2, x(s, 2, 5), y(s, 2), 0}, {6.3, x(s, 2, 5), y(s, 2), 1}, {8.2, x(s, 2, 96), y(s, 2), 1}, {8.3, x(s, 2, 96), y(s, 2), 0},
                {8.9, sw(s, 0)[0], sw(s, 0)[1], 0}, {9.0, sw(s, 0)[0], sw(s, 0)[1], 1}, {9.1, sw(s, 0)[0], sw(s, 0)[1], 0},
                {9.6, sw(s, 1)[0], sw(s, 1)[1], 0}, {9.7, sw(s, 1)[0], sw(s, 1)[1], 1}, {9.8, sw(s, 1)[0], sw(s, 1)[1], 0},
                {10.3, sw(s, 2)[0], sw(s, 2)[1], 0}, {10.4, sw(s, 2)[0], sw(s, 2)[1], 1}, {10.5, sw(s, 2)[0], sw(s, 2)[1], 0},
                {11.6, sw(s, 2)[0], sw(s, 2)[1], 0}, {12.6, sw(s, 1)[0], sw(s, 1)[1] + 70, 0}};
        double x = cursor[0], y = cursor[1];
        boolean down = false;
        for (int i = 0; i + 1 < keys.length; i++)
            if (t >= keys[i][0] && t < keys[i + 1][0]) {
                double p = ease(keys[i][0], keys[i + 1][0], t);
                x = Mth.lerp(p, keys[i][1], keys[i + 1][1]);
                y = Mth.lerp(p, keys[i][2], keys[i + 1][2]);
                down = keys[i][3] > 0;
            }
        if (t >= 12.6) {
            x = keys[keys.length - 1][1];
            y = keys[keys.length - 1][2];
        }
        double dx = x - cursor[0], dy = y - cursor[1];
        cursor = new double[] {x, y};
        RealInput.move(x, y);
        if (down && !held)
            RealInput.press(x, y);
        else if (!down && held)
            RealInput.release(x, y);
        else if (down)
            s.mouseDragged(x, y, 0, dx, dy);
        held = down;
    }

    private static double cursor0(int axis) {
        var w = Minecraft.getInstance().getWindow();
        return axis == 0 ? w.getGuiScaledWidth() / 2.0 : w.getGuiScaledHeight() / 2.0;
    }

    private static double x(net.minecraft.client.gui.screens.Screen s, int row, int value) {
        return RavenShelfDev.sliderAt(s, row, value)[0];
    }

    private static double y(net.minecraft.client.gui.screens.Screen s, int row) {
        return RavenShelfDev.sliderAt(s, row, 0)[1];
    }

    private static double[] sw(net.minecraft.client.gui.screens.Screen s, int i) {
        return RavenShelfDev.switchAt(s, i);
    }

    private static void pointer(ScreenEvent.Render.Post e) {
        if (clip == null || !clip.gui || cursor == null)
            return;

        var g = e.getGuiGraphics();
        int x = (int) cursor[0], y = (int) cursor[1];
        g.pose().pushPose();
        g.pose().translate(cursor[0] - x, cursor[1] - y, 500);
        for (int i = 0; i < 10; i++) {
            int w = i < 7 ? i : i == 7 ? 4 : i == 8 ? 2 : 1;
            g.fill(x - 1, y + i - 1, x + w + 2, y + i + 2, 0xFF000000);
        }
        for (int i = 0; i < 10; i++) {
            int w = i < 7 ? i : i == 7 ? 4 : i == 8 ? 2 : 1;
            g.fill(x, y + i, x + w + 1, y + i + 1, 0xFFFFFFFF);
        }
        g.pose().popPose();
    }

    /** Opens the table's real menu on the server, so the shelf's own detection sees it; the client keeps the view clear. */
    private static void tableMenu(boolean open) {
        onServer(p -> {
            if (open)
                p.level().getBlockState(TABLE).useWithoutItem(p.level(), p, new BlockHitResult(TABLE.getCenter(), Direction.UP, TABLE, false));
            else
                p.closeContainer();
            return null;
        });
        hideScreen = open;
    }

    private static boolean hideScreen;

    // ================================================================ filming

    private static Clip clip;
    private static int clipIndex = -1;
    private static int frame;
    private static long clock;
    private static boolean fake;
    private static OutputStream film;
    private static final ExecutorService ENCODERS = Executors.newFixedThreadPool(Math.max(4, Runtime.getRuntime().availableProcessors() / 3), r -> {
        var t = new Thread(r, "raven-jpeg");
        t.setDaemon(true);
        return t;
    });
    private static final ArrayDeque<Future<byte[]>> QUEUE = new ArrayDeque<>();

    private static void fakeClock(boolean on) {
        if (on == fake)
            return;

        fake = on;
        if (on) {
            clock = Util.getNanos();
            Util.timeSource = () -> clock;
        } else {
            long delta = clock - System.nanoTime();
            Util.timeSource = () -> System.nanoTime() + delta;
        }
    }

    private static void nextClip() {
        var mc = Minecraft.getInstance();
        if (mc.screen != null)
            mc.screen.onClose();
        cursor = null;
        held = false;
        RavenShelfDev.watched(null);
        RavenShelfDev.aimed(null);
        RavenShelfDev.eye(null);
        RavenShelfDev.mood(0);
        hideScreen = false;
        do {
            clipIndex++;
        } while (clipIndex < CLIPS.size() && !wanted(CLIPS.get(clipIndex).name));
        if (clipIndex >= CLIPS.size()) {
            finish();
            return;
        }
        clip = CLIPS.get(clipIndex);
        clip.before.run();
        RavenShelfDev.reset(shelf());
        mc.options.hideGui = !clip.gui;
        mc.options.fov().set((int) clip.fov);
        mc.gui.getChat().clearMessages(true);
        // Let the last effect fade, chunks and the pack's exposure settle.
        frame = -clip.settle;
        try {
            var dir = mc.gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(dir);
            film = new BufferedOutputStream(Files.newOutputStream(dir.resolve(clip.name + ".mjpeg")), 1 << 20);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        LOG.info("RavenShelfCheck filming {}", clip.name);
        fakeClock(true);
    }

    private static boolean wanted(String name) {
        if (ONLY.contains(""))
            return true;
        for (var o : ONLY)
            if (name.startsWith(o + "-"))
                return true;
        return false;
    }

    private static void beforeFrame(RenderFrameEvent.Pre e) {
        var mc = Minecraft.getInstance();
        if (clip == null || mc.player == null)
            return;

        clock += 1_000_000_000L / FPS;
        double t = Math.max(0, frame / (double) FPS);
        if (frame >= 0) {
            try {
                clip.during.accept(t);
            } catch (Throwable x) {
                LOG.error("clip {}", clip.name, x);
                check("clip " + clip.name + " runs", false, x.toString());
            }
        }
        if (hideScreen && mc.screen != null)
            mc.screen = null;
        var view = clip.camera.apply(t);
        var d = view.at.subtract(view.eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        var p = mc.player;
        p.getAbilities().flying = true;
        p.setDeltaMovement(Vec3.ZERO);
        double y = view.eye.y - p.getEyeHeight();
        p.setPos(view.eye.x, y, view.eye.z);
        p.xo = p.xOld = view.eye.x;
        p.yo = p.yOld = y;
        p.zo = p.zOld = view.eye.z;
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setXRot(pitch);
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
        p.yHeadRotO = yaw;
    }

    private static void afterFrame(RenderFrameEvent.Post e) {
        if (clip == null)
            return;

        try {
            if (frame >= 0 && (!DRAFT || frame % 10 == 0)) {
                var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
                QUEUE.add(ENCODERS.submit(() -> jpeg(image)));
                while (QUEUE.size() > 24 || !QUEUE.isEmpty() && QUEUE.peek().isDone())
                    film.write(QUEUE.poll().get());
            }
            if (++frame >= clip.seconds * FPS) {
                while (!QUEUE.isEmpty())
                    film.write(QUEUE.poll().get());
                film.close();
                log("filmed " + clip.name + ": " + frame + " frames");
                writeReport();
                clip = null;
                nextClip();
            }
        } catch (Exception x) {
            LOG.error("filming", x);
            check("filming " + (clip == null ? "?" : clip.name), false, x.toString());
            finish();
        }
    }

    private static byte[] jpeg(com.mojang.blaze3d.platform.NativeImage image) throws IOException {
        try (image) {
            int w = image.getWidth(), h = image.getHeight();
            int[] abgr = image.getPixelsRGBA();
            for (int i = 0; i < abgr.length; i++) {
                int c = abgr[i];
                abgr[i] = (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255;
            }
            var out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            out.setRGB(0, 0, w, h, abgr, 0, w);
            var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            var params = writer.getDefaultWriteParam();
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(0.93F);
            var bytes = new ByteArrayOutputStream(1 << 19);
            try (var ios = ImageIO.createImageOutputStream(bytes)) {
                writer.setOutput(ios);
                writer.write(null, new IIOImage(out, null, null), params);
            } finally {
                writer.dispose();
            }
            return bytes.toByteArray();
        }
    }

    private static void finish() {
        clip = null;
        fakeClock(false);
        log("shaders active: " + IrisSetups.shadersActive() + (IrisSetups.irisLoaded() ? " (" + IrisSetups.packName() + ")" : ""));
        check("filmed under a shader pack", IrisSetups.shadersActive(), "Iris off or missing");
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        writeReport();
        Minecraft.getInstance().stop();
    }

    // ================================================================ plumbing

    private static void writeReport() {
        var dir = Minecraft.getInstance().gameDirectory.toPath();
        try {
            Files.write(dir.resolve("foxstweaks-raven-check.txt"), REPORT);
            Files.createDirectories(dir.resolve("screenshots"));
            Files.write(dir.resolve("screenshots").resolve("captions.txt"), CAPTIONS);
        } catch (IOException e) {
            LOG.error("report", e);
        }
    }

    private static void still(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    @Nullable
    private static RavenShelfBlockEntity shelf() {
        return Minecraft.getInstance().level.getBlockEntity(SHELF) instanceof RavenShelfBlockEntity s ? s : null;
    }

    private static RavenShelfBlockEntity serverShelf(ServerPlayer p) {
        return (RavenShelfBlockEntity) p.serverLevel().getBlockEntity(SHELF);
    }

    private static RavenShelfBlockEntity serverShelf() {
        return onServer(RavenShelfCheck::serverShelf);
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
        LOG.info("RavenShelfCheck {}", line);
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

        if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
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
            LOG.error("RavenShelfCheck crashed", t);
            check("no exception in step " + index, false, t.toString());
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        String world = "ravenshelf";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private RavenShelfCheck() {
    }
}
