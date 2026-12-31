package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import appeng.api.AECapabilities;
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
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import dev.watdafawx.foxstweaks.dev.CheckReport;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import dev.watdafawx.foxstweaks.ritual.Rituals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * For {@code dev/RitualCheck}: one ME network in a place of its own that goes through the rituals of one mod, each of them blocked first,
 * reloaded in the middle, and broken in the middle. Several of these run side by side. The counting knows nothing of the adapters: it reads
 * what every block there would save, and what lies about.
 */
public final class RitualLane {
    private static final String JOBS = "foxstweaks_rituals";
    private static final int FAR = 10;

    /** @param opens a case begins here: what failed before it does not matter to it */
    private record Step(int ticks, Runnable action, BooleanSupplier until, String name, Supplier<Object> found, boolean opens) {
    }

    private final CheckReport report;
    private final ServerLevel level;
    private final BlockPos base, provider;
    private final MeWorkshop me;
    private final Deque<Step> steps = new ArrayDeque<>();
    public final String title;
    private int waited;
    private RitualRig rig;
    private BlockPos pos;
    private RitualRig.Wanted wanted;
    private Future<ICraftingPlan> plan;
    private boolean lost;
    private boolean fed = true;
    private String said;
    /** The block that was broken, which lies there as well. */
    private ItemStack broken;

    public RitualLane(CheckReport report, ServerLevel level, BlockPos base, String title) {
        this.report = report;
        this.level = level;
        this.base = base;
        this.title = title;
        provider = base.east(3);
        me = new MeWorkshop(level, base);
    }

    private void then(int ticks, Runnable action) {
        steps.add(new Step(ticks, action, null, null, null, false));
    }

    private void until(String name, int most, BooleanSupplier until, Supplier<Object> found) {
        steps.add(new Step(most, () -> {
        }, until, name, found, false));
    }

    private void opens(Runnable action) {
        steps.add(new Step(1, action, null, null, null, true));
    }

    public boolean done() {
        return steps.isEmpty();
    }

    /** Once per tick. */
    public void tick() {
        if (done())
            return;

        if (rig != null && level.getBlockEntity(pos) != null)
            if (fed)
                rig.feed(level, pos);
            else
                rig.starve(level, pos);

        // Without what failed the rest of the case says nothing.
        while (lost && !done() && !steps.peek().opens())
            steps.poll();

        if (done())
            return;

        var step = steps.peek();
        waited++;

        try {
            if (step.until() != null) {
                var so = step.until().getAsBoolean();

                if (!so && waited < step.ticks())
                    return;

                if (!so || step.name() != null)
                    say(step.name() == null ? "gets that far" : step.name(), so, step.found());

                lost |= !so;
            } else if (waited < step.ticks())
                return;

            steps.poll();
            waited = 0;
            step.action().run();
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("{}", name(), t);
            report.check(name() + ": no exception", false, t.toString());
            steps.remove(step);
            waited = 0;
            lost = true;
        }
    }

    private String name() {
        return rig == null ? title : rig.name;
    }

    private void say(String what, boolean ok, Supplier<Object> found) {
        report.check(name() + ": " + what, ok, String.valueOf(found.get()));
    }

    // ---- what to go through

    public void add(RitualRig next) {
        opens(() -> report.info("--- " + next.name));
        craft(next, "", next, false, false);
        craft(next, "reloaded in the middle, ", next, true, false);
        broken(next);

        if (next.starves())
            starved(next);
    }

    /** A provider that is a part on a cable, over the machine. */
    public void addPart(RitualRig next) {
        opens(() -> report.info("--- " + next.name + ", from a provider on a cable"));
        craft(next, "from a provider on a cable, ", next, false, true);
    }

    private void craft(RitualRig next, String how, RitualRig same, boolean reload, boolean part) {
        order(next, part, !reload && !part, false);

        if (reload) {
            until(null, 400, () -> !jobs().isEmpty(), () -> "no job for it, " + state());
            then(next.middle(), () -> {
            });
            then(1, () -> {
                if (jobs().isEmpty())
                    report.info(name() + ": was over before it could be reloaded");

                var before = inMachine();
                reload();
                report.info(name() + ": in it before " + before + ", after " + inMachine());
            });
        }

        until(how + "crafted", next.ticks(), () -> stored(wanted.out()) == wanted.out().getCount() && me.busy() == 0, this::state);
        then(30, () -> {
            say(how + "nothing is left in the machine or lies about", inMachine().isEmpty() && lying().isEmpty(), () -> inMachine() + ", lying " + lying());
            var expected = new HashMap<AEItemKey, Long>();
            wanted.back().forEach(stack -> expected.merge(AEItemKey.of(stack), (long) stack.getCount(), Long::sum));
            expected.merge(AEItemKey.of(wanted.out()), (long) wanted.out().getCount(), Long::sum);
            say(how + "the network has what was made, and the ingredients are used up", network().equals(expected), () -> network() + " instead of " + expected);
        });
    }

    private void order(RitualRig next, boolean part, boolean block, boolean starve) {
        opens(() -> {
            lost = false;
            fed = !starve;
            clear();
            rig = next;
            pos = provider.relative(next.side());
            me.build();
            // AE2 pushes to any inventory beside a provider: with the chest there every refused pattern would go into that.
            level.setBlockAndUpdate(me.machine, Blocks.AIR.defaultBlockState());

            if (part) {
                level.setBlockAndUpdate(provider, Blocks.AIR.defaultBlockState());
                PartHelper.setPart(level, provider, null, null, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
                PartHelper.setPart(level, provider, next.side(), null, AEParts.PATTERN_PROVIDER.asItem());
            }

            next.build(level, pos);
        });
        until(null, 400, () -> grid() != null && grid().getCraftingService().getCpus().size() == 2 && me.busy() == 0 && host() != null && host().getLogic().getGrid() == grid()
                && ((InterfaceBlockEntity) level.getBlockEntity(me.face)).getMainNode().isActive(), () -> "no network");
        then(10, () -> {
            wanted = next.wanted(level);
            report.info(wanted.out() + " from " + wanted.in());
            var storage = grid().getStorageService().getInventory();
            wanted.in().forEach(stack -> storage.insert(AEItemKey.of(stack), stack.getCount(), Actionable.MODULATE, IActionSource.empty()));
            host().getLogic().getPatternInv().setItemDirect(0, PatternDetailsHelper.encodeProcessingPattern(wanted.in().stream().map(RitualLane::generic).toList(), List.of(generic(wanted.out()))));
        });

        if (block)
            then(1, () -> {
                var in = next.blocker(level, pos);

                if (in != null)
                    ritual(in.pos()).set(level, in.pos(), in.slot(), in.stack());
            });

        until(null, 100, () -> grid().getCraftingService().isCraftable(AEItemKey.of(wanted.out())), () -> "no pattern");
        then(1, () -> {
            var self = IActionSource.ofMachine((InterfaceBlockEntity) level.getBlockEntity(me.face));
            plan = grid().getCraftingService().beginCraftingCalculation(level, () -> self, AEItemKey.of(wanted.out()), wanted.out().getCount(), CalculationStrategy.REPORT_MISSING_ITEMS);
        });
        until(null, 4000, () -> plan.isDone(), () -> "no plan");
        then(1, () -> {
            try {
                var self = IActionSource.ofMachine((InterfaceBlockEntity) level.getBlockEntity(me.face));
                var answer = grid().getCraftingService().submitJob(plan.get(), null, null, false, self);

                if (!answer.successful())
                    throw new IllegalStateException("AE2 refuses: " + answer.errorCode() + ", missing " + plan.get().missingItems().keySet());
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });

        if (block)
            then(100, () -> {
                var in = next.blocker(level, pos);

                if (in == null)
                    return;

                say("with something in the way nothing is taken", jobs().isEmpty() && inMachine().isEmpty(), () -> jobs() + ", " + inMachine());
                var machine = level.getCapability(AECapabilities.CRAFTING_MACHINE, pos, next.side().getOpposite());
                var why = machine == null ? List.<net.minecraft.network.chat.Component>of() : machine.getCraftingMachineInfo().tooltip();
                var line = why.isEmpty() ? "" : why.getFirst().getString();
                report.info(name() + " says: " + line);
                say("and the player is told why", why.size() == 1 && !line.isEmpty() && !line.startsWith("foxstweaks."), () -> line);
                ritual(in.pos()).set(level, in.pos(), in.slot(), ItemStack.EMPTY);
            });
    }

    /** Without power, blood or what else it needs: it says so, it keeps every item, and it goes on once it has it. */
    private void starved(RitualRig next) {
        order(next, false, false, true);
        until("without what is no item it says what it waits for", 1500, () -> !(said = told()).isEmpty(), this::state);
        then(100, () -> {
            report.info(name() + " says: " + said);
            var held = held();
            say("and it still has every item", stored(wanted.out()) == 0 && wanted.in().stream().allMatch(in -> stored(in) + count(inMachine(), in) + count(lying(), in) + count(held, in) == in.getCount()),
                    () -> state() + ", held " + held);
            fed = true;
        });
        until("it goes on when it gets it: crafted", next.ticks(), () -> stored(wanted.out()) == wanted.out().getCount() && me.busy() == 0, this::state);
    }

    private String told() {
        var machine = level.getBlockEntity(pos) == null ? null : level.getCapability(AECapabilities.CRAFTING_MACHINE, pos, rig.side().getOpposite());
        return machine == null || machine.getCraftingMachineInfo().tooltip().isEmpty() ? "" : machine.getCraftingMachineInfo().tooltip().getFirst().getString();
    }

    /** What the jobs hold themselves, or have put down as blocks. */
    private List<ItemStack> held() {
        List<ItemStack> all = new ArrayList<>();
        jobs().forEach(job -> {
            List.of("held", "caught", "back").forEach(key -> find(((CompoundTag) job).get(key), all));

            // What was put down as a block is in no inventory.
            for (var place : ((CompoundTag) job).getList("places", Tag.TAG_COMPOUND))
                if (((CompoundTag) place).getInt("slot") == Ritual.BLOCK)
                    all.add(new ItemStack(level.getBlockState(BlockPos.of(((CompoundTag) place).getLong("pos"))).getBlock()));
        });
        return ours(all);
    }

    /** Whatever happens to the machine, every item is in the network, in a block or on the floor, except what the mod itself destroys. */
    private void broken(RitualRig next) {
        order(next, false, false, false);
        until(null, 400, () -> !jobs().isEmpty(), () -> "no job for it, " + state());
        then(Math.max(0, next.middle()), () -> {
            if (jobs().isEmpty())
                report.info(name() + ": was over before it could be broken");

            // As a player does it: some mods only drop what is inside then.
            var player = FakePlayerFactory.getMinecraft(level);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
            broken = new ItemStack(level.getBlockState(next.breaks(level, pos)).getBlock());
            player.gameMode.destroyBlock(next.breaks(level, pos));
        });
        until("broken in the middle, it is given up", next.ticks(), () -> jobs().isEmpty(), this::state);
        then(40, me::cancelJobs);
        then(20, () -> {
            var made = stored(wanted.out()) + count(inMachine(), wanted.out()) + count(lying(), wanted.out());
            var missing = 0L;
            var more = 0L;

            for (var stack : wanted.in()) {
                var there = stored(stack) + count(inMachine(), stack) + count(lying(), stack);
                missing += Math.max(0, stack.getCount() - there);
                more += stack.is(broken.getItem()) ? 0 : Math.max(0, there - stack.getCount());
            }

            var gone = missing;
            var all = made > 0 ? missing <= wanted.in().stream().mapToInt(ItemStack::getCount).sum() : missing <= next.loses(wanted);
            say("broken in the middle, no item is lost" + (made == 0 && missing > 0 ? " but the " + missing + " that the mod itself destroys" : ""), all && more == 0,
                    () -> gone + " gone; network " + network() + ", machine " + inMachine() + ", lying " + lying() + ", of " + wanted.in());
        });
    }

    // ---- the network

    private static GenericStack generic(ItemStack stack) {
        return new GenericStack(AEItemKey.of(stack), stack.getCount());
    }

    private IGrid grid() {
        return level.getBlockEntity(me.face) instanceof InterfaceBlockEntity be ? be.getMainNode().getGrid() : null;
    }

    private PatternProviderLogicHost host() {
        return level.getBlockEntity(provider) instanceof PatternProviderLogicHost be ? be : PartHelper.getPart(level, provider, rig.side()) instanceof PatternProviderLogicHost part ? part : null;
    }

    private long stored(ItemStack stack) {
        return grid().getStorageService().getInventory().getAvailableStacks().get(AEItemKey.of(stack));
    }

    private Map<AEItemKey, Long> network() {
        var all = new HashMap<AEItemKey, Long>();
        grid().getStorageService().getInventory().getAvailableStacks().forEach(entry -> all.put((AEItemKey) entry.getKey(), entry.getLongValue()));
        return all;
    }

    private Ritual ritual(BlockPos at) {
        var one = Rituals.of(level.getBlockEntity(at));
        return one == null ? Rituals.of(level.getBlockEntity(pos)) : one;
    }

    // ---- what is where

    private AABB around() {
        return new AABB(pos).inflate(FAR, 400, FAR);
    }

    /** All the blocks of the ritual, not those of the network. */
    private List<BlockEntity> blocks() {
        List<BlockEntity> all = new ArrayList<>();

        for (var at : BlockPos.betweenClosed(pos.offset(-FAR, -8, -FAR), pos.offset(FAR, 12, FAR)))
            if (level.getBlockEntity(at) instanceof BlockEntity block && !BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType()).getNamespace().equals("ae2"))
                all.add(block);

        return all;
    }

    /** The items of the recipe that any block there would save. */
    private List<ItemStack> inMachine() {
        List<ItemStack> all = new ArrayList<>();
        blocks().forEach(block -> find(block.saveWithoutMetadata(level.registryAccess()), all));
        var stays = rig.stays(level);

        for (var i = 0; i < all.size() && !stays.isEmpty(); i++)
            if (ItemStack.matches(all.get(i), stays)) {
                all.remove(i);
                break;
            }

        return ours(all);
    }

    private List<ItemStack> ours(List<ItemStack> all) {
        return all.stream().filter(stack -> stack.is(wanted.out().getItem()) || wanted.in().stream().anyMatch(in -> stack.is(in.getItem())) || wanted.back().stream().anyMatch(in -> stack.is(in.getItem()))).toList();
    }

    private void find(Tag tag, List<ItemStack> into) {
        if (tag instanceof ListTag list)
            list.forEach(one -> find(one, into));
        else if (tag instanceof CompoundTag one) {
            var item = one.contains("id", Tag.TAG_STRING);

            if (item)
                ItemStack.parse(level.registryAccess(), one).ifPresent(into::add);

            // Some machines keep what is in them when they are broken, in the item they drop.
            if (!item || one.contains("components"))
                one.getAllKeys().stream().filter(key -> !key.equals(rig.note())).forEach(key -> find(one.get(key), into));
        }
    }

    private List<ItemStack> lying() {
        List<ItemStack> all = new ArrayList<>();
        level.getEntitiesOfClass(ItemEntity.class, around()).forEach(item -> find(item.getItem().save(level.registryAccess()), all));
        return ours(all);
    }

    private static long count(List<ItemStack> in, ItemStack what) {
        return in.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, what)).mapToLong(ItemStack::getCount).sum();
    }

    private Object state() {
        var machine = level.getBlockEntity(pos) == null ? null : level.getCapability(AECapabilities.CRAFTING_MACHINE, pos, rig.side().getOpposite());
        return "tick " + level.getGameTime() + ", network " + network() + ", " + me.busy() + " busy, machine " + inMachine() + ", lying " + lying() + ", jobs " + jobs() + ", says "
                + (machine == null ? "nothing, there is none" : machine.getCraftingMachineInfo().tooltip());
    }

    // ---- as after a restart

    @SuppressWarnings("unchecked")
    private Map<String, SavedData> cache() {
        try {
            var field = DimensionDataStorage.class.getDeclaredField("cache");
            field.setAccessible(true);
            return (Map<String, SavedData>) field.get(level.getDataStorage());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The jobs here as they are saved. */
    private List<Tag> jobs() {
        var data = cache().get(JOBS);
        return data == null ? List.of() : data.save(new CompoundTag(), level.registryAccess()).getList("jobs", Tag.TAG_COMPOUND).stream()
                .filter(job -> BlockPos.of(((CompoundTag) job).getLong("pos")).closerThan(pos, FAR)).toList();
    }

    /** Every block of the ritual, and the jobs of the dimension, are what they saved: all that was only in memory is gone. */
    private void reload() {
        level.getDataStorage().save();
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        cache().remove(JOBS);

        for (var block : blocks()) {
            var tag = block.saveWithFullMetadata(level.registryAccess());
            var at = block.getBlockPos();
            level.removeBlockEntity(at);
            level.setBlockEntity(BlockEntity.loadStatic(at, level.getBlockState(at), tag, level.registryAccess()));
        }

        // Reads them at once, or the other lanes would find none for the rest of this tick.
        level.getCapability(AECapabilities.CRAFTING_MACHINE, pos, rig.side().getOpposite()).getCraftingMachineInfo();
    }

    private void clear() {
        for (var at : BlockPos.betweenClosed(provider.offset(-FAR - 2, -9, -FAR - 2), provider.offset(FAR + 2, 14, FAR + 2)))
            if (!level.getBlockState(at).isAir())
                level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);

        level.getEntitiesOfClass(ItemEntity.class, new AABB(provider).inflate(FAR + 2, 400, FAR + 2)).forEach(ItemEntity::discard);
    }
}
