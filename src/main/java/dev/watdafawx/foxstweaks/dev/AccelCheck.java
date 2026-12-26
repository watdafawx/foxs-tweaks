package dev.watdafawx.foxstweaks.dev;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import dev.watdafawx.foxstweaks.compat.AccelCards;
import dev.watdafawx.foxstweaks.compat.InsaneAeBoost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

/**
 * Dev-only headless check of the universal acceleration cards, the ECO station's cards and the InsaneAE bulk push fix
 * ({@code build.bat runAccelCheck}). Writes {@code foxstweaks-accel-check.txt} and stops the server.
 */
public final class AccelCheck {
    private static final int RUN_TICKS = 100;
    private static final String STATION = "neoecoae:integrated_working_station";
    private static final List<Case> CASES = List.of(
            new Case("none", true), new Case("speed4", true, "ae2:speed_card", "ae2:speed_card", "ae2:speed_card", "ae2:speed_card"),
            new Case("turbo", true, "insaneae:turbo_card"), new Case("overclock_accel", true, "insaneae:overclock_card"),
            new Case("warp", true, "insaneae:warp_card"), new Case("insane", true, "insaneae:insane_acceleration_card"),
            new Case("ae2oc_overclock", true, "ae2_overclocked:overclock_card"),
            new Case("capacity_turbo", true, "ae2_overclocked:capacity_card", "insaneae:turbo_card"),
            new Case("warp_no_power", false, "insaneae:warp_card"));

    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Station> STATIONS = new ArrayList<>();
    private static int tick;
    private static boolean failed;
    private static List<SizedIngredient> ingredients;
    private static ItemStack output;
    private static Object bulkLogic;

    private record Case(String name, boolean powered, List<String> cards) {
        Case(String name, boolean powered, String... cards) {
            this(name, powered, List.of(cards));
        }
    }

    private static final class Station {
        final Case test;
        final BlockEntity machine;
        final List<ItemStack> feed = new ArrayList<>();
        long[] inserted;
        long produced;

        Station(Case test, BlockEntity machine) {
            this.test = test;
            this.machine = machine;
        }
    }

    private AccelCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            MinecraftServer server = event.getServer();
            tick++;
            try {
                step(server);
            } catch (Throwable t) {
                t.printStackTrace();
                check("no exception: " + t, false);
                finish(server);
            }
        });
    }

    private static void step(MinecraftServer server) throws Exception {
        ServerLevel level = server.overworld();
        if (Boolean.getBoolean("foxstweaks.accelDump")) {
            if (tick == 20) {
                dump(level);
                finish(server);
            }
            return;
        }
        if (tick == 20) {
            level.setChunkForced(0, 0, true);
            registration();
            hooks();
            place(level);
            placeBulk(level);
        } else if (tick == 60) {
            for (Station station : STATIONS) {
                install(station);
            }
            bulkPush(level);
            omni(level);
            conversions(level);
        } else if (tick > 60 && tick <= 60 + RUN_TICKS) {
            STATIONS.forEach(AccelCheck::pump);
        } else if (tick == 61 + RUN_TICKS) {
            results();
            finish(server);
        }
    }

    /** Every item that takes the Acceleration Card, with what would (or would not) speed it up. */
    private static void dump(ServerLevel level) {
        omniSurvey();
        Item speed = item("ae2:speed_card");
        for (Item machine : BuiltInRegistries.ITEM) {
            int max = Upgrades.getMaxInstallable(speed, machine);
            if (max <= 0) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(machine).toString();
            Class<?> type = null;
            try {
                if (machine instanceof appeng.items.parts.PartItem<?> part) {
                    type = part.createPart().getClass();
                } else if (machine instanceof net.minecraft.world.item.BlockItem block
                        && block.getBlock() instanceof net.minecraft.world.level.block.EntityBlock entity) {
                    var made = entity.newBlockEntity(BlockPos.ZERO, block.getBlock().defaultBlockState());
                    type = made == null ? null : made.getClass();
                }
            } catch (Throwable t) {
                REPORT.add("WARN " + id + " " + t);
            }
            REPORT.add("MACHINE " + id + " max=" + max + (type == null ? " class=none" : " class=" + type.getName()
                    + " tickable=" + appeng.api.networking.ticking.IGridTickable.class.isAssignableFrom(type)
                    + " upgradeable=" + IUpgradeableObject.class.isAssignableFrom(type)
                    + " hook=" + AccelCards.hasOwnSpeedHook(type))
                    + (Upgrades.getMaxInstallable(item("insaneae:turbo_card"), machine) > 0 ? " turbo" : " noturbo"));
        }
    }

    private static Item item(String id) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        if (item == Items.AIR) {
            throw new IllegalStateException("missing item " + id);
        }
        return item;
    }

    private static void registration() {
        Item station = item(STATION);
        for (String card : List.of("insaneae:turbo_card", "insaneae:warp_card", "insaneae:insane_acceleration_card",
                "ae2_overclocked:capacity_card", "ae2_overclocked:super_energy_card", "ae2_overclocked:overclock_card")) {
            check(STATION + " takes " + card, Upgrades.getMaxInstallable(item(card), station) == 1);
        }
        for (String skipped : List.of("ae2:vibration_chamber", "ae2:matter_cannon")) {
            check(skipped + " left alone",
                    Upgrades.getMaxInstallable(item("insaneae:turbo_card"), item(skipped)) == 0);
        }
        check("ae2:interface (no speed card) takes no turbo",
                Upgrades.getMaxInstallable(item("insaneae:turbo_card"), item("ae2:interface")) == 0);

        Item speed = item("ae2:speed_card");
        List<String> machines = new ArrayList<>();
        for (Item machine : BuiltInRegistries.ITEM) {
            if (Upgrades.getMaxInstallable(speed, machine) > 0) {
                String id = BuiltInRegistries.ITEM.getKey(machine).toString();
                machines.add(id);
                if (!AccelCards.speedsUp(machine)) {
                    continue;
                }
                check(id + " takes turbo", Upgrades.getMaxInstallable(item("insaneae:turbo_card"), machine) > 0);
            }
        }
        REPORT.add("INFO speed card machines: " + machines.size());
    }

    private static void hooks() throws ClassNotFoundException {
        for (String name : List.of("appeng.blockentity.crafting.MolecularAssemblerBlockEntity",
                "appeng.parts.automation.ImportBusPart", "appeng.blockentity.storage.IOPortBlockEntity",
                "com.glodblock.github.extendedae.common.tileentities.TileCrystalAssembler")) {
            Class<?> type = Class.forName(name);
            check(type.getSimpleName() + " has InsaneAE's hook, not boosted", AccelCards.hasOwnSpeedHook(type));
        }
        for (String name : List.of("cn.dancingsnow.neoecoae.blocks.entity.ECOIntegratedWorkingStationBlockEntity",
                "com.extendedae_plus.content.crystal.SuperCrystalAssemblerBlockEntity")) {
            Class<?> type = Class.forName(name);
            check(type.getSimpleName() + " is boosted", InsaneAeBoost.boost(type));
        }
    }

    private static void set(ServerLevel level, BlockPos pos, String block) {
        level.setBlockAndUpdate(pos,
                BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block)).defaultBlockState());
    }

    private static void place(ServerLevel level) throws Exception {
        int cheapest = Integer.MAX_VALUE;
        for (RecipeHolder<?> holder : level.getRecipeManager().getRecipes()) {
            Object recipe = holder.value();
            if (!STATION.equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType())))) {
                continue;
            }
            SizedFluidIngredient fluid = (SizedFluidIngredient) call(recipe, "inputFluid");
            ItemStack out = (ItemStack) call(recipe, "itemOutput");
            @SuppressWarnings("unchecked")
            List<SizedIngredient> in = (List<SizedIngredient>) call(recipe, "inputItems");
            int energy = (int) call(recipe, "energy");
            if (fluid.ingredient().isEmpty() && !out.isEmpty() && !in.isEmpty() && energy < cheapest) {
                cheapest = energy;
                ingredients = in;
                output = out;
                REPORT.removeIf(line -> line.startsWith("INFO recipe"));
                REPORT.add("INFO recipe " + holder.id() + " -> " + out + " energy " + energy);
            }
        }

        for (int i = 0; i < CASES.size(); i++) {
            BlockPos pos = new BlockPos(1 + (i % 3) * 4, 100, 1 + (i / 3) * 4);
            set(level, pos, STATION);
            if (CASES.get(i).powered()) {
                set(level, pos.below(), "ae2:creative_energy_cell");
            }
            STATIONS.add(new Station(CASES.get(i), level.getBlockEntity(pos)));
        }
    }

    private static void install(Station station) throws Exception {
        IUpgradeInventory upgrades = ((IUpgradeableObject) station.machine).getUpgrades();
        for (String card : station.test.cards()) {
            check(station.test.name() + " installs " + card, upgrades.addItems(new ItemStack(item(card))).isEmpty());
        }
        for (SizedIngredient ingredient : ingredients) {
            station.feed.add(ingredient.ingredient().getItems()[0].copyWithCount(1));
        }
        station.inserted = new long[ingredients.size()];
        pump(station);
    }

    private static appeng.api.inventories.InternalInventory inventory(Station station, String name) {
        try {
            Class<?> type = station.machine.getClass();
            while (java.util.Arrays.stream(type.getDeclaredFields()).noneMatch(f -> f.getName().equals(name))) {
                type = type.getSuperclass();
            }
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return (appeng.api.inventories.InternalInventory) field.get(station.machine);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Tops every input slot up to 64 and empties the output, counting both. */
    private static void pump(Station station) {
        var out = inventory(station, "outputInv");
        station.produced += out.getStackInSlot(0).getCount();
        out.setItemDirect(0, ItemStack.EMPTY);
        var in = inventory(station, "inputInv");
        for (int i = 0; i < station.feed.size(); i++) {
            int add = 64 - in.getStackInSlot(i).getCount();
            if (add > 0) {
                in.setItemDirect(i, station.feed.get(i).copyWithCount(64));
                station.inserted[i] += add;
            }
        }
    }

    private static void results() {
        long base = 0;
        for (Station station : STATIONS) {
            pump(station);
            var in = inventory(station, "inputInv");
            boolean conserved = station.produced % output.getCount() == 0;
            long crafts = station.produced / output.getCount();
            for (int i = 0; i < ingredients.size(); i++) {
                long consumed = station.inserted[i] - in.getStackInSlot(i).getCount();
                conserved &= consumed == crafts * ingredients.get(i).count();
            }
            String name = station.test.name();
            REPORT.add("INFO " + name + " produced " + station.produced + " in " + RUN_TICKS + " ticks");
            check(name + " inputs consumed match outputs", conserved);
            if (name.equals("none")) {
                base = station.produced;
                check("baseline produces", base > 0);
            } else if (name.equals("warp_no_power")) {
                check("no power, no output", station.produced == 0);
            } else {
                check(name + " faster than no card", station.produced > base);
            }
        }
    }

    private static void placeBulk(ServerLevel level) {
        BlockPos pos = new BlockPos(2, 100, 14);
        set(level, pos, "insaneae:insane_pattern_provider");
        set(level, pos.west(), "ae2:creative_energy_cell");
        set(level, pos.east(), "minecraft:chest");
        bulkLogic = level.getBlockEntity(pos);
    }

    private static void bulkPush(ServerLevel level) throws Exception {
        Object logic = call(bulkLogic, "getLogic");
        ItemStack pattern = PatternDetailsHelper.encodeProcessingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COBBLESTONE), 2)),
                List.of(new GenericStack(AEItemKey.of(Items.STONE), 1)));
        var patterns = (appeng.api.inventories.InternalInventory) call(logic, "getPatternInv");
        patterns.setItemDirect(0, pattern);
        IUpgradeInventory card = (IUpgradeInventory) call(logic, "ae2helpers$getUpgradeInventory");
        check("import card installs on InsaneAE provider",
                card.addItems(new ItemStack(item("ae2helpers:result_import_card"))).isEmpty());
        call(logic, "updatePatterns");

        var details = PatternDetailsHelper.decodePattern(pattern, level);
        KeyCounter holder = new KeyCounter();
        holder.add(AEItemKey.of(Items.COBBLESTONE), 10);
        Method push = logic.getClass().getMethod("pushPatternBulk", appeng.api.crafting.IPatternDetails.class,
                KeyCounter[].class, long.class);
        long done = (long) push.invoke(logic, details, new KeyCounter[] { holder }, 5L);
        check("bulk push accepted 5 crafts (" + done + ")", done == 5);
        Field field = appeng.helpers.patternprovider.PatternProviderLogic.class.getDeclaredField("ae2helpers$expectedResults");
        field.setAccessible(true);
        Map<?, ?> expected = (Map<?, ?>) field.get(logic);
        check("bulk push expects 5 stone (" + expected + ")",
                Long.valueOf(5).equals(expected.get((AEKey) AEItemKey.of(Items.STONE))));
    }

    /** Omni Upgrades' sneak click, through the real event: the import card goes into every connected provider. */
    private static void omni(ServerLevel level) {
        if (!ModList.get().isLoaded("omni_upgrades")) {
            REPORT.add("INFO omni_upgrades absent, batch install not checked");
            return;
        }
        BlockPos start = new BlockPos(8, 100, 14);
        set(level, start, "ae2:pattern_provider");
        set(level, start.east(), "extendedae:ex_pattern_provider");
        BlockPos bus = start.east(2);
        PartHelper.setPart(level, bus, null, null, (IPartItem<?>) item("ae2:fluix_glass_cable"));
        PartHelper.setPart(level, bus, Direction.UP, null, (IPartItem<?>) item("ae2:cable_pattern_provider"));

        var player = FakePlayerFactory.getMinecraft(level);
        player.moveTo(start.getX(), start.getY() + 2, start.getZ());
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("ae2helpers:result_import_card"), 5));
        CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, start,
                new BlockHitResult(Vec3.atCenterOf(start), Direction.UP, start, false));

        check("omni: block provider got the card", cards(level.getBlockEntity(start)) == 1);
        check("omni: ExtendedAE provider got the card", cards(level.getBlockEntity(start.east())) == 1);
        check("omni: cable provider got the card",
                cards(((IPartHost) level.getBlockEntity(bus)).getPart(Direction.UP)) == 1);
        int left = player.getItemInHand(InteractionHand.MAIN_HAND).getCount();
        check("omni: exactly 3 cards used (" + left + " left)", left == 2);
        player.setShiftKeyDown(false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /**
     * The other addons' conversion upgrades, batch used on a row of two blocks and a cable part (routers have no part).
     * More items than targets, so an install that never fails would show.
     */
    private static void conversions(ServerLevel level) {
        if (!ModList.get().isLoaded("omni_upgrades")) {
            return;
        }
        convert(level, 20, "expandedae:exp_pattern_provider_upgrade", "ae2:pattern_provider",
                "ae2:cable_pattern_provider", "expandedae:exp_pattern_provider", "expandedae:exp_pattern_provider_part");
        convert(level, 23, "appliedcreate:brass_pattern_provider_upgrade", "appliedcreate:andesite_pattern_provider",
                "appliedcreate:andesite_pattern_provider_part", "appliedcreate:brass_pattern_provider",
                "appliedcreate:brass_pattern_provider_part");
        convert(level, 26, "merouter:dense_me_router_upgrade", "merouter:me_router", null,
                "merouter:dense_me_router", null);
        convert(level, 29, "merouter:mystic_me_router_upgrade", "merouter:dense_me_router", null,
                "merouter:mystic_me_router", null);
    }

    private static void convert(ServerLevel level, int z, String upgrade, String from, String fromPart, String to,
            String toPart) {
        if (BuiltInRegistries.ITEM.get(ResourceLocation.parse(upgrade)) == Items.AIR) {
            REPORT.add("INFO " + upgrade + " absent");
            return;
        }
        BlockPos start = new BlockPos(1, 100, z);
        set(level, start, from);
        set(level, start.east(), from);
        BlockPos bus = start.east(2);
        if (fromPart != null) {
            PartHelper.setPart(level, bus, null, null, (IPartItem<?>) item("ae2:fluix_glass_cable"));
            PartHelper.setPart(level, bus, Direction.UP, null, (IPartItem<?>) item(fromPart));
            check(upgrade + " test part placed",
                    ((IPartHost) level.getBlockEntity(bus)).getPart(Direction.UP) != null);
        }

        var player = FakePlayerFactory.getMinecraft(level);
        player.moveTo(start.getX(), start.getY() + 2, start.getZ());
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item(upgrade), 8));
        CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, start,
                new BlockHitResult(Vec3.atCenterOf(start), Direction.UP, start, false));

        String first = BuiltInRegistries.BLOCK.getKey(level.getBlockState(start).getBlock()).toString();
        String second = BuiltInRegistries.BLOCK.getKey(level.getBlockState(start.east()).getBlock()).toString();
        check(upgrade + " converted both blocks (" + first + ", " + second + ")", first.equals(to) && second.equals(to));
        int used = 8 - player.getItemInHand(InteractionHand.MAIN_HAND).getCount();
        if (fromPart != null) {
            IPart after = ((IPartHost) level.getBlockEntity(bus)).getPart(Direction.UP);
            check(upgrade + " converted the cable part (" + (after == null ? null : after.getClass().getSimpleName())
                    + ")", after != null && after.getPartItem().asItem() == item(toPart));
        }
        int expected = fromPart == null ? 2 : 3;
        check(upgrade + " used " + expected + " (" + used + ")", used == expected);
        player.setShiftKeyDown(false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    private static int cards(Object host) {
        try {
            Object logic = call(host, "getLogic");
            return ((IUpgradeInventory) call(logic, "ae2helpers$getUpgradeInventory"))
                    .getInstalledUpgrades(item("ae2helpers:result_import_card"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Items that look like upgrades, and whether Omni Upgrades would batch install them. */
    private static void omniSurvey() {
        if (!ModList.get().isLoaded("omni_upgrades")) {
            return;
        }
        try {
            Method find = Class.forName("com.sakurain.omni_upgrades.compat.CompatManager")
                    .getMethod("getCompatFor", ItemStack.class);
            for (Item item : BuiltInRegistries.ITEM) {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (item instanceof appeng.items.materials.UpgradeCardItem
                        || id.getPath().matches(".*(_card|upgrade).*")) {
                    REPORT.add((find.invoke(null, new ItemStack(item)) == null ? "OMNI-NO " : "OMNI-YES ")
                            + id + " " + item.getClass().getName());
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static void check(String what, boolean ok) {
        failed |= !ok;
        REPORT.add((ok ? "PASS " : "FAIL ") + what);
    }

    private static void finish(MinecraftServer server) {
        REPORT.add(failed ? "RESULT: FAIL" : "RESULT: ALL PASS");
        try {
            Files.write(Path.of("foxstweaks-accel-check.txt"), REPORT);
        } catch (IOException e) {
            e.printStackTrace();
        }
        tick = Integer.MIN_VALUE / 2;
        server.halt(false);
    }
}
