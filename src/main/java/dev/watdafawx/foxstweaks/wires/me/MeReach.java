package dev.watdafawx.foxstweaks.wires.me;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.magnet.MagnetAe2;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** An ME network as a player with a linked Wire Tool reaches it. Only loaded with AE2, through {@link MeLink}. */
final class MeReach implements MeStore {
    private final ServerPlayer player;
    private final GlobalPos link;
    private final IGrid grid;
    private final IActionSource source;

    private MeReach(ServerPlayer player, GlobalPos link, IGrid grid, IWirelessAccessPoint via) {
        this.player = player;
        this.link = link;
        this.grid = grid;
        source = IActionSource.ofPlayer(player, via);
    }

    static void register() {
        GridLinkables.register(WireNodes.WIRE_TOOL_ITEM.get(), new IGridLinkableHandler() {
            @Override
            public boolean canLink(ItemStack stack) {
                return stack.getItem() instanceof WireToolItem;
            }

            @Override
            public void link(ItemStack stack, GlobalPos pos) {
                stack.set(FoxsTweaksComponents.WIRE_TOOL_LINK.get(), pos);
            }

            @Override
            public void unlink(ItemStack stack) {
                stack.remove(FoxsTweaksComponents.WIRE_TOOL_LINK.get());
            }
        });
    }

    static boolean isAccessPoint(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof IWirelessAccessPoint;
    }

    /** The network of the access point there, or null while it is not loaded or gone. */
    private static @Nullable IGrid grid(MinecraftServer server, GlobalPos link) {
        var level = server.getLevel(link.dimension());
        return level != null && level.isLoaded(link.pos()) && level.getBlockEntity(link.pos()) instanceof IWirelessAccessPoint point ? point.getGrid() : null;
    }

    /**
     * As a wireless terminal does it: any access point of the linked network will do, if it is on, in the player's dimension and near
     * enough. A quantum bridge makes two networks one, so then the ones on its other side count too. AE2 has no player rights to ask.
     */
    static MeLink.Found find(ServerPlayer player, GlobalPos link) {
        var grid = grid(player.server, link);

        if (grid == null)
            return new MeLink.Found(null, MeLink.text("why.gone"));

        var on = false;

        for (var type : grid.getMachineClasses()) {
            if (!IWirelessAccessPoint.class.isAssignableFrom(type))
                continue;

            for (var machine : grid.getMachines(type)) {
                var point = (IWirelessAccessPoint) machine;

                if (!point.isActive())
                    continue;

                on = true;
                var at = point.getLocation();
                var near = at.getLevel() == player.level() && at.getPos().distToLowCornerSqr(player.getX(), player.getY(), player.getZ()) < point.getRange() * point.getRange();

                if (near || MagnetAe2.boosted(player.level(), point))
                    return new MeLink.Found(new MeReach(player, link, grid, point), null);
            }
        }

        return new MeLink.Found(null, MeLink.text(on ? "why.range" : "why.power"));
    }

    static MeCraft resume(MinecraftServer server, GlobalPos link, Item item, int amount, UUID job) {
        return new MeJob(() -> grid(server, link), server.overworld(), AEItemKey.of(item), amount, IActionSource.empty(), CalculationStrategy.REPORT_MISSING_ITEMS, job);
    }

    @Override
    public long count(Item item) {
        return grid.getStorageService().getInventory().extract(AEItemKey.of(item), Integer.MAX_VALUE, Actionable.SIMULATE, source);
    }

    @Override
    public int take(Item item, int amount) {
        return (int) StorageHelper.poweredExtraction(grid.getEnergyService(), grid.getStorageService().getInventory(), AEItemKey.of(item), amount, source);
    }

    @Override
    public int put(ItemStack stack) {
        var key = AEItemKey.of(stack);
        return key == null ? 0
                : (int) StorageHelper.poweredInsert(grid.getEnergyService(), grid.getStorageService().getInventory(), key, stack.getCount(), source);
    }

    @Override
    public boolean craftable(Item item) {
        return grid.getCraftingService().isCraftable(AEItemKey.of(item));
    }

    @Override
    public MeCraft craft(Item item, int amount) {
        var server = player.server;
        return new MeJob(() -> grid(server, link), player.serverLevel(), AEItemKey.of(item), amount, source, CalculationStrategy.REPORT_MISSING_ITEMS, null);
    }
}
