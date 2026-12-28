package dev.watdafawx.foxstweaks.magnet;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.networking.WirelessAccessPointBlockEntity;
import appeng.helpers.WirelessTerminalMenuHost;
import appeng.items.tools.powered.WirelessTerminalItem;
import appeng.menu.locator.MenuLocators;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * The ME side. The magnet links like a wireless terminal (in a Wireless Access Point's link slot). Only reached behind an
 * {@code ae2} mod-loaded check.
 */
public final class MagnetAe2 {
    private MagnetAe2() {
    }

    static void register() {
        var handler = new IGridLinkableHandler() {
            @Override
            public boolean canLink(ItemStack stack) {
                return stack.getItem() instanceof MagnetItem || stack.is(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            }

            @Override
            public void link(ItemStack stack, GlobalPos pos) {
                stack.set(FoxsTweaksComponents.MAGNET_LINK.get(), pos);
            }

            @Override
            public void unlink(ItemStack stack) {
                stack.remove(FoxsTweaksComponents.MAGNET_LINK.get());
            }
        };
        GridLinkables.register(FoxsTweaksItems.ITEM_MAGNET.get(), handler);
        GridLinkables.register(MagnetBlocks.ITEM_COLLECTOR_ITEM.get(), handler);
    }

    private record Link(IActionHost access, IGrid grid) {
    }

    /** A player's carried terminal (empty if none), looked up again only every couple of seconds. */
    private record Terminal(long until, ItemStack stack) {
    }

    /** The last resolved link, reused for the rest of the tick: a mob farm picks up many stacks at once. */
    private record Cached(long tick, ItemStack magnet, Link link) {
    }

    private static final Map<ServerPlayer, Terminal> TERMINALS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Cached> LINKS = new WeakHashMap<>();
    private static final int TERMINAL_RESCAN = 40;

    /** The magnet's own link, else that of a carried linked wireless terminal. */
    private static GlobalPos target(ServerPlayer player, ItemStack magnet) {
        GlobalPos own = magnet.get(FoxsTweaksComponents.MAGNET_LINK.get());

        if (own != null)
            return own;

        ItemStack terminal = terminal(player);
        return terminal.getItem() instanceof WirelessTerminalItem item ? item.getLinkedPosition(terminal) : null;
    }

    /** The first linked wireless terminal in the inventory or a Curios slot. */
    private static ItemStack terminal(ServerPlayer player) {
        long now = player.level().getGameTime();
        Terminal known = TERMINALS.get(player);

        if (known == null || now >= known.until() || known.until() > now + TERMINAL_RESCAN) {
            known = new Terminal(now + TERMINAL_RESCAN, findTerminal(player));
            TERMINALS.put(player, known);
        }

        return known.stack();
    }

    private static ItemStack findTerminal(ServerPlayer player) {
        Predicate<ItemStack> linked = stack -> stack.getItem() instanceof WirelessTerminalItem terminal
                && terminal.getLinkedPosition(stack) != null;
        var inventory = player.getInventory();

        for (int i = 0; i < inventory.getContainerSize(); i++)
            if (linked.test(inventory.getItem(i)))
                return inventory.getItem(i);

        return ModList.get().isLoaded(FoxsTweaks.CURIOS) ? MagnetCurios.find(player, linked) : ItemStack.EMPTY;
    }

    /** True when there is somewhere to send items at all, reachable or not. */
    static boolean linked(ServerPlayer player, ItemStack magnet) {
        return target(player, magnet) != null;
    }

    private static Link link(ServerPlayer player, ItemStack magnet) {
        long now = player.level().getGameTime();
        Cached cached = LINKS.get(player);

        if (cached == null || cached.tick() != now || cached.magnet() != magnet) {
            GlobalPos pos = target(player, magnet);
            Link link = viaTerminal(player, pos);
            cached = new Cached(now, magnet, link != null ? link : resolve(player, pos));
            LINKS.put(player, cached);
        }

        return cached.link();
    }

    private static IWirelessAccessPoint accessPoint(ServerPlayer player, GlobalPos pos) {
        ServerLevel level = pos == null ? null : player.server.getLevel(pos.dimension());

        return level != null && level.isLoaded(pos.pos()) && level.getBlockEntity(pos.pos()) instanceof IWirelessAccessPoint point
                ? point : null;
    }

    /**
     * Asks the carried terminal whether it is connected, which covers everything that extends its reach (booster and
     * quantum bridge cards, add-ons patching its signal check). Only for the network the magnet itself is linked to.
     */
    private static Link viaTerminal(ServerPlayer player, GlobalPos pos) {
        ItemStack stack = terminal(player);

        if (!(stack.getItem() instanceof WirelessTerminalItem terminal) || terminal.getLinkedPosition(stack) == null)
            return null;

        IWirelessAccessPoint linked = accessPoint(player, pos);

        if (linked == null || linked.getGrid() == null)
            return null;

        if (!(terminal.getMenuHost(player, MenuLocators.forStack(stack), null) instanceof WirelessTerminalMenuHost<?> host)
                || !host.getLinkStatus().connected())
            return null;

        var node = host.getActionableNode();
        return node != null && node.getGrid() == linked.getGrid() ? new Link(host, node.getGrid()) : null;
    }

    /** The magnet's own check, for a magnet linked with no (charged) terminal to ask. */
    private static Link resolve(ServerPlayer player, GlobalPos pos) {
        IWirelessAccessPoint linked = accessPoint(player, pos);

        if (linked == null)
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

                if (point.isActive() && (at.getLevel() == player.level()
                        && player.position().closerThan(at.getPos().getCenter(), point.getRange()) || boosted(player.level(), point)))
                    return new Link(point, grid);
            }
        }

        return null;
    }

    /**
     * AEInfinityBooster's cards in the access point. It only patches the terminal's signal check, not
     * {@code getRange()}, so the magnet has to read the card itself.
     */
    public static boolean boosted(net.minecraft.world.level.Level level, IWirelessAccessPoint point) {
        if (!(point instanceof WirelessAccessPointBlockEntity block))
            return false;

        var card = BuiltInRegistries.ITEM.getKey(block.getInternalInventory().getStackInSlot(0).getItem());

        if (!card.getNamespace().equals("aeinfinitybooster"))
            return false;

        return card.getPath().equals("dimension_card")
                || card.getPath().equals("infinity_card") && block.getLevel() == level;
    }

    /** True when items can be sent right now. */
    static boolean online(ServerPlayer player, ItemStack magnet) {
        return link(player, magnet) != null;
    }

    /** Whether the network can be reached and has no room left for this item. */
    static boolean full(ServerPlayer player, ItemStack magnet, ItemStack stack) {
        Link link = link(player, magnet);
        return link != null && full(link.grid(), stack, IActionSource.ofPlayer(player, link.access()));
    }

    /**
     * No room for one more of an item the network has already, so it is not a matter of what its cells accept, with every
     * drive and storage bus of it running. An item it does not have yet never counts: that may be a filter, not a full cell.
     */
    static boolean full(IGrid grid, ItemStack stack, IActionSource source) {
        AEItemKey key = AEItemKey.of(stack);
        var storage = grid.getStorageService();

        if (key == null || storage.getInventory().insert(key, 1, Actionable.SIMULATE, source) > 0
                || storage.getCachedInventory().get(key) <= 0)
            return false;

        for (IGridNode node : grid.getNodes())
            if (node.getService(IStorageProvider.class) != null && !node.isActive())
                return false;

        return true;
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
