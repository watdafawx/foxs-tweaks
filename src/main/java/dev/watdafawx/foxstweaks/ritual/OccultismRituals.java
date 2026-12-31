package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.blockentity.SacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.ritual.CraftMinerSpiritRitual;
import com.klikli_dev.occultism.common.ritual.CraftRitual;
import com.klikli_dev.occultism.common.ritual.CraftWithSpiritNameRitual;
import com.klikli_dev.occultism.common.ritual.RepairRitual;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import com.klikli_dev.occultism.registry.OccultismBlockEntities;
import com.klikli_dev.occultism.registry.OccultismDataComponents;
import com.klikli_dev.occultism.registry.OccultismRecipes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Occultism's rituals that make an item, on a golden bowl in its pentacle. Those that summon something, or change an item in a way of their
 * own, have nothing a pattern could ask for. A ritual that wants a sacrifice, or an item used nearby, waits for it with everything in place.
 */
final class OccultismRituals implements Ritual {
    /** So far above the golden bowl one can hang. */
    private static final int HANGS = 3;

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, OccultismBlockEntities.GOLDEN_SACRIFICIAL_BOWL.get(), new OccultismRituals());
    }

    @Override
    public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
        return block instanceof SacrificialBowlBlockEntity bowl ? bowl.itemStackHandler : null;
    }

    /** What comes out, or empty when it is no item. */
    private static ItemStack makes(ServerLevel level, RitualRecipe recipe, ItemStack activation) {
        var ritual = recipe.getRitual();

        if (ritual instanceof RepairRitual) {
            var repaired = activation.copy();
            repaired.setDamageValue(0);
            return repaired;
        }

        var made = recipe.getResultItem(level.registryAccess()).copy();

        if (ritual instanceof CraftRitual)
            return made;

        if (ritual instanceof CraftMinerSpiritRitual)
            made.getItem().onCraftedBy(made, level, null);
        else if (!(ritual instanceof CraftWithSpiritNameRitual))
            return ItemStack.EMPTY;

        // Without a name the mod would make one up, and AE2 would wait for another.
        var name = activation.get(OccultismDataComponents.SPIRIT_NAME);
        return name == null ? ItemStack.EMPTY : withName(made, name);
    }

    private static ItemStack withName(ItemStack stack, String name) {
        stack.set(OccultismDataComponents.SPIRIT_NAME, name);
        return stack;
    }

    /** A bowl hanging over the golden one gets the result, if it is empty. */
    private static boolean hangs(BlockPos bowl, BlockPos golden, ServerLevel level) {
        var state = level.getBlockState(bowl);
        return bowl.getX() == golden.getX() && bowl.getZ() == golden.getZ() && bowl.getY() > golden.getY()
                && state.hasProperty(BlockStateProperties.FACING) && state.getValue(BlockStateProperties.FACING) == Direction.DOWN;
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var golden = (GoldenSacrificialBowlBlockEntity) level.getBlockEntity(pos);

        if (golden.getCurrentRitualRecipe() != null || !Ritual.free(golden.itemStackHandler))
            return Plan.no(OCCUPIED);

        var singles = Match.singles(inputs);
        var no = NO_RECIPE;

        for (var one : level.getRecipeManager().getAllRecipesFor(OccultismRecipes.RITUAL_TYPE.get())) {
            var holder = (RecipeHolder<RitualRecipe>) one;
            var recipe = holder.value();

            if (!(recipe.getRitual() instanceof RepairRitual) && !recipe.getResultItem(level.registryAccess()).is(wanted.getItem()))
                continue;

            List<Predicate<ItemStack>> wants = new ArrayList<>();
            wants.add(recipe.getActivationItem());
            wants.addAll(recipe.getIngredients());
            var order = Match.assign(singles, wants);

            if (order == null)
                continue;

            if (!Match.makes(makes(level, recipe, order.getFirst()), wanted)) {
                no = OTHER_RESULT;
                continue;
            }

            if (recipe.getPentacle() == null || recipe.getPentacle().validate(level, pos) == null) {
                no = Ritual.text("pentacle", Component.translatable("multiblock." + recipe.getPentacleId().toLanguageKey()));
                continue;
            }

            var bowls = recipe.getRitual().getSacrificialBowls(level, pos).stream().filter(bowl -> !hangs(bowl.getBlockPos(), pos, level)).toList();

            if (!bowls.stream().allMatch(bowl -> Ritual.free(bowl.itemStackHandler)))
                return Plan.no(OCCUPIED);

            if (bowls.size() < order.size() - 1)
                return Plan.no(Ritual.text("bowls", order.size() - 1));

            // The result could not be told from what lies in there.
            for (var up = 1; up <= HANGS; up++)
                if (hangs(pos.above(up), pos, level) && get(level, pos.above(up), 0) instanceof ItemStack there && !there.isEmpty())
                    return Plan.no(OCCUPIED);

            return Plan.ring(holder.id(), pos, 0, bowls.stream().map(BlockEntity::getBlockPos).toList(), order);
        }

        return Plan.no(no);
    }

    @Override
    @SuppressWarnings("unchecked")
    public @Nullable Component run(RitualJob job) {
        var golden = job.machine(GoldenSacrificialBowlBlockEntity.class);
        var holder = golden.getCurrentRitualRecipe();

        if (holder != null) {
            if (!golden.sacrificeFulfilled())
                return Ritual.text("sacrifice", Component.translatable(holder.value().getEntityToSacrificeDisplayName()));

            return golden.itemUseFulfilled() ? null
                    : Ritual.text("use_item", holder.value().getItemToUse().getItems().length == 0 ? "?" : holder.value().getItemToUse().getItems()[0].getHoverName());
        }

        // Everything still lies there: it has not begun yet, as some only do at the right time or place.
        if (golden.itemStackHandler.getStackInSlot(0).isEmpty() || !(job.level.getRecipeManager().byKey(job.recipe).orElse(null) instanceof RecipeHolder<?> found)
                || !(found.value() instanceof RitualRecipe recipe))
            return null;

        if (recipe.getPentacle().validate(job.level, job.pos) == null)
            return STRUCTURE;

        golden.startRitual(null, golden.itemStackHandler.getStackInSlot(0), (RecipeHolder<RitualRecipe>) found);
        return golden.getCurrentRitualRecipe() == null ? recipe.getCondition() == null ? STRUCTURE : recipe.getRitual().getConditionNotMetMessage(golden, null) : null;
    }

    @Override
    public boolean working(RitualJob job) {
        return job.machine(GoldenSacrificialBowlBlockEntity.class).getCurrentRitualRecipe() != null;
    }

    /**
     * The result jumps out of the very middle of the bowl. When it is interrupted everything it had used so far falls into the bowl's own block:
     * that is only ours as long as it is not lying in its place, nor caught already. What else lies about there is a player's.
     */
    @Override
    public boolean catches(RitualJob job, ItemEntity item) {
        var middle = job.pos.getBottomCenter();
        var stack = item.getItem();

        if (!working(job))
            return false;

        if (stack.is(job.wanted.getItem()) && item.position().distanceToSqr(middle.add(0, 0.75, 0)) < 1.0E-6)
            return true;

        if (!item.blockPosition().equals(job.pos))
            return false;

        var used = 0;

        for (var place : job.places)
            if (ItemStack.isSameItemSameComponents(place.stack(), stack) && !ours(job, place))
                used++;

        return used - job.caught.stream().filter(one -> ItemStack.isSameItemSameComponents(one, stack)).mapToInt(ItemStack::getCount).sum() >= stack.getCount();
    }

    private boolean ours(RitualJob job, Place place) {
        return !job.gone.get(job.places.indexOf(place)) && job.ours(this, place);
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        for (var up = 1; up <= HANGS && !working(job) && !job.gone.isEmpty(); up++)
            if (hangs(job.pos.above(up), job.pos, job.level)) {
                var there = get(job.level, job.pos.above(up), 0);

                if (there != null && there.is(job.wanted.getItem()))
                    return job.takeOut(this, job.pos.above(up), 0);
            }

        return job.madeIfCaught();
    }
}
