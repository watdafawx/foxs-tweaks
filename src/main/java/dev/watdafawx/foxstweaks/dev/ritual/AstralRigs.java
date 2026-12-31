package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import hellfirepvp.astralsorcery.common.lib.RecipeTypesAS;
import hellfirepvp.astralsorcery.common.recipe.altar.AltarRecipe;
import hellfirepvp.astralsorcery.common.tile.TileAltar;
import hellfirepvp.astralsorcery.common.tile.TileInfuser;
import hellfirepvp.astralsorcery.common.util.data.ObserverRegistryObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.LevelWriter;

/** Astral Sorcery. */
public final class AstralRigs {
    private AstralRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Altar(false), new Altar(true), new Infuser());
    }

    /** What stands around it, as the mod's own book shows it. Its classes are in a library that is not worth a dependency. */
    private static void structure(ServerLevel level, BlockPos pos, ObserverRegistryObject shape) {
        try {
            var all = (List<?>) ObserverRegistryObject.class.getMethod("extractRequiredStructures", Class.forName("hellfirepvp.observerlib.api.ObserverProvider")).invoke(null, ObserverRegistryObject.class.getMethod("observer").invoke(shape) instanceof java.util.function.Supplier<?> holder ? holder.get() : null);
            Predicate<BlockPos> around = at -> !at.equals(pos) && !at.equals(BlockPos.ZERO);

            for (var one : all)
                one.getClass().getMethod("place", LevelWriter.class, BlockPos.class, Predicate.class).invoke(one, level, pos, around);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Altar extends RitualRig {
        private final boolean relays;

        private Altar(boolean relays) {
            super("Astral Sorcery altar" + (relays ? " with focus relays" : ""));
            this.relays = relays;
        }

        private AltarRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(RecipeTypesAS.ALTAR_CRAFTING_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> (relays || one.getRequiredType() == TileAltar.AltarType.ILLUMINATION) && one.getGrid().getRelayInputs().stream().allMatch(in -> in.isEmpty()) != relays && one.getFocusConstellation().isEmpty() && one.getRequiredStarlight().isEmpty()
                            && one.getRequiredLumen().isEmpty() && one.getRequiredFluid().isEmpty() && one.getOutputModifiers().isEmpty() && one.getOutputs().size() == 1
                            && one.getRequiredAdditionalInputs().isEmpty() != relays && inputs(one).count() > 1
                            && inputs(one).allMatch(in -> in.getItems().findFirst().filter(stack -> !stack.isEmpty() && !stack.is(net.minecraft.world.item.Items.BARRIER)).isPresent()), name);
        }

        private static Stream<hellfirepvp.astralsorcery.common.ingredient.IngredientBridge> inputs(AltarRecipe recipe) {
            return Stream.concat(recipe.getGrid().getRelayInputs().stream(), recipe.getGrid().getInputs().stream()).filter(in -> !in.isEmpty());
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "astralsorcery:altar_" + recipe(level).getRequiredType().name().toLowerCase(java.util.Locale.ROOT));
            structure(level, pos, ((TileAltar) level.getBlockEntity(pos)).getRequiredObserver());

            if (relays)
                TileAltar.getRelayGridOffsets().values().forEach(at -> put(level, pos.offset(at), "astralsorcery:focus_relay"));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            var in = Stream.concat(recipe.getRequiredAdditionalInputs().stream().map(more -> more.ingredient().getItems()[0].copyWithCount(more.count())), inputs(recipe).map(one -> one.getItems().findFirst().orElseThrow())).toList();
            return wanted(in, recipe.getOutputs().getFirst());
        }

        @Override
        public int middle() {
            return 40;
        }

        @Override
        public int ticks() {
            return 4000;
        }

        @Override
        public void more(RitualLane lane) {
            if (relays)
                return;

            lane.begin(this);
            lane.at(20, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }

    private static final class Infuser extends RitualRig {
        private Infuser() {
            super("Astral Sorcery starlight infuser");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "astralsorcery:infuser");
            structure(level, pos, ((TileInfuser) level.getBlockEntity(pos)).getRequiredObserver());
            fill(level, pos);
        }

        private static void fill(ServerLevel level, BlockPos pos) {
            var fluid = recipe(level).getFluidInput().defaultFluidState().createLegacyBlock();

            for (var at : TileInfuser.getLiquidOffsets())
                if (!level.getBlockState(pos.offset(at)).equals(fluid))
                    put(level, pos.offset(at), fluid);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof TileInfuser)
                fill(level, pos);
        }

        private static hellfirepvp.astralsorcery.common.recipe.infusion.InfusionRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(RecipeTypesAS.INFUSION_TYPE.get()).stream().map(RecipeHolder::value), one -> exists(one.getItemInput()), "infuser");
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            return wanted(firsts(Stream.of(recipe(level).getItemInput())), recipe(level).getOutput());
        }

        @Override
        public int ticks() {
            return 3000;
        }
    }
}
