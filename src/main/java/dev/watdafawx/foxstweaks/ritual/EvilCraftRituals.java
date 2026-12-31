package dev.watdafawx.foxstweaks.ritual;

import java.util.List;

import org.cyclops.evilcraft.RegistryEntries;
import org.cyclops.evilcraft.blockentity.BlockEntityBloodInfuser;
import org.cyclops.evilcraft.blockentity.BlockEntityEnvironmentalAccumulator;
import org.cyclops.evilcraft.blockentity.BlockEntitySanguinaryEnvironmentalAccumulator;
import org.cyclops.evilcraft.core.recipe.type.RecipeEnvironmentalAccumulator;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** EvilCraft: the blood infuser, and the environmental accumulator, the natural one and the one built for blood. */
final class EvilCraftRituals {
    private EvilCraftRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, RegistryEntries.BLOCK_ENTITY_BLOOD_INFUSER.get(), new Infuser());
        Rituals.register(event, RegistryEntries.BLOCK_ENTITY_ENVIRONMENTAL_ACCUMULATOR.get(), new Accumulator());
        Rituals.register(event, RegistryEntries.BLOCK_ENTITY_SANGUINARY_ENVIRONMENTAL_ACCUMULATOR.get(), new Sanguinary());
    }

    /** Starts by itself as soon as it has the blood. Its first slot, for a container to fill it from, stays the player's. */
    private static final class Infuser implements Ritual {
        private static final int IN = BlockEntityBloodInfuser.SLOT_INFUSE, OUT = BlockEntityBloodInfuser.SLOT_INFUSE_RESULT;

        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BlockEntityBloodInfuser infuser ? new InvWrapper(infuser.getInventory()) : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var infuser = (BlockEntityBloodInfuser) level.getBlockEntity(pos);
            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(RegistryEntries.RECIPETYPE_BLOOD_INFUSER.get())) {
                var recipe = holder.value();

                if (singles.size() != 1 || !recipe.getOutputItemFirst().is(wanted.getItem()) || !recipe.getInputIngredient().map(in -> in.test(singles.getFirst())).orElse(false))
                    continue;

                if (!Match.makes(recipe.getOutputItemFirst(), wanted))
                    no = OTHER_RESULT;
                else if (recipe.getInputTier().orElse(0) > infuser.getTileWorkingMetadata().getTier(infuser.getInventory()))
                    no = Ritual.text("tier");
                else if (!infuser.getInventory().getItem(IN).isEmpty() || !infuser.getInventory().getItem(OUT).isEmpty())
                    return Plan.no(OCCUPIED);
                else
                    return Plan.of(holder.id(), List.of(new Place(pos, IN, singles.getFirst())));
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var infuser = job.machine(BlockEntityBloodInfuser.class);
            // The mod only finds a recipe that there is blood enough for.
            return !infuser.getInventory().getItem(IN).isEmpty() && infuser.getRecipe(infuser.getInventory().getItem(IN)).isEmpty() ? Ritual.text("blood") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.takeOut(this, job.pos, OUT);
        }
    }

    private static @Nullable RecipeHolder<RecipeEnvironmentalAccumulator> recipe(ServerLevel level, List<ItemStack> singles, ItemStack wanted, boolean[] other) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(RegistryEntries.RECIPETYPE_ENVIRONMENTAL_ACCUMULATOR.get())) {
            var recipe = holder.value();

            if (singles.size() != 1 || !recipe.getInputIngredient().test(singles.getFirst()))
                continue;

            if (Match.makes(recipe.assemble(new RecipeEnvironmentalAccumulator.InventoryDummy(singles.getFirst()), level.registryAccess()), wanted))
                return holder;

            other[0] |= recipe.getOutputItemFirst().is(wanted.getItem());
        }

        return null;
    }

    /** The recipe the machine would take in this weather: several want the same item and only differ in that. */
    private static boolean weather(RitualJob job, ItemStack stack) {
        for (var holder : job.level.getRecipeManager().getAllRecipesFor(RegistryEntries.RECIPETYPE_ENVIRONMENTAL_ACCUMULATOR.get())) {
            var weather = holder.value().getInputWeather();

            if (holder.value().getInputIngredient().test(stack) && (weather == null || weather.isActive(job.level)))
                return holder.id().equals(job.recipe);
        }

        return false;
    }

    /** Takes an item that lies on it, when the weather is right. The job holds the item until then. */
    private static final class Accumulator implements Ritual {
        private static final int IDLE = 0, RESTS = 2;

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var singles = Match.singles(inputs);
            var other = new boolean[1];
            var holder = recipe(level, singles, wanted, other);

            if (holder == null)
                return Plan.no(other[0] ? OTHER_RESULT : NO_RECIPE);

            return new Plan(List.of(), singles, holder.id(), null);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var block = job.machine(BlockEntityEnvironmentalAccumulator.class);

            if (job.held.isEmpty())
                return null;

            if (block.getState() != IDLE)
                return Ritual.text("rests");

            if (!weather(job, job.held.getFirst()))
                return Ritual.text("weather");

            if (job.throwIn(job.held.getFirst(), job.pos.getCenter()))
                job.held.clear();

            return null;
        }

        /** What it made appears far above it, in its corner. */
        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return job.held.isEmpty() && Math.abs(item.getX() - job.pos.getX()) < 0.01 && Math.abs(item.getZ() - job.pos.getZ()) < 0.01 && item.getY() > job.pos.getY()
                    && ItemStack.isSameItemSameComponents(item.getItem(), job.wanted);
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            var state = job.machine(BlockEntityEnvironmentalAccumulator.class).getState();
            var made = job.madeIfCaught();
            // It is through and what came out was something else, or is gone: that is no reason to wait for ever.
            return made == null && job.held.isEmpty() && (state == IDLE || state == RESTS) && job.calm > 2 ? List.of() : made;
        }
    }

    /** With slots, tanks of blood around it, and the weather as before. */
    private static final class Sanguinary implements Ritual {
        private static final int IN = BlockEntitySanguinaryEnvironmentalAccumulator.SLOT_ACCUMULATE, OUT = BlockEntitySanguinaryEnvironmentalAccumulator.SLOT_ACCUMULATE_RESULT;

        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BlockEntitySanguinaryEnvironmentalAccumulator machine ? new InvWrapper(machine.getInventory()) : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var singles = Match.singles(inputs);
            var other = new boolean[1];
            var holder = recipe(level, singles, wanted, other);

            if (holder == null)
                return Plan.no(other[0] ? OTHER_RESULT : NO_RECIPE);

            var block = (BlockEntitySanguinaryEnvironmentalAccumulator) level.getBlockEntity(pos);

            if (!block.getInvalidLocations().isEmpty())
                return Plan.no(STRUCTURE);

            var items = inventory(block);
            return items.getStackInSlot(IN).isEmpty() && items.getStackInSlot(OUT).isEmpty() ? Plan.of(holder.id(), List.of(new Place(pos, IN, singles.getFirst()))) : Plan.no(OCCUPIED);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var block = job.machine(BlockEntitySanguinaryEnvironmentalAccumulator.class);
            var stack = block.getInventory().getItem(IN);

            if (stack.isEmpty())
                return null;

            if (!block.getInvalidLocations().isEmpty())
                return STRUCTURE;

            if (!weather(job, stack))
                return Ritual.text("weather");

            // How much it needs depends on its upgrades, which only the mod knows.
            return job.olderThan(400) && block.getVirtualTank().drain(1, IFluidHandler.FluidAction.SIMULATE).isEmpty() ? Ritual.text("blood") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.takeOut(this, job.pos, OUT);
        }
    }
}
