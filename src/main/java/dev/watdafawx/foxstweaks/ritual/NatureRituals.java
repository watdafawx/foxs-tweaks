package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import de.ellpeck.naturesaura.Helper;
import de.ellpeck.naturesaura.blocks.ModBlocks;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityNatureAltar;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityOfferingTable;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityWoodStand;
import de.ellpeck.naturesaura.blocks.tiles.ModBlockEntities;
import de.ellpeck.naturesaura.recipes.AltarRecipe;
import de.ellpeck.naturesaura.recipes.ModRecipes;
import de.ellpeck.naturesaura.recipes.TreeRitualRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Nature's Aura: the natural altar, the offering table and the ritual of the forest. */
final class NatureRituals {
    private NatureRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, ModBlockEntities.NATURE_ALTAR, new Altar());
        Rituals.register(event, ModBlockEntities.OFFERING_TABLE, new Offering());
        Rituals.register(event, ModBlockEntities.WOOD_STAND, new Forest());
    }

    /** One item becomes another, for aura. A catalyst is a block on one of the altar's four corners, which stays. */
    private static final class Altar implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BlockEntityNatureAltar altar ? altar.items : null;
        }

        @Override
        public boolean batches() {
            return true;
        }

        private static boolean catalyst(ServerLevel level, BlockPos pos, Predicate<ItemStack> wanted) {
            for (var x = -2; x <= 2; x += 4)
                for (var z = -2; z <= 2; z += 4)
                    if (wanted.test(new ItemStack(level.getBlockState(pos.offset(x, 1, z)).getBlock())))
                        return true;

            return false;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(ModRecipes.ALTAR_TYPE)) {
                var recipe = holder.value();

                if (singles.size() != 1 || !recipe.output.is(wanted.getItem()) || !recipe.input.test(singles.getFirst()))
                    continue;

                if (!Match.makes(recipe.output, wanted))
                    no = OTHER_RESULT;
                else if (!recipe.catalyst.isEmpty() && !catalyst(level, pos, recipe.catalyst))
                    no = Ritual.text("catalyst", recipe.catalyst.getItems().length == 0 ? "?" : recipe.catalyst.getItems()[0].getHoverName());
                else if (!Multiblocks.ALTAR.isComplete(level, pos))
                    return Plan.no(STRUCTURE);
                else if (!Ritual.free(inventory(level.getBlockEntity(pos))))
                    return Plan.no(OCCUPIED);
                else
                    return Plan.of(holder.id(), List.of(new Place(pos, 0, singles.getFirst())));
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(BlockEntityNatureAltar.class);
            var holder = job.level.getRecipeManager().byKey(job.recipe).orElse(null);

            if (!Multiblocks.ALTAR.isComplete(job.level, job.pos))
                return STRUCTURE;

            return holder != null && holder.value() instanceof AltarRecipe recipe && altar.container.getStoredAura() < Mth.ceil((double) recipe.aura / recipe.time) ? Ritual.text("aura") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfReplaced(this);
        }
    }

    /**
     * Up to sixteen items lie on the table, one more is thrown onto them, and what they become falls from the sky. The job keeps that last
     * one back, throws it in itself and catches the rest at the top of the world.
     */
    private static final class Offering implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BlockEntityOfferingTable table ? table.items : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var table = inventory(level.getBlockEntity(pos));

            if (!Ritual.free(table))
                return Plan.no(OCCUPIED);

            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(ModRecipes.OFFERING_TYPE)) {
                var recipe = holder.value();

                if (!recipe.output.is(wanted.getItem()))
                    continue;

                for (var start : inputs) {
                    List<ItemStack> rest = new ArrayList<>();
                    inputs.forEach(stack -> rest.add(stack == start ? stack.copyWithCount(stack.getCount() - 1) : stack));
                    rest.removeIf(ItemStack::isEmpty);

                    if (!recipe.startItem.test(start) || rest.size() != 1 || !recipe.input.test(rest.getFirst()))
                        continue;

                    var offered = rest.getFirst();
                    var each = Helper.getIngredientAmount(recipe.input);

                    if (offered.getCount() % each != 0 || offered.getCount() > table.getSlotLimit(0))
                        continue;

                    if (!Match.makes(recipe.output.copyWithCount(recipe.output.getCount() * offered.getCount() / each), wanted))
                        no = OTHER_RESULT;
                    else if (!Multiblocks.OFFERING_TABLE.isComplete(level, pos))
                        return Plan.no(STRUCTURE);
                    else
                        return new Plan(List.of(new Place(pos, 0, offered)), List.of(start.copyWithCount(1)), holder.id(), null);
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            if (job.held.isEmpty())
                return null;

            if (!Multiblocks.OFFERING_TABLE.isComplete(job.level, job.pos))
                return STRUCTURE;

            // The table only looks for a thrown item in these ticks. It is asked at once, so that the item never lies about.
            if (job.level.getGameTime() % 20 != 0)
                return null;

            var at = job.pos.getCenter();
            var thrown = new ItemEntity(job.level, at.x, at.y + 0.5, at.z, job.held.getFirst().copy());
            thrown.setNoPickUpDelay();
            job.level.addFreshEntity(thrown);
            job.machine(BlockEntityOfferingTable.class).tick();

            if (thrown.isAlive())
                thrown.discard();
            else
                job.held.clear();

            return null;
        }

        @Override
        public boolean working(RitualJob job) {
            return job.held.isEmpty();
        }

        /** Also the black dye that wither roses give on top. */
        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return item.getY() > job.level.getMaxBuildHeight() - 1 && Math.abs(item.getX() - job.pos.getX() - 0.5) < 0.6 && Math.abs(item.getZ() - job.pos.getZ() - 0.5) < 0.6;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /**
     * Items on wooden stands around a sapling in a ring of gold powder: when it has grown, items, powder and tree become the result. A
     * provider goes to any of the stands. The pattern brings the sapling, and the powder too, since every ritual uses it up.
     */
    private static final class Forest implements Ritual {
        private static List<BlockPos> cells(BlockPos centre, char what) {
            List<BlockPos> all = new ArrayList<>();
            Multiblocks.TREE_RITUAL.forEach(centre, what, (pos, matcher) -> all.add(pos.immutable()));
            return all;
        }

        /** Where the sapling may be, seen from a stand. */
        private static List<BlockPos> centres(BlockPos stand) {
            return cells(stand, 'W').stream().filter(at -> !at.equals(stand)).toList();
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BlockEntityWoodStand stand ? stand.items : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(ModRecipes.TREE_RITUAL_TYPE)) {
                var recipe = holder.value();

                if (!recipe.output.is(wanted.getItem()))
                    continue;

                List<Predicate<ItemStack>> wants = new ArrayList<>();
                wants.add(recipe.saplingType);
                wants.addAll(recipe.ingredients);
                var powder = singles.size() - wants.size();

                for (var i = 0; i < powder; i++)
                    wants.add(stack -> stack.is(ModBlocks.GOLD_POWDER.asItem()));

                var order = Match.assign(singles, wants);

                if (order == null || !(order.getFirst().getItem() instanceof BlockItem))
                    continue;

                if (!Match.makes(recipe.output, wanted)) {
                    no = OTHER_RESULT;
                    continue;
                }

                no = STRUCTURE;

                for (var centre : centres(pos)) {
                    var plan = around(level, centre, holder, order);

                    if (plan != null && plan.no() == null)
                        return plan;

                    if (plan != null)
                        no = plan.no();
                }
            }

            return Plan.no(no);
        }

        /** Null when nothing says that a tree is meant to stand there. */
        private @Nullable Plan around(ServerLevel level, BlockPos centre, RecipeHolder<TreeRitualRecipe> holder, List<ItemStack> order) {
            var needed = holder.value().ingredients.size();
            var powder = order.size() - 1 - needed;
            var sapling = ((BlockItem) order.getFirst().getItem()).getBlock();
            var stands = cells(centre, 'W').stream().filter(at -> level.getBlockEntity(at) instanceof BlockEntityWoodStand).toList();
            var ring = cells(centre, 'G');
            var bare = ring.stream().filter(at -> !level.getBlockState(at).is(ModBlocks.GOLD_POWDER)).toList();

            if (stands.size() < needed || !sapling.defaultBlockState().canSurvive(level, centre) || !bare.stream().allMatch(at -> level.getBlockState(at).isAir()))
                return null;

            if (!level.getBlockState(centre).isAir() || !stands.stream().allMatch(at -> Ritual.free(inventory(level.getBlockEntity(at)))))
                return Plan.no(OCCUPIED);

            if (bare.size() != powder)
                return Plan.no(Ritual.text("gold_powder", bare.size()));

            // The mod runs the ritual on the first stand with an item, in the order these are in.
            var plan = Plan.ring(holder.id(), centre, BLOCK, stands, order.subList(0, 1 + needed));

            for (var i = 0; i < powder; i++)
                plan.places().add(new Place(bare.get(i), BLOCK, order.get(1 + needed + i)));

            return plan;
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var level = job.level;
            var centre = job.places.getFirst().pos();
            var state = level.getBlockState(centre);

            if (!(level.getRecipeManager().byKey(job.recipe).orElse(null) instanceof RecipeHolder<?> holder) || !(holder.value() instanceof TreeRitualRecipe recipe)
                    || !Multiblocks.TREE_RITUAL.isComplete(level, centre))
                return STRUCTURE;

            // It grows as with bone meal; by itself it could take half an hour.
            if (state.getBlock() instanceof BonemealableBlock sapling && state.is(((BlockItem) job.places.getFirst().stack().getItem()).getBlock())) {
                sapling.performBonemeal(level, level.random, centre, state);
                return job.olderThan(200) ? Ritual.text("no_room") : null;
            }

            // The stand forgets its recipe in a restart, but not how far it was.
            if (state.is(BlockTags.LOGS) && level.getBlockEntity(job.places.get(1).pos()) instanceof BlockEntityWoodStand stand
                    && !stand.saveWithoutMetadata(level.registryAccess()).contains("recipe"))
                stand.setRitual(centre, new RecipeHolder<>(holder.id(), recipe));

            return job.olderThan(recipe.time * 2 + 200) ? STRUCTURE : null;
        }

        @Override
        public BlockPos centre(RitualJob job) {
            return job.places.getFirst().pos();
        }

        /** While a stand counts the time. A tree alone means nothing: with a gap in the ring or the trunk the mod has given it up. */
        @Override
        public boolean working(RitualJob job) {
            return job.level.getBlockState(job.places.getFirst().pos()).is(BlockTags.LOGS) && job.places.stream().anyMatch(place -> place.slot() != BLOCK
                    && job.level.getBlockEntity(place.pos()) instanceof BlockEntityWoodStand stand && stand.saveWithoutMetadata(job.level.registryAccess()).contains("recipe"));
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return item.getItem().is(job.wanted.getItem()) && item.position().distanceToSqr(job.places.getFirst().pos().getBottomCenter().add(0, 4.5, 0)) < 0.25;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }
}
