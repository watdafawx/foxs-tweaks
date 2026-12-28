package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Rule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * What the checks of the magnet and the Magnetar share, headless ({@link MagnetCheck}, {@link MagnetRulesCheck}) or with a window
 * ({@code client/dev/Magnet*Check}): the smallest AE2 network, drops around the player, short ways to write filters, and the report.
 * Everything runs on the server thread. Nothing of the client may be used here.
 */
public final class MagnetWorld {
    public static final CheckReport REPORT = new CheckReport("Magnet check");
    /** Where the player starts, the access point, a Magnetar that only blocks, and the chest under the one that collects. */
    public static BlockPos home, wap, post, bin;

    private MagnetWorld() {
    }

    public static void check(String name, boolean ok, String why) {
        REPORT.check(name, ok, why);
    }

    public static void info(String line) {
        REPORT.info(line);
    }

    /** In the charm slot; {@link ItemStack#EMPTY} takes it off. */
    public static void wear(ServerPlayer p, ItemStack magnet) {
        top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(inv -> inv.setEquippedCurio("charm", 0, magnet));
    }

    /** At the start of every check: in survival, with a new magnet in the charm slot. */
    public static void begin(ServerPlayer p) {
        p.setGameMode(GameType.SURVIVAL);
        home = p.blockPosition();
        wear(p, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
    }

    public static FilterList row(MagnetFilter... filters) {
        return FilterList.MAGNET.withFilters(List.of(filters));
    }

    public static MagnetFilter of(Action action, int amount, String... typed) {
        return MagnetFilter.of(action, Stream.of(typed).map(Rule::parse).toArray(Rule[]::new)).counted(amount);
    }

    /** The same filter with a number for each entry. */
    public static MagnetFilter numbers(MagnetFilter filter, int... each) {
        List<Rule> rules = new ArrayList<>(filter.rules());
        for (int i = 0; i < each.length; i++)
            rules.set(i, rules.get(i).counted(each[i]));
        return filter.withRules(rules);
    }

    public static FilterList star(MagnetFilter... filters) {
        return FilterList.MAGNETAR.withFilters(List.of(filters));
    }

    /** Take this and nothing else. */
    public static FilterList only(String... typed) {
        return row(of(Action.TAKE, 0, typed)).withRest(MagnetFilter.of(Action.LEAVE));
    }

    public static FilterList server(ServerPlayer p) {
        return MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).filters();
    }

    public static void field(ServerPlayer p, Function<MagnetBlocker, MagnetBlocker> change) {
        blocking(p).setArea(change.apply(blocking(p).area()));
    }

    /** The Magnetar at {@code post}, which only blocks. */
    public static ItemCollectorBlockEntity blocking(ServerPlayer p) {
        return (ItemCollectorBlockEntity) p.level().getBlockEntity(post);
    }

    public static dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity collector(ServerPlayer p) {
        return (dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity) p.level().getBlockEntity(bin.above());
    }

    public static void set(ServerPlayer p, Function<MagnetSettings, MagnetSettings> change) {
        ItemStack magnet = MagnetHandler.findEquipped(p);
        magnet.set(FoxsTweaksComponents.MAGNET.get(),
                change.apply(magnet.getOrDefault(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT)));
    }

    public static void reset(ServerPlayer p) {
        p.getInventory().clearContent();
        p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40)).forEach(ItemEntity::discard);
    }

    public static void fill(ServerPlayer p) {
        for (int i = 0; i < 36; i++)
            p.getInventory().items.set(i, new ItemStack(Items.BEDROCK, 64));
        p.getInventory().offhand.set(0, new ItemStack(Items.BEDROCK, 64));
    }

    /** A drop {@code distance} blocks east of the start, with the usual half-second delay. */
    public static void drop(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setDefaultPickUpDelay();
        p.level().addFreshEntity(entity);
    }

    /** Like {@link #drop}, but thrown by the player a moment ago. */
    public static void thrown(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setThrower(p);
        entity.setPickUpDelay(40);
        p.level().addFreshEntity(entity);
    }

    public static List<ItemEntity> entities(ServerPlayer p, Item item) {
        return p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40), e -> e.getItem().is(item));
    }

    public static int onGround(ServerPlayer p, Item item) {
        return entities(p, item).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    public static int count(ServerPlayer p, Item item) {
        return p.getInventory().countItem(item);
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    public static Item ae(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", path));
    }

    /** Creative cell, a drive with an item cell and a wireless access point: the smallest network there is. */
    public static void buildNetwork(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        wap = home.offset(-4, 1, 0);
        var cell = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:creative_energy_cell")).defaultBlockState();
        level.setBlockAndUpdate(wap, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:wireless_access_point")).defaultBlockState());
        // A whole shell, so whichever side is the access point's back, everything is one network.
        for (BlockPos at : BlockPos.betweenClosed(wap.offset(-1, -1, -1), wap.offset(1, 1, 1)))
            if (!at.equals(wap))
                level.setBlockAndUpdate(at, cell);
        BlockPos drive = wap.below(2);
        level.setBlockAndUpdate(drive, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:drive")).defaultBlockState());
        var slots = level.getCapability(Capabilities.ItemHandler.BLOCK, drive, null);
        check("AE2 drive took a storage cell", slots != null
                && ItemHandlerHelper.insertItem(slots, new ItemStack(ae("item_storage_cell_64k")), false).isEmpty(), "no cell");
    }

    public static long inNetwork(ServerPlayer p, Item item) {
        var grid = ((appeng.api.implementations.blockentities.IWirelessAccessPoint) p.level().getBlockEntity(wap)).getGrid();
        return grid.getStorageService().getInventory().getAvailableStacks().get(appeng.api.stacks.AEItemKey.of(item));
    }
}
