package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.klikli_dev.theurgy.content.apparatus.reformationarray.ReformationResultPedestalBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.ReformationSourcePedestalBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.ReformationTargetPedestalBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.SulfuricFluxEmitterBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.SulfuricFluxEmitterSelectedPoint;
import com.klikli_dev.theurgy.content.recipe.ReformationRecipe;
import com.klikli_dev.theurgy.registry.BlockEntityRegistry;
import com.klikli_dev.theurgy.registry.RecipeTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Theurgy's reformation array: a sulfuric flux emitter, linked to pedestals for the sources, the target and the result. The target is not
 * used up and lies there for good. It could not come with the pattern: it is the very item that comes out, which AE2 plans no job for.
 */
final class TheurgyRituals implements Ritual {
    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, BlockEntityRegistry.SULFURIC_FLUX_EMITTER.get(), new TheurgyRituals());
    }

    /** What the emitter is linked to. It only tells when it is saved. */
    private record Array(List<BlockPos> sources, @Nullable BlockPos target, @Nullable BlockPos result) {
        static Array of(ServerLevel level, BlockPos pos) {
            var tag = level.getBlockEntity(pos).saveWithoutMetadata(level.registryAccess());
            var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var sources = SulfuricFluxEmitterSelectedPoint.LIST_CODEC.parse(ops, tag.get("sourcePedestals")).result().orElse(List.of());
            return new Array(sources.stream().map(SulfuricFluxEmitterSelectedPoint::getBlockPos).filter(at -> level.getBlockEntity(at) instanceof ReformationSourcePedestalBlockEntity).toList(),
                    point(level, tag, "targetPedestal"), point(level, tag, "resultPedestal"));
        }

        private static @Nullable BlockPos point(ServerLevel level, CompoundTag tag, String name) {
            return !tag.contains(name) ? null : SulfuricFluxEmitterSelectedPoint.CODEC.parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), tag.get(name)).result()
                    .map(SulfuricFluxEmitterSelectedPoint::getBlockPos).orElse(null);
        }
    }

    @Override
    public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
        return block instanceof ReformationSourcePedestalBlockEntity source ? source.inputInventory
                : block instanceof ReformationTargetPedestalBlockEntity target ? target.inputInventory
                : block instanceof ReformationResultPedestalBlockEntity result ? result.outputInventory : null;
    }

    @Override
    public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
        var no = NO_RECIPE;
        Array array = null;

        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeTypeRegistry.REFORMATION.get())) {
            var recipe = holder.value();

            if (!recipe.getResult().is(wanted.getItem()))
                continue;

            if (array == null)
                array = Array.of(level, pos);

            if (!((SulfuricFluxEmitterBlockEntity) level.getBlockEntity(pos)).isValidMultiblock() || array.target() == null || array.result() == null)
                return Plan.no(STRUCTURE);

            var there = get(level, array.target(), 0);
            List<Match.Want> wants = new ArrayList<>();
            recipe.getSources().forEach(source -> wants.add(new Match.Want(source.ingredient(), source.count())));
            var order = Match.stacks(inputs, wants);

            if (order == null)
                continue;

            if (there == null || !recipe.getTarget().test(there)) {
                no = Ritual.text("target", recipe.getResult().getHoverName());
                continue;
            }

            if (!Match.makes(recipe.getResult(), wanted)) {
                no = OTHER_RESULT;
                continue;
            }

            if (order.size() > array.sources().size())
                return Plan.no(Ritual.pedestals(order.size()));

            if (Stream.concat(array.sources().stream(), Stream.of(array.result())).anyMatch(at -> !get(level, at, 0).isEmpty()))
                return Plan.no(OCCUPIED);

            List<Place> places = new ArrayList<>();

            for (var i = 0; i < order.size(); i++)
                places.add(new Place(array.sources().get(i), 0, order.get(i)));

            return Plan.of(holder.id(), places);
        }

        return Plan.no(no);
    }

    @Override
    public @Nullable Component run(RitualJob job) {
        var emitter = job.machine(SulfuricFluxEmitterBlockEntity.class);

        if (!emitter.isValidMultiblock())
            return STRUCTURE;

        return job.level.getRecipeManager().byKey(job.recipe).orElse(null) != null && job.level.getRecipeManager().byKey(job.recipe).get().value() instanceof ReformationRecipe recipe
                && emitter.mercuryFluxStorage.getEnergyStored() < recipe.getMercuryFlux() ? Ritual.text("mercury") : null;
    }

    @Override
    public BlockPos centre(RitualJob job) {
        var target = Array.of(job.level, job.pos).target();
        return target == null ? job.pos : target;
    }

    @Override
    public @Nullable List<ItemStack> result(RitualJob job) {
        var from = Array.of(job.level, job.pos).result();
        return from == null ? null : job.takeOut(this, from, 0);
    }
}
