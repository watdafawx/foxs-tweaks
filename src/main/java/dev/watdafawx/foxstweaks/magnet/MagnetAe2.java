package dev.watdafawx.foxstweaks.magnet;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import appeng.items.tools.powered.WirelessTerminalItem;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * The ME side. The magnet links like a wireless terminal (in a Wireless Access Point's link slot). Only reached behind an
 * {@code ae2} mod-loaded check.
 */
final class MagnetAe2 {
    private MagnetAe2() {
    }

    static void register() {
        GridLinkables.register(FoxsTweaksItems.ITEM_MAGNET.get(), new IGridLinkableHandler() {
            @Override
            public boolean canLink(ItemStack stack) {
                return stack.getItem() instanceof MagnetItem;
            }

            @Override
            public void link(ItemStack stack, GlobalPos pos) {
                stack.set(FoxsTweaksComponents.MAGNET_LINK.get(), pos);
            }

            @Override
            public void unlink(ItemStack stack) {
                stack.remove(FoxsTweaksComponents.MAGNET_LINK.get());
            }
        });
    }

    private record Link(IWirelessAccessPoint access, IGrid grid) {
    }

    /** A player's carried terminal target, looked up again only every couple of seconds. */
    private record Terminal(long until, GlobalPos pos) {
    }

    /** The last resolved link, reused for the rest of the tick: a mob farm picks up many stacks at once. */
    private record Cached(long tick, ItemStack magnet, Link link) {
    }

    private static final Map<ServerPlayer, Terminal> TERMINALS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Cached> LINKS = new WeakHashMap<>();
    private static final int TERMINAL_RESCAN = 40;

    /** The magnet's own link, else that of a linked wireless terminal in the inventory or a Curios slot. */
    private static GlobalPos target(ServerPlayer player, ItemStack magnet) {
        GlobalPos own = magnet.get(FoxsTweaksComponents.MAGNET_LINK.get());

        if (own != null)
            return own;

        long now = player.level().getGameTime();
        Terminal known = TERMINALS.get(player);

        if (known == null || now >= known.until() || known.until() > now + TERMINAL_RESCAN) {
            known = new Terminal(now + TERMINAL_RESCAN, findTerminal(player));
            TERMINALS.put(player, known);
        }

        return known.pos();
    }

    private static GlobalPos findTerminal(ServerPlayer player) {
        Predicate<ItemStack> linked = stack -> stack.getItem() instanceof WirelessTerminalItem terminal
                && terminal.getLinkedPosition(stack) != null;
        var inventory = player.getInventory();

        for (int i = 0; i < inventory.getContainerSize(); i++)
            if (linked.test(inventory.getItem(i)))
                return ((WirelessTerminalItem) inventory.getItem(i).getItem()).getLinkedPosition(inventory.getItem(i));

        if (ModList.get().isLoaded(FoxsTweaks.CURIOS)) {
            ItemStack worn = MagnetCurios.find(player, linked);
            if (!worn.isEmpty())
                return ((WirelessTerminalItem) worn.getItem()).getLinkedPosition(worn);
        }

        return null;
    }

    /** True when there is somewhere to send items at all, reachable or not. */
    static boolean linked(ServerPlayer player, ItemStack magnet) {
        return target(player, magnet) != null;
    }

    private static Link link(ServerPlayer player, ItemStack magnet) {
        long now = player.level().getGameTime();
        Cached cached = LINKS.get(player);

        if (cached == null || cached.tick() != now || cached.magnet() != magnet) {
            cached = new Cached(now, magnet, resolve(player, target(player, magnet)));
            LINKS.put(player, cached);
        }

        return cached.link();
    }

    private static Link resolve(ServerPlayer player, GlobalPos pos) {
        ServerLevel level = pos == null ? null : player.server.getLevel(pos.dimension());

        if (level == null || !level.isLoaded(pos.pos()) || !(level.getBlockEntity(pos.pos()) instanceof IWirelessAccessPoint linked))
            return null;

        IGrid grid = linked.getGrid();

        if (grid == null)
            return null;

        if (!ServerConfig.magnetAeNeedsRange())
            return new Link(linked, grid);

        // Any access point of the same network in range will do, as with a wireless terminal.
        for (Class<?> type : grid.getMachineClasses()) {
            if (!IWirelessAccessPoint.class.isAssignableFrom(type))
                continue;

            for (Object machine : grid.getMachines(type)) {
                IWirelessAccessPoint point = (IWirelessAccessPoint) machine;
                var at = point.getLocation();

                if (point.isActive() && at.getLevel() == player.level()
                        && player.position().closerThan(at.getPos().getCenter(), point.getRange()))
                    return new Link(point, grid);
            }
        }

        return null;
    }

    /** True when items can be sent right now. */
    static boolean online(ServerPlayer player, ItemStack magnet) {
        return link(player, magnet) != null;
    }

    /** Puts as much of the stack as the network takes into it and returns that count; the stack is not changed. */
    static int insert(ServerPlayer player, ItemStack magnet, ItemStack stack, int amount) {
        Link link = link(player, magnet);
        AEItemKey key = AEItemKey.of(stack);

        if (link == null || key == null || amount <= 0)
            return 0;

        return (int) StorageHelper.poweredInsert(link.grid().getEnergyService(), link.grid().getStorageService().getInventory(),
                key, amount, IActionSource.ofPlayer(player, link.access()), Actionable.MODULATE);
    }
}
