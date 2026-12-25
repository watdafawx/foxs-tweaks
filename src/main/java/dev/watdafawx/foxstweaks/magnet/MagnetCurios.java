package dev.watdafawx.foxstweaks.magnet;

import java.util.function.Predicate;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotResult;

/** The only class touching Curios types; reached behind a mod-loaded check. */
final class MagnetCurios {
    private MagnetCurios() {
    }

    static ItemStack findEquipped(Player player) {
        return find(player, stack -> stack.getItem() instanceof MagnetItem);
    }

    static ItemStack find(Player player, Predicate<ItemStack> match) {
        return CuriosApi.getCuriosInventory(player)
                .flatMap(inventory -> inventory.findFirstCurio(match))
                .map(SlotResult::stack)
                .orElse(ItemStack.EMPTY);
    }
}
