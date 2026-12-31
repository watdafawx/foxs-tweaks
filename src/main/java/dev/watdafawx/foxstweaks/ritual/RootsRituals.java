package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import elucent.rootsclassic.block.altar.AltarBlockEntity;
import elucent.rootsclassic.block.brazier.BrazierBlockEntity;
import elucent.rootsclassic.block.mortar.MortarBlockEntity;
import elucent.rootsclassic.recipe.ComponentRecipe;
import elucent.rootsclassic.recipe.RitualRecipe;
import elucent.rootsclassic.registry.RootsRecipes;
import elucent.rootsclassic.registry.RootsRegistry;
import elucent.rootsclassic.ritual.RitualPillars;
import elucent.rootsclassic.ritual.RitualRegistry;
import elucent.rootsclassic.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Roots Classic: the altar with its standing stones and incense braziers, and the mortar. */
final class RootsRituals {
    private RootsRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, RootsRegistry.ALTAR_TILE.get(), new Altar());
        Rituals.register(event, RootsRegistry.MORTAR_TILE.get(), new Mortar());
    }

    private static final class Altar implements Ritual {
        /** As long as a player's ritual takes. */
        private static final int DURATION = 200;

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof AltarBlockEntity altar ? altar.inventory : block instanceof BrazierBlockEntity brazier ? brazier.inventory : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (AltarBlockEntity) level.getBlockEntity(pos);
            var braziers = RitualPillars.getRecipeBraziers(level, pos);

            if (!Ritual.free(altar.inventory) || altar.getProgress() > 0 || !braziers.stream().allMatch(brazier -> Ritual.free(brazier.inventory)))
                return Plan.no(OCCUPIED);

            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(RootsRecipes.RITUAL_RECIPE_TYPE.get())) {
                var recipe = holder.value();
                var made = recipe.getResultItem(level.registryAccess());

                if (!made.is(wanted.getItem()))
                    continue;

                List<Predicate<ItemStack>> wants = new ArrayList<>(recipe.getIngredients());
                wants.addAll(recipe.getIncenses());
                var order = Match.assign(singles, wants);
                var materials = recipe.getIngredients().size();

                if (order == null || materials > altar.inventory.getSlots())
                    continue;

                if (!Match.makes(made, wanted))
                    no = OTHER_RESULT;
                else if (!RitualPillars.verifyPositionBlocks(recipe, level, pos))
                    no = STRUCTURE;
                else if (order.size() - materials > braziers.size())
                    no = Ritual.text("braziers", order.size() - materials);
                else {
                    List<Place> places = new ArrayList<>();

                    for (var i = 0; i < order.size(); i++)
                        places.add(i < materials ? new Place(pos, i, order.get(i)) : new Place(braziers.get(i - materials).getBlockPos(), 0, order.get(i)));

                    return Plan.of(holder.id(), places);
                }
            }

            return Plan.no(no);
        }

        /** As a player does it with an empty hand. The altar forgets the recipe in a restart, but not how far it was. */
        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(AltarBlockEntity.class);
            var holder = altar.getCurrentRitual() == null ? RitualRegistry.recipeByName(job.level.getRecipeManager(), job.recipe).orElse(null) : null;

            if (holder == null)
                return null;

            if (altar.getProgress() == 0) {
                if (!RitualPillars.verifyPositionBlocks(holder.value(), job.level, job.pos) || !holder.value().incenseMatches(job.level, job.pos)
                        || job.places.stream().anyMatch(place -> place.pos().equals(job.pos) && altar.inventory.getStackInSlot(place.slot()).isEmpty()))
                    return STRUCTURE;

                var braziers = RitualPillars.getRecipeBraziers(job.level, job.pos);
                braziers.forEach(brazier -> brazier.setBurning(true));
                altar.setIncenses(RitualRegistry.getIncenses(job.level, job.pos));
                altar.setProgress(DURATION);
                braziers.forEach(brazier -> brazier.setHeldItem(ItemStack.EMPTY));
            }

            altar.setCurrentRitual(holder);
            altar.setChanged();
            job.level.sendBlockUpdated(job.pos, altar.getBlockState(), altar.getBlockState(), 3);
            return null;
        }

        @Override
        public boolean working(RitualJob job) {
            return job.machine(AltarBlockEntity.class).getProgress() > 0;
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return item.getItem().is(job.wanted.getItem()) && item.position().distanceToSqr(job.pos.getBottomCenter().add(0, 1.5, 0)) < 0.25;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /** One push of the pestle is all it takes, which is done for the player. */
    private static final class Mortar implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof MortarBlockEntity mortar ? mortar.inventory : null;
        }

        private static @Nullable RecipeHolder<ComponentRecipe> recipe(ServerLevel level, ItemStackHandler items) {
            var input = InventoryUtil.createWrappedInventory(items);
            var holder = level.getRecipeManager().getRecipeFor(RootsRecipes.COMPONENT_RECIPE_TYPE.get(), input, level).orElse(null);
            return holder == null || holder.value().needsMixin() && ComponentRecipe.getModifierCapacity(input) < 0
                    || ComponentRecipe.getModifierCount(input) > Math.max(0, ComponentRecipe.getModifierCapacity(input)) && holder.value().needsMixin() ? null : holder;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var mortar = inventory(level.getBlockEntity(pos));
            var singles = Match.singles(inputs);

            if (!Ritual.free(mortar))
                return Plan.no(OCCUPIED);

            if (singles.size() > mortar.getSlots())
                return Plan.no(NO_RECIPE);

            var laid = NonNullList.withSize(mortar.getSlots(), ItemStack.EMPTY);
            List<Place> places = new ArrayList<>();

            for (var stack : singles) {
                laid.set(places.size(), stack);
                places.add(new Place(pos, places.size(), stack));
            }

            var items = new ItemStackHandler(laid);
            var holder = recipe(level, items);

            if (holder == null)
                return Plan.no(NO_RECIPE);

            var made = holder.value().assemble(InventoryUtil.createWrappedInventory(items), level.registryAccess());
            return Match.makes(made, wanted) ? Plan.of(holder.id(), places) : Plan.no(OTHER_RESULT);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var items = job.machine(MortarBlockEntity.class).inventory;
            var holder = recipe(job.level, items);

            if (holder != null) {
                job.caught.add(holder.value().assemble(InventoryUtil.createWrappedInventory(items), job.level.registryAccess()));
                job.places.forEach(place -> set(job.level, place.pos(), place.slot(), ItemStack.EMPTY));
            }

            return null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }
}
