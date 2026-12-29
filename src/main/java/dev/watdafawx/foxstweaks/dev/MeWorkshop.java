package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.blockentity.networking.WirelessAccessPointBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;

/**
 * For checks: a real, powered ME network that crafts. An interface, a drive, power and a pattern provider in a row, an access point and a
 * molecular assembler before them, two crafting CPUs and a chest on top. Processing patterns push into the chest, and nothing comes back
 * before {@link #work} says so: with that a job runs as long as a check wants it to. Only loaded with AE2.
 */
public final class MeWorkshop {
    public final BlockPos face, point, cpuA, cpuB, machine;
    private final ServerLevel level;
    private final BlockPos drive, power, provider, assembler;

    public MeWorkshop(ServerLevel level, BlockPos at) {
        this.level = level;
        face = at;
        drive = at.east();
        power = at.east(2);
        provider = at.east(3);
        point = power.south();
        assembler = provider.south();
        cpuA = face.above();
        cpuB = power.above();
        machine = provider.above();
    }

    public void build() {
        for (var pos : List.of(face, drive, power, provider, point, assembler, cpuA, cpuB, machine))
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());

        set(face, AEBlocks.INTERFACE.block());
        set(drive, AEBlocks.DRIVE.block());
        power(true);
        set(provider, AEBlocks.PATTERN_PROVIDER.block());
        set(assembler, AEBlocks.MOLECULAR_ASSEMBLER.block());
        set(machine, Blocks.CHEST);
        point(true);
        cpus(true);
        var cells = ((DriveBlockEntity) level.getBlockEntity(drive)).getInternalInventory();
        cells.addItems(AEItems.ITEM_CELL_64K.stack());
        cells.addItems(AEItems.FLUID_CELL_64K.stack());
    }

    private void set(BlockPos pos, Block block) {
        level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    public void power(boolean on) {
        set(power, on ? AEBlocks.CREATIVE_ENERGY_CELL.block() : Blocks.AIR);
    }

    public void point(boolean there) {
        level.setBlockAndUpdate(point, there ? AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH)
                : Blocks.AIR.defaultBlockState());
    }

    public void cpus(boolean there) {
        set(cpuA, there ? AEBlocks.CRAFTING_STORAGE_64K.block() : Blocks.AIR);
        set(cpuB, there ? AEBlocks.CRAFTING_STORAGE_64K.block() : Blocks.AIR);
    }

    private IGrid grid() {
        return level.getBlockEntity(face) instanceof InterfaceBlockEntity be ? be.getMainNode().getGrid() : null;
    }

    /** Everything is on and is one network. */
    public boolean ready() {
        var grid = grid();
        return grid != null && ((InterfaceBlockEntity) level.getBlockEntity(face)).getMainNode().isActive()
                && level.getBlockEntity(point) instanceof WirelessAccessPointBlockEntity p && p.isActive() && p.getGrid() == grid
                && grid.getCraftingService().getCpus().size() == 2 && level.getBlockEntity(provider) instanceof PatternProviderBlockEntity be && be.getMainNode().isActive();
    }

    // ---- patterns

    /** What the provider knows, and nothing else. */
    public void patterns(ItemStack... all) {
        var slots = ((PatternProviderBlockEntity) level.getBlockEntity(provider)).getLogic().getPatternInv();

        for (var i = 0; i < slots.size(); i++)
            slots.setItemDirect(i, i < all.length ? all[i] : ItemStack.EMPTY);
    }

    public boolean knows(Item item) {
        return grid().getCraftingService().isCraftable(AEItemKey.of(item));
    }

    public static ItemStack process(Item in, int count, Item out, int made) {
        return PatternDetailsHelper.encodeProcessingPattern(List.of(new GenericStack(AEItemKey.of(in), count)), List.of(new GenericStack(AEItemKey.of(out), made)));
    }

    public static ItemStack process(Item in, int count, Fluid out, int made) {
        return PatternDetailsHelper.encodeProcessingPattern(List.of(new GenericStack(AEItemKey.of(in), count)), List.of(new GenericStack(AEFluidKey.of(out), made)));
    }

    /** A pattern for the assembler, with the recipe of that id laid out in nine slots. */
    @SuppressWarnings("unchecked")
    public ItemStack craft(String recipe, Item... grid) {
        var holder = (RecipeHolder<CraftingRecipe>) level.getRecipeManager().byKey(ResourceLocation.parse(recipe)).orElseThrow();
        var in = Arrays.stream(grid).map(item -> item == null ? ItemStack.EMPTY : new ItemStack(item)).toArray(ItemStack[]::new);
        var out = holder.value().assemble(CraftingInput.of(3, 3, List.of(in)), level.registryAccess());
        return PatternDetailsHelper.encodeCraftingPattern(holder, in, out, false, false);
    }

    // ---- what is in it

    public long count(Item item) {
        return count(AEItemKey.of(item));
    }

    public long count(Fluid fluid) {
        return count(AEFluidKey.of(fluid));
    }

    private long count(AEKey key) {
        return grid().getStorageService().getInventory().getAvailableStacks().get(key);
    }

    /** Puts in or takes out until there is exactly so much. */
    public void hold(Item item, long amount) {
        var key = AEItemKey.of(item);
        var there = count(key);
        var storage = grid().getStorageService().getInventory();

        if (there < amount)
            storage.insert(key, amount - there, Actionable.MODULATE, IActionSource.empty());
        else
            storage.extract(key, there - amount, Actionable.MODULATE, IActionSource.empty());
    }

    // ---- power, with Applied Flux

    public void fluxCell() {
        ((DriveBlockEntity) level.getBlockEntity(drive)).getInternalInventory().addItems(MeFluxCells.cell());
    }

    public void holdPower(long amount) {
        grid().getStorageService().getInventory().insert(MeFluxCells.key(), amount - storedPower(), Actionable.MODULATE, IActionSource.empty());
    }

    public long storedPower() {
        return grid().getStorageService().getInventory().extract(MeFluxCells.key(), Long.MAX_VALUE, Actionable.SIMULATE, IActionSource.empty());
    }

    // ---- jobs

    /** How much of that the running jobs still wait for. */
    public long awaited(Item item) {
        return grid().getCraftingService().getRequestedAmount(AEItemKey.of(item));
    }

    public long awaited(Fluid fluid) {
        return grid().getCraftingService().getRequestedAmount(AEFluidKey.of(fluid));
    }

    public int busy() {
        return (int) grid().getCraftingService().getCpus().stream().filter(c -> c.isBusy()).count();
    }

    /** What the chest got as ingredients. */
    public int pushed(Item item) {
        return ((Container) level.getBlockEntity(machine)).countItem(item);
    }

    /** The machine makes what is asked of it from what lies in the chest: so many of the one for one of the other. Returns how many it made. */
    public int work(Item in, Item out) {
        return work(in, AEItemKey.of(out), 1);
    }

    public int work(Item in, Fluid out, int made) {
        return work(in, AEFluidKey.of(out), made);
    }

    private int work(Item in, AEKey out, int made) {
        var chest = (Container) level.getBlockEntity(machine);
        var done = chest.countItem(in);
        chest.clearContent();

        if (done > 0)
            grid().getStorageService().getInventory().insert(out, (long) done * made, Actionable.MODULATE, IActionSource.empty());

        return done;
    }

    /** As the button in the crafting status screen. What the CPUs hold goes back into the storage. */
    public void cancelJobs() {
        for (var pos : List.of(cpuA, cpuB))
            if (level.getBlockEntity(pos) instanceof CraftingBlockEntity be && be.getCluster() != null)
                be.getCluster().cancelJob();
    }

    private IActionSource self() {
        return IActionSource.ofMachine((InterfaceBlockEntity) level.getBlockEntity(face));
    }

    /** Both CPUs work on something else, which ends with {@link #cancelJobs}. */
    public void occupy(Item what) {
        var service = grid().getCraftingService();
        // Asked for on another thread, which finds no block entities.
        var self = self();
        var plans = new ArrayList<java.util.concurrent.Future<appeng.api.networking.crafting.ICraftingPlan>>();

        for (var i = 0; i < 2; i++)
            plans.add(service.beginCraftingCalculation(level, () -> self, AEItemKey.of(what), 1, appeng.api.networking.crafting.CalculationStrategy.REPORT_MISSING_ITEMS));

        occupying = plans;
    }

    private List<java.util.concurrent.Future<appeng.api.networking.crafting.ICraftingPlan>> occupying = List.of();

    /** Once per tick after {@link #occupy}: true when both are busy. */
    public boolean occupied() {
        for (var plan : List.copyOf(occupying))
            if (plan.isDone())
                try {
                    var answer = grid().getCraftingService().submitJob(plan.get(), null, null, false, self());

                    if (!answer.successful())
                        throw new IllegalStateException("refused: " + answer.errorCode() + ", missing " + plan.get().missingItems().keySet());

                    occupying.remove(plan);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }

        return occupying.isEmpty() && busy() == 2;
    }
}
