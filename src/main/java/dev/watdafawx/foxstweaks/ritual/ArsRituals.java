package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.hollingsworth.arsnouveau.api.ArsNouveauAPI;
import com.hollingsworth.arsnouveau.api.imbuement_chamber.IImbuementRecipe;
import com.hollingsworth.arsnouveau.api.registry.ImbuementRecipeRegistry;
import com.hollingsworth.arsnouveau.common.block.tile.ArcanePedestalTile;
import com.hollingsworth.arsnouveau.common.block.tile.EnchantingApparatusTile;
import com.hollingsworth.arsnouveau.common.block.tile.ImbuementTile;
import com.hollingsworth.arsnouveau.common.block.tile.SingleItemTile;
import com.hollingsworth.arsnouveau.common.crafting.recipes.ApparatusRecipeInput;
import com.hollingsworth.arsnouveau.common.crafting.recipes.IEnchantingRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.ImbuementRecipe;
import com.hollingsworth.arsnouveau.setup.registry.BlockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Ars Nouveau's enchanting apparatus and imbuement chamber, also with the recipes of its addons. In both the result takes the place of the
 * item in the middle.
 */
final class ArsRituals {
    private ArsRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, BlockRegistry.ENCHANTING_APP_TILE.get(), new Apparatus());
        Rituals.register(event, BlockRegistry.IMBUEMENT_TILE.get(), new Imbuement());
    }

    private abstract static class Machine implements Ritual {
        @Override
        public @Nullable ItemStack get(ServerLevel level, BlockPos pos, int slot) {
            // getItem says nothing is there while the apparatus works.
            return level.getBlockEntity(pos) instanceof SingleItemTile tile ? tile.getStack() : level.getBlockEntity(pos) instanceof ImbuementTile tile ? tile.getStack() : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfReplaced(this);
        }
    }

    private static final class Apparatus extends Machine {
        @Override
        public void set(ServerLevel level, BlockPos pos, int slot, ItemStack stack) {
            ((SingleItemTile) level.getBlockEntity(pos)).setStack(stack);
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var tile = (EnchantingApparatusTile) level.getBlockEntity(pos);
            var singles = Match.singles(inputs);
            var pedestals = tile.pedestalList();

            // Every pedestal in reach counts.
            if (!tile.getStack().isEmpty() || !tile.getPedestalItems().isEmpty())
                return Plan.no(OCCUPIED);

            var no = NO_RECIPE;

            for (var i = 0; i < singles.size(); i++) {
                if (i > 0 && ItemStack.isSameItemSameComponents(singles.get(i), singles.get(i - 1)))
                    continue;

                var order = new ArrayList<>(singles);
                order.addFirst(order.remove(i));
                var input = new ApparatusRecipeInput(order.getFirst(), order.subList(1, order.size()), null);

                for (var holder : ArsNouveauAPI.getInstance().getEnchantingApparatusRecipes(level)) {
                    var recipe = (IEnchantingRecipe) holder.value();

                    if (!recipe.matches(input, level))
                        continue;

                    if (!Match.makes(recipe.assemble(input, level.registryAccess()), wanted))
                        no = OTHER_RESULT;
                    else if (order.size() - 1 > pedestals.size())
                        return Plan.no(Ritual.pedestals(order.size() - 1));
                    else
                        return Plan.ring(holder.id(), pos, 0, pedestals, order);
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var tile = job.machine(EnchantingApparatusTile.class);
            return tile.isCrafting || tile.attemptCraft(tile.getStack(), null) ? null : Ritual.text("source");
        }
    }

    /** The items on its pedestals are not used up. They can lie there for good, or come with the pattern and go back afterwards. */
    private static final class Imbuement extends Machine {
        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public void set(ServerLevel level, BlockPos pos, int slot, ItemStack stack) {
            if (level.getBlockEntity(pos) instanceof ImbuementTile tile)
                tile.setItem(0, stack);
            else
                ((SingleItemTile) level.getBlockEntity(pos)).setStack(stack);
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var tile = (ImbuementTile) level.getBlockEntity(pos);

            var singles = Match.singles(inputs);
            var lying = tile.getPedestalItems();
            var free = tile.getNearbyPedestals().stream().filter(at -> level.getBlockEntity(at) instanceof ArcanePedestalTile p && p.getStack().isEmpty()).toList();
            var no = NO_RECIPE;

            for (var holder : ImbuementRecipeRegistry.INSTANCE.getRecipes()) {
                if (!(holder.value() instanceof ImbuementRecipe recipe) || !recipe.getResultItem(level.registryAccess()).is(wanted.getItem()))
                    continue;

                for (var i = 0; i < singles.size(); i++) {
                    if (!recipe.getInput().test(singles.get(i)))
                        continue;

                    var order = new ArrayList<>(singles);
                    order.addFirst(order.remove(i));
                    var around = new ArrayList<>(order.subList(1, order.size()));
                    around.addAll(lying);

                    if (Match.assign(around, recipe.getPedestalItems()) == null)
                        continue;

                    if (!Match.makes(recipe.getResultItem(level.registryAccess()), wanted))
                        no = OTHER_RESULT;
                    else if (!tile.getStack().isEmpty())
                        return Plan.no(OCCUPIED);
                    else if (order.size() - 1 > free.size())
                        return Plan.no(Ritual.pedestals(order.size() - 1));
                    else
                        return Plan.ring(holder.id(), pos, 0, free, order).gives(order.subList(1, order.size()));
                }
            }

            return Plan.no(no == NO_RECIPE && !lying.isEmpty() ? Ritual.text("no_recipe_with", lying.getFirst().getHoverName()) : no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var tile = job.machine(ImbuementTile.class);
            var holder = job.olderThan(200) ? tile.getRecipeNow() : null;

            if (holder == null)
                return null;

            // It draws a little out of the air, so this always ends, but it can take very long.
            var cost = ((IImbuementRecipe) holder.value()).getSourceCost(tile);
            return tile.getSource() < cost ? Ritual.text("source_percent", tile.getSource() * 100 / cost) : null;
        }
    }
}
