package dev.watdafawx.foxstweaks.crafttime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.me.InWorldGridNode;
import appeng.parts.AEBasePart;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.crafttime.Report.Line;
import dev.watdafawx.foxstweaks.crafttime.Report.Spot;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

/**
 * One per ME network: AE2 makes it with the network and ticks it, as its own services. It only ever looks. It compares what each crafting
 * CPU has left from one look to the next, and from that learns how fast this network makes what.
 */
public final class GridTimes implements IGridService, IGridServiceProvider {
    private static final String ID = "foxstweaks_crafting_times";
    /** All networks together stop looking for this tick after so long. */
    private static final long BUDGET = 1_500_000;
    private static final int MOST_LINES = 400, MOST_SPOTS = 256, MOST_MAKING = 4, SUM = 20;
    private static long budgetTick, spent;

    private static final class Row {
        long left, waiting;
        /** When the machines started, or when something last came out. */
        long since;
        boolean started;
    }

    private static final class Job {
        ICraftingLink link;
        AEKey product;
        long amount, began, looked, next, modified;
        boolean suspended, partial, quiet;
        Map<AEKey, Row> rows = new HashMap<>();
        /** For the CPU list and the hints: read again at most every {@link #SUM} ticks, however many ask. */
        Hints.@Nullable Sum sum;
        long summed;
        /** For each item, those of its ingredients that are part of the job too. Looked up once, when somebody asks. */
        Map<AEKey, Set<AEKey>> needs;
    }

    private record Providers(List<IGridNode> nodes) {
        int busy() {
            var busy = 0;

            for (var node : nodes)
                if (!node.isActive() || node.getService(ICraftingProvider.class) instanceof ICraftingProvider p && p.isBusy())
                    busy++;

            return busy;
        }
    }

    private final IGrid grid;
    private final Map<ICraftingCPU, Job> jobs = new IdentityHashMap<>();
    private @Nullable UUID id;
    private Map<AEKey, Providers> providers = Map.of();
    private long providersUntil;

    /** AE2 lets the whole network fail if this throws, so it does nothing. */
    public GridTimes(IGrid grid) {
        this.grid = grid;
    }

    // ---- the network's name, kept by its providers

    @Override
    public void addNode(IGridNode node, @Nullable CompoundTag saved) {
        if (id == null && saved != null && saved.hasUUID(ID))
            id = saved.getUUID(ID);
    }

    @Override
    public void saveNodeData(IGridNode node, CompoundTag saved) {
        Guard.run(Guard.Part.LEARN, () -> {
            if (id != null && node.getService(ICraftingProvider.class) != null)
                saved.putUUID(ID, id);
        });
    }

    private TimesData.Net learned(MinecraftServer server) {
        if (id == null)
            id = UUID.randomUUID();

        return TimesData.of(server).net(id, now(server));
    }

    /** Goes on over restarts, unlike the tick count. */
    private static long now(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    // ---- looking

    @Override
    public void onServerEndTick() {
        Guard.run(Guard.Part.LEARN, this::look);
    }

    private void look() {
        if (!Config.CRAFTING_TIMES.get()) {
            jobs.clear();
            return;
        }

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null)
            return;

        var now = now(server);
        if (budgetTick != server.getTickCount()) {
            budgetTick = server.getTickCount();
            spent = 0;
        }
        if (spent > BUDGET)
            return;

        var start = System.nanoTime();
        var cpus = grid.getCraftingService().getCpus();

        for (var cpu : cpus) {
            var reader = CpuReader.of(cpu);

            if (reader == null || !cpu.isBusy() && !jobs.containsKey(cpu))
                continue;

            try {
                look(server, now, cpu, reader.look(cpu));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                CpuReader.giveUp(cpu, e);
                jobs.remove(cpu);
            }
        }

        // A CPU that was taken down, or one of AdvancedAE's, which exist only as long as their job.
        if (jobs.size() > 0)
            for (var gone : jobs.keySet().stream().filter(cpu -> !cpus.contains(cpu)).toList())
                if (over(gone, jobs.get(gone)))
                    end(server, now, jobs.remove(gone));
                else
                    jobs.remove(gone);

        spent += System.nanoTime() - start;
    }

    private void look(MinecraftServer server, long now, ICraftingCPU cpu, CpuReader.Look at) throws ReflectiveOperationException {
        var job = jobs.get(cpu);
        var link = cpu.isBusy() ? at.link() : null;

        if (job != null && job.link != link) {
            jobs.remove(cpu);
            end(server, now, job);
            job = null;
        }
        if (link == null)
            return;

        if (job == null) {
            job = begin(now, cpu, link);
            jobs.put(cpu, job);
        }

        job.suspended = at.suspended();
        var passed = now - job.looked;

        // Nothing is timed while the job stands still because somebody wants it to, or while the lights are out.
        if (job.suspended || !grid.getEnergyService().isNetworkPowered()) {
            for (var row : job.rows.values())
                row.since += passed;

            job.began += passed;
            job.looked = now;
            return;
        }

        var modified = at.modified();
        var same = modified >= 0 && modified == job.modified && !job.rows.isEmpty();

        // The second look at the same change is not wasted: more can have happened in the tick of the first.
        if (now < job.next || same && job.quiet) {
            job.looked = now;
            return;
        }
        job.quiet = same;

        var before = job.rows;
        var after = new HashMap<AEKey, Row>();
        var net = learned(server);
        var news = false;

        for (var entry : at.all()) {
            var key = entry.getKey();
            var left = entry.getLongValue() - at.stored(key);

            if (left <= 0)
                continue;

            var row = before.getOrDefault(key, new Row());
            var made = row.left - left;
            var waiting = at.waiting(key);

            if (made > 0) {
                book(net, now, key, row, made, job.looked);
                news = true;
            }
            if (waiting > 0 && row.waiting == 0 && made <= 0) {
                row.since = now;
                // Of a job loaded with the world nobody knows when it started.
                row.started = !job.partial || !before.isEmpty();
            }

            row.left = left;
            row.waiting = waiting;
            after.put(key, row);
        }

        for (var old : before.entrySet())
            if (!after.containsKey(old.getKey())) {
                book(net, now, old.getKey(), old.getValue(), old.getValue().left, job.looked);
                news = true;
            }

        job.rows = after;
        job.modified = modified;
        job.looked = now;
        // A job of thousands of items need not be read every tick.
        job.next = now + Math.min(20, 1 + after.size() / 50);

        if (news)
            TimesData.of(server).setDirty();
    }

    /** False for a CPU that is gone with its job still in it: its chunk unloaded. */
    private static boolean over(ICraftingCPU cpu, Job job) {
        var reader = CpuReader.of(cpu);

        try {
            return reader != null && reader.look(cpu).link() != job.link;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static Job begin(long now, ICraftingCPU cpu, ICraftingLink link) {
        var job = new Job();
        job.link = link;
        job.began = job.looked = now;
        job.modified = -1;
        var status = cpu.getJobStatus();

        if (status != null && status.crafting() != null) {
            job.product = status.crafting().what();
            job.amount = status.crafting().amount();
            // Loaded with the world: how long the first half took is lost.
            job.partial = status.progress() > 0 || status.elapsedTimeNanos() > 5_000_000_000L;
        }
        return job;
    }

    private static void book(TimesData.Net net, long now, AEKey key, Row row, long made, long looked) {
        // Sent and back between two looks: it took at most since the last one.
        var took = now - (row.waiting > 0 ? row.since : looked);
        var learned = net.items.computeIfAbsent(key, k -> new Learned());
        learned.book(made, took, row.started || row.waiting == 0);
        learned.used = now;
        row.since = now;
        row.started = false;
    }

    private void end(MinecraftServer server, long now, Job job) {
        // AE2 says "done" only of jobs a machine asked for, never of a player's, but "cancelled" of all.
        if (job.link.isCanceled())
            return;

        // The product was delivered, then. Of the rest only that is sure which was no longer waiting to be sent.
        var net = learned(server);
        for (var e : job.rows.entrySet())
            if (e.getKey().equals(job.product) || e.getValue().waiting >= e.getValue().left)
                book(net, now, e.getKey(), e.getValue(), e.getValue().left, job.looked);

        if (!job.partial && job.product != null)
            net.jobs.put(job.product, new TimesData.Last(job.amount, Math.max(1, now - job.began)));

        TimesData.of(server).setDirty();
    }

    // ---- telling

    /** What a CPU is busy with. Null when it is idle or tells nothing. */
    @Nullable Report report(MinecraftServer server, int menu, ICraftingCPU cpu) {
        var job = jobs.get(cpu);

        if (job == null)
            return null;

        var reader = CpuReader.of(cpu);
        if (reader == null)
            return null;

        CpuReader.Look at;
        try {
            at = reader.look(cpu);
        } catch (ReflectiveOperationException e) {
            CpuReader.giveUp(cpu, e);
            return null;
        }

        var net = learned(server);
        var now = now(server);

        if (job.needs == null)
            job.needs = needs(job.rows.keySet());

        var lines = new ArrayList<Line>();
        for (var e : job.rows.entrySet())
            lines.add(line(net, now, job, e.getKey(), e.getValue(), at));

        return report(menu, false, job.suspended, net.jobs.get(job.product), lines, job.needs, net);
    }

    /** What a plan would take. */
    Report report(MinecraftServer server, int menu, Map<AEKey, Long> plan, @Nullable AEKey product) {
        var net = learned(server);
        var lines = new ArrayList<Line>();

        for (var e : plan.entrySet()) {
            var learned = net.items.get(e.getKey());
            var makers = providers().get(e.getKey());
            lines.add(new Line(e.getKey(), e.getValue(), learned == null ? -1 : Math.round(learned.ticks(e.getValue())), State.PLANNED, Optional.empty(), 0,
                    makers == null ? 0 : makers.nodes.size(), 0));
        }

        return report(menu, true, false, product == null ? null : net.jobs.get(product), lines, needs(plan.keySet()), net);
    }

    private Report report(int menu, boolean plan, boolean suspended, @Nullable TimesData.Last last, List<Line> lines, Map<AEKey, Set<AEKey>> needs,
            TimesData.Net net) {
        lines.sort((a, b) -> a.state().stuck() != b.state().stuck() ? (a.state().stuck() ? -1 : 1) : Long.compare(b.ticks(), a.ticks()));
        var unknown = (int) lines.stream().filter(l -> l.ticks() < 0).count();
        var total = unknown == lines.size() ? -1 : total(lines, needs, net);
        return new Report(menu, plan, suspended, total, unknown, last == null ? 0 : last.amount(), last == null ? 0 : last.ticks(),
                List.copyOf(lines.subList(0, Math.min(lines.size(), MOST_LINES))));
    }

    private Line line(TimesData.Net net, long now, Job job, AEKey key, Row row, CpuReader.Look at) {
        var learned = net.items.get(key);
        var idle = row.waiting > 0 ? now - row.since : 0;
        var ticks = learned == null ? -1L : (long) Math.max(1, learned.ticks(row.left) - Math.min(idle, learned.first()));
        var makers = providers().get(key);
        var count = makers == null ? 0 : makers.nodes.size();
        var busy = makers == null ? 0 : makers.busy();
        State state;
        AEKey why = null;

        if (job.suspended)
            state = State.SUSPENDED;
        else if (!grid.getEnergyService().isNetworkPowered())
            state = State.NO_POWER;
        else if (row.waiting > 0)
            state = idle > (learned == null ? 2400 : learned.stall()) ? State.SLOW : State.WORKING;
        else {
            var patterns = grid.getCraftingService().getCraftingFor(key);

            if (patterns.isEmpty())
                state = State.NO_PATTERN;
            else if ((why = lacking(patterns.iterator().next(), at)) != null)
                state = beingMade(job, why) ? State.AFTER : State.MISSING;
            else
                state = count > 0 && busy == count ? State.BUSY : State.QUEUED;
        }

        return new Line(key, row.left, ticks, state, Optional.ofNullable(why), busy, count, idle);
    }

    private static boolean beingMade(Job job, AEKey key) {
        return job.rows.containsKey(key);
    }

    /** The first ingredient the CPU has too little of for one craft, one that is being made if there is a choice. */
    private @Nullable AEKey lacking(IPatternDetails pattern, CpuReader.Look at) {
        try {
            for (var input : pattern.getInputs()) {
                AEKey lacks = null;
                var there = false;

                for (var stack : input.getPossibleInputs()) {
                    if (at.stored(stack.what()) >= stack.amount() * input.getMultiplier()) {
                        there = true;
                        break;
                    }
                    if (lacks == null || at.waiting(stack.what()) > 0)
                        lacks = stack.what();
                }

                if (!there && lacks != null)
                    return lacks;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }

        return null;
    }

    private Map<AEKey, Set<AEKey>> needs(Set<AEKey> keys) {
        var needs = new HashMap<AEKey, Set<AEKey>>();

        for (var key : keys) {
            var patterns = grid.getCraftingService().getCraftingFor(key);

            if (patterns.isEmpty())
                continue;

            var of = new HashSet<AEKey>();
            for (var input : patterns.iterator().next().getInputs())
                for (var stack : input.getPossibleInputs())
                    if (keys.contains(stack.what()) && !stack.what().equals(key))
                        of.add(stack.what());

            needs.put(key, of);
        }

        return needs;
    }

    private record Span(double first, double end) {
    }

    /**
     * When the last item is done. One starts as soon as the first of each ingredient is there, and ends no sooner than its own work takes and
     * one craft after the last ingredient. Unlike a sum this knows that machines work side by side.
     */
    private static long total(List<Line> lines, Map<AEKey, Set<AEKey>> needs, TimesData.Net net) {
        var ticks = new HashMap<AEKey, Long>();
        for (var line : lines)
            ticks.put(line.what(), line.ticks());

        var spans = new HashMap<AEKey, Span>();
        var end = 0.0;
        for (var line : lines)
            end = Math.max(end, span(line.what(), ticks, needs, net, spans, 0).end);

        return Math.round(end);
    }

    private static Span span(AEKey key, Map<AEKey, Long> ticks, Map<AEKey, Set<AEKey>> needs, TimesData.Net net, Map<AEKey, Span> spans, int deep) {
        var known = spans.get(key);

        if (known != null)
            return known;
        if (deep > 200)
            return new Span(0, 0);

        // Recipes can go in circles; whoever comes back here gets this.
        spans.put(key, new Span(0, 0));
        double start = 0, last = 0;

        for (var need : needs.getOrDefault(key, Set.of())) {
            var span = span(need, ticks, needs, net, spans, deep + 1);
            start = Math.max(start, span.first);
            last = Math.max(last, span.end);
        }

        double own = Math.max(0, ticks.getOrDefault(key, 0L));
        var learned = net.items.get(key);
        var one = learned == null ? 0 : Math.min(own, learned.first());
        var span = new Span(start + one, Math.max(start + own, last + one));
        spans.put(key, span);
        return span;
    }

    /** Of the CPUs with these numbers, those that work. Reads the ones first that were not for longest, and not all if that takes too long. */
    List<Hints.Cpu> cpus(MinecraftServer server, Map<ICraftingCPU, Integer> serials) {
        var start = System.nanoTime();
        var cpus = new ArrayList<Hints.Cpu>();

        for (var cpu : serials.keySet().stream().filter(jobs::containsKey).sorted(Comparator.comparingLong(c -> jobs.get(c).summed)).toList())
            if (sum(server, cpu, System.nanoTime() - start < BUDGET) instanceof Hints.Sum sum)
                cpus.add(new Hints.Cpu(serials.get(cpu), sum));

        cpus.sort(Comparator.comparingInt(Hints.Cpu::serial));
        return cpus;
    }

    private Hints.@Nullable Sum sum(MinecraftServer server, ICraftingCPU cpu, boolean fresh) {
        var job = jobs.get(cpu);
        var now = now(server);

        if (fresh && (job.sum == null || now >= job.summed + SUM || now < job.summed) && report(server, 0, cpu) instanceof Report report) {
            job.sum = new Hints.Sum(report.total(), report.unknown(), report.state());
            job.summed = now;
        }
        return job.sum;
    }

    Hints.Item known(MinecraftServer server, AEKey key) {
        var net = learned(server);
        var learned = net.items.get(key);
        var last = net.jobs.get(key);
        var making = new ArrayList<Hints.Making>();
        var start = System.nanoTime();

        for (var e : jobs.entrySet())
            if (making.size() < MOST_MAKING && key.equals(e.getValue().product) && sum(server, e.getKey(), System.nanoTime() - start < BUDGET) instanceof Hints.Sum sum)
                making.add(new Hints.Making(e.getValue().amount, sum));

        return new Hints.Item(key, learned == null ? 0 : learned.first(), learned == null ? -1 : learned.each(), last == null ? 0 : last.amount(), last == null ? 0 : last.ticks(), making);
    }

    void forget(MinecraftServer server, AEKey key) {
        var net = learned(server);
        net.items.remove(key);
        net.jobs.remove(key);
        TimesData.of(server).setDirty();
    }

    // ---- where

    /** The network's pattern providers by what they make, every addon's too. Only looked for while somebody looks at a screen. */
    private Map<AEKey, Providers> providers() {
        var server = ServerLifecycleHooks.getCurrentServer();
        var now = server.getTickCount();

        if (now < providersUntil && now >= providersUntil - 600)
            return providers;

        var found = new HashMap<AEKey, Providers>();
        var patterns = 0;

        for (var node : grid.getNodes()) {
            var provider = node.getService(ICraftingProvider.class);

            if (provider == null)
                continue;

            var makes = new HashSet<AEKey>();
            for (var pattern : provider.getAvailablePatterns()) {
                patterns++;
                for (var out : pattern.getOutputs())
                    makes.add(out.what());
            }
            for (var key : makes)
                found.computeIfAbsent(key, k -> new Providers(new ArrayList<>())).nodes.add(node);
        }

        providers = found;
        providersUntil = now + Math.min(600, 40 + patterns / 20);
        return found;
    }

    List<Spot> spots(List<Line> lines, Predicate<Line> which) {
        var spots = new ArrayList<Spot>();
        var taken = new HashSet<Object>();

        for (var line : lines) {
            if (!which.test(line) || !(providers().get(line.what()) instanceof Providers makers))
                continue;

            for (var node : makers.nodes) {
                var pos = pos(node);

                // One outline per block; the first line is the more urgent one.
                if (pos == null || !taken.add(List.of(node.getLevel().dimension(), pos)))
                    continue;

                spots.add(new Spot(node.getLevel().dimension().location(), pos, line.what(), line.state()));
                if (spots.size() >= MOST_SPOTS)
                    return spots;
            }
        }

        return spots;
    }

    /** Null for a provider that is nowhere in the world. */
    private static @Nullable BlockPos pos(IGridNode node) {
        if (node.getOwner() instanceof BlockEntity be)
            return be.getBlockPos();
        if (node.getOwner() instanceof AEBasePart part && part.getBlockEntity() != null)
            return part.getBlockEntity().getBlockPos();

        return node instanceof InWorldGridNode in ? in.getLocation() : null;
    }
}
