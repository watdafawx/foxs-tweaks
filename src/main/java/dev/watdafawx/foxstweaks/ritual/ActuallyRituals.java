package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import de.ellpeck.actuallyadditions.mod.blocks.ActuallyBlocks;
import de.ellpeck.actuallyadditions.mod.crafting.ActuallyRecipes;
import de.ellpeck.actuallyadditions.mod.tile.TileEntityDisplayStand;
import de.ellpeck.actuallyadditions.mod.tile.TileEntityEmpowerer;
import de.ellpeck.actuallyadditions.mod.tile.TileEntityInventoryBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Actually Additions' empowerer: four powered display stands, three blocks away. It starts by itself, the result takes the middle item's place. */
final class ActuallyRituals implements Ritual {
    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, ActuallyBlocks.EMPOWERER.getTileEntityType(), new ActuallyRituals());
    }

    private static List<BlockPos> stands(BlockPos pos) {
        return Direction.Plane.HORIZONTAL.stream().map(side -> pos.relative(side, 3)).toList();
    }

    @Override
    public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
        return block instanceof TileEntityEmpowerer || block instanceof TileEntityDisplayStand ? ((TileEntityInventoryBase) block).inv : null;
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var singles = Match.singles(inputs);
        var no = NO_RECIPE;

        for (var holder : level.getRecipeManager().getAllRecipesFor(ActuallyRecipes.Types.EMPOWERING.get())) {
            var recipe = holder.value();

            if (!recipe.getOutput().is(wanted.getItem()))
                continue;

            var order = Match.assign(singles, List.of(recipe.getInput(), recipe.getStandOne(), recipe.getStandTwo(), recipe.getStandThree(), recipe.getStandFour()));

            if (order == null)
                continue;

            if (!Match.makes(recipe.getOutput(), wanted)) {
                no = OTHER_RESULT;
                continue;
            }

            List<BlockPos> all = new ArrayList<>(stands(pos));

            if (!all.stream().allMatch(at -> level.getBlockEntity(at) instanceof TileEntityDisplayStand))
                return Plan.no(STRUCTURE);

            all.add(pos);
            return all.stream().allMatch(at -> Ritual.free(inventory(level.getBlockEntity(at)))) ? Plan.ring(holder.id(), pos, 0, stands(pos), order) : Plan.no(OCCUPIED);
        }

        return Plan.no(no);
    }

    @Override
    public @Nullable Component run(RitualJob job) {
        var holder = job.machine(TileEntityEmpowerer.class).getCurrentRecipe();
        var needs = holder == null ? 0 : holder.value().getEnergyPerStand() / holder.value().getTime();
        return stands(job.pos).stream().allMatch(at -> job.level.getBlockEntity(at) instanceof TileEntityDisplayStand stand && stand.storage.getEnergyStored() >= needs) ? null : POWER;
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        return job.madeIfReplaced(this);
    }
}
