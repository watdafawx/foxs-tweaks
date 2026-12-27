package dev.watdafawx.foxstweaks.wires.me;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.crafting.UnsuitableCpus;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * A job on AE2's crafting CPUs. It is submitted without a requester, as a terminal does: AE2 then runs it on its own, also over a restart,
 * and puts everything into the storage. All that is left to do here is to notice when it is over. Only loaded with AE2.
 */
public final class MeJob implements MeCraft {
    /** How many calls to wait for a network or a CPU that is not there, most likely as its chunk is loading. */
    private static final int PATIENCE = 40;

    private final Supplier<@Nullable IGrid> grid;
    private final Level level;
    private final AEKey what;
    private final long amount;
    private final IActionSource source;
    private final CalculationStrategy strategy;

    private @Nullable Future<ICraftingPlan> plan;
    private @Nullable IGrid planned;
    private boolean submitted;
    private @Nullable UUID job;
    private @Nullable Component missing;
    private @Nullable ICraftingLink link;
    private @Nullable ICraftingCPU cpu;
    private int waited;

    /** @param job the id of one that was started before, or null */
    public MeJob(Supplier<@Nullable IGrid> grid, Level level, AEKey what, long amount, IActionSource source, CalculationStrategy strategy, @Nullable UUID job) {
        this.grid = grid;
        this.level = level;
        this.what = what;
        this.amount = amount;
        this.source = source;
        this.strategy = strategy;
        this.job = job;
        submitted = job != null;
    }

    @Override
    public @Nullable UUID job() {
        return job;
    }

    @Override
    public @Nullable Component missing() {
        return missing;
    }

    @Override
    public void drop() {
        if (plan != null)
            plan.cancel(true);

        plan = null;
    }

    @Override
    public State tick() {
        var now = grid.get();

        if (now == null) {
            if (++waited <= PATIENCE)
                return submitted ? State.RUNNING : State.CALCULATING;

            drop();
            return submitted ? State.DONE : State.OFFLINE;
        }

        var service = now.getCraftingService();

        if (submitted)
            return follow(service);

        waited = 0;

        // The network was split or joined: what was worked out is about another one.
        if (plan != null && planned != now)
            drop();

        if (plan == null) {
            if (!service.isCraftable(what) && !service.canEmitFor(what))
                return State.NO_PATTERN;

            var cpus = service.getCpus();

            // Asked first: working out a plan is the expensive part.
            if (cpus.stream().allMatch(ICraftingCPU::isBusy))
                return cpus.isEmpty() ? State.NO_CPU : State.CPU_BUSY;

            plan = service.beginCraftingCalculation(level, () -> source, what, amount, strategy);
            planned = now;
            return State.CALCULATING;
        }

        if (!plan.isDone())
            return State.CALCULATING;

        try {
            var result = plan.get();
            plan = null;
            return result.simulation() ? lacks(result) : submit(service, result);
        } catch (InterruptedException | ExecutionException | java.util.concurrent.CancellationException e) {
            LogUtils.getLogger().warn("Wires: AE2 could not plan crafting {}", what, e);
            plan = null;
            return State.CANCELLED;
        }
    }

    private State lacks(ICraftingPlan result) {
        for (var entry : result.missingItems()) {
            missing = entry.getKey().getDisplayName();
            break;
        }

        return State.MISSING;
    }

    private State submit(ICraftingService service, ICraftingPlan result) {
        var before = new HashSet<Object>();
        service.getCpus().forEach(c -> before.addAll(running(c)));
        var answer = service.submitJob(result, null, null, source.player().isPresent(), source);

        if (!answer.successful())
            return refused(answer);

        submitted = true;

        for (var candidate : service.getCpus())
            if (running(candidate).stream().anyMatch(id -> !before.contains(id))) {
                cpu = candidate;
                link = link(candidate);
                job = link == null ? null : link.getCraftingID();
                break;
            }

        return State.RUNNING;
    }

    /** What tells the job on a CPU from others. Those of addons are only known as a whole. */
    private static Set<Object> running(ICraftingCPU cpu) {
        if (!cpu.isBusy())
            return Set.of();

        var link = link(cpu);
        return Set.of(link == null ? cpu : link.getCraftingID());
    }

    private static @Nullable ICraftingLink link(ICraftingCPU cpu) {
        return cpu instanceof CraftingCPUCluster cluster ? cluster.craftingLogic.getLastLink() : null;
    }

    private State refused(ICraftingSubmitResult answer) {
        return switch (answer.errorCode()) {
            case NO_CPU_FOUND, CPU_OFFLINE, CPU_TOO_SMALL -> State.NO_CPU;
            case CPU_BUSY -> State.CPU_BUSY;
            // Only a wait when one of the busy ones may be big enough; the check for that comes with the next try.
            case NO_SUITABLE_CPU_FOUND -> answer.errorDetail() instanceof UnsuitableCpus cpus && cpus.busy() > 0 ? State.CPU_BUSY : State.NO_CPU;
            case INCOMPLETE_PLAN -> State.MISSING;
            case MISSING_INGREDIENT -> {
                missing = answer.errorDetail() instanceof GenericStack stack ? stack.what().getDisplayName() : null;
                yield State.MISSING;
            }
        };
    }

    /** Whether the job is still there. AE2 forgets one that is finished, but marks the link of a cancelled one. */
    private State follow(ICraftingService service) {
        if (link != null && link.isCanceled())
            return State.CANCELLED;

        // Its CPU may be switched off, and is then not in the list.
        if (cpu instanceof CraftingCPUCluster cluster && !cluster.isDestroyed()) {
            if (link != null && cluster.craftingLogic.getLastLink() == link)
                return running();

            return State.DONE;
        }

        for (var candidate : service.getCpus()) {
            if (job != null && link(candidate) instanceof ICraftingLink other && other.getCraftingID().equals(job)) {
                cpu = candidate;
                link = other;
                return running();
            }

            if (job == null && candidate == cpu && candidate.isBusy() && candidate.getJobStatus() != null && what.matches(candidate.getJobStatus().crafting()))
                return running();
        }

        // Of an addon: gone from its CPU is finished. Else its chunk may be loading, or it was finished before the last restart.
        return job == null || ++waited > PATIENCE ? State.DONE : State.RUNNING;
    }

    private State running() {
        waited = 0;
        return State.RUNNING;
    }
}
