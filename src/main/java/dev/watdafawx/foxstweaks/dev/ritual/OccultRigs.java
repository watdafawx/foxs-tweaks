package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.klikli_dev.occultism.common.ritual.CraftRitual;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import com.klikli_dev.occultism.registry.OccultismRecipes;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.ReformationTargetPedestalBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.SulfuricFluxEmitterBlockEntity;
import com.klikli_dev.theurgy.content.apparatus.reformationarray.SulfuricFluxEmitterSelectedPoint;
import com.klikli_dev.theurgy.content.recipe.ReformationRecipe;
import com.klikli_dev.theurgy.registry.RecipeTypeRegistry;
import com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity;
import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.Ritual;
import com.stal111.forbidden_arcanus.common.block.entity.forge.essence.EssenceType;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Occultism, Theurgy and Forbidden & Arcanus. Each class only loads when its mod is there. */
public final class OccultRigs {
    private OccultRigs() {
    }

    public static class Bowl extends RitualRig {
        public Bowl() {
            super("Occultism golden sacrificial bowl");
        }

        private RitualRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(OccultismRecipes.RITUAL_TYPE.get()).stream().map(one -> (RitualRecipe) one.value()),
                    one -> one.getRitual() instanceof CraftRitual && !one.requiresSacrifice() && !one.requiresItemUse() && one.getCondition() == null && one.getPentacle() != null
                            && exists(one.getActivationItem()) && exist(one.getIngredients().stream()) && one.getIngredients().size() <= 8 && one.getDuration() < 400
                            && one.getActivationItem().getItems()[0].getComponentsPatch().isEmpty(), name);
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            for (var at : BlockPos.betweenClosed(pos.offset(-8, -1, -8), pos.offset(8, -1, 8)))
                put(level, at.immutable(), "minecraft:stone");

            recipe(level).getPentacle().place(level, pos, Rotation.NONE);
            put(level, pos, "occultism:golden_sacrificial_bowl");
            var bowls = 0;

            for (var at : BlockPos.betweenClosed(pos.offset(-7, 0, -7), pos.offset(7, 0, 7)))
                if (bowls < 8 && level.getBlockState(at).isAir()) {
                    put(level, at.immutable(), block("occultism:sacrificial_bowl").defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
                    bowls++;
                }
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            return wanted(firsts(Stream.concat(recipe.getIngredients().stream(), Stream.of(recipe.getActivationItem()))), recipe.getResultItem(level.registryAccess()));
        }

        /** By then it has taken the first items out of their bowls. */
        @Override
        public int middle() {
            return 120;
        }

        @Override
        public int ticks() {
            return 12000;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(this);
            lane.at(40, lane::removeProvider);
            lane.settled("without its provider", true, 0);

            lane.begin(this);
            lane.when(4000, () -> lane.places().stream().skip(1).anyMatch(at -> lane.in(at).isEmpty()));
            lane.at(1, () -> lane.breaks(lane.places().stream().skip(1).filter(at -> lane.in(at).isEmpty()).findFirst().orElseThrow()));
            lane.settled("an emptied bowl broken", true, 0);

            // Beside the bowl, over it, and on its edge.
            List<ItemEntity> dropped = new ArrayList<>();
            lane.begin(this);
            lane.at(40, () -> {
                dropped.clear();
                var centre = lane.pos().getCenter();

                for (var stack : List.of(lane.wanted().in().getFirst(), lane.wanted().out()))
                    for (var away : List.of(new Vec3(0.9, 0, 0), new Vec3(0, 1.2, 0), new Vec3(0.55, 0.3, 0.2), new Vec3(0.1, 0.2, 0.1))) {
                        var item = new ItemEntity(lane.level(), centre.x + away.x, centre.y + away.y, centre.z + away.z, stack.copyWithCount(1), 0, 0, 0);

                        // The last lies where the mod's own things do, but a player threw it.
                        if (away.y == 0.2)
                            item.setThrower(FakePlayerFactory.getMinecraft(lane.level()));

                        lane.level().addFreshEntity(item);
                        dropped.add(item);
                    }
            });
            lane.at(1, () -> {
                lane.check("what a player drops beside it stays there", dropped.stream().allMatch(ItemEntity::isAlive) && dropped.stream().allMatch(item -> lane.level().getEntity(item.getId()) == item), dropped);
                dropped.forEach(ItemEntity::discard);
            });
            lane.settled("with things dropped beside it", true, 0);

            // The provider is over the bowl, so it hangs over that.
            var hanging = new Bowl() {
                @Override
                public void build(ServerLevel level, BlockPos pos) {
                    super.build(level, pos);
                    put(level, pos.above(2), block("occultism:sacrificial_bowl").defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN));
                }

                @Override
                public dev.watdafawx.foxstweaks.ritual.Ritual.Place blocker(ServerLevel level, BlockPos pos) {
                    return new dev.watdafawx.foxstweaks.ritual.Ritual.Place(pos.above(2), 0, new ItemStack(Items.DIRT));
                }
            };
            lane.refusedWith(hanging, "a ritual under a bowl that still has an old result", level -> new dev.watdafawx.foxstweaks.ritual.Ritual.Place(lane.pos().above(2), 0, hanging.wanted(level).out()));
            lane.begin(hanging);
            lane.settled("with a bowl hanging over it", true, 0);
        }
    }

    public static final class Reformation extends RitualRig {
        public Reformation() {
            super("Theurgy reformation array");
        }

        private ReformationRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(RecipeTypeRegistry.REFORMATION.get()).stream().map(RecipeHolder::value),
                    one -> exists(one.getTarget()) && exist(one.getSources().stream().map(source -> source.ingredient())) && one.getMercuryFlux() <= 1000, name);
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, block("theurgy:sulfuric_flux_emitter").defaultBlockState());
            BlockPos target = pos.north(3), result = pos.north(5);
            List<BlockPos> sources = new ArrayList<>();

            for (var x = -3; x <= 3; x += 2)
                sources.add(pos.offset(x, 0, -4));

            put(level, target, "theurgy:reformation_target_pedestal");
            put(level, result, "theurgy:reformation_result_pedestal");
            sources.forEach(at -> put(level, at, "theurgy:reformation_source_pedestal"));
            var emitter = (SulfuricFluxEmitterBlockEntity) level.getBlockEntity(pos);
            emitter.setSelectedPoints(sources.stream().map(at -> new SulfuricFluxEmitterSelectedPoint(at, SulfuricFluxEmitterSelectedPoint.Type.SOURCE)).toList(),
                    new SulfuricFluxEmitterSelectedPoint(target, SulfuricFluxEmitterSelectedPoint.Type.TARGET),
                    new SulfuricFluxEmitterSelectedPoint(result, SulfuricFluxEmitterSelectedPoint.Type.RESULT));

            ((ReformationTargetPedestalBlockEntity) level.getBlockEntity(target)).inputInventory.setStackInSlot(0, recipe(level).getTarget().getItems()[0].copy());
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof SulfuricFluxEmitterBlockEntity emitter)
                emitter.mercuryFluxStorage.receiveEnergy(1000, false);
        }

        @Override
        public dev.watdafawx.foxstweaks.ritual.Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new dev.watdafawx.foxstweaks.ritual.Ritual.Place(pos.offset(3, 0, -4), 0, new ItemStack(Items.DIRT));
        }

        /** The target that lies there for good. */
        @Override
        public ItemStack stays(ServerLevel level) {
            return recipe(level).getTarget().getItems()[0].copy();
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            List<ItemStack> in = new ArrayList<>();
            recipe.getSources().forEach(source -> in.add(source.ingredient().getItems()[0].copyWithCount(source.count())));
            return wanted(in, recipe.getResult());
        }
    }

    public static final class HephaestusForge extends RitualRig {
        public HephaestusForge() {
            super("Forbidden & Arcanus Hephaestus forge");
        }

        /** What it remembers of its pedestals. */
        @Override
        public String note() {
            return "data_cache";
        }

        private static Ritual recipe(ServerLevel level) {
            return first(level.registryAccess().registryOrThrow(FARegistries.RITUAL).stream(), one -> one.requirements().enhancers().size() == 0 && one.requirements().tier().test(5)
                    && !one.result().getResultItem(new ItemStack(Items.STONE)).isEmpty() && exists(one.mainIngredient()) && exist(one.inputs().stream().map(in -> in.ingredient())), "Hephaestus forge");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            var floor = List.of("***PPP***", "*PPPAPPP*", "*PAPPPAP*", "PPPPCPPPP", "PAPCACPAP", "PPPPCPPPP", "*PAPPPAP*", "*PPPAPPP*", "***PPP***");

            for (var x = 0; x < 9; x++)
                for (var z = 0; z < 9; z++)
                    if (floor.get(x).charAt(z) != '*')
                        put(level, pos.offset(x - 4, -1, z - 4), switch (floor.get(x).charAt(z)) {
                            case 'A' -> "forbidden_arcanus:gilded_chiseled_polished_darkstone";
                            case 'C' -> "forbidden_arcanus:chiseled_arcane_polished_darkstone";
                            default -> "forbidden_arcanus:polished_darkstone";
                        });

            put(level, pos, "forbidden_arcanus:hephaestus_forge_tier_5");
            ring(pos, 2).forEach(at -> put(level, at, "forbidden_arcanus:darkstone_pedestal"));
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof HephaestusForgeBlockEntity forge && !forge.getRitualManager().isRitualActive())
                for (var essence : EssenceType.values())
                    forge.getEssenceManager().increaseEssence(essence, 1000000);
        }

        @Override
        public dev.watdafawx.foxstweaks.ritual.Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new dev.watdafawx.foxstweaks.ritual.Ritual.Place(ring(pos, 2).get(3), 0, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            List<ItemStack> in = new ArrayList<>();
            recipe.inputs().forEach(input -> in.add(input.ingredient().getItems()[0].copyWithCount(input.amount())));
            var main = recipe.mainIngredient().getItems()[0].copy();
            in.add(main);
            return wanted(in, recipe.result().getResultItem(main));
        }

        /** An interrupted ritual costs what lies on the pedestals; the main item is thrown out. */
        @Override
        public int loses(Wanted wanted) {
            return wanted.in().stream().mapToInt(ItemStack::getCount).sum() - 1;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(this);
            lane.at(40, () -> lane.breaks(lane.places().get(1)));
            lane.settledBut("a pedestal broken", wanted -> loses(wanted));

            lane.begin(this);
            lane.at(40, () -> lane.put(lane.places().get(1), 0, ItemStack.EMPTY));
            lane.settledBut("an item taken off a pedestal", wanted -> loses(wanted));

            lane.begin(this);
            lane.at(20, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }
}
