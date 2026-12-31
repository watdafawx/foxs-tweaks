package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.blakebr0.mysticalagriculture.tileentity.InfusionAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionPedestalTileEntity;
import com.dragon.mysticalagricultureplus.ModAttachments;
import com.dragon.mysticalagricultureplus.ModItems;
import com.dragon.mysticalagricultureplus.ModRecipeSerializers;
import com.dragon.mysticalagricultureplus.ritual.GrandInfusionRecipe;
import com.dragon.mysticalagricultureplus.ritual.GrandRitual;
import com.dragon.mysticalagricultureplus.ritual.GrandRitualState;
import com.dragon.mysticalagricultureplus.ritual.InfinitizeRitual;
import com.dragon.mysticalagricultureplus.ritual.MasterSeedRituals;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * Mystical Agriculture Plus's grand infusions on Mystical Agriculture's altar: pedestals in a pattern of up to 9 x 9, some also use up blocks
 * that stand between them. The mod empties the altar when it starts and puts the result into the altar's slot 1 some ten seconds later.
 */
final class MysticalPlusRituals {
    boolean running(InfusionAltarTileEntity altar) {
        return GrandRitual.running(altar);
    }

    /**
     * True while it runs, which is set right after a restart: Cucumber, which saves the altar, leaves out what NeoForge keeps there for other
     * mods, so an altar that was loaded again knows nothing of the ritual that has emptied it, and everything in it would be gone.
     */
    boolean goesOn(RitualJob job, InfusionAltarTileEntity altar) {
        if (running(altar)) {
            job.resumed = true;
            return true;
        }

        // Only once, after a restart. In the same run of the server it is over when it is over.
        if (job.resumed || !job.begun)
            return false;

        job.resumed = true;
        altar.setData(ModAttachments.GRAND_RITUAL.get(), new GrandRitualState(1, job.wanted.copy()));
        return true;
    }

    /** In its master difficulty some seeds need a grand ritual instead of the infusion everybody knows. */
    boolean replaces(ServerLevel level, Recipe<?> recipe) {
        return MasterSeedRituals.blocks(level, recipe);
    }

    /** Null when it is no grand infusion either. */
    @Nullable Ritual.Plan plan(ServerLevel level, InfusionAltarTileEntity altar, List<ItemStack> singles, ItemStack wanted) {
        List<GrandInfusionRecipe> recipes = new ArrayList<>(level.getRecipeManager().getAllRecipesFor(ModRecipeSerializers.GRAND_INFUSION_TYPE.get()).stream()
                .map(RecipeHolder::value).toList());
        recipes.addAll(MasterSeedRituals.rituals(level.getRecipeManager(), level.registryAccess()));

        for (var stack : singles) {
            var infinite = InfinitizeRitual.recipeFor(stack);

            if (infinite != null && wanted.is(infinite.result().getItem()) && recipes.stream().noneMatch(r -> r == infinite))
                recipes.add(infinite);
        }

        Ritual.Plan no = null;

        for (var recipe : recipes) {
            // A black hole opens over the altar; there is no item to give back.
            if (!recipe.result().is(wanted.getItem()) || recipe.result().is(ModItems.BLACK_HOLE.get()))
                continue;

            for (var turn = 0; turn < 4; turn++) {
                var plan = plan(level, altar, recipe, turn, singles, wanted);

                if (plan != null && plan.no() == null)
                    return plan;

                if (plan != null)
                    no = plan;
            }
        }

        return no;
    }

    private static @Nullable Ritual.Plan plan(ServerLevel level, InfusionAltarTileEntity altar, GrandInfusionRecipe recipe, int turn, List<ItemStack> singles, ItemStack wanted) {
        var pos = altar.getBlockPos();
        List<Predicate<ItemStack>> wants = new ArrayList<>();
        wants.add(recipe.input());
        recipe.cells().forEach(cell -> wants.add(cell.ingredient()));
        // The blocks stand there already, or the pattern has them as well and they are put down with the rest.
        var bringsBlocks = singles.size() > wants.size();

        if (bringsBlocks)
            recipe.blocks().forEach(cell -> wants.add(stack -> stack.is(cell.block().asItem())));

        var order = Match.assign(singles, wants);

        if (order == null)
            return null;

        var laid = order.subList(1, 1 + recipe.cells().size());

        if (!Match.makes(recipe.resultFor(order.getFirst().copy(), laid, level.registryAccess()), wanted))
            return Ritual.Plan.no(Ritual.OTHER_RESULT);

        if (!bringsBlocks && !recipe.blocksPresent(level, pos, turn))
            return Ritual.Plan.no(Ritual.STRUCTURE);

        List<BlockPos> pedestals = new ArrayList<>();
        List<Ritual.Place> blocks = new ArrayList<>();

        for (var cell : recipe.cells()) {
            var at = pos.offset(GrandInfusionRecipe.turnX(cell.dx(), cell.dz(), turn), 0, GrandInfusionRecipe.turnZ(cell.dx(), cell.dz(), turn));

            if (!(level.getBlockEntity(at) instanceof InfusionPedestalTileEntity pedestal))
                return Ritual.Plan.no(Ritual.STRUCTURE);

            if (!Ritual.free(pedestal.getInventory()))
                return Ritual.Plan.no(Ritual.OCCUPIED);

            pedestals.add(at);
        }

        for (var i = 0; bringsBlocks && i < recipe.blocks().size(); i++) {
            var at = GrandInfusionRecipe.blockAt(pos, recipe.blocks().get(i), turn);

            if (!level.getBlockState(at).isAir())
                return Ritual.Plan.no(Ritual.OCCUPIED);

            blocks.add(new Ritual.Place(at, Ritual.BLOCK, order.get(1 + laid.size() + i)));
        }

        var plan = Ritual.Plan.ring(null, pos, 0, pedestals, order.subList(0, 1 + laid.size()));
        plan.places().addAll(blocks);
        return plan;
    }
}
