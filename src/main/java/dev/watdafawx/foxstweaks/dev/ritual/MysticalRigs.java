package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.blakebr0.mysticalagriculture.crafting.recipe.InfusionRecipe;
import com.blakebr0.mysticalagriculture.init.ModRecipeTypes;
import com.blakebr0.mysticalagriculture.tileentity.AwakeningAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionAltarTileEntity;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Mystical Agriculture. */
public final class MysticalRigs {
    private MysticalRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Infusion("Mystical Agriculture infusion, three of eight pedestals", false), new Infusion("Mystical Agriculture infusion, all eight pedestals", true), new Awakening());
    }

    static void altar(ServerLevel level, BlockPos pos) {
        put(level, pos);
        ((InfusionAltarTileEntity) level.getBlockEntity(pos)).getPedestalPositions().forEach(at -> RitualRig.put(level, at, "mysticalagriculture:infusion_pedestal"));
    }

    private static void put(ServerLevel level, BlockPos pos) {
        RitualRig.put(level, pos, "mysticalagriculture:infusion_altar");
    }

    static RitualRig.Wanted wanted(ServerLevel level, InfusionRecipe recipe) {
        var around = recipe.getIngredients().stream().filter(in -> !in.isEmpty() && in != recipe.getAltarIngredient());
        return RitualRig.wanted(RitualRig.firsts(Stream.concat(around, Stream.of(recipe.getAltarIngredient()))), recipe.getResultItem(level.registryAccess()));
    }

    private static final class Infusion extends RitualRig {
        private final boolean full;

        private Infusion(String name, boolean full) {
            super(name);
            this.full = full;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            altar(level, pos);
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(((InfusionAltarTileEntity) level.getBlockEntity(pos)).getPedestalPositions().get(7), 0, new ItemStack(Items.DIRT));
        }

        @Override
        public BlockPos breaks(ServerLevel level, BlockPos pos) {
            return full ? pos : ((InfusionAltarTileEntity) level.getBlockEntity(pos)).getPedestalPositions().getFirst();
        }

        /** Recipes of the mod mostly use all pedestals, so the other one is ours: two of the three pedestals for the same item. */
        @Override
        public Wanted wanted(ServerLevel level) {
            return !full ? MysticalRigs.wanted(level, (InfusionRecipe) recipe(level, "infusion", "{'type':'mysticalagriculture:infusion','input':{'item':'minecraft:iron_ingot'},'ingredients':"
                    + "[{'item':'minecraft:cobblestone'},{'item':'minecraft:cobblestone'},{'item':'minecraft:stick'}],'result':{'id':'minecraft:emerald'}}"))
                    : MysticalRigs.wanted(level, (InfusionRecipe) first(level.getRecipeManager().getAllRecipesFor(ModRecipeTypes.INFUSION.get()).stream().map(RecipeHolder::value),
                            recipe -> recipe.getClass() == InfusionRecipe.class && recipe.getIngredients().stream().filter(in -> !in.isEmpty()).count() == 8 && exist(recipe.getIngredients().stream().filter(in -> !in.isEmpty())),
                            "infusion with eight pedestals"));
        }
    }

    private static final class Awakening extends RitualRig {
        private Awakening() {
            super("Mystical Agriculture awakening");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "mysticalagriculture:awakening_altar");
            var at = ((AwakeningAltarTileEntity) level.getBlockEntity(pos)).getPedestalPositions();

            for (var i = 0; i < at.size(); i++)
                put(level, at.get(i), "mysticalagriculture:" + (i % 2 == 0 ? "awakening_pedestal" : "essence_vessel"));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = level.getRecipeManager().getAllRecipesFor(ModRecipeTypes.AWAKENING.get()).getFirst().value();
            List<ItemStack> in = new ArrayList<>(recipe.getEssences());
            in.addAll(firsts(recipe.getIngredients().stream().filter(i -> !i.isEmpty() && i != recipe.getAltarIngredient() && i.getItems().length > 0 && recipe.getEssences().stream().noneMatch(i::test))));
            in.addAll(firsts(Stream.of(recipe.getAltarIngredient())));
            return wanted(in, recipe.getResultItem(level.registryAccess()));
        }
    }
}
