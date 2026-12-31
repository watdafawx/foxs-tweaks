package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.breakinblocks.neovitae.api.recipe.AraVitaeInput;
import com.breakinblocks.neovitae.common.blockentity.AraVitaeTile;
import com.breakinblocks.neovitae.common.blockentity.HellfireForgeBlockEntity;
import com.breakinblocks.neovitae.common.blockentity.NVTiles;
import com.breakinblocks.neovitae.common.blockentity.TabulaVitaeBlockEntity;
import com.breakinblocks.neovitae.common.recipe.NVRecipes;
import com.breakinblocks.neovitae.common.recipe.forge.ForgeInput;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Neo Vitae: the blood altar, the hellfire forge and the alchemy table. All three start by themselves. */
final class NeoVitaeRituals {
    private NeoVitaeRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, NVTiles.ARA_VITAE_TYPE.get(), new Altar());
        Rituals.register(event, NVTiles.HELLFIRE_FORGE_TYPE.get(), new Forge());
        Rituals.register(event, NVTiles.TABULA_VITAE_TYPE.get(), new Table());
    }

    private static final class Altar implements Ritual {
        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof AraVitaeTile altar ? altar.inv : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (AraVitaeTile) level.getBlockEntity(pos);
            var singles = Match.singles(inputs);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(NVRecipes.ARA_VITAE_TYPE.get())) {
                var recipe = holder.value();

                if (singles.size() != 1 || !recipe.getResult().is(wanted.getItem()) || !recipe.getInput().test(singles.getFirst()))
                    continue;

                if (!Match.makes(recipe.assemble(new AraVitaeInput(singles.getFirst(), altar.getTier()), level.registryAccess()), wanted))
                    no = OTHER_RESULT;
                else if (recipe.getMinTier() > altar.getTier())
                    no = Ritual.text("tier");
                else if (!Ritual.free(altar.inv))
                    return Plan.no(OCCUPIED);
                else
                    return Plan.of(holder.id(), List.of(new Place(pos, 0, singles.getFirst())));
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(AraVitaeTile.class);
            return altar.getMainTank() + altar.getChargingTank() <= 0 ? Ritual.text("blood") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfReplaced(this);
        }
    }

    private static final class Forge implements Ritual {
        /** Its four slots for ingredients come first. */
        private static final int INPUTS = 4;

        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof HellfireForgeBlockEntity forge ? forge.inv : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var forge = ((HellfireForgeBlockEntity) level.getBlockEntity(pos)).inv;
            var singles = Match.singles(inputs);

            if (singles.size() > INPUTS)
                return Plan.no(NO_RECIPE);

            var occupied = false;

            for (var slot = 0; slot < forge.getSlots(); slot++)
                occupied |= slot != HellfireForgeBlockEntity.GEM_SLOT && !forge.getStackInSlot(slot).isEmpty();

            var input = new ForgeInput(singles, forge.getStackInSlot(HellfireForgeBlockEntity.GEM_SLOT), HellfireForgeBlockEntity.GEM_SLOT);
            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(NVRecipes.HELLFIRE_FORGE_TYPE.get())) {
                var recipe = holder.value();

                if (!recipe.getOutput().is(wanted.getItem()) || Match.assign(singles, recipe.getCraftingIngredients()) == null)
                    continue;

                if (!recipe.matches(input, level) || !recipe.hasEnoughSpiritus(input))
                    no = Ritual.text("spiritus");
                else if (!Match.makes(recipe.assemble(input, level.registryAccess()), wanted))
                    no = OTHER_RESULT;
                else if (occupied)
                    return Plan.no(OCCUPIED);
                else {
                    List<Place> places = new ArrayList<>();
                    singles.forEach(stack -> places.add(new Place(pos, places.size(), stack)));
                    return Plan.of(holder.id(), places);
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var status = job.machine(HellfireForgeBlockEntity.class).dataAccess.get(HellfireForgeBlockEntity.DATA_STATUS);
            return status == HellfireForgeBlockEntity.STATUS_NEEDS_SPIRITUS ? Ritual.text("spiritus") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.takeOut(this, job.pos, HellfireForgeBlockEntity.OUTPUT_SLOT);
        }
    }

    /** Two blocks wide; only one half does the work. A tool that is not used up may lie in it for good. */
    private static final class Table implements Ritual {
        @Override
        public boolean batches() {
            return true;
        }

        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof TabulaVitaeBlockEntity table ? table.inv : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var table = ((TabulaVitaeBlockEntity) level.getBlockEntity(pos)).getMaster();

            if (table == null)
                return Plan.no(STRUCTURE);

            var singles = Match.singles(inputs);

            if (singles.size() > TabulaVitaeBlockEntity.ORB_SLOT)
                return Plan.no(NO_RECIPE);

            if (!table.inv.getStackInSlot(TabulaVitaeBlockEntity.OUTPUT_SLOT).isEmpty())
                return Plan.no(OCCUPIED);

            var all = new ArrayList<>(singles);
            List<Integer> free = new ArrayList<>();

            for (var slot = 0; slot < TabulaVitaeBlockEntity.ORB_SLOT; slot++)
                if (table.inv.getStackInSlot(slot).isEmpty())
                    free.add(slot);
                else
                    all.add(table.inv.getStackInSlot(slot));

            if (singles.size() > free.size())
                return Plan.no(OCCUPIED);

            var no = free.size() < TabulaVitaeBlockEntity.ORB_SLOT ? OCCUPIED : NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(NVRecipes.TABULA_VITAE_TYPE.get())) {
                var recipe = holder.value();

                if (!recipe.getOutput().is(wanted.getItem()) || Match.assign(all, recipe.getInput()) == null)
                    continue;

                if (!Match.makes(recipe.getOutput(), wanted)) {
                    no = OTHER_RESULT;
                    continue;
                }

                List<Place> places = new ArrayList<>();
                singles.forEach(stack -> places.add(new Place(table.getBlockPos(), free.get(places.size()), stack)));
                return Plan.of(holder.id(), places).gives(singles.stream().map(ItemStack::getCraftingRemainingItem).toList());
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var table = job.machine(TabulaVitaeBlockEntity.class).getMaster();
            return table == null ? STRUCTURE : switch (table.getIdleReason()) {
                case NO_ORB, ORB_UNBOUND, TIER_TOO_LOW, NO_NETWORK -> Ritual.text("orb");
                case NOT_ENOUGH_EV -> Ritual.text("blood");
                default -> null;
            };
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.takeOut(this, job.places.getFirst().pos(), TabulaVitaeBlockEntity.OUTPUT_SLOT);
        }
    }
}
