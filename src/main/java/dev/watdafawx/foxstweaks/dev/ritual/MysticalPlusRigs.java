package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import com.blakebr0.mysticalagriculture.crafting.recipe.InfusionRecipe;
import com.blakebr0.mysticalagriculture.init.ModRecipeTypes;
import com.dragon.mysticalagricultureplus.ModRecipeSerializers;
import com.dragon.mysticalagricultureplus.ritual.GrandInfusionRecipe;
import com.dragon.mysticalagricultureplus.fe.FeInfusionRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Mystical Agriculture Plus: more recipes for Mystical Agriculture's altar. */
public final class MysticalPlusRigs {
    private MysticalPlusRigs() {
    }

    public static List<RitualRig> all() {
        return List.of(new Grand(false), new Grand(true), new Special(false), new Special(true));
    }

    private static final class Grand extends RitualRig {
        private final boolean blocks;

        private Grand(boolean blocks) {
            super("Mystical Agriculture Plus grand infusion" + (blocks ? " with blocks" : ""));
            this.blocks = blocks;
        }

        private GrandInfusionRecipe recipe(ServerLevel level) {
            // The mod's own one belongs to its hardest difficulty.
            if (blocks)
                return (GrandInfusionRecipe) recipe(level, "grand", "{'type':'mysticalagricultureplus:grand_infusion','input':{'item':'minecraft:gold_ingot'},'pattern':['D   D','     ','  @  ','     ','S   S'],"
                        + "'key':{'D':{'item':'minecraft:diamond'},'S':{'item':'minecraft:stick'}},'energy':1000000,'result':{'id':'minecraft:emerald'},"
                        + "'blocks':[{'x':0,'z':-2,'block':'minecraft:gold_block'},{'x':0,'z':2,'block':'minecraft:oak_log'}]}");

            return first(level.getRecipeManager().getAllRecipesFor(ModRecipeSerializers.GRAND_INFUSION_TYPE.get()).stream().map(RecipeHolder::value),
                    recipe -> recipe.blocks().isEmpty() && !recipe.laserOnly() && recipe.energy() < 1000000000L
                            && exist(Stream.concat(Stream.of(recipe.input()), recipe.cells().stream().map(GrandInfusionRecipe.Cell::ingredient))), name);
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "mysticalagriculture:infusion_altar");
            recipe(level).cells().forEach(cell -> put(level, pos.offset(cell.dx(), 0, cell.dz()), "mysticalagriculture:infusion_pedestal"));
        }

        @Override
        public boolean starves() {
            return blocks;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            var power = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, Direction.DOWN);

            if (power != null)
                power.receiveEnergy(Integer.MAX_VALUE, false);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = recipe(level);
            var around = firsts(recipe.cells().stream().map(GrandInfusionRecipe.Cell::ingredient));
            var in = Stream.of(around.stream(), recipe.blocks().stream().map(cell -> new ItemStack(cell.block())), firsts(Stream.of(recipe.input())).stream()).flatMap(all -> all).toList();
            return wanted(in, recipe.resultFor(in.getLast(), around, level.registryAccess()));
        }

        /** The mod takes everything off the pedestals as it begins, and drops it when it is broken off. */
        @Override
        public int middle() {
            return 40;
        }

        @Override
        public void more(RitualLane lane) {
            if (blocks)
                return;

            BooleanSupplier begun = () -> lane.running() && lane.places().stream().allMatch(at -> lane.in(at).isEmpty());

            // The mod drops the result then. In one tick, as the job must not take the new altar for the old one after a restart.
            lane.begin(this);
            lane.when(1000, begun);
            lane.at(40, () -> {
                lane.breaks(lane.pos());
                put(lane.level(), lane.pos(), "mysticalagriculture:infusion_altar");
                lane.note("placed again " + lane.now());
            });
            lane.at(400, () -> {
            });
            lane.settled("the altar broken and placed again", true, 0);

            lane.begin(this);
            lane.when(1000, () -> {
                // At once: the job looks at it every five ticks, and before that it knows nothing of the beginning.
                if (!begun.getAsBoolean())
                    return false;

                lane.note("begun in tick " + lane.level().getGameTime() % 5 + " of 5");
                lane.restart();
                return true;
            });
            lane.settled("saved the moment it began", true, 0);

            lane.begin(this);
            lane.when(1000, begun);
            lane.at(40, () -> lane.breaks(lane.places().getLast()));
            lane.settled("an emptied pedestal broken", true, 0);

            BlockPos[] on = new BlockPos[1];
            lane.begin(this);
            lane.when(1000, begun);
            lane.at(40, () -> {
                on[0] = lane.places().getLast();
                lane.put(on[0], 0, new ItemStack(Items.NETHERITE_HOE));
            });
            lane.settled("an item laid on an emptied pedestal", true, 0);
            lane.at(1, () -> lane.check("that item is still there", lane.in(on[0]).stream().anyMatch(stack -> stack.is(Items.NETHERITE_HOE)), lane.in(on[0])));
        }
    }

    /** Seeds of power or of a mob in a cage, whose result depends on what was laid down. Those that copy a seed are nothing AE2 could plan. */
    private static class Special extends RitualRig {
        private final boolean cage;

        private Special(boolean cage) {
            super("Mystical Agriculture Plus " + (cage ? "cage" : "FE") + " infusion");
            this.cage = cage;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            MysticalRigs.altar(level, pos);
        }

        @Override
        public boolean starves() {
            return !cage;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            var power = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, Direction.DOWN);

            if (power != null)
                power.receiveEnergy(Integer.MAX_VALUE, false);
        }

        @Override
        public void more(RitualLane lane) {
            if (!cage || !also().isEmpty())
                return;

            lane.refused(new Special(true) {
                @Override
                public List<ItemStack> also() {
                    return List.of(new ItemStack(Items.DIAMOND));
                }
            }, "a pattern that also promises what this does not make");
            lane.add(new Special(true) {
                @Override
                public List<ItemStack> also() {
                    return List.of(new ItemStack(Items.BUCKET));
                }
            });
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            // Those of the mod want a caged bee; what matters is that the cage stays, as this bucket does.
            if (cage)
                return wanted(List.of(new ItemStack(Items.MILK_BUCKET), new ItemStack(Items.STICK), new ItemStack(Items.IRON_INGOT)),
                        recipe(level, "cage", "{'type':'mysticalagricultureplus:cage_infusion','input':{'item':'minecraft:iron_ingot'},'ingredients':[{'item':'minecraft:milk_bucket'},"
                                + "{'item':'minecraft:stick'}],'result':{'id':'minecraft:emerald'}}").getResultItem(level.registryAccess()), new ItemStack(Items.BUCKET));

            var recipe = (InfusionRecipe) first(level.getRecipeManager().getAllRecipesFor(ModRecipeTypes.INFUSION.get()).stream().map(RecipeHolder::value),
                    one -> one instanceof FeInfusionRecipe fe && fe.seeds() == 0 && exist(one.getIngredients().stream().filter(in -> !in.isEmpty())), name);
            var order = firsts(Stream.concat(Stream.of(recipe.getAltarIngredient()), recipe.getIngredients().stream().filter(in -> !in.isEmpty() && in != recipe.getAltarIngredient())));
            var grid = new java.util.ArrayList<>(order);

            while (grid.size() < 9)
                grid.add(ItemStack.EMPTY);

            return wanted(order.reversed(), recipe.assemble(CraftingInput.of(3, 3, grid), level.registryAccess()));
        }
    }
}
