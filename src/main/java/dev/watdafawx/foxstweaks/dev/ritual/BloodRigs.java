package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.cyclops.evilcraft.RegistryEntries;
import org.cyclops.evilcraft.blockentity.BlockEntityEnvironmentalAccumulator;
import org.cyclops.evilcraft.blockentity.BlockEntitySanguinaryEnvironmentalAccumulator;
import org.cyclops.evilcraft.core.weather.WeatherType;

import com.breakinblocks.neovitae.common.blockentity.AraVitaeTile;
import com.breakinblocks.neovitae.common.blockentity.HellfireForgeBlockEntity;
import com.breakinblocks.neovitae.common.blockentity.TabulaVitaeBlockEntity;
import com.breakinblocks.neovitae.api.soul.AnimaTicket;
import com.breakinblocks.neovitae.common.datacomponent.Binding;
import com.breakinblocks.neovitae.common.datacomponent.NVDataComponents;
import com.breakinblocks.neovitae.common.recipe.NVRecipes;
import com.breakinblocks.neovitae.util.helper.AnimaHelper;
import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Neo Vitae and EvilCraft. Each nested class only loads when its mod is there. */
public final class BloodRigs {
    private BloodRigs() {
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow(() -> new IllegalStateException("no item " + id)));
    }

    public static final class NeoVitae {
        private NeoVitae() {
        }

        public static List<RitualRig> all() {
            return List.of(new Altar(), new Forge(), new Table());
        }
    }

    private static final class Altar extends RitualRig {
        private Altar() {
            super("Neo Vitae Ara Vitae");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "neovitae:ara_vitae");
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof AraVitaeTile altar)
                altar.addSacrificeEV(100000, false);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(NVRecipes.ARA_VITAE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> one.getMinTier() <= 1 && exists(one.getInput()) && !one.getResult().isEmpty() && one.getInput().getItems()[0].getComponentsPatch().isEmpty(), name);
            return wanted(firsts(Stream.of(recipe.getInput())), recipe.getResult());
        }

        @Override
        public void more(RitualLane lane) {
            lane.batch(this, 8);
        }
    }

    private static final class Forge extends RitualRig {
        private Forge() {
            super("Neo Vitae hellfire forge");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "neovitae:hellfire_forge");
            var gem = item("neovitae:spiritus_gem_grand");
            gem.set(NVDataComponents.SPIRITUS_AMOUNT.get(), 4096.0);
            ((HellfireForgeBlockEntity) level.getBlockEntity(pos)).inv.setStackInSlot(HellfireForgeBlockEntity.GEM_SLOT, gem);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(NVRecipes.HELLFIRE_FORGE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> one.getCraftingIngredients().size() > 2 && exist(one.getCraftingIngredients().stream()) && one.getOutput().getComponentsPatch().isEmpty(), name);
            return wanted(firsts(recipe.getCraftingIngredients().stream()), recipe.getOutput());
        }
    }

    private static final class Table extends RitualRig {
        private static final Binding OWNER = new Binding(UUID.nameUUIDFromBytes("check".getBytes()), "Check");

        private Table() {
            super("Neo Vitae Tabula Vitae");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            var block = block("neovitae:tabula_vitae");
            put(level, pos, block.defaultBlockState());
            block.setPlacedBy(level, pos, level.getBlockState(pos), null, ItemStack.EMPTY);
            var orb = item("neovitae:blood_orb_transcendent");
            orb.set(NVDataComponents.BINDING.get(), OWNER);
            ((TabulaVitaeBlockEntity) level.getBlockEntity(pos)).inv.setStackInSlot(TabulaVitaeBlockEntity.ORB_SLOT, orb);
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void starve(ServerLevel level, BlockPos pos) {
            AnimaHelper.getAnima(OWNER).set(AnimaTicket.create(0), 10000000);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            AnimaHelper.getAnima(OWNER).add(AnimaTicket.create(100000), 10000000);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(NVRecipes.TABULA_VITAE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> one.getInput().size() > 2 && exist(one.getInput().stream()) && one.getInput().stream().noneMatch(in -> in.getItems()[0].isDamageableItem()) && one.getOutput().getComponentsPatch().isEmpty(), name);
            var in = firsts(recipe.getInput().stream());
            return wanted(in, recipe.getOutput(), in.stream().map(ItemStack::getCraftingRemainingItem).filter(rest -> !rest.isEmpty()).toArray(ItemStack[]::new));
        }
    }

    public static final class EvilCraft {
        private EvilCraft() {
        }

        public static List<RitualRig> all() {
            return List.of(new Infuser(), new Accumulator(), new Sanguinary());
        }

        private static void fill(ServerLevel level, BlockPos pos) {
            var tank = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP);

            if (tank != null)
                tank.fill(new FluidStack(RegistryEntries.FLUID_BLOOD.get(), Integer.MAX_VALUE), IFluidHandler.FluidAction.EXECUTE);
        }
    }

    private static final class Infuser extends RitualRig {
        private Infuser() {
            super("EvilCraft blood infuser");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "evilcraft:blood_infuser");
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            EvilCraft.fill(level, pos);
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos, 1, new ItemStack(Items.STICK));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(RegistryEntries.RECIPETYPE_BLOOD_INFUSER.get()).stream().map(RecipeHolder::value),
                    one -> one.getInputTier().orElse(0) == 0 && one.getInputIngredient().filter(RitualRig::exists).isPresent() && one.getInputFluid().map(in -> in.getAmount() <= 10000).orElse(false)
                            && one.getInputIngredient().get().getItems()[0].getComponentsPatch().isEmpty(), name);
            return wanted(firsts(recipe.getInputIngredient().stream()), recipe.getOutputItemFirst());
        }

        @Override
        public void more(RitualLane lane) {
            lane.batch(this, 8);
        }
    }

    private static RitualRig.Wanted accumulated(ServerLevel level) {
        var recipe = RitualRig.first(level.getRecipeManager().getAllRecipesFor(RegistryEntries.RECIPETYPE_ENVIRONMENTAL_ACCUMULATOR.get()).stream(),
                one -> one.id().getPath().contains("inverted_potentia"), "environmental accumulator").value();
        var in = RitualRig.firsts(Stream.of(recipe.getInputIngredient()));
        return RitualRig.wanted(in, recipe.assemble(new org.cyclops.evilcraft.core.recipe.type.RecipeEnvironmentalAccumulator.InventoryDummy(in.getFirst()), level.registryAccess()));
    }

    /** Its result comes out above it and it rests a minute, so the provider is below. */
    private static final class Accumulator extends RitualRig {
        private Accumulator() {
            super("EvilCraft environmental accumulator");
        }

        @Override
        public Direction side() {
            return Direction.UP;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "evilcraft:environmental_accumulator");
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void starve(ServerLevel level, BlockPos pos) {
            WeatherType.CLEAR.activate(level);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof BlockEntityEnvironmentalAccumulator block && block.getState() == 0)
                WeatherType.LIGHTNING.activate(level);
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return null;
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            return accumulated(level);
        }

        /** What it works on is in it, and the mod does not drop that. */
        @Override
        public int loses(Wanted wanted) {
            return 1;
        }

        @Override
        public int ticks() {
            return 4000;
        }
    }

    private static final class Sanguinary extends RitualRig {
        private Sanguinary() {
            super("EvilCraft sanguinary environmental accumulator");
        }

        @Override
        public Direction side() {
            return Direction.UP;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "evilcraft:sanguinary_environmental_accumulator");
        }

        @Override
        public boolean starves() {
            return true;
        }

        @Override
        public void starve(ServerLevel level, BlockPos pos) {
            WeatherType.CLEAR.activate(level);
        }

        /** It says itself where it misses a tank. */
        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            WeatherType.LIGHTNING.activate(level);

            if (level.getBlockEntity(pos) instanceof BlockEntitySanguinaryEnvironmentalAccumulator block) {
                block.getVirtualTankChildren();

                for (var at : List.copyOf(block.getInvalidLocations())) {
                    put(level, at, "evilcraft:dark_tank");
                    EvilCraft.fill(level, at);
                }
            }
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos, 0, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            return accumulated(level);
        }
    }
}
