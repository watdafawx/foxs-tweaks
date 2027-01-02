package dev.watdafawx.foxstweaks.wires.engine;

import java.lang.reflect.Field;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import appeng.api.inventories.InternalInventory;
import appeng.menu.AEBaseMenu;
import appeng.menu.slot.AppEngSlot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Which slot of an AE2 screen is which one of a side. Both lead to the same inventory, the side through layers that only AE2 knows: what is
 * not one of those is not guessed. Only loaded with AE2.
 */
final class Ae2Slots {
    private static final Map<String, String> ROLES = Map.of("MACHINE_INPUT", "in", "MACHINE_OUTPUT", "out", "INSCRIBER_PLATE_TOP", "top", "INSCRIBER_PLATE_BOTTOM", "bottom", "UPGRADE",
            "upgrade");

    /** An inventory and the number in it. */
    record Place(Object inventory, int index) {
        boolean same(@Nullable Place other) {
            return other != null && inventory == other.inventory && index == other.index;
        }
    }

    static @Nullable Place of(Slot slot) {
        return slot instanceof AppEngSlot ours ? down(ours.getInventory(), ours.getContainerSlot()) : null;
    }

    static @Nullable Place of(IItemHandler handler, int index) {
        try {
            return handler.getClass().getName().equals("appeng.api.inventories.InternalInventoryItemHandler") && get(handler, "inventory") instanceof InternalInventory inside ? down(inside, index)
                    : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static @Nullable Place down(InternalInventory inventory, int index) {
        try {
            while (true)
                switch (inventory.getClass().getSimpleName()) {
                    case "FilteredInternalInventory" -> inventory = (InternalInventory) get(inventory, "delegate");
                    case "CombinedInternalInventory" -> {
                        InternalInventory in = null;

                        for (var part : (InternalInventory[]) get(inventory, "inventories")) {
                            if (index < part.size()) {
                                in = part;
                                break;
                            }

                            index -= part.size();
                        }

                        if (in == null)
                            return null;

                        inventory = in;
                    }
                    case "AppEngInternalInventory" -> {
                        return new Place(inventory, index);
                    }
                    default -> {
                        return null;
                    }
                }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object get(Object from, String name) throws ReflectiveOperationException {
        Field field = from.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(from);
    }

    static String role(AbstractContainerMenu menu, Slot slot) {
        var semantic = menu instanceof AEBaseMenu ours ? ours.getSlotSemantic(slot) : null;
        return semantic == null ? "" : ROLES.getOrDefault(semantic.id(), "");
    }

    private Ae2Slots() {
    }
}
