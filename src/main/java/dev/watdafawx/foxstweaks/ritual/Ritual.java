package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * One kind of ritual machine: which of a pattern's items go where, how it is set off and where the result turns up. The rest, holding
 * on to the job, giving up and handing everything back to the pattern provider, is {@link RitualJobs}'s and the same for all of them.
 */
public interface Ritual {
    /** One stack in one slot of a block of the structure. */
    record Place(BlockPos pos, int slot, ItemStack stack) {
    }

    /**
     * What to do with a pattern's items: every one of them has a place or is held by the job until the ritual wants it. With {@code no} it
     * cannot be done now, for that reason, and nothing is taken.
     *
     * @param recipe what the machine needs to know again after a restart, may be null
     * @param back what is sure to come back besides the result; a pattern may promise that too, and nothing else
     */
    record Plan(List<Place> places, List<ItemStack> held, @Nullable ResourceLocation recipe, @Nullable Component no, List<ItemStack> back) {
        Plan(List<Place> places, List<ItemStack> held, @Nullable ResourceLocation recipe, @Nullable Component no) {
            this(places, held, recipe, no, List.of());
        }

        Plan gives(List<ItemStack> back) {
            return new Plan(places, held, recipe, no, back.stream().filter(stack -> !stack.isEmpty()).toList());
        }

        static Plan of(@Nullable ResourceLocation recipe, List<Place> places) {
            return new Plan(places, List.of(), recipe, null);
        }

        /** The first item in a slot of the machine, the others on one pedestal each, in that order. */
        static Plan ring(@Nullable ResourceLocation recipe, BlockPos centre, int slot, List<BlockPos> pedestals, List<ItemStack> order) {
            List<Place> places = new ArrayList<>();
            places.add(new Place(centre, slot, order.getFirst()));

            for (var i = 1; i < order.size(); i++)
                places.add(new Place(pedestals.get(i - 1), 0, order.get(i)));

            return of(recipe, places);
        }

        static Plan no(Component why) {
            return new Plan(List.of(), List.of(), null, why);
        }
    }

    /** A line for the player, from the language file. */
    static Component text(String key, Object... with) {
        return Component.translatable("foxstweaks.ritual." + key, with);
    }

    // The refusals every machine has.
    Component NO_RECIPE = text("no_recipe"), OCCUPIED = text("occupied"), STRUCTURE = text("structure"), OTHER_RESULT = text("other_result"), POWER = text("power");

    static Component pedestals(int needed) {
        return text("pedestals", needed);
    }

    /** Instead of a slot: the item is put down as a block. */
    int BLOCK = -1;

    /** The items of a block of the structure, also the slots players and pipes may not touch. Null when it is no such block. */
    default @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
        return null;
    }

    /** What lies there. Null when the block is not, or no longer, one that belongs to the machine. */
    default @Nullable ItemStack get(ServerLevel level, BlockPos pos, int slot) {
        if (slot == BLOCK)
            return level.getBlockState(pos).isAir() ? ItemStack.EMPTY : new ItemStack(level.getBlockState(pos).getBlock());

        var block = level.getBlockEntity(pos);
        var items = block == null ? null : inventory(block);
        return items == null || slot >= items.getSlots() ? null : items.getStackInSlot(slot);
    }

    default void set(ServerLevel level, BlockPos pos, int slot, ItemStack stack) {
        if (slot == BLOCK)
            level.setBlockAndUpdate(pos, stack.getItem() instanceof BlockItem item ? Block.updateFromNeighbourShapes(item.getBlock().defaultBlockState(), level, pos)
                    : Blocks.AIR.defaultBlockState());
        else
            inventory(level.getBlockEntity(pos)).setStackInSlot(slot, stack);
    }

    /** Nothing lies in any slot of it. */
    static boolean free(IItemHandler items) {
        for (var i = 0; i < items.getSlots(); i++)
            if (!items.getStackInSlot(i).isEmpty())
                return false;

        return true;
    }

    /**
     * Where everything goes. All of {@code inputs} must be in the plan.
     *
     * @param inputs what the provider offers, as merged stacks
     * @param wanted the pattern's first output, with its count
     */
    Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted);

    /**
     * Sets it off or keeps it going, every few ticks until there is a result: a ritual may not be ready at once, and some forget what they
     * were doing in a restart. Returns what it is waiting for, for the player to see, or null when all is well.
     */
    @Nullable Component run(RitualJob job);

    /** Takes what was made out of the machine, or null while there is nothing yet. What is left in the places is collected anyway. */
    @Nullable List<ItemStack> result(RitualJob job);

    /** The machine has taken items out of their places and is still at it, so that empty places mean nothing. */
    default boolean working(RitualJob job) {
        return false;
    }

    /** Every tick, with or without a look at it: for what does not wait for the next one. The machine is there. */
    default void watch(RitualJob job) {
    }

    /** What its pedestals stand around, where that is not the machine the provider touches. Only the effects need it. */
    default BlockPos centre(RitualJob job) {
        return job.pos;
    }

    /**
     * Its own slots are all a craft needs. Then a pattern of several crafts at once, which is no ritual, has always worked there: AE2 fills the
     * slots and a pipe takes out what is made. Such a pattern is left to AE2.
     */
    default boolean batches() {
        return false;
    }

    /** An item that appears in the world while the job runs is the machine's, which throws out what it makes: it goes into {@code job.caught}. */
    default boolean catches(RitualJob job, ItemEntity item) {
        return false;
    }
}
