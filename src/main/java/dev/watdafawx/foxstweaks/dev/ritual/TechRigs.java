package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.brandon3055.draconicevolution.api.DraconicAPI;
import com.brandon3055.draconicevolution.api.crafting.IFusionRecipe;
import com.brandon3055.draconicevolution.api.crafting.StackIngredient;
import com.brandon3055.draconicevolution.blocks.tileentity.TileFusionCraftingInjector;
import de.ellpeck.actuallyadditions.mod.crafting.ActuallyRecipes;
import de.ellpeck.actuallyadditions.mod.tile.TileEntityDisplayStand;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import owmii.powah.block.energizing.EnergizingOrbTile;
import owmii.powah.recipe.Recipes;

/** The machines that run on power. Each class only loads when its mod is there. */
public final class TechRigs {
    private TechRigs() {
    }

    public static final class Empowerer extends RitualRig {
        public Empowerer() {
            super("Actually Additions empowerer");
        }

        private static List<BlockPos> stands(BlockPos pos) {
            return Direction.Plane.HORIZONTAL.stream().map(side -> pos.relative(side, 3)).toList();
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "actuallyadditions:empowerer");
            stands(pos).forEach(at -> put(level, at, "actuallyadditions:display_stand"));
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            for (var at : stands(pos))
                if (level.getBlockEntity(at) instanceof TileEntityDisplayStand stand)
                    stand.storage.receiveEnergy(Integer.MAX_VALUE, false);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(ActuallyRecipes.Types.EMPOWERING.get()).stream().map(RecipeHolder::value),
                    one -> exist(Stream.of(one.getInput(), one.getStandOne(), one.getStandTwo(), one.getStandThree(), one.getStandFour())), name);
            return wanted(firsts(Stream.of(recipe.getStandOne(), recipe.getStandTwo(), recipe.getStandThree(), recipe.getStandFour(), recipe.getInput())), recipe.getOutput());
        }
    }

    public static final class EnergizingOrb extends RitualRig {
        public EnergizingOrb() {
            super("Powah energizing orb");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "powah:energizing_orb");
        }

        @Override
        public boolean starves() {
            return true;
        }

        /** What a rod does; the rest of it is only range and a cable. */
        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof EnergizingOrbTile orb && orb.containRecipe())
                orb.fillEnergy(Math.max(1, orb.getBuffer().getCapacity() / 40));
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos, 1, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(Recipes.ENERGIZING.get()).stream().map(RecipeHolder::value),
                    one -> one.getIngredients().size() > 2 && exist(one.getIngredients().stream()), name);
            return wanted(firsts(recipe.getIngredients().stream()), recipe.getResultItem());
        }

        /** Not about the orb: what the engine does when an adapter fails, as after an update of its mod, and how often it asks one. */
        @Override
        public void more(RitualLane lane) {
            RitualFault[] fault = new RitualFault[1];
            lane.refusedAfter(this, "a pattern that is refused", () -> fault[0] = lane.fault());
            lane.at(1, () -> lane.check("a refused pattern is not planned anew every tick", fault[0].plans > 0 && fault[0].plans <= 15, fault[0].plans + " times in 100 ticks"));

            lane.begin(this);
            lane.at(10, () -> lane.fault().throwing = "run");
            lane.settled("an adapter that fails while it runs", false, 0);

            lane.beginAfter(this, () -> {
                lane.fault().throwing = "set";
                lane.fault.works = 1;
            });
            lane.settled("an adapter that fails while it puts the items down", false, 0);

            lane.refusedAfter(this, "with an adapter that fails", () -> lane.fault().throwing = "plan");
        }
    }

    public static final class Fusion extends RitualRig {
        private static final int FAR = 4;

        public Fusion() {
            super("Draconic Evolution fusion crafting");
        }

        /** Nine on the far side of the workshop, and nine below. */
        private static List<BlockPos> injectors(BlockPos pos) {
            List<BlockPos> all = new ArrayList<>();

            for (var a = -1; a <= 1; a++)
                for (var b = -1; b <= 1; b++) {
                    all.add(pos.offset(a, b, -FAR));
                    all.add(pos.offset(a, -FAR, b));
                }

            return all;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "draconicevolution:crafting_core");

            for (var at : injectors(pos))
                put(level, at, block("draconicevolution:chaotic_crafting_injector").defaultBlockState().setValue(BlockStateProperties.FACING, at.getZ() == pos.getZ() - FAR ? Direction.SOUTH : Direction.UP));
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            for (var at : injectors(pos))
                if (level.getBlockEntity(at) instanceof TileFusionCraftingInjector injector && injector.getEnergyRequirement() > injector.getInjectorEnergy())
                    injector.setInjectorEnergy(Math.min(injector.getEnergyRequirement(), injector.getInjectorEnergy() + Math.max(1, injector.getEnergyRequirement() / 40)));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(DraconicAPI.FUSION_RECIPE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> exists(one.getCatalyst()) && one.fusionIngredients().size() > 3 && exist(one.fusionIngredients().stream().map(IFusionRecipe.IFusionIngredient::get)), name);
            var catalyst = recipe.getCatalyst().getItems()[0].copyWithCount(recipe.getCatalyst().getCustomIngredient() instanceof StackIngredient stack ? stack.getCount() : 1);
            var in = new ArrayList<>(firsts(recipe.fusionIngredients().stream().map(IFusionRecipe.IFusionIngredient::get)));
            in.add(catalyst);
            return wanted(in, recipe.getResultItem(level.registryAccess()),
                    recipe.fusionIngredients().stream().filter(one -> !one.consume()).map(one -> one.get().getItems()[0].copy()).toArray(ItemStack[]::new));
        }
    }
}
