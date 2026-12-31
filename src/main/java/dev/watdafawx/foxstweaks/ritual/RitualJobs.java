package dev.watdafawx.foxstweaks.ritual;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** The rituals under way in one dimension, saved with it: each ends with everything back in its pattern provider. */
final class RitualJobs extends SavedData {
    private static final Logger LOG = LogUtils.getLogger();
    static final int EVERY = 5;
    /** Looks at a ritual whose items are gone although it does nothing, before it is given up: five seconds. */
    private static final int LOST = 20;
    /** Looks before the player is told what it waits for, and between two tellings: two seconds. */
    static final int TELL = 8;
    private static final String NAME = "foxstweaks_rituals";

    private final Map<BlockPos, RitualJob> jobs = new LinkedHashMap<>();
    /** While we drop something ourselves: that is nobody's result. */
    private static boolean dropping;

    private static RitualJobs of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(RitualJobs::new, (tag, registries) -> load(level, tag, registries)), NAME);
    }

    static boolean used(ServerLevel level, BlockPos pos) {
        return of(level).jobs.values().stream().anyMatch(job -> job.uses(pos));
    }

    static @Nullable RitualJob at(ServerLevel level, BlockPos pos) {
        return of(level).jobs.get(pos);
    }

    /** True when a job has something in one of these places, or had, and is not over: it would take the new items for its own. */
    static boolean taken(ServerLevel level, BlockPos pos, List<Ritual.Place> places) {
        return of(level).jobs.values().stream().anyMatch(job -> job.uses(pos) || places.stream().anyMatch(place -> job.uses(place.pos())));
    }

    static void begin(ServerLevel level, BlockPos pos, Direction provider, Ritual ritual, Ritual.Plan plan, ItemStack wanted) {
        var data = of(level);
        var job = new RitualJob(level, pos, provider, plan.recipe(), wanted);

        // First the job, then the items: some machines start by themselves, or throw something out, as soon as the last one lies there.
        for (var place : plan.places())
            job.places.add(new Ritual.Place(place.pos().immutable(), place.slot(), place.stack().copy()));

        plan.held().forEach(stack -> job.held.add(stack.copy()));
        data.jobs.put(job.pos, job);
        data.setDirty();

        var placed = 0;

        // Whatever fails from here on, the job knows where everything is, and gives it back at its next look.
        try {
            for (var place : job.places) {
                ritual.set(level, place.pos(), place.slot(), place.stack().copy());
                placed++;
            }

            job.waiting = ritual.run(job);
        } catch (Exception | LinkageError e) {
            LOG.error("{} at {} fails, its items go back", level.getBlockState(pos).getBlock(), pos, e);
            job.failed = true;

            for (var i = placed; i < job.places.size(); i++) {
                job.gone.set(i);
                job.held.add(job.places.get(i).stack().copy());
            }
        }

        RitualShow.send(job, false);
    }

    static void tick(ServerLevel level) {
        var data = of(level);
        var look = level.getGameTime() % EVERY == 0;

        for (var job : List.copyOf(data.jobs.values())) {
            // An update of the mod may break an adapter. The jobs are saved, so the server would fail again at every start.
            try {
                if (!job.failed) {
                    job.watch();
                    data.setDirty();
                }

                if (look && !job.failed)
                    look(data, job);
            } catch (Exception | LinkageError e) {
                LOG.error("{} at {} fails, its items go back", level.getBlockState(job.pos).getBlock(), job.pos, e);
                job.failed = true;
            }

            if (job.failed)
                giveUp(data, job);
        }
    }

    private static boolean loaded(RitualJob job) {
        return job.level.isLoaded(job.pos) && job.places.stream().allMatch(place -> job.level.isLoaded(place.pos()));
    }

    private static void look(RitualJobs data, RitualJob job) {
        if (!loaded(job))
            return;

        // Also while it runs: what the job holds changes hands then.
        data.setDirty();

        if (job.back.isEmpty() && !over(job)) {
            RitualShow.send(job, false);
            return;
        }

        deliver(data, job);
    }

    /** Nothing is asked of its adapter any more but to hand out what lies there, and not even that has to work. */
    private static void giveUp(RitualJobs data, RitualJob job) {
        if (!loaded(job))
            return;

        data.setDirty();

        for (var i = 0; i < job.places.size(); i++) {
            var place = job.places.get(i);

            for (var ritual : Rituals.all())
                try {
                    if (!job.gone.get(i) && take(job, ritual, place))
                        break;
                } catch (Exception | LinkageError e) {
                    LOG.error("What lies at {} stays there", place.pos(), e);
                }

            // Tried once: with a full provider this comes by every tick.
            job.gone.set(i);
        }

        collect(job);

        try {
            deliver(data, job);
        } catch (Exception | LinkageError e) {
            LOG.error("The provider beside {} takes nothing, so it is dropped", job.pos, e);
            drop(data, job);
        }
    }

    /** True when the ritual is over, however it went, and {@code job.back} holds what to return. */
    private static boolean over(RitualJob job) {
        // Another machine that stands there by now knows nothing of this.
        var ritual = job.broken ? null : Rituals.of(job.machine());

        if (ritual != null) {
            job.calm++;
            var made = ritual.result(job);

            if (made == null && goesOn(job, ritual))
                return false;

            job.made = made != null;

            if (made != null)
                made.stream().filter(stack -> !stack.isEmpty()).forEach(job.back::add);

            for (var i = 0; i < job.places.size(); i++)
                if (!job.gone.get(i))
                    take(job, ritual, job.places.get(i));
        } else {
            // The machine in the middle is broken, but its pedestals still hold what we put there. Any adapter that knows them will do.
            for (var i = 0; i < job.places.size(); i++)
                for (var other : Rituals.all())
                    if (!job.gone.get(i) && take(job, other, job.places.get(i)))
                        break;
        }

        collect(job);
        return true;
    }

    private static void collect(RitualJob job) {
        job.back.addAll(job.held);
        job.back.addAll(job.caught);
        job.held.clear();
        job.caught.clear();
    }

    /** What is left of our items there goes back. A broken block has dropped what was in it by itself. */
    private static boolean take(RitualJob job, Ritual ritual, Ritual.Place place) {
        if (!job.ours(ritual, place))
            return false;

        var left = ritual.get(job.level, place.pos(), place.slot()).copy();
        // In this order: if the first fails, it still lies there.
        ritual.set(job.level, place.pos(), place.slot(), ItemStack.EMPTY);
        job.back.add(left);
        return true;
    }

    /**
     * It waits as long as it takes, for power, for night, for a part of the structure: the items are safe where they are, and taking one
     * away ends it. A broken pedestal does so too, unless the machine is past needing it: it would throw out the result with nobody waiting.
     */
    private static boolean goesOn(RitualJob job, Ritual ritual) {
        var working = ritual.working(job);

        if (!working && job.places.stream().anyMatch(place -> ritual.get(job.level, place.pos(), place.slot()) == null))
            return false;

        job.lost = !job.gone.isEmpty() && !working ? job.lost + 1 : 0;

        if (job.lost > LOST)
            return false;

        job.looks++;
        job.waiting = ritual.run(job);

        if (job.waiting == null)
            job.polls = 0;
        else if (++job.polls % TELL == 0)
            Rituals.tell(job.level, job.pos, job.waiting);

        return true;
    }

    /** True when the item belongs to a job and must not get into the world. */
    static boolean caught(ServerLevel level, ItemEntity item) {
        // A machine throws things out by itself. What has an owner was thrown by a player.
        if (dropping || item.getOwner() != null)
            return false;

        var data = of(level);

        for (var job : data.jobs.values()) {
            // A broken machine drops its items for whoever broke it. It is still there at that moment, its block is not.
            var machine = job.back.isEmpty() && !job.broken && !job.failed && level.isLoaded(job.pos) ? job.machine() : null;
            var ritual = machine == null || !machine.getType().isValid(level.getBlockState(job.pos)) ? null : Rituals.of(machine);

            try {
                if (ritual == null || !ritual.catches(job, item))
                    continue;
            } catch (Exception | LinkageError e) {
                LOG.error("{} at {} fails, its items go back", level.getBlockState(job.pos).getBlock(), job.pos, e);
                job.failed = true;
                continue;
            }

            job.caught.add(item.getItem().copy());
            job.calm = 0;
            data.setDirty();
            return true;
        }

        return false;
    }

    private static void deliver(RitualJobs data, RitualJob job) {
        var level = job.level;
        var provider = job.pos.relative(job.provider);

        if (!level.isLoaded(provider))
            return;

        var into = level.getCapability(Capabilities.ItemHandler.BLOCK, provider, job.provider.getOpposite());

        // The provider is gone: drop it rather than keep it where nobody can see it.
        if (into == null) {
            drop(data, job);
            return;
        }

        for (var i = job.back.size() - 1; i >= 0; i--) {
            var rest = ItemHandlerHelper.insertItemStacked(into, job.back.get(i), false);

            if (rest.isEmpty())
                job.back.remove(i);
            else
                job.back.set(i, rest);
        }

        if (job.back.isEmpty())
            end(data, job);
    }

    /** First the job ends: it, or one next to it, would catch what is dropped as its result, and that would be the end of the item. */
    private static void drop(RitualJobs data, RitualJob job) {
        end(data, job);
        dropping = true;

        try {
            var at = job.pos.getCenter();
            job.back.forEach(stack -> Containers.dropItemStack(job.level, at.x, at.y + 1, at.z, stack));
        } finally {
            dropping = false;
        }
    }

    private static void end(RitualJobs data, RitualJob job) {
        data.jobs.remove(job.pos);
        data.setDirty();
        RitualShow.send(job, true);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        jobs.values().forEach(job -> list.add(job.save(registries)));
        tag.put("jobs", list);
        return tag;
    }

    private static RitualJobs load(ServerLevel level, CompoundTag tag, HolderLookup.Provider registries) {
        var data = new RitualJobs();

        for (var one : tag.getList("jobs", Tag.TAG_COMPOUND)) {
            var job = RitualJob.load(level, (CompoundTag) one, registries);
            data.jobs.put(job.pos, job);
        }

        return data;
    }
}
