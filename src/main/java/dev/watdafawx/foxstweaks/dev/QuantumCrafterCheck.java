package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import appeng.api.config.Actionable;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.grid.AENetworkedPoweredBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.State;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafter;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafters;
import dev.watdafawx.foxstweaks.quantum.QuantumOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.pedroksl.advanced_ae.common.helpers.AutoCraftingContainer;

/**
 * Dev-only headless check of the Crafting Card in AdvancedAE's Quantum Crafter: a real network with patterns and two crafting CPUs
 * ({@link MeWorkshop}), one rule after another, counting every item. {@code runQuantumCrafterCheck}, the same beside other AE2 addons
 * ({@code runQuantumCrafterPacksCheck}), and that it stands aside for AdvancedAE Addon ({@code runQuantumCrafterAddonCheck}).
 * Writes {@code foxstweaks-quantum-crafter-check.txt}.
 */
public final class QuantumCrafterCheck {
    private static final int CHUNK = 40;
    private static final BlockPos BASE = new BlockPos(CHUNK * 16 + 6, 100, CHUNK * 16 + 6), AT = BASE.west(), SECOND = AT.west();

    private record Made(Item item, int count) {
    }

    private final CheckReport report = new CheckReport("Quantum crafter check");
    private final ServerSteps s = new ServerSteps(report, "foxstweaks-quantum-crafter-check.txt");
    /** What the machine on top of the pattern provider makes of what it gets, as long as it is in here. */
    private final Map<Item, Made> machine = new LinkedHashMap<>();
    /** Everything AE2 waits for appears by itself. */
    private boolean magic;
    /** The chunk is to unload, and looking at a block in it would load it again. */
    private boolean away;
    private AENetworkedPoweredBlockEntity old;
    private final Set<UUID> jobs = new HashSet<>();
    private int most, plans, size;
    private ServerLevel level;
    private MeWorkshop me;

    private QuantumCrafterCheck() {
    }

    public static void install(String mode) {
        // With the server: the items are not registered yet.
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> plan(mode));
    }

    private static void plan(String mode) {
        var check = new QuantumCrafterCheck();
        check.s.then(20, p -> {
            check.level = p.serverLevel();
            check.level.setChunkForced(CHUNK, CHUNK, true);
        });
        check.s.until(null, 400, () -> check.level.isPositionEntityTicking(BASE), () -> "the chunk does not tick");
        check.s.then(1, p -> {
            check.me = new MeWorkshop(check.level, BASE);
            check.me.build();
        });

        if (mode.equals("addon"))
            check.addon();
        else
            check.rules(mode.equals("packs"));

        check.s.start();
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, (ServerTickEvent.Post event) -> check.tick());
    }

    // ---- the workshop

    private AENetworkedPoweredBlockEntity be() {
        return level != null && level.isLoaded(AT) && level.getBlockEntity(AT) instanceof AENetworkedPoweredBlockEntity be ? be : null;
    }

    private QuantumOrders orders() {
        return ((QuantumCrafter) be()).foxstweaks$orders();
    }

    private AutoCraftingContainer crafter() {
        return (AutoCraftingContainer) be();
    }

    private IUpgradeInventory cards() {
        return ((IUpgradeableObject) be()).getUpgrades();
    }

    private IGrid grid() {
        return be() == null ? null : be().getMainNode().getGrid();
    }

    private void tick() {
        if (away || be() == null || grid() == null)
            return;

        orders().getRequestedJobs().forEach(link -> jobs.add(link.getCraftingID()));
        var now = orders().size();
        plans += Math.max(0, now - size);
        size = now;
        most = Math.max(most, now);

        if (level.getBlockEntity(me.machine) instanceof Container chest)
            machine.forEach((in, made) -> {
                var count = chest.countItem(in);

                if (count > 0) {
                    ContainerHelper.clearOrCountMatchingItems(chest, stack -> stack.is(in), count, false);
                    put(made.item, (long) count * made.count);
                }
            });

        if (magic) {
            for (var chest : List.of(me.machine, SECOND.above()))
                ((Container) level.getBlockEntity(chest)).clearContent();

            for (var what : grid().getCraftingService().getCraftables(key -> true)) {
                var awaited = grid().getCraftingService().getRequestedAmount(what);

                if (awaited > 0)
                    put(what, awaited);
            }
        }
    }

    private void put(Item item, long amount) {
        put(AEItemKey.of(item), amount);
    }

    private void put(AEKey what, long amount) {
        grid().getStorageService().getInventory().insert(what, amount, Actionable.MODULATE, IActionSource.empty());
    }

    /** A new crafter with these cards on an empty network that knows these patterns. */
    private void fresh(String title, Item[] cards, java.util.function.Supplier<ItemStack[]> known, Object... stock) {
        s.then(1, p -> {
            report.info("--- " + title);
            machine.clear();
            magic = false;
            level.setBlockAndUpdate(AT, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(SECOND, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(SECOND.above(), Blocks.AIR.defaultBlockState());
            me.cpus(false);
            me.patterns();
        });
        s.then(3, p -> {
            me.cpus(true);
            level.setBlockAndUpdate(AT, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("advanced_ae:quantum_crafter")).defaultBlockState());
        });
        s.until(null, 200, () -> me.ready() && grid() != null && be().getMainNode().isActive() && me.busy() == 0, () -> "no network");
        s.then(2, p -> {
            level.getEntitiesOfClass(ItemEntity.class, new AABB(BASE).inflate(8)).forEach(ItemEntity::discard);
            ((Container) level.getBlockEntity(me.machine)).clearContent();
            var storage = grid().getStorageService().getInventory();

            for (var entry : storage.getAvailableStacks())
                storage.extract(entry.getKey(), entry.getLongValue(), Actionable.MODULATE, IActionSource.empty());

            for (var card : cards)
                if (!cards().addItems(new ItemStack(card)).isEmpty())
                    throw new IllegalStateException("does not take " + card);

            for (var i = 0; i < stock.length; i += 2)
                put((Item) stock[i], (Integer) stock[i + 1]);

            me.patterns(known.get());
            jobs.clear();
            most = plans = size = 0;
        });
    }

    private void fresh(String title, java.util.function.Supplier<ItemStack[]> known, Object... stock) {
        fresh(title, new Item[] {AEItems.CRAFTING_CARD.asItem(), AEItems.SPEED_CARD.asItem()}, known, stock);
    }

    private void pattern(int slot, ItemStack pattern, long limit) {
        ((QuantumCrafter) be()).foxstweaks$patterns().setItemDirect(slot, pattern);

        if (!crafter().getEnabledPatternSlots().get(slot))
            crafter().toggleEnablePattern(slot);

        crafter().setMaxCrafted(slot, limit);
    }

    private void keep(int slot, Item input, long amount) {
        var index = new ArrayList<>(crafter().getPatternConfigInputs(slot).keySet()).indexOf(AEItemKey.of(input));
        crafter().setStockAmount(slot, index, amount);
    }

    private ItemStack pickaxe() {
        return me.craft("minecraft:iron_pickaxe", Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT, null, Items.STICK, null, null, Items.STICK, null);
    }

    private ItemStack block() {
        var iron = new Item[9];
        Arrays.fill(iron, Items.IRON_INGOT);
        return me.craft("minecraft:iron_block", iron);
    }

    private ItemStack torch() {
        return me.craft("minecraft:torch", Items.COAL, null, null, Items.STICK, null, null, null, null, null);
    }

    /** With substitutes allowed. */
    @SuppressWarnings("unchecked")
    private ItemStack loose(String recipe, Item... grid) {
        var holder = (RecipeHolder<CraftingRecipe>) level.getRecipeManager().byKey(ResourceLocation.parse(recipe)).orElseThrow();
        var in = Arrays.stream(grid).map(item -> item == null ? ItemStack.EMPTY : new ItemStack(item)).toArray(ItemStack[]::new);
        return PatternDetailsHelper.encodeCraftingPattern(holder, in, holder.value().assemble(CraftingInput.of(3, 3, List.of(in)), level.registryAccess()), true, false);
    }

    private static ItemStack from(Item in, Item out) {
        return MeWorkshop.process(in, 1, out, 1);
    }

    // ---- looking

    private CrafterStatus status(int slot) {
        return orders().statuses().get(slot);
    }

    private boolean is(int slot, State state) {
        return !orders().statuses().isEmpty() && status(slot).state() == state;
    }

    private String all() {
        return "statuses " + orders().statuses() + ", " + jobs.size() + " jobs, " + plans + " plans, " + me.busy() + " CPUs busy, storage "
                + grid().getStorageService().getInventory().getAvailableStacks().keySet().stream()
                        .map(key -> key + " " + grid().getStorageService().getInventory().getAvailableStacks().get(key)).collect(Collectors.joining(", "));
    }

    private void look(int ticks, String what, BooleanSupplier so) {
        s.then(ticks, p -> report.check(what, so.getAsBoolean(), all()));
    }

    private void until(String what, int most, BooleanSupplier so) {
        s.until(what, most, so, this::all);
    }

    // ---- the rules

    private void rules(boolean packs) {
        var iron = AEItemKey.of(Items.IRON_INGOT);

        fresh("no card", new Item[] {AEItems.SPEED_CARD.asItem()}, () -> new ItemStack[] {from(Items.COBBLESTONE, Items.COAL)}, Items.COAL, 5, Items.STICK, 50, Items.COBBLESTONE, 500);
        s.then(1, p -> pattern(0, torch(), 0));
        until("without the card it crafts what it can", 100, () -> me.count(Items.TORCH) == 20);
        look(200, "and orders nothing, shows nothing", () -> jobs.isEmpty() && plans == 0 && orders().statuses().isEmpty() && me.count(Items.COBBLESTONE) == 500);
        s.then(1, p -> {
            var card = AEItems.CRAFTING_CARD.stack();
            report.check("six upgrade slots", cards().size() == 6, "" + cards().size());
            report.check("one Crafting Card goes in, a second does not", cards().addItems(card.copy()).isEmpty() && !cards().addItems(card.copy()).isEmpty(), "" + cards());
        });

        fresh("whole tree", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT), me.craft("minecraft:stick", Items.OAK_PLANKS, null, null, Items.OAK_PLANKS, null, null, null, null, null),
                me.craft("minecraft:oak_planks", Items.OAK_LOG, null, null, null, null, null, null, null, null)}, Items.RAW_IRON, 300, Items.OAK_LOG, 32);
        s.then(1, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            pattern(0, pickaxe(), 64);
        });
        until("AE2 is asked for both ingredients of 64 pickaxes at once", 60, () -> is(0, State.WAITING) && status(0).items().size() == 2);
        until("while it crafts it names what one pickaxe takes", 2000, () -> is(0, State.CRAFTING) && status(0).items().size() == 2
                && status(0).items().containsAll(List.of(new CrafterStatus.Item(AEItemKey.of(Items.IRON_INGOT), 3, 0), new CrafterStatus.Item(AEItemKey.of(Items.STICK), 2, 0))));
        until("64 pickaxes from raw iron and logs", 6000, () -> me.count(Items.IRON_PICKAXE) == 64);
        look(300, "one job per ingredient, no more than the limit needs, nothing left over", () -> jobs.size() == 2 && me.count(Items.IRON_INGOT) == 0 && me.count(Items.STICK) == 0
                && me.count(Items.RAW_IRON) == 108 && me.count(Items.OAK_LOG) == 16);
        look(1, "stock limit reached, 64 of 64", () -> is(0, State.LIMIT)
                && status(0).items().equals(List.of(new CrafterStatus.Item(AEItemKey.of(Items.IRON_PICKAXE), 64, 64))));
        s.then(1, p -> grid().getStorageService().getInventory().extract(AEItemKey.of(Items.IRON_PICKAXE), 10, Actionable.MODULATE, IActionSource.empty()));
        until("ten taken out are made again", 3000, () -> me.count(Items.IRON_PICKAXE) == 64);
        look(100, "from exactly what ten need", () -> jobs.size() == 4 && me.count(Items.RAW_IRON) == 78 && me.count(Items.IRON_INGOT) == 0);

        fresh("farmed ingredient", () -> new ItemStack[] {from(Items.COBBLESTONE, Items.OBSIDIAN), from(Items.SAND, Items.GLASS)}, Items.COBBLESTONE, 1000, Items.SAND, 1000);
        s.then(1, p -> {
            machine.put(Items.COBBLESTONE, new Made(Items.OBSIDIAN, 1));
            machine.put(Items.SAND, new Made(Items.GLASS, 1));
            pattern(0, me.craft("minecraft:beacon", Items.GLASS, Items.GLASS, Items.GLASS, Items.GLASS, Items.NETHER_STAR, Items.GLASS, Items.OBSIDIAN, Items.OBSIDIAN, Items.OBSIDIAN), 0);
        });
        until("a missing nether star does not stop the rest of one batch", 4000, () -> me.count(Items.OBSIDIAN) == 192 && me.count(Items.GLASS) == 320);
        look(600, "one batch only", () -> jobs.size() == 2 && me.count(Items.OBSIDIAN) == 192 && me.count(Items.GLASS) == 320);
        look(1, "no recipe for the nether star, none in storage", () -> is(0, State.NO_RECIPE) && status(0).items().size() == 1
                && status(0).items().getFirst().equals(new CrafterStatus.Item(AEItemKey.of(Items.NETHER_STAR), 0, 1)));
        s.then(1, p -> put(Items.NETHER_STAR, 3));
        until("three farmed stars become three beacons", 100, () -> me.count(Items.BEACON) == 3);
        look(60, "from the batch that lay there", () -> jobs.size() == 2 && me.count(Items.OBSIDIAN) == 183 && me.count(Items.GLASS) == 305 && is(0, State.NO_RECIPE));

        fresh("substitutes", () -> new ItemStack[] {from(Items.BIRCH_LOG, Items.BIRCH_PLANKS)}, Items.BIRCH_LOG, 500, Items.OAK_PLANKS, 1);
        s.then(1, p -> {
            machine.put(Items.BIRCH_LOG, new Made(Items.BIRCH_PLANKS, 1));
            pattern(0, loose("minecraft:crafting_table", Items.OAK_PLANKS, Items.OAK_PLANKS, null, Items.OAK_PLANKS, Items.OAK_PLANKS, null, null, null, null), 5);
        });
        until("orders the wood that can be made, and one leftover plank of another does not block it", 1000, () -> me.count(Items.CRAFTING_TABLE) == 5);
        look(60, "exactly enough of it", () -> me.count(Items.OAK_PLANKS) == 1 && me.count(Items.BIRCH_PLANKS) == 0 && me.count(Items.BIRCH_LOG) == 480);

        fresh("minimum and limit", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT), from(Items.OAK_LOG, Items.STICK), from(Items.COBBLESTONE, Items.COAL)},
                Items.RAW_IRON, 500, Items.OAK_LOG, 500, Items.COBBLESTONE, 500);
        s.then(1, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            machine.put(Items.OAK_LOG, new Made(Items.STICK, 1));
            machine.put(Items.COBBLESTONE, new Made(Items.COAL, 1));
            pattern(0, pickaxe(), 8);
            keep(0, Items.IRON_INGOT, 100);
            pattern(1, torch(), 10);
        });
        until("eight pickaxes, and torches in fours up to ten", 2000, () -> me.count(Items.IRON_PICKAXE) == 8 && me.count(Items.TORCH) == 8);
        look(300, "the hundred ingots to keep are there and nothing else is left", () -> me.count(Items.IRON_INGOT) == 100 && me.count(Items.STICK) == 0 && me.count(Items.COAL) == 0
                && me.count(Items.COBBLESTONE) == 498 && is(0, State.LIMIT) && is(1, State.LIMIT));

        fresh("a plan below another minimum", () -> new ItemStack[] {from(Items.STICK, Items.IRON_INGOT)}, Items.STICK, 70);
        s.then(1, p -> {
            pattern(0, pickaxe(), 10);
            keep(0, Items.STICK, 64);
        });
        until("AE2 may not use up what the pattern keeps", 200, () -> is(0, State.MINIMUM)
                && status(0).items().equals(List.of(new CrafterStatus.Item(AEItemKey.of(Items.IRON_INGOT), 0, 3), new CrafterStatus.Item(AEItemKey.of(Items.STICK), 64, 0))));
        look(300, "and does not", () -> jobs.isEmpty() && me.count(Items.STICK) == 70);

        fresh("failed plan", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.STICK, 1000);
        s.then(1, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            pattern(0, pickaxe(), 0);
        });
        until("names what AE2 has no recipe for", 200, () -> is(0, State.MISSING) && status(0).items().getFirst().equals(new CrafterStatus.Item(AEItemKey.of(Items.RAW_IRON), 0, 192)));
        look(1100, "tries again ever less often", () -> plans >= 2 && plans <= 4 && jobs.isEmpty() && is(0, State.MISSING));
        s.then(1, p -> put(Items.RAW_IRON, 30));
        until("and carries on once it is there", 1300, () -> me.count(Items.IRON_PICKAXE) == 10);

        fresh("no free CPU", () -> new ItemStack[] {from(Items.GRAVEL, Items.FLINT), from(Items.COBBLESTONE, Items.COAL)}, Items.GRAVEL, 10, Items.COBBLESTONE, 500, Items.STICK, 500);
        s.then(2, p -> me.occupy(Items.FLINT));
        s.until(null, 200, () -> me.occupied(), () -> "CPUs not taken");
        s.then(1, p -> {
            machine.put(Items.COBBLESTONE, new Made(Items.COAL, 1));
            pattern(0, torch(), 0);
        });
        until("no free crafting CPU, with the seconds to go", 200, () -> is(0, State.NO_CPU) && status(0).a() >= 1 && status(0).a() <= 10 && status(0).b() == 10);
        look(500, "asks again every ten seconds, not every tick", () -> plans >= 2 && plans <= 5 && jobs.isEmpty());
        s.then(1, p -> me.cancelJobs());
        until("carries on when one is free", 2000, () -> me.count(Items.TORCH) >= 256);

        fresh("small CPU", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 1000);
        s.then(2, p -> {
            for (var cpu : List.of(me.cpuA, me.cpuB))
                level.setBlockAndUpdate(cpu, AEBlocks.CRAFTING_STORAGE_1K.block().defaultBlockState());
        });
        s.until(null, 100, () -> grid().getCraftingService().getCpus().size() == 2, () -> "no CPUs");
        s.then(5, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            pattern(0, block(), 64);
        });
        until("orders less when no CPU is big enough for a whole batch", 4000, () -> me.count(Items.IRON_BLOCK) == 64);
        look(60, "exactly enough all the same", () -> jobs.size() >= 2 && me.count(Items.RAW_IRON) == 424 && me.count(Items.IRON_INGOT) == 0);

        fresh("craft and uncraft", () -> new ItemStack[] {MeWorkshop.process(Items.IRON_BLOCK, 1, Items.IRON_INGOT, 9)}, Items.IRON_BLOCK, 10, Items.STICK, 500);
        s.then(1, p -> {
            machine.put(Items.IRON_BLOCK, new Made(Items.IRON_INGOT, 9));
            pattern(0, block(), 0);
        });
        until("does not take blocks apart to make blocks", 200, () -> is(0, State.LOOP) && status(0).items().getFirst().equals(new CrafterStatus.Item(AEItemKey.of(Items.IRON_INGOT), 0, 9)) && status(0).items().getLast().what().equals(AEItemKey.of(Items.IRON_BLOCK)));
        look(700, "nor later", () -> jobs.isEmpty() && me.count(Items.IRON_BLOCK) == 10);
        s.then(1, p -> pattern(1, pickaxe(), 6));
        until("another pattern may have ingots made of them", 2000, () -> me.count(Items.IRON_PICKAXE) == 6);
        look(300, "and they are not turned back into blocks", () -> me.count(Items.IRON_BLOCK) == 8 && me.count(Items.IRON_INGOT) == 0 && jobs.size() == 1);
        s.then(1, p -> put(Items.IRON_INGOT, 9));
        until("ingots from elsewhere are, later", 1500, () -> me.count(Items.IRON_BLOCK) == 9);

        fresh("shared ingredient", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT), from(Items.OAK_LOG, Items.STICK)}, Items.RAW_IRON, 1000, Items.OAK_LOG, 1000);
        s.then(1, p -> {
            pattern(0, pickaxe(), 64);
            pattern(1, me.craft("minecraft:iron_sword", Items.IRON_INGOT, null, null, Items.IRON_INGOT, null, null, Items.STICK, null, null), 64);
        });
        until("one job for the iron of both and one for the sticks", 4000, () -> me.awaited(Items.IRON_INGOT) == 320 && me.awaited(Items.STICK) == 192);
        look(100, "and no others", () -> jobs.size() == 2 && orders().size() == 2 && is(0, State.WAITING) && is(1, State.WAITING));

        many();

        // Four speed cards: with fewer it cannot take all there is, and the other one lives on what is left.
        var fast = AEItems.SPEED_CARD.asItem();
        fresh("busy neighbour", new Item[] {AEItems.CRAFTING_CARD.asItem(), fast, fast, fast, fast}, () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 20000);
        s.then(1, p -> {
            pattern(0, me.craft("minecraft:iron_nugget", Items.IRON_INGOT, null, null, null, null, null, null, null, null), 0);
            pattern(1, block(), 0);
        });
        for (var i = 0; i < 1500; i++)
            s.then(2, p -> {
                if (me.awaited(Items.IRON_INGOT) > 0)
                    put(Items.IRON_INGOT, 4);
            });
        look(1, "with four ingots at a time the pattern that needs nine gets them too", () -> me.count(Items.IRON_BLOCK) >= 10 && me.count(Items.IRON_NUGGET) >= 9 * 640);

        fresh("save and load", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> pattern(0, pickaxe(), 64));
        until("a job runs", 3000, () -> me.busy() == 1 && me.awaited(Items.IRON_INGOT) == 192);
        s.then(1, p -> {
            // Partly delivered: what is left must survive too.
            put(Items.IRON_INGOT, 2);
            old = be();
            level.setChunkForced(CHUNK, CHUNK, false);
            away = true;
            // A sprinting server never has the time to unload a chunk.
            p.server.tickRateManager().stopSprinting();
        });
        s.until("the crafter is unloaded with its chunk", 400, () -> old.isRemoved() && !level.hasChunk(CHUNK, CHUNK), () -> "still there");
        s.then(1, p -> {
            p.server.tickRateManager().requestGameToSprint(Integer.MAX_VALUE);
            level.setChunkForced(CHUNK, CHUNK, true);
            away = false;
        });
        s.until(null, 1000, () -> level.isPositionEntityTicking(BASE) && me.ready() && be() != null && be().getMainNode().isActive(), () -> "does not come back");
        look(200, "the same job goes on after the chunk was unloaded", () -> be() != old && jobs.size() == 1 && orders().size() == 1 && me.busy() == 1 && is(0, State.WAITING)
                && status(0).items().getFirst().equals(new CrafterStatus.Item(iron, 190, 0)));
        s.then(1, p -> machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1)));
        until("and delivers", 1000, () -> me.count(Items.IRON_PICKAXE) == 64);
        look(100, "exactly once", () -> jobs.size() == 1 && me.count(Items.IRON_INGOT) == 2 && me.count(Items.RAW_IRON) == 308);

        ending();
        screen();

        if (packs)
            packs();
    }

    /** Seventeen different ingredients, two CPUs and room for nine orders. */
    private void many() {
        Item[][] wanted = {{Items.MILK_BUCKET, Items.SUGAR, Items.EGG, Items.WHEAT}, {Items.OAK_PLANKS, Items.COBBLESTONE, Items.IRON_INGOT, Items.REDSTONE},
                {Items.BOOK, Items.DIAMOND, Items.OBSIDIAN}, {Items.REDSTONE_TORCH, Items.QUARTZ, Items.STONE}, {Items.GLASS, Items.NETHER_STAR}};
        Item[] results = {Items.CAKE, Items.PISTON, Items.ENCHANTING_TABLE, Items.COMPARATOR, Items.BEACON};
        fresh("many ingredients", () -> new ItemStack[0], Items.DIRT, 100000);
        s.then(1, p -> {
            level.setBlockAndUpdate(SECOND, AEBlocks.PATTERN_PROVIDER.block().defaultBlockState());
            level.setBlockAndUpdate(SECOND.above(), Blocks.BARREL.defaultBlockState());
        });
        s.until(null, 100, () -> level.getBlockEntity(SECOND) instanceof PatternProviderBlockEntity second && second.getMainNode().isActive(), () -> "second provider");
        s.then(1, p -> {
            var known = Arrays.stream(wanted).flatMap(Arrays::stream).map(item -> from(Items.DIRT, item)).toList();
            me.patterns(known.subList(0, 9).toArray(ItemStack[]::new));
            var slots = ((PatternProviderBlockEntity) level.getBlockEntity(SECOND)).getLogic().getPatternInv();

            for (var i = 9; i < known.size(); i++)
                slots.setItemDirect(i - 9, known.get(i));
        });
        s.then(5, p -> {
            Item m = Items.MILK_BUCKET, w = Items.WHEAT, k = Items.OAK_PLANKS, c = Items.COBBLESTONE, o = Items.OBSIDIAN, t = Items.REDSTONE_TORCH, st = Items.STONE, g = Items.GLASS;
            pattern(0, me.craft("minecraft:cake", m, m, m, Items.SUGAR, Items.EGG, Items.SUGAR, w, w, w), 0);
            pattern(1, me.craft("minecraft:piston", k, k, k, c, Items.IRON_INGOT, c, c, Items.REDSTONE, c), 0);
            pattern(2, me.craft("minecraft:enchanting_table", null, Items.BOOK, null, Items.DIAMOND, o, Items.DIAMOND, o, o, o), 0);
            pattern(3, me.craft("minecraft:comparator", null, t, null, t, Items.QUARTZ, t, st, st, st), 0);
            pattern(4, me.craft("minecraft:beacon", g, g, g, g, Items.NETHER_STAR, g, o, o, o), 0);
        });
        until("two CPUs, two jobs", 300, () -> me.busy() == 2 && jobs.size() == 2);
        look(20, "for two different patterns", () -> Arrays.stream(wanted).allMatch(items -> Arrays.stream(items).filter(item -> me.awaited(item) > 0).count() <= 1));
        look(300, "never more than nine orders", () -> most == QuantumOrders.MOST);
        s.then(1, p -> magic = true);
        until("every pattern gets its turn while all are hungry", 20000, () -> Arrays.stream(results).allMatch(item -> me.count(item) >= 2 * QuantumOrders.BATCH));
        look(1, "and none runs away from the others", () -> Arrays.stream(results).allMatch(item -> me.count(item) <= 5 * QuantumOrders.BATCH));
        look(1, "still never more than nine orders", () -> most == QuantumOrders.MOST);
    }

    /** Everything that ends a job. */
    private void ending() {
        java.util.function.Supplier<ItemStack[]> known = () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)};
        BooleanSupplier running = () -> me.busy() == 1 && orders().size() == 1 && me.pushed(Items.RAW_IRON) == 192;
        BooleanSupplier over = () -> me.busy() == 0 && me.count(Items.RAW_IRON) + me.pushed(Items.RAW_IRON) == 500;

        fresh("card taken out", known, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> pattern(0, pickaxe(), 64));
        s.until(null, 3000, running, this::all);
        s.then(1, p -> {
            for (var i = 0; i < cards().size(); i++)
                if (cards().getStackInSlot(i).is(AEItems.CRAFTING_CARD.asItem()))
                    cards().setItemDirect(i, ItemStack.EMPTY);
        });
        look(3, "taking the card out cancels the job at once", () -> over.getAsBoolean() && orders().size() == 0 && orders().statuses().isEmpty());
        look(300, "and nothing is ordered any more", () -> jobs.size() == 1 && over.getAsBoolean());

        fresh("setting", known, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> pattern(0, pickaxe(), 64));
        s.until(null, 3000, running, this::all);
        s.then(1, p -> Config.QUANTUM_CRAFTER_CRAFTING_CARD.set(false));
        look(60, "switching the setting off cancels it too", () -> over.getAsBoolean() && orders().size() == 0 && cards().size() == 6);
        s.then(1, p -> Config.QUANTUM_CRAFTER_CRAFTING_CARD.set(true));
        until("switching it on orders again", 100, () -> me.busy() == 1);

        fresh("cancelled by a player", known, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> pattern(0, pickaxe(), 64));
        s.until(null, 3000, running, this::all);
        s.then(1, p -> me.cancelJobs());
        look(100, "a cancelled job is not started again at once", () -> is(0, State.STOPPED) && me.busy() == 0 && jobs.size() == 1);
        until("but after a while", 300, () -> me.busy() == 1 && jobs.size() == 2);

        fresh("switched off", known, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> {
            pattern(0, pickaxe(), 64);
            crafter().toggleEnablePattern(0);
        });
        look(300, "a pattern that is switched off orders nothing", () -> is(0, State.OFF) && is(1, State.NONE) && plans == 0);

        var speed = AEItems.SPEED_CARD.asItem();
        fresh("broken", new Item[] {speed, speed, speed, speed, AEItems.REDSTONE_CARD.asItem(), AEItems.CRAFTING_CARD.asItem()}, known, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> pattern(0, pickaxe(), 64));
        s.until(null, 3000, running, this::all);
        s.then(1, p -> level.destroyBlock(AT, true));
        s.then(3, p -> {
            var dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(BASE).inflate(8)).stream().map(ItemEntity::getItem).toList();
            report.check("breaking the crafter cancels the job", me.busy() == 0 && me.count(Items.RAW_IRON) + me.pushed(Items.RAW_IRON) == 500, me.busy() + " busy");
            report.check("and drops all six cards", dropped.stream().filter(i -> Upgrades.isUpgradeCardItem(i)).mapToInt(ItemStack::getCount).sum() == 6, "" + dropped);
        });
    }

    private void screen() {
        fresh("what the screen is told", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> {
            pattern(0, pickaxe(), 64);
            pattern(1, torch(), 0);
            level.getBlockState(AT).useWithoutItem(level, p, new BlockHitResult(Vec3.atCenterOf(AT), Direction.UP, AT, false));
        });
        s.then(60, p -> {
            var told = s.told(QuantumCrafters.Statuses.class);
            var last = told.isEmpty() ? null : told.getLast();
            report.check("the open screen is told what each pattern waits for", last != null && last.containerId() == p.containerMenu.containerId && last.slots().size() == 9
                    && last.slots().getFirst().equals(status(0)) && last.slots().get(0).state() == State.WAITING && last.slots().get(1).state() == State.NO_RECIPE, "" + told);
        });
        s.then(40, p -> report.check("and not again while nothing changes", s.told(QuantumCrafters.Statuses.class).isEmpty(), "told again"));
        s.then(1, p -> cards().setItemDirect(0, ItemStack.EMPTY));
        s.then(20, p -> {
            var told = s.told(QuantumCrafters.Statuses.class);
            report.check("and that the card is gone", told.size() == 1 && told.getFirst().slots().isEmpty(), "" + told);
            p.closeContainer();
        });
    }

    /** Beside InsaneAE, AE2 Overclocked and Omnisequence. */
    private void packs() {
        fresh("insane speed", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 5000, Items.STICK, 5000);
        s.then(1, p -> {
            var card = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("insaneae:insane_acceleration_card")));
            report.check("takes InsaneAE's fastest card beside ours", !card.isEmpty() && cards().addItems(card).isEmpty(), "" + card);
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            pattern(0, pickaxe(), 500);
        });
        until("500 pickaxes at that speed", 12000, () -> me.count(Items.IRON_PICKAXE) == 500);
        look(100, "from exactly the iron they need", () -> me.count(Items.RAW_IRON) == 3500 && me.count(Items.IRON_INGOT) == 0 && me.count(Items.STICK) == 4000);

        fresh("a recipe Omnisequence locks", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            lock(true);
            pattern(0, pickaxe(), 5);
        });
        look(300, "nothing is ordered for it, and it says why", () -> is(0, State.LOCKED) && plans == 0 && me.count(Items.RAW_IRON) == 500);
        s.then(1, p -> lock(false));
        until("unlocked it is made", 1000, () -> me.count(Items.IRON_PICKAXE) == 5);
    }

    /** Omnisequence reads its locks from the recipes: this one asks for research that nobody here has done. */
    private void lock(boolean there) {
        var id = ResourceLocation.parse("foxstweaks:check_lock");
        var recipes = new ArrayList<>(level.getRecipeManager().getRecipes());
        recipes.removeIf(recipe -> recipe.id().equals(id));

        if (there) {
            var json = JsonParser.parseString("""
                    {"type": "molecularmanipulator:recipe_lock", "requires": ["molecularmanipulator:material"], "match": {"recipe_ids": ["minecraft:iron_pickaxe"]}}""");
            recipes.add(new RecipeHolder<>(id, Recipe.CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), json).getOrThrow()));
        }

        level.getRecipeManager().replaceRecipes(recipes);
    }

    private void addon() {
        fresh("AdvancedAE Addon", () -> new ItemStack[] {from(Items.RAW_IRON, Items.IRON_INGOT)}, Items.RAW_IRON, 500, Items.STICK, 500);
        s.then(1, p -> {
            machine.put(Items.RAW_IRON, new Made(Items.IRON_INGOT, 1));
            pattern(0, pickaxe(), 64);
        });
        look(1, "six upgrade slots: the addon's, and no seventh of ours", () -> cards().size() == 6);
        until("its own orders work", 2000, () -> me.count(Items.IRON_PICKAXE) >= 1);
        look(20, "ours stay away", () -> plans == 0 && jobs.isEmpty() && orders().statuses().isEmpty());
    }
}
