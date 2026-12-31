package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.sammy.malum.common.block.curiosities.runic_workbench.RunicWorkbenchBlockEntity;
import com.sammy.malum.common.block.curiosities.spirit_altar.AltarCraftingHelper;
import com.sammy.malum.common.block.curiosities.spirit_altar.SpiritAltarBlockEntity;
import com.sammy.malum.common.block.curiosities.spirit_crucible.SpiritCrucibleCoreBlockEntity;
import com.sammy.malum.common.block.curiosities.weeping_well.VoidConduitBlockEntity;
import com.sammy.malum.common.block.storage.MalumItemHolderBlockEntity;
import com.sammy.malum.common.block.storage.pedestal.ItemPedestalBlockEntity;
import com.sammy.malum.common.block.storage.stand.ItemStandBlockEntity;
import com.sammy.malum.common.recipe.RuneworkingRecipe;
import com.sammy.malum.common.recipe.RuneworkingRecipe.RunicWorkbenchRecipeInput;
import com.sammy.malum.common.recipe.SpiritFocusingRecipe;
import com.sammy.malum.common.recipe.SpiritInfusionRecipe;
import com.sammy.malum.core.systems.recipe.SpiritBasedRecipeInput;
import com.sammy.malum.core.systems.recipe.SpiritIngredient;
import com.sammy.malum.registry.common.block.MalumBlockEntities;
import com.sammy.malum.registry.common.recipe.MalumRecipeTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import team.lodestar.lodestone.helpers.block.BlockEntityHelper;
import team.lodestar.lodestone.systems.recipe.LodestoneRecipeType;

/**
 * Malum: the spirit altar with its item stands and pedestals, the spirit crucible, the runic workbench and the weeping well. All of them
 * throw their result into the world. The altar and the crucible go on by themselves while there is enough, so a pattern may be several crafts.
 */
final class MalumRituals {
    private MalumRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, MalumBlockEntities.SPIRIT_ALTAR.get(), new Altar());
        Rituals.register(event, MalumBlockEntities.SPIRIT_CRUCIBLE.get(), new Crucible());
        Rituals.register(event, MalumBlockEntities.RUNIC_WORKBENCH.get(), new Workbench());
        Rituals.register(event, MalumBlockEntities.VOID_CONDUIT.get(), new Well());
    }

    /** A machine puts what it throws out in exactly that spot. */
    private static boolean from(ItemEntity item, Vec3 spot) {
        return item.position().distanceToSqr(spot) < 1E-4;
    }

    private static int times(ItemStack wanted, ItemStack one) {
        return Math.ceilDiv(wanted.getCount(), one.getCount());
    }

    /** The inputs of one of so many crafts, or null when they do not divide. */
    private static @Nullable List<ItemStack> part(List<ItemStack> inputs, int times) {
        return inputs.stream().allMatch(stack -> stack.getCount() % times == 0) ? inputs.stream().map(stack -> stack.copyWithCount(stack.getCount() / times)).toList() : null;
    }

    private static Match.Want want(SizedIngredient ingredient) {
        return new Match.Want(ingredient.ingredient(), ingredient.count());
    }

    private static Match.Want want(SpiritIngredient spirit) {
        return new Match.Want(stack -> stack.is(spirit.asItemStack().getItem()), spirit.count());
    }

    private static ItemStackHandler laid(List<ItemStack> stacks) {
        return new ItemStackHandler(NonNullList.of(ItemStack.EMPTY, stacks.stream().map(ItemStack::copy).toArray(ItemStack[]::new)));
    }

    private static boolean fits(ItemStack stack) {
        return stack.getCount() <= Math.min(64, stack.getMaxStackSize());
    }

    /** What lies on stands is taken one after another and kept inside until the end, when the main item and the spirits go too. */
    private static final class Altar implements Ritual {
        /** How far it looks for items, as the mod has it. */
        private static final int WIDE = SpiritAltarBlockEntity.HORIZONTAL_RANGE, HIGH = SpiritAltarBlockEntity.VERTICAL_RANGE;
        /** Looks without a recipe before what it has inside is taken out. After a restart it takes four to find its recipe again. */
        private static final int IDLE = 8;

        /** The main item, then the spirits. */
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof SpiritAltarBlockEntity altar ? (IItemHandlerModifiable) altar.getInventory(null)
                    : block instanceof MalumItemHolderBlockEntity holder ? holder.getSuppliedInventory() : null;
        }

        private static boolean reaches(BlockPos altar, BlockPos at) {
            return Math.abs(altar.getX() - at.getX()) <= WIDE && Math.abs(altar.getY() - at.getY()) <= HIGH && Math.abs(altar.getZ() - at.getZ()) <= WIDE;
        }

        /** Empty ones, nearest first, but none that another altar at work would take our items from. */
        private static List<BlockPos> stands(ServerLevel level, BlockPos pos) {
            var others = BlockEntityHelper.getBlockEntities(SpiritAltarBlockEntity.class, level, pos, 2 * WIDE, 2 * HIGH, 2 * WIDE, altar -> !altar.getBlockPos().equals(pos) && !Ritual.free(altar.inventory));
            return AltarCraftingHelper.capturePedestals(level, pos).stream().filter(point -> point instanceof ItemStandBlockEntity || point instanceof ItemPedestalBlockEntity)
                    .filter(point -> Ritual.free(point.getSuppliedInventory())).map(point -> point.getAccessPointBlockPos())
                    .filter(at -> !RitualJobs.used(level, at) && others.stream().noneMatch(altar -> reaches(altar.getBlockPos(), at))).toList().reversed();
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (SpiritAltarBlockEntity) level.getBlockEntity(pos);

            if (!Ritual.free(inventory(altar)) || !Ritual.free(altar.extrasInventory))
                return Plan.no(OCCUPIED);

            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.SPIRIT_INFUSION.get())) {
                var recipe = holder.value();

                if (!recipe.result.is(wanted.getItem()))
                    continue;

                var times = times(wanted, recipe.result);
                var part = part(inputs, times);
                var order = part == null ? null : Match.stacks(part, Stream.of(Stream.of(want(recipe.input)), recipe.spirits.stream().map(MalumRituals::want), recipe.extraInputs.stream().map(MalumRituals::want)).flatMap(all -> all).toList());

                if (order == null)
                    continue;

                var made = recipe.getOutput(level, order.getFirst().copy());

                if (!Match.makes(made.copyWithCount(made.getCount() * times), wanted)) {
                    no = OTHER_RESULT;
                    continue;
                }

                var plan = place(level, pos, recipe, order, times);

                if (plan.no() == null)
                    return new Plan(plan.places(), List.of(), holder.id(), null);

                no = plan.no();
            }

            return Plan.no(no);
        }

        private static Plan place(ServerLevel level, BlockPos pos, SpiritInfusionRecipe recipe, List<ItemStack> order, int times) {
            var inside = order.subList(0, 1 + recipe.spirits.size()).stream().map(stack -> stack.copyWithCount(stack.getCount() * times)).toList();

            if (!inside.stream().allMatch(MalumRituals::fits))
                return Plan.no(Ritual.text("too_many"));

            List<ItemStack> outside = new ArrayList<>();

            for (var stack : order.subList(inside.size(), order.size())) {
                // It takes what one craft needs from one stand.
                var most = Math.min(64, stack.getMaxStackSize()) / stack.getCount();

                if (most == 0)
                    return Plan.no(NO_RECIPE);

                for (var left = times; left > 0; left -= most)
                    outside.add(stack.copyWithCount(stack.getCount() * Math.min(left, most)));
            }

            // Whatever lies in reach counts, also in a crucible or in the stands of another altar.
            var lying = AltarCraftingHelper.capturePedestals(level, pos).stream().map(point -> point.getSuppliedInventory().getStackInSlot(0)).filter(stack -> !stack.isEmpty()).toList();

            if (recipe.extraInputs.stream().anyMatch(extra -> lying.stream().anyMatch(extra.ingredient())))
                return Plan.no(OCCUPIED);

            if (rival(level, recipe, inside, outside))
                return Plan.no(OTHER_RESULT);

            if (rival(level, recipe, inside, Stream.concat(outside.stream(), lying.stream()).toList()))
                return Plan.no(OCCUPIED);

            var stands = outside.isEmpty() ? List.<BlockPos>of() : stands(level, pos);

            if (stands.size() < outside.size())
                return Plan.no(Ritual.text("stands", outside.size()));

            // The main item last: only then does the altar look for a recipe.
            List<Place> places = new ArrayList<>();

            for (var i = 0; i < outside.size(); i++)
                places.add(new Place(stands.get(i), 0, outside.get(i)));

            for (var i = inside.size() - 1; i >= 0; i--)
                places.add(new Place(pos, i, inside.get(i)));

            return Plan.of(null, places);
        }

        /** The altar goes for the recipe that uses the most of what it finds. */
        private static boolean rival(ServerLevel level, SpiritInfusionRecipe recipe, List<ItemStack> inside, List<ItemStack> outside) {
            var input = new SpiritBasedRecipeInput(inside.getFirst(), inside.subList(1, inside.size()));
            var spirits = laid(inside.subList(1, inside.size()));
            var around = laid(outside);
            var none = new ItemStackHandler(1);
            var ours = AltarCraftingHelper.rankRecipe(recipe, inside.getFirst(), spirits, around, none);

            if (ours == null)
                return true;

            for (var other : LodestoneRecipeType.getRecipes(level, MalumRecipeTypes.SPIRIT_INFUSION.get())) {
                if (other == recipe || !other.matches(input, level) || ItemStack.matches(other.result, recipe.result) && other.extraInputs.equals(recipe.extraInputs))
                    continue;

                var rank = AltarCraftingHelper.rankRecipe(other, inside.getFirst(), spirits, around, none);

                if (rank != null && rank.compareTo(ours) >= 0)
                    return true;
            }

            return false;
        }

        /** It throws them out when it loses its recipe, but not when it lost that in a restart: then they would lie in it for ever. */
        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(SpiritAltarBlockEntity.class);

            if (altar.recipe != null)
                return null;

            if (job.polls >= IDLE)
                for (var i = 0; i < altar.extrasInventory.getSlots(); i++)
                    if (!altar.extrasInventory.getStackInSlot(i).isEmpty()) {
                        job.held.add(altar.extrasInventory.getStackInSlot(i).copy());
                        altar.extrasInventory.setStackInSlot(i, ItemStack.EMPTY);
                    }

            return OCCUPIED;
        }

        @Override
        public boolean working(RitualJob job) {
            var altar = job.machine(SpiritAltarBlockEntity.class);
            return altar.recipe != null || !Ritual.free(altar.extrasInventory);
        }

        /** What it makes, and in the middle of the block what it gives back. */
        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return from(item, job.machine(SpiritAltarBlockEntity.class).getItemPos()) || from(item, job.pos.getCenter());
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /** The impetus wears down and stays in it, so that is no part of the pattern. What augments add to the result comes back as well. */
    private static final class Crucible implements Ritual {
        /** The impetus, then the spirits. */
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof SpiritCrucibleCoreBlockEntity crucible ? (IItemHandlerModifiable) crucible.getInventory(null) : null;
        }

        private static Component impetus(SpiritFocusingRecipe recipe) {
            var all = recipe.input.getItems();
            return all.length == 0 ? NO_RECIPE : Ritual.text("impetus", all[0].getHoverName());
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var crucible = (SpiritCrucibleCoreBlockEntity) level.getBlockEntity(pos);
            var impetus = crucible.inventory.getStackInSlot(0);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.SPIRIT_FOCUSING.get())) {
                var recipe = holder.value();

                if (!recipe.output.is(wanted.getItem()))
                    continue;

                var times = times(wanted, recipe.output);
                var part = part(inputs, times);
                var order = part == null || recipe.spirits.size() > crucible.spiritInventory.getSlots() ? null : Match.stacks(part, recipe.spirits.stream().map(MalumRituals::want).toList());

                if (order == null)
                    continue;

                var spirits = order.stream().map(stack -> stack.copyWithCount(stack.getCount() * times)).toList();

                if (!Match.makes(recipe.output.copyWithCount(recipe.output.getCount() * times), wanted))
                    no = OTHER_RESULT;
                else if (!Ritual.free(crucible.spiritInventory))
                    return Plan.no(OCCUPIED);
                else if (!recipe.input.test(impetus))
                    no = impetus(recipe);
                else if (LodestoneRecipeType.getRecipe(level, MalumRecipeTypes.SPIRIT_FOCUSING.get(), new SpiritBasedRecipeInput(impetus, spirits)) != recipe)
                    no = OTHER_RESULT;
                else if (!spirits.stream().allMatch(MalumRituals::fits))
                    no = Ritual.text("too_many");
                else {
                    List<Place> places = new ArrayList<>();

                    for (var i = 0; i < spirits.size(); i++)
                        places.add(new Place(pos, 1 + i, spirits.get(i)));

                    return Plan.of(holder.id(), places);
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var crucible = job.machine(SpiritCrucibleCoreBlockEntity.class);

            // After a restart it stands still until something in it changes.
            if (crucible.recipe == null)
                crucible.updateRecipe();

            if (crucible.recipe != null || job.recipe == null)
                return null;

            return job.level.getRecipeManager().byKey(job.recipe).map(holder -> holder.value() instanceof SpiritFocusingRecipe recipe ? impetus(recipe) : NO_RECIPE).orElse(NO_RECIPE);
        }

        @Override
        public boolean working(RitualJob job) {
            return job.machine(SpiritCrucibleCoreBlockEntity.class).recipe != null;
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return item.getItem().is(job.wanted.getItem()) && from(item, job.machine(SpiritCrucibleCoreBlockEntity.class).getItemPos());
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /**
     * What it works on lies nowhere, is gone when it is broken, and a restart in that second makes the mod lose the block's data. So the job
     * holds the real items until the result is there, and the workbench only gets copies.
     */
    private static final class Workbench implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof RunicWorkbenchBlockEntity bench ? bench.inventory : null;
        }

        private static boolean busy(ServerLevel level, RunicWorkbenchBlockEntity bench) {
            return bench.saveWithoutMetadata(level.registryAccess()).contains("primaryInput");
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var bench = (RunicWorkbenchBlockEntity) level.getBlockEntity(pos);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.RUNEWORKING.get())) {
                RuneworkingRecipe recipe = holder.value();
                var order = recipe.output.is(wanted.getItem()) ? Match.stacks(inputs, List.of(want(recipe.input), want(recipe.secondaryInput))) : null;

                if (order == null)
                    continue;

                if (!Match.makes(recipe.output, wanted)
                        || LodestoneRecipeType.getRecipe(level, MalumRecipeTypes.RUNEWORKING.get(), new RunicWorkbenchRecipeInput(order.getFirst(), order.getLast())) != recipe)
                    no = OTHER_RESULT;
                else if (!Ritual.free(bench.inventory) || busy(level, bench))
                    return Plan.no(OCCUPIED);
                else
                    return new Plan(List.of(), order, holder.id(), null);
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var bench = job.machine(RunicWorkbenchBlockEntity.class);

            if (job.held.size() == 2 && !busy(job.level, bench))
                bench.tryCraft(job.level, job.held.getFirst().copy(), job.held.getLast().copy(), false);

            return null;
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            if (job.held.isEmpty() || !item.getItem().is(job.wanted.getItem()) || !from(item, job.machine(RunicWorkbenchBlockEntity.class).getItemPos()))
                return false;

            job.held.clear();
            return true;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /**
     * The well gives back one for one what is thrown in, changed. The mod forgets what is in it in a restart, so the job holds the real item here
     * too, and the well gets that very stack, by which ours is told from what players throw in.
     */
    private static final class Well implements Ritual {
        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            if (inputs.size() != 1)
                return Plan.no(NO_RECIPE);

            var recipe = LodestoneRecipeType.getRecipe(level, MalumRecipeTypes.VOID_FAVOR.get(), new SingleRecipeInput(inputs.getFirst()));

            if (recipe == null)
                return Plan.no(NO_RECIPE);

            // It pays no heed to the number in the recipe.
            if (!Match.makes(recipe.result.copyWithCount(inputs.getFirst().getCount()), wanted))
                return Plan.no(OTHER_RESULT);

            return fits(inputs.getFirst()) ? new Plan(List.of(), inputs, null, null) : Plan.no(Ritual.text("too_many"));
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var well = job.machine(VoidConduitBlockEntity.class);

            if (job.held.isEmpty() || well.eatenItems.stream().anyMatch(stack -> stack == job.held.getFirst()))
                return null;

            // Should the mod remember it one day, that is the same item once more.
            for (var i = 0; job.begun && i < well.eatenItems.size(); i++)
                if (ItemStack.matches(well.eatenItems.get(i), job.held.getFirst())) {
                    well.eatenItems.remove(i);
                    break;
                }

            well.eatenItems.add(job.held.getFirst());
            job.begun = true;
            return null;
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            var well = job.machine(VoidConduitBlockEntity.class);

            if (job.held.isEmpty() || well.eatenItems.isEmpty() || well.eatenItems.getLast() != job.held.getFirst() || !from(item, job.pos.getCenter()))
                return false;

            job.held.clear();
            return true;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }
}
