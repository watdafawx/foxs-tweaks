package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import owmii.powah.block.Tiles;
import owmii.powah.block.energizing.EnergizingOrbTile;
import owmii.powah.recipe.Recipes;

/** Powah's energizing orb: everything lies in the orb itself, rods around it give the power. */
final class PowahRituals implements Ritual {
    private static final int RESULT = 0, FIRST = 1;

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, Tiles.ENERGIZING_ORB.get(), new PowahRituals());
    }

    @Override
    public @Nullable ItemStack get(ServerLevel level, BlockPos pos, int slot) {
        return level.getBlockEntity(pos) instanceof EnergizingOrbTile orb ? orb.getInventory().getStackInSlot(slot) : null;
    }

    @Override
    public void set(ServerLevel level, BlockPos pos, int slot, ItemStack stack) {
        ((EnergizingOrbTile) level.getBlockEntity(pos)).getInventory().setStackInSlot(slot, stack);
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var singles = Match.singles(inputs);
        var orb = ((EnergizingOrbTile) level.getBlockEntity(pos)).getInventory();

        if (!orb.isEmpty())
            return Plan.no(OCCUPIED);

        var no = NO_RECIPE;

        for (var holder : level.getRecipeManager().getAllRecipesFor(Recipes.ENERGIZING.get())) {
            var recipe = holder.value();

            if (!recipe.getResultItem().is(wanted.getItem()) || Match.assign(singles, recipe.getIngredients()) == null || singles.size() > orb.getSlots() - FIRST)
                continue;

            if (!Match.makes(recipe.getResultItem(), wanted)) {
                no = OTHER_RESULT;
                continue;
            }

            List<Place> places = new ArrayList<>();
            singles.forEach(stack -> places.add(new Place(pos, FIRST + places.size(), stack)));
            return Plan.of(holder.id(), places);
        }

        return Plan.no(no);
    }

    @Override
    public @Nullable Component run(RitualJob job) {
        return job.olderThan(60) && job.machine(EnergizingOrbTile.class).getBuffer().isEmpty() ? POWER : null;
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        return job.takeOut(this, job.pos, RESULT);
    }
}
