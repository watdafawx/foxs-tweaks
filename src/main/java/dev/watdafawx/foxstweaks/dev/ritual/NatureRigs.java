package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import de.ellpeck.naturesaura.Helper;
import de.ellpeck.naturesaura.blocks.ModBlocks;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityNatureAltar;
import de.ellpeck.naturesaura.recipes.ModRecipes;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;
import de.ellpeck.naturesaura.api.multiblock.IMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Nature's Aura. */
public final class NatureRigs {
    private NatureRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Altar(), new Offering(), new Forest());
    }

    private static void place(ServerLevel level, BlockPos pos, IMultiblock shape) {
        shape.forEach(pos, (char) 0, (at, matcher) -> {
            if (matcher.check() != null)
                RitualRig.put(level, at.immutable(), matcher.defaultState());

            return true;
        });
    }

    private static void ground(ServerLevel level, BlockPos pos, int far) {
        for (var at : BlockPos.betweenClosed(pos.offset(-far, 0, -far), pos.offset(far, 0, far)))
            RitualRig.put(level, at.immutable(), "minecraft:grass_block");
    }

    private static final class Altar extends RitualRig {
        private Altar() {
            super("Nature's Aura natural altar");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            place(level, pos, Multiblocks.ALTAR);
            put(level, pos, "naturesaura:nature_altar");
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void starve(ServerLevel level, BlockPos pos) {
            if (!(level.getBlockEntity(pos) instanceof BlockEntityNatureAltar altar))
                return;

            // It takes what lies around.
            var spot = IAuraChunk.getHighestSpot(level, pos, 20, pos);
            IAuraChunk.getAuraChunk(level, spot).drainAura(spot, IAuraChunk.getAuraInArea(level, pos, 20) + 1000000);
            altar.container.drainAura(100000, false);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof BlockEntityNatureAltar altar)
                altar.container.storeAura(100000, false);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(ModRecipes.ALTAR_TYPE).stream().map(RecipeHolder::value),
                    one -> one.catalyst.isEmpty() && exists(one.input) && one.input.getItems()[0].getComponentsPatch().isEmpty(), name);
            return wanted(firsts(Stream.of(recipe.input)), recipe.output);
        }
    }

    private static final class Offering extends RitualRig {
        private Offering() {
            super("Nature's Aura offering table");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            ground(level, pos.below(), 4);
            place(level, pos, Multiblocks.OFFERING_TABLE);
            put(level, pos, "naturesaura:offering_table");
        }

        /** It is over in the tick it gets the last item, unless it waits for that tick. */
        @Override
        public int middle() {
            return 0;
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(ModRecipes.OFFERING_TYPE).stream().map(RecipeHolder::value), one -> exists(one.startItem) && exists(one.input), name);
            var offered = recipe.input.getItems()[0].copyWithCount(Helper.getIngredientAmount(recipe.input));
            return wanted(List.of(recipe.startItem.getItems()[0], offered), recipe.output);
        }
    }

    private static final class Forest extends RitualRig {
        private Forest() {
            super("Nature's Aura tree ritual");
        }

        private static BlockPos centre(BlockPos stand) {
            return stand.north(4);
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            ground(level, centre(pos).below(), 5);
            Multiblocks.TREE_RITUAL.forEach(centre(pos), 'W', (at, matcher) -> {
                put(level, at.immutable(), "naturesaura:wood_stand");
                return true;
            });
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(ModRecipes.TREE_RITUAL_TYPE).stream().map(RecipeHolder::value),
                    one -> exists(one.saplingType) && exist(one.ingredients.stream()), name);
            var ring = new ArrayList<BlockPos>();
            Multiblocks.TREE_RITUAL.forEach(BlockPos.ZERO, 'G', (at, matcher) -> ring.add(at));
            var in = new ArrayList<>(firsts(recipe.ingredients.stream()));
            in.add(new ItemStack(ModBlocks.GOLD_POWDER, ring.size()));
            in.add(recipe.saplingType.getItems()[0]);
            return wanted(in, recipe.output);
        }

        @Override
        public int middle() {
            return 100;
        }

        /** The sapling is a tree by then, and the mod takes the powder of a broken ritual with it. */
        @Override
        public int loses(Wanted wanted) {
            return wanted.in().getLast().getCount();
        }

        @Override
        public int ticks() {
            return 4000;
        }
    }
}
