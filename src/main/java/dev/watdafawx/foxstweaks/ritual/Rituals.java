package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import appeng.api.AECapabilities;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Ritual machines as AE2 crafting machines: a pattern provider that touches one hands it a whole processing pattern, in any order.
 * Only loaded with AE2, and it stands aside for the Magic/Ritual Automation mod, which does the same.
 */
public final class Rituals {
    /** How far from the machine a player sees what it lacks. */
    private static final double NEAR = 16;
    /** AE2 offers a refused pattern again every tick; a player hears of it when it goes on this long, and then again as often. */
    private static final int TELL = 40;
    /** How long an answer about a pattern holds. */
    private static final int AGAIN = 15;
    private static final int MOST = 1024;
    private static final Logger LOG = LogUtils.getLogger();

    /** Why a machine does not take its pattern, since when and until when. Not worth saving. */
    private record Refusal(Component why, long since, long last, long told) {
    }

    /** What was said to a pattern: why not, or that it is a {@link Machine#leaves batch}, and until when that holds. */
    private record Asked(@Nullable Component no, boolean batch, long until) {
    }

    private static final Map<BlockEntityType<?>, Ritual> KNOWN = new HashMap<>();
    private static final Map<GlobalPos, Refusal> REFUSED = new HashMap<>();
    private static final Map<GlobalPos, Map<IPatternDetails, Asked>> ASKED = new HashMap<>();

    private Rituals() {
    }

    public static void init(IEventBus modBus) {
        if (ModList.get().isLoaded("ritual_automation"))
            return;

        modBus.addListener(Rituals::capabilities);
        modBus.addListener(RitualShow::register);
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel level)
                RitualJobs.tick(level);
        });
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (event.getEntity() instanceof ItemEntity item && !event.loadedFromDisk() && event.getLevel() instanceof ServerLevel level
                    && RitualJobs.caught(level, item))
                event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            REFUSED.clear();
            ASKED.clear();
        });
    }

    /** Each mod's machines are in a class of their own, which only this loads. No method references: making one loads the class, mod or no mod. */
    private static void capabilities(RegisterCapabilitiesEvent event) {
        with("mysticalagriculture", () -> MysticalRituals.register(event));
        with("ars_nouveau", () -> ArsRituals.register(event));
        with("actuallyadditions", () -> ActuallyRituals.register(event));
        with("powah", () -> PowahRituals.register(event));
        with("naturesaura", () -> NatureRituals.register(event));
        with("neovitae", () -> NeoVitaeRituals.register(event));
        with("occultism", () -> OccultismRituals.register(event));
        with("forbidden_arcanus", () -> ArcanusRituals.register(event));
        with("rootsclassic", () -> RootsRituals.register(event));
        with("evilcraft", () -> EvilCraftRituals.register(event));
        with("reliquary", () -> ReliquaryRituals.register(event));
        with("draconicevolution", () -> DraconicRituals.register(event));
        with("astralsorcery", () -> AstralRituals.register(event));
        with("theurgy", () -> TheurgyRituals.register(event));
        with("malum", () -> MalumRituals.register(event));
    }

    private static void with(String mod, Runnable register) {
        if (ModList.get().isLoaded(mod))
            register.run();
    }

    static void register(RegisterCapabilitiesEvent event, BlockEntityType<?> type, Ritual ritual) {
        KNOWN.put(type, ritual);
        event.registerBlockEntity(AECapabilities.CRAFTING_MACHINE, type, (block, side) -> machine(block));
    }

    public static @Nullable Ritual of(@Nullable BlockEntity block) {
        return block == null ? null : KNOWN.get(block.getType());
    }

    static Collection<Ritual> all() {
        return KNOWN.values();
    }

    /** Over the hotbar of everyone near. */
    static void tell(ServerLevel level, BlockPos pos, Component what) {
        var line = Component.translatable("foxstweaks.ritual.at", level.getBlockState(pos).getBlock().getName(), what).withStyle(ChatFormatting.YELLOW);

        for (var player : level.players())
            if (player.distanceToSqr(pos.getCenter()) < NEAR * NEAR)
                player.displayClientMessage(line, true);
    }

    private static void refused(ServerLevel level, BlockPos pos, Direction side, Component why) {
        var now = level.getGameTime();
        var before = REFUSED.get(GlobalPos.of(level.dimension(), pos));
        // Several crafting CPUs may offer in one tick, and one that has other patterns too not in each.
        var fresh = before == null || now - before.last() > 20;
        var since = fresh ? now : before.since();
        var told = fresh ? now : before.told();

        if (now - told >= TELL) {
            tell(level, pos, why);
            mark(level, pos, side, why);
            told = now;
        }

        REFUSED.put(GlobalPos.of(level.dimension(), pos.immutable()), new Refusal(why, since, now, told));
    }

    /** Shows where the trouble is: the machine, and when something lies in the way, the blocks around it that hold something. */
    private static void mark(ServerLevel level, BlockPos pos, Direction side, Component why) {
        List<BlockPos> blocks = new ArrayList<>();
        blocks.add(pos.immutable());
        var ritual = of(level.getBlockEntity(pos));

        if (ritual != null && why == Ritual.OCCUPIED)
            for (var at : BlockPos.betweenClosed(pos.offset(-4, -2, -4), pos.offset(4, 2, 4))) {
                var block = at.equals(pos) || RitualJobs.used(level, at) ? null : level.getBlockEntity(at);

                try {
                    var items = block == null ? null : ritual.inventory(block);

                    if (items != null && !Ritual.free(items))
                        blocks.add(at.immutable());
                } catch (Exception | LinkageError e) {
                    LOG.debug("No mark at {}", at, e);
                }
            }

        RitualShow.send(level, new RitualShow(pos.immutable(), pos.immutable(), pos.relative(side), blocks, RitualShow.State.REFUSED, ItemStack.EMPTY));
    }

    /** What stops the machine at that place, or null. */
    private static @Nullable Component stopped(ServerLevel level, BlockPos pos) {
        var job = RitualJobs.at(level, pos);

        if (job != null)
            return job.waiting;

        var refusal = REFUSED.get(GlobalPos.of(level.dimension(), pos));
        return refusal != null && refusal.last() - refusal.since() >= TELL && level.getGameTime() - refusal.last() <= 20 ? refusal.why() : null;
    }

    private static @Nullable ICraftingMachine machine(BlockEntity block) {
        return block.getLevel() instanceof ServerLevel level && Config.RITUAL_AUTOCRAFTING.get() ? new Machine(level, block) : null;
    }

    /** A pattern of several crafts for a machine that takes those into its own slots: the provider treats it as any other block, see the mixin. */
    public static boolean leaves(ICraftingMachine machine, IPatternDetails pattern) {
        return machine instanceof Machine ritual && ritual.leaves(pattern);
    }

    private record Machine(ServerLevel level, BlockEntity block) implements ICraftingMachine {
        /** The Pattern Access Terminal shows this, from anywhere. */
        @Override
        public PatternContainerGroup getCraftingMachineInfo() {
            var state = block.getBlockState();
            var why = stopped(level, block.getBlockPos());
            return new PatternContainerGroup(AEItemKey.of(state.getBlock().asItem()), state.getBlock().getName(), why == null ? List.of() : List.of(why));
        }

        @Override
        public boolean acceptsPlans() {
            return true;
        }

        /** {@code side} is the side of the machine the provider is on. */
        @Override
        public boolean pushPattern(IPatternDetails pattern, KeyCounter[] offered, Direction side) {
            var pos = block.getBlockPos();

            if (RitualJobs.at(level, pos) != null || !(pattern.getOutputs().getFirst().what() instanceof AEItemKey))
                return false;

            var asked = ASKED.computeIfAbsent(GlobalPos.of(level.dimension(), pos), at -> new HashMap<>());
            var before = asked.get(pattern);

            // AE2 offers it again every tick, and going through all recipes that often is dear.
            if (before != null && before.no() != null && level.getGameTime() < before.until()) {
                refused(level, pos, side, before.no());
                return false;
            }

            List<ItemStack> inputs = new ArrayList<>();

            for (var counter : offered)
                for (var entry : counter)
                    if (!add(inputs, entry.getKey(), entry.getLongValue()))
                        return refuse(asked, pattern, side, Ritual.text("only_items"));

            var wanted = wanted(pattern, 1);
            var plan = plan(inputs, wanted);
            var no = plan.no() == null ? more(pattern, plan) : plan.no();

            if (no == null && RitualJobs.taken(level, pos, plan.places()))
                no = Ritual.OCCUPIED;

            if (no != null)
                return refuse(asked, pattern, side, no);

            REFUSED.remove(GlobalPos.of(level.dimension(), pos));
            RitualJobs.begin(level, pos, side, of(block), plan, wanted);
            return true;
        }

        private boolean refuse(Map<IPatternDetails, Asked> asked, IPatternDetails pattern, Direction side, Component no) {
            asked.put(pattern, new Asked(no, false, level.getGameTime() + AGAIN));
            refused(level, block.getBlockPos(), side, no);
            return false;
        }

        /** An adapter that fails, as after an update of its mod, must not take the server with it. */
        private Ritual.Plan plan(List<ItemStack> inputs, ItemStack wanted) {
            try {
                return of(block).plan(level, block.getBlockPos(), inputs, wanted);
            } catch (Exception | LinkageError e) {
                LOG.error("{} at {} cannot be asked for {}", block.getBlockState().getBlock(), block.getBlockPos(), wanted, e);
                return Ritual.Plan.no(Ritual.text("error"));
            }
        }

        private static ItemStack wanted(IPatternDetails pattern, long times) {
            var first = pattern.getOutputs().getFirst();
            return ((AEItemKey) first.what()).toStack((int) Math.min(first.amount() / times, MOST));
        }

        /** AE2 waits for everything a pattern promises, for ever if need be. */
        private static @Nullable Component more(IPatternDetails pattern, Ritual.Plan plan) {
            for (var other : pattern.getOutputs().subList(1, pattern.getOutputs().size())) {
                var back = plan.back().stream().filter(stack -> other.what() instanceof AEItemKey key && key.matches(stack)).mapToLong(ItemStack::getCount).sum();

                if (back < other.amount())
                    return Ritual.text("also", other.what().getDisplayName());
            }

            return null;
        }

        private boolean leaves(IPatternDetails pattern) {
            // Under way there is a ritual already: then it waits like any other pattern, or their items would get mixed up.
            if (RitualJobs.at(level, block.getBlockPos()) != null || !of(block).batches() || !(pattern.getOutputs().getFirst().what() instanceof AEItemKey))
                return false;

            var asked = ASKED.computeIfAbsent(GlobalPos.of(level.dimension(), block.getBlockPos()), at -> new HashMap<>());
            var before = asked.get(pattern);

            if (before == null || level.getGameTime() >= before.until()) {
                before = new Asked(null, batch(pattern), level.getGameTime() + AGAIN);
                asked.put(pattern, before);
            }

            return before.batch();
        }

        /** It is no ritual as it is, but a part of it would be. */
        private boolean batch(IPatternDetails pattern) {
            var whole = part(pattern, 1);

            if (whole == null || plan(whole, wanted(pattern, 1)).no() != Ritual.NO_RECIPE)
                return false;

            var most = pattern.getOutputs().getFirst().amount();

            for (var stack : whole)
                most = Math.min(most, stack.getCount());

            for (var times = 2; times <= most; times++) {
                var part = pattern.getOutputs().getFirst().amount() % times == 0 ? part(pattern, times) : null;

                if (part == null)
                    continue;

                var no = plan(part, wanted(pattern, times)).no();

                if (no != Ritual.NO_RECIPE && no != Ritual.OTHER_RESULT)
                    return true;
            }

            return false;
        }

        /** What goes into it, divided by {@code times}, or null when that does not work out. */
        private static @Nullable List<ItemStack> part(IPatternDetails pattern, int times) {
            List<ItemStack> all = new ArrayList<>();

            for (var input : pattern.getInputs()) {
                var one = input.getPossibleInputs()[0];

                if (!add(all, one.what(), one.amount() * input.getMultiplier()))
                    return null;
            }

            if (all.stream().anyMatch(stack -> stack.getCount() % times != 0))
                return null;

            all.forEach(stack -> stack.setCount(stack.getCount() / times));
            return all;
        }

        private static boolean add(List<ItemStack> into, AEKey what, long amount) {
            if (!(what instanceof AEItemKey key) || amount > MOST)
                return false;

            merge(into, key.toStack((int) amount));
            return true;
        }
    }

    private static void merge(List<ItemStack> into, ItemStack stack) {
        for (var there : into)
            if (ItemStack.isSameItemSameComponents(there, stack)) {
                there.grow(stack.getCount());
                return;
            }

        into.add(stack);
    }
}
