package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.blakebr0.cucumber.tileentity.BaseInventoryTileEntity;
import com.blakebr0.mysticalagriculture.init.ModRecipeTypes;
import com.blakebr0.mysticalagriculture.init.ModTileEntities;
import com.blakebr0.mysticalagriculture.tileentity.AwakeningAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.AwakeningPedestalTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.EssenceVesselTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionAltarTileEntity;
import com.blakebr0.mysticalagriculture.tileentity.InfusionPedestalTileEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Mystical Agriculture's infusion and awakening altars. Slot 0 of an altar takes the centre item, its slot 1 gets the result. */
final class MysticalRituals {
    /** Both altars take five seconds. */
    private static final int LONG = 200;

    private MysticalRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, ModTileEntities.INFUSION_ALTAR.get(), new Infusion());
        Rituals.register(event, ModTileEntities.AWAKENING_ALTAR.get(), new Awakening());
    }

    private abstract static class Altar implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof BaseInventoryTileEntity holder ? holder.getInventory() : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.takeOut(this, job.pos, 1);
        }
    }

    /** Each different item as the centre one in turn, the rest after it. */
    private static List<List<ItemStack>> centred(List<ItemStack> singles) {
        List<List<ItemStack>> all = new ArrayList<>();

        for (var i = 0; i < singles.size(); i++) {
            var one = singles.get(i);

            if (i > 0 && ItemStack.isSameItemSameComponents(one, singles.get(i - 1)))
                continue;

            var order = new ArrayList<>(singles);
            order.remove(i);
            order.addFirst(one);
            all.add(order);
        }

        return all;
    }

    private static CraftingInput input(List<ItemStack> items) {
        var grid = new ArrayList<>(items);

        while (grid.size() < 9)
            grid.add(ItemStack.EMPTY);

        return CraftingInput.of(3, 3, grid);
    }

    /** Also Mystical Agriculture Plus's cage and FE infusions, which are recipes of the same kind, and its grand ones, which are not. */
    private static final class Infusion extends Altar {
        private final @Nullable MysticalPlusRituals plus = ModList.get().isLoaded("mysticalagricultureplus") ? new MysticalPlusRituals() : null;

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (InfusionAltarTileEntity) level.getBlockEntity(pos);

            if (!Ritual.free(altar.getInventory()) || plus != null && plus.running(altar))
                return Plan.no(OCCUPIED);

            var plan = small(level, altar, Match.singles(inputs), wanted);
            var grand = plan.no() == null || plus == null ? null : plus.plan(level, altar, Match.singles(inputs), wanted);
            return grand == null ? plan : grand;
        }

        private Plan small(ServerLevel level, InfusionAltarTileEntity altar, List<ItemStack> singles, ItemStack wanted) {
            if (singles.size() > 9)
                return Plan.no(NO_RECIPE);

            List<BlockPos> pedestals = new ArrayList<>();
            var occupied = false;

            for (var at : altar.getPedestalPositions())
                if (level.getBlockEntity(at) instanceof InfusionPedestalTileEntity pedestal) {
                    // Anything left on one would be part of the recipe.
                    occupied |= !Ritual.free(pedestal.getInventory());
                    pedestals.add(at);
                }

            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(ModRecipeTypes.INFUSION.get())) {
                var recipe = holder.value();

                if (!recipe.getResultItem(level.registryAccess()).is(wanted.getItem()) || plus != null && plus.replaces(level, recipe))
                    continue;

                for (var order : centred(singles)) {
                    if (!recipe.matches(input(order), level))
                        continue;

                    if (!Match.makes(recipe.assemble(input(order), level.registryAccess()), wanted))
                        no = OTHER_RESULT;
                    else if (occupied)
                        return Plan.no(OCCUPIED);
                    else if (order.size() - 1 > pedestals.size())
                        return Plan.no(Ritual.pedestals(order.size() - 1));
                    else
                        return Plan.ring(holder.id(), altar.getBlockPos(), 0, pedestals, order).gives(recipe.getRemainingItems(input(order)));
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(InfusionAltarTileEntity.class);

            if (plus != null && plus.goesOn(job, altar))
                return null;

            if (!altar.isActive())
                altar.activate();

            return job.olderThan(LONG) ? POWER : null;
        }

        /** In the very tick: the altar is empty from then on, and the world may be saved in it. */
        @Override
        public void watch(RitualJob job) {
            job.begun |= working(job);
        }

        @Override
        public boolean working(RitualJob job) {
            return plus != null && plus.running(job.machine(InfusionAltarTileEntity.class));
        }
    }

    private static final class Awakening extends Altar {
        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (AwakeningAltarTileEntity) level.getBlockEntity(pos);

            if (!Ritual.free(altar.getInventory()))
                return Plan.no(OCCUPIED);

            List<BlockPos> pedestals = new ArrayList<>(), vessels = new ArrayList<>();

            for (var at : altar.getPedestalPositions()) {
                var block = level.getBlockEntity(at);

                if (!(block instanceof AwakeningPedestalTileEntity) && !(block instanceof EssenceVesselTileEntity))
                    continue;

                if (!Ritual.free(inventory(block)))
                    return Plan.no(OCCUPIED);

                (block instanceof EssenceVesselTileEntity ? vessels : pedestals).add(at);
            }

            var no = NO_RECIPE;

            for (var holder : level.getRecipeManager().getAllRecipesFor(ModRecipeTypes.AWAKENING.get())) {
                var recipe = holder.value();

                if (!recipe.getResultItem(level.registryAccess()).is(wanted.getItem()))
                    continue;

                var rest = new ArrayList<>(inputs.stream().map(ItemStack::copy).toList());
                List<ItemStack> essences = new ArrayList<>();

                for (var essence : recipe.getEssences()) {
                    var offered = rest.stream().filter(s -> ItemStack.isSameItemSameComponents(s, essence) && s.getCount() >= essence.getCount()).findFirst();

                    if (offered.isEmpty())
                        break;

                    offered.get().shrink(essence.getCount());
                    essences.add(essence.copy());
                }

                rest.removeIf(ItemStack::isEmpty);

                if (essences.size() != recipe.getEssences().size() || rest.stream().mapToInt(ItemStack::getCount).sum() > 5)
                    continue;

                for (var order : centred(Match.singles(rest))) {
                    var grid = new ArrayList<>(order);

                    while (grid.size() < 5)
                        grid.add(ItemStack.EMPTY);

                    grid.addAll(essences);

                    if (grid.size() > 9 || !recipe.matches(input(grid), level))
                        continue;

                    if (!Match.makes(recipe.assemble(input(grid), level.registryAccess()), wanted)) {
                        no = OTHER_RESULT;
                        continue;
                    }

                    if (essences.size() > vessels.size() || order.size() - 1 > pedestals.size())
                        return Plan.no(STRUCTURE);

                    var plan = Plan.ring(holder.id(), pos, 0, pedestals, order);

                    for (var i = 0; i < essences.size(); i++)
                        plan.places().add(new Place(vessels.get(i), 0, essences.get(i)));

                    return plan.gives(recipe.getRemainingItems(input(grid)));
                }
            }

            return Plan.no(no);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            var altar = job.machine(AwakeningAltarTileEntity.class);

            if (!altar.isActive())
                altar.activate();

            return job.olderThan(LONG) ? STRUCTURE : null;
        }
    }
}
