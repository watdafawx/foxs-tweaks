package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.stream.Stream;

import com.sammy.malum.common.block.curiosities.spirit_altar.SpiritAltarBlockEntity;
import com.sammy.malum.common.block.curiosities.spirit_crucible.SpiritCrucibleCoreBlockEntity;
import com.sammy.malum.common.recipe.SpiritFocusingRecipe;
import com.sammy.malum.common.recipe.SpiritInfusionRecipe;
import com.sammy.malum.core.systems.recipe.SpiritIngredient;
import com.sammy.malum.registry.common.recipe.MalumRecipeTypes;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** Malum. */
public final class MalumRigs {
    private MalumRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Altar(), new Crucible(), new Workbench(), new Well());
    }

    private static ItemStack stack(SizedIngredient of) {
        return of.ingredient().getItems()[0].copyWithCount(of.count());
    }

    private static final class Altar extends RitualRig {
        private Altar() {
            super("Malum spirit altar");
        }

        private SpiritInfusionRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.SPIRIT_INFUSION.get()).stream().map(RecipeHolder::value),
                    one -> one.extraInputs.size() > 1 && one.spirits.size() > 1 && !one.carryOverComponentData && one.result.getMaxStackSize() == 64 && one.result.getCount() < 9 && one.input.count() < 9
                            && exist(Stream.concat(Stream.of(one.input), one.extraInputs.stream()).map(SizedIngredient::ingredient)), name);
        }

        /** Stands at different heights and distances, as players have them. */
        private static List<BlockPos> stands(BlockPos pos) {
            var ring = ring(pos, 2);
            return List.of(ring.get(1), ring.get(3), ring.get(5), ring.get(7), pos.offset(4, 0, 0), pos.offset(-4, 1, 0));
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "malum:spirit_altar");
            stands(pos).forEach(at -> put(level, at, "malum:runewood_item_pedestal"));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            return wanted(Stream.of(recipe.extraInputs.stream().map(MalumRigs::stack), recipe.spirits.stream().map(SpiritIngredient::asItemStack), Stream.of(stack(recipe.input))).flatMap(all -> all).toList(), recipe.result);
        }

        @Override
        public int middle() {
            return 40;
        }

        private static List<BlockPos> stands(RitualLane lane, boolean full) {
            return lane.places().stream().filter(at -> !at.equals(lane.pos()) && lane.in(at).isEmpty() != full).toList();
        }

        /** The first stand is empty and the item of it is in the altar. */
        private void eaten(RitualLane lane) {
            lane.begin(this);
            lane.when(1000, () -> !stands(lane, false).isEmpty());
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(new Batch(this, 4));
            lane.settled("a pattern of 4 at once", true, 0);

            lane.begin(this);
            lane.at(40, () -> lane.breaks(stands(lane, true).getFirst()));
            lane.settled("a stand broken", false, 0);

            lane.begin(this);
            lane.at(40, lane::removeProvider);
            lane.settled("without its provider", true, 0);

            eaten(lane);
            lane.at(1, () -> lane.breaks(stands(lane, false).getFirst()));
            lane.settled("an emptied stand broken", true, 0);

            eaten(lane);
            lane.at(1, () -> lane.breaks(stands(lane, true).getFirst()));
            lane.settled("a stand broken after another was emptied", false, 0);

            eaten(lane);
            lane.at(1, () -> lane.breaks(lane.pos()));
            lane.settled("the altar broken after a stand was emptied", false, 0);

            // The mod keeps what it has taken inside then, and would never give it back.
            eaten(lane);
            lane.at(1, () -> {
                var full = stands(lane, true).getFirst();
                lane.restart();
                lane.breaks(full);
            });
            lane.settled("restarted and a stand broken after another was emptied", false, 0);
            lane.at(1, () -> lane.check("and nothing stays in the altar", lane.in(lane.pos()).isEmpty(), lane.in(lane.pos())));

            eaten(lane);
            lane.at(1, lane::restart);
            lane.settled("restarted after a stand was emptied", true, 0);

            // A spirit that is not in the recipe stops it, and what was taken comes out.
            eaten(lane);
            lane.at(1, () -> {
                var altar = (SpiritAltarBlockEntity) lane.level().getBlockEntity(lane.pos());
                altar.spiritInventory.setStackInSlot(0, ItemStack.EMPTY);
            });
            lane.settledBut("a spirit taken out after a stand was emptied", wanted -> 64);

            var own = new ItemStack[1];
            lane.begin(this);
            lane.at(40, () -> {
                var item = new ItemEntity(lane.level(), lane.pos().getX() + 0.5, lane.pos().getY() + 1.25, lane.pos().getZ() + 0.5, new ItemStack(Items.NETHERITE_HOE), 0, 0, 0);
                item.setThrower(FakePlayerFactory.getMinecraft(lane.level()));
                lane.check("what a player throws there is not caught", lane.level().addFreshEntity(item) && item.isAlive(), item);
                item.discard();
            });
            lane.settled("with an item thrown on it", true, 0);

            lane.refusedWith(this, "a ritual with one of its items on a stand near it", level -> new Ritual.Place(stands(lane.pos()).getLast(), 0, own(level, own)));
            nextTo(lane);
        }

        private ItemStack own(ServerLevel level, ItemStack[] own) {
            if (own[0] == null)
                own[0] = stack(recipe(level).extraInputs.getFirst()).copyWithCount(1);

            return own[0];
        }

        /** Both reach the same stands, and each takes what it finds there. */
        private void nextTo(RitualLane lane) {
            var second = new boolean[1];
            lane.begin(this);
            lane.at(20, () -> {
                var other = lane.pos().south(3);
                put(lane.level(), other, "malum:spirit_altar");
                second[0] = lane.push(other);
            });
            lane.settled("with a second altar at the same stands, which has to wait", true, 0);
            lane.at(1, () -> lane.check("the second altar takes nothing while the first one's items lie in its reach", !second[0], lane.now()));
        }
    }

    private static final class Crucible extends RitualRig {
        private Crucible() {
            super("Malum spirit crucible");
        }

        private SpiritFocusingRecipe recipe(ServerLevel level) {
            return first(level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.SPIRIT_FOCUSING.get()).stream().map(RecipeHolder::value), one -> one.spirits.size() > 1 && exists(one.input) && one.time < 1000, name);
        }

        /** The upper half has the slots too, but only the lower one is the machine. */
        @Override
        public Direction side() {
            return Direction.UP;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "malum:spirit_crucible");
            put(level, pos.above(), "malum:spirit_crucible_component");
        }

        @Override
        public boolean starves() {
            return true;
        }

        /** The impetus is taken out once the spirits are in. */
        @Override
        public void starve(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof SpiritCrucibleCoreBlockEntity crucible && !crucible.spiritInventory.getStackInSlot(0).isEmpty())
                crucible.inventory.setStackInSlot(0, ItemStack.EMPTY);
            else
                feed(level, pos);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof SpiritCrucibleCoreBlockEntity crucible && crucible.inventory.getStackInSlot(0).isEmpty())
                crucible.inventory.setStackInSlot(0, recipe(level).input.getItems()[0].copy());
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos, 1, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("malum:eldritch_spirit"))));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            return wanted(recipe.spirits.stream().map(SpiritIngredient::asItemStack).toList(), recipe.output);
        }

        @Override
        public int middle() {
            return 60;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(new Batch(this, 4));
            lane.settled("a pattern of 4 at once", true, 0);

            lane.begin(this);
            lane.at(60, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }

    private static final class Workbench extends RitualRig {
        private Workbench() {
            super("Malum runic workbench");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "malum:runic_workbench");
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(MalumRecipeTypes.RUNEWORKING.get()).stream().map(RecipeHolder::value),
                    one -> exist(Stream.of(one.input.ingredient(), one.secondaryInput.ingredient())), name);
            return wanted(List.of(stack(recipe.secondaryInput), stack(recipe.input)), recipe.output);
        }

        /** It works for one second. */
        @Override
        public int middle() {
            return 8;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(this);
            lane.at(8, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }

    private static final class Well extends RitualRig {
        private Well() {
            super("Malum weeping well");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "malum:void_conduit");
        }

        /** There are no slots. What a player throws in goes its own way. */
        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return null;
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            return wanted(List.of(new ItemStack(Items.BLAZE_POWDER, 5)), new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("malum:auric_embers")), 5));
        }

        @Override
        public int middle() {
            return 40;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(this);
            lane.at(20, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }
}
