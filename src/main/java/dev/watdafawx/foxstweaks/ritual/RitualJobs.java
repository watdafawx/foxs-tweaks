package dev.watdafawx.foxstweaks.ritual;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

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
    static final int EVERY = 5;
    /** Looks at a ritual whose items are gone although it does nothing, before it is given up: five seconds. */
    private static final int LOST = 20;
    /** Looks before the player is told what it waits for, and between two tellings: two seconds. */
    private static final int TELL = 8;
    private static final String NAME = "foxstweaks_rituals";

    private final Map<BlockPos, RitualJob> jobs = new LinkedHashMap<>();

    private static RitualJobs of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(RitualJobs::new, (tag, registries) -> load(level, tag, registries)), NAME);
    }

    static @Nullable RitualJob at(ServerLevel level, BlockPos pos) {
        return of(level).jobs.get(pos);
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

        for (var place : job.places)
            ritual.set(level, place.pos(), place.slot(), place.stack().copy());

        job.waiting = ritual.run(job);
        RitualShow.send(job, false);
    }

    static void tick(ServerLevel level) {
        var data = of(level);

        for (var job : List.copyOf(data.jobs.values())) {
            if (!level.isLoaded(job.pos) || job.places.stream().anyMatch(p -> !level.isLoaded(p.pos())))
                continue;

            // Also while it runs: what the job holds changes hands then.
            data.setDirty();

            if (job.back.isEmpty() && !over(job)) {
                RitualShow.send(job, false);
                continue;
            }

            deliver(job);

            if (job.back.isEmpty()) {
                data.jobs.remove(job.pos);
                RitualShow.send(job, true);
            }
        }
    }

    /** True when the ritual is over, however it went, and {@code job.back} holds what to return. */
    private static boolean over(RitualJob job) {
        var ritual = Rituals.of(job.machine());

        if (ritual != null) {
            job.calm++;
            var made = ritual.result(job);

            if (made == null && goesOn(job, ritual))
                return false;

            if (made != null)
                made.stream().filter(stack -> !stack.isEmpty()).forEach(job.back::add);

            job.places.forEach(place -> take(job, ritual, place));
        } else {
            // The machine in the middle is broken, but its pedestals still hold what we put there. Any adapter that knows them will do.
            for (var place : job.places)
                for (var other : Rituals.all())
                    if (take(job, other, place))
                        break;
        }

        job.back.addAll(job.held);
        job.back.addAll(job.caught);
        job.held.clear();
        job.caught.clear();
        return true;
    }

    /** What is left there goes back. A broken block has dropped what was in it by itself. */
    private static boolean take(RitualJob job, Ritual ritual, Ritual.Place place) {
        var left = ritual.get(job.level, place.pos(), place.slot());

        if (left == null || left.isEmpty() || place.slot() == Ritual.BLOCK && !left.is(place.stack().getItem()))
            return false;

        job.back.add(left.copy());
        ritual.set(job.level, place.pos(), place.slot(), ItemStack.EMPTY);
        return true;
    }

    /**
     * It waits as long as it takes, for power, for night, for a part of the structure: the items are safe where they are, and taking one
     * away ends it.
     */
    private static boolean goesOn(RitualJob job, Ritual ritual) {
        var gone = false;

        for (var place : job.places) {
            var there = ritual.get(job.level, place.pos(), place.slot());

            if (there == null)
                return false;

            gone |= there.isEmpty();
        }

        job.lost = gone && !ritual.working(job) ? job.lost + 1 : 0;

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
        var data = of(level);

        for (var job : data.jobs.values()) {
            // A broken machine drops its items for whoever broke it. It is still there at that moment, its block is not.
            var machine = job.back.isEmpty() && level.isLoaded(job.pos) ? job.machine() : null;
            var ritual = machine == null || !machine.getType().isValid(level.getBlockState(job.pos)) ? null : Rituals.of(machine);

            if (ritual == null || !ritual.catches(job, item))
                continue;

            job.caught.add(item.getItem().copy());
            job.calm = 0;
            data.setDirty();
            return true;
        }

        return false;
    }

    private static void deliver(RitualJob job) {
        var level = job.level;
        var provider = job.pos.relative(job.provider);

        if (!level.isLoaded(provider))
            return;

        var into = level.getCapability(Capabilities.ItemHandler.BLOCK, provider, job.provider.getOpposite());

        // The provider is gone: drop it rather than keep it where nobody can see it.
        if (into == null) {
            var at = job.pos.getCenter();
            var back = List.copyOf(job.back);
            job.back.clear();
            back.forEach(stack -> Containers.dropItemStack(level, at.x, at.y + 1, at.z, stack));
            return;
        }

        for (var i = job.back.size() - 1; i >= 0; i--) {
            var rest = ItemHandlerHelper.insertItemStacked(into, job.back.get(i), false);

            if (rest.isEmpty())
                job.back.remove(i);
            else
                job.back.set(i, rest);
        }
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
