package dev.watdafawx.foxstweaks.toolbox;

import java.util.List;

import dev.watdafawx.foxstweaks.toolbox.LargeToolboxLinks.Link;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;

/**
 * Server logic of the Large Toolbox's hotbar links: linking a hotbar slot to a compartment, topping the slot up from it,
 * trimming it back, and dropping the link when it stops making sense. Mirrors what Create's toolbox does for its own,
 * with the data in {@link LargeToolbox#LINKS} instead of the player's NBT.
 *
 * <p>A linked slot is kept at half a stack: the player's stack is refilled up to that from the box and anything above it
 * is put back, so the slot behaves like a bottomless stack that never hoards.
 */
public final class LargeToolboxHandler {
    /** How far from the box a link works, in blocks (Create's default toolbox range). */
    public static final double RANGE = 10.0;

    private LargeToolboxHandler() {
    }

    static void init(IEventBus bus) {
        bus.addListener(LargeToolboxHandler::onPlayerTick);
    }

    public static boolean inRange(Player player, BlockPos pos) {
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5) <= RANGE * RANGE;
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.hasData(LargeToolbox.LINKS))
            return;
        LargeToolboxLinks links = player.getData(LargeToolbox.LINKS);
        if (links.isEmpty())
            return;

        LargeToolboxLinks updated = links;
        for (Link link : links.links()) {
            ServerLevel level = player.server.getLevel(link.dimension());
            if (level == null || !level.isLoaded(link.pos()))
                continue;

            LargeToolboxBlockEntity box = level.getBlockEntity(link.pos()) instanceof LargeToolboxBlockEntity b ? b : null;
            ItemStack filter = box == null ? ItemStack.EMPTY : box.inventory().filter(link.compartment());
            ItemStack held = player.getInventory().getItem(link.hotbar());
            if (filter.isEmpty() || (!held.isEmpty() && !LargeToolboxInventory.canItemsShareCompartment(held, filter))) {
                // Box gone, compartment emptied, or the player put something else in the slot: the link is over.
                updated = updated.without(link.hotbar());
                continue;
            }

            if (player.level() != level || !inRange(player, link.pos()))
                continue;
            // With the box open the menu is the source of truth; moving stacks around under it would dupe or flicker.
            if (player.containerMenu instanceof LargeToolboxMenu menu && menu.box == box)
                continue;

            topUp(player, box, link, filter, held);
        }

        if (updated != links)
            player.setData(LargeToolbox.LINKS, updated);
    }

    private static void topUp(ServerPlayer player, LargeToolboxBlockEntity box, Link link, ItemStack filter, ItemStack held) {
        Inventory inv = player.getInventory();
        int count = held.getCount();
        int target = (filter.getMaxStackSize() + 1) / 2;

        if (count < target) {
            ItemStack taken = box.inventory().takeFromCompartment(target - count, link.compartment(), false);
            if (!taken.isEmpty()) {
                ItemStack template = held.isEmpty() ? taken : held;
                inv.setItem(link.hotbar(), template.copyWithCount(count + taken.getCount()));
            }
        } else if (count > target) {
            ItemStack extra = held.copyWithCount(count - target);
            int deposited = extra.getCount() - box.inventory().distributeToCompartment(extra, link.compartment(), false).getCount();
            if (deposited > 0)
                inv.setItem(link.hotbar(), held.copyWithCount(count - deposited));
        }
    }

    /** The box at {@code pos} for a player who may use it from where they stand, or null. */
    public static LargeToolboxBlockEntity reachableBox(ServerPlayer player, BlockPos pos) {
        if (!player.level().isLoaded(pos) || !inRange(player, pos))
            return null;
        BlockEntity be = player.level().getBlockEntity(pos);
        return be instanceof LargeToolboxBlockEntity box ? box : null;
    }

    /** Ties {@code hotbar} to {@code compartment} of the box at {@code pos}. Anything already tied there is put back first. */
    public static void equip(ServerPlayer player, BlockPos pos, int compartment, int hotbar) {
        if (hotbar < 0 || hotbar > 8 || compartment < 0 || compartment >= LargeToolboxInventory.COMPARTMENTS)
            return;
        LargeToolboxBlockEntity box = reachableBox(player, pos);
        if (box == null)
            return;

        unequip(player, hotbar, false);

        ItemStack filter = box.inventory().filter(compartment);
        if (filter.isEmpty())
            return; // nothing to draw from

        Inventory inv = player.getInventory();
        ItemStack held = inv.getItem(hotbar);
        if (!held.isEmpty() && !LargeToolboxInventory.canItemsShareCompartment(held, filter)) {
            // Whatever is in the slot makes way: into compartments built for it, else anywhere in the inventory but the hotbar.
            box.inventory().inLimitedMode(storage -> {
                ItemStack rest = ItemHandlerHelper.insertItemStacked(storage, held, false);
                if (!rest.isEmpty())
                    rest = ItemHandlerHelper.insertItemStacked(new PlayerMainInvWrapper(inv) {
                        @Override
                        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                            return slot >= 0 && slot < 9 ? stack : super.insertItem(slot, stack, simulate);
                        }
                    }, rest, false);
                if (rest.getCount() != held.getCount())
                    inv.setItem(hotbar, rest);
            });
        }

        player.setData(LargeToolbox.LINKS, player.getData(LargeToolbox.LINKS)
                .with(new Link(hotbar, player.level().dimension(), pos, compartment)));
    }

    /** Ends the link on {@code hotbar}. Unless {@code keepItems}, what is in the slot goes back into the compartment (when in reach). */
    public static void unequip(ServerPlayer player, int hotbar, boolean keepItems) {
        if (!player.hasData(LargeToolbox.LINKS))
            return;
        LargeToolboxLinks links = player.getData(LargeToolbox.LINKS);
        var found = links.forHotbar(hotbar);
        if (found.isEmpty())
            return;
        Link link = found.get();

        if (!keepItems) {
            ServerLevel level = player.server.getLevel(link.dimension());
            if (level == player.level() && level.isLoaded(link.pos()) && inRange(player, link.pos())
                    && level.getBlockEntity(link.pos()) instanceof LargeToolboxBlockEntity box) {
                ItemStack held = player.getInventory().getItem(hotbar);
                ItemStack rest = box.inventory().distributeToCompartment(held.copy(), link.compartment(), false);
                if (rest.getCount() != held.getCount())
                    player.getInventory().setItem(hotbar, rest);
            }
        }
        player.setData(LargeToolbox.LINKS, links.without(hotbar));
    }

    /** "Deposit all": every stack of the player's inventory that has a compartment waiting for it goes in. */
    public static void disposeAll(ServerPlayer player, BlockPos pos) {
        LargeToolboxBlockEntity box = reachableBox(player, pos);
        if (box == null)
            return;

        box.inventory().inLimitedMode(storage -> {
            Inventory inv = player.getInventory();
            for (int i = 0; i < 36; i++) {
                if (i < 9) {
                    var link = player.getData(LargeToolbox.LINKS).forHotbar(i);
                    if (link.isPresent() && link.get().pos().equals(pos))
                        unequip(player, i, true);
                }
                ItemStack stack = inv.getItem(i);
                ItemStack rest = ItemHandlerHelper.insertItemStacked(storage, stack, false);
                if (rest.getCount() != stack.getCount())
                    inv.setItem(i, rest);
            }
        });
    }

    /**
     * Drops every link to the box at {@code pos} (it was broken, picked up, or its block changed). With {@code deposit}, what
     * linked slots hold goes back first, so a picked-up box carries it.
     */
    public static void unlinkBox(Level level, BlockPos pos, boolean deposit) {
        if (!(level instanceof ServerLevel server))
            return;
        List<ServerPlayer> players = server.getServer().getPlayerList().getPlayers();
        for (ServerPlayer player : players) {
            if (!player.hasData(LargeToolbox.LINKS))
                continue;
            for (Link link : List.copyOf(player.getData(LargeToolbox.LINKS).links()))
                if (link.pos().equals(pos) && link.dimension().equals(server.dimension()))
                    unequip(player, link.hotbar(), !deposit);
        }
    }
}
