package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.brandon3055.brandonscore.api.TechLevel;
import com.brandon3055.draconicevolution.api.DraconicAPI;
import com.brandon3055.draconicevolution.api.crafting.IFusionInjector;
import com.brandon3055.draconicevolution.api.crafting.IFusionInventory;
import com.brandon3055.draconicevolution.api.crafting.StackIngredient;
import com.brandon3055.draconicevolution.blocks.tileentity.TileFusionCraftingCore;
import com.brandon3055.draconicevolution.blocks.tileentity.TileFusionCraftingInjector;
import com.brandon3055.draconicevolution.init.DEContent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/** Draconic Evolution's fusion crafting: a core with a catalyst, and an ingredient in each of the injectors that aim at it. */
final class DraconicRituals implements Ritual {
    private static final int CATALYST = 0, RESULT = 1;

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, DEContent.TILE_CRAFTING_CORE.get(), new DraconicRituals());
    }

    @Override
    public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
        return block instanceof TileFusionCraftingCore core ? core.itemHandler : block instanceof TileFusionCraftingInjector injector ? injector.itemHandler : null;
    }

    /** The core and its injectors as they will be, for what depends on the items: upgraded gear keeps what it had. */
    private record Laid(ItemStack catalyst, List<IFusionInjector> injectors) implements IFusionInventory {
        @Override
        public ItemStack getCatalystStack() {
            return catalyst;
        }

        @Override
        public ItemStack getOutputStack() {
            return ItemStack.EMPTY;
        }

        @Override
        public void setCatalystStack(ItemStack stack) {
        }

        @Override
        public void setOutputStack(ItemStack stack) {
        }

        @Override
        public List<IFusionInjector> getInjectors() {
            return injectors;
        }

        @Override
        public TechLevel getMinimumTier() {
            return TechLevel.CHAOTIC;
        }

        @Override
        public ItemStack getItem(int slot) {
            return slot == 0 ? catalyst : injectors.get(slot - 1).getInjectorStack();
        }

        @Override
        public int size() {
            return 1 + injectors.size();
        }
    }

    private record Holds(ItemStack stack) implements IFusionInjector {
        @Override
        public TechLevel getInjectorTier() {
            return TechLevel.CHAOTIC;
        }

        @Override
        public ItemStack getInjectorStack() {
            return stack;
        }

        @Override
        public void setInjectorStack(ItemStack stack) {
        }

        @Override
        public long getInjectorEnergy() {
            return 0;
        }

        @Override
        public void setInjectorEnergy(long energy) {
        }

        @Override
        public void setEnergyRequirement(long energy, long rate) {
        }

        @Override
        public long getEnergyRequirement() {
            return 0;
        }

        @Override
        public boolean validate() {
            return true;
        }
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var core = (TileFusionCraftingCore) level.getBlockEntity(pos);
        var no = NO_RECIPE;

        for (var holder : level.getRecipeManager().getAllRecipesFor(DraconicAPI.FUSION_RECIPE_TYPE.get())) {
            var recipe = holder.value();

            if (!recipe.getResultItem(level.registryAccess()).is(wanted.getItem()))
                continue;

            var needed = recipe.getCatalyst().getCustomIngredient() instanceof StackIngredient stack ? stack.getCount() : 1;
            List<Match.Want> wants = new ArrayList<>();
            wants.add(new Match.Want(recipe.getCatalyst(), needed));
            recipe.fusionIngredients().forEach(want -> wants.add(new Match.Want(want.get(), 1)));
            var order = Match.stacks(inputs, wants);

            if (order == null)
                continue;

            var laid = new Laid(order.getFirst().copy(), order.stream().skip(1).<IFusionInjector>map(stack -> new Holds(stack.copy())).toList());

            if (!Match.makes(recipe.assemble(laid, level.registryAccess()), wanted)) {
                no = OTHER_RESULT;
                continue;
            }

            if (core.isCrafting() || !Ritual.free(core.itemHandler))
                return Plan.no(OCCUPIED);

            core.updateInjectors();
            var injectors = core.getInjectors();

            if (!injectors.stream().allMatch(injector -> injector.getInjectorStack().isEmpty()))
                return Plan.no(OCCUPIED);

            var fit = injectors.stream().filter(injector -> injector.getInjectorTier().index >= recipe.getRecipeTier().index).map(injector -> ((BlockEntity) injector).getBlockPos()).toList();

            if (fit.size() < order.size() - 1)
                return Plan.no(Ritual.text("injectors", order.size() - 1, recipe.getRecipeTier().getDisplayName()));

            List<ItemStack> stay = new ArrayList<>();

            for (var i = 0; i < recipe.fusionIngredients().size(); i++)
                if (!recipe.fusionIngredients().get(i).consume())
                    stay.add(order.get(1 + i));

            return Plan.ring(holder.id(), pos, CATALYST, fit, order).gives(stay);
        }

        return Plan.no(no);
    }

    @Override
    public @Nullable Component run(RitualJob job) {
        var core = job.machine(TileFusionCraftingCore.class);

        if (!core.isCrafting() && !core.getCatalystStack().isEmpty()) {
            core.startCraft();

            if (!core.isCrafting())
                return core.userStatus.get() == null ? STRUCTURE : core.userStatus.get();
        }

        return job.olderThan(60) && core.getInjectors().stream().anyMatch(injector -> !injector.getInjectorStack().isEmpty() && injector.getEnergyRequirement() > 0 && injector.getInjectorEnergy() == 0) ? POWER : null;
    }

    @Override
    public boolean working(RitualJob job) {
        return job.machine(TileFusionCraftingCore.class).isCrafting();
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        return job.takeOut(this, job.pos, RESULT);
    }
}
