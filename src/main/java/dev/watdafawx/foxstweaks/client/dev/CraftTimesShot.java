package dev.watdafawx.foxstweaks.client.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import com.mojang.logging.LogUtils;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AEColor;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.client.gui.me.common.RepoSlot;
import appeng.core.definitions.AEParts;
import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import appeng.menu.me.items.CraftingTermMenu;
import appeng.parts.AEBasePart;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesBar;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesCells;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesClient;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesHints;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesWorld;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import dev.watdafawx.foxstweaks.dev.AddonMachines;
import dev.watdafawx.foxstweaks.dev.CheckReport;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.dev.NeoEcoCpu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only check of what the crafting times show, on rig: {@code runCraftTimesShot}, and {@code runCraftTimesTnpShot} and
 * {@code runCraftTimesAtmShot} beside those packs' AE2 addons. A plan and a job with a dozen things, for real; the panel in every size of
 * window, its clicks, and the outlines. What the numbers must be is in {@link dev.watdafawx.foxstweaks.dev.CraftTimesCheck}. Writes
 * {@code foxstweaks-craft-times-shot.txt}.
 */
public final class CraftTimesShot {
    private static final AEKey LAMP = AEItemKey.of(Items.REDSTONE_LAMP);
    private static final Map<Item, AEKey> MADE = new java.util.LinkedHashMap<>();
    static {
        MADE.put(Items.RAW_GOLD, AEItemKey.of(Items.GOLD_INGOT));
        MADE.put(Items.RAW_IRON, AEItemKey.of(Items.IRON_INGOT));
        MADE.put(Items.RAW_COPPER, AEItemKey.of(Items.COPPER_INGOT));
        MADE.put(Items.KELP, AEItemKey.of(Items.DRIED_KELP));
        MADE.put(Items.SAND, AEItemKey.of(Items.GLASS));
        MADE.put(Items.CLAY_BALL, AEItemKey.of(Items.BRICK));
        MADE.put(Items.OAK_LOG, AEItemKey.of(Items.CHARCOAL));
        MADE.put(Items.WET_SPONGE, AEItemKey.of(Items.SPONGE));
    }

    private record Step(int ticks, Action action, BooleanSupplier until, String name) {
    }

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private static final CheckReport REPORT = new CheckReport("Craft times pictures");
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 40;
    private static MeWorkshop me;
    private static BlockPos base;
    private static AEBasePart terminal;
    private static volatile boolean answer;

    private CraftTimesShot() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(CraftTimesShot::onTick);
        // Nothing here turns the wheel, so this is a real mouse over the window: it would scroll the items being looked for out of sight.
        NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseScrolled.Pre event) -> {
            LogUtils.getLogger().warn("craft times pictures: ignored a real mouse wheel at step {}", next);
            event.setCanceled(true);
        });
        script();
    }

    private static void script() {
        step(20, mc -> server(mc, (level, player) -> {
            level.setDayTime(5000);
            base = player.blockPosition().offset(-2, 0, -5);
            me = new MeWorkshop(level, base);
            me.build();
            PartHelper.setPart(level, base.south(), null, player, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
            terminal = PartHelper.setPart(level, base.south(), Direction.SOUTH, player, AEParts.CRAFTING_TERMINAL.get());
        }));
        server("the ME network runs", 300, () -> me != null && me.ready() && terminal.getActionableNode() != null && terminal.getActionableNode().getGrid() == grid());
        step(5, mc -> server(mc, (level, player) -> {
            var patterns = new ArrayList<ItemStack>();
            var all = new ArrayList<GenericStack>();
            MADE.forEach((in, out) -> {
                patterns.add(PatternDetailsHelper.encodeProcessingPattern(List.of(new GenericStack(AEItemKey.of(in), 1)), List.of(new GenericStack(out, 1))));
                all.add(new GenericStack(out, 1));
                me.hold(in, 5000);
            });
            patterns.add(PatternDetailsHelper.encodeProcessingPattern(all, List.of(new GenericStack(LAMP, 1))));
            me.patterns(patterns.toArray(ItemStack[]::new));
        }));
        server("it knows the patterns", 200, () -> me.knows(Items.REDSTONE_LAMP) && me.knows(Items.SPONGE));
        step(1, mc -> {
            REPORT.check("shaders are on", WiresShot.shaders(), "off");
            WiresShot.away(mc);
        });

        plan(4);
        look("t01-plan-nothing-known");
        begin();
        client("the job shows what is being made", 100, () -> working() >= 8);
        look("t02-first-time");

        // One after another, so that each has its own time.
        for (var in : MADE.keySet())
            step(12, mc -> server(mc, (level, player) -> give(in)));
        server("the lamps are sent", 200, () -> chest().countItem(Items.GOLD_INGOT) == 4);
        step(60, mc -> server(mc, (level, player) -> {
            chest().clearContent();
            insert(LAMP, 4);
        }));
        client("done: the panel goes", 100, () -> !CraftTimesBar.shown(Minecraft.getInstance().screen));
        look("t03-idle");

        plan(48);
        client("the plan knows how long it takes", 100, () -> CraftTimesClient.report().total() > 0 && CraftTimesClient.report().unknown() == 0);
        look("t04-plan");
        point("the charcoal's box in the plan", Items.CHARCOAL);
        shot("t05-plan-tooltip");
        begin();
        client("all of it is under way", 200, () -> working() >= 7);
        step(20, mc -> server(mc, (level, player) -> give(Items.RAW_GOLD)));
        look("t06-running");
        point("the charcoal's box", Items.CHARCOAL);
        shot("t07-item-tooltip");
        step(4, mc -> WiresShot.at(mc, new double[] { at(mc).getX() + 30, at(mc).getY() + 10 }));
        shot("t08-line-tooltip");

        // Sizes.
        for (var scale : new int[] { 4, 2 }) {
            step(8, mc -> WiresShot.scale(mc, scale));
            step(2, WiresShot::away);
            look("t10-scale-" + scale);
        }
        step(8, mc -> {
            mc.getWindow().setWindowed(1280, 720);
            mc.resizeDisplay();
        });
        step(20, mc -> WiresShot.scale(mc, 3));
        step(4, WiresShot::away);
        look("t11-small-window");
        step(8, mc -> {
            mc.getWindow().setWindowed(1920, 1080);
            mc.resizeDisplay();
        });
        step(20, mc -> WiresShot.scale(mc, 3));

        // Nothing comes out for long.
        step(1, mc -> server(mc, (level, player) -> level.getServer().tickRateManager().requestGameToSprint(900)));
        client("after long it is held up", 1500, () -> CraftTimesClient.report().lines().getFirst().state() == State.SLOW);
        step(10, WiresShot::away);
        look("t13-held-up");
        point("the sponge's box", Items.SPONGE);
        shot("t14-held-up-tooltip");

        // Outlines.
        step(4, mc -> WiresShot.click(mc, box(mc, Items.SPONGE)));
        client("a click on an item outlines its provider", 40, () -> CraftTimesClient.spots().size() == 1);
        step(4, WiresShot::away);
        shot("t15-outlined");
        step(4, mc -> {
            mc.player.closeContainer();
            gaze = Vec3.atCenterOf(base.offset(3, 0, 0));
        });
        var before = new int[1];
        step(10, mc -> before[0] = CraftTimesWorld.drawn);
        step(1, mc -> REPORT.check("the outline is drawn", CraftTimesWorld.drawn > before[0], "" + CraftTimesWorld.drawn));
        shot("t16-world-near");
        step(10, mc -> server(mc, (level, player) -> player.connection.teleport(base.getX() + 14.5, base.getY(), base.getZ() + 18.5, 0, 0)));
        step(20, mc -> {
        });
        shot("t17-world-far");
        step(10, mc -> server(mc, (level, player) -> {
            player.connection.teleport(base.getX() + 2.5, base.getY(), base.getZ() + 5.5, 180, 0);
            MenuOpener.open(CraftingStatusMenu.TYPE, player, MenuLocators.forPart(terminal));
        }));
        client("the screen comes back", 100, () -> CraftTimesBar.shown(Minecraft.getInstance().screen));
        step(4, mc -> key(mc, 0));
        client("the button ends it", 40, () -> CraftTimesClient.spots().isEmpty());
        step(4, mc -> key(mc, 1));
        client("and outlines all that is held up", 40, () -> !CraftTimesClient.spots().isEmpty());
        step(1, mc -> server(mc, (level, player) -> me.cancelJobs()));
        client("cancelled: the panel goes", 100, () -> !CraftTimesBar.shown(Minecraft.getInstance().screen));
        step(4, mc -> mc.player.closeContainer());
        hints();
        addons();
        step(1, mc -> {
            for (var part : Guard.Part.values())
                REPORT.check("no error turned off " + part, Guard.on(part), "see the log");
        });
    }

    /** The times beside a job's own items: in the list of CPUs, in a terminal and in ME Requester. */
    private static void hints() {
        step(1, mc -> server(mc, (level, player) -> chest().clearContent()));
        plan(48);
        begin();
        plan(AEItemKey.of(Items.SPONGE), 200);
        begin();
        client("both CPUs have a time", 100, () -> texts().size() == 2 && texts().stream().allMatch(t -> t.matches("\\d.*")));
        step(10, WiresShot::away);
        look("t40-cpus");
        step(4, mc -> {
            var at = CraftTimesHints.boxes(mc.screen).get(1).at();
            WiresShot.at(mc, new double[] { at.getX() + 20, at.getY() + 11 });
        });
        shot("t41-cpu-tooltip");
        step(4, mc -> {
            var at = CraftTimesHints.boxes(mc.screen).get(1).at();
            WiresShot.click(mc, new double[] { at.getX() + 20, at.getY() + 11 });
        });
        client("a click on a CPU still selects it", 60, () -> CraftTimesClient.report().lines().size() == 1);
        step(1, mc -> server(mc, (level, player) -> level.getServer().tickRateManager().requestGameToSprint(1500)));
        client("both are stuck after long", 2500, () -> CraftTimesHints.boxes(Minecraft.getInstance().screen).stream().filter(CraftTimesHints.Box::stuck).count() == 2);
        step(10, WiresShot::away);
        shot("t42-cpus-stuck");

        // A terminal, while both jobs are there.
        open(CraftingTermMenu.TYPE, player -> {
        });
        client("the terminal lists what can be made", 100, () -> slot(Items.REDSTONE_LAMP) != null && slot(Items.CLAY_BALL) != null);
        step(4, mc -> WiresShot.at(mc, slot(Items.IRON_INGOT)));
        client("the terminal knows how long iron takes", 100, () -> CraftTimesHints.boxes(Minecraft.getInstance().screen).size() == 1);
        shot("t43-terminal");
        step(4, mc -> WiresShot.at(mc, slot(Items.SPONGE)));
        client("and that sponges are being made", 100, () -> CraftTimesHints.known(AEItemKey.of(Items.SPONGE)) != null && !CraftTimesHints.known(AEItemKey.of(Items.SPONGE)).making().isEmpty());
        shot("t44-terminal-making");
        step(10, mc -> WiresShot.at(mc, slot(Items.CLAY_BALL)));
        step(10, mc -> REPORT.check("nothing is said of what cannot be crafted", CraftTimesHints.boxes(mc.screen).isEmpty(), "" + CraftTimesHints.boxes(mc.screen)));
        step(4, mc -> mc.player.closeContainer());
        step(1, mc -> server(mc, (level, player) -> {
            me.cancelJobs();
            chest().clearContent();
        }));

        if (ModList.get().isLoaded("merequester")) {
            step(5, mc -> server(mc, (level, player) -> AddonMachines.requester(level, base.above(3))));
            server("the requester stands", 100, () -> AddonMachines.joined((ServerLevel) terminal.getLevel(), base.above(3)));
            step(1, mc -> server(mc, (level, player) -> {
                AddonMachines.join(level, base.above(3), ((InterfaceBlockEntity) level.getBlockEntity(base)).getMainNode().getNode());
                me.hold(Items.IRON_INGOT, 0);
                me.hold(Items.GLASS, 500);
                AddonMachines.request(level, base.above(3), 0, AEItemKey.of(Items.IRON_INGOT), 1000, 64);
                AddonMachines.request(level, base.above(3), 1, AEItemKey.of(Items.GLASS), 100, 32);
                AddonMachines.request(level, base.above(3), 2, AEItemKey.of(Items.DIAMOND), 10, 1);
            }));
            server("ME Requester orders iron", 400, () -> chest().countItem(Items.RAW_IRON) == 64);
            step(5, mc -> server(mc, (level, player) -> MenuOpener.open(AddonMachines.requesterMenu(), player, MenuLocators.forBlockEntity(level.getBlockEntity(base.above(3))))));
            client("ME Requester's rows are known", 100, () -> CraftTimesHints.boxes(Minecraft.getInstance().screen).size() == 6 && texts().size() == 1);
            step(4, WiresShot::away);
            shot("t45-requester");
            row(0, "t46-requester-making");
            row(1, "t47-requester-idle");
            step(4, mc -> mc.player.closeContainer());
            step(5, mc -> server(mc, (level, player) -> {
                level.setBlockAndUpdate(base.above(3), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                me.cancelJobs();
                chest().clearContent();
            }));
        }

        if (ModList.get().isLoaded("advanced_ae")) {
            step(5, mc -> server(mc, (level, player) -> {
                me.cpus(false);
                AddonMachines.quantum(level, base.west(2).above(), true);
            }));
            server("AdvancedAE's computer is the only CPU", 300, () -> !grid().getCraftingService().getCpus().isEmpty()
                    && grid().getCraftingService().getCpus().stream().noneMatch(c -> c.getClass().getName().startsWith("appeng")));
            plan(48);
            begin();
            step(5, mc -> server(mc, (level, player) -> MenuOpener.open(AddonMachines.quantumMenu(), player, MenuLocators.forBlockEntity(level.getBlockEntity(base.west(2).above())))));
            client("AdvancedAE's own screen has the time of its CPU", 100, () -> texts().size() == 1);
            step(10, WiresShot::away);
            look("t48-quantum");
            step(5, mc -> server(mc, (level, player) -> {
                for (var cpu : List.copyOf(grid().getCraftingService().getCpus()))
                    cpu.cancelJob();
            }));
            // Later: AE2 Traffic Monitor crashes when what moved items is gone in the same tick.
            step(10, mc -> server(mc, (level, player) -> {
                AddonMachines.quantum(level, base.west(2).above(), false);
                me.cpus(true);
                chest().clearContent();
            }));
            step(4, mc -> mc.player.closeContainer());
        }

        // What the jobs left behind need not be made again: the next plans would be shorter.
        step(10, mc -> server(mc, (level, player) -> MADE.values().forEach(made -> me.hold(((AEItemKey) made).getItem(), 0))));
    }

    /** What is written on the screen beside the items of a job. */
    private static List<String> texts() {
        return CraftTimesHints.boxes(Minecraft.getInstance().screen).stream().map(CraftTimesHints.Box::text).filter(java.util.Objects::nonNull).toList();
    }

    /** Points at the item in one of ME Requester's rows. */
    private static void row(int nth, String name) {
        step(4, mc -> {
            var at = CraftTimesHints.boxes(mc.screen).get(nth * 2).at();
            WiresShot.at(mc, new double[] { at.getX() + 9, at.getY() + 9 });
        });
        step(4, mc -> {
            var at = CraftTimesHints.boxes(mc.screen).get(nth * 2).at();
            var slot = ((AEBaseScreen<?>) mc.screen).getSlotUnderMouse();
            REPORT.check(name + ": the slot is where the time is", slot != null && at.contains(((AEBaseScreen<?>) mc.screen).getGuiLeft() + slot.x + 8, ((AEBaseScreen<?>) mc.screen).getGuiTop() + slot.y + 8), "" + slot);
        });
        shot(name);
    }

    /** The middle of an item in the open terminal. */
    private static double[] slot(Item item) {
        if (!(Minecraft.getInstance().screen instanceof MEStorageScreen<?> screen))
            return null;

        for (var slot : screen.getMenu().slots)
            if (slot instanceof RepoSlot repo && repo.getEntry() != null && AEItemKey.of(item).equals(repo.getEntry().getWhat()))
                return new double[] { screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8 };

        return null;
    }

    /** The screens that addons put in place of AE2's. */
    private static void addons() {
        if (ModList.get().isLoaded("appliedenhancements")) {
            var on = new boolean[] { true };
            step(1, mc -> server(mc, (level, player) -> {
                Predicate<IGrid> here = grid -> on[0];
                Class.forName("com.appliedenhancements.api.AelisPlannerControlApi").getMethod("registerGridProvider", Predicate.class).invoke(null, here);
            }));
            plan(48);
            client("Applied Enhancements shows its plan", 100, () -> Minecraft.getInstance().screen.getClass().getName().endsWith("AelisCraftConfirmScreen"));
            client("and is told the times", 100, () -> CraftTimesClient.report().total() > 0);
            look("t20-aelis-plan");
            point("the charcoal's row in Applied Enhancements' plan", Items.CHARCOAL);
            shot("t21-aelis-tooltip");
            step(4, mc -> {
                on[0] = false;
                mc.player.closeContainer();
            });
        }

        if (ModList.get().isLoaded("neoecoae")) {
            step(1, mc -> server(mc, (level, player) -> {
                chest().clearContent();
                me.cpus(false);
                NeoEcoCpu.build(level, base.north(6).above(), player);
            }));
            step(20, mc -> server(mc, (level, player) -> NeoEcoCpu.connect(level, base.north(6).above(), ((InterfaceBlockEntity) level.getBlockEntity(base)).getMainNode().getNode())));
            server("NeoECO's CPU is the only one", 300, () -> !grid().getCraftingService().getCpus().isEmpty() && grid().getCraftingService().getCpus().stream().allMatch(NeoEcoCpu::is));
            plan(48);
            client("NeoECO shows its plan", 100, () -> Minecraft.getInstance().screen.getClass().getName().endsWith("ECOCraftConfirmScreen"));
            client("with the times", 100, () -> CraftTimesClient.report().total() > 0);
            look("t30-eco-plan");
            point("the charcoal's box in NeoECO's plan", Items.CHARCOAL);
            shot("t31-eco-plan-tooltip");
            begin();
            client("NeoECO's status shows the job", 200, () -> !(Minecraft.getInstance().screen instanceof AEBaseScreen<?>) && working() >= 7);
            step(20, WiresShot::away);
            client("and NeoECO's list of CPUs has its time", 60, () -> texts().size() == 1);
            look("t32-eco-status");
            step(4, mc -> {
                var at = CraftTimesHints.boxes(mc.screen).getFirst().at();
                WiresShot.at(mc, new double[] { at.getX() + 20, at.getY() + 11 });
            });
            shot("t35-eco-cpu-tooltip");
            step(8, mc -> WiresShot.at(mc, box(mc, Items.SPONGE)));
            shot("t33-eco-status-tooltip");
            step(4, mc -> WiresShot.click(mc, box(mc, Items.SPONGE)));
            client("a click there outlines too", 40, () -> CraftTimesClient.spots().size() == 1);
            shot("t34-eco-outlined");
            step(1, mc -> server(mc, (level, player) -> me.cancelJobs()));
            step(4, mc -> mc.player.closeContainer());
        }
    }

    // ---- the network

    private static IGrid grid() {
        return ((InterfaceBlockEntity) terminal.getLevel().getBlockEntity(base)).getMainNode().getGrid();
    }

    private static Container chest() {
        return (Container) terminal.getLevel().getBlockEntity(me.machine);
    }

    private static void insert(AEKey what, long amount) {
        grid().getStorageService().getInventory().insert(what, amount, Actionable.MODULATE, IActionSource.empty());
    }

    private static void give(Item in) {
        var there = chest().countItem(in);
        net.minecraft.world.ContainerHelper.clearOrCountMatchingItems(chest(), stack -> stack.is(in), there, false);
        insert(MADE.get(in), there);
    }

    private static void plan(int amount) {
        plan(LAMP, amount);
    }

    private static void plan(AEKey what, int amount) {
        open(CraftConfirmMenu.TYPE, player -> ((CraftConfirmMenu) player.containerMenu).planJob(what, amount, CalculationStrategy.REPORT_MISSING_ITEMS));
        client("the plan for " + amount + " shows the panel", 200, () -> CraftTimesBar.shown(Minecraft.getInstance().screen) && CraftTimesClient.report().plan());
    }

    private static void begin() {
        step(1, mc -> server(mc, (level, player) -> ((CraftConfirmMenu) player.containerMenu).startJob()));
        step(10, mc -> {
        });
        open(CraftingStatusMenu.TYPE, player -> {
        });
        client("the status screen shows the panel", 200, () -> CraftTimesBar.shown(Minecraft.getInstance().screen) && !CraftTimesClient.report().plan());
    }

    private static void open(MenuType<?> menu, java.util.function.Consumer<ServerPlayer> then) {
        step(5, mc -> server(mc, (level, player) -> {
            MenuOpener.open(menu, player, MenuLocators.forPart(terminal));
            then.accept(player);
        }));
    }

    private static long working() {
        return CraftTimesClient.report().lines().stream().filter(l -> l.state() == State.WORKING).count();
    }

    // ---- steps

    private static Rect2i at(Minecraft mc) {
        return CraftTimesBar.area(mc.screen);
    }

    /** The middle of what AE2 draws for that item. */
    private static double[] box(Minecraft mc, Item item) {
        var cell = CraftTimesCells.cells(mc.screen).stream().filter(c -> c.line().what().equals(AEItemKey.of(item))).findFirst().orElseThrow();
        return new double[] { cell.x() + 33, cell.y() + 11 };
    }

    private static void key(Minecraft mc, int nth) throws Exception {
        var key = CraftTimesBar.keys(mc.screen).get(nth);
        WiresShot.click(mc, new double[] { key.x() + key.w() / 2.0, key.y() + 7 });
    }

    /** Points at an item's box, and that AE2 says the same of what is there. */
    private static void point(String name, Item item) {
        step(4, mc -> WiresShot.at(mc, box(mc, item)));
        step(4, mc -> {
            var at = box(mc, item);
            var there = ((AEBaseScreen<?>) mc.screen).getStackUnderMouse(at[0], at[1]);
            REPORT.check(name + " is where AE2 has it", there != null && there.stack().what().equals(AEItemKey.of(item)) && there.bounds().contains((int) at[0], (int) at[1]) && Math.abs(there.bounds().getY() - (int) at[1] + 11) <= 1, there == null ? "nothing" : there.stack() + " " + there.bounds().getX() + "," + there.bounds().getY() + " not " + at[0] + "," + at[1]);
        });
    }

    /** A picture, and that the panel is on the screen and covers nothing of AE2's. */
    private static void look(String name) {
        step(6, mc -> {
            if (!CraftTimesBar.shown(mc.screen))
                return;

            var at = at(mc);
            REPORT.check(name + ": the line is on the screen", at.getX() >= 0 && at.getY() >= 0 && at.getX() + at.getWidth() <= mc.screen.width && at.getY() + at.getHeight() <= mc.screen.height,
                    at.getX() + "," + at.getY() + " in " + mc.screen.width + "x" + mc.screen.height);
            var keys = CraftTimesBar.keys(mc.screen);
            REPORT.check(name + ": its buttons keep off the frame", keys.stream().allMatch(k -> k.x() >= at.getX() + CraftTimesBar.MARGIN && k.x() + k.w() <= at.getX() + at.getWidth() - CraftTimesBar.MARGIN
                    && k.y() >= at.getY() + CraftTimesBar.MARGIN && k.y() + 14 <= at.getY() + at.getHeight() - CraftTimesBar.MARGIN), "" + keys);
            // Applied Enhancements' list shows a few at a time.
            var boxes = CraftTimesCells.cells(mc.screen).size();
            REPORT.check(name + ": every item has its time", boxes == CraftTimesClient.report().lines().size() || boxes >= 5 && name.contains("aelis"), boxes + " of " + CraftTimesClient.report().lines().size());
            if (!(mc.screen instanceof AEBaseScreen<?> screen))
                return;

            var taken = new ArrayList<>(screen.getExclusionZones());
            taken.add(new Rect2i(screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize(), screen.getYSize()));

            REPORT.check(name + ": it covers nothing", taken.stream().noneMatch(z -> z.getX() < at.getX() + at.getWidth() && z.getX() + z.getWidth() > at.getX()
                    && z.getY() < at.getY() + at.getHeight() && z.getY() + z.getHeight() > at.getY()), "at " + at.getY() + " " + taken.stream().map(z -> z.getX() + "," + z.getY() + " " + z.getWidth()
                            + "x" + z.getHeight()).toList());
        });
        shot(name);
    }

    private static void shot(String name) {
        step(6, mc -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        }));
        step(2, mc -> {
        });
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action, null, null));
    }

    private static void client(String name, int most, BooleanSupplier until) {
        STEPS.add(new Step(most, mc -> {
        }, until, name));
    }

    private static void server(String name, int most, BooleanSupplier until) {
        step(1, mc -> answer = false);
        client(name, most, () -> {
            server(Minecraft.getInstance(), (level, player) -> answer |= until.getAsBoolean());
            return answer;
        });
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayers().getFirst();
                task.run(player.serverLevel(), player);
            } catch (Throwable t) {
                LogUtils.getLogger().error("craft times pictures: server task", t);
                REPORT.check("server task", false, t.toString());
            }
        });
    }

    private static Vec3 gaze;

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            WiresShot.scale(mc, 3);
            DevWorld.create(mc, "craft_times");
        }
        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc))
            return;

        if (gaze != null)
            mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, gaze);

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
                REPORT.check(step.name, so, "not after " + step.ticks + " ticks: " + CraftTimesClient.report());
            }

            step.action.run(mc);
            next++;
            wait = next < STEPS.size() ? STEPS.get(next).ticks : 5;
        } catch (Throwable t) {
            LogUtils.getLogger().error("craft times pictures: step {}", next, t);
            REPORT.check("no exception at step " + next, false, t.toString());
            end(mc);
        }
    }

    private static void end(Minecraft mc) {
        finished = true;
        REPORT.write(mc.gameDirectory.toPath().resolve("foxstweaks-craft-times-shot.txt"));
        mc.stop();
    }
}
