package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.config.Actionable;
import appeng.api.util.AEColor;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.core.definitions.AEParts;
import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuHostLocator;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import appeng.menu.me.items.CraftingTermMenu;
import appeng.parts.AEBasePart;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Hints;
import dev.watdafawx.foxstweaks.crafttime.Report;
import dev.watdafawx.foxstweaks.crafttime.Report.Click;
import dev.watdafawx.foxstweaks.crafttime.Report.Line;
import dev.watdafawx.foxstweaks.crafttime.Report.Spots;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/**
 * Dev-only headless check of the crafting times ({@code crafttime/}): a real network whose machine works when told to, and what the server
 * tells the open plan and status screens. {@code runCraftTimesCheck} with AE2 alone; {@code runCraftTimesTnpCheck} and
 * {@code runCraftTimesAtmCheck} beside the AE2 addons of those two packs, also with AdvancedAE's and NeoECO's CPUs, power and chemicals. Writes
 * {@code foxstweaks-craft-times-check.txt}.
 */
public final class CraftTimesCheck {
    private static final int CHUNK = 40;
    private static final BlockPos BASE = new BlockPos(CHUNK * 16 + 6, 100, CHUNK * 16 + 6), CABLE = BASE.south(), CORE = BASE.west(2), ECO = BASE.north(5), REQUESTER = BASE.above(3);
    private static final AEKey GOLD = AEItemKey.of(Items.GOLD_INGOT), CLOCK = AEItemKey.of(Items.CLOCK), LAVA = AEFluidKey.of(Fluids.LAVA),
            EGG = AEItemKey.of(Items.EGG);

    private final CheckReport report = new CheckReport("Craft times check");
    private final ServerSteps s = new ServerSteps(report, "foxstweaks-craft-times-check.txt");
    private ServerLevel level;
    private MeWorkshop me;
    private AEBasePart terminal;
    private Report told;
    private Spots spots;
    private Hints.Cpus cpus;
    private Hints.Known known;
    /** A provider that is nowhere in the world and is busy when told. */
    private IManagedGridNode nowhere;
    private boolean occupied;

    private CraftTimesCheck() {
    }

    public static void install() {
        // With the server: the items are not registered yet.
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> new CraftTimesCheck().plan());
    }

    private void plan() {
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOW, (net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) -> {
            if (level != null)
                news();
        });
        var quantum = ModList.get().isLoaded("advanced_ae");
        s.then(20, p -> {
            level = p.serverLevel();
            level.setChunkForced(CHUNK, CHUNK, true);
            p.setNoGravity(true);
            p.teleportTo(BASE.getX() + 0.5, BASE.getY() + 1, BASE.getZ() + 4.5);
        });
        s.until(null, 400, () -> level.isPositionEntityTicking(BASE), () -> "the chunk does not tick");
        s.then(1, p -> {
            level.setBlockAndUpdate(p.blockPosition().below(), Blocks.STONE.defaultBlockState());
            me = new MeWorkshop(level, BASE);
            me.build();
            PartHelper.setPart(level, CABLE, null, p, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
            terminal = PartHelper.setPart(level, CABLE, Direction.SOUTH, p, AEParts.CRAFTING_TERMINAL.get());
        });
        s.until("the network runs", 400, () -> me.ready() && terminal.getActionableNode() != null && terminal.getActionableNode().getGrid() == grid(), () -> "not ready");
        s.then(1, p -> {
            me.patterns(make(Items.RAW_GOLD, 1, GOLD, 1), make(Items.GOLD_INGOT, 2, CLOCK, 1), make(Items.DIRT, 1, LAVA, 1000));
            me.hold(Items.RAW_GOLD, 1000);
            me.hold(Items.DIRT, 1000);
        });
        s.until("it knows the patterns", 200, () -> me.knows(Items.CLOCK) && me.knows(Items.GOLD_INGOT), () -> "no");

        job("AE2's CPU", true);
        trouble();
        nowhere();
        keys();
        terminal();

        if (ModList.get().isLoaded("merequester"))
            requester();

        if (quantum) {
            s.then(1, p -> {
                me.cancelJobs();
                me.cpus(false);
                me.hold(Items.GOLD_INGOT, 0);
                // The smallest one: a core in a shell.
                AddonMachines.quantum(level, CORE, true);
            });
            s.until("AdvancedAE's quantum computer is the only CPU", 400, () -> grid().getCraftingService().getCpus().stream()
                    .anyMatch(c -> c.getClass().getName().startsWith("net.pedroksl")) && grid().getCraftingService().getCpus().stream()
                    .noneMatch(c -> c.getClass().getName().startsWith("appeng")), () -> "" + grid().getCraftingService().getCpus());
            job("AdvancedAE's CPU", false);
            own();
        }

        if (ModList.get().isLoaded("neoecoae")) {
            s.then(1, p -> {
                me.cancelJobs();
                me.cpus(false);
                me.hold(Items.GOLD_INGOT, 0);
                if (quantum)
                    AddonMachines.quantum(level, CORE, false);

                NeoEcoCpu.build(level, ECO, p);
            });
            s.then(20, p -> NeoEcoCpu.connect(level, ECO, ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getNode()));
            s.until("NeoECO's computation system is the only CPU", 400, () -> !grid().getCraftingService().getCpus().isEmpty()
                    && grid().getCraftingService().getCpus().stream().allMatch(NeoEcoCpu::is), () -> "" + grid().getCraftingService().getCpus());
            job("NeoECO's CPU", false);
        }

        off();
        saved();
        s.then(1, p -> {
            for (var part : Guard.Part.values())
                report.check("no error turned off " + part, Guard.on(part), "see the log");

            Guard.reset();
            Guard.run(Guard.Part.WORLD, () -> {
                throw new NoSuchMethodError("on purpose");
            });
            var ran = new boolean[2];
            Guard.run(Guard.Part.WORLD, () -> ran[0] = true);
            Guard.run(Guard.Part.LEARN, () -> ran[1] = true);
            report.check("an error turns off its part and nothing else", !ran[0] && ran[1] && !Guard.on(Guard.Part.WORLD), ran[0] + " " + ran[1]);
            Guard.reset();
        });
        s.start();
    }

    // ---- the parts

    /** Learns from one job, then says how long the same takes. */
    private void job(String cpu, boolean unknownYet) {
        order(CLOCK, 4);
        s.then(1, p -> {
            report.check(cpu + ": the plan has gold and clocks, with their provider", told.lines().size() == 2 && line(GOLD).left() == 8 && line(CLOCK).left() == 4
                    && line(GOLD).providers() == 1 && line(GOLD).state() == State.PLANNED, "" + told);
            if (unknownYet)
                report.check(cpu + ": nothing is known yet, and that is what it says", told.total() == -1 && told.unknown() == 2 && told.lastTicks() == 0, "" + told);
            else
                report.check(cpu + ": the network still knows from the other CPU", told.total() > 0 && told.unknown() == 0 && told.lastTicks() > 0, "" + told);
        });
        start(cpu);
        s.until(cpu + ": all gold is being made and the clocks wait for it", 200, () -> line(GOLD) != null && line(GOLD).state() == State.WORKING && count(Items.RAW_GOLD) == 8
                && line(CLOCK).state() == State.AFTER && line(CLOCK).why().equals(Optional.of(GOLD)), () -> told);
        s.then(60, p -> {
            report.check(cpu + ": the list of CPUs says how long, for the busy one alone", cpus != null && cpus.menu() == told.menu() && cpus.cpus().size() == 1
                    && cpus.cpus().getFirst().sum().state() == State.WORKING && cpus.cpus().getFirst().serial() > 0 && (unknownYet ? cpus.cpus().getFirst().sum().total() == -1
                    : cpus.cpus().getFirst().sum().total() > 60), "" + cpus);
            give(Items.RAW_GOLD, GOLD, 1);
        });
        s.until(cpu + ": then the clocks", 200, () -> line(GOLD) == null && line(CLOCK) != null && line(CLOCK).state() == State.WORKING && count(Items.GOLD_INGOT) == 8, () -> told);
        s.then(100, p -> give(Items.GOLD_INGOT, CLOCK, 0.5));
        s.until(cpu + ": when it is done the screen has nothing to show", 200, () -> !told.plan() && told.lines().isEmpty(), () -> told);
        s.until(cpu + ": nor has the list of CPUs", 60, () -> cpus.cpus().isEmpty(), () -> cpus);

        order(CLOCK, 4);
        s.then(1, p -> {
            var gold = line(GOLD).ticks();
            var clocks = line(CLOCK).ticks();
            report.info(cpu + ": gold " + gold + ", clocks " + clocks + ", together " + told.total() + ", last time " + told.lastTicks());
            report.check(cpu + ": gold took about 75 ticks", gold >= 60 && gold <= 95, "" + gold);
            report.check(cpu + ": the clocks about 115", clocks >= 100 && clocks <= 135, "" + clocks);
            report.check(cpu + ": the plan takes both, one after the other", told.unknown() == 0 && told.total() >= 160 && told.total() <= gold + clocks + 1, "" + told.total());
            report.check(cpu + ": last time is that of the whole job", told.lastAmount() == 4 && told.lastTicks() >= 165 && told.lastTicks() <= 250, "" + told);
        });
        order(CLOCK, 40);
        s.then(1, p -> report.check(cpu + ": ten times as many take longer", told.total() > 1000, "" + told.total()));
        s.then(1, ServerPlayer::closeContainer);
    }

    /** A job where nothing comes out, then one whose pattern goes, then one that lacks something. */
    private void trouble() {
        order(CLOCK, 4);
        start("held up");
        s.until("a job counts down while it runs", 100, () -> line(GOLD) != null && line(GOLD).ticks() > 0 && line(GOLD).ticks() < 45, () -> told);
        click(Click.What.SHOW, CLOCK);
        s.until("a click on an item outlines its provider", 10, () -> spots != null && spots.fresh() && spots.spots().size() == 1
                && spots.spots().getFirst().pos().equals(BASE.east(3)) && spots.spots().getFirst().what().equals(CLOCK), () -> spots);
        click(Click.What.SHOW_STUCK, null);
        s.until("nothing is held up yet", 10, () -> spots != null && spots.fresh() && spots.spots().isEmpty(), () -> spots);
        s.until("nothing comes out for long: held up, and at the top", 1500, () -> told.lines().getFirst().state() == State.SLOW && told.lines().getFirst().what().equals(GOLD), () -> told);
        s.until("the list of CPUs says it is stuck", 60, () -> cpus.cpus().size() == 1 && cpus.cpus().getFirst().sum().state() == State.SLOW, () -> cpus);
        click(Click.What.SHOW_STUCK, null);
        s.until("what is held up is outlined", 10, () -> spots != null && spots.fresh() && spots.spots().size() == 1 && spots.spots().getFirst().state() == State.SLOW, () -> spots);
        s.then(1, p -> spots = null);
        s.until("and kept up to date", 60, () -> spots != null && !spots.fresh() && spots.spots().size() == 1, () -> spots);
        click(Click.What.HIDE, null);
        s.until("until told to stop", 10, () -> spots != null && spots.spots().isEmpty(), () -> spots);

        s.then(1, p -> me.patterns());
        s.until("without its pattern the clock says so", 200, () -> line(CLOCK) != null && line(CLOCK).state() == State.NO_PATTERN, () -> told);
        s.then(1, p -> me.patterns(make(Items.DIAMOND, 1, CLOCK, 1)));
        s.until("with an ingredient nobody makes it names that", 200, () -> line(CLOCK) != null && line(CLOCK).state() == State.MISSING
                && line(CLOCK).why().equals(Optional.of(AEItemKey.of(Items.DIAMOND))), () -> told);
        s.then(1, p -> me.patterns(make(Items.RAW_GOLD, 1, GOLD, 1), make(Items.GOLD_INGOT, 2, CLOCK, 1), make(Items.DIRT, 1, LAVA, 1000)));
        s.then(5, p -> {
            me.cancelJobs();
            chest().clearContent();
        });
        s.until("cancelled: nothing to show", 100, () -> told.lines().isEmpty(), () -> told);
        order(CLOCK, 4);
        s.then(1, p -> report.check("a cancelled job teaches nothing", line(GOLD).ticks() <= 95 && told.lastTicks() > 0 && told.lastTicks() <= 250, "" + told));
        click(Click.What.FORGET, GOLD);
        s.until("a time can be forgotten", 40, () -> line(GOLD).ticks() == -1 && line(CLOCK).ticks() > 0 && told.unknown() == 1 && told.total() > 0, () -> told);
        s.then(1, ServerPlayer::closeContainer);
        // Learn it again for later.
        order(GOLD, 2);
        start("gold alone");
        s.until(null, 100, () -> count(Items.RAW_GOLD) == 2, () -> "not sent");
        s.then(40, p -> give(Items.RAW_GOLD, GOLD, 1));
        s.until(null, 100, () -> told.lines().isEmpty(), () -> told);
    }

    /** A provider without a block, as some addons have, and one that is busy. */
    private void nowhere() {
        s.then(1, p -> {
            var pattern = PatternDetailsHelper.decodePattern(make(Items.DIRT, 1, EGG, 1), level);
            nowhere = GridHelper.createManagedNode(this, new IGridNodeListener<CraftTimesCheck>() {
                @Override
                public void onSaveChanges(CraftTimesCheck owner, IGridNode node) {
                }
            }).setIdlePowerUsage(0).addService(ICraftingProvider.class, new ICraftingProvider() {
                @Override
                public List<IPatternDetails> getAvailablePatterns() {
                    return List.of(pattern);
                }

                @Override
                public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
                    return false;
                }

                @Override
                public boolean isBusy() {
                    return occupied;
                }
            });
            nowhere.create(level, null);
            GridHelper.createConnection(nowhere.getNode(), ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getNode());
        });
        s.until(null, 200, () -> me.knows(Items.EGG), () -> "the pattern is not known");
        order(EGG, 3);
        start("a machine that takes nothing");
        s.until("what no machine takes waits for its turn", 700, () -> line(EGG) != null && line(EGG).state() == State.QUEUED && line(EGG).providers() == 1, () -> told);
        s.then(1, p -> occupied = true);
        s.until("a busy provider is named", 60, () -> line(EGG).state() == State.BUSY && line(EGG).busy() == 1, () -> told);
        click(Click.What.SHOW, EGG);
        s.until("one that is nowhere is not outlined", 10, () -> spots != null && spots.fresh() && spots.spots().isEmpty(), () -> spots);
        s.then(1, p -> {
            me.cancelJobs();
            nowhere.destroy();
        });
        s.until(null, 100, () -> told.lines().isEmpty(), () -> told);
    }

    /** Things that are no items: a fluid, and with the addons power and a chemical. */
    private void keys() {
        s.then(1, p -> {
            var out = keysToMake(p);
            var from = List.of(Items.DIRT, Items.SAND, Items.GRAVEL);
            var patterns = new ArrayList<ItemStack>();

            for (var i = 0; i < out.size(); i++) {
                patterns.add(make(from.get(i), 1, out.get(i), 1000));
                me.hold(from.get(i), 100);
            }
            patterns.add(make(Items.RAW_GOLD, 1, GOLD, 1));
            patterns.add(make(Items.GOLD_INGOT, 2, CLOCK, 1));
            me.patterns(patterns.toArray(ItemStack[]::new));
        });
        var count = 1 + (ModList.get().isLoaded("appflux") ? 1 : 0) + (ModList.get().isLoaded("appmek") ? 1 : 0);

        for (var i = 0; i < count; i++) {
            var nth = i;
            var from = List.of(Items.DIRT, Items.SAND, Items.GRAVEL).get(i);
            s.until(null, 200, () -> grid().getCraftingService().isCraftable(keysToMake(null).get(nth)), () -> "pattern " + nth + " is not known");
            order(() -> keysToMake(null).get(nth), 3000);
            start("key " + nth);
            s.until(null, 100, () -> count(from) == 3 && line(keysToMake(null).get(nth)) != null, () -> told);
            s.then(30, p -> give(from, keysToMake(null).get(nth), 1000));
            s.until(null, 100, () -> told.lines().isEmpty(), () -> told);
            order(() -> keysToMake(null).get(nth), 3000);
            s.then(1, p -> {
                var key = keysToMake(null).get(nth);
                report.check("times " + key.getType().getId() + " " + key.getId(), line(key).ticks() >= 25 && line(key).ticks() <= 60, "" + told);
            });
        }
    }

    private List<AEKey> made;

    private List<AEKey> keysToMake(ServerPlayer p) {
        if (made == null) {
            made = new ArrayList<>(List.of(LAVA));
            if (ModList.get().isLoaded("appflux"))
                made.add(MeFluxCells.key());
            if (ModList.get().isLoaded("appmek")) {
                var tag = new CompoundTag();
                tag.putString("#t", "appmek:chemical");
                tag.putString("id", "mekanism:hydrogen");
                made.add(java.util.Objects.requireNonNull(AEKey.fromTagGeneric(p.registryAccess(), tag), "hydrogen"));
            }
        }

        return made;
    }

    /** What a terminal asks about the item under the mouse. */
    private void terminal() {
        ask(CraftingTermMenu.TYPE, () -> MenuLocators.forPart(terminal), () -> List.of(CLOCK, GOLD, EGG));
        s.until("a terminal is told how long things take", 40, () -> known != null && known.items().size() == 3, () -> known);
        s.then(1, p -> {
            var clock = item(CLOCK);
            report.info("terminal: " + known);
            report.check("one clock and many", clock.ticks(1) > 0 && clock.ticks(64) > clock.ticks(1) * 10 && clock.lastAmount() == 4 && clock.lastTicks() > 100 && clock.making().isEmpty(), "" + clock);
            report.check("and of what was never made that nothing is known", item(EGG).ticks(1) == -1 && item(EGG).lastTicks() == 0, "" + item(EGG));
        });
        s.then(1, p -> known = null);
        s.send(1, () -> new Hints.Ask(-5, List.of(CLOCK)));
        s.then(10, p -> report.check("a question from another screen gets no answer", known == null, "" + known));

        order(CLOCK, 4);
        start("for the terminal");
        ask(CraftingTermMenu.TYPE, () -> MenuLocators.forPart(terminal), () -> List.of(CLOCK, GOLD));
        s.until("a terminal is told what is being made, and when it is done", 40, () -> known != null && item(CLOCK).making().size() == 1 && item(CLOCK).making().getFirst().amount() == 4
                && item(CLOCK).making().getFirst().sum().total() > 0 && item(GOLD).making().isEmpty(), () -> known);
        s.then(1, p -> {
            me.cancelJobs();
            chest().clearContent();
            p.closeContainer();
        });
    }

    private void requester() {
        s.then(1, p -> AddonMachines.requester(level, REQUESTER));
        s.until(null, 100, () -> AddonMachines.joined(level, REQUESTER), () -> "no node");
        s.then(1, p -> {
            AddonMachines.join(level, REQUESTER, ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getNode());
            me.hold(Items.GOLD_INGOT, 0);
            AddonMachines.request(level, REQUESTER, 0, GOLD, 100, 6);
        });
        s.until("ME Requester orders", 400, () -> count(Items.RAW_GOLD) == 6, () -> "" + count(Items.RAW_GOLD));
        ask(null, () -> MenuLocators.forBlockEntity(level.getBlockEntity(REQUESTER)), () -> List.of(GOLD));
        s.until("ME Requester's screen is told when it is done", 40, () -> known != null && item(GOLD).making().size() == 1 && item(GOLD).making().getFirst().amount() == 6
                && item(GOLD).making().getFirst().sum().total() > 0 && item(GOLD).ticks(6) > 0, () -> known);
        s.then(1, p -> {
            p.closeContainer();
            level.setBlockAndUpdate(REQUESTER, Blocks.AIR.defaultBlockState());
            me.cancelJobs();
            chest().clearContent();
        });
        s.until(null, 200, () -> me.busy() == 0, () -> "still busy");
        s.then(5, p -> me.hold(Items.GOLD_INGOT, 0));
    }

    /** AdvancedAE's computer has a screen of its own, a copy of AE2's status. */
    private void own() {
        order(CLOCK, 4);
        start("AdvancedAE's own screen");
        s.then(1, p -> {
            cpus = null;
            s.told(Hints.Cpus.class);
            MenuOpener.open(AddonMachines.quantumMenu(), p, MenuLocators.forBlockEntity(level.getBlockEntity(CORE)));
        });
        s.until("AdvancedAE's own screen has the time of its CPU", 60, () -> cpus != null && cpus.cpus().size() == 1 && cpus.cpus().getFirst().sum().total() > 0, () -> cpus);
        s.then(1, p -> {
            for (var cpu : List.copyOf(grid().getCraftingService().getCpus()))
                if (cpu.isBusy())
                    cpu.cancelJob();

            chest().clearContent();
            p.closeContainer();
        });
        s.then(5, p -> {
        });
    }

    private void off() {
        s.then(1, p -> {
            Config.CRAFTING_TIMES.set(false);
            told = null;
            MenuOpener.open(CraftConfirmMenu.TYPE, p, MenuLocators.forPart(terminal));
            ((CraftConfirmMenu) p.containerMenu).planJob(CLOCK, 4, CalculationStrategy.REPORT_MISSING_ITEMS);
        });
        s.then(100, p -> {
            report.check("switched off it says nothing", told == null, "" + told);
            Config.CRAFTING_TIMES.set(true);
            p.closeContainer();
        });
    }

    /** What is on the disk is what would be there after a restart. */
    private void saved() {
        s.then(1, p -> {
            level.getServer().saveEverything(false, true, true);
            var provider = level.getBlockEntity(BASE.east(3)).saveWithoutMetadata(p.registryAccess());
            report.check("the pattern provider keeps the network's name", provider.toString().contains("foxstweaks_crafting_times"), "" + provider);

            try {
                var tag = NbtIo.readCompressed(level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/foxstweaks_crafting_times.dat"), NbtAccounter.unlimitedHeap());
                var nets = tag.getCompound("data").getList("nets", 10);
                var items = new HashSet<String>();
                for (var item : nets.getCompound(0).getList("items", 10))
                    items.add(((CompoundTag) item).getCompound("key").getString("id"));

                report.check("one network with all its times is saved", nets.size() == 1 && items.containsAll(List.of("minecraft:gold_ingot", "minecraft:clock", "minecraft:lava"))
                        && items.size() == 2 + made.size(), nets.size() + " " + items);
            } catch (java.io.IOException e) {
                report.check("the times are saved", false, e.toString());
            }
        });
    }

    // ---- helpers

    private void order(AEKey what, int amount) {
        order(() -> what, amount);
    }

    /** Opens the plan, as the button in a terminal does, and waits until it is told how long that takes. */
    private void order(java.util.function.Supplier<AEKey> what, int amount) {
        s.then(1, p -> {
            open(p, CraftConfirmMenu.TYPE);
            ((CraftConfirmMenu) p.containerMenu).planJob(what.get(), amount, CalculationStrategy.REPORT_MISSING_ITEMS);
        });
        // The plan is made on another thread while the ticks fly by.
        s.until(null, 20000, () -> told != null && told.plan() && !told.lines().isEmpty(), () -> "no plan: " + told);
    }

    /** Starts what the open plan says and opens the status screen. */
    private void start(String name) {
        s.then(1, p -> {
            var menu = (CraftConfirmMenu) p.containerMenu;
            menu.startJob();
            report.check(name + ": the job starts", !(p.containerMenu instanceof CraftConfirmMenu), menu.submitError.result() == null ? "?" : "" + menu.submitError.result().errorCode());
            open(p, CraftingStatusMenu.TYPE);
        });
        s.until(null, 100, () -> told != null && !told.plan() && !told.lines().isEmpty(), () -> "no status: " + told);
    }

    private void open(ServerPlayer p, MenuType<?> menu) {
        told = null;
        s.told(Report.class);
        MenuOpener.open(menu, p, MenuLocators.forPart(terminal));
    }

    private void click(Click.What what, AEKey key) {
        s.then(1, p -> {
            s.told(Spots.class);
            spots = null;
        });
        s.send(1, () -> new Click(told.menu(), what, Optional.ofNullable(key)));
    }

    /** Opens a screen and asks from it. */
    private void ask(MenuType<?> menu, java.util.function.Supplier<MenuHostLocator> at, java.util.function.Supplier<List<AEKey>> keys) {
        var id = new int[1];
        s.then(1, p -> {
            // Null: ME Requester's, which is not registered yet when this is planned.
            MenuOpener.open(menu == null ? AddonMachines.requesterMenu() : menu, p, at.get());
            id[0] = p.containerMenu.containerId;
            s.told(Hints.Known.class);
            known = null;
        });
        s.send(1, () -> new Hints.Ask(id[0], keys.get()));
    }

    private Hints.Item item(AEKey key) {
        return known.items().stream().filter(i -> i.what().equals(key)).findFirst().orElseThrow();
    }

    private Line line(AEKey key) {
        return told == null ? null : told.lines().stream().filter(l -> l.what().equals(key)).findFirst().orElse(null);
    }

    private void news() {
        for (var r : s.told(Report.class))
            told = r;
        for (var r : s.told(Hints.Cpus.class))
            cpus = r;
        for (var r : s.told(Hints.Known.class))
            known = r;
        for (var r : s.told(Spots.class))
            spots = r;
    }

    private IGrid grid() {
        return ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().getGrid();
    }

    private static ItemStack make(Item in, int count, AEKey out, int made) {
        return PatternDetailsHelper.encodeProcessingPattern(List.of(new GenericStack(AEItemKey.of(in), count)), List.of(new GenericStack(out, made)));
    }

    private Container chest() {
        return (Container) level.getBlockEntity(me.machine);
    }

    private int count(Item item) {
        return chest().countItem(item);
    }

    /** The machine is done with all it has of that. */
    private void give(Item in, AEKey out, double each) {
        var amount = (long) (count(in) * each);
        chest().clearContent();
        var into = grid().getStorageService().getInventory().insert(out, amount, Actionable.MODULATE, IActionSource.empty());
        // Into a cell; power and chemicals have none here and go to the player who asked, which is nobody.
        if (out instanceof AEItemKey || out instanceof AEFluidKey)
            report.check("the network takes " + amount + " " + out.getId(), into == amount && amount > 0, "" + into);
    }
}
