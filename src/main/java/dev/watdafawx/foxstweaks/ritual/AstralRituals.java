package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import hellfirepvp.astralsorcery.common.recipe.altar.ActiveAltarRecipe;
import hellfirepvp.astralsorcery.common.recipe.altar.AltarCraftingInput;
import hellfirepvp.astralsorcery.common.recipe.altar.AltarRecipe;
import hellfirepvp.astralsorcery.common.lib.RecipeTypesAS;
import hellfirepvp.astralsorcery.common.lib.TileEntitiesAS;
import hellfirepvp.astralsorcery.common.tile.TileAltar;
import hellfirepvp.astralsorcery.common.tile.TileFocusRelay;
import hellfirepvp.astralsorcery.common.tile.TileInfuser;
import net.minecraft.Util;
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

/** Astral Sorcery: its altars, with the focus relays around the later ones, and the starlight infuser. */
final class AstralRituals {
    private AstralRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, TileEntitiesAS.ALTAR.type(), new Altar());
        Rituals.register(event, TileEntitiesAS.INFUSER.type(), new Infuser());
    }

    /** What the altars throw out appears right over them. */
    private static boolean over(RitualJob job, ItemEntity item) {
        return item.position().distanceToSqr(job.pos.above().getCenter()) < 0.5 && ItemStack.isSameItemSameComponents(item.getItem(), job.wanted);
    }

    private static final class Altar implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof TileAltar altar ? altar.getTileData().getAltarInventory() : block instanceof TileFocusRelay relay ? relay.getTileData().getInventory() : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (TileAltar) level.getBlockEntity(pos);
            var singles = Match.singles(inputs);
            var relays = TileAltar.getRelayGridOffsets();
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeTypesAS.ALTAR_CRAFTING_TYPE.get())) {
                var recipe = holder.value();

                if (recipe.getOutputs().stream().noneMatch(made -> made.is(wanted.getItem())))
                    continue;

                List<Predicate<ItemStack>> wants = new ArrayList<>();
                List<Place> where = new ArrayList<>();
                var grid = recipe.getGrid().getInputs();
                var outer = recipe.getGrid().getRelayInputs();

                for (var slot = 0; slot < grid.size(); slot++)
                    if (!grid.get(slot).isEmpty()) {
                        wants.add(grid.get(slot)::test);
                        where.add(new Place(pos, slot, ItemStack.EMPTY));
                    }

                for (var slot = 0; slot < outer.size(); slot++)
                    if (!outer.get(slot).isEmpty() && relays.containsKey(slot)) {
                        wants.add(outer.get(slot)::test);
                        where.add(new Place(pos.offset(relays.get(slot)), 0, ItemStack.EMPTY));
                    }

                // More items, thrown in once it is under way.
                for (var more : recipe.getRequiredAdditionalInputs())
                    for (var i = 0; i < more.count(); i++)
                        wants.add(more.ingredient());

                var order = Match.assign(singles, wants);

                if (order == null)
                    continue;

                if (!makes(level, altar, recipe, where, order, relays, wanted)) {
                    no = OTHER_RESULT;
                    continue;
                }

                if (!altar.getTileData().getAltarType().isThisLaterOrEqual(recipe.getRequiredType()))
                    return Plan.no(Ritual.text("tier"));

                if (!altar.hasStructure())
                    return Plan.no(STRUCTURE);

                if (altar.getTileData().getActiveRecipe().isPresent() || !Ritual.free(altar.getTileData().getAltarInventory()))
                    return Plan.no(OCCUPIED);

                for (var offset : relays.values())
                    if (level.getBlockEntity(pos.offset(offset)) instanceof TileFocusRelay relay && !Ritual.free(relay.getTileData().getInventory()))
                        return Plan.no(OCCUPIED);

                List<Place> places = new ArrayList<>();

                for (var i = 0; i < where.size(); i++) {
                    var at = where.get(i);

                    if (!at.pos().equals(pos) && !(level.getBlockEntity(at.pos()) instanceof TileFocusRelay))
                        return Plan.no(Ritual.text("relays", recipe.getGrid().getRelayInputs().stream().filter(in -> !in.isEmpty()).count()));

                    places.add(new Place(at.pos(), at.slot(), order.get(i)));
                }

                return new Plan(places, held(recipe, order.subList(where.size(), order.size())), holder.id(), null);
            }

            return Plan.no(no);
        }

        /** One stack for each of the recipe's further items, as it wants them thrown in. */
        private static List<ItemStack> held(AltarRecipe recipe, List<ItemStack> singles) {
            List<ItemStack> held = new ArrayList<>();
            var next = 0;

            for (var more : recipe.getRequiredAdditionalInputs()) {
                held.add(singles.get(next).copyWithCount(more.count()));
                next += more.count();
            }

            return held;
        }

        private static boolean makes(ServerLevel level, TileAltar altar, AltarRecipe recipe, List<Place> where, List<ItemStack> order, Map<Integer, BlockPos> relays, ItemStack wanted) {
            var grid = NonNullList.withSize(9, ItemStack.EMPTY);
            var outer = NonNullList.withSize(25, ItemStack.EMPTY);

            for (var i = 0; i < where.size(); i++) {
                var at = where.get(i);

                if (at.pos().equals(altar.getBlockPos()))
                    grid.set(at.slot(), order.get(i));
                else
                    for (var relay : relays.entrySet())
                        if (altar.getBlockPos().offset(relay.getValue()).equals(at.pos()))
                            outer.set(relay.getKey(), order.get(i));
            }

            // Items of one tag may differ, but one stack of a further item is one kind.
            var next = where.size();

            for (var more : recipe.getRequiredAdditionalInputs()) {
                var first = order.get(next);

                if (order.subList(next, next + more.count()).stream().anyMatch(stack -> !ItemStack.isSameItemSameComponents(stack, first)))
                    return false;

                next += more.count();
            }

            return recipe.getOutputs(AltarCraftingInput.createDisplay(recipe.getFocusConstellation().orElse(null), grid, outer), level.registryAccess()).stream()
                    .anyMatch(made -> Match.makes(made, wanted));
        }

        @Override
        @SuppressWarnings("unchecked")
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(TileAltar.class);
            var active = altar.getTileData().getActiveRecipe().orElse(null);

            if (active == null) {
                // Everything is used up: it is done.
                if (job.places.stream().allMatch(place -> !(get(job.level, place.pos(), place.slot()) instanceof ItemStack there) || there.isEmpty()))
                    return null;

                if (!(job.level.getRecipeManager().byKey(job.recipe).orElse(null) instanceof RecipeHolder<?> found) || !(found.value() instanceof AltarRecipe recipe))
                    return NO_RECIPE;

                if (!altar.hasStructure())
                    return STRUCTURE;

                if (!recipe.matches(altar.createInput(job.level, Util.NIL_UUID), job.level))
                    return recipe.getFocusConstellation().isPresent() && !recipe.getFocusConstellation().equals(altar.getTileData().getFocusedConstellation()) ? Ritual.text("focus")
                            : recipe.isOnlyNight() ? Ritual.text("night") : null;

                altar.startCrafting((RecipeHolder<AltarRecipe>) found, Util.NIL_UUID);
                return null;
            }

            job.held.removeIf(stack -> job.throwIn(stack, job.pos.above().getCenter()));

            return active.getCraftingState() == ActiveAltarRecipe.State.WAITING_STARLIGHT_LEVELS ? Ritual.text("starlight")
                    : active.getCraftingState() == ActiveAltarRecipe.State.WAITING_ADDITIONAL_INPUTS && job.held.isEmpty() && job.olderThan(200) ? Ritual.text("fluid") : null;
        }

        @Override
        public boolean working(RitualJob job) {
            return job.machine(TileAltar.class).getTileData().getActiveRecipe().isPresent();
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return over(job, item);
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /** One item over twelve blocks of a fluid, some of which it drinks. */
    private static final class Infuser implements Ritual {
        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof TileInfuser infuser ? infuser.getTileData().getInventory() : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var infuser = (TileInfuser) level.getBlockEntity(pos);
            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeTypesAS.INFUSION_TYPE.get())) {
                var recipe = holder.value();

                if (singles.size() != 1 || !recipe.getOutput().is(wanted.getItem()) || !recipe.getItemInput().test(singles.getFirst()))
                    continue;

                if (!Match.makes(recipe.getOutput(), wanted))
                    no = OTHER_RESULT;
                else if (!infuser.hasStructure())
                    return Plan.no(STRUCTURE);
                else if (infuser.getTileData().getActiveRecipe().isPresent() || !Ritual.free(infuser.getTileData().getInventory()))
                    return Plan.no(OCCUPIED);
                else
                    return Plan.of(holder.id(), List.of(new Place(pos, 0, singles.getFirst())));
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var infuser = job.machine(TileInfuser.class);

            if (infuser.getTileData().getActiveRecipe().isPresent() || Ritual.free(infuser.getTileData().getInventory()))
                return null;

            if (!infuser.hasStructure())
                return STRUCTURE;

            var found = infuser.findMatchingRecipe(job.level).filter(holder -> holder.id().equals(job.recipe));
            found.ifPresent(holder -> infuser.startCrafting(job.level, holder));
            return found.isEmpty() ? Ritual.text("fluid") : null;
        }

        @Override
        public boolean working(RitualJob job) {
            return job.machine(TileInfuser.class).getTileData().getActiveRecipe().isPresent();
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return over(job, item);
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }
}
