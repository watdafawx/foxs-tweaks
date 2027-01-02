package dev.watdafawx.foxstweaks.magnet;

import java.util.function.Predicate;

import org.anti_ad.mc.ipn.api.IPNPlayerSideOnly;
import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The container behind the windows of the magnet and of the Magnetar: the player's own inventory and nothing else, so that it
 * behaves as anywhere, for the game and for the mods that add to it. The settings travel beside it ({@link MagnetNetwork});
 * what they are at first comes with the opening.
 *
 * <p>The annotation tells Inventory Profiles Next to sort the player's side and to offer no buttons to move things into a
 * container. Without that mod Java leaves it out, so this is no dependency.
 */
@IPNPlayerSideOnly
public final class MagnetMenu extends AbstractContainerMenu {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, FoxsTweaks.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<MagnetMenu>> MAGNET = MENUS.register("item_magnet",
            () -> IMenuTypeExtension.create(MagnetMenu::ofMagnet));
    public static final DeferredHolder<MenuType<?>, MenuType<MagnetMenu>> MAGNETAR = MENUS.register("magnetar",
            () -> IMenuTypeExtension.create(MagnetMenu::ofMagnetar));

    /** Where the inventory starts in either window, and how far below that the hotbar is. */
    public static final int MAGNET_Y = 114, MAGNETAR_Y = 155, HOTBAR = 56;
    /** No slot holds the magnet: it is worn, or this is a Magnetar. */
    public static final int NONE = -1;

    /** What the window opens with, on the client only: of the one it is for. */
    public final @Nullable MagnetNetwork.State magnet;
    public final @Nullable MagnetNetwork.MagnetBlockerState magnetar;
    /** The place in the inventory of the magnet that is being set. */
    private final int locked;
    private final Predicate<Player> valid;

    private MagnetMenu(MenuType<MagnetMenu> type, int id, Inventory inventory, int top, int locked, Predicate<Player> valid,
            @Nullable MagnetNetwork.State magnet, @Nullable MagnetNetwork.MagnetBlockerState magnetar) {
        super(type, id);
        this.locked = locked;
        this.valid = valid;
        this.magnet = magnet;
        this.magnetar = magnetar;

        for (int i = 9; i < 36; i++)
            addSlot(new Place(inventory, i, 8 + i % 9 * 18, top + 1 + (i - 9) / 9 * 18));
        for (int i = 0; i < 9; i++)
            addSlot(new Place(inventory, i, 8 + i * 18, top + 1 + HOTBAR));
    }

    private static MagnetMenu ofMagnet(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        int locked = buf.readByte();
        return new MagnetMenu(MAGNET.get(), id, inventory, MAGNET_Y, locked, p -> true, MagnetNetwork.State.CODEC.decode(buf), null);
    }

    private static MagnetMenu ofMagnetar(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        return new MagnetMenu(MAGNETAR.get(), id, inventory, MAGNETAR_Y, NONE, p -> true, null, MagnetNetwork.MagnetBlockerState.CODEC.decode(buf));
    }

    static MagnetMenu magnet(int id, Inventory inventory, int locked, Predicate<Player> valid) {
        return new MagnetMenu(MAGNET.get(), id, inventory, MAGNET_Y, locked, valid, null, null);
    }

    static MagnetMenu magnetar(int id, Inventory inventory, Predicate<Player> valid) {
        return new MagnetMenu(MAGNETAR.get(), id, inventory, MAGNETAR_Y, NONE, valid, null, null);
    }

    /**
     * The magnet stays where it is while its window is open. One that is not in a hand is the first the inventory has, so no other
     * may take a place before it either.
     */
    private boolean locked(Inventory inventory, int index) {
        return locked != NONE && (index == locked || locked != inventory.selected && locked != Inventory.SLOT_OFFHAND
                && inventory.getItem(index).getItem() instanceof MagnetItem);
    }

    private final class Place extends Slot {
        Place(Inventory inventory, int index, int x, int y) {
            super(inventory, index, x, y);
        }

        @Override
        public boolean mayPickup(Player player) {
            return !locked(player.getInventory(), getContainerSlot());
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return getContainerSlot() != locked;
        }
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        // A number or off hand key takes from there without asking a slot.
        if (type == ClickType.SWAP && button >= 0 && button < player.getInventory().getContainerSize() && locked(player.getInventory(), button))
            return;

        super.clicked(slot, button, type, player);
    }

    /** Shift-click adds to a filter, which the window does by itself: there is nowhere to move an item to. */
    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return valid.test(player);
    }
}
