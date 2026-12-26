package dev.watdafawx.foxstweaks.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPart;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Dev-only headless check that runs a real job through every machine taking the Acceleration Card, with no card, a
 * turbo card and a warp card, and counts every item in and out ({@code build.bat runAccelAll}, game dir
 * {@code run-accel-all/} with every AE2 addon in {@code mods/}). Writes {@code foxstweaks-accel-all.txt}.
 */
public final class AccelAllCheck {
    private static final int START = 80;
    private static final int RUN_TICKS = 200;
    private static final long STOCK = 1_000_000;
    private static final Direction[] SIDES = { null, Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH,
            Direction.EAST, Direction.WEST };
    private static final String[] CARDS = { "none", "turbo", "warp" };
    /** Item feeders: ingredients per craft, then the output and how many a craft makes. */
    private static final Map<String, Recipe> RECIPES = new LinkedHashMap<>();

    static {
        recipe("ae2:inscriber", "ae2:printed_calculation_processor", 1, "ae2:calculation_processor_press*0@up",
                "ae2:certus_quartz_crystal*1#2");
        recipe("extendedae:ex_inscriber", "ae2:printed_calculation_processor", 1, "ae2:calculation_processor_press*0@up",
                "ae2:certus_quartz_crystal*1#2");
        for (String cutter : List.of("extendedae:circuit_cutter", "extendedae_plus:circuit_cutter_plus")) {
            recipe(cutter, "ae2:printed_calculation_processor", 4, "ae2:quartz_block*1");
        }
        for (String assembler : List.of("extendedae:crystal_assembler", "extendedae_plus:crystal_assembler_plus")) {
            recipe(assembler, "extendedae:active_formation_plane", 1, "ae2:formation_plane*1", "minecraft:piston*3",
                    "ae2:formation_core*2", "extendedae:ex_export_bus_part*1");
        }
        for (String chamber : List.of("advanced_ae:reaction_chamber", "appgen:genesis_synthesizer")) {
            recipe(chamber, "ae2:charged_certus_quartz_crystal", 64, "ae2:certus_quartz_crystal*64");
        }
        recipe("appgen:smelter", "minecraft:iron_ingot", 1, "minecraft:raw_iron*1");
        recipe("neoecoae:integrated_working_station", "", 0);
    }

    private record Recipe(String out, int outCount, List<String> in) {
    }

    private static void recipe(String machine, String out, int count, String... in) {
        RECIPES.put(machine, new Recipe(out, count, List.of(in)));
    }

    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Rig> RIGS = new ArrayList<>();
    private static int tick;

    private AccelAllCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            MinecraftServer server = event.getServer();
            tick++;
            try {
                step(server.overworld());
            } catch (Throwable t) {
                t.printStackTrace();
                REPORT.add("FAIL " + t);
                tick = START + RUN_TICKS + 1;
            }
            if (tick > START + RUN_TICKS) {
                finish(server);
            }
        });
    }

    private static void step(ServerLevel level) {
        if (tick == 20) {
            place(level);
        } else if (tick == START) {
            for (Rig rig : RIGS) {
                rig.guard("start", () -> rig.start());
            }
        } else if (tick > START && tick <= START + RUN_TICKS) {
            for (Rig rig : RIGS) {
                rig.guard("pump", () -> rig.pump());
                if (tick == START + 3) {
                    rig.guard("early", () -> rig.sample());
                }
            }
        }
    }

    private static void place(ServerLevel level) {
        Item speed = item("ae2:speed_card");
        int index = 0;
        for (Item machine : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(machine).toString();
            if (Upgrades.getMaxInstallable(speed, machine) <= 0
                    || Upgrades.getMaxInstallable(item("insaneae:warp_card"), machine) <= 0) {
                if (Upgrades.getMaxInstallable(speed, machine) > 0) {
                    REPORT.add("NOCARD " + id);
                }
                continue;
            }
            for (String card : CARDS) {
                BlockPos pos = new BlockPos(2 + (index % 12) * 6, 100, 2 + (index / 12) * 5);
                index++;
                level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
                level.setChunkForced((pos.getX() + 2) >> 4, pos.getZ() >> 4, true);
                level.setChunkForced((pos.getX() - 2) >> 4, pos.getZ() >> 4, true);
                Rig rig = new Rig(level, pos, id, machine, card);
                rig.guard("place", () -> rig.place());
                RIGS.add(rig);
            }
        }
    }

    private static final class Rig {
        final ServerLevel level;
        final BlockPos pos;
        final String id;
        final Item machine;
        final String card;
        String kind = "untested";
        String error;
        Object target;
        BlockEntity drive;
        long in;
        long out;
        long early = -1;
        final Map<Item, Long> fed = new LinkedHashMap<>();
        IPatternDetails pattern;
        Item patternIn;
        Item patternOut;
        int perCraftIn;
        int perCraftOut;

        Rig(ServerLevel level, BlockPos pos, String id, Item machine, String card) {
            this.level = level;
            this.pos = pos;
            this.id = id;
            this.machine = machine;
            this.card = card;
        }

        interface Step {
            void run() throws Exception;
        }

        void guard(String stage, Step step) {
            if (error != null) {
                return;
            }
            try {
                step.run();
            } catch (Throwable t) {
                error = stage + ": " + t;
                t.printStackTrace();
            }
        }

        void place() throws Exception {
            set(pos.below(), "ae2:creative_energy_cell");
            if (machine instanceof appeng.items.parts.PartItem<?> part) {
                PartHelper.setPart(level, pos, null, null, partItem("ae2:fluix_glass_cable"));
                IPart placed = PartHelper.setPart(level, pos, Direction.EAST, null, part);
                target = placed;
                String type = placed.getClass().getSimpleName();
                if (type.contains("Essentia")) {
                    kind = "untested";
                } else if (type.contains("FormationPlane")) {
                    kind = "plane";
                } else if (type.contains("Export") || type.contains("IOBus")) {
                    kind = "export";
                    set(pos.east(), "minecraft:chest");
                } else if (type.contains("Import")) {
                    kind = "import";
                    set(pos.east(), "minecraft:chest");
                }
                drive(pos.west());
                return;
            }
            set(pos, id);
            target = level.getBlockEntity(pos);
            if (target == null) {
                return;
            }
            String type = target.getClass().getSimpleName();
            if (type.contains("IOPort") || type.contains("IoPort")) {
                kind = "ioport";
                drive(pos.west());
            } else if (RECIPES.containsKey(id)) {
                kind = "recipe";
            } else if (type.startsWith("BloodAltar")) {
                kind = "altar";
                drive(pos.west());
            } else if (target instanceof ICraftingMachine) {
                kind = "crafting";
                drive(pos.west());
                set(pos.east(), "minecraft:chest");
            }
        }

        private void set(BlockPos at, String block) {
            level.setBlockAndUpdate(at,
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).defaultBlockState());
        }

        private void drive(BlockPos at) throws Exception {
            set(at, "ae2:drive");
            drive = level.getBlockEntity(at);
            ((InternalInventory) call(drive, "getInternalInventory"))
                    .setItemDirect(0, new ItemStack(item("ae2:item_storage_cell_256k")));
        }

        private IGrid grid() {
            return ((IInWorldGridNodeHost) drive).getGridNode(Direction.EAST).getGrid();
        }

        private long stored(Item key) {
            KeyCounter counter = new KeyCounter();
            grid().getStorageService().getInventory().getAvailableStacks(counter);
            return counter.get(AEItemKey.of(key));
        }

        private void stock(Item key, long amount) {
            long done = grid().getStorageService().getInventory()
                    .insert(AEItemKey.of(key), amount, Actionable.MODULATE, IActionSource.empty());
            if (done != amount) {
                throw new IllegalStateException("could only stock " + done);
            }
        }

        void start() throws Exception {
            if (kind.equals("untested")) {
                return;
            }
            if (!card.equals("none")) {
                var upgrades = ((IUpgradeableObject) target).getUpgrades();
                ItemStack stack = new ItemStack(item("insaneae:" + card + "_card"));
                if (!upgrades.addItems(stack).isEmpty()) {
                    throw new IllegalStateException("card refused");
                }
            }
            switch (kind) {
                case "export", "plane" -> {
                    stock(Items.COBBLESTONE, STOCK);
                    in = STOCK;
                    filter();
                }
                case "ioport" -> {
                    ItemStack cell = new ItemStack(item("ae2:item_storage_cell_256k"));
                    var contents = StorageCells.getCellInventory(cell, null);
                    in = contents.insert(AEItemKey.of(Items.COBBLESTONE), STOCK, Actionable.MODULATE,
                            IActionSource.empty());
                    contents.persist();
                    InternalInventory all = (InternalInventory) call(target, "getInternalInventory");
                    ItemStack left = all.insertItem(0, cell, false);
                    if (!left.isEmpty()) {
                        all.setItemDirect(0, cell);
                    }
                }
                case "crafting" -> pattern();
                case "altar" -> {
                }
                case "recipe" -> {
                    if (id.startsWith("neoecoae:")) {
                        eco();
                    }
                }
                default -> {
                }
            }
            pump();
        }

        /** Sets the bus to move cobblestone, in whichever way this bus is told what to move. */
        private void filter() throws Exception {
            Class<?> type = target.getClass();
            for (var method : type.getMethods()) {
                if (method.getName().equals("setTagFilter")) {
                    method.invoke(target, "c:cobblestones", true);
                    return;
                }
                if (method.getName().equals("setModNameFilter")) {
                    method.invoke(target, "minecraft");
                    return;
                }
            }
            if (kind.equals("plane")) {
                ((appeng.api.util.IConfigurableObject) target).getConfigManager()
                        .putSetting(appeng.api.config.Settings.PLACE_BLOCK, appeng.api.config.YesNo.NO);
            }
            var config = (appeng.util.ConfigInventory) call(target, "getConfig");
            // A stocking bus moves up to the configured amount.
            boolean stocking = id.contains("stock_export") || id.contains("advanced_io");
            config.setStack(0, new GenericStack(AEItemKey.of(Items.COBBLESTONE), stocking ? STOCK : 1));
        }

        private void pattern() throws Exception {
            var recipes = level.getRecipeManager();
            var machineAt = (ICraftingMachine) target;
            ItemStack[] grid = new ItemStack[9];
            java.util.Arrays.fill(grid, ItemStack.EMPTY);
            grid[0] = new ItemStack(Items.OAK_PLANKS);
            grid[3] = new ItemStack(Items.OAK_PLANKS);
            List<ItemStack> patterns = new ArrayList<>();
            var craft = recipes.getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, List.of(grid)), level)
                    .orElseThrow();
            patterns.add(PatternDetailsHelper.encodeCraftingPattern(craft, grid, new ItemStack(Items.STICK, 4), false,
                    false));
            for (var holder : recipes.getAllRecipesFor(RecipeType.STONECUTTING)) {
                var recipe = holder.value();
                if (recipe.getResultItem(level.registryAccess()).is(Items.STONE_SLAB)) {
                    patterns.add(PatternDetailsHelper.encodeStonecuttingPattern(
                            (RecipeHolder<net.minecraft.world.item.crafting.StonecutterRecipe>) holder,
                            AEItemKey.of(Items.STONE), AEItemKey.of(Items.STONE_SLAB), false));
                }
            }
            // What NeoECO's processor assemblers take.
            patterns.add(PatternDetailsHelper.encodeProcessingPattern(
                    List.of(one(item("ae2:silicon")), one(Items.REDSTONE), one(item("ae2:certus_quartz_crystal"))),
                    List.of(one(item("ae2:calculation_processor")))));
            patterns.add(PatternDetailsHelper.encodeProcessingPattern(
                    List.of(one(Items.PINK_DYE), one(Items.DRIED_KELP), one(Items.BROWN_MUSHROOM)),
                    List.of(one(item("neoecoprototype:fumo_doll_kouooki")))));
            if (id.startsWith("ae2_pattern_disk:batch")) {
                ((InternalInventory) call(target, "getCellInventory"))
                        .setItemDirect(0, new ItemStack(item("ae2:item_storage_cell_64k")));
            }
            for (ItemStack encoded : patterns) {
                IPatternDetails details = PatternDetailsHelper.decodePattern(encoded, level);
                var first = (AEItemKey) details.getInputs()[0].getPossibleInputs()[0].what();
                patternIn = first.getItem();
                patternOut = ((AEItemKey) details.getOutputs().get(0).what()).getItem();
                perCraftIn = (int) details.getInputs()[0].getMultiplier();
                perCraftOut = (int) details.getOutputs().get(0).amount();
                if (patternIn == Items.OAK_PLANKS) {
                    perCraftIn = 2;
                }
                if (push(machineAt, details)) {
                    pattern = details;
                    in += perCraftIn;
                    return;
                }
            }
            throw new IllegalStateException("no test pattern accepted");
        }

        private static GenericStack one(Item item) {
            return new GenericStack(AEItemKey.of(item), 1);
        }

        private boolean push(ICraftingMachine to, IPatternDetails details) {
            var inputs = details.getInputs();
            KeyCounter[] holders = new KeyCounter[inputs.length];
            for (int i = 0; i < inputs.length; i++) {
                holders[i] = new KeyCounter();
                var stack = inputs[i].getPossibleInputs()[0];
                holders[i].add(stack.what(), stack.amount() * inputs[i].getMultiplier());
            }
            return to.acceptsPlans() && to.pushPattern(details, holders, Direction.EAST);
        }

        private void eco() throws Exception {
            for (var holder : level.getRecipeManager().getRecipes()) {
                if (!id.equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType())))) {
                    continue;
                }
                Object recipe = holder.value();
                var fluid = (net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient) call(recipe, "inputFluid");
                ItemStack result = (ItemStack) call(recipe, "itemOutput");
                @SuppressWarnings("unchecked")
                var items = (List<net.neoforged.neoforge.common.crafting.SizedIngredient>) call(recipe, "inputItems");
                if (fluid.ingredient().isEmpty() && !result.isEmpty() && !items.isEmpty()) {
                    RECIPES.put(id, new Recipe(BuiltInRegistries.ITEM.getKey(result.getItem()).toString(),
                            result.getCount(), items.stream().map(item -> BuiltInRegistries.ITEM
                                    .getKey(item.ingredient().getItems()[0].getItem()) + "*" + item.count()).toList()));
                    return;
                }
            }
            throw new IllegalStateException("no item-only station recipe");
        }

        void pump() throws Exception {
            switch (kind) {
                case "import" -> {
                    IItemHandler chest = chest();
                    for (int slot = 0; slot < chest.getSlots(); slot++) {
                        in += 64 - chest.getStackInSlot(slot).getCount()
                                - chest.insertItem(slot, new ItemStack(Items.COBBLESTONE,
                                        64 - chest.getStackInSlot(slot).getCount()), false).getCount();
                    }
                }
                case "export" -> {
                    IItemHandler chest = chest();
                    for (int slot = 0; slot < chest.getSlots(); slot++) {
                        out += chest.extractItem(slot, 64, false).getCount();
                    }
                }
                case "plane" -> {
                    if (level.getBlockState(pos.east()).is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) {
                        out++;
                        level.removeBlock(pos.east(), false);
                    }
                    for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos.east()).inflate(1.5))) {
                        out += drop.getItem().getCount();
                        drop.discard();
                    }
                }
                case "crafting" -> {
                    for (int i = 0; i < 64 && pattern != null && push((ICraftingMachine) target, pattern); i++) {
                        in += perCraftIn;
                    }
                    IItemHandler chest = chest();
                    for (int slot = 0; slot < chest.getSlots(); slot++) {
                        ItemStack got = chest.extractItem(slot, 64, false);
                        if (got.is(patternOut)) {
                            out += got.getCount();
                        }
                    }
                }
                case "recipe" -> feed();
                case "altar" -> queue();
                default -> {
                }
            }
        }

        /** How far a transfer got after three ticks, before the stock runs out and every variant looks alike. */
        void sample() {
            switch (kind) {
                case "export" -> early = out;
                case "import", "ioport" -> early = stored(Items.COBBLESTONE);
                default -> {
                }
            }
        }

        /** Keeps the altar assembler's queue holding one 100 tick craft of one stick. */
        @SuppressWarnings("unchecked")
        private void queue() throws Exception {
            List<Object> active = (List<Object>) field(target, "activeCrafts");
            if (!active.isEmpty()) {
                return;
            }
            Class<?> type = Class.forName(target.getClass().getName() + "$ActiveCraft", true,
                    target.getClass().getClassLoader());
            var constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            Class<?> craftKind = constructor.getParameterTypes()[0];
            active.add(constructor.newInstance(craftKind.getEnumConstants()[0],
                    ResourceLocation.parse("foxstweaks:check"),
                    new GenericStack(AEItemKey.of(Items.STICK), 1), 0, 100, false));
            in++;
            var alert = target.getClass().getDeclaredMethod("alertTickManager");
            alert.setAccessible(true);
            alert.invoke(target);
        }

        private static Object field(Object target, String name) throws ReflectiveOperationException {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        }

        private IItemHandler chest() {
            return level.getCapability(Capabilities.ItemHandler.BLOCK, pos.east(), null);
        }

        private void feed() throws Exception {
            Recipe recipe = RECIPES.get(id);
            InternalInventory all = (InternalInventory) call(target, "getInternalInventory");
            Item result = item(recipe.out());
            for (int slot = 0; slot < all.size(); slot++) {
                ItemStack stack = all.getStackInSlot(slot);
                if (stack.is(result)) {
                    out += stack.getCount();
                    all.setItemDirect(slot, ItemStack.EMPTY);
                }
            }
            for (Direction side : SIDES) {
                IFluidHandler tank = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side);
                if (tank != null) {
                    tank.fill(new FluidStack(Fluids.WATER, 16000), IFluidHandler.FluidAction.EXECUTE);
                }
            }
            for (String entry : recipe.in()) {
                Item want = item(entry.substring(0, entry.indexOf('*')));
                long held = held(all, want);
                // A press is put in once; ingredients are topped up to a stack.
                int add = (int) ((entry.contains("*0") ? 1 : 64) - held);
                // The inscriber's middle slot is set directly: top, bottom, middle, output.
                if (entry.contains("#")) {
                    int slot = Integer.parseInt(entry.substring(entry.indexOf('#') + 1));
                    if (add > 0) {
                        all.setItemDirect(slot, new ItemStack(want, (int) held + add));
                        fed.merge(want, (long) add, Long::sum);
                    }
                    continue;
                }
                Direction[] sides = entry.contains("@")
                        ? new Direction[] { Direction.byName(entry.substring(entry.indexOf('@') + 1)) }
                        : SIDES;
                for (Direction side : sides) {
                    IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
                    for (int slot = 0; handler != null && slot < handler.getSlots() && add > 0; slot++) {
                        int left = handler.insertItem(slot, new ItemStack(want, add), false).getCount();
                        fed.merge(want, (long) (add - left), Long::sum);
                        add = left;
                    }
                }
            }
        }

        private static long held(InternalInventory all, Item want) {
            long count = 0;
            for (ItemStack stack : all) {
                if (stack.is(want)) {
                    count += stack.getCount();
                }
            }
            return count;
        }

        String report() {
            String head = id + " [" + card + "] " + kind;
            if (error != null) {
                return "ERROR " + head + " " + error;
            }
            try {
                switch (kind) {
                    case "import" -> {
                        pumpNothing();
                        IItemHandler chest = chest();
                        long left = 0;
                        for (int slot = 0; slot < chest.getSlots(); slot++) {
                            left += chest.getStackInSlot(slot).getCount();
                        }
                        long moved = stored(Items.COBBLESTONE);
                        return verdict(head, moved, in - left - moved) + " at3=" + early;
                    }
                    case "export", "plane" -> {
                        pump();
                        return verdict(head, out, in - out - stored(Items.COBBLESTONE)) + " at3=" + early;
                    }
                    case "ioport" -> {
                        InternalInventory all = (InternalInventory) call(target, "getInternalInventory");
                        long left = 0;
                        for (ItemStack stack : all) {
                            var cell = StorageCells.getCellInventory(stack, null);
                            if (cell != null) {
                                left += cell.getAvailableStacks().get(AEItemKey.of(Items.COBBLESTONE));
                            }
                        }
                        long moved = stored(Items.COBBLESTONE);
                        return verdict(head, moved, in - left - moved) + " at3=" + early;
                    }
                    case "crafting" -> {
                        pattern = null;
                        pump();
                        long made = out + stored(patternOut);
                        InternalInventory all = target instanceof appeng.blockentity.AEBaseInvBlockEntity inv
                                ? inv.getInternalInventory() : null;
                        long waiting = all == null ? 0 : held(all, patternOut);
                        long unmade = in - (made + waiting) / perCraftOut * perCraftIn;
                        return verdict(head, made + waiting, 0) + " unfinishedInputs=" + unmade;
                    }
                    case "altar" -> {
                        long made = stored(Items.STICK);
                        long queued = ((List<?>) field(target, "activeCrafts")).size();
                        return verdict(head, made, in - made - queued);
                    }
                    case "recipe" -> {
                        feed();
                        Recipe recipe = RECIPES.get(id);
                        InternalInventory all = (InternalInventory) call(target, "getInternalInventory");
                        StringBuilder used = new StringBuilder();
                        long lost = 0;
                        for (String entry : recipe.in()) {
                            int per = Integer.parseInt(entry.substring(entry.indexOf('*') + 1).split("[@#]")[0]);
                            Item want = item(entry.substring(0, entry.indexOf('*')));
                            long consumed = fed.getOrDefault(want, 0L) - held(all, want);
                            lost += Math.abs(consumed - out / recipe.outCount() * per);
                            used.append(' ').append(consumed);
                        }
                        if (out == 0) {
                            for (int slot = 0; slot < all.size(); slot++) {
                                used.append(" slot").append(slot).append('=').append(all.getStackInSlot(slot));
                            }
                        }
                        return verdict(head, out, lost) + " consumed=" + used;
                    }
                    default -> {
                        return "UNTESTED " + head + " " + (target == null ? "null" : target.getClass().getName());
                    }
                }
            } catch (Throwable t) {
                t.printStackTrace();
                return "ERROR " + head + " report: " + t;
            }
        }

        private void pumpNothing() {
        }

        private static String verdict(String head, long produced, long lost) {
            return (lost == 0 ? "OK " : "LOSS ") + head + " produced=" + produced + " lost=" + lost;
        }
    }

    private static appeng.api.parts.IPartItem<IPart> partItem(String id) {
        @SuppressWarnings("unchecked")
        var part = (appeng.api.parts.IPartItem<IPart>) item(id);
        return part;
    }

    private static Item item(String id) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        if (item == Items.AIR) {
            throw new IllegalStateException("missing item " + id);
        }
        return item;
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        var method = target.getClass().getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static void finish(MinecraftServer server) {
        for (Rig rig : RIGS) {
            REPORT.add(rig.report());
        }
        try {
            Files.write(Path.of("foxstweaks-accel-all.txt"), REPORT);
        } catch (IOException e) {
            e.printStackTrace();
        }
        tick = Integer.MIN_VALUE / 2;
        server.halt(false);
    }
}
