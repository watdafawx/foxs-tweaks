package dev.watdafawx.foxstweaks.quantum;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.UnsuitableCpus;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.grid.AENetworkedPoweredBlockEntity;
import appeng.me.helpers.MachineSource;
import com.google.common.collect.ImmutableSet;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.Item;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.State;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.pedroksl.advanced_ae.common.entities.QuantumCrafterEntity.CraftingJob;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The AE2 Crafting Card in a Quantum Crafter: orders what its patterns are short of from the network's crafting CPUs, keeps those jobs,
 * and says what each pattern is waiting for. The crafter still does the crafting; the results land in the network's storage, where it
 * takes everything from. Inert without the card.
 */
public final class QuantumOrders implements ICraftingRequester {
    private static final Logger LOG = LogUtils.getLogger();
    /** Crafts one order is for. Also what a pattern may do before one that waits for the same ingredient gets its turn. */
    public static final int BATCH = 64;
    /** Orders at a time, one per ingredient. As many as patterns, so that each can always have one of its own. */
    public static final int MOST = 9;
    /** Ticks: between two looks at the storage; after a refused order, doubled up to LONGEST when it was the plan that failed. */
    private static final int LOOK = 10, WAIT = 200, LONGEST = 1200;
    private static final int ALL = -1, PLENTY = 1024, SLOTS = 9;

    private static final class Order {
        final AEKey what;
        /** The pattern it was started for, and all that asked, as bits. */
        final int slot, askers;
        long left;
        /** Being planned, then null. */
        @Nullable
        Future<ICraftingPlan> plan;
        /** The running job, null until then. */
        @Nullable
        ICraftingLink link;
        /** Patterns that would turn what it delivers straight back into what it was made from. */
        int undoing;

        Order(AEKey what, int slot, int askers, long left) {
            this.what = what;
            this.slot = slot;
            this.askers = askers;
            this.left = left;
        }
    }

    private static final class Want {
        long floor, sum;
        int askers;
    }

    private record For(int slot, AEKey what) {
    }

    /** Why something was not ordered, and for MISSING how much of the culprit the plan had and needed. Stays after {@code until} until an order goes through, so that the status does not flicker. */
    private record Refusal(State why, @Nullable AEKey culprit, long have, long need, long until, int tries) {
    }

    private final AENetworkedPoweredBlockEntity be;
    private final QuantumCrafter crafter;
    private final IActionSource source = new MachineSource(this);
    private final List<Order> orders = new ArrayList<>();
    private final Map<For, Refusal> refusals = new HashMap<>();
    /** Ingredients a pattern must leave alone until then: another one's order was made from its output. */
    private final Map<For, Long> held = new HashMap<>();
    /** Halvings of an order's size, for CPUs too small for a whole one. */
    private final Map<AEKey, Integer> smaller = new HashMap<>();
    private final Map<AEKey, Want> wants = new LinkedHashMap<>();
    private final List<List<AEKey>> wantsOf = IntStream.range(0, SLOTS).<List<AEKey>>mapToObj(i -> new ArrayList<>()).toList();
    private final List<Set<AEKey>> shortOf = IntStream.range(0, SLOTS).<Set<AEKey>>mapToObj(i -> new HashSet<>()).toList();
    private final long[] crafted = never(), started = never(), wasShort = never(), yielding = new long[SLOTS];
    private final int[] served = new int[SLOTS], rivals = new int[SLOTS];
    private List<CrafterStatus> statuses = List.of();
    private long looked = Long.MIN_VALUE / 2, tried = Long.MIN_VALUE / 2, ticked = -1;
    private int blocked;
    /** No CPU took the last order: until one does, orders go in strictly by turn. */
    private boolean tight;
    private boolean again, asking, cancelling;

    public QuantumOrders(AENetworkedPoweredBlockEntity be, QuantumCrafter crafter) {
        this.be = be;
        this.crafter = crafter;
    }

    private static long[] never() {
        var all = new long[SLOTS];
        Arrays.fill(all, Long.MIN_VALUE / 2);
        return all;
    }

    public boolean on() {
        return QuantumCrafters.active() && crafter.foxstweaks$hasCard();
    }

    /** How many orders are with a crafting CPU or being planned. */
    public int size() {
        return orders.size();
    }

    // ---- hooks in the crafter

    /** With every network tick of the crafter, after it crafted. InsaneAE may call that several times a tick. */
    public void tick() {
        if (!on()) {
            cancel();
            return;
        }

        var now = now();

        if (now == ticked || !be.getMainNode().isActive())
            return;

        ticked = now;
        submit(now);

        // Not by when it last looked: an open screen looks too, and would keep it from ever ordering.
        if (again || now - tried >= LOOK) {
            tried = now;
            again = false;
            look(now);
            start(now);
        }
    }

    /**
     * The substitutes of an ingredient, one that can be used first. AdvancedAE settles for the first it finds any of, so a single leftover
     * plank of the wrong wood would stop the pattern while the ordered ones lie there.
     */
    public GenericStack[] usableFirst(CraftingJob job, IInput input, GenericStack[] all) {
        if (all.length < 2 || !on() || grid() == null)
            return all;

        var slot = crafter.foxstweaks$jobs().indexOf(job);
        var min = job.minimumInputToKeep(input);

        for (var i = 0; i < all.length; i++) {
            if (crafts(slot, job, input, all[i], min, null) <= 0)
                continue;
            if (i == 0)
                return all;

            var sorted = all.clone();
            System.arraycopy(all, 0, sorted, 1, i);
            sorted[0] = all[i];
            return sorted;
        }

        return all;
    }

    /** How many of the possible crafts a pattern may do now. */
    public int allowed(CraftingJob job, int most) {
        if (asking || most <= 0 || !on())
            return most;

        var slot = crafter.foxstweaks$jobs().indexOf(job);

        if (slot < 0)
            return most;
        if ((blocked & 1 << slot) != 0)
            return 0;
        if (rivals[slot] == 0)
            return most;

        if (served[slot] >= BATCH) {
            // Not for ever: the other one's order may never arrive.
            if (now() < yielding[slot])
                return 0;

            served[slot] = 0;
        }

        return Math.min(most, BATCH - served[slot]);
    }

    public void crafted(CraftingJob job, int times) {
        if (times <= 0 || !on())
            return;

        var slot = crafter.foxstweaks$jobs().indexOf(job);

        if (slot < 0)
            return;

        crafted[slot] = now();

        if (rivals[slot] != 0 && (served[slot] += times) >= BATCH)
            yielding[slot] = now() + WAIT;

        for (var other = 0; other < SLOTS; other++)
            if ((rivals[other] & 1 << slot) != 0)
                served[other] = 0;
    }

    /** A card went in or out. The crafter may be asleep, so this cannot wait for its next tick. */
    public void cardsChanged() {
        if (be.getLevel() != null && !be.getLevel().isClientSide && !on())
            cancel();
    }

    /** The card is out or the block is gone. */
    public void cancel() {
        refusals.clear();
        held.clear();

        if (orders.isEmpty())
            return;

        var all = List.copyOf(orders);
        orders.clear();
        cancelling = true;

        for (var order : all) {
            if (order.plan != null)
                order.plan.cancel(true);
            if (order.link != null)
                order.link.cancel();
        }

        cancelling = false;
        be.saveChanges();
    }

    // ---- looking: what each pattern has, needs and waits for

    /** One per slot, or none without the card. */
    public List<CrafterStatus> statuses() {
        if (!on())
            return List.of();

        var now = now();

        if (now - looked >= LOOK)
            look(now);

        return statuses;
    }

    private void look(long now) {
        looked = now;
        blocked = 0;
        wants.clear();
        held.values().removeIf(until -> now >= until);

        for (var order : orders)
            for (var slot = 0; slot < SLOTS; slot++)
                if ((order.undoing & 1 << slot) != 0)
                    held.put(new For(slot, order.what), now + LONGEST);

        var all = new ArrayList<CrafterStatus>();

        for (var slot = 0; slot < SLOTS; slot++) {
            wantsOf.get(slot).clear();
            all.add(look(slot, now));
        }

        statuses = List.copyOf(all);
        Arrays.fill(rivals, 0);

        for (var waiting = 0; waiting < SLOTS; waiting++)
            // A little longer than it is short, or it would get one craft and then lose its turn again.
            if (now - wasShort[waiting] < LOOK * 10L)
                for (var slot = 0; slot < SLOTS; slot++)
                    if (slot != waiting && wanting(slot) && uses(slot, shortOf.get(waiting)))
                        rivals[slot] |= 1 << waiting;

        for (var slot = 0; slot < SLOTS; slot++)
            if (rivals[slot] == 0)
                served[slot] = 0;
    }

    private CrafterStatus look(int slot, long now) {
        if (crafter.foxstweaks$patterns().getStackInSlot(slot).isEmpty())
            return CrafterStatus.NONE;
        if (!crafter.foxstweaks$valid(slot))
            return CrafterStatus.of(State.INVALID);
        if (!crafter.foxstweaks$enabled(slot))
            return CrafterStatus.of(State.OFF);

        var grid = grid();

        if (grid == null || !be.getMainNode().isActive())
            return CrafterStatus.of(State.OFFLINE);
        if (!crafter.foxstweaks$running())
            return CrafterStatus.of(State.REDSTONE);

        var job = crafter.foxstweaks$jobs().get(slot);

        if (QuantumCrafters.locked(be, job.pattern))
            return CrafterStatus.of(State.LOCKED);

        var output = job.pattern.getOutputs().getFirst();
        var perCraft = job.outputAmountPerCraft(output);
        long batch = BATCH;

        if (job.limitMaxOutput > 0 && perCraft > 0) {
            var have = made(output.what(), job.limitMaxOutput);
            batch = Math.min(batch, (job.limitMaxOutput - have) / perCraft);

            if (batch <= 0)
                return CrafterStatus.of(State.LIMIT, List.of(new Item(output.what(), have, job.limitMaxOutput)));
        }

        if (!crafter.foxstweaks$hasRoom(job))
            return CrafterStatus.of(State.FULL);

        var taken = new KeyCounter();
        var waiting = new ArrayList<Item>();
        var noRecipe = new ArrayList<Item>();
        var uses = new ArrayList<Item>();
        var shortNow = new HashSet<AEKey>();
        For hard = null, soft = null;
        Item loop = null, refused = null;

        for (var input : job.pattern.getInputs()) {
            var min = job.minimumInputToKeep(input);
            var ready = Arrays.stream(input.getPossibleInputs()).filter(v -> crafts(slot, job, input, v, min, taken) > 0).findFirst();

            if (ready.isPresent()) {
                var takes = need(job, input, ready.get(), 1);
                taken.add(ready.get().what(), takes);
                uses.add(new Item(ready.get().what(), takes, 0));
                continue;
            }

            var heldBack = Arrays.stream(input.getPossibleInputs()).filter(v -> held.containsKey(new For(slot, v.what()))).findFirst();

            if (heldBack.isPresent()) {
                blocked |= 1 << slot;
                loop = progress(job, input, heldBack.get(), min);
                continue;
            }

            Order running = null;
            GenericStack ordered = null, next = null, known = null;

            for (var variant : input.getPossibleInputs()) {
                var order = order(variant.what());

                if (order != null && !refused(slot, variant.what(), now)) {
                    running = order;
                    ordered = variant;
                    break;
                }

                if (!craftable(grid, variant.what()))
                    continue;
                if (known == null)
                    known = variant;
                if (next == null && !refused(slot, variant.what(), now))
                    next = variant;
            }

            if (running == null && known == null) {
                noRecipe.add(progress(job, input, input.getPossibleInputs()[0], min));
                continue;
            }

            var chosen = ordered != null ? ordered : next != null ? next : known;
            var what = chosen.what();
            var amount = running != null ? running.left : 0;

            if (running == null && next != null) {
                var want = wants.computeIfAbsent(what, k -> new Want());
                var some = need(job, input, next, Math.max(1, Math.min(batch, BATCH >> smaller.getOrDefault(what, 0))));
                want.sum += some;
                want.floor = Math.max(want.floor, min);
                want.askers |= 1 << slot;
                amount = Math.max(1, min + some - stored(what, min + some));

                if (!wantsOf.get(slot).contains(what))
                    wantsOf.get(slot).add(what);
            }

            shortNow.add(what);
            uses.add(new Item(what, need(job, input, chosen, 1), 0));
            var why = running != null && running.link != null ? null : refusalFor(slot, what);

            if (why == null)
                waiting.add(new Item(what, amount, 0));
            else if (refusals.get(why).why() == State.NO_CPU || refusals.get(why).why() == State.STOPPED)
                soft = why;
            else {
                hard = why;
                refused = progress(job, input, chosen, min);
            }
        }

        // What waits for something AE2 will not bring must not hold up the others.
        if (!shortNow.isEmpty() && noRecipe.isEmpty() && hard == null && loop == null) {
            shortOf.get(slot).clear();
            shortOf.get(slot).addAll(shortNow);
            wasShort[slot] = now;
        }

        if (!noRecipe.isEmpty())
            return CrafterStatus.of(State.NO_RECIPE, noRecipe);

        if (loop != null)
            return CrafterStatus.of(State.LOOP, List.of(loop, new Item(output.what(), 0, 0)));

        if (hard != null) {
            var why = refusals.get(hard);

            if (why.culprit() == null)
                return CrafterStatus.of(State.NO_RECIPE, List.of(refused));

            return CrafterStatus.of(why.why(), switch (why.why()) {
                case MISSING -> List.of(new Item(why.culprit(), why.have(), why.need()), refused);
                case MINIMUM -> List.of(refused, new Item(why.culprit(), minimum(job, why.culprit()), 0));
                default -> List.of(refused, new Item(why.culprit(), 0, 0));
            });
        }

        // Deliveries come in small lots: it is still crafting between two of them.
        if (now - crafted[slot] <= LOOK * 2L)
            return CrafterStatus.of(State.CRAFTING, uses);
        if (!waiting.isEmpty())
            return CrafterStatus.of(State.WAITING, waiting);
        if (soft != null)
            return CrafterStatus.of(refusals.get(soft).why(), Math.max(1, (refusals.get(soft).until() - now + 19) / 20), WAIT / 20);

        // Everything is there, so if the crafter still would not, another mod forbids it.
        asking = true;
        var most = crafter.foxstweaks$most(job);
        asking = false;
        return most > 0 ? CrafterStatus.of(State.CRAFTING, uses) : CrafterStatus.of(State.LOCKED);
    }

    /** What there is of an ingredient, and what there must be for one craft. */
    private Item progress(CraftingJob job, IInput input, GenericStack variant, long min) {
        var target = min + need(job, input, variant, 1);
        return new Item(variant.what(), stored(variant.what(), target), target);
    }

    /** What a pattern keeps of an ingredient. */
    private static long minimum(CraftingJob job, AEKey what) {
        long most = 0;

        for (var input : job.pattern.getInputs())
            if (Arrays.stream(input.getPossibleInputs()).anyMatch(variant -> variant.what().equals(what)))
                most = Math.max(most, job.minimumInputToKeep(input));

        return most;
    }

    /** A pattern that is switched on and can be crafted. */
    private boolean wanting(int slot) {
        return crafter.foxstweaks$jobs().get(slot) != null && crafter.foxstweaks$valid(slot) && crafter.foxstweaks$enabled(slot);
    }

    private boolean uses(int slot, Set<AEKey> any) {
        for (var input : crafter.foxstweaks$jobs().get(slot).pattern.getInputs())
            for (var variant : input.getPossibleInputs())
                if (any.contains(variant.what()))
                    return true;

        return false;
    }

    /** How many crafts the storage holds of one substitute, above the minimum to keep and besides what is taken already. */
    private long crafts(int slot, CraftingJob job, IInput input, GenericStack variant, long min, @Nullable KeyCounter taken) {
        if (held.containsKey(new For(slot, variant.what())))
            return 0;

        var gone = taken == null ? 0 : taken.get(variant.what());
        var per = need(job, input, variant, 1);

        // As AdvancedAE: the minimum is not kept of what is only borrowed.
        if (!job.isInputConsumed(variant))
            return stored(variant.what(), gone + per) >= gone + per ? PLENTY : 0;

        return (stored(variant.what(), gone + min + per * PLENTY) - gone - min) / per;
    }

    private static long need(CraftingJob job, IInput input, GenericStack variant, long crafts) {
        return Math.max(1, job.isInputConsumed(variant) ? input.getMultiplier() * variant.amount() * crafts : job.requiredInputTotal(variant, (int) crafts));
    }

    private long stored(AEKey what, long most) {
        var grid = grid();
        return grid == null ? 0 : grid.getStorageService().getInventory().extract(what, most, Actionable.SIMULATE, source);
    }

    /** What counts against the limit of a pattern's output, as AdvancedAE counts it. */
    private long made(AEKey what, long most) {
        var have = stored(what, most);
        var output = crafter.foxstweaks$output();

        for (var i = 0; i < output.size(); i++)
            if (what instanceof AEItemKey item && output.getStackInSlot(i).is(item.getItem()))
                have += output.getStackInSlot(i).getCount();

        return have;
    }

    private static boolean craftable(IGrid grid, AEKey what) {
        return grid.getCraftingService().isCraftable(what) || grid.getCraftingService().canEmitFor(what);
    }

    // ---- ordering

    @Nullable
    private Order order(AEKey what) {
        for (var order : orders)
            if (order.what.equals(what))
                return order;

        return null;
    }

    @Nullable
    private For refusalFor(int slot, AEKey what) {
        var own = new For(slot, what);
        var any = new For(ALL, what);
        return refusals.containsKey(own) ? own : refusals.containsKey(any) ? any : null;
    }

    private boolean refused(int slot, AEKey what, long now) {
        var own = refusals.get(new For(slot, what));
        var any = refusals.get(new For(ALL, what));
        return own != null && now < own.until() || any != null && now < any.until();
    }

    private void refuse(int slot, AEKey what, State why, @Nullable AEKey culprit, long now) {
        refuse(slot, what, why, culprit, 0, 0, now);
    }

    private void refuse(int slot, AEKey what, State why, @Nullable AEKey culprit, long have, long need, long now) {
        var key = new For(slot, what);
        var before = refusals.get(key);
        var tries = before == null || before.why() != why ? 0 : before.tries() + 1;
        // A CPU or a cancelled job may be free again any time; a plan that failed fails again until the player does something.
        var wait = why == State.NO_CPU || why == State.STOPPED ? WAIT : Math.min(LONGEST, WAIT << Math.min(tries, 8));
        refusals.put(key, new Refusal(why, culprit, have, need, now + wait, tries));
        again = true;
    }

    /** Starts what is wanted: first something for every pattern, the one served longest ago first, then the rest. */
    private void start(long now) {
        var turns = IntStream.range(0, SLOTS).boxed().sorted(Comparator.comparingLong(slot -> started[slot])).toList();

        for (var round = 0; round < SLOTS; round++)
            for (var slot : turns)
                if (round < wantsOf.get(slot).size())
                    start(slot, wantsOf.get(slot).get(round));
    }

    private void start(int slot, AEKey what) {
        if (order(what) != null || orders.size() >= MOST)
            return;

        var without = IntStream.range(0, SLOTS).filter(other -> other != slot && wanting(other) && orders.stream().noneMatch(o -> o.slot == other)).count();

        // Every other pattern can still get one.
        if (orders.stream().anyMatch(o -> o.slot == slot) && MOST - orders.size() <= without)
            return;

        var want = wants.get(what);
        var target = want.floor + want.sum;
        var amount = target - stored(what, target);

        // The same ingredient twice in a pattern can be enough for one use and not for both.
        if (amount <= 0)
            amount = want.sum;

        var order = new Order(what, slot, want.askers, amount);
        order.plan = grid().getCraftingService().beginCraftingCalculation(be.getLevel(), () -> source, what, amount, CalculationStrategy.CRAFT_LESS);
        orders.add(order);
    }

    /** Hands finished plans to a crafting CPU. */
    private void submit(long now) {
        for (var order : List.copyOf(orders)) {
            if (order.plan == null)
                continue;

            if (!order.plan.isDone()) {
                if (tight)
                    return;

                continue;
            }

            ICraftingPlan plan;

            try {
                plan = order.plan.get();
            } catch (Exception e) {
                LOG.debug("Quantum Crafter at {}: no plan for {}", be.getBlockPos(), order.what, e);
                orders.remove(order);
                refuse(ALL, order.what, State.STOPPED, null, now);
                continue;
            }

            if (plan.simulation()) {
                orders.remove(order);
                var missing = plan.missingItems().getFirstKey();
                var have = missing == null ? 0 : plan.usedItems().get(missing);
                var lacking = missing == null ? 0 : plan.missingItems().get(missing);
                refuse(ALL, order.what, State.MISSING, missing, have, have + lacking, now);
                continue;
            }

            if (!acceptable(order, plan, now)) {
                orders.remove(order);
                continue;
            }

            var result = grid().getCraftingService().submitJob(plan, this, null, false, source);

            if (result.successful()) {
                order.plan = null;
                order.link = result.link();
                order.left = plan.finalOutput().amount();
                refusals.keySet().removeIf(key -> key.what().equals(order.what) && (key.slot() == ALL || (order.askers & 1 << key.slot()) != 0));
                started[order.slot] = now;
                tight = false;
                again = true;
                be.saveChanges();
                continue;
            }

            orders.remove(order);
            var size = smaller.getOrDefault(order.what, 0);

            if (result.errorCode() == CraftingSubmitErrorCode.MISSING_INGREDIENT)
                refuse(ALL, order.what, State.STOPPED, null, now);
            else if (result.errorDetail() instanceof UnsuitableCpus cpus && cpus.tooSmall() > 0 && cpus.busy() == 0 && BATCH >> size > 1) {
                smaller.put(order.what, size + 1);
                again = true;
            } else {
                tight = true;
                refuse(ALL, order.what, State.NO_CPU, null, now);
            }
        }
    }

    /** Not when it would eat what one of the patterns that asked makes, or what it is told to keep. */
    private boolean acceptable(Order order, ICraftingPlan plan, long now) {
        var fine = true;

        for (var slot = 0; slot < SLOTS; slot++) {
            if (!wanting(slot) || !uses(slot, Set.of(order.what)))
                continue;

            var asked = (order.askers & 1 << slot) != 0;
            var job = crafter.foxstweaks$jobs().get(slot);
            var output = job.pattern.getOutputs().getFirst().what();

            if (consumes(plan, output)) {
                if (asked) {
                    refuse(slot, order.what, State.LOOP, output, now);
                    fine = false;
                } else {
                    order.undoing |= 1 << slot;
                }
            } else if (asked) {
                var kept = belowMinimum(job, plan);

                if (kept != null) {
                    refuse(slot, order.what, State.MINIMUM, kept, now);
                    fine = false;
                }
            }
        }

        return fine;
    }

    /** From storage, or made on the way: the plan does not say which substitute it takes, so any that could be counts. */
    private static boolean consumes(ICraftingPlan plan, AEKey what) {
        if (plan.usedItems().get(what) > 0)
            return true;

        var made = false;
        var eaten = false;

        for (IPatternDetails pattern : plan.patternTimes().keySet()) {
            made |= pattern.getOutputs().stream().anyMatch(out -> out.what().equals(what));
            eaten |= Arrays.stream(pattern.getInputs()).anyMatch(in -> Arrays.stream(in.getPossibleInputs()).anyMatch(v -> v.what().equals(what)));
        }

        return made && eaten;
    }

    @Nullable
    private AEKey belowMinimum(CraftingJob job, ICraftingPlan plan) {
        for (var input : job.pattern.getInputs()) {
            var min = job.minimumInputToKeep(input);

            for (var variant : input.getPossibleInputs()) {
                var used = plan.usedItems().get(variant.what());

                if (min > 0 && used > 0 && stored(variant.what(), min + used) < min + used)
                    return variant.what();
            }
        }

        return null;
    }

    // ---- what AE2 calls

    @Override
    public ImmutableSet<ICraftingLink> getRequestedJobs() {
        return orders.stream().filter(order -> order.link != null).map(order -> order.link).collect(ImmutableSet.toImmutableSet());
    }

    /** Takes nothing: AE2 then puts it into the storage. */
    @Override
    public long insertCraftedItems(ICraftingLink link, AEKey what, long amount, Actionable mode) {
        if (mode == Actionable.MODULATE)
            for (var order : orders)
                if (order.link == link)
                    order.left = Math.max(0, order.left - amount);

        return 0;
    }

    @Override
    public void jobStateChange(ICraftingLink link) {
        if (cancelling)
            return;

        for (var order : List.copyOf(orders)) {
            if (order.link != link)
                continue;

            orders.remove(order);
            again = true;

            if (be.getLevel() == null)
                return;

            var now = now();

            if (link.isDone())
                smaller.computeIfPresent(order.what, (what, size) -> size > 1 ? size - 1 : null);
            else
                // By the player, or because its CPU is gone: do not start it again at once.
                refuse(ALL, order.what, State.STOPPED, null, now);

            // A CPU is free. The others try now, by turn, before this pattern has it again.
            refusals.replaceAll((key, why) -> why.why() != State.NO_CPU ? why : new Refusal(why.why(), why.culprit(), why.have(), why.need(), now, why.tries()));
            be.saveChanges();
            return;
        }
    }

    @Override
    @Nullable
    public IGridNode getActionableNode() {
        return be.getMainNode().getNode();
    }

    @Nullable
    private IGrid grid() {
        return be.getMainNode().getGrid();
    }

    private long now() {
        return be.getLevel().getGameTime();
    }

    // ---- save

    public void save(CompoundTag data, HolderLookup.Provider registries) {
        var list = new ListTag();

        for (var order : orders) {
            if (order.link == null)
                continue;

            var tag = new CompoundTag();
            var link = new CompoundTag();
            order.link.writeToNBT(link);
            tag.put("link", link);
            tag.put("what", order.what.toTagGeneric(registries));
            tag.putLong("left", order.left);
            tag.putInt("slot", order.slot);
            tag.putInt("askers", order.askers);
            tag.putInt("undoing", order.undoing);
            list.add(tag);
        }

        if (!list.isEmpty())
            data.put("foxstweaksOrders", list);
    }

    public void load(CompoundTag data, HolderLookup.Provider registries) {
        orders.clear();

        for (var entry : data.getList("foxstweaksOrders", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) entry;
            var what = AEKey.fromTagGeneric(registries, tag.getCompound("what"));
            var slot = tag.getInt("slot");

            // An item whose mod is gone. AE2 cancels a job nobody claims.
            if (what == null || slot < 0 || slot >= SLOTS)
                continue;

            var order = new Order(what, slot, tag.getInt("askers"), tag.getLong("left"));
            order.link = StorageHelper.loadCraftingLink(tag.getCompound("link"), this);
            order.undoing = tag.getInt("undoing");

            if (!order.link.isDone() && !order.link.isCanceled())
                orders.add(order);
        }
    }
}
