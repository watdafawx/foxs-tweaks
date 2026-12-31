package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.stal111.forbidden_arcanus.common.block.entity.PedestalBlockEntity;
import com.stal111.forbidden_arcanus.common.block.HephaestusForgeBlock;
import com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity;
import com.stal111.forbidden_arcanus.common.block.pedestal.effect.PedestalEffectTrigger;
import com.stal111.forbidden_arcanus.core.init.ModBlockEntities;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Forbidden and Arcanus' Hephaestus forge with pedestals around it. The result takes the place of the main item in the forge. */
final class ArcanusRituals implements Ritual {
    /** The forge's slot for the main item, and how far away a pedestal looks for its forge. */
    private static final int MAIN = 4, REACH = 4;

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, ModBlockEntities.HEPHAESTUS_FORGE.get(), new ArcanusRituals());
    }

    @Override
    public @Nullable ItemStack get(ServerLevel level, BlockPos pos, int slot) {
        var block = level.getBlockEntity(pos);
        return block instanceof HephaestusForgeBlockEntity forge ? forge.getStack(slot) : block instanceof PedestalBlockEntity pedestal ? pedestal.getStack() : null;
    }

    @Override
    public void set(ServerLevel level, BlockPos pos, int slot, ItemStack stack) {
        if (level.getBlockEntity(pos) instanceof PedestalBlockEntity pedestal)
            pedestal.setStack(stack, null, stack.isEmpty() ? PedestalEffectTrigger.PLAYER_REMOVE_ITEM : PedestalEffectTrigger.PLAYER_PLACE_ITEM);
        else
            ((HephaestusForgeBlockEntity) level.getBlockEntity(pos)).setStack(slot, stack);
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var forge = (HephaestusForgeBlockEntity) level.getBlockEntity(pos);

        // Without its floor the forge knows of no pedestal.
        if (!forge.getBlockState().getValue(HephaestusForgeBlock.ACTIVATED))
            return Plan.no(STRUCTURE);

        if (!forge.getStack(MAIN).isEmpty() || forge.getRitualManager().isRitualActive())
            return Plan.no(OCCUPIED);

        List<BlockPos> pedestals = new ArrayList<>();

        for (var at : BlockPos.betweenClosed(pos.offset(-REACH, -REACH, -REACH), pos.offset(REACH, REACH, REACH)))
            if (at.distSqr(pos) <= REACH * REACH && level.getBlockEntity(at) instanceof PedestalBlockEntity pedestal) {
                if (pedestal.hasStack())
                    return Plan.no(OCCUPIED);

                pedestals.add(at.immutable());
            }

        var singles = Match.singles(inputs);
        var no = NO_RECIPE;

        for (var holder : level.registryAccess().registryOrThrow(FARegistries.RITUAL).holders().toList()) {
            var ritual = holder.value();
            List<Predicate<ItemStack>> wants = new ArrayList<>();
            wants.add(ritual.mainIngredient());

            for (var input : ritual.inputs())
                for (var i = 0; i < input.amount(); i++)
                    wants.add(input.ingredient());

            var order = Match.assign(singles, wants);

            if (order == null)
                continue;

            if (!Match.makes(ritual.result().getResultItem(order.getFirst()), wanted))
                no = OTHER_RESULT;
            else if (order.size() - 1 > pedestals.size())
                return Plan.no(Ritual.pedestals(order.size() - 1));
            else
                return Plan.ring(holder.key().location(), pos, MAIN, pedestals, order);
        }

        return Plan.no(no);
    }

    /** It goes by itself once started, which wants the four essences, the right tier and enhancers. */
    @Override
    public @Nullable Component run(RitualJob job) {
        var forge = job.machine(HephaestusForgeBlockEntity.class);
        var rituals = forge.getRitualManager();

        if (rituals.isRitualActive())
            return null;

        if (!forge.getBlockState().getValue(HephaestusForgeBlock.ACTIVATED))
            return STRUCTURE;

        var ready = rituals.getValidRitual().filter(ritual -> ritual.unwrapKey().orElseThrow().location().equals(job.recipe)).isPresent();
        return ready && rituals.startRitual(FakePlayerFactory.getMinecraft(job.level), forge.getEssenceManager().getStorage()) ? null : Ritual.text("essence");
    }

    @Override
    public boolean working(RitualJob job) {
        return job.machine(HephaestusForgeBlockEntity.class).getRitualManager().isRitualActive();
    }

    /**
     * When it fails because an item was taken away, the mod throws the main item out and leaves it in the forge as well. The one that was thrown
     * out is ours by then, so the other goes.
     */
    @Override
    public void watch(RitualJob job) {
        if (!job.caught.isEmpty() && !working(job) && ItemStack.matches(get(job.level, job.pos, MAIN), job.places.getFirst().stack()))
            set(job.level, job.pos, MAIN, ItemStack.EMPTY);
    }

    /** A failed ritual throws out the main item; the mod destroys the others. */
    @Override
    public boolean catches(RitualJob job, ItemEntity item) {
        return item.position().distanceToSqr(job.pos.above().getBottomCenter()) < 0.25 && ItemStack.isSameItemSameComponents(item.getItem(), job.places.getFirst().stack());
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        return job.caught.isEmpty() ? job.madeIfReplaced(this) : List.of();
    }
}
