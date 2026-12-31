package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.stream.Stream;

import com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantingApparatusRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.ImbuementRecipe;
import com.hollingsworth.arsnouveau.setup.registry.RecipeRegistry;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Ars Nouveau. */
public final class ArsRigs {
    private ArsRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Apparatus(false), new Apparatus(true), new Imbuement(false), new Imbuement(true));
    }

    private static final class Apparatus extends RitualRig {
        private final boolean source;

        private Apparatus(boolean source) {
            super("Ars Nouveau enchanting apparatus" + (source ? " with source" : ""));
            this.source = source;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos.below(), "ars_nouveau:arcane_core");
            put(level, pos, "ars_nouveau:enchanting_apparatus");
            ring(pos.below(), 2).forEach(at -> put(level, at, "ars_nouveau:arcane_pedestal"));
            put(level, pos.offset(-4, -1, 0), "ars_nouveau:creative_source_jar");
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(ring(pos.below(), 2).get(6), 0, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = source ? (EnchantingApparatusRecipe) recipe(level, "apparatus", "{'type':'ars_nouveau:enchanting_apparatus','keepNbtOfReagent':false,'reagent':{'item':'minecraft:iron_ingot'},"
                    + "'pedestalItems':[{'item':'minecraft:stick'},{'item':'minecraft:cobblestone'}],'result':{'id':'minecraft:emerald','count':1},'sourceCost':1000}") : (EnchantingApparatusRecipe) first(level.getRecipeManager().getAllRecipesFor(RecipeRegistry.APPARATUS_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> one.getClass() == EnchantingApparatusRecipe.class && one instanceof EnchantingApparatusRecipe made && !made.consumesSource() && made.pedestalItems().size() > 3
                            && exists(made.reagent()) && exist(made.pedestalItems().stream()), name);
            return wanted(firsts(Stream.concat(recipe.pedestalItems().stream(), Stream.of(recipe.reagent()))), recipe.result());
        }
    }

    private static final class Imbuement extends RitualRig {
        private final boolean pedestals;

        private Imbuement(boolean pedestals) {
            super("Ars Nouveau imbuement chamber" + (pedestals ? ", pedestal items with the pattern" : ""));
            this.pedestals = pedestals;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "ars_nouveau:imbuement_chamber");
            ring(pos, 1).forEach(at -> put(level, at, "ars_nouveau:arcane_pedestal"));
            put(level, pos.offset(-3, 0, 0), "ars_nouveau:creative_source_jar");
        }

        /** The jar is slow. */
        @Override
        public int ticks() {
            return 6000;
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(RecipeRegistry.IMBUEMENT_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> one.getPedestalItems().isEmpty() != pedestals && exists(one.getInput()) && exist(one.getPedestalItems().stream()), name);
            var around = firsts(recipe.getPedestalItems().stream());
            return wanted(Stream.concat(around.stream(), firsts(Stream.of(recipe.getInput())).stream()).toList(), recipe.getResultItem(level.registryAccess()), around.toArray(ItemStack[]::new));
        }
    }
}
