package dev.watdafawx.foxstweaks.compat;

import java.util.ArrayList;
import java.util.List;

import appeng.api.parts.IPartHost;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Omni Upgrades only fills a machine's {@code IUpgradeableObject} inventory; ae2helpers keeps its import card in a slot
 * of its own on the pattern provider's logic, so the batch install never found it.
 */
public final class OmniImportCard {
    private static final String CARD = "ae2helpers:result_import_card";

    private OmniImportCard() {
    }

    public static boolean isCard(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(CARD);
    }

    public static boolean isProvider(Level level, BlockPos pos) {
        return !slots(level, pos, null).isEmpty();
    }

    public static boolean canAccept(Level level, BlockPos pos, ItemStack card, @Nullable Vec3 click) {
        return slots(level, pos, click).stream().anyMatch(slot -> slot.addItems(card.copyWithCount(1), true).isEmpty());
    }

    public static boolean install(Player player, Level level, BlockPos pos, ItemStack card, @Nullable Vec3 click) {
        for (var slot : slots(level, pos, click)) {
            if (slot.addItems(card.copyWithCount(1)).isEmpty()) {
                if (!player.isCreative()) {
                    card.shrink(1);
                }
                return true;
            }
        }
        return false;
    }

    /** The card slots at this position: the one clicked part's, or with no click point every provider's. */
    private static List<IUpgradeInventory> slots(Level level, BlockPos pos, @Nullable Vec3 click) {
        List<IUpgradeInventory> result = new ArrayList<>();
        var be = level.getBlockEntity(pos);
        if (be instanceof IPartHost host) {
            if (click != null) {
                // selectPartWorld takes the point relative to the world, like Omni Upgrades passes it.
                add(result, host.selectPartWorld(click).part);
            } else {
                add(result, host.getPart((Direction) null));
                for (var side : Direction.values()) {
                    add(result, host.getPart(side));
                }
            }
        } else {
            add(result, be);
        }
        return result;
    }

    private static void add(List<IUpgradeInventory> result, @Nullable Object holder) {
        if (!(holder instanceof PatternProviderLogicHost host)) {
            return;
        }
        var logic = host.getLogic();
        // The ECO Large station's bus never pushes into a neighbour, so the card could do nothing there.
        if (logic.getClass().getName().equals("cn.dancingsnow.neoecoae.blocks.entity.LargeWorkstationPatternProvider")) {
            return;
        }
        try {
            result.add((IUpgradeInventory) logic.getClass().getMethod("ae2helpers$getUpgradeInventory").invoke(logic));
        } catch (ReflectiveOperationException e) {
            // ae2helpers is not installed.
        }
    }
}
