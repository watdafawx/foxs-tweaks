package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import de.ellpeck.naturesaura.Helper;
import de.ellpeck.naturesaura.blocks.ModBlocks;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityNatureAltar;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityWoodStand;
import de.ellpeck.naturesaura.recipes.ModRecipes;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;
import de.ellpeck.naturesaura.api.multiblock.IMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Nature's Aura. */
public final class NatureRigs {
    private NatureRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Altar(), new Offering(false), new Offering(true), new Forest());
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

        @Override
        public void more(RitualLane lane) {
            lane.batch(this, 8);

            lane.begin(this);
            lane.at(1, () -> lane.check("a pattern of 8 at once waits while a ritual is under way", !lane.leaves(8), lane.now()));
            lane.when(6000, () -> !lane.running());
            lane.at(1, () -> lane.check("and goes into the slots after that", lane.leaves(8), lane.now()));
        }
    }

    private static final class Offering extends RitualRig {
        private final boolean much;

        private Offering(boolean much) {
            super("Nature's Aura offering table" + (much ? ", for more than a stack can be saved with" : ""));
            this.much = much;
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
            if (much) {
                recipe(level, "offering", "{'type':'naturesaura:offering','input':{'item':'minecraft:packed_mud'},'start_item':{'item':'minecraft:clock'},'output':{'id':'minecraft:emerald','count':8}}");
                return wanted(List.of(new ItemStack(Items.CLOCK), new ItemStack(Items.PACKED_MUD, 16)), new ItemStack(Items.EMERALD, 128));
            }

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

        private static boolean tree(RitualLane lane) {
            return lane.running() && lane.level().getBlockState(centre(lane.pos())).is(BlockTags.LOGS);
        }

        private static List<BlockPos> stands(RitualLane lane) {
            return lane.places().stream().filter(at -> lane.level().getBlockEntity(at) instanceof BlockEntityWoodStand).toList();
        }

        @Override
        public void more(RitualLane lane) {
            // The mod goes on without the stands once it has taken what lay on them. The first one keeps the time.
            lane.begin(this);
            lane.when(4000, () -> tree(lane) && stands(lane).stream().allMatch(at -> lane.in(at).isEmpty()));
            lane.at(1, () -> lane.breaks(stands(lane).getLast()));
            lane.settled("a stand broken in the second half", true, 0);

            lane.begin(this);
            lane.when(4000, () -> tree(lane));
            lane.at(10, () -> lane.breaks(lane.places().getLast()));
            lane.when("without its ring of powder it is given up", 400, () -> !lane.running());
            lane.settled("a tree without its ring", false, 1);

            lane.begin(this);
            lane.when(4000, () -> tree(lane));
            lane.at(10, () -> lane.level().setBlockAndUpdate(centre(lane.pos()).above(), Blocks.AIR.defaultBlockState()));
            lane.when("with its trunk cut it is given up", 400, () -> !lane.running());
            lane.settled("a tree cut down", false, 1);

            // The ring is free again a moment before the first job is over.
            var second = new boolean[2];
            lane.begin(this);
            lane.when(4000, () -> tree(lane));
            lane.when(4000, () -> {
                if (lane.running() && !second[0]) {
                    var other = centre(lane.pos()).north(4);
                    second[0] = lane.level().getBlockState(centre(lane.pos())).isAir() && lane.push(other);
                    second[1] |= second[0];
                }

                return second[0] || !lane.running();
            });
            lane.at(40, () -> {
                lane.check("a second provider on the same ring does not lose its items to the first", lane.wanted().in().stream().noneMatch(in -> lane.stored().containsKey(appeng.api.stacks.AEItemKey.of(in))),
                        lane.stored() + ", taken " + second[1]);
                level(lane);
            });
            lane.when(400, () -> !lane.running());
        }

        /** Ends the second job, which has no provider. */
        private static void level(RitualLane lane) {
            for (var at : BlockPos.betweenClosed(lane.pos().offset(-5, 0, -9), lane.pos().offset(5, 0, 1)))
                if (lane.level().getBlockEntity(at) instanceof BlockEntityWoodStand)
                    lane.level().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        }
    }
}
